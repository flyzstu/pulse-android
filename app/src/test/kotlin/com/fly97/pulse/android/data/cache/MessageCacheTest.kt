package com.fly97.pulse.android.data.cache

import android.content.SharedPreferences
import com.fly97.pulse.android.data.model.Message
import com.fly97.pulse.android.data.model.Stats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageCacheTest {

    /** 纯 JVM 内存版 SharedPreferences，仅实现 MessageCache 用到的路径。 */
    private class FakePrefs : SharedPreferences {
        val map = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(map)

        override fun getString(key: String, defValue: String?): String? =
            map[key] as? String ?: defValue

        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? {
            @Suppress("UNCHECKED_CAST")
            return (map[key] as? MutableSet<String>) ?: defValues
        }

        override fun getInt(key: String, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            map[key] as? Boolean ?: defValue

        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = FakeEditor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        private inner class FakeEditor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putStringSet(
                key: String,
                values: MutableSet<String>?,
            ): SharedPreferences.Editor {
                pending[key] = values
                return this
            }

            override fun putInt(key: String, value: Int): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putLong(key: String, value: Long): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putFloat(key: String, value: Float): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun remove(key: String): SharedPreferences.Editor {
                removals.add(key)
                pending.remove(key)
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearAll = true
                return this
            }

            override fun commit(): Boolean {
                applyNow()
                return true
            }

            override fun apply() = applyNow()

            private fun applyNow() {
                if (clearAll) {
                    map.clear()
                    clearAll = false
                }
                removals.forEach { map.remove(it) }
                removals.clear()
                pending.forEach { (k, v) -> map[k] = v }
                pending.clear()
            }
        }
    }

    private fun samplePage(id: String = "m1") = CachedPage(
        messages = listOf(
            Message(id = id, title = "标题一", created_at = "2026-01-01T00:00:00Z"),
        ),
        nextCursor = "c2",
        hasMore = true,
        savedAt = 1L,
    )

    @Test
    fun `page key carries scope and normalizes filter and query`() {
        assertEquals("s1|page:all:", MessageCache.pageKey("s1", null, null))
        assertEquals("s1|page:all:", MessageCache.pageKey("s1", "all", "   "))
        assertEquals("s1|page:unread:kw", MessageCache.pageKey("s1", "unread", " kw "))
        assertEquals("s1|page:read:kw", MessageCache.pageKey("s1", "read", "kw"))
        // 不同隔离域必须产生不同键
        assertFalse(
            MessageCache.pageKey("s1", null, null) == MessageCache.pageKey("s2", null, null),
        )
    }

    @Test
    fun `cache page round trips`() {
        val decoded = MessageCache.decodePage(MessageCache.encodePage(samplePage()))
        assertEquals(samplePage(), decoded)
    }

    @Test
    fun `page decode tolerates unknown fields`() {
        val decoded = MessageCache.decodePage(
            """{"messages":[{"id":"m1","title":"t","future":1}],"hasMore":true,"savedAt":5}""",
        )
        assertEquals(1, decoded?.messages?.size)
        assertEquals("m1", decoded?.messages?.firstOrNull()?.id)
        assertEquals(true, decoded?.hasMore)
        assertEquals(5L, decoded?.savedAt)
    }

    @Test
    fun `invalid page json returns null`() {
        assertNull(MessageCache.decodePage("not-json"))
        assertNull(MessageCache.decodePage(""))
    }

    @Test
    fun `stats round trip`() {
        val cached = CachedStats(
            Stats(unread = 3, total = 9, archived = 1, critical_unread = 2),
            savedAt = 7L,
        )
        assertEquals(cached, MessageCache.decodeStats(MessageCache.encodeStats(cached)))
    }

    @Test
    fun `cache is isolated between server and user scopes`() {
        var scope = "https://a.example|hashA"
        val cache = MessageCache(FakePrefs()) { scope }
        val page = samplePage()
        assertTrue(cache.savePage(scope, null, null, page))

        // 切换服务器/用户 → 读不到旧域数据
        scope = "https://b.example|hashB"
        assertNull(cache.loadPage(null, null))
        assertNull(cache.loadStats())

        // 切回 → 同域数据仍在
        scope = "https://a.example|hashA"
        assertEquals(page, cache.loadPage(null, null))
    }

    @Test
    fun `in-flight write is rejected after scope changes`() {
        var scope = "A"
        val cache = MessageCache(FakePrefs()) { scope }
        val captured = scope // 请求发起时捕获

        // 在途期间切换服务器/用户、401、退出 → 域已变化
        scope = "B"
        assertFalse(cache.savePage(captured, null, null, samplePage()))
        assertFalse(cache.saveStats(captured, Stats(unread = 1, total = 2)))

        // 旧域不允许被回写污染
        scope = "A"
        assertNull(cache.loadPage(null, null))
        assertNull(cache.loadStats())
    }

    @Test
    fun `stats save and load use current scope`() {
        var scope = "S"
        val cache = MessageCache(FakePrefs()) { scope }
        val stats = Stats(unread = 3, total = 9, archived = 1, critical_unread = 2)
        assertTrue(cache.saveStats(scope, stats))
        assertEquals(stats, cache.loadStats()?.stats)
        assertEquals(stats, MessageCache.decodeStats(MessageCache.encodeStats(cache.loadStats()!!))?.stats)
    }

    @Test
    fun `clear wipes every scope`() {
        var scope = "A"
        val cache = MessageCache(FakePrefs()) { scope }
        assertTrue(cache.savePage(scope, null, null, samplePage("a1")))
        assertTrue(cache.saveStats(scope, Stats(unread = 1, total = 1)))
        scope = "B"
        assertTrue(cache.savePage(scope, null, null, samplePage("b1")))

        cache.clear()

        assertNull(cache.loadPage(null, null))
        assertNull(cache.loadStats())
        scope = "A"
        assertNull(cache.loadPage(null, null))
        assertNull(cache.loadStats())
    }
}
