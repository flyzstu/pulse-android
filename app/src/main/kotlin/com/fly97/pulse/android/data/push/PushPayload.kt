package com.fly97.pulse.android.data.push

/**
 * FCM 数据载荷。服务端目前没有 FCM 发送接口（见 README），
 * 这里按服务端 Web Push 载荷（push-payload-v1：message_id/title/body/priority）
 * 约定客户端字段，便于将来服务端接入后直接复用。
 */
data class PushPayload(
    val messageId: String?,
    val title: String,
    val body: String,
    val priority: String,
) {
    companion object {
        /** 解析 data 消息；没有任何可展示内容时返回 null（忽略该推送）。 */
        fun from(data: Map<String, String>): PushPayload? {
            val rawTitle = data["title"]?.trim().orEmpty()
            val body = data["body"]?.trim().orEmpty()
            if (rawTitle.isEmpty() && body.isEmpty()) return null
            val messageId = (data["message_id"] ?: data["id"])?.trim()?.takeIf { it.isNotEmpty() }
            val priority = data["priority"]?.trim()?.takeIf { it.isNotEmpty() } ?: "normal"
            return PushPayload(
                messageId = messageId,
                title = rawTitle.ifEmpty { "Pulse" },
                body = body,
                priority = priority,
            )
        }
    }
}
