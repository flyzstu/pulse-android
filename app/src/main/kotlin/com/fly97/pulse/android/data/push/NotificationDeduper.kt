package com.fly97.pulse.android.data.push

import android.content.SharedPreferences

/**
 * 本地通知幂等去重与事件游标持久化：
 * - 统一把守 FCM / 后台 WebSocket / WorkManager 兜底三条通道，按 `message_id` 去重（FIFO 上限 200 条）；
 * - 持久化 `last_notified_sequence`，进程被杀重启后能无缝接力 `/api/v1/events` 与 `client.resume`；
 * - 按 `scopeProvider`（当前服务器/会话隔离域）自动隔离，切换服务器或登出时清空。
 */
class NotificationDeduper(
    private val prefs: SharedPreferences,
    private val scopeProvider: () -> String,
    private val maxSeenIds: Int = DEFAULT_MAX_SEEN,
) {
    private val lock = Any()

    /** 返回上次已持久化处理的事件序列号；首次或切换隔离域后返回 null。 */
    fun lastSequence(): Long? = synchronized(lock) {
        ensureScopeLocked()
        if (!prefs.contains(KEY_LAST_SEQ)) null else prefs.getLong(KEY_LAST_SEQ, 0L)
    }

    /** 推进事件游标（单调递增；仅在显式 reset 时允许回退）。 */
    fun advanceSequence(sequence: Long) = synchronized(lock) {
        if (sequence < 0L) return@synchronized
        ensureScopeLocked()
        val prev = if (prefs.contains(KEY_LAST_SEQ)) prefs.getLong(KEY_LAST_SEQ, 0L) else -1L
        if (sequence > prev) {
            prefs.edit().putLong(KEY_LAST_SEQ, sequence).apply()
        }
    }

    /** 游标过期/水位倒退时强制重写游标。 */
    fun resetSequence(sequence: Long) = synchronized(lock) {
        ensureScopeLocked()
        prefs.edit().putLong(KEY_LAST_SEQ, sequence.coerceAtLeast(0L)).apply()
    }

    /**
     * 原子检查并记录 `messageId`：
     * - 返回 `true`：该消息从未在本机弹出过，已登记并允许展示通知；
     * - 返回 `false`：已在其他通道弹出过，调用方应静默跳过。
     */
    fun claimNotification(messageId: String?, sequence: Long? = null): Boolean = synchronized(lock) {
        ensureScopeLocked()
        if (sequence != null && sequence >= 0L) {
            val prev = if (prefs.contains(KEY_LAST_SEQ)) prefs.getLong(KEY_LAST_SEQ, 0L) else -1L
            if (sequence > prev) {
                prefs.edit().putLong(KEY_LAST_SEQ, sequence).apply()
            }
        }
        if (messageId.isNullOrBlank()) return@synchronized true
        val seen = loadSeenLocked()
        if (messageId in seen) return@synchronized false
        seen.add(messageId)
        while (seen.size > maxSeenIds) {
            val first = seen.iterator().next()
            seen.remove(first)
        }
        prefs.edit().putString(KEY_SEEN_IDS, seen.joinToString(",")).apply()
        true
    }

    /** 登出或切换账号时清空游标与已弹记录。 */
    fun clear() = synchronized(lock) {
        prefs.edit().clear().apply()
    }

    private fun ensureScopeLocked() {
        val current = scopeProvider()
        val stored = prefs.getString(KEY_SCOPE, null)
        if (stored != current) {
            prefs.edit().clear().putString(KEY_SCOPE, current).apply()
        }
    }

    private fun loadSeenLocked(): LinkedHashSet<String> {
        val raw = prefs.getString(KEY_SEEN_IDS, "").orEmpty()
        val set = LinkedHashSet<String>()
        if (raw.isNotBlank()) {
            raw.split(",").forEach { id -> if (id.isNotBlank()) set.add(id) }
        }
        return set
    }

    companion object {
        const val PREFS_NAME = "pulse_notify_dedup"
        private const val KEY_SCOPE = "scope"
        private const val KEY_LAST_SEQ = "last_seq"
        private const val KEY_SEEN_IDS = "seen_ids"
        const val DEFAULT_MAX_SEEN = 200
    }
}
