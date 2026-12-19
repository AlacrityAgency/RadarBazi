package com.matchmonitor.core.extraction.tracker

import com.matchmonitor.core.extraction.FakeClockProvider
import com.matchmonitor.core.extraction.FakeMatchRepository
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.extraction.newTestStateController
import com.matchmonitor.core.extraction.parser.MatchScreenParser
import com.matchmonitor.core.extraction.simulation.SimulationFixtures
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.TeamSide
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SequentialMatchTrackerTest {

    private val clock = FakeClockProvider()
    private val repo = FakeMatchRepository(clock)
    private val stateController = newTestStateController()
    private val tracker = SequentialMatchTracker(MatchScreenParser(), repo, clock, stateController)

    private fun screen(
        home: String,
        away: String,
        homeScore: Int,
        awayScore: Int,
        quarter: String,
        status: String,
        clockStr: String?,
        date: String?,
        homeOdds: String,
        awayOdds: String
    ): ScreenSnapshot {
        val ts = clock.advanceByMs(10_000L)
        return ScreenSnapshot(
            packageName = SimulationFixtures.DEFAULT_SIM_PACKAGE,
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = SimulationFixtures.buildMatchScreenNode(
                title = "لیگ برتر بسکتبال",
                homeTeam = home,
                awayTeam = away,
                homeScore = homeScore,
                awayScore = awayScore,
                quarterLabel = quarter,
                statusLabel = status,
                clock = clockStr,
                date = date,
                homeOdds = homeOdds,
                awayOdds = awayOdds
            ),
            observedAt = ts,
            isRtlHint = true
        )
    }

    @Test
    fun `leave and return resumes same matchId without overwriting Q1 data or fabricating jump events`() = runTest {
        // Match A Q1: 0-0 -> 2-0 -> 2-3
        val r1 = tracker.processSnapshot(
            screen("شهرداری گرگان", "ذوب‌آهن اصفهان", 0, 0, "کوارتر ۱", "در حال برگزاری", "09:40", "1403/09/28", "1.85", "2.05")
        )
        val matchAId = r1.matchRecord!!.matchId

        // Same odds in Persian digits -> must NOT append duplicate odds!
        val r2 = tracker.processSnapshot(
            screen("شهرداری گرگان", "ذوب‌آهن اصفهان", 2, 0, "کوارتر ۱", "در حال برگزاری", "08:55", "1403/09/28", "۱.۸۵", "۲.۰۵")
        )
        assertEquals(0, r2.recordedOddsChanges)
        assertEquals(1, r2.recordedScoringEvents)

        // Odds shifts 1.85 -> 1.72, Away scores 3pt
        val r3 = tracker.processSnapshot(
            screen("شهرداری گرگان", "ذوب‌آهن اصفهان", 2, 3, "کوارتر ۱", "در حال برگزاری", "08:15", "1403/09/28", "1.72", "2.20")
        )
        assertEquals(2, r3.recordedOddsChanges)

        // Leave to Match B
        val rB = tracker.processSnapshot(
            screen("مهرام تهران", "پالایش نفت آبادان", 18, 15, "کوارتر ۲", "در حال برگزاری", "05:30", "1403/09/28", "1.60", "2.30")
        )
        val matchBId = rB.matchRecord!!.matchId
        assertNotEquals(matchAId, matchBId)
        // First observation of Match B at 18-15 must NOT fabricate scoring events
        assertEquals(0, rB.recordedScoringEvents)
        // Leaving Match A must NOT mark Match A finished
        assertEquals(MatchStatus.IN_PROGRESS, repo.getMatchById(matchAId)?.status)

        // Return to Match A in Q3 on a sub-screen that OMITS date and clock, with large +34 score jump (2 -> 36)
        val rReturnJump = tracker.processSnapshot(
            screen("شهرداری گرگان", "ذوب‌آهن اصفهان", 36, 30, "کوارتر ۳", "در حال برگزاری", null, null, "1.40", "2.80")
        )
        assertEquals(matchAId, rReturnJump.matchRecord!!.matchId)
        // Date preserved from earlier observation
        assertEquals("1403/09/28", rReturnJump.matchRecord!!.sourceReportedDate)
        // Large +34 jump must NOT fabricate a bogus +34 ScoringEventRecord
        assertEquals(0, rReturnJump.recordedScoringEvents)

        // Subsequent +2 in Q3 without clock -> records +2 with null matchMinute/matchSecond (no guessing!)
        val rReturnScore = tracker.processSnapshot(
            screen("شهرداری گرگان", "ذوب‌آهن اصفهان", 38, 30, "کوارتر ۳", "در حال برگزاری", null, null, "1.40", "2.80")
        )
        assertEquals(1, rReturnScore.recordedScoringEvents)

        val eventsA = repo.getScoringEvents(matchAId)
        assertEquals(3, eventsA.size) // +2 (Q1), +3 (Q1), +2 (Q3)
        assertEquals(QuarterSegment.Q1, eventsA[0].quarter)
        assertEquals(TeamSide.HOME, eventsA[0].teamSide)
        assertEquals(2, eventsA[0].pointsScored)
        assertEquals(QuarterSegment.Q1, eventsA[1].quarter)
        assertEquals(TeamSide.AWAY, eventsA[1].teamSide)
        assertEquals(3, eventsA[1].pointsScored)
        assertEquals(QuarterSegment.Q3, eventsA[2].quarter)
        assertEquals(2, eventsA[2].pointsScored)
        assertNull(eventsA[2].matchMinute)
        assertNull(eventsA[2].matchSecond)

        // Monotonic clock strictly non-decreasing across events
        assertTrue(eventsA[1].observedMonoNs > eventsA[0].observedMonoNs)
        assertTrue(eventsA[2].observedMonoNs > eventsA[1].observedMonoNs)

        // Quarter summaries exist for Q1 and Q3, and per-quarter scores remain null (not guessed)
        val qSummaries = repo.getQuarterSummaries(matchAId)
        assertTrue(qSummaries.any { it.quarter == QuarterSegment.Q1 && it.homeQuarterScore == null })
        assertTrue(qSummaries.any { it.quarter == QuarterSegment.Q3 && it.homeQuarterScore == null })

        // Odds history is append-only and preserved across switch/return
        val homeOddsHistory = repo.getOddsHistory(matchAId).filter { it.selectionName == "شهرداری گرگان" }
        assertEquals(3, homeOddsHistory.size) // 1.85 -> 1.72 -> 1.40 (Persian ۱.۸۵ was deduplicated!)
        assertNull(homeOddsHistory[0].previousOddsRaw)
        assertEquals("1.85", homeOddsHistory[0].newOddsRaw)
        assertEquals("1.85", homeOddsHistory[1].previousOddsRaw)
        assertEquals("1.72", homeOddsHistory[1].newOddsRaw)
        assertEquals("1.72", homeOddsHistory[2].previousOddsRaw)
        assertEquals("1.40", homeOddsHistory[2].newOddsRaw)
    }

    @Test
    fun `conflicting non-null dates split matches into distinct matchIds`() = runTest {
        val m1 = tracker.processSnapshot(
            screen("شهرداری گرگان", "ذوب‌آهن اصفهان", 70, 65, "کوارتر ۴", "پایان یافته", "00:00", "1403/09/20", "1.50", "2.50")
        )
        val m2 = tracker.processSnapshot(
            screen("شهرداری گرگان", "ذوب‌آهن اصفهان", 10, 8, "کوارتر ۱", "در حال برگزاری", "06:00", "1403/09/28", "1.80", "2.00")
        )
        assertNotEquals(m1.matchRecord!!.matchId, m2.matchRecord!!.matchId)
        assertEquals(2, repo.getAllMatches().size)
    }

    @Test
    fun `unidentifiable screen records observation without creating empty-team match record`() = runTest {
        val ts = clock.advanceByMs(5_000L)
        val menuSnapshot = ScreenSnapshot(
            packageName = SimulationFixtures.DEFAULT_SIM_PACKAGE,
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = UiNodeSnapshot(
                children = listOf(
                    UiNodeSnapshot(text = "تنظیمات برنامه"),
                    UiNodeSnapshot(text = "اعلان‌ها: فعال")
                )
            ),
            observedAt = ts
        )
        val res = tracker.processSnapshot(menuSnapshot)
        assertNull(res.matchRecord)
        assertEquals(0, repo.getAllMatches().size)
        assertEquals(1, repo.getObservations().size)
        assertNull(repo.getObservations().first().matchId)
    }
}
