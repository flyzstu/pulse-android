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

data class LocalPrefs(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: AccentScheme = AccentScheme.GREEN,
    val compactList: Boolean = false,
    val markReadOnOpen: Boolean = true,
)

/** 本地偏好存储（主题缓存、强调色、紧凑密度、打开即标读），支持全局响应式观察。 */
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
    }
}
