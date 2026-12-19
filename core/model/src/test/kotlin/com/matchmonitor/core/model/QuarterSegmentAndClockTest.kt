package com.matchmonitor.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarterSegmentAndClockTest {

    @Test
    fun `isConcreteQuarter returns true only for Q1 through Q4`() {
        assertTrue(QuarterSegment.Q1.isConcreteQuarter())
        assertTrue(QuarterSegment.Q2.isConcreteQuarter())
        assertTrue(QuarterSegment.Q3.isConcreteQuarter())
        assertTrue(QuarterSegment.Q4.isConcreteQuarter())
        assertFalse(QuarterSegment.OVERALL.isConcreteQuarter())
        assertFalse(QuarterSegment.UNKNOWN.isConcreteQuarter())
    }

    @Test
    fun `toPersianLabel returns expected Persian labels`() {
        assertEquals("کوارتر ۱", QuarterSegment.Q1.toPersianLabel())
        assertEquals("کوارتر ۲", QuarterSegment.Q2.toPersianLabel())
        assertEquals("کوارتر ۳", QuarterSegment.Q3.toPersianLabel())
        assertEquals("کوارتر ۴", QuarterSegment.Q4.toPersianLabel())
        assertEquals("کلی", QuarterSegment.OVERALL.toPersianLabel())
        assertEquals("نامشخص", QuarterSegment.UNKNOWN.toPersianLabel())
    }

    @Test
    fun `monotonicMsDelta computes non-negative millisecond deltas`() {
        val clock = object : ClockProvider {
            override fun now(): TimeSnapshot = TimeSnapshot(
                wallMs = 1700000000000L,
                wallIso = IsoTimeFormatter.formatUtcMs(1700000000000L),
                monoNs = 5_000_000_000L
            )
        }

        assertEquals(2500L, clock.monotonicMsDelta(1_000_000_000L, 3_500_999_999L))
        assertEquals(0L, clock.monotonicMsDelta(5_000_000_000L, 2_000_000_000L))
        assertTrue(clock.now().wallIso.endsWith("Z"))
    }
}
