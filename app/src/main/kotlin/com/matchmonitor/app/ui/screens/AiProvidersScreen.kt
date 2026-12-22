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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matchmonitor.app.ui.components.KeyValueRow
import com.matchmonitor.app.ui.components.StatusBadge
import com.matchmonitor.app.ui.theme.MatchMonitorColors
import com.matchmonitor.app.ui.theme.TabularNumberStyle
import com.matchmonitor.app.viewmodel.AiProviderItemUi
import com.matchmonitor.app.viewmodel.AiProvidersUiState
import com.matchmonitor.app.viewmodel.AiProvidersViewModel
import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.AiProviderType

@Composable
fun AiProvidersRoute(
    viewModel: AiProvidersViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    AiProvidersScreen(
        uiState = uiState,
        onSaveProvider = viewModel::saveProvider,
        onDeleteProvider = viewModel::deleteProvider,
        onSetDefault = viewModel::setDefaultProvider,
        onToggleEnabled = viewModel::toggleEnabled,
        onTestConnection = viewModel::testConnection
    )
}

@Composable
fun AiProvidersScreen(
    uiState: AiProvidersUiState,
    onSaveProvider: (AiProviderConfig, String?) -> Unit,
    onDeleteProvider: (String) -> Unit,
    onSetDefault: (String) -> Unit,
    onToggleEnabled: (AiProviderConfig, Boolean) -> Unit,
    onTestConnection: (AiProviderConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingConfig by remember { mutableStateOf<AiProviderConfig?>(null) }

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
            Text(text = "مدل‌های هوش مصنوعی", style = MaterialTheme.typography.titleLarge)
            Button(onClick = { editingConfig = AiProvidersViewModel.templateForType(AiProviderType.CUSTOM) }) {
                Text("افزودن مدل جدید")
            }
        }

        Text(
            text = "کلیدهای API به‌صورت رمزنگاری‌شده در Android Keystore نگهداری می‌شوند و داده‌ها فقط به سرویس انتخابی کاربر ارسال می‌گردند.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        uiState.statusMessage?.let { msg ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
                items(uiState.providers, key = { it.config.id }) { item ->
                    AiProviderCard(
                        item = item,
                        onEdit = { editingConfig = item.config },
                        onDelete = { onDeleteProvider(item.config.id) },
                        onSetDefault = { onSetDefault(item.config.id) },
                        onToggleEnabled = { enabled -> onToggleEnabled(item.config, enabled) },
                        onTestConnection = { onTestConnection(item.config) }
                    )
                }
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "می‌توانید هر تعداد مدل جدید (OpenAI، Google Gemini، Anthropic Claude یا سرویس‌های OpenAI-Compatible دیگر) اضافه و بین آن‌ها جابه‌جا شوید.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = { editingConfig = AiProvidersViewModel.templateForType(AiProviderType.CUSTOM) }
                            ) {
                                Text("افزودن سرویس / مدل جدید")
                            }
                        }
                    }
                }
        }
    }

    editingConfig?.let { initial ->
        AiProviderEditDialog(
            initial = initial,
            hasExistingKey = uiState.providers.find { it.config.id == initial.id }?.hasApiKeyStored == true,
            onDismiss = { editingConfig = null },
            onSave = { updated, plainKey ->
                editingConfig = null
                onSaveProvider(updated, plainKey)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiProviderCard(
    item: AiProviderItemUi,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSetDefault: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onTestConnection: () -> Unit
) {
    val cfg = item.config
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = cfg.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "${cfg.providerType.name} | ${cfg.modelId}",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Switch(checked = cfg.isEnabled, onCheckedChange = onToggleEnabled)
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (cfg.isDefault) {
                    StatusBadge(
                        text = "پیش‌فرض فعال",
                        backgroundColor = MatchMonitorColors.SuccessGreenBg,
                        contentColor = MatchMonitorColors.SuccessGreenText
                    )
                }
                StatusBadge(
                    text = if (item.hasApiKeyStored) "کلید در Keystore ذخیره شده" else "بدون کلید API",
                    backgroundColor = if (item.hasApiKeyStored) MaterialTheme.colorScheme.primaryContainer else MatchMonitorColors.WarningAmberBg,
                    contentColor = if (item.hasApiKeyStored) MaterialTheme.colorScheme.onPrimaryContainer else MatchMonitorColors.WarningAmberText
                )
            }

            KeyValueRow("Base URL:", cfg.baseUrl)
            KeyValueRow("Endpoint:", cfg.endpointPath)
            KeyValueRow(
                "Temp / MaxTokens / Timeout:",
                "${cfg.temperature} / ${cfg.maxTokens} / ${cfg.timeoutSeconds}s",
                tabular = true
            )

            item.lastTestResult?.let { res ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (res.isSuccess) MatchMonitorColors.SuccessGreenBg else MatchMonitorColors.WarningRedBg
                    )
                ) {
                    Text(
                        text = res.message,
                        style = MaterialTheme.typography.bodyMedium.merge(TabularNumberStyle),
                        color = if (res.isSuccess) MatchMonitorColors.SuccessGreenText else MatchMonitorColors.WarningRedText,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(onClick = onEdit) {
                    Text("ویرایش / کلید")
                }
                Button(onClick = onTestConnection, enabled = !item.isTesting) {
                    Text(if (item.isTesting) "در حال تست..." else "تست اتصال")
                }
                if (!cfg.isDefault) {
                    OutlinedButton(onClick = onSetDefault) {
                        Text("انتخاب پیش‌فرض")
                    }
                }
                OutlinedButton(onClick = onDelete) {
                    Text("حذف")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiProviderEditDialog(
    initial: AiProviderConfig,
    hasExistingKey: Boolean,
    onDismiss: () -> Unit,
    onSave: (AiProviderConfig, String?) -> Unit
) {
    var providerType by remember { mutableStateOf(initial.providerType) }
    var displayName by remember { mutableStateOf(initial.displayName) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var modelId by remember { mutableStateOf(initial.modelId) }
    var endpointPath by remember { mutableStateOf(initial.endpointPath) }
    var authHeaderName by remember { mutableStateOf(initial.authHeaderName) }
    var authScheme by remember { mutableStateOf(initial.authScheme) }
    var temperatureText by remember { mutableStateOf(initial.temperature.toString()) }
    var maxTokensText by remember { mutableStateOf(initial.maxTokens.toString()) }
    var timeoutSecondsText by remember { mutableStateOf(initial.timeoutSeconds.toString()) }
    var plainApiKey by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("پیکربندی سرویس هوش مصنوعی", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AiProviderType.entries.forEach { type ->
                        FilterChip(
                            selected = providerType == type,
                            onClick = {
                                providerType = type
                                val template = AiProvidersViewModel.templateForType(type)
                                if (displayName.isBlank() || displayName == initial.displayName) {
                                    displayName = template.displayName
                                    baseUrl = template.baseUrl
                                    modelId = template.modelId
                                    endpointPath = template.endpointPath
                                    authHeaderName = template.authHeaderName
                                    authScheme = template.authScheme
                                }
                            },
                            label = { Text(type.name) }
                        )
                    }
                }

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("نام نمایشی") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = modelId,
                    onValueChange = { modelId = it },
                    label = { Text("Model ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = endpointPath,
                    onValueChange = { endpointPath = it },
                    label = { Text("Endpoint Path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = authHeaderName,
                    onValueChange = { authHeaderName = it },
                    label = { Text("Auth Header (مثلاً Authorization یا x-api-key)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = authScheme,
                    onValueChange = { authScheme = it },
                    label = { Text("Auth Scheme (مثلاً Bearer یا خالی)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = plainApiKey,
                    onValueChange = { plainApiKey = it },
                    label = {
                        Text(
                            if (hasExistingKey) "کلید API جدید (خالی = حفظ کلید قبلی)"
                            else "کلید API (ذخیره در Keystore)"
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = temperatureText,
                        onValueChange = { temperatureText = it },
                        label = { Text("Temperature") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxTokensText,
                        onValueChange = { maxTokensText = it },
                        label = { Text("Max Tokens") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = timeoutSecondsText,
                    onValueChange = { timeoutSecondsText = it },
                    label = { Text("Timeout (ثانیه 5..300)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val temp = temperatureText.toDoubleOrNull()?.coerceIn(0.0, 2.0) ?: 0.1
                    val tokens = maxTokensText.toIntOrNull()?.coerceIn(64, 32768) ?: 2048
                    val timeoutSec = timeoutSecondsText.toIntOrNull()?.coerceIn(5, 300) ?: 45
                    onSave(
                        initial.copy(
                            providerType = providerType,
                            displayName = displayName.ifBlank { providerType.name },
                            baseUrl = baseUrl,
                            modelId = modelId,
                            endpointPath = endpointPath,
                            authHeaderName = authHeaderName,
                            authScheme = authScheme,
                            temperature = temp,
                            maxTokens = tokens,
                            timeoutSeconds = timeoutSec
                        ),
                        plainApiKey.takeIf { it.isNotBlank() }
                    )
                }
            ) {
                Text("ذخیره")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("انصراف")
            }
        }
    )
}
