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
import com.fly97.pulse.android.R
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * FCM 接收：展示本地通知，点击进入对应消息详情。
 * 注意：服务端目前没有 FCM token 注册与下发接口（见 README），
 * onNewToken 只记录日志，不上传——不虚构可用推送链路。
 */
class PulseFcmService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        val payload = PushPayload.from(message.data) ?: return
        showNotification(payload)
    }

    override fun onNewToken(token: String) {
        Log.i(TAG, "FCM token 已刷新；服务端未实现 token 注册接口，暂不上传")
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
