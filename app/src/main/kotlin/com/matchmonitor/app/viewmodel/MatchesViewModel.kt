package com.matchmonitor.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.matchmonitor.app.util.MatchDataExporter
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.PersianTextNormalizer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
    val items: List<MatchListItemUi> = emptyList(),
    val feedbackMessage: String? = null
)

@HiltViewModel
class MatchesViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val stateController: MonitoringStateController
) : ViewModel() {

    private val searchQueryFlow = MutableStateFlow("")
    private val statusFilterFlow = MutableStateFlow<MatchStatus?>(null)
    private val feedbackFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<MatchesUiState> = combine(
        matchRepository.observeMatches(),
        matchRepository.observeScoringEvents(null),
        matchRepository.observeOddsHistory(null),
        combine(searchQueryFlow, statusFilterFlow, feedbackFlow) { q, st, fb -> Triple(q, st, fb) }
    ) { matches, events, odds, controls ->
        val (query, statusFilter, feedback) = controls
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
            items = filtered,
            feedbackMessage = feedback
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

    fun deleteMatch(matchId: String) {
        viewModelScope.launch {
            runCatching { matchRepository.deleteMatch(matchId) }
            if (stateController.observeStatus().firstOrNull()?.activeMatch?.matchId == matchId) {
                stateController.updateActiveMatch(null)
            }
            feedbackFlow.value = "مسابقه انتخاب‌شده از دیتابیس حذف شد."
        }
    }

    fun deleteAllData() {
        viewModelScope.launch {
            runCatching { matchRepository.deleteAllMonitoringData() }
            stateController.updateActiveMatch(null)
            feedbackFlow.value = "تمام داده‌های مسابقات، امتیازها و ضرایب پاک‌سازی شدند."
        }
    }

    suspend fun buildAllMatchesExport(): Pair<String, String> =
        MatchDataExporter.buildExportJson(matchRepository, matchId = null)

    suspend fun buildSingleMatchExport(matchId: String): Pair<String, String> =
        MatchDataExporter.buildExportJson(matchRepository, matchId = matchId)

    fun setFeedback(message: String?) {
        feedbackFlow.value = message
    }
}
