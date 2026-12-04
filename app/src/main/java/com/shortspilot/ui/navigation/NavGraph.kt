package com.shortspilot.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shortspilot.ShortsPilotApp
import com.shortspilot.ui.dashboard.DashboardScreen
import com.shortspilot.ui.dashboard.DashboardViewModel
import com.shortspilot.ui.history.HistoryScreen
import com.shortspilot.ui.history.HistoryViewModel
import com.shortspilot.ui.metadata.MetadataScreen
import com.shortspilot.ui.metadata.MetadataViewModel
import com.shortspilot.ui.schedule.ScheduleScreen
import com.shortspilot.ui.schedule.ScheduleViewModel
import com.shortspilot.ui.settings.SettingsScreen
import com.shortspilot.ui.settings.SettingsViewModel

object Routes {
    const val DASHBOARD = "dashboard"
    const val METADATA = "metadata/{videoId}"
    const val SCHEDULE = "schedule"
    const val HISTORY = "history"
    const val SETTINGS = "settings"

    fun metadata(videoId: Long) = "metadata/$videoId"
}

@Composable
fun ShortsPilotNavGraph(startDestination: String = Routes.DASHBOARD) {
    val navController = rememberNavController()
    val app = LocalContext.current.applicationContext as ShortsPilotApp
    val repository = app.repository

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(Routes.DASHBOARD) {
            val viewModel: DashboardViewModel = viewModel(
                factory = DashboardViewModel.Factory(repository)
            )
            DashboardScreen(
                viewModel = viewModel,
                repository = repository,
                onOpenMetadata = { id -> navController.navigate(Routes.metadata(id)) },
                onOpenSchedule = { navController.navigate(Routes.SCHEDULE) },
                onOpenHistory = { navController.navigate(Routes.HISTORY) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) }
            )
        }

        composable(
            route = Routes.METADATA,
            arguments = listOf(navArgument("videoId") { type = NavType.LongType })
        ) { backStackEntry ->
            val videoId = backStackEntry.arguments?.getLong("videoId") ?: return@composable
            val viewModel: MetadataViewModel = viewModel(
                factory = MetadataViewModel.Factory(app, repository, videoId)
            )
            MetadataScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }

        composable(Routes.SCHEDULE) {
            val viewModel: ScheduleViewModel = viewModel(factory = ScheduleViewModel.Factory(repository))
            ScheduleScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }

        composable(Routes.HISTORY) {
            val viewModel: HistoryViewModel = viewModel(factory = HistoryViewModel.Factory(repository))
            HistoryScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }

        composable(Routes.SETTINGS) {
            val viewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(app, repository)
            )
            SettingsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
    }
}
