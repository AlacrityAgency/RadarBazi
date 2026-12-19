package com.matchmonitor.core.ai.regression

import com.matchmonitor.core.ai.analytics.MatchAnalyticsCalculator
import com.matchmonitor.core.model.IsoTimeFormatter
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.TeamSide
import org.junit.Assert.assertTrue
import org.junit.Test

class AiAnalyticsRegressionTest {

    @Test
    fun compareObservationTime_satisfiesStrictWeakOrderingTransitivityAcrossSessionsWithNtpDrift() {
        // Session 1 experiences NTP wall-clock backward adjustment between e1 (wall=200, mono=100)
        // and e3 (wall=100, mono=200). Session 2 occurs at wall=150 (after reboot, mono=50).
        val a = event(id = "a", session = "s1", wallMs = 200L, monoNs = 100L)
        val b = event(id = "b", session = "s2", wallMs = 150L, monoNs = 50L)
        val c = event(id = "c", session = "s1", wallMs = 100L, monoNs = 200L)

        val cmp = Comparator<ScoringEventRecord> { x, y ->
            MatchAnalyticsCalculator.compareObservationTime(
                aSession = x.sessionId,
                aWallMs = x.observedWallMs,
                aMonoNs = x.observedMonoNs,
                aSeq = x.sequenceIndex,
                aId = x.eventId,
                bSession = y.sessionId,
                bWallMs = y.observedWallMs,
                bMonoNs = y.observedMonoNs,
                bSeq = y.sequenceIndex,
                bId = y.eventId
            )
        }

        // Verify transitivity: if compare(a, c) < 0 and compare(c, b) < 0, then compare(a, b) MUST be < 0
        val ac = cmp.compare(a, c)
        val cb = cmp.compare(c, b)
        val ab = cmp.compare(a, b)
        assertTrue(
            "Comparator violates transitivity cycle: cmp(a,c)=$ac, cmp(c,b)=$cb, cmp(a,b)=$ab",
            !(ac < 0 && cb < 0 && ab > 0)
        )
    }

    private fun event(
        id: String,
        session: String,
        wallMs: Long,
        monoNs: Long
    ) = ScoringEventRecord(
        eventId = id,
        matchId = "m1",
        sessionId = session,
        quarter = QuarterSegment.Q1,
        scoringTeamName = "Home",
        teamSide = TeamSide.HOME,
        sequenceIndex = 1,
        observedWallMs = wallMs,
        observedWallIso = IsoTimeFormatter.formatUtcMs(wallMs),
        observedMonoNs = monoNs,
        rawSourceText = "+2"
    )
}
