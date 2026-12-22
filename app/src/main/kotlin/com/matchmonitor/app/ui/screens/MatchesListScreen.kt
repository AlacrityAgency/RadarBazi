package com.matchmonitor.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matchmonitor.app.ui.components.EmptyStateCard
import com.matchmonitor.app.ui.components.MatchScoreboardRow
import com.matchmonitor.app.ui.components.PersianConsentDialog
import com.matchmonitor.app.ui.components.StatusBadge
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.app.util.MatchDataExporter
import com.matchmonitor.app.util.SystemStatusHelper
import com.matchmonitor.app.viewmodel.MatchListItemUi
import com.matchmonitor.app.viewmodel.MatchesUiState
import com.matchmonitor.app.viewmodel.MatchesViewModel
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchStatus
import kotlinx.coroutines.launch

@Composable
fun MatchesListRoute(
    onSelectMatch: (String) -> Unit,
    viewModel: MatchesViewModel = hiltViewModel()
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
                    if (res.isSuccess) "فایل خروجی با موفقیت ذخیره شد."
                    else "خطا در ذخیره فایل: ${res.exceptionOrNull()?.message ?: "نامشخص"}"
                )
            }
        }
    }

    MatchesListScreen(
        uiState = uiState,
        onSearchQueryChange = viewModel::updateSearchQuery,
        onStatusFilterChange = viewModel::updateStatusFilter,
        onSelectMatch = onSelectMatch,
        onDeleteMatch = viewModel::deleteMatch,
        onDeleteAllData = viewModel::deleteAllData,
        onShareAllData = {
            scope.launch {
                runCatching { viewModel.buildAllMatchesExport() }.onSuccess { (fileName, json) ->
                    val res = MatchDataExporter.shareJsonFile(context, fileName, json)
                    if (res.isFailure) {
                        viewModel.setFeedback("خطا در اشتراک‌گذاری: ${res.exceptionOrNull()?.message ?: "نامشخص"}")
                    }
                }.onFailure { err ->
                    viewModel.setFeedback("خطا در آماده‌سازی خروجی: ${err.message ?: "نامشخص"}")
                }
            }
        },
        onSaveAllData = {
            scope.launch {
                runCatching { viewModel.buildAllMatchesExport() }.onSuccess { (fileName, json) ->
                    pendingSaveJson = json
                    saveLauncher.launch(fileName)
                }.onFailure { err ->
                    viewModel.setFeedback("خطا در آماده‌سازی خروجی: ${err.message ?: "نامشخص"}")
                }
            }
        },
        onShareMatch = { matchId ->
            scope.launch {
                runCatching { viewModel.buildSingleMatchExport(matchId) }.onSuccess { (fileName, json) ->
                    val res = MatchDataExporter.shareJsonFile(context, fileName, json)
                    if (res.isFailure) {
                        viewModel.setFeedback("خطا در اشتراک‌گذاری: ${res.exceptionOrNull()?.message ?: "نامشخص"}")
                    }
                }.onFailure { err ->
                    viewModel.setFeedback("خطا در آماده‌سازی خروجی: ${err.message ?: "نامشخص"}")
                }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MatchesListScreen(
    uiState: MatchesUiState,
    onSearchQueryChange: (String) -> Unit,
    onStatusFilterChange: (MatchStatus?) -> Unit,
    onSelectMatch: (String) -> Unit,
    modifier: Modifier = Modifier,
    onDeleteMatch: ((String) -> Unit)? = null,
    onDeleteAllData: (() -> Unit)? = null,
    onShareAllData: (() -> Unit)? = null,
    onSaveAllData: (() -> Unit)? = null,
    onShareMatch: ((String) -> Unit)? = null
) {
    var matchPendingDelete by remember { mutableStateOf<MatchRecord?>(null) }
    var showClearAllConfirm by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }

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
                text = "مسابقات ثبت‌شده (${uiState.items.size} از ${uiState.totalMatchesCount})",
                style = MaterialTheme.typography.titleLarge.merge(TabularNumberStyle),
                modifier = Modifier.weight(1f)
            )
            if (uiState.totalMatchesCount > 0 && (onShareAllData != null || onSaveAllData != null || onDeleteAllData != null)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (onShareAllData != null || onSaveAllData != null) {
                        Box {
                            OutlinedButton(
                                onClick = { showExportMenu = true },
                                modifier = Modifier.heightIn(min = 42.dp)
                            ) {
                                Text("خروجی")
                            }
                            DropdownMenu(
                                expanded = showExportMenu,
                                onDismissRequest = { showExportMenu = false }
                            ) {
                                if (onShareAllData != null) {
                                    DropdownMenuItem(
                                        text = { Text("اشتراک‌گذاری کل داده‌ها") },
                                        onClick = {
                                            showExportMenu = false
                                            onShareAllData()
                                        }
                                    )
                                }
                                if (onSaveAllData != null) {
                                    DropdownMenuItem(
                                        text = { Text("ذخیره کل داده‌ها در گوشی (JSON)") },
                                        onClick = {
                                            showExportMenu = false
                                            onSaveAllData()
                                        }
                                    )
                                }
                            }
                        }
                    }
                    if (onDeleteAllData != null) {
                        OutlinedButton(
                            onClick = { showClearAllConfirm = true },
                            modifier = Modifier.heightIn(min = 42.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MatchMonitorColors.WarningRedBorder
                            )
                        ) {
                            Text("پاک‌سازی")
                        }
                    }
                }
            }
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

        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchQueryChange,
            label = { Text("جست‌وجوی نام تیم (فارسی یا انگلیسی)") },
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
                subtitle = "فیلتر را تغییر دهید یا از صفحه خانه پایش را شروع کنید."
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.items, key = { it.match.matchId }) { item ->
                    MatchListCard(
                        item = item,
                        onClick = { onSelectMatch(item.match.matchId) },
                        onShareClick = onShareMatch?.let { cb -> { cb(item.match.matchId) } },
                        onDeleteClick = if (onDeleteMatch != null) {
                            { matchPendingDelete = item.match }
                        } else null
                    )
                }
            }
        }
    }

    matchPendingDelete?.let { target ->
        PersianConsentDialog(
            title = "حذف مسابقه",
            body = "آیا می‌خواهید مسابقه «${target.homeTeamName} - ${target.awayTeamName}» همراه با امتیازها و تاریخچه ضرایبش حذف شود؟",
            confirmText = "حذف مسابقه",
            onConfirm = {
                matchPendingDelete = null
                onDeleteMatch?.invoke(target.matchId)
            },
            onDismiss = { matchPendingDelete = null }
        )
    }

    if (showClearAllConfirm && onDeleteAllData != null) {
        PersianConsentDialog(
            title = "پاک‌سازی کامل همه داده‌ها",
            body = "تمام مسابقات ثبت‌شده، کوارترها، امتیازها، تاریخچه ضرایب و گفتگوهای چت‌بات حذف می‌شوند (تنظیمات مدل‌های هوش مصنوعی دست‌نخورده می‌ماند). ادامه می‌دهید؟",
            confirmText = "بله، پاک‌سازی کامل",
            onConfirm = {
                showClearAllConfirm = false
                onDeleteAllData()
            },
            onDismiss = { showClearAllConfirm = false }
        )
    }
}

@Composable
private fun MatchListCard(
    item: MatchListItemUi,
    onClick: () -> Unit,
    onShareClick: (() -> Unit)? = null,
    onDeleteClick: (() -> Unit)? = null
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
                awayScore = match.awayScore,
                compact = true
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${match.currentQuarter.toPersianLabel()} • ساعت: ${match.sourceReportedClock ?: "نامشخص"}",
                    style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = SystemStatusHelper.formatLocalTimeMs(match.lastObservedWallMs).substringAfter(' ').take(8),
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "امتیازها: ${item.scoringEventCount}  |  ضرایب: ${item.oddsChangeCount}",
                    style = MaterialTheme.typography.labelMedium.merge(TabularNumberStyle),
                    color = MaterialTheme.colorScheme.primary
                )
                if (onShareClick != null || onDeleteClick != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (onShareClick != null) {
                            TextButton(onClick = onShareClick) {
                                Text("اشتراک")
                            }
                        }
                        if (onDeleteClick != null) {
                            TextButton(
                                onClick = onDeleteClick,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MatchMonitorColors.WarningRedText
                                )
                            ) {
                                Text("حذف")
                            }
                        }
                    }
                }
            }
        }
    }
}
