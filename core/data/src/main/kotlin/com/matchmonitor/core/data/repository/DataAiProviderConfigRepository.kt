package com.matchmonitor.core.data.repository

import com.matchmonitor.core.data.local.MatchMonitorDatabase
import com.matchmonitor.core.data.local.mapper.toDomain
import com.matchmonitor.core.data.local.mapper.toEntity
import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.AiProviderConfigRepository
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.SecretStore
import dagger.Lazy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DataAiProviderConfigRepository @Inject constructor(
    private val databaseLazy: Lazy<MatchMonitorDatabase>,
    private val secretStore: SecretStore
) : AiProviderConfigRepository {

    private val seedMutex = Mutex()
    @Volatile
    private var seeded = false

    private fun dao() = databaseLazy.get().aiProviderConfigDao()

    override fun observeProviders(): Flow<List<AiProviderConfig>> = flow {
        ensureSeeded()
        emitAll(dao().observeAll().map { entities -> entities.map { it.toDomain() } })
    }

    override suspend fun getProviders(): List<AiProviderConfig> {
        ensureSeeded()
        return dao().getAll().map { it.toDomain() }
    }

    override suspend fun getDefaultActiveProvider(): AiProviderConfig? {
        ensureSeeded()
        return dao().getDefaultActive()?.toDomain()
    }

    override suspend fun upsertProvider(config: AiProviderConfig, plainApiKey: String?) {
        ensureSeeded()
        val effectiveAlias = config.apiKeyAlias.ifBlank { "ai_key_${config.id}" }
        val sanitized = config.copy(apiKeyAlias = effectiveAlias)
        if (!plainApiKey.isNullOrBlank()) {
            secretStore.saveSecret(effectiveAlias, plainApiKey)
        }
        dao().upsertWithDefaultHandling(sanitized.toEntity())
    }

    override suspend fun deleteProvider(id: String) {
        ensureSeeded()
        val existing = dao().getById(id)
        if (existing != null && existing.apiKeyAlias.isNotBlank()) {
            secretStore.deleteSecret(existing.apiKeyAlias)
        }
        dao().deleteById(id)
    }

    override suspend fun setDefaultProvider(id: String) {
        ensureSeeded()
        dao().setDefault(id)
    }

    private suspend fun ensureSeeded() {
        if (seeded) return
        seedMutex.withLock {
            if (seeded) return
            val dao = dao()
            if (dao.count() == 0) {
                dao.insertAllIgnore(defaultTemplates().map { it.toEntity() })
            }
            seeded = true
        }
    }

    companion object {
        fun defaultTemplates(): List<AiProviderConfig> = listOf(
            AiProviderConfig(
                id = "openai-default",
                providerType = AiProviderType.OPENAI,
                displayName = "OpenAI",
                baseUrl = "https://api.openai.com",
                modelId = "gpt-4o-mini",
                endpointPath = "v1/chat/completions",
                authHeaderName = "Authorization",
                authScheme = "Bearer",
                customHeaders = emptyMap(),
                temperature = 0.1,
                maxTokens = 2048,
                timeoutSeconds = 45,
                isEnabled = false,
                isDefault = false,
                apiKeyAlias = "ai_key_openai-default"
            ),
            AiProviderConfig(
                id = "gemini-default",
                providerType = AiProviderType.GEMINI,
                displayName = "Google Gemini",
                baseUrl = "https://generativelanguage.googleapis.com",
                modelId = "gemini-2.5-flash",
                endpointPath = "v1beta/models/{modelId}:generateContent",
                authHeaderName = "x-goog-api-key",
                authScheme = "",
                customHeaders = emptyMap(),
                temperature = 0.1,
                maxTokens = 2048,
                timeoutSeconds = 45,
                isEnabled = false,
                isDefault = false,
                apiKeyAlias = "ai_key_gemini-default"
            ),
            AiProviderConfig(
                id = "claude-default",
                providerType = AiProviderType.CLAUDE,
                displayName = "Anthropic Claude",
                baseUrl = "https://api.anthropic.com",
                modelId = "claude-sonnet-4-20250514",
                endpointPath = "v1/messages",
                authHeaderName = "x-api-key",
                authScheme = "",
                customHeaders = emptyMap(),
                temperature = 0.1,
                maxTokens = 2048,
                timeoutSeconds = 45,
                isEnabled = false,
                isDefault = false,
                apiKeyAlias = "ai_key_claude-default"
            )
        )
    }
}
