package com.fly97.pulse.android.data.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fly97.pulse.android.MainActivity
import com.fly97.pulse.android.R
import java.util.UUID

/**
 * 通知展示：
 * - **按频道分组**：每个 Pulse 频道一个系统通知渠道（`pulse_<slug>`），
 *   通知挂 `setGroup` 归入该频道分组；
 * - **标为已读快捷操作**：投递给非导出的 [MarkReadReceiver]（外部应用无法触发），
 *   点通知本体则进入对应消息详情；
 * - 消息 id 必须是合法 UUID 才附加操作/跳转，防外部伪造 extra。
 */
object NotificationHelper {

    /** 频道 slug → 安全标识：仅 [a-z0-9_-]，截断 64，空则回退 pulse。 */
    fun sanitizeChannel(channel: String): String {
        val cleaned = channel.trim().lowercase().map { c ->
            if (c in 'a'..'z' || c in '0'..'9' || c == '_' || c == '-') c else '-'
        }.joinToString("").trim('-')
        return cleaned.take(64).ifEmpty { "pulse" }
    }

    fun channelId(channel: String): String = "pulse_" + sanitizeChannel(channel)

    fun groupKey(channel: String): String = "pulse_channel_" + sanitizeChannel(channel)

    /** 消息 id 必须是合法 UUID（防外部伪造 extra 触发跳转/标读）。 */
    fun isValidMessageId(id: String?): Boolean {
        if (id.isNullOrBlank() || id.length > 64) return false
        return try {
            UUID.fromString(id)
            true
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    /**
     * 展示一条通知；无权限/被系统关闭时返回 null（不抛错）。
     * 返回通知 id，便于调用方（测试/后续）核对。
     */
    fun show(context: Context, payload: PushPayload): Int? {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return null

        ensureChannel(context, payload.channel)
        val notificationId = payload.messageId?.hashCode() ?: payload.hashCode()
        val notification = build(context, payload, notificationId)
        return runCatching {
            manager.notify(notificationId, notification)
            notificationId
        }.getOrNull()
    }

    private fun build(context: Context, payload: PushPayload, notificationId: Int): android.app.Notification {
        val high = payload.priority == "high" || payload.priority == "critical"
        val builder = NotificationCompat.Builder(context, channelId(payload.channel))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(payload.title)
            .setContentText(payload.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(payload.body))
            .setPriority(if (high) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setGroup(groupKey(payload.channel)) // 按频道分组
            .setAutoCancel(true)

        val messageId = payload.messageId
        if (messageId != null && isValidMessageId(messageId)) {
            builder.setContentIntent(tapIntent(context, messageId, notificationId))
            builder.addAction(markReadAction(context, messageId, notificationId))
        }
        return builder.build()
    }

    /** 点击通知本体 → 打开对应消息详情（explicit组件，immutable PendingIntent）。 */
    private fun tapIntent(context: Context, messageId: String, notificationId: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_MESSAGE_ID, messageId)
        }
        return PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** “标为已读”操作 → 非导出 [MarkReadReceiver]；失败时保留通知。 */
    private fun markReadAction(context: Context, messageId: String, notificationId: Int): NotificationCompat.Action {
        val intent = Intent(context, MarkReadReceiver::class.java).apply {
            putExtra(MarkReadReceiver.EXTRA_MESSAGE_ID, messageId)
            putExtra(MarkReadReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(R.drawable.ic_notification, "标为已读", pending).build()
    }

    fun ensureChannel(context: Context, channel: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val id = channelId(channel)
        if (manager.getNotificationChannel(id) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                id,
                "Pulse · " + sanitizeChannel(channel),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
    }
}
