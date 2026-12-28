package com.fly97.pulse.android.data.push

/**
 * 从推送通知正文/标题中提取短信或邮件验证码（4~8 位数字，或带明确关键词上下文的字母数字验证码）。
 *
 * 规则：
 * 1. 必须包含中英文验证码关键词，避免把普通通知里的订单号、构建号、手机号误识别为验证码；
 * 2. 优先匹配紧邻关键词前后的 4~8 位独立数字；
 * 3. 次优先匹配紧邻关键词前后的 4~10 位字母数字混合码（如 `A9K2M7`、`X4P9-K2L8`、`V8K2M`）及 Steam Guard 5 位大写字母码；
 * 4. 仅在正文识别，避免标题里的发件人号码（如 `iPhone短信 · 10690001`）干扰；正文无命中时才回退标题。
 */
object OtpExtractor {

    private val KEYWORD_REGEX = Regex(
        """(验证码|校验码|动态码|动态密码|确认码|安全码|登录码|短信码|随机码|激活码|口令|steam\s*guard|verification\s*code|security\s*code|login\s*code|sign[- ]?in\s*code|passcode|one[- ]?time(?:\s*code|\s*password)?|\botp\b|\bcode\b|\bpin\b)""",
        RegexOption.IGNORE_CASE,
    )

    // 关键词在后置数字之前（允许中间有冒号、空格、“为/是/is/:”等连接词，最多间隔 12 个非字母数字字符）
    private val AFTER_KEYWORD_REGEX = Regex(
        """(?:验证码|校验码|动态码|动态密码|确认码|安全码|登录码|短信码|随机码|激活码|口令|verification\s*code|security\s*code|login\s*code|sign[- ]?in\s*code|passcode|one[- ]?time(?:\s*code|\s*password)?|\botp\b|\bcode\b|\bpin\b)[^\d]{0,12}(?<![A-Za-z\d-])(\d{4,8})(?![A-Za-z\d]|-[A-Za-z0-9])""",
        RegexOption.IGNORE_CASE,
    )

    // 数字在关键词之前（如 "123456 是您的验证码"、"482910 is your verification code"、"G-582910 is your Google verification code"）
    private val BEFORE_KEYWORD_REGEX = Regex(
        """(?<![A-Za-z\d])(\d{4,8})(?![A-Za-z\d]|-[A-Za-z0-9])[^\d]{0,20}(?:验证码|校验码|动态码|动态密码|确认码|安全码|登录码|短信码|随机码|verification\s*code|security\s*code|login\s*code|sign[- ]?in\s*code|passcode|\botp\b|\bcode\b)""",
        RegexOption.IGNORE_CASE,
    )

    // 关键词后的字母数字混合验证码（含连字符分支必须在前，避免 1234-ABCD 被前半段截断）
    private val AFTER_KEYWORD_ALNUM_REGEX = Regex(
        """(?:验证码|校验码|动态码|动态密码|确认码|安全码|登录码|激活码|steam\s*guard(?:\s*code)?|verification\s*code|security\s*code|login\s*code|sign[- ]?in\s*code|passcode|one[- ]?time(?:\s*code|\s*password)?|\botp\b|\bcode\b)[\s:：,，为是如下\-]{0,16}(?<![A-Za-z\d/#_])([A-Za-z0-9]{3,5}-[A-Za-z0-9]{3,5}|[A-Za-z0-9]{4,10})(?![A-Za-z\d/_])""",
        RegexOption.IGNORE_CASE,
    )

    // 字母数字验证码在关键词之前（如 "A9K2M7 is your verification code"）
    private val BEFORE_KEYWORD_ALNUM_REGEX = Regex(
        """(?<![A-Za-z\d/#_])([A-Za-z0-9]{3,5}-[A-Za-z0-9]{3,5}|[A-Za-z0-9]{4,10})(?![A-Za-z\d/_])[^\n]{0,20}(?:验证码|校验码|安全码|登录码|steam\s*guard|verification\s*code|security\s*code|login\s*code|sign[- ]?in\s*code|passcode|\botp\b)""",
        RegexOption.IGNORE_CASE,
    )

    // 兜底：文本包含关键词时提取独立 4~8 位数字（排除日期、金额、尾号等明显非验证码模式）
    private val STANDALONE_DIGITS_REGEX = Regex(
        """(?<![A-Za-z\d.\-/:尾])(\d{4,8})(?![A-Za-z\d.\-/:年月日元块分秒])""",
    )

