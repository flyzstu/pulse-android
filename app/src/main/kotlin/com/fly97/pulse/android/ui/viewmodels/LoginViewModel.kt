package com.fly97.pulse.android.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.fly97.pulse.android.BuildConfig
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.data.api.PulseApi
import com.fly97.pulse.android.data.api.PulseException
import com.fly97.pulse.android.data.api.PulseHttpException
import com.fly97.pulse.android.data.api.userMessage
import com.fly97.pulse.android.data.session.SessionStore
import java.net.URI
import java.net.URLEncoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LoginStep {
    /** 输入服务器地址 */
    URL,

    /** 连接中 / 验证会话中 */
    BUSY,

    /** OIDC 模式：提示打开登录页 */
    OIDC,

    /** OIDC 登录：等待系统浏览器完成 SSO 并回跳 */
    BROWSER,

    /** 令牌模式：粘贴会话令牌 */
    TOKEN,
}

data class LoginUiState(
    val step: LoginStep = LoginStep.URL,
    val busyLabel: String = "",
    val serverUrl: String = "",
    val authMode: String? = null,
    val browserUrl: String = "",
    val error: String? = null,
    val hasStoredSession: Boolean = false,
    val authenticated: Boolean = false,
)

/**
 * 登录流程：
 * 1. 连接服务器 GET /api/v1/auth/info 判断模式（oidc / token）；
 * 2. OIDC：系统浏览器打开 /api/v1/auth/login?handoff=android，SSO 完成后服务端经
 *    pulse://auth/callback 送回一次性回跳码，App 用 POST /api/v1/auth/handoff 换会话令牌。
 *    （Android WebView 不支持 WebAuthn，passkey 登录只能在系统浏览器完成。）
 * 3. token：粘贴服务端 PULSE_SESSION_TOKEN（仅 OIDC 未启用时可用）；
 * 4. 任何方式拿到令牌后都用 GET /api/v1/session 真实校验，通过才进入主界面。
 */
