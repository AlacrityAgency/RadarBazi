package com.matchmonitor.core.ai.network

import kotlinx.serialization.json.Json

object AiJsonProvider {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        isLenient = true
    }
}
