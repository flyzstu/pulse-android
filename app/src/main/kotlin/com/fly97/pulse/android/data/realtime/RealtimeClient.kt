package com.fly97.pulse.android.data.realtime

import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

enum class RealtimeStatus { IDLE, CONNECTING, CONNECTED, BACKOFF }

/** 一条已建立的 WS 会话句柄。 */
interface WsSession {
    /** 发送文本帧；返回 false 表示发送失败。 */
    fun send(text: String): Boolean

    /** 主动中止会话（触发 listener 的收尾回调）。 */
    fun cancel()
}

interface WsListener {
    fun onFrame(text: String)

    /** 正常关闭（含服务端关闭/客户端 cancel 后的收尾）。 */
    fun onClosed()

    /** 连接失败（握手拒绝、网络中断等）。 */
    fun onFailure(t: Throwable)
}

/**
 * WS 传输抽象。契约：[WsTransport.open] 返回句柄后才允许触发 listener 回调
 * （OkHttp 天然异步；测试用 fake 也遵守）。
 */
interface WsTransport {
    fun open(url: String, origin: String, listener: WsListener): WsSession
}

/**
 * 实时 WebSocket 客户端（对照 ../pulse websocket-v1 契约）：
 *
 * - **单连接去重**：[connect] 在会话存活期间重复调用是 no-op；
 * - **一次性票据认证**：握手只带 `?ticket=` 与 `Origin`，**不带会话 Cookie**，
 *   且 URL 只由配置的服务器地址派生（同源 https→wss），杜绝跨域泄露凭证；
 * - **断线退避**：[RealtimeBackoff] 指数退避 + 抖动，连上即复位；
 * - **重连补同步**：记住 lastSequence，重连 `client.resume{after_sequence}`
 *   回放缺口；游标过期（resync_required）交由上层全量刷新；
 * - **生命周期**：[disconnect] 取消会话、心跳与重连循环（退出登录/离开前台）。
 */
