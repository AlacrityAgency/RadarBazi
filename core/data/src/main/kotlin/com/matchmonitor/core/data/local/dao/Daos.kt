package com.matchmonitor.core.data.local.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.matchmonitor.core.data.local.entity.AiProviderConfigEntity
import com.matchmonitor.core.data.local.entity.ChatMessageEntity
import com.matchmonitor.core.data.local.entity.MatchEntity
import com.matchmonitor.core.data.local.entity.MatchQuarterEntity
import com.matchmonitor.core.data.local.entity.MonitoringSessionEntity
import com.matchmonitor.core.data.local.entity.ObservationEntity
import com.matchmonitor.core.data.local.entity.OddsHistoryEntity
import com.matchmonitor.core.data.local.entity.ScoringEventEntity
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.SessionStatus
import kotlinx.coroutines.flow.Flow

data class MatchIdStartTuple(
    @ColumnInfo(name = "match_id") val matchId: String,
    @ColumnInfo(name = "started_wall_ms") val startedWallMs: Long
)

@Dao
interface MatchDao {
    @Query("SELECT * FROM matches ORDER BY started_wall_ms ASC, match_id ASC")
    fun observeAll(): Flow<List<MatchEntity>>

    @Query("SELECT * FROM matches ORDER BY started_wall_ms ASC, match_id ASC")
    suspend fun getAll(): List<MatchEntity>

    @Query("SELECT match_id FROM matches ORDER BY started_wall_ms ASC, match_id ASC")
    suspend fun getAllOrderedIds(): List<String>

    @Query("SELECT match_id, started_wall_ms FROM matches WHERE match_id IN (:matchIds) ORDER BY started_wall_ms ASC, match_id ASC")
    suspend fun getOrderedIdTuplesByIds(matchIds: List<String>): List<MatchIdStartTuple>

    @Query("SELECT * FROM matches WHERE match_id IN (:matchIds) ORDER BY started_wall_ms ASC, match_id ASC")
    suspend fun getByIds(matchIds: List<String>): List<MatchEntity>

    @Query("SELECT * FROM matches ORDER BY started_wall_ms ASC, match_id ASC LIMIT :limit OFFSET :offset")
    suspend fun getBatch(limit: Int, offset: Int): List<MatchEntity>

    @Query("SELECT * FROM matches WHERE match_id = :matchId LIMIT 1")
    suspend fun getById(matchId: String): MatchEntity?

    @Query("SELECT * FROM matches WHERE canonical_match_key = :canonicalMatchKey LIMIT 1")
    suspend fun getByCanonicalKey(canonicalMatchKey: String): MatchEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MatchEntity)

    @Update
    suspend fun update(entity: MatchEntity)

    /**
     * Updates in-place if the row already exists so Room/SQLite does NOT execute
     * DELETE+INSERT (which OnConflictStrategy.REPLACE would do and trigger ON DELETE CASCADE).
     */
    @Transaction
    suspend fun upsertPreservingChildren(entity: MatchEntity) {
        val existing = getById(entity.matchId) ?: getByCanonicalKey(entity.canonicalMatchKey)
        if (existing == null) {
            insert(entity)
        } else {
            val merged = if (existing.matchId != entity.matchId) {
                entity.copy(matchId = existing.matchId)
            } else {
                entity
            }
            update(merged)
        }
    }

    @Query(
        """
        DELETE FROM matches
        WHERE last_observed_wall_ms < :cutoffWallMs
          AND session_id NOT IN (
              SELECT session_id FROM monitoring_sessions WHERE status = 'ACTIVE'
          )
        """
    )
    suspend fun deleteExpiredInactive(cutoffWallMs: Long): Int

    @Query("DELETE FROM matches WHERE match_id = :matchId")
    suspend fun deleteById(matchId: String): Int

    @Query("DELETE FROM matches")
    suspend fun deleteAll(): Int
}

