package com.matchmonitor.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.matchmonitor.core.data.local.MatchMonitorDatabase
import com.matchmonitor.core.data.local.entity.AiProviderConfigEntity
import com.matchmonitor.core.data.memory.LiveMemoryStore
import com.matchmonitor.core.data.repository.DualModeMatchRepository
import com.matchmonitor.core.data.repository.RetentionPreferences
import com.matchmonitor.core.data.worker.ArchiveCleanupWorker
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.ChatRole
import com.matchmonitor.core.model.IsoTimeFormatter
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.MonitoringSessionRecord
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.SessionStatus
import com.matchmonitor.core.model.TeamSide
import dagger.Lazy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
class ArchiveRetentionAndWorkerTest {

    private lateinit var context: Context
    private lateinit var database: MatchMonitorDatabase
    private lateinit var clock: TestClockProvider
    private lateinit var repository: DualModeMatchRepository

    private val dayMs = 86_400_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(MatchMonitorDatabase.DATABASE_NAME)
        context.getSharedPreferences("match_monitor_retention_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()

        database = Room.inMemoryDatabaseBuilder(context, MatchMonitorDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = TestClockProvider(currentWallMs = 1_766_000_000_000L)
        repository = DualModeMatchRepository(
            context = context,
            databaseLazy = Lazy { database },
            liveMemoryStore = LiveMemoryStore(),
            retentionPreferences = RetentionPreferences(context),
            clockProvider = clock
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun archiveCleanupWorker_purgesClosedDataOlderThan14Days_preservesRecentActiveAndAiConfigs() = runTest {
        repository.updateRetentionConfig(
            RetentionConfig(mode = RetentionMode.ARCHIVE, archiveRetentionDays = 14)
        )

        val nowMs = clock.currentWallMs
        val expiredMs = nowMs - (15L * dayMs)
        val recentMs = nowMs - (5L * dayMs)

        // Seed AI provider config (must NEVER be touched by cleanup or deleteAll)
        database.aiProviderConfigDao().insertOrReplace(
            AiProviderConfigEntity(
                id = "ai-1",
                providerType = AiProviderType.OPENAI,
                displayName = "OpenAI",
                baseUrl = "https://api.openai.com",
                modelId = "gpt-4o-mini",
                endpointPath = "v1/chat/completions",
                authHeaderName = "Authorization",
                authScheme = "Bearer",
                customHeaders = emptyMap(),
                temperature = 0.1,
                maxTokens = 2048,
                timeoutSeconds = 45,
                isEnabled = true,
                isDefault = true,
                apiKeyAlias = "ai_key_ai-1"
            )
        )

        // 1. Expired closed session + match + Q1 + scoring + odds + observation + chat
        insertSession("sess-expired", SessionStatus.STOPPED, expiredMs - 10_000L, expiredMs)
        seedMatchWithChildren("match-expired", "sess-expired", expiredMs)
        repository.appendObservation(sampleObs("obs-expired", "sess-expired", "match-expired", expiredMs))
        repository.appendChatMessage(sampleChat("chat-expired", "sess-expired", expiredMs))

        // 2. Recent closed session (< 14 days)
        insertSession("sess-recent", SessionStatus.STOPPED, recentMs - 10_000L, recentMs)
        seedMatchWithChildren("match-recent", "sess-recent", recentMs)
        repository.appendObservation(sampleObs("obs-recent", "sess-recent", "match-recent", recentMs))
        repository.appendChatMessage(sampleChat("chat-recent", "sess-recent", recentMs))

        // 3. Active session even if started >14 days ago (must NEVER be purged while ACTIVE)
        insertSession("sess-active", SessionStatus.ACTIVE, expiredMs - 20_000L, null)
        seedMatchWithChildren("match-active", "sess-active", expiredMs)
        repository.appendObservation(sampleObs("obs-active", "sess-active", "match-active", expiredMs))

        // Run ArchiveCleanupWorker
        val worker = TestListenableWorkerBuilder<ArchiveCleanupWorker>(context)
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters
                ): ListenableWorker = ArchiveCleanupWorker(
                    appContext = appContext,
                    workerParams = workerParameters,
                    matchRepository = repository,
                    clockProvider = clock
                )
            })
            .build()

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)

        // Expired data deleted + cascaded
        assertNull(repository.getMatchById("match-expired"))
        assertTrue(repository.getQuarterSummaries("match-expired").isEmpty())
        assertTrue(repository.getScoringEvents("match-expired").isEmpty())
        assertTrue(repository.getOddsHistory("match-expired").isEmpty())
        assertNull(database.monitoringSessionDao().getById("sess-expired"))

        // Recent + Active preserved
        assertNotNull(repository.getMatchById("match-recent"))
        assertNotNull(repository.getMatchById("match-active"))
        assertEquals(1, repository.getScoringEvents("match-recent").size)
        assertEquals(1, repository.getOddsHistory("match-active").size)
        assertEquals(2, repository.getObservations(limit = 50).size) // obs-recent + obs-active
        assertEquals(listOf("chat-recent"), repository.getChatMessages().map { it.messageId })
        assertEquals(1, database.aiProviderConfigDao().count())

        // Boot recovery marks ACTIVE archive session as INTERRUPTED_PROCESS_KILL
        repository.markInterruptedArchiveSessionsOnBoot()
        assertNull(repository.observeActiveSession().first())
        assertEquals(
            SessionStatus.INTERRUPTED_PROCESS_KILL,
            database.monitoringSessionDao().getById("sess-active")?.status
        )

