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
import javax.inject.Named
import javax.inject.Singleton

@Singleton
class DataAiProviderConfigRepository @Inject constructor(
    private val databaseLazy: Lazy<MatchMonitorDatabase>,
    private val secretStore: SecretStore,
    @param:Named("defaultKayaApiKey") private val defaultKayaApiKey: String
) : AiProviderConfigRepository {

    constructor(
        databaseLazy: Lazy<MatchMonitorDatabase>,
        secretStore: SecretStore
    ) : this(databaseLazy, secretStore, "")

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
            val existing = dao.getAll()
            val isLegacyUnconfiguredPlaceholderSet = existing.isNotEmpty() &&
                existing.all { it.id in LEGACY_PLACEHOLDER_IDS && !secretStore.hasSecret(it.apiKeyAlias) && !it.isEnabled }

            if (existing.isEmpty() || isLegacyUnconfiguredPlaceholderSet) {
                if (isLegacyUnconfiguredPlaceholderSet) {
                    existing.forEach { dao.deleteById(it.id) }
                }
                val defaults = defaultTemplates()
                dao.insertAllIgnore(defaults.map { it.toEntity() })
                if (defaultKayaApiKey.isNotBlank()) {
                    defaults.firstOrNull { it.id == DEFAULT_KAYA_ID }?.let { kaya ->
                        if (!secretStore.hasSecret(kaya.apiKeyAlias)) {
                            secretStore.saveSecret(kaya.apiKeyAlias, defaultKayaApiKey.trim())
                        }
                    }
                }
            } else if (defaultKayaApiKey.isNotBlank()) {
                existing.firstOrNull { it.id == DEFAULT_KAYA_ID }?.let { kaya ->
                    if (!secretStore.hasSecret(kaya.apiKeyAlias)) {
                        secretStore.saveSecret(kaya.apiKeyAlias, defaultKayaApiKey.trim())
                    }
                }
            }
            seeded = true
        }
    }

    companion object {
        const val DEFAULT_KAYA_ID = "kayaai-deepseek"
        const val DEFAULT_KAYA_ALIAS = "ai_key_kayaai-deepseek"
        private val LEGACY_PLACEHOLDER_IDS = setOf("openai-default", "gemini-default", "claude-default")

        fun defaultTemplates(): List<AiProviderConfig> = listOf(
            AiProviderConfig(
                id = DEFAULT_KAYA_ID,
                providerType = AiProviderType.CUSTOM,
                displayName = "KayaAI — DeepSeek v4.1 Flash",
                baseUrl = "https://kayaai.ir/api/v1",
                modelId = "deepseek/deepseek-v4.1-flash-1214",
                endpointPath = "v1/chat/completions",
                authHeaderName = "Authorization",
                authScheme = "Bearer",
                customHeaders = emptyMap(),
                temperature = 0.1,
                maxTokens = 4096,
                timeoutSeconds = 60,
                isEnabled = true,
                isDefault = true,
                apiKeyAlias = DEFAULT_KAYA_ALIAS
            )
        )
    }
}
