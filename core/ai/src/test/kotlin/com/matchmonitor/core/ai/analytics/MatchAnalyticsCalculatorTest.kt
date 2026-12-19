package com.matchmonitor.core.ai.analytics

import com.matchmonitor.core.model.AnalyticsReadStore
import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.IntervalPrecision
import com.matchmonitor.core.model.IsoTimeFormatter
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.MonitoringSessionRecord
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.TeamSide
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchAnalyticsCalculatorTest {

    @Test
    fun `distinguishes match-clock order from observation order and computes session-safe intervals`() = runTest {
        val match = sampleMatch("m1", "شهرداری گرگان", "ذوب‌آهن")
        // Session s1 has 2 events; Session s2 (after reboot) has 1 event whose monoNs restarted to smaller value!
        val events = listOf(
            // Observed 2nd in s1, but clock is Q1 01:10 (earliest by match clock if Q1 01:10 < Q1 02:30)
            ScoringEventRecord(
                eventId = "e2",
                matchId = "m1",
                sessionId = "s1",
                quarter = QuarterSegment.Q1,
                scoringTeamName = "ذوب‌آهن",
                teamSide = TeamSide.AWAY,
                matchMinute = 1,
                matchSecond = 10,
                pointsScored = 3,
                homeScoreAfter = 2,
                awayScoreAfter = 3,
                sequenceIndex = 2,
                observedWallMs = 1_700_000_010_000L,
                observedWallIso = IsoTimeFormatter.formatUtcMs(1_700_000_010_000L),
                observedMonoNs = 20_000_000_000L, // +15s after e1 in same session
                rawSourceText = "+3"
            ),
            // Observed 1st in s1, clock Q1 02:30
            ScoringEventRecord(
                eventId = "e1",
                matchId = "m1",
                sessionId = "s1",
                quarter = QuarterSegment.Q1,
                scoringTeamName = "شهرداری گرگان",
                teamSide = TeamSide.HOME,
                matchMinute = 2,
                matchSecond = 30,
                pointsScored = 2,
                homeScoreAfter = 2,
                awayScoreAfter = 0,
                sequenceIndex = 1,
                observedWallMs = 1_700_000_000_000L,
                observedWallIso = IsoTimeFormatter.formatUtcMs(1_700_000_000_000L),
                observedMonoNs = 5_000_000_000L,
                rawSourceText = "+2"
            ),
            // Observed 3rd in NEW session s2 (device rebooted -> monoNs reset to 1_000_000_000L!)
            // Points and clock are null (unobserved) -> must NEVER be guessed!
            ScoringEventRecord(
                eventId = "e3",
                matchId = "m1",
                sessionId = "s2",
                quarter = QuarterSegment.Q2,
                scoringTeamName = "شهرداری گرگان",
                teamSide = TeamSide.HOME,
                matchMinute = null,
                matchSecond = null,
                pointsScored = null,
                homeScoreAfter = 4,
                awayScoreAfter = 3,
                sequenceIndex = 3,
                observedWallMs = 1_700_000_050_000L, // +40s wallMs after e2
                observedWallIso = IsoTimeFormatter.formatUtcMs(1_700_000_050_000L),
                observedMonoNs = 1_000_000_000L,
                rawSourceText = "score update"
            )
        )

        val calculator = MatchAnalyticsCalculator(InMemoryReadStore(matches = listOf(match), events = events))
        val report = calculator.analyzeMatch("m1")!!

        // Observation order: e1 -> e2 -> e3
        assertEquals(listOf("e1", "e2", "e3"), report.eventsByObservationOrder.map { it.eventId })
        // Match clock order: (Q1 01:10 e2) -> (Q1 02:30 e1) -> (Q2 null e3)
        assertEquals(listOf("e2", "e1", "e3"), report.eventsByMatchClockOrder.map { it.eventId })

        assertEquals("e1", report.earliestScorer?.eventId)
        assertEquals("e3", report.latestScorer?.eventId)
        assertEquals("e2", report.earliestScorerByMatchClock?.eventId)
        assertEquals("e1", report.latestScorerByMatchClock?.eventId)

        // Intervals:
        // 1) e1 -> e2 (same session s1): MONOTONIC_EXACT = (20s - 5s) = 15_000 ms, clock delta = 80_000 ms
        val iv1 = report.interScoreIntervals[0]
        assertEquals(IntervalPrecision.MONOTONIC_EXACT, iv1.precision)
        assertEquals(15_000L, iv1.durationMs)
        assertEquals(80_000L, iv1.matchClockDeltaMs)

        // 2) e2 -> e3 (cross session s1 -> s2): WALL_APPROXIMATE = 40_000 ms, clock delta = null ("نامشخص")
        val iv2 = report.interScoreIntervals[1]
        assertEquals(IntervalPrecision.WALL_APPROXIMATE, iv2.precision)
        assertEquals(40_000L, iv2.durationMs)
        assertNull(iv2.matchClockDeltaMs)
        assertEquals("نامشخص", iv2.matchClockDisplay)

        // Points breakdown: 1 two-pt, 1 three-pt, 1 unknown (NEVER guessed as 2 or 3!)
        assertEquals(1, report.pointsBreakdown.twoPointCount)
        assertEquals(1, report.pointsBreakdown.threePointCount)
        assertEquals(0, report.pointsBreakdown.otherPointsCount)
        assertEquals(1, report.pointsBreakdown.unknownPointsCount)

        // Quarter trends
        val q1 = report.quarterTrends.first { it.quarter == QuarterSegment.Q1 }
        assertEquals(2, q1.homeEventPoints)
        assertEquals(3, q1.awayEventPoints)
        assertEquals(5, q1.totalKnownEventPoints)
        val q2 = report.quarterTrends.first { it.quarter == QuarterSegment.Q2 }
        assertEquals(1, q2.eventCount)
        assertEquals(1, q2.unknownPointsEventCount)
        assertEquals(0, q2.totalKnownEventPoints)
    }

    @Test
    fun `computes chronological odds deltas and 60s scoring-vs-odds correlations`() = runTest {
        val match = sampleMatch("m2", "مهرام", "نفت آبادان")
        val baseWall = 1_700_000_000_000L
        val events = listOf(
            ScoringEventRecord(
                eventId = "ev1",
                matchId = "m2",
                sessionId = "s1",
                quarter = QuarterSegment.Q1,
                scoringTeamName = "مهرام",
                teamSide = TeamSide.HOME,
                matchMinute = 4,
                matchSecond = 20,
                pointsScored = 2,
                sequenceIndex = 1,
                observedWallMs = baseWall + 30_000L,
                observedWallIso = IsoTimeFormatter.formatUtcMs(baseWall + 30_000L),
                observedMonoNs = 30_000_000_000L,
                rawSourceText = "+2"
            )
        )
        val odds = listOf(
            OddsHistoryRecord(
                oddsId = "o1",
                matchId = "m2",
                sessionId = "s1",
                quarter = QuarterSegment.OVERALL,
                marketName = "برنده",
                selectionName = "مهرام",
                oddsValueRaw = "2.10",
                oddsValueNumeric = 2.10,
                previousOddsRaw = null,
                previousOddsNumeric = null,
                newOddsRaw = "2.10",
                newOddsNumeric = 2.10,
                sequenceIndex = 1,
                observedWallMs = baseWall + 10_000L, // 20s BEFORE score
                observedWallIso = IsoTimeFormatter.formatUtcMs(baseWall + 10_000L),
                observedMonoNs = 10_000_000_000L
            ),
            OddsHistoryRecord(
                oddsId = "o2",
                matchId = "m2",
                sessionId = "s1",
                quarter = QuarterSegment.OVERALL,
                marketName = "برنده",
                selectionName = "مهرام",
                oddsValueRaw = "1.85",
                oddsValueNumeric = 1.85,
                previousOddsRaw = "2.10",
                previousOddsNumeric = 2.10,
                newOddsRaw = "1.85",
                newOddsNumeric = 1.85,
                sequenceIndex = 2,
                observedWallMs = baseWall + 45_000L, // 15s AFTER score
                observedWallIso = IsoTimeFormatter.formatUtcMs(baseWall + 45_000L),
                observedMonoNs = 45_000_000_000L
            ),
            OddsHistoryRecord(
                oddsId = "o3",
                matchId = "m2",
                sessionId = "s1",
                quarter = QuarterSegment.OVERALL,
                marketName = "برنده",
                selectionName = "مهرام",
                oddsValueRaw = "1.60",
                oddsValueNumeric = 1.60,
                previousOddsRaw = "1.85",
                previousOddsNumeric = 1.85,
                newOddsRaw = "1.60",
                newOddsNumeric = 1.60,
                sequenceIndex = 3,
                observedWallMs = baseWall + 150_000L, // 120s AFTER score (outside 60s window)
                observedWallIso = IsoTimeFormatter.formatUtcMs(baseWall + 150_000L),
                observedMonoNs = 150_000_000_000L
            )
        )

        val calculator = MatchAnalyticsCalculator(
            InMemoryReadStore(matches = listOf(match), events = events, odds = odds)
        )
        val report = calculator.analyzeMatch("m2")!!

        assertEquals(3, report.chronologicalOddsChanges.size)
        assertNull(report.chronologicalOddsChanges[0].numericDelta)
        assertEquals(-0.25, report.chronologicalOddsChanges[1].numericDelta!!, 1e-6)
        assertEquals(35_000L, report.chronologicalOddsChanges[1].intervalSincePrevSameOptionMs)
        assertEquals(IntervalPrecision.MONOTONIC_EXACT, report.chronologicalOddsChanges[1].intervalSincePrevSameOptionPrecision)
        assertEquals(-0.25, report.chronologicalOddsChanges[2].numericDelta!!, 1e-6)

        val corr = report.scoringOddsCorrelations.single().correlatedOdds
        assertEquals(2, corr.size) // o3 is outside 60_000L ms window
        assertEquals("o2", corr[0].odds.oddsId) // 15s is closest
        assertEquals(CorrelationDirection.AFTER_SCORE, corr[0].direction)
        assertEquals(15_000L, corr[0].deltaMs)

        assertEquals("o1", corr[1].odds.oddsId) // 20s before score
        assertEquals(CorrelationDirection.BEFORE_SCORE, corr[1].direction)
        assertEquals(20_000L, corr[1].deltaMs)
    }

    @Test
    fun `handles inverted wall clock across sessions safely as UNKNOWN without negative duration`() = runTest {
        val match = sampleMatch("m3", "تیم الف", "تیم ب")
        val events = listOf(
            ScoringEventRecord(
                eventId = "a1",
                matchId = "m3",
                sessionId = "s1",
                quarter = QuarterSegment.Q1,
                scoringTeamName = "تیم الف",
                teamSide = TeamSide.HOME,
                pointsScored = 2,
                sequenceIndex = 1,
                observedWallMs = 2_000_000L,
                observedWallIso = IsoTimeFormatter.formatUtcMs(2_000_000L),
                observedMonoNs = 10_000_000_000L,
                rawSourceText = "+2"
            ),
            ScoringEventRecord(
                eventId = "a2",
                matchId = "m3",
                sessionId = "s2",
                quarter = QuarterSegment.Q1,
                scoringTeamName = "تیم ب",
                teamSide = TeamSide.AWAY,
                pointsScored = 2,
                sequenceIndex = 2,
                observedWallMs = 2_000_000L, // tie wallMs across sessions
                observedWallIso = IsoTimeFormatter.formatUtcMs(2_000_000L),
                observedMonoNs = 1_000_000L,
                rawSourceText = "+2"
            )
        )

        val calculator = MatchAnalyticsCalculator(InMemoryReadStore(matches = listOf(match), events = events))
        val report = calculator.analyzeMatch("m3")!!
        val iv = report.interScoreIntervals.single()
        assertNotNull(iv.durationMs)
        assertTrue(iv.durationMs!! >= 0L)
        assertEquals(IntervalPrecision.WALL_APPROXIMATE, iv.precision)
    }

    private fun sampleMatch(id: String, home: String, away: String): MatchRecord = MatchRecord(
        matchId = id,
        canonicalMatchKey = "$home::$away",
        sessionId = "s1",
        packageName = "com.example.targetapp.demo",
        title = "$home - $away",
        homeTeamName = home,
        awayTeamName = away,
        status = MatchStatus.IN_PROGRESS,
        currentQuarter = QuarterSegment.Q1,
        startedWallMs = 1_700_000_000_000L,
        startedWallIso = IsoTimeFormatter.formatUtcMs(1_700_000_000_000L),
        startedMonoNs = 1_000_000_000L,
        lastObservedWallMs = 1_700_000_060_000L,
        lastObservedWallIso = IsoTimeFormatter.formatUtcMs(1_700_000_060_000L),
        lastObservedMonoNs = 60_000_000_000L
    )

    private class InMemoryReadStore(
        private val matches: List<MatchRecord>,
        private val summaries: List<MatchQuarterSummary> = emptyList(),
        private val events: List<ScoringEventRecord> = emptyList(),
        private val odds: List<OddsHistoryRecord> = emptyList()
    ) : AnalyticsReadStore {
        override fun observeMatches(): Flow<List<MatchRecord>> = emptyFlow()
        override suspend fun getAllMatches(): List<MatchRecord> = matches
        override suspend fun getOrderedMatchIds(scopeMatchIds: List<String>): List<String> =
            if (scopeMatchIds.isEmpty()) matches.map { it.matchId }
            else matches.filter { it.matchId in scopeMatchIds }.map { it.matchId }

        override suspend fun getMatchesByIds(matchIds: List<String>): List<MatchRecord> =
            matches.filter { it.matchId in matchIds }

        override suspend fun getMatchesBatch(limit: Int, offset: Int): List<MatchRecord> =
            matches.drop(offset).take(limit)

        override suspend fun getMatchById(matchId: String): MatchRecord? =
            matches.firstOrNull { it.matchId == matchId }

        override suspend fun getQuarterSummaries(matchId: String): List<MatchQuarterSummary> =
            summaries.filter { it.matchId == matchId }

        override suspend fun getQuarterSummariesForMatches(matchIds: List<String>): Map<String, List<MatchQuarterSummary>> =
            summaries.filter { it.matchId in matchIds }.groupBy { it.matchId }

        override fun observeQuarterSummaries(matchId: String): Flow<List<MatchQuarterSummary>> = emptyFlow()
        override suspend fun getScoringEvents(matchId: String, quarter: QuarterSegment?): List<ScoringEventRecord> =
            events.filter { it.matchId == matchId && (quarter == null || it.quarter == quarter) }

        override suspend fun getScoringEventsForMatches(matchIds: List<String>): Map<String, List<ScoringEventRecord>> =
            events.filter { it.matchId in matchIds }.groupBy { it.matchId }

        override fun observeScoringEvents(matchId: String?): Flow<List<ScoringEventRecord>> = emptyFlow()
        override suspend fun getOddsHistory(matchId: String, quarter: QuarterSegment?): List<OddsHistoryRecord> =
            odds.filter { it.matchId == matchId && (quarter == null || it.quarter == quarter) }

        override suspend fun getOddsHistoryForMatches(matchIds: List<String>): Map<String, List<OddsHistoryRecord>> =
            odds.filter { it.matchId in matchIds }.groupBy { it.matchId }

        override fun observeOddsHistory(matchId: String?): Flow<List<OddsHistoryRecord>> = emptyFlow()
        override suspend fun getLatestOddsForOption(
            matchId: String,
            quarter: QuarterSegment,
            marketName: String,
            selectionName: String
        ): OddsHistoryRecord? = null

        override suspend fun getObservations(matchId: String?, limit: Int): List<ObservationRecord> = emptyList()
        override fun observeChatMessages(): Flow<List<ChatMessageRecord>> = emptyFlow()
        override suspend fun getChatMessages(): List<ChatMessageRecord> = emptyList()
        override fun observeSessions(): Flow<List<MonitoringSessionRecord>> = emptyFlow()
    }
}