@Dao
interface MatchQuarterDao {
    @Query("SELECT * FROM match_quarters WHERE match_id = :matchId")
    suspend fun getForMatch(matchId: String): List<MatchQuarterEntity>

    @Query("SELECT * FROM match_quarters WHERE match_id IN (:matchIds)")
    suspend fun getForMatches(matchIds: List<String>): List<MatchQuarterEntity>

    @Query("SELECT * FROM match_quarters WHERE match_id = :matchId")
    fun observeForMatch(matchId: String): Flow<List<MatchQuarterEntity>>

    @Query("SELECT * FROM match_quarters WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MatchQuarterEntity?

    @Query("SELECT * FROM match_quarters WHERE match_id = :matchId AND quarter = :quarter LIMIT 1")
    suspend fun getByMatchAndQuarter(matchId: String, quarter: QuarterSegment): MatchQuarterEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MatchQuarterEntity)

    @Update
    suspend fun update(entity: MatchQuarterEntity)

    @Transaction
    suspend fun upsertSafely(entity: MatchQuarterEntity) {
        val existing = getById(entity.id) ?: getByMatchAndQuarter(entity.matchId, entity.quarter)
        if (existing == null) {
            insert(entity)
        } else {
            update(entity.copy(id = existing.id))
        }
    }

    @Query("DELETE FROM match_quarters WHERE match_id = :matchId")
    suspend fun deleteForMatch(matchId: String): Int

    @Query("DELETE FROM match_quarters")
    suspend fun deleteAll(): Int
}

@Dao
interface ScoringEventDao {
    @Query(
        """
        SELECT * FROM scoring_events
        WHERE match_id = :matchId
        ORDER BY sequence_index ASC, observed_wall_ms ASC, observed_mono_ns ASC
        """
    )
    suspend fun getForMatch(matchId: String): List<ScoringEventEntity>

    @Query(
        """
        SELECT * FROM scoring_events
        WHERE match_id = :matchId AND quarter = :quarter
        ORDER BY sequence_index ASC, observed_wall_ms ASC, observed_mono_ns ASC
        """
    )
    suspend fun getForMatchAndQuarter(matchId: String, quarter: QuarterSegment): List<ScoringEventEntity>

    @Query(
        """
        SELECT * FROM scoring_events
        WHERE match_id IN (:matchIds)
        ORDER BY sequence_index ASC, observed_wall_ms ASC, observed_mono_ns ASC
        """
    )
    suspend fun getForMatches(matchIds: List<String>): List<ScoringEventEntity>

    @Query("SELECT * FROM scoring_events ORDER BY observed_wall_ms ASC, sequence_index ASC, observed_mono_ns ASC")
    fun observeAll(): Flow<List<ScoringEventEntity>>

    @Query(
        """
        SELECT * FROM scoring_events
        WHERE match_id = :matchId
        ORDER BY sequence_index ASC, observed_wall_ms ASC, observed_mono_ns ASC
        """
    )
    fun observeForMatch(matchId: String): Flow<List<ScoringEventEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: ScoringEventEntity)

    @Query("DELETE FROM scoring_events WHERE match_id = :matchId")
    suspend fun deleteForMatch(matchId: String): Int

    @Query("DELETE FROM scoring_events")
    suspend fun deleteAll(): Int
}

@Dao
interface OddsHistoryDao {
    @Query(
        """
        SELECT * FROM odds_history
        WHERE match_id = :matchId
        ORDER BY sequence_index ASC, observed_wall_ms ASC, observed_mono_ns ASC
        """
    )
    suspend fun getForMatch(matchId: String): List<OddsHistoryEntity>

    @Query(
        """
        SELECT * FROM odds_history
        WHERE match_id = :matchId AND quarter = :quarter
        ORDER BY sequence_index ASC, observed_wall_ms ASC, observed_mono_ns ASC
        """
    )
    suspend fun getForMatchAndQuarter(matchId: String, quarter: QuarterSegment): List<OddsHistoryEntity>

