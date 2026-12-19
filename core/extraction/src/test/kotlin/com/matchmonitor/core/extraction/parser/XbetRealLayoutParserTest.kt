package com.matchmonitor.core.extraction.parser

import com.matchmonitor.core.extraction.model.NodeBounds
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.TimeSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XbetRealLayoutParserTest {

    private val parser = MatchScreenParser()

    @Test
    fun `parses real 1xBet basketball cyber league screenshot layout accurately`() {
        val root = UiNodeSnapshot(
            className = "android.widget.FrameLayout",
            children = listOf(
                node("Basketball. NBA 2K27. Cyber League. №33", 0, 100),
                node("Including Overtime", 0, 150),
                node("New York Knicks (cyber)", 20, 260, right = 340),
                node("68 : 51", 380, 220, right = 660),
                node("time elapsed:", 400, 270, right = 640),
                node("28 : 58", 410, 310, right = 630),
                node("Miami Heat (cyber)", 700, 260, right = 1040),
                node("Including Overtime, 3rd quarter, (28-18, 24-18, 16-15)", 40, 390),
                node("All markets", 20, 460),
                node("Popular", 260, 460),
                node("Total", 500, 460),
                node("Handicap", 740, 460),
                node("3rd quarter", 540, 520),
                node("4th quarter", 820, 520),
                // Handicap market section
                node("Handicap", 20, 580),
                node("1 (-8.5)", 20, 640),
                node("2.93", 20, 680),
                node("2 (8.5)", 540, 640),
                node("1.34", 540, 680),
                node("1 (-6.5)", 20, 730),
                node("2.31", 20, 770),
                node("2 (6.5)", 540, 730),
                node("1.53", 540, 770),
                node("1 (-3.5)", 20, 820),
                node("1.8", 20, 860),
                node("2 (3.5)", 540, 820),
                node("2.01", 540, 860),
                node("1 (-1.5)", 20, 910),
                node("1.416", 20, 950),
                node("2 (1.5)", 540, 910),
                node("2.625", 540, 950),
                node("1 (1.5)", 20, 1000),
                node("1.085", 20, 1040),
                node("2 (-1.5)", 540, 1000),
                node("5.29", 540, 1040),
                // 1X2 market section
                node("1X2", 20, 1110),
                node("W1", 20, 1160),
                node("1.29", 20, 1200),
                node("X", 360, 1160),
                node("13", 360, 1200),
                node("W2", 720, 1160),
                node("4.12", 720, 1200)
            )
        )

        val snapshot = ScreenSnapshot(
            packageName = "org.xbet.client1",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            observedAt = TimeSnapshot(
                wallMs = 1_766_000_000_000L,
                wallIso = "2026-12-19T02:53:00.000Z",
                monoNs = 987_654_321_000L
            ),
            rootNode = root,
            isRtlHint = false
        )

        val parsed = parser.parse(snapshot)

        assertEquals("New York Knicks (cyber)", parsed.homeTeamName)
        assertEquals("Miami Heat (cyber)", parsed.awayTeamName)
        assertEquals(68, parsed.homeScore)
        assertEquals(51, parsed.awayScore)
        assertEquals("28:58", parsed.sourceReportedClock)
        assertEquals(28, parsed.matchMinute)
        assertEquals(58, parsed.matchSecond)
        assertEquals(QuarterSegment.Q3, parsed.quarter)
        assertEquals(MatchStatus.IN_PROGRESS, parsed.status)

        // Verify Q1, Q2, Q3 explicit breakdown from "(28-18, 24-18, 16-15)"
        assertEquals(28 to 18, parsed.explicitQuarterScores[QuarterSegment.Q1])
        assertEquals(24 to 18, parsed.explicitQuarterScores[QuarterSegment.Q2])
        assertEquals(16 to 15, parsed.explicitQuarterScores[QuarterSegment.Q3])

        // Verify Handicap & 1X2 odds including 3-decimal and integer odds
        val oddsByKey = parsed.oddsEntries.associateBy { "${it.marketName}|${it.selectionName}" }
        assertEquals(2.93, oddsByKey["Handicap|1 (-8.5)"]?.oddsValueNumeric)
        assertEquals(1.34, oddsByKey["Handicap|2 (8.5)"]?.oddsValueNumeric)
        assertEquals(1.416, oddsByKey["Handicap|1 (-1.5)"]?.oddsValueNumeric)
        assertEquals(2.625, oddsByKey["Handicap|2 (1.5)"]?.oddsValueNumeric)
        assertEquals(1.085, oddsByKey["Handicap|1 (1.5)"]?.oddsValueNumeric)
        assertEquals(5.29, oddsByKey["Handicap|2 (-1.5)"]?.oddsValueNumeric)
        assertEquals(1.29, oddsByKey["1X2|W1"]?.oddsValueNumeric)
        assertEquals(13.0, oddsByKey["1X2|X"]?.oddsValueNumeric)
        assertEquals(4.12, oddsByKey["1X2|W2"]?.oddsValueNumeric)
        assertTrue(parsed.oddsEntries.all { it.quarter == QuarterSegment.Q3 })
    }

    @Test
    fun `default monitoring config includes 1xBet and standard mirror packages`() {
        val defaults = MonitoringConfig().targetPackages
        assertTrue(defaults.contains("org.xbet.client1"))
        assertTrue(defaults.contains("org.xbet.client"))
        assertTrue(defaults.contains("org.melbet.client"))
        assertTrue(defaults.contains("org.betwinner.client"))
    }

    @Test
    fun `parses split Compose scoreboard nodes with interleaved favorite buttons`() {
        val root = UiNodeSnapshot(
            className = "android.widget.FrameLayout",
            children = listOf(
                node("Basketball. NBA 2K27. Cyber League. №33", 0, 100),
                node("Add to favorites", 20, 200),
                node("New York Knicks (cyber)", 20, 260, right = 340),
                node("68", 400, 220, right = 470),
                node(":", 480, 220, right = 500),
                node("51", 510, 220, right = 580),
                node("time elapsed", 400, 270, right = 640),
                node("28:58", 410, 310, right = 630),
                node("Add to favorites", 700, 200),
                node("Miami Heat (cyber)", 700, 260, right = 1040)
            )
        )
        val parsed = parser.parse(snapshotOf(root))
        assertEquals("New York Knicks (cyber)", parsed.homeTeamName)
        assertEquals("Miami Heat (cyber)", parsed.awayTeamName)
        assertEquals(68, parsed.homeScore)
        assertEquals(51, parsed.awayScore)
        assertEquals("28:58", parsed.sourceReportedClock)
        assertEquals(QuarterSegment.Q3, parsed.quarter)
    }

    @Test
    fun `parses two adjacent score numbers flanked by team names`() {
        val root = UiNodeSnapshot(
            className = "android.widget.FrameLayout",
            children = listOf(
                node("Los Angeles Lakers", 20, 260, right = 340),
                node("44", 400, 220, right = 470),
                node("39", 510, 220, right = 580),
                node("Boston Celtics", 700, 260, right = 1040)
            )
        )
        val parsed = parser.parse(snapshotOf(root))
        assertEquals("Los Angeles Lakers", parsed.homeTeamName)
        assertEquals("Boston Celtics", parsed.awayTeamName)
        assertEquals(44, parsed.homeScore)
        assertEquals(39, parsed.awayScore)
    }

    private fun snapshotOf(root: UiNodeSnapshot) = ScreenSnapshot(
        packageName = "org.xbet.client1",
        sourceMethod = ObservationSource.ACCESSIBILITY,
        observedAt = TimeSnapshot(
            wallMs = 1_766_000_000_000L,
            wallIso = "2026-12-19T02:53:00.000Z",
            monoNs = 987_654_321_000L
        ),
        rootNode = root,
        isRtlHint = false
    )

    private fun node(text: String, left: Int, top: Int, right: Int = left + 300, bottom: Int = top + 36): UiNodeSnapshot =
        UiNodeSnapshot(
            className = "android.widget.TextView",
            text = text,
            bounds = NodeBounds(left, top, right, bottom)
        )
}
