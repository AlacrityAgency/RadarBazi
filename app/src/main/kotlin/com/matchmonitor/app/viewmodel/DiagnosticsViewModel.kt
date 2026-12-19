package com.matchmonitor.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.extraction.parser.MatchScreenParser
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MonitoringConfigRepository
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.TimeSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DiagnosticsEntryUi(
    val observation: ObservationRecord,
    val detectedHome: String?,
    val detectedAway: String?,
    val detectedScore: String?,
    val detectedClock: String?,
    val detectedQuarter: String,
    val oddsCount: Int,
    val oddsPreviewLines: List<String>,
    val lineCount: Int
) {
    val isMatchIdentified: Boolean get() = !detectedHome.isNullOrBlank() && !detectedAway.isNullOrBlank()
}

data class DiagnosticsUiState(
    val isLoading: Boolean = false,
    val entries: List<DiagnosticsEntryUi> = emptyList(),
    val shareText: String = ""
)

/**
 * Screen-reading diagnostics: shows exactly what the Accessibility service read from the target
 * app and what the parser recognized, so real-device layouts can be verified and tuned.
 * Data never leaves the device unless the user explicitly taps "share".
 */
@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val configRepository: MonitoringConfigRepository,
    private val parser: MatchScreenParser
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiagnosticsUiState())
    val uiState: StateFlow<DiagnosticsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val rules = runCatching { configRepository.getConfig().parserRules }.getOrNull()
            val observations = runCatching { matchRepository.getObservations(matchId = null, limit = 200) }
                .getOrDefault(emptyList())
                .sortedByDescending { it.observedWallMs }
                .take(MAX_ENTRIES)

            val entries = observations.map { obs ->
                val lines = obs.rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
                val snapshot = ScreenSnapshot(
                    packageName = obs.packageName,
                    sourceMethod = obs.sourceMethod,
                    rootNode = UiNodeSnapshot(children = lines.map { UiNodeSnapshot(text = it) }),
                    observedAt = TimeSnapshot(
                        wallMs = obs.observedWallMs,
                        wallIso = obs.observedWallIso,
                        monoNs = obs.observedMonoNs
                    )
                )
                val parsed = runCatching {
                    if (rules != null) parser.parse(snapshot, rules) else parser.parse(snapshot)
                }.getOrNull()
                DiagnosticsEntryUi(
                    observation = obs,
                    detectedHome = parsed?.homeTeamName,
                    detectedAway = parsed?.awayTeamName,
                    detectedScore = if (parsed?.homeScore != null && parsed.awayScore != null) {
                        "${parsed.homeScore} : ${parsed.awayScore}"
                    } else {
                        null
                    },
                    detectedClock = parsed?.sourceReportedClock,
                    detectedQuarter = parsed?.quarter?.name ?: "UNKNOWN",
                    oddsCount = parsed?.oddsEntries?.size ?: 0,
                    oddsPreviewLines = parsed?.oddsEntries?.take(12)?.map {
                        "[${it.quarter?.name ?: parsed.quarter.name}] ${it.marketName}: ${it.selectionName} = ${it.oddsValueRaw}"
                    }.orEmpty(),
                    lineCount = lines.size
                )
            }

            _uiState.value = DiagnosticsUiState(
                isLoading = false,
                entries = entries,
                shareText = buildShareText(entries)
            )
        }
    }

    private fun buildShareText(entries: List<DiagnosticsEntryUi>): String = buildString {
        appendLine("RadarBazi screen diagnostics (${entries.size} latest observations)")
        entries.take(SHARE_ENTRIES).forEachIndexed { index, e ->
            appendLine("==========")
            appendLine("#${index + 1} package=${e.observation.packageName} source=${e.observation.sourceMethod}")
            appendLine("time=${e.observation.observedWallIso}")
            appendLine(
                "parsed: home=${e.detectedHome ?: "-"} | away=${e.detectedAway ?: "-"} | " +
                    "score=${e.detectedScore ?: "-"} | clock=${e.detectedClock ?: "-"} | " +
                    "quarter=${e.detectedQuarter} | odds=${e.oddsCount}"
            )
            if (e.oddsPreviewLines.isNotEmpty()) {
                appendLine("--- parsed odds ---")
                e.oddsPreviewLines.forEach { appendLine(it) }
            }
            appendLine("--- raw text ---")
            appendLine(e.observation.rawText.take(MAX_RAW_CHARS))
        }
    }

    companion object {
        const val MAX_ENTRIES = 30
        const val SHARE_ENTRIES = 6
        const val MAX_RAW_CHARS = 5000
    }
}
