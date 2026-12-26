package com.fly97.pulse.android.data.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fly97.pulse.android.MainActivity
import com.fly97.pulse.android.R
import com.fly97.pulse.android.data.model.Message
import com.fly97.pulse.android.ui.markdownSummary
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

    /** 频道摘要通知 id（与子通知 id 空间独立、频道间稳定唯一）。 */
    fun summaryId(channel: String): Int = ("pulse-summary:" + sanitizeChannel(channel)).hashCode()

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
            Log.i(TAG, "drop message_id=${payload.messageId}: POST_NOTIFICATIONS not granted")
            return null
        }
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) {
            Log.i(TAG, "drop message_id=${payload.messageId}: notifications disabled by system")
            return null
        }

        ensureChannel(context, payload.channel)
        val notificationId = payload.messageId?.hashCode() ?: payload.hashCode()
        val notification = build(context, payload, notificationId)
        return runCatching {
            manager.notify(notificationId, notification)
            // 子通知发出后同步频道摘要（数量以系统当前活跃通知为准）。
            syncSummary(context, payload.channel)
            Log.i(TAG, "shown message_id=${payload.messageId} channel=${payload.channel} id=$notificationId")
            notificationId
        }.getOrElse { e ->
            Log.w(TAG, "notify failed message_id=${payload.messageId}", e)
            null
        }
    }

    private const val TAG = "PulseNotify"

    /**
     * 频道分组摘要：数量从系统活跃通知实时统计（自动涵盖用户划掉的情况），
     * 摘要被处理/清空时同步撤销或更新。
     */
    private fun syncSummary(context: Context, channel: String, excludeId: Int? = null) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val group = groupKey(channel)
        val active = runCatching { manager.activeNotifications.toList() }.getOrNull() ?: return
        val children = active.filter { status ->
            status.notification.group == group &&
                (status.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) == 0 &&
                status.id != excludeId
        }
        if (children.isEmpty()) {
            runCatching { manager.cancel(summaryId(channel)) }
            return
        }
        val summary = NotificationCompat.Builder(context, channelId(channel))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Pulse · " + sanitizeChannel(channel))
            .setContentText("${children.size} 条通知")
            .setNumber(children.size)
            .setGroup(group)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setContentIntent(inboxIntent(context))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        runCatching { manager.notify(summaryId(channel), summary) }
    }

    /** 摘要点击 → 打开收件箱（不带消息 extra）。 */
    private fun inboxIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            summaryId("inbox"),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * 子通知被处理（标读成功）：取消该通知并同步频道摘要——
     * 计数减少，清空则撤销摘要（已读/清除同步）。
     */
    fun onChildHandled(context: Context, channel: String, notificationId: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(notificationId) }
        syncSummary(context, channel, excludeId = notificationId)
    }

    /** 退出登录/清空：撤销全部通知（含各频道摘要）并重置统计。 */
    fun clearAll(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancelAll() }
    }

    /** 将服务端 Message（来自 WS / `/api/v1/events` 兜底）转为系统通知。 */
    fun showFromMessage(context: Context, message: Message): Int? {
        val summary = markdownSummary(message.body, maxLen = 180)
        val payload = PushPayload(
            messageId = message.id,
            title = message.title.ifBlank { "Pulse" },
            body = summary.ifBlank { message.title },
            channel = message.channel.ifBlank { "pulse" },
            priority = message.priority.ifBlank { "normal" },
        )
        return show(context, payload)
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
        val validMessageId = messageId?.takeIf { isValidMessageId(it) }
        val otpCode = OtpExtractor.extract(title = payload.title, body = payload.body)
        if (otpCode != null) {
            builder.addAction(copyCodeAction(context, otpCode, validMessageId, notificationId, payload.channel))
        }
        if (validMessageId != null) {
            builder.setContentIntent(tapIntent(context, validMessageId, notificationId))
            builder.addAction(markReadAction(context, validMessageId, notificationId, payload.channel))
        }
        return builder.build()
    }

    /** “复制验证码”操作 → 非导出 [CopyCodeReceiver]；写入剪贴板并收起通知。 */
    private fun copyCodeAction(
        context: Context,
        code: String,
        messageId: String?,
        notificationId: Int,
        channel: String,
    ): NotificationCompat.Action {
        val intent = Intent(context, CopyCodeReceiver::class.java).apply {
            putExtra(CopyCodeReceiver.EXTRA_CODE, code)
            putExtra(CopyCodeReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(CopyCodeReceiver.EXTRA_CHANNEL, channel)
            if (messageId != null) {
                putExtra(CopyCodeReceiver.EXTRA_MESSAGE_ID, messageId)
            }
        }
        val pending = PendingIntent.getBroadcast(
            context,
            notificationId xor COPY_CODE_REQUEST_SALT,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(R.drawable.ic_notification, "复制 $code", pending).build()
    }

    private const val COPY_CODE_REQUEST_SALT = 0x5F3759DF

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
    private fun markReadAction(context: Context, messageId: String, notificationId: Int, channel: String): NotificationCompat.Action {
        val intent = Intent(context, MarkReadReceiver::class.java).apply {
            putExtra(MarkReadReceiver.EXTRA_MESSAGE_ID, messageId)
            putExtra(MarkReadReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(MarkReadReceiver.EXTRA_CHANNEL, channel)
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
