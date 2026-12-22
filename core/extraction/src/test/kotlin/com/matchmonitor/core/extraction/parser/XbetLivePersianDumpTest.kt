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
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies extraction, sequential tracking, and 2-column paired market table grouping
 * against exact live Persian 1xBet (org.xbet.client1 v260.4.0) accessibility tree dumps
 * captured on a physical POCO X3 Pro.
 */
class XbetLivePersianDumpTest {

    private val parser = MatchScreenParser()

    private fun makeSnapshot(
        nodes: List<UiNodeSnapshot>,
        wallMs: Long = 1_766_100_000_000L
    ): ScreenSnapshot = ScreenSnapshot(
        packageName = "org.xbet.client1",
        sourceMethod = ObservationSource.ACCESSIBILITY,
        rootNode = UiNodeSnapshot(
            className = "android.widget.FrameLayout",
            children = nodes
        ),
        observedAt = TimeSnapshot(
            wallMs = wallMs,
            wallIso = "2026-12-20T02:30:00.000Z",
            monoNs = wallMs * 1_000_000L
        ),
        isRtlHint = true
    )

    private fun buildRealMatchHeaderAndOverallDump(
        scoreText: String = "\u20668 : 9\u2069",
        clockMin: String = "06",
        clockSec: String = "00",
        wallMs: Long = 1_766_100_001_000L
    ): ScreenSnapshot {
        val nodes = listOf(
            UiNodeSnapshot(text = "بسکتبال. ان بی ای"),
            UiNodeSnapshot(text = "۴×۱۲. شا مل وقت اضافه. آمریکا"),
            UiNodeSnapshot(text = "Charlotte Hornets"),
            UiNodeSnapshot(text = scoreText),
            UiNodeSnapshot(text = "زمان سپری شده: "),
            UiNodeSnapshot(text = clockMin),
            UiNodeSnapshot(text = ":"),
            UiNodeSnapshot(text = clockSec),
            UiNodeSnapshot(text = "پورتلند تریل بلیزرز"),
            UiNodeSnapshot(text = "۴×۱۲ شا مل وقت اضافه, کوارتر 1ام, (\u20668-9\u2069), Time-out"),
            // Top horizontal filter chip bar
            UiNodeSnapshot(text = "همه بازارها"),
            UiNodeSnapshot(text = "بازیکنان"),
            UiNodeSnapshot(text = "محبوب ها"),
            UiNodeSnapshot(text = "مجموع"),
            UiNodeSnapshot(text = "هندیکپ"),
            // Quarter tab bar
            UiNodeSnapshot(text = "شا مل وقت اضافه", isSelected = true),
            UiNodeSnapshot(text = "کوارتر 1ام", isSelected = false),
            UiNodeSnapshot(text = "کوارتر 2ام", isSelected = false),
            // Markets
            UiNodeSnapshot(text = "تیم برنده"),
            UiNodeSnapshot(text = "برد تیم 1"),
            UiNodeSnapshot(text = "2.19"),
            UiNodeSnapshot(text = "برد تیم 2"),
            UiNodeSnapshot(text = "1.675"),
            UiNodeSnapshot(text = "نتیجه در زمان اصلی"),
            UiNodeSnapshot(text = "برد تیم 1"),
            UiNodeSnapshot(text = "2.26"),
            UiNodeSnapshot(text = "مساوی"),
            UiNodeSnapshot(text = "17"),
            UiNodeSnapshot(text = "برد تیم 2"),
            UiNodeSnapshot(text = "1.725"),
            UiNodeSnapshot(text = "مجموع"),
            UiNodeSnapshot(text = "بیشتر از \u200e(198.5)\u200e است"),
            UiNodeSnapshot(text = "1.42"),
            UiNodeSnapshot(text = "کمتر از \u200e(198.5)\u200e است"),
            UiNodeSnapshot(text = "2.575"),
            UiNodeSnapshot(text = "بیشتر از \u200e(199.5)\u200e است"),
            UiNodeSnapshot(text = "1.475"),
            UiNodeSnapshot(text = "کمتر از \u200e(199.5)\u200e است"),
            UiNodeSnapshot(text = "2.41"),
            // Bottom nav bar
            UiNodeSnapshot(text = "مشهور", isSelected = true),
            UiNodeSnapshot(text = "علاقه مندی های شما"),
            UiNodeSnapshot(text = "برگه شرط"),
            UiNodeSnapshot(text = "تاریخچه"),
            UiNodeSnapshot(text = "منو")
        )
        return makeSnapshot(nodes, wallMs)
    }

