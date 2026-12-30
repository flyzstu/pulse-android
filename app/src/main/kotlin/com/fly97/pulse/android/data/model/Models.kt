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
    val tags: List<String> = emptyList(),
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

/** 消息回复（v2.1）。 */
@Serializable
data class Reply(
    val id: String,
    val message_id: String,
    val author_kind: String = "user",
    val author_label: String = "",
    val body: String = "",
    val created_at: String = "",
)

@Serializable
data class ReplyEnvelope(val data: Reply)

@Serializable
data class ReplyListEnvelope(
    val data: List<Reply> = emptyList(),
    val meta: PageMeta? = null,
)

data class ReplyPage(
    val replies: List<Reply>,
    val hasMore: Boolean,
    val nextCursor: String?,
)

@Serializable
data class CreateReplyRequest(val body: String)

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

@Serializable
data class TagSummary(
    val tag: String,
    val total: Long = 0,
    val unread: Long = 0,
)

@Serializable
data class TagListEnvelope(val data: List<TagSummary> = emptyList())

@Serializable
data class MergeChannelRequest(
    val target_channel_id: String,
    val add_tag: String? = null,
    val move_tokens: Boolean = true,
    val delete_source: Boolean = true,
)

@Serializable
data class MergeChannelResult(
    val source_channel_id: String = "",
    val source_channel_slug: String = "",
    val target_channel_id: String = "",
    val target_channel_slug: String = "",
    val moved_messages: Long = 0,
    val moved_tokens: Long = 0,
    val added_tag: String = "",
    val source_deleted: Boolean = false,
)

@Serializable
data class MergeChannelEnvelope(val data: MergeChannelResult)

/** POST /api/v1/messages/mark-all-read */
@Serializable
data class MarkAllReadRequest(
    val channel: String? = null,
    val priority: String? = null,
    val tag: String? = null,
)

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

/* -------------------------------- 频道 Channels -------------------------------- */

@Serializable
data class Channel(
    val id: String,
    val slug: String,
    val name: String,
    val description: String? = null,
    val push_enabled: Boolean = true,
    val push_scope: String = "all",
    val push_device_ids: List<String> = emptyList(),
    val token_count: Int = 0,
    val destination_count: Int = 0,
    val created_at: String = "",
)

@Serializable
data class ChannelListEnvelope(val data: List<Channel> = emptyList())

@Serializable
data class ChannelDestination(
    val id: String,
    val channel_id: String = "",
    val name: String = "",
    val type: String = "webhook",
    val enabled: Boolean = true,
    val config: JsonObject = JsonObject(emptyMap()),
    val min_priority: String = "low",
    val created_at: String = "",
    val updated_at: String = "",
)

@Serializable
data class ChannelDestinationEnvelope(val data: ChannelDestination)

@Serializable
data class ChannelDestinationListEnvelope(val data: List<ChannelDestination> = emptyList())

@Serializable
data class ChannelToken(
    val id: String,
    val channel_id: String = "",
    val label: String = "",
    val key_prefix: String = "",
    val created_at: String = "",
    val last_used_at: String? = null,
    val revoked_at: String? = null,
)

@Serializable
data class ChannelTokenListEnvelope(val data: List<ChannelToken> = emptyList())

@Serializable
data class CreatedChannelToken(
    val id: String,
    val channel_id: String = "",
    val label: String = "",
    val key_prefix: String = "",
    val key: String = "",
    val created_at: String = "",
    val last_used_at: String? = null,
    val revoked_at: String? = null,
)

@Serializable
data class CreatedChannelTokenEnvelope(val data: CreatedChannelToken)

@Serializable
data class CreateChannelTokenRequest(val label: String? = null)

@Serializable
data class ChannelDetail(
    val channel: Channel,
    val destinations: List<ChannelDestination> = emptyList(),
    val token: CreatedChannelToken? = null,
)

@Serializable
data class ChannelDetailEnvelope(val data: ChannelDetail)

