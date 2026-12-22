package com.matchmonitor.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.matchmonitor.core.ai.adapter.AiAdapterRegistry
import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.AiProviderConfigRepository
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.ConnectionTestResult
import com.matchmonitor.core.model.SecretStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class AiProviderItemUi(
    val config: AiProviderConfig,
    val hasApiKeyStored: Boolean,
    val lastTestResult: ConnectionTestResult? = null,
    val isTesting: Boolean = false
)

data class AiProvidersUiState(
    val providers: List<AiProviderItemUi> = emptyList(),
    val statusMessage: String? = null
)

@HiltViewModel
class AiProvidersViewModel @Inject constructor(
    private val providerConfigRepository: AiProviderConfigRepository,
    private val secretStore: SecretStore,
    private val adapterRegistry: AiAdapterRegistry
) : ViewModel() {

    private val testingIdFlow = MutableStateFlow<String?>(null)
    private val testResultsFlow = MutableStateFlow<Map<String, ConnectionTestResult>>(emptyMap())
    private val secretRefreshTickFlow = MutableStateFlow(0)
    private val statusMessageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AiProvidersUiState> = combine(
        providerConfigRepository.observeProviders(),
        testingIdFlow,
        testResultsFlow,
        secretRefreshTickFlow,
        statusMessageFlow
    ) { providers, testingId, testResults, _, statusMsg ->
        val items = providers.map { cfg ->
            AiProviderItemUi(
                config = cfg,
                hasApiKeyStored = secretStore.hasSecret(cfg.apiKeyAlias),
                lastTestResult = testResults[cfg.id],
                isTesting = testingId == cfg.id
            )
        }
        AiProvidersUiState(
            providers = items,
            statusMessage = statusMsg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AiProvidersUiState()
    )

    fun saveProvider(config: AiProviderConfig, plainApiKey: String?) {
        viewModelScope.launch {
            val id = config.id.ifBlank { "custom-${UUID.randomUUID().toString().take(8)}" }
            val alias = config.apiKeyAlias.ifBlank { "ai_key_$id" }
            val sanitized = config.copy(
                id = id,
                displayName = config.displayName.trim(),
                baseUrl = config.baseUrl.trim(),
                modelId = config.modelId.trim(),
                endpointPath = config.endpointPath.trim(),
                authHeaderName = config.authHeaderName.trim(),
                authScheme = config.authScheme.trim(),
                apiKeyAlias = alias
            )
            providerConfigRepository.upsertProvider(sanitized, plainApiKey?.trim()?.takeIf { it.isNotEmpty() })
            secretRefreshTickFlow.value++
            statusMessageFlow.value = "تنظیمات ${sanitized.displayName} ذخیره شد."
        }
    }

    fun deleteProvider(id: String) {
        viewModelScope.launch {
            providerConfigRepository.deleteProvider(id)
            testResultsFlow.value = testResultsFlow.value - id
            secretRefreshTickFlow.value++
            statusMessageFlow.value = "ارائه‌دهنده حذف شد."
        }
    }

    fun setDefaultProvider(id: String) {
        viewModelScope.launch {
            providerConfigRepository.setDefaultProvider(id)
            statusMessageFlow.value = "مدل پیش‌فرض به‌روزرسانی شد."
        }
    }

    fun toggleEnabled(config: AiProviderConfig, enabled: Boolean) {
        viewModelScope.launch {
            providerConfigRepository.upsertProvider(config.copy(isEnabled = enabled), plainApiKey = null)
        }
    }

    fun testConnection(config: AiProviderConfig) {
        if (testingIdFlow.value != null) return
        viewModelScope.launch {
            testingIdFlow.value = config.id
            val apiKey = secretStore.getSecret(config.apiKeyAlias).orEmpty()
            val result = runCatching {
                adapterRegistry.get(config.providerType).testConnection(config, apiKey)
            }.getOrElse { error ->
                ConnectionTestResult(
                    isSuccess = false,
                    message = "خطا در تست اتصال: ${error.message ?: "نامشخص"}",
                    modelTested = config.modelId
                )
            }
            testResultsFlow.value = testResultsFlow.value + (config.id to result)
            testingIdFlow.value = null
            statusMessageFlow.value = result.message
        }
    }

    fun clearStatusMessage() {
        statusMessageFlow.value = null
    }

    companion object {
        fun templateForType(type: AiProviderType): AiProviderConfig {
            val id = "${type.name.lowercase()}-${UUID.randomUUID().toString().take(6)}"
            return when (type) {
                AiProviderType.OPENAI -> AiProviderConfig(
                    id = id,
                    providerType = AiProviderType.OPENAI,
                    displayName = "OpenAI",
                    baseUrl = "https://api.openai.com",
                    modelId = "gpt-4o-mini",
                    endpointPath = "v1/chat/completions",
                    authHeaderName = "Authorization",
                    authScheme = "Bearer",
                    isEnabled = true,
                    apiKeyAlias = "ai_key_$id"
                )
                AiProviderType.GEMINI -> AiProviderConfig(
                    id = id,
                    providerType = AiProviderType.GEMINI,
                    displayName = "Google Gemini",
                    baseUrl = "https://generativelanguage.googleapis.com",
                    modelId = "gemini-2.5-flash",
                    endpointPath = "v1beta/models/{modelId}:generateContent",
                    authHeaderName = "x-goog-api-key",
                    authScheme = "",
                    isEnabled = true,
                    apiKeyAlias = "ai_key_$id"
                )
                AiProviderType.CLAUDE -> AiProviderConfig(
                    id = id,
                    providerType = AiProviderType.CLAUDE,
                    displayName = "Anthropic Claude",
                    baseUrl = "https://api.anthropic.com",
                    modelId = "claude-sonnet-4-20250514",
                    endpointPath = "v1/messages",
                    authHeaderName = "x-api-key",
                    authScheme = "",
                    isEnabled = true,
                    apiKeyAlias = "ai_key_$id"
                )
                AiProviderType.CUSTOM -> AiProviderConfig(
                    id = id,
                    providerType = AiProviderType.CUSTOM,
                    displayName = "سرویس OpenAI-Compatible",
                    baseUrl = "https://kayaai.ir/api/v1",
                    modelId = "",
                    endpointPath = "v1/chat/completions",
                    authHeaderName = "Authorization",
                    authScheme = "Bearer",
                    temperature = 0.1,
                    maxTokens = 4096,
                    timeoutSeconds = 60,
                    isEnabled = true,
                    apiKeyAlias = "ai_key_$id"
                )
            }
        }
    }
}
