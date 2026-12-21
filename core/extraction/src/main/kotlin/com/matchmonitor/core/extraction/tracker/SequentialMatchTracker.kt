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
    var nextScoringSequence: Int,
    var nextOddsSequence: Int,
    val seenExplicitSignatures: MutableSet<String>,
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
            val prevQuarter = activeState?.lastKnownQuarter ?: QuarterSegment.UNKNOWN
            val resolvedQuarter = resolveMonotonicMatchQuarter(parsed, prevQuarter)

            var scoringCount = 0
            var oddsCount = 0
            var resultingMatch = activeState?.match

            val isCollapsedActiveMatchScreen = currentMatchId != null &&
                activeState != null &&
                parsed.homeScore != null &&
                parsed.awayScore != null &&
                (
                    parsed.sourceReportedClock != null ||
                        parsed.activeMarketQuarter != null ||
                        parsed.oddsEntries.isNotEmpty() ||
                        parsed.explicitQuarterScores.isNotEmpty()
                    )

            if (isCollapsedActiveMatchScreen && currentMatchId != null && activeState != null) {
                val mergedStatus = when {
                    parsed.status == MatchStatus.FINISHED -> MatchStatus.FINISHED
                    activeState.match.status == MatchStatus.FINISHED -> MatchStatus.FINISHED
                    parsed.status == MatchStatus.IN_PROGRESS -> MatchStatus.IN_PROGRESS
                    else -> activeState.match.status
                }
                val mergedHomeScore = parsed.homeScore ?: activeState.match.homeScore
                val mergedAwayScore = parsed.awayScore ?: activeState.match.awayScore
                val mergedClock = parsed.sourceReportedClock ?: activeState.match.sourceReportedClock
                val mergedDate = parsed.sourceReportedDate ?: activeState.match.sourceReportedDate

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
                    isFinished = mergedStatus == MatchStatus.FINISHED,
                    explicitQuarterScores = parsed.explicitQuarterScores,
                    now = now
                )
                scoringCount = recordScoringEvents(
                    matchId = currentMatchId,
                    sessionId = sessionId,
                    state = activeState,
                    updatedMatch = updatedMatch,
                    parsed = parsed,
                    resolvedQuarter = resolvedQuarter,
                    now = now
                )
                if (parsed.oddsEntries.isNotEmpty()) {
                    val scoreSnapshot = formatScoreClockContext(
                        clock = mergedClock ?: mergedDate,
                        homeScore = mergedHomeScore,
                        awayScore = mergedAwayScore
                    )
                    oddsCount = recordOddsEntries(
                        matchId = currentMatchId,
                        sessionId = sessionId,
                        state = activeState,
                        entries = parsed.oddsEntries,
                        resolvedQuarter = resolvedQuarter,
                        now = now,
                        sourceReportedTime = scoreSnapshot,
                        allowRemovalDetection = false,
                        visibleMarketHeaders = emptySet()
                    )
                }
                activeState.match = updatedMatch
                if (parsed.homeScore != null) activeState.lastKnownHomeScore = parsed.homeScore
                if (parsed.awayScore != null) activeState.lastKnownAwayScore = parsed.awayScore
                activeState.lastKnownQuarter = resolvedQuarter
                stateController.updateActiveMatch(updatedMatch)
                resultingMatch = updatedMatch
            } else if (currentMatchId != null && activeState != null && parsed.oddsEntries.isNotEmpty()) {
                val scoreSnapshot = formatScoreClockContext(
                    clock = parsed.sourceReportedClock ?: activeState.match.sourceReportedClock ?: parsed.sourceReportedDate,
                    homeScore = parsed.homeScore ?: activeState.lastKnownHomeScore,
                    awayScore = parsed.awayScore ?: activeState.lastKnownAwayScore
                )
                oddsCount = recordOddsEntries(
                    matchId = currentMatchId,
                    sessionId = sessionId,
                    state = activeState,
                    entries = parsed.oddsEntries,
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
                    rawText = parsed.rawText,
                    labeledPairs = parsed.labeledPairs,
                    observedWallMs = now.wallMs,
                    observedWallIso = now.wallIso,
                    observedMonoNs = now.monoNs,
                    sourceReportedTime = parsed.sourceReportedClock ?: parsed.sourceReportedDate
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

        val prevQuarter = state.lastKnownQuarter
        val resolvedQuarter = resolveMonotonicMatchQuarter(parsed, prevQuarter)

        val mergedStatus = when {
            parsed.status == MatchStatus.FINISHED -> MatchStatus.FINISHED
            state.match.status == MatchStatus.FINISHED -> MatchStatus.FINISHED
            parsed.status == MatchStatus.IN_PROGRESS -> MatchStatus.IN_PROGRESS
            else -> state.match.status
        }

        val mergedHomeScore = parsed.homeScore ?: state.match.homeScore
        val mergedAwayScore = parsed.awayScore ?: state.match.awayScore
        val mergedDate = parsed.sourceReportedDate ?: state.match.sourceReportedDate
        val mergedClock = parsed.sourceReportedClock ?: state.match.sourceReportedClock
        val mergedTitle = parsed.title ?: state.match.title.ifBlank {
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
            isFinished = mergedStatus == MatchStatus.FINISHED,
            explicitQuarterScores = parsed.explicitQuarterScores,
            now = now
        )

        // Scoring events (explicit lines + bounded 1..4 delta detection)
        val scoringCount = recordScoringEvents(
            matchId = matchId,
            sessionId = sessionId,
            state = state,
            updatedMatch = updatedMatch,
            parsed = parsed,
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
            entries = parsed.oddsEntries,
            resolvedQuarter = resolvedQuarter,
            now = now,
            sourceReportedTime = scoreClockContext,
            allowRemovalDetection = true,
            visibleMarketHeaders = parsed.visibleMarketHeaders
        )

        // Update state cache after event detection
        state.match = updatedMatch
        if (parsed.homeScore != null) state.lastKnownHomeScore = parsed.homeScore
        if (parsed.awayScore != null) state.lastKnownAwayScore = parsed.awayScore
        state.lastKnownQuarter = resolvedQuarter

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
                rawText = parsed.rawText,
                labeledPairs = parsed.labeledPairs,
                observedWallMs = now.wallMs,
                observedWallIso = now.wallIso,
                observedMonoNs = now.monoNs,
                sourceReportedTime = parsed.sourceReportedClock ?: parsed.sourceReportedDate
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

            val entry = MatchTrackerCacheEntry(
                match = existingInRepo,
                lastKnownHomeScore = existingInRepo.homeScore,
                lastKnownAwayScore = existingInRepo.awayScore,
                lastKnownQuarter = existingInRepo.currentQuarter,
                nextScoringSequence = maxEventSeq + 1,
                nextOddsSequence = maxOddsSeq + 1,
                seenExplicitSignatures = seenSignatures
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
        now: TimeSnapshot
    ) {
        val summaries = matchRepository.getQuarterSummaries(matchId)
            .associateBy { it.quarter }
            .toMutableMap()

        // Close out previous concrete quarter first and keep closed state in summaries map
        if (prevQuarter.isConcreteQuarter() && resolvedQuarter.isConcreteQuarter() && prevQuarter != resolvedQuarter) {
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

        // Upsert explicit per-quarter scores ONLY if visibly reported on screen,
        // preserving any closed ended* timestamps on that quarter summary.
        for ((q, scorePair) in explicitQuarterScores) {
            if (!q.isConcreteQuarter()) continue
            val existing = summaries[q]
            val summary = if (existing != null) {
                existing.copy(
                    homeQuarterScore = scorePair.first,
                    awayQuarterScore = scorePair.second,
                    lastObservedWallMs = now.wallMs,
                    lastObservedWallIso = now.wallIso,
                    lastObservedMonoNs = now.monoNs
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
                    lastObservedMonoNs = now.monoNs
                )
            }
            matchRepository.upsertQuarterSummary(summary)
            summaries[q] = summary
        }

        if (resolvedQuarter.isConcreteQuarter() && !explicitQuarterScores.containsKey(resolvedQuarter)) {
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
            val lineQuarter = if (line.quarter != QuarterSegment.UNKNOWN) line.quarter else resolvedQuarter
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
                val seq = state.nextScoringSequence++
                matchRepository.appendScoringEvent(
                    ScoringEventRecord(
                        eventId = UUID.randomUUID().toString(),
                        matchId = matchId,
                        sessionId = sessionId,
                        quarter = resolvedQuarter,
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
                val seq = state.nextScoringSequence++
                matchRepository.appendScoringEvent(
                    ScoringEventRecord(
                        eventId = UUID.randomUUID().toString(),
                        matchId = matchId,
                        sessionId = sessionId,
                        quarter = resolvedQuarter,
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

        for (entry in entries) {
            val targetQuarter = entry.quarter ?: if (resolvedQuarter.isConcreteQuarter()) {
                resolvedQuarter
            } else {
                QuarterSegment.OVERALL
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

    private fun resolveMonotonicMatchQuarter(
        parsed: ParsedScreenResult,
        prevQuarter: QuarterSegment
    ): QuarterSegment {
        val candidate = parsed.quarter
        if (candidate == QuarterSegment.UNKNOWN) return prevQuarter
        // Elapsed clock ("time elapsed" / "زمان سپری شده") is authoritative (0..12 Q1, 12..24 Q2, 24..36 Q3, 36..48 Q4).
        if (parsed.isElapsedClock && parsed.matchMinute != null) {
            return candidate
        }
        // Prevent transient tab glitches from regressing a match backwards (e.g., Q4 -> Q2/Q3 when Q4 odds close).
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
