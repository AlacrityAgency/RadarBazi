package com.matchmonitor.core.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.matchmonitor.core.data.util.DataSerialization
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RetentionPreferences @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val stateFlow = MutableStateFlow(readConfig())

    fun observe(): Flow<RetentionConfig> = stateFlow.asStateFlow()

    fun get(): RetentionConfig = stateFlow.value

    fun update(config: RetentionConfig) {
        val sanitized = config.copy(
            archiveRetentionDays = config.archiveRetentionDays.coerceIn(1, 365),
            liveMaxObservations = config.liveMaxObservations.coerceAtLeast(1),
            liveMaxMatches = config.liveMaxMatches.coerceAtLeast(1),
            liveMaxChatMessages = config.liveMaxChatMessages.coerceAtLeast(1)
        )
        val encoded = DataSerialization.json.encodeToString(RetentionConfig.serializer(), sanitized)
        prefs.edit().putString(KEY_RETENTION_CONFIG, encoded).apply()
        stateFlow.value = sanitized
    }

    fun setMode(mode: RetentionMode) {
        update(stateFlow.value.copy(mode = mode))
    }

    private fun readConfig(): RetentionConfig {
        val raw = prefs.getString(KEY_RETENTION_CONFIG, null) ?: return RetentionConfig()
        return runCatching {
            DataSerialization.json.decodeFromString(RetentionConfig.serializer(), raw)
        }.getOrElse { RetentionConfig() }
    }

    companion object {
        private const val PREFS_NAME = "match_monitor_retention_prefs"
        private const val KEY_RETENTION_CONFIG = "retention_config_json"
    }
}
