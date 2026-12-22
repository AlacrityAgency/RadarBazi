package com.matchmonitor.core.extraction.parser

import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.extraction.tracker.SequentialMatchTracker
import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.MonitoringSessionRecord
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.MonitoringStatusSnapshot
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.PairedMarketTableBuilder
import com.matchmonitor.core.model.PairedTableLayout
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.SessionStatus
import com.matchmonitor.core.model.TeamSide
import com.matchmonitor.core.model.TimeSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * Verifies extraction, sequential tracking, and 2-column 5-row paired tables
 * against exact live English 1xBet (org.xbet.client1 v260.4.0) NBA 2K26 Cyber League
 * accessibility tree dumps captured on a physical POCO X3 Pro.
 */
class XbetLiveEnglishDumpTest {

    private val parser = MatchScreenParser()

    private fun makeSnapshot(
        nodes: List<UiNodeSnapshot>,
        wallMs: Long = 1_766_110_000_000L
    ): ScreenSnapshot = ScreenSnapshot(
        packageName = "org.xbet.client1",
        sourceMethod = ObservationSource.ACCESSIBILITY,
        rootNode = UiNodeSnapshot(
            className = "android.widget.FrameLayout",
            children = nodes
        ),
        observedAt = TimeSnapshot(
            wallMs = wallMs,
            wallIso = "2026-12-20T03:30:00.000Z",
            monoNs = wallMs * 1_000_000L
        ),
        isRtlHint = false
    )

