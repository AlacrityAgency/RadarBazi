package com.matchmonitor.core.extraction

import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.IsoTimeFormatter
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.MonitoringConfigRepository
import com.matchmonitor.core.model.MonitoringSessionRecord
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.MonitoringStatusSnapshot
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.SessionStatus
import com.matchmonitor.core.model.TimeSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.util.UUID

class TestMonitoringStateController : MonitoringStateController {
    private val state = MutableStateFlow(MonitoringStatusSnapshot())

    override fun observeStatus(): Flow<MonitoringStatusSnapshot> = state.asStateFlow()

    override fun updateServiceRunning(running: Boolean) {
        state.update { it.copy(isServiceRunning = running) }
    }

    override fun updateCapturing(capturing: Boolean) {
        state.update { it.copy(isCapturing = capturing) }
    }

    override fun updateAccessibilityConnected(connected: Boolean) {
        state.update { it.copy(isAccessibilityConnected = connected) }
    }

    override fun updateOcrConsentGranted(granted: Boolean) {
        state.update { it.copy(isOcrConsentGranted = granted) }
    }

    override fun updateActiveMatch(match: MatchRecord?) {
        state.update {
            it.copy(
                activeMatch = match,
                lastObservedWallMs = match?.lastObservedWallMs ?: it.lastObservedWallMs
            )
        }
    }

    override fun updateLastExtractionError(error: String?) {
        state.update { it.copy(lastExtractionError = error) }
    }
}

class FakeClockProvider(
    private var currentWallMs: Long = 1_766_000_000_000L,
    private var currentMonoNs: Long = 5_000_000_000L
) : ClockProvider {

    fun advanceByMs(deltaMs: Long): TimeSnapshot {
        currentWallMs += deltaMs
        currentMonoNs += deltaMs * 1_000_000L
        return now()
    }

    override fun now(): TimeSnapshot = TimeSnapshot(
        wallMs = currentWallMs,
        wallIso = IsoTimeFormatter.formatUtcMs(currentWallMs),
        monoNs = currentMonoNs
    )
}

class FakeMonitoringConfigRepository(
    initial: MonitoringConfig = MonitoringConfig()
) : MonitoringConfigRepository {
    private val flow = MutableStateFlow(initial)
    override fun observeConfig(): Flow<MonitoringConfig> = flow
    override suspend fun getConfig(): MonitoringConfig = flow.value
    override suspend fun updateConfig(config: MonitoringConfig) {
        flow.value = config
    }
}

