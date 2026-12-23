package com.fly97.pulse.android.ui

import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val displayFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/** RFC3339 时间串 → 本地 "月-日 时:分"；解析失败原样返回。 */
fun formatTime(rfc3339: String?): String {
    if (rfc3339.isNullOrBlank()) return "—"
    return try {
        OffsetDateTime.parse(rfc3339).toInstant()
            .atZone(ZoneId.systemDefault())
            .format(displayFormatter)
    } catch (e: Exception) {
        rfc3339
    }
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
