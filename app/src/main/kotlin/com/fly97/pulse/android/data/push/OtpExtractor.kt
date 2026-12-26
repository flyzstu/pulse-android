package com.fly97.pulse.android.data.push

/**
 * 从推送通知正文/标题中提取短信或邮件验证码（4~8 位数字）。
 *
 * 规则：
 * 1. 必须包含中英文验证码关键词，避免把普通通知里的订单号、构建号、手机号误识别为验证码；
 * 2. 优先匹配紧邻关键词前后的 4~8 位独立数字；
 * 3. 仅在正文识别，避免标题里的发件人号码（如 `iPhone短信 · 10690001`）干扰；正文无命中时才回退标题。
 */
object OtpExtractor {

    private val KEYWORD_REGEX = Regex(
        """(验证码|校验码|动态码|动态密码|确认码|安全码|登录码|短信码|随机码|激活码|口令|verification\s*code|security\s*code|passcode|one[- ]?time(?:\s*code|\s*password)?|\botp\b|\bcode\b|\bpin\b)""",
        RegexOption.IGNORE_CASE,
    )

    // 关键词在后置数字之前（允许中间有冒号、空格、“为/是/is/:”等连接词，最多间隔 12 个非数字字符）
    private val AFTER_KEYWORD_REGEX = Regex(
        """(?:验证码|校验码|动态码|动态密码|确认码|安全码|登录码|短信码|随机码|激活码|口令|verification\s*code|security\s*code|passcode|one[- ]?time(?:\s*code|\s*password)?|\botp\b|\bcode\b|\bpin\b)[^\d]{0,12}(?<![\d-])(\d{4,8})(?!\d)""",
        RegexOption.IGNORE_CASE,
    )

    // 数字在关键词之前（如 "123456 是您的验证码"、"482910 is your verification code"、"G-582910 is your Google verification code"）
    private val BEFORE_KEYWORD_REGEX = Regex(
        """(?<![\d])(\d{4,8})(?!\d)[^\d]{0,20}(?:验证码|校验码|动态码|动态密码|确认码|安全码|登录码|短信码|随机码|verification\s*code|security\s*code|passcode|\botp\b|\bcode\b)""",
        RegexOption.IGNORE_CASE,
    )

    // 兜底：文本包含关键词时提取独立 4~8 位数字（排除日期、金额、尾号等明显非验证码模式）
    private val STANDALONE_DIGITS_REGEX = Regex(
        """(?<![\d.\-/:尾])(\d{4,8})(?![\d.\-/:年月日元块分秒])""",
    )

    private val VALID_CODE_REGEX = Regex("""^\d{4,8}$""")

    fun extract(title: String, body: String): String? {
        extractFromText(body)?.let { return it }
        extractFromText(title)?.let { return it }
        return null
    }

    fun isValidCode(code: String?): Boolean = code != null && VALID_CODE_REGEX.matches(code)

    private fun extractFromText(text: String): String? {
        if (text.isBlank()) return null
        if (!KEYWORD_REGEX.containsMatchIn(text)) return null

        AFTER_KEYWORD_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        BEFORE_KEYWORD_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        STANDALONE_DIGITS_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }
}
