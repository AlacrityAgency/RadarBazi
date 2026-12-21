package com.matchmonitor.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matchmonitor.app.ui.components.LiveRamWarningBanner
import com.matchmonitor.app.ui.components.PersianConsentDialog
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.util.MatchDataExporter
import com.matchmonitor.app.viewmodel.RetentionSettingsUiState
import com.matchmonitor.app.viewmodel.RetentionSettingsViewModel
import com.matchmonitor.core.model.RetentionMode
import kotlinx.coroutines.launch

@Composable
fun RetentionSettingsRoute(
    onBack: (() -> Unit)? = null,
    viewModel: RetentionSettingsViewModel = hiltViewModel()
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
                viewModel.setStatusMessage(
                    if (res.isSuccess) "فایل پشتیبان تمام داده‌ها با موفقیت در حافظه گوشی ذخیره شد."
                    else "خطا در ذخیره فایل: ${res.exceptionOrNull()?.message ?: "نامشخص"}"
                )
            }
        }
    }

    RetentionSettingsScreen(
        uiState = uiState,
        onSwitchToArchive = viewModel::switchToArchive,
        onConfirmSwitchToLive = viewModel::confirmSwitchToLive,
        onSaveRetentionAndCaps = viewModel::updateRetentionAndCaps,
        onDeleteAllData = viewModel::deleteAllMonitoringData,
        onShareAllData = {
            scope.launch {
                runCatching { viewModel.buildAllDataExport() }.onSuccess { (fileName, json) ->
                    val res = MatchDataExporter.shareJsonFile(context, fileName, json)
                    if (res.isFailure) {
                        viewModel.setStatusMessage("خطا در اشتراک‌گذاری: ${res.exceptionOrNull()?.message ?: "نامشخص"}")
                    }
                }.onFailure { err ->
                    viewModel.setStatusMessage("خطا در آماده‌سازی خروجی: ${err.message ?: "نامشخص"}")
                }
            }
        },
        onSaveAllData = {
            scope.launch {
                runCatching { viewModel.buildAllDataExport() }.onSuccess { (fileName, json) ->
                    pendingSaveJson = json
                    saveLauncher.launch(fileName)
                }.onFailure { err ->
                    viewModel.setStatusMessage("خطا در آماده‌سازی خروجی: ${err.message ?: "نامشخص"}")
                }
            }
        },
        onBack = onBack
    )
}

