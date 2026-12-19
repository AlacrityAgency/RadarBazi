package com.matchmonitor.core.data.time

import android.os.SystemClock
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.IsoTimeFormatter
import com.matchmonitor.core.model.TimeSnapshot
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidClockProvider @Inject constructor() : ClockProvider {
    override fun now(): TimeSnapshot {
        val wallMs = System.currentTimeMillis()
        val monoNs = SystemClock.elapsedRealtimeNanos()
        return TimeSnapshot(
            wallMs = wallMs,
            wallIso = IsoTimeFormatter.formatUtcMs(wallMs),
            monoNs = monoNs
        )
    }
}
