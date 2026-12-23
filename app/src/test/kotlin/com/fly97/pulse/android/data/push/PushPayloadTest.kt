package com.fly97.pulse.android.data.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PushPayloadTest {

    @Test
    fun `parses full payload`() {
        val payload = PushPayload.from(
            mapOf(
                "message_id" to "m42",
                "title" to "新消息",
                "body" to "内容摘要",
                "priority" to "critical",
            ),
        )
        requireNotNull(payload)
        assertEquals("m42", payload.messageId)
        assertEquals("新消息", payload.title)
        assertEquals("内容摘要", payload.body)
        assertEquals("critical", payload.priority)
    }

    @Test
    fun `defaults priority to normal`() {
        val payload = PushPayload.from(mapOf("title" to "t", "body" to "b"))
        requireNotNull(payload)
        assertEquals("normal", payload.priority)
        assertEquals(null, payload.messageId)
    }

    @Test
    fun `id field is fallback for message_id`() {
        val payload = PushPayload.from(mapOf("id" to "m9", "body" to "b"))
        requireNotNull(payload)
        assertEquals("m9", payload.messageId)
    }

    @Test
    fun `blank title falls back to Pulse when body present`() {
        val payload = PushPayload.from(mapOf("title" to "  ", "body" to "b"))
        requireNotNull(payload)
        assertEquals("Pulse", payload.title)
    }

    @Test
    fun `empty or contentless data returns null`() {
        assertNull(PushPayload.from(emptyMap()))
        assertNull(PushPayload.from(mapOf("message_id" to "m1")))
        assertNull(PushPayload.from(mapOf("priority" to "high")))
    }
}