    private fun buildRealScrolledCollapsedDump(
        scoreText: String = "\u206610 : 9\u2069",
        clockLine: String = "کوارتر 1ام, (\u206610-9\u2069). زمان سپری شده:  06:24",
        wallMs: Long = 1_766_100_010_000L
    ): ScreenSnapshot {
        val nodes = listOf(
            UiNodeSnapshot(text = "بسکتبال. ان بی ای"),
            UiNodeSnapshot(text = scoreText),
            UiNodeSnapshot(text = clockLine),
            UiNodeSnapshot(text = "همه بازارها"),
            UiNodeSnapshot(text = "بازیکنان"),
            UiNodeSnapshot(text = "محبوب ها"),
            UiNodeSnapshot(text = "مجموع"),
            UiNodeSnapshot(text = "هندیکپ"),
            UiNodeSnapshot(text = "شا مل وقت اضافه", isSelected = true),
            UiNodeSnapshot(text = "کوارتر 1ام"),
            UiNodeSnapshot(text = "کوارتر 2ام"),
            // Orphan clipped odds from previous row
            UiNodeSnapshot(text = "1.616"),
            UiNodeSnapshot(text = "2.22"),
            // Scrolled past "مجموع" section header!
            UiNodeSnapshot(text = "بیشتر از \u200e(201.5)\u200e است"),
            UiNodeSnapshot(text = "1.67"),
            UiNodeSnapshot(text = "کمتر از \u200e(201.5)\u200e است"),
            UiNodeSnapshot(text = "2.125"),
            UiNodeSnapshot(text = "بیشتر از \u200e(202.5)\u200e است"),
            UiNodeSnapshot(text = "1.74"),
            UiNodeSnapshot(text = "کمتر از \u200e(202.5)\u200e است"),
            UiNodeSnapshot(text = "2.02"),
            // Collapsed market headers with counts
            UiNodeSnapshot(text = "هندیکپ"),
            UiNodeSnapshot(text = "(28)"),
            UiNodeSnapshot(text = "مجموع تیم 1"),
            UiNodeSnapshot(text = "(28)"),
            UiNodeSnapshot(text = "مجموع تیم 2"),
            UiNodeSnapshot(text = "(26)"),
            UiNodeSnapshot(text = "مشهور", isSelected = true)
        )
        return makeSnapshot(nodes, wallMs)
    }

    private fun buildRealQuarter1Dump(wallMs: Long = 1_766_100_020_000L): ScreenSnapshot {
        val nodes = listOf(
            UiNodeSnapshot(text = "بسکتبال. ان بی ای"),
            UiNodeSnapshot(text = "\u206610 : 9\u2069"),
            UiNodeSnapshot(text = "کوارتر 1ام, (\u206610-9\u2069). زمان سپری شده:  06:30"),
            UiNodeSnapshot(text = "همه بازارها"),
            UiNodeSnapshot(text = "بازیکنان"),
            UiNodeSnapshot(text = "محبوب ها"),
            UiNodeSnapshot(text = "مجموع"),
            UiNodeSnapshot(text = "هندیکپ"),
            UiNodeSnapshot(text = "شا مل وقت اضافه", isSelected = false),
            UiNodeSnapshot(text = "کوارتر 1ام", isSelected = true),
            UiNodeSnapshot(text = "کوارتر 2ام", isSelected = false),
            UiNodeSnapshot(text = "نتیجه"),
            UiNodeSnapshot(text = "برد تیم 1"),
            UiNodeSnapshot(text = "2.52"),
            UiNodeSnapshot(text = "مساوی"),
            UiNodeSnapshot(text = "10.7"),
            UiNodeSnapshot(text = "برد تیم 2"),
            UiNodeSnapshot(text = "1.675"),
            UiNodeSnapshot(text = "دابل شانس"),
            UiNodeSnapshot(text = "برد تیم 1 یا مساوی"),
            UiNodeSnapshot(text = "2.01"),
            UiNodeSnapshot(text = "برد تیم 1 یا تیم 2"),
            UiNodeSnapshot(text = "1.001"),
            UiNodeSnapshot(text = "برد تیم 2 یا مساوی"),
            UiNodeSnapshot(text = "1.43"),
            UiNodeSnapshot(text = "مجموع"),
            UiNodeSnapshot(text = "بیشتر از \u200e(40.5)\u200e است"),
            UiNodeSnapshot(text = "1.16"),
            UiNodeSnapshot(text = "کمتر از \u200e(40.5)\u200e است"),
            UiNodeSnapshot(text = "3.89"),
            // Clipped row at bottom without odds
            UiNodeSnapshot(text = "بیشتر از \u200e(48.5)\u200e است"),
            UiNodeSnapshot(text = "کمتر از \u200e(48.5)\u200e است")
        )
        return makeSnapshot(nodes, wallMs)
    }

