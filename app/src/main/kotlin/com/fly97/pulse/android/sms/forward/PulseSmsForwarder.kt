package com.fly97.pulse.android.sms.forward

import android.os.Build
import com.fly97.pulse.android.data.model.MessageEnvelope
import com.fly97.pulse.android.sms.data.SmsForwardConfig
import com.fly97.pulse.android.sms.data.SmsMessageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.util.concurrent.TimeUnit

@Serializable
private data class PulseCreateMessagePayload(
    val title: String,
    val body: String,
    val priority: String = "normal",
    val tags: List<String> = emptyList(),
    val payload: JsonObject,
)

/**
 * Pulse 原生短信转发器：使用绑定的频道 Bearer Token 直连 `POST /api/v1/messages`，
 * 携带 `Idempotency-Key`（服务端天然幂等）与原生 `tags`。
 */
class PulseSmsForwarder(
    private val installationIdProvider: () -> String,
) {
    sealed class Result {
        data class Success(val remoteMessageId: String, val code: Int) : Result()
        data class Failure(val message: String, val code: Int? = null) : Result()
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun send(
        config: SmsForwardConfig,
        message: SmsMessageEntity,
        tags: List<String>,
        hasOtp: Boolean,
    ): Result = withContext(Dispatchers.IO) {
        val baseUrl = config.boundServerUrl.trim().trimEnd('/')
        if (baseUrl.isEmpty() || config.channelToken.isBlank()) {
            return@withContext Result.Failure("未绑定 Pulse 频道或发送令牌，请在短信转发设置中完成绑定")
        }

        val simTag = message.simSlot?.let { " · 卡$it" }.orEmpty()
        val title = ("短信 · ${message.sender}$simTag").take(200)
        val priority = if (hasOtp) "high" else "normal"
        val idempotencyKey = ("sms-" + (message.fingerprint ?: "${message.id}-${message.receivedAt}")).take(120)

        val extraPayload = buildJsonObject {
            put("source", JsonPrimitive("android_sms"))
            put("sender", JsonPrimitive(message.sender))
            put("received_at", JsonPrimitive(Instant.ofEpochMilli(message.receivedAt).toString()))
            put("device_model", JsonPrimitive(Build.MODEL))
            put("source_installation_id", JsonPrimitive(installationIdProvider()))
            message.simSlot?.let { put("sim_slot", JsonPrimitive(it)) }
            message.simDisplayName?.takeIf { it.isNotBlank() }?.let { put("sim_name", JsonPrimitive(it)) }
            message.receiverPhone?.takeIf { it.isNotBlank() }?.let { put("receiver", JsonPrimitive(it)) }
            message.matchedRuleName?.takeIf { it.isNotBlank() }?.let { put("rule", JsonPrimitive(it)) }
        }

        val bodyJson = json.encodeToString(
            PulseCreateMessagePayload(
                title = title,
                body = message.body.take(20000),
                priority = priority,
                tags = tags.take(10),
                payload = extraPayload,
            ),
        )

        val req = Request.Builder()
            .url("$baseUrl/api/v1/messages")
            .header("Accept", "application/json")
            .header("Authorization", "Bearer ${config.channelToken}")
            .header("Idempotency-Key", idempotencyKey)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val remoteId = runCatching {
                        json.decodeFromString<MessageEnvelope>(text).data.id
                    }.getOrDefault("")
                    Result.Success(remoteMessageId = remoteId, code = resp.code)
                } else {
                    Result.Failure(
                        message = "HTTP ${resp.code}: ${text.take(240)}",
                        code = resp.code,
                    )
                }
            }
        } catch (e: Exception) {
            Result.Failure(e.message ?: e.javaClass.simpleName)
        }
    }
}
