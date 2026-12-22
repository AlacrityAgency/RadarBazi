package com.matchmonitor.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matchmonitor.app.ui.components.EmptyStateCard
import com.matchmonitor.app.ui.components.KeyValueRow
import com.matchmonitor.app.ui.components.OptionOddsHistoryDialog
import com.matchmonitor.app.ui.components.PairedMarketTableCard
import com.matchmonitor.app.ui.components.StatusBadge
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.app.util.SystemStatusHelper
import com.matchmonitor.app.viewmodel.OddsHistoryItemUi
import com.matchmonitor.app.viewmodel.OddsHistoryUiState
import com.matchmonitor.app.viewmodel.OddsHistoryViewModel
import com.matchmonitor.core.model.OptionOddsSummary
import com.matchmonitor.core.model.PairedMarketTable
import com.matchmonitor.core.model.PairedMarketTableBuilder
import com.matchmonitor.core.model.QuarterSegment

@Composable
fun OddsHistoryRoute(
    onBack: () -> Unit,
    viewModel: OddsHistoryViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    OddsHistoryScreen(
        uiState = uiState,
        onSelectMatch = viewModel::selectMatch,
        onSelectQuarter = viewModel::selectQuarter,
        onSelectMarket = viewModel::selectMarket,
        onBack = onBack
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OddsHistoryScreen(
    uiState: OddsHistoryUiState,
    onSelectMatch: (String?) -> Unit,
    onSelectQuarter: (QuarterSegment?) -> Unit,
    onSelectMarket: (String?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var matchMenuExpanded by remember { mutableStateOf(false) }
    var showPairedTables by remember { mutableStateOf(false) }
    var selectedOptionHistory by remember { mutableStateOf<Pair<PairedMarketTable, OptionOddsSummary>?>(null) }

    val quarterOptions = listOf<QuarterSegment?>(
        null,
        QuarterSegment.OVERALL,
        QuarterSegment.Q1,
        QuarterSegment.Q2,
        QuarterSegment.Q3,
        QuarterSegment.Q4
    )

    val selectedMatch = uiState.matches.find { it.matchId == uiState.selectedMatchId }
        ?: uiState.matches.singleOrNull()
    val pairedTables = remember(uiState.items, selectedMatch?.homeTeamName, selectedMatch?.awayTeamName) {
        PairedMarketTableBuilder.buildTables(
            records = uiState.items.map { it.record },
            homeTeamName = selectedMatch?.homeTeamName,
            awayTeamName = selectedMatch?.awayTeamName,
            groupByQuarter = true
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "odds_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "تاریخچه ضرایب (${uiState.items.size})",
                    style = MaterialTheme.typography.titleLarge.merge(TabularNumberStyle)
                )
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.heightIn(min = 40.dp)
                ) {
                    Text("بازگشت")
                }
            }
        }

        // Compact single-line Match Filter Dropdown
        item(key = "odds_match_filter") {
            Box {
                val selectedMatchLabel = uiState.matches
                    .find { it.matchId == uiState.selectedMatchId }
                    ?.let { "${it.homeTeamName} - ${it.awayTeamName}" }
                    ?: "همه مسابقات"
                OutlinedButton(
                    onClick = { matchMenuExpanded = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                ) {
                    Text(
                        text = "مسابقه: $selectedMatchLabel",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                DropdownMenu(
                    expanded = matchMenuExpanded,
                    onDismissRequest = { matchMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("همه مسابقات") },
                        onClick = {
                            matchMenuExpanded = false
                            onSelectMatch(null)
                        }
                    )
                    uiState.matches.forEach { m ->
                        DropdownMenuItem(
                            text = { Text("${m.homeTeamName} - ${m.awayTeamName}") },
                            onClick = {
                                matchMenuExpanded = false
                                onSelectMatch(m.matchId)
                            }
                        )
                    }
                }
            }
        }

        // Single-row horizontally scrollable Quarter Filter Chips
        item(key = "odds_quarter_filters") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(quarterOptions, key = { it?.name ?: "ALL" }) { q ->
                    FilterChip(
                        selected = uiState.selectedQuarter == q,
                        onClick = { onSelectQuarter(q) },
                        label = { Text(q?.toPersianLabel() ?: "همه بخش‌ها", maxLines = 1) }
                    )
                }
            }
        }

        // Single-row horizontally scrollable Market Filter Chips
        if (uiState.availableMarkets.isNotEmpty()) {
            item(key = "odds_market_filters") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item(key = "market_all") {
                        FilterChip(
                            selected = uiState.selectedMarket == null,
                            onClick = { onSelectMarket(null) },
                            label = { Text("همه بازارها", maxLines = 1) }
                        )
                    }
                    items(uiState.availableMarkets, key = { "market_$it" }) { market ->
                        FilterChip(
                            selected = uiState.selectedMarket == market,
                            onClick = { onSelectMarket(market) },
                            label = { Text(market, maxLines = 1) }
                        )
                    }
                }
            }
        }

        // View Mode Toggle: 2-column paired tables vs chronological change log
        item(key = "odds_view_mode_toggle") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = showPairedTables,
                    onClick = { showPairedTables = true },
                    label = { Text("نمای جدولی (۲ ستونه)", maxLines = 1) }
                )
                FilterChip(
                    selected = !showPairedTables,
                    onClick = { showPairedTables = false },
                    label = { Text("تاریخچه زمانی (${uiState.items.size})", maxLines = 1) }
                )
            }
        }

        if (uiState.items.isEmpty()) {
            item(key = "odds_empty") {
                EmptyStateCard(
                    title = "تاریخچه ضریبی ثبت نشده است",
                    subtitle = "تمام تغییرات ضرایب به‌صورت افزایشی (Append-Only) و بدون بازنویسی مقادیر قبلی در این بخش نمایش داده می‌شوند."
                )
            }
        } else if (showPairedTables) {
            items(
                pairedTables,
                key = { "odds_table_${it.quarter.name}_${it.marketName}" }
            ) { table ->
                PairedMarketTableCard(
                    table = table,
                    onOptionClick = { clickedTable, clickedOption ->
                        selectedOptionHistory = clickedTable to clickedOption
                    }
                )
            }
        } else {
            items(uiState.items, key = { it.record.oddsId }) { item ->
                OddsHistoryCard(item)
            }
        }
    }

    selectedOptionHistory?.let { (table, option) ->
        val optionRecords = remember(uiState.items, table, option) {
            uiState.items
                .map { it.record }
                .filter {
                    it.quarter == table.quarter &&
                        it.marketName == table.marketName &&
                        it.selectionName.trim() == option.selectionName.trim()
                }
        }
        OptionOddsHistoryDialog(
            table = table,
            option = option,
            records = optionRecords,
            onDismiss = { selectedOptionHistory = null }
        )
    }
}

