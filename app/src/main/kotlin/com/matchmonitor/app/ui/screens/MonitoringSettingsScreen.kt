package com.matchmonitor.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matchmonitor.app.ui.components.PersianConsentDialog
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.app.viewmodel.MonitoringSettingsUiState
import com.matchmonitor.app.viewmodel.MonitoringSettingsViewModel
import com.matchmonitor.core.model.MonitoringConfig

@Composable
fun MonitoringSettingsRoute(
    onRequestAccessibilitySettings: () -> Unit,
    onRequestMediaProjection: () -> Unit,
    onBack: (() -> Unit)? = null,
    viewModel: MonitoringSettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    MonitoringSettingsScreen(
        uiState = uiState,
        onAddTargetPackage = viewModel::addTargetPackage,
        onRemoveTargetPackage = viewModel::removeTargetPackage,
        onToggleBrowserPackage = viewModel::toggleBrowserPackage,
        onSaveAllowedBrowserDomains = viewModel::updateAllowedBrowserDomainsCsv,
        onResetAllowedBrowserDomains = viewModel::resetAllowedBrowserDomainsToDefault,
        onOcrFallbackChange = viewModel::setOcrFallbackEnabled,
        onAutoStartChange = viewModel::setAutoStartOnBoot,
        onDebounceSave = viewModel::updateDebounceMs,
        onSaveOddsKeywords = viewModel::updateOddsKeywordsCsv,
        onSaveParserRulesJson = viewModel::updateParserRulesJson,
        onResetParserRules = viewModel::resetParserRulesToDefault,
        onRequestAccessibilitySettings = onRequestAccessibilitySettings,
        onRequestMediaProjection = onRequestMediaProjection,
        onRunTwoMatchScenario = viewModel::runTwoMatchScenario,
        onRunBulk92Scenario = { viewModel.runBulk92MatchScenario(92) },
        onBack = onBack
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonitoringSettingsScreen(
    uiState: MonitoringSettingsUiState,
    onAddTargetPackage: (String) -> Unit,
    onRemoveTargetPackage: (String) -> Unit,
    onOcrFallbackChange: (Boolean) -> Unit,
    onAutoStartChange: (Boolean) -> Unit,
    onDebounceSave: (Long) -> Unit,
    onSaveOddsKeywords: (String) -> Unit,
    onSaveParserRulesJson: (String) -> Unit,
    onResetParserRules: () -> Unit,
    onRequestAccessibilitySettings: () -> Unit,
    onRequestMediaProjection: () -> Unit,
    onRunTwoMatchScenario: () -> Unit,
    onRunBulk92Scenario: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onToggleBrowserPackage: (String) -> Unit = {},
    onSaveAllowedBrowserDomains: (String) -> Unit = {},
    onResetAllowedBrowserDomains: () -> Unit = {}
) {
    var newPackageText by remember { mutableStateOf("") }
    var allowedDomainsText by remember {
        mutableStateOf(uiState.config.allowedBrowserDomains.joinToString(", "))
    }
    var debounceText by remember { mutableStateOf(uiState.config.debounceMs.toString()) }
    var oddsKeywordsText by remember {
        mutableStateOf(uiState.config.parserRules.oddsMarketKeywords.joinToString(", "))
    }
    var rulesJsonText by remember { mutableStateOf(uiState.parserRulesJson) }

    var showAccessibilityConsent by remember { mutableStateOf(false) }
    var showMediaProjectionConsent by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.config.allowedBrowserDomains) {
        allowedDomainsText = uiState.config.allowedBrowserDomains.joinToString(", ")
    }
    LaunchedEffect(uiState.config.debounceMs) {
        debounceText = uiState.config.debounceMs.toString()
    }
    LaunchedEffect(uiState.config.parserRules.oddsMarketKeywords) {
        oddsKeywordsText = uiState.config.parserRules.oddsMarketKeywords.joinToString(", ")
    }
    LaunchedEffect(uiState.parserRulesJson) {
        if (uiState.parserRulesJson.isNotBlank()) {
            rulesJsonText = uiState.parserRulesJson
        }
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
            Text(text = "تنظیمات پایش و شبیه‌ساز", style = MaterialTheme.typography.titleLarge)
            if (onBack != null) {
                OutlinedButton(onClick = onBack) { Text("بازگشت") }
            }
        }

        uiState.feedbackMessage?.let { msg ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Text(text = msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
            }
        }

        uiState.errorMessage?.let { err ->
            Card(colors = CardDefaults.cardColors(containerColor = MatchMonitorColors.WarningRedBg)) {
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MatchMonitorColors.WarningRedText,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Simulation Harness Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "شبیه‌ساز واقعی خط لوله استخراج", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "تولید فریم‌های واقعی صفحه و عبور از MatchScreenParser و SequentialMatchTracker بدون نیاز به برنامه هدف خارجی.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (uiState.isSimulating) {
                    val total = uiState.simProgressTotal.coerceAtLeast(1)
                    Text(
                        text = "در حال شبیه‌سازی: ${uiState.simProgressCurrent} از ${uiState.simProgressTotal} فریم",
                        style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle)
                    )
                    LinearProgressIndicator(
                        progress = { (uiState.simProgressCurrent.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Button(
                    onClick = onRunTwoMatchScenario,
                    enabled = !uiState.isSimulating,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("اجرای سناریوی ۲ مسابقه + بازگشت")
                }

                OutlinedButton(
                    onClick = onRunBulk92Scenario,
                    enabled = !uiState.isSimulating,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("تولید ۹۲ مسابقه آزمایشی ۸۶–۱۰۰")
                }

                uiState.lastSimulationSummary?.let { summary ->
                    Text(
                        text = "آخرین اجرا (${summary.scenarioName}): ${summary.distinctMatchIds.size} مسابقه، ${summary.totalScoringEventsRecorded} امتیاز، ${summary.totalOddsChangesRecorded} ضریب",
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumberStyle),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Permissions & Consent Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "سرویس Accessibility و OCR محلی", style = MaterialTheme.typography.titleMedium)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("استفاده از ML Kit OCR در صورت عدم خوانایی Accessibility", style = MaterialTheme.typography.bodyLarge)
                    }
                    Switch(checked = uiState.config.ocrFallbackEnabled, onCheckedChange = onOcrFallbackChange)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("شروع خودکار سرویس پس از راه‌اندازی دستگاه (Boot)", style = MaterialTheme.typography.bodyLarge)
                    }
                    Switch(checked = uiState.config.autoStartOnBoot, onCheckedChange = onAutoStartChange)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showAccessibilityConsent = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("تنظیم Accessibility")
                    }
                    OutlinedButton(
                        onClick = { showMediaProjectionConsent = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("مجوز MediaProjection")
                    }
                }
            }
        }

        // Browser Monitoring & Domain Privacy Filter Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "پایش مرورگرها (وب‌سایت زنده 1xBet در کروم و ...)",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "علاوه بر اپلیکیشن 1xBet، می‌توانید مرورگرهای اندروید را فعال کنید تا صفحه زنده سایت داخل کروم نیز استخراج شود. برای حفظ حریم خصوصی (ماده ۱۳)، تنها دامنه‌های مجاز زیر خوانده می‌شوند و سایر صفحات (بانک، ایمیل و...) کاملاً نادیده گرفته می‌شوند.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MonitoringConfig.SUPPORTED_BROWSER_PRESETS.forEach { preset ->
                        val enabled = preset.packageName in uiState.config.targetPackages
                        FilterChip(
                            selected = enabled,
                            onClick = { onToggleBrowserPackage(preset.packageName) },
                            label = {
                                Text(if (enabled) "✓ ${preset.displayLabelFa}" else preset.displayLabelFa)
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = allowedDomainsText,
                    onValueChange = { allowedDomainsText = it },
                    label = { Text("دامنه‌های مجاز مرورگر (جداشده با ویرگول، مثلاً 1xbet, xbet)") },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onSaveAllowedBrowserDomains(allowedDomainsText) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("ذخیره دامنه‌ها")
                    }
                    OutlinedButton(
                        onClick = onResetAllowedBrowserDomains,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("پیش‌فرض 1xBet")
                    }
                }
            }
        }

        // Target Package Allowlist Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "لیست مجاز بسته‌های هدف (Package Allowlist)", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    uiState.config.targetPackages.forEach { pkg ->
                        InputChip(
                            selected = true,
                            onClick = { onRemoveTargetPackage(pkg) },
                            label = { Text("$pkg  ✕") }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newPackageText,
                        onValueChange = { newPackageText = it },
                        label = { Text("نام بسته (مثلاً com.target.app)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        onAddTargetPackage(newPackageText)
                        newPackageText = ""
                    }) {
                        Text("افزودن")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = debounceText,
                        onValueChange = { debounceText = it },
                        label = { Text("Debounce (میلی‌ثانیه 50..5000)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = {
                        onDebounceSave(debounceText.toLongOrNull() ?: 350L)
                    }) {
                        Text("ثبت")
                    }
                }
            }
        }

        // Parser Rules Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "قوانین استخراج و کلیدواژه‌ها (Parser Rules)", style = MaterialTheme.typography.titleMedium)

                OutlinedTextField(
                    value = oddsKeywordsText,
                    onValueChange = { oddsKeywordsText = it },
                    label = { Text("کلیدواژه‌های بازار ضرایب (جداشده با ویرگول)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { onSaveOddsKeywords(oddsKeywordsText) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("ذخیره کلیدواژه‌های ضرایب")
                }

                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = rulesJsonText,
                    onValueChange = { rulesJsonText = it },
                    label = { Text("پیکربندی کامل JSON قوانین استخراج") },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onSaveParserRulesJson(rulesJsonText) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("ذخیره JSON قوانین")
                    }
                    OutlinedButton(
                        onClick = onResetParserRules,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("بازنشانی پیش‌فرض")
                    }
                }
            }
        }
    }

    if (showAccessibilityConsent) {
        PersianConsentDialog(
            title = "رضایت سرویس Accessibility فقط‌خواندنی",
            body = "این سرویس صرفاً متن و اعداد قابل مشاهده در بسته‌های هدف انتخاب‌شده و دامنه‌های مجاز مرورگر را می‌خواند. هیچ رویداد کلیک، لمس، اسکرول یا تایپ ارسال نمی‌شود و فیلدهای رمز عبور همیشه نادیده گرفته می‌شوند.",
            confirmText = "باز کردن تنظیمات Accessibility",
            onConfirm = {
                showAccessibilityConsent = false
                onRequestAccessibilitySettings()
            },
            onDismiss = { showAccessibilityConsent = false }
        )
    }

    if (showMediaProjectionConsent) {
        PersianConsentDialog(
            title = "رضایت MediaProjection برای OCR محلی",
            body = "در صورت فعال بودن OCR Fallback و ناکافی بودن درخت Accessibility، تصویربرداری صفحه فقط در حافظه موقت RAM با ML Kit پردازش شده و فوراً آزاد می‌شود. هیچ فایل تصویری روی دیسک ذخیره نخواهد شد.",
            confirmText = "اعطای مجوز MediaProjection",
            onConfirm = {
                showMediaProjectionConsent = false
                onRequestMediaProjection()
            },
            onDismiss = { showMediaProjectionConsent = false }
        )
    }
}
