package com.fly97.pulse.android.data.realtime

import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RealtimeClientTest {

    private class FakeSession(
        val url: String,
        val origin: String,
        val listener: WsListener,
    ) : WsSession {
        val sent = mutableListOf<String>()
        var cancelled = false

        override fun send(text: String): Boolean {
            sent += text
            return true
        }

        override fun cancel() {
            cancelled = true
            listener.onFailure(CancellationException("cancelled"))
        }
    }

    private class FakeTransport : WsTransport {
        val sessions = mutableListOf<FakeSession>()

        override fun open(url: String, origin: String, listener: WsListener): WsSession =
            FakeSession(url, origin, listener).also { sessions += it }
    }

    private fun TestScope.newClient(transport: FakeTransport): RealtimeClient =
        RealtimeClient(
            baseUrl = { "https://pulse.example.com" },
            origin = { "https://pulse.example.com" },
            fetchTicket = { "wst_test_ticket" },
            scope = this,
            transport = transport,
            jitter = { 0.5 }, // 抖动系数 1.0 → 退避精确 1s、2s…
        )

    private fun connectedFrame(latest: Long): String =
        """{"type":"server.connected","data":{"connection_id":"c1","heartbeat_interval_seconds":30,"server_time":"2026-01-01T00:00:00Z","latest_sequence":$latest}}"""

    private fun eventFrame(type: String, sequence: Long): String =
        """{"id":"11111111-1111-1111-1111-111111111111","type":"$type","version":1,"occurred_at":"2026-01-01T00:00:01Z","sequence":$sequence,"aggregate":{"type":"message","id":"11111111-1111-1111-1111-111111111111"},"data":{}}"""

    @Test
    fun `connect is idempotent while a session is alive`() = runTest {
        val transport = FakeTransport()
        val client = newClient(transport)
        try {
            client.connect()
            runCurrent()
            client.connect()
            runCurrent()
            client.connect()
            runCurrent()
            assertEquals("存活会话期间重复 connect 不得建立第二条连接", 1, transport.sessions.size)
            assertEquals(RealtimeStatus.CONNECTING, client.status.value)
        } finally {
            client.disconnect()
        }
    }

    @Test
    fun `first resume uses server watermark reconnect resumes from last sequence`() = runTest {
        val transport = FakeTransport()
        val client = newClient(transport)
        try {
            client.connect()
            runCurrent()
            val first = transport.sessions[0]

            first.listener.onFrame(connectedFrame(5))
            assertEquals(RealtimeStatus.CONNECTED, client.status.value)
            assertTrue(
                "首连应从服务端水位起: ${first.sent}",
                first.sent.any { it.contains("client.resume") && it.contains("\"after_sequence\":5") },
            )

            first.listener.onFrame(eventFrame("message.created", 9))
            first.listener.onFrame(eventFrame("message.read", 10))
            first.listener.onClosed() // 断线
            runCurrent() // 关闭回调的续体在此恢复，进入退避
            assertEquals(RealtimeStatus.BACKOFF, client.status.value)

            advanceTimeBy(1_001)
            runCurrent()
            assertEquals("退避到期应重连", 2, transport.sessions.size)
            val second = transport.sessions[1]
            second.listener.onFrame(connectedFrame(50)) // 服务端水位已到 50
            assertTrue(
                "重连必须从 lastSequence=10 补同步，而非水位 50: ${second.sent}",
                second.sent.any { it.contains("client.resume") && it.contains("\"after_sequence\":10") },
            )
        } finally {
            client.disconnect()
        }
    }

    @Test
    fun `failures back off exponentially and disconnect stops reconnection`() = runTest {
        val transport = FakeTransport()
        val client = newClient(transport)
        try {
            client.connect()
            runCurrent()
            transport.sessions[0].listener.onFailure(IOException("boom"))

            advanceTimeBy(999)
            runCurrent()
            assertEquals("未到退避时间不应重连", 1, transport.sessions.size)

            advanceTimeBy(2)
            runCurrent()
            assertEquals("退避（1s）到期后应重连", 2, transport.sessions.size)

            transport.sessions[1].listener.onFailure(IOException("boom"))
            advanceTimeBy(1_999)
            runCurrent()
            assertEquals("第二次退避为 2s，1999ms 时不应重连", 2, transport.sessions.size)
            advanceTimeBy(2)
            runCurrent()
            assertEquals("第二次退避（2s）到期后应重连", 3, transport.sessions.size)

            client.disconnect()
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals("断开后不得再重连", 3, transport.sessions.size)
            assertEquals(RealtimeStatus.IDLE, client.status.value)
        } finally {
            client.disconnect()
        }
    }

    @Test
    fun `retryable server error ends the session and schedules reconnect`() = runTest {
        val transport = FakeTransport()
        val client = newClient(transport)
        try {
            client.connect()
            runCurrent()
            val session = transport.sessions[0]
            session.listener.onFrame(
                """{"type":"server.error","data":{"code":"storage_error","message":"boom","retryable":true}}""",
            )
            assertTrue("retryable 错误应中止会话进入退避", session.cancelled)
            advanceTimeBy(1_001)
            runCurrent()
            assertEquals(2, transport.sessions.size)
        } finally {
            client.disconnect()
        }
    }

    @Test
    fun `frames are emitted and resync advances the resume cursor`() = runTest {
        val transport = FakeTransport()
        val client = newClient(transport)
        val received = mutableListOf<WsFrame>()
        val collector = launch { client.frames.collect { received += it } }
        try {
            client.connect()
            runCurrent()
            val session = transport.sessions[0]

            session.listener.onFrame(connectedFrame(1))
            session.listener.onFrame(
                """{"type":"server.resync_required","data":{"reason":"cursor_expired","requested_after_sequence":1,"oldest_available_sequence":90,"latest_sequence":100}}""",
            )
            session.listener.onFrame(eventFrame("message.created", 101))
            runCurrent()

            assertTrue(received.any { it is WsFrame.ResyncRequired && it.latestSequence == 100L })
            assertTrue(received.any { it is WsFrame.Event && it.sequence == 101L && it.type == "message.created" })

            // resync 推进水位 + 事件推进水位 → 重连从 101 补同步
            session.listener.onClosed()
            advanceTimeBy(1_001)
            runCurrent()
            transport.sessions[1].listener.onFrame(connectedFrame(200))
            assertTrue(
                transport.sessions[1].sent.any { it.contains("\"after_sequence\":101") },
            )
        } finally {
            client.disconnect()
            collector.cancel()
        }
    }

    @Test
    fun `resync required re-resumes in same session and events keep flowing`() = runTest {
        val transport = FakeTransport()
        val client = newClient(transport)
        val received = mutableListOf<WsFrame>()
        val collector = launch { client.frames.collect { received += it } }
        try {
            client.connect()
            runCurrent()
            val session = transport.sessions[0]
            session.listener.onFrame(connectedFrame(1))

            // 服务端发完 resync_required 即停流（websocket.go 直接 return），
            // 客户端必须按 latest_sequence 重新 resume 才能恢复推送。
            session.listener.onFrame(
                """{"type":"server.resync_required","data":{"reason":"cursor_expired","requested_after_sequence":1,"oldest_available_sequence":90,"latest_sequence":100}}""",
            )
            assertTrue(
                "resync 后应立即在同一会话内重新 resume: ${session.sent}",
                session.sent.any { it.contains("client.resume") && it.contains("\"after_sequence\":100") },
            )
            assertEquals("不得因 resync 断开重连", 1, transport.sessions.size)

            // 模拟服务端恢复：resumed → 实时事件继续到达（流不再停死）
            session.listener.onFrame(
                """{"type":"server.resumed","request_id":"r1","data":{"after_sequence":100,"through_sequence":100,"latest_sequence":100,"has_more":false}}""",
            )
            session.listener.onFrame(eventFrame("message.created", 101))
            runCurrent()
            assertTrue(
                "恢复后必须继续收到事件",
                received.any { it is WsFrame.Event && it.sequence == 101L },
            )
            assertEquals(1, transport.sessions.size)
        } finally {
            client.disconnect()
            collector.cancel()
        }
    }

    @Test
    fun `repeated resync at same cursor cancels the session to break the loop`() = runTest {
        val transport = FakeTransport()
        val client = newClient(transport)
        try {
            client.connect()
            runCurrent()
            val session = transport.sessions[0]
            session.listener.onFrame(connectedFrame(1))
            val resync = """{"type":"server.resync_required","data":{"reason":"cursor_expired","requested_after_sequence":1,"oldest_available_sequence":90,"latest_sequence":100}}"""
            session.listener.onFrame(resync)
            assertTrue(session.sent.any { it.contains("\"after_sequence\":100") })
            // 同一游标再次要求 resync → 潜在死循环，中止会话交由退避重连自愈
            session.listener.onFrame(resync)
            assertTrue("同游标二次 resync 应取消会话", session.cancelled)
            advanceTimeBy(1_001)
            runCurrent()
            assertEquals("退避后应重连", 2, transport.sessions.size)
        } finally {
            client.disconnect()
        }
    }

    @Test
    fun `server watermark regression resets the resume cursor`() = runTest {
        val transport = FakeTransport()
        val client = newClient(transport)
        try {
            client.connect()
            runCurrent()
            val first = transport.sessions[0]
            first.listener.onFrame(connectedFrame(100))
            first.listener.onFrame(eventFrame("message.created", 105))
            first.listener.onClosed()
            advanceTimeBy(1_001)
            runCurrent()

            // 服务端水位回退（如库恢复）到 50 → 必须以水位为准，不得发 105
            transport.sessions[1].listener.onFrame(connectedFrame(50))
            assertTrue(
                "水位倒退后应从服务端水位 resume: ${transport.sessions[1].sent}",
                transport.sessions[1].sent.any { it.contains("\"after_sequence\":50") },
            )
        } finally {
            client.disconnect()
        }
    }

    @Test
    fun `invalid_sequence error reconnects instead of stalling`() = runTest {
        val transport = FakeTransport()
        val client = newClient(transport)
        try {
            client.connect()
            runCurrent()
            val session = transport.sessions[0]
            // 本地进度100，但服务端真实水位已回退到 50 → resume(100) 触发
            // invalid_sequence，该 resume 之后服务端不再推流，必须重连自愈
            session.listener.onFrame(connectedFrame(100))
            session.listener.onFrame(
                """{"type":"server.error","data":{"code":"invalid_sequence","message":"after_sequence is newer than the current high watermark","retryable":false}}""",
            )
            assertTrue("invalid_sequence 应中止会话", session.cancelled)
            advanceTimeBy(1_001)
            runCurrent()
            assertEquals(2, transport.sessions.size)
            transport.sessions[1].listener.onFrame(connectedFrame(50))
            assertTrue(transport.sessions[1].sent.any { it.contains("\"after_sequence\":50") })
        } finally {
            client.disconnect()
        }
    }

    @Test
    fun `stale callbacks after disconnect are ignored and do not reconnect`() = runTest {
        val transport = FakeTransport()
        val client = newClient(transport)
        val received = mutableListOf<WsFrame>()
        val collector = launch { client.frames.collect { received += it } }
        try {
            client.connect()
            runCurrent()
            val session = transport.sessions[0]
            session.listener.onFrame(connectedFrame(1))
            runCurrent()
            received.clear()

            client.disconnect() // 退出/离开前台
            // 旧会话的迟到回调：不得推进状态、不得发射帧、不得重连
            session.listener.onFrame(connectedFrame(999))
            session.listener.onFrame(eventFrame("message.created", 999))
            session.listener.onClosed()
            runCurrent()
            assertTrue("断开后的旧回调必须被隔离", received.isEmpty())
            assertEquals(RealtimeStatus.IDLE, client.status.value)
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals("断开后不得重连", 1, transport.sessions.size)
        } finally {
            client.disconnect()
            collector.cancel()
        }
    }

    @Test
    fun `switching server url discards the old cursor`() = runTest {
        var base = "https://a.example.com"
        val transport = FakeTransport()
        val client = RealtimeClient(
            baseUrl = { base },
            origin = { base },
            fetchTicket = { "wst_test_ticket" },
            scope = this,
            transport = transport,
            jitter = { 0.5 },
        )
        try {
            client.connect()
            runCurrent()
            transport.sessions[0].listener.onFrame(connectedFrame(10))
            transport.sessions[0].listener.onFrame(eventFrame("message.created", 42))
            transport.sessions[0].listener.onClosed()
            advanceTimeBy(1_001)
            runCurrent()

            base = "https://b.example.com" // 切换服务器
            transport.sessions[1].listener.onFrame(connectedFrame(3))
            assertTrue(
                "切换服务器后不得复用旧游标 42",
                transport.sessions[1].sent.any { it.contains("\"after_sequence\":3") },
            )
        } finally {
            client.disconnect()
        }
    }

    @Test
    fun `background disconnect keeps progress while reset clears it`() = runTest {
        val transport = FakeTransport()
        val client = newClient(transport)
        try {
            client.connect()
            runCurrent()
            transport.sessions[0].listener.onFrame(connectedFrame(10))
            transport.sessions[0].listener.onFrame(eventFrame("message.created", 42))

            // 后台断开 → 进度保留，回前台从 42 续传
            client.disconnect()
            client.connect()
            runCurrent()
            transport.sessions[1].listener.onFrame(connectedFrame(50))
            assertTrue(
                "后台重连应保留进度: ${transport.sessions[1].sent}",
                transport.sessions[1].sent.any { it.contains("\"after_sequence\":42") },
            )

            // 退出登录 reset → 进度清零，从新水位起
            client.reset()
            client.connect()
            runCurrent()
            transport.sessions[2].listener.onFrame(connectedFrame(5))
            assertTrue(
                "reset 后不得复用旧进度",
                transport.sessions[2].sent.any { it.contains("\"after_sequence\":5") },
            )
        } finally {
            client.disconnect()
        }
    }
}