@Composable
private fun OddsHistoryCard(item: OddsHistoryItemUi) {
    val rec = item.record
    val isRemoved = rec.newOddsRaw == "REMOVED" || rec.oddsValueRaw == "REMOVED"
    val isNewOption = rec.previousOddsRaw == null && !isRemoved
    val deltaText = SystemStatusHelper.formatDelta(rec.previousOddsNumeric, rec.newOddsNumeric)

    val (eventLabel, badgeBg, badgeFg) = when {
        isRemoved -> Triple(
            "حذف گزینه / تغییر خط",
            MatchMonitorColors.WarningRedBg,
            MatchMonitorColors.WarningRedText
        )
        isNewOption -> Triple(
            "گزینه جدید",
            MatchMonitorColors.SuccessGreenBg,
            MatchMonitorColors.SuccessGreenText
        )
        else -> Triple(
            "تغییر ضریب",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${rec.marketName} — ${rec.selectionName}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
                )
                StatusBadge(
                    text = rec.quarter.toPersianLabel(),
                    backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.matchTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                StatusBadge(
                    text = eventLabel,
                    backgroundColor = badgeBg,
                    contentColor = badgeFg
                )
            }

            val changeLine = when {
                isRemoved -> "ضریب قبلی: ${rec.previousOddsRaw ?: "نامشخص"}  ←  این گزینه/خط از جدول حذف شد"
                isNewOption -> "ثبت اولیه گزینه با ضریب: ${rec.newOddsRaw}"
                else -> "${rec.previousOddsRaw}  ←  ${rec.newOddsRaw}   (تغییر: $deltaText)"
            }
            Text(
                text = changeLine,
                style = MaterialTheme.typography.titleMedium.merge(TabularNumberStyle),
                color = if (isRemoved) MatchMonitorColors.WarningRedText else MatchMonitorColors.Primary
            )

            KeyValueRow("وضعیت بازی در لحظه ثبت:", rec.sourceReportedTime ?: "نامشخص", tabular = true)
            KeyValueRow("زمان مشاهده (ms):", rec.observedWallIso, tabular = true)
            KeyValueRow("مونو‌تونیک (ns):", rec.observedMonoNs.toString(), tabular = true)
        }
    }
}
