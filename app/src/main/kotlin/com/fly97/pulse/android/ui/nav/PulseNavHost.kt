package com.fly97.pulse.android.ui.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.ui.screens.ChannelsScreen
import com.fly97.pulse.android.ui.screens.DetailScreen
import com.fly97.pulse.android.ui.screens.DevicesScreen
import com.fly97.pulse.android.ui.screens.InboxScreen
import com.fly97.pulse.android.ui.screens.LoginScreen
import com.fly97.pulse.android.ui.screens.OverviewScreen
import com.fly97.pulse.android.ui.screens.SettingsScreen
import com.fly97.pulse.android.ui.screens.SmsForwardScreen
import com.fly97.pulse.android.ui.viewmodels.InboxViewModel

object Routes {
    const val INBOX = "inbox"
    const val OVERVIEW = "overview"
    const val CHANNELS = "channels"
    const val DEVICES = "devices"
    const val SETTINGS = "settings"
    const val SMS_FORWARD = "sms_forward"
    const val DETAIL = "detail/{messageId}"

    fun detail(messageId: String) = "detail/$messageId"
}

private data class TopTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val TOP_TABS = listOf(
    TopTab(Routes.INBOX, "收件箱", Icons.Filled.Inbox, Icons.Outlined.Inbox),
    TopTab(Routes.OVERVIEW, "概览", Icons.Filled.Insights, Icons.Outlined.Insights),
    TopTab(Routes.DEVICES, "设备", Icons.Filled.Devices, Icons.Outlined.Devices),
    TopTab(Routes.SETTINGS, "管理", Icons.Filled.Settings, Icons.Outlined.Settings),
)

private val TOP_TAB_ROUTES = TOP_TABS.map { it.route }.toSet()

/**
 * 顶层：按登录态在「登录页」与「主界面 5-Tab MD3 导航」之间切换。
 * 会话失效（401）时清除本地凭据并回到登录页。
 */
@Composable
fun PulseRoot(app: PulseApp) {
    val loggedIn by app.authState.collectAsState()
    val notice by app.notice.collectAsState()
    val pendingMessageId by app.pendingMessageId.collectAsState()

    if (loggedIn) {
        LaunchedEffect(loggedIn) {
            app.pushRuntimeController.syncRuntime()
            app.deviceRegistrar.registerAfterLogin()
        }
        PulseNavHost(
            onSessionExpired = {
                app.pushRuntimeController.stopAll()
                app.smsCoordinator.onLogoutOrSessionExpired()
                app.notificationDeduper.clear()
                app.sessionStore.clearSession()
                app.messageCache.clear()
                app.authState.value = false
            },
            pendingMessageId = pendingMessageId,
            onPendingConsumed = { app.pendingMessageId.value = null },
        )
    } else {
        LaunchedEffect(Unit) {
            app.pushRuntimeController.stopAll()
            app.realtime.reset()
        }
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
    val inboxViewModel: InboxViewModel = viewModel(factory = InboxViewModel.Factory)
    val inboxState by inboxViewModel.state.collectAsState()
    val unreadCount = inboxState.stats?.unread ?: 0

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in TOP_TAB_ROUTES

    fun navigateTopTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openDetail(messageId: String) {
        val route = Routes.detail(messageId)
        navController.navigate(route) {
            launchSingleTop = true
            if (navController.currentDestination?.route == Routes.DETAIL) {
                popUpTo(Routes.DETAIL) { inclusive = true }
            }
        }
    }

    // 通知点击：登录态下自动跳转对应消息详情（避免连点多条通知无限堆叠详情栈）。
    LaunchedEffect(pendingMessageId) {
        val id = pendingMessageId ?: return@LaunchedEffect
        openDetail(id)
        onPendingConsumed()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    TOP_TABS.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateTopTab(tab.route) },
                            icon = {
                                if (tab.route == Routes.INBOX && unreadCount > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge {
                                                Text(if (unreadCount > 99) "99+" else unreadCount.toString())
                                            }
                                        },
                                    ) {
                                        Icon(
                                            if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label,
                                        )
                                    }
                                } else {
                                    Icon(
                                        if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                }
                            },
                            label = { Text(tab.label, maxLines = 1) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            NavHost(
                navController = navController,
                startDestination = Routes.INBOX,
                enterTransition = { fadeIn(tween(200)) },
                exitTransition = { fadeOut(tween(150)) },
            ) {
                composable(Routes.INBOX) {
                    InboxScreen(
                        viewModel = inboxViewModel,
                        onOpenDetail = ::openDetail,
                        onSessionExpired = onSessionExpired,
                    )
                }
                composable(Routes.OVERVIEW) {
                    OverviewScreen(
                        onOpenDetail = ::openDetail,
                        onOpenInbox = { navigateTopTab(Routes.INBOX) },
                        onOpenSettings = { navigateTopTab(Routes.SETTINGS) },
                        onSessionExpired = onSessionExpired,
                    )
                }
                composable(Routes.CHANNELS) {
                    ChannelsScreen(
                        onViewMessages = { slug ->
                            inboxViewModel.applyChannelFilter(slug)
                            navigateTopTab(Routes.INBOX)
                        },
                        onBack = { navController.popBackStack() },
                        onSessionExpired = onSessionExpired,
                    )
                }
                composable(Routes.DEVICES) {
                    DevicesScreen(onSessionExpired = onSessionExpired)
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        onOpenChannels = {
                            navController.navigate(Routes.CHANNELS) {
                                launchSingleTop = true
                            }
                        },
                        onOpenSmsForward = {
                            navController.navigate(Routes.SMS_FORWARD) {
                                launchSingleTop = true
                            }
                        },
                        onSessionExpired = onSessionExpired,
                    )
                }
                composable(Routes.SMS_FORWARD) {
                    SmsForwardScreen(
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(
                    route = Routes.DETAIL,
                    arguments = listOf(navArgument("messageId") { type = NavType.StringType }),
                    enterTransition = {
                        slideIntoContainer(
                            AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = tween(260),
                        ) + fadeIn(tween(200))
                    },
                    exitTransition = {
                        fadeOut(tween(160))
                    },
                    popEnterTransition = {
                        slideIntoContainer(
                            AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = tween(220),
                        ) + fadeIn(tween(180))
                    },
                    popExitTransition = {
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = tween(240),
                        ) + fadeOut(tween(180))
                    },
                ) { entry ->
                    DetailScreen(
                        messageId = entry.arguments?.getString("messageId").orEmpty(),
                        onBack = { navController.popBackStack() },
                        onSessionExpired = onSessionExpired,
                    )
                }
            }
        }
    }
}
