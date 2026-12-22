package com.matchmonitor.core.extraction.tracker

import com.matchmonitor.core.extraction.accessibility.BrowserPageFilter
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.parser.MatchScreenParser
import com.matchmonitor.core.extraction.parser.ParsedOddsEntry
import com.matchmonitor.core.extraction.parser.ParsedScreenResult
import com.matchmonitor.core.model.CanonicalMatchKeyBuilder
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.DeterministicUuid
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.PersianTextNormalizer
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.TeamSide
import com.matchmonitor.core.model.TimeSnapshot
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

data class IngestionResult(
    val matchRecord: MatchRecord?,
    val recordedScoringEvents: Int,
    val recordedOddsChanges: Int,
    val observationId: String
)

private data class MatchTrackerCacheEntry(
    var match: MatchRecord,
    var lastKnownHomeScore: Int?,
    var lastKnownAwayScore: Int?,
    var lastKnownQuarter: QuarterSegment,
    var maxObservedElapsedSeconds: Int? = null,
    var nextScoringSequence: Int,
    var nextOddsSequence: Int,
    val seenExplicitSignatures: MutableSet<String>,
    val lastKnownQuarterScores: MutableMap<QuarterSegment, Pair<Int, Int>> = mutableMapOf(),
    val activeMarketSelections: MutableMap<Pair<QuarterSegment, String>, MutableSet<String>> = mutableMapOf()
)