class LoginViewModel(
    private val api: PulseApi,
    private val store: SessionStore,
    private val authState: MutableStateFlow<Boolean>,
) : ViewModel() {

    private val _state = MutableStateFlow(
        LoginUiState(serverUrl = store.serverUrl, hasStoredSession = store.hasSession()),
    )
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    init {
        if (store.hasSession()) verifyStoredSession()
    }

    fun onServerUrlChange(url: String) {
        _state.update { it.copy(serverUrl = url, error = null) }
    }

    /** 连接并读取认证模式。 */
    fun connect() {
        val url = normalizeServerUrl(_state.value.serverUrl)
        if (url == null) {
            _state.update {
                it.copy(error = "请输入完整服务器地址，例如 https://pulse.example.com")
            }
            return
        }
        if (url.startsWith("http://") && !BuildConfig.DEBUG) {
            _state.update { it.copy(error = "正式构建仅允许 HTTPS 服务器地址") }
            return
        }
        runCatching { PulseApi.originOf(url) }.onFailure {
            _state.update { it.copy(error = "服务器地址无效：${it.serverUrl}") }
            return
        }
        _state.update {
            it.copy(step = LoginStep.BUSY, busyLabel = "正在连接服务器…", error = null)
        }
        store.saveServerUrl(url)
        viewModelScope.launch {
            try {
                val info = api.authInfo()
                when (info.mode) {
                    "oidc" -> _state.update {
                        it.copy(
                            step = LoginStep.OIDC,
                            authMode = "oidc",
                            serverUrl = url,
                            browserUrl = oidcStartUrl(url, info.login_url),
                        )
                    }
                    else -> _state.update {
                        it.copy(step = LoginStep.TOKEN, authMode = "token", serverUrl = url)
                    }
                }
            } catch (e: PulseException) {
                _state.update { it.copy(step = LoginStep.URL, error = e.userMessage()) }
            }
        }
    }

    /** 重试已保存会话的验证（网络故障后）。 */
    fun retryStoredSession() {
        if (store.hasSession()) verifyStoredSession() else connect()
    }

    fun startOidcLogin() {
        _state.update { it.copy(step = LoginStep.BROWSER, error = null) }
    }

    /** 浏览器完成 SSO 后经 pulse://auth/callback 送回一次性回跳码；在服务端换会话令牌。 */
    fun onHandoffCode(code: String) {
        val clean = code.trim()
        if (clean.isEmpty() || _state.value.authenticated) return
        _state.update { it.copy(step = LoginStep.BUSY, busyLabel = "正在完成登录…", error = null) }
        viewModelScope.launch {
            try {
                val token = api.exchangeHandoff(clean)
                finishLogin(token, LoginStep.BROWSER)
            } catch (e: PulseException) {
                _state.update {
                    it.copy(
                        step = LoginStep.OIDC,
                        hasStoredSession = store.hasSession(),
                        error = e.userMessage(),
                    )
                }
            }
        }
    }

    fun backToUrlStep() {
        _state.update {
            it.copy(step = LoginStep.URL, error = null, hasStoredSession = store.hasSession())
        }
    }

    fun backToOidcStep() {
        _state.update { it.copy(step = LoginStep.OIDC, error = null) }
    }

    /** 令牌模式登录。 */
    fun loginWithToken(rawToken: String) {
        val token = rawToken.trim()
        if (token.isEmpty()) {
            _state.update { it.copy(error = "请输入会话令牌") }
            return
        }
        finishLogin(token, LoginStep.TOKEN)
    }

    private fun verifyStoredSession() {
        _state.update { it.copy(step = LoginStep.BUSY, busyLabel = "正在验证会话…", error = null) }
        viewModelScope.launch {
            try {
                if (api.verifySession()) {
                    _state.update { it.copy(authenticated = true) }
                    authState.value = true
                } else {
                    store.clearSession()
                    _state.update {
                        it.copy(
                            step = LoginStep.URL,
                            hasStoredSession = false,
                            error = "登录已失效，请重新登录",
                        )
                    }
                }
            } catch (e: PulseException) {
                _state.update {
                    it.copy(
                        step = LoginStep.URL,
                        hasStoredSession = store.hasSession(),
                        error = e.userMessage(),
                    )
                }
            }
        }
    }

    private fun finishLogin(token: String, returnStep: LoginStep) {
        _state.update { it.copy(step = LoginStep.BUSY, busyLabel = "正在验证会话…", error = null) }
        viewModelScope.launch {
            // 验证通过前不持久化令牌：token 显式传给 verifySession，不经过存储。
            try {
                if (api.verifySession(token)) {
                    store.saveSessionToken(token)
                    _state.update { it.copy(authenticated = true, hasStoredSession = true) }
                    authState.value = true
                } else {
                    _state.update {
                        it.copy(
                            step = failureStep(returnStep),
                            hasStoredSession = store.hasSession(),
                            error = "服务器未确认该会话，请重试",
                        )
                    }
                }
            } catch (e: PulseException) {
                // 令牌未落盘，无需清理；回到可重试/可取消的步骤并展示原因。
                _state.update {
                    it.copy(
                        step = failureStep(returnStep),
                        hasStoredSession = store.hasSession(),
                        error = e.userMessage(),
                    )
                }
            }
        }
    }

    /** 校验失败后的落点：OIDC 失败回到提示页（可重开或取消），令牌模式留在输入页。 */
    private fun failureStep(returnStep: LoginStep): LoginStep =
        if (returnStep == LoginStep.BROWSER) LoginStep.OIDC else returnStep

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PulseApp
                LoginViewModel(app.api, app.sessionStore, app.authState)
            }
        }

        /**
         * OIDC 登录入口：带 handoff=android，服务端回调时不设浏览器 Cookie，
         * 而是把一次性回跳码经 pulse://auth/callback 送回 App。
         * redirect 仍指向 /api/v1/session（非 handoff 场景的兜底）。
         */
        fun oidcStartUrl(serverUrl: String, loginPath: String): String {
            val path = if (loginPath.startsWith("/")) loginPath else "/$loginPath"
            val redirect = URLEncoder.encode("/api/v1/session", Charsets.UTF_8)
            return "$serverUrl$path?redirect=$redirect&handoff=android"
        }

        /** 从 pulse://auth/callback?code=... 解析一次性回跳码；格式不符返回 null。 */
        fun codeFromHandoffUri(uri: String?): String? {
            if (uri.isNullOrBlank()) return null
            val parsed = try {
                URI(uri)
            } catch (e: Exception) {
                return null
            }
            if (!"pulse".equals(parsed.scheme, ignoreCase = true)) return null
            if (!"auth".equals(parsed.host, ignoreCase = true)) return null
            if (parsed.path != "/callback") return null
            val query = parsed.rawQuery ?: return null
            return query.split('&')
                .map { it.split('=', limit = 2) }
                .firstOrNull { it.size == 2 && it[0] == "code" }
                ?.get(1)
                ?.takeIf { it.isNotEmpty() }
        }

        /** 规范化服务器地址：补 https://、去尾斜杠；拒绝内嵌凭证、查询与片段。 */
        fun normalizeServerUrl(raw: String): String? {
            var s = raw.trim()
            if (s.isEmpty()) return null
            if ("://" in s && !s.startsWith("http://") && !s.startsWith("https://")) return null
            if ("://" !in s) s = "https://$s"
            // 去掉末尾斜杠，但不破坏 "https://" 本身。
            while (s.endsWith("/") && !s.endsWith("://")) s = s.dropLast(1)
            val uri = try {
                URI(s)
            } catch (e: Exception) {
                return null
            }
            if (uri.scheme != "http" && uri.scheme != "https") return null
            if (uri.host.isNullOrBlank()) return null
            if (uri.userInfo != null) return null
            if (uri.query != null || uri.fragment != null) return null
            return s
        }
    }
}
