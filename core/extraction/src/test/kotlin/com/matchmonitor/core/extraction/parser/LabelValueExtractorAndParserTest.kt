package com.matchmonitor.core.extraction.parser

import com.matchmonitor.core.extraction.FakeClockProvider
import com.matchmonitor.core.extraction.model.NodeBounds
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.QuarterSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelValueExtractorAndParserTest {

    private val extractor = LabelValueExtractor()
    private val parser = MatchScreenParser()
    private val clock = FakeClockProvider()

    @Test
    fun `extracts inline colon, sibling container, and resource id pairs for Persian and English`() {
        val root = UiNodeSnapshot(
            children = listOf(
                UiNodeSnapshot(text = "لیگ برتر بسکتبال", viewIdResourceName = "com.app:id/tv_title"),
                UiNodeSnapshot(text = "میزبان: شهرداری گرگان"),
                UiNodeSnapshot(text = "میهمان: ذوب‌آهن اصفهان"),
                UiNodeSnapshot(text = "امتیاز میزبان: ۷۴"),
                UiNodeSnapshot(
                    children = listOf(
                        UiNodeSnapshot(text = "امتیاز میهمان"),
                        UiNodeSnapshot(text = "۶۸")
                    )
                ),
                UiNodeSnapshot(text = "کوارتر ۲", viewIdResourceName = "com.app:id/tv_quarter"),
                UiNodeSnapshot(text = "07:42", viewIdResourceName = "com.app:id/tv_clock"),
                UiNodeSnapshot(text = "در حال برگزاری", viewIdResourceName = "com.app:id/tv_status"),
                UiNodeSnapshot(text = "ضریب برنده میزبان: ۱.۸۵"),
                UiNodeSnapshot(text = "مالکیت توپ: ۶۴٪"),
                UiNodeSnapshot(text = "پرتاب موفق: ۱۲/۲۰")
            )
        )

        val pairs = extractor.extractLabeledPairs(root, isRtlHint = true)
        assertTrue(pairs.any { it.label == "امتیاز میزبان" && it.value == "۷۴" && it.relationType == LabelValueExtractor.RELATION_INLINE_COLON })
        assertTrue(pairs.any { it.label == "امتیاز میهمان" && it.value == "۶۸" && it.relationType == LabelValueExtractor.RELATION_SIBLING_CONTAINER })
        assertTrue(pairs.any { it.label == "quarter" && it.value == "کوارتر ۲" && it.relationType == LabelValueExtractor.RELATION_RESOURCE_ID_TAG })

        val parsed = parser.parse(
            ScreenSnapshot("com.target", ObservationSource.ACCESSIBILITY, root, clock.now(), isRtlHint = true)
        )
        assertEquals("لیگ برتر بسکتبال", parsed.title)
        assertEquals("شهرداری گرگان", parsed.homeTeamName)
        assertEquals("ذوب‌آهن اصفهان", parsed.awayTeamName)
        assertEquals(74, parsed.homeScore)
        assertEquals(68, parsed.awayScore)
        assertEquals(QuarterSegment.Q2, parsed.quarter)
        assertEquals(MatchStatus.IN_PROGRESS, parsed.status)
        assertEquals("07:42", parsed.sourceReportedClock)
        assertEquals(7, parsed.matchMinute)
        assertEquals(42, parsed.matchSecond)
        assertTrue(parsed.extractedNumbers.percentages.contains(64.0))
        assertTrue(parsed.extractedNumbers.ratios.contains(12 to 20))
        assertTrue(parsed.extractedNumbers.odds.contains(1.85))
        assertEquals(1, parsed.oddsEntries.size)
        assertEquals("۱.۸۵", parsed.oddsEntries.first().oddsValueRaw)
        assertEquals(1.85, parsed.oddsEntries.first().oddsValueNumeric ?: 0.0, 1e-6)
        assertTrue(parsed.explicitQuarterScores.isEmpty())
    }

    @Test
    fun `spatial bounding box pairing works for both RTL Persian and LTR English flat nodes`() {
        // RTL: label sits on the right (higher X), value sits on the left (lower X)
        val rtlFlat = UiNodeSnapshot(
            children = listOf(
                UiNodeSnapshot(text = "میزبان", bounds = NodeBounds(700, 100, 980, 160)),
                UiNodeSnapshot(text = "مهرام تهران", bounds = NodeBounds(350, 104, 650, 160)),
                UiNodeSnapshot(text = "میهمان", bounds = NodeBounds(700, 200, 980, 260)),
                UiNodeSnapshot(text = "پالایش نفت آبادان", bounds = NodeBounds(300, 202, 650, 260)),
                UiNodeSnapshot(text = "ضریب برد میزبان", bounds = NodeBounds(680, 300, 980, 360)),
                UiNodeSnapshot(text = "1.72", bounds = NodeBounds(450, 302, 600, 360))
            )
        )

        val rtlPairs = extractor.extractLabeledPairs(rtlFlat, isRtlHint = true)
        assertTrue(rtlPairs.any { it.label == "میزبان" && it.value == "مهرام تهران" && it.relationType == LabelValueExtractor.RELATION_SPATIAL_PROXIMITY })
        assertTrue(rtlPairs.any { it.label == "میهمان" && it.value == "پالایش نفت آبادان" && it.relationType == LabelValueExtractor.RELATION_SPATIAL_PROXIMITY })
        assertTrue(rtlPairs.any { it.label == "ضریب برد میزبان" && it.value == "1.72" && it.relationType == LabelValueExtractor.RELATION_SPATIAL_PROXIMITY })

        // LTR: label sits on the left (lower X), value sits on the right (higher X)
        val ltrFlat = UiNodeSnapshot(
            children = listOf(
                UiNodeSnapshot(text = "Home Team", bounds = NodeBounds(40, 100, 260, 150)),
                UiNodeSnapshot(text = "Tehran Eagles", bounds = NodeBounds(300, 100, 620, 150)),
                UiNodeSnapshot(text = "Away Team", bounds = NodeBounds(40, 180, 260, 230)),
                UiNodeSnapshot(text = "Shiraz Falcons", bounds = NodeBounds(300, 180, 620, 230)),
                UiNodeSnapshot(text = "Home Score", bounds = NodeBounds(40, 260, 260, 310)),
                UiNodeSnapshot(text = "82", bounds = NodeBounds(300, 260, 380, 310)),
                UiNodeSnapshot(text = "Away Score", bounds = NodeBounds(40, 330, 260, 380)),
                UiNodeSnapshot(text = "79", bounds = NodeBounds(300, 330, 380, 380))
            )
        )

        val ltrParsed = parser.parse(
            ScreenSnapshot("com.target", ObservationSource.OCR_MLKIT, ltrFlat, clock.now(), isRtlHint = false)
        )
        assertEquals("Tehran Eagles", ltrParsed.homeTeamName)
        assertEquals("Shiraz Falcons", ltrParsed.awayTeamName)
        assertEquals(82, ltrParsed.homeScore)
        assertEquals(79, ltrParsed.awayScore)
    }

    @Test
    fun `unidentifiable screen without home and away teams sets hasIdentifiableTeams false`() {
        val settingsOrMenuRoot = UiNodeSnapshot(
            children = listOf(
                UiNodeSnapshot(text = "تنظیمات حساب کاربری"),
                UiNodeSnapshot(text = "نسخه ۱.۲.۰")
            )
        )
        val parsed = parser.parse(
            ScreenSnapshot("com.target", ObservationSource.ACCESSIBILITY, settingsOrMenuRoot, clock.now())
        )
        assertFalse(parsed.hasIdentifiableTeams)
        assertNull(parsed.homeTeamName)
        assertNull(parsed.awayTeamName)
        assertEquals(MatchStatus.UNKNOWN, parsed.status)
        assertEquals(QuarterSegment.UNKNOWN, parsed.quarter)
    }
}
