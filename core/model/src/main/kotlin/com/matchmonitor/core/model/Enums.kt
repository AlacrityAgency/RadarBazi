package com.matchmonitor.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class RetentionMode {
    LIVE,
    ARCHIVE
}

@Serializable
enum class QuarterSegment {
    Q1,
    Q2,
    Q3,
    Q4,
    OVERALL,
    UNKNOWN;

    fun isConcreteQuarter(): Boolean =
        this == Q1 || this == Q2 || this == Q3 || this == Q4

    fun toPersianLabel(): String = when (this) {
        Q1 -> "کوارتر ۱"
        Q2 -> "کوارتر ۲"
        Q3 -> "کوارتر ۳"
        Q4 -> "کوارتر ۴"
        OVERALL -> "کلی"
        UNKNOWN -> "نامشخص"
    }
}

@Serializable
enum class MatchStatus(val wireValue: String) {
    IN_PROGRESS("in-progress"),
    FINISHED("finished"),
    UNKNOWN("unknown");

    fun toPersianLabel(): String = when (this) {
        IN_PROGRESS -> "در حال برگزاری"
        FINISHED -> "پایان یافته"
        UNKNOWN -> "نامشخص"
    }
}

@Serializable
enum class TeamSide {
    HOME,
    AWAY,
    UNKNOWN;

    fun toPersianLabel(): String = when (this) {
        HOME -> "میزبان"
        AWAY -> "میهمان"
        UNKNOWN -> "نامشخص"
    }
}

@Serializable
enum class ObservationSource {
    ACCESSIBILITY,
    OCR_MLKIT,
    SIMULATION
}

@Serializable
enum class SessionStatus {
    ACTIVE,
    PAUSED,
    STOPPED,
    INTERRUPTED_PROCESS_KILL
}

@Serializable
enum class AiProviderType {
    OPENAI,
    GEMINI,
    CLAUDE,
    CUSTOM
}

@Serializable
enum class ChatRole {
    USER,
    ASSISTANT,
    SYSTEM_ERROR
}

@Serializable
enum class IntervalPrecision {
    MONOTONIC_EXACT,
    WALL_APPROXIMATE,
    MATCH_CLOCK,
    UNKNOWN
}
