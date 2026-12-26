package com.fly97.pulse.android.data.push

import android.os.PowerManager
import android.util.Log
import com.fly97.pulse.android.PulseApp
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * FCM 接收：按频道分组展示通知（[NotificationHelper]），经 [NotificationDeduper]
 * 与后台长连接 / WorkManager 兜底统一去重，点击进入对应消息详情并附带“标为已读”。
 *
 * 休眠加固：
 * - [onMessageReceived] 持短时 WakeLock 同步展示通知，防止 Doze 唤醒瞬间挂起；
 * - [onNewToken] 在 FCM 后台线程内同步等待上报（带超时与短 WakeLock），防止进程提前冻结导致令牌失步；
 * - [onDeletedMessages] 在 FCM 队列溢出丢包时触发一次增量补拉，避免离线/休眠过久漏推。
 */
class PulseFcmService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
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
        withShortWakeLock("pulse:fcm_msg", 5_000L) {
            app.deviceRegistrar.recordFcmMessageReceived()
            if (!app.notificationDeduper.claimNotification(payload.messageId)) {
                Log.i(TAG, "dedup drop fcm message_id=${payload.messageId}")
                return@withShortWakeLock
            }
            Log.i(TAG, "received message_id=${payload.messageId} channel=${payload.channel} priority=${payload.priority}")
            NotificationHelper.show(this, payload)
        }
    }

    override fun onDeletedMessages() {
        val app = applicationContext as? PulseApp ?: return
        if (!app.sessionStore.hasSession()) return
        Log.i(TAG, "FCM onDeletedMessages 触发，开始增量补拉")
        withShortWakeLock("pulse:fcm_catchup", 18_000L) {
            runBlocking(Dispatchers.IO) {
                val count = withTimeoutOrNull(15_000L) {
                    EventCatchupRunner.catchup(app, this@PulseFcmService)
                }
                Log.i(TAG, "FCM onDeletedMessages 补拉完成: notified=$count")
            }
        }
    }

    override fun onNewToken(token: String) {
        val app = applicationContext as? PulseApp ?: return
        if (!PushManager.isConfigured(this)) return
        if (!app.sessionStore.hasSession()) {
            Log.i(TAG, "FCM token 已刷新；未登录，留待下次登录时上报")
            return
        }
        // FCM 已在后台工作线程调用 onNewToken；同步等待上报完成可避免返回后进程立即被 Doze 挂起。
        withShortWakeLock("pulse:fcm_token", 18_000L) {
            runBlocking(Dispatchers.IO) {
                val completed = withTimeoutOrNull(15_000L) {
                    app.deviceRegistrar.rotateToken(token)
                    true
                } ?: false
                Log.i(TAG, "FCM token 轮换上报完成: completed=$completed")
            }
        }
    }

    private inline fun withShortWakeLock(tag: String, timeoutMs: Long, block: () -> Unit) {
        val pm = getSystemService(PowerManager::class.java)
        val wl = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag)?.apply {
            setReferenceCounted(false)
        }
        try {
            runCatching { wl?.acquire(timeoutMs) }
            block()
        } finally {
            if (wl?.isHeld == true) runCatching { wl.release() }
        }
    }

    companion object {
        private const val TAG = "PulseFcm"
    }
}
