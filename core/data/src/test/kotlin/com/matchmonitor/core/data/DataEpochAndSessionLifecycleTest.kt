package com.matchmonitor.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.matchmonitor.core.data.local.MatchMonitorDatabase
import com.matchmonitor.core.data.memory.LiveMemoryStore
import com.matchmonitor.core.data.repository.DualModeMatchRepository
import com.matchmonitor.core.data.repository.RetentionPreferences
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.SessionStatus
import dagger.Lazy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DataEpochAndSessionLifecycleTest {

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
    fun getDataEpoch_incrementsOnClearDeleteAndModeSwitches() = runTest {
        assertEquals(0L, repository.getDataEpoch())
        assertEquals(RetentionMode.ARCHIVE, repository.getRetentionConfig().mode)

        // Setting the same mode does not increment epoch
        repository.setRetentionMode(RetentionMode.ARCHIVE)
        assertEquals(0L, repository.getDataEpoch())

        // ARCHIVE -> LIVE increments epoch
        repository.setRetentionMode(RetentionMode.LIVE)
        assertEquals(1L, repository.getDataEpoch())

        // endSessionAndClearLiveMemory increments epoch
        repository.startSession(setOf("com.example.targetapp.demo"))
        repository.endSessionAndClearLiveMemory()
        assertEquals(2L, repository.getDataEpoch())

        // clearLiveMemory increments epoch
        repository.clearLiveMemory()
        assertEquals(3L, repository.getDataEpoch())

        // LIVE -> ARCHIVE via setRetentionMode increments epoch
        repository.setRetentionMode(RetentionMode.ARCHIVE)
        assertEquals(4L, repository.getDataEpoch())

        // updateRetentionConfig with same mode does NOT increment; changing mode DOES increment
        repository.updateRetentionConfig(RetentionConfig(mode = RetentionMode.ARCHIVE, archiveRetentionDays = 7))
        assertEquals(4L, repository.getDataEpoch())

        repository.updateRetentionConfig(RetentionConfig(mode = RetentionMode.LIVE, archiveRetentionDays = 7))
        assertEquals(5L, repository.getDataEpoch())

        repository.setRetentionMode(RetentionMode.ARCHIVE)
        assertEquals(6L, repository.getDataEpoch())

        // deleteAllMonitoringData increments epoch
        repository.deleteAllMonitoringData()
        assertEquals(7L, repository.getDataEpoch())
    }

    @Test
    fun startSession_inArchiveMode_closesPriorPausedAndActiveSessionsAsStopped() = runTest {
        repository.setRetentionMode(RetentionMode.ARCHIVE)

        val session1 = repository.startSession(setOf("com.example.targetapp.demo"))
        repository.stopCapturePauseSession()

        val pausedSession = database.monitoringSessionDao().getById(session1.sessionId)
        assertNotNull(pausedSession)
        assertEquals(SessionStatus.PAUSED, pausedSession?.status)

        clock.advanceBy(5_000L)
        val session2 = repository.startSession(setOf("com.example.targetapp.demo"))

        val closedSession1 = database.monitoringSessionDao().getById(session1.sessionId)
        assertEquals(SessionStatus.STOPPED, closedSession1?.status)
        assertNotNull(closedSession1?.endedWallMs)

        val sessions = repository.observeSessions().first()
        assertEquals(1, sessions.count { it.status == SessionStatus.ACTIVE && it.sessionId == session2.sessionId })
        assertEquals(0, sessions.count { it.status == SessionStatus.PAUSED })
    }
}
