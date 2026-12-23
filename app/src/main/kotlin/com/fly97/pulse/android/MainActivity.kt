package com.fly97.pulse.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.fly97.pulse.android.ui.nav.PulseRoot
import com.fly97.pulse.android.ui.theme.PulseTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeMessageIntent(intent)
        setContent {
            PulseTheme {
                PulseRoot(app = application as PulseApp)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeMessageIntent(intent)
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
