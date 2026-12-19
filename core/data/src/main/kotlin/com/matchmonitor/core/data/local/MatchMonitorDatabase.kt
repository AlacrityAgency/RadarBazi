package com.matchmonitor.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.withTransaction
import com.matchmonitor.core.data.local.dao.AiProviderConfigDao
import com.matchmonitor.core.data.local.dao.ChatMessageDao
import com.matchmonitor.core.data.local.dao.MatchDao
import com.matchmonitor.core.data.local.dao.MatchQuarterDao
import com.matchmonitor.core.data.local.dao.MonitoringSessionDao
import com.matchmonitor.core.data.local.dao.ObservationDao
import com.matchmonitor.core.data.local.dao.OddsHistoryDao
import com.matchmonitor.core.data.local.dao.ScoringEventDao
import com.matchmonitor.core.data.local.entity.AiProviderConfigEntity
import com.matchmonitor.core.data.local.entity.ChatMessageEntity
import com.matchmonitor.core.data.local.entity.MatchEntity
import com.matchmonitor.core.data.local.entity.MatchQuarterEntity
import com.matchmonitor.core.data.local.entity.MonitoringSessionEntity
import com.matchmonitor.core.data.local.entity.ObservationEntity
import com.matchmonitor.core.data.local.entity.OddsHistoryEntity
import com.matchmonitor.core.data.local.entity.ScoringEventEntity

@Database(
    entities = [
        MatchEntity::class,
        MatchQuarterEntity::class,
        ScoringEventEntity::class,
        OddsHistoryEntity::class,
        ObservationEntity::class,
        MonitoringSessionEntity::class,
        ChatMessageEntity::class,
        AiProviderConfigEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(MatchMonitorTypeConverters::class)
abstract class MatchMonitorDatabase : RoomDatabase() {
    abstract fun matchDao(): MatchDao
    abstract fun matchQuarterDao(): MatchQuarterDao
    abstract fun scoringEventDao(): ScoringEventDao
    abstract fun oddsHistoryDao(): OddsHistoryDao
    abstract fun observationDao(): ObservationDao
    abstract fun monitoringSessionDao(): MonitoringSessionDao
    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun aiProviderConfigDao(): AiProviderConfigDao

    /**
     * §4.2 FK-safe Archive purge transaction:
     * 1. matches (cascades to match_quarters, scoring_events, odds_history)
     * 2. observations
     * 3. chat_messages
     * 4. closed monitoring_sessions (only after children are removed)
     * Never touches ai_provider_configs.
     */
    suspend fun purgeExpiredArchiveData(cutoffWallMs: Long): Int = withTransaction {
        val deletedMatches = matchDao().deleteExpiredInactive(cutoffWallMs)
        val deletedObservations = observationDao().deleteExpiredInactive(cutoffWallMs)
        val deletedChatMessages = chatMessageDao().deleteExpired(cutoffWallMs)
        val deletedSessions = monitoringSessionDao().deleteExpiredClosed(cutoffWallMs)
        deletedMatches + deletedObservations + deletedChatMessages + deletedSessions
    }

    /**
     * Atomically clears all 7 monitoring/chat tables while keeping ai_provider_configs intact.
     */
    suspend fun deleteAllMonitoringData() = withTransaction {
        scoringEventDao().deleteAll()
        oddsHistoryDao().deleteAll()
        matchQuarterDao().deleteAll()
        observationDao().deleteAll()
        matchesDeleteAllSafe()
        chatMessageDao().deleteAll()
        monitoringSessionDao().deleteAll()
    }

    private suspend fun matchesDeleteAllSafe() {
        matchDao().deleteAll()
    }

    companion object {
        const val DATABASE_NAME = "match_monitor.db"
    }
}
