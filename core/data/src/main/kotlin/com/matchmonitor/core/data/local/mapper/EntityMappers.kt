package com.matchmonitor.core.data.local.mapper

import com.matchmonitor.core.data.local.entity.AiProviderConfigEntity
import com.matchmonitor.core.data.local.entity.ChatMessageEntity
import com.matchmonitor.core.data.local.entity.MatchEntity
import com.matchmonitor.core.data.local.entity.MatchQuarterEntity
import com.matchmonitor.core.data.local.entity.MonitoringSessionEntity
import com.matchmonitor.core.data.local.entity.ObservationEntity
import com.matchmonitor.core.data.local.entity.OddsHistoryEntity
import com.matchmonitor.core.data.local.entity.ScoringEventEntity
import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MonitoringSessionRecord
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.ScoringEventRecord

internal fun MatchEntity.toDomain(): MatchRecord = MatchRecord(
    matchId = matchId,
    canonicalMatchKey = canonicalMatchKey,
    sessionId = sessionId,
    packageName = packageName,
    title = title,
    homeTeamName = homeTeamName,
    awayTeamName = awayTeamName,
    status = status,
    currentQuarter = currentQuarter,
    homeScore = homeScore,
    awayScore = awayScore,
    sourceReportedDate = sourceReportedDate,
    sourceReportedClock = sourceReportedClock,
    startedWallMs = startedWallMs,
    startedWallIso = startedWallIso,
    startedMonoNs = startedMonoNs,
    lastObservedWallMs = lastObservedWallMs,
    lastObservedWallIso = lastObservedWallIso,
    lastObservedMonoNs = lastObservedMonoNs,
    endedWallMs = endedWallMs,
    endedWallIso = endedWallIso,
    endedMonoNs = endedMonoNs
)

internal fun MatchRecord.toEntity(): MatchEntity = MatchEntity(
    matchId = matchId,
    canonicalMatchKey = canonicalMatchKey,
    sessionId = sessionId,
    packageName = packageName,
    title = title,
    homeTeamName = homeTeamName,
    awayTeamName = awayTeamName,
    status = status,
    currentQuarter = currentQuarter,
    homeScore = homeScore,
    awayScore = awayScore,
    sourceReportedDate = sourceReportedDate,
    sourceReportedClock = sourceReportedClock,
    startedWallMs = startedWallMs,
    startedWallIso = startedWallIso,
    startedMonoNs = startedMonoNs,
    lastObservedWallMs = lastObservedWallMs,
    lastObservedWallIso = lastObservedWallIso,
    lastObservedMonoNs = lastObservedMonoNs,
    endedWallMs = endedWallMs,
    endedWallIso = endedWallIso,
    endedMonoNs = endedMonoNs
)

internal fun MatchQuarterEntity.toDomain(): MatchQuarterSummary = MatchQuarterSummary(
    id = id,
    matchId = matchId,
    quarter = quarter,
    homeQuarterScore = homeQuarterScore,
    awayQuarterScore = awayQuarterScore,
    startedWallMs = startedWallMs,
    startedWallIso = startedWallIso,
    startedMonoNs = startedMonoNs,
    lastObservedWallMs = lastObservedWallMs,
    lastObservedWallIso = lastObservedWallIso,
    lastObservedMonoNs = lastObservedMonoNs,
    endedWallMs = endedWallMs,
    endedWallIso = endedWallIso,
    endedMonoNs = endedMonoNs
)

internal fun MatchQuarterSummary.toEntity(): MatchQuarterEntity = MatchQuarterEntity(
    id = id,
    matchId = matchId,
    quarter = quarter,
    homeQuarterScore = homeQuarterScore,
    awayQuarterScore = awayQuarterScore,
    startedWallMs = startedWallMs,
    startedWallIso = startedWallIso,
    startedMonoNs = startedMonoNs,
    lastObservedWallMs = lastObservedWallMs,
    lastObservedWallIso = lastObservedWallIso,
    lastObservedMonoNs = lastObservedMonoNs,
    endedWallMs = endedWallMs,
    endedWallIso = endedWallIso,
    endedMonoNs = endedMonoNs
)

internal fun ScoringEventEntity.toDomain(): ScoringEventRecord = ScoringEventRecord(
    eventId = eventId,
    matchId = matchId,
    sessionId = sessionId,
    quarter = quarter,
    scoringTeamName = scoringTeamName,
    teamSide = teamSide,
    matchMinute = matchMinute,
    matchSecond = matchSecond,
    pointsScored = pointsScored,
    homeScoreAfter = homeScoreAfter,
    awayScoreAfter = awayScoreAfter,
    sequenceIndex = sequenceIndex,
    observedWallMs = observedWallMs,
    observedWallIso = observedWallIso,
    observedMonoNs = observedMonoNs,
    sourceReportedTime = sourceReportedTime,
    rawSourceText = rawSourceText
)

internal fun ScoringEventRecord.toEntity(): ScoringEventEntity = ScoringEventEntity(
    eventId = eventId,
    matchId = matchId,
    sessionId = sessionId,
    quarter = quarter,
    scoringTeamName = scoringTeamName,
    teamSide = teamSide,
    matchMinute = matchMinute,
    matchSecond = matchSecond,
    pointsScored = pointsScored,
    homeScoreAfter = homeScoreAfter,
    awayScoreAfter = awayScoreAfter,
    sequenceIndex = sequenceIndex,
    observedWallMs = observedWallMs,
    observedWallIso = observedWallIso,
    observedMonoNs = observedMonoNs,
    sourceReportedTime = sourceReportedTime,
    rawSourceText = rawSourceText
)

