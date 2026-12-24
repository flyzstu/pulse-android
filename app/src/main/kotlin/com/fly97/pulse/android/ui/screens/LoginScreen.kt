package com.fly97.pulse.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.ui.viewmodels.LoginStep
import com.fly97.pulse.android.ui.viewmodels.LoginViewModel

/**
 * 登录页：可配置服务器地址 → 按 /auth/info 模式进入 OIDC 内嵌登录或令牌登录。
 */
@Composable
fun LoginScreen(
    onLogin: () -> Unit,
    notice: String? = null,
    onNoticeShown: () -> Unit = {},
    viewModel: LoginViewModel = viewModel(factory = LoginViewModel.Factory),
) {
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val app = LocalContext.current.applicationContext as PulseApp
    val uriHandler = LocalUriHandler.current

    // 系统浏览器完成 SSO 后经 pulse://auth/callback 回跳；一次性码交给 ViewModel 换会话令牌。
    LaunchedEffect(Unit) {
        app.pendingHandoffCode.collect { code ->
            if (code != null) {
                app.pendingHandoffCode.value = null
                viewModel.onHandoffCode(code)
            }
        }
    }

    LaunchedEffect(state.authenticated) {
        if (state.authenticated) onLogin()
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            snackbarHostState.showSnackbar(notice)
            onNoticeShown()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (state.step) {
                LoginStep.BUSY -> BusyContent(state.busyLabel)
                LoginStep.URL -> UrlContent(
                    serverUrl = state.serverUrl,
                    error = state.error,
                    hasStoredSession = state.hasStoredSession,
                    onUrlChange = viewModel::onServerUrlChange,
                    onConnect = viewModel::connect,
                    onRetrySession = viewModel::retryStoredSession,
                )

                LoginStep.OIDC -> OidcOfferContent(
                    error = state.error,
                    onOpenLogin = {
                        viewModel.startOidcLogin()
                        uriHandler.openUri(state.browserUrl)
                    },
                    onBack = viewModel::backToUrlStep,
                )

                LoginStep.BROWSER -> BrowserWaitContent(
                    error = state.error,
                    onReopen = { uriHandler.openUri(state.browserUrl) },
                    onBack = viewModel::backToOidcStep,
                )

                LoginStep.TOKEN -> TokenContent(
                    error = state.error,
                    onLogin = viewModel::loginWithToken,
                    onBack = viewModel::backToUrlStep,
                )
            }
        }
    }
}

@Composable
private fun BusyContent(label: String) {
    CircularProgressIndicator(modifier = Modifier.size(48.dp))
    Spacer(Modifier.height(16.dp))
    Text(text = label, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun UrlContent(
    serverUrl: String,
    error: String?,
    hasStoredSession: Boolean,
    onUrlChange: (String) -> Unit,
    onConnect: () -> Unit,
    onRetrySession: () -> Unit,
) {
    Text(text = "Pulse", style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(8.dp))
    Text(
        text = "连接你的 Pulse 服务器",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(24.dp))
    OutlinedTextField(
        value = serverUrl,
        onValueChange = onUrlChange,
        label = { Text("服务器地址") },
        placeholder = { Text("https://pulse.example.com") },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(16.dp))
    Button(onClick = onConnect, modifier = Modifier.fillMaxWidth()) {
        Text("连接")
    }
    if (hasStoredSession) {
        TextButton(onClick = onRetrySession) {
            Text("重试验证已保存的会话")
        }
    }
}

@Composable
private fun OidcOfferContent(
    error: String?,
    onOpenLogin: () -> Unit,
    onBack: () -> Unit,
) {
    Text(text = "OIDC 登录", style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(12.dp))
    Text(
        text = "该服务器启用了单点登录。点击下方按钮会在系统浏览器中打开登录页面，完成验证（passkey / 安全密钥）后会自动返回应用。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (error != null) {
        Spacer(Modifier.height(12.dp))
        Text(text = error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(24.dp))
    Button(onClick = onOpenLogin, modifier = Modifier.fillMaxWidth()) {
        Text("打开登录页面")
    }
    TextButton(onClick = onBack) {
        Text("返回")
    }
}

@Composable
private fun BrowserWaitContent(
    error: String?,
    onReopen: () -> Unit,
    onBack: () -> Unit,
) {
    Text(text = "在浏览器中完成登录", style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(12.dp))
    Text(
        text = "系统浏览器已打开登录页面。完成验证后会自动回到应用；若浏览器提示「打开 Pulse」，请选择允许。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (error != null) {
        Spacer(Modifier.height(12.dp))
        Text(text = error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(24.dp))
    CircularProgressIndicator(modifier = Modifier.size(48.dp))
    Spacer(Modifier.height(16.dp))
    Button(onClick = onReopen, modifier = Modifier.fillMaxWidth()) {
        Text("重新打开浏览器")
    }
    TextButton(onClick = onBack) {
        Text("返回")
    }
}

@Composable
private fun TokenContent(
    error: String?,
    onLogin: (String) -> Unit,
    onBack: () -> Unit,
) {
    var token by rememberSaveable { mutableStateOf("") }
    Text(text = "令牌登录", style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(12.dp))
    Text(
        text = "该服务器未启用 OIDC。请粘贴服务端配置的 PULSE_SESSION_TOKEN（即会话令牌）。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(24.dp))
    OutlinedTextField(
        value = token,
        onValueChange = { token = it },
        label = { Text("会话令牌") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(16.dp))
    Button(onClick = { onLogin(token) }, modifier = Modifier.fillMaxWidth()) {
        Text("登录")
    }
    TextButton(onClick = onBack) {
        Text("返回")
    }
}

