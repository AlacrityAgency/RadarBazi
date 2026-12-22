package com.matchmonitor.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matchmonitor.app.ui.components.EmptyStateCard
import com.matchmonitor.app.ui.components.KeyValueRow
import com.matchmonitor.app.ui.components.MatchScoreboardRow
import com.matchmonitor.app.ui.components.OptionOddsHistoryDialog
import com.matchmonitor.app.ui.components.PairedMarketTableCard
import com.matchmonitor.app.ui.components.PersianConsentDialog
import com.matchmonitor.app.ui.components.StatusBadge
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.app.util.MatchDataExporter
import com.matchmonitor.app.util.SystemStatusHelper
import com.matchmonitor.app.viewmodel.MatchDetailUiState
import com.matchmonitor.app.viewmodel.MatchDetailViewModel
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.OptionOddsSummary
import com.matchmonitor.core.model.PairedMarketTable
import com.matchmonitor.core.model.PairedMarketTableBuilder
import com.matchmonitor.core.model.QuarterSegment
import kotlinx.coroutines.launch

@Composable
fun MatchDetailRoute(
    onOpenScoringEvents: (matchId: String, quarter: QuarterSegment?) -> Unit,
    onOpenOddsHistory: (matchId: String, quarter: QuarterSegment?) -> Unit,
    onAskChatbotForMatch: (matchId: String) -> Unit,
    onBack: () -> Unit,
    viewModel: MatchDetailViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingSaveJson by remember { mutableStateOf<String?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingSaveJson
        pendingSaveJson = null
        if (uri != null && json != null) {
            scope.launch {
                val res = MatchDataExporter.writeJsonToUri(context, uri, json)
                viewModel.setFeedback(
                    if (res.isSuccess) "فایل مسابقه با موفقیت ذخیره شد."
                    else "خطا در ذخیره فایل: ${res.exceptionOrNull()?.message ?: "نامشخص"}"
                )
            }
        }
    }

    MatchDetailScreen(
        uiState = uiState,
        onSelectSegment = viewModel::selectSegment,
        onOpenScoringEvents = onOpenScoringEvents,
        onOpenOddsHistory = onOpenOddsHistory,
        onAskChatbotForMatch = onAskChatbotForMatch,
        onBack = onBack,
        onDeleteMatch = {
            viewModel.deleteCurrentMatch(onDeleted = onBack)
        },
        onShareMatch = {
            scope.launch {
                runCatching { viewModel.buildMatchExport() }.onSuccess { (fileName, json) ->
                    val res = MatchDataExporter.shareJsonFile(context, fileName, json)
                    if (res.isFailure) {
                        viewModel.setFeedback("خطا در اشتراک‌گذاری: ${res.exceptionOrNull()?.message ?: "نامشخص"}")
                    }
                }.onFailure { err ->
                    viewModel.setFeedback("خطا در آماده‌سازی خروجی: ${err.message ?: "نامشخص"}")
                }
            }
        },
        onSaveMatchToDevice = {
            scope.launch {
                runCatching { viewModel.buildMatchExport() }.onSuccess { (fileName, json) ->
                    pendingSaveJson = json
                    saveLauncher.launch(fileName)
                }.onFailure { err ->
                    viewModel.setFeedback("خطا در آماده‌سازی خروجی: ${err.message ?: "نامشخص"}")
                }
            }
        }
    )
}

