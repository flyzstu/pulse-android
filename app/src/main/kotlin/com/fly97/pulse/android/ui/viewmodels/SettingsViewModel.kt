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
import com.fly97.pulse.android.data.api.userMessage
import com.fly97.pulse.android.data.cache.MessageCache
import com.fly97.pulse.android.data.device.DeviceRegistrar
import com.fly97.pulse.android.data.push.PushManager
import com.fly97.pulse.android.data.session.SessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val serverUrl: String = "",
    val loggingOut: Boolean = false,
    val pushConfigured: Boolean = false,
    val notificationsEnabled: Boolean = false,
)

/** 设置：展示服务器地址、退出登录（撤销服务端会话 + 清理本地凭据与 WebView Cookie）。 */
class SettingsViewModel(
    private val api: PulseApi,
    private val store: SessionStore,
    private val cache: MessageCache,
    private val deviceRegistrar: DeviceRegistrar,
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

    /** 从系统通知设置返回或权限结果回调后刷新状态。 */
    fun refreshPushState() {
        _state.update {
            it.copy(
                pushConfigured = PushManager.isConfigured(appContext),
                notificationsEnabled = PushManager.notificationsEnabled(appContext),
            )
        }
    }

    fun logout() {
        if (_state.value.loggingOut) return
        _state.update { it.copy(loggingOut = true) }
        viewModelScope.launch {
            // 退出解绑：会话仍有效时先注销服务端 FCM 令牌（失败不阻断退出），
            // 并清理本机已展示的通知——退出后不再显示推送。
            deviceRegistrar.unregisterOnLogout()
            deviceRegistrar.clearShownNotifications()
            var failure: String? = null
            try {
                api.logout()
            } catch (e: PulseException) {
                // 401 表示会话已失效，等同登出成功；其余情况提示本地已清理。
                val http = e as? com.fly97.pulse.android.data.api.PulseHttpException
                if (http == null || http.status != 401) {
                    failure = "服务端会话撤销失败（${e.userMessage()}），本地登录信息已清除"
                }
            }
            store.clearSession()
            runCatching { cache.clear() }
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
                    app.authState,
                    app.notice,
                    app.applicationContext,
                )
            }
        }
    }
}
