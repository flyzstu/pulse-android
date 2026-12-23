package com.fly97.pulse.android.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.ui.screens.DetailScreen
import com.fly97.pulse.android.ui.screens.InboxScreen
import com.fly97.pulse.android.ui.screens.LoginScreen
import com.fly97.pulse.android.ui.screens.SettingsScreen

object Routes {
    const val INBOX = "inbox"
    const val SETTINGS = "settings"
    const val DETAIL = "detail/{messageId}"

    fun detail(messageId: String) = "detail/$messageId"
}

/**
 * 顶层：按登录态在「登录页」与「主界面导航」之间切换。
 * 会话失效（401）时清除本地凭据并回到登录页。
 */
@Composable
fun PulseRoot(app: PulseApp) {
    val loggedIn by app.authState.collectAsState()
    val notice by app.notice.collectAsState()
    val pendingMessageId by app.pendingMessageId.collectAsState()

    if (loggedIn) {
        // 登录成功：注册/轮换设备与 FCM 令牌（无 Firebase 配置时内部静默跳过，
        // 失败只记录日志，不阻塞主界面）。
        LaunchedEffect(loggedIn) { app.deviceRegistrar.registerAfterLogin() }
        PulseNavHost(
            onSessionExpired = {
                app.sessionStore.clearSession()
                app.messageCache.clear()
                // 401 失效同样清理 WebView 会话 Cookie，避免残留登录态。
                runCatching {
                    android.webkit.CookieManager.getInstance().removeAllCookies(null)
                    android.webkit.CookieManager.getInstance().flush()
                }
                app.authState.value = false
            },
            pendingMessageId = pendingMessageId,
            onPendingConsumed = { app.pendingMessageId.value = null },
        )
    } else {
        // 退出登录/会话失效：断开实时连接并清空游标进度（跨会话/服务器隔离）。
        LaunchedEffect(Unit) { app.realtime.reset() }
        LoginScreen(
            onLogin = { app.authState.value = true },
            notice = notice,
            onNoticeShown = { app.notice.value = null },
        )
    }
}

@Composable
fun PulseNavHost(
    onSessionExpired: () -> Unit,
    pendingMessageId: String?,
    onPendingConsumed: () -> Unit,
) {
    val navController = rememberNavController()

    // 通知点击：登录态下自动跳转对应消息详情。
    LaunchedEffect(pendingMessageId) {
        val id = pendingMessageId ?: return@LaunchedEffect
        navController.navigate(Routes.detail(id))
        onPendingConsumed()
    }

    NavHost(navController = navController, startDestination = Routes.INBOX) {
        composable(Routes.INBOX) {
            InboxScreen(
                onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onSessionExpired = onSessionExpired,
            )
        }
        composable(
            route = Routes.DETAIL,
            arguments = listOf(navArgument("messageId") { type = NavType.StringType }),
        ) { entry ->
            DetailScreen(
                messageId = entry.arguments?.getString("messageId").orEmpty(),
                onBack = { navController.popBackStack() },
                onSessionExpired = onSessionExpired,
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