@Composable
fun RetentionSettingsScreen(
    uiState: RetentionSettingsUiState,
    onSwitchToArchive: () -> Unit,
    onConfirmSwitchToLive: () -> Unit,
    onSaveRetentionAndCaps: (days: Int, maxObs: Int, maxMatches: Int, maxChat: Int) -> Unit,
    onDeleteAllData: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onShareAllData: (() -> Unit)? = null,
    onSaveAllData: (() -> Unit)? = null
) {
    var retentionDaysText by remember { mutableStateOf(uiState.config.archiveRetentionDays.toString()) }
    var maxObsText by remember { mutableStateOf(uiState.config.liveMaxObservations.toString()) }
    var maxMatchesText by remember { mutableStateOf(uiState.config.liveMaxMatches.toString()) }
    var maxChatText by remember { mutableStateOf(uiState.config.liveMaxChatMessages.toString()) }

    var showLiveConfirmDialog by remember { mutableStateOf(false) }
    var showDeleteAllConfirmDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.config) {
        retentionDaysText = uiState.config.archiveRetentionDays.toString()
        maxObsText = uiState.config.liveMaxObservations.toString()
        maxMatchesText = uiState.config.liveMaxMatches.toString()
        maxChatText = uiState.config.liveMaxChatMessages.toString()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "تنظیمات حافظه و نگهداری داده", style = MaterialTheme.typography.titleLarge)
            if (onBack != null) {
                OutlinedButton(onClick = onBack) { Text("بازگشت") }
            }
        }

        if (uiState.config.mode == RetentionMode.LIVE) {
            LiveRamWarningBanner()
        }

        uiState.statusMessage?.let { msg ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Mode Selection
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "انتخاب حالت ذخیره‌سازی", style = MaterialTheme.typography.titleMedium)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSwitchToArchive() },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = uiState.config.mode == RetentionMode.ARCHIVE,
                        onClick = onSwitchToArchive
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("حالت آرشیو (SQLite / Room)", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "ذخیره‌سازی ماندگار مسابقات، امتیازها و ضرایب روی پایگاه داده محلی با پاک‌سازی خودکار دوره‌ای.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (uiState.config.mode != RetentionMode.LIVE) {
                                showLiveConfirmDialog = true
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = uiState.config.mode == RetentionMode.LIVE,
                        onClick = {
                            if (uiState.config.mode != RetentionMode.LIVE) {
                                showLiveConfirmDialog = true
                            }
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("حالت زنده (فقط RAM)", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "نگهداری داده‌های صفحه، گفتگوها و تاریخچه صرفاً در RAM؛ بدون هیچ نوشتنی روی دیسک و پاک‌سازی در پایان نشست.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Limits & Retention Config
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "مدت نگهداری آرشیو و سقف حافظه RAM", style = MaterialTheme.typography.titleMedium)

                OutlinedTextField(
                    value = retentionDaysText,
                    onValueChange = { retentionDaysText = it },
                    label = { Text("مدت نگهداری آرشیو (روز — پیش‌فرض ۱۴)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = maxObsText,
                    onValueChange = { maxObsText = it },
                    label = { Text("سقف مشاهدات خام در RAM (liveMaxObservations)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = maxMatchesText,
                    onValueChange = { maxMatchesText = it },
                    label = { Text("سقف مسابقات در RAM (liveMaxMatches)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = maxChatText,
                    onValueChange = { maxChatText = it },
                    label = { Text("سقف پیام‌های چت در RAM (liveMaxChatMessages)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        onSaveRetentionAndCaps(
                            retentionDaysText.toIntOrNull() ?: 14,
                            maxObsText.toIntOrNull() ?: 2000,
                            maxMatchesText.toIntOrNull() ?: 200,
                            maxChatText.toIntOrNull() ?: 200
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("ذخیره تنظیمات نگهداری")
                }
            }
        }

        // Export & Share All Data
        if (onShareAllData != null || onSaveAllData != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "اشتراک‌گذاری و ذخیره پشتیبان داده‌ها",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "تمام مسابقات، کوارترهای ۱ تا ۴، رویدادهای امتیازگیری و تاریخچه ضرایب را به‌صورت فایل JSON استاندارد ذخیره کنید یا در تلگرام، واتساپ و سایر برنامه‌ها به اشتراک بگذارید.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onShareAllData != null) {
                            Button(
                                onClick = onShareAllData,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("اشتراک‌گذاری فایل")
                            }
                        }
                        if (onSaveAllData != null) {
                            OutlinedButton(
                                onClick = onSaveAllData,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("ذخیره در گوشی")
                            }
                        }
                    }
                }
            }
        }

        // Full Delete
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MatchMonitorColors.WarningRedBg),
            border = BorderStroke(1.dp, MatchMonitorColors.WarningRedBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "پاک‌سازی کامل داده‌ها",
                    style = MaterialTheme.typography.titleMedium,
                    color = MatchMonitorColors.WarningRedText
                )
                Text(
                    text = "تمام مسابقات، کوارترها، امتیازها، تاریخچه ضرایب، مشاهدات و تاریخچه چت‌بات از RAM و SQLite پاک می‌شوند (پیکربندی مدل‌های AI دست‌نخورده می‌ماند).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MatchMonitorColors.WarningRedText
                )
                Spacer(modifier = Modifier.height(2.dp))
                Button(
                    onClick = { showDeleteAllConfirmDialog = true },
                    enabled = !uiState.isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = MatchMonitorColors.WarningRedBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("پاک‌سازی کامل داده‌ها")
                }
            }
        }
    }

    if (showLiveConfirmDialog) {
        PersianConsentDialog(
            title = "تایید تغییر به حالت زنده (فقط RAM)",
            body = "در حالت زنده، هیچ داده‌ای از صفحات، مسابقات یا چت‌بات روی حافظه دائمی (دیسک) ذخیره نمی‌شود. اگر سیستم‌عامل برنامه را ببندد یا دستگاه خاموش شود، تمام داده‌های نشست جاری از بین می‌رود. آیا مطمئن هستید؟",
            confirmText = "بله، فعال‌سازی حالت زنده (فقط RAM)",
            isDestructive = true,
            onConfirm = {
                showLiveConfirmDialog = false
                onConfirmSwitchToLive()
            },
            onDismiss = { showLiveConfirmDialog = false }
        )
    }

    if (showDeleteAllConfirmDialog) {
        PersianConsentDialog(
            title = "تایید پاک‌سازی کامل داده‌ها",
            body = "آیا مطمئن هستید که می‌خواهید تمام داده‌های پایش، مسابقات، امتیازها، ضرایب و گفتگوها را به‌صورت برگشت‌ناپذیر حذف کنید؟",
            confirmText = "حذف کامل داده‌ها",
            isDestructive = true,
            onConfirm = {
                showDeleteAllConfirmDialog = false
                onDeleteAllData()
            },
            onDismiss = { showDeleteAllConfirmDialog = false }
        )
    }
}
