package com.fly97.pulse.android.data.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.fly97.pulse.android.PulseApp
import kotlinx.coroutines.launch

/**
 * 通知“标为已读”快捷操作接收器。
 *
 * - `android:exported=false`：外部应用无法直接触发（防伪造广播）；
 * - 入口三重校验：消息 id 必须是合法 UUID、必须携带通知 id、必须处于登录态；
 *   消息归属最终由服务端按会话裁定（越权/不存在 → 失败）；
 * - **调用失败保留原通知**（不取消），用户可重试或划掉；
 * - 成功才取消对应通知。
 */
class MarkReadReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? PulseApp ?: return
        val messageId = intent.getStringExtra(EXTRA_MESSAGE_ID)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, Int.MIN_VALUE)
        val channel = intent.getStringExtra(EXTRA_CHANNEL) ?: "pulse"
        if (messageId == null || !NotificationHelper.isValidMessageId(messageId)) return
        if (notificationId == Int.MIN_VALUE) return
        if (!app.sessionStore.hasSession()) {
            Log.i(TAG, "未登录，忽略标为已读操作（保留通知）")
            return
        }

        val pendingResult = goAsync()
        app.appScope.launch {
            try {
                app.api.updateMessage(messageId, status = "read")
                // 成功：取消该子通知并同步频道摘要（计数减少/清空撤销）。
                NotificationHelper.onChildHandled(context, channel, notificationId)
                Log.i(TAG, "通知快捷标读成功: $messageId")
            } catch (e: Exception) {
                // 失败保留通知（含摘要），用户可重试或手动划掉。
                Log.w(TAG, "通知快捷标读失败，保留通知: ${e.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_MESSAGE_ID = "message_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
        const val EXTRA_CHANNEL = "channel"
        private const val TAG = "PulseNotify"
    }
}
