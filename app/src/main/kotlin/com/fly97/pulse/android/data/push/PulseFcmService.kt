package com.fly97.pulse.android.data.push

import android.util.Log
import com.fly97.pulse.android.PulseApp
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * FCM 接收：按频道分组展示通知（[NotificationHelper]），点击进入对应消息详情，
 * 附带“标为已读”快捷操作。退出登录后忽略一切在途推送（令牌已服务端解绑，
 * 这里兜底不展示）。onNewToken 经会话 + CSRF 接口上报轮换。
 */
class PulseFcmService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        // 退出登录后不再展示推送：进程残留、解绑前在途的消息一律丢弃。
        val app = applicationContext as? PulseApp
        if (app == null || !app.sessionStore.hasSession()) {
            Log.i(TAG, "未登录状态收到推送，忽略（退出后不再展示）")
            return
        }
        val payload = PushPayload.from(message.data)
        if (payload == null) {
            Log.i(TAG, "drop push: empty title/body keys=${message.data.keys}")
            return
        }
        Log.i(TAG, "received message_id=${payload.messageId} channel=${payload.channel} priority=${payload.priority}")
        NotificationHelper.show(this, payload)
    }

    override fun onNewToken(token: String) {
        val app = applicationContext as? PulseApp ?: return
        if (!PushManager.isConfigured(this)) return
        if (!app.sessionStore.hasSession()) {
            Log.i(TAG, "FCM token 已刷新；未登录，留待下次登录时上报")
            return
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            app.deviceRegistrar.rotateToken(token)
        }
        Log.i(TAG, "FCM token 已刷新，已上报轮换")
    }

    companion object {
        private const val TAG = "PulseFcm"
    }
}
