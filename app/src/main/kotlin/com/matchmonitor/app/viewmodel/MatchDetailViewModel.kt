package com.matchmonitor.app.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.matchmonitor.app.util.MatchDataExporter
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.ScoringEventRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MatchDetailUiState(
    val matchId: String = "",
    val match: MatchRecord? = null,
    val selectedSegment: QuarterSegment = QuarterSegment.OVERALL,
    val quarterSummaries: List<MatchQuarterSummary> = emptyList(),
    val filteredScoringEvents: List<ScoringEventRecord> = emptyList(),
    val filteredOddsHistory: List<OddsHistoryRecord> = emptyList(),
    val allOddsHistory: List<OddsHistoryRecord> = emptyList(),
    val totalScoringEventsCount: Int = 0,
    val totalOddsHistoryCount: Int = 0,
    val recentObservations: List<ObservationRecord> = emptyList(),
    val feedbackMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MatchDetailViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val stateController: MonitoringStateController,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val matchIdFlow = MutableStateFlow(savedStateHandle.get<String>("matchId").orEmpty())
    private val selectedSegmentFlow = MutableStateFlow(QuarterSegment.OVERALL)
    private val observationsFlow = MutableStateFlow<List<ObservationRecord>>(emptyList())
    private val feedbackFlow = MutableStateFlow<String?>(null)

    private val matchFlow = matchIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(null)
        else matchRepository.observeMatches().map { list -> list.find { it.matchId == id } }
    }

    private val quartersFlow = matchIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList())
        else matchRepository.observeQuarterSummaries(id)
    }

    private val eventsFlow = matchIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList())
        else matchRepository.observeScoringEvents(id)
    }

    private val oddsFlow = matchIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList())
        else matchRepository.observeOddsHistory(id)
    }

    val uiState: StateFlow<MatchDetailUiState> = combine(
        matchIdFlow,
        selectedSegmentFlow,
        matchFlow,
        quartersFlow,
        combine(eventsFlow, oddsFlow, observationsFlow, feedbackFlow) { e, o, obs, fb ->
            DetailStreams(e, o, obs, fb)
        }
    ) { matchId, segment, match, quarters, details ->
        val (allEvents, allOdds, obs, feedback) = details
        val filteredEvents = if (segment == QuarterSegment.OVERALL) {
            allEvents
        } else {
            allEvents.filter { it.quarter == segment }
        }
        val filteredOdds = if (segment == QuarterSegment.OVERALL) {
            allOdds
        } else {
            allOdds.filter { it.quarter == segment }
        }
        MatchDetailUiState(
            matchId = matchId,
            match = match,
            selectedSegment = segment,
            quarterSummaries = quarters,
            filteredScoringEvents = filteredEvents,
            filteredOddsHistory = filteredOdds,
            allOddsHistory = allOdds,
            totalScoringEventsCount = allEvents.size,
            totalOddsHistoryCount = allOdds.size,
            recentObservations = obs,
            feedbackMessage = feedback
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MatchDetailUiState(matchId = matchIdFlow.value)
    )

    init {
        viewModelScope.launch {
            matchIdFlow.collect { id ->
                if (id.isNotBlank()) {
                    observationsFlow.value = runCatching {
                        matchRepository.getObservations(matchId = id, limit = 40)
                    }.getOrDefault(emptyList())
                }
            }
        }
    }

    fun selectMatchId(matchId: String) {
        if (matchIdFlow.value != matchId) {
            matchIdFlow.value = matchId
        }
    }

    fun selectSegment(segment: QuarterSegment) {
        selectedSegmentFlow.value = segment
    }

    fun deleteCurrentMatch(onDeleted: () -> Unit) {
        val id = matchIdFlow.value
        if (id.isBlank()) return
        viewModelScope.launch {
            runCatching { matchRepository.deleteMatch(id) }
            if (stateController.observeStatus().firstOrNull()?.activeMatch?.matchId == id) {
                stateController.updateActiveMatch(null)
            }
            onDeleted()
        }
    }

    suspend fun buildMatchExport(): Pair<String, String> =
        MatchDataExporter.buildExportJson(matchRepository, matchIdFlow.value)

    fun setFeedback(message: String?) {
        feedbackFlow.value = message
    }

    private data class DetailStreams(
        val events: List<ScoringEventRecord>,
        val odds: List<OddsHistoryRecord>,
        val observations: List<ObservationRecord>,
        val feedback: String?
    )
}
