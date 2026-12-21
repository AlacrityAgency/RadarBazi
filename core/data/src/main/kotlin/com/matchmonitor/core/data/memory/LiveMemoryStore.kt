package com.matchmonitor.core.data.memory

import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MonitoringSessionRecord
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.PersianTextNormalizer
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.SessionStatus
import com.matchmonitor.core.model.TimeSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

private data class LiveSnapshot(
    val matches: Map<String, MatchRecord> = emptyMap(),
    val quarters: Map<String, MatchQuarterSummary> = emptyMap(),
    val scoringEvents: List<ScoringEventRecord> = emptyList(),
    val oddsHistory: List<OddsHistoryRecord> = emptyList(),
    val observations: List<ObservationRecord> = emptyList(),
    val sessions: List<MonitoringSessionRecord> = emptyList(),
    val chatMessages: List<ChatMessageRecord> = emptyList()
)

@Singleton
class LiveMemoryStore @Inject constructor() {
    private val mutex = Mutex()
    private val state = MutableStateFlow(LiveSnapshot())

    fun observeMatches(): Flow<List<MatchRecord>> = state
        .map { snapshot ->
            snapshot.matches.values.sortedWith(matchOrderComparator)
        }
        .distinctUntilChanged()

    fun observeQuarterSummaries(matchId: String): Flow<List<MatchQuarterSummary>> = state
        .map { snapshot ->
            snapshot.quarters.values
                .filter { it.matchId == matchId }
                .sortedBy { it.quarter.ordinal }
        }
        .distinctUntilChanged()

    fun observeScoringEvents(matchId: String?): Flow<List<ScoringEventRecord>> = state
        .map { snapshot ->
            val filtered = if (matchId == null) {
                snapshot.scoringEvents
            } else {
                snapshot.scoringEvents.filter { it.matchId == matchId }
            }
            filtered.sortedWith(scoringOrderComparator)
        }
        .distinctUntilChanged()

    fun observeOddsHistory(matchId: String?): Flow<List<OddsHistoryRecord>> = state
        .map { snapshot ->
            val filtered = if (matchId == null) {
                snapshot.oddsHistory
            } else {
                snapshot.oddsHistory.filter { it.matchId == matchId }
            }
            filtered.sortedWith(oddsOrderComparator)
        }
        .distinctUntilChanged()

    fun observeChatMessages(): Flow<List<ChatMessageRecord>> = state
        .map { snapshot ->
            snapshot.chatMessages.sortedWith(
                compareBy<ChatMessageRecord> { it.createdWallMs }.thenBy { it.createdMonoNs }
            )
        }
        .distinctUntilChanged()

    fun observeSessions(): Flow<List<MonitoringSessionRecord>> = state
        .map { snapshot ->
            snapshot.sessions.sortedByDescending { it.startedWallMs }
        }
        .distinctUntilChanged()

    fun observeActiveSession(): Flow<MonitoringSessionRecord?> = state
        .map { snapshot ->
            snapshot.sessions
                .filter { it.status == SessionStatus.ACTIVE }
                .maxByOrNull { it.startedWallMs }
        }
        .distinctUntilChanged()

