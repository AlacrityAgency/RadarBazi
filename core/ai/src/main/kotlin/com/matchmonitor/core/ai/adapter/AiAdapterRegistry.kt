package com.matchmonitor.core.ai.adapter

import com.matchmonitor.core.model.AiProviderAdapter
import com.matchmonitor.core.model.AiProviderType
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AiAdapterRegistry @Inject constructor(
    private val adapters: Map<AiProviderType, @JvmSuppressWildcards AiProviderAdapter>
) {
    fun get(providerType: AiProviderType): AiProviderAdapter =
        adapters[providerType]
            ?: throw IllegalStateException("No AiProviderAdapter registered for $providerType")

    fun all(): Map<AiProviderType, AiProviderAdapter> = adapters
}