    private fun buildRealHandicapFilterViewDump(wallMs: Long = 1_766_100_030_000L): ScreenSnapshot {
        val nodes = listOf(
            UiNodeSnapshot(text = "بسکتبال. ان بی ای"),
            UiNodeSnapshot(text = "\u206610 : 9\u2069"),
            UiNodeSnapshot(text = "کوارتر 1ام, (\u206610-9\u2069). زمان سپری شده:  06:45"),
            UiNodeSnapshot(text = "محبوب ها"),
            UiNodeSnapshot(text = "مجموع"),
            UiNodeSnapshot(text = "هندیکپ"),
            UiNodeSnapshot(text = "نتیجه + مجموع"),
            UiNodeSnapshot(text = "بازارهای آسیایی"),
            // Inline quarter section header -> OVERALL Handicap
            UiNodeSnapshot(text = "شا مل وقت اضافه"),
            UiNodeSnapshot(text = "هندیکپ"),
            UiNodeSnapshot(text = "هندیکپ \u200e(-4.5)\u200e تیم 1"),
            UiNodeSnapshot(text = "3.03"),
            UiNodeSnapshot(text = "هندیکپ \u200e(4.5)\u200e تیم 2"),
            UiNodeSnapshot(text = "1.33"),
            UiNodeSnapshot(text = "هندیکپ \u200e(-3.5)\u200e تیم 1"),
            UiNodeSnapshot(text = "2.784"),
            UiNodeSnapshot(text = "هندیکپ \u200e(3.5)\u200e تیم 2"),
            UiNodeSnapshot(text = "1.384"),
            // Inline quarter section header -> Q1 Handicap
            UiNodeSnapshot(text = "کوارتر 1ام"),
            UiNodeSnapshot(text = "هندیکپ"),
            UiNodeSnapshot(text = "هندیکپ \u200e(-1.5)\u200e تیم 1"),
            UiNodeSnapshot(text = "2.42"),
            UiNodeSnapshot(text = "هندیکپ \u200e(1.5)\u200e تیم 2"),
            UiNodeSnapshot(text = "1.525")
        )
        return makeSnapshot(nodes, wallMs)
    }

    @Test
    fun parsesRealPersianXbetHeaderScoreClockAndOverallMarketsWithoutBidiCorruption() {
        val parsed = parser.parse(buildRealMatchHeaderAndOverallDump())

        assertEquals("Charlotte Hornets", parsed.homeTeamName)
        assertEquals("پورتلند تریل بلیزرز", parsed.awayTeamName)
        assertEquals(8, parsed.homeScore)
        assertEquals(9, parsed.awayScore)
        assertEquals("06:00", parsed.sourceReportedClock)
        assertEquals(6, parsed.matchMinute)
        assertEquals(0, parsed.matchSecond)
        assertEquals(QuarterSegment.Q1, parsed.quarter)
        assertEquals(QuarterSegment.OVERALL, parsed.activeMarketQuarter)
        assertEquals(MatchStatus.IN_PROGRESS, parsed.status)
        assertEquals(8 to 9, parsed.explicitQuarterScores[QuarterSegment.Q1])

        // Verify all 9 odds entries (2 تیم برنده + 3 نتیجه در زمان اصلی + 4 مجموع) with NO bogus 198.5 odds!
        assertEquals(9, parsed.oddsEntries.size)
        assertTrue(parsed.oddsEntries.all { it.quarter == QuarterSegment.OVERALL })
        assertTrue(parsed.oddsEntries.none { it.oddsValueNumeric == 198.5 || it.oddsValueNumeric == 199.5 })

        val winner = parsed.oddsEntries.filter { it.marketName == "تیم برنده" }
        assertEquals(2, winner.size)
        assertEquals(2.19, winner.first { it.selectionName == "برد تیم 1" }.oddsValueNumeric)
        assertEquals(1.675, winner.first { it.selectionName == "برد تیم 2" }.oddsValueNumeric)

        val regTime = parsed.oddsEntries.filter { it.marketName == "نتیجه در زمان اصلی" }
        assertEquals(3, regTime.size)
        assertEquals(17.0, regTime.first { it.selectionName == "مساوی" }.oddsValueNumeric)

        val totals = parsed.oddsEntries.filter { it.marketName == "مجموع" }
        assertEquals(4, totals.size)
        assertEquals(1.42, totals.first { it.selectionName == "بیشتر از (198.5) است" }.oddsValueNumeric)
        assertEquals(2.575, totals.first { it.selectionName == "کمتر از (198.5) است" }.oddsValueNumeric)
    }

