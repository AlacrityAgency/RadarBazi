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
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.TeamSide
import dagger.Lazy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
class LiveModeZeroDiskWriteTest {

    private lateinit var context: Context
    private lateinit var clock: TestClockProvider
    private var dbInitialized = false
    private lateinit var repository: DualModeMatchRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(MatchMonitorDatabase.DATABASE_NAME)
        context.getSharedPreferences("match_monitor_retention_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()

        dbInitialized = false
        clock = TestClockProvider()
        val prefs = RetentionPreferences(context)
        val lazyDb = Lazy {
            dbInitialized = true
            Room.databaseBuilder(context, MatchMonitorDatabase::class.java, MatchMonitorDatabase.DATABASE_NAME)
                .allowMainThreadQueries()
                .build()
        }
        repository = DualModeMatchRepository(
            context = context,
            databaseLazy = lazyDb,
            liveMemoryStore = LiveMemoryStore(),
            retentionPreferences = prefs,
            clockProvider = clock
        )
    }

    @Test
    fun liveMode_neverInitializesOrWritesDatabase_keepsRamReadableOnPause_wipesOnEnd() = runTest {
        repository.updateRetentionConfig(
            RetentionConfig(
                mode = RetentionMode.LIVE,
                liveMaxObservations = 3,
                liveMaxMatches = 2,
                liveMaxChatMessages = 2
            )
        )

        val session = repository.startSession(setOf("com.example.targetapp.demo"))
        assertNotNull(repository.observeActiveSession().first())

        // Ingest matches, quarters, scoring events, odds, observations, and chat messages
        for (i in 1..3) {
            clock.advanceBy(1000L)
            val matchId = "live-m-$i"
            val match = MatchRecord(
                matchId = matchId,
                canonicalMatchKey = "home-$i::away-$i",
                sessionId = session.sessionId,
                packageName = "com.example.targetapp.demo",
                title = "مسابقه $i",
                homeTeamName = "میزبان $i",
                awayTeamName = "میهمان $i",
                status = MatchStatus.IN_PROGRESS,
                currentQuarter = QuarterSegment.Q1,
                homeScore = 10 + i,
                awayScore = 8 + i,
                startedWallMs = clock.currentWallMs,
                startedWallIso = IsoTimeFormatter.formatUtcMs(clock.currentWallMs),
                startedMonoNs = clock.currentMonoNs,
                lastObservedWallMs = clock.currentWallMs,
                lastObservedWallIso = IsoTimeFormatter.formatUtcMs(clock.currentWallMs),
                lastObservedMonoNs = clock.currentMonoNs
            )
            repository.upsertMatch(match)
            repository.upsertQuarterSummary(
                MatchQuarterSummary(
                    id = MatchQuarterSummary.idFor(matchId, QuarterSegment.Q1),
                    matchId = matchId,
                    quarter = QuarterSegment.Q1,
                    homeQuarterScore = 10 + i,
                    awayQuarterScore = 8 + i,
                    startedWallMs = clock.currentWallMs,
                    startedWallIso = IsoTimeFormatter.formatUtcMs(clock.currentWallMs),
                    startedMonoNs = clock.currentMonoNs,
                    lastObservedWallMs = clock.currentWallMs,
                    lastObservedWallIso = IsoTimeFormatter.formatUtcMs(clock.currentWallMs),
                    lastObservedMonoNs = clock.currentMonoNs
                )
            )
            repository.appendScoringEvent(
                ScoringEventRecord(
                    eventId = "ev-$i",
                    matchId = matchId,
                    sessionId = session.sessionId,
                    quarter = QuarterSegment.Q1,
                    scoringTeamName = "میزبان $i",
                    teamSide = TeamSide.HOME,
                    matchMinute = 5,
                    matchSecond = 10,
                    pointsScored = 2,
                    homeScoreAfter = 10 + i,
                    awayScoreAfter = 8 + i,
                    sequenceIndex = 1,
                    observedWallMs = clock.currentWallMs,
                    observedWallIso = IsoTimeFormatter.formatUtcMs(clock.currentWallMs),
                    observedMonoNs = clock.currentMonoNs,
                    rawSourceText = "۲ امتیاز"
                )
            )
            repository.appendOddsIfChanged(
                OddsHistoryRecord(
                    oddsId = "odds-$i",
                    matchId = matchId,
                    sessionId = session.sessionId,
                    quarter = QuarterSegment.Q1,
                    marketName = "برنده",
                    selectionName = "میزبان $i",
                    oddsValueRaw = "1.90",
                    oddsValueNumeric = 1.90,
                    newOddsRaw = "1.90",
                    newOddsNumeric = 1.90,
                    sequenceIndex = 1,
                    observedWallMs = clock.currentWallMs,
                    observedWallIso = IsoTimeFormatter.formatUtcMs(clock.currentWallMs),
                    observedMonoNs = clock.currentMonoNs
                )
            )
        }

        // Verify liveMaxMatches = 2 evicted oldest match ("live-m-1")
        val remainingMatches = repository.getAllMatches()
        assertEquals(listOf("live-m-2", "live-m-3"), remainingMatches.map { it.matchId })
        assertTrue(repository.getScoringEvents("live-m-1").isEmpty())

        // Verify liveMaxObservations = 3 cap evicts oldest observations
        repeat(5) { idx ->
            clock.advanceBy(100L)
            repository.appendObservation(
                ObservationRecord(
                    observationId = "obs-$idx",
                    sessionId = session.sessionId,
                    matchId = "live-m-3",
                    quarter = QuarterSegment.Q1,
                    sourceMethod = ObservationSource.ACCESSIBILITY,
                    packageName = "com.example.targetapp.demo",
                    rawText = "text-$idx",
                    observedWallMs = clock.currentWallMs,
                    observedWallIso = IsoTimeFormatter.formatUtcMs(clock.currentWallMs),
                    observedMonoNs = clock.currentMonoNs
                )
            )
        }
        val obs = repository.getObservations("live-m-3", limit = 20)
        assertEquals(3, obs.size)
        assertEquals(listOf("obs-4", "obs-3", "obs-2"), obs.map { it.observationId })

        // Verify liveMaxChatMessages = 2 cap
        repeat(3) { idx ->
            clock.advanceBy(100L)
            repository.appendChatMessage(
                ChatMessageRecord(
                    messageId = "chat-$idx",
                    sessionId = session.sessionId,
                    role = ChatRole.USER,
                    content = "سوال $idx",
                    createdWallMs = clock.currentWallMs,
                    createdWallIso = IsoTimeFormatter.formatUtcMs(clock.currentWallMs),
                    createdMonoNs = clock.currentMonoNs
                )
            )
        }
        assertEquals(listOf("chat-1", "chat-2"), repository.getChatMessages().map { it.messageId })

        // Calling boot recovery in LIVE mode must NOT open Room
        repository.markInterruptedArchiveSessionsOnBoot()

        // Pause capture: stops active capture while keeping LiveMemoryStore readable for UI & Chatbot
        repository.stopCapturePauseSession()
        assertNull(repository.observeActiveSession().first())
        assertEquals(2, repository.getAllMatches().size)
        assertEquals(1, repository.getScoringEvents("live-m-2").size)
        assertEquals(1, repository.getOddsHistory("live-m-3").size)
        assertEquals(2, repository.getChatMessages().size)

        // End session & clear live memory: wipes RAM completely
        repository.endSessionAndClearLiveMemory()
        assertTrue(repository.getAllMatches().isEmpty())
        assertTrue(repository.getObservations().isEmpty())
        assertTrue(repository.getChatMessages().isEmpty())
        assertTrue(repository.observeSessions().first().isEmpty())

        // Crucial check: Room DB was NEVER initialized and zero SQLite files exist on disk
        assertFalse("Room database must NEVER be initialized during LIVE mode", dbInitialized)
        assertFalse(
            "SQLite database file must NOT exist on disk in LIVE mode",
            context.getDatabasePath(MatchMonitorDatabase.DATABASE_NAME).exists()
        )
    }
}
