package com.matchmonitor.core.model

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Serializable
data class TimeSnapshot(
    val wallMs: Long,
    val wallIso: String,
    val monoNs: Long
)

interface ClockProvider {
    fun now(): TimeSnapshot

    fun monotonicMsDelta(earlierMonoNs: Long, laterMonoNs: Long): Long =
        ((laterMonoNs - earlierMonoNs) / 1_000_000L).coerceAtLeast(0L)
}

object IsoTimeFormatter {
    private val formatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX").withZone(ZoneOffset.UTC)

    fun formatUtcMs(wallMs: Long): String =
        formatter.format(Instant.ofEpochMilli(wallMs))
}