    private val NUMERIC_CODE_REGEX = Regex("""^\d{4,8}$""")
    private val ALNUM_SHAPE_REGEX = Regex("""^(?:[A-Za-z0-9]{4,10}|[A-Za-z0-9]{3,5}-[A-Za-z0-9]{3,5})$""")
    private val NON_OTP_MIXED_REGEX = Regex(
        """^(?:2fa|mfa|3ds|utf8|utf16|http2|http3|tls12|tls13|ipv4|ipv6|sha256|sha1|md5|mp4|mp3|h264|x64|x86|arm64|win10|win11|ios\d+|v\d+(?:\.\d+)+|\d+(?:st|nd|rd|th|min|mins|sec|secs|hr|hrs|h|m|s|d|mb|gb|kb|px|pt|em|rem|am|pm))$""",
        RegexOption.IGNORE_CASE,
    )

    private val UPPER_STOPWORDS = setOf(
        "CODE", "CODES", "LOGIN", "SIGNIN", "EMAIL", "VERIFY", "CLICK", "HELLO",
        "THANK", "ENTER", "BELOW", "VALID", "HTTPS", "ADMIN", "ERROR", "ALERT",
        "APPLE", "GMAIL", "CLOUD", "TOKEN", "RESET", "STEAM", "GUARD", "ORDER",
        "TOTAL", "PRICE", "PHONE", "INBOX", "REPLY", "NEVER", "SHARE",
    )

    private val URL_STRIP_REGEX = Regex("""https?://[^\s)\]>"]+""", RegexOption.IGNORE_CASE)
    private val EXPLICIT_OTP_LINE_REGEX = Regex("""(?:^|\n)\s*验证码[：:]\s*([A-Z0-9]{3,5}-[A-Z0-9]{3,5}|[A-Z0-9]{4,10})\s*(?:\n|$)""")

    fun extract(title: String, body: String): String? {
        val isSteam = title.contains("steam", ignoreCase = true) || body.contains("steam", ignoreCase = true)
        extractFromText(body, isSteam)?.let { return it }
        extractFromText(title, isSteam)?.let { return it }
        return null
    }

    fun isValidCode(code: String?): Boolean {
        if (code.isNullOrBlank()) return false
        if (NUMERIC_CODE_REGEX.matches(code)) return true
        return isValidAlphanumericCode(code, allowSteamFiveLetters = true)
    }

    private fun extractFromText(rawText: String, isSteam: Boolean): String? {
        if (rawText.isBlank()) return null
        val text = URL_STRIP_REGEX.replace(rawText, " ")
        if (!KEYWORD_REGEX.containsMatchIn(text)) return null

        // Highest priority: explicit standalone "验证码：XXXX" line (e.g. from mail-otp).
        EXPLICIT_OTP_LINE_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { cand ->
            if (NUMERIC_CODE_REGEX.matches(cand) || isValidAlphanumericCode(cand, allowSteamFiveLetters = true)) {
                return cand
            }
        }

        AFTER_KEYWORD_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        BEFORE_KEYWORD_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }

        AFTER_KEYWORD_ALNUM_REGEX.findAll(text).forEach { m ->
            val cand = m.groupValues.getOrNull(1).orEmpty()
            if (isValidAlphanumericCode(cand, allowSteamFiveLetters = isSteam)) return cand
        }
        BEFORE_KEYWORD_ALNUM_REGEX.findAll(text).forEach { m ->
            val cand = m.groupValues.getOrNull(1).orEmpty()
            if (isValidAlphanumericCode(cand, allowSteamFiveLetters = isSteam)) return cand
        }

        STANDALONE_DIGITS_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    private fun isValidAlphanumericCode(token: String, allowSteamFiveLetters: Boolean): Boolean {
        if (!ALNUM_SHAPE_REGEX.matches(token)) return false
        val stripped = token.replace("-", "")
        if (stripped.length !in 4..10) return false
        if (NON_OTP_MIXED_REGEX.matches(stripped)) return false
        if (UPPER_STOPWORDS.contains(stripped.uppercase())) return false

        var digits = 0
        var uppers = 0
        var lowers = 0
        for (ch in stripped) {
            when {
                ch in '0'..'9' -> digits++
                ch in 'A'..'Z' -> uppers++
                ch in 'a'..'z' -> lowers++
                else -> return false
            }
        }
        if (digits == stripped.length) return false
        if (digits == 0) {
            return allowSteamFiveLetters && lowers == 0 && stripped.length == 5 && !token.contains('-')
        }
        if (lowers > 0 && uppers > 0 && digits == 1 && stripped.length <= 6 &&
            stripped[0] in 'A'..'Z' && stripped[1] in 'a'..'z'
        ) {
            return false
        }
        return (uppers + lowers) >= 1 && digits >= 1
    }
}
