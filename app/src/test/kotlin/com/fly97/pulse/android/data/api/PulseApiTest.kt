package com.fly97.pulse.android.data.api

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * PulseApi 单元测试：对照 pulse-server 契约，用 MockWebServer 断言
 * 方法、路径、查询参数、Cookie/X-CSRF-Token/Origin 头与错误映射。
 */
class PulseApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: PulseApi
    private lateinit var baseUrl: String

    private val token = "sess_test_token"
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

    private fun anonymousApi(): PulseApi =
        PulseApi(baseUrl = { baseUrl }, credentials = { null })

    @Test
    fun `authInfo is readable without credentials and tolerates unknown fields`() = runBlocking {
        enqueue("""{"data":{"mode":"oidc","login_url":"/api/v1/auth/login","extra":1}}""")
        val info = anonymousApi().authInfo()
        assertEquals("oidc", info.mode)
        assertEquals("/api/v1/auth/login", info.login_url)

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/api/v1/auth/info", req.path)
        assertNull("公开端点不应携带会话 Cookie", req.getHeader("Cookie"))
    }

    @Test
    fun `verifySession returns true on 200`() = runBlocking {
        enqueue("""{"data":{"authenticated":true,"mode":"single"}}""")
        assertTrue(api.verifySession())
        val req = server.takeRequest()
        assertEquals("/api/v1/session", req.path)
        assertEquals("pulse_session=$token; pulse_csrf=$csrf", req.getHeader("Cookie"))
    }

    @Test
    fun `verifySession returns false on 401`() = runBlocking {
        enqueue(
            """{"error":{"code":"unauthorized","message":"unauthorized","request_id":"r1"}}""",
            code = 401,
        )
        assertFalse(api.verifySession())
    }

    @Test
    fun `verifySession throws on 500`() = runBlocking {
        enqueue(
            """{"error":{"code":"internal_error","message":"boom","request_id":"r5"}}""",
            code = 500,
        )
        try {
            api.verifySession()
            fail("500 应抛出 PulseHttpException")
        } catch (e: PulseHttpException) {
            assertEquals(500, e.status)
            assertEquals("internal_error", e.code)
            assertEquals("r5", e.requestId)
        }
    }

    @Test
    fun `fetchMessages sends only contract query params and decodes page`() = runBlocking {
        enqueue(
            """
            {"data":[{"id":"m1","title":"标题","status":"unread","priority":"high",
              "channel":"web","created_at":"2026-12-23T10:00:00Z",
              "source":{"id":"s1","name":"测试源"}}],
             "meta":{"has_more":true,"next_cursor":"cur1"}}
            """.trimIndent(),
        )
        val page = api.fetchMessages(status = "unread", cursor = "c0", query = "hello world")
        assertEquals(1, page.messages.size)
        assertEquals("m1", page.messages[0].id)
        assertEquals("测试源", page.messages[0].source?.name)
        assertTrue(page.hasMore)
        assertEquals("cur1", page.nextCursor)

        val url = server.takeRequest().requestUrl!!
        assertEquals("30", url.queryParameter("limit"))
        assertEquals("c0", url.queryParameter("cursor"))
        assertEquals("unread", url.queryParameter("status"))
        assertEquals("hello world", url.queryParameter("q"))
        // 禁止发送契约之外的过滤参数（服务端会 400 invalid_query）
        assertNull(url.queryParameter("priority"))
        assertNull(url.queryParameter("channel"))
        assertNull(url.queryParameter("starred"))
        assertNull(url.queryParameter("created_after"))
        assertNull(url.queryParameter("created_before"))
    }

    @Test
    fun `updateMessage sends PATCH with cookie csrf and origin`() = runBlocking {
        enqueue("""{"data":{"id":"m1","title":"T","status":"read","created_at":"2026-12-23T10:00:00Z"}}""")
        val updated = api.updateMessage("m1", status = "read")
        assertEquals("read", updated.status)

        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/api/v1/messages/m1", req.path)
        assertEquals("pulse_session=$token; pulse_csrf=$csrf", req.getHeader("Cookie"))
        assertEquals(csrf, req.getHeader("X-CSRF-Token"))
        assertEquals(PulseApi.originOf(baseUrl), req.getHeader("Origin"))
        // encodeDefaults=false：只发送显式字段
        assertEquals("""{"status":"read"}""", req.body.readUtf8())
    }

    @Test
    fun `updateMessage with starred only encodes starred`() = runBlocking {
        enqueue("""{"data":{"id":"m1","title":"T","starred":true,"created_at":"2026-12-23T10:00:00Z"}}""")
        api.updateMessage("m1", starred = true)
        assertEquals("""{"starred":true}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun `updateMessage without fields fails fast`() {
        try {
            runBlocking { api.updateMessage("m1") }
            fail("缺少字段应抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("PATCH"))
        }
    }

    @Test
    fun `deleteMessage issues DELETE on message path`() = runBlocking {
        enqueue("", code = 204)
        api.deleteMessage("m9")
        val req = server.takeRequest()
        assertEquals("DELETE", req.method)
        assertEquals("/api/v1/messages/m9", req.path)
        assertEquals(csrf, req.getHeader("X-CSRF-Token"))
        assertEquals(PulseApi.originOf(baseUrl), req.getHeader("Origin"))
    }

    @Test
    fun `markAllRead posts empty object and returns count`() = runBlocking {
        enqueue("""{"data":{"updated":3}}""")
        assertEquals(3, api.markAllRead())
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/messages/mark-all-read", req.path)
        assertEquals("{}", req.body.readUtf8())
    }

    @Test
    fun `fetchStats decodes counters`() = runBlocking {
        enqueue("""{"data":{"unread":2,"total":9,"archived":4,"critical_unread":1}}""")
        val stats = api.fetchStats()
        assertEquals(2, stats.unread)
        assertEquals(9, stats.total)
        assertEquals(4, stats.archived)
        assertEquals(1, stats.critical_unread)
        assertEquals("GET", server.takeRequest().method)
    }

    @Test
    fun `logout issues DELETE on session`() = runBlocking {
        enqueue("", code = 204)
        api.logout()
        val req = server.takeRequest()
        assertEquals("DELETE", req.method)
        assertEquals("/api/v1/session", req.path)
    }

    @Test
    fun `http 401 maps to PulseHttpException with contract code`() = runBlocking {
        enqueue(
            """{"error":{"code":"unauthorized","message":"unauthorized","request_id":"r9"}}""",
            code = 401,
        )
        try {
            api.fetchMessage("m1")
            fail("401 应抛出 PulseHttpException")
        } catch (e: PulseHttpException) {
            assertEquals(401, e.status)
            assertEquals("unauthorized", e.code)
            assertEquals("r9", e.requestId)
        }
    }

    @Test
    fun `http 400 csrf_failed keeps code`() = runBlocking {
        enqueue(
            """{"error":{"code":"csrf_failed","message":"origin mismatch","request_id":"r2"}}""",
            code = 400,
        )
        try {
            api.markAllRead()
            fail("400 应抛出 PulseHttpException")
        } catch (e: PulseHttpException) {
            assertEquals(400, e.status)
            assertEquals("csrf_failed", e.code)
        }
    }

    @Test
    fun `io failure maps to PulseNetworkException`() {
        runCatching { server.shutdown() }
        try {
            runBlocking { api.fetchStats() }
            fail("连接失败应抛出 PulseNetworkException")
        } catch (e: PulseNetworkException) {
            assertTrue(e.cause is java.io.IOException)
        }
    }

    @Test
    fun `request without credentials fails fast with 401`() {
        try {
            runBlocking { anonymousApi().fetchStats() }
            fail("未登录请求应抛出 PulseHttpException")
        } catch (e: PulseHttpException) {
            assertEquals(401, e.status)
            assertEquals("unauthorized", e.code)
        }
    }

    @Test
    fun `redirects are rejected and never followed`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", "$baseUrl/api/v1/messages"),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
        try {
            api.fetchMessages()
            fail("3xx 应抛出 PulseHttpException")
        } catch (e: PulseHttpException) {
            assertEquals(302, e.status)
            assertEquals("redirect_blocked", e.code)
        }
        assertEquals("禁用跟随：不应发出第二次请求", 1, server.requestCount)
    }

    @Test
    fun `verifySession rejects redirect`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(301).addHeader("Location", "https://evil.example/"),
        )
        try {
            api.verifySession()
            fail("会话校验不应跟随重定向")
        } catch (e: PulseHttpException) {
            assertEquals("redirect_blocked", e.code)
        }
    }

    @Test
    fun `verifySession rejects 200 HTML`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("<html><body>login page</body></html>"),
        )
        try {
            api.verifySession()
            fail("200 HTML 不应视为已登录")
        } catch (e: PulseProtocolException) {
            assertTrue(e.message!!.contains("JSON"))
        }
    }

    @Test
    fun `verifySession requires data authenticated true`() = runBlocking {
        enqueue("""{"data":{"authenticated":false,"mode":"single"}}""")
        assertFalse("authenticated=false 应返回 false", api.verifySession())
        enqueue("""{"data":{"mode":"single"}}""")
        assertFalse("缺少 authenticated 字段应按 false 处理", api.verifySession())
        enqueue("""{"data":{"authenticated":true,"mode":"single"}}""")
        assertTrue(api.verifySession())
    }

    @Test
    fun `verifySession with explicit token works without stored session`() = runBlocking {
        enqueue("""{"data":{"authenticated":true,"mode":"single"}}""")
        assertTrue(anonymousApi().verifySession("raw_pending_token"))
        val req = server.takeRequest()
        assertEquals(
            "pulse_session=raw_pending_token; pulse_csrf=${PulseApi.deriveCsrfToken("raw_pending_token")}",
            req.getHeader("Cookie"),
        )
    }

    @Test
    fun `messages 200 HTML raises protocol error`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("<html>oops</html>"),
        )
        try {
            api.fetchMessages()
            fail("200 HTML 应抛出 PulseProtocolException")
        } catch (e: PulseProtocolException) {
            assertTrue(e.message!!.contains("JSON"))
        }
    }

    @Test
    fun `registerDevice posts session csrf origin with fcm token`() = runBlocking {
        enqueue(
            """{"data":{"id":"dev-1","installation_id":"inst-12345678","name":"Pulse Android","platform":"android","enabled":true,"min_priority":"low","fcm_enabled":true}}""",
        )
        val device = api.registerDevice("inst-12345678", "android", "Pulse Android", "tok-abcdef123456")
        assertEquals("dev-1", device.id)
        assertTrue(device.fcm_enabled)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/devices", req.path)
        assertEquals("pulse_session=$token; pulse_csrf=$csrf", req.getHeader("Cookie"))
        assertEquals(csrf, req.getHeader("X-CSRF-Token"))
        assertEquals(PulseApi.originOf(baseUrl), req.getHeader("Origin"))
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"installation_id\":\"inst-12345678\""))
        assertTrue(body.contains("\"platform\":\"android\""))
        assertTrue(body.contains("\"fcm_token\":\"tok-abcdef123456\""))
        assertFalse(body.contains("fcm_token\":null"))
    }

    @Test
    fun `registerDevice omits fcm token when not provided`() = runBlocking {
        enqueue("""{"data":{"id":"dev-2","installation_id":"inst-12345678","fcm_enabled":false}}""")
        val device = api.registerDevice("inst-12345678", "android", "Pulse Android")
        assertFalse(device.fcm_enabled)
        val body = server.takeRequest().body.readUtf8()
        assertFalse(body.contains("fcm_token"))
    }

    @Test
    fun `unregisterFcm deletes device token with session headers`() = runBlocking {
        enqueue("""{"data":{"id":"dev-1","fcm_enabled":false}}""")
        api.unregisterFcm("dev-1")
        val req = server.takeRequest()
        assertEquals("DELETE", req.method)
        assertEquals("/api/v1/devices/dev-1/fcm", req.path)
        assertEquals("pulse_session=$token; pulse_csrf=$csrf", req.getHeader("Cookie"))
        assertEquals(csrf, req.getHeader("X-CSRF-Token"))
        assertEquals(PulseApi.originOf(baseUrl), req.getHeader("Origin"))
    }

    @Test
    fun `wsTicket posts with session csrf origin and parses`() = runBlocking {
        enqueue("""{"data":{"ticket":"wst_abc123","expires_at":"2026-12-24T00:01:00Z"}}""")
        val ticket = api.wsTicket()
        assertEquals("wst_abc123", ticket.ticket)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/ws-ticket", req.path)
        assertEquals("pulse_session=$token; pulse_csrf=$csrf", req.getHeader("Cookie"))
        assertEquals(csrf, req.getHeader("X-CSRF-Token"))
        assertEquals(PulseApi.originOf(baseUrl), req.getHeader("Origin"))
    }

    @Test
    fun `wsTicket fails fast without session`() {
        try {
            runBlocking { anonymousApi().wsTicket() }
            fail("未登录获取票据应抛出 PulseHttpException")
        } catch (e: PulseHttpException) {
            assertEquals(401, e.status)
        }
    }

    @Test
    fun `device endpoints fail fast without session`() {
        try {
            runBlocking { anonymousApi().registerDevice("inst-12345678", "android", "Pulse Android", "tok-abcdef123456") }
            fail("未登录注册设备应抛出 PulseHttpException")
        } catch (e: PulseHttpException) {
            assertEquals(401, e.status)
        }
        try {
            runBlocking { anonymousApi().unregisterFcm("dev-1") }
            fail("未登录注销 FCM 应抛出 PulseHttpException")
        } catch (e: PulseHttpException) {
            assertEquals(401, e.status)
        }
    }
}
