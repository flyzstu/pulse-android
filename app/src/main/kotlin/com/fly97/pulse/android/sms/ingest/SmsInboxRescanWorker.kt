package com.fly97.pulse.android.sms.ingest

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.fly97.pulse.android.PulseApp

class SmsInboxRescanWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? PulseApp ?: return Result.success()
        if (!app.smsCoordinator.prefs.current.enabled) return Result.success()
        app.smsCoordinator.catchUpInbox(limit = 100)
        return Result.success()
    }

    companion object {
        const val TAG = "pulse-sms-catchup"
    }
}
