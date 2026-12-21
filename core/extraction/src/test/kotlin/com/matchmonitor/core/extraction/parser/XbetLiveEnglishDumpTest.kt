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
