package com.matchmonitor.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.PersianTextNormalizer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class MatchListItemUi(
    val match: MatchRecord,
    val scoringEventCount: Int,
    val oddsChangeCount: Int
)

data class MatchesUiState(
    val searchQuery: String = "",
    val statusFilter: MatchStatus? = null,
    val totalMatchesCount: Int = 0,
    val items: List<MatchListItemUi> = emptyList()
)

@HiltViewModel
class MatchesViewModel @Inject constructor(
    matchRepository: MatchRepository
) : ViewModel() {

    private val searchQueryFlow = MutableStateFlow("")
    private val statusFilterFlow = MutableStateFlow<MatchStatus?>(null)

    val uiState: StateFlow<MatchesUiState> = combine(
        matchRepository.observeMatches(),
        matchRepository.observeScoringEvents(null),
        matchRepository.observeOddsHistory(null),
        searchQueryFlow,
        statusFilterFlow
    ) { matches, events, odds, query, statusFilter ->
        val eventsByMatch = events.groupingBy { it.matchId }.eachCount()
        val oddsByMatch = odds.groupingBy { it.matchId }.eachCount()
        val normalizedQuery = PersianTextNormalizer.canonicalTeamKey(query)

        val filtered = matches
            .asSequence()
            .filter { match -> statusFilter == null || match.status == statusFilter }
            .filter { match ->
                if (normalizedQuery.isBlank()) {
                    true
                } else {
                    val home = PersianTextNormalizer.canonicalTeamKey(match.homeTeamName)
                    val away = PersianTextNormalizer.canonicalTeamKey(match.awayTeamName)
                    val title = PersianTextNormalizer.canonicalTeamKey(match.title)
                    val id = match.matchId.lowercase()
                    home.contains(normalizedQuery) ||
                        away.contains(normalizedQuery) ||
                        title.contains(normalizedQuery) ||
                        id.contains(normalizedQuery)
                }
            }
            .sortedByDescending { it.lastObservedWallMs }
            .map { match ->
                MatchListItemUi(
                    match = match,
                    scoringEventCount = eventsByMatch[match.matchId] ?: 0,
                    oddsChangeCount = oddsByMatch[match.matchId] ?: 0
                )
            }
            .toList()

        MatchesUiState(
            searchQuery = query,
            statusFilter = statusFilter,
            totalMatchesCount = matches.size,
            items = filtered
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MatchesUiState()
    )

    fun updateSearchQuery(query: String) {
        searchQueryFlow.value = query
    }

    fun updateStatusFilter(status: MatchStatus?) {
        statusFilterFlow.value = status
    }
}
