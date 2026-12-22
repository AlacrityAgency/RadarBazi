package com.matchmonitor.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.matchmonitor.app.ui.components.StatusBadge
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.app.util.SystemStatusHelper
import com.matchmonitor.app.viewmodel.ScoringEventItemUi
import com.matchmonitor.app.viewmodel.ScoringEventsUiState
import com.matchmonitor.app.viewmodel.ScoringEventsViewModel
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.TeamSide

@Composable
fun ScoringEventsRoute(
    onBack: () -> Unit,
    viewModel: ScoringEventsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ScoringEventsScreen(
        uiState = uiState,
        onSelectMatch = viewModel::selectMatch,
        onSelectQuarter = viewModel::selectQuarter,
        onBack = onBack
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScoringEventsScreen(
    uiState: ScoringEventsUiState,
    onSelectMatch: (String?) -> Unit,
    onSelectQuarter: (QuarterSegment?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var matchMenuExpanded by remember { mutableStateOf(false) }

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
            Text(
                text = "رویدادهای امتیاز (${uiState.items.size})",
                style = MaterialTheme.typography.titleLarge.merge(TabularNumberStyle)
            )
            OutlinedButton(onClick = onBack) {
                Text("بازگشت")
            }
        }

        // Match Filter Dropdown
        Box {
            val selectedMatchLabel = uiState.matches
                .find { it.matchId == uiState.selectedMatchId }
                ?.let { "${it.homeTeamName} - ${it.awayTeamName}" }
                ?: "همه مسابقات"
            OutlinedButton(
                onClick = { matchMenuExpanded = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("مسابقه: $selectedMatchLabel")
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

        // Quarter Filter Chips
        val quarterOptions = listOf<QuarterSegment?>(
            null,
            QuarterSegment.Q1,
            QuarterSegment.Q2,
            QuarterSegment.Q3,
            QuarterSegment.Q4,
            QuarterSegment.UNKNOWN
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            quarterOptions.forEach { q ->
                FilterChip(
                    selected = uiState.selectedQuarter == q,
                    onClick = { onSelectQuarter(q) },
                    label = { Text(q?.toPersianLabel() ?: "همه کوارترها") }
                )
            }
        }

        if (uiState.items.isEmpty()) {
            EmptyStateCard(
                title = "رویداد امتیازی ثبت نشده است",
                subtitle = "با تغییر فیلتر یا اجرای پایش/شبیه‌ساز، رویدادهای امتیاز به‌صورت مستقل نمایش داده می‌شوند."
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(uiState.items, key = { it.event.eventId }) { item ->
                    ScoringEventCard(item)
                }
            }
        }
    }
}

@Composable
private fun ScoringEventCard(item: ScoringEventItemUi) {
    val ev = item.event
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = ev.scoringTeamName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(
                        text = ev.teamSide.toPersianLabel(),
                        backgroundColor = when (ev.teamSide) {
                            TeamSide.HOME -> MaterialTheme.colorScheme.primaryContainer
                            TeamSide.AWAY -> MaterialTheme.colorScheme.secondaryContainer
                            TeamSide.UNKNOWN -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                    StatusBadge(
                        text = ev.pointsScored?.let { "+$it" } ?: "نامشخص",
                        backgroundColor = MatchMonitorColors.SuccessGreenBg,
                        contentColor = MatchMonitorColors.SuccessGreenText
                    )
                }
            }

            Text(
                text = item.matchTitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            KeyValueRow("کوارتر:", ev.quarter.toPersianLabel())
            KeyValueRow(
                "دقیقه / ثانیه بازی:",
                SystemStatusHelper.formatClockMinuteSecond(ev.matchMinute, ev.matchSecond),
                tabular = true
            )
            KeyValueRow(
                "اسنپ‌شات نتیجه:",
                if (ev.homeScoreAfter != null || ev.awayScoreAfter != null) {
                    "میزبان ${ev.homeScoreAfter ?: "؟"}  |  میهمان ${ev.awayScoreAfter ?: "؟"}"
                } else {
                    "نامشخص"
                },
                tabular = true
            )
            KeyValueRow("زمان منبع:", ev.sourceReportedTime ?: "نامشخص", tabular = true)
            KeyValueRow("زمان مشاهده (ms):", ev.observedWallIso, tabular = true)
        }
    }
}
