package com.matchmonitor.app.ui.navigation

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.matchmonitor.app.ui.components.RadarBaziIcons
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
import com.matchmonitor.app.ui.theme.AppThemeMode
import com.matchmonitor.app.ui.theme.MatchMonitorColors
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MatchMonitorAppScaffold(
    onStartMonitoring: () -> Unit,
    onStopCapture: () -> Unit,
    onRequestAccessibilitySettings: () -> Unit,
    onRequestMediaProjection: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    themeMode: AppThemeMode = AppThemeMode.DARK,
    isDarkTheme: Boolean = true,
    onSelectThemeMode: (AppThemeMode) -> Unit = {},
    onToggleLightDark: () -> Unit = {}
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
    val isImeVisible = WindowInsets.isImeVisible

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (!isImeVisible) {
                RadarBaziTopBar(
                    isDarkTheme = isDarkTheme,
                    onToggleLightDark = onToggleLightDark
                )
            }
        },
        bottomBar = {
            if (!isImeVisible) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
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
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MatchMonitorColors.Primary,
                                    selectedTextColor = MatchMonitorColors.Primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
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
                    themeMode = themeMode,
                    onSelectThemeMode = onSelectThemeMode,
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

@Composable
private fun RadarBaziTopBar(
    isDarkTheme: Boolean,
    onToggleLightDark: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 0.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(Color(0xFF0B5394), Color(0xFF0EA5E9))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = RadarBaziIcons.RadarPulse,
                            contentDescription = "رادار بازی",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "رادار بازی",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "پایش زنده و تحلیل هوشمند مسابقات",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    IconButton(
                        onClick = onToggleLightDark,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = if (isDarkTheme) RadarBaziIcons.Sun else RadarBaziIcons.Moon,
                            contentDescription = if (isDarkTheme) "تغییر به حالت روشن" else "تغییر به حالت تاریک",
                            tint = MatchMonitorColors.Primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}
