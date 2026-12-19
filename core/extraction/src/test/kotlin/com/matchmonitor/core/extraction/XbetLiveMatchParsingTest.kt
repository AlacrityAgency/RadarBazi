package com.matchmonitor.core.extraction

import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.extraction.parser.MatchScreenParser
import com.matchmonitor.core.extraction.tracker.SequentialMatchTracker
import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.MonitoringSessionRecord
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.MonitoringStatusSnapshot
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.SessionStatus
import com.matchmonitor.core.model.TimeSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class XbetLiveMatchParsingTest {

    private val parser = MatchScreenParser()

    private fun buildXbetSnapshot(
        clockText: String = "28 : 58",
        totalScore: String = "68 : 51",
        quarterBreakdown: String = "Including Overtime, 3rd quarter, (28-18, 24-18, 16-15)",
        selectedTab: String = "3rd quarter",
        handicapPairs: List<Pair<String, String>> = listOf(
            "1 (-8.5)" to "2.93",
            "2 (8.5)" to "1.34",
            "1 (-6.5)" to "2.31",
            "2 (6.5)" to "1.53",
            "1 (-3.5)" to "1.8",
            "2 (3.5)" to "2.01",
            "1 (-1.5)" to "1.416",
            "2 (1.5)" to "2.625",
            "1 (1.5)" to "1.085",
            "2 (-1.5)" to "5.29"
        ),
        oneXTwoPairs: List<Pair<String, String>> = listOf(
            "W1" to "1.29",
            "X" to "13",
            "W2" to "4.12"
        ),
        totalPairs: List<Pair<String, String>> = listOf(
            "Over (45.5)" to "1.87",
            "Under (45.5)" to "1.87"
        ),
        wallMs: Long = 1_766_000_000_000L
    ): ScreenSnapshot {
        val nodes = mutableListOf(
            UiNodeSnapshot(text = "Basketball. NBA 2K27. Cyber League. №33"),
            UiNodeSnapshot(text = "Including Overtime"),
            UiNodeSnapshot(text = "New York Knicks (cyber)"),
            UiNodeSnapshot(text = totalScore),
            UiNodeSnapshot(text = "time elapsed:"),
            UiNodeSnapshot(text = clockText),
            UiNodeSnapshot(text = "Miami Heat (cyber)"),
            UiNodeSnapshot(text = quarterBreakdown),
            UiNodeSnapshot(text = "All markets"),
            UiNodeSnapshot(text = "Popular"),
            UiNodeSnapshot(text = "Total"),
            UiNodeSnapshot(text = "Handicap"),
            UiNodeSnapshot(text = "Overtime", isSelected = selectedTab == "Overtime"),
            UiNodeSnapshot(text = "3rd quarter", isSelected = selectedTab == "3rd quarter"),
            UiNodeSnapshot(text = "4th quarter", isSelected = selectedTab == "4th quarter"),
            UiNodeSnapshot(text = "Handicap")
        )
        for ((sel, odd) in handicapPairs) {
            nodes.add(UiNodeSnapshot(text = sel))
            nodes.add(UiNodeSnapshot(text = odd))
        }
        nodes.add(UiNodeSnapshot(text = "1X2"))
        for ((sel, odd) in oneXTwoPairs) {
            nodes.add(UiNodeSnapshot(text = sel))
            nodes.add(UiNodeSnapshot(text = odd))
        }
        nodes.add(UiNodeSnapshot(text = "Total"))
        for ((sel, odd) in totalPairs) {
            nodes.add(UiNodeSnapshot(text = sel))
            nodes.add(UiNodeSnapshot(text = odd))
        }

        return ScreenSnapshot(
            packageName = "org.xbet.client1",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = UiNodeSnapshot(children = nodes),
            observedAt = TimeSnapshot(
                wallMs = wallMs,
                wallIso = "2026-12-19T02:56:00.000Z",
                monoNs = wallMs * 1_000_000L
            )
        )
    }

    @Test
    fun parsesExactXbetScreenshotAll8Requirements() {
        val snap = buildXbetSnapshot()
        val parsed = parser.parse(snap)

        // 1 & 2: Home & Away teams
        assertEquals("New York Knicks (cyber)", parsed.homeTeamName)
        assertEquals("Miami Heat (cyber)", parsed.awayTeamName)

        // 3: Clock 28:58 -> Q3
        assertEquals(28, parsed.matchMinute)
        assertEquals(58, parsed.matchSecond)
        assertEquals("28:58", parsed.sourceReportedClock)
        assertEquals(QuarterSegment.Q3, parsed.quarter)

        // 4: Previous & current quarter scores from (28-18, 24-18, 16-15)
        assertEquals(28 to 18, parsed.explicitQuarterScores[QuarterSegment.Q1])
        assertEquals(24 to 18, parsed.explicitQuarterScores[QuarterSegment.Q2])
        assertEquals(16 to 15, parsed.explicitQuarterScores[QuarterSegment.Q3])

        // 5: Total score 68:51
        assertEquals(68, parsed.homeScore)
        assertEquals(51, parsed.awayScore)

        // 6 & 7: Tabular Handicap (10 options), 1X2 (3 options including integer X=13), Total (2 options)
        val handicap = parsed.oddsEntries.filter { it.marketName == "Handicap" }
        val oneXTwo = parsed.oddsEntries.filter { it.marketName == "1X2" }
        val total = parsed.oddsEntries.filter { it.marketName == "Total" }
        assertEquals(10, handicap.size)
        assertEquals(3, oneXTwo.size)
        assertEquals(2, total.size)
        assertEquals(13.0, oneXTwo.first { it.selectionName == "X" }.oddsValueNumeric)
        assertEquals(1.416, handicap.first { it.selectionName == "1 (-1.5)" }.oddsValueNumeric)

        // 8: Selected quarter tab tagged to Q3
        assertEquals(QuarterSegment.Q3, parsed.activeMarketQuarter)
        assertTrue(parsed.oddsEntries.all { it.quarter == QuarterSegment.Q3 })
    }

    @Test
    fun infersQuarterFrom12MinuteElapsedClockWhenNoExplicitLabel() {
        fun parseClockOnly(clock: String): QuarterSegment {
            val snap = ScreenSnapshot(
                packageName = "org.xbet.client1",
                sourceMethod = ObservationSource.ACCESSIBILITY,
                rootNode = UiNodeSnapshot(
                    children = listOf(
                        UiNodeSnapshot(text = "New York Knicks (cyber)"),
                        UiNodeSnapshot(text = "24 : 18"),
                        UiNodeSnapshot(text = "time elapsed:"),
                        UiNodeSnapshot(text = clock),
                        UiNodeSnapshot(text = "Miami Heat (cyber)")
                    )
                ),
                observedAt = TimeSnapshot(1_766_000_000_000L, "2026-12-19T02:56:00.000Z", 1_000_000L)
            )
            return parser.parse(snap).quarter
        }

        assertEquals(QuarterSegment.Q1, parseClockOnly("05 : 10"))
        assertEquals(QuarterSegment.Q2, parseClockOnly("16 : 40"))
        assertEquals(QuarterSegment.Q3, parseClockOnly("28 : 58"))
        assertEquals(QuarterSegment.Q4, parseClockOnly("41 : 05"))
    }

    @Test
    fun tracksDynamicOptionChangesRemovalsAndQuarterTabSwitchToQ4() = runBlocking {
        val repo = InMemoryTestRepo()
        val tracker = SequentialMatchTracker(
            parser = parser,
            matchRepository = repo,
            clockProvider = object : ClockProvider {
                override fun now() = TimeSnapshot(1_766_000_000_000L, "2026-12-19T02:56:00.000Z", 1L)
            },
            stateController = DummyStateController()
        )

        // Frame 1: 3rd quarter tab active (10 Handicap + 3 1X2 + 2 Total = 15 options)
        val r1 = tracker.processSnapshot(buildXbetSnapshot(wallMs = 1_766_000_001_000L))
        assertNotNull(r1.matchRecord)
        assertEquals(15, r1.recordedOddsChanges)

        // Frame 2: In Q3 Handicap, 1 (-3.5) changes 1.8 -> 1.75, 1 (-8.5) disappears, and 1 (-9.5) appears!
        val updatedHandicap = listOf(
            "1 (-9.5)" to "3.40",
            "2 (8.5)" to "1.34",
            "1 (-6.5)" to "2.31",
            "2 (6.5)" to "1.53",
            "1 (-3.5)" to "1.75",
            "2 (3.5)" to "2.01",
            "1 (-1.5)" to "1.416",
            "2 (1.5)" to "2.625",
            "1 (1.5)" to "1.085",
            "2 (-1.5)" to "5.29"
        )
        val r2 = tracker.processSnapshot(
            buildXbetSnapshot(
                clockText = "29 : 12",
                handicapPairs = updatedHandicap,
                wallMs = 1_766_000_010_000L
            )
        )
        // Expected 3 odds history records: 1 (-9.5) added, 1 (-3.5) changed, 1 (-8.5) REMOVED
        assertEquals(3, r2.recordedOddsChanges)
        val matchId = r1.matchRecord!!.matchId
        val q3Odds = repo.getOddsHistory(matchId).filter { it.quarter == QuarterSegment.Q3 }
        assertTrue(q3Odds.any { it.selectionName == "1 (-9.5)" && it.oddsValueRaw == "3.40" })
        assertTrue(q3Odds.any { it.selectionName == "1 (-3.5)" && it.previousOddsRaw == "1.8" && it.newOddsRaw == "1.75" })
        assertTrue(q3Odds.any { it.selectionName == "1 (-8.5)" && it.oddsValueRaw == SequentialMatchTracker.OPTION_REMOVED_TOKEN })

        // Frame 3: User switches sub-tab to "4th quarter" while match is still at 35:50 (Q3)
        val r3 = tracker.processSnapshot(
            buildXbetSnapshot(
                clockText = "35 : 50",
                selectedTab = "4th quarter",
                wallMs = 1_766_000_020_000L
            )
        )
        assertEquals(QuarterSegment.Q3, r3.matchRecord!!.currentQuarter)
        // All 15 options under 4th quarter tab must be recorded independently under Q4!
        assertEquals(15, r3.recordedOddsChanges)
        val q4Odds = repo.getOddsHistory(matchId).filter { it.quarter == QuarterSegment.Q4 }
        assertEquals(15, q4Odds.size)
        assertTrue(q4Odds.any { it.marketName == "1X2" && it.selectionName == "W1" && it.oddsValueRaw == "1.29" })
    }

    private class DummyStateController : MonitoringStateController {
        override fun observeStatus(): Flow<MonitoringStatusSnapshot> = flowOf(MonitoringStatusSnapshot())
        override fun updateServiceRunning(running: Boolean) {}
        override fun updateCapturing(capturing: Boolean) {}
        override fun updateAccessibilityConnected(connected: Boolean) {}
        override fun updateOcrConsentGranted(granted: Boolean) {}
        override fun updateActiveMatch(match: MatchRecord?) {}
        override fun updateLastExtractionError(error: String?) {}
    }

    private class InMemoryTestRepo : MatchRepository {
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
