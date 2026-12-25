package com.fly97.pulse.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val displayFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val fullDisplayFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** RFC3339 时间串 → 本地 "月-日 时:分"；解析失败原样返回。 */
fun formatTime(rfc3339: String?): String {
    if (rfc3339.isNullOrBlank()) return "—"
    return try {
        OffsetDateTime.parse(rfc3339).toInstant()
            .atZone(ZoneId.systemDefault())
            .format(displayFormatter)
    } catch (_: Exception) {
        rfc3339
    }
}

fun formatFullTime(rfc3339: String?): String {
    if (rfc3339.isNullOrBlank()) return "—"
    return try {
        OffsetDateTime.parse(rfc3339).toInstant()
            .atZone(ZoneId.systemDefault())
            .format(fullDisplayFormatter)
    } catch (_: Exception) {
        rfc3339
    }
}

/** 相对时间（刚刚 / x 分钟前 / x 小时前 / x 天前 / MM-dd）。 */
fun timeAgo(rfc3339: String?): String {
    if (rfc3339.isNullOrBlank()) return "—"
    return try {
        val instant = OffsetDateTime.parse(rfc3339).toInstant()
        val now = Instant.now()
        val sec = Duration.between(instant, now).seconds
        when {
            sec < 60 -> "刚刚"
            sec < 3600 -> "${sec / 60} 分钟前"
            sec < 86_400 -> "${sec / 3600} 小时前"
            sec < 7 * 86_400 -> "${sec / 86_400} 天前"
            else -> instant.atZone(ZoneId.systemDefault()).format(displayFormatter)
        }
    } catch (_: Exception) {
        rfc3339
    }
}

fun isToday(rfc3339: String?): Boolean {
    if (rfc3339.isNullOrBlank()) return false
    return try {
        val date = OffsetDateTime.parse(rfc3339).toInstant()
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        date == LocalDate.now(ZoneId.systemDefault())
    } catch (_: Exception) {
        false
    }
}

/** 剥离 Markdown 标记生成单行列表摘要。 */
fun markdownSummary(body: String?, maxLen: Int = 110): String {
    if (body.isNullOrBlank()) return ""
    val stripped = body
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("[#*`>\\-]+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
    return if (stripped.length > maxLen) stripped.take(maxLen - 1).trimEnd() + "…" else stripped
}

fun priorityLabel(priority: String): String = when (priority) {
    "critical" -> "紧急"
    "high" -> "高"
    "low" -> "低"
    else -> "普通"
}

fun statusLabel(status: String): String = when (status) {
    "unread" -> "未读"
    "read" -> "已读"
    "archived" -> "已归档"
    else -> status
}

fun platformLabel(platform: String): String = when (platform) {
    "web" -> "浏览器"
    "ios_pwa" -> "iPhone (PWA)"
    "android_pwa" -> "Android (PWA)"
    "desktop_pwa" -> "桌面 (PWA)"
    "android" -> "Android"
    "ios" -> "iPhone"
    else -> "设备"
}

fun destinationTypeLabel(type: String): String = when (type) {
    "bark" -> "Bark"
    "ntfy" -> "ntfy"
    "webhook" -> "Webhook"
    else -> type
}

fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