class FakeMatchRepository(
    private val clockProvider: ClockProvider = FakeClockProvider()
) : MatchRepository {

    private val retentionConfig = MutableStateFlow(RetentionConfig())
    private val matchesFlow = MutableStateFlow<LinkedHashMap<String, MatchRecord>>(linkedMapOf())
    private val quartersFlow = MutableStateFlow<LinkedHashMap<String, MatchQuarterSummary>>(linkedMapOf())
    private val scoringFlow = MutableStateFlow<List<ScoringEventRecord>>(emptyList())
    private val oddsFlow = MutableStateFlow<List<OddsHistoryRecord>>(emptyList())
    private val observationsFlow = MutableStateFlow<List<ObservationRecord>>(emptyList())
    private val chatFlow = MutableStateFlow<List<ChatMessageRecord>>(emptyList())
    private val sessionsFlow = MutableStateFlow<List<MonitoringSessionRecord>>(emptyList())
    private val activeSessionFlow = MutableStateFlow<MonitoringSessionRecord?>(null)

    var markInterruptedBootCalls: Int = 0
        private set

    private var dataEpoch: Long = 0L

    override suspend fun getDataEpoch(): Long = dataEpoch

    override fun observeRetentionConfig(): Flow<RetentionConfig> = retentionConfig
    override suspend fun getRetentionConfig(): RetentionConfig = retentionConfig.value
    override suspend fun setRetentionMode(mode: RetentionMode) {
        if (retentionConfig.value.mode != mode) {
            dataEpoch += 1L
        }
        retentionConfig.value = retentionConfig.value.copy(mode = mode)
    }
    override suspend fun updateRetentionConfig(config: RetentionConfig) {
        if (retentionConfig.value.mode != config.mode) {
            dataEpoch += 1L
        }
        retentionConfig.value = config
    }

    override suspend fun startSession(targetPackages: Set<String>): MonitoringSessionRecord {
        val now = clockProvider.now()
        val session = MonitoringSessionRecord(
            sessionId = UUID.randomUUID().toString(),
            retentionMode = retentionConfig.value.mode,
            targetPackages = targetPackages.toList(),
            status = SessionStatus.ACTIVE,
            startedWallMs = now.wallMs,
            startedWallIso = now.wallIso,
            startedMonoNs = now.monoNs
        )
        activeSessionFlow.value = session
        sessionsFlow.value = sessionsFlow.value + session
        return session
    }

    override suspend fun stopCapturePauseSession() {
        val active = activeSessionFlow.value ?: return
        val now = clockProvider.now()
        val paused = active.copy(
            status = SessionStatus.PAUSED,
            endedWallMs = now.wallMs,
            endedWallIso = now.wallIso,
            endedMonoNs = now.monoNs
        )
        activeSessionFlow.value = null
        sessionsFlow.value = sessionsFlow.value.map { if (it.sessionId == paused.sessionId) paused else it }
    }

    override suspend fun endSessionAndClearLiveMemory() {
        stopCapturePauseSession()
        if (retentionConfig.value.mode == RetentionMode.LIVE) {
            clearLiveMemory()
        }
    }

    override suspend fun markInterruptedArchiveSessionsOnBoot() {
        markInterruptedBootCalls += 1
    }

    override fun observeActiveSession(): Flow<MonitoringSessionRecord?> = activeSessionFlow

    override suspend fun upsertMatch(match: MatchRecord) {
        val updated = LinkedHashMap(matchesFlow.value)
        updated[match.matchId] = match
        matchesFlow.value = updated
    }

    override suspend fun upsertQuarterSummary(summary: MatchQuarterSummary) {
        val updated = LinkedHashMap(quartersFlow.value)
        updated[summary.id] = summary
        quartersFlow.value = updated
    }

    override suspend fun appendScoringEvent(event: ScoringEventRecord) {
        scoringFlow.value = scoringFlow.value + event
    }

    override suspend fun appendOddsIfChanged(record: OddsHistoryRecord): Boolean {
        val latest = getLatestOddsForOption(
            record.matchId,
            record.quarter,
            record.marketName,
            record.selectionName
        )
        if (latest != null && latest.oddsValueRaw == record.oddsValueRaw &&
            latest.oddsValueNumeric == record.oddsValueNumeric
        ) {
            return false
        }
        oddsFlow.value = oddsFlow.value + record
        return true
    }

    override suspend fun appendObservation(observation: ObservationRecord) {
        observationsFlow.value = observationsFlow.value + observation
    }

    override suspend fun appendChatMessage(message: ChatMessageRecord) {
        chatFlow.value = chatFlow.value + message
    }

    override suspend fun clearChatMessages() {
        chatFlow.value = emptyList()
    }

    override suspend fun purgeExpiredArchiveData(nowWallMs: Long): Int = 0

    override suspend fun deleteAllMonitoringData() {
        clearLiveMemory()
    }

    override suspend fun clearLiveMemory() {
        dataEpoch += 1L
        matchesFlow.value = linkedMapOf()
        quartersFlow.value = linkedMapOf()
        scoringFlow.value = emptyList()
        oddsFlow.value = emptyList()
        observationsFlow.value = emptyList()
        chatFlow.value = emptyList()
        sessionsFlow.value = emptyList()
        activeSessionFlow.value = null
    }

    override fun observeMatches(): Flow<List<MatchRecord>> =
        matchesFlow.map { it.values.toList() }

    override suspend fun getAllMatches(): List<MatchRecord> =
        matchesFlow.value.values.toList()

    override suspend fun getOrderedMatchIds(scopeMatchIds: List<String>): List<String> {
        val all = matchesFlow.value.values
            .sortedWith(compareBy<MatchRecord> { it.startedWallMs }.thenBy { it.matchId })
        return if (scopeMatchIds.isEmpty()) {
            all.map { it.matchId }
        } else {
            val scope = scopeMatchIds.toSet()
            all.filter { it.matchId in scope }.map { it.matchId }
        }
    }

    override suspend fun getMatchesByIds(matchIds: List<String>): List<MatchRecord> {
        val map = matchesFlow.value
        return matchIds.mapNotNull { map[it] }
    }

    override suspend fun getMatchesBatch(limit: Int, offset: Int): List<MatchRecord> =
        matchesFlow.value.values.drop(offset).take(limit)

    override suspend fun getMatchById(matchId: String): MatchRecord? =
        matchesFlow.value[matchId]

    override suspend fun getQuarterSummaries(matchId: String): List<MatchQuarterSummary> =
        quartersFlow.value.values.filter { it.matchId == matchId }

    override suspend fun getQuarterSummariesForMatches(matchIds: List<String>): Map<String, List<MatchQuarterSummary>> {
        val set = matchIds.toSet()
        return quartersFlow.value.values.filter { it.matchId in set }.groupBy { it.matchId }
    }

    override fun observeQuarterSummaries(matchId: String): Flow<List<MatchQuarterSummary>> =
        quartersFlow.map { map -> map.values.filter { it.matchId == matchId } }

    override suspend fun getScoringEvents(matchId: String, quarter: QuarterSegment?): List<ScoringEventRecord> =
        scoringFlow.value.filter { it.matchId == matchId && (quarter == null || it.quarter == quarter) }

    override suspend fun getScoringEventsForMatches(matchIds: List<String>): Map<String, List<ScoringEventRecord>> {
        val set = matchIds.toSet()
        return scoringFlow.value.filter { it.matchId in set }.groupBy { it.matchId }
    }

    override fun observeScoringEvents(matchId: String?): Flow<List<ScoringEventRecord>> =
        scoringFlow.map { list -> if (matchId == null) list else list.filter { it.matchId == matchId } }

    override suspend fun getOddsHistory(matchId: String, quarter: QuarterSegment?): List<OddsHistoryRecord> =
        oddsFlow.value.filter { it.matchId == matchId && (quarter == null || it.quarter == quarter) }

    override suspend fun getOddsHistoryForMatches(matchIds: List<String>): Map<String, List<OddsHistoryRecord>> {
        val set = matchIds.toSet()
        return oddsFlow.value.filter { it.matchId in set }.groupBy { it.matchId }
    }

    override fun observeOddsHistory(matchId: String?): Flow<List<OddsHistoryRecord>> =
        oddsFlow.map { list -> if (matchId == null) list else list.filter { it.matchId == matchId } }

    override suspend fun getLatestOddsForOption(
        matchId: String,
        quarter: QuarterSegment,
        marketName: String,
        selectionName: String
    ): OddsHistoryRecord? =
        oddsFlow.value.lastOrNull {
            it.matchId == matchId &&
                it.quarter == quarter &&
                it.marketName == marketName &&
                it.selectionName == selectionName
        }

    override suspend fun getObservations(matchId: String?, limit: Int): List<ObservationRecord> {
        val filtered = if (matchId == null) observationsFlow.value else observationsFlow.value.filter { it.matchId == matchId }
        return filtered.takeLast(limit)
    }

    override fun observeChatMessages(): Flow<List<ChatMessageRecord>> = chatFlow
    override suspend fun getChatMessages(): List<ChatMessageRecord> = chatFlow.value
    override fun observeSessions(): Flow<List<MonitoringSessionRecord>> = sessionsFlow
}

fun newTestStateController(): TestMonitoringStateController = TestMonitoringStateController()
