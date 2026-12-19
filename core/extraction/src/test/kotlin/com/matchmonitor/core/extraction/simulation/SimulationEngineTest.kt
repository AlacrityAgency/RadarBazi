package com.matchmonitor.core.extraction.simulation

import com.matchmonitor.core.extraction.FakeClockProvider
import com.matchmonitor.core.extraction.FakeMatchRepository
import com.matchmonitor.core.extraction.FakeMonitoringConfigRepository
import com.matchmonitor.core.extraction.newTestStateController
import com.matchmonitor.core.extraction.parser.MatchScreenParser
import com.matchmonitor.core.extraction.tracker.SequentialMatchTracker
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.QuarterSegment
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimulationEngineTest {

    @Test
    fun `scenario 1 runs two-match switch and return through real parser and tracker pipeline`() = runTest {
        val clock = FakeClockProvider()
        val repo = FakeMatchRepository(clock)
        val configRepo = FakeMonitoringConfigRepository()
        val tracker = SequentialMatchTracker(MatchScreenParser(), repo, clock, newTestStateController())
        val engine = SimulationEngine(tracker, repo, configRepo, clock)

        val summary = engine.runSequentialSwitchScenario()
        assertEquals(8, summary.framesProcessed)
        assertEquals(2, summary.distinctMatchIds.size)

        val matches = repo.getAllMatches()
        assertEquals(2, matches.size)

        val match1 = matches.first { it.homeTeamName == "شهرداری گرگان" }
        val match2 = matches.first { it.homeTeamName == "مهرام تهران" }

        assertEquals(MatchStatus.FINISHED, match1.status)
        assertEquals(78, match1.homeScore)
        assertEquals(72, match1.awayScore)
        assertEquals("۱۴۰۳/۰۹/۲۸", match1.sourceReportedDate)

        assertEquals(MatchStatus.IN_PROGRESS, match2.status)
        assertEquals(27, match2.homeScore)
        assertEquals(21, match2.awayScore)

        // Match 1 should have Q1 (+2 Home, +3 Away) and Q3 (+2 Home) — NO bogus +46 jump event!
        val match1Events = repo.getScoringEvents(match1.matchId)
        assertEquals(3, match1Events.size)
        assertEquals(listOf(QuarterSegment.Q1, QuarterSegment.Q1, QuarterSegment.Q3), match1Events.map { it.quarter })
        assertTrue(match1Events.all { (it.pointsScored ?: 0) in 1..4 })

        // Match 1 home odds: 1.85 -> 1.72 -> 1.45 -> 1.38 -> 1.18 (Persian ۱.۸۵ deduplicated)
        val match1HomeOdds = repo.getOddsHistory(match1.matchId).filter { it.selectionName == "شهرداری گرگان" }
        assertEquals(5, match1HomeOdds.size)
        assertEquals("1.85", match1HomeOdds[0].newOddsRaw)
        assertEquals("1.85", match1HomeOdds[1].previousOddsRaw)
        assertEquals("1.72", match1HomeOdds[1].newOddsRaw)

        // All observations carry SIMULATION source method
        val observations = repo.getObservations(limit = 50)
        assertEquals(8, observations.size)
        assertTrue(observations.all { it.sourceMethod == ObservationSource.SIMULATION })
    }

    @Test
    fun `scenario 2 runs 92 sequential matches end-to-end with Q1-Q4 segmentation and no-guess invariants`() = runTest {
        val clock = FakeClockProvider()
        val repo = FakeMatchRepository(clock)
        val configRepo = FakeMonitoringConfigRepository()
        val tracker = SequentialMatchTracker(MatchScreenParser(), repo, clock, newTestStateController())
        val engine = SimulationEngine(tracker, repo, configRepo, clock)

        var lastProgress = 0
        val summary = engine.runBulkSequentialScenario(matchCount = 92) { processed, _ ->
            lastProgress = processed
        }

        assertEquals(92 * 6, summary.framesProcessed)
        assertEquals(92 * 6, lastProgress)
        assertEquals(92, summary.distinctMatchIds.size)

        val allMatches = repo.getAllMatches()
        assertEquals(92, allMatches.size)
        assertTrue(allMatches.all { it.status == MatchStatus.FINISHED })

        val orderedIds = repo.getOrderedMatchIds()
        assertEquals(92, orderedIds.size)

        val allEvents = repo.getScoringEventsForMatches(orderedIds).values.flatten()
        assertTrue("Expected > 250 scoring events across 92 matches", allEvents.size > 250)
        // Verify all Q1..Q4 quarters are represented
        val representedQuarters = allEvents.map { it.quarter }.toSet()
        assertTrue(representedQuarters.containsAll(listOf(QuarterSegment.Q1, QuarterSegment.Q2, QuarterSegment.Q4)))
        // Verify some events deliberately preserve null clock & null points (no guessing!)
        assertTrue(allEvents.any { it.matchMinute == null && it.matchSecond == null })
        assertTrue(allEvents.any { it.pointsScored == null })

        // Verify quarter summaries never guess quarter scores when only overall score was visible
        val allQuarters = repo.getQuarterSummariesForMatches(orderedIds).values.flatten()
        assertTrue(allQuarters.isNotEmpty())
        allQuarters.forEach { qs ->
            assertNull(qs.homeQuarterScore)
            assertNull(qs.awayQuarterScore)
        }

        val allOdds = repo.getOddsHistoryForMatches(orderedIds).values.flatten()
        assertTrue("Expected > 400 odds entries across 92 matches", allOdds.size > 400)
    }
}
