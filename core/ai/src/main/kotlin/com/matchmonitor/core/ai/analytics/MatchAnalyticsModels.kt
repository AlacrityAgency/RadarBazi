package com.matchmonitor.core.ai.analytics

import com.matchmonitor.core.model.IntervalPrecision
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.TeamSide
import kotlinx.serialization.Serializable

@Serializable
enum class CorrelationDirection {
    BEFORE_SCORE,
    AT_SCORE,
    AFTER_SCORE
}

@Serializable
data class ScorerSummary(
    val matchId: String,
    val matchTitle: String,
    val eventId: String,
    val quarter: QuarterSegment,
    val scoringTeamName: String,
    val teamSide: TeamSide,
    val pointsScored: Int?,
    val matchMinute: Int?,
    val matchSecond: Int?,
    val observedWallMs: Long,
    val observedWallIso: String,
    val observedMonoNs: Long,
    val sessionId: String
)

@Serializable
data class InterScoreInterval(
    val earlierEventId: String,
    val laterEventId: String,
    val earlierTeam: String,
    val laterTeam: String,
    val durationMs: Long?,
    val precision: IntervalPrecision,
    val displayDuration: String,
    val matchClockDeltaMs: Long?,
    val matchClockDisplay: String
)

@Serializable
data class QuarterTrendSummary(
    val quarter: QuarterSegment,
    val homeEventPoints: Int,
    val awayEventPoints: Int,
    val unknownSideEventPoints: Int,
    val totalKnownEventPoints: Int,
    val eventCount: Int,
    val unknownPointsEventCount: Int,
    val explicitHomeQuarterScore: Int?,
    val explicitAwayQuarterScore: Int?
)

@Serializable
data class PointsBreakdown(
    val twoPointCount: Int = 0,
    val threePointCount: Int = 0,
    val otherPointsCount: Int = 0,
    val unknownPointsCount: Int = 0,
    val homeTwoPointCount: Int = 0,
    val homeThreePointCount: Int = 0,
    val awayTwoPointCount: Int = 0,
    val awayThreePointCount: Int = 0
)

@Serializable
data class OddsChangeAnalytics(
    val odds: OddsHistoryRecord,
    val previousNumeric: Double?,
    val newNumeric: Double?,
    val numericDelta: Double?,
    val intervalSincePrevSameOptionMs: Long?,
    val intervalSincePrevSameOptionPrecision: IntervalPrecision,
    val intervalSincePrevAnyOddsMs: Long?,
    val intervalSincePrevAnyOddsPrecision: IntervalPrecision
)

@Serializable
data class OddsCorrelationMatch(
    val odds: OddsHistoryRecord,
    val direction: CorrelationDirection,
    val deltaMs: Long,
    val precision: IntervalPrecision,
    val numericDelta: Double?
)

@Serializable
data class ScoringOddsCorrelation(
    val scoringEvent: ScoringEventRecord,
    val correlatedOdds: List<OddsCorrelationMatch>
)

@Serializable
data class MatchAnalyticsReport(
    val match: MatchRecord,
    val quarterSummaries: List<MatchQuarterSummary>,
    val eventsByObservationOrder: List<ScoringEventRecord>,
    val eventsByMatchClockOrder: List<ScoringEventRecord>,
    val earliestScorer: ScorerSummary?,
    val latestScorer: ScorerSummary?,
    val earliestScorerByMatchClock: ScorerSummary?,
    val latestScorerByMatchClock: ScorerSummary?,
    val interScoreIntervals: List<InterScoreInterval>,
    val quarterTrends: List<QuarterTrendSummary>,
    val pointsBreakdown: PointsBreakdown,
    val chronologicalOddsChanges: List<OddsChangeAnalytics>,
    val scoringOddsCorrelations: List<ScoringOddsCorrelation>
)

@Serializable
data class OddsSwingSummary(
    val matchId: String,
    val matchTitle: String,
    val quarter: QuarterSegment,
    val marketName: String,
    val selectionName: String,
    val previousRaw: String?,
    val newRaw: String,
    val numericDelta: Double,
    val observedWallIso: String
)

@Serializable
data class GlobalAnalyticsRollup(
    val matchCount: Int,
    val totalScoringEvents: Int,
    val totalOddsChanges: Int,
    val totalCorrelatedPairs: Int,
    val pointsBreakdown: PointsBreakdown,
    val quarterTotals: List<QuarterTrendSummary>,
    val globalEarliestScorer: ScorerSummary?,
    val globalLatestScorer: ScorerSummary?,
    val topOddsSwings: List<OddsSwingSummary>,
    val matchesWithUnknownPointsCount: Int,
    val matchesWithMissingClockCount: Int
)

@Serializable
data class ScopeAnalyticsResult(
    val reports: List<MatchAnalyticsReport>,
    val globalRollup: GlobalAnalyticsRollup
)
