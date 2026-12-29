package com.fly97.pulse.android.sms.ingest

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.sms.data.SmsForwardStatus

class SmsForwardWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val messageId = inputData.getLong(KEY_MESSAGE_ID, -1L)
        if (messageId <= 0L) return Result.failure()

        val app = applicationContext as? PulseApp ?: return Result.failure()
        val coordinator = app.smsCoordinator
        val message = coordinator.messageDao.getById(messageId) ?: return Result.success()
        if (message.status == SmsForwardStatus.SUCCESS || message.status == SmsForwardStatus.SKIPPED) {
            return Result.success()
        }

        val updated = coordinator.forwardEngine.forward(message, message.appliedTags)
        val maxAttempts = coordinator.prefs.current.maxAttempts
        return when {
            updated.status == SmsForwardStatus.SUCCESS || updated.status == SmsForwardStatus.SKIPPED -> Result.success()
            updated.attempts < maxAttempts -> Result.retry()
            else -> Result.failure()
        }
    }

    companion object {
        const val KEY_MESSAGE_ID = "sms_message_id"
        const val TAG = "pulse-sms-forward"
    }
}
