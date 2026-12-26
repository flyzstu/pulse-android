package com.fly97.pulse.android.data.prefs

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ThemeMode(val wire: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromWire(value: String?): ThemeMode = when (value) {
            "light" -> LIGHT
            "dark" -> DARK
            else -> SYSTEM
        }
    }
}

enum class AccentScheme(val wire: String) {
    GREEN("green"),
    BLUE("blue");

    companion object {
        fun fromWire(value: String?): AccentScheme = when (value) {
            "blue" -> BLUE
            else -> GREEN
        }
    }
}

/** 后台推送接收模式。 */
enum class PushMode(val wire: String) {
    /** 仅 FCM（默认，零后台常驻耗电）。 */
    FCM_ONLY("fcm_only"),

    /** 弱网/无 FCM 推荐：FCM + 省电型自适应长连接保活 + 15 分钟兜底。 */
    HYBRID("hybrid"),

    /** 极致省电：无常驻通知，仅 WorkManager 15 分钟增量拉取。 */
    POLL_ONLY("poll_only");

    companion object {
        fun fromWire(value: String?): PushMode = when (value) {
            "hybrid" -> HYBRID
            "poll_only" -> POLL_ONLY
            else -> FCM_ONLY
        }
    }
}

data class LocalPrefs(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: AccentScheme = AccentScheme.GREEN,
    val compactList: Boolean = false,
    val markReadOnOpen: Boolean = true,
    val pushMode: PushMode = PushMode.FCM_ONLY,
)

/** 本地偏好存储（主题缓存、强调色、紧凑密度、打开即标读、推送模式），支持全局响应式观察。 */
class PrefsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<LocalPrefs> = _state.asStateFlow()

    private fun load(): LocalPrefs = LocalPrefs(
        theme = ThemeMode.fromWire(prefs.getString(KEY_THEME, null)),
        accent = AccentScheme.fromWire(prefs.getString(KEY_ACCENT, null)),
        compactList = prefs.getBoolean(KEY_COMPACT, false),
        markReadOnOpen = prefs.getBoolean(KEY_MARK_READ, true),
        pushMode = PushMode.fromWire(prefs.getString(KEY_PUSH_MODE, null)),
    )

    fun setTheme(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.wire).apply()
        _state.update { it.copy(theme = mode) }
    }

    fun setAccent(accent: AccentScheme) {
        prefs.edit().putString(KEY_ACCENT, accent.wire).apply()
        _state.update { it.copy(accent = accent) }
    }

    fun setCompactList(compact: Boolean) {
        prefs.edit().putBoolean(KEY_COMPACT, compact).apply()
        _state.update { it.copy(compactList = compact) }
    }

    fun setMarkReadOnOpen(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MARK_READ, enabled).apply()
        _state.update { it.copy(markReadOnOpen = enabled) }
    }

    fun setPushMode(mode: PushMode) {
        prefs.edit().putString(KEY_PUSH_MODE, mode.wire).apply()
        _state.update { it.copy(pushMode = mode) }
    }

    fun clear() {
        prefs.edit().clear().apply()
        _state.value = LocalPrefs()
    }

    companion object {
        private const val PREFS_NAME = "pulse_local_prefs"
        private const val KEY_THEME = "theme"
        private const val KEY_ACCENT = "accent"
        private const val KEY_COMPACT = "compact_list"
        private const val KEY_MARK_READ = "mark_read_on_open"
        private const val KEY_PUSH_MODE = "push_mode"
    }
}
