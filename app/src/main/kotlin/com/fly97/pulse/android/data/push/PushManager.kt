package com.fly97.pulse.android.data.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.google.firebase.FirebaseApp

/**
 * Firebase 可选接入：
 * - 存在 `app/google-services.json` 时，google-services 插件在构建期生成配置，
 *   应用启动时初始化 Firebase 并创建通知渠道，FCM 可用；
 * - 缺失时工程照常构建、运行，所有方法静默降级，绝不因缺配置崩溃。
 */
object PushManager {
    const val CHANNEL_ID = "pulse_messages"

    /** Firebase 是否已成功初始化（未配置 google-services.json 时为 false）。 */
    fun isConfigured(context: Context): Boolean = FirebaseApp.getApps(context).isNotEmpty()

    /** Application 启动时调用：尽力初始化 Firebase（缺配置时吞掉异常）并建通知渠道。 */
    fun initIfConfigured(context: Context) {
        if (FirebaseApp.getApps(context).isEmpty()) {
            runCatching { FirebaseApp.initializeApp(context) }
        }
        if (isConfigured(context)) ensureChannel(context)
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL_ID, "消息通知", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Pulse 消息推送通知"
        }
        manager.createNotificationChannel(channel)
    }
}
