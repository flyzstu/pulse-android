package com.fly97.pulse.android.data.push

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fly97.pulse.android.MainActivity
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.R
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * FCM 接收：展示本地通知，点击进入对应消息详情。
 * onNewToken 通过会话 + CSRF 接口（POST /api/v1/devices）上报轮换；
 * 无 Firebase 配置或未登录时静默跳过，服务端缺 FCM 配置时投递不产生。
 */
class PulseFcmService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        // 退出登录后不再展示推送：令牌已服务端解绑，这里再兜底一次
        // （进程残留、解绑前在途的消息一律丢弃）。
        val app = applicationContext as? PulseApp
        if (app == null || !app.sessionStore.hasSession()) {
            Log.i(TAG, "未登录状态收到推送，忽略（退出后不再展示）")
            return
        }
        val payload = PushPayload.from(message.data) ?: return
        showNotification(payload)
    }

    override fun onNewToken(token: String) {
        val app = applicationContext as? PulseApp ?: return
        if (!PushManager.isConfigured(this)) return
        if (!app.sessionStore.hasSession()) {
            Log.i(TAG, "FCM token 已刷新；未登录，留待下次登录时上报")
            return
        }
        // 一次性上报，失败仅记录（DeviceRegistrar 内部吞错）。
        CoroutineScope(Dispatchers.IO).launch {
            app.deviceRegistrar.rotateToken(token)
        }
        Log.i(TAG, "FCM token 已刷新，已上报轮换")
    }

    private fun showNotification(payload: PushPayload) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = NotificationManagerCompat.from(this)
        if (!manager.areNotificationsEnabled()) return

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            payload.messageId?.let { putExtra(MainActivity.EXTRA_MESSAGE_ID, it) }
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            payload.messageId?.hashCode() ?: payload.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val high = payload.priority == "high" || payload.priority == "critical"
        val notification = NotificationCompat.Builder(this, PushManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(payload.title)
            .setContentText(payload.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(payload.body))
            .setPriority(if (high) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        runCatching {
            manager.notify(payload.messageId?.hashCode() ?: payload.hashCode(), notification)
        }
    }

    companion object {
        private const val TAG = "PulseFcm"
    }
}
