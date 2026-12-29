package com.fly97.pulse.android.data.api

import com.fly97.pulse.android.data.model.AuthInfo
import com.fly97.pulse.android.data.model.AuthInfoEnvelope
import com.fly97.pulse.android.data.model.Channel
import com.fly97.pulse.android.data.model.ChannelDestination
import com.fly97.pulse.android.data.model.ChannelDestinationEnvelope
import com.fly97.pulse.android.data.model.ChannelDestinationListEnvelope
import com.fly97.pulse.android.data.model.ChannelDetail
import com.fly97.pulse.android.data.model.ChannelDetailEnvelope
import com.fly97.pulse.android.data.model.ChannelListEnvelope
import com.fly97.pulse.android.data.model.ChannelToken
import com.fly97.pulse.android.data.model.ChannelTokenListEnvelope
import com.fly97.pulse.android.data.model.CreateChannelDestinationRequest
import com.fly97.pulse.android.data.model.CreateChannelRequest
import com.fly97.pulse.android.data.model.CreateChannelTokenRequest
import com.fly97.pulse.android.data.model.CreateReplyRequest
import com.fly97.pulse.android.data.model.CreatedChannelToken
import com.fly97.pulse.android.data.model.CreatedChannelTokenEnvelope
import com.fly97.pulse.android.data.model.DeviceEnvelope
import com.fly97.pulse.android.data.model.DeviceListEnvelope
import com.fly97.pulse.android.data.model.DeviceRecord
import com.fly97.pulse.android.data.model.ErrorEnvelope
import com.fly97.pulse.android.data.model.EventListEnvelope
import com.fly97.pulse.android.data.model.EventPage
import com.fly97.pulse.android.data.model.HandoffEnvelope
import com.fly97.pulse.android.data.model.HandoffRequest
import com.fly97.pulse.android.data.model.MarkAllReadEnvelope
import com.fly97.pulse.android.data.model.MarkAllReadRequest
import com.fly97.pulse.android.data.model.MergeChannelEnvelope
import com.fly97.pulse.android.data.model.MergeChannelRequest
import com.fly97.pulse.android.data.model.MergeChannelResult
import com.fly97.pulse.android.data.model.Message
import com.fly97.pulse.android.data.model.MessageEnvelope
import com.fly97.pulse.android.data.model.MessageListEnvelope
import com.fly97.pulse.android.data.model.MessagePage
import com.fly97.pulse.android.data.model.RegisterDeviceRequest
import com.fly97.pulse.android.data.model.Reply
import com.fly97.pulse.android.data.model.ReplyEnvelope
import com.fly97.pulse.android.data.model.ReplyListEnvelope
import com.fly97.pulse.android.data.model.ReplyPage
import com.fly97.pulse.android.data.model.ServerSettings
import com.fly97.pulse.android.data.model.ServerSettingsEnvelope
import com.fly97.pulse.android.data.model.SessionEnvelope
import com.fly97.pulse.android.data.model.Stats
import com.fly97.pulse.android.data.model.StatsEnvelope
import com.fly97.pulse.android.data.model.TagListEnvelope
import com.fly97.pulse.android.data.model.TagSummary
import com.fly97.pulse.android.data.model.TestActionEnvelope
import com.fly97.pulse.android.data.model.TestActionResult
import com.fly97.pulse.android.data.model.UpdateChannelDestinationRequest
import com.fly97.pulse.android.data.model.UpdateChannelRequest
import com.fly97.pulse.android.data.model.UpdateDeviceRequest
import com.fly97.pulse.android.data.model.UpdateMessageRequest
import com.fly97.pulse.android.data.model.UpdateSettingsRequest
import com.fly97.pulse.android.data.model.WsTicket
import com.fly97.pulse.android.data.model.WsTicketEnvelope
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 客户端侧统一异常：网络层与服务端 HTTP 错误。 */
sealed class PulseException(message: String, cause: Throwable? = null) :
    Exception(message, cause)

/** 连接/读取超时、DNS 失败等 IO 错误（非业务错误）。 */
class PulseNetworkException(cause: IOException) : PulseException("网络连接失败", cause)