internal fun OddsHistoryEntity.toDomain(): OddsHistoryRecord = OddsHistoryRecord(
    oddsId = oddsId,
    matchId = matchId,
    sessionId = sessionId,
    quarter = quarter,
    marketName = marketName,
    selectionName = selectionName,
    oddsValueRaw = oddsValueRaw,
    oddsValueNumeric = oddsValueNumeric,
    previousOddsRaw = previousOddsRaw,
    previousOddsNumeric = previousOddsNumeric,
    newOddsRaw = newOddsRaw,
    newOddsNumeric = newOddsNumeric,
    sequenceIndex = sequenceIndex,
    observedWallMs = observedWallMs,
    observedWallIso = observedWallIso,
    observedMonoNs = observedMonoNs,
    sourceReportedTime = sourceReportedTime
)

internal fun OddsHistoryRecord.toEntity(): OddsHistoryEntity = OddsHistoryEntity(
    oddsId = oddsId,
    matchId = matchId,
    sessionId = sessionId,
    quarter = quarter,
    marketName = marketName,
    selectionName = selectionName,
    oddsValueRaw = oddsValueRaw,
    oddsValueNumeric = oddsValueNumeric,
    previousOddsRaw = previousOddsRaw,
    previousOddsNumeric = previousOddsNumeric,
    newOddsRaw = newOddsRaw,
    newOddsNumeric = newOddsNumeric,
    sequenceIndex = sequenceIndex,
    observedWallMs = observedWallMs,
    observedWallIso = observedWallIso,
    observedMonoNs = observedMonoNs,
    sourceReportedTime = sourceReportedTime
)

internal fun ObservationEntity.toDomain(): ObservationRecord = ObservationRecord(
    observationId = observationId,
    sessionId = sessionId,
    matchId = matchId,
    quarter = quarter,
    sourceMethod = sourceMethod,
    packageName = packageName,
    rawText = rawText,
    labeledPairs = labeledPairs,
    observedWallMs = observedWallMs,
    observedWallIso = observedWallIso,
    observedMonoNs = observedMonoNs,
    sourceReportedTime = sourceReportedTime
)

internal fun ObservationRecord.toEntity(): ObservationEntity = ObservationEntity(
    observationId = observationId,
    sessionId = sessionId,
    matchId = matchId,
    quarter = quarter,
    sourceMethod = sourceMethod,
    packageName = packageName,
    rawText = rawText,
    labeledPairs = labeledPairs,
    observedWallMs = observedWallMs,
    observedWallIso = observedWallIso,
    observedMonoNs = observedMonoNs,
    sourceReportedTime = sourceReportedTime
)

internal fun MonitoringSessionEntity.toDomain(): MonitoringSessionRecord = MonitoringSessionRecord(
    sessionId = sessionId,
    retentionMode = retentionMode,
    targetPackages = targetPackages,
    status = status,
    startedWallMs = startedWallMs,
    startedWallIso = startedWallIso,
    startedMonoNs = startedMonoNs,
    endedWallMs = endedWallMs,
    endedWallIso = endedWallIso,
    endedMonoNs = endedMonoNs,
    observedScreenCount = observedScreenCount
)

internal fun MonitoringSessionRecord.toEntity(): MonitoringSessionEntity = MonitoringSessionEntity(
    sessionId = sessionId,
    retentionMode = retentionMode,
    targetPackages = targetPackages,
    status = status,
    startedWallMs = startedWallMs,
    startedWallIso = startedWallIso,
    startedMonoNs = startedMonoNs,
    endedWallMs = endedWallMs,
    endedWallIso = endedWallIso,
    endedMonoNs = endedMonoNs,
    observedScreenCount = observedScreenCount
)

internal fun ChatMessageEntity.toDomain(): ChatMessageRecord = ChatMessageRecord(
    messageId = messageId,
    sessionId = sessionId,
    scopeMatchIds = scopeMatchIds,
    role = role,
    content = content,
    providerUsed = providerUsed,
    batchCount = batchCount,
    createdWallMs = createdWallMs,
    createdWallIso = createdWallIso,
    createdMonoNs = createdMonoNs
)

internal fun ChatMessageRecord.toEntity(): ChatMessageEntity = ChatMessageEntity(
    messageId = messageId,
    sessionId = sessionId,
    scopeMatchIds = scopeMatchIds,
    role = role,
    content = content,
    providerUsed = providerUsed,
    batchCount = batchCount,
    createdWallMs = createdWallMs,
    createdWallIso = createdWallIso,
    createdMonoNs = createdMonoNs
)

internal fun AiProviderConfigEntity.toDomain(): AiProviderConfig = AiProviderConfig(
    id = id,
    providerType = providerType,
    displayName = displayName,
    baseUrl = baseUrl,
    modelId = modelId,
    endpointPath = endpointPath,
    authHeaderName = authHeaderName,
    authScheme = authScheme,
    customHeaders = customHeaders,
    temperature = temperature,
    maxTokens = maxTokens,
    timeoutSeconds = timeoutSeconds,
    isEnabled = isEnabled,
    isDefault = isDefault,
    apiKeyAlias = apiKeyAlias
)

internal fun AiProviderConfig.toEntity(): AiProviderConfigEntity = AiProviderConfigEntity(
    id = id,
    providerType = providerType,
    displayName = displayName,
    baseUrl = baseUrl,
    modelId = modelId,
    endpointPath = endpointPath,
    authHeaderName = authHeaderName,
    authScheme = authScheme,
    customHeaders = customHeaders,
    temperature = temperature,
    maxTokens = maxTokens,
    timeoutSeconds = timeoutSeconds,
    isEnabled = isEnabled,
    isDefault = isDefault,
    apiKeyAlias = apiKeyAlias
)
