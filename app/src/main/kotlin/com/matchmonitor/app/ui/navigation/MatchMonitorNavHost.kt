package com.matchmonitor.app.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import com.matchmonitor.app.ui.components.RadarBaziIcons
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.matchmonitor.app.ui.screens.AiProvidersRoute
import com.matchmonitor.app.ui.screens.ChatbotRoute
import com.matchmonitor.app.ui.screens.DiagnosticsRoute
import com.matchmonitor.app.ui.screens.HomeRoute
import com.matchmonitor.app.ui.screens.MatchDetailRoute
import com.matchmonitor.app.ui.screens.MatchesListRoute
import com.matchmonitor.app.ui.screens.MonitoringSettingsRoute
import com.matchmonitor.app.ui.screens.OddsHistoryRoute
import com.matchmonitor.app.ui.screens.RetentionSettingsRoute
import com.matchmonitor.app.ui.screens.ScoringEventsRoute
import com.matchmonitor.app.ui.screens.SettingsHubScreen
import com.matchmonitor.core.model.QuarterSegment

object Routes {
    const val HOME = "home"
    const val MATCHES = "matches"
    const val MATCH_DETAIL = "match_detail/{matchId}"
    const val SCORING_EVENTS = "scoring_events?matchId={matchId}&quarter={quarter}"
    const val ODDS_HISTORY = "odds_history?matchId={matchId}&quarter={quarter}"
    const val CHATBOT = "chatbot?matchId={matchId}"
    const val AI_PROVIDERS = "ai_providers"
    const val SETTINGS_HUB = "settings_hub"
    const val RETENTION_SETTINGS = "retention_settings"
    const val MONITORING_SETTINGS = "monitoring_settings"
    const val DIAGNOSTICS = "diagnostics"

    fun matchDetail(matchId: String): String = "match_detail/${Uri.encode(matchId)}"

    fun scoringEvents(matchId: String? = null, quarter: QuarterSegment? = null): String =
        "scoring_events?matchId=${Uri.encode(matchId.orEmpty())}&quarter=${quarter?.name.orEmpty()}"

    fun oddsHistory(matchId: String? = null, quarter: QuarterSegment? = null): String =
        "odds_history?matchId=${Uri.encode(matchId.orEmpty())}&quarter=${quarter?.name.orEmpty()}"

    fun chatbot(matchId: String? = null): String =
        "chatbot?matchId=${Uri.encode(matchId.orEmpty())}"
}

private data class BottomNavTab(
    val route: String,
    val basePrefix: String,
    val label: String,
    val icon: ImageVector
)

@Composable
fun MatchMonitorAppScaffold(
    onStartMonitoring: () -> Unit,
    onStopCapture: () -> Unit,
    onRequestAccessibilitySettings: () -> Unit,
    onRequestMediaProjection: () -> Unit,
    onRequestNotificationsPermission: () -> Unit
) {
    val navController = rememberNavController()
    val tabs = listOf(
        BottomNavTab(Routes.HOME, Routes.HOME, "خانه", Icons.Default.Home),
        BottomNavTab(Routes.MATCHES, Routes.MATCHES, "مسابقات", RadarBaziIcons.Matches),
        BottomNavTab(Routes.chatbot(null), "chatbot", "چت‌بات", RadarBaziIcons.Chatbot),
        BottomNavTab(Routes.AI_PROVIDERS, Routes.AI_PROVIDERS, "مدل‌ها", RadarBaziIcons.AiModels),
        BottomNavTab(Routes.SETTINGS_HUB, Routes.SETTINGS_HUB, "تنظیمات", Icons.Default.Settings)
    )

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEach { tab ->
                    val selected = currentDestination?.hierarchy?.any { dest ->
                        val route = dest.route.orEmpty()
                        route == tab.route || route.startsWith(tab.basePrefix)
                    } == true

                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(imageVector = tab.icon, contentDescription = tab.label) },
                        label = { Text(text = tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Routes.HOME) {
                HomeRoute(
                    onStartMonitoring = onStartMonitoring,
                    onStopCapture = onStopCapture,
                    onRequestAccessibilitySettings = onRequestAccessibilitySettings,
                    onRequestMediaProjection = onRequestMediaProjection,
                    onRequestNotificationsPermission = onRequestNotificationsPermission,
                    onNavigateToMatchDetail = { id -> navController.navigate(Routes.matchDetail(id)) },
                    onNavigateToScoringEvents = { navController.navigate(Routes.scoringEvents()) },
                    onNavigateToOddsHistory = { navController.navigate(Routes.oddsHistory()) },
                    onNavigateToRetentionSettings = { navController.navigate(Routes.RETENTION_SETTINGS) },
                    onNavigateToMonitoringSettings = { navController.navigate(Routes.MONITORING_SETTINGS) },
                    onNavigateToDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) }
                )
            }

            composable(Routes.MATCHES) {
                MatchesListRoute(
                    onSelectMatch = { id -> navController.navigate(Routes.matchDetail(id)) }
                )
            }

            composable(
                route = Routes.MATCH_DETAIL,
                arguments = listOf(navArgument("matchId") { type = NavType.StringType })
            ) {
                MatchDetailRoute(
                    onOpenScoringEvents = { id, quarter ->
                        navController.navigate(Routes.scoringEvents(id, quarter))
                    },
                    onOpenOddsHistory = { id, quarter ->
                        navController.navigate(Routes.oddsHistory(id, quarter))
                    },
                    onAskChatbotForMatch = { id ->
                        navController.navigate(Routes.chatbot(id))
                    },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.SCORING_EVENTS,
                arguments = listOf(
                    navArgument("matchId") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("quarter") {
                        type = NavType.StringType
                        defaultValue = ""
                    }
                )
            ) {
                ScoringEventsRoute(onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.ODDS_HISTORY,
                arguments = listOf(
                    navArgument("matchId") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("quarter") {
                        type = NavType.StringType
                        defaultValue = ""
                    }
                )
            ) {
                OddsHistoryRoute(onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.CHATBOT,
                arguments = listOf(
                    navArgument("matchId") {
                        type = NavType.StringType
                        defaultValue = ""
                    }
                )
            ) { backStackEntry ->
                val matchId = backStackEntry.arguments?.getString("matchId")?.takeIf { it.isNotBlank() }
                ChatbotRoute(preselectedMatchId = matchId)
            }

            composable(Routes.AI_PROVIDERS) {
                AiProvidersRoute()
            }

            composable(Routes.SETTINGS_HUB) {
                SettingsHubScreen(
                    onOpenRetentionSettings = { navController.navigate(Routes.RETENTION_SETTINGS) },
                    onOpenMonitoringSettings = { navController.navigate(Routes.MONITORING_SETTINGS) },
                    onOpenScoringEvents = { navController.navigate(Routes.scoringEvents()) },
                    onOpenOddsHistory = { navController.navigate(Routes.oddsHistory()) },
                    onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) }
                )
            }

            composable(Routes.DIAGNOSTICS) {
                DiagnosticsRoute(onBack = { navController.popBackStack() })
            }

            composable(Routes.RETENTION_SETTINGS) {
                RetentionSettingsRoute(onBack = { navController.popBackStack() })
            }

            composable(Routes.MONITORING_SETTINGS) {
                MonitoringSettingsRoute(
                    onRequestAccessibilitySettings = onRequestAccessibilitySettings,
                    onRequestMediaProjection = onRequestMediaProjection,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
