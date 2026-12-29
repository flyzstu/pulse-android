package com.fly97.pulse.android.sms.core

import com.fly97.pulse.android.sms.data.SmsForwardStatus
import com.fly97.pulse.android.sms.data.SmsRuleEntity
import com.fly97.pulse.android.sms.data.SmsRuleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsCoreTest {

    @Test
    fun contentFingerprintNormalizesWhitespaceAndDifferentiatesOtp() {
        val fp1 = ContentFingerprint.compute("10698000", "【招商银行】验证码  482910\n5分钟内有效")
        val fp2 = ContentFingerprint.compute(" 10698000 ", "【招商银行】验证码 482910 5分钟内有效")
        val fp3 = ContentFingerprint.compute("10698000", "【招商银行】验证码 999999 5分钟内有效")
        assertEquals(fp1, fp2)
        assertFalse(fp1 == fp3)
        assertTrue(
            ContentFingerprint.isSameMessage(
                SmsIdentity(null, fp1, 1_000_000L),
                SmsIdentity(42L, fp2, 1_036_000L),
            ),
        )
    }

    @Test
    fun ingestPolicyHonorsSevenDayWindowAndStatus() {
        val now = 1_700_000_000_000L
        assertTrue(IngestPolicy.shouldForwardOnCatchUp(now - 3600_000L, now, replayEnabled = true))
        assertFalse(IngestPolicy.shouldForwardOnCatchUp(now - IngestPolicy.BACKFILL_WINDOW_MS - 1_000L, now, replayEnabled = true))
        assertFalse(IngestPolicy.shouldForwardOnCatchUp(now - 1_000L, now, replayEnabled = false))
        assertTrue(IngestPolicy.shouldRequeueExisting(SmsForwardStatus.FAILED))
        assertFalse(IngestPolicy.shouldRequeueExisting(SmsForwardStatus.SUCCESS))
        assertFalse(IngestPolicy.shouldRequeueExisting(SmsForwardStatus.SKIPPED))
    }

    @Test
    fun ruleMatcherBlacklistOverridesWhitelistAndParsesExtraTags() {
        val rules = listOf(
            SmsRuleEntity(id = 1, name = "广告拦截", type = SmsRuleType.BLACKLIST, contentKeyword = "退订回T"),
            SmsRuleEntity(id = 2, name = "招行", type = SmsRuleType.WHITELIST, contentKeyword = "招商银行", extraTags = "#Bank, otp , bank"),
        )
        val blocked = RuleMatcher.decide(forwardAll = true, rules = rules, sender = "1069", body = "招商银行促销，退订回T")
        assertFalse(blocked.shouldForward)

        val matched = RuleMatcher.decide(forwardAll = false, rules = rules, sender = "95555", body = "【招商银行】验证码 123456")
        assertTrue(matched.shouldForward)
        assertEquals(2L, matched.matchedRule?.id)
        assertEquals(listOf("bank", "otp"), RuleMatcher.parseTags(matched.matchedRule?.extraTags.orEmpty()))
    }
}
