package com.fly97.pulse.android.data.realtime

import java.net.URLEncoder
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Pulse WebSocket v1 帧模型。字段与形状对照服务端真实契约：
 * `../pulse/docs/contracts/websocket-v1.schema.json` 与 `internal/httpapi/websocket.go`。
 *
 * 帧顺序：`server.connected → client.resume → server.resumed → 实时事件`；
 * 心跳按 `server.connected.heartbeat_interval_seconds` 发 `client.ping`；
 * 游标过旧时服务端回 `server.resync_required`，客户端做全量 REST 重同步。
 */
sealed interface WsFrame {
    data class Connected(val heartbeatSeconds: Int, val latestSequence: Long) : WsFrame

    data class Resumed(val throughSequence: Long, val hasMore: Boolean) : WsFrame

    data class ResyncRequired(val latestSequence: Long) : WsFrame

    data class ServerError(val code: String, val message: String, val retryable: Boolean) : WsFrame

    /** 事件信封：id/type/version/occurred_at/sequence/aggregate/data。 */
    data class Event(val id: String, val type: String, val sequence: Long) : WsFrame

    /** 其他服务端控制帧（server.pong、server.subscribed、未知帧）。 */
    data class Other(val type: String) : WsFrame
}

object WsFrameParser {
    private val json = Json { ignoreUnknownKeys = true }

    /** 解析一帧文本；完全无法识别时返回 null（调用方忽略，不致断线）。 */
    fun parse(text: String): WsFrame? {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val type = root.primitive("type") ?: return null
        val data = root.obj("data")
        return when (type) {
            "server.connected" -> WsFrame.Connected(
                heartbeatSeconds = data?.primitive("heartbeat_interval_seconds")?.toIntOrNull() ?: return null,
                latestSequence = data.primitive("latest_sequence")?.toLongOrNull() ?: return null,
            )

            "server.resumed" -> WsFrame.Resumed(
                throughSequence = data?.primitive("through_sequence")?.toLongOrNull() ?: return null,
                hasMore = data.primitive("has_more")?.toBooleanStrictOrNull() ?: false,
            )

            "server.resync_required" -> WsFrame.ResyncRequired(
                latestSequence = data?.primitive("latest_sequence")?.toLongOrNull() ?: return null,
            )

            "server.error" -> WsFrame.ServerError(
                code = data?.primitive("code") ?: return null,
                message = data.primitive("message") ?: "",
                retryable = data.primitive("retryable")?.toBooleanStrictOrNull() ?: false,
            )

            else -> {
                if (type.startsWith("server.")) {
                    WsFrame.Other(type)
                } else {
                    // 事件信封：必须同时具备 id 与 sequence 才按事件处理。
                    val id = root.primitive("id") ?: return WsFrame.Other(type)
                    val sequence = root.primitive("sequence")?.toLongOrNull() ?: return WsFrame.Other(type)
                    WsFrame.Event(id = id, type = type, sequence = sequence)
                }
            }
        }
    }

    private fun JsonObject.primitive(key: String): String? =
        (this[key] as? JsonPrimitive)?.let { if (it.isString) it.content else it.contentOrNull }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
}

/**
 * 由**配置的服务器地址**构造同源 WS URL：https→wss、http→ws。
 * 票据放查询参数；会话 Cookie / 令牌绝不进入 URL（握手也不携带 Cookie，
 * 凭证泄露面收敛为一次性票据 + Origin 头）。
 */
fun buildWsUrl(baseUrl: String, ticket: String): String? {
    val normalized = baseUrl.trim().trimEnd('/')
    val wsBase = when {
        normalized.startsWith("https://") -> "wss://" + normalized.removePrefix("https://")
        normalized.startsWith("http://") -> "ws://" + normalized.removePrefix("http://")
        else -> return null
    }
    // authority（host[:port]及可选路径）必须非空
    if (wsBase.substringAfter("://").isEmpty()) return null
    return "$wsBase/api/v1/ws?ticket=" + URLEncoder.encode(ticket, "UTF-8")
}

/** client.resume 帧（schema：type/request_id/data.after_sequence 必填）。 */
fun clientResumeFrame(afterSequence: Long): String =
    """{"type":"client.resume","request_id":"${UUID.randomUUID()}","data":{"after_sequence":$afterSequence}}"""

/** client.ping 帧（data 必须是空对象）。 */
fun clientPingFrame(): String =
    """{"type":"client.ping","request_id":"${UUID.randomUUID()}","data":{}}"""