        // deleteAllMonitoringData wipes all 7 monitoring/chat tables while preserving ai_provider_configs
        repository.deleteAllMonitoringData()
        assertTrue(repository.getAllMatches().isEmpty())
        assertTrue(repository.getObservations().isEmpty())
        assertTrue(repository.getChatMessages().isEmpty())
        assertTrue(repository.observeSessions().first().isEmpty())
        assertEquals(1, database.aiProviderConfigDao().count())
    }

    private suspend fun insertSession(
        sessionId: String,
        status: SessionStatus,
        startedMs: Long,
        endedMs: Long?
    ) {
        database.monitoringSessionDao().insertOrReplace(
            com.matchmonitor.core.data.local.entity.MonitoringSessionEntity(
                sessionId = sessionId,
                retentionMode = RetentionMode.ARCHIVE,
                targetPackages = listOf("com.example.targetapp.demo"),
                status = status,
                startedWallMs = startedMs,
                startedWallIso = IsoTimeFormatter.formatUtcMs(startedMs),
                startedMonoNs = 1_000_000L,
                endedWallMs = endedMs,
                endedWallIso = endedMs?.let { IsoTimeFormatter.formatUtcMs(it) },
                endedMonoNs = endedMs?.let { 2_000_000L },
                observedScreenCount = 0
            )
        )
    }

    private suspend fun seedMatchWithChildren(matchId: String, sessionId: String, wallMs: Long) {
        repository.upsertMatch(
            MatchRecord(
                matchId = matchId,
                canonicalMatchKey = "home::$matchId",
                sessionId = sessionId,
                packageName = "com.example.targetapp.demo",
                title = "Match $matchId",
                homeTeamName = "Home $matchId",
                awayTeamName = "Away $matchId",
                status = MatchStatus.FINISHED,
                currentQuarter = QuarterSegment.Q1,
                homeScore = 20,
                awayScore = 15,
                startedWallMs = wallMs - 5000L,
                startedWallIso = IsoTimeFormatter.formatUtcMs(wallMs - 5000L),
                startedMonoNs = 1_000_000L,
                lastObservedWallMs = wallMs,
                lastObservedWallIso = IsoTimeFormatter.formatUtcMs(wallMs),
                lastObservedMonoNs = 2_000_000L
            )
        )
        repository.upsertQuarterSummary(
            MatchQuarterSummary(
                id = MatchQuarterSummary.idFor(matchId, QuarterSegment.Q1),
                matchId = matchId,
                quarter = QuarterSegment.Q1,
                homeQuarterScore = 20,
                awayQuarterScore = 15,
                startedWallMs = wallMs - 5000L,
                startedWallIso = IsoTimeFormatter.formatUtcMs(wallMs - 5000L),
                startedMonoNs = 1_000_000L,
                lastObservedWallMs = wallMs,
                lastObservedWallIso = IsoTimeFormatter.formatUtcMs(wallMs),
                lastObservedMonoNs = 2_000_000L
            )
        )
        repository.appendScoringEvent(
            ScoringEventRecord(
                eventId = "ev-$matchId",
                matchId = matchId,
                sessionId = sessionId,
                quarter = QuarterSegment.Q1,
                scoringTeamName = "Home $matchId",
                teamSide = TeamSide.HOME,
                matchMinute = 3,
                matchSecond = 12,
                pointsScored = 2,
                homeScoreAfter = 20,
                awayScoreAfter = 15,
                sequenceIndex = 1,
                observedWallMs = wallMs,
                observedWallIso = IsoTimeFormatter.formatUtcMs(wallMs),
                observedMonoNs = 2_000_000L,
                rawSourceText = "2pt"
            )
        )
        repository.appendOddsIfChanged(
            OddsHistoryRecord(
                oddsId = "odds-$matchId",
                matchId = matchId,
                sessionId = sessionId,
                quarter = QuarterSegment.Q1,
                marketName = "Winner",
                selectionName = "Home",
                oddsValueRaw = "1.80",
                oddsValueNumeric = 1.80,
                newOddsRaw = "1.80",
                newOddsNumeric = 1.80,
                sequenceIndex = 1,
                observedWallMs = wallMs,
                observedWallIso = IsoTimeFormatter.formatUtcMs(wallMs),
                observedMonoNs = 2_000_000L
            )
        )
    }

    private fun sampleObs(id: String, sessionId: String, matchId: String, wallMs: Long) = ObservationRecord(
        observationId = id,
        sessionId = sessionId,
        matchId = matchId,
        quarter = QuarterSegment.Q1,
        sourceMethod = ObservationSource.ACCESSIBILITY,
        packageName = "com.example.targetapp.demo",
        rawText = "raw",
        observedWallMs = wallMs,
        observedWallIso = IsoTimeFormatter.formatUtcMs(wallMs),
        observedMonoNs = 2_000_000L
    )

    private fun sampleChat(id: String, sessionId: String, wallMs: Long) = ChatMessageRecord(
        messageId = id,
        sessionId = sessionId,
        role = ChatRole.USER,
        content = "hi",
        createdWallMs = wallMs,
        createdWallIso = IsoTimeFormatter.formatUtcMs(wallMs),
        createdMonoNs = 2_000_000L
    )
}
