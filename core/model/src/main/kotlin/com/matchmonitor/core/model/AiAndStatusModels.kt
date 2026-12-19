package com.matchmonitor.core.model

import kotlinx.serialization.Serializable

@Serializable
data class AiMessage(
    val role: ChatRole,
    val content: String
)

@Serializable
data class AiCompletionRequest(
    val systemPrompt: String,
    val messages: List<AiMessage>,
    val temperatureOverride: Double? = null,
    val maxTokensOverride: Int? = null
)

@Serializable
data class AiCompletionResult(
    val isSuccess: Boolean,
    val content: String = "",
    val modelUsed: String? = null,
    val providerName: String? = null,
    val latencyMs: Long = 0L,
    val errorMessage: String? = null,
    val httpStatusCode: Int? = null
)

@Serializable
data class ConnectionTestResult(
    val isSuccess: Boolean,
    val message: String,
    val latencyMs: Long = 0L,
    val httpStatusCode: Int? = null,
    val modelTested: String? = null
)

@Serializable
data class ChatbotAnswer(
    val content: String,
    val providerUsed: String? = null,
    val isLocalFallback: Boolean = false,
    val analyzedMatchCount: Int = 0,
    val batchCount: Int = 0,
    val errorMessage: String? = null
)

@Serializable
data class MonitoringStatusSnapshot(
    val isServiceRunning: Boolean = false,
    val isCapturing: Boolean = false,
    val isAccessibilityConnected: Boolean = false,
    val isOcrConsentGranted: Boolean = false,
    val activeMatch: MatchRecord? = null,
    val lastExtractionError: String? = null,
    val lastObservedWallMs: Long? = null
)
