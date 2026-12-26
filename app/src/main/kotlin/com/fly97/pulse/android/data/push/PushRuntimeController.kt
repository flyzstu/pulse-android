package com.fly97.pulse.android.data.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.data.prefs.PushMode
import java.util.concurrent.TimeUnit

/**
 * 后台推送运行时总控：按登录态 + [PushMode] 统一启停 [PushSyncService] 与 [EventCatchupWorker]。
 */
class PushRuntimeController(private val app: PulseApp) {

    fun syncRuntime() {
        val loggedIn = app.sessionStore.hasSession()
        val mode = app.prefsStore.state.value.pushMode
        if (!loggedIn) {
            stopAll()
            return
        }
        when (mode) {
            PushMode.FCM_ONLY -> {
                stopService()
                cancelCatchupWork()
            }

            PushMode.HYBRID -> {
                ensureServiceRunning()
                scheduleCatchupWork()
            }

            PushMode.POLL_ONLY -> {
                stopService()
                scheduleCatchupWork()
            }
        }
    }

    fun ensureServiceRunning() {
        if (!app.sessionStore.hasSession()) return
        if (app.prefsStore.state.value.pushMode != PushMode.HYBRID) return
        val intent = Intent(app, PushSyncService::class.java)
        runCatching {
            ContextCompat.startForegroundService(app, intent)
        }.onFailure { e ->
            Log.w(TAG, "无法启动后台保活服务: ${e.message}")
        }
    }

    fun stopAll() {
        stopService()
        cancelCatchupWork()
    }

    private fun stopService() {
        runCatching {
            app.stopService(Intent(app, PushSyncService::class.java))
        }
    }

    private fun scheduleCatchupWork() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<EventCatchupWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        runCatching {
            WorkManager.getInstance(app).enqueueUniquePeriodicWork(
                EventCatchupWorker.UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }.onFailure { e ->
            Log.w(TAG, "注册 WorkManager 失败: ${e.message}")
        }
    }

    private fun cancelCatchupWork() {
        runCatching {
            WorkManager.getInstance(app).cancelUniqueWork(EventCatchupWorker.UNIQUE_WORK_NAME)
        }
    }

    companion object {
        private const val TAG = "PulseRuntime"
    }
}

/** 开机或应用升级后，若用户已登录且启用了后台保活/定时拉取，自动恢复运行。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val app = context.applicationContext as? PulseApp ?: return
        app.pushRuntimeController.syncRuntime()
    }
}
