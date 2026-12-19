package com.matchmonitor.core.ai.network

import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.AiProviderType

object AiUrlBuilder {

    fun defaultEndpointPath(providerType: AiProviderType): String = when (providerType) {
        AiProviderType.OPENAI -> "v1/chat/completions"
        AiProviderType.GEMINI -> "v1beta/models/{modelId}:generateContent"
        AiProviderType.CLAUDE -> "v1/messages"
        AiProviderType.CUSTOM -> ""
    }

    fun buildUrl(config: AiProviderConfig): String {
        val rawEndpoint = config.endpointPath.trim().ifBlank {
            defaultEndpointPath(config.providerType)
        }
        return buildUrl(
            baseUrl = config.baseUrl,
            endpointPath = rawEndpoint,
            modelId = config.modelId
        )
    }

    fun buildUrl(
        baseUrl: String,
        endpointPath: String,
        modelId: String
    ): String {
        val cleanModel = modelId.trim()
        val resolvedEndpoint = substituteModelId(endpointPath.trim(), cleanModel)
        if (resolvedEndpoint.startsWith("http://", ignoreCase = true) ||
            resolvedEndpoint.startsWith("https://", ignoreCase = true)
        ) {
            return resolvedEndpoint
        }

        val resolvedBase = substituteModelId(baseUrl.trim(), cleanModel).trimEnd('/')
        var cleanPath = resolvedEndpoint.trimStart('/')

        if (cleanPath.isEmpty()) {
            return resolvedBase
        }

        // Deduplicate overlapping /v1beta or /v1 prefix between baseUrl and endpointPath
        val baseLower = resolvedBase.lowercase()
        val pathLower = cleanPath.lowercase()
        when {
            baseLower.endsWith("/v1beta") && (pathLower == "v1beta" || pathLower.startsWith("v1beta/")) -> {
                cleanPath = cleanPath.removePrefix("v1beta").removePrefix("V1BETA").trimStart('/')
            }
            baseLower.endsWith("/v1") && (pathLower == "v1" || pathLower.startsWith("v1/")) -> {
                cleanPath = cleanPath.removePrefix("v1").removePrefix("V1").trimStart('/')
            }
        }

        return if (cleanPath.isEmpty()) {
            resolvedBase
        } else {
            "$resolvedBase/$cleanPath"
        }
    }

    private fun substituteModelId(template: String, modelId: String): String {
        if (!template.contains("{modelId}") && !template.contains("{model}")) return template
        val normalizedModel = if (
            (template.contains("models/{modelId}", ignoreCase = true) ||
                template.contains("models/{model}", ignoreCase = true)) &&
            modelId.startsWith("models/", ignoreCase = true)
        ) {
            modelId.substringAfter('/')
        } else {
            modelId
        }
        return template
            .replace("{modelId}", normalizedModel)
            .replace("{model}", normalizedModel)
    }
}
