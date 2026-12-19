package com.matchmonitor.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.app.util.SystemStatusHelper
import com.matchmonitor.app.viewmodel.DiagnosticsEntryUi
import com.matchmonitor.app.viewmodel.DiagnosticsUiState
import com.matchmonitor.app.viewmodel.DiagnosticsViewModel

@Composable
fun DiagnosticsRoute(
    onBack: () -> Unit,
    viewModel: DiagnosticsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    DiagnosticsScreen(
        uiState = uiState,
        onRefresh = viewModel::refresh,
        onShare = {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "RadarBazi diagnostics")
                putExtra(Intent.EXTRA_TEXT, uiState.shareText)
            }
            runCatching {
                context.startActivity(
                    Intent.createChooser(send, "ارسال گزارش عیب‌یابی").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        },
        onBack = onBack
    )
}

@Composable
fun DiagnosticsScreen(
    uiState: DiagnosticsUiState,
    onRefresh: () -> Unit,
    onShare: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("عیب‌یابی خواندن صفحه", style = MaterialTheme.typography.titleLarge)
                OutlinedButton(onClick = onBack) { Text("بازگشت") }
            }
        }
        item {
            Text(
                text = "اینجا دقیقاً همان متنی که از صفحه 1xBet خوانده شده و نتیجه تشخیص نمایش داده می‌شود. " +
                    "اگر «مسابقه شناسایی نشد» می‌بینید، صفحه یک مسابقه را باز کنید و چند ثانیه صبر کنید، " +
                    "سپس گزارش را برای پشتیبانی بفرستید. داده فقط با زدن دکمه ارسال از گوشی خارج می‌شود.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRefresh, modifier = Modifier.weight(1f)) { Text("بروزرسانی") }
                OutlinedButton(
                    onClick = onShare,
                    enabled = uiState.entries.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) { Text("ارسال گزارش") }
            }
        }
        if (uiState.entries.isEmpty() && !uiState.isLoading) {
            item {
                Text(
                    text = "هنوز هیچ صفحه‌ای خوانده نشده است. «شروع پایش» را بزنید و وارد اپ 1xBet شوید.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        items(uiState.entries, key = { it.observation.observationId }) { entry ->
            DiagnosticsEntryCard(entry)
        }
        item { Text(" ") }
    }
}

@Composable
private fun DiagnosticsEntryCard(entry: DiagnosticsEntryUi) {
    var expanded by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (entry.isMatchIdentified) MatchMonitorColors.SuccessGreenText else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = if (entry.isMatchIdentified) {
                    "✓ ${entry.detectedHome}  ${entry.detectedScore ?: ""}  ${entry.detectedAway}"
                } else {
                    "مسابقه شناسایی نشد (تیم میزبان/میهمان پیدا نشد)"
                },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = if (entry.isMatchIdentified) MatchMonitorColors.SuccessGreenText else MatchMonitorColors.WarningRedText
            )
            Text(
                text = "${entry.observation.packageName} — ${SystemStatusHelper.formatLocalTimeMs(entry.observation.observedWallMs)}",
                style = MaterialTheme.typography.labelMedium.merge(TabularNumberStyle),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "زمان: ${entry.detectedClock ?: "-"} | کوارتر: ${entry.detectedQuarter} | ضرایب: ${entry.oddsCount} | خطوط: ${entry.lineCount}",
                style = MaterialTheme.typography.bodySmall.merge(TabularNumberStyle)
            )
            if (entry.oddsPreviewLines.isNotEmpty()) {
                entry.oddsPreviewLines.forEach { line ->
                    Text(
                        text = "• $line",
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                        color = MatchMonitorColors.Primary
                    )
                }
            }
            OutlinedButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "بستن متن خام" else "نمایش متن خام صفحه")
            }
            if (expanded) {
                Text(
                    text = entry.observation.rawText.take(4000),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