    @Test
    fun parsesScrolledCollapsedHeaderAndTracksLiveBasketAndPairedTables() = runBlocking {
        val repo = InMemoryRepo()
        val tracker = SequentialMatchTracker(
            parser = parser,
            matchRepository = repo,
            clockProvider = object : ClockProvider {
                override fun now() = TimeSnapshot(1_766_100_000_000L, "2026-12-20T02:30:00.000Z", 1L)
            },
            stateController = NoopStateController()
        )

        // Frame 1: Full header (8:9 at 06:00)
        val r1 = tracker.processSnapshot(buildRealMatchHeaderAndOverallDump(wallMs = 1_766_100_001_000L))
        assertNotNull(r1.matchRecord)
        assertEquals(9, r1.recordedOddsChanges)
        val matchId = r1.matchRecord!!.matchId

        // Frame 2: Scrolled down (collapsed header! Score updates 8:9 -> 10:9 at 06:24, مجموع rows visible without header)
        val r2 = tracker.processSnapshot(buildRealScrolledCollapsedDump(wallMs = 1_766_100_010_000L))
        assertEquals(matchId, r2.matchRecord?.matchId)
        assertEquals(10, r2.matchRecord?.homeScore)
        assertEquals(9, r2.matchRecord?.awayScore)
        assertEquals("06:24", r2.matchRecord?.sourceReportedClock)
        // Must detect +2 basket for Charlotte Hornets even while scrolled down!
        assertEquals(1, r2.recordedScoringEvents)
        val events = repo.getScoringEvents(matchId)
        assertEquals(1, events.size)
        assertEquals(TeamSide.HOME, events[0].teamSide)
        assertEquals(2, events[0].pointsScored)
        assertEquals(6, events[0].matchMinute)
        assertEquals(24, events[0].matchSecond)
        // Must record 4 new مجموع options (201.5 & 202.5) under مجموع (NOT mislabeled as هندیکپ!) and ZERO false REMOVED records!
        assertEquals(4, r2.recordedOddsChanges)
        val allOddsAfterScroll = repo.getOddsHistory(matchId)
        assertFalse(allOddsAfterScroll.any { it.newOddsRaw == SequentialMatchTracker.OPTION_REMOVED_TOKEN })
        assertTrue(allOddsAfterScroll.filter { it.selectionName.contains("201.5") }.all { it.marketName == "مجموع" })

        // Frame 3: Switch to کوارتر 1ام tab (includes 1.001 double chance & clipped bottom rows)
        val r3 = tracker.processSnapshot(buildRealQuarter1Dump(wallMs = 1_766_100_020_000L))
        assertEquals(8, r3.recordedOddsChanges) // 3 نتیجه + 3 دابل شانس + 2 مجموع (40.5)
        val q1Odds = repo.getOddsHistory(matchId).filter { it.quarter == QuarterSegment.Q1 }
        assertEquals(8, q1Odds.size)
        assertTrue(q1Odds.any { it.marketName == "دابل شانس" && it.oddsValueNumeric == 1.001 })

        // Frame 4: Open هندیکپ filter view (inline OVERALL + inline Q1 sections!)
        val r4 = tracker.processSnapshot(buildRealHandicapFilterViewDump(wallMs = 1_766_100_030_000L))
        assertEquals(6, r4.recordedOddsChanges) // 4 OVERALL + 2 Q1
        val allOdds = repo.getOddsHistory(matchId)
        assertTrue(allOdds.none { it.oddsValueNumeric == 4.5 || it.oddsValueNumeric == 3.5 || it.oddsValueNumeric == 1.5 })

        // Verify PairedMarketTableBuilder builds clean 2-column paired tables per quarter & market
        val tables = PairedMarketTableBuilder.buildTables(
            records = allOdds,
            homeTeamName = "Charlotte Hornets",
            awayTeamName = "پورتلند تریل بلیزرز",
            groupByQuarter = true
        )
        val overallHandicap = tables.first { it.quarter == QuarterSegment.OVERALL && it.marketName == "هندیکپ" }
        assertEquals(PairedTableLayout.TWO_COLUMN_PAIRED, overallHandicap.layout)
        assertEquals(2, overallHandicap.sideOneOptionCount)
        assertEquals(2, overallHandicap.sideTwoOptionCount)
        assertEquals(2, overallHandicap.pairedRows.size)
        // Row 1 must pair Team 1 (-4.5) [3.03] with Team 2 (+4.5) [1.33]
        assertEquals("هندیکپ (-4.5) تیم 1", overallHandicap.pairedRows[0].sideOne?.selectionName)
        assertEquals("3.03", overallHandicap.pairedRows[0].sideOne?.latestOddsRaw)
        assertEquals("هندیکپ (4.5) تیم 2", overallHandicap.pairedRows[0].sideTwo?.selectionName)
        assertEquals("1.33", overallHandicap.pairedRows[0].sideTwo?.latestOddsRaw)

        val q1Handicap = tables.first { it.quarter == QuarterSegment.Q1 && it.marketName == "هندیکپ" }
        assertEquals(1, q1Handicap.pairedRows.size)
        assertEquals("2.42", q1Handicap.pairedRows[0].sideOne?.latestOddsRaw)
        assertEquals("1.525", q1Handicap.pairedRows[0].sideTwo?.latestOddsRaw)
    }

