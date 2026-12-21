package com.matchmonitor.app.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.matchmonitor.app.util.MatchDataExporter
import com.matchmonitor.core.data.worker.ArchiveCleanupScheduler
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RetentionSettingsUiState(
    val config: RetentionConfig = RetentionConfig(),
    val statusMessage: String? = null,
    val isBusy: Boolean = false
)

@HiltViewModel
class RetentionSettingsViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val archiveCleanupScheduler: ArchiveCleanupScheduler,
    @param:ApplicationContext private val context: Context
) : ViewModel() {

    private val statusMessageFlow = MutableStateFlow<String?>(null)
    private val isBusyFlow = MutableStateFlow(false)

    val uiState: StateFlow<RetentionSettingsUiState> = combine(
        matchRepository.observeRetentionConfig(),
        statusMessageFlow,
        isBusyFlow
    ) { config, message, busy ->
        RetentionSettingsUiState(
            config = config,
            statusMessage = message,
            isBusy = busy
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RetentionSettingsUiState()
    )

    fun switchToArchive() {
        viewModelScope.launch {
            matchRepository.setRetentionMode(RetentionMode.ARCHIVE)
            runCatching { archiveCleanupScheduler.schedulePeriodic(context) }
            statusMessageFlow.value = "حالت آرشیو (SQLite) فعال شد."
        }
    }

    fun confirmSwitchToLive() {
        viewModelScope.launch {
            matchRepository.setRetentionMode(RetentionMode.LIVE)
            statusMessageFlow.value = "حالت زنده (فقط RAM) فعال شد. داده‌های جدید روی دیسک نوشته نمی‌شوند."
        }
    }

    fun updateRetentionAndCaps(
        archiveRetentionDays: Int,
        liveMaxObservations: Int,
        liveMaxMatches: Int,
        liveMaxChatMessages: Int
    ) {
        viewModelScope.launch {
            val current = matchRepository.getRetentionConfig()
            val updated = current.copy(
                archiveRetentionDays = archiveRetentionDays.coerceIn(1, 365),
                liveMaxObservations = liveMaxObservations.coerceIn(50, 50_000),
                liveMaxMatches = liveMaxMatches.coerceIn(10, 2_000),
                liveMaxChatMessages = liveMaxChatMessages.coerceIn(20, 2_000)
            )
            matchRepository.updateRetentionConfig(updated)
            if (updated.mode == RetentionMode.ARCHIVE) {
                runCatching { archiveCleanupScheduler.enqueueImmediate(context) }
            }
            statusMessageFlow.value = "تنظیمات نگهداری و سقف‌های حافظه ذخیره شد."
        }
    }

    fun deleteAllMonitoringData() {
        viewModelScope.launch {
            isBusyFlow.value = true
            runCatching {
                matchRepository.deleteAllMonitoringData()
            }.onSuccess {
                statusMessageFlow.value = "تمام داده‌های پایش و چت به‌صورت کامل پاک‌سازی شدند."
            }.onFailure { err ->
                statusMessageFlow.value = "خطا در پاک‌سازی داده‌ها: ${err.message ?: "نامشخص"}"
            }
            isBusyFlow.value = false
        }
    }

    suspend fun buildAllDataExport(): Pair<String, String> =
        MatchDataExporter.buildExportJson(matchRepository, matchId = null)

    fun setStatusMessage(message: String?) {
        statusMessageFlow.value = message
    }

    fun clearMessage() {
        statusMessageFlow.value = null
    }
}