    @Query(
        """
        SELECT * FROM odds_history
        WHERE match_id IN (:matchIds)
        ORDER BY sequence_index ASC, observed_wall_ms ASC, observed_mono_ns ASC
        """
    )
    suspend fun getForMatches(matchIds: List<String>): List<OddsHistoryEntity>

    @Query("SELECT * FROM odds_history ORDER BY observed_wall_ms ASC, sequence_index ASC, observed_mono_ns ASC")
    fun observeAll(): Flow<List<OddsHistoryEntity>>

    @Query(
        """
        SELECT * FROM odds_history
        WHERE match_id = :matchId
        ORDER BY sequence_index ASC, observed_wall_ms ASC, observed_mono_ns ASC
        """
    )
    fun observeForMatch(matchId: String): Flow<List<OddsHistoryEntity>>

    @Query(
        """
        SELECT * FROM odds_history
        WHERE match_id = :matchId
          AND quarter = :quarter
          AND market_name = :marketName
          AND selection_name = :selectionName
        ORDER BY sequence_index DESC, observed_wall_ms DESC, observed_mono_ns DESC
        LIMIT 1
        """
    )
    suspend fun getLatestForOption(
        matchId: String,
        quarter: QuarterSegment,
        marketName: String,
        selectionName: String
    ): OddsHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: OddsHistoryEntity)

    @Query("DELETE FROM odds_history WHERE match_id = :matchId")
    suspend fun deleteForMatch(matchId: String): Int

    @Query("DELETE FROM odds_history")
    suspend fun deleteAll(): Int
}

@Dao
interface ObservationDao {
    @Query("SELECT * FROM observations ORDER BY observed_wall_ms DESC, observed_mono_ns DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<ObservationEntity>

    @Query(
        """
        SELECT * FROM observations
        WHERE match_id = :matchId
        ORDER BY observed_wall_ms DESC, observed_mono_ns DESC
        LIMIT :limit
        """
    )
    suspend fun getForMatch(matchId: String, limit: Int): List<ObservationEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: ObservationEntity)

    @Query(
        """
        DELETE FROM observations
        WHERE observed_wall_ms < :cutoffWallMs
          AND session_id NOT IN (
              SELECT session_id FROM monitoring_sessions WHERE status = 'ACTIVE'
          )
        """
    )
    suspend fun deleteExpiredInactive(cutoffWallMs: Long): Int

    @Query("DELETE FROM observations WHERE match_id = :matchId")
    suspend fun deleteForMatch(matchId: String): Int

    @Query("DELETE FROM observations")
    suspend fun deleteAll(): Int
}

@Dao
interface MonitoringSessionDao {
    @Query("SELECT * FROM monitoring_sessions ORDER BY started_wall_ms DESC")
    fun observeAll(): Flow<List<MonitoringSessionEntity>>

    @Query("SELECT * FROM monitoring_sessions WHERE status = 'ACTIVE' ORDER BY started_wall_ms DESC LIMIT 1")
    fun observeActive(): Flow<MonitoringSessionEntity?>

    @Query("SELECT * FROM monitoring_sessions WHERE status = 'ACTIVE' ORDER BY started_wall_ms DESC LIMIT 1")
    suspend fun getActive(): MonitoringSessionEntity?

    @Query("SELECT * FROM monitoring_sessions WHERE status IN ('ACTIVE', 'PAUSED') ORDER BY started_wall_ms DESC LIMIT 1")
    suspend fun getLatestOpenOrPaused(): MonitoringSessionEntity?

    @Query("SELECT * FROM monitoring_sessions WHERE session_id = :sessionId LIMIT 1")
    suspend fun getById(sessionId: String): MonitoringSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrReplace(entity: MonitoringSessionEntity)

    @Update
    suspend fun update(entity: MonitoringSessionEntity)