/** 服务端返回非 2xx，携带契约错误码。 */
class PulseHttpException(
    val status: Int,
    val code: String,
    serverMessage: String,
    val requestId: String?,
) : PulseException(serverMessage)

/** 服务端返回了无法解析的响应（如 200 + HTML），不是合法 JSON 契约。 */
class PulseProtocolException(message: String, cause: Throwable? = null) :
    PulseException(message, cause)

/** 把异常转成面向用户的中文提示。 */
fun PulseException.userMessage(): String = when (this) {
    is PulseNetworkException ->
        "无法连接服务器，请检查网络与服务器地址"
    is PulseProtocolException -> message ?: "服务端响应异常（非 JSON）"
    is PulseHttpException -> when {
        status == 401 || code == "unauthorized" -> "登录已失效，请重新登录"
        code == "redirect_blocked" ->
            "服务器返回重定向，已拒绝（防止会话跨域发送）"
        code == "csrf_failed" ->
            "请求被服务器拒绝（CSRF/Origin 校验失败），请确认服务器地址与实际访问地址一致"
        code == "invalid_transition" -> "当前消息状态不允许该操作"
        code == "not_found" -> "消息不存在或已被删除"
        status in 500..599 ->
            "服务端错误（$code）：$message" + requestIdSuffix()
        else -> "请求失败（$code）：$message" + requestIdSuffix()
    }
}

private fun PulseHttpException.requestIdSuffix(): String =
    requestId?.let { "（request_id: $it）" } ?: ""

/**
 * Pulse HTTP 客户端。对照 pulse-server internal/httpapi：
 * - 会话认证：Cookie `pulse_session` + 变更请求 `X-CSRF-Token`（值 = `pulse_csrf`）与 `Origin`
 * - 所有地址来自运行时配置，绝不硬编码凭证；使用系统默认 TLS 校验，不关闭证书校验
 */
