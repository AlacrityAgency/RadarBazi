package com.matchmonitor.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matchmonitor.app.ui.components.KeyValueRow
import com.matchmonitor.app.ui.components.LiveRamWarningBanner
import com.matchmonitor.app.ui.components.MatchScoreboardRow
import com.matchmonitor.app.ui.components.PersianConsentDialog
import com.matchmonitor.app.ui.components.StatusBadge
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.app.util.SystemStatusHelper
import com.matchmonitor.app.viewmodel.HomeUiState
import com.matchmonitor.app.viewmodel.HomeViewModel
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.RetentionMode

@Composable
fun HomeRoute(
    onStartMonitoring: () -> Unit,
    onStopCapture: () -> Unit,
    onRequestAccessibilitySettings: () -> Unit,
    onRequestMediaProjection: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    onNavigateToMatchDetail: (String) -> Unit,
    onNavigateToScoringEvents: () -> Unit,
    onNavigateToOddsHistory: () -> Unit,
    onNavigateToRetentionSettings: () -> Unit,
    onNavigateToMonitoringSettings: () -> Unit,
    onNavigateToDiagnostics: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel()
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HomeScreen(
        uiState = uiState,
        onStartMonitoring = onStartMonitoring,
        onStopCapture = onStopCapture,
        onEndSessionAndClearLiveMemory = viewModel::endSessionAndClearLiveMemory,
        onRequestAccessibilitySettings = onRequestAccessibilitySettings,
        onRequestMediaProjection = onRequestMediaProjection,
        onRequestNotificationsPermission = onRequestNotificationsPermission,
        onRefreshStatus = viewModel::refreshSystemStatus,
        onNavigateToMatchDetail = onNavigateToMatchDetail,
        onNavigateToScoringEvents = onNavigateToScoringEvents,
        onNavigateToOddsHistory = onNavigateToOddsHistory,
        onNavigateToRetentionSettings = onNavigateToRetentionSettings,
        onNavigateToMonitoringSettings = onNavigateToMonitoringSettings,
        onNavigateToDiagnostics = onNavigateToDiagnostics
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onStartMonitoring: () -> Unit,
    onStopCapture: () -> Unit,
    onEndSessionAndClearLiveMemory: () -> Unit,
    onRequestAccessibilitySettings: () -> Unit,
    onRequestMediaProjection: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    onRefreshStatus: () -> Unit,
    onNavigateToMatchDetail: (String) -> Unit,
    onNavigateToScoringEvents: () -> Unit,
    onNavigateToOddsHistory: () -> Unit,
    onNavigateToRetentionSettings: () -> Unit,
    onNavigateToMonitoringSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToDiagnostics: () -> Unit = {}
) {
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    var showOcrDisclosure by remember { mutableStateOf(false) }
    var showEndLiveConfirm by remember { mutableStateOf(false) }
    var showPackagesList by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "پایشگر هوشمند مسابقات",
            style = MaterialTheme.typography.titleLarge
        )

        // Status Badges Row
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val isCapturing = uiState.status.isCapturing || uiState.status.isServiceRunning
            StatusBadge(
                text = if (isCapturing) "پایش فعال" else "پایش متوقف",
                backgroundColor = if (isCapturing) MatchMonitorColors.SuccessGreenBg else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (isCapturing) MatchMonitorColors.SuccessGreenText else MaterialTheme.colorScheme.onSurfaceVariant
            )

            val isLive = uiState.retentionConfig.mode == RetentionMode.LIVE
            StatusBadge(
                text = if (isLive) "حالت زنده (فقط RAM)" else "حالت آرشیو (SQLite - ${uiState.retentionConfig.archiveRetentionDays} روز)",
                backgroundColor = if (isLive) MatchMonitorColors.WarningAmberBg else MaterialTheme.colorScheme.primaryContainer,
                contentColor = if (isLive) MatchMonitorColors.WarningAmberText else MaterialTheme.colorScheme.onPrimaryContainer
            )

            val a11yReady = uiState.isSystemAccessibilityEnabled || uiState.status.isAccessibilityConnected
            StatusBadge(
                text = if (a11yReady) "دسترسی‌پذیری متصل" else "دسترسی‌پذیری غیرفعال",
                backgroundColor = if (a11yReady) MatchMonitorColors.SuccessGreenBg else MatchMonitorColors.WarningRedBg,
                contentColor = if (a11yReady) MatchMonitorColors.SuccessGreenText else MatchMonitorColors.WarningRedText
            )

            StatusBadge(
                text = if (uiState.status.isOcrConsentGranted) "OCR فعال" else "OCR آماده رضایت",
                backgroundColor = if (uiState.status.isOcrConsentGranted) MatchMonitorColors.SuccessGreenBg else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (uiState.status.isOcrConsentGranted) MatchMonitorColors.SuccessGreenText else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (uiState.retentionConfig.mode == RetentionMode.LIVE) {
            LiveRamWarningBanner()
        }

        uiState.feedbackMessage?.let { msg ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Monitoring Control Card (clean, uncluttered, large 48dp touch targets)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "کنترل نشست پایش", style = MaterialTheme.typography.titleMedium)
                    val sessionLabel = when (uiState.activeSession?.status?.name) {
                        "ACTIVE" -> "فعال"
                        "PAUSED" -> "متوقف موقت"
                        else -> "آماده شروع"
                    }
                    StatusBadge(
                        text = sessionLabel,
                        backgroundColor = if (uiState.activeSession?.status?.name == "ACTIVE") {
                            MatchMonitorColors.SuccessGreenBg
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = if (uiState.activeSession?.status?.name == "ACTIVE") {
                            MatchMonitorColors.SuccessGreenText
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                // Primary 2-button action row (large, clear 48dp buttons)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onStartMonitoring,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("شروع پایش")
                    }
                    OutlinedButton(
                        onClick = onStopCapture,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("توقف موقت پایش")
                    }
                }

                OutlinedButton(
                    onClick = { showEndLiveConfirm = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MatchMonitorColors.WarningRedBorder)
                ) {
                    Text("پایان نشست و پاک‌سازی RAM")
                }

                // Compact target apps summary (tap to inspect full package list)
                val pkgCount = uiState.monitoringConfig.targetPackages.size
                val activeBrowsers = MonitoringConfig.SUPPORTED_BROWSER_PRESETS
                    .filter { it.packageName in uiState.monitoringConfig.targetPackages }
                    .map { it.displayLabelFa }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showPackagesList = !showPackagesList }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "برنامه‌های هدف: $pkgCount مورد (1xBet${if (activeBrowsers.isNotEmpty()) " + مرورگر" else ""})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (showPackagesList) "بستن ▲" else "جزئیات ▼",
                        style = MaterialTheme.typography.labelMedium,
                        color = MatchMonitorColors.Primary
                    )
                }
                if (showPackagesList) {
                    KeyValueRow(
                        label = "پکیج‌ها:",
                        value = uiState.monitoringConfig.targetPackages.joinToString("، ").ifBlank { "تعریف‌نشده" }
                    )
                    KeyValueRow(
                        label = "مرورگر:",
                        value = if (activeBrowsers.isEmpty()) {
                            "غیرفعال"
                        } else {
                            activeBrowsers.joinToString("، ") + " (فیلتر دامنه: ${uiState.monitoringConfig.allowedBrowserDomains.size})"
                        }
                    )
                }
            }
        }

        // Session Counters Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "آمار داده‌های ثبت‌شده", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    CounterBox(label = "مسابقات", value = uiState.matchCount.toString(), modifier = Modifier.weight(1f))
                    Spacer(modifier = Modifier.width(8.dp))
                    CounterBox(label = "امتیازها", value = uiState.scoringEventCount.toString(), modifier = Modifier.weight(1f))
                    Spacer(modifier = Modifier.width(8.dp))
                    CounterBox(label = "ضرایب", value = uiState.oddsChangeCount.toString(), modifier = Modifier.weight(1f))
                    Spacer(modifier = Modifier.width(8.dp))
                    CounterBox(label = "مشاهدات", value = uiState.observationCount.toString(), modifier = Modifier.weight(1f))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onNavigateToScoringEvents, modifier = Modifier.weight(1f)) {
                        Text("مشاهده امتیازها")
                    }
                    OutlinedButton(onClick = onNavigateToOddsHistory, modifier = Modifier.weight(1f)) {
                        Text("تاریخچه ضرایب")
                    }
                }
            }
        }

        // Current / Latest Match Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "مسابقه جاری / آخرین مسابقه", style = MaterialTheme.typography.titleMedium)
                val match = uiState.latestMatch
                if (match == null) {
                    Text(
                        text = "هنوز مسابقه‌ای ثبت نشده است. پایش را شروع کنید یا از شبیه‌ساز استفاده نمایید.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    MatchScoreboardRow(
                        homeTeamName = match.homeTeamName,
                        awayTeamName = match.awayTeamName,
                        homeScore = match.homeScore,
                        awayScore = match.awayScore,
                        compact = true
                    )
                    KeyValueRow("وضعیت:", match.status.toPersianLabel())
                    KeyValueRow("کوارتر فعلی:", match.currentQuarter.toPersianLabel())
                    KeyValueRow("آخرین مشاهده:", SystemStatusHelper.formatLocalTimeMs(match.lastObservedWallMs), tabular = true)
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = { onNavigateToMatchDetail(match.matchId) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("جزئیات کامل و کوارترهای ۱ تا ۴")
                    }
                }
            }
        }

        // Permissions & System Quick Actions
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "دسترسی‌ها و تنظیمات سریع", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = onRefreshStatus) {
                        Text("بروزرسانی وضعیت")
                    }
                }

                if (!uiState.isNotificationsGranted) {
                    OutlinedButton(
                        onClick = onRequestNotificationsPermission,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("اعطای مجوز اعلان سرویس پس‌زمینه (API 33+)")
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = { showAccessibilityDisclosure = true }) {
                        Text("تنظیم Accessibility فقط‌خواندنی")
                    }
                    OutlinedButton(onClick = { showOcrDisclosure = true }) {
                        Text("فعال‌سازی OCR (MediaProjection)")
                    }
                    OutlinedButton(onClick = onNavigateToRetentionSettings) {
                        Text("تنظیمات حافظه (Live / Archive)")
                    }
                    OutlinedButton(onClick = onNavigateToMonitoringSettings) {
                        Text("تنظیمات پایش و شبیه‌ساز")
                    }
                    OutlinedButton(onClick = onNavigateToDiagnostics) {
                        Text("عیب‌یابی خواندن صفحه")
                    }
                }

                uiState.status.lastExtractionError?.let { err ->
                    Text(
                        text = "آخرین خطای استخراج: $err",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MatchMonitorColors.WarningRedText
                    )
                }
            }
        }
    }

    if (showAccessibilityDisclosure) {
        PersianConsentDialog(
            title = "افشای دسترسی‌پذیری فقط‌خواندنی",
            body = "سرویس Accessibility این برنامه کاملاً فقط‌خواندنی است، تنها به بسته‌های مجاز هدف محدود می‌شود و هیچ‌گونه کلیک، لمس، تایپ یا ثبت کلید (Keylogging) انجام نمی‌دهد. برای فعال‌سازی وارد تنظیمات دسترسی‌پذیری شوید؟",
            confirmText = "ورود به تنظیمات Accessibility",
            onConfirm = {
                showAccessibilityDisclosure = false
                onRequestAccessibilitySettings()
            },
            onDismiss = { showAccessibilityDisclosure = false }
        )
    }

    if (showOcrDisclosure) {
        PersianConsentDialog(
            title = "رضایت OCR محلی با MediaProjection",
            body = "تصویربرداری موقت صفحه فقط در صورتی استفاده می‌شود که Accessibility نتواند متن صفحه برنامه هدف را بخواند. فریم‌ها صرفاً در حافظه RAM توسط ML Kit پردازش و بلافاصله آزاد می‌شوند و هیچ تصویری روی دیسک ذخیره نمی‌شود.",
            confirmText = "ادامه و اعطای مجوز",
            onConfirm = {
                showOcrDisclosure = false
                onRequestMediaProjection()
            },
            onDismiss = { showOcrDisclosure = false }
        )
    }

    if (showEndLiveConfirm) {
        PersianConsentDialog(
            title = "پایان نشست و پاک‌سازی حافظه موقت",
            body = "با تایید این گزینه، نشست جاری متوقف شده و در حالت زنده تمام داده‌های نگهداری‌شده در RAM فوراً پاک‌سازی می‌شوند.",
            confirmText = "پایان و پاک‌سازی",
            isDestructive = true,
            onConfirm = {
                showEndLiveConfirm = false
                onEndSessionAndClearLiveMemory()
            },
            onDismiss = { showEndLiveConfirm = false }
        )
    }
}

@Composable
private fun CounterBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.merge(TabularNumberStyle).copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}
