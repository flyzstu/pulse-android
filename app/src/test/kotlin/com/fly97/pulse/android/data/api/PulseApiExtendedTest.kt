package com.fly97.pulse.android.data.api

import com.fly97.pulse.android.data.model.CreateChannelRequest
import com.fly97.pulse.android.data.model.QuietHours
import com.fly97.pulse.android.data.model.UpdateSettingsRequest
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PulseApiExtendedTest {

    private lateinit var server: MockWebServer
    private lateinit var api: PulseApi
    private lateinit var baseUrl: String

    private val token = "sess_ext_token"
    private val csrf = PulseApi.deriveCsrfToken(token)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
        api = PulseApi(
            baseUrl = { baseUrl },
            credentials = { PulseApi.Credentials(token, csrf, PulseApi.originOf(baseUrl)) },
        )
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun enqueue(body: String, code: Int = 200) {
        server.enqueue(
            MockResponse()
                .setResponseCode(code)
                .setHeader("Content-Type", "application/json")
                .setBody(body),
        )
    }

    @Test
    fun `fetchMessages sends starred channel and priority query params`() = runBlocking {
        enqueue("""{"data":[],"meta":{"has_more":false}}""")
        api.fetchMessages(starred = true, channel = "alerts", priority = "critical")
        val req = server.takeRequest()
        assertEquals("GET", req.method)
        val url = req.requestUrl!!
        assertEquals("/api/v1/messages", url.encodedPath)
        assertEquals("true", url.queryParameter("starred"))
        assertEquals("alerts", url.queryParameter("channel"))
        assertEquals("critical", url.queryParameter("priority"))
    }

    @Test
    fun `fetchReplies and createReply carry CSRF and parse responses`() = runBlocking {
        enqueue(
            """{"data":[{"id":"r1","message_id":"m1","author_kind":"agent","author_label":"bot","body":"hi","created_at":"2026-12-25T00:00:00Z"}],"meta":{"has_more":false}}""",
        )
        val page = api.fetchReplies("m1")
        assertEquals(1, page.replies.size)
        assertEquals("agent", page.replies[0].author_kind)
        assertEquals("/api/v1/messages/m1/replies", server.takeRequest().path)

        enqueue(
            """{"data":{"id":"r2","message_id":"m1","author_kind":"user","author_label":"me","body":"ok","created_at":"2026-12-25T00:01:00Z"}}""",
            code = 201,
        )
        val created = api.createReply("m1", "ok")
        assertEquals("r2", created.id)
        val postReq = server.takeRequest()
        assertEquals("POST", postReq.method)
        assertEquals(csrf, postReq.getHeader(PulseApi.CSRF_HEADER))
        assertEquals(PulseApi.originOf(baseUrl), postReq.getHeader("Origin"))
    }

    @Test
    fun `channels devices and settings endpoints roundtrip cleanly`() = runBlocking {
        enqueue("""{"data":[{"id":"c1","slug":"alerts","name":"Alerts","push_enabled":true,"push_scope":"all","token_count":1,"destination_count":0}]}""")
        val channels = api.fetchChannels()
        assertEquals(1, channels.size)
        assertEquals("alerts", channels[0].slug)
        assertEquals("/api/v1/channels", server.takeRequest().path)

        enqueue("""{"data":{"channel":{"id":"c2","slug":"ops","name":"Ops"},"destinations":[]}}""", code = 201)
        val detail = api.createChannel(CreateChannelRequest(slug = "ops", name = "Ops"))
        assertEquals("ops", detail.channel.slug)
        assertEquals("POST", server.takeRequest().method)

        enqueue("""{"data":[{"id":"d1","name":"Pixel","platform":"android","fcm_enabled":true,"min_priority":"normal"}]}""")
        val devices = api.fetchDevices()
        assertEquals(1, devices.size)
        assertTrue(devices[0].fcm_enabled)
        assertEquals("/api/v1/devices", server.takeRequest().path)

        enqueue("""{"data":{"theme":"dark","default_channel":"alerts","push_enabled":true,"quiet_hours":{"enabled":true,"start":"23:00","end":"07:00","timezone":"Asia/Shanghai"}}}""")
        val updated = api.updateSettings(
            UpdateSettingsRequest(
                theme = "dark",
                quiet_hours = QuietHours(enabled = true, start = "23:00", end = "07:00", timezone = "Asia/Shanghai"),
            ),
        )
        assertEquals("dark", updated.theme)
        assertTrue(updated.quiet_hours?.enabled == true)
        val patchReq = server.takeRequest()
        assertEquals("PATCH", patchReq.method)
        assertEquals("/api/v1/settings", patchReq.path)
        assertEquals(csrf, patchReq.getHeader(PulseApi.CSRF_HEADER))
    }
}
