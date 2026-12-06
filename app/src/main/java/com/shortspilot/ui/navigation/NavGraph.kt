package com.shortspilot.ui.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shortspilot.ShortsPilotApp
import com.shortspilot.ui.connect.InstagramConnectScreen
import com.shortspilot.ui.connect.InstagramConnectViewModel
import com.shortspilot.ui.connect.YouTubeConnectScreen
import com.shortspilot.ui.connect.YouTubeConnectViewModel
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
    const val CONNECT = "connect"
    const val INSTAGRAM_CONNECT = "instagram_connect"

    fun metadata(videoId: Long) = "metadata/$videoId"
}

private data class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val testTag: String
)

private val topLevelDestinations = listOf(
    TopLevelDestination(Routes.DASHBOARD, "Studio", Icons.Rounded.VideoLibrary, "nav_studio"),
    TopLevelDestination(Routes.SCHEDULE, "Schedule", Icons.Rounded.Schedule, "nav_schedule"),
    TopLevelDestination(Routes.HISTORY, "History", Icons.Rounded.History, "nav_history"),
    TopLevelDestination(Routes.SETTINGS, "Settings", Icons.Rounded.Tune, "nav_settings")
)

@Composable
fun ShortsPilotNavGraph(startDestination: String = Routes.DASHBOARD) {
    val navController = rememberNavController()
    val app = LocalContext.current.applicationContext as ShortsPilotApp
    val repository = app.repository

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showTopLevelChrome = topLevelDestinations.any { it.route == currentRoute }

    val navigateTopLevel: (String) -> Unit = { targetRoute ->
        navController.navigate(targetRoute) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        val navHostContent: @Composable (Modifier) -> Unit = { hostModifier ->
            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = hostModifier
            ) {
                composable(Routes.DASHBOARD) {
                    val viewModel: DashboardViewModel = viewModel(
                        factory = DashboardViewModel.Factory(repository)
                    )
                    DashboardScreen(
                        viewModel = viewModel,
                        repository = repository,
                        onOpenMetadata = { id -> navController.navigate(Routes.metadata(id)) },
                        onOpenConnect = { navController.navigate(Routes.CONNECT) },
                        onOpenInstagramConnect = { navController.navigate(Routes.INSTAGRAM_CONNECT) },
                        onOpenSettings = { navigateTopLevel(Routes.SETTINGS) }
                    )
                }

                composable(Routes.CONNECT) {
                    val viewModel: YouTubeConnectViewModel = viewModel(
                        factory = YouTubeConnectViewModel.Factory(app, repository)
                    )
                    YouTubeConnectScreen(
                        viewModel = viewModel,
                        onBack = {
                            if (!navController.popBackStack()) {
                                navigateTopLevel(Routes.DASHBOARD)
                            }
                        }
                    )
                }

                composable(Routes.INSTAGRAM_CONNECT) {
                    val viewModel: InstagramConnectViewModel = viewModel(
                        factory = InstagramConnectViewModel.Factory(app, repository)
                    )
                    InstagramConnectScreen(
                        viewModel = viewModel,
                        onBack = {
                            if (!navController.popBackStack()) {
                                navigateTopLevel(Routes.DASHBOARD)
                            }
                        }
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
                    MetadataScreen(
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.SCHEDULE) {
                    val viewModel: ScheduleViewModel = viewModel(
                        factory = ScheduleViewModel.Factory(repository)
                    )
                    ScheduleScreen(viewModel = viewModel)
                }

                composable(Routes.HISTORY) {
                    val viewModel: HistoryViewModel = viewModel(
                        factory = HistoryViewModel.Factory(repository)
                    )
                    HistoryScreen(viewModel = viewModel)
                }

                composable(Routes.SETTINGS) {
                    val viewModel: SettingsViewModel = viewModel(
                        factory = SettingsViewModel.Factory(app, repository)
                    )
                    SettingsScreen(
                        viewModel = viewModel,
                        onOpenConnect = { navController.navigate(Routes.CONNECT) },
                        onOpenInstagramConnect = { navController.navigate(Routes.INSTAGRAM_CONNECT) }
                    )
                }
            }
        }

        if (useNavigationRail && showTopLevelChrome) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
                ) {
                    Spacer(Modifier.height(12.dp))
                    topLevelDestinations.forEach { dest ->
                        val selected = currentRoute == dest.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopLevel(dest.route) },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.testTag(dest.testTag)
                        )
                    }
                }
                navHostContent(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (showTopLevelChrome) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp
                        ) {
                            topLevelDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(dest.route) },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = { Text(dest.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                navHostContent(
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                )
            }
        }
    }
}
