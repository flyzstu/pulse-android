package com.fly97.pulse.android.data.push

import com.fly97.pulse.android.data.api.PulseApi
import com.fly97.pulse.android.data.api.PulseHttpException
import com.fly97.pulse.android.data.realtime.RealtimeClient
import com.fly97.pulse.android.data.realtime.RealtimeStatus
import com.fly97.pulse.android.data.realtime.WsFrame
import com.fly97.pulse.android.data.realtime.WsFrameParser
import com.fly97.pulse.android.data.realtime.WsListener
import com.fly97.pulse.android.data.realtime.WsSession
import com.fly97.pulse.android.data.realtime.WsTransport
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FallbackPushTest {

    private class FakeSession(val listener: WsListener) : WsSession {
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
            FakeSession(listener).also { sessions += it }
    }

    @Test
    fun `parses server pong and embedded message in message created event`() {
        val pong = WsFrameParser.parse("""{"type":"server.pong","request_id":"req-42","data":{"server_time":"2026-12-25T00:00:00Z"}}""")
        assertEquals(WsFrame.Pong("req-42"), pong)

        val ev = WsFrameParser.parse(
            """{"id":"ev-1","type":"message.created","version":1,"sequence":88,"data":{"message":{"id":"11111111-1111-1111-1111-111111111111","title":"Alert","body":"CPU high","channel":"ops","priority":"high","status":"unread"}}}""",
        ) as WsFrame.Event
        assertEquals(88L, ev.sequence)
        assertNotNull(ev.message)
        assertEquals("Alert", ev.message!!.title)
        assertEquals("high", ev.message!!.priority)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `pong timeout cancels dead socket and reconnectNow interrupts backoff`() = runTest {
        val transport = FakeTransport()
        val client = RealtimeClient(
            baseUrl = { "https://pulse.example.com" },
            origin = { "https://pulse.example.com" },
            fetchTicket = { "wst_1" },
            scope = this,
            transport = transport,
            jitter = { 0.5 },
            pongTimeoutMs = 8_000L,
        )
        try {
            client.connect()
            runCurrent()
            val first = transport.sessions[0]
            first.listener.onFrame(
                """{"type":"server.connected","data":{"connection_id":"c1","heartbeat_interval_seconds":10,"server_time":"2026-12-25T00:00:00Z","latest_sequence":1}}""",
            )
            assertEquals(RealtimeStatus.CONNECTED, client.status.value)

            // 10s 发 ping，8s 无 pong → 应自动中止死链
            advanceTimeBy(10_000)
            runCurrent()
            assertTrue(first.sent.any { it.contains("client.ping") })
            assertFalse(first.cancelled)

            advanceTimeBy(8_001)
            runCurrent()
            assertTrue("ping 超时 8s 未回 pong 必须强制断开", first.cancelled)

            // 进入退避后，切网 reconnectNow() 必须立刻打断退避建连
            advanceTimeBy(1_001)
            runCurrent()
            val second = transport.sessions[1]
            second.listener.onFailure(IOException("network lost"))
            runCurrent()
            assertEquals(RealtimeStatus.BACKOFF, client.status.value)

            client.reconnectNow()
            runCurrent()
            assertEquals("reconnectNow 应立即建立新会话而非等待退避", 3, transport.sessions.size)
        } finally {
            client.disconnect()
        }
    }

    @Test
    fun `fetchEvents parses event page and surfaces 410 cursor expired`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val tok = "sess_ev"
            val api = PulseApi(
                baseUrl = { baseUrl },
                credentials = { PulseApi.Credentials(tok, PulseApi.deriveCsrfToken(tok), PulseApi.originOf(baseUrl)) },
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"data":[{"id":"e1","type":"message.created","sequence":12,"data":{"message":{"id":"m1","title":"Hi","status":"unread"}}}],"meta":{"has_more":false,"latest_sequence":12,"through_sequence":12}}"""),
            )
            val page = api.fetchEvents(afterSequence = 10L, limit = 50)
            assertEquals(1, page.events.size)
            assertEquals(12L, page.throughSequence)
            val req = server.takeRequest()
            assertEquals("/api/v1/events?after_sequence=10&limit=50", req.path)

            server.enqueue(
                MockResponse()
                    .setResponseCode(410)
                    .setBody("""{"error":{"code":"cursor_expired","message":"expired"}}"""),
            )
            try {
                api.fetchEvents(afterSequence = 1L)
                fail("410 应抛 PulseHttpException")
            } catch (e: PulseHttpException) {
                assertEquals(410, e.status)
                assertEquals("cursor_expired", e.code)
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `manifest declares PushSyncService with remoteMessaging and BootReceiver`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING"))
        assertTrue(manifest.contains("""android:name=".data.push.PushSyncService""""))
        assertTrue(manifest.contains("""android:foregroundServiceType="remoteMessaging""""))
        assertTrue(manifest.contains("""android:name=".data.push.BootReceiver""""))
    }
}
