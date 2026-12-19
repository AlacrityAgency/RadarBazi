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
class GeminiAdapter @Inject constructor(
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

    override val providerType: AiProviderType = AiProviderType.GEMINI

    override suspend fun complete(
        config: AiProviderConfig,
        apiKey: String,
        request: AiCompletionRequest
    ): AiCompletionResult {
        AiAdapterSupport.validateUrlAndConfig(config, apiKey, requireApiKey = true)?.let { err ->
            return AiCompletionResult(
                isSuccess = false,
                providerName = config.displayName,
                modelUsed = config.modelId,
                errorMessage = err
            )
        }

        val headers = AiAdapterSupport.buildHeaders(
            customHeaders = config.customHeaders,
            protocolHeaders = mapOf("x-goog-api-key" to apiKey.trim())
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
            extractContent = AiAdapterSupport::extractGeminiText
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
    ): JsonObject = buildJsonObject {
        if (request.systemPrompt.isNotBlank()) {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject {
                        put("text", request.systemPrompt)
                    })
                })
            })
        }

        put("contents", buildJsonArray {
            var added = 0
            for (msg in request.messages) {
                val role = when (msg.role) {
                    ChatRole.USER -> "user"
                    ChatRole.ASSISTANT -> "model"
                    ChatRole.SYSTEM_ERROR -> continue
                }
                add(buildJsonObject {
                    put("role", role)
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", msg.content)
                        })
                    })
                })
                added++
            }
            if (added == 0) {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", "OK") })
                    })
                })
            }
        })

        put("generationConfig", buildJsonObject {
            put("temperature", JsonPrimitive(request.temperatureOverride ?: config.temperature))
            put("maxOutputTokens", JsonPrimitive(request.maxTokensOverride ?: config.maxTokens))
        })
    }
}
