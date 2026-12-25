package com.fly97.pulse.android.data.push

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlin.coroutines.resume
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

/**
 * Firebase 与系统推送权限/电池白名单工具：
 * - 存在 `app/google-services.json` 时，初始化 Firebase 并创建通知渠道；
 * - 缺失时工程照常构建、运行，所有方法静默降级；
 * - 带超时的令牌探测用于设置页实时展示 FCM 连通状态（防国内无代理时无限挂起）。
 */
object PushManager {
    const val CHANNEL_ID = "pulse_messages"
    const val BG_SYNC_CHANNEL_ID = "pulse_bg_sync"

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

    fun ensureBackgroundSyncChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(BG_SYNC_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            BG_SYNC_CHANNEL_ID,
            "后台长连接保活",
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            description = "弱网或无 FCM 时维持省电长连接的静默常驻通知"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * 读取本机当前 FCM 注册令牌；带 8 秒超时并返回明确诊断错误（便于设置页展示 FCM 连通状态）。
     */
    suspend fun fetchRegistrationTokenResult(
        context: Context,
        timeoutMs: Long = 8_000L,
    ): Result<String> {
        if (!isConfigured(context)) {
            return Result.failure(IllegalStateException("未内置 Firebase 配置（google-services.json）"))
        }
        return try {
            withTimeout(timeoutMs) {
                suspendCancellableCoroutine { continuation ->
                    try {
                        FirebaseMessaging.getInstance().token
                            .addOnSuccessListener { token ->
                                if (!continuation.isActive) return@addOnSuccessListener
                                if (token.isNullOrBlank()) {
                                    continuation.resume(Result.failure(IllegalStateException("FCM 返回空令牌")))
                                } else {
                                    continuation.resume(Result.success(token))
                                }
                            }
                            .addOnFailureListener { err ->
                                if (continuation.isActive) {
                                    continuation.resume(Result.failure(err))
                                }
                            }
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resume(Result.failure(e))
                    }
                }
            }
        } catch (_: TimeoutCancellationException) {
            Result.failure(IllegalStateException("连接 Google FCM 超时（可能当前网络无法访问 Google 服务）"))
        }
    }

    /** 兼容旧调用：失败一律返回 null。 */
    suspend fun fetchRegistrationToken(context: Context): String? =
        fetchRegistrationTokenResult(context).getOrNull()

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

    /** 本应用是否已加入系统「忽略电池优化 / 不受限制」白名单。 */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /** 一键调起系统电池优化白名单授权（摩托罗拉 MYUI / Hello UI 直接生效），失败回退应用详情页。 */
    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val direct = runCatching {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.isSuccess
        if (direct) return true
        return runCatching {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }.isSuccess
    }
}
