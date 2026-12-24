package com.fly97.pulse.android.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** 服务端错误封套：{"error":{"code","message","request_id"}} */
@Serializable
data class ErrorDetail(
    val code: String,
    val message: String,
    val request_id: String? = null,
)

@Serializable
data class ErrorEnvelope(val error: ErrorDetail)

/** GET /api/v1/auth/info */
@Serializable
data class AuthInfo(val mode: String, val login_url: String = "")

@Serializable
data class AuthInfoEnvelope(val data: AuthInfo)

/** POST /api/v1/auth/handoff — 浏览器内 SSO 完成后，用一次性回跳码兑换会话令牌。 */
@Serializable
data class HandoffData(val session: String)

@Serializable
data class HandoffEnvelope(val data: HandoffData)

@Serializable
data class HandoffRequest(val code: String)

/** GET /api/v1/session — 必须解析 data.authenticated 才算有效会话。 */
@Serializable
data class SessionInfo(val authenticated: Boolean = false, val mode: String? = null)

@Serializable
data class SessionEnvelope(val data: SessionInfo)

@Serializable
data class SourceSummary(val id: String = "", val name: String = "")

/** 消息对象，字段对照 pulse-server internal/httpapi/messages.go 的 message 结构。 */
@Serializable
data class Message(
    val id: String,
    val title: String,
    val body: String? = null,
    val source: SourceSummary? = null,
    val channel: String = "",
    val priority: String = "normal",
    val status: String = "unread",
    val starred: Boolean = false,
    val dedup_key: String? = null,
    val reply_count: Long = 0,
    val payload: JsonObject? = null,
    val created_at: String = "",
    val read_at: String? = null,
    val archived_at: String? = null,
)

@Serializable
data class MessageEnvelope(val data: Message)

@Serializable
data class PageMeta(val has_more: Boolean = false, val next_cursor: String? = null)

@Serializable
data class MessageListEnvelope(
    val data: List<Message> = emptyList(),
    val meta: PageMeta? = null,
)

data class MessagePage(
    val messages: List<Message>,
    val hasMore: Boolean,
    val nextCursor: String?,
)

/** GET /api/v1/stats */
@Serializable
data class Stats(
    val unread: Int = 0,
    val total: Int = 0,
    val archived: Int = 0,
    val critical_unread: Int = 0,
)

@Serializable
data class StatsEnvelope(val data: Stats)

/** POST /api/v1/messages/mark-all-read */
@Serializable
data class MarkAllReadEnvelope(val data: MarkAllReadResult)

@Serializable
data class MarkAllReadResult(val updated: Int = 0)

/** PATCH /api/v1/messages/{id} 请求体；服务端 DisallowUnknownFields，只允许这两个字段。 */
@Serializable
data class UpdateMessageRequest(
    val status: String? = null,
    val starred: Boolean? = null,
)

/** POST /api/v1/devices — 注册设备并注册/轮换 FCM 令牌（会话 + CSRF）。 */
@Serializable
data class RegisterDeviceRequest(
    val installation_id: String,
    val name: String,
    val platform: String,
    val fcm_token: String? = null,
)

@Serializable
data class DeviceRecord(
    val id: String,
    val installation_id: String = "",
    val name: String = "",
    val identifier: String = "",
    val platform: String = "",
    val enabled: Boolean = true,
    val min_priority: String = "low",
    /** 仅表示服务端是否存有可用令牌；响应从不回显令牌本身。 */
    val fcm_enabled: Boolean = false,
)

@Serializable
data class DeviceEnvelope(val data: DeviceRecord)

/** DELETE /api/v1/devices/{id}/fcm 响应。 */
@Serializable
data class FcmUnregisterEnvelope(val data: FcmUnregisterResult)

@Serializable
data class FcmUnregisterResult(val id: String, val fcm_enabled: Boolean = false)

/** POST /api/v1/ws-ticket — 一次性 WebSocket 票据（TTL 60s，用后作废）。 */
@Serializable
data class WsTicket(val ticket: String, val expires_at: String = "")

@Serializable
data class WsTicketEnvelope(val data: WsTicket)