@Serializable
data class CreateChannelRequest(
    val slug: String,
    val name: String,
    val description: String? = null,
    val push_enabled: Boolean = true,
    val push_scope: String = "all",
    val push_device_ids: List<String>? = null,
    val issue_token: CreateChannelTokenRequest? = null,
)

@Serializable
data class UpdateChannelRequest(
    val name: String? = null,
    val description: String? = null,
    val push_enabled: Boolean? = null,
    val push_scope: String? = null,
    val push_device_ids: List<String>? = null,
)

@Serializable
data class CreateChannelDestinationRequest(
    val name: String? = null,
    val type: String,
    val enabled: Boolean = true,
    val config: JsonObject = JsonObject(emptyMap()),
    val min_priority: String = "low",
)

@Serializable
data class UpdateChannelDestinationRequest(
    val name: String? = null,
    val type: String? = null,
    val enabled: Boolean? = null,
    val config: JsonObject? = null,
    val min_priority: String? = null,
)

@Serializable
data class TestActionResult(
    val success: Boolean = false,
    val message: String = "",
)

@Serializable
data class TestActionEnvelope(val data: TestActionResult)

/* -------------------------------- 设备 Devices -------------------------------- */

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
    val user_agent: String? = null,
    val enabled: Boolean = true,
    val min_priority: String = "low",
    val muted_tags: List<String> = emptyList(),
    val last_seen_at: String? = null,
    val created_at: String = "",
    /** 仅表示服务端是否存有可用令牌；响应从不回显令牌本身。 */
    val fcm_enabled: Boolean = false,
)

@Serializable
data class DeviceEnvelope(val data: DeviceRecord)

@Serializable
data class DeviceListEnvelope(val data: List<DeviceRecord> = emptyList())

@Serializable
data class UpdateDeviceRequest(
    val name: String? = null,
    val identifier: String? = null,
    val min_priority: String? = null,
    val muted_tags: List<String>? = null,
)

/** DELETE /api/v1/devices/{id}/fcm 响应。 */
@Serializable
data class FcmUnregisterEnvelope(val data: FcmUnregisterResult)

@Serializable
data class FcmUnregisterResult(val id: String, val fcm_enabled: Boolean = false)

/* -------------------------------- 设置 Settings -------------------------------- */

@Serializable
data class QuietHours(
    val enabled: Boolean = false,
    val start: String = "22:00",
    val end: String = "08:00",
    val timezone: String = "Asia/Shanghai",
)

@Serializable
data class ServerSettings(
    val theme: String = "system",
    val default_channel: String = "general",
    val push_enabled: Boolean = true,
    val quiet_hours: QuietHours? = null,
)

@Serializable
data class ServerSettingsEnvelope(val data: ServerSettings)

@Serializable
data class UpdateSettingsRequest(
    val theme: String? = null,
    val default_channel: String? = null,
    val push_enabled: Boolean? = null,
    val quiet_hours: QuietHours? = null,
)

/** POST /api/v1/ws-ticket — 一次性 WebSocket 票据（TTL 60s，用后作废）。 */
@Serializable
data class WsTicket(val ticket: String, val expires_at: String = "")

@Serializable
data class WsTicketEnvelope(val data: WsTicket)

/* -------------------------------- 事件回放 Events -------------------------------- */

@Serializable
data class EventAggregate(
    val type: String = "",
    val id: String = "",
)

@Serializable
data class EventEnvelope(
    val id: String,
    val type: String,
    val version: Int = 1,
    val occurred_at: String = "",
    val sequence: Long = 0,
    val aggregate: EventAggregate? = null,
    val data: JsonObject? = null,
)

@Serializable
data class EventPageMeta(
    val has_more: Boolean = false,
    val next_cursor: String? = null,
    val latest_sequence: Long = 0,
    val through_sequence: Long = 0,
)

@Serializable
data class EventListEnvelope(
    val data: List<EventEnvelope> = emptyList(),
    val meta: EventPageMeta? = null,
)

data class EventPage(
    val events: List<EventEnvelope>,
    val hasMore: Boolean,
    val latestSequence: Long,
    val throughSequence: Long,
)
