package com.fly97.pulse.android.data.cache

import com.fly97.pulse.android.data.model.Message
import com.fly97.pulse.android.data.model.Stats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageCacheTest {

    @Test
    fun `page key normalizes filter and trims query`() {
        assertEquals("page:all:", MessageCache.pageKey(null, null))
        assertEquals("page:all:", MessageCache.pageKey("all", "   "))
        assertEquals("page:unread:kw", MessageCache.pageKey("unread", " kw "))
        assertEquals("page:read:kw", MessageCache.pageKey("read", "kw"))
    }

    @Test
    fun `cached page round trips`() {
        val page = CachedPage(
            messages = listOf(
                Message(id = "m1", title = "标题一", created_at = "2026-01-01T00:00:00Z"),
                Message(id = "m2", title = "标题二", created_at = "2026-01-02T00:00:00Z"),
            ),
            nextCursor = "c2",
            hasMore = true,
            savedAt = 42L,
        )
        assertEquals(page, MessageCache.decodePage(MessageCache.encodePage(page)))
    }

    @Test
    fun `decode tolerates unknown fields`() {
        val decoded = MessageCache.decodePage(
            """{"messages":[{"id":"m1","title":"t","created_at":"2026-01-01T00:00:00Z","future":1}],""" +
                """"hasMore":true,"savedAt":5,"extra":"x"}""",
        )
        requireNotNull(decoded)
        assertEquals(1, decoded.messages.size)
        assertEquals("m1", decoded.messages[0].id)
        assertTrue(decoded.hasMore)
        assertEquals(5L, decoded.savedAt)
    }

    @Test
    fun `invalid json returns null`() {
        assertNull(MessageCache.decodePage("not-json"))
        assertNull(MessageCache.decodeStats("{broken"))
    }

    @Test
    fun `stats round trips`() {
        val cached = CachedStats(Stats(unread = 3, total = 9, archived = 1, critical_unread = 2), savedAt = 7L)
        assertEquals(cached, MessageCache.decodeStats(MessageCache.encodeStats(cached)))
    }
}
