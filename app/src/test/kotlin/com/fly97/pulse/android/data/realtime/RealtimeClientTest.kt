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
}
