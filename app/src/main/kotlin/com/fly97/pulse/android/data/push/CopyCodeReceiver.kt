package com.fly97.pulse.android.data.push

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.fly97.pulse.android.PulseApp
import kotlinx.coroutines.launch

/**
 * 通知“复制验证码”快捷操作接收器。
 *
 * - `android:exported=false`：外部应用无法触发；
 * - 点击通知按钮后立即将验证码写入系统剪贴板、弹出提示并收起该通知；
 * - 若附带合法消息 UUID 且已登录，顺手在后台标为已读（失败不影响已完成的复制）。
 */
class CopyCodeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val code = intent.getStringExtra(EXTRA_CODE)
        if (!OtpExtractor.isValidCode(code)) return

        val clipboard = context.getSystemService(ClipboardManager::class.java)
        runCatching {
            clipboard?.setPrimaryClip(ClipData.newPlainText("验证码", code))
        }.onSuccess {
            Toast.makeText(context, "已复制验证码 $code", Toast.LENGTH_SHORT).show()
            Log.i(TAG, "已复制通知验证码 (len=${code!!.length})")
        }.onFailure { e ->
            Log.w(TAG, "复制验证码失败: ${e.message}")
        }

        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, Int.MIN_VALUE)
        val channel = intent.getStringExtra(EXTRA_CHANNEL) ?: "pulse"
        if (notificationId != Int.MIN_VALUE) {
            NotificationHelper.onChildHandled(context, channel, notificationId)
        }

        val app = context.applicationContext as? PulseApp ?: return
        val messageId = intent.getStringExtra(EXTRA_MESSAGE_ID)
        if (messageId == null || !NotificationHelper.isValidMessageId(messageId)) return
        if (!app.sessionStore.hasSession()) return

        val pendingResult = goAsync()
        app.appScope.launch {
            try {
                app.api.updateMessage(messageId, status = "read")
            } catch (e: Exception) {
                Log.w(TAG, "复制验证码后后台标读失败（忽略）: ${e.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_CODE = "otp_code"
        const val EXTRA_MESSAGE_ID = "message_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
        const val EXTRA_CHANNEL = "channel"
        private const val TAG = "PulseNotify"
    }
}
