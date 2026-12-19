package com.matchmonitor.core.data.repository

import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.MonitoringStatusSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultMonitoringStateController @Inject constructor() : MonitoringStateController {

    private val statusFlow = MutableStateFlow(MonitoringStatusSnapshot())

    override fun observeStatus(): Flow<MonitoringStatusSnapshot> = statusFlow.asStateFlow()

    override fun updateServiceRunning(running: Boolean) {
        statusFlow.update { it.copy(isServiceRunning = running) }
    }

    override fun updateCapturing(capturing: Boolean) {
        statusFlow.update { it.copy(isCapturing = capturing) }
    }

    override fun updateAccessibilityConnected(connected: Boolean) {
        statusFlow.update { it.copy(isAccessibilityConnected = connected) }
    }

    override fun updateOcrConsentGranted(granted: Boolean) {
        statusFlow.update { it.copy(isOcrConsentGranted = granted) }
    }

    override fun updateActiveMatch(match: MatchRecord?) {
        statusFlow.update { current ->
            current.copy(
                activeMatch = match,
                lastObservedWallMs = match?.lastObservedWallMs ?: current.lastObservedWallMs
            )
        }
    }

    override fun updateLastExtractionError(error: String?) {
        statusFlow.update { it.copy(lastExtractionError = error) }
    }
}
