package com.matchmonitor.app.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class OddsHistoryItemUi(
    val record: OddsHistoryRecord,
    val matchTitle: String
)

data class OddsHistoryUiState(
    val matches: List<MatchRecord> = emptyList(),
    val availableMarkets: List<String> = emptyList(),
    val selectedMatchId: String? = null,
    val selectedQuarter: QuarterSegment? = null,
    val selectedMarket: String? = null,
    val items: List<OddsHistoryItemUi> = emptyList()
)

@HiltViewModel
class OddsHistoryViewModel @Inject constructor(
    matchRepository: MatchRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val initialMatchId = savedStateHandle.get<String>("matchId")?.takeIf { it.isNotBlank() }
    private val initialQuarter = savedStateHandle.get<String>("quarter")
        ?.takeIf { it.isNotBlank() }
        ?.let { name -> QuarterSegment.entries.find { it.name == name } }

    private val selectedMatchIdFlow = MutableStateFlow(initialMatchId)
    private val selectedQuarterFlow = MutableStateFlow(initialQuarter)
    private val selectedMarketFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<OddsHistoryUiState> = combine(
        matchRepository.observeMatches(),
        matchRepository.observeOddsHistory(null),
        selectedMatchIdFlow,
        selectedQuarterFlow,
        selectedMarketFlow
    ) { matches, odds, matchIdFilter, quarterFilter, marketFilter ->
        val matchMap = matches.associateBy { it.matchId }
        val markets = odds.map { it.marketName }.distinct().sorted()
        val filtered = odds
            .asSequence()
            .filter { matchIdFilter == null || it.matchId == matchIdFilter }
            .filter { quarterFilter == null || it.quarter == quarterFilter }
            .filter { marketFilter == null || it.marketName == marketFilter }
            .sortedWith(compareBy<OddsHistoryRecord> { it.observedWallMs }.thenBy { it.sequenceIndex })
            .map { rec ->
                val match = matchMap[rec.matchId]
                val label = if (match != null) "${match.homeTeamName} - ${match.awayTeamName}" else rec.matchId
                OddsHistoryItemUi(record = rec, matchTitle = label)
            }
            .toList()

        OddsHistoryUiState(
            matches = matches.sortedByDescending { it.lastObservedWallMs },
            availableMarkets = markets,
            selectedMatchId = matchIdFilter,
            selectedQuarter = quarterFilter,
            selectedMarket = marketFilter,
            items = filtered
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = OddsHistoryUiState(
            selectedMatchId = initialMatchId,
            selectedQuarter = initialQuarter
        )
    )

    fun selectMatch(matchId: String?) {
        selectedMatchIdFlow.value = matchId?.takeIf { it.isNotBlank() }
    }

    fun selectQuarter(quarter: QuarterSegment?) {
        selectedQuarterFlow.value = quarter
    }

    fun selectMarket(market: String?) {
        selectedMarketFlow.value = market?.takeIf { it.isNotBlank() }
    }
}
