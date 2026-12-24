package com.fly97.pulse.android.data.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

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

    /**
     * 读取本机当前 FCM 注册令牌；未配置 Firebase、Play 服务缺失或
     * 获取失败一律返回 null（调用方据此静默跳过，不上传任何内容）。
     */
    suspend fun fetchRegistrationToken(context: Context): String? =
        suspendCancellableCoroutine { continuation ->
            if (!isConfigured(context)) {
                continuation.resume(null)
                return@suspendCancellableCoroutine
            }
            try {
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { token ->
                        if (continuation.isActive) continuation.resume(token)
                    }
                    .addOnFailureListener {
                        if (continuation.isActive) continuation.resume(null)
                    }
            } catch (e: Exception) {
                if (continuation.isActive) continuation.resume(null)
            }
        }

    /** 系统通知开关是否打开（Android 13+ 还取决于运行时授予的通知权限）。 */
    fun notificationsEnabled(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled()
    }

    /** 打开本应用的系统通知设置页，供权限被永久拒绝后手动开启。 */
    fun openNotificationSettings(context: Context): Boolean = runCatching {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.isSuccess
}
