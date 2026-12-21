package com.matchmonitor.core.ai.adapter

import com.matchmonitor.core.ai.network.AiJsonProvider
import com.matchmonitor.core.ai.network.AiRetrofitApi
import com.matchmonitor.core.ai.network.AiUrlBuilder
import com.matchmonitor.core.model.AiCompletionRequest
import com.matchmonitor.core.model.AiCompletionResult
import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.ConnectionTestResult
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

internal object AiAdapterSupport {

    fun validateUrlAndConfig(
        config: AiProviderConfig,
        apiKey: String,
        requireApiKey: Boolean = true
    ): String? {
        if (config.baseUrl.isBlank()) {
            return "آدرس Base URL خالی است"
        }
        if (requireApiKey && apiKey.isBlank()) {
            return "کلید API وارد نشده است"
        }
        if (config.modelId.isBlank()) {
            return "شناسه مدل (Model ID) وارد نشده است"
        }
        return null
    }

    fun buildHeaders(
        customHeaders: Map<String, String>,
        protocolHeaders: Map<String, String>
    ): Map<String, String> {
        val merged = linkedMapOf<String, String>()
        merged["Accept"] = "application/json"
        customHeaders.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                merged[k.trim()] = v.trim()
            }
        }
        protocolHeaders.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                merged[k.trim()] = v.trim()
            }
        }
        return merged
    }

    suspend fun executePost(
        api: AiRetrofitApi,
        okHttpClient: OkHttpClient,
        retrofit: Retrofit,
        config: AiProviderConfig,
        apiKey: String,
        headers: Map<String, String>,
        payload: JsonElement,
        extractContent: (JsonElement) -> String?
    ): AiCompletionResult {
        val startNs = System.nanoTime()
        return try {
            val url = AiUrlBuilder.buildUrl(config).trim()
            if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                return AiCompletionResult(
                    isSuccess = false,
                    providerName = config.displayName,
                    modelUsed = config.modelId,
                    errorMessage = "آدرس Base URL باید با https:// یا http:// شروع شود."
                )
            }
            if (url.any { it.isWhitespace() }) {
                return AiCompletionResult(
                    isSuccess = false,
                    providerName = config.displayName,
                    modelUsed = config.modelId,
                    errorMessage = "آدرس Base URL یا Endpoint دارای فاصله نامعتبر است."
                )
            }
            // Strip any accidental control chars / newlines from header values so OkHttp never throws IllegalArgumentException
            val sanitizedHeaders = headers.entries.associate { (k, v) ->
                k.trim() to v.replace("\r", "").replace("\n", "").trim()
            }
            val timeoutSeconds = config.timeoutSeconds.toLong().coerceAtLeast(5L)
            val timeoutMs = timeoutSeconds * 1000L
            val effectiveApi = if (
                okHttpClient.callTimeoutMillis.toLong() == timeoutMs &&
                okHttpClient.readTimeoutMillis.toLong() == timeoutMs
            ) {
                api
            } else {
                val perRequestClient = okHttpClient.newBuilder()
                    .callTimeout(timeoutSeconds, TimeUnit.SECONDS)
                    .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
                    .build()
                retrofit.newBuilder()
                    .client(perRequestClient)
                    .build()
                    .create(AiRetrofitApi::class.java)
            }
            val response: Response<ResponseBody> = effectiveApi.postJson(
                fullUrl = url,
                headers = sanitizedHeaders,
                body = payload
            )
            val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            val statusCode = response.code()
            if (!response.isSuccessful) {
                val errBody = response.errorBody()?.string().orEmpty()
                val parsedErr = extractErrorMessage(errBody) ?: response.message().ifBlank { "HTTP $statusCode" }
                return AiCompletionResult(
                    isSuccess = false,
                    providerName = config.displayName,
                    modelUsed = config.modelId,
                    latencyMs = latencyMs,
                    httpStatusCode = statusCode,
                    errorMessage = redactSecret("خطای سرویس (${statusCode}): $parsedErr", apiKey)
                )
            }

            val rawBody = response.body()?.string().orEmpty()
            if (rawBody.isBlank()) {
                return AiCompletionResult(
                    isSuccess = false,
                    providerName = config.displayName,
                    modelUsed = config.modelId,
                    latencyMs = latencyMs,
                    httpStatusCode = statusCode,
                    errorMessage = "پاسخ خالی از سرویس‌دهنده دریافت شد"
                )
            }

            val rootJson = AiJsonProvider.json.parseToJsonElement(rawBody)
            val text = extractContent(rootJson)?.trim().orEmpty()
            if (text.isBlank()) {
                return AiCompletionResult(
                    isSuccess = false,
                    providerName = config.displayName,
                    modelUsed = config.modelId,
                    latencyMs = latencyMs,
                    httpStatusCode = statusCode,
                    errorMessage = "متن پاسخ در خروجی JSON یافت نشد"
                )
            }

            AiCompletionResult(
                isSuccess = true,
                content = text,
                modelUsed = extractModelFromResponse(rootJson) ?: config.modelId,
                providerName = config.displayName,
                latencyMs = latencyMs,
                httpStatusCode = statusCode
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            val msg = t.message?.take(240) ?: t::class.simpleName ?: "Unknown error"
            AiCompletionResult(
                isSuccess = false,
                providerName = config.displayName,
                modelUsed = config.modelId,
                latencyMs = latencyMs,
                errorMessage = redactSecret("خطا در ارتباط با سرویس هوش مصنوعی: $msg", apiKey)
            )
        }
    }

    fun minimalProbeRequest(): AiCompletionRequest = AiCompletionRequest(
        systemPrompt = "Reply briefly with OK.",
        messages = listOf(
            com.matchmonitor.core.model.AiMessage(
                role = com.matchmonitor.core.model.ChatRole.USER,
                content = "OK"
            )
        ),
        temperatureOverride = 0.0,
        maxTokensOverride = 256
    )

    fun toConnectionTestResult(config: AiProviderConfig, result: AiCompletionResult): ConnectionTestResult =
        if (result.isSuccess) {
            ConnectionTestResult(
                isSuccess = true,
                message = "اتصال موفق با مدل ${result.modelUsed ?: config.modelId} (${result.latencyMs} میلی‌ثانیه)",
                latencyMs = result.latencyMs,
                httpStatusCode = result.httpStatusCode,
                modelTested = result.modelUsed ?: config.modelId
            )
        } else {
            ConnectionTestResult(
                isSuccess = false,
                message = result.errorMessage ?: "اتصال ناموفق",
                latencyMs = result.latencyMs,
                httpStatusCode = result.httpStatusCode,
                modelTested = config.modelId
            )
        }

    fun redactSecret(text: String, secret: String): String {
        if (secret.isBlank() || secret.length < 4) return text
        return text.replace(secret, "***")
    }

    fun extractOpenAiText(root: JsonElement): String? {
        val obj = root as? JsonObject ?: return null
        val choices = obj["choices"] as? JsonArray ?: return null
        val first = choices.firstOrNull() as? JsonObject ?: return null
        val message = first["message"] as? JsonObject
        if (message != null) {
            val contentEl = message["content"]
            when (contentEl) {
                is JsonPrimitive -> {
                    val str = contentEl.contentOrNull
                    if (!str.isNullOrBlank()) return str
                }
                is JsonArray -> {
                    val joined = contentEl.mapNotNull { part ->
                        (part as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                    }.joinToString("")
                    if (joined.isNotBlank()) return joined
                }
                else -> Unit
            }
        }
        return first["text"]?.jsonPrimitive?.contentOrNull
    }

    fun extractGeminiText(root: JsonElement): String? {
        val obj = root as? JsonObject ?: return null
        val candidates = obj["candidates"] as? JsonArray ?: return null
        val firstCandidate = candidates.firstOrNull() as? JsonObject ?: return null
        val content = firstCandidate["content"] as? JsonObject ?: return null
        val parts = content["parts"] as? JsonArray ?: return null
        val texts = parts.mapNotNull { part ->
            (part as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
        }
        return texts.joinToString("").ifBlank { null }
    }

    fun extractClaudeText(root: JsonElement): String? {
        val obj = root as? JsonObject ?: return null
        val contentArr = obj["content"] as? JsonArray ?: return null
        val texts = contentArr.mapNotNull { item ->
            val itemObj = item as? JsonObject ?: return@mapNotNull null
            val type = itemObj["type"]?.jsonPrimitive?.contentOrNull
            if (type == null || type == "text") {
                itemObj["text"]?.jsonPrimitive?.contentOrNull
            } else {
                null
            }
        }
        return texts.joinToString("").ifBlank { null }
    }

    fun extractGenericText(root: JsonElement): String? {
        extractOpenAiText(root)?.let { return it }
        extractClaudeText(root)?.let { return it }
        extractGeminiText(root)?.let { return it }

        val obj = root as? JsonObject ?: return null
        for (key in listOf("output_text", "text", "response", "message", "answer", "content")) {
            val el = obj[key]
            if (el is JsonPrimitive && !el.contentOrNull.isNullOrBlank()) {
                return el.contentOrNull
            }
            if (el is JsonObject) {
                val nested = el["text"]?.jsonPrimitive?.contentOrNull
                    ?: el["content"]?.jsonPrimitive?.contentOrNull
                if (!nested.isNullOrBlank()) return nested
            }
        }
        return null
    }

    private fun extractModelFromResponse(root: JsonElement): String? {
        val obj = root as? JsonObject ?: return null
        return obj["model"]?.jsonPrimitive?.contentOrNull
            ?: obj["modelVersion"]?.jsonPrimitive?.contentOrNull
    }

    private fun extractErrorMessage(rawError: String): String? {
        if (rawError.isBlank()) return null
        return try {
            val el = AiJsonProvider.json.parseToJsonElement(rawError) as? JsonObject
            val errObj = el?.get("error") as? JsonObject
            errObj?.get("message")?.jsonPrimitive?.contentOrNull
                ?: el?.get("message")?.jsonPrimitive?.contentOrNull
                ?: el?.get("detail")?.jsonPrimitive?.contentOrNull
                ?: rawError.take(200)
        } catch (_: Throwable) {
            rawError.take(200)
        }
    }
}