class RealtimeClient(
    private val baseUrl: () -> String,
    private val origin: () -> String,
    private val fetchTicket: suspend () -> String,
    private val scope: CoroutineScope,
    private val transport: WsTransport = OkHttpWsTransport(),
    private val jitter: () -> Double = { Math.random() },
) {
    private val _status = MutableStateFlow(RealtimeStatus.IDLE)
    val status: StateFlow<RealtimeStatus> = _status.asStateFlow()

    private val _frames = MutableSharedFlow<WsFrame>(
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val frames: SharedFlow<WsFrame> = _frames.asSharedFlow()

    private var sessionJob: Job? = null
    private var heartbeatJob: Job? = null
    private val attempt = AtomicInteger(0)

    /** 会话纪元：每次开新会话/断开递增，用于丢弃旧会话的迟到回调。 */
    private val sessionEpoch = AtomicInteger(0)

    /** 已观测到的最高事件序列；跨线程（transport 回调线程）读写。 */
    @Volatile
    private var lastSequence: Long? = null

    /** 游标所属的服务器地址：切换服务器即作废旧游标（防跨服务器复用）。 */
    @Volatile
    private var cursorBaseUrl: String? = null

    /** 本会话内已按该游标做过 resync 重试；同游标二次 resync 视为死循环。 */
    @Volatile
    private var resyncRetriedAt: Long? = null

    /** 前台连接；会话存活期间重复调用不建立第二条连接。 */
    fun connect() {
        if (sessionJob?.isActive == true) return
        sessionJob = scope.launch { runLoop() }
    }

    /** 后台断开并停止重连；保留 lastSequence，回前台重连时继续补同步。 */
    fun disconnect() {
        sessionEpoch.incrementAndGet() // 隔离旧会话的迟到回调
        sessionJob?.cancel()
        sessionJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        attempt.set(0)
        _status.value = RealtimeStatus.IDLE
    }

    /**
     * 退出登录/切换账号：断开并**清空游标进度**。跨会话、跨服务器不得
     * 复用旧 lastSequence（PulseApp 单例必须显式 reset）。
     */
    fun reset() {
        disconnect()
        lastSequence = null
        cursorBaseUrl = null
        resyncRetriedAt = null
    }

    /** 测试观测：是否有存活会话任务。 */
    val hasActiveSession: Boolean
        get() = sessionJob?.isActive == true

    private suspend fun runLoop() {
        while (currentCoroutineContext().isActive) {
            try {
                runOnce()
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
                // 会话内 cancel（如 retryable server.error）按正常断线处理
            } catch (e: Exception) {
                // 票据获取失败 / 握手失败 / 网络错误 → 退避后重试
            }
            heartbeatJob?.cancel()
            heartbeatJob = null
            if (!currentCoroutineContext().isActive) break
            _status.value = RealtimeStatus.BACKOFF
            delay(RealtimeBackoff.delayMs(attempt.get(), jitter()))
            attempt.incrementAndGet()
        }
    }

    private suspend fun runOnce() {
        val base = baseUrl()
        // 服务器地址变化 → 旧游标作废，不得跨服务器复用序列。
        if (cursorBaseUrl != base) {
            lastSequence = null
            cursorBaseUrl = base
        }
        resyncRetriedAt = null
        val epoch = sessionEpoch.incrementAndGet()
        val ticket = fetchTicket()
        val url = buildWsUrl(base, ticket)
            ?: throw IllegalArgumentException("服务器地址无法构造 WebSocket URL")
        val originHeader = origin()
        _status.value = RealtimeStatus.CONNECTING
        var session: WsSession? = null
        suspendCancellableCoroutine<Unit> { cont ->
            val listener = object : WsListener {
                override fun onFrame(text: String) {
                    // 纪元校验：断开/重开后旧会话的迟到帧一律丢弃。
                    if (!cont.isActive || epoch != sessionEpoch.get()) return
                    val frame = WsFrameParser.parse(text) ?: return
                    handleFrame(frame, session)
                    _frames.tryEmit(frame)
                }

                override fun onClosed() {
                    if (cont.isActive && epoch == sessionEpoch.get()) cont.resume(Unit)
                }

                override fun onFailure(t: Throwable) {
                    if (!cont.isActive || epoch != sessionEpoch.get()) return
                    // 主动 cancel 的收尾按正常断线处理，交由退避循环重连
                    if (t is CancellationException) cont.resume(Unit)
                    else cont.resumeWithException(t)
                }
            }
            val opened = transport.open(url, originHeader, listener)
            session = opened
            cont.invokeOnCancellation { opened.cancel() }
        }
    }

    private fun handleFrame(frame: WsFrame, session: WsSession?) {
        when (frame) {
            is WsFrame.Connected -> {
                attempt.set(0)
                _status.value = RealtimeStatus.CONNECTED
                // 服务端水位倒退（库恢复/重建）时以水位为准；正常情况从本地
                // 进度补同步缺口，首连则直接跟水位。
                val latest = frame.latestSequence
                val after = minOf(lastSequence ?: latest, latest)
                lastSequence = after
                session?.send(clientResumeFrame(after))
                startHeartbeat(frame.heartbeatSeconds, session)
            }

            is WsFrame.Resumed -> {
                lastSequence = maxOf(lastSequence ?: 0L, frame.throughSequence)
                _status.value = RealtimeStatus.CONNECTED
            }

            is WsFrame.ResyncRequired -> {
                // 服务端发完 resync_required 后直接 return 停流
                // （websocket.go resumeEvents），必须按其 latest_sequence
                // 重新 client.resume 才能恢复推送；上层同时做全量 REST 重同步。
                val latest = frame.latestSequence
                lastSequence = latest
                if (resyncRetriedAt == latest) {
                    // 同一游标再次要求 resync → 潜在死循环，交由退避重连自愈。
                    session?.cancel()
                } else {
                    resyncRetriedAt = latest
                    session?.send(clientResumeFrame(latest))
                }
            }

            is WsFrame.Event -> {
                lastSequence = maxOf(lastSequence ?: 0L, frame.sequence)
            }

            is WsFrame.ServerError -> {
                // invalid_sequence：游标高于当前水位（水位倒退），该 resume 之后
                // 服务端不再推流 → 断开重连，由 Connected 的水位归一自愈。
                if (frame.retryable || frame.code == "invalid_sequence") session?.cancel()
            }

            is WsFrame.Other -> Unit
        }
    }

    private fun startHeartbeat(seconds: Int, session: WsSession?) {
        heartbeatJob?.cancel()
        val intervalMs = seconds.coerceAtLeast(5) * 1000L
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(intervalMs)
                session?.send(clientPingFrame())
            }
        }
    }
}
