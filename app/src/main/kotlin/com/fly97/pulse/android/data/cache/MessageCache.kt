package com.fly97.pulse.android.data.cache

import android.content.SharedPreferences
import com.fly97.pulse.android.data.model.Message
import com.fly97.pulse.android.data.model.Stats
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 一页收件箱的本地缓存。 */
@Serializable
data class CachedPage(
    val messages: List<Message> = emptyList(),
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
    val savedAt: Long = 0,
)

/** 统计缓存。 */
@Serializable
data class CachedStats(
    val stats: Stats,
    val savedAt: Long = 0,
)

private val cacheJson = Json { ignoreUnknownKeys = true }

/**
 * 收件箱本地缓存（SharedPreferences + kotlinx.serialization）。
 * 仅缓存消息内容用于离线展示，绝不缓存会话令牌（令牌在 SessionStore）。
 */
class MessageCache(private val prefs: SharedPreferences) {

    fun savePage(status: String?, query: String?, page: CachedPage) {
        prefs.edit().putString(pageKey(status, query), encodePage(page)).apply()
    }

    fun loadPage(status: String?, query: String?): CachedPage? =
        prefs.getString(pageKey(status, query), null)?.let(::decodePage)

    fun saveStats(stats: Stats) {
        prefs.edit().putString(KEY_STATS, encodeStats(CachedStats(stats, System.currentTimeMillis())))
            .apply()
    }

    fun loadStats(): CachedStats? = prefs.getString(KEY_STATS, null)?.let(::decodeStats)

    /** 退出登录或会话失效时调用。 */
    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        const val PREFS_NAME = "pulse_cache"
        private const val KEY_STATS = "stats"

        fun pageKey(status: String?, query: String?): String =
            "page:${status?.takeIf { it != "all" } ?: "all"}:${query?.trim().orEmpty()}"

        fun encodePage(page: CachedPage): String = cacheJson.encodeToString(CachedPage.serializer(), page)

        fun decodePage(raw: String): CachedPage? =
            runCatching { cacheJson.decodeFromString(CachedPage.serializer(), raw) }.getOrNull()

        fun encodeStats(cached: CachedStats): String =
            cacheJson.encodeToString(CachedStats.serializer(), cached)

        fun decodeStats(raw: String): CachedStats? =
            runCatching { cacheJson.decodeFromString(CachedStats.serializer(), raw) }.getOrNull()
    }
}
