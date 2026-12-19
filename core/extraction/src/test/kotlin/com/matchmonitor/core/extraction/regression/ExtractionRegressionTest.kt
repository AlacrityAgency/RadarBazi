package com.matchmonitor.core.extraction.regression

import com.matchmonitor.core.extraction.FakeClockProvider
import com.matchmonitor.core.extraction.FakeMatchRepository
import com.matchmonitor.core.extraction.model.NodeBounds
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.extraction.newTestStateController
import com.matchmonitor.core.extraction.parser.MatchScreenParser
import com.matchmonitor.core.extraction.simulation.SimulationFixtures
import com.matchmonitor.core.extraction.tracker.SequentialMatchTracker
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionRegressionTest {

    @Test
    fun quarterTransitionWithExplicitPrevQuarterScore_preservesEndedTimestamp() = runTest {
        val clock = FakeClockProvider()
        val repo = FakeMatchRepository(clock)
        val tracker = SequentialMatchTracker(MatchScreenParser(), repo, clock, newTestStateController())

        // Frame 1: Match in Q1
        val q1Snap = ScreenSnapshot(
            packageName = SimulationFixtures.DEFAULT_SIM_PACKAGE,
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = SimulationFixtures.buildMatchScreenNode(
                title = "لیگ برتر بسکتبال",
                homeTeam = "شهرداری گرگان",
                awayTeam = "مهرام تهران",
                homeScore = 22,
                awayScore = 18,
                quarterLabel = "کوارتر ۱",
                statusLabel = "در حال برگزاری",
                clock = "00:05",
                date = "1403/10/01",
                homeOdds = "1.80",
                awayOdds = "2.00"
            ),
            observedAt = clock.advanceByMs(10_000L),
            isRtlHint = true
        )
        val r1 = tracker.processSnapshot(q1Snap)
        val matchId = r1.matchRecord!!.matchId

        // Frame 2: Transitions to Q2 while displaying explicit Q1 box-score row ("Q1 Score: 22-18")
        val q2Root = SimulationFixtures.buildMatchScreenNode(
            title = "لیگ برتر بسکتبال",
            homeTeam = "شهرداری گرگان",
            awayTeam = "مهرام تهران",
            homeScore = 24,
            awayScore = 18,
            quarterLabel = "کوارتر ۲",
            statusLabel = "در حال برگزاری",
            clock = "09:15",
            date = "1403/10/01",
            homeOdds = "1.75",
            awayOdds = "2.05"
        )
        val q2WithBoxScore = q2Root.copy(
            children = q2Root.children + UiNodeSnapshot(
                text = "امتیاز کوارتر ۱: ۲۲ - ۱۸",
                bounds = NodeBounds(40, 620, 500, 670)
            )
        )
        val q2Snap = ScreenSnapshot(
            packageName = SimulationFixtures.DEFAULT_SIM_PACKAGE,
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = q2WithBoxScore,
            observedAt = clock.advanceByMs(20_000L),
            isRtlHint = true
        )
        tracker.processSnapshot(q2Snap)

        val q1Summary = repo.getQuarterSummaries(matchId).first { it.quarter == QuarterSegment.Q1 }
        assertEquals(22, q1Summary.homeQuarterScore)
        assertEquals(18, q1Summary.awayQuarterScore)
        // BUG: updateQuarterSummaries fetches existingSummaries before closing prevQuarter,
        // then overwrites Q1 with the stale pre-close snapshot (resetting endedWallMs back to null).
        assertNotNull(
            "Q1 endedWallMs must remain populated after Q1->Q2 transition with explicit Q1 score",
            q1Summary.endedWallMs
        )
    }

    @Test
    fun zwnjTeamNameInOddsLabel_isRecognizedAndNormalizedToTeamSelection() = runTest {
        val parser = MatchScreenParser()
        val clock = FakeClockProvider()
        val homeWithZwnj = "ذوب\u200Cآهن اصفهان"
        val awayWithZwnj = "آینده\u200Cسازان تهران"

        val root = UiNodeSnapshot(
            children = listOf(
                UiNodeSnapshot(text = homeWithZwnj, viewIdResourceName = "pkg:id/tv_home_team"),
                UiNodeSnapshot(text = awayWithZwnj, viewIdResourceName = "pkg:id/tv_away_team"),
                UiNodeSnapshot(text = "کوارتر: کوارتر ۱", viewIdResourceName = "pkg:id/tv_quarter"),
                // Team-name-labeled odds without generic "ضریب" keyword
                UiNodeSnapshot(text = "$homeWithZwnj: ۱.۸۵"),
                // Explicit odds keyword + team name with ZWNJ
                UiNodeSnapshot(text = "ضریب $awayWithZwnj: 2.10")
            )
        )
        val parsed = parser.parse(
            ScreenSnapshot(
                packageName = SimulationFixtures.DEFAULT_SIM_PACKAGE,
                sourceMethod = ObservationSource.ACCESSIBILITY,
                rootNode = root,
                observedAt = clock.now(),
                isRtlHint = true
            )
        )

        // BUG: extractOddsEntries compares normalizePersianChars(label) (keeps ZWNJ) against
        // canonicalTeamKey(team) (replaces ZWNJ with space), so ZWNJ team-name odds fail to match.
        assertEquals(
            "Expected both ZWNJ team-name odds entries to be extracted, got: ${parsed.oddsEntries}",
            2,
            parsed.oddsEntries.size
        )
        assertTrue(parsed.oddsEntries.any { it.selectionName == homeWithZwnj && it.oddsValueNumeric == 1.85 })
        assertTrue(parsed.oddsEntries.any { it.selectionName == awayWithZwnj && it.oddsValueNumeric == 2.10 })
    }

    @Test
    fun endSessionAndClearLiveMemory_resetsTrackerStateSoReobservedMatchStartsFresh() = runTest {
        val clock = FakeClockProvider()
        val repo = FakeMatchRepository(clock)
        repo.setRetentionMode(RetentionMode.LIVE)
        val tracker = SequentialMatchTracker(MatchScreenParser(), repo, clock, newTestStateController())

        fun makeSnap(homeScore: Int, awayScore: Int, stepMs: Long): ScreenSnapshot = ScreenSnapshot(
            packageName = SimulationFixtures.DEFAULT_SIM_PACKAGE,
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = SimulationFixtures.buildMatchScreenNode(
                title = "لیگ برتر",
                homeTeam = "شهرداری گرگان",
                awayTeam = "ذوب\u200Cآهن اصفهان",
                homeScore = homeScore,
                awayScore = awayScore,
                quarterLabel = "کوارتر ۱",
                statusLabel = "در حال برگزاری",
                clock = "08:00",
                date = "1403/10/01",
                homeOdds = "1.85",
                awayOdds = "2.00"
            ),
            observedAt = clock.advanceByMs(stepMs),
            isRtlHint = true
        )

        // Session 1: observe 10-8 -> 12-8 (+2 scoring event with sequenceIndex = 1)
        val r1 = tracker.processSnapshot(makeSnap(10, 8, 1_000L))
        val r2 = tracker.processSnapshot(makeSnap(12, 8, 5_000L))
        assertEquals(1, r2.recordedScoringEvents)
        val firstSessionStartMs = r1.matchRecord!!.startedWallMs

        // End Live session & clear RAM
        repo.endSessionAndClearLiveMemory()
        assertTrue(repo.getAllMatches().isEmpty())

        // Session 2: observe same match starting at 14-8 (first observation of new session!)
        val rNewSession = tracker.processSnapshot(makeSnap(14, 8, 60_000L))
        val newMatch = rNewSession.matchRecord!!

        // BUG: SequentialMatchTracker still holds stale matchStates[matchId] from before wipe,
        // leaking old startedWallMs and fabricating a +2 delta event from pre-wipe score 12 -> 14.
        assertEquals(
            "Re-observed match after Live RAM wipe must get new startedWallMs",
            rNewSession.matchRecord!!.lastObservedWallMs,
            newMatch.startedWallMs
        )
        assertTrue(newMatch.startedWallMs > firstSessionStartMs)
        assertEquals(
            "First observation after Live RAM wipe must not fabricate delta from pre-wipe score",
            0,
            rNewSession.recordedScoringEvents
        )
    }
}
