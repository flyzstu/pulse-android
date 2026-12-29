package com.fly97.pulse.android.sms.ingest

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.fly97.pulse.android.PulseApp
import kotlinx.coroutines.launch

/** 不依赖 WorkManager 的 30 分钟兜底回扫闹钟，防国产 ROM 禁用 SystemJobService。 */
class SmsCatchUpAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? PulseApp ?: return
        if (!app.smsCoordinator.prefs.current.enabled) return

        val pending = goAsync()
        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Pulse:SmsAlarmCatchUp")
            ?.apply {
                setReferenceCounted(false)
                try { acquire(60_000L) } catch (_: Exception) {}
            }

        app.smsCoordinator.scope.launch {
            try {
                app.smsCoordinator.catchUpInbox(limit = 50, forceDirect = true)
            } catch (e: Exception) {
                Log.e(TAG, "闹钟补偿扫描失败：${e.message}", e)
            } finally {
                try { if (wakeLock?.isHeld == true) wakeLock.release() } catch (_: Exception) {}
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "PulseSmsCatchUpAlarm"
    }
}
