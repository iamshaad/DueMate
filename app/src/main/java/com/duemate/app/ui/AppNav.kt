package com.duemate.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.duemate.app.LaunchEvent
import com.duemate.app.ui.screens.CaptureScreen
import com.duemate.app.ui.screens.DashboardScreen
import com.duemate.app.ui.screens.DetailsScreen
import com.duemate.app.ui.screens.ReviewScreen
import com.duemate.app.ui.screens.SettingsScreen

object Routes {
    const val DASHBOARD = "dashboard"
    const val CAPTURE = "capture"
    const val REVIEW = "review"
    const val DETAILS = "details/{id}"
    const val SETTINGS = "settings"
    fun details(id: Long) = "details/$id"
}

@Composable
fun AppNav(event: LaunchEvent?, onEventConsumed: () -> Unit) {
    val nav: NavHostController = rememberNavController()
    // Activity-scoped, so the capture text and the review draft survive moving between screens.
    val capture: CaptureViewModel = viewModel()

    LaunchedEffect(event?.id) {
        when (event) {
            is LaunchEvent.Shared -> {
                capture.receiveShared(event.text)
                nav.navigate(Routes.CAPTURE) { launchSingleTop = true }
            }
            is LaunchEvent.OpenTask -> {
                nav.navigate(Routes.details(event.taskId)) { launchSingleTop = true }
            }
            null -> Unit
        }
        if (event != null) onEventConsumed()
    }

    NavHost(navController = nav, startDestination = Routes.DASHBOARD) {
        composable(Routes.DASHBOARD) {
            DashboardScreen(
                onCapture = { capture.resetCapture(); nav.navigate(Routes.CAPTURE) },
                onOpen = { nav.navigate(Routes.details(it)) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.CAPTURE) {
            CaptureScreen(
                vm = capture,
                onBack = { nav.popBackStack() },
                onReview = { nav.navigate(Routes.REVIEW) },
            )
        }
        composable(Routes.REVIEW) {
            ReviewScreen(
                vm = capture,
                onBack = { nav.popBackStack() },
                onSaved = { id ->
                    nav.popBackStack(Routes.DASHBOARD, inclusive = false)
                    nav.navigate(Routes.details(id))
                },
                onOpenExisting = { id ->
                    nav.popBackStack(Routes.DASHBOARD, inclusive = false)
                    nav.navigate(Routes.details(id))
                },
            )
        }
        composable(Routes.DETAILS, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            DetailsScreen(
                taskId = entry.arguments?.getLong("id") ?: -1,
                capture = capture,
                onBack = {
                    if (!nav.popBackStack()) nav.navigate(Routes.DASHBOARD)
                },
                onEdit = { nav.navigate(Routes.REVIEW) },
            )
        }
        composable(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }) }
    }
}
