package com.fly97.pulse.android.data.device

import android.content.Context
import android.util.Log
import com.fly97.pulse.android.data.api.PulseApi
import com.fly97.pulse.android.data.push.NotificationHelper
import com.fly97.pulse.android.data.push.PushManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 登录后注册/轮换设备与 FCM 令牌，退出时注销。
 *
 * 无 Firebase 配置时全部静默跳过——与服务端缺 FCM 配置的行为一致，
 * 不影响登录与其他推送通道。所有失败只记录日志，不阻塞登录/退出。
 */
class DeviceRegistrar(
    private val context: Context,
    private val api: PulseApi,
    private val store: DeviceStore,
) {
    /** 登录成功后调用：上报安装 ID + 当前 FCM 令牌（服务端会话 + CSRF）。 */
    suspend fun registerAfterLogin() = withContext(Dispatchers.IO) {
        if (!PushManager.isConfigured(context)) return@withContext
        val token = PushManager.fetchRegistrationToken(context)
        if (token == null) {
            Log.w(TAG, "FCM 已配置但获取令牌失败，跳过设备注册")
            return@withContext
        }
        runCatching { upload(token) }
            .onFailure { Log.w(TAG, "设备注册失败: ${it.message}") }
    }

    /** onNewToken：同一 installation_id 上报新令牌完成轮换。 */
    suspend fun rotateToken(token: String) = withContext(Dispatchers.IO) {
        if (!PushManager.isConfigured(context)) return@withContext
        runCatching { upload(token) }
            .onFailure { Log.w(TAG, "FCM 令牌轮换失败: ${it.message}") }
    }

    /** 退出登录：注销服务端 FCM 令牌（须在会话撤销前调用）；未注册则跳过。 */
    suspend fun unregisterOnLogout() = withContext(Dispatchers.IO) {
        val id = store.deviceId ?: return@withContext
        runCatching { api.unregisterFcm(id) }
            .onFailure { Log.w(TAG, "FCM 令牌注销失败: ${it.message}") }
    }

    /** 退出登录后清理本机已展示的全部通知（含各频道摘要），避免登出后仍看到推送。 */
    fun clearShownNotifications() {
        runCatching { NotificationHelper.clearAll(context) }
            .onFailure { Log.w(TAG, "清理本机通知失败: ${it.message}") }
    }

    private suspend fun upload(token: String) {
        val device = api.registerDevice(
            installationId = store.installationId,
            platform = "android",
            name = "Pulse Android",
            fcmToken = token,
        )
        store.deviceId = device.id
        Log.i(TAG, "设备已注册/轮换: device=${device.id} fcm=${device.fcm_enabled}")
    }

    companion object {
        private const val TAG = "PulseDevice"
    }
}
