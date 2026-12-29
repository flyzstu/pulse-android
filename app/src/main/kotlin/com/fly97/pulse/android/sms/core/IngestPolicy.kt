package com.fly97.pulse.android.sms.core

import com.fly97.pulse.android.sms.data.SmsForwardStatus

/**
 * 补偿扫描的补发准入策略：
 * 回扫补发近 7 天未转发短信；更早的只归档不转发。
 */
object IngestPolicy {

    const val BACKFILL_WINDOW_MS: Long = 7L * 24 * 60 * 60 * 1000
    const val FUTURE_TOLERANCE_MS: Long = 5L * 60 * 1000
    const val MAX_STUCK_REQUEUE_PER_SCAN = 20

    fun shouldForwardOnCatchUp(
        receivedAt: Long,
        scanTimeMillis: Long,
        replayEnabled: Boolean = true,
    ): Boolean {
        if (!replayEnabled) return false
        return receivedAt >= scanTimeMillis - BACKFILL_WINDOW_MS &&
            receivedAt <= scanTimeMillis + FUTURE_TOLERANCE_MS
    }

    fun shouldRequeueExisting(status: SmsForwardStatus): Boolean =
        status == SmsForwardStatus.PENDING || status == SmsForwardStatus.FAILED
}
