package com.fly97.pulse.android.sms.shizuku

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

enum class ShizukuState {
    UNAVAILABLE,
    UNAUTHORIZED,
    AUTHORIZED,
}

data class ShizukuGrantResult(
    val success: Boolean,
    val summary: String,
)

/**
 * 可选 Shizuku 增强封装：
 * - 未安装或未启动 Shizuku 时所有方法安全降级，不影响常规权限链路；
 * - 已授权时支持一键授予 SMS/电话权限、放行 Android 13+ 受限设置与 AppOps、加入电池优化白名单。
 */
object ShizukuHelper {

    const val PERMISSION_REQUEST_CODE = 10_301

    fun currentState(): ShizukuState {
        return try {
            if (!Shizuku.pingBinder()) return ShizukuState.UNAVAILABLE
            if (Shizuku.isPreV11()) return ShizukuState.UNAVAILABLE
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                ShizukuState.AUTHORIZED
            } else {
                ShizukuState.UNAUTHORIZED
            }
        } catch (_: Throwable) {
            ShizukuState.UNAVAILABLE
        }
    }

    fun requestPermission(): Boolean {
        return try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * 通过 Shizuku Shell 权限一键完成：
     * 1. pm grant RECEIVE_SMS / READ_SMS / READ_PHONE_STATE / READ_PHONE_NUMBERS
     * 2. appops set ACCESS_RESTRICTED_SETTINGS / READ_SMS / RECEIVE_SMS allow
     * 3. cmd deviceidle whitelist +<pkg>
     */
    suspend fun grantSmsPermissionsAndAppOps(context: Context): ShizukuGrantResult =
        withContext(Dispatchers.IO) {
            if (currentState() != ShizukuState.AUTHORIZED) {
                return@withContext ShizukuGrantResult(false, "Shizuku 未运行或未授权")
            }
            val pkg = context.packageName
            val commands = listOf(
                "pm grant $pkg android.permission.RECEIVE_SMS",
                "pm grant $pkg android.permission.READ_SMS",
                "pm grant $pkg android.permission.READ_PHONE_STATE",
                "pm grant $pkg android.permission.READ_PHONE_NUMBERS",
                "appops set $pkg ACCESS_RESTRICTED_SETTINGS allow",
                "appops set $pkg READ_SMS allow",
                "appops set $pkg RECEIVE_SMS allow",
                "cmd deviceidle whitelist +$pkg",
            )
            var okCount = 0
            for (cmd in commands) {
                if (execShell(cmd)) okCount++
            }
            if (okCount > 0) {
                ShizukuGrantResult(true, "已通过 Shizuku 放行 $okCount/${commands.size} 项权限与策略")
            } else {
                ShizukuGrantResult(false, "Shizuku 执行命令失败，请检查 Shizuku 服务状态")
            }
        }

    private fun execShell(command: String): Boolean {
        return try {
            // Shizuku.newProcess 在 13.x 为受限/反射可调用入口，统一用反射避免编译期私有限制
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            )
            method.isAccessible = true
            val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as? Process
                ?: return false
            val exitCode = process.waitFor()
            exitCode == 0
        } catch (_: Throwable) {
            false
        }
    }
}
