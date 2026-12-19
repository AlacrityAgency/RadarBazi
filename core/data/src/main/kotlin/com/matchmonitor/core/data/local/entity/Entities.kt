package com.matchmonitor.core.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.ChatRole
import com.matchmonitor.core.model.LabeledPair
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.SessionStatus
import com.matchmonitor.core.model.TeamSide

@Entity(
    tableName = "matches",
    indices = [
        Index(value = ["canonical_match_key"], unique = true),
        Index(value = ["session_id"]),
        Index(value = ["status"]),
        Index(value = ["last_observed_wall_ms"])
    ]
)
data class MatchEntity(
    @PrimaryKey
    @ColumnInfo(name = "match_id")
    val matchId: String,
    @ColumnInfo(name = "canonical_match_key")
    val canonicalMatchKey: String,
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "package_name")
    val packageName: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "home_team_name")
    val homeTeamName: String,
    @ColumnInfo(name = "away_team_name")
    val awayTeamName: String,
    @ColumnInfo(name = "status")
    val status: MatchStatus,
    @ColumnInfo(name = "current_quarter")
    val currentQuarter: QuarterSegment,
    @ColumnInfo(name = "home_score")
    val homeScore: Int?,
    @ColumnInfo(name = "away_score")
    val awayScore: Int?,
    @ColumnInfo(name = "source_reported_date")
    val sourceReportedDate: String?,
    @ColumnInfo(name = "source_reported_clock")
    val sourceReportedClock: String?,
    @ColumnInfo(name = "started_wall_ms")
    val startedWallMs: Long,
    @ColumnInfo(name = "started_wall_iso")
    val startedWallIso: String,
    @ColumnInfo(name = "started_mono_ns")
    val startedMonoNs: Long,
    @ColumnInfo(name = "last_observed_wall_ms")
    val lastObservedWallMs: Long,
    @ColumnInfo(name = "last_observed_wall_iso")
    val lastObservedWallIso: String,
    @ColumnInfo(name = "last_observed_mono_ns")
    val lastObservedMonoNs: Long,
    @ColumnInfo(name = "ended_wall_ms")
    val endedWallMs: Long?,
    @ColumnInfo(name = "ended_wall_iso")
    val endedWallIso: String?,
    @ColumnInfo(name = "ended_mono_ns")
    val endedMonoNs: Long?
)

@Entity(
    tableName = "match_quarters",
    foreignKeys = [
        ForeignKey(
            entity = MatchEntity::class,
            parentColumns = ["match_id"],
            childColumns = ["match_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["match_id", "quarter"], unique = true)
    ]
)
data class MatchQuarterEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "match_id")
    val matchId: String,
    @ColumnInfo(name = "quarter")
    val quarter: QuarterSegment,
    @ColumnInfo(name = "home_quarter_score")
    val homeQuarterScore: Int?,
    @ColumnInfo(name = "away_quarter_score")
    val awayQuarterScore: Int?,
    @ColumnInfo(name = "started_wall_ms")
    val startedWallMs: Long,
    @ColumnInfo(name = "started_wall_iso")
    val startedWallIso: String,
    @ColumnInfo(name = "started_mono_ns")
    val startedMonoNs: Long,
    @ColumnInfo(name = "last_observed_wall_ms")
    val lastObservedWallMs: Long,
    @ColumnInfo(name = "last_observed_wall_iso")
    val lastObservedWallIso: String,
    @ColumnInfo(name = "last_observed_mono_ns")
    val lastObservedMonoNs: Long,
    @ColumnInfo(name = "ended_wall_ms")
    val endedWallMs: Long?,
    @ColumnInfo(name = "ended_wall_iso")
    val endedWallIso: String?,
    @ColumnInfo(name = "ended_mono_ns")
    val endedMonoNs: Long?
)

@Entity(
    tableName = "scoring_events",
    foreignKeys = [
        ForeignKey(
            entity = MatchEntity::class,
            parentColumns = ["match_id"],
            childColumns = ["match_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["match_id", "quarter", "sequence_index"]),
        Index(value = ["session_id"]),
        Index(value = ["observed_mono_ns"])
    ]
)
data class ScoringEventEntity(
    @PrimaryKey
    @ColumnInfo(name = "event_id")
    val eventId: String,
    @ColumnInfo(name = "match_id")
    val matchId: String,
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "quarter")
    val quarter: QuarterSegment,
    @ColumnInfo(name = "scoring_team_name")
    val scoringTeamName: String,
    @ColumnInfo(name = "team_side")
    val teamSide: TeamSide,
    @ColumnInfo(name = "match_minute")
    val matchMinute: Int?,
    @ColumnInfo(name = "match_second")
    val matchSecond: Int?,
    @ColumnInfo(name = "points_scored")
    val pointsScored: Int?,
    @ColumnInfo(name = "home_score_after")
    val homeScoreAfter: Int?,
    @ColumnInfo(name = "away_score_after")
    val awayScoreAfter: Int?,
    @ColumnInfo(name = "sequence_index")
    val sequenceIndex: Int,
    @ColumnInfo(name = "observed_wall_ms")
    val observedWallMs: Long,
    @ColumnInfo(name = "observed_wall_iso")
    val observedWallIso: String,
    @ColumnInfo(name = "observed_mono_ns")
    val observedMonoNs: Long,
    @ColumnInfo(name = "source_reported_time")
    val sourceReportedTime: String?,
    @ColumnInfo(name = "raw_source_text")
    val rawSourceText: String
)

@Entity(
    tableName = "odds_history",
    foreignKeys = [
        ForeignKey(
            entity = MatchEntity::class,
            parentColumns = ["match_id"],
            childColumns = ["match_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["match_id", "quarter", "market_name", "selection_name", "sequence_index"]),
        Index(value = ["session_id"]),
        Index(value = ["observed_mono_ns"])
    ]
)
data class OddsHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "odds_id")
    val oddsId: String,
    @ColumnInfo(name = "match_id")
    val matchId: String,
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "quarter")
    val quarter: QuarterSegment,
    @ColumnInfo(name = "market_name")
    val marketName: String,
    @ColumnInfo(name = "selection_name")
    val selectionName: String,
    @ColumnInfo(name = "odds_value_raw")
    val oddsValueRaw: String,
    @ColumnInfo(name = "odds_value_numeric")
    val oddsValueNumeric: Double?,
    @ColumnInfo(name = "previous_odds_raw")
    val previousOddsRaw: String?,
    @ColumnInfo(name = "previous_odds_numeric")
    val previousOddsNumeric: Double?,
    @ColumnInfo(name = "new_odds_raw")
    val newOddsRaw: String,
    @ColumnInfo(name = "new_odds_numeric")
    val newOddsNumeric: Double?,
    @ColumnInfo(name = "sequence_index")
    val sequenceIndex: Int,
    @ColumnInfo(name = "observed_wall_ms")
    val observedWallMs: Long,
    @ColumnInfo(name = "observed_wall_iso")
    val observedWallIso: String,
    @ColumnInfo(name = "observed_mono_ns")
    val observedMonoNs: Long,
    @ColumnInfo(name = "source_reported_time")
    val sourceReportedTime: String?
)

