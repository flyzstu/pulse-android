package com.fly97.pulse.android.sms.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SmsForwardConfig(
    /** 总开关：默认关闭，不请求短信权限、不拦截广播 */
    val enabled: Boolean = false,
    /** 目标 Pulse 频道信息（默认绑定 general，通过频道 Bearer Token 直连） */
    val channelId: String = "",
    val channelSlug: String = "general",
    val channelName: String = "General",
    val channelToken: String = "",
    /** 绑定的服务端地址（切服务器或登出时用于检测并暂停转发） */
    val boundServerUrl: String = "",
    /** 默认附加的基础标签（逗号分隔，默认 "sms"，开箱即用无需手填） */
    val defaultTags: String = "sms",
    /** 是否自动附加卡槽标签（sim1 / sim2） */
    val appendSimSlotTag: Boolean = true,
    /** 检测到验证码时是否自动附加 otp 标签 */
    val appendOtpTag: Boolean = true,
    /** 是否转发全部短信（黑名单仍优先拦截）；默认开启以便零规则即可工作 */
    val forwardAll: Boolean = true,
    /** 是否在广播/监听路径上直接协程转发（关闭则走 WorkManager 队列） */
    val directForward: Boolean = true,
    /** 是否启用 7 天回扫补发（防止 ROM 拦截广播漏收） */
    val catchUpReplayEnabled: Boolean = true,
    /** 失败重试最大次数 */
    val maxAttempts: Int = 3,
) {
    val tokenReady: Boolean get() = channelToken.isNotBlank() && boundServerUrl.isNotBlank()
}

class SmsForwardPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<SmsForwardConfig> = _state.asStateFlow()

    val current: SmsForwardConfig get() = _state.value

    private fun read(): SmsForwardConfig = SmsForwardConfig(
        enabled = prefs.getBoolean(K_ENABLED, false),
        channelId = prefs.getString(K_CHANNEL_ID, "") ?: "",
        channelSlug = prefs.getString(K_CHANNEL_SLUG, "general") ?: "general",
        channelName = prefs.getString(K_CHANNEL_NAME, "General") ?: "General",
        channelToken = prefs.getString(K_CHANNEL_TOKEN, "") ?: "",
        boundServerUrl = prefs.getString(K_BOUND_SERVER, "") ?: "",
        defaultTags = prefs.getString(K_DEFAULT_TAGS, "sms") ?: "sms",
        appendSimSlotTag = prefs.getBoolean(K_APPEND_SIM, true),
        appendOtpTag = prefs.getBoolean(K_APPEND_OTP, true),
        forwardAll = prefs.getBoolean(K_FORWARD_ALL, true),
        directForward = prefs.getBoolean(K_DIRECT_FORWARD, true),
        catchUpReplayEnabled = prefs.getBoolean(K_CATCHUP_REPLAY, true),
        maxAttempts = prefs.getInt(K_MAX_ATTEMPTS, 3).coerceIn(1, 10),
    )

    fun update(transform: (SmsForwardConfig) -> SmsForwardConfig) {
        val next = transform(_state.value)
        prefs.edit()
            .putBoolean(K_ENABLED, next.enabled)
            .putString(K_CHANNEL_ID, next.channelId)
            .putString(K_CHANNEL_SLUG, next.channelSlug)
            .putString(K_CHANNEL_NAME, next.channelName)
            .putString(K_CHANNEL_TOKEN, next.channelToken)
            .putString(K_BOUND_SERVER, next.boundServerUrl)
            .putString(K_DEFAULT_TAGS, next.defaultTags)
            .putBoolean(K_APPEND_SIM, next.appendSimSlotTag)
            .putBoolean(K_APPEND_OTP, next.appendOtpTag)
            .putBoolean(K_FORWARD_ALL, next.forwardAll)
            .putBoolean(K_DIRECT_FORWARD, next.directForward)
            .putBoolean(K_CATCHUP_REPLAY, next.catchUpReplayEnabled)
            .putInt(K_MAX_ATTEMPTS, next.maxAttempts)
            .apply()
        _state.value = next
    }

    /** 退出登录或切换服务器时：关闭开关并清空绑定令牌，防止发往旧服务端。 */
    fun clearBindingOnLogout() {
        update {
            it.copy(
                enabled = false,
                channelId = "",
                channelToken = "",
                boundServerUrl = "",
            )
        }
    }

    companion object {
        private const val PREFS_NAME = "pulse_sms_forward_prefs"
        private const val K_ENABLED = "enabled"
        private const val K_CHANNEL_ID = "channel_id"
        private const val K_CHANNEL_SLUG = "channel_slug"
        private const val K_CHANNEL_NAME = "channel_name"
        private const val K_CHANNEL_TOKEN = "channel_token"
        private const val K_BOUND_SERVER = "bound_server"
        private const val K_DEFAULT_TAGS = "default_tags"
        private const val K_APPEND_SIM = "append_sim"
        private const val K_APPEND_OTP = "append_otp"
        private const val K_FORWARD_ALL = "forward_all"
        private const val K_DIRECT_FORWARD = "direct_forward"
        private const val K_CATCHUP_REPLAY = "catchup_replay"
        private const val K_MAX_ATTEMPTS = "max_attempts"
    }
}
