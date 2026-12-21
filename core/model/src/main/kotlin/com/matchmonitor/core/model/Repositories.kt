package com.matchmonitor.core.model

import kotlinx.coroutines.flow.Flow

interface AnalyticsReadStore {
    fun observeMatches(): Flow<List<MatchRecord>>
    suspend fun getAllMatches(): List<MatchRecord>
    suspend fun getOrderedMatchIds(scopeMatchIds: List<String> = emptyList()): List<String>
    suspend fun getMatchesByIds(matchIds: List<String>): List<MatchRecord>
    suspend fun getMatchesBatch(limit: Int, offset: Int): List<MatchRecord>
    suspend fun getMatchById(matchId: String): MatchRecord?

    suspend fun getQuarterSummaries(matchId: String): List<MatchQuarterSummary>
    suspend fun getQuarterSummariesForMatches(matchIds: List<String>): Map<String, List<MatchQuarterSummary>>
    fun observeQuarterSummaries(matchId: String): Flow<List<MatchQuarterSummary>>

    suspend fun getScoringEvents(matchId: String, quarter: QuarterSegment? = null): List<ScoringEventRecord>
    suspend fun getScoringEventsForMatches(matchIds: List<String>): Map<String, List<ScoringEventRecord>>
    fun observeScoringEvents(matchId: String? = null): Flow<List<ScoringEventRecord>>

    suspend fun getOddsHistory(matchId: String, quarter: QuarterSegment? = null): List<OddsHistoryRecord>
    suspend fun getOddsHistoryForMatches(matchIds: List<String>): Map<String, List<OddsHistoryRecord>>
    fun observeOddsHistory(matchId: String? = null): Flow<List<OddsHistoryRecord>>
    suspend fun getLatestOddsForOption(
        matchId: String,
        quarter: QuarterSegment,
        marketName: String,
        selectionName: String
    ): OddsHistoryRecord?

    suspend fun getObservations(matchId: String? = null, limit: Int = 200): List<ObservationRecord>
    fun observeChatMessages(): Flow<List<ChatMessageRecord>>
    suspend fun getChatMessages(): List<ChatMessageRecord>
    fun observeSessions(): Flow<List<MonitoringSessionRecord>>
}

interface MatchRepository : AnalyticsReadStore {
    fun observeRetentionConfig(): Flow<RetentionConfig>
    suspend fun getRetentionConfig(): RetentionConfig
    suspend fun setRetentionMode(mode: RetentionMode)
    suspend fun updateRetentionConfig(config: RetentionConfig)

    suspend fun startSession(targetPackages: Set<String>): MonitoringSessionRecord
    suspend fun stopCapturePauseSession()
    suspend fun endSessionAndClearLiveMemory()
    suspend fun markInterruptedArchiveSessionsOnBoot()
    fun observeActiveSession(): Flow<MonitoringSessionRecord?>

    suspend fun upsertMatch(match: MatchRecord)
    suspend fun upsertQuarterSummary(summary: MatchQuarterSummary)
    suspend fun appendScoringEvent(event: ScoringEventRecord)
    suspend fun appendOddsIfChanged(record: OddsHistoryRecord): Boolean
    suspend fun appendObservation(observation: ObservationRecord)

    suspend fun appendChatMessage(message: ChatMessageRecord)
    suspend fun clearChatMessages()

    suspend fun purgeExpiredArchiveData(nowWallMs: Long): Int
    suspend fun deleteMatch(matchId: String) {}
    suspend fun deleteAllMonitoringData()
    suspend fun clearLiveMemory()
    suspend fun getDataEpoch(): Long = 0L
}

interface MonitoringConfigRepository {
    fun observeConfig(): Flow<MonitoringConfig>
    suspend fun getConfig(): MonitoringConfig
    suspend fun updateConfig(config: MonitoringConfig)
}

interface SecretStore {
    fun saveSecret(alias: String, secret: String)
    fun getSecret(alias: String): String?
    fun deleteSecret(alias: String)
    fun hasSecret(alias: String): Boolean
}

interface AiProviderConfigRepository {
    fun observeProviders(): Flow<List<AiProviderConfig>>
    suspend fun getProviders(): List<AiProviderConfig>
    suspend fun getDefaultActiveProvider(): AiProviderConfig?
    suspend fun upsertProvider(config: AiProviderConfig, plainApiKey: String?)
    suspend fun deleteProvider(id: String)
    suspend fun setDefaultProvider(id: String)
}

interface AiProviderAdapter {
    val providerType: AiProviderType
    suspend fun complete(
        config: AiProviderConfig,
        apiKey: String,
        request: AiCompletionRequest
    ): AiCompletionResult

    suspend fun testConnection(
        config: AiProviderConfig,
        apiKey: String
    ): ConnectionTestResult
}

interface ChatbotEngine {
    suspend fun ask(
        question: String,
        scopeMatchIds: List<String> = emptyList(),
        batchSize: Int = 15,
        onBatchProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): ChatbotAnswer
}

interface MonitoringStateController {
    fun observeStatus(): Flow<MonitoringStatusSnapshot>
    fun updateServiceRunning(running: Boolean)
    fun updateCapturing(capturing: Boolean)
    fun updateAccessibilityConnected(connected: Boolean)
    fun updateOcrConsentGranted(granted: Boolean)
    fun updateActiveMatch(match: MatchRecord?)
    fun updateLastExtractionError(error: String?)
}
