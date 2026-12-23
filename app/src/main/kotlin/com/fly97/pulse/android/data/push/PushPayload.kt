package com.fly97.pulse.android.data.push

/**
 * 数据消息载荷（服务端 FCM/Web Push 统一字段：
 * `message_id/title/body/priority/channel`，见 pulse push-payload-v1）。
 */
data class PushPayload(
    val messageId: String?,
    val title: String,
    val body: String,
    val priority: String,
    /** 来源频道 slug，用于通知按频道分组；缺省回退 pulse。 */
    val channel: String = "pulse",
) {
    companion object {
        /** 解析 data 消息；没有任何可展示内容时返回 null（忽略该推送）。 */
        fun from(data: Map<String, String>): PushPayload? {
            val rawTitle = data["title"]?.trim().orEmpty()
            val body = data["body"]?.trim().orEmpty()
            if (rawTitle.isEmpty() && body.isEmpty()) return null
            val messageId = (data["message_id"] ?: data["id"])?.trim()?.takeIf { it.isNotEmpty() }
            val priority = data["priority"]?.trim()?.takeIf { it.isNotEmpty() } ?: "normal"
            val channel = data["channel"]?.trim()?.takeIf { it.isNotEmpty() } ?: "pulse"
            return PushPayload(
                messageId = messageId,
                title = rawTitle.ifEmpty { "Pulse" },
                body = body,
                priority = priority,
                channel = channel,
            )
        }
    }
}
