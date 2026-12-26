package com.fly97.pulse.android.data.push

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDeduperTest {

    private class InMemoryPrefs : SharedPreferences {
        private val map = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = map.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) map.clear()
                for ((k, v) in pending) {
                    if (v == null) map.remove(k) else map[k] = v
                }
            }
        }
    }

    @Test
    fun `deduplicates message ids and advances sequence monotonically`() {
        var scope = "https://pulse.a.test|user1"
        val deduper = NotificationDeduper(InMemoryPrefs(), { scope }, maxSeenIds = 3)

        assertNull(deduper.lastSequence())
        assertTrue(deduper.claimNotification("m1", sequence = 10L))
        assertFalse("重复 messageId 必须去重", deduper.claimNotification("m1", sequence = 10L))
        assertEquals(10L, deduper.lastSequence())

        // 游标只增不减
        deduper.advanceSequence(5L)
        assertEquals(10L, deduper.lastSequence())
        deduper.advanceSequence(25L)
        assertEquals(25L, deduper.lastSequence())

        // FIFO 淘汰：容量 3，再写入 m2/m3/m4 后 m1 被淘汰
        assertTrue(deduper.claimNotification("m2"))
        assertTrue(deduper.claimNotification("m3"))
        assertTrue(deduper.claimNotification("m4"))
        assertFalse(deduper.claimNotification("m4"))
        assertTrue("超出容量后最早的 m1 允许重新登记", deduper.claimNotification("m1"))

        // 切换服务器/会话作用域应自动隔离清空
        scope = "https://pulse.b.test|user2"
        assertNull(deduper.lastSequence())
        assertTrue(deduper.claimNotification("m4", sequence = 1L))
        assertEquals(1L, deduper.lastSequence())
    }
}
