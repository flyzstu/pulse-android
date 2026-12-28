package com.fly97.pulse.android.data.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtpExtractorTest {

    @Test
    fun extractsChineseVerificationCodes() {
        assertEquals(
            "482910",
            OtpExtractor.extract("iPhone短信 · 10690001", "【阿里云】您的验证码为：482910，5分钟内有效，请勿泄露。"),
        )
        assertEquals(
            "123456",
            OtpExtractor.extract("iPhone短信 · 10691234", "【微信】123456 是你的登录验证码，请勿告知他人。"),
        )
        assertEquals(
            "654321",
            OtpExtractor.extract("iPhone短信 · 95555", "【招商银行】您尾号8888的卡消费100.00元，动态密码：654321。"),
        )
        assertEquals(
            "9081",
            OtpExtractor.extract("通知", "【美团】校验码 9081（10分钟内有效）"),
        )
    }

    @Test
    fun extractsEnglishVerificationCodes() {
        assertEquals(
            "839201",
            OtpExtractor.extract("iPhone短信 · Google", "Your Google verification code is 839201."),
        )
        assertEquals(
            "582910",
            OtpExtractor.extract("iPhone短信 · Google", "G-582910 is your Google verification code."),
        )
        assertEquals(
            "4829",
            OtpExtractor.extract("Apple", "4829 is your Apple ID code. Do not share it."),
        )
        assertEquals(
            "774411",
            OtpExtractor.extract("Auth", "One-time OTP: 774411"),
        )
    }

    @Test
    fun extractsAlphanumericVerificationCodes() {
        assertEquals(
            "A9K2M7",
            OtpExtractor.extract("[腾讯云] 验证码 A9K2M7", "验证码：A9K2M7\n来源：腾讯云"),
        )
        assertEquals(
            "X4P9-K2L8",
            OtpExtractor.extract("[Linear] 验证码 X4P9-K2L8", "验证码：X4P9-K2L8\n来源：Linear"),
        )
        assertEquals(
            "V8K2M",
            OtpExtractor.extract("[Steam] 验证码 V8K2M", "Steam Guard code: V8K2M"),
        )
        assertEquals(
            "HQTKP",
            OtpExtractor.extract("[Steam] 验证码 HQTKP", "验证码：HQTKP\n来源：Steam Support <noreply@steampowered.com>"),
        )
        assertNull(
            OtpExtractor.extract(
                "[Supabase] 登录验证链接",
                "验证链接：[Confirm signup](https://auth.example.com/verify?code=482910&type=magiclink)\n来源：Supabase",
            ),
        )
        assertEquals(
            "1234-ABCD",
            OtpExtractor.extract("Auth", "Verification code: 1234-ABCD"),
        )
        assertEquals(
            "A12345",
            OtpExtractor.extract("Auth", "验证码：A12345"),
        )
        assertTrue(OtpExtractor.isValidCode("A9K2M7"))
        assertTrue(OtpExtractor.isValidCode("X4P9-K2L8"))
        assertTrue(OtpExtractor.isValidCode("HQTKP"))
        assertFalse(OtpExtractor.isValidCode("PEAA20264403Q000F0"))
        assertFalse(OtpExtractor.isValidCode("TLS13"))
    }

    @Test
    fun ignoresNonOtpNotificationsAndSenderNumbers() {
        assertNull(OtpExtractor.extract("iPhone短信 · 10690001", "【顺丰】您的包裹已由丰巢签收，请及时取件。"))
        assertNull(OtpExtractor.extract("CI Build", "Pipeline #106920 succeeded in 26s"))
        assertNull(OtpExtractor.extract("提醒", "订单金额 2026 元已到账"))
        assertNull(OtpExtractor.extract("Security", "Verification code expires in 15min over TLS13"))
    }
}
