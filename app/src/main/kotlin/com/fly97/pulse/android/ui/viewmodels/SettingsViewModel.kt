package com.fly97.pulse.android.ui.viewmodels

import android.content.Context
import android.webkit.CookieManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.data.api.PulseApi
import com.fly97.pulse.android.data.api.PulseException
import com.fly97.pulse.android.data.api.PulseHttpException
import com.fly97.pulse.android.data.api.userMessage
import com.fly97.pulse.android.data.cache.MessageCache
import com.fly97.pulse.android.data.device.DeviceRegistrar
import com.fly97.pulse.android.data.model.Channel
import com.fly97.pulse.android.data.model.QuietHours
import com.fly97.pulse.android.data.model.ServerSettings
import com.fly97.pulse.android.data.model.UpdateSettingsRequest
import com.fly97.pulse.android.data.prefs.AccentScheme
import com.fly97.pulse.android.data.prefs.LocalPrefs
import com.fly97.pulse.android.data.prefs.PrefsStore
import com.fly97.pulse.android.data.prefs.ThemeMode
import com.fly97.pulse.android.data.push.PushManager
import com.fly97.pulse.android.data.session.SessionStore
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val serverUrl: String = "",
    val loadingServer: Boolean = true,
    val serverSettings: ServerSettings? = null,
    val channels: List<Channel> = emptyList(),
    val saving: Boolean = false,
    val loggingOut: Boolean = false,
    val pushConfigured: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
    val expired: Boolean = false,
)

/** 设置：服务端同步设置（主题/默认频道/免打扰）、本地偏好（强调色/列表密度/自动标读）、FCM 权限与退出登录。 */
class SettingsViewModel(
    private val api: PulseApi,
    private val store: SessionStore,
    private val cache: MessageCache,
    private val deviceRegistrar: DeviceRegistrar,
    private val prefsStore: PrefsStore,
    private val authState: MutableStateFlow<Boolean>,
    private val notice: MutableStateFlow<String?>,
    private val appContext: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(
        SettingsUiState(
            serverUrl = store.serverUrl,
            pushConfigured = PushManager.isConfigured(appContext),
            notificationsEnabled = PushManager.notificationsEnabled(appContext),
        ),
    )
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()
    val localPrefs: StateFlow<LocalPrefs> = prefsStore.state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loadingServer = it.serverSettings == null,
                    pushConfigured = PushManager.isConfigured(appContext),
                    notificationsEnabled = PushManager.notificationsEnabled(appContext),
                )
            }
            try {
                val settingsDef = async { api.fetchSettings() }
                val channelsDef = async { runCatching { api.fetchChannels() }.getOrDefault(emptyList()) }
                val settings = settingsDef.await()
                val channels = channelsDef.await()
                prefsStore.setTheme(ThemeMode.fromWire(settings.theme))
                _state.update {
                    it.copy(
                        loadingServer = false,
                        serverSettings = settings,
                        channels = channels,
                    )
                }
            } catch (e: PulseException) {
                _state.update { it.copy(loadingServer = false) }
                if (e is PulseHttpException && e.status == 401) {
                    _state.update { it.copy(expired = true) }
                } else {
                    _state.update { it.copy(error = e.userMessage()) }
                }
            }
        }
    }

    fun refreshPushState() {
        _state.update {
            it.copy(
                pushConfigured = PushManager.isConfigured(appContext),
                notificationsEnabled = PushManager.notificationsEnabled(appContext),
            )
        }
    }

    fun updateTheme(mode: ThemeMode) {
        prefsStore.setTheme(mode)
        patchServer(UpdateSettingsRequest(theme = mode.wire))
    }

    fun updateDefaultChannel(slug: String) {
        patchServer(UpdateSettingsRequest(default_channel = slug))
    }

    fun updateQuietHours(quiet: QuietHours) {
        patchServer(UpdateSettingsRequest(quiet_hours = quiet))
    }

    fun setAccent(accent: AccentScheme) = prefsStore.setAccent(accent)

    fun setCompactList(compact: Boolean) = prefsStore.setCompactList(compact)

    fun setMarkReadOnOpen(enabled: Boolean) = prefsStore.setMarkReadOnOpen(enabled)

    private fun patchServer(req: UpdateSettingsRequest) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            try {
                val updated = api.updateSettings(req)
                prefsStore.setTheme(ThemeMode.fromWire(updated.theme))
                _state.update { it.copy(saving = false, serverSettings = updated) }
            } catch (e: PulseException) {
                _state.update { it.copy(saving = false) }
                if (e is PulseHttpException && e.status == 401) {
                    _state.update { it.copy(expired = true) }
                } else {
                    _state.update { it.copy(error = "保存失败：${e.userMessage()}") }
                }
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun clearNotice() {
        _state.update { it.copy(notice = null) }
    }

    fun logout() {
        if (_state.value.loggingOut) return
        _state.update { it.copy(loggingOut = true) }
        viewModelScope.launch {
            deviceRegistrar.unregisterOnLogout()
            deviceRegistrar.clearShownNotifications()
            var failure: String? = null
            try {
                api.logout()
            } catch (e: PulseException) {
                val http = e as? PulseHttpException
                if (http == null || http.status != 401) {
                    failure = "服务端会话撤销失败（${e.userMessage()}），本地登录信息已清除"
                }
            }
            store.clearSession()
            runCatching { cache.clear() }
            runCatching { prefsStore.clear() }
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            }
            if (failure != null) notice.value = failure
            authState.value = false
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PulseApp
                SettingsViewModel(
                    app.api,
                    app.sessionStore,
                    app.messageCache,
                    app.deviceRegistrar,
                    app.prefsStore,
                    app.authState,
                    app.notice,
                    app.applicationContext,
                )
            }
        }
    }
}
