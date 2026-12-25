package com.fly97.pulse.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.fly97.pulse.android.ui.nav.PulseRoot
import com.fly97.pulse.android.ui.theme.PulseTheme
import com.fly97.pulse.android.ui.viewmodels.LoginViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeMessageIntent(intent)
        consumeHandoffIntent(intent)
        val app = application as PulseApp
        setContent {
            val prefs by app.prefsStore.state.collectAsState()
            PulseTheme(
                themeMode = prefs.theme,
                accentScheme = prefs.accent,
            ) {
                PulseRoot(app = app)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeMessageIntent(intent)
        consumeHandoffIntent(intent)
    }

    /** 系统浏览器 SSO 回跳：pulse://auth/callback?code=... 交给登录页兑换会话令牌。 */
    private fun consumeHandoffIntent(intent: Intent?) {
        val code = LoginViewModel.codeFromHandoffUri(intent?.data?.toString()) ?: return
        (application as PulseApp).pendingHandoffCode.value = code
    }

    /** 通知点击进入：把消息 id 交给顶层导航，登录后自动跳转详情。 */
    private fun consumeMessageIntent(intent: Intent?) {
        val messageId = intent?.getStringExtra(EXTRA_MESSAGE_ID) ?: return
        (application as PulseApp).pendingMessageId.value = messageId
    }

    companion object {
        const val EXTRA_MESSAGE_ID = "message_id"
    }
}