@Singleton
class SequentialMatchTracker @Inject constructor(
    private val parser: MatchScreenParser,
    private val matchRepository: MatchRepository,
    private val clockProvider: ClockProvider,
    private val stateController: MonitoringStateController
) {
    private val mutex = Mutex()
    private var activeMatchId: String? = null
    private var lastSeenDataEpoch: Long = Long.MIN_VALUE
    private val matchStates = object : LinkedHashMap<String, MatchTrackerCacheEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MatchTrackerCacheEntry>?): Boolean =
            size > MAX_CACHED_MATCH_STATES
    }

    suspend fun resetInMemoryCache() {
        mutex.withLock {
            activeMatchId = null
            matchStates.clear()
            stateController.updateActiveMatch(null)
        }
    }

    suspend fun processSnapshot(
        snapshot: ScreenSnapshot,
        config: MonitoringConfig = MonitoringConfig()
    ): IngestionResult = mutex.withLock {
        val browserEval = BrowserPageFilter.evaluateForTracker(snapshot, config.allowedBrowserDomains)
        if (browserEval is BrowserPageFilter.BrowserEvaluation.Blocked) {
            return@withLock IngestionResult(
                matchRecord = null,
                recordedScoringEvents = 0,
                recordedOddsChanges = 0,
                observationId = ""
            )
        }
        val effectiveSnapshot = (browserEval as BrowserPageFilter.BrowserEvaluation.Allowed).sanitizedSnapshot

        val currentEpoch = matchRepository.getDataEpoch()
        if (currentEpoch != lastSeenDataEpoch) {
            matchStates.clear()
            activeMatchId = null
            stateController.updateActiveMatch(null)
            lastSeenDataEpoch = currentEpoch
        }

        val now = effectiveSnapshot.observedAt
        val parsed = parser.parse(effectiveSnapshot, config.parserRules)
        val sessionId = ensureActiveSessionId(config.targetPackages)

        if (!parsed.hasIdentifiableTeams) {
            val currentMatchId = activeMatchId
            val activeState = currentMatchId?.let { matchStates[it] }
            val hasForeignScoreRegression = activeState != null && (
                (parsed.homeScore != null && activeState.lastKnownHomeScore != null && parsed.homeScore < activeState.lastKnownHomeScore!! - 3) ||
                    (parsed.awayScore != null && activeState.lastKnownAwayScore != null && parsed.awayScore < activeState.lastKnownAwayScore!! - 3)
                )
            val hasForeignClockRegression = activeState != null &&
                parsed.isElapsedClock &&
                parsed.matchMinute != null &&
                activeState.maxObservedElapsedSeconds != null &&
                (parsed.matchMinute * 60 + (parsed.matchSecond ?: 0) + 15 < activeState.maxObservedElapsedSeconds!!)
            val sanitizedParsed = if (activeState != null) {
                sanitizeRegressedScores(sanitizeRegressedClock(parsed, activeState), activeState)
            } else {
                parsed
            }
            val prevQuarter = activeState?.lastKnownQuarter ?: QuarterSegment.UNKNOWN
            val resolvedQuarter = resolveMonotonicMatchQuarter(sanitizedParsed, prevQuarter)

            var scoringCount = 0
            var oddsCount = 0
            var resultingMatch = activeState?.match

            val scoresMatchOngoingProgression = activeState != null &&
                sanitizedParsed.homeScore != null &&
                sanitizedParsed.awayScore != null &&
                activeState.lastKnownHomeScore != null &&
                activeState.lastKnownAwayScore != null &&
                sanitizedParsed.homeScore >= activeState.lastKnownHomeScore!! &&
                sanitizedParsed.awayScore >= activeState.lastKnownAwayScore!! &&
                (sanitizedParsed.homeScore - activeState.lastKnownHomeScore!!) <= 15 &&
                (sanitizedParsed.awayScore - activeState.lastKnownAwayScore!!) <= 15

            val isCollapsedActiveMatchScreen = currentMatchId != null &&
                activeState != null &&
                sanitizedParsed.homeScore != null &&
                sanitizedParsed.awayScore != null &&
                (
                    sanitizedParsed.sourceReportedClock != null ||
                        sanitizedParsed.activeMarketQuarter != null ||
                        sanitizedParsed.oddsEntries.isNotEmpty() ||
                        sanitizedParsed.explicitQuarterScores.isNotEmpty() ||
                        scoresMatchOngoingProgression
                    )

            if (isCollapsedActiveMatchScreen && currentMatchId != null && activeState != null) {
                val mergedStatus = when {
                    sanitizedParsed.status == MatchStatus.FINISHED -> MatchStatus.FINISHED
                    activeState.match.status == MatchStatus.FINISHED -> MatchStatus.FINISHED
                    sanitizedParsed.status == MatchStatus.IN_PROGRESS -> MatchStatus.IN_PROGRESS
                    else -> activeState.match.status
                }
                val mergedHomeScore = sanitizedParsed.homeScore ?: activeState.match.homeScore
                val mergedAwayScore = sanitizedParsed.awayScore ?: activeState.match.awayScore
                val mergedClock = sanitizedParsed.sourceReportedClock ?: activeState.match.sourceReportedClock
                val mergedDate = sanitizedParsed.sourceReportedDate ?: activeState.match.sourceReportedDate

                val updatedMatch = activeState.match.copy(
                    status = mergedStatus,
                    currentQuarter = resolvedQuarter,
                    homeScore = mergedHomeScore,
                    awayScore = mergedAwayScore,
                    sourceReportedDate = mergedDate,
                    sourceReportedClock = mergedClock,
                    lastObservedWallMs = now.wallMs,
                    lastObservedWallIso = now.wallIso,
                    lastObservedMonoNs = now.monoNs,
                    endedWallMs = if (mergedStatus == MatchStatus.FINISHED) activeState.match.endedWallMs ?: now.wallMs else activeState.match.endedWallMs,
                    endedWallIso = if (mergedStatus == MatchStatus.FINISHED) activeState.match.endedWallIso ?: now.wallIso else activeState.match.endedWallIso,
                    endedMonoNs = if (mergedStatus == MatchStatus.FINISHED) activeState.match.endedMonoNs ?: now.monoNs else activeState.match.endedMonoNs
                )
                matchRepository.upsertMatch(updatedMatch)
                updateQuarterSummaries(
                    matchId = currentMatchId,
                    prevQuarter = prevQuarter,
                    resolvedQuarter = resolvedQuarter,
                    isFinished = mergedStatus == MatchStatus.FINISHED || isElapsedClockAtFullTime(sanitizedParsed),
                    explicitQuarterScores = sanitizedParsed.explicitQuarterScores,
                    matchHomeScore = mergedHomeScore,
                    matchAwayScore = mergedAwayScore,
                    now = now
                )
                scoringCount = recordScoringEvents(
                    matchId = currentMatchId,
                    sessionId = sessionId,
                    state = activeState,
                    updatedMatch = updatedMatch,
                    parsed = sanitizedParsed,
                    resolvedQuarter = resolvedQuarter,
                    now = now
                )
                if (sanitizedParsed.oddsEntries.isNotEmpty()) {
                    val scoreSnapshot = formatScoreClockContext(
                        clock = mergedClock ?: mergedDate,
                        homeScore = mergedHomeScore,
                        awayScore = mergedAwayScore
                    )
                    oddsCount = recordOddsEntries(
                        matchId = currentMatchId,
                        sessionId = sessionId,
                        state = activeState,
                        entries = sanitizedParsed.oddsEntries,
                        resolvedQuarter = resolvedQuarter,
                        now = now,
                        sourceReportedTime = scoreSnapshot,
                        allowRemovalDetection = false,
                        visibleMarketHeaders = emptySet()
                    )
                }
                activeState.match = updatedMatch
                if (sanitizedParsed.homeScore != null) activeState.lastKnownHomeScore = sanitizedParsed.homeScore
                if (sanitizedParsed.awayScore != null) activeState.lastKnownAwayScore = sanitizedParsed.awayScore
                activeState.lastKnownQuarter = resolvedQuarter
                recordMaxElapsedSeconds(activeState, sanitizedParsed)
                recordKnownQuarterScores(activeState, sanitizedParsed.explicitQuarterScores)
                stateController.updateActiveMatch(updatedMatch)
                resultingMatch = updatedMatch
            } else if (currentMatchId != null &&
                activeState != null &&
                sanitizedParsed.oddsEntries.isNotEmpty() &&
                !hasForeignScoreRegression &&
                !hasForeignClockRegression
            ) {
                val scoreSnapshot = formatScoreClockContext(
                    clock = sanitizedParsed.sourceReportedClock ?: activeState.match.sourceReportedClock ?: sanitizedParsed.sourceReportedDate,
                    homeScore = sanitizedParsed.homeScore ?: activeState.lastKnownHomeScore,
                    awayScore = sanitizedParsed.awayScore ?: activeState.lastKnownAwayScore
                )
                oddsCount = recordOddsEntries(
                    matchId = currentMatchId,
                    sessionId = sessionId,
                    state = activeState,
                    entries = sanitizedParsed.oddsEntries,
                    resolvedQuarter = resolvedQuarter,
                    now = now,
                    sourceReportedTime = scoreSnapshot,
                    allowRemovalDetection = false,
                    visibleMarketHeaders = emptySet()
                )
            }

            val obsId = UUID.randomUUID().toString()
            matchRepository.appendObservation(
                ObservationRecord(
                    observationId = obsId,
                    sessionId = sessionId,
                    matchId = currentMatchId,
                    quarter = resolvedQuarter,
                    sourceMethod = snapshot.sourceMethod,
                    packageName = snapshot.packageName,
                    rawText = sanitizedParsed.rawText,
                    labeledPairs = sanitizedParsed.labeledPairs,
                    observedWallMs = now.wallMs,
                    observedWallIso = now.wallIso,
                    observedMonoNs = now.monoNs,
                    sourceReportedTime = sanitizedParsed.sourceReportedClock ?: sanitizedParsed.sourceReportedDate
                )
            )
            return@withLock IngestionResult(
                matchRecord = resultingMatch,
                recordedScoringEvents = scoringCount,
                recordedOddsChanges = oddsCount,
                observationId = obsId
            )
        }

        val existingMatches = matchRepository.getAllMatches()
        val canonicalKey = CanonicalMatchKeyBuilder.resolveKey(
            homeTeamName = parsed.homeTeamName!!,
            awayTeamName = parsed.awayTeamName!!,
            incomingDate = parsed.sourceReportedDate,
            sourceMatchId = parsed.sourceMatchId,
            existingMatches = existingMatches
        )
        val matchId = DeterministicUuid.fromCanonicalKey(canonicalKey)

        val state = loadOrCreateMatchState(
            matchId = matchId,
            canonicalKey = canonicalKey,
            sessionId = sessionId,
            parsed = parsed,
            now = now
        )

        val sanitizedParsed = sanitizeRegressedScores(sanitizeRegressedClock(parsed, state), state)
        val prevQuarter = state.lastKnownQuarter
        val resolvedQuarter = resolveMonotonicMatchQuarter(sanitizedParsed, prevQuarter)

        val mergedStatus = when {
            sanitizedParsed.status == MatchStatus.FINISHED -> MatchStatus.FINISHED
            state.match.status == MatchStatus.FINISHED -> MatchStatus.FINISHED
            sanitizedParsed.status == MatchStatus.IN_PROGRESS -> MatchStatus.IN_PROGRESS
            else -> state.match.status
        }

        val mergedHomeScore = sanitizedParsed.homeScore ?: state.match.homeScore
        val mergedAwayScore = sanitizedParsed.awayScore ?: state.match.awayScore
        val mergedDate = sanitizedParsed.sourceReportedDate ?: state.match.sourceReportedDate
        val mergedClock = sanitizedParsed.sourceReportedClock ?: state.match.sourceReportedClock
        val mergedTitle = sanitizedParsed.title ?: state.match.title.ifBlank {
            "${state.match.homeTeamName} - ${state.match.awayTeamName}"
        }

        val endedWallMs = if (mergedStatus == MatchStatus.FINISHED) {
            state.match.endedWallMs ?: now.wallMs
        } else {
            state.match.endedWallMs
        }
        val endedWallIso = if (mergedStatus == MatchStatus.FINISHED) {
            state.match.endedWallIso ?: now.wallIso
        } else {
            state.match.endedWallIso
        }
        val endedMonoNs = if (mergedStatus == MatchStatus.FINISHED) {
            state.match.endedMonoNs ?: now.monoNs
        } else {
            state.match.endedMonoNs
        }

        val updatedMatch = state.match.copy(
            sessionId = sessionId,
            packageName = snapshot.packageName,
            title = mergedTitle,
            status = mergedStatus,
            currentQuarter = resolvedQuarter,
            homeScore = mergedHomeScore,
            awayScore = mergedAwayScore,
            sourceReportedDate = mergedDate,
            sourceReportedClock = mergedClock,
            lastObservedWallMs = now.wallMs,
            lastObservedWallIso = now.wallIso,
            lastObservedMonoNs = now.monoNs,
            endedWallMs = endedWallMs,
            endedWallIso = endedWallIso,
            endedMonoNs = endedMonoNs
        )

        matchRepository.upsertMatch(updatedMatch)

        // Quarter summaries (overall + Q1..Q4 segmentation without guessing per-quarter scores)
        updateQuarterSummaries(
            matchId = matchId,
            prevQuarter = prevQuarter,
            resolvedQuarter = resolvedQuarter,
            isFinished = mergedStatus == MatchStatus.FINISHED || isElapsedClockAtFullTime(sanitizedParsed),
            explicitQuarterScores = sanitizedParsed.explicitQuarterScores,
            matchHomeScore = mergedHomeScore,
            matchAwayScore = mergedAwayScore,
            now = now
        )

        // Scoring events (explicit lines + bounded 1..4 delta detection)
        val scoringCount = recordScoringEvents(
            matchId = matchId,
            sessionId = sessionId,
            state = state,
            updatedMatch = updatedMatch,
            parsed = sanitizedParsed,
            resolvedQuarter = resolvedQuarter,
            now = now
        )

        // Odds history (digit-normalized deduplication, append-only)
        val scoreClockContext = formatScoreClockContext(
            clock = mergedClock ?: mergedDate,
            homeScore = mergedHomeScore,
            awayScore = mergedAwayScore
        )
        val oddsCount = recordOddsEntries(
            matchId = matchId,
            sessionId = sessionId,
            state = state,
            entries = sanitizedParsed.oddsEntries,
            resolvedQuarter = resolvedQuarter,
            now = now,
            sourceReportedTime = scoreClockContext,
            allowRemovalDetection = true,
            visibleMarketHeaders = sanitizedParsed.visibleMarketHeaders
        )

        // Update state cache after event detection
        state.match = updatedMatch
        if (sanitizedParsed.homeScore != null) state.lastKnownHomeScore = sanitizedParsed.homeScore
        if (sanitizedParsed.awayScore != null) state.lastKnownAwayScore = sanitizedParsed.awayScore
        state.lastKnownQuarter = resolvedQuarter
        recordMaxElapsedSeconds(state, sanitizedParsed)
        recordKnownQuarterScores(state, sanitizedParsed.explicitQuarterScores)

        activeMatchId = matchId
        stateController.updateActiveMatch(updatedMatch)
        stateController.updateLastExtractionError(null)

        val obsId = UUID.randomUUID().toString()
        matchRepository.appendObservation(
            ObservationRecord(
                observationId = obsId,
                sessionId = sessionId,
                matchId = matchId,
                quarter = resolvedQuarter,
                sourceMethod = snapshot.sourceMethod,
                packageName = snapshot.packageName,
                rawText = sanitizedParsed.rawText,
                labeledPairs = sanitizedParsed.labeledPairs,
                observedWallMs = now.wallMs,
                observedWallIso = now.wallIso,
                observedMonoNs = now.monoNs,
                sourceReportedTime = sanitizedParsed.sourceReportedClock ?: sanitizedParsed.sourceReportedDate
            )
        )

        IngestionResult(
            matchRecord = updatedMatch,
            recordedScoringEvents = scoringCount,
            recordedOddsChanges = oddsCount,
            observationId = obsId
        )
    }

    private suspend fun ensureActiveSessionId(targetPackages: Set<String>): String {
        val active = matchRepository.observeActiveSession().firstOrNull()
        if (active != null) return active.sessionId
        return matchRepository.startSession(targetPackages).sessionId
    }

    private suspend fun loadOrCreateMatchState(
        matchId: String,
        canonicalKey: String,
        sessionId: String,
        parsed: ParsedScreenResult,
        now: TimeSnapshot
    ): MatchTrackerCacheEntry {
        val existingInRepo = matchRepository.getMatchById(matchId)
        val cached = matchStates[matchId]
        if (cached != null) {
            if (existingInRepo != null) {
                return cached
            }
            // Defense-in-depth: repo evicted or cleared this match -> drop stale entry
            matchStates.remove(matchId)
        }

        if (existingInRepo != null) {
            val existingEvents = matchRepository.getScoringEvents(matchId)
            val existingOdds = matchRepository.getOddsHistory(matchId)
            val maxEventSeq = existingEvents.maxOfOrNull { it.sequenceIndex } ?: 0
            val maxOddsSeq = existingOdds.maxOfOrNull { it.sequenceIndex } ?: 0
            val seenSignatures = existingEvents
                .map { buildExplicitSignature(it.quarter, it.teamSide, it.pointsScored, it.matchMinute, it.matchSecond, it.rawSourceText) }
                .toMutableSet()

            val existingElapsedSec = existingInRepo.sourceReportedClock
                ?.let { PersianTextNormalizer.parseSpacedClockMinuteSecond(it) }
                ?.takeIf { it.first > 12 }
                ?.let { it.first * 60 + it.second }

            val existingQuarterScores = matchRepository.getQuarterSummaries(matchId)
                .mapNotNull { s ->
                    val h = s.homeQuarterScore
                    val a = s.awayQuarterScore
                    if (s.quarter.isConcreteQuarter() && h != null && a != null) s.quarter to (h to a) else null
                }
                .toMap()
                .toMutableMap()

            val entry = MatchTrackerCacheEntry(
                match = existingInRepo,
                lastKnownHomeScore = existingInRepo.homeScore,
                lastKnownAwayScore = existingInRepo.awayScore,
                lastKnownQuarter = existingInRepo.currentQuarter,
                maxObservedElapsedSeconds = existingElapsedSec,
                nextScoringSequence = maxEventSeq + 1,
                nextOddsSequence = maxOddsSeq + 1,
                seenExplicitSignatures = seenSignatures,
                lastKnownQuarterScores = existingQuarterScores
            )
            matchStates[matchId] = entry
            return entry
        }

        val initialMatch = MatchRecord(
            matchId = matchId,
            canonicalMatchKey = canonicalKey,
            sessionId = sessionId,
            packageName = parsed.packageName,
            title = parsed.title ?: "${parsed.homeTeamName} - ${parsed.awayTeamName}",
            homeTeamName = parsed.homeTeamName!!,
            awayTeamName = parsed.awayTeamName!!,
            status = parsed.status,
            currentQuarter = parsed.quarter,
            homeScore = parsed.homeScore,
            awayScore = parsed.awayScore,
            sourceReportedDate = parsed.sourceReportedDate,
            sourceReportedClock = parsed.sourceReportedClock,
            startedWallMs = now.wallMs,
            startedWallIso = now.wallIso,
            startedMonoNs = now.monoNs,
            lastObservedWallMs = now.wallMs,
            lastObservedWallIso = now.wallIso,
            lastObservedMonoNs = now.monoNs,
            endedWallMs = if (parsed.status == MatchStatus.FINISHED) now.wallMs else null,
            endedWallIso = if (parsed.status == MatchStatus.FINISHED) now.wallIso else null,
            endedMonoNs = if (parsed.status == MatchStatus.FINISHED) now.monoNs else null
        )

        val entry = MatchTrackerCacheEntry(
            match = initialMatch,
            lastKnownHomeScore = null, // First observation must not fabricate delta events
            lastKnownAwayScore = null,
            lastKnownQuarter = parsed.quarter,
            nextScoringSequence = 1,
            nextOddsSequence = 1,
            seenExplicitSignatures = mutableSetOf()
        )
        matchStates[matchId] = entry
        return entry
    }

    private suspend fun updateQuarterSummaries(
        matchId: String,
        prevQuarter: QuarterSegment,
        resolvedQuarter: QuarterSegment,
        isFinished: Boolean,
        explicitQuarterScores: Map<QuarterSegment, Pair<Int, Int>>,
        matchHomeScore: Int? = null,
        matchAwayScore: Int? = null,
        now: TimeSnapshot
    ) {
        val summaries = matchRepository.getQuarterSummaries(matchId)
            .associateBy { it.quarter }
            .toMutableMap()

        val resolvedRank = concreteQuarterRank(resolvedQuarter)

        // Close out ALL earlier concrete quarters (rank < resolvedRank), not just prevQuarter,
        // so Q1/Q2/Q3 can never remain unclosed (endedWallMs == null) after the match advances.
        if (resolvedRank > 1) {
            for ((q, existingSummary) in summaries.toMap()) {
                val qRank = concreteQuarterRank(q)
                if (qRank in 1 until resolvedRank && existingSummary.endedWallMs == null) {
                    val closed = existingSummary.copy(
                        endedWallMs = existingSummary.lastObservedWallMs.takeIf { it > 0L } ?: now.wallMs,
                        endedWallIso = existingSummary.lastObservedWallIso.ifBlank { now.wallIso },
                        endedMonoNs = existingSummary.lastObservedMonoNs.takeIf { it > 0L } ?: now.monoNs
                    )
                    matchRepository.upsertQuarterSummary(closed)
                    summaries[q] = closed
                }
            }
        } else if (prevQuarter.isConcreteQuarter() && resolvedQuarter.isConcreteQuarter() && prevQuarter != resolvedQuarter) {
            summaries[prevQuarter]?.let { prevSummary ->
                if (prevSummary.endedWallMs == null) {
                    val closedPrev = prevSummary.copy(
                        endedWallMs = now.wallMs,
                        endedWallIso = now.wallIso,
                        endedMonoNs = now.monoNs
                    )
                    matchRepository.upsertQuarterSummary(closedPrev)
                    summaries[prevQuarter] = closedPrev
                }
            }
        }

        // Reject foreign-match quarter breakdowns (e.g., an embedded Q3 Live List card "(34-33, 31-25, 14-21)"
        // appearing below our finishing Q4 match "107-96" whose closed Q1..Q3 were 38-23, 22-26, 27-15).
        val trustedQuarterScores = filterConsistentExplicitQuarterScores(
            incoming = explicitQuarterScores,
            existingSummaries = summaries,
            resolvedRank = resolvedRank,
            matchHomeScore = matchHomeScore,
            matchAwayScore = matchAwayScore
        )

        // Upsert explicit per-quarter scores ONLY if visibly reported on screen.
        // Past/closed quarters (rank < resolvedRank) stay strictly closed and never keep advancing
        // lastObservedWallMs into later quarters unless their official score actually changed.
        for ((q, scorePair) in trustedQuarterScores) {
            if (!q.isConcreteQuarter()) continue
            val qRank = concreteQuarterRank(q)
            val isPastQuarter = resolvedRank > 0 && qRank in 1 until resolvedRank
            val shouldBeClosed = isPastQuarter || isFinished
            val existing = summaries[q]
            val summary = if (existing != null) {
                val scoreChanged = existing.homeQuarterScore != scorePair.first ||
                    existing.awayQuarterScore != scorePair.second
                val alreadyClosed = existing.endedWallMs != null
                if (isPastQuarter && alreadyClosed && !scoreChanged) {
                    continue
                }
                val closedWallMs = when {
                    existing.endedWallMs != null -> existing.endedWallMs
                    shouldBeClosed -> if (isPastQuarter && existing.lastObservedWallMs > 0L) existing.lastObservedWallMs else now.wallMs
                    else -> null
                }
                val closedWallIso = when {
                    existing.endedWallIso != null -> existing.endedWallIso
                    shouldBeClosed -> if (isPastQuarter && existing.lastObservedWallIso.isNotBlank()) existing.lastObservedWallIso else now.wallIso
                    else -> null
                }
                val closedMonoNs = when {
                    existing.endedMonoNs != null -> existing.endedMonoNs
                    shouldBeClosed -> if (isPastQuarter && existing.lastObservedMonoNs > 0L) existing.lastObservedMonoNs else now.monoNs
                    else -> null
                }
                existing.copy(
                    homeQuarterScore = scorePair.first,
                    awayQuarterScore = scorePair.second,
                    lastObservedWallMs = if (isPastQuarter && alreadyClosed) existing.lastObservedWallMs else now.wallMs,
                    lastObservedWallIso = if (isPastQuarter && alreadyClosed) existing.lastObservedWallIso else now.wallIso,
                    lastObservedMonoNs = if (isPastQuarter && alreadyClosed) existing.lastObservedMonoNs else now.monoNs,
                    endedWallMs = closedWallMs,
                    endedWallIso = closedWallIso,
                    endedMonoNs = closedMonoNs
                )
            } else {
                MatchQuarterSummary(
                    id = MatchQuarterSummary.idFor(matchId, q),
                    matchId = matchId,
                    quarter = q,
                    homeQuarterScore = scorePair.first,
                    awayQuarterScore = scorePair.second,
                    startedWallMs = now.wallMs,
                    startedWallIso = now.wallIso,
                    startedMonoNs = now.monoNs,
                    lastObservedWallMs = now.wallMs,
                    lastObservedWallIso = now.wallIso,
                    lastObservedMonoNs = now.monoNs,
                    endedWallMs = if (shouldBeClosed) now.wallMs else null,
                    endedWallIso = if (shouldBeClosed) now.wallIso else null,
                    endedMonoNs = if (shouldBeClosed) now.monoNs else null
                )
            }
            matchRepository.upsertQuarterSummary(summary)
            summaries[q] = summary
        }

        if (resolvedQuarter.isConcreteQuarter() && !trustedQuarterScores.containsKey(resolvedQuarter)) {
            val existing = summaries[resolvedQuarter]
            val summary = if (existing != null) {
                existing.copy(
                    lastObservedWallMs = now.wallMs,
                    lastObservedWallIso = now.wallIso,
                    lastObservedMonoNs = now.monoNs,
                    endedWallMs = if (isFinished) existing.endedWallMs ?: now.wallMs else existing.endedWallMs,
                    endedWallIso = if (isFinished) existing.endedWallIso ?: now.wallIso else existing.endedWallIso,
                    endedMonoNs = if (isFinished) existing.endedMonoNs ?: now.monoNs else existing.endedMonoNs
                )
            } else {
                MatchQuarterSummary(
                    id = MatchQuarterSummary.idFor(matchId, resolvedQuarter),
                    matchId = matchId,
                    quarter = resolvedQuarter,
                    homeQuarterScore = null,
                    awayQuarterScore = null,
                    startedWallMs = now.wallMs,
                    startedWallIso = now.wallIso,
                    startedMonoNs = now.monoNs,
                    lastObservedWallMs = now.wallMs,
                    lastObservedWallIso = now.wallIso,
                    lastObservedMonoNs = now.monoNs,
                    endedWallMs = if (isFinished) now.wallMs else null,
                    endedWallIso = if (isFinished) now.wallIso else null,
                    endedMonoNs = if (isFinished) now.monoNs else null
                )
            }
            matchRepository.upsertQuarterSummary(summary)
            summaries[resolvedQuarter] = summary
        }

        // When match finishes (or reaches full time 48:00), ensure every open concrete quarter is definitively closed.
        if (isFinished) {
            for ((q, existingSummary) in summaries.toMap()) {
                if (q.isConcreteQuarter() && existingSummary.endedWallMs == null) {
                    val closed = existingSummary.copy(
                        endedWallMs = now.wallMs,
                        endedWallIso = now.wallIso,
                        endedMonoNs = now.monoNs
                    )
                    matchRepository.upsertQuarterSummary(closed)
                    summaries[q] = closed
                }
            }
        }
    }

    private suspend fun recordScoringEvents(
        matchId: String,
        sessionId: String,
        state: MatchTrackerCacheEntry,
        updatedMatch: MatchRecord,
        parsed: ParsedScreenResult,
        resolvedQuarter: QuarterSegment,
        now: TimeSnapshot
    ): Int {
        var recorded = 0
        val explicitSidesCovered = mutableSetOf<TeamSide>()

        for (line in parsed.explicitScoringLines) {
            val rawLineQuarter = if (line.quarter != QuarterSegment.UNKNOWN) line.quarter else resolvedQuarter
            val lineQuarter = if (
                rawLineQuarter.isConcreteQuarter() &&
                resolvedQuarter.isConcreteQuarter() &&
                concreteQuarterRank(rawLineQuarter) < concreteQuarterRank(resolvedQuarter)
            ) {
                resolvedQuarter
            } else {
                rawLineQuarter
            }
            val sig = buildExplicitSignature(
                quarter = lineQuarter,
                teamSide = line.teamSide,
                pointsScored = line.pointsScored,
                minute = line.matchMinute,
                second = line.matchSecond,
                rawText = line.rawSourceText
            )
            if (!state.seenExplicitSignatures.add(sig)) continue

            val seq = state.nextScoringSequence++
            matchRepository.appendScoringEvent(
                ScoringEventRecord(
                    eventId = UUID.randomUUID().toString(),
                    matchId = matchId,
                    sessionId = sessionId,
                    quarter = lineQuarter,
                    scoringTeamName = line.teamName,
                    teamSide = line.teamSide,
                    matchMinute = line.matchMinute,
                    matchSecond = line.matchSecond,
                    pointsScored = line.pointsScored,
                    homeScoreAfter = line.homeScoreAfter ?: updatedMatch.homeScore,
                    awayScoreAfter = line.awayScoreAfter ?: updatedMatch.awayScore,
                    sequenceIndex = seq,
                    observedWallMs = now.wallMs,
                    observedWallIso = now.wallIso,
                    observedMonoNs = now.monoNs,
                    sourceReportedTime = line.sourceReportedTime ?: parsed.sourceReportedClock,
                    rawSourceText = line.rawSourceText
                )
            )
            explicitSidesCovered.add(line.teamSide)
            recorded += 1
        }

        // Delta-based detection only when prevScore != null and delta in 1..4
        val prevHome = state.lastKnownHomeScore
        val newHome = parsed.homeScore
        if (prevHome != null && newHome != null && newHome > prevHome && TeamSide.HOME !in explicitSidesCovered) {
            val delta = newHome - prevHome
            if (delta in 1..4) {
                val eventQuarter = resolveDeltaScoringQuarter(
                    side = TeamSide.HOME,
                    delta = delta,
                    currentQuarterScores = parsed.explicitQuarterScores,
                    previousQuarterScores = state.lastKnownQuarterScores,
                    fallbackQuarter = resolvedQuarter
                )
                val seq = state.nextScoringSequence++
                matchRepository.appendScoringEvent(
                    ScoringEventRecord(
                        eventId = UUID.randomUUID().toString(),
                        matchId = matchId,
                        sessionId = sessionId,
                        quarter = eventQuarter,
                        scoringTeamName = updatedMatch.homeTeamName,
                        teamSide = TeamSide.HOME,
                        matchMinute = parsed.matchMinute,
                        matchSecond = parsed.matchSecond,
                        pointsScored = delta,
                        homeScoreAfter = newHome,
                        awayScoreAfter = parsed.awayScore ?: state.lastKnownAwayScore,
                        sequenceIndex = seq,
                        observedWallMs = now.wallMs,
                        observedWallIso = now.wallIso,
                        observedMonoNs = now.monoNs,
                        sourceReportedTime = parsed.sourceReportedClock,
                        rawSourceText = "${updatedMatch.homeTeamName} +$delta ($newHome-${parsed.awayScore ?: state.lastKnownAwayScore ?: "?"})"
                    )
                )
                recorded += 1
            }
            // Note: if delta > 4 (e.g., returning after missed quarters), we intentionally do NOT fabricate a bogus +delta ScoringEventRecord.
        }

        val prevAway = state.lastKnownAwayScore
        val newAway = parsed.awayScore
        if (prevAway != null && newAway != null && newAway > prevAway && TeamSide.AWAY !in explicitSidesCovered) {
            val delta = newAway - prevAway
            if (delta in 1..4) {
                val eventQuarter = resolveDeltaScoringQuarter(
                    side = TeamSide.AWAY,
                    delta = delta,
                    currentQuarterScores = parsed.explicitQuarterScores,
                    previousQuarterScores = state.lastKnownQuarterScores,
                    fallbackQuarter = resolvedQuarter
                )
                val seq = state.nextScoringSequence++
                matchRepository.appendScoringEvent(
                    ScoringEventRecord(
                        eventId = UUID.randomUUID().toString(),
                        matchId = matchId,
                        sessionId = sessionId,
                        quarter = eventQuarter,
                        scoringTeamName = updatedMatch.awayTeamName,
                        teamSide = TeamSide.AWAY,
                        matchMinute = parsed.matchMinute,
                        matchSecond = parsed.matchSecond,
                        pointsScored = delta,
                        homeScoreAfter = parsed.homeScore ?: state.lastKnownHomeScore,
                        awayScoreAfter = newAway,
                        sequenceIndex = seq,
                        observedWallMs = now.wallMs,
                        observedWallIso = now.wallIso,
                        observedMonoNs = now.monoNs,
                        sourceReportedTime = parsed.sourceReportedClock,
                        rawSourceText = "${updatedMatch.awayTeamName} +$delta (${parsed.homeScore ?: state.lastKnownHomeScore ?: "?"}-$newAway)"
                    )
                )
                recorded += 1
            }
        }

        return recorded
    }

    private suspend fun recordOddsEntries(
        matchId: String,
        sessionId: String,
        state: MatchTrackerCacheEntry,
        entries: List<ParsedOddsEntry>,
        resolvedQuarter: QuarterSegment,
        now: TimeSnapshot,
        sourceReportedTime: String?,
        allowRemovalDetection: Boolean,
        visibleMarketHeaders: Set<String>
    ): Int {
        var recorded = 0
        val currentByScope = linkedMapOf<Pair<QuarterSegment, String>, MutableSet<String>>()

        val resolvedRank = concreteQuarterRank(resolvedQuarter)
        for (entry in entries) {
            val rawTargetQuarter = entry.quarter ?: if (resolvedQuarter.isConcreteQuarter()) {
                resolvedQuarter
            } else {
                QuarterSegment.OVERALL
            }
            // Closed-quarter write guard: once a match has moved to a later quarter (e.g., Q4 at 46:19),
            // live odds can NEVER belong to an already-finished quarter (Q1/Q2/Q3). Re-route leaked past-quarter
            // odds to OVERALL while still allowing future quarter tabs (e.g., Q4 odds while match is in Q3).
            val targetQuarter = if (
                resolvedRank > 1 &&
                rawTargetQuarter.isConcreteQuarter() &&
                concreteQuarterRank(rawTargetQuarter) in 1 until resolvedRank
            ) {
                QuarterSegment.OVERALL
            } else {
                rawTargetQuarter
            }
            val scopeKey = targetQuarter to entry.marketName
            currentByScope.getOrPut(scopeKey) { linkedSetOf() }.add(entry.selectionName)

            val latestInQuarter = matchRepository.getLatestOddsForOption(
                matchId = matchId,
                quarter = targetQuarter,
                marketName = entry.marketName,
                selectionName = entry.selectionName
            )
            if (isEquivalentOdds(latestInQuarter, entry)) continue

            val latest = latestInQuarter ?: matchRepository.getOddsHistory(matchId).lastOrNull {
                it.marketName == entry.marketName && it.selectionName == entry.selectionName
            }

            val seq = state.nextOddsSequence++
            val record = OddsHistoryRecord(
                oddsId = UUID.randomUUID().toString(),
                matchId = matchId,
                sessionId = sessionId,
                quarter = targetQuarter,
                marketName = entry.marketName,
                selectionName = entry.selectionName,
                oddsValueRaw = entry.oddsValueRaw,
                oddsValueNumeric = entry.oddsValueNumeric,
                previousOddsRaw = latest?.oddsValueRaw,
                previousOddsNumeric = latest?.oddsValueNumeric,
                newOddsRaw = entry.oddsValueRaw,
                newOddsNumeric = entry.oddsValueNumeric,
                sequenceIndex = seq,
                observedWallMs = now.wallMs,
                observedWallIso = now.wallIso,
                observedMonoNs = now.monoNs,
                sourceReportedTime = sourceReportedTime
            )
            if (matchRepository.appendOddsIfChanged(record)) {
                recorded += 1
            }
        }

        // Track dynamic option removals ONLY when the match header is uncollapsed and the market's own header is visible
        // so scrolling through long Total/Handicap lists never falsely marks off-screen rows as REMOVED.
        if (allowRemovalDetection) {
            for ((scopeKey, currentSelections) in currentByScope) {
                if (scopeKey.second !in visibleMarketHeaders) continue
                val previousSelections = state.activeMarketSelections[scopeKey]
                if (previousSelections != null) {
                    val removedSelections = previousSelections - currentSelections
                    for (removed in removedSelections) {
                        val latest = matchRepository.getLatestOddsForOption(
                            matchId = matchId,
                            quarter = scopeKey.first,
                            marketName = scopeKey.second,
                            selectionName = removed
                        )
                        if (latest != null && latest.oddsValueRaw != OPTION_REMOVED_TOKEN) {
                            val seq = state.nextOddsSequence++
                            val removalRecord = OddsHistoryRecord(
                                oddsId = UUID.randomUUID().toString(),
                                matchId = matchId,
                                sessionId = sessionId,
                                quarter = scopeKey.first,
                                marketName = scopeKey.second,
                                selectionName = removed,
                                oddsValueRaw = OPTION_REMOVED_TOKEN,
                                oddsValueNumeric = null,
                                previousOddsRaw = latest.oddsValueRaw,
                                previousOddsNumeric = latest.oddsValueNumeric,
                                newOddsRaw = OPTION_REMOVED_TOKEN,
                                newOddsNumeric = null,
                                sequenceIndex = seq,
                                observedWallMs = now.wallMs,
                                observedWallIso = now.wallIso,
                                observedMonoNs = now.monoNs,
                                sourceReportedTime = sourceReportedTime
                            )
                            if (matchRepository.appendOddsIfChanged(removalRecord)) {
                                recorded += 1
                            }
                        }
                    }
                }
                state.activeMarketSelections[scopeKey] = currentSelections.toMutableSet()
            }
        }

        return recorded
    }

    private fun isEquivalentOdds(latest: OddsHistoryRecord?, incoming: ParsedOddsEntry): Boolean {
        if (latest == null) return false
        val latestNorm = PersianTextNormalizer.normalizeForNumericParsing(latest.oddsValueRaw).trim()
        val incomingNorm = PersianTextNormalizer.normalizeForNumericParsing(incoming.oddsValueRaw).trim()
        if (latestNorm == incomingNorm) return true
        val prevNum = latest.oddsValueNumeric
        val newNum = incoming.oddsValueNumeric
        if (prevNum != null && newNum != null && abs(prevNum - newNum) < 1e-6) return true
        return false
    }

    private fun buildExplicitSignature(
        quarter: QuarterSegment,
        teamSide: TeamSide,
        pointsScored: Int?,
        minute: Int?,
        second: Int?,
        rawText: String
    ): String {
        val normText = PersianTextNormalizer.normalizePersianChars(rawText).trim().lowercase()
        return "${quarter.name}|${teamSide.name}|${pointsScored ?: "null"}|${minute ?: "null"}:${second ?: "null"}|$normText"
    }

    private fun filterConsistentExplicitQuarterScores(
        incoming: Map<QuarterSegment, Pair<Int, Int>>,
        existingSummaries: Map<QuarterSegment, MatchQuarterSummary>,
        resolvedRank: Int,
        matchHomeScore: Int?,
        matchAwayScore: Int?
    ): Map<QuarterSegment, Pair<Int, Int>> {
        if (incoming.isEmpty()) return emptyMap()

        val concreteIncoming = incoming.filterKeys { it.isConcreteQuarter() }
        if (concreteIncoming.isEmpty()) return emptyMap()

        // Guard 1: Check whether incoming is a contiguous Q1..Qk breakdown from 1xBet "(q1, q2, ...)"
        val ordered = listOf(QuarterSegment.Q1, QuarterSegment.Q2, QuarterSegment.Q3, QuarterSegment.Q4)
        var contiguousCount = 0
        var sumH = 0
        var sumA = 0
        for (q in ordered) {
            val pair = concreteIncoming[q] ?: break
            contiguousCount++
            sumH += pair.first
            sumA += pair.second
        }
        val isContiguousFromQ1 = contiguousCount == concreteIncoming.size && contiguousCount > 0

        // Once a match has reached Q4 (or Q3), a contiguous multi-quarter breakdown from THIS match
        // never shrinks backwards (e.g., 3 pairs "(34-33, 31-25, 14-21)" arriving while match is in Q4).
        // (Allow single-quarter explicit box scores like "کوارتر ۱: 22-18" when contiguousCount == 1 and Q1 had no score yet.)
        if (isContiguousFromQ1 && contiguousCount >= 2 && resolvedRank > contiguousCount) {
            val alreadyHasCurrentQuarterScore = ordered.getOrNull(resolvedRank - 1)
                ?.let { existingSummaries[it] }
                ?.let { it.homeQuarterScore != null && it.awayQuarterScore != null } == true
            if (alreadyHasCurrentQuarterScore) {
                return emptyMap()
            }
        }

        // Guard 2: Closed past quarters (rank < resolvedRank) with recorded scores cannot suddenly shift
        // by > 3 points — a larger jump proves the breakdown belongs to another live match card.
        for ((q, scorePair) in concreteIncoming) {
            val qRank = concreteQuarterRank(q)
            val existing = existingSummaries[q] ?: continue
            if (resolvedRank > 0 &&
                qRank in 1 until resolvedRank &&
                existing.endedWallMs != null &&
                existing.homeQuarterScore != null &&
                existing.awayQuarterScore != null
            ) {
                val homeDiff = abs(scorePair.first - existing.homeQuarterScore!!)
                val awayDiff = abs(scorePair.second - existing.awayQuarterScore!!)
                if (homeDiff > 3 || awayDiff > 3) {
                    return emptyMap()
                }
            }
        }

        // Guard 3: Total-score consistency check for contiguous breakdowns matching the current quarter rank
        if (isContiguousFromQ1 && matchHomeScore != null && matchAwayScore != null && contiguousCount == resolvedRank) {
            val invalidSum = if (contiguousCount < 4) {
                abs(sumH - matchHomeScore) > 4 || abs(sumA - matchAwayScore) > 4
            } else {
                // In Q4, Overtime can add points above Q1..Q4 sum, so sum must never exceed total score + 4
                sumH > matchHomeScore + 4 || sumA > matchAwayScore + 4
            }
            if (invalidSum) {
                return emptyMap()
            }
        }

        return concreteIncoming
    }

    private fun sanitizeRegressedScores(
        parsed: ParsedScreenResult,
        state: MatchTrackerCacheEntry
    ): ParsedScreenResult {
        val prevHome = state.lastKnownHomeScore
        val prevAway = state.lastKnownAwayScore
        val incomingHome = parsed.homeScore
        val incomingAway = parsed.awayScore
        // Reject bogus sudden score drops (> 3 pts, e.g., transient misread of a single quarter score or clock)
        // so lastKnownHomeScore/AwayScore never get corrupted and drop the next real basket.
        val bogusHomeDrop = prevHome != null && incomingHome != null && incomingHome < prevHome - 3
        val bogusAwayDrop = prevAway != null && incomingAway != null && incomingAway < prevAway - 3
        if (!bogusHomeDrop && !bogusAwayDrop) return parsed
        return parsed.copy(
            homeScore = if (bogusHomeDrop) null else incomingHome,
            awayScore = if (bogusAwayDrop) null else incomingAway
        )
    }

    private fun recordKnownQuarterScores(
        state: MatchTrackerCacheEntry,
        explicitQuarterScores: Map<QuarterSegment, Pair<Int, Int>>
    ) {
        for ((q, pair) in explicitQuarterScores) {
            if (q.isConcreteQuarter()) {
                state.lastKnownQuarterScores[q] = pair
            }
        }
    }

    private fun resolveDeltaScoringQuarter(
        side: TeamSide,
        delta: Int,
        currentQuarterScores: Map<QuarterSegment, Pair<Int, Int>>,
        previousQuarterScores: Map<QuarterSegment, Pair<Int, Int>>,
        fallbackQuarter: QuarterSegment
    ): QuarterSegment {
        if (currentQuarterScores.isEmpty() || previousQuarterScores.isEmpty()) return fallbackQuarter
        val fallbackRank = concreteQuarterRank(fallbackQuarter)
        val matchingQuarters = currentQuarterScores.entries.mapNotNull { (q, newPair) ->
            if (!q.isConcreteQuarter()) return@mapNotNull null
            val qRank = concreteQuarterRank(q)
            // Only consider the current quarter or the immediately preceding quarter right at a boundary (e.g., late Q1 free throw at 12:01)
            if (fallbackRank > 0 && qRank !in (fallbackRank - 1)..fallbackRank) return@mapNotNull null
            val prevPair = previousQuarterScores[q]
            val prevVal = when (side) {
                TeamSide.HOME -> prevPair?.first ?: 0
                TeamSide.AWAY -> prevPair?.second ?: 0
                TeamSide.UNKNOWN -> return@mapNotNull null
            }
            val newVal = when (side) {
                TeamSide.HOME -> newPair.first
                TeamSide.AWAY -> newPair.second
                TeamSide.UNKNOWN -> return@mapNotNull null
            }
            if (newVal - prevVal == delta) q else null
        }
        return if (matchingQuarters.size == 1) matchingQuarters.first() else fallbackQuarter
    }

    private fun sanitizeRegressedClock(
        parsed: ParsedScreenResult,
        state: MatchTrackerCacheEntry
    ): ParsedScreenResult {
        if (!parsed.isElapsedClock || parsed.matchMinute == null) return parsed
        val maxPrev = state.maxObservedElapsedSeconds ?: return parsed
        val incomingSec = parsed.matchMinute * 60 + (parsed.matchSecond ?: 0)
        // Reject bogus large backwards elapsed-clock jumps (e.g. 46:19 -> 20:45 phone/wall clock leak)
        if (incomingSec + 15 < maxPrev) {
            return parsed.copy(
                sourceReportedClock = null,
                isElapsedClock = false,
                matchMinute = null,
                matchSecond = null,
                quarter = state.lastKnownQuarter
            )
        }
        return parsed
    }

    private fun recordMaxElapsedSeconds(
        state: MatchTrackerCacheEntry,
        parsed: ParsedScreenResult
    ) {
        if (parsed.isElapsedClock && parsed.matchMinute != null) {
            val sec = parsed.matchMinute * 60 + (parsed.matchSecond ?: 0)
            val currentMax = state.maxObservedElapsedSeconds
            if (currentMax == null || sec >= currentMax) {
                state.maxObservedElapsedSeconds = sec
            }
        }
    }

    private fun isElapsedClockAtFullTime(parsed: ParsedScreenResult): Boolean =
        parsed.isElapsedClock &&
            parsed.matchMinute != null &&
            (parsed.matchMinute * 60 + (parsed.matchSecond ?: 0)) >= 48 * 60

    private fun resolveMonotonicMatchQuarter(
        parsed: ParsedScreenResult,
        prevQuarter: QuarterSegment
    ): QuarterSegment {
        val explicitMax = parsed.explicitQuarterScores.keys
            .filter { it.isConcreteQuarter() }
            .maxByOrNull { concreteQuarterRank(it) }
        var candidate = parsed.quarter
        if (explicitMax != null && concreteQuarterRank(explicitMax) > concreteQuarterRank(candidate)) {
            candidate = explicitMax
        }
        if (candidate == QuarterSegment.UNKNOWN) return prevQuarter

        // Unconditional monotonic quarter guard: once a match reaches Q3 or Q4 (e.g. 46:19),
        // it must NEVER regress backwards into a closed quarter (Q1/Q2/Q3), even if a transient
        // tab or clock glitch briefly emits an earlier value.
        val prevRank = concreteQuarterRank(prevQuarter)
        val candRank = concreteQuarterRank(candidate)
        if (prevRank > 0 && candRank in 1 until prevRank) {
            return prevQuarter
        }
        return candidate
    }

    private fun concreteQuarterRank(quarter: QuarterSegment): Int = when (quarter) {
        QuarterSegment.Q1 -> 1
        QuarterSegment.Q2 -> 2
        QuarterSegment.Q3 -> 3
        QuarterSegment.Q4 -> 4
        else -> 0
    }

    private fun formatScoreClockContext(
        clock: String?,
        homeScore: Int?,
        awayScore: Int?
    ): String? {
        val parts = mutableListOf<String>()
        if (!clock.isNullOrBlank()) parts.add(clock.trim())
        if (homeScore != null && awayScore != null) parts.add("امتیاز $homeScore:$awayScore")
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" | ")
    }

    companion object {
        const val MAX_CACHED_MATCH_STATES = 250
        const val OPTION_REMOVED_TOKEN = "REMOVED"
    }
}
