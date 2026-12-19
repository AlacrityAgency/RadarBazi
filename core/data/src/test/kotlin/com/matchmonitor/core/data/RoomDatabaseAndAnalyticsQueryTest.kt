package com.matchmonitor.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.matchmonitor.core.data.local.MatchMonitorDatabase
import com.matchmonitor.core.data.memory.LiveMemoryStore
import com.matchmonitor.core.data.repository.DualModeMatchRepository
import com.matchmonitor.core.data.repository.RetentionPreferences
import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.ChatRole
import com.matchmonitor.core.model.IsoTimeFormatter
import com.matchmonitor.core.model.LabeledPair
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.TeamSide
import dagger.Lazy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomDatabaseAndAnalyticsQueryTest {

    private lateinit var context: Context
    private lateinit var database: MatchMonitorDatabase
    private lateinit var clock: TestClockProvider
    private lateinit var repository: DualModeMatchRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(MatchMonitorDatabase.DATABASE_NAME)
        context.getSharedPreferences("match_monitor_retention_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()

        database = Room.inMemoryDatabaseBuilder(context, MatchMonitorDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = TestClockProvider()
        val prefs = RetentionPreferences(context)
        repository = DualModeMatchRepository(
            context = context,
            databaseLazy = Lazy { database },
            liveMemoryStore = LiveMemoryStore(),
            retentionPreferences = prefs,
            clockProvider = clock
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun archiveCrud_q1ToQ4_appendOnlyOdds_andUpsertPreservesChildren() = runTest {
        repository.setRetentionMode(RetentionMode.ARCHIVE)
        val session = repository.startSession(setOf("com.example.targetapp.demo"))

        val match = sampleMatch(
            matchId = "match-1",
            canonicalKey = "gorgan::zobahan",
            sessionId = session.sessionId,
            startedWallMs = 1_766_000_000_000L,
            homeScore = 18,
            awayScore = 14
        )
        repository.upsertMatch(match)

        QuarterSegment.entries.filter { it.isConcreteQuarter() }.forEachIndexed { idx, q ->
            repository.upsertQuarterSummary(
                MatchQuarterSummary(
                    id = MatchQuarterSummary.idFor(match.matchId, q),
                    matchId = match.matchId,
                    quarter = q,
                    homeQuarterScore = 18 + idx,
                    awayQuarterScore = 14 + idx,
                    startedWallMs = match.startedWallMs + idx * 10_000L,
                    startedWallIso = IsoTimeFormatter.formatUtcMs(match.startedWallMs + idx * 10_000L),
                    startedMonoNs = 1_000_000L + idx * 10_000_000_000L,
                    lastObservedWallMs = match.startedWallMs + idx * 10_000L + 5000L,
                    lastObservedWallIso = IsoTimeFormatter.formatUtcMs(match.startedWallMs + idx * 10_000L + 5000L),
                    lastObservedMonoNs = 1_000_000L + idx * 10_000_000_000L + 5_000_000_000L
                )
            )
        }

        val event1 = ScoringEventRecord(
            eventId = "ev-1",
            matchId = match.matchId,
            sessionId = session.sessionId,
            quarter = QuarterSegment.Q1,
            scoringTeamName = "شهرداری گرگان",
            teamSide = TeamSide.HOME,
            matchMinute = 7,
            matchSecond = 42,
            pointsScored = 3,
            homeScoreAfter = 18,
            awayScoreAfter = 14,
            sequenceIndex = 1,
            observedWallMs = match.startedWallMs + 1000L,
            observedWallIso = IsoTimeFormatter.formatUtcMs(match.startedWallMs + 1000L),
            observedMonoNs = 2_000_000_000L,
            sourceReportedTime = "07:42",
            rawSourceText = "سه امتیازی شهرداری گرگان"
        )
        repository.appendScoringEvent(event1)

        // Append-only odds test: initial -> unchanged (Persian digits) -> changed
        val firstOdds = OddsHistoryRecord(
            oddsId = "odds-1",
            matchId = match.matchId,
            sessionId = session.sessionId,
            quarter = QuarterSegment.Q1,
            marketName = "برنده مسابقه",
            selectionName = "شهرداری گرگان",
            oddsValueRaw = "1.85",
            oddsValueNumeric = 1.85,
            previousOddsRaw = null,
            previousOddsNumeric = null,
            newOddsRaw = "1.85",
            newOddsNumeric = 1.85,
            sequenceIndex = 1,
            observedWallMs = match.startedWallMs + 1500L,
            observedWallIso = IsoTimeFormatter.formatUtcMs(match.startedWallMs + 1500L),
            observedMonoNs = 2_500_000_000L,
            sourceReportedTime = "07:30"
        )
        assertTrue(repository.appendOddsIfChanged(firstOdds))

        // Same numeric value with Persian digits must NOT append duplicate
        val duplicatePersianOdds = firstOdds.copy(
            oddsId = "odds-dup",
            oddsValueRaw = "۱.۸۵",
            newOddsRaw = "۱.۸۵",
            sequenceIndex = 2
        )
        assertFalse(repository.appendOddsIfChanged(duplicatePersianOdds))

        // Changed value MUST append with previousOdds populated and preserve firstOdds
        val changedOdds = firstOdds.copy(
            oddsId = "odds-2",
            oddsValueRaw = "1.72",
            oddsValueNumeric = 1.72,
            previousOddsRaw = null,
            previousOddsNumeric = null,
            newOddsRaw = "1.72",
            newOddsNumeric = 1.72,
            sequenceIndex = 2,
            observedWallMs = match.startedWallMs + 3000L,
            observedWallIso = IsoTimeFormatter.formatUtcMs(match.startedWallMs + 3000L),
            observedMonoNs = 4_000_000_000L
        )
        assertTrue(repository.appendOddsIfChanged(changedOdds))

        // Upsert parent match again — MUST NOT trigger ON DELETE CASCADE on children!
        repository.upsertMatch(
            match.copy(
                currentQuarter = QuarterSegment.Q4,
                homeScore = 82,
                awayScore = 76,
                lastObservedWallMs = match.startedWallMs + 50_000L,
                lastObservedWallIso = IsoTimeFormatter.formatUtcMs(match.startedWallMs + 50_000L)
            )
        )

        val storedMatch = repository.getMatchById(match.matchId)
        assertNotNull(storedMatch)
        assertEquals(82, storedMatch?.homeScore)
        assertEquals(4, repository.getQuarterSummaries(match.matchId).size)
        assertEquals(1, repository.getScoringEvents(match.matchId).size)

        val oddsList = repository.getOddsHistory(match.matchId)
        assertEquals(2, oddsList.size)
        assertEquals("1.85", oddsList[0].oddsValueRaw)
        assertNull(oddsList[0].previousOddsRaw)
        assertEquals("1.72", oddsList[1].oddsValueRaw)
        assertEquals("1.85", oddsList[1].previousOddsRaw)
        assertEquals("1.72", repository.getLatestOddsForOption(match.matchId, QuarterSegment.Q1, "برنده مسابقه", "شهرداری گرگان")?.oddsValueRaw)
    }

    @Test
    fun orderedAndBatchedQueries_returnDeterministicSortAndMaps() = runTest {
        repository.setRetentionMode(RetentionMode.ARCHIVE)
        val session = repository.startSession(setOf("com.example.targetapp.demo"))

        val m3 = sampleMatch("m-c", "k-c", session.sessionId, startedWallMs = 3000L)
        val m1 = sampleMatch("m-a", "k-a", session.sessionId, startedWallMs = 1000L)
        val m2b = sampleMatch("m-b2", "k-b2", session.sessionId, startedWallMs = 2000L)
        val m2a = sampleMatch("m-b1", "k-b1", session.sessionId, startedWallMs = 2000L)

        // Insert out of chronological order
        listOf(m3, m1, m2b, m2a).forEach { repository.upsertMatch(it) }

        val orderedIds = repository.getOrderedMatchIds()
        assertEquals(listOf("m-a", "m-b1", "m-b2", "m-c"), orderedIds)

        val scopedIds = repository.getOrderedMatchIds(listOf("m-c", "m-b1"))
        assertEquals(listOf("m-b1", "m-c"), scopedIds)

        val batch1 = repository.getMatchesBatch(limit = 2, offset = 0)
        val batch2 = repository.getMatchesBatch(limit = 2, offset = 2)
        assertEquals(listOf("m-a", "m-b1"), batch1.map { it.matchId })
        assertEquals(listOf("m-b2", "m-c"), batch2.map { it.matchId })

        val byIds = repository.getMatchesByIds(listOf("m-c", "m-a"))
        assertEquals(listOf("m-a", "m-c"), byIds.map { it.matchId })

        repository.appendObservation(
            ObservationRecord(
                observationId = "obs-1",
                sessionId = session.sessionId,
                matchId = "m-a",
                quarter = QuarterSegment.Q1,
                sourceMethod = ObservationSource.ACCESSIBILITY,
                packageName = "com.example.targetapp.demo",
                rawText = "امتیاز: 10",
                labeledPairs = listOf(LabeledPair("امتیاز", "10", "INLINE_COLON")),
                observedWallMs = 1100L,
                observedWallIso = IsoTimeFormatter.formatUtcMs(1100L),
                observedMonoNs = 1100_000_000L
            )
        )
        assertEquals(1, repository.getObservations("m-a").size)
        assertEquals(1, repository.observeSessions().first().first().observedScreenCount)

        repository.appendChatMessage(
            ChatMessageRecord(
                messageId = "msg-1",
                sessionId = session.sessionId,
                scopeMatchIds = listOf("m-a", "m-c"),
                role = ChatRole.USER,
                content = "مجموع امتیازات؟",
                createdWallMs = 5000L,
                createdWallIso = IsoTimeFormatter.formatUtcMs(5000L),
                createdMonoNs = 5_000_000_000L
            )
        )
        assertEquals(1, repository.getChatMessages().size)
    }

    private fun sampleMatch(
        matchId: String,
        canonicalKey: String,
        sessionId: String,
        startedWallMs: Long,
        homeScore: Int? = 10,
        awayScore: Int? = 8
    ): MatchRecord = MatchRecord(
        matchId = matchId,
        canonicalMatchKey = canonicalKey,
        sessionId = sessionId,
        packageName = "com.example.targetapp.demo",
        title = "مسابقه آزمایشی",
        homeTeamName = "تیم میزبان $matchId",
        awayTeamName = "تیم میهمان $matchId",
        status = MatchStatus.IN_PROGRESS,
        currentQuarter = QuarterSegment.Q1,
        homeScore = homeScore,
        awayScore = awayScore,
        startedWallMs = startedWallMs,
        startedWallIso = IsoTimeFormatter.formatUtcMs(startedWallMs),
        startedMonoNs = startedWallMs * 1_000_000L,
        lastObservedWallMs = startedWallMs + 500L,
        lastObservedWallIso = IsoTimeFormatter.formatUtcMs(startedWallMs + 500L),
        lastObservedMonoNs = (startedWallMs + 500L) * 1_000_000L
    )
}
