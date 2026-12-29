package com.fly97.pulse.android.sms.core

import java.security.MessageDigest
import kotlin.math.abs

/**
 * 短信正文指纹：sender + 规范化 body 的稳定哈希。
 * 验证码是 body 的一部分，因此同号码同模板但验证码不同时指纹必然不同。
 */
object ContentFingerprint {

    /** 回退去重时间窗 5 分钟，覆盖广播 PDU 时间与系统收件箱 date 的偏差。 */
    const val DEDUP_WINDOW_MS: Long = 5 * 60 * 1000L

    fun normalize(body: String): String = body.trim().replace(Regex("\\s+"), " ")

    /** SHA-256 前 16 字节 hex（32 字符） */
    fun compute(sender: String, body: String): String {
        val raw = sender.trim() + " " + normalize(body)
        val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }.take(32)
    }

    fun isSameMessage(a: SmsIdentity, b: SmsIdentity): Boolean {
        if (a.systemSmsId != null && b.systemSmsId != null && a.systemSmsId == b.systemSmsId) return true
        if (a.fingerprint.isBlank() || b.fingerprint.isBlank()) return false
        return a.fingerprint == b.fingerprint && abs(a.receivedAt - b.receivedAt) <= DEDUP_WINDOW_MS
    }
}

data class SmsIdentity(
    val systemSmsId: Long?,
    val fingerprint: String,
    val receivedAt: Long,
)