    private fun buildEnglishOverallDump(wallMs: Long = 1_766_110_001_000L): ScreenSnapshot =
        makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №36"),
                UiNodeSnapshot(text = "Including Overtime"),
                UiNodeSnapshot(text = "Oklahoma City Thunder (cyber)"),
                UiNodeSnapshot(text = "\u206614 : 30\u2069"),
                UiNodeSnapshot(text = "time elapsed: "),
                UiNodeSnapshot(text = "13"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "30"),
                UiNodeSnapshot(text = "Dallas Mavericks (cyber)"),
                UiNodeSnapshot(text = "Including Overtime, 2nd quarter, (\u206611-28, 3-2\u2069)"),
                UiNodeSnapshot(text = "All markets"),
                UiNodeSnapshot(text = "Popular"),
                UiNodeSnapshot(text = "Total"),
                UiNodeSnapshot(text = "Handicap"),
                UiNodeSnapshot(text = "Points"),
                UiNodeSnapshot(text = "Including Overtime", isSelected = true),
                UiNodeSnapshot(text = "2nd quarter", isSelected = false),
                UiNodeSnapshot(text = "3rd quarter", isSelected = false),
                UiNodeSnapshot(text = "Team Wins"),
                UiNodeSnapshot(text = "W1"),
                UiNodeSnapshot(text = "2.712"),
                UiNodeSnapshot(text = "W2"),
                UiNodeSnapshot(text = "1.39"),
                UiNodeSnapshot(text = "1X2 In Regular Time"),
                UiNodeSnapshot(text = "W1"),
                UiNodeSnapshot(text = "2.816"),
                UiNodeSnapshot(text = "X"),
                UiNodeSnapshot(text = "20"),
                UiNodeSnapshot(text = "W2"),
                UiNodeSnapshot(text = "1.392"),
                UiNodeSnapshot(text = "Total"),
                UiNodeSnapshot(text = "Over \u200e(190.5)\u200e"),
                UiNodeSnapshot(text = "1.315"),
                UiNodeSnapshot(text = "Under \u200e(190.5)\u200e"),
                UiNodeSnapshot(text = "3.064"),
                UiNodeSnapshot(text = "Over \u200e(194.5)\u200e"),
                UiNodeSnapshot(text = "1.565"),
                UiNodeSnapshot(text = "Under \u200e(194.5)\u200e"),
                UiNodeSnapshot(text = "2.296"),
                UiNodeSnapshot(text = "Popular", isSelected = true),
                UiNodeSnapshot(text = "Favorites"),
                UiNodeSnapshot(text = "Bet slip"),
                UiNodeSnapshot(text = "History"),
                UiNodeSnapshot(text = "Menu")
            ),
            wallMs
        )

    private fun buildEnglishTotalAndTotal1Dump(wallMs: Long = 1_766_110_010_000L): ScreenSnapshot =
        makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №36"),
                UiNodeSnapshot(text = "\u206615 : 30\u2069"),
                UiNodeSnapshot(text = "2nd quarter, (\u206611-28, 4-2\u2069). time elapsed:  13:35"),
                UiNodeSnapshot(text = "All markets"),
                UiNodeSnapshot(text = "Popular"),
                UiNodeSnapshot(text = "Total"),
                UiNodeSnapshot(text = "Handicap"),
                UiNodeSnapshot(text = "Points"),
                UiNodeSnapshot(text = "Including Overtime"),
                UiNodeSnapshot(text = "Total"),
                UiNodeSnapshot(text = "Over \u200e(198.5)\u200e"),
                UiNodeSnapshot(text = "1.94"),
                UiNodeSnapshot(text = "Under \u200e(198.5)\u200e"),
                UiNodeSnapshot(text = "1.86"),
                UiNodeSnapshot(text = "Total 1"),
                UiNodeSnapshot(text = "\u200e(86.5)\u200e Over"),
                UiNodeSnapshot(text = "1.336"),
                UiNodeSnapshot(text = "\u200e(86.5)\u200e Under"),
                UiNodeSnapshot(text = "2.96"),
                UiNodeSnapshot(text = "\u200e(90.5)\u200e Over"),
                UiNodeSnapshot(text = "1.55"),
                UiNodeSnapshot(text = "\u200e(90.5)\u200e Under"),
                UiNodeSnapshot(text = "2.32")
            ),
            wallMs
        )

    private fun buildEnglishHandicapFilterDump(wallMs: Long = 1_766_110_020_000L): ScreenSnapshot =
        makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №36"),
                UiNodeSnapshot(text = "\u206617 : 30\u2069"),
                UiNodeSnapshot(text = "2nd quarter, (\u206611-28, 6-2\u2069). time elapsed:  13:50"),
                UiNodeSnapshot(text = "Popular"),
                UiNodeSnapshot(text = "Total"),
                UiNodeSnapshot(text = "Handicap"),
                UiNodeSnapshot(text = "Points"),
                UiNodeSnapshot(text = "Special"),
                // Inline OVERALL Handicap (5 rows x 2 columns)
                UiNodeSnapshot(text = "Including Overtime"),
                UiNodeSnapshot(text = "Handicap"),
                UiNodeSnapshot(text = "1 \u200e(-5.5)\u200e"),
                UiNodeSnapshot(text = "3.075"),
                UiNodeSnapshot(text = "2 \u200e(5.5)\u200e"),
                UiNodeSnapshot(text = "1.312"),
                UiNodeSnapshot(text = "1 \u200e(4.5)\u200e"),
                UiNodeSnapshot(text = "2.304"),
                UiNodeSnapshot(text = "2 \u200e(-4.5)\u200e"),
                UiNodeSnapshot(text = "1.56"),
                UiNodeSnapshot(text = "1 \u200e(9.5)\u200e"),
                UiNodeSnapshot(text = "1.895"),
                UiNodeSnapshot(text = "2 \u200e(-9.5)\u200e"),
                UiNodeSnapshot(text = "1.905"),
                // Inline Q2 Handicap
                UiNodeSnapshot(text = "2nd quarter"),
                UiNodeSnapshot(text = "Handicap"),
                UiNodeSnapshot(text = "1 \u200e(-6.5)\u200e"),
                UiNodeSnapshot(text = "3.035"),
                UiNodeSnapshot(text = "2 \u200e(6.5)\u200e"),
                UiNodeSnapshot(text = "1.32"),
                UiNodeSnapshot(text = "1 \u200e(-1.5)\u200e"),
                UiNodeSnapshot(text = "2.065"),
                UiNodeSnapshot(text = "2 \u200e(1.5)\u200e"),
                UiNodeSnapshot(text = "1.69")
            ),
            wallMs
        )

    @Test
    fun parsesRealEnglishCyberLeagueOverallWithDistinctTeamWinsAnd1x2InRegularTime() {
        val parsed = parser.parse(buildEnglishOverallDump())

        assertEquals("Oklahoma City Thunder (cyber)", parsed.homeTeamName)
        assertEquals("Dallas Mavericks (cyber)", parsed.awayTeamName)
        assertEquals(14, parsed.homeScore)
        assertEquals(30, parsed.awayScore)
        assertEquals("13:30", parsed.sourceReportedClock)
        assertEquals(QuarterSegment.Q2, parsed.quarter)
        assertEquals(QuarterSegment.OVERALL, parsed.activeMarketQuarter)
        assertEquals(MatchStatus.IN_PROGRESS, parsed.status)
        assertEquals(11 to 28, parsed.explicitQuarterScores[QuarterSegment.Q1])
        assertEquals(3 to 2, parsed.explicitQuarterScores[QuarterSegment.Q2])

        // Team Wins (2) + 1X2 In Regular Time (3) + Total (4) = 9 distinct entries
        assertEquals(9, parsed.oddsEntries.size)
        assertTrue(parsed.oddsEntries.all { it.quarter == QuarterSegment.OVERALL })

        val teamWins = parsed.oddsEntries.filter { it.marketName == "Team Wins" }
        assertEquals(2, teamWins.size)
        assertEquals(2.712, teamWins.first { it.selectionName == "W1" }.oddsValueNumeric)
        assertEquals(1.39, teamWins.first { it.selectionName == "W2" }.oddsValueNumeric)

        val reg1x2 = parsed.oddsEntries.filter { it.marketName == "1X2 In Regular Time" }
        assertEquals(3, reg1x2.size)
        assertEquals(2.816, reg1x2.first { it.selectionName == "W1" }.oddsValueNumeric)
        assertEquals(20.0, reg1x2.first { it.selectionName == "X" }.oddsValueNumeric)
        assertEquals(1.392, reg1x2.first { it.selectionName == "W2" }.oddsValueNumeric)

        val total = parsed.oddsEntries.filter { it.marketName == "Total" }
        assertEquals(4, total.size)
        assertEquals(1.315, total.first { it.selectionName == "Over (190.5)" }.oddsValueNumeric)
    }

    @Test
    fun tracksEnglishTotal1AndInlineMultiQuarterHandicapWithLiveBaskets() = runBlocking {
        val repo = InMemoryRepo()
        val tracker = SequentialMatchTracker(
            parser = parser,
            matchRepository = repo,
            clockProvider = object : ClockProvider {
                override fun now() = TimeSnapshot(1_766_110_000_000L, "2026-12-20T03:30:00.000Z", 1L)
            },
            stateController = NoopStateController()
        )

        // Frame 1: Full header (14:30)
        val r1 = tracker.processSnapshot(buildEnglishOverallDump(1_766_110_001_000L))
        assertNotNull(r1.matchRecord)
        val matchId = r1.matchRecord!!.matchId

        // Frame 2: Total chip view (15:30 -> +1 free throw! Includes Total + Total 1 "(86.5) Over" format!)
        val r2 = tracker.processSnapshot(buildEnglishTotalAndTotal1Dump(1_766_110_010_000L))
        assertEquals(1, r2.recordedScoringEvents)
        assertEquals(6, r2.recordedOddsChanges) // 2 Total + 4 Total 1
        assertEquals(15, r2.matchRecord?.homeScore)
        assertEquals(30, r2.matchRecord?.awayScore)

        // Frame 3: Handicap chip view (17:30 -> +2 basket! Inline OVERALL + Inline Q2 Handicap!)
        val r3 = tracker.processSnapshot(buildEnglishHandicapFilterDump(1_766_110_020_000L))
        assertEquals(1, r3.recordedScoringEvents)
        assertEquals(10, r3.recordedOddsChanges) // 6 OVERALL + 4 Q2

        val events = repo.getScoringEvents(matchId)
        assertEquals(2, events.size)
        assertEquals(1, events[0].pointsScored)
        assertEquals(TeamSide.HOME, events[0].teamSide)
        assertEquals(2, events[1].pointsScored)
        assertEquals(TeamSide.HOME, events[1].teamSide)

        val allOdds = repo.getOddsHistory(matchId)
        assertFalse(allOdds.any { it.newOddsRaw == SequentialMatchTracker.OPTION_REMOVED_TOKEN })

        // Verify PairedMarketTableBuilder pairs Total 1 ("(86.5) Over" / "(86.5) Under") and both Handicap quarters!
        val tables = PairedMarketTableBuilder.buildTables(
            records = allOdds,
            homeTeamName = "Oklahoma City Thunder (cyber)",
            awayTeamName = "Dallas Mavericks (cyber)",
            groupByQuarter = true
        )

        val total1Table = tables.first { it.quarter == QuarterSegment.OVERALL && it.marketName == "Total 1" }
        assertEquals(PairedTableLayout.TWO_COLUMN_PAIRED, total1Table.layout)
        assertEquals(2, total1Table.sideOneOptionCount)
        assertEquals(2, total1Table.sideTwoOptionCount)
        assertEquals("(86.5) Over", total1Table.pairedRows[0].sideOne?.selectionName)
        assertEquals("1.336", total1Table.pairedRows[0].sideOne?.latestOddsRaw)
        assertEquals("(86.5) Under", total1Table.pairedRows[0].sideTwo?.selectionName)
        assertEquals("2.96", total1Table.pairedRows[0].sideTwo?.latestOddsRaw)

        val overallHandicap = tables.first { it.quarter == QuarterSegment.OVERALL && it.marketName == "Handicap" }
        assertEquals(3, overallHandicap.pairedRows.size)
        assertEquals("1 (-5.5)", overallHandicap.pairedRows[0].sideOne?.selectionName)
        assertEquals("2 (5.5)", overallHandicap.pairedRows[0].sideTwo?.selectionName)

        val q2Handicap = tables.first { it.quarter == QuarterSegment.Q2 && it.marketName == "Handicap" }
        assertEquals(2, q2Handicap.pairedRows.size)
        assertEquals("1 (-6.5)", q2Handicap.pairedRows[0].sideOne?.selectionName)
        assertEquals("2 (6.5)", q2Handicap.pairedRows[0].sideTwo?.selectionName)
    }

    @Test
    fun lateQuarter4PointsStayInQ4EvenWhenQ4OddsDisappearAndStaleQuarterTabsAppear() = runBlocking {
        val repo = InMemoryRepo()
        val tracker = SequentialMatchTracker(
            parser = parser,
            matchRepository = repo,
            clockProvider = object : ClockProvider {
                override fun now() = TimeSnapshot(1_766_120_000_000L, "2026-12-20T04:00:00.000Z", 1L)
            },
            stateController = NoopStateController()
        )

        // Frame 1: Q4 at 45:10, 95:92, Q4 odds already removed by 1xBet, only "2nd quarter" / "3rd quarter" tabs left in bar!
        val q4Frame1 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №35"),
                UiNodeSnapshot(text = "Including Overtime"),
                UiNodeSnapshot(text = "Denver Nuggets (cyber)"),
                UiNodeSnapshot(text = "\u206695 : 92\u2069"),
                UiNodeSnapshot(text = "time elapsed: "),
                UiNodeSnapshot(text = "45"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "10"),
                UiNodeSnapshot(text = "Detroit Pistons (cyber)"),
                UiNodeSnapshot(text = "Including Overtime, (\u206622-26, 27-26, 28-24, 18-16\u2069)"),
                UiNodeSnapshot(text = "All markets"),
                UiNodeSnapshot(text = "Including Overtime", isSelected = true),
                UiNodeSnapshot(text = "2nd quarter", isSelected = false),
                UiNodeSnapshot(text = "3rd quarter", isSelected = false)
            ),
            wallMs = 1_766_120_001_000L
        )
        val r1 = tracker.processSnapshot(q4Frame1)
        assertNotNull(r1.matchRecord)
        assertEquals(QuarterSegment.Q4, r1.matchRecord!!.currentQuarter)
        val matchId = r1.matchRecord!!.matchId

        // Frame 2: Late Q4 3-pointer at 46:35 (98:92) while user is NOT on Q4 tab -> MUST attribute to Q4 (NOT Q2 or Q3!)
        val q4Frame2 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №35"),
                UiNodeSnapshot(text = "\u206698 : 92\u2069"),
                UiNodeSnapshot(text = "(\u206622-26, 27-26, 28-24, 21-16\u2069). time elapsed:  46:35"),
                UiNodeSnapshot(text = "Including Overtime", isSelected = true),
                UiNodeSnapshot(text = "2nd quarter", isSelected = false),
                UiNodeSnapshot(text = "3rd quarter", isSelected = false)
            ),
            wallMs = 1_766_120_015_000L
        )
        val r2 = tracker.processSnapshot(q4Frame2)
        assertEquals(1, r2.recordedScoringEvents)
        assertEquals(QuarterSegment.Q4, r2.matchRecord!!.currentQuarter)

        val events = repo.getScoringEvents(matchId)
        assertEquals(1, events.size)
        assertEquals(QuarterSegment.Q4, events[0].quarter)
        assertEquals(3, events[0].pointsScored)
        assertEquals(46, events[0].matchMinute)
        assertEquals(35, events[0].matchSecond)

        // Verify Q4 summary dynamically updated to 21-16 while Q1..Q3 kept exact final quarter scores
        val quarters = repo.getQuarterSummaries(matchId).associateBy { it.quarter }
        assertEquals(22, quarters[QuarterSegment.Q1]?.homeQuarterScore)
        assertEquals(26, quarters[QuarterSegment.Q1]?.awayQuarterScore)
        assertEquals(27, quarters[QuarterSegment.Q2]?.homeQuarterScore)
        assertEquals(28, quarters[QuarterSegment.Q3]?.homeQuarterScore)
        assertEquals(21, quarters[QuarterSegment.Q4]?.homeQuarterScore)
        assertEquals(16, quarters[QuarterSegment.Q4]?.awayQuarterScore)
    }

    @Test
    fun q2ClosesOnQ3TransitionAndQ4After4619NeverLeaksScoringOrOddsIntoQ2() = runBlocking {
        val repo = InMemoryRepo()
        val tracker = SequentialMatchTracker(
            parser = parser,
            matchRepository = repo,
            clockProvider = object : ClockProvider {
                override fun now() = TimeSnapshot(1_766_130_000_000L, "2026-12-21T17:00:00.000Z", 1L)
            },
            stateController = NoopStateController()
        )

        // Frame 1: Q2 live at 22:10 (57:61 -> Q1 29-30, Q2 28-31)
        val q2Frame = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №40"),
                UiNodeSnapshot(text = "Including Overtime"),
                UiNodeSnapshot(text = "Boston Celtics (cyber)"),
                UiNodeSnapshot(text = "\u206657 : 61\u2069"),
                UiNodeSnapshot(text = "time elapsed: "),
                UiNodeSnapshot(text = "22"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "10"),
                UiNodeSnapshot(text = "Miami Heat (cyber)"),
                UiNodeSnapshot(text = "Including Overtime, 2nd quarter, (\u206629-30, 28-31\u2069)"),
                UiNodeSnapshot(text = "2nd quarter", isSelected = true),
                UiNodeSnapshot(text = "Handicap"),
                UiNodeSnapshot(text = "1 (-1.5)"),
                UiNodeSnapshot(text = "1.85")
            ),
            wallMs = 1_766_130_010_000L
        )
        val rQ2 = tracker.processSnapshot(q2Frame)
        val matchId = rQ2.matchRecord!!.matchId
        assertEquals(QuarterSegment.Q2, rQ2.matchRecord!!.currentQuarter)
        val q2OddsCountBeforeQ3 = repo.getOddsHistory(matchId, QuarterSegment.Q2).size
        assertEquals(1, q2OddsCountBeforeQ3)

        // Frame 2: Boundary 24:00 where Q3 has already started (3 pairs in scoreboard -> Q3, NOT Q2!)
        val q3BoundaryFrame = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №40"),
                UiNodeSnapshot(text = "\u206657 : 62\u2069"),
                UiNodeSnapshot(text = "time elapsed: 24:00"),
                UiNodeSnapshot(text = "Including Overtime, (\u206629-30, 28-31, 0-1\u2069)"),
                UiNodeSnapshot(text = "3rd quarter", isSelected = true)
            ),
            wallMs = 1_766_130_060_000L
        )
        val rQ3 = tracker.processSnapshot(q3BoundaryFrame)
        assertEquals(QuarterSegment.Q3, rQ3.matchRecord!!.currentQuarter)
        assertEquals(1, rQ3.recordedScoringEvents)
        assertEquals(QuarterSegment.Q3, repo.getScoringEvents(matchId).last().quarter)

        // Q2 MUST now be definitively closed (endedWallMs != null) and frozen!
        val q2AfterQ3 = repo.getQuarterSummaries(matchId).first { it.quarter == QuarterSegment.Q2 }
        assertNotNull("Q2 must close immediately once Q3 starts", q2AfterQ3.endedWallMs)
        val q2FrozenLastObs = q2AfterQ3.lastObservedWallMs

        // Frame 3: Q4 at 46:19 — Q4 tab disappears, "Overtime" selected + leftover "2nd quarter" right above "Handicap"
        val q4At4619 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №40"),
                UiNodeSnapshot(text = "Boston Celtics (cyber)"),
                UiNodeSnapshot(text = "\u2066117 : 121\u2069"),
                UiNodeSnapshot(text = "time elapsed: "),
                UiNodeSnapshot(text = "46"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "19"),
                UiNodeSnapshot(text = "Miami Heat (cyber)"),
                UiNodeSnapshot(text = "Including Overtime, (\u206629-30, 28-31, 31-35, 29-25\u2069)"),
                UiNodeSnapshot(text = "Overtime", isSelected = true),
                UiNodeSnapshot(text = "2nd quarter", isSelected = false),
                UiNodeSnapshot(text = "Handicap"),
                UiNodeSnapshot(text = "1 (-3.5)"),
                UiNodeSnapshot(text = "2.15")
            ),
            wallMs = 1_766_130_300_000L
        )
        val r4619 = tracker.processSnapshot(q4At4619)
        assertEquals(QuarterSegment.Q4, r4619.matchRecord!!.currentQuarter)

        // Frame 4: Q4 at 46:45 — +3 Home, AND stale "2nd quarter" tab accidentally marked selected + bogus wall clock "20:45"
        val q4WithStaleQ2TabAndBogusClock = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №40"),
                UiNodeSnapshot(text = "\u2066120 : 121\u2069"),
                UiNodeSnapshot(text = "time elapsed: "),
                UiNodeSnapshot(text = "20:45"),
                UiNodeSnapshot(text = "(\u206629-30, 28-31, 31-35, 32-25\u2069)"),
                UiNodeSnapshot(text = "2nd quarter", isSelected = true),
                UiNodeSnapshot(text = "Handicap"),
                UiNodeSnapshot(text = "1 (-1.5)"),
                UiNodeSnapshot(text = "1.77")
            ),
            wallMs = 1_766_130_325_000L
        )
        val r4645 = tracker.processSnapshot(q4WithStaleQ2TabAndBogusClock)
        assertEquals(QuarterSegment.Q4, r4645.matchRecord!!.currentQuarter)
        assertEquals(1, r4645.recordedScoringEvents)

        // Frame 5: Q4 full time 48:00 (122:123 -> +2 Home, +2 Away) -> Q4 must also close!
        val q4FullTime = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №40"),
                UiNodeSnapshot(text = "\u2066122 : 123\u2069"),
                UiNodeSnapshot(text = "time elapsed: 48:00"),
                UiNodeSnapshot(text = "(\u206629-30, 28-31, 31-35, 34-27\u2069)")
            ),
            wallMs = 1_766_130_400_000L
        )
        val rFull = tracker.processSnapshot(q4FullTime)
        assertEquals(QuarterSegment.Q4, rFull.matchRecord!!.currentQuarter)
        assertEquals(2, rFull.recordedScoringEvents)

        // ASSERTIONS:
        // 1. ZERO scoring events leaked into Q2 after Q2 closed!
        assertTrue(repo.getScoringEvents(matchId, QuarterSegment.Q2).isEmpty())
        // 2. All late-Q4 scoring events (+3, +2, +2) landed strictly in Q4!
        val q4Events = repo.getScoringEvents(matchId, QuarterSegment.Q4)
        assertEquals(3, q4Events.size)
        assertEquals(listOf(3, 2, 2), q4Events.map { it.pointsScored })
        // 3. ZERO odds from 46:19+ leaked into closed Q2 (re-routed to OVERALL instead)!
        assertEquals(q2OddsCountBeforeQ3, repo.getOddsHistory(matchId, QuarterSegment.Q2).size)
        val overallOdds = repo.getOddsHistory(matchId, QuarterSegment.OVERALL)
        assertTrue(overallOdds.any { it.selectionName == "1 (-3.5)" && it.oddsValueRaw == "2.15" })
        assertTrue(overallOdds.any { it.selectionName == "1 (-1.5)" && it.oddsValueRaw == "1.77" })
        // 4. Q1, Q2, Q3, and Q4 are ALL closed (endedWallMs != null), and Q2's timestamp stayed frozen!
        val finalSummaries = repo.getQuarterSummaries(matchId).associateBy { it.quarter }
        assertNotNull(finalSummaries[QuarterSegment.Q1]?.endedWallMs)
        assertNotNull(finalSummaries[QuarterSegment.Q2]?.endedWallMs)
        assertEquals(q2FrozenLastObs, finalSummaries[QuarterSegment.Q2]?.lastObservedWallMs)
        assertNotNull(finalSummaries[QuarterSegment.Q3]?.endedWallMs)
        assertNotNull(finalSummaries[QuarterSegment.Q4]?.endedWallMs)
    }

    @Test
    fun q1LateFreeThrowAt1201AttributesToQ1AndTransientScoreDropNeverLosesQ2Basket() = runBlocking {
        val repo = InMemoryRepo()
        val tracker = SequentialMatchTracker(
            parser = parser,
            matchRepository = repo,
            clockProvider = object : ClockProvider {
                override fun now() = TimeSnapshot(1_766_140_000_000L, "2026-12-21T18:00:00.000Z", 1L)
            },
            stateController = NoopStateController()
        )

        // Frame 1: End of Q1 at 11:59 (29-29)
        val f1 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №41"),
                UiNodeSnapshot(text = "Chicago Bulls (cyber)"),
                UiNodeSnapshot(text = "\u206629 : 29\u2069"),
                UiNodeSnapshot(text = "time elapsed: 11:59"),
                UiNodeSnapshot(text = "New York Knicks (cyber)"),
                UiNodeSnapshot(text = "Including Overtime, 1st quarter, (\u206629-29\u2069)")
            ),
            wallMs = 1_766_140_001_000L
        )
        val matchId = tracker.processSnapshot(f1).matchRecord!!.matchId

        // Frame 2: Clock ticks to 12:01 (Q2), while Q1's final free throw (+1 Away) arrives in Q1's breakdown (29-30, 0-0)!
        // Must attribute that +1 Away to Q1 (not Q2!), keeping Q1 and Q2 sums aligned with scoreboard!
        val f2 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №41"),
                UiNodeSnapshot(text = "\u206629 : 30\u2069"),
                UiNodeSnapshot(text = "time elapsed: 12:01"),
                UiNodeSnapshot(text = "Including Overtime, 2nd quarter, (\u206629-30, 0-0\u2069)")
            ),
            wallMs = 1_766_140_003_000L
        )
        val r2 = tracker.processSnapshot(f2)
        assertEquals(1, r2.recordedScoringEvents)
        assertEquals(QuarterSegment.Q1, repo.getScoringEvents(matchId).last().quarter)

        // Frame 3: Real Q2 basket (+2 Home -> 31:30, breakdown 29-30, 2-0)
        val f3 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №41"),
                UiNodeSnapshot(text = "\u206631 : 30\u2069"),
                UiNodeSnapshot(text = "time elapsed: 12:30"),
                UiNodeSnapshot(text = "Including Overtime, 2nd quarter, (\u206629-30, 2-0\u2069)")
            ),
            wallMs = 1_766_140_020_000L
        )
        assertEquals(1, tracker.processSnapshot(f3).recordedScoringEvents)
        assertEquals(QuarterSegment.Q2, repo.getScoringEvents(matchId).last().quarter)

        // Frame 4: Transient glitch frame where header scrolled and a stray "12 : 10" was seen (NO breakdown)
        val fGlitch = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №41"),
                UiNodeSnapshot(text = "Chicago Bulls (cyber)"),
                UiNodeSnapshot(text = "12 : 10"),
                UiNodeSnapshot(text = "time elapsed: 12:45"),
                UiNodeSnapshot(text = "New York Knicks (cyber)")
            ),
            wallMs = 1_766_140_025_000L
        )
        assertEquals(0, tracker.processSnapshot(fGlitch).recordedScoringEvents)

        // Frame 5: Real Q2 basket (+2 Home -> 33:30, breakdown 29-30, 4-0) MUST NOT be lost after glitch frame!
        val f5 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №41"),
                UiNodeSnapshot(text = "\u206633 : 30\u2069"),
                UiNodeSnapshot(text = "time elapsed: 13:00"),
                UiNodeSnapshot(text = "Including Overtime, 2nd quarter, (\u206629-30, 4-0\u2069)")
            ),
            wallMs = 1_766_140_030_000L
        )
        assertEquals(1, tracker.processSnapshot(f5).recordedScoringEvents)

        // Verify exact Q1 and Q2 event totals: Q1 has +1 Away, Q2 has +2 + +2 = +4 Home!
        val q1Events = repo.getScoringEvents(matchId, QuarterSegment.Q1)
        val q2Events = repo.getScoringEvents(matchId, QuarterSegment.Q2)
        assertEquals(1, q1Events.size)
        assertEquals(TeamSide.AWAY, q1Events[0].teamSide)
        assertEquals(1, q1Events[0].pointsScored)
        assertEquals(2, q2Events.size)
        assertEquals(4, q2Events.sumOf { it.pointsScored ?: 0 })
    }

    @Test
    fun embeddedForeignMatchCardOrLiveListNeverOverwritesClosedQ1ToQ3OrLeaksForeignOdds() = runBlocking {
        val repo = InMemoryRepo()
        val tracker = SequentialMatchTracker(
            parser = parser,
            matchRepository = repo,
            clockProvider = object : ClockProvider {
                override fun now() = TimeSnapshot(1_766_150_000_000L, "2026-12-21T20:55:00.000Z", 1L)
            },
            stateController = NoopStateController()
        )

        // Real Atlanta Hawks vs Dallas Mavericks in Q4 at 46:14 (107:96, Q1=38-23, Q2=22-26, Q3=27-15, Q4=20-32)
        val atlantaQ4 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №30"),
                UiNodeSnapshot(text = "Including Overtime"),
                UiNodeSnapshot(text = "Atlanta Hawks (cyber)"),
                UiNodeSnapshot(text = "\u2066107 : 96\u2069"),
                UiNodeSnapshot(text = "time elapsed: "),
                UiNodeSnapshot(text = "46"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "14"),
                UiNodeSnapshot(text = "Dallas Mavericks (cyber)"),
                UiNodeSnapshot(text = "Including Overtime, 4th quarter, (\u206638-23, 22-26, 27-15, 20-32\u2069)"),
                UiNodeSnapshot(text = "All markets")
            ),
            wallMs = 1_766_150_010_000L
        )
        val matchId = tracker.processSnapshot(atlantaQ4).matchRecord!!.matchId

        // Frame 2: All Atlanta markets close; 1xBet renders an embedded "Similar events" / second league match
        // in Q3 (34-33, 31-25, 14-21) with foreign Team Wins W1=2.25 / W2=1.584 below the header!
        val embeddedForeignCard = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №30"),
                UiNodeSnapshot(text = "Atlanta Hawks (cyber)"),
                UiNodeSnapshot(text = "\u2066107 : 96\u2069"),
                UiNodeSnapshot(text = "Dallas Mavericks (cyber)"),
                UiNodeSnapshot(text = "All markets"),
                UiNodeSnapshot(text = "Similar events"),
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №31"),
                UiNodeSnapshot(text = "Including Overtime, 3rd quarter, (\u206634-33, 31-25, 14-21\u2069)"),
                UiNodeSnapshot(text = "Team Wins"),
                UiNodeSnapshot(text = "W1"),
                UiNodeSnapshot(text = "2.25"),
                UiNodeSnapshot(text = "W2"),
                UiNodeSnapshot(text = "1.584")
            ),
            wallMs = 1_766_150_020_000L
        )
        tracker.processSnapshot(embeddedForeignCard)

        // Frame 3: Even WITHOUT a "Similar events" label (raw foreign Q3 breakdown + regressed score/odds),
        // closed Q1..Q3 MUST stay untouched (38-23, 22-26, 27-15) and Q4 must stay 20-32!
        val unlabeledForeignBreakdown = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №30"),
                UiNodeSnapshot(text = "Atlanta Hawks (cyber)"),
                UiNodeSnapshot(text = "\u2066107 : 96\u2069"),
                UiNodeSnapshot(text = "Dallas Mavericks (cyber)"),
                UiNodeSnapshot(text = "Including Overtime, 3rd quarter, (\u206634-33, 31-25, 14-21\u2069)")
            ),
            wallMs = 1_766_150_030_000L
        )
        tracker.processSnapshot(unlabeledForeignBreakdown)

        // Frame 4: Collapsed/unidentified screen of another live match (score 79:79 << 107:96) with Team Wins W1=2.325
        val foreignCollapsedOtherMatch = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "\u206679 : 79\u2069"),
                UiNodeSnapshot(text = "time elapsed: 33:10"),
                UiNodeSnapshot(text = "Team Wins"),
                UiNodeSnapshot(text = "W1"),
                UiNodeSnapshot(text = "2.325"),
                UiNodeSnapshot(text = "W2"),
                UiNodeSnapshot(text = "1.525")
            ),
            wallMs = 1_766_150_040_000L
        )
        tracker.processSnapshot(foreignCollapsedOtherMatch)

        // Frame 5: Multi-match Live Basketball list screen showing 2 matches at once
        val multiMatchLiveList = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Atlanta Hawks (cyber)"),
                UiNodeSnapshot(text = "107 : 96"),
                UiNodeSnapshot(text = "Dallas Mavericks (cyber)"),
                UiNodeSnapshot(text = "4th quarter, (38-23, 22-26, 27-15, 20-32)"),
                UiNodeSnapshot(text = "Los Angeles Lakers (cyber)"),
                UiNodeSnapshot(text = "79 : 79"),
                UiNodeSnapshot(text = "Boston Celtics (cyber)"),
                UiNodeSnapshot(text = "3rd quarter, (34-33, 31-25, 14-21)"),
                UiNodeSnapshot(text = "Team Wins"),
                UiNodeSnapshot(text = "W1"),
                UiNodeSnapshot(text = "2.125")
            ),
            wallMs = 1_766_150_050_000L
        )
        tracker.processSnapshot(multiMatchLiveList)

        // ASSERTIONS:
        // 1. Q1..Q4 table scores remained 100% locked at Atlanta's exact scores!
        val quarters = repo.getQuarterSummaries(matchId).associateBy { it.quarter }
        assertEquals(38, quarters[QuarterSegment.Q1]?.homeQuarterScore)
        assertEquals(23, quarters[QuarterSegment.Q1]?.awayQuarterScore)
        assertEquals(22, quarters[QuarterSegment.Q2]?.homeQuarterScore)
        assertEquals(26, quarters[QuarterSegment.Q2]?.awayQuarterScore)
        assertEquals(27, quarters[QuarterSegment.Q3]?.homeQuarterScore)
        assertEquals(15, quarters[QuarterSegment.Q3]?.awayQuarterScore)
        assertEquals(20, quarters[QuarterSegment.Q4]?.homeQuarterScore)
        assertEquals(32, quarters[QuarterSegment.Q4]?.awayQuarterScore)

        // 2. ZERO foreign Team Wins odds (2.25 / 2.325 / 2.125) bled into Atlanta Hawks vs Dallas Mavericks!
        val odds = repo.getOddsHistory(matchId)
        assertTrue("Foreign odds must not bleed into Atlanta match", odds.isEmpty())
    }

    @Test
    fun englishLateQ4ClosedMarketsKeepsExactPrimaryClockAndIgnoresEmbeddedRecommendations() = runBlocking {
        val repo = InMemoryRepo()
        val tracker = SequentialMatchTracker(
            parser = parser,
            matchRepository = repo,
            clockProvider = object : ClockProvider {
                override fun now() = TimeSnapshot(1_766_210_000_000L, "2026-12-22T09:40:00.000Z", 1L)
            },
            stateController = NoopStateController()
        )

        val frame1 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №11"),
                UiNodeSnapshot(text = "Including Overtime"),
                UiNodeSnapshot(text = "Atlanta Hawks (cyber)"),
                UiNodeSnapshot(text = "\u206699 : 94\u2069"),
                UiNodeSnapshot(text = "time elapsed:"),
                UiNodeSnapshot(text = "46"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "14"),
                UiNodeSnapshot(text = "Dallas Mavericks (cyber)"),
                UiNodeSnapshot(text = "Including Overtime, 4th quarter, (\u206638-23, 22-26, 27-15, 12-30\u2069)"),
                UiNodeSnapshot(text = "All markets")
            ),
            wallMs = 1_766_210_001_000L
        )
        val r1 = tracker.processSnapshot(frame1)
        val matchId = r1.matchRecord!!.matchId

        // Markets close after 46:14; English 1xBet renders "No bets available..." + embedded live Q2 card at 19:22
        val frame2 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "Basketball. NBA 2K26. Cyber League. №11"),
                UiNodeSnapshot(text = "Including Overtime"),
                UiNodeSnapshot(text = "Atlanta Hawks (cyber)"),
                UiNodeSnapshot(text = "\u2066101 : 94\u2069"),
                UiNodeSnapshot(text = "time elapsed:"),
                UiNodeSnapshot(text = "46"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "42"),
                UiNodeSnapshot(text = "Dallas Mavericks (cyber)"),
                UiNodeSnapshot(text = "Including Overtime, 4th quarter, (\u206638-23, 22-26, 27-15, 14-30\u2069)"),
                UiNodeSnapshot(text = "You have no available bets. We have selected other events that might interest you"),
                UiNodeSnapshot(text = "NBA 2K26. Cyber League. №12"),
                UiNodeSnapshot(text = "Live"),
                UiNodeSnapshot(text = "Including Overtime, 2nd quarter, time elapsed: 19:22 (34-33, 31-25)"),
                UiNodeSnapshot(text = "Team Wins"),
                UiNodeSnapshot(text = "W1"),
                UiNodeSnapshot(text = "2.25"),
                UiNodeSnapshot(text = "W2"),
                UiNodeSnapshot(text = "1.584")
            ),
            wallMs = 1_766_210_025_000L
        )
        val r2 = tracker.processSnapshot(frame2)
        assertEquals(1, r2.recordedScoringEvents)
        assertEquals(0, r2.recordedOddsChanges)

        val ev = repo.getScoringEvents(matchId).single()
        assertEquals(TeamSide.HOME, ev.teamSide)
        assertEquals(2, ev.pointsScored)
        assertEquals(46, ev.matchMinute)
        assertEquals(42, ev.matchSecond)
        assertEquals("46:42", ev.sourceReportedTime)
        assertEquals(QuarterSegment.Q4, ev.quarter)
        assertTrue(repo.getOddsHistory(matchId).isEmpty())
    }

    private class NoopStateController : MonitoringStateController {
        override fun observeStatus(): Flow<MonitoringStatusSnapshot> = flowOf(MonitoringStatusSnapshot())
        override fun updateServiceRunning(running: Boolean) {}
        override fun updateCapturing(capturing: Boolean) {}
        override fun updateAccessibilityConnected(connected: Boolean) {}
        override fun updateOcrConsentGranted(granted: Boolean) {}
        override fun updateActiveMatch(match: MatchRecord?) {}
        override fun updateLastExtractionError(error: String?) {}
    }

    private class InMemoryRepo : MatchRepository {
        private val matches = linkedMapOf<String, MatchRecord>()
        private val summaries = linkedMapOf<String, MatchQuarterSummary>()
        private val events = mutableListOf<ScoringEventRecord>()
        private val odds = mutableListOf<OddsHistoryRecord>()
        private val observations = mutableListOf<ObservationRecord>()
        private val chats = mutableListOf<ChatMessageRecord>()
        private var session: MonitoringSessionRecord? = null
        private var retention = RetentionConfig(mode = RetentionMode.LIVE)

        override fun observeMatches(): Flow<List<MatchRecord>> = flowOf(matches.values.toList())
        override suspend fun getAllMatches(): List<MatchRecord> = matches.values.toList()
        override suspend fun getOrderedMatchIds(scopeMatchIds: List<String>): List<String> =
            if (scopeMatchIds.isEmpty()) matches.keys.toList() else scopeMatchIds.filter { matches.containsKey(it) }
        override suspend fun getMatchesByIds(matchIds: List<String>): List<MatchRecord> = matchIds.mapNotNull { matches[it] }
        override suspend fun getMatchesBatch(limit: Int, offset: Int): List<MatchRecord> = matches.values.drop(offset).take(limit)
        override suspend fun getMatchById(matchId: String): MatchRecord? = matches[matchId]
        override suspend fun getQuarterSummaries(matchId: String): List<MatchQuarterSummary> = summaries.values.filter { it.matchId == matchId }
        override suspend fun getQuarterSummariesForMatches(matchIds: List<String>): Map<String, List<MatchQuarterSummary>> =
            matchIds.associateWith { id -> summaries.values.filter { it.matchId == id } }
        override fun observeQuarterSummaries(matchId: String): Flow<List<MatchQuarterSummary>> = flowOf(summaries.values.filter { it.matchId == matchId })
        override suspend fun getScoringEvents(matchId: String, quarter: QuarterSegment?): List<ScoringEventRecord> =
            events.filter { it.matchId == matchId && (quarter == null || it.quarter == quarter) }
        override suspend fun getScoringEventsForMatches(matchIds: List<String>): Map<String, List<ScoringEventRecord>> =
            matchIds.associateWith { id -> events.filter { it.matchId == id } }
        override fun observeScoringEvents(matchId: String?): Flow<List<ScoringEventRecord>> =
            flowOf(if (matchId == null) events.toList() else events.filter { it.matchId == matchId })
        override suspend fun getOddsHistory(matchId: String, quarter: QuarterSegment?): List<OddsHistoryRecord> =
            odds.filter { it.matchId == matchId && (quarter == null || it.quarter == quarter) }
        override suspend fun getOddsHistoryForMatches(matchIds: List<String>): Map<String, List<OddsHistoryRecord>> =
            matchIds.associateWith { id -> odds.filter { it.matchId == id } }
        override fun observeOddsHistory(matchId: String?): Flow<List<OddsHistoryRecord>> =
            flowOf(if (matchId == null) odds.toList() else odds.filter { it.matchId == matchId })
        override suspend fun getLatestOddsForOption(matchId: String, quarter: QuarterSegment, marketName: String, selectionName: String): OddsHistoryRecord? =
            odds.lastOrNull { it.matchId == matchId && it.quarter == quarter && it.marketName == marketName && it.selectionName == selectionName }
        override suspend fun getObservations(matchId: String?, limit: Int): List<ObservationRecord> =
            (if (matchId == null) observations else observations.filter { it.matchId == matchId }).takeLast(limit)
        override fun observeChatMessages(): Flow<List<ChatMessageRecord>> = flowOf(chats.toList())
        override suspend fun getChatMessages(): List<ChatMessageRecord> = chats.toList()
        override fun observeSessions(): Flow<List<MonitoringSessionRecord>> = flowOf(listOfNotNull(session))
        override fun observeRetentionConfig(): Flow<RetentionConfig> = flowOf(retention)
        override suspend fun getRetentionConfig(): RetentionConfig = retention
        override suspend fun setRetentionMode(mode: RetentionMode) { retention = retention.copy(mode = mode) }
        override suspend fun updateRetentionConfig(config: RetentionConfig) { retention = config }
        override suspend fun startSession(targetPackages: Set<String>): MonitoringSessionRecord {
            val s = MonitoringSessionRecord(UUID.randomUUID().toString(), RetentionMode.LIVE, targetPackages.toList(), SessionStatus.ACTIVE, 0L, "", 0L)
            session = s; return s
        }
        override suspend fun stopCapturePauseSession() {}
        override suspend fun endSessionAndClearLiveMemory() { session = null }
        override suspend fun markInterruptedArchiveSessionsOnBoot() {}
        override fun observeActiveSession(): Flow<MonitoringSessionRecord?> = flowOf(session)
        override suspend fun upsertMatch(match: MatchRecord) { matches[match.matchId] = match }
        override suspend fun upsertQuarterSummary(summary: MatchQuarterSummary) { summaries[summary.id] = summary }
        override suspend fun appendScoringEvent(event: ScoringEventRecord) { events.add(event) }
        override suspend fun appendOddsIfChanged(record: OddsHistoryRecord): Boolean { odds.add(record); return true }
        override suspend fun appendObservation(observation: ObservationRecord) { observations.add(observation) }
        override suspend fun appendChatMessage(message: ChatMessageRecord) { chats.add(message) }
        override suspend fun clearChatMessages() { chats.clear() }
        override suspend fun purgeExpiredArchiveData(nowWallMs: Long): Int = 0
        override suspend fun deleteAllMonitoringData() { matches.clear(); summaries.clear(); events.clear(); odds.clear(); observations.clear() }
        override suspend fun clearLiveMemory() { deleteAllMonitoringData() }
        override suspend fun getDataEpoch(): Long = 0L
    }
}
