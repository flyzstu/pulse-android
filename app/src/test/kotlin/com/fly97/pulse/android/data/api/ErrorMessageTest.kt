package com.fly97.pulse.android.data.api

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** userMessage 中文错误映射。 */
class ErrorMessageTest {

    @Test
    fun `network failure maps to connection hint`() {
        val msg = PulseNetworkException(IOException("timeout")).userMessage()
        assertEquals("无法连接服务器，请检查网络与服务器地址", msg)
    }

    @Test
    fun `401 maps to relogin hint without request id noise`() {
        val msg = PulseHttpException(401, "unauthorized", "unauthorized", "r1").userMessage()
        assertEquals("登录已失效，请重新登录", msg)
    }

    @Test
    fun `csrf failure maps to origin hint`() {
        val msg = PulseHttpException(400, "csrf_failed", "origin mismatch", null).userMessage()
        assertTrue(msg.contains("CSRF"))
        assertTrue(msg.contains("Origin"))
    }

    @Test
    fun `invalid transition maps to state hint`() {
        val msg = PulseHttpException(409, "invalid_transition", "bad", null).userMessage()
        assertEquals("当前消息状态不允许该操作", msg)
    }

    @Test
    fun `not found maps to deleted hint`() {
        val msg = PulseHttpException(404, "not_found", "missing", null).userMessage()
        assertEquals("消息不存在或已被删除", msg)
    }

    @Test
    fun `5xx keeps code message and request id`() {
        val msg = PulseHttpException(503, "internal_error", "unavailable", "r7").userMessage()
        assertTrue(msg.contains("internal_error"))
        assertTrue(msg.contains("unavailable"))
        assertTrue(msg.contains("（request_id: r7）"))
    }

    @Test
    fun `other client errors keep code and message`() {
        val msg = PulseHttpException(400, "invalid_query", "bad param", "r8").userMessage()
        assertTrue(msg.contains("invalid_query"))
        assertTrue(msg.contains("bad param"))
    }
}