@Entity(
    tableName = "observations",
    indices = [
        Index(value = ["session_id"]),
        Index(value = ["match_id"]),
        Index(value = ["observed_mono_ns"])
    ]
)
data class ObservationEntity(
    @PrimaryKey
    @ColumnInfo(name = "observation_id")
    val observationId: String,
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "match_id")
    val matchId: String?,
    @ColumnInfo(name = "quarter")
    val quarter: QuarterSegment,
    @ColumnInfo(name = "source_method")
    val sourceMethod: ObservationSource,
    @ColumnInfo(name = "package_name")
    val packageName: String,
    @ColumnInfo(name = "raw_text")
    val rawText: String,
    @ColumnInfo(name = "labeled_pairs")
    val labeledPairs: List<LabeledPair>,
    @ColumnInfo(name = "observed_wall_ms")
    val observedWallMs: Long,
    @ColumnInfo(name = "observed_wall_iso")
    val observedWallIso: String,
    @ColumnInfo(name = "observed_mono_ns")
    val observedMonoNs: Long,
    @ColumnInfo(name = "source_reported_time")
    val sourceReportedTime: String?
)

@Entity(
    tableName = "monitoring_sessions",
    indices = [
        Index(value = ["started_wall_ms"]),
        Index(value = ["status"])
    ]
)
data class MonitoringSessionEntity(
    @PrimaryKey
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "retention_mode")
    val retentionMode: RetentionMode,
    @ColumnInfo(name = "target_packages")
    val targetPackages: List<String>,
    @ColumnInfo(name = "status")
    val status: SessionStatus,
    @ColumnInfo(name = "started_wall_ms")
    val startedWallMs: Long,
    @ColumnInfo(name = "started_wall_iso")
    val startedWallIso: String,
    @ColumnInfo(name = "started_mono_ns")
    val startedMonoNs: Long,
    @ColumnInfo(name = "ended_wall_ms")
    val endedWallMs: Long?,
    @ColumnInfo(name = "ended_wall_iso")
    val endedWallIso: String?,
    @ColumnInfo(name = "ended_mono_ns")
    val endedMonoNs: Long?,
    @ColumnInfo(name = "observed_screen_count")
    val observedScreenCount: Int
)

@Entity(
    tableName = "chat_messages",
    indices = [
        Index(value = ["created_mono_ns"])
    ]
)
data class ChatMessageEntity(
    @PrimaryKey
    @ColumnInfo(name = "message_id")
    val messageId: String,
    @ColumnInfo(name = "session_id")
    val sessionId: String?,
    @ColumnInfo(name = "scope_match_ids")
    val scopeMatchIds: List<String>,
    @ColumnInfo(name = "role")
    val role: ChatRole,
    @ColumnInfo(name = "content")
    val content: String,
    @ColumnInfo(name = "provider_used")
    val providerUsed: String?,
    @ColumnInfo(name = "batch_count")
    val batchCount: Int,
    @ColumnInfo(name = "created_wall_ms")
    val createdWallMs: Long,
    @ColumnInfo(name = "created_wall_iso")
    val createdWallIso: String,
    @ColumnInfo(name = "created_mono_ns")
    val createdMonoNs: Long
)

@Entity(tableName = "ai_provider_configs")
data class AiProviderConfigEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "provider_type")
    val providerType: AiProviderType,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "base_url")
    val baseUrl: String,
    @ColumnInfo(name = "model_id")
    val modelId: String,
    @ColumnInfo(name = "endpoint_path")
    val endpointPath: String,
    @ColumnInfo(name = "auth_header_name")
    val authHeaderName: String,
    @ColumnInfo(name = "auth_scheme")
    val authScheme: String,
    @ColumnInfo(name = "custom_headers")
    val customHeaders: Map<String, String>,
    @ColumnInfo(name = "temperature")
    val temperature: Double,
    @ColumnInfo(name = "max_tokens")
    val maxTokens: Int,
    @ColumnInfo(name = "timeout_seconds")
    val timeoutSeconds: Int,
    @ColumnInfo(name = "is_enabled")
    val isEnabled: Boolean,
    @ColumnInfo(name = "is_default")
    val isDefault: Boolean,
    @ColumnInfo(name = "api_key_alias")
    val apiKeyAlias: String
)
