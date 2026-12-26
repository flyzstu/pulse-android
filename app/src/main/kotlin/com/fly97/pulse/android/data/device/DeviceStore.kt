package com.fly97.pulse.android.data.device

import android.content.Context
import java.util.UUID

/**
 * 设备身份（安装 ID + 服务端设备 ID）。
 *
 * 安装 ID 首次启动生成后持久化，跨登录保留，服务端按它幂等注册并轮换
 * FCM 令牌；服务端设备 ID 由注册响应写入。退出登录不清除（设备行与令牌
 * 解绑由 [com.fly97.pulse.android.data.device.DeviceRegistrar] 显式完成）。
 */
class DeviceStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 稳定安装标识（UUID，满足服务端 8–128 字符约束）。 */
    val installationId: String
        get() = prefs.getString(KEY_INSTALLATION, null)
            ?: UUID.randomUUID().toString().also {
                prefs.edit().putString(KEY_INSTALLATION, it).apply()
            }

    /** 服务端设备 ID；未注册成功时为 null。 */
    var deviceId: String?
        get() = prefs.getString(KEY_DEVICE, null)
        set(value) {
            prefs.edit().putString(KEY_DEVICE, value).apply()
        }

    companion object {
        const val PREFS_NAME = "pulse_device"
        private const val KEY_INSTALLATION = "installation_id"
        private const val KEY_DEVICE = "device_id"
    }
}
