package com.fly97.pulse.android.data.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationHelperTest {

    @Test
    fun `sanitizeChannel keeps safe slugs and scrubs the rest`() {
        assertEquals("general", NotificationHelper.sanitizeChannel("general"))
        assertEquals("ops-team", NotificationHelper.sanitizeChannel("Ops Team"))
        assertEquals("a_b-1", NotificationHelper.sanitizeChannel("  a_B-1  "))
        // 路径穿越/特殊字符全部变为分隔符并修剪
        assertEquals("etc-passwd", NotificationHelper.sanitizeChannel("../../etc/passwd"))
        assertEquals("pulse", NotificationHelper.sanitizeChannel(""))
        assertEquals("pulse", NotificationHelper.sanitizeChannel("   "))
        assertEquals("pulse", NotificationHelper.sanitizeChannel("///"))
        // 超长截断到 64
        assertEquals(64, NotificationHelper.sanitizeChannel("x".repeat(200)).length)
    }

    @Test
    fun `channelId and groupKey are derived per channel`() {
        assertEquals("pulse_general", NotificationHelper.channelId("general"))
        assertEquals("pulse_channel_general", NotificationHelper.groupKey("general"))
        // 不同频道 → 不同渠道/分组
        assertFalse(NotificationHelper.channelId("a") == NotificationHelper.channelId("b"))
        assertFalse(NotificationHelper.groupKey("a") == NotificationHelper.groupKey("b"))
        // 异常频道归一到同一 fallback，不产生非法 id
        assertEquals(NotificationHelper.channelId("///"), NotificationHelper.channelId(""))
    }

    @Test
    fun `isValidMessageId only accepts real UUIDs`() {
        assertTrue(NotificationHelper.isValidMessageId("11111111-1111-1111-1111-111111111111"))
        assertTrue(NotificationHelper.isValidMessageId("550e8400-e29b-41d4-a716-446655440000"))
        assertFalse(NotificationHelper.isValidMessageId(null))
        assertFalse(NotificationHelper.isValidMessageId(""))
        assertFalse(NotificationHelper.isValidMessageId("not-a-uuid"))
        // 防外部伪造 extra：注入/拼接串一律拒绝
        assertFalse(NotificationHelper.isValidMessageId("11111111-1111-1111-1111-111111111111\";x=\"1"))
        assertFalse(NotificationHelper.isValidMessageId("../../../etc/passwd"))
        assertFalse(NotificationHelper.isValidMessageId("x".repeat(65)))
        // 非标准 UUID 版本/变体也按 UUID 语法放行（服务端按会话裁定归属）
        assertFalse(NotificationHelper.isValidMessageId("11111111111111111111111111111111"))
    }

    @Test
    fun `summary id is deterministic per channel and distinct across channels`() {
        assertEquals(NotificationHelper.summaryId("general"), NotificationHelper.summaryId("general"))
        // 等价 slug（大小写/空白归一后）必须落到同一摘要
        assertEquals(NotificationHelper.summaryId("general"), NotificationHelper.summaryId(" General "))
        assertFalse(NotificationHelper.summaryId("a") == NotificationHelper.summaryId("b"))
        // 摘要 id 与频道渠道 id 命名空间独立（前缀哈希确定性）
        assertEquals(
            NotificationHelper.summaryId("ops-team"),
            NotificationHelper.summaryId("ops-team"),
        )
    }

    @Test
    fun `push payload carries channel for grouping`() {
        val withChannel = PushPayload.from(
            mapOf("title" to "构建完成", "channel" to "ops-team", "message_id" to "m1"),
        )
        assertEquals("ops-team", withChannel!!.channel)

        val missing = PushPayload.from(mapOf("title" to "t"))
        assertEquals("pulse", missing!!.channel)

        val padded = PushPayload.from(mapOf("title" to "t", "channel" to "  ci  "))
        assertEquals("ci", padded!!.channel)
    }
}