    suspend fun startSession(
        targetPackages: Set<String>,
        now: TimeSnapshot
    ): MonitoringSessionRecord = mutex.withLock {
        val current = state.value
        val updatedSessions = current.sessions.map { session ->
            if (session.status == SessionStatus.ACTIVE || session.status == SessionStatus.PAUSED) {
                session.copy(
                    status = SessionStatus.STOPPED,
                    endedWallMs = session.endedWallMs ?: now.wallMs,
                    endedWallIso = session.endedWallIso ?: now.wallIso,
                    endedMonoNs = session.endedMonoNs ?: now.monoNs
                )
            } else {
                session
            }
        }
        val newSession = MonitoringSessionRecord(
            sessionId = UUID.randomUUID().toString(),
            retentionMode = RetentionMode.LIVE,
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
        state.value = current.copy(sessions = updatedSessions + newSession)
        newSession
    }

    suspend fun stopCapturePauseSession() = mutex.withLock {
        val current = state.value
        val updatedSessions = current.sessions.map { session ->
            if (session.status == SessionStatus.ACTIVE) {
                session.copy(status = SessionStatus.PAUSED)
            } else {
                session
            }
        }
        state.value = current.copy(sessions = updatedSessions)
    }

    suspend fun clearAll() = mutex.withLock {
        state.value = LiveSnapshot()
    }

    suspend fun deleteMatch(matchId: String) = mutex.withLock {
        val current = state.value
        val nextMatches = current.matches.toMutableMap().apply { remove(matchId) }
        state.value = current.copy(
            matches = nextMatches,
            quarters = current.quarters.filterValues { it.matchId != matchId },
            scoringEvents = current.scoringEvents.filterNot { it.matchId == matchId },
            oddsHistory = current.oddsHistory.filterNot { it.matchId == matchId },
            observations = current.observations.filterNot { it.matchId == matchId }
        )
    }

    suspend fun upsertMatch(match: MatchRecord, config: RetentionConfig) = mutex.withLock {
        val current = state.value
        val existingByKey = current.matches.values.firstOrNull {
            it.matchId == match.matchId || it.canonicalMatchKey == match.canonicalMatchKey
        }
        val resolvedMatch = if (existingByKey != null && existingByKey.matchId != match.matchId) {
            match.copy(matchId = existingByKey.matchId)
        } else {
            match
        }
        val nextMatches = current.matches.toMutableMap()
        nextMatches[resolvedMatch.matchId] = resolvedMatch

        var nextQuarters = current.quarters
        var nextScoring = current.scoringEvents
        var nextOdds = current.oddsHistory
        var nextObservations = current.observations

        val maxMatches = config.liveMaxMatches.coerceAtLeast(1)
        if (nextMatches.size > maxMatches) {
            val evictCount = nextMatches.size - maxMatches
            val toEvictIds = nextMatches.values
                .asSequence()
                .filter { it.matchId != resolvedMatch.matchId }
                .sortedWith(compareBy<MatchRecord> { it.lastObservedWallMs }.thenBy { it.startedWallMs })
                .take(evictCount)
                .map { it.matchId }
                .toSet()

            if (toEvictIds.isNotEmpty()) {
                toEvictIds.forEach { nextMatches.remove(it) }
                nextQuarters = nextQuarters.filterValues { it.matchId !in toEvictIds }
                nextScoring = nextScoring.filter { it.matchId !in toEvictIds }
                nextOdds = nextOdds.filter { it.matchId !in toEvictIds }
                nextObservations = nextObservations.filter { it.matchId == null || it.matchId !in toEvictIds }
            }
        }

        state.value = current.copy(
            matches = nextMatches,
            quarters = nextQuarters,
            scoringEvents = nextScoring,
            oddsHistory = nextOdds,
            observations = nextObservations
        )
    }

    suspend fun upsertQuarterSummary(summary: MatchQuarterSummary) = mutex.withLock {
        val current = state.value
        val nextQuarters = current.quarters.toMutableMap()
        nextQuarters[summary.id] = summary
        state.value = current.copy(quarters = nextQuarters)
    }

    suspend fun appendScoringEvent(event: ScoringEventRecord) = mutex.withLock {
        val current = state.value
        if (current.scoringEvents.any { it.eventId == event.eventId }) {
            return@withLock
        }
        state.value = current.copy(scoringEvents = current.scoringEvents + event)
    }

    suspend fun appendOddsIfChanged(record: OddsHistoryRecord): Boolean = mutex.withLock {
        val current = state.value
        val latest = current.oddsHistory
            .filter {
                it.matchId == record.matchId &&
                    it.quarter == record.quarter &&
                    it.marketName == record.marketName &&
                    it.selectionName == record.selectionName
            }
            .maxWithOrNull(oddsOrderComparator)

        if (!isOddsChanged(latest, record)) {
            return@withLock false
        }

        val resolvedRecord = if (latest == null) {
            record
        } else {
            record.copy(
                previousOddsRaw = record.previousOddsRaw ?: latest.oddsValueRaw,
                previousOddsNumeric = record.previousOddsNumeric ?: latest.oddsValueNumeric,
                sequenceIndex = maxOf(record.sequenceIndex, latest.sequenceIndex + 1)
            )
        }

        state.value = current.copy(oddsHistory = current.oddsHistory + resolvedRecord)
        true
    }

    suspend fun appendObservation(observation: ObservationRecord, config: RetentionConfig) = mutex.withLock {
        val current = state.value
        if (current.observations.any { it.observationId == observation.observationId }) {
            return@withLock
        }
        val combined = current.observations + observation
        val maxObs = config.liveMaxObservations.coerceAtLeast(1)
        val trimmed = if (combined.size > maxObs) {
            val dropCount = combined.size - maxObs
            val idsToDrop = combined
                .sortedWith(compareBy<ObservationRecord> { it.observedWallMs }.thenBy { it.observedMonoNs })
                .take(dropCount)
                .map { it.observationId }
                .toHashSet()
            combined.filterNot { it.observationId in idsToDrop }
        } else {
            combined
        }

        val updatedSessions = current.sessions.map { session ->
            if (session.sessionId == observation.sessionId) {
                session.copy(observedScreenCount = session.observedScreenCount + 1)
            } else {
                session
            }
        }

        state.value = current.copy(
            observations = trimmed,
            sessions = updatedSessions
        )
    }

    suspend fun appendChatMessage(message: ChatMessageRecord, config: RetentionConfig) = mutex.withLock {
        val current = state.value
        val withoutDuplicate = current.chatMessages.filterNot { it.messageId == message.messageId }
        val combined = withoutDuplicate + message
        val maxChat = config.liveMaxChatMessages.coerceAtLeast(1)
        val trimmed = if (combined.size > maxChat) {
            val dropCount = combined.size - maxChat
            val idsToDrop = combined
                .sortedWith(compareBy<ChatMessageRecord> { it.createdWallMs }.thenBy { it.createdMonoNs })
                .take(dropCount)
                .map { it.messageId }
                .toHashSet()
            combined.filterNot { it.messageId in idsToDrop }
        } else {
            combined
        }
        state.value = current.copy(chatMessages = trimmed)
    }

    suspend fun clearChatMessages() = mutex.withLock {
        state.value = state.value.copy(chatMessages = emptyList())
    }

    // Read operations (lock-free read of immutable snapshot)
    fun getAllMatches(): List<MatchRecord> =
        state.value.matches.values.sortedWith(matchOrderComparator)

    fun getOrderedMatchIds(scopeMatchIds: List<String>): List<String> {
        val matches = state.value.matches
        return if (scopeMatchIds.isEmpty()) {
            matches.values.sortedWith(matchOrderComparator).map { it.matchId }
        } else {
            val scopeSet = scopeMatchIds.toHashSet()
            matches.values
                .filter { it.matchId in scopeSet }
                .sortedWith(matchOrderComparator)
                .map { it.matchId }
        }
    }

    fun getMatchesByIds(matchIds: List<String>): List<MatchRecord> {
        if (matchIds.isEmpty()) return emptyList()
        val idSet = matchIds.toHashSet()
        return state.value.matches.values
            .filter { it.matchId in idSet }
            .sortedWith(matchOrderComparator)
    }

    fun getMatchesBatch(limit: Int, offset: Int): List<MatchRecord> {
        if (limit <= 0 || offset < 0) return emptyList()
        return state.value.matches.values
            .sortedWith(matchOrderComparator)
            .drop(offset)
            .take(limit)
    }

    fun getMatchById(matchId: String): MatchRecord? =
        state.value.matches[matchId]

    fun getQuarterSummaries(matchId: String): List<MatchQuarterSummary> =
        state.value.quarters.values
            .filter { it.matchId == matchId }
            .sortedBy { it.quarter.ordinal }

    fun getQuarterSummariesForMatches(matchIds: List<String>): Map<String, List<MatchQuarterSummary>> {
        if (matchIds.isEmpty()) return emptyMap()
        val idSet = matchIds.toHashSet()
        return state.value.quarters.values
            .filter { it.matchId in idSet }
            .sortedBy { it.quarter.ordinal }
            .groupBy { it.matchId }
    }

    fun getScoringEvents(matchId: String, quarter: QuarterSegment?): List<ScoringEventRecord> =
        state.value.scoringEvents
            .filter { it.matchId == matchId && (quarter == null || it.quarter == quarter) }
            .sortedWith(scoringOrderComparator)

    fun getScoringEventsForMatches(matchIds: List<String>): Map<String, List<ScoringEventRecord>> {
        if (matchIds.isEmpty()) return emptyMap()
        val idSet = matchIds.toHashSet()
        return state.value.scoringEvents
            .filter { it.matchId in idSet }
            .sortedWith(scoringOrderComparator)
            .groupBy { it.matchId }
    }

    fun getOddsHistory(matchId: String, quarter: QuarterSegment?): List<OddsHistoryRecord> =
        state.value.oddsHistory
            .filter { it.matchId == matchId && (quarter == null || it.quarter == quarter) }
            .sortedWith(oddsOrderComparator)

    fun getOddsHistoryForMatches(matchIds: List<String>): Map<String, List<OddsHistoryRecord>> {
        if (matchIds.isEmpty()) return emptyMap()
        val idSet = matchIds.toHashSet()
        return state.value.oddsHistory
            .filter { it.matchId in idSet }
            .sortedWith(oddsOrderComparator)
            .groupBy { it.matchId }
    }

    fun getLatestOddsForOption(
        matchId: String,
        quarter: QuarterSegment,
        marketName: String,
        selectionName: String
    ): OddsHistoryRecord? = state.value.oddsHistory
        .filter {
            it.matchId == matchId &&
                it.quarter == quarter &&
                it.marketName == marketName &&
                it.selectionName == selectionName
        }
        .maxWithOrNull(oddsOrderComparator)

    fun getObservations(matchId: String?, limit: Int): List<ObservationRecord> {
        if (limit <= 0) return emptyList()
        val filtered = if (matchId == null) {
            state.value.observations
        } else {
            state.value.observations.filter { it.matchId == matchId }
        }
        return filtered
            .sortedWith(compareByDescending<ObservationRecord> { it.observedWallMs }.thenByDescending { it.observedMonoNs })
            .take(limit)
    }

    fun getChatMessages(): List<ChatMessageRecord> =
        state.value.chatMessages.sortedWith(
            compareBy<ChatMessageRecord> { it.createdWallMs }.thenBy { it.createdMonoNs }
        )

    companion object {
        private val matchOrderComparator =
            compareBy<MatchRecord> { it.startedWallMs }.thenBy { it.matchId }

        private val scoringOrderComparator =
            compareBy<ScoringEventRecord> { it.sequenceIndex }
                .thenBy { it.observedWallMs }
                .thenBy { it.observedMonoNs }

        private val oddsOrderComparator =
            compareBy<OddsHistoryRecord> { it.sequenceIndex }
                .thenBy { it.observedWallMs }
                .thenBy { it.observedMonoNs }

        internal fun isOddsChanged(latest: OddsHistoryRecord?, incoming: OddsHistoryRecord): Boolean {
            if (latest == null) return true
            val newNum = incoming.oddsValueNumeric
            val prevNum = latest.oddsValueNumeric
            if (newNum != null && prevNum != null) {
                return abs(newNum - prevNum) > 1e-6
            }
            val newNorm = PersianTextNormalizer.normalizeForNumericParsing(incoming.oddsValueRaw).trim()
            val prevNorm = PersianTextNormalizer.normalizeForNumericParsing(latest.oddsValueRaw).trim()
            return newNorm != prevNorm
        }
    }
}
