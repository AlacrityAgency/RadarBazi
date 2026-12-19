package com.matchmonitor.app.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.ScoringEventRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class ScoringEventItemUi(
    val event: ScoringEventRecord,
    val matchTitle: String
)

data class ScoringEventsUiState(
    val matches: List<MatchRecord> = emptyList(),
    val selectedMatchId: String? = null,
    val selectedQuarter: QuarterSegment? = null,
    val items: List<ScoringEventItemUi> = emptyList()
)

@HiltViewModel
class ScoringEventsViewModel @Inject constructor(
    matchRepository: MatchRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val initialMatchId = savedStateHandle.get<String>("matchId")?.takeIf { it.isNotBlank() }
    private val initialQuarter = savedStateHandle.get<String>("quarter")
        ?.let { name -> QuarterSegment.entries.find { it.name == name } }
        ?.takeIf { it != QuarterSegment.OVERALL }

    private val selectedMatchIdFlow = MutableStateFlow(initialMatchId)
    private val selectedQuarterFlow = MutableStateFlow(initialQuarter)

    val uiState: StateFlow<ScoringEventsUiState> = combine(
        matchRepository.observeMatches(),
        matchRepository.observeScoringEvents(null),
        selectedMatchIdFlow,
        selectedQuarterFlow
    ) { matches, events, matchIdFilter, quarterFilter ->
        val matchMap = matches.associateBy { it.matchId }
        val filtered = events
            .asSequence()
            .filter { matchIdFilter == null || it.matchId == matchIdFilter }
            .filter { quarterFilter == null || it.quarter == quarterFilter }
            .sortedWith(compareBy<ScoringEventRecord> { it.observedWallMs }.thenBy { it.sequenceIndex })
            .map { ev ->
                val match = matchMap[ev.matchId]
                val label = if (match != null) "${match.homeTeamName} - ${match.awayTeamName}" else ev.matchId
                ScoringEventItemUi(event = ev, matchTitle = label)
            }
            .toList()

        ScoringEventsUiState(
            matches = matches.sortedByDescending { it.lastObservedWallMs },
            selectedMatchId = matchIdFilter,
            selectedQuarter = quarterFilter,
            items = filtered
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ScoringEventsUiState(
            selectedMatchId = initialMatchId,
            selectedQuarter = initialQuarter
        )
    )

    fun selectMatch(matchId: String?) {
        selectedMatchIdFlow.value = matchId?.takeIf { it.isNotBlank() }
    }

    fun selectQuarter(quarter: QuarterSegment?) {
        selectedQuarterFlow.value = quarter?.takeIf { it != QuarterSegment.OVERALL }
    }
}
