package com.matchmonitor.app.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.matchmonitor.app.util.SystemStatusHelper
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.MonitoringConfigRepository
import com.matchmonitor.core.model.MonitoringSessionRecord
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.MonitoringStatusSnapshot
import com.matchmonitor.core.model.RetentionConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val status: MonitoringStatusSnapshot = MonitoringStatusSnapshot(),
    val retentionConfig: RetentionConfig = RetentionConfig(),
    val monitoringConfig: MonitoringConfig = MonitoringConfig(),
    val activeSession: MonitoringSessionRecord? = null,
    val matchCount: Int = 0,
    val scoringEventCount: Int = 0,
    val oddsChangeCount: Int = 0,
    val observationCount: Int = 0,
    val latestMatch: MatchRecord? = null,
    val isSystemAccessibilityEnabled: Boolean = false,
    val isNotificationsGranted: Boolean = true,
    val feedbackMessage: String? = null
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val monitoringConfigRepository: MonitoringConfigRepository,
    private val stateController: MonitoringStateController,
    @param:ApplicationContext private val context: Context
) : ViewModel() {

    private val systemCheckState = MutableStateFlow(
        Pair(
            SystemStatusHelper.isAccessibilityServiceEnabled(context),
            SystemStatusHelper.isPostNotificationsGranted(context)
        )
    )
    private val observationCountFlow = MutableStateFlow(0)
    private val feedbackFlow = MutableStateFlow<String?>(null)

    private val baseFlow = combine(
        stateController.observeStatus(),
        matchRepository.observeRetentionConfig(),
        monitoringConfigRepository.observeConfig(),
        matchRepository.observeActiveSession(),
        matchRepository.observeMatches()
    ) { status, retention, monConfig, activeSession, matches ->
        BaseSnapshot(status, retention, monConfig, activeSession, matches)
    }

    private val countsFlow = combine(
        matchRepository.observeScoringEvents(null),
        matchRepository.observeOddsHistory(null),
        observationCountFlow,
        systemCheckState,
        feedbackFlow
    ) { events, odds, obsCount, sysChecks, feedback ->
        CountsSnapshot(events.size, odds.size, obsCount, sysChecks.first, sysChecks.second, feedback)
    }

    val uiState: StateFlow<HomeUiState> = combine(baseFlow, countsFlow) { base, counts ->
        val latestMatch = base.status.activeMatch
            ?: base.matches.maxByOrNull { it.lastObservedWallMs }
        val resolvedObsCount = maxOf(counts.observationCount, base.activeSession?.observedScreenCount ?: 0)
        HomeUiState(
            status = base.status,
            retentionConfig = base.retention,
            monitoringConfig = base.monConfig,
            activeSession = base.activeSession,
            matchCount = base.matches.size,
            scoringEventCount = counts.scoringEventCount,
            oddsChangeCount = counts.oddsChangeCount,
            observationCount = resolvedObsCount,
            latestMatch = latestMatch,
            isSystemAccessibilityEnabled = counts.accessibilityEnabled,
            isNotificationsGranted = counts.notificationsGranted,
            feedbackMessage = counts.feedbackMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState(
            isSystemAccessibilityEnabled = systemCheckState.value.first,
            isNotificationsGranted = systemCheckState.value.second
        )
    )

    init {
        viewModelScope.launch {
            combine(
                matchRepository.observeMatches(),
                matchRepository.observeActiveSession(),
                matchRepository.observeRetentionConfig()
            ) { _, _, _ -> Unit }.collect {
                refreshObservationCount()
            }
        }
    }

    fun refreshSystemStatus() {
        systemCheckState.value = Pair(
            SystemStatusHelper.isAccessibilityServiceEnabled(context),
            SystemStatusHelper.isPostNotificationsGranted(context)
        )
        viewModelScope.launch {
            refreshObservationCount()
        }
    }

    fun endSessionAndClearLiveMemory() {
        viewModelScope.launch {
            matchRepository.endSessionAndClearLiveMemory()
            stateController.updateActiveMatch(null)
            stateController.updateCapturing(false)
            observationCountFlow.value = 0
            feedbackFlow.value = "نشست پایان یافت و حافظه موقت (RAM) پاک‌سازی شد."
        }
    }

    fun notifyFeedback(message: String?) {
        feedbackFlow.value = message
    }

    private suspend fun refreshObservationCount() {
        val count = runCatching { matchRepository.getObservations(limit = 5000).size }.getOrDefault(0)
        observationCountFlow.value = count
    }

    private data class BaseSnapshot(
        val status: MonitoringStatusSnapshot,
        val retention: RetentionConfig,
        val monConfig: MonitoringConfig,
        val activeSession: MonitoringSessionRecord?,
        val matches: List<MatchRecord>
    )

    private data class CountsSnapshot(
        val scoringEventCount: Int,
        val oddsChangeCount: Int,
        val observationCount: Int,
        val accessibilityEnabled: Boolean,
        val notificationsGranted: Boolean,
        val feedbackMessage: String?
    )
}
