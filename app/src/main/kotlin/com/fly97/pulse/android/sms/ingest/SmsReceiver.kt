package com.fly97.pulse.android.sms.ingest

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Telephony
import android.util.Log
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.sms.core.ContentFingerprint
import com.fly97.pulse.android.sms.core.SimHelper
import kotlinx.coroutines.launch

/** 系统短信到达广播接收器：开关未启用时直接返回，不影响普通通知用户。 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val app = context.applicationContext as? PulseApp ?: return
        if (!app.smsCoordinator.prefs.current.enabled) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        val sender = messages.firstNotNullOfOrNull { it.originatingAddress } ?: return
        val body = messages.joinToString("") { it.displayMessageBody.orEmpty() }
        val receivedAt = messages.maxOfOrNull { it.timestampMillis } ?: System.currentTimeMillis()
        val simInfo = SimHelper.extractSimInfo(context, intent)

        val pendingResult = goAsync()
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Pulse:SmsReceiverWakeLock")?.apply {
            setReferenceCounted(false)
            try { acquire(25_000L) } catch (_: Exception) {}
        }

        val coordinator = app.smsCoordinator
        coordinator.scope.launch {
            try {
                val systemId = coordinator.inboxScanner.findSystemId(
                    address = sender,
                    body = body,
                    aroundDate = receivedAt,
                    windowMs = ContentFingerprint.DEDUP_WINDOW_MS,
                )
                coordinator.handleIncomingSms(
                    sender = sender,
                    body = body,
                    receivedAt = receivedAt,
                    simSlot = simInfo.slot,
                    receiverPhone = simInfo.phoneNumber,
                    simDisplayName = simInfo.displayName,
                    systemSmsId = systemId,
                )
            } catch (e: Exception) {
                Log.e(TAG, "处理短信失败", e)
            } finally {
                try {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                } catch (_: Exception) {}
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "PulseSmsReceiver"
    }
}