@Composable
fun MatchDetailScreen(
    uiState: MatchDetailUiState,
    onSelectSegment: (QuarterSegment) -> Unit,
    onOpenScoringEvents: (matchId: String, quarter: QuarterSegment?) -> Unit,
    onOpenOddsHistory: (matchId: String, quarter: QuarterSegment?) -> Unit,
    onAskChatbotForMatch: (matchId: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onDeleteMatch: (() -> Unit)? = null,
    onShareMatch: (() -> Unit)? = null,
    onSaveMatchToDevice: (() -> Unit)? = null
) {
    val segments = listOf(
        QuarterSegment.OVERALL,
        QuarterSegment.Q1,
        QuarterSegment.Q2,
        QuarterSegment.Q3,
        QuarterSegment.Q4
    )

    var showTechDetails by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }
    var selectedOptionHistory by remember { mutableStateOf<Pair<PairedMarketTable, OptionOddsSummary>?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "جزئیات مسابقه", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.heightIn(min = 44.dp)
            ) {
                Text("بازگشت")
            }
        }

        val match = uiState.match
        if (match == null) {
            EmptyStateCard(
                title = "مسابقه یافت نشد",
                subtitle = "ممکن است این مسابقه از حافظه پاک شده باشد."
            )
            return
        }

        uiState.feedbackMessage?.let { msg ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        val pairedTables = remember(
            uiState.filteredOddsHistory,
            match.homeTeamName,
            match.awayTeamName,
            uiState.selectedSegment
        ) {
            PairedMarketTableBuilder.buildTables(
                records = uiState.filteredOddsHistory,
                homeTeamName = match.homeTeamName,
                awayTeamName = match.awayTeamName,
                groupByQuarter = uiState.selectedSegment == QuarterSegment.OVERALL
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                // Hero Scoreboard Card with Q1..Q4 Quarter Strip
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = match.title.ifBlank { "مسابقه بسکتبال" },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            StatusBadge(
                                text = match.status.toPersianLabel(),
                                backgroundColor = when (match.status) {
                                    MatchStatus.IN_PROGRESS -> MatchMonitorColors.SuccessGreenBg
                                    MatchStatus.FINISHED -> MaterialTheme.colorScheme.primaryContainer
                                    MatchStatus.UNKNOWN -> MaterialTheme.colorScheme.surfaceVariant
                                },
                                contentColor = when (match.status) {
                                    MatchStatus.IN_PROGRESS -> MatchMonitorColors.SuccessGreenText
                                    MatchStatus.FINISHED -> MaterialTheme.colorScheme.onPrimaryContainer
                                    MatchStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        MatchScoreboardRow(
                            homeTeamName = match.homeTeamName,
                            awayTeamName = match.awayTeamName,
                            homeScore = match.homeScore,
                            awayScore = match.awayScore
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "کوارتر جاری: ${match.currentQuarter.toPersianLabel()}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "ساعت بازی: ${match.sourceReportedClock ?: "نامشخص"}",
                                style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle).copy(fontWeight = FontWeight.Medium),
                                color = MatchMonitorColors.Primary
                            )
                        }

                        // Quarter-by-Quarter Final/Live Scoreboard Strip (Q1..Q4)
                        QuarterScoreboardStrip(
                            quarterSummaries = uiState.quarterSummaries,
                            currentQuarter = match.currentQuarter,
                            matchStatus = match.status,
                            selectedSegment = uiState.selectedSegment,
                            onQuarterClick = onSelectSegment
                        )

                        // Collapsible Technical Metadata (keeps UI calm & uncluttered)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showTechDetails = !showTechDetails }
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (showTechDetails) "بستن مشخصات فنی و زمان‌بندی ▲" else "مشخصات فنی، شناسه و زمان‌بندی ▼",
                                style = MaterialTheme.typography.labelMedium,
                                color = MatchMonitorColors.Primary
                            )
                            Text(
                                text = SystemStatusHelper.formatLocalTimeMs(match.lastObservedWallMs),
                                style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (showTechDetails) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                KeyValueRow("شناسه:", match.matchId, tabular = true)
                                KeyValueRow("تاریخ گزارش‌شده منبع:", match.sourceReportedDate ?: "نامشخص", tabular = true)
                                KeyValueRow("زمان شروع (ms):", match.startedWallIso, tabular = true)
                                KeyValueRow("ساعت مونو‌تونیک شروع (ns):", match.startedMonoNs.toString(), tabular = true)
                                KeyValueRow("آخرین مشاهده (ms):", match.lastObservedWallIso, tabular = true)
                                KeyValueRow("زمان پایان:", match.endedWallIso ?: "نامشخص", tabular = true)
                            }
                        }
                    }
                }
            }

            // Primary Actions: Chatbot + Export/Share + Delete Match
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onAskChatbotForMatch(match.matchId) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text("تحلیل این مسابقه در چت‌بات")
                    }

                    if (onShareMatch != null || onSaveMatchToDevice != null || onDeleteMatch != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (onShareMatch != null || onSaveMatchToDevice != null) {
                                Box(modifier = Modifier.weight(1f)) {
                                    OutlinedButton(
                                        onClick = { showExportMenu = true },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 46.dp)
                                    ) {
                                        Text("اشتراک / ذخیره")
                                    }
                                    DropdownMenu(
                                        expanded = showExportMenu,
                                        onDismissRequest = { showExportMenu = false }
                                    ) {
                                        if (onShareMatch != null) {
                                            DropdownMenuItem(
                                                text = { Text("اشتراک‌گذاری فایل (تلگرام، واتساپ...)") },
                                                onClick = {
                                                    showExportMenu = false
                                                    onShareMatch()
                                                }
                                            )
                                        }
                                        if (onSaveMatchToDevice != null) {
                                            DropdownMenuItem(
                                                text = { Text("ذخیره در حافظه گوشی (JSON)") },
                                                onClick = {
                                                    showExportMenu = false
                                                    onSaveMatchToDevice()
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            if (onDeleteMatch != null) {
                                OutlinedButton(
                                    onClick = { showDeleteConfirm = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 46.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MatchMonitorColors.WarningRedBorder
                                    )
                                ) {
                                    Text("حذف این مسابقه")
                                }
                            }
                        }
                    }
                }
            }

            item {
                // Quarter Segment Tabs — all 5 tabs visible at once (کلی، Q1..Q4)
                val selectedIndex = segments.indexOf(uiState.selectedSegment).coerceAtLeast(0)
                PrimaryTabRow(selectedTabIndex = selectedIndex) {
                    segments.forEach { seg ->
                        val shortLabel = when (seg) {
                            QuarterSegment.OVERALL -> "کلی"
                            QuarterSegment.Q1 -> "Q1"
                            QuarterSegment.Q2 -> "Q2"
                            QuarterSegment.Q3 -> "Q3"
                            QuarterSegment.Q4 -> "Q4"
                            QuarterSegment.UNKNOWN -> "نامشخص"
                        }
                        Tab(
                            selected = uiState.selectedSegment == seg,
                            onClick = { onSelectSegment(seg) },
                            text = { Text(shortLabel, maxLines = 1) }
                        )
                    }
                }
            }

            val activeQuarterSummary = uiState.quarterSummaries.find { it.quarter == uiState.selectedSegment }
            if (uiState.selectedSegment.isConcreteQuarter()) {
                val isClosedQuarter = activeQuarterSummary?.endedWallMs != null
                val isCurrentlyPlayingQuarter =
                    !isClosedQuarter &&
                        match.status == MatchStatus.IN_PROGRESS &&
                        match.currentQuarter == uiState.selectedSegment
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "نتیجه و خلاصه ${uiState.selectedSegment.toPersianLabel()}",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                StatusBadge(
                                    text = when {
                                        isClosedQuarter -> "بسته‌شده (نهایی)"
                                        isCurrentlyPlayingQuarter -> "در حال انجام (متغیر)"
                                        else -> "نتیجه ثبت‌شده"
                                    },
                                    backgroundColor = when {
                                        isClosedQuarter -> MatchMonitorColors.SuccessGreenBg
                                        isCurrentlyPlayingQuarter -> MatchMonitorColors.WarningAmberBg
                                        else -> MaterialTheme.colorScheme.primaryContainer
                                    },
                                    contentColor = when {
                                        isClosedQuarter -> MatchMonitorColors.SuccessGreenText
                                        isCurrentlyPlayingQuarter -> MatchMonitorColors.WarningAmberText
                                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                                    }
                                )
                            }
                            KeyValueRow(
                                "نتیجه کوارتر:",
                                if (activeQuarterSummary?.homeQuarterScore != null || activeQuarterSummary?.awayQuarterScore != null) {
                                    "میزبان ${activeQuarterSummary.homeQuarterScore ?: "؟"}  |  میهمان ${activeQuarterSummary.awayQuarterScore ?: "؟"}"
                                } else {
                                    "نامشخص (فقط امتیاز کل روی صفحه دیده شده)"
                                },
                                tabular = true
                            )
                            KeyValueRow(
                                "امتیازگیری‌های ثبت‌شده این کوارتر:",
                                "${uiState.filteredScoringEvents.size} رویداد | ضرایب: ${uiState.filteredOddsHistory.size} رکورد",
                                tabular = true
                            )
                            KeyValueRow(
                                "بازه مشاهده:",
                                "${activeQuarterSummary?.startedWallIso?.let { it.substringAfter('T').take(8) } ?: "نامشخص"} تا ${(activeQuarterSummary?.endedWallIso ?: activeQuarterSummary?.lastObservedWallIso)?.let { it.substringAfter('T').take(8) } ?: "نامشخص"}",
                                tabular = true
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val quarterArg = uiState.selectedSegment.takeIf { it != QuarterSegment.OVERALL }
                    OutlinedButton(
                        onClick = { onOpenScoringEvents(match.matchId, quarterArg) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 46.dp)
                    ) {
                        Text("امتیازها (${uiState.filteredScoringEvents.size})")
                    }
                    OutlinedButton(
                        onClick = { onOpenOddsHistory(match.matchId, quarterArg) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 46.dp)
                    ) {
                        Text("ضرایب (${uiState.filteredOddsHistory.size})")
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "جداول ضرایب و متغیرها (${uiState.selectedSegment.toPersianLabel()})",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            if (pairedTables.isEmpty()) {
                item {
                    Text(
                        text = "جدول ضریبی در این بخش ثبت نشده است.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(
                    pairedTables,
                    key = { "table_${it.quarter.name}_${it.marketName}" }
                ) { table ->
                    PairedMarketTableCard(
                        table = table,
                        onOptionClick = { clickedTable, clickedOption ->
                            selectedOptionHistory = clickedTable to clickedOption
                        }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "رویدادهای امتیاز (${uiState.selectedSegment.toPersianLabel()})",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            if (uiState.filteredScoringEvents.isEmpty()) {
                item {
                    Text(
                        text = "رویداد امتیازی در این بخش ثبت نشده است.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(uiState.filteredScoringEvents, key = { it.eventId }) { ev ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${ev.scoringTeamName} (${ev.teamSide.toPersianLabel()}) | +${ev.pointsScored ?: "نامشخص"} | ${ev.quarter.toPersianLabel()}",
                                style = MaterialTheme.typography.bodyLarge.merge(TabularNumberStyle).copy(fontWeight = FontWeight.Medium)
                            )
                            Text(
                                text = "ساعت بازی: ${SystemStatusHelper.formatClockMinuteSecond(ev.matchMinute, ev.matchSecond)} | نتیجه: ${SystemStatusHelper.formatScorePair(ev.homeScoreAfter, ev.awayScoreAfter)} | مشاهده: ${SystemStatusHelper.formatLocalTimeMs(ev.observedWallMs)}",
                                style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "تاریخچه زمانی تغییرات ضرایب (${uiState.selectedSegment.toPersianLabel()})",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            if (uiState.filteredOddsHistory.isEmpty()) {
                item {
                    Text(
                        text = "تغییر ضریبی در این بخش ثبت نشده است.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(uiState.filteredOddsHistory, key = { it.oddsId }) { odds ->
                    val isRemoved = odds.newOddsRaw == "REMOVED" || odds.oddsValueRaw == "REMOVED"
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (isRemoved) {
                                    "${odds.marketName} / ${odds.selectionName}: ${odds.previousOddsRaw ?: "شروع"} ← حذف گزینه"
                                } else {
                                    "${odds.marketName} / ${odds.selectionName}: ${odds.previousOddsRaw ?: "شروع"} ← ${odds.newOddsRaw}"
                                },
                                style = MaterialTheme.typography.bodyLarge.merge(TabularNumberStyle).copy(fontWeight = FontWeight.Medium)
                            )
                            Text(
                                text = "تغییر: ${SystemStatusHelper.formatDelta(odds.previousOddsNumeric, odds.newOddsNumeric)} | کوارتر: ${odds.quarter.toPersianLabel()} | بازی: ${odds.sourceReportedTime ?: "نامشخص"}",
                                style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    // Click-through Option History Dialog
    selectedOptionHistory?.let { (table, option) ->
        val optionRecords = remember(uiState.filteredOddsHistory, table, option) {
            uiState.filteredOddsHistory.filter {
                it.marketName == table.marketName &&
                    it.selectionName.trim() == option.selectionName.trim() &&
                    (uiState.selectedSegment != QuarterSegment.OVERALL || it.quarter == table.quarter)
            }
        }
        OptionOddsHistoryDialog(
            table = table,
            option = option,
            records = optionRecords,
            onDismiss = { selectedOptionHistory = null }
        )
    }

    if (showDeleteConfirm && onDeleteMatch != null) {
        val m = uiState.match
        PersianConsentDialog(
            title = "حذف مسابقه از دیتابیس",
            body = "آیا مطمئن هستید که می‌خواهید مسابقه «${m?.homeTeamName ?: ""} - ${m?.awayTeamName ?: ""}» همراه با تمام امتیازها و تاریخچه ضرایب آن حذف شود؟ این عمل قابل بازگشت نیست.",
            confirmText = "بله، حذف مسابقه",
            onConfirm = {
                showDeleteConfirm = false
                onDeleteMatch()
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

@Composable
private fun QuarterScoreboardStrip(
    quarterSummaries: List<MatchQuarterSummary>,
    currentQuarter: QuarterSegment,
    matchStatus: MatchStatus,
    selectedSegment: QuarterSegment,
    onQuarterClick: (QuarterSegment) -> Unit
) {
    val summaryByQuarter = remember(quarterSummaries) { quarterSummaries.associateBy { it.quarter } }
    val quarters = listOf(QuarterSegment.Q1, QuarterSegment.Q2, QuarterSegment.Q3, QuarterSegment.Q4)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            quarters.forEach { q ->
                val summary = summaryByQuarter[q]
                val isClosed = summary?.endedWallMs != null
                val isLiveCurrent = !isClosed && matchStatus == MatchStatus.IN_PROGRESS && currentQuarter == q
                val isSelected = selectedSegment == q
                val scoreText = if (summary?.homeQuarterScore != null && summary.awayQuarterScore != null) {
                    SystemStatusHelper.formatScorePair(summary.homeQuarterScore, summary.awayQuarterScore)
                } else {
                    "—"
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onQuarterClick(q) },
                    shape = RoundedCornerShape(10.dp),
                    color = when {
                        isSelected -> MaterialTheme.colorScheme.primaryContainer
                        isLiveCurrent -> MatchMonitorColors.WarningAmberBg.copy(alpha = 0.65f)
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    },
                    border = BorderStroke(
                        width = if (isSelected || isLiveCurrent) 1.5.dp else 1.dp,
                        color = when {
                            isSelected -> MatchMonitorColors.Primary
                            isLiveCurrent -> MatchMonitorColors.WarningAmberText.copy(alpha = 0.5f)
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = q.toPersianLabel(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = scoreText,
                            style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle).copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (isSelected) MatchMonitorColors.Primary else MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        if (isLiveCurrent) {
                            Text(
                                text = "جاری",
                                style = MaterialTheme.typography.labelSmall,
                                color = MatchMonitorColors.WarningAmberText
                            )
                        } else if (isClosed) {
                            Text(
                                text = "بسته‌شده",
                                style = MaterialTheme.typography.labelSmall,
                                color = MatchMonitorColors.SuccessGreenText
                            )
                        }
                    }
                }
            }
        }
    }
}
