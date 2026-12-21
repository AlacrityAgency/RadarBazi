package com.matchmonitor.core.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.matchmonitor.core.data.local.MatchMonitorDatabase
import com.matchmonitor.core.data.local.mapper.toDomain
import com.matchmonitor.core.data.local.mapper.toEntity
import com.matchmonitor.core.data.memory.LiveMemoryStore
import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MonitoringSessionRecord
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.SessionStatus
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class DualModeMatchRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val databaseLazy: Lazy<MatchMonitorDatabase>,
    private val liveMemoryStore: LiveMemoryStore,
    private val retentionPreferences: RetentionPreferences,
    private val clockProvider: ClockProvider
) : MatchRepository {

    private val dataEpoch = AtomicLong(0L)

    private fun db(): MatchMonitorDatabase = databaseLazy.get()

    private fun isLiveMode(): Boolean = retentionPreferences.get().mode == RetentionMode.LIVE

    override suspend fun getDataEpoch(): Long = dataEpoch.get()

    override fun observeRetentionConfig(): Flow<RetentionConfig> = retentionPreferences.observe()

    override suspend fun getRetentionConfig(): RetentionConfig = retentionPreferences.get()

    override suspend fun setRetentionMode(mode: RetentionMode) {
        val previousMode = retentionPreferences.get().mode
        retentionPreferences.setMode(mode)
        if (previousMode != mode) {
            dataEpoch.incrementAndGet()
        }
    }

    override suspend fun updateRetentionConfig(config: RetentionConfig) {
        val previousMode = retentionPreferences.get().mode
        retentionPreferences.update(config)
        if (previousMode != config.mode) {
            dataEpoch.incrementAndGet()
        }
    }

    override suspend fun startSession(targetPackages: Set<String>): MonitoringSessionRecord {
        val now = clockProvider.now()
        if (isLiveMode()) {
            return liveMemoryStore.startSession(targetPackages, now)
        }
        val database = db()
        return database.withTransaction {
            val sessionDao = database.monitoringSessionDao()
            sessionDao.markNonStoppedAs(
                newStatus = SessionStatus.STOPPED,
                endedWallMs = now.wallMs,
                endedWallIso = now.wallIso,
                endedMonoNs = now.monoNs
            )
            val record = MonitoringSessionRecord(
                sessionId = UUID.randomUUID().toString(),
                retentionMode = RetentionMode.ARCHIVE,
                targetPackages = targetPackages.toList(),
                status = SessionStatus.ACTIVE,
                startedWallMs = now.wallMs,
                startedWallIso = now.wallIso,
                startedMonoNs = now.monoNs,
                endedWallMs = null,
                endedWallIso = null,
                endedMonoNs = null,
                observedScreenCount = 0
            )
            sessionDao.insertOrReplace(record.toEntity())
            record
        }
    }

    override suspend fun stopCapturePauseSession() {
        if (isLiveMode()) {
            liveMemoryStore.stopCapturePauseSession()
            return
        }
        val database = db()
        database.withTransaction {
            val sessionDao = database.monitoringSessionDao()
            val active = sessionDao.getActive() ?: return@withTransaction
            sessionDao.update(active.copy(status = SessionStatus.PAUSED))
        }
    }

    override suspend fun endSessionAndClearLiveMemory() {
        if (isLiveMode()) {
            liveMemoryStore.clearAll()
            dataEpoch.incrementAndGet()
            return
        }
        val now = clockProvider.now()
        val database = db()
        database.withTransaction {
            val sessionDao = database.monitoringSessionDao()
            val openOrPaused = sessionDao.getLatestOpenOrPaused() ?: return@withTransaction
            sessionDao.update(
                openOrPaused.copy(
                    status = SessionStatus.STOPPED,
                    endedWallMs = openOrPaused.endedWallMs ?: now.wallMs,
                    endedWallIso = openOrPaused.endedWallIso ?: now.wallIso,
                    endedMonoNs = openOrPaused.endedMonoNs ?: now.monoNs
                )
            )
        }
        liveMemoryStore.clearAll()
        dataEpoch.incrementAndGet()
    }

    override suspend fun markInterruptedArchiveSessionsOnBoot() {
        if (isLiveMode()) {
            return
        }
        val now = clockProvider.now()
        db().monitoringSessionDao().markActiveAs(
            newStatus = SessionStatus.INTERRUPTED_PROCESS_KILL,
            endedWallMs = now.wallMs,
            endedWallIso = now.wallIso,
            endedMonoNs = now.monoNs
        )
    }

    override fun observeActiveSession(): Flow<MonitoringSessionRecord?> =
        retentionPreferences.observe().flatMapLatest { config ->
            if (config.mode == RetentionMode.LIVE) {
                liveMemoryStore.observeActiveSession()
            } else {
                db().monitoringSessionDao().observeActive().map { it?.toDomain() }
            }
        }

    override suspend fun upsertMatch(match: MatchRecord) {
        val config = retentionPreferences.get()
        if (config.mode == RetentionMode.LIVE) {
            liveMemoryStore.upsertMatch(match, config)
            return
        }
        db().matchDao().upsertPreservingChildren(match.toEntity())
    }

    override suspend fun upsertQuarterSummary(summary: MatchQuarterSummary) {
        if (isLiveMode()) {
            liveMemoryStore.upsertQuarterSummary(summary)
            return
        }
        db().matchQuarterDao().upsertSafely(summary.toEntity())
    }

    override suspend fun appendScoringEvent(event: ScoringEventRecord) {
        if (isLiveMode()) {
            liveMemoryStore.appendScoringEvent(event)
            return
        }
        db().scoringEventDao().insertIgnore(event.toEntity())
    }

    override suspend fun appendOddsIfChanged(record: OddsHistoryRecord): Boolean {
        if (isLiveMode()) {
            return liveMemoryStore.appendOddsIfChanged(record)
        }
        val database = db()
        return database.withTransaction {
            val dao = database.oddsHistoryDao()
            val latest = dao.getLatestForOption(
                matchId = record.matchId,
                quarter = record.quarter,
                marketName = record.marketName,
                selectionName = record.selectionName
            )?.toDomain()

            if (!LiveMemoryStore.isOddsChanged(latest, record)) {
                return@withTransaction false
            }

            val resolved = if (latest == null) {
                record
            } else {
                record.copy(
                    previousOddsRaw = record.previousOddsRaw ?: latest.oddsValueRaw,
                    previousOddsNumeric = record.previousOddsNumeric ?: latest.oddsValueNumeric,
                    sequenceIndex = maxOf(record.sequenceIndex, latest.sequenceIndex + 1)
                )
            }
            dao.insertIgnore(resolved.toEntity())
            true
        }
    }

    override suspend fun appendObservation(observation: ObservationRecord) {
        val config = retentionPreferences.get()
        if (config.mode == RetentionMode.LIVE) {
            liveMemoryStore.appendObservation(observation, config)
            return
        }
        val database = db()
        database.withTransaction {
            database.observationDao().insertIgnore(observation.toEntity())
            database.monitoringSessionDao().incrementObservedScreenCount(observation.sessionId)
        }
    }

    override suspend fun appendChatMessage(message: ChatMessageRecord) {
        val config = retentionPreferences.get()
        if (config.mode == RetentionMode.LIVE) {
            liveMemoryStore.appendChatMessage(message, config)
            return
        }
        db().chatMessageDao().insertOrReplace(message.toEntity())
    }

    override suspend fun clearChatMessages() {
        if (isLiveMode()) {
            liveMemoryStore.clearChatMessages()
            return
        }
        db().chatMessageDao().deleteAll()
    }

    override suspend fun purgeExpiredArchiveData(nowWallMs: Long): Int {
        val config = retentionPreferences.get()
        if (config.mode == RetentionMode.LIVE && !archiveDatabaseExists()) {
            return 0
        }
        val retentionDays = config.archiveRetentionDays.coerceIn(1, 365)
        val cutoffWallMs = nowWallMs - retentionDays * MILLIS_PER_DAY
        return db().purgeExpiredArchiveData(cutoffWallMs)
    }

    override suspend fun deleteMatch(matchId: String) {
        if (matchId.isBlank()) return
        liveMemoryStore.deleteMatch(matchId)
        if (!isLiveMode() || archiveDatabaseExists()) {
            val database = db()
            database.withTransaction {
                database.observationDao().deleteForMatch(matchId)
                database.oddsHistoryDao().deleteForMatch(matchId)
                database.scoringEventDao().deleteForMatch(matchId)
                database.matchQuarterDao().deleteForMatch(matchId)
                database.matchDao().deleteById(matchId)
            }
        }
        dataEpoch.incrementAndGet()
    }

    override suspend fun deleteAllMonitoringData() {
        liveMemoryStore.clearAll()
        if (!isLiveMode() || archiveDatabaseExists()) {
            db().deleteAllMonitoringData()
        }
        dataEpoch.incrementAndGet()
    }

    override suspend fun clearLiveMemory() {
        liveMemoryStore.clearAll()
        dataEpoch.incrementAndGet()
    }

    // AnalyticsReadStore implementation
    override fun observeMatches(): Flow<List<MatchRecord>> =
        retentionPreferences.observe().flatMapLatest { config ->
            if (config.mode == RetentionMode.LIVE) {
                liveMemoryStore.observeMatches()
            } else {
                db().matchDao().observeAll().map { list -> list.map { it.toDomain() } }
            }
        }

    override suspend fun getAllMatches(): List<MatchRecord> {
        if (isLiveMode()) {
            return liveMemoryStore.getAllMatches()
        }
        return db().matchDao().getAll().map { it.toDomain() }
    }

    override suspend fun getOrderedMatchIds(scopeMatchIds: List<String>): List<String> {
        if (isLiveMode()) {
            return liveMemoryStore.getOrderedMatchIds(scopeMatchIds)
        }
        val dao = db().matchDao()
        if (scopeMatchIds.isEmpty()) {
            return dao.getAllOrderedIds()
        }
        val distinctIds = scopeMatchIds.distinct()
        if (distinctIds.size <= SQLITE_IN_CHUNK_SIZE) {
            return dao.getOrderedIdTuplesByIds(distinctIds).map { it.matchId }
        }
        return distinctIds.chunked(SQLITE_IN_CHUNK_SIZE)
            .flatMap { chunk -> dao.getOrderedIdTuplesByIds(chunk) }
            .sortedWith(compareBy({ it.startedWallMs }, { it.matchId }))
            .map { it.matchId }
    }

    override suspend fun getMatchesByIds(matchIds: List<String>): List<MatchRecord> {
        if (matchIds.isEmpty()) return emptyList()
        if (isLiveMode()) {
            return liveMemoryStore.getMatchesByIds(matchIds)
        }
        val dao = db().matchDao()
        val distinctIds = matchIds.distinct()
        if (distinctIds.size <= SQLITE_IN_CHUNK_SIZE) {
            return dao.getByIds(distinctIds).map { it.toDomain() }
        }
        return distinctIds.chunked(SQLITE_IN_CHUNK_SIZE)
            .flatMap { chunk -> dao.getByIds(chunk) }
            .map { it.toDomain() }
            .sortedWith(compareBy({ it.startedWallMs }, { it.matchId }))
    }

    override suspend fun getMatchesBatch(limit: Int, offset: Int): List<MatchRecord> {
        if (limit <= 0 || offset < 0) return emptyList()
        if (isLiveMode()) {
            return liveMemoryStore.getMatchesBatch(limit, offset)
        }
        return db().matchDao().getBatch(limit, offset).map { it.toDomain() }
    }

    override suspend fun getMatchById(matchId: String): MatchRecord? {
        if (isLiveMode()) {
            return liveMemoryStore.getMatchById(matchId)
        }
        return db().matchDao().getById(matchId)?.toDomain()
    }

    override suspend fun getQuarterSummaries(matchId: String): List<MatchQuarterSummary> {
        if (isLiveMode()) {
            return liveMemoryStore.getQuarterSummaries(matchId)
        }
        return db().matchQuarterDao().getForMatch(matchId)
            .map { it.toDomain() }
            .sortedBy { it.quarter.ordinal }
    }

    override suspend fun getQuarterSummariesForMatches(matchIds: List<String>): Map<String, List<MatchQuarterSummary>> {
        if (matchIds.isEmpty()) return emptyMap()
        if (isLiveMode()) {
            return liveMemoryStore.getQuarterSummariesForMatches(matchIds)
        }
        val dao = db().matchQuarterDao()
        return matchIds.distinct()
            .chunked(SQLITE_IN_CHUNK_SIZE)
            .flatMap { chunk -> dao.getForMatches(chunk) }
            .map { it.toDomain() }
            .sortedBy { it.quarter.ordinal }
            .groupBy { it.matchId }
    }

    override fun observeQuarterSummaries(matchId: String): Flow<List<MatchQuarterSummary>> =
        retentionPreferences.observe().flatMapLatest { config ->
            if (config.mode == RetentionMode.LIVE) {
                liveMemoryStore.observeQuarterSummaries(matchId)
            } else {
                db().matchQuarterDao().observeForMatch(matchId).map { list ->
                    list.map { it.toDomain() }.sortedBy { it.quarter.ordinal }
                }
            }
        }

    override suspend fun getScoringEvents(matchId: String, quarter: QuarterSegment?): List<ScoringEventRecord> {
        if (isLiveMode()) {
            return liveMemoryStore.getScoringEvents(matchId, quarter)
        }
        val dao = db().scoringEventDao()
        val entities = if (quarter == null) {
            dao.getForMatch(matchId)
        } else {
            dao.getForMatchAndQuarter(matchId, quarter)
        }
        return entities.map { it.toDomain() }
    }

    override suspend fun getScoringEventsForMatches(matchIds: List<String>): Map<String, List<ScoringEventRecord>> {
        if (matchIds.isEmpty()) return emptyMap()
        if (isLiveMode()) {
            return liveMemoryStore.getScoringEventsForMatches(matchIds)
        }
        val dao = db().scoringEventDao()
        return matchIds.distinct()
            .chunked(SQLITE_IN_CHUNK_SIZE)
            .flatMap { chunk -> dao.getForMatches(chunk) }
            .map { it.toDomain() }
            .sortedWith(compareBy<ScoringEventRecord> { it.sequenceIndex }.thenBy { it.observedWallMs }.thenBy { it.observedMonoNs })
            .groupBy { it.matchId }
    }

    override fun observeScoringEvents(matchId: String?): Flow<List<ScoringEventRecord>> =
        retentionPreferences.observe().flatMapLatest { config ->
            if (config.mode == RetentionMode.LIVE) {
                liveMemoryStore.observeScoringEvents(matchId)
            } else {
                val dao = db().scoringEventDao()
                val flow = if (matchId == null) dao.observeAll() else dao.observeForMatch(matchId)
                flow.map { list -> list.map { it.toDomain() } }
            }
        }

    override suspend fun getOddsHistory(matchId: String, quarter: QuarterSegment?): List<OddsHistoryRecord> {
        if (isLiveMode()) {
            return liveMemoryStore.getOddsHistory(matchId, quarter)
        }
        val dao = db().oddsHistoryDao()
        val entities = if (quarter == null) {
            dao.getForMatch(matchId)
        } else {
            dao.getForMatchAndQuarter(matchId, quarter)
        }
        return entities.map { it.toDomain() }
    }

    override suspend fun getOddsHistoryForMatches(matchIds: List<String>): Map<String, List<OddsHistoryRecord>> {
        if (matchIds.isEmpty()) return emptyMap()
        if (isLiveMode()) {
            return liveMemoryStore.getOddsHistoryForMatches(matchIds)
        }
        val dao = db().oddsHistoryDao()
        return matchIds.distinct()
            .chunked(SQLITE_IN_CHUNK_SIZE)
            .flatMap { chunk -> dao.getForMatches(chunk) }
            .map { it.toDomain() }
            .sortedWith(compareBy<OddsHistoryRecord> { it.sequenceIndex }.thenBy { it.observedWallMs }.thenBy { it.observedMonoNs })
            .groupBy { it.matchId }
    }

    override fun observeOddsHistory(matchId: String?): Flow<List<OddsHistoryRecord>> =
        retentionPreferences.observe().flatMapLatest { config ->
            if (config.mode == RetentionMode.LIVE) {
                liveMemoryStore.observeOddsHistory(matchId)
            } else {
                val dao = db().oddsHistoryDao()
                val flow = if (matchId == null) dao.observeAll() else dao.observeForMatch(matchId)
                flow.map { list -> list.map { it.toDomain() } }
            }
        }

    override suspend fun getLatestOddsForOption(
        matchId: String,
        quarter: QuarterSegment,
        marketName: String,
        selectionName: String
    ): OddsHistoryRecord? {
        if (isLiveMode()) {
            return liveMemoryStore.getLatestOddsForOption(matchId, quarter, marketName, selectionName)
        }
        return db().oddsHistoryDao()
            .getLatestForOption(matchId, quarter, marketName, selectionName)
            ?.toDomain()
    }

    override suspend fun getObservations(matchId: String?, limit: Int): List<ObservationRecord> {
        if (limit <= 0) return emptyList()
        if (isLiveMode()) {
            return liveMemoryStore.getObservations(matchId, limit)
        }
        val dao = db().observationDao()
        val entities = if (matchId == null) {
            dao.getRecent(limit)
        } else {
            dao.getForMatch(matchId, limit)
        }
        return entities.map { it.toDomain() }
    }

    override fun observeChatMessages(): Flow<List<ChatMessageRecord>> =
        retentionPreferences.observe().flatMapLatest { config ->
            if (config.mode == RetentionMode.LIVE) {
                liveMemoryStore.observeChatMessages()
            } else {
                db().chatMessageDao().observeAll().map { list -> list.map { it.toDomain() } }
            }
        }

    override suspend fun getChatMessages(): List<ChatMessageRecord> {
        if (isLiveMode()) {
            return liveMemoryStore.getChatMessages()
        }
        return db().chatMessageDao().getAll().map { it.toDomain() }
    }

    override fun observeSessions(): Flow<List<MonitoringSessionRecord>> =
        retentionPreferences.observe().flatMapLatest { config ->
            if (config.mode == RetentionMode.LIVE) {
                liveMemoryStore.observeSessions()
            } else {
                db().monitoringSessionDao().observeAll().map { list -> list.map { it.toDomain() } }
            }
        }

    private fun archiveDatabaseExists(): Boolean =
        context.getDatabasePath(MatchMonitorDatabase.DATABASE_NAME).exists()

    companion object {
        private const val SQLITE_IN_CHUNK_SIZE = 500
        private const val MILLIS_PER_DAY = 86_400_000L
    }
}
