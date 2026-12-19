package com.matchmonitor.core.ai.network

import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.AiProviderType
import org.junit.Assert.assertEquals
import org.junit.Test

class AiUrlBuilderTest {

    @Test
    fun `deduplicates overlapping v1 prefix and normalizes slashes`() {
        val url = AiUrlBuilder.buildUrl(
            baseUrl = "https://api.openai.com/v1/",
            endpointPath = "/v1/chat/completions",
            modelId = "gpt-4o-mini"
        )
        assertEquals("https://api.openai.com/v1/chat/completions", url)
    }

    @Test
    fun `substitutes modelId and deduplicates v1beta for Gemini`() {
        val config = AiProviderConfig(
            id = "gem",
            providerType = AiProviderType.GEMINI,
            displayName = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/",
            modelId = "gemini-2.5-flash",
            endpointPath = "v1beta/models/{modelId}:generateContent",
            authHeaderName = "x-goog-api-key",
            authScheme = "",
            apiKeyAlias = "gem_key"
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            AiUrlBuilder.buildUrl(config)
        )
    }

    @Test
    fun `strips duplicate models prefix when modelId already starts with models slash`() {
        val url = AiUrlBuilder.buildUrl(
            baseUrl = "https://generativelanguage.googleapis.com",
            endpointPath = "v1beta/models/{modelId}:generateContent",
            modelId = "models/gemini-2.5-pro"
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-pro:generateContent",
            url
        )
    }

    @Test
    fun `uses default endpoint paths when endpointPath is blank`() {
        val claudeConfig = AiProviderConfig(
            id = "cl",
            providerType = AiProviderType.CLAUDE,
            displayName = "Claude",
            baseUrl = "https://api.anthropic.com/",
            modelId = "claude-sonnet-4-20250514",
            endpointPath = "",
            authHeaderName = "x-api-key",
            authScheme = "",
            apiKeyAlias = "cl_key"
        )
        assertEquals("https://api.anthropic.com/v1/messages", AiUrlBuilder.buildUrl(claudeConfig))
    }

    @Test
    fun `returns full endpointPath directly when it is already an absolute URL`() {
        val url = AiUrlBuilder.buildUrl(
            baseUrl = "https://ignored.example.com",
            endpointPath = "http://127.0.0.1:11434/api/{modelId}/chat",
            modelId = "llama3"
        )
        assertEquals("http://127.0.0.1:11434/api/llama3/chat", url)
    }
}
