package com.matchmonitor.core.data

import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.IsoTimeFormatter
import com.matchmonitor.core.model.TimeSnapshot

class TestClockProvider(
    var currentWallMs: Long = 1_766_000_000_000L,
    var currentMonoNs: Long = 1_000_000_000L
) : ClockProvider {
    override fun now(): TimeSnapshot = TimeSnapshot(
        wallMs = currentWallMs,
        wallIso = IsoTimeFormatter.formatUtcMs(currentWallMs),
        monoNs = currentMonoNs
    )

    fun advanceBy(ms: Long) {
        currentWallMs += ms
        currentMonoNs += ms * 1_000_000L
    }
}