class PulseApi(
    private val baseUrl: () -> String,
    private val credentials: () -> Credentials?,
) {
    data class Credentials(
        val sessionToken: String,
        val csrfToken: String,
        val origin: String,
    )

    companion object {
        const val SESSION_COOKIE = "pulse_session"
        const val CSRF_COOKIE = "pulse_csrf"
        const val CSRF_HEADER = "X-CSRF-Token"

        /** 与服务端 fmtHex(sha256("pulse-csrf:" + token)) 一致的 CSRF 派生。 */
        fun deriveCsrfToken(sessionToken: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val hash = digest.digest("pulse-csrf:$sessionToken".toByteArray(Charsets.UTF_8))
            return hash.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }

        /**
         * 从配置地址推导 Origin（scheme://authority）。
         * 服务端 sameOrigin 要求等于 https://<Host> 或 http://<Host>。
         */
        fun originOf(url: String): String {
            val uri = try {
                URI(url.trim())
            } catch (e: Exception) {
                throw IllegalArgumentException("地址无效：$url")
            }
            val scheme = uri.scheme ?: throw IllegalArgumentException("地址缺少协议：$url")
            val authority = uri.authority ?: throw IllegalArgumentException("地址缺少主机：$url")
            return "$scheme://$authority"
        }

    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        // 禁用重定向跟随：3xx 直接拒绝，防止会话 Cookie 随重定向跨域发送。
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private fun apiHttpUrl(path: String): HttpUrl =
        (baseUrl().trimEnd('/') + path).toHttpUrlOrNull()
            ?: error("服务器地址无效：${baseUrl()}")

    private fun request(
        method: String,
        url: HttpUrl,
        body: String? = null,
        requireAuth: Boolean = true,
        /** 显式令牌：验证通过前不落盘的令牌用它发起请求，不经过存储。 */
        sessionToken: String? = null,
    ): Request {
        val builder = Request.Builder().url(url).header("Accept", "application/json")
        val creds = sessionToken?.let {
            Credentials(sessionToken = it, csrfToken = deriveCsrfToken(it), origin = originOf(baseUrl()))
        } ?: credentials()
        when {
            creds == null && requireAuth ->
                throw PulseHttpException(401, "unauthorized", "未登录", null)
            creds != null -> {
                builder.header("Cookie", "$SESSION_COOKIE=${creds.sessionToken}; $CSRF_COOKIE=${creds.csrfToken}")
                if (method != "GET") {
                    // 服务端对非 GET 请求校验 CSRF 双提交与同源 Origin。
                    builder.header(CSRF_HEADER, creds.csrfToken)
                    builder.header("Origin", creds.origin)
                }
            }
        }
        val mediaType = "application/json; charset=utf-8".toMediaType()
        return when (method) {
            "GET" -> builder.get().build()
            "DELETE" -> builder.delete(body?.toRequestBody(mediaType)).build()
            else -> builder.method(method, (body ?: "").toRequestBody(mediaType)).build()
        }
    }

    private fun httpException(status: Int, body: String): PulseHttpException {
        val detail = runCatching { json.decodeFromString<ErrorEnvelope>(body) }
            .getOrNull()?.error
        return PulseHttpException(
            status = status,
            code = detail?.code ?: "http_$status",
            serverMessage = detail?.message ?: "服务器返回错误（HTTP $status）",
            requestId = detail?.request_id,
        )
    }

    private fun <T> execute(request: Request, decode: (String) -> T): T {
        val response = try {
            httpClient.newCall(request).execute()
        } catch (e: IOException) {
            throw PulseNetworkException(e)
        }
        response.use {
            val text = it.body?.string().orEmpty()
            if (it.code in 300..399) {
                throw PulseHttpException(it.code, "redirect_blocked", "服务器返回重定向，已阻止", null)
            }
            if (!it.isSuccessful) throw httpException(it.code, text)
            return try {
                decode(text)
            } catch (e: Exception) {
                throw PulseProtocolException("服务端响应无法解析（不是合法的 Pulse JSON 接口）", e)
            }
        }
    }

    /** GET /api/v1/auth/info — 无需会话。 */
    suspend fun authInfo(): AuthInfo = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/auth/info")
        // /auth/info 是公开端点，未登录时也必须可读，否则无法引导首次登录。
        execute(request("GET", url, requireAuth = false)) {
            json.decodeFromString<AuthInfoEnvelope>(it).data
        }
    }

    /**
     * POST /api/v1/auth/handoff — 一次性回跳码兑换会话令牌（无需会话）。
     * 浏览器登录完成后服务端把码经 pulse://auth/callback 送回应用，这里换成 sess_ 令牌。
     */
    suspend fun exchangeHandoff(code: String): String = withContext(Dispatchers.IO) {
        val body = json.encodeToString(HandoffRequest(code = code))
        execute(request("POST", apiHttpUrl("/api/v1/auth/handoff"), body, requireAuth = false)) {
            json.decodeFromString<HandoffEnvelope>(it).data.session
        }
    }

    /**
     * GET /api/v1/session — 真实会话校验。
     * 必须解析响应 JSON 且 data.authenticated=true 才算通过；
     * 200 + HTML 等非 JSON 响应抛 PulseProtocolException，绝不视为已登录；
     * 3xx 重定向拒绝（客户端已禁用跟随）；401 → false。
     *
     * @param sessionToken 未持久化前的令牌，显式传入直接使用（验证通过前不写入存储）。
     */
    suspend fun verifySession(sessionToken: String? = null): Boolean =
        withContext(Dispatchers.IO) {
            val url = apiHttpUrl("/api/v1/session")
            val response = try {
                httpClient.newCall(
                    request("GET", url, requireAuth = false, sessionToken = sessionToken),
                ).execute()
            } catch (e: IOException) {
                throw PulseNetworkException(e)
            }
            response.use {
                when {
                    it.code in 300..399 ->
                        throw PulseHttpException(it.code, "redirect_blocked", "服务器返回重定向，已阻止", null)
                    it.code == 401 -> false
                    !it.isSuccessful ->
                        throw httpException(it.code, it.body?.string().orEmpty())
                    else -> {
                        val text = it.body?.string().orEmpty()
                        val envelope = try {
                            json.decodeFromString<SessionEnvelope>(text)
                        } catch (e: Exception) {
                            throw PulseProtocolException(
                                "会话校验响应不是有效 JSON，服务器地址可能不指向 Pulse 服务",
                                e,
                            )
                        }
                        envelope.data.authenticated
                    }
                }
            }
        }

    /**
     * GET /api/v1/messages — 游标分页。
     * 只允许契约内参数 limit/cursor/status/q/starred/channel/priority，避免 400 invalid_query。
     */
    suspend fun fetchMessages(
        status: String? = null,
        cursor: String? = null,
        query: String? = null,
        limit: Int = 30,
        starred: Boolean? = null,
        channel: String? = null,
        priority: String? = null,
        tag: String? = null,
    ): MessagePage = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/messages").newBuilder().apply {
            addQueryParameter("limit", limit.toString())
            cursor?.takeIf { it.isNotEmpty() }?.let { addQueryParameter("cursor", it) }
            status?.takeIf { it.isNotEmpty() && it != "all" }
                ?.let { addQueryParameter("status", it) }
            query?.takeIf { it.isNotEmpty() }?.let { addQueryParameter("q", it) }
            if (starred == true) addQueryParameter("starred", "true")
            channel?.takeIf { it.isNotEmpty() && it != "all" }
                ?.let { addQueryParameter("channel", it) }
            priority?.takeIf { it.isNotEmpty() && it != "all" }
                ?.let { addQueryParameter("priority", it) }
            tag?.takeIf { it.isNotEmpty() && it != "all" }
                ?.let { addQueryParameter("tag", it) }
        }.build()
        execute(request("GET", url)) {
            val envelope = json.decodeFromString<MessageListEnvelope>(it)
            MessagePage(
                messages = envelope.data,
                hasMore = envelope.meta?.has_more == true,
                nextCursor = envelope.meta?.next_cursor,
            )
        }
    }

    /** GET /api/v1/messages/{id} */
    suspend fun fetchMessage(id: String): Message = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/messages").newBuilder()
            .addPathSegment(id)
            .build()
        execute(request("GET", url)) {
            json.decodeFromString<MessageEnvelope>(it).data
        }
    }

    /** PATCH /api/v1/messages/{id} — status / starred，需 Origin + CSRF。 */
    suspend fun updateMessage(
        id: String,
        status: String? = null,
        starred: Boolean? = null,
    ): Message {
        require(status != null || starred != null) { "PATCH 至少需要一个字段" }
        val body = json.encodeToString(UpdateMessageRequest(status = status, starred = starred))
        return withContext(Dispatchers.IO) {
            val url = apiHttpUrl("/api/v1/messages").newBuilder()
                .addPathSegment(id)
                .build()
            execute(request("PATCH", url, body)) {
                json.decodeFromString<MessageEnvelope>(it).data
            }
        }
    }

    /** DELETE /api/v1/messages/{id} — 软删除，204。 */
    suspend fun deleteMessage(id: String): Unit = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/messages").newBuilder()
            .addPathSegment(id)
            .build()
        execute(request("DELETE", url)) { }
    }

    /** POST /api/v1/messages/mark-all-read — 返回更新条数。 */
    suspend fun markAllRead(
        channel: String? = null,
        priority: String? = null,
        tag: String? = null,
    ): Int = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/messages/mark-all-read")
        val body = if (channel != null || priority != null || tag != null) {
            json.encodeToString(MarkAllReadRequest(channel = channel, priority = priority, tag = tag))
        } else {
            "{}"
        }
        execute(request("POST", url, body)) {
            json.decodeFromString<MarkAllReadEnvelope>(it).data.updated
        }
    }

    /** GET /api/v1/tags — 标签弱聚合计数。 */
    suspend fun fetchTags(channel: String? = null): List<TagSummary> = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/tags").newBuilder().apply {
            channel?.takeIf { it.isNotEmpty() && it != "all" }
                ?.let { addQueryParameter("channel", it) }
        }.build()
        execute(request("GET", url)) {
            json.decodeFromString<TagListEnvelope>(it).data
        }
    }

    /** GET /api/v1/messages/{id}/replies — 按创建时间正序游标分页。 */
    suspend fun fetchReplies(messageId: String, cursor: String? = null): ReplyPage =
        withContext(Dispatchers.IO) {
            val url = apiHttpUrl("/api/v1/messages").newBuilder()
                .addPathSegment(messageId)
                .addPathSegment("replies")
                .apply {
                    cursor?.takeIf { it.isNotEmpty() }?.let { addQueryParameter("cursor", it) }
                }
                .build()
            execute(request("GET", url)) {
                val envelope = json.decodeFromString<ReplyListEnvelope>(it)
                ReplyPage(
                    replies = envelope.data,
                    hasMore = envelope.meta?.has_more == true,
                    nextCursor = envelope.meta?.next_cursor,
                )
            }
        }

    /** POST /api/v1/messages/{id}/replies — 发送回复（需 Origin + CSRF）。 */
    suspend fun createReply(messageId: String, body: String): Reply = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/messages").newBuilder()
            .addPathSegment(messageId)
            .addPathSegment("replies")
            .build()
        val payload = json.encodeToString(CreateReplyRequest(body = body))
        execute(request("POST", url, payload)) {
            json.decodeFromString<ReplyEnvelope>(it).data
        }
    }

    /** GET /api/v1/stats — 收件箱计数。 */
    suspend fun fetchStats(): Stats = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/stats")
        execute(request("GET", url)) {
            json.decodeFromString<StatsEnvelope>(it).data
        }
    }

    /** DELETE /api/v1/session — 撤销服务端会话，204。 */
    suspend fun logout(): Unit = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/session")
        execute(request("DELETE", url)) { }
    }

    /**
     * POST /api/v1/devices — 注册设备并注册/轮换 FCM 令牌。
     * 同一 installation_id 再次上报即轮换（替换令牌并恢复投递）；
     * 会话 + CSRF 保护，响应只含 fcm_enabled，不回显令牌。
     */
    suspend fun registerDevice(
        installationId: String,
        platform: String,
        name: String,
        fcmToken: String? = null,
    ): DeviceRecord = withContext(Dispatchers.IO) {
        val body = json.encodeToString(
            RegisterDeviceRequest(
                installation_id = installationId,
                name = name,
                platform = platform,
                fcm_token = fcmToken,
            ),
        )
        execute(request("POST", apiHttpUrl("/api/v1/devices"), body)) {
            json.decodeFromString<DeviceEnvelope>(it).data
        }
    }

    /**
     * POST /api/v1/ws-ticket — 一次性 WebSocket 票据（TTL 60s）。
     * 会话 + CSRF；WS 握手只携带票据与 Origin，不带会话 Cookie。
     */
    suspend fun wsTicket(): WsTicket = withContext(Dispatchers.IO) {
        execute(request("POST", apiHttpUrl("/api/v1/ws-ticket"), "{}")) {
            json.decodeFromString<WsTicketEnvelope>(it).data
        }
    }

    /** DELETE /api/v1/devices/{id}/fcm — 注销 FCM 令牌（退出登录/卸载时调用）。 */
    suspend fun unregisterFcm(deviceId: String): Unit = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/devices")
            .newBuilder()
            .addPathSegment(deviceId)
            .addPathSegment("fcm")
            .build()
        execute(request("DELETE", url)) { }
    }

    /* -------------------------------- 频道 Channels -------------------------------- */

    suspend fun fetchChannels(): List<Channel> = withContext(Dispatchers.IO) {
        execute(request("GET", apiHttpUrl("/api/v1/channels"))) {
            json.decodeFromString<ChannelListEnvelope>(it).data
        }
    }

    suspend fun fetchChannel(channelId: String): ChannelDetail = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/channels").newBuilder().addPathSegment(channelId).build()
        execute(request("GET", url)) {
            json.decodeFromString<ChannelDetailEnvelope>(it).data
        }
    }

    suspend fun createChannel(input: CreateChannelRequest): ChannelDetail = withContext(Dispatchers.IO) {
        val body = json.encodeToString(input)
        execute(request("POST", apiHttpUrl("/api/v1/channels"), body)) {
            json.decodeFromString<ChannelDetailEnvelope>(it).data
        }
    }

    suspend fun updateChannel(channelId: String, input: UpdateChannelRequest): ChannelDetail =
        withContext(Dispatchers.IO) {
            val url = apiHttpUrl("/api/v1/channels").newBuilder().addPathSegment(channelId).build()
            val body = json.encodeToString(input)
            execute(request("PATCH", url, body)) {
                json.decodeFromString<ChannelDetailEnvelope>(it).data
            }
        }

    suspend fun deleteChannel(channelId: String): Unit = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/channels").newBuilder().addPathSegment(channelId).build()
        execute(request("DELETE", url)) { }
    }

    suspend fun mergeChannel(
        channelId: String,
        input: MergeChannelRequest,
    ): MergeChannelResult = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/channels").newBuilder()
            .addPathSegment(channelId)
            .addPathSegment("merge")
            .build()
        val body = json.encodeToString(input)
        execute(request("POST", url, body)) {
            json.decodeFromString<MergeChannelEnvelope>(it).data
        }
    }

    suspend fun fetchChannelTokens(channelId: String): List<ChannelToken> = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/channels").newBuilder()
            .addPathSegment(channelId)
            .addPathSegment("tokens")
            .build()
        execute(request("GET", url)) {
            json.decodeFromString<ChannelTokenListEnvelope>(it).data
        }
    }

    suspend fun createChannelToken(
        channelId: String,
        label: String? = null,
    ): CreatedChannelToken = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/channels").newBuilder()
            .addPathSegment(channelId)
            .addPathSegment("tokens")
            .build()
        val body = json.encodeToString(CreateChannelTokenRequest(label = label))
        execute(request("POST", url, body)) {
            json.decodeFromString<CreatedChannelTokenEnvelope>(it).data
        }
    }

    suspend fun rotateChannelToken(channelId: String, tokenId: String): CreatedChannelToken =
        withContext(Dispatchers.IO) {
            val url = apiHttpUrl("/api/v1/channels").newBuilder()
                .addPathSegment(channelId)
                .addPathSegment("tokens")
                .addPathSegment(tokenId)
                .addPathSegment("rotate")
                .build()
            execute(request("POST", url, "{}")) {
                json.decodeFromString<CreatedChannelTokenEnvelope>(it).data
            }
        }

    suspend fun revokeChannelToken(channelId: String, tokenId: String): Unit =
        withContext(Dispatchers.IO) {
            val url = apiHttpUrl("/api/v1/channels").newBuilder()
                .addPathSegment(channelId)
                .addPathSegment("tokens")
                .addPathSegment(tokenId)
                .build()
            execute(request("DELETE", url)) { }
        }

    suspend fun fetchChannelDestinations(channelId: String): List<ChannelDestination> =
        withContext(Dispatchers.IO) {
            val url = apiHttpUrl("/api/v1/channels").newBuilder()
                .addPathSegment(channelId)
                .addPathSegment("destinations")
                .build()
            execute(request("GET", url)) {
                json.decodeFromString<ChannelDestinationListEnvelope>(it).data
            }
        }

    suspend fun createChannelDestination(
        channelId: String,
        input: CreateChannelDestinationRequest,
    ): ChannelDestination = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/channels").newBuilder()
            .addPathSegment(channelId)
            .addPathSegment("destinations")
            .build()
        val body = json.encodeToString(input)
        execute(request("POST", url, body)) {
            json.decodeFromString<ChannelDestinationEnvelope>(it).data
        }
    }

    suspend fun updateChannelDestination(
        channelId: String,
        destinationId: String,
        input: UpdateChannelDestinationRequest,
    ): ChannelDestination = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/channels").newBuilder()
            .addPathSegment(channelId)
            .addPathSegment("destinations")
            .addPathSegment(destinationId)
            .build()
        val body = json.encodeToString(input)
        execute(request("PATCH", url, body)) {
            json.decodeFromString<ChannelDestinationEnvelope>(it).data
        }
    }

    suspend fun deleteChannelDestination(channelId: String, destinationId: String): Unit =
        withContext(Dispatchers.IO) {
            val url = apiHttpUrl("/api/v1/channels").newBuilder()
                .addPathSegment(channelId)
                .addPathSegment("destinations")
                .addPathSegment(destinationId)
                .build()
            execute(request("DELETE", url)) { }
        }

    suspend fun testChannelDestination(channelId: String, destinationId: String): TestActionResult =
        withContext(Dispatchers.IO) {
            val url = apiHttpUrl("/api/v1/channels").newBuilder()
                .addPathSegment(channelId)
                .addPathSegment("destinations")
                .addPathSegment(destinationId)
                .addPathSegment("test")
                .build()
            execute(request("POST", url, "{}")) {
                json.decodeFromString<TestActionEnvelope>(it).data
            }
        }

    /* -------------------------------- 设备 Devices -------------------------------- */

    suspend fun fetchDevices(): List<DeviceRecord> = withContext(Dispatchers.IO) {
        execute(request("GET", apiHttpUrl("/api/v1/devices"))) {
            json.decodeFromString<DeviceListEnvelope>(it).data
        }
    }

    suspend fun updateDevice(deviceId: String, input: UpdateDeviceRequest): DeviceRecord =
        withContext(Dispatchers.IO) {
            val url = apiHttpUrl("/api/v1/devices").newBuilder().addPathSegment(deviceId).build()
            val body = json.encodeToString(input)
            execute(request("PATCH", url, body)) {
                json.decodeFromString<DeviceEnvelope>(it).data
            }
        }

    suspend fun revokeDevice(deviceId: String): Unit = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/devices").newBuilder().addPathSegment(deviceId).build()
        execute(request("DELETE", url)) { }
    }

    suspend fun testDevice(deviceId: String): TestActionResult = withContext(Dispatchers.IO) {
        val url = apiHttpUrl("/api/v1/devices").newBuilder()
            .addPathSegment(deviceId)
            .addPathSegment("test")
            .build()
        execute(request("POST", url, "{}")) {
            json.decodeFromString<TestActionEnvelope>(it).data
        }
    }

    /* -------------------------------- 设置 Settings -------------------------------- */

    suspend fun fetchSettings(): ServerSettings = withContext(Dispatchers.IO) {
        execute(request("GET", apiHttpUrl("/api/v1/settings"))) {
            json.decodeFromString<ServerSettingsEnvelope>(it).data
        }
    }

    suspend fun updateSettings(input: UpdateSettingsRequest): ServerSettings =
        withContext(Dispatchers.IO) {
            val body = json.encodeToString(input)
            execute(request("PATCH", apiHttpUrl("/api/v1/settings"), body)) {
                json.decodeFromString<ServerSettingsEnvelope>(it).data
            }
        }

    /* -------------------------------- 事件回放 Events -------------------------------- */

    /**
     * GET /api/v1/events?after_sequence=...&limit=...
     * 游标过期返回 410 `cursor_expired`，由调用方回退重同步。
     */
    suspend fun fetchEvents(afterSequence: Long, limit: Int = 100): EventPage =
        withContext(Dispatchers.IO) {
            val url = apiHttpUrl("/api/v1/events").newBuilder()
                .addQueryParameter("after_sequence", afterSequence.coerceAtLeast(0L).toString())
                .addQueryParameter("limit", limit.coerceIn(1, 500).toString())
                .build()
            execute(request("GET", url)) {
                val envelope = json.decodeFromString<EventListEnvelope>(it)
                EventPage(
                    events = envelope.data,
                    hasMore = envelope.meta?.has_more == true,
                    latestSequence = envelope.meta?.latest_sequence ?: afterSequence,
                    throughSequence = envelope.meta?.through_sequence ?: afterSequence,
                )
            }
        }
}
