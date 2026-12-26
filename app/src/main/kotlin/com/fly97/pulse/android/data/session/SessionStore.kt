package com.fly97.pulse.android.data.session

import android.content.Context
import com.fly97.pulse.android.data.api.PulseApi

/**
 * 会话与服务器地址存储。
 * 令牌只保存在应用私有 SharedPreferences（allowBackup=false，不进系统备份），
 * 绝不写入代码或日志；CSRF 令牌按服务端规则由会话令牌派生。
 */
class SessionStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("pulse_session", Context.MODE_PRIVATE)

    /** 已配置的服务器地址（规范化：去尾部斜杠）。 */
    var serverUrl: String
        get() = prefs.getString(KEY_URL, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_URL, value.trim().trimEnd('/')).apply()
        }

    val sessionToken: String?
        get() = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotEmpty() }

    fun hasSession(): Boolean = !sessionToken.isNullOrEmpty()

    /** 当前会话的请求凭据；无会话时返回 null。 */
    fun credentials(): PulseApi.Credentials? {
        val token = sessionToken ?: return null
        val url = serverUrl
        if (url.isEmpty()) return null
        return PulseApi.Credentials(
            sessionToken = token,
            csrfToken = PulseApi.deriveCsrfToken(token),
            origin = PulseApi.originOf(url),
        )
    }

    /** 保存服务器地址；地址变化时使旧会话失效。 */
    fun saveServerUrl(url: String) {
        val normalized = url.trim().trimEnd('/')
        if (normalized != serverUrl) {
            prefs.edit().putString(KEY_URL, normalized).remove(KEY_TOKEN).apply()
        }
    }

    fun saveSessionToken(token: String) {
        prefs.edit().putString(KEY_TOKEN, token).apply()
    }

    /**
     * 本地缓存隔离域：服务器地址 + 会话令牌 SHA-256 摘要（不落原文）。
     * 切换服务器或用户（令牌变化）即得到新域，旧域缓存自然不可读。
     */
    fun cacheScope(): String {
        val url = serverUrl
        val token = sessionToken
        if (token.isNullOrEmpty()) return "$url|anon"
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "$url|$digest"
    }

    /** 仅清除本地会话（保留服务器地址）。 */
    fun clearSession() {
        prefs.edit().remove(KEY_TOKEN).apply()
    }

    companion object {
        private const val KEY_URL = "server_url"
        private const val KEY_TOKEN = "session_token"
    }
}
