package com.fly97.pulse.android.data.realtime

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.coroutines.withTimeoutOrNull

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
 * - **一次性票据认证**：握手只带 `?ticket=` 与 `Origin`，**不带会话 Cookie**；
 * - **弱网死链检测**：配置 `pongTimeoutMs > 0` 或通过 [probeHeartbeat] 探测时，
 *   8 秒未收到 `server.pong` 立即中止会话触发重连；
 * - **切网秒重连**：[reconnectNow] 清零退避立即重建；
 * - **省电外部心跳**：熄屏时可切 [setExternalHeartbeatMode]`(true)`，由 AlarmManager 唤醒发一次 ping；
 * - **重连补同步**：记住并可持久化 lastSequence，重连 `client.resume{after_sequence}` 回放缺口。
 */
class RealtimeClient(
    private val baseUrl: () -> String,
    private val origin: () -> String,
    private val fetchTicket: suspend () -> String,
    private val scope: CoroutineScope,
    private val transport: WsTransport = OkHttpWsTransport(),
    private val jitter: () -> Double = { Math.random() },
    private val pongTimeoutMs: Long = 0L,
    private val loadInitialSequence: () -> Long? = { null },
    private val onSequenceAdvanced: (Long) -> Unit = {},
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

    /** 当前活跃的底层 WS 会话（供外部 AlarmManager 心跳探测使用）。 */
    @Volatile
    private var activeSession: WsSession? = null

    /** 服务端下发的默认心跳间隔（秒）。 */
    @Volatile
    private var serverHeartbeatSeconds: Int = 30

    /** 是否由外部（AlarmManager）驱动心跳；为 true 时关闭协程内部轮询以利 CPU 深睡。 */
    @Volatile
    private var externalHeartbeatMode: Boolean = false

    /** 等待对应 `request_id` 的 `server.pong` 响应。 */
    private val pendingPongs = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    /** 已观测到的最高事件序列；跨线程（transport 回调线程）读写。 */
    @Volatile
    private var lastSequence: Long? = null

    /** 游标所属的服务器地址：切换服务器即作废旧游标（防跨服务器复用）。 */
    @Volatile
    private var cursorBaseUrl: String? = null

    /** 本会话内已按该游标做过 resync 重试；同游标二次 resync 视为死循环。 */
    @Volatile
    private var resyncRetriedAt: Long? = null

    /** 前台或后台连接；会话存活期间重复调用不建立第二条连接。 */
    fun connect() {
        if (sessionJob?.isActive == true) return
        sessionJob = scope.launch { runLoop() }
    }

    /** 网络切换或恢复时调用：清零退避、立即打断等待并重建连接。 */
    fun reconnectNow() {
        val wasRunning = sessionJob?.isActive == true
        if (!wasRunning) {
            attempt.set(0)
            connect()
            return
        }
        // 已处于退避或连接中：直接重开循环立即重连；已连接时先探测或直接重连（切网旧 socket 多半半开）
        disconnect()
        attempt.set(0)
        connect()
    }

    /** 切换心跳驱动模式：熄屏后台保活时设为 true（交由 AlarmManager），亮屏/前台设为 false。 */
    fun setExternalHeartbeatMode(external: Boolean) {
        if (externalHeartbeatMode == external) return
        externalHeartbeatMode = external
        if (external) {
            heartbeatJob?.cancel()
            heartbeatJob = null
        } else if (_status.value == RealtimeStatus.CONNECTED && activeSession != null) {
            startHeartbeat(serverHeartbeatSeconds, activeSession)
        }
    }

    /**
     * 外部心跳探测（供 AlarmManager 唤醒后短持锁调用）：
     * - 未连接时直接触发 [reconnectNow] 并返回 false；
     * - 已连接时发 `client.ping` 并在 [timeoutMs] 内等待匹配的 `server.pong`，
     *   超时或发送失败立刻 `cancel()` 强制重连并返回 false。
     */
    suspend fun probeHeartbeat(timeoutMs: Long = DEFAULT_PONG_TIMEOUT_MS): Boolean {
        val session = activeSession
        if (session == null || _status.value != RealtimeStatus.CONNECTED) {
            reconnectNow()
            return false
        }
        val alive = sendPingAndAwaitPong(session, timeoutMs)
        if (!alive) {
            session.cancel()
        }
        return alive
    }

    /** 后台断开并停止重连；保留 lastSequence，回前台重连时继续补同步。 */
    fun disconnect() {
        sessionEpoch.incrementAndGet()
        activeSession = null
        failPendingPongs()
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
            } catch (_: Exception) {
                // 票据获取失败 / 握手失败 / 网络错误 → 退避后重试
            }
            activeSession = null
            failPendingPongs()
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
        if (cursorBaseUrl != base) {
            lastSequence = loadInitialSequence()
            cursorBaseUrl = base
        } else if (lastSequence == null) {
            lastSequence = loadInitialSequence()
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
                    if (t is CancellationException) cont.resume(Unit)
                    else cont.resumeWithException(t)
                }
            }
            val opened = transport.open(url, originHeader, listener)
            session = opened
            activeSession = opened
            cont.invokeOnCancellation {
                if (activeSession === opened) activeSession = null
                opened.cancel()
            }
        }
    }

    private fun handleFrame(frame: WsFrame, session: WsSession?) {
        when (frame) {
            is WsFrame.Connected -> {
                attempt.set(0)
                serverHeartbeatSeconds = frame.heartbeatSeconds.coerceAtLeast(5)
                _status.value = RealtimeStatus.CONNECTED
                val latest = frame.latestSequence
                val after = minOf(lastSequence ?: latest, latest)
                updateSequence(after)
                session?.send(clientResumeFrame(after))
                if (!externalHeartbeatMode) {
                    startHeartbeat(serverHeartbeatSeconds, session)
                }
            }

            is WsFrame.Resumed -> {
                val next = maxOf(lastSequence ?: 0L, frame.throughSequence)
                updateSequence(next)
                _status.value = RealtimeStatus.CONNECTED
            }

            is WsFrame.ResyncRequired -> {
                val latest = frame.latestSequence
                updateSequence(latest)
                if (resyncRetriedAt == latest) {
                    session?.cancel()
                } else {
                    resyncRetriedAt = latest
                    session?.send(clientResumeFrame(latest))
                }
            }

            is WsFrame.Event -> {
                val next = maxOf(lastSequence ?: 0L, frame.sequence)
                updateSequence(next)
            }

            is WsFrame.Pong -> {
                if (frame.requestId.isNotEmpty()) {
                    pendingPongs.remove(frame.requestId)?.complete(Unit)
                } else {
                    // 无 requestId 时放行全部等待中的 pong
                    pendingPongs.keys.toList().forEach { key ->
                        pendingPongs.remove(key)?.complete(Unit)
                    }
                }
            }

            is WsFrame.ServerError -> {
                if (frame.retryable || frame.code == "invalid_sequence") session?.cancel()
            }

            is WsFrame.Other -> Unit
        }
    }

    private fun updateSequence(seq: Long) {
        lastSequence = seq
        runCatching { onSequenceAdvanced(seq) }
    }

    private fun startHeartbeat(seconds: Int, session: WsSession?) {
        heartbeatJob?.cancel()
        if (session == null || externalHeartbeatMode) return
        val intervalMs = seconds.coerceAtLeast(5) * 1000L
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(intervalMs)
                if (externalHeartbeatMode) break
                if (pongTimeoutMs > 0L) {
                    val ok = sendPingAndAwaitPong(session, pongTimeoutMs)
                    if (!ok) {
                        session.cancel()
                        break
                    }
                } else {
                    if (!session.send(clientPingFrame())) {
                        session.cancel()
                        break
                    }
                }
            }
        }
    }

    private suspend fun sendPingAndAwaitPong(session: WsSession, timeoutMs: Long): Boolean {
        val reqId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<Unit>()
        pendingPongs[reqId] = deferred
        return try {
            if (!session.send(clientPingFrame(reqId))) {
                false
            } else {
                withTimeoutOrNull(timeoutMs) { deferred.await() } != null
            }
        } finally {
            pendingPongs.remove(reqId)
        }
    }

    private fun failPendingPongs() {
        pendingPongs.keys.toList().forEach { key ->
            pendingPongs.remove(key)?.cancel()
        }
    }

    companion object {
        const val DEFAULT_PONG_TIMEOUT_MS = 8_000L
    }
}
