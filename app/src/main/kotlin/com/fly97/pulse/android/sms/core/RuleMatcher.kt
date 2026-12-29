package com.fly97.pulse.android.sms.core

import com.fly97.pulse.android.sms.data.SmsRuleEntity
import com.fly97.pulse.android.sms.data.SmsRuleType

data class SmsDecision(
    val shouldForward: Boolean,
    val matchedRule: SmsRuleEntity? = null,
    val blockedRule: SmsRuleEntity? = null,
)

object RuleMatcher {

    fun ruleMatches(rule: SmsRuleEntity, sender: String, body: String): Boolean {
        if (!rule.enabled) return false
        return matchesField(rule.senderKeyword, sender, rule.useRegex) &&
            matchesField(rule.contentKeyword, body, rule.useRegex)
    }

    /**
     * 决策逻辑：
     * 1. 黑名单始终优先，命中即拦截；
     * 2. 尝试匹配白名单规则（即使 forwardAll=true 也会找命中的白名单以便附加该规则的 extraTags）；
     * 3. forwardAll 开启时全部转发，否则仅命中白名单才转发。
     */
    fun decide(forwardAll: Boolean, rules: List<SmsRuleEntity>, sender: String, body: String): SmsDecision {
        val blocked = rules.firstOrNull {
            it.type == SmsRuleType.BLACKLIST && ruleMatches(it, sender, body)
        }
        if (blocked != null) return SmsDecision(shouldForward = false, blockedRule = blocked)

        val matched = rules.firstOrNull {
            it.type == SmsRuleType.WHITELIST && ruleMatches(it, sender, body)
        }
        if (forwardAll) return SmsDecision(shouldForward = true, matchedRule = matched)
        return SmsDecision(shouldForward = matched != null, matchedRule = matched)
    }

    private fun matchesField(keyword: String, value: String, useRegex: Boolean): Boolean {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return true
        return try {
            if (useRegex) Regex(trimmed, RegexOption.IGNORE_CASE).containsMatchIn(value)
            else value.contains(trimmed, ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }

    /** 解析逗号/空格分隔的标签字符串为归一化标签列表（自动去 #、转小写、去重）。 */
    fun parseTags(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        raw.split(',', '，', ';', ' ', '\n', '\t').forEach { part ->
            val cleaned = part.trim().trimStart('#').trim().lowercase()
            if (cleaned.isNotEmpty() && cleaned.length <= 32) {
                out.add(cleaned)
            }
        }
        return out.toList()
    }
}
