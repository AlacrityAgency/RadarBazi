package com.matchmonitor.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matchmonitor.app.ui.components.EmptyStateCard
import com.matchmonitor.app.ui.components.KeyValueRow
import com.matchmonitor.app.ui.components.PairedMarketTableCard
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.app.util.SystemStatusHelper
import com.matchmonitor.app.viewmodel.MatchDetailUiState
import com.matchmonitor.app.viewmodel.MatchDetailViewModel
import com.matchmonitor.core.model.PairedMarketTableBuilder
import com.matchmonitor.core.model.QuarterSegment

@Composable
fun MatchDetailRoute(
    onOpenScoringEvents: (matchId: String, quarter: QuarterSegment?) -> Unit,
    onOpenOddsHistory: (matchId: String, quarter: QuarterSegment?) -> Unit,
    onAskChatbotForMatch: (matchId: String) -> Unit,
    onBack: () -> Unit,
    viewModel: MatchDetailViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    MatchDetailScreen(
        uiState = uiState,
        onSelectSegment = viewModel::selectSegment,
        onOpenScoringEvents = onOpenScoringEvents,
        onOpenOddsHistory = onOpenOddsHistory,
        onAskChatbotForMatch = onAskChatbotForMatch,
        onBack = onBack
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
    modifier: Modifier = Modifier
) {
    val segments = listOf(
        QuarterSegment.OVERALL,
        QuarterSegment.Q1,
        QuarterSegment.Q2,
        QuarterSegment.Q3,
        QuarterSegment.Q4
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = "جزئیات مسابقه", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = onBack) {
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
                // Overall Match Metadata Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${match.homeTeamName}  ${match.homeScore ?: "نامشخص"} - ${match.awayScore ?: "نامشخص"}  ${match.awayTeamName}",
                            style = MaterialTheme.typography.titleMedium.merge(TabularNumberStyle).copy(fontWeight = FontWeight.Bold)
                        )
                        KeyValueRow("شناسه:", match.matchId, tabular = true)
                        KeyValueRow("وضعیت:", match.status.toPersianLabel())
                        KeyValueRow("کوارتر جاری:", match.currentQuarter.toPersianLabel())
                        KeyValueRow("ساعت گزارش‌شده منبع:", match.sourceReportedClock ?: "نامشخص", tabular = true)
                        KeyValueRow("تاریخ گزارش‌شده منبع:", match.sourceReportedDate ?: "نامشخص", tabular = true)
                        KeyValueRow("زمان شروع (ms):", match.startedWallIso, tabular = true)
                        KeyValueRow("ساعت مونو‌تونیک شروع (ns):", match.startedMonoNs.toString(), tabular = true)
                        KeyValueRow("آخرین مشاهده (ms):", match.lastObservedWallIso, tabular = true)
                        KeyValueRow("زمان پایان:", match.endedWallIso ?: "نامشخص", tabular = true)
                    }
                }
            }

            item {
                // Quarter Segment Tabs
                val selectedIndex = segments.indexOf(uiState.selectedSegment).coerceAtLeast(0)
                PrimaryScrollableTabRow(selectedTabIndex = selectedIndex, edgePadding = 0.dp) {
                    segments.forEach { seg ->
                        Tab(
                            selected = uiState.selectedSegment == seg,
                            onClick = { onSelectSegment(seg) },
                            text = { Text(seg.toPersianLabel()) }
                        )
                    }
                }
            }

            val activeQuarterSummary = uiState.quarterSummaries.find { it.quarter == uiState.selectedSegment }
            if (uiState.selectedSegment.isConcreteQuarter()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "خلاصه ${uiState.selectedSegment.toPersianLabel()}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            KeyValueRow(
                                "امتیاز ثبت‌شده کوارتر:",
                                if (activeQuarterSummary?.homeQuarterScore != null || activeQuarterSummary?.awayQuarterScore != null) {
                                    "${activeQuarterSummary.homeQuarterScore ?: "نامشخص"} - ${activeQuarterSummary.awayQuarterScore ?: "نامشخص"}"
                                } else {
                                    "نامشخص (فقط امتیاز کل روی صفحه دیده شده)"
                                },
                                tabular = true
                            )
                            KeyValueRow(
                                "شروع مشاهده کوارتر:",
                                activeQuarterSummary?.startedWallIso ?: "نامشخص",
                                tabular = true
                            )
                            KeyValueRow(
                                "آخرین مشاهده کوارتر:",
                                activeQuarterSummary?.lastObservedWallIso ?: "نامشخص",
                                tabular = true
                            )
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val quarterArg = uiState.selectedSegment.takeIf { it != QuarterSegment.OVERALL }
                        OutlinedButton(
                            onClick = { onOpenScoringEvents(match.matchId, quarterArg) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("امتیازها (${uiState.filteredScoringEvents.size})")
                        }
                        OutlinedButton(
                            onClick = { onOpenOddsHistory(match.matchId, quarterArg) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("ضرایب (${uiState.filteredOddsHistory.size})")
                        }
                    }

                    Button(
                        onClick = { onAskChatbotForMatch(match.matchId) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("تحلیل این مسابقه در چت‌بات")
                    }
                }
            }

            item {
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
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "${ev.scoringTeamName} (${ev.teamSide.toPersianLabel()}) | +${ev.pointsScored ?: "نامشخص"} | ${ev.quarter.toPersianLabel()}",
                                style = MaterialTheme.typography.bodyLarge.merge(TabularNumberStyle).copy(fontWeight = FontWeight.Medium)
                            )
                            Text(
                                text = "دقیقه/ثانیه: ${SystemStatusHelper.formatClockMinuteSecond(ev.matchMinute, ev.matchSecond)} | نتیجه: ${ev.homeScoreAfter ?: "؟"}-${ev.awayScoreAfter ?: "؟"} | مشاهده: ${ev.observedWallIso}",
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
                    PairedMarketTableCard(table = table)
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
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = if (isRemoved) {
                                    "${odds.marketName} / ${odds.selectionName}: ${odds.previousOddsRaw ?: "شروع"} ← حذف گزینه"
                                } else {
                                    "${odds.marketName} / ${odds.selectionName}: ${odds.previousOddsRaw ?: "شروع"} ← ${odds.newOddsRaw}"
                                },
                                style = MaterialTheme.typography.bodyLarge.merge(TabularNumberStyle).copy(fontWeight = FontWeight.Medium)
                            )
                            Text(
                                text = "تغییر: ${SystemStatusHelper.formatDelta(odds.previousOddsNumeric, odds.newOddsNumeric)} | کوارتر: ${odds.quarter.toPersianLabel()} | منبع: ${odds.sourceReportedTime ?: "نامشخص"} | مشاهده: ${odds.observedWallIso}",
                                style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
