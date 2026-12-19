package com.matchmonitor.core.data.util

import kotlinx.serialization.json.Json

internal object DataSerialization {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
}
