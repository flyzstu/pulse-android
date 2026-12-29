package com.fly97.pulse.android.sms.forward

import com.fly97.pulse.android.data.push.NotificationDeduper
import com.fly97.pulse.android.data.push.OtpExtractor
import com.fly97.pulse.android.sms.core.ContentFingerprint
import com.fly97.pulse.android.sms.core.RuleMatcher
import com.fly97.pulse.android.sms.data.SmsForwardConfig
import com.fly97.pulse.android.sms.data.SmsForwardPrefs
import com.fly97.pulse.android.sms.data.SmsForwardStatus
import com.fly97.pulse.android.sms.data.SmsMessageDao
import com.fly97.pulse.android.sms.data.SmsMessageEntity

/**
 * 短信转发执行引擎：
 * - 发出前再次跨路径查重（systemSmsId 优先，回退指纹 + 5 分钟窗）；
 * - 自动汇总默认标签 + 卡槽标签 + OTP 标签 + 规则附加标签；
 * - 发送成功后立即把远端 message.id 注册到 [NotificationDeduper]，防止本机收到推送时自环重复弹窗。
 */
class SmsForwardEngine(
    private val messageDao: SmsMessageDao,
    private val prefs: SmsForwardPrefs,
    private val forwarder: PulseSmsForwarder,
    private val notificationDeduper: NotificationDeduper,
) {
    fun buildTags(
        config: SmsForwardConfig,
        message: SmsMessageEntity,
        ruleExtraTags: String = "",
        hasOtp: Boolean,
    ): List<String> {
        val out = LinkedHashSet<String>()
        out.addAll(RuleMatcher.parseTags(config.defaultTags))
        if (config.appendSimSlotTag && message.simSlot != null) {
            out.add("sim${message.simSlot}")
        }
        if (config.appendOtpTag && hasOtp) {
            out.add("otp")
        }
        out.addAll(RuleMatcher.parseTags(ruleExtraTags))
        out.addAll(RuleMatcher.parseTags(message.appliedTags))
        return out.take(10)
    }

    suspend fun forward(message: SmsMessageEntity, ruleExtraTags: String = ""): SmsMessageEntity {
        if (message.status == SmsForwardStatus.SUCCESS) return message

        val fingerprint = message.fingerprint ?: ContentFingerprint.compute(message.sender, message.body)
        val duplicate: SmsMessageEntity? =
            (if (message.systemSmsId != null) {
                messageDao.getBySystemSmsIdExcluding(message.systemSmsId, message.id)
            } else {
                null
            }) ?: messageDao.findByFingerprintExcluding(
                fingerprint = fingerprint,
                from = message.receivedAt - ContentFingerprint.DEDUP_WINDOW_MS,
                to = message.receivedAt + ContentFingerprint.DEDUP_WINDOW_MS,
                excludeId = message.id,
            )

        if (duplicate != null &&
            (duplicate.status == SmsForwardStatus.SUCCESS || duplicate.status == SmsForwardStatus.PENDING)
        ) {
            val skipped = message.copy(
                status = SmsForwardStatus.SKIPPED,
                lastError = "重复短信：已有记录 id=${duplicate.id}（${duplicate.status}），跳过外发",
            )
            messageDao.update(skipped)
            return skipped
        }

        val config = prefs.current
        if (!config.tokenReady) {
            val failed = message.copy(
                status = SmsForwardStatus.FAILED,
                attempts = message.attempts + 1,
                lastError = "尚未绑定 Pulse 频道令牌，请在「管理 → 本机短信源」完成绑定",
            )
            messageDao.update(failed)
            return failed
        }

        val hasOtp = OtpExtractor.extract(message.sender, message.body) != null
        val tags = buildTags(config, message, ruleExtraTags, hasOtp)

        return when (val result = forwarder.send(config, message.copy(fingerprint = fingerprint), tags, hasOtp)) {
            is PulseSmsForwarder.Result.Success -> {
                // 防本机自环：标记远端消息 ID 已在本机处理，后续 WS/FCM 推回本机时静默不弹窗。
                if (result.remoteMessageId.isNotBlank()) {
                    notificationDeduper.claimNotification(result.remoteMessageId, 0L)
                }
                val updated = message.copy(
                    status = SmsForwardStatus.SUCCESS,
                    attempts = message.attempts + 1,
                    appliedTags = tags.joinToString(","),
                    forwardedAt = System.currentTimeMillis(),
                    remoteMessageId = result.remoteMessageId.ifBlank { null },
                    lastError = null,
                    fingerprint = fingerprint,
                )
                messageDao.update(updated)
                updated
            }

            is PulseSmsForwarder.Result.Failure -> {
                val updated = message.copy(
                    status = SmsForwardStatus.FAILED,
                    attempts = message.attempts + 1,
                    appliedTags = tags.joinToString(","),
                    lastError = result.message.take(400),
                    fingerprint = fingerprint,
                )
                messageDao.update(updated)
                updated
            }
        }
    }
}