    @Test
    fun parsesComboResultPlusTotalWithoutLeakingParenthesizedLineAsOdds() {
        val snap = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "بسکتبال. ان بی ای"),
                UiNodeSnapshot(text = "Charlotte Hornets"),
                UiNodeSnapshot(text = "35 : 37"),
                UiNodeSnapshot(text = "زمان سپری شده:"),
                UiNodeSnapshot(text = "17"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "46"),
                UiNodeSnapshot(text = "پورتلند تریل بلیزرز"),
                UiNodeSnapshot(text = "۴×۱۲ شا مل وقت اضافه, کوارتر 2ام, (20-26, 15-11)"),
                UiNodeSnapshot(text = "محبوب ها"),
                UiNodeSnapshot(text = "مجموع"),
                UiNodeSnapshot(text = "هندیکپ"),
                UiNodeSnapshot(text = "نتیجه + مجموع"),
                UiNodeSnapshot(text = "بازارهای آسیایی"),
                UiNodeSnapshot(text = "امتیازات"),
                UiNodeSnapshot(text = "شا مل وقت اضافه"),
                UiNodeSnapshot(text = "1، نتیجه + مجموع"),
                UiNodeSnapshot(text = "برد تیم 1 و مجموع کمتر از (196.5) - بله"),
                UiNodeSnapshot(text = "10.1"),
                UiNodeSnapshot(text = "برد تیم 1 و مجموع بیشتر از (196.5) - بله"),
                UiNodeSnapshot(text = "3.425"),
                UiNodeSnapshot(text = "2، نتیجه + مجموع"),
                UiNodeSnapshot(text = "برد تیم 2 و مجموع کمتر از (198.5) - بله"),
                UiNodeSnapshot(text = "6.07"),
                UiNodeSnapshot(text = "برد تیم 2 و مجموع بیشتر از (198.5) - بله"),
                UiNodeSnapshot(text = "2.05")
            )
        )
        val parsed = parser.parse(snap)
        assertEquals(4, parsed.oddsEntries.size)
        assertTrue(parsed.oddsEntries.none { it.oddsValueNumeric == 196.5 || it.oddsValueNumeric == 198.5 })
        assertTrue(parsed.oddsEntries.none { it.selectionName.endsWith("(") })
        assertTrue(parsed.oddsEntries.all { it.quarter == QuarterSegment.OVERALL })

        val sampleRecords = parsed.oddsEntries.mapIndexed { idx, e ->
            OddsHistoryRecord(
                oddsId = "o-$idx",
                matchId = "m1",
                sessionId = "s1",
                quarter = e.quarter ?: QuarterSegment.OVERALL,
                marketName = e.marketName,
                selectionName = e.selectionName,
                oddsValueRaw = e.oddsValueRaw,
                oddsValueNumeric = e.oddsValueNumeric,
                previousOddsRaw = null,
                previousOddsNumeric = null,
                newOddsRaw = e.oddsValueRaw,
                newOddsNumeric = e.oddsValueNumeric,
                sequenceIndex = idx + 1,
                observedWallMs = 1000L + idx,
                observedWallIso = "2026-12-20T00:00:00.000Z",
                observedMonoNs = 1000L + idx
            )
        }
        val tables = PairedMarketTableBuilder.buildTables(sampleRecords, groupByQuarter = true)
        val t1 = tables.first { it.marketName == "1، نتیجه + مجموع" }
        assertEquals(PairedTableLayout.TWO_COLUMN_PAIRED, t1.layout)
        assertEquals(1, t1.pairedRows.size)
        assertEquals("3.425", t1.pairedRows[0].sideOne?.latestOddsRaw)
        assertEquals("10.1", t1.pairedRows[0].sideTwo?.latestOddsRaw)
    }

    @Test
    fun ignoresBetSlipPopupWithoutCorruptingState() {
        val popup = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "به برگه شرط بندی اضافه کنید"),
                UiNodeSnapshot(text = "Charlotte Hornets"),
                UiNodeSnapshot(text = "VS"),
                UiNodeSnapshot(text = "پورتلند تریل بلیزرز"),
                UiNodeSnapshot(text = "مجموع: بیشتر از (203.5) است"),
                UiNodeSnapshot(text = "وارد شوید یا ثبت نام کنید تا بتوانید شرط ببندید")
            )
        )
        val parsed = parser.parse(popup)
        assertNull(parsed.homeTeamName)
        assertNull(parsed.awayTeamName)
        assertNull(parsed.homeScore)
        assertTrue(parsed.oddsEntries.isEmpty())
    }

    @Test
    fun ignoresStandaloneSimilarEventsListPageShownAfterMatchEnds() {
        val similarEventsPage = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "رویدادهای مشابه"),
                UiNodeSnapshot(text = "NBA 2K26. Cyber League. №14"),
                UiNodeSnapshot(text = "زنده"),
                UiNodeSnapshot(text = "شا مل وقت اضافه, کوارتر 3ام, زمان سپری شده: 26:00 (30-26, 21-33, 0-9)"),
                UiNodeSnapshot(text = "آتلانتا هاوکس (cyber)"),
                UiNodeSnapshot(text = "51"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "68"),
                UiNodeSnapshot(text = "لس‌آنجلس کلیپرز (سایبری)"),
                UiNodeSnapshot(text = "مجموع"),
                UiNodeSnapshot(text = "بیشتر از (210.5) است"),
                UiNodeSnapshot(text = "1.85"),
                UiNodeSnapshot(text = "کمتر از (210.5) است"),
                UiNodeSnapshot(text = "1.952"),
                UiNodeSnapshot(text = "استرالیا. دبلیو ان بی ال"),
                UiNodeSnapshot(text = "4x10 شا مل وقت اضافه, کوارتر 4ام, زمان سپری شده: 36:38 (30-20, 23-16, 25-8, 7-9)")
            )
        )
        val parsed = parser.parse(similarEventsPage)
        assertNull(parsed.homeTeamName)
        assertNull(parsed.awayTeamName)
        assertNull(parsed.homeScore)
        assertTrue(parsed.oddsEntries.isEmpty())
    }

    @Test
    fun tracksExactLateQ4ClockAndFinishWhenMarketsCloseAndRecommendedCardsAppear() = runBlocking {
        val repo = InMemoryRepo()
        val tracker = SequentialMatchTracker(
            parser = parser,
            matchRepository = repo,
            clockProvider = object : ClockProvider {
                override fun now() = TimeSnapshot(1_766_200_000_000L, "2026-12-22T09:28:00.000Z", 1L)
            },
            stateController = NoopStateController()
        )

        // Frame 1 (46:10): Markets still open on №13 with "2 نیمه" tab visible
        val openMarkets = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "بسکتبال. NBA 2K26. Cyber League. №13"),
                UiNodeSnapshot(text = "شا مل وقت اضافه"),
                UiNodeSnapshot(text = "نیویورک نیکس (سایبری)"),
                UiNodeSnapshot(text = "\u2066100 : 124\u2069"),
                UiNodeSnapshot(text = "زمان سپری شده:"),
                UiNodeSnapshot(text = "46"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "10"),
                UiNodeSnapshot(text = "بوستون سلتیکس (سایبری)"),
                UiNodeSnapshot(text = "شا مل وقت اضافه, کوارتر 4ام, (\u206623-35, 32-28, 22-32, 23-29\u2069)"),
                UiNodeSnapshot(text = "همه بازارها"),
                UiNodeSnapshot(text = "محبوب ها"),
                UiNodeSnapshot(text = "مجموع"),
                UiNodeSnapshot(text = "هندیکپ"),
                UiNodeSnapshot(text = "شا مل وقت اضافه"),
                UiNodeSnapshot(text = "کوارتر 4ام"),
                UiNodeSnapshot(text = "2 نیمه", isSelected = true),
                UiNodeSnapshot(text = "مجموع"),
                UiNodeSnapshot(text = "بیشتر از \u200e(230.5)\u200e است"),
                UiNodeSnapshot(text = "1.28"),
                UiNodeSnapshot(text = "کمتر از \u200e(230.5)\u200e است"),
                UiNodeSnapshot(text = "3.275")
            ),
            wallMs = 1_766_200_001_000L
        )
        val r1 = tracker.processSnapshot(openMarkets)
        val matchId = r1.matchRecord!!.matchId
        assertEquals("46:10", r1.matchRecord?.sourceReportedClock)
        // "2 نیمه" tab must map to OVERALL, never pollute Q1..Q4
        assertTrue(repo.getOddsHistory(matchId).all { it.quarter == QuarterSegment.OVERALL })

        // Frame 2 (46:29): Exact live POCO X3 Pro dump when Q4 markets close and 1xBet embeds
        // recommended live cards ("NBA 2K26 №14" at 19:22 + "استرالیا WNBL" at 31:53) below the banner!
        val closedMarkets4629 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "بسکتبال. NBA 2K26. Cyber League. №13"),
                UiNodeSnapshot(text = "شا مل وقت اضافه"),
                UiNodeSnapshot(text = "نیویورک نیکس (سایبری)"),
                UiNodeSnapshot(text = "\u2066103 : 124\u2069"),
                UiNodeSnapshot(text = "زمان سپری شده:"),
                UiNodeSnapshot(text = "46"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "29"),
                UiNodeSnapshot(text = "بوستون سلتیکس (سایبری)"),
                UiNodeSnapshot(text = "شا مل وقت اضافه, کوارتر 4ام, (\u206623-35, 32-28, 22-32, 26-29\u2069)"),
                UiNodeSnapshot(text = "شما شرط های در دسترسی ندارید. ما رویدادهای دیگری را انتخاب کرده ایم که ممکن است مورد علاقه شما باشند"),
                UiNodeSnapshot(text = "NBA 2K26. Cyber League. №14"),
                UiNodeSnapshot(text = "زنده"),
                UiNodeSnapshot(text = "شا مل وقت اضافه, کوارتر 2ام, زمان سپری شده: 19:22 (\u206630-26\u2069, \u206616-21\u2069)"),
                UiNodeSnapshot(text = "آتلانتا هاوکس (cyber)"),
                UiNodeSnapshot(text = "46"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "47"),
                UiNodeSnapshot(text = "لس‌آنجلس کلیپرز (سایبری)"),
                UiNodeSnapshot(text = "تیم برنده"),
                UiNodeSnapshot(text = "برد تیم 1"),
                UiNodeSnapshot(text = "2.375"),
                UiNodeSnapshot(text = "برد تیم 2"),
                UiNodeSnapshot(text = "1.5"),
                UiNodeSnapshot(text = "استرالیا. دبلیو ان بی ال"),
                UiNodeSnapshot(text = "4x10 شا مل وقت اضافه, کوارتر 4ام, زمان سپری شده: 31:53 (30-20, 23-16, 25-8, 2-5)")
            ),
            wallMs = 1_766_200_020_000L
        )
        val r2 = tracker.processSnapshot(closedMarkets4629)
        assertEquals(matchId, r2.matchRecord?.matchId)
        assertEquals("46:29", r2.matchRecord?.sourceReportedClock)
        assertEquals(1, r2.recordedScoringEvents) // Home +3 (100 -> 103)
        assertEquals(0, r2.recordedOddsChanges)   // Zero foreign odds from №14!

        // Frame 3 (47:47): Away +2 (124 -> 126 -> 128) while markets remain closed
        val closedMarkets4747 = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "بسکتبال. NBA 2K26. Cyber League. №13"),
                UiNodeSnapshot(text = "شا مل وقت اضافه"),
                UiNodeSnapshot(text = "نیویورک نیکس (سایبری)"),
                UiNodeSnapshot(text = "\u2066103 : 126\u2069"),
                UiNodeSnapshot(text = "زمان سپری شده:"),
                UiNodeSnapshot(text = "47"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "47"),
                UiNodeSnapshot(text = "بوستون سلتیکس (سایبری)"),
                UiNodeSnapshot(text = "شا مل وقت اضافه, کوارتر 4ام, (\u206623-35, 32-28, 22-32, 26-31\u2069)"),
                UiNodeSnapshot(text = "شما شرط های در دسترسی ندارید. ما رویدادهای دیگری را انتخاب کرده ایم که ممکن است مورد علاقه شما باشند"),
                UiNodeSnapshot(text = "NBA 2K26. Cyber League. №14"),
                UiNodeSnapshot(text = "شا مل وقت اضافه, کوارتر 2ام, زمان سپری شده: 20:53 (\u206630-26\u2069, \u206619-21\u2069)"),
                UiNodeSnapshot(text = "تیم برنده"),
                UiNodeSnapshot(text = "برد تیم 1"),
                UiNodeSnapshot(text = "2.89"),
                UiNodeSnapshot(text = "برد تیم 2"),
                UiNodeSnapshot(text = "1.35")
            ),
            wallMs = 1_766_200_060_000L
        )
        val r3 = tracker.processSnapshot(closedMarkets4747)
        assertEquals(1, r3.recordedScoringEvents)
        assertEquals(0, r3.recordedOddsChanges)

        // Frame 4 (47:57): Match finishes -> "به پایان رسید"
        val finishedMatch = makeSnapshot(
            listOf(
                UiNodeSnapshot(text = "بسکتبال. NBA 2K26. Cyber League. №13"),
                UiNodeSnapshot(text = "شا مل وقت اضافه"),
                UiNodeSnapshot(text = "نیویورک نیکس (سایبری)"),
                UiNodeSnapshot(text = "\u2066103 : 126\u2069"),
                UiNodeSnapshot(text = "زمان سپری شده:"),
                UiNodeSnapshot(text = "47"),
                UiNodeSnapshot(text = ":"),
                UiNodeSnapshot(text = "57"),
                UiNodeSnapshot(text = "بوستون سلتیکس (سایبری)"),
                UiNodeSnapshot(text = "به پایان رسید"),
                UiNodeSnapshot(text = "شما شرط های در دسترسی ندارید. ما رویدادهای دیگری را انتخاب کرده ایم که ممکن است مورد علاقه شما باشند"),
                UiNodeSnapshot(text = "NBA 2K26. Cyber League. №14"),
                UiNodeSnapshot(text = "شا مل وقت اضافه, کوارتر 2ام, زمان سپری شده: 21:15 (\u206630-26\u2069, \u206619-23\u2069)")
            ),
            wallMs = 1_766_200_075_000L
        )
        val r4 = tracker.processSnapshot(finishedMatch)
        assertEquals(MatchStatus.FINISHED, r4.matchRecord?.status)
        assertNotNull(r4.matchRecord?.endedWallMs)

        // Verify ALL late-Q4 scoring events preserved exact minute & second (NEVER null / "نامشخص")!
        val events = repo.getScoringEvents(matchId)
        assertEquals(2, events.size)
        assertEquals(46, events[0].matchMinute)
        assertEquals(29, events[0].matchSecond)
        assertEquals(3, events[0].pointsScored)
        assertEquals(QuarterSegment.Q4, events[0].quarter)
        assertEquals(47, events[1].matchMinute)
        assertEquals(47, events[1].matchSecond)
        assertEquals(2, events[1].pointsScored)
        assertEquals(QuarterSegment.Q4, events[1].quarter)

        // Verify Q1..Q4 scores untouched by №14 (30-26, 16-21) AND Q4 is definitively closed!
        val quarters = repo.getQuarterSummaries(matchId).associateBy { it.quarter }
        assertEquals(23 to 35, quarters[QuarterSegment.Q1]?.let { it.homeQuarterScore to it.awayQuarterScore })
        assertEquals(32 to 28, quarters[QuarterSegment.Q2]?.let { it.homeQuarterScore to it.awayQuarterScore })
        assertEquals(22 to 32, quarters[QuarterSegment.Q3]?.let { it.homeQuarterScore to it.awayQuarterScore })
        assertEquals(26 to 31, quarters[QuarterSegment.Q4]?.let { it.homeQuarterScore to it.awayQuarterScore })
        assertNotNull(quarters[QuarterSegment.Q4]?.endedWallMs)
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
