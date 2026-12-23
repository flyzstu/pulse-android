package com.fly97.pulse.android.ui.nav

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.fly97.pulse.android.ui.screens.DetailScreen
import com.fly97.pulse.android.ui.screens.InboxScreen
import com.fly97.pulse.android.ui.screens.LoginScreen
import com.fly97.pulse.android.ui.screens.SettingsScreen

object Routes {
    const val LOGIN = "login"
    const val INBOX = "inbox"
    const val SETTINGS = "settings"
    const val DETAIL = "detail/{messageId}"

    fun detail(messageId: String) = "detail/$messageId"
}

@Composable
fun PulseNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Routes.LOGIN) {
        composable(Routes.LOGIN) {
            LoginScreen(
                onLogin = {
                    navController.navigate(Routes.INBOX) {
                        popUpTo(Routes.LOGIN) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.INBOX) {
            InboxScreen(
                onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
            )
        }
        composable(
            route = Routes.DETAIL,
            arguments = listOf(navArgument("messageId") { type = NavType.StringType }),
        ) { entry ->
            DetailScreen(
                messageId = entry.arguments?.getString("messageId").orEmpty(),
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
