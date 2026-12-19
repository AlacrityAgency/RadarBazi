package com.matchmonitor.core.ai.analytics

import com.matchmonitor.core.model.AnalyticsReadStore
import com.matchmonitor.core.model.IntervalPrecision
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.TeamSide
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class MatchAnalyticsCalculator @Inject constructor(
    private val readStore: AnalyticsReadStore
) {

    suspend fun analyzeMatch(
        matchId: String,
        correlationWindowMs: Long = DEFAULT_CORRELATION_WINDOW_MS
    ): MatchAnalyticsReport? {
        val match = readStore.getMatchById(matchId) ?: return null
        val summaries = readStore.getQuarterSummaries(matchId)
        val events = readStore.getScoringEvents(matchId)
        val odds = readStore.getOddsHistory(matchId)
        return computeMatchReport(
            match = match,
            quarterSummaries = summaries,
            scoringEvents = events,
            oddsHistory = odds,
            correlationWindowMs = correlationWindowMs
        )
    }

    suspend fun analyzeScope(
        scopeMatchIds: List<String> = emptyList(),
        batchSize: Int = 15,
        correlationWindowMs: Long = DEFAULT_CORRELATION_WINDOW_MS
    ): ScopeAnalyticsResult {
        val safeBatchSize = batchSize.coerceAtLeast(1)
        val orderedIds = readStore.getOrderedMatchIds(scopeMatchIds)
        if (orderedIds.isEmpty()) {
            return ScopeAnalyticsResult(
                reports = emptyList(),
                globalRollup = buildGlobalRollup(emptyList())
            )
        }

        val reports = mutableListOf<MatchAnalyticsReport>()
        for (chunk in orderedIds.chunked(safeBatchSize)) {
            val matchesById = readStore.getMatchesByIds(chunk).associateBy { it.matchId }
            val summariesByMatch = readStore.getQuarterSummariesForMatches(chunk)
            val eventsByMatch = readStore.getScoringEventsForMatches(chunk)
            val oddsByMatch = readStore.getOddsHistoryForMatches(chunk)

            for (id in chunk) {
                val match = matchesById[id] ?: continue
                reports += computeMatchReport(
                    match = match,
                    quarterSummaries = summariesByMatch[id].orEmpty(),
                    scoringEvents = eventsByMatch[id].orEmpty(),
                    oddsHistory = oddsByMatch[id].orEmpty(),
                    correlationWindowMs = correlationWindowMs
                )
            }
        }

        return ScopeAnalyticsResult(
            reports = reports,
            globalRollup = buildGlobalRollup(reports)
        )
    }

    fun computeMatchReport(
        match: MatchRecord,
        quarterSummaries: List<MatchQuarterSummary>,
        scoringEvents: List<ScoringEventRecord>,
        oddsHistory: List<OddsHistoryRecord>,
        correlationWindowMs: Long = DEFAULT_CORRELATION_WINDOW_MS
    ): MatchAnalyticsReport {
        val obsSortedEvents = scoringEvents.sortedWith(scoringObservationComparator)
        val clockSortedEvents = scoringEvents.sortedWith(scoringMatchClockComparator)

        val earliestObs = obsSortedEvents.firstOrNull()?.toScorerSummary(match)
        val latestObs = obsSortedEvents.lastOrNull()?.toScorerSummary(match)

        val clockPresentEvents = clockSortedEvents.filter { it.matchMinute != null && it.matchSecond != null }
        val earliestClock = clockPresentEvents.firstOrNull()?.toScorerSummary(match)
        val latestClock = clockPresentEvents.lastOrNull()?.toScorerSummary(match)

        val intervals = computeInterScoreIntervals(obsSortedEvents)
        val quarterTrends = computeQuarterTrends(quarterSummaries, obsSortedEvents)
        val pointsBreakdown = computePointsBreakdown(obsSortedEvents)
        val oddsAnalytics = computeOddsAnalytics(oddsHistory)
        val correlations = computeScoringOddsCorrelations(
            events = obsSortedEvents,
            oddsAnalytics = oddsAnalytics,
            windowMs = correlationWindowMs
        )

        return MatchAnalyticsReport(
            match = match,
            quarterSummaries = quarterSummaries.sortedBy { quarterSortRank(it.quarter) },
            eventsByObservationOrder = obsSortedEvents,
            eventsByMatchClockOrder = clockSortedEvents,
            earliestScorer = earliestObs,
            latestScorer = latestObs,
            earliestScorerByMatchClock = earliestClock,
            latestScorerByMatchClock = latestClock,
            interScoreIntervals = intervals,
            quarterTrends = quarterTrends,
            pointsBreakdown = pointsBreakdown,
            chronologicalOddsChanges = oddsAnalytics,
            scoringOddsCorrelations = correlations
        )
    }

    fun buildGlobalRollup(reports: List<MatchAnalyticsReport>): GlobalAnalyticsRollup {
        var totalEvents = 0
        var totalOdds = 0
        var totalCorrelated = 0
        var twoPt = 0
        var threePt = 0
        var otherPt = 0
        var unknownPt = 0
        var homeTwo = 0
        var homeThree = 0
        var awayTwo = 0
        var awayThree = 0
        var matchesWithUnknownPoints = 0
        var matchesWithMissingClock = 0

        val quarterAgg = linkedMapOf<QuarterSegment, MutableQuarterAgg>().apply {
            for (q in concreteQuarters) {
                put(q, MutableQuarterAgg(q))
            }
        }

        val allScorers = mutableListOf<ScorerSummary>()
        val allSwings = mutableListOf<OddsSwingSummary>()

        for (report in reports) {
            totalEvents += report.eventsByObservationOrder.size
            totalOdds += report.chronologicalOddsChanges.size
            totalCorrelated += report.scoringOddsCorrelations.sumOf { it.correlatedOdds.size }

            val pb = report.pointsBreakdown
            twoPt += pb.twoPointCount
            threePt += pb.threePointCount
            otherPt += pb.otherPointsCount
            unknownPt += pb.unknownPointsCount
            homeTwo += pb.homeTwoPointCount
            homeThree += pb.homeThreePointCount
            awayTwo += pb.awayTwoPointCount
            awayThree += pb.awayThreePointCount

            if (pb.unknownPointsCount > 0) matchesWithUnknownPoints++
            if (report.eventsByObservationOrder.any { it.matchMinute == null || it.matchSecond == null }) {
                matchesWithMissingClock++
            }

            for (qt in report.quarterTrends) {
                val agg = quarterAgg[qt.quarter] ?: continue
                agg.homeEventPoints += qt.homeEventPoints
                agg.awayEventPoints += qt.awayEventPoints
                agg.unknownSideEventPoints += qt.unknownSideEventPoints
                agg.totalKnownEventPoints += qt.totalKnownEventPoints
                agg.eventCount += qt.eventCount
                agg.unknownPointsEventCount += qt.unknownPointsEventCount
            }

            report.earliestScorer?.let { allScorers += it }
            report.latestScorer?.let { if (it.eventId != report.earliestScorer?.eventId) allScorers += it }

            for (oc in report.chronologicalOddsChanges) {
                val delta = oc.numericDelta ?: continue
                allSwings += OddsSwingSummary(
                    matchId = report.match.matchId,
                    matchTitle = report.match.title,
                    quarter = oc.odds.quarter,
                    marketName = oc.odds.marketName,
                    selectionName = oc.odds.selectionName,
                    previousRaw = oc.odds.previousOddsRaw,
                    newRaw = oc.odds.newOddsRaw,
                    numericDelta = delta,
                    observedWallIso = oc.odds.observedWallIso
                )
            }
        }

        val sortedScorers = allScorers.sortedWith { a, b ->
            compareObservationTime(
                aSession = a.sessionId,
                aWallMs = a.observedWallMs,
                aMonoNs = a.observedMonoNs,
                aSeq = 0,
                aId = a.eventId,
                bSession = b.sessionId,
                bWallMs = b.observedWallMs,
                bMonoNs = b.observedMonoNs,
                bSeq = 0,
                bId = b.eventId
            )
        }

        val topSwings = allSwings
            .sortedByDescending { abs(it.numericDelta) }
            .take(10)

        return GlobalAnalyticsRollup(
            matchCount = reports.size,
            totalScoringEvents = totalEvents,
            totalOddsChanges = totalOdds,
            totalCorrelatedPairs = totalCorrelated,
            pointsBreakdown = PointsBreakdown(
                twoPointCount = twoPt,
                threePointCount = threePt,
                otherPointsCount = otherPt,
                unknownPointsCount = unknownPt,
                homeTwoPointCount = homeTwo,
                homeThreePointCount = homeThree,
                awayTwoPointCount = awayTwo,
                awayThreePointCount = awayThree
            ),
            quarterTotals = concreteQuarters.map { q ->
                val agg = quarterAgg.getValue(q)
                QuarterTrendSummary(
                    quarter = q,
                    homeEventPoints = agg.homeEventPoints,
                    awayEventPoints = agg.awayEventPoints,
                    unknownSideEventPoints = agg.unknownSideEventPoints,
                    totalKnownEventPoints = agg.totalKnownEventPoints,
                    eventCount = agg.eventCount,
                    unknownPointsEventCount = agg.unknownPointsEventCount,
                    explicitHomeQuarterScore = null,
                    explicitAwayQuarterScore = null
                )
            },
            globalEarliestScorer = sortedScorers.firstOrNull(),
            globalLatestScorer = sortedScorers.lastOrNull(),
            topOddsSwings = topSwings,
            matchesWithUnknownPointsCount = matchesWithUnknownPoints,
            matchesWithMissingClockCount = matchesWithMissingClock
        )
    }

    private fun computeInterScoreIntervals(events: List<ScoringEventRecord>): List<InterScoreInterval> {
        if (events.size < 2) return emptyList()
        val result = ArrayList<InterScoreInterval>(events.size - 1)
        for (i in 1 until events.size) {
            val earlier = events[i - 1]
            val later = events[i]
            val (durationMs, precision) = computeObservationInterval(
                earlierSession = earlier.sessionId,
                earlierWallMs = earlier.observedWallMs,
                earlierMonoNs = earlier.observedMonoNs,
                laterSession = later.sessionId,
                laterWallMs = later.observedWallMs,
                laterMonoNs = later.observedMonoNs
            )
            val clockDeltaMs = computeMatchClockDeltaMs(earlier, later)
            result += InterScoreInterval(
                earlierEventId = earlier.eventId,
                laterEventId = later.eventId,
                earlierTeam = earlier.scoringTeamName,
                laterTeam = later.scoringTeamName,
                durationMs = durationMs,
                precision = precision,
                displayDuration = formatIntervalDisplay(durationMs, precision),
                matchClockDeltaMs = clockDeltaMs,
                matchClockDisplay = if (clockDeltaMs != null) "${clockDeltaMs / 1000L} ثانیه" else UNKNOWN_LABEL
            )
        }
        return result
    }

    private fun computeQuarterTrends(
        quarterSummaries: List<MatchQuarterSummary>,
        events: List<ScoringEventRecord>
    ): List<QuarterTrendSummary> {
        val summaryByQuarter = quarterSummaries.associateBy { it.quarter }
        val eventsByQuarter = events.groupBy { it.quarter }
        return concreteQuarters.map { quarter ->
            val qEvents = eventsByQuarter[quarter].orEmpty()
            val qSummary = summaryByQuarter[quarter]
            var homePts = 0
            var awayPts = 0
            var unknownSidePts = 0
            var unknownPtsCount = 0
            for (ev in qEvents) {
                val pts = ev.pointsScored
                if (pts == null) {
                    unknownPtsCount++
                } else {
                    when (ev.teamSide) {
                        TeamSide.HOME -> homePts += pts
                        TeamSide.AWAY -> awayPts += pts
                        TeamSide.UNKNOWN -> unknownSidePts += pts
                    }
                }
            }
            QuarterTrendSummary(
                quarter = quarter,
                homeEventPoints = homePts,
                awayEventPoints = awayPts,
                unknownSideEventPoints = unknownSidePts,
                totalKnownEventPoints = homePts + awayPts + unknownSidePts,
                eventCount = qEvents.size,
                unknownPointsEventCount = unknownPtsCount,
                explicitHomeQuarterScore = qSummary?.homeQuarterScore,
                explicitAwayQuarterScore = qSummary?.awayQuarterScore
            )
        }
    }

    private fun computePointsBreakdown(events: List<ScoringEventRecord>): PointsBreakdown {
        var twoPt = 0
        var threePt = 0
        var otherPt = 0
        var unknownPt = 0
        var homeTwo = 0
        var homeThree = 0
        var awayTwo = 0
        var awayThree = 0

        for (ev in events) {
            when (ev.pointsScored) {
                null -> unknownPt++
                2 -> {
                    twoPt++
                    when (ev.teamSide) {
                        TeamSide.HOME -> homeTwo++
                        TeamSide.AWAY -> awayTwo++
                        TeamSide.UNKNOWN -> Unit
                    }
                }
                3 -> {
                    threePt++
                    when (ev.teamSide) {
                        TeamSide.HOME -> homeThree++
                        TeamSide.AWAY -> awayThree++
                        TeamSide.UNKNOWN -> Unit
                    }
                }
                else -> otherPt++
            }
        }
        return PointsBreakdown(
            twoPointCount = twoPt,
            threePointCount = threePt,
            otherPointsCount = otherPt,
            unknownPointsCount = unknownPt,
            homeTwoPointCount = homeTwo,
            homeThreePointCount = homeThree,
            awayTwoPointCount = awayTwo,
            awayThreePointCount = awayThree
        )
    }

    private fun computeOddsAnalytics(oddsHistory: List<OddsHistoryRecord>): List<OddsChangeAnalytics> {
        if (oddsHistory.isEmpty()) return emptyList()
        val sorted = oddsHistory.sortedWith(oddsObservationComparator)
        val lastByOption = mutableMapOf<OddsOptionKey, OddsHistoryRecord>()
        var lastAny: OddsHistoryRecord? = null

        return sorted.map { record ->
            val key = OddsOptionKey(
                quarter = record.quarter,
                marketName = record.marketName.trim().lowercase(),
                selectionName = record.selectionName.trim().lowercase()
            )
            val prevSameOption = lastByOption[key]
            val newNumeric = record.newOddsNumeric ?: record.oddsValueNumeric
            val previousNumeric = record.previousOddsNumeric
                ?: prevSameOption?.let { it.newOddsNumeric ?: it.oddsValueNumeric }
            val numericDelta = if (previousNumeric != null && newNumeric != null) {
                newNumeric - previousNumeric
            } else {
                null
            }

            val (sameOptMs, sameOptPrec) = if (prevSameOption != null) {
                computeObservationInterval(
                    earlierSession = prevSameOption.sessionId,
                    earlierWallMs = prevSameOption.observedWallMs,
                    earlierMonoNs = prevSameOption.observedMonoNs,
                    laterSession = record.sessionId,
                    laterWallMs = record.observedWallMs,
                    laterMonoNs = record.observedMonoNs
                )
            } else {
                null to IntervalPrecision.UNKNOWN
            }

            val (anyMs, anyPrec) = if (lastAny != null) {
                computeObservationInterval(
                    earlierSession = lastAny!!.sessionId,
                    earlierWallMs = lastAny!!.observedWallMs,
                    earlierMonoNs = lastAny!!.observedMonoNs,
                    laterSession = record.sessionId,
                    laterWallMs = record.observedWallMs,
                    laterMonoNs = record.observedMonoNs
                )
            } else {
                null to IntervalPrecision.UNKNOWN
            }

            lastByOption[key] = record
            lastAny = record

            OddsChangeAnalytics(
                odds = record,
                previousNumeric = previousNumeric,
                newNumeric = newNumeric,
                numericDelta = numericDelta,
                intervalSincePrevSameOptionMs = sameOptMs,
                intervalSincePrevSameOptionPrecision = sameOptPrec,
                intervalSincePrevAnyOddsMs = anyMs,
                intervalSincePrevAnyOddsPrecision = anyPrec
            )
        }
    }

    private fun computeScoringOddsCorrelations(
        events: List<ScoringEventRecord>,
        oddsAnalytics: List<OddsChangeAnalytics>,
        windowMs: Long
    ): List<ScoringOddsCorrelation> {
        if (events.isEmpty() || oddsAnalytics.isEmpty()) return emptyList()
        val safeWindow = windowMs.coerceAtLeast(0L)

        return events.map { event ->
            val matches = oddsAnalytics.mapNotNull { oa ->
                val odds = oa.odds
                val (absMs, precision, direction) = if (odds.sessionId == event.sessionId) {
                    val diffNs = odds.observedMonoNs - event.observedMonoNs
                    val dir = when {
                        diffNs < 0L -> CorrelationDirection.BEFORE_SCORE
                        diffNs > 0L -> CorrelationDirection.AFTER_SCORE
                        else -> CorrelationDirection.AT_SCORE
                    }
                    Triple(abs(diffNs) / 1_000_000L, IntervalPrecision.MONOTONIC_EXACT, dir)
                } else {
                    val diffMs = odds.observedWallMs - event.observedWallMs
                    val dir = when {
                        diffMs < 0L -> CorrelationDirection.BEFORE_SCORE
                        diffMs > 0L -> CorrelationDirection.AFTER_SCORE
                        else -> CorrelationDirection.AT_SCORE
                    }
                    Triple(abs(diffMs), IntervalPrecision.WALL_APPROXIMATE, dir)
                }

                if (absMs <= safeWindow) {
                    OddsCorrelationMatch(
                        odds = odds,
                        direction = direction,
                        deltaMs = absMs,
                        precision = precision,
                        numericDelta = oa.numericDelta
                    )
                } else {
                    null
                }
            }.sortedBy { it.deltaMs }

            ScoringOddsCorrelation(
                scoringEvent = event,
                correlatedOdds = matches
            )
        }
    }

    private fun computeObservationInterval(
        earlierSession: String,
        earlierWallMs: Long,
        earlierMonoNs: Long,
        laterSession: String,
        laterWallMs: Long,
        laterMonoNs: Long
    ): Pair<Long?, IntervalPrecision> {
        if (laterSession == earlierSession && laterMonoNs >= earlierMonoNs) {
            val deltaMs = (laterMonoNs - earlierMonoNs) / 1_000_000L
            return deltaMs to IntervalPrecision.MONOTONIC_EXACT
        }
        if (laterWallMs >= earlierWallMs) {
            val deltaMs = laterWallMs - earlierWallMs
            return deltaMs to IntervalPrecision.WALL_APPROXIMATE
        }
        return null to IntervalPrecision.UNKNOWN
    }

    private fun computeMatchClockDeltaMs(
        earlier: ScoringEventRecord,
        later: ScoringEventRecord
    ): Long? {
        if (!earlier.quarter.isConcreteQuarter() || earlier.quarter != later.quarter) return null
        val eMin = earlier.matchMinute ?: return null
        val eSec = earlier.matchSecond ?: return null
        val lMin = later.matchMinute ?: return null
        val lSec = later.matchSecond ?: return null
        val eTotalSec = eMin * 60L + eSec
        val lTotalSec = lMin * 60L + lSec
        return abs(lTotalSec - eTotalSec) * 1000L
    }

    private fun formatIntervalDisplay(durationMs: Long?, precision: IntervalPrecision): String {
        if (durationMs == null || precision == IntervalPrecision.UNKNOWN) return UNKNOWN_LABEL
        val seconds = durationMs / 1000.0
        val base = if (durationMs < 1000L) {
            "$durationMs میلی‌ثانیه"
        } else {
            String.format(java.util.Locale.US, "%.2f ثانیه", seconds)
        }
        return when (precision) {
            IntervalPrecision.MONOTONIC_EXACT -> "$base (دقیق مونو‌تونیک)"
            IntervalPrecision.WALL_APPROXIMATE -> "$base (تقریبی بین‌نشستی)"
            IntervalPrecision.MATCH_CLOCK -> base
            IntervalPrecision.UNKNOWN -> UNKNOWN_LABEL
        }
    }

    private data class OddsOptionKey(
        val quarter: QuarterSegment,
        val marketName: String,
        val selectionName: String
    )

    private data class MutableQuarterAgg(
        val quarter: QuarterSegment,
        var homeEventPoints: Int = 0,
        var awayEventPoints: Int = 0,
        var unknownSideEventPoints: Int = 0,
        var totalKnownEventPoints: Int = 0,
        var eventCount: Int = 0,
        var unknownPointsEventCount: Int = 0
    )

    private fun ScoringEventRecord.toScorerSummary(match: MatchRecord): ScorerSummary =
        ScorerSummary(
            matchId = match.matchId,
            matchTitle = match.title,
            eventId = eventId,
            quarter = quarter,
            scoringTeamName = scoringTeamName,
            teamSide = teamSide,
            pointsScored = pointsScored,
            matchMinute = matchMinute,
            matchSecond = matchSecond,
            observedWallMs = observedWallMs,
            observedWallIso = observedWallIso,
            observedMonoNs = observedMonoNs,
            sessionId = sessionId
        )

    companion object {
        const val DEFAULT_CORRELATION_WINDOW_MS = 60_000L
        const val UNKNOWN_LABEL = "نامشخص"

        private val concreteQuarters = listOf(
            QuarterSegment.Q1,
            QuarterSegment.Q2,
            QuarterSegment.Q3,
            QuarterSegment.Q4
        )

        private fun quarterSortRank(q: QuarterSegment): Int = when (q) {
            QuarterSegment.Q1 -> 1
            QuarterSegment.Q2 -> 2
            QuarterSegment.Q3 -> 3
            QuarterSegment.Q4 -> 4
            QuarterSegment.OVERALL -> 5
            QuarterSegment.UNKNOWN -> 6
        }

        internal fun compareObservationTime(
            aSession: String,
            aWallMs: Long,
            aMonoNs: Long,
            aSeq: Int,
            aId: String,
            bSession: String,
            bWallMs: Long,
            bMonoNs: Long,
            bSeq: Int,
            bId: String
        ): Int {
            val wallCmp = aWallMs.compareTo(bWallMs)
            if (wallCmp != 0) return wallCmp
            val sessionCmp = aSession.compareTo(bSession)
            if (sessionCmp != 0) return sessionCmp
            val monoCmp = aMonoNs.compareTo(bMonoNs)
            if (monoCmp != 0) return monoCmp
            val seqCmp = aSeq.compareTo(bSeq)
            if (seqCmp != 0) return seqCmp
            return aId.compareTo(bId)
        }

        private val scoringObservationComparator = Comparator<ScoringEventRecord> { a, b ->
            compareObservationTime(
                aSession = a.sessionId,
                aWallMs = a.observedWallMs,
                aMonoNs = a.observedMonoNs,
                aSeq = a.sequenceIndex,
                aId = a.eventId,
                bSession = b.sessionId,
                bWallMs = b.observedWallMs,
                bMonoNs = b.observedMonoNs,
                bSeq = b.sequenceIndex,
                bId = b.eventId
            )
        }

        private val scoringMatchClockComparator = Comparator<ScoringEventRecord> { a, b ->
            val qCmp = quarterSortRank(a.quarter).compareTo(quarterSortRank(b.quarter))
            if (qCmp != 0) return@Comparator qCmp
            val minCmp = (a.matchMinute ?: Int.MAX_VALUE).compareTo(b.matchMinute ?: Int.MAX_VALUE)
            if (minCmp != 0) return@Comparator minCmp
            val secCmp = (a.matchSecond ?: Int.MAX_VALUE).compareTo(b.matchSecond ?: Int.MAX_VALUE)
            if (secCmp != 0) return@Comparator secCmp
            val seqCmp = a.sequenceIndex.compareTo(b.sequenceIndex)
            if (seqCmp != 0) return@Comparator seqCmp
            a.observedWallMs.compareTo(b.observedWallMs)
        }

        private val oddsObservationComparator = Comparator<OddsHistoryRecord> { a, b ->
            compareObservationTime(
                aSession = a.sessionId,
                aWallMs = a.observedWallMs,
                aMonoNs = a.observedMonoNs,
                aSeq = a.sequenceIndex,
                aId = a.oddsId,
                bSession = b.sessionId,
                bWallMs = b.observedWallMs,
                bMonoNs = b.observedMonoNs,
                bSeq = b.sequenceIndex,
                bId = b.oddsId
            )
        }
    }
}
