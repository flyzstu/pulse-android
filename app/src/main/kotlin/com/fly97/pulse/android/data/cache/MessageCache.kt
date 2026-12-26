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
 *
 * 隔离与回写防护：
 * - 所有键按隔离域（服务器地址 + 会话身份，见 SessionStore.cacheScope）前缀区分，
 *   切换服务器/用户后旧域数据读不到，杜绝旧缓存回显；
 * - 写入必须携带请求发起时捕获的 scope，写入瞬间域已变化（401、退出、切换）
 *   则拒绝回写，防止在途请求污染新域；
 * - 仅缓存消息内容用于离线展示，绝不缓存会话令牌（令牌在 SessionStore）。
 */
class MessageCache(
    private val prefs: SharedPreferences,
    private val scopeProvider: () -> String,
) {
    /** 当前隔离域。 */
    val scope: String
        get() = scopeProvider()

    /**
     * 保存列表页。[capturedScope] 为发起请求时捕获的隔离域；
     * 返回 false 表示域已变化、已拒绝回写。
     */
    fun savePage(capturedScope: String, status: String?, query: String?, page: CachedPage): Boolean {
        if (capturedScope != scopeProvider()) return false
        prefs.edit().putString(pageKey(capturedScope, status, query), encodePage(page)).apply()
        return true
    }

    fun loadPage(status: String?, query: String?): CachedPage? =
        prefs.getString(pageKey(scopeProvider(), status, query), null)?.let(::decodePage)

    /** 保存统计；同样要求写入瞬间隔离域与捕获时一致。 */
    fun saveStats(capturedScope: String, stats: Stats): Boolean {
        if (capturedScope != scopeProvider()) return false
        prefs.edit()
            .putString(
                statsKey(capturedScope),
                encodeStats(CachedStats(stats, System.currentTimeMillis())),
            )
            .apply()
        return true
    }

    fun loadStats(): CachedStats? = prefs.getString(statsKey(scopeProvider()), null)?.let(::decodeStats)

    /** 退出登录或会话失效时调用：清空所有域的缓存。 */
    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        const val PREFS_NAME = "pulse_cache"

        fun pageKey(scope: String, status: String?, query: String?): String =
            "$scope|page:${status?.takeIf { it != "all" } ?: "all"}:${query?.trim().orEmpty()}"

        fun statsKey(scope: String): String = "$scope|stats"

        fun encodePage(page: CachedPage): String = cacheJson.encodeToString(CachedPage.serializer(), page)

        fun decodePage(raw: String): CachedPage? =
            runCatching { cacheJson.decodeFromString(CachedPage.serializer(), raw) }.getOrNull()

        fun encodeStats(cached: CachedStats): String =
            cacheJson.encodeToString(CachedStats.serializer(), cached)

        fun decodeStats(raw: String): CachedStats? =
            runCatching { cacheJson.decodeFromString(CachedStats.serializer(), raw) }.getOrNull()
    }
}