    @Query(
        """
        UPDATE monitoring_sessions
        SET status = :newStatus,
            ended_wall_ms = COALESCE(ended_wall_ms, :endedWallMs),
            ended_wall_iso = COALESCE(ended_wall_iso, :endedWallIso),
            ended_mono_ns = COALESCE(ended_mono_ns, :endedMonoNs)
        WHERE status = 'ACTIVE'
        """
    )
    suspend fun markActiveAs(
        newStatus: SessionStatus,
        endedWallMs: Long,
        endedWallIso: String,
        endedMonoNs: Long
    ): Int

    @Query(
        """
        UPDATE monitoring_sessions
        SET status = :newStatus,
            ended_wall_ms = COALESCE(ended_wall_ms, :endedWallMs),
            ended_wall_iso = COALESCE(ended_wall_iso, :endedWallIso),
            ended_mono_ns = COALESCE(ended_mono_ns, :endedMonoNs)
        WHERE status IN ('ACTIVE', 'PAUSED')
        """
    )
    suspend fun markNonStoppedAs(
        newStatus: SessionStatus,
        endedWallMs: Long,
        endedWallIso: String,
        endedMonoNs: Long
    ): Int

    @Query("UPDATE monitoring_sessions SET observed_screen_count = observed_screen_count + 1 WHERE session_id = :sessionId")
    suspend fun incrementObservedScreenCount(sessionId: String)

    @Query(
        """
        DELETE FROM monitoring_sessions
        WHERE status != 'ACTIVE'
          AND COALESCE(ended_wall_ms, started_wall_ms) < :cutoffWallMs
          AND session_id NOT IN (SELECT DISTINCT session_id FROM matches)
          AND session_id NOT IN (SELECT DISTINCT session_id FROM observations)
        """
    )
    suspend fun deleteExpiredClosed(cutoffWallMs: Long): Int

    @Query("DELETE FROM monitoring_sessions")
    suspend fun deleteAll(): Int
}

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages ORDER BY created_wall_ms ASC, created_mono_ns ASC")
    fun observeAll(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY created_wall_ms ASC, created_mono_ns ASC")
    suspend fun getAll(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrReplace(entity: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE created_wall_ms < :cutoffWallMs")
    suspend fun deleteExpired(cutoffWallMs: Long): Int

    @Query("DELETE FROM chat_messages")
    suspend fun deleteAll(): Int
}

@Dao
interface AiProviderConfigDao {
    @Query("SELECT * FROM ai_provider_configs ORDER BY is_default DESC, display_name ASC")
    fun observeAll(): Flow<List<AiProviderConfigEntity>>

    @Query("SELECT * FROM ai_provider_configs ORDER BY is_default DESC, display_name ASC")
    suspend fun getAll(): List<AiProviderConfigEntity>

    @Query("SELECT COUNT(*) FROM ai_provider_configs")
    suspend fun count(): Int

    @Query("SELECT * FROM ai_provider_configs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AiProviderConfigEntity?

    @Query("SELECT * FROM ai_provider_configs WHERE is_enabled = 1 ORDER BY is_default DESC, display_name ASC LIMIT 1")
    suspend fun getDefaultActive(): AiProviderConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrReplace(entity: AiProviderConfigEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(entities: List<AiProviderConfigEntity>)

    @Query("UPDATE ai_provider_configs SET is_default = 0 WHERE id != :exceptId")
    suspend fun clearDefaultExcept(exceptId: String)

    @Query("UPDATE ai_provider_configs SET is_default = CASE WHEN id = :id THEN 1 ELSE 0 END")
    suspend fun setDefault(id: String)

    @Query("DELETE FROM ai_provider_configs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Transaction
    suspend fun upsertWithDefaultHandling(entity: AiProviderConfigEntity) {
        if (entity.isDefault) {
            clearDefaultExcept(entity.id)
        }
        insertOrReplace(entity)
    }
}
