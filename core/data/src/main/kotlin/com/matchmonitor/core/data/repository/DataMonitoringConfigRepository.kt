package com.matchmonitor.core.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.matchmonitor.core.data.util.DataSerialization
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.MonitoringConfigRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DataMonitoringConfigRepository @Inject constructor(
    @ApplicationContext context: Context
) : MonitoringConfigRepository {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val configFlow = MutableStateFlow(readConfig())

    override fun observeConfig(): Flow<MonitoringConfig> = configFlow.asStateFlow()

    override suspend fun getConfig(): MonitoringConfig = configFlow.value

    override suspend fun updateConfig(config: MonitoringConfig) {
        val sanitized = config.copy(
            targetPackages = config.targetPackages.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
            allowedBrowserDomains = config.allowedBrowserDomains
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .toSet(),
            debounceMs = config.debounceMs.coerceIn(50L, 5000L)
        )
        val encoded = DataSerialization.json.encodeToString(MonitoringConfig.serializer(), sanitized)
        prefs.edit().putString(KEY_CONFIG_JSON, encoded).apply()
        configFlow.value = sanitized
    }

    private fun readConfig(): MonitoringConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null) ?: return MonitoringConfig()
        return runCatching {
            DataSerialization.json.decodeFromString(MonitoringConfig.serializer(), raw)
        }.getOrElse { MonitoringConfig() }
    }

    companion object {
        private const val PREFS_NAME = "match_monitor_monitoring_config"
        private const val KEY_CONFIG_JSON = "monitoring_config_json"
    }
}
