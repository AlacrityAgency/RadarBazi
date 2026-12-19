package com.matchmonitor.core.model

import kotlinx.serialization.Serializable

@Serializable
data class MatchRecord(
    val matchId: String,
    val canonicalMatchKey: String,
    val sessionId: String,
    val packageName: String,
    val title: String,
    val homeTeamName: String,
    val awayTeamName: String,
    val status: MatchStatus = MatchStatus.UNKNOWN,
    val currentQuarter: QuarterSegment = QuarterSegment.UNKNOWN,
    val homeScore: Int? = null,
    val awayScore: Int? = null,
    val sourceReportedDate: String? = null,
    val sourceReportedClock: String? = null,
    val startedWallMs: Long,
    val startedWallIso: String,
    val startedMonoNs: Long,
    val lastObservedWallMs: Long,
    val lastObservedWallIso: String,
    val lastObservedMonoNs: Long,
    val endedWallMs: Long? = null,
    val endedWallIso: String? = null,
    val endedMonoNs: Long? = null
)

@Serializable
data class MatchQuarterSummary(
    val id: String,
    val matchId: String,
    val quarter: QuarterSegment,
    val homeQuarterScore: Int? = null,
    val awayQuarterScore: Int? = null,
    val startedWallMs: Long,
    val startedWallIso: String,
    val startedMonoNs: Long,
    val lastObservedWallMs: Long,
    val lastObservedWallIso: String,
    val lastObservedMonoNs: Long,
    val endedWallMs: Long? = null,
    val endedWallIso: String? = null,
    val endedMonoNs: Long? = null
) {
    companion object {
        fun idFor(matchId: String, quarter: QuarterSegment): String = "${matchId}_${quarter.name}"
    }
}

@Serializable
data class ScoringEventRecord(
    val eventId: String,
    val matchId: String,
    val sessionId: String,
    val quarter: QuarterSegment,
    val scoringTeamName: String,
    val teamSide: TeamSide,
    val matchMinute: Int? = null,
    val matchSecond: Int? = null,
    val pointsScored: Int? = null,
    val homeScoreAfter: Int? = null,
    val awayScoreAfter: Int? = null,
    val sequenceIndex: Int,
    val observedWallMs: Long,
    val observedWallIso: String,
    val observedMonoNs: Long,
    val sourceReportedTime: String? = null,
    val rawSourceText: String
)

@Serializable
data class OddsHistoryRecord(
    val oddsId: String,
    val matchId: String,
    val sessionId: String,
    val quarter: QuarterSegment,
    val marketName: String,
    val selectionName: String,
    val oddsValueRaw: String,
    val oddsValueNumeric: Double? = null,
    val previousOddsRaw: String? = null,
    val previousOddsNumeric: Double? = null,
    val newOddsRaw: String,
    val newOddsNumeric: Double? = null,
    val sequenceIndex: Int,
    val observedWallMs: Long,
    val observedWallIso: String,
    val observedMonoNs: Long,
    val sourceReportedTime: String? = null
)

@Serializable
data class LabeledPair(
    val label: String,
    val value: String,
    val relationType: String
)

@Serializable
data class ObservationRecord(
    val observationId: String,
    val sessionId: String,
    val matchId: String? = null,
    val quarter: QuarterSegment,
    val sourceMethod: ObservationSource,
    val packageName: String,
    val rawText: String,
    val labeledPairs: List<LabeledPair> = emptyList(),
    val observedWallMs: Long,
    val observedWallIso: String,
    val observedMonoNs: Long,
    val sourceReportedTime: String? = null
)

@Serializable
data class MonitoringSessionRecord(
    val sessionId: String,
    val retentionMode: RetentionMode,
    val targetPackages: List<String>,
    val status: SessionStatus,
    val startedWallMs: Long,
    val startedWallIso: String,
    val startedMonoNs: Long,
    val endedWallMs: Long? = null,
    val endedWallIso: String? = null,
    val endedMonoNs: Long? = null,
    val observedScreenCount: Int = 0
)

@Serializable
data class ChatMessageRecord(
    val messageId: String,
    val sessionId: String? = null,
    val scopeMatchIds: List<String> = emptyList(),
    val role: ChatRole,
    val content: String,
    val providerUsed: String? = null,
    val batchCount: Int = 0,
    val createdWallMs: Long,
    val createdWallIso: String,
    val createdMonoNs: Long
)
