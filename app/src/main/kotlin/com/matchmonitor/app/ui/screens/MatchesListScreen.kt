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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.matchmonitor.app.viewmodel.MatchListItemUi
import com.matchmonitor.app.viewmodel.MatchesUiState
import com.matchmonitor.app.viewmodel.MatchesViewModel
import com.matchmonitor.core.model.MatchStatus

@Composable
fun MatchesListRoute(
    onSelectMatch: (String) -> Unit,
    viewModel: MatchesViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    MatchesListScreen(
        uiState = uiState,
        onSearchQueryChange = viewModel::updateSearchQuery,
        onStatusFilterChange = viewModel::updateStatusFilter,
        onSelectMatch = onSelectMatch
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MatchesListScreen(
    uiState: MatchesUiState,
    onSearchQueryChange: (String) -> Unit,
    onStatusFilterChange: (MatchStatus?) -> Unit,
    onSelectMatch: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "مسابقات ثبت‌شده (${uiState.items.size} از ${uiState.totalMatchesCount})",
            style = MaterialTheme.typography.titleLarge.merge(TabularNumberStyle)
        )

        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchQueryChange,
            label = { Text("جست‌وجوی نام تیم (فارسی یا انگلیسی) یا شناسه") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = uiState.statusFilter == null,
                onClick = { onStatusFilterChange(null) },
                label = { Text("همه") }
            )
            MatchStatus.entries.forEach { status ->
                FilterChip(
                    selected = uiState.statusFilter == status,
                    onClick = { onStatusFilterChange(status) },
                    label = { Text(status.toPersianLabel()) }
                )
            }
        }

        if (uiState.items.isEmpty()) {
            EmptyStateCard(
                title = "مسابقه‌ای یافت نشد",
                subtitle = "فیلتر را تغییر دهید یا از بخش تنظیمات پایش، شبیه‌ساز یا سرویس پایشگر را اجرا کنید."
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.items, key = { it.match.matchId }) { item ->
                    MatchListCard(item = item, onClick = { onSelectMatch(item.match.matchId) })
                }
            }
        }
    }
}

@Composable
private fun MatchListCard(
    item: MatchListItemUi,
    onClick: () -> Unit
) {
    val match = item.match
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = match.title.ifBlank { "مسابقه بدون عنوان" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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

            Text(
                text = "${match.homeTeamName}  ${match.homeScore ?: "؟"} - ${match.awayScore ?: "؟"}  ${match.awayTeamName}",
                style = MaterialTheme.typography.titleMedium.merge(TabularNumberStyle).copy(fontWeight = FontWeight.Bold)
            )

            KeyValueRow("کوارتر جاری:", match.currentQuarter.toPersianLabel())
            KeyValueRow("شناسه مسابقه:", match.matchId.take(16), tabular = true)
            KeyValueRow("شروع:", SystemStatusHelper.formatLocalTimeMs(match.startedWallMs), tabular = true)
            KeyValueRow(
                "پایان:",
                match.endedWallMs?.let { SystemStatusHelper.formatLocalTimeMs(it) } ?: "نامشخص",
                tabular = true
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "رویدادهای امتیاز: ${item.scoringEventCount}  |  تغییرات ضریب: ${item.oddsChangeCount}",
                style = MaterialTheme.typography.labelMedium.merge(TabularNumberStyle),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
