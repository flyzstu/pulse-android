package com.fly97.pulse.android.data.realtime

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WsProtocolTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun obj(text: String): JsonObject =
        json.parseToJsonElement(text).jsonObject

    @Test
    fun `parses control frames per contract`() {
        val connected = WsFrameParser.parse(
            """{"type":"server.connected","data":{"connection_id":"c1","heartbeat_interval_seconds":30,"server_time":"2026-01-01T00:00:00Z","latest_sequence":42}}""",
        )
        assertEquals(WsFrame.Connected(30, 42), connected)

        val resumed = WsFrameParser.parse(
            """{"type":"server.resumed","request_id":"r1","data":{"after_sequence":10,"through_sequence":20,"latest_sequence":21,"has_more":false}}""",
        )
        assertEquals(WsFrame.Resumed(20, false), resumed)

        val resync = WsFrameParser.parse(
            """{"type":"server.resync_required","data":{"reason":"cursor_expired","requested_after_sequence":1,"oldest_available_sequence":90,"latest_sequence":100}}""",
        )
        assertEquals(WsFrame.ResyncRequired(100), resync)

        val error = WsFrameParser.parse(
            """{"type":"server.error","data":{"code":"storage_error","message":"boom","retryable":true,"request_id":null}}""",
        )
        assertEquals(WsFrame.ServerError("storage_error", "boom", true), error)

        assertEquals(WsFrame.Other("server.pong"), WsFrameParser.parse(
            """{"type":"server.pong","request_id":"r","data":{"server_time":"2026-01-01T00:00:00Z"}}""",
        ))
    }

    @Test
    fun `parses event envelope`() {
        val frame = WsFrameParser.parse(
            """{"id":"11111111-1111-1111-1111-111111111111","type":"message.created","version":1,"occurred_at":"2026-01-01T00:00:01Z","sequence":77,"aggregate":{"type":"message","id":"11111111-1111-1111-1111-111111111111"},"data":{}}""",
        )
        assertEquals(
            WsFrame.Event("11111111-1111-1111-1111-111111111111", "message.created", 77),
            frame,
        )
    }

    @Test
    fun `rejects malformed frames without crashing`() {
        assertNull(WsFrameParser.parse("not json at all"))
        assertNull(WsFrameParser.parse("{}"))
        // connected 缺 data → 不按已连接处理
        assertNull(WsFrameParser.parse("""{"type":"server.connected"}"""))
        // 事件信封缺 id/sequence → 降级为 Other，不当事件
        assertEquals(WsFrame.Other("message.created"), WsFrameParser.parse("""{"type":"message.created"}"""))
        assertEquals(WsFrame.Other("server.custom"), WsFrameParser.parse("""{"type":"server.custom"}"""))
    }

    @Test
    fun `buildWsUrl derives same-origin ws url only from configured base`() {
        assertEquals(
            "wss://pulse.example.com/api/v1/ws?ticket=wst_abc",
            buildWsUrl("https://pulse.example.com/", "wst_abc"),
        )
        assertEquals(
            "ws://10.0.0.2:8080/api/v1/ws?ticket=t1",
            buildWsUrl("http://10.0.0.2:8080", "t1"),
        )
        // 特殊字符编码
        val encoded = buildWsUrl("https://pulse.example.com", "t+k/=")
        assertTrue(encoded!!.contains("ticket=t%2Bk%2F%3D"))
        // 非 http(s)/空地址拒绝
        assertNull(buildWsUrl("ftp://pulse.example.com", "t"))
        assertNull(buildWsUrl("", "t"))
        assertNull(buildWsUrl("   ", "t"))
    }

    @Test
    fun `ws url never carries session credentials`() {
        val url = buildWsUrl("https://pulse.example.com", "wst_secret_ticket")!!
        assertTrue(url.startsWith("wss://pulse.example.com/"))
        assertFalse(url.contains("pulse_session"))
        assertFalse(url.contains("pulse_csrf"))
        assertFalse(url.contains("session_token"))
        // 仅 ticket 一个参数
        assertEquals(1, url.substringAfter('?').count { it == '&' } + 1)
    }

    @Test
    fun `client frames match the schema shape`() {
        val resume = obj(clientResumeFrame(42))
        assertEquals("client.resume", resume["type"]?.jsonPrimitive?.content)
        val requestId = resume["request_id"]?.jsonPrimitive?.content.orEmpty()
        assertTrue(requestId.isNotEmpty() && requestId.length <= 128)
        assertEquals("42", resume["data"]!!.jsonObject["after_sequence"]?.jsonPrimitive?.content)

        val ping = obj(clientPingFrame())
        assertEquals("client.ping", ping["type"]?.jsonPrimitive?.content)
        assertTrue(ping["data"] is JsonObject)
        assertTrue((ping["data"] as JsonObject).isEmpty())
    }
}
