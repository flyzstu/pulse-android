package com.fly97.pulse.android.data.device

import android.content.Context
import android.util.Log
import com.fly97.pulse.android.data.api.PulseApi
import com.fly97.pulse.android.data.push.NotificationHelper
import com.fly97.pulse.android.data.push.PushManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** FCM 端到端连接与注册诊断状态，供设置页与概览页实时查看。 */
data class FcmConnectionState(
    val checking: Boolean = false,
    val configured: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val tokenReady: Boolean = false,
    val tokenPrefix: String? = null,
    val serverBound: Boolean = false,
    val deviceId: String? = null,
    val lastCheckedAtMs: Long? = null,
    val lastReceivedAtMs: Long? = null,
    val lastError: String? = null,
)

/**
 * 登录后注册/轮换设备与 FCM 令牌，退出时注销，并对外暴露实时 FCM 连接诊断状态。
 */
class DeviceRegistrar(
    private val context: Context,
    private val api: PulseApi,
    private val store: DeviceStore,
) {
    private val _fcmState = MutableStateFlow(
        FcmConnectionState(
            configured = PushManager.isConfigured(context),
            notificationsEnabled = PushManager.notificationsEnabled(context),
            deviceId = store.deviceId,
        ),
    )
    val fcmState: StateFlow<FcmConnectionState> = _fcmState.asStateFlow()

    /** 登录成功后调用：上报安装 ID + 当前 FCM 令牌（服务端会话 + CSRF）。 */
    suspend fun registerAfterLogin() = checkAndSyncFcm()

    /** 手动或自动检测本机到 Google FCM 的连通性，并同步服务端绑定状态。 */
    suspend fun checkAndSyncFcm() = withContext(Dispatchers.IO) {
        val configured = PushManager.isConfigured(context)
        val notifEnabled = PushManager.notificationsEnabled(context)
        _fcmState.update {
            it.copy(
                checking = true,
                configured = configured,
                notificationsEnabled = notifEnabled,
                lastError = null,
            )
        }
        if (!configured) {
            _fcmState.update {
                it.copy(
                    checking = false,
                    tokenReady = false,
                    serverBound = false,
                    lastCheckedAtMs = System.currentTimeMillis(),
                    lastError = "未配置 Firebase（缺少 google-services.json）",
                )
            }
            return@withContext
        }

        val tokenResult = PushManager.fetchRegistrationTokenResult(context)
        val token = tokenResult.getOrNull()
        if (token == null) {
            val rawErr = tokenResult.exceptionOrNull()?.message ?: "获取 FCM 令牌失败"
            val friendly = when {
                rawErr.contains("SERVICE_NOT_AVAILABLE", ignoreCase = true) ->
                    "Google FCM 服务不可达（SERVICE_NOT_AVAILABLE，请检查网络或代理）"
                rawErr.contains("MISSING_INSTANCEID_SERVICE", ignoreCase = true) ->
                    "缺少 Google Play 服务框架，无法使用 FCM"
                else -> rawErr
            }
            Log.w(TAG, "FCM 令牌检测失败: $rawErr")
            _fcmState.update {
                it.copy(
                    checking = false,
                    tokenReady = false,
                    serverBound = false,
                    lastCheckedAtMs = System.currentTimeMillis(),
                    lastError = friendly,
                )
            }
            return@withContext
        }

        val prefix = token.take(12) + "…"
        runCatching { upload(token) }
            .onSuccess { bound ->
                _fcmState.update {
                    it.copy(
                        checking = false,
                        tokenReady = true,
                        tokenPrefix = prefix,
                        serverBound = bound,
                        deviceId = store.deviceId,
                        lastCheckedAtMs = System.currentTimeMillis(),
                        lastError = if (bound) null else "服务端未确认 FCM 绑定状态",
                    )
                }
            }
            .onFailure { e ->
                Log.w(TAG, "设备注册失败: ${e.message}")
                _fcmState.update {
                    it.copy(
                        checking = false,
                        tokenReady = true,
                        tokenPrefix = prefix,
                        serverBound = false,
                        lastCheckedAtMs = System.currentTimeMillis(),
                        lastError = "已获取 FCM 令牌，但上报 Pulse 服务端失败：${e.message}",
                    )
                }
            }
    }

    /** 刷新系统通知权限状态（不重新请求网络）。 */
    fun refreshLocalFlags() {
        _fcmState.update {
            it.copy(
                configured = PushManager.isConfigured(context),
                notificationsEnabled = PushManager.notificationsEnabled(context),
                deviceId = store.deviceId,
            )
        }
    }

    /** PulseFcmService 收到推送时记录最近到达时间，方便用户在设置页确认 FCM 真实收过消息。 */
    fun recordFcmMessageReceived() {
        _fcmState.update {
            it.copy(
                tokenReady = true,
                serverBound = true,
                lastReceivedAtMs = System.currentTimeMillis(),
                lastError = null,
            )
        }
    }

    /** onNewToken：同一 installation_id 上报新令牌完成轮换。 */
    suspend fun rotateToken(token: String) = withContext(Dispatchers.IO) {
        if (!PushManager.isConfigured(context)) return@withContext
        runCatching { upload(token) }
            .onSuccess { bound ->
                _fcmState.update {
                    it.copy(
                        tokenReady = true,
                        tokenPrefix = token.take(12) + "…",
                        serverBound = bound,
                        deviceId = store.deviceId,
                        lastCheckedAtMs = System.currentTimeMillis(),
                        lastError = null,
                    )
                }
            }
            .onFailure { Log.w(TAG, "FCM 令牌轮换失败: ${it.message}") }
    }

    /** 退出登录：注销服务端 FCM 令牌（须在会话撤销前调用）；未注册则跳过。 */
    suspend fun unregisterOnLogout() = withContext(Dispatchers.IO) {
        val id = store.deviceId ?: return@withContext
        runCatching { api.unregisterFcm(id) }
            .onFailure { Log.w(TAG, "FCM 令牌注销失败: ${it.message}") }
        _fcmState.update { it.copy(serverBound = false, lastError = null) }
    }

    /** 退出登录后清理本机已展示的全部通知（含各频道摘要），避免登出后仍看到推送。 */
    fun clearShownNotifications() {
        runCatching { NotificationHelper.clearAll(context) }
            .onFailure { Log.w(TAG, "清理本机通知失败: ${it.message}") }
    }

    private suspend fun upload(token: String): Boolean {
        val device = api.registerDevice(
            installationId = store.installationId,
            platform = "android",
            name = "Pulse Android",
            fcmToken = token,
        )
        store.deviceId = device.id
        Log.i(TAG, "设备已注册/轮换: device=${device.id} fcm=${device.fcm_enabled}")
        return device.fcm_enabled
    }

    companion object {
        private const val TAG = "PulseDevice"
    }
}
