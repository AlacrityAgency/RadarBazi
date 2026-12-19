package com.matchmonitor.core.ai.adapter

import com.matchmonitor.core.ai.network.AiJsonProvider
import com.matchmonitor.core.ai.network.AiNetworkModule
import com.matchmonitor.core.ai.network.AiOkHttpClient
import com.matchmonitor.core.ai.network.AiRetrofit
import com.matchmonitor.core.ai.network.AiRetrofitApi
import com.matchmonitor.core.model.AiCompletionRequest
import com.matchmonitor.core.model.AiCompletionResult
import com.matchmonitor.core.model.AiProviderAdapter
import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.ChatRole
import com.matchmonitor.core.model.ConnectionTestResult
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CustomEndpointAdapter @Inject constructor(
    private val api: AiRetrofitApi,
    @param:AiOkHttpClient private val okHttpClient: OkHttpClient,
    @param:AiRetrofit private val retrofit: Retrofit
) : AiProviderAdapter {

    constructor(
        api: AiRetrofitApi,
        okHttpClient: OkHttpClient = AiNetworkModule.provideAiOkHttpClient()
    ) : this(
        api = api,
        okHttpClient = okHttpClient,
        retrofit = AiNetworkModule.provideAiRetrofit(okHttpClient, AiJsonProvider.json)
    )

    override val providerType: AiProviderType = AiProviderType.CUSTOM

    override suspend fun complete(
        config: AiProviderConfig,
        apiKey: String,
        request: AiCompletionRequest
    ): AiCompletionResult {
        val requireKey = config.authHeaderName.isNotBlank()
        AiAdapterSupport.validateUrlAndConfig(config, apiKey, requireApiKey = requireKey)?.let { err ->
            return AiCompletionResult(
                isSuccess = false,
                providerName = config.displayName,
                modelUsed = config.modelId,
                errorMessage = err
            )
        }

        val authHeaders = buildMap {
            val headerName = config.authHeaderName.trim()
            if (headerName.isNotBlank() && apiKey.isNotBlank()) {
                val scheme = config.authScheme.trim()
                val headerValue = if (scheme.isNotBlank()) "$scheme ${apiKey.trim()}" else apiKey.trim()
                put(headerName, headerValue)
            }
        }
        val headers = AiAdapterSupport.buildHeaders(
            customHeaders = config.customHeaders,
            protocolHeaders = authHeaders
        )
        val payload = buildPayload(config, request)
        return AiAdapterSupport.executePost(
            api = api,
            okHttpClient = okHttpClient,
            retrofit = retrofit,
            config = config,
            apiKey = apiKey,
            headers = headers,
            payload = payload,
            extractContent = AiAdapterSupport::extractGenericText
        )
    }

    override suspend fun testConnection(
        config: AiProviderConfig,
        apiKey: String
    ): ConnectionTestResult {
        val result = complete(config, apiKey, AiAdapterSupport.minimalProbeRequest())
        return AiAdapterSupport.toConnectionTestResult(config, result)
    }

    private fun buildPayload(
        config: AiProviderConfig,
        request: AiCompletionRequest
    ): JsonObject {
        val messagesArray = buildJsonArray {
            if (request.systemPrompt.isNotBlank()) {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", request.systemPrompt)
                })
            }
            var addedNonSystem = 0
            for (msg in request.messages) {
                val role = when (msg.role) {
                    ChatRole.USER -> "user"
                    ChatRole.ASSISTANT -> "assistant"
                    ChatRole.SYSTEM_ERROR -> continue
                }
                add(buildJsonObject {
                    put("role", role)
                    put("content", msg.content)
                })
                addedNonSystem++
            }
            if (addedNonSystem == 0 && request.systemPrompt.isBlank()) {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "OK")
                })
            }
        }

        return buildJsonObject {
            put("model", config.modelId.trim())
            put("messages", messagesArray)
            put("temperature", JsonPrimitive(request.temperatureOverride ?: config.temperature))
            put("max_tokens", JsonPrimitive(request.maxTokensOverride ?: config.maxTokens))
        }
    }
}
