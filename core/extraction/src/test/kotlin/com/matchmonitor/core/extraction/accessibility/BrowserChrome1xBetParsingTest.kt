package com.matchmonitor.core.extraction.accessibility

import com.matchmonitor.core.extraction.FakeClockProvider
import com.matchmonitor.core.extraction.FakeMatchRepository
import com.matchmonitor.core.extraction.newTestStateController
import com.matchmonitor.core.extraction.model.NodeBounds
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.extraction.parser.MatchScreenParser
import com.matchmonitor.core.extraction.tracker.SequentialMatchTracker
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.TeamSide
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserChrome1xBetParsingTest {

    @Test
    fun `default monitoring config includes native 1xBet packages and Google Chrome with domain guard`() {
        val config = MonitoringConfig()
        assertTrue(config.targetPackages.contains("org.xbet.client1"))
        assertTrue(config.targetPackages.contains("org.xbet.vac.ir"))
        assertTrue(config.targetPackages.contains("com.android.chrome"))
        assertTrue(MonitoringConfig.isBrowserPackage("com.android.chrome"))
        assertTrue(MonitoringConfig.isBrowserPackage("org.mozilla.firefox"))
        assertFalse(MonitoringConfig.isBrowserPackage("org.xbet.client1"))
        assertTrue(config.allowedBrowserDomains.contains("1xbet"))
        assertTrue(config.allowedBrowserDomains.contains("xbet"))
    }

    @Test
    fun `browser host filter allows 1xBet mirrors and strictly blocks search queries, banking, email, and spoofing`() {
        val defaults = MonitoringConfig.DEFAULT_BROWSER_DOMAINS

        // Allowed 1xBet & mirror URLs
        assertEquals("1xbet.com", BrowserPageFilter.extractHost("1xbet.com/en/live/basketball/123"))
        assertTrue(BrowserPageFilter.isHostAllowed(BrowserPageFilter.extractHost("1xbet.com/en/live/basketball/123"), defaults))
        assertTrue(BrowserPageFilter.isHostAllowed(BrowserPageFilter.extractHost("https://m.1x-bet-88421.world/fa/live"), defaults))
        assertTrue(BrowserPageFilter.isHostAllowed(BrowserPageFilter.extractHost("ir1xbet99.xyz/live"), defaults))
        assertTrue(BrowserPageFilter.isHostAllowed(BrowserPageFilter.extractHost("https://melbet.com/en/live"), defaults))

        // Blocked private / unrelated sites (Article 13)
        assertFalse(BrowserPageFilter.isHostAllowed(BrowserPageFilter.extractHost("https://mail.google.com/mail/u/0/#inbox"), defaults))
        assertFalse(BrowserPageFilter.isHostAllowed(BrowserPageFilter.extractHost("https://ebank.banksepah.ir/login"), defaults))
        assertFalse(BrowserPageFilter.isHostAllowed(BrowserPageFilter.extractHost("https://www.google.com/search?q=1xbet"), defaults))
        assertNull(BrowserPageFilter.extractHost("chrome://settings"))
        assertNull(BrowserPageFilter.extractHost("Search or type web address"))

        // Exact dotted-domain rule blocks domain spoofing
        val exactRule = setOf("1xbet.com")
        assertTrue(BrowserPageFilter.isHostAllowed("1xbet.com", exactRule))
        assertTrue(BrowserPageFilter.isHostAllowed("m.1xbet.com", exactRule))
        assertFalse(BrowserPageFilter.isHostAllowed("1xbet.com.evil.org", exactRule))
    }

    @Test
    fun `chrome mobile web 1xBet page extracts teams, quarter scores, and combined web odds cleanly`() = runTest {
        val clock = FakeClockProvider()
        val repo = FakeMatchRepository(clock)
        val tracker = SequentialMatchTracker(MatchScreenParser(), repo, clock, newTestStateController())

        val chromeTree = chromeWindow(
            urlText = "1xbet.com/en/live/basketball/nba-2k27-cyber/123456",
            webViewChildren = listOf(
                webNode("1xBet", 20, 140),
                webNode("Log in", 760, 140),
                webNode("Basketball. NBA 2K27. Cyber League. №33", 20, 210),
                webNode("New York Knicks (cyber)", 20, 290, right = 340),
                webNode("68 : 51", 390, 270, right = 660),
                webNode("time elapsed: 28 : 58", 380, 320, right = 680),
                webNode("Miami Heat (cyber)", 710, 290, right = 1040),
                webNode("Including Overtime, 3rd quarter, (28-18, 24-18, 16-15)", 30, 390),
                webNode("3rd quarter", 450, 470, isSelected = true),
                webNode("4th quarter", 760, 470, isSelected = false),
                webNode("Handicap (Including Overtime)", 20, 540),
                webNode("1 (-8.5) 2.93", 20, 600),
                webNode("2 (8.5) 1.34", 540, 600),
                webNode("1 (-1.5)\n1.416", 20, 680),
                webNode("2 (1.5)\n2.625", 540, 680),
                webNode("Total (Including Overtime)", 20, 770),
                webNode("Over (45.5) 1.85", 20, 830),
                webNode("Under (45.5) 1.95", 540, 830),
                webNode("1X2 (Regular Time)", 20, 920),
                webNode("W1 1.29", 20, 980),
                webNode("X 13", 380, 980),
                webNode("W2 4.12", 740, 980)
            )
        )

        val result = tracker.processSnapshot(
            ScreenSnapshot(
                packageName = "com.android.chrome",
                sourceMethod = ObservationSource.ACCESSIBILITY,
                rootNode = chromeTree,
                observedAt = clock.now(),
                isRtlHint = false
            )
        )

        val match = result.matchRecord
        assertNotNull(match)
        assertEquals("New York Knicks (cyber)", match!!.homeTeamName)
        assertEquals("Miami Heat (cyber)", match.awayTeamName)
        assertEquals("Basketball. NBA 2K27. Cyber League. №33", match.title)
        assertEquals(68, match.homeScore)
        assertEquals(51, match.awayScore)
        assertEquals("28:58", match.sourceReportedClock)
        assertEquals(QuarterSegment.Q3, match.currentQuarter)
        assertEquals(MatchStatus.IN_PROGRESS, match.status)

        val quarterSummaries = repo.getQuarterSummaries(match.matchId).associateBy { it.quarter }
        assertEquals(28, quarterSummaries[QuarterSegment.Q1]?.homeQuarterScore)
        assertEquals(18, quarterSummaries[QuarterSegment.Q1]?.awayQuarterScore)
        assertEquals(24, quarterSummaries[QuarterSegment.Q2]?.homeQuarterScore)
        assertEquals(18, quarterSummaries[QuarterSegment.Q2]?.awayQuarterScore)
        assertEquals(16, quarterSummaries[QuarterSegment.Q3]?.homeQuarterScore)
        assertEquals(15, quarterSummaries[QuarterSegment.Q3]?.awayQuarterScore)

        val oddsByKey = repo.getOddsHistory(match.matchId).associateBy { "${it.marketName}|${it.selectionName}" }
        assertEquals(2.93, oddsByKey["Handicap|1 (-8.5)"]?.oddsValueNumeric)
        assertEquals(1.34, oddsByKey["Handicap|2 (8.5)"]?.oddsValueNumeric)
        assertEquals(1.416, oddsByKey["Handicap|1 (-1.5)"]?.oddsValueNumeric)
        assertEquals(2.625, oddsByKey["Handicap|2 (1.5)"]?.oddsValueNumeric)
        // Verify "Over (45.5) 1.85" parsed odds as 1.85 (NOT 45.5!)
        assertEquals(1.85, oddsByKey["Total|Over (45.5)"]?.oddsValueNumeric)
        assertEquals(1.95, oddsByKey["Total|Under (45.5)"]?.oddsValueNumeric)
        assertEquals(1.29, oddsByKey["1X2|W1"]?.oddsValueNumeric)
        assertEquals(13.0, oddsByKey["1X2|X"]?.oddsValueNumeric)
        assertEquals(4.12, oddsByKey["1X2|W2"]?.oddsValueNumeric)
        assertTrue(repo.getOddsHistory(match.matchId).all { it.quarter == QuarterSegment.Q3 })

        // Verify Chrome URL bar was stripped from stored observation text
        val observations = repo.getObservations()
        assertEquals(1, observations.size)
        assertFalse(observations.first().rawText.contains("1xbet.com/en/live"))
    }

    @Test
    fun `chrome visiting unrelated private sites is strictly ignored with zero stored records`() = runTest {
        val clock = FakeClockProvider()
        val repo = FakeMatchRepository(clock)
        val tracker = SequentialMatchTracker(MatchScreenParser(), repo, clock, newTestStateController())

        val gmailSnapshot = ScreenSnapshot(
            packageName = "com.android.chrome",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = chromeWindow(
                urlText = "https://mail.google.com/mail/u/0/#inbox",
                webViewChildren = listOf(
                    webNode("Inbox", 20, 180),
                    webNode("Bank statement 120 - 50", 20, 260)
                )
            ),
            observedAt = clock.now()
        )
        val bankSnapshot = ScreenSnapshot(
            packageName = "com.android.chrome",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = chromeWindow(
                urlText = "ebank.banksepah.ir/account",
                webViewChildren = listOf(
                    webNode("موجودی حساب", 20, 200)
                )
            ),
            observedAt = clock.now()
        )
        val googleSearchSnapshot = ScreenSnapshot(
            packageName = "com.android.chrome",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = chromeWindow(
                urlText = "https://www.google.com/search?q=1xbet+live",
                webViewChildren = listOf(
                    webNode("1xBet Live Scores", 20, 200)
                )
            ),
            observedAt = clock.now()
        )

        val r1 = tracker.processSnapshot(gmailSnapshot)
        val r2 = tracker.processSnapshot(bankSnapshot)
        val r3 = tracker.processSnapshot(googleSearchSnapshot)

        assertNull(r1.matchRecord)
        assertNull(r2.matchRecord)
        assertNull(r3.matchRecord)
        assertTrue(repo.getAllMatches().isEmpty())
        assertTrue(repo.getObservations().isEmpty())
    }

    @Test
    fun `scroll-collapsed chrome omnibox stays allowed after verification and clears on disallowed navigation`() {
        val clock = FakeClockProvider()
        val domains = MonitoringConfig.DEFAULT_BROWSER_DOMAINS

        // 1. Unverified Chrome with no url_bar -> fail-closed (Blocked)
        val collapsedOnly = ScreenSnapshot(
            packageName = "com.android.chrome",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = UiNodeSnapshot(
                className = "android.widget.FrameLayout",
                children = listOf(
                    UiNodeSnapshot(
                        className = "android.webkit.WebView",
                        children = listOf(webNode("68 : 51", 400, 200))
                    )
                )
            ),
            observedAt = clock.now()
        )
        val evalUnverified = BrowserPageFilter.evaluateServiceSnapshot(
            snapshot = collapsedOnly,
            allowedDomains = domains,
            lastVerifiedPackage = null,
            lastVerifiedHost = null,
            lastVerifiedMonoNs = 0L
        )
        assertTrue(evalUnverified is BrowserPageFilter.BrowserEvaluation.Blocked)

        // 2. Visit allowed 1xbet URL -> verified
        val verifiedTime = clock.now()
        val evalAllowed = BrowserPageFilter.evaluateServiceSnapshot(
            snapshot = ScreenSnapshot(
                packageName = "com.android.chrome",
                sourceMethod = ObservationSource.ACCESSIBILITY,
                rootNode = chromeWindow("m.1xbet.ir/live/basketball/77", listOf(webNode("68 : 51", 400, 200))),
                observedAt = verifiedTime
            ),
            allowedDomains = domains,
            lastVerifiedPackage = null,
            lastVerifiedHost = null,
            lastVerifiedMonoNs = 0L
        )
        assertTrue(evalAllowed is BrowserPageFilter.BrowserEvaluation.Allowed)
        val allowedHost = (evalAllowed as BrowserPageFilter.BrowserEvaluation.Allowed).resolvedHost
        assertEquals("m.1xbet.ir", allowedHost)

        // 3. Scroll down (url_bar collapses) within grace window -> Allowed with cached verified host
        clock.advanceByMs(5_000L)
        val evalScrolled = BrowserPageFilter.evaluateServiceSnapshot(
            snapshot = collapsedOnly.copy(observedAt = clock.now()),
            allowedDomains = domains,
            lastVerifiedPackage = "com.android.chrome",
            lastVerifiedHost = allowedHost,
            lastVerifiedMonoNs = verifiedTime.monoNs
        )
        assertTrue(evalScrolled is BrowserPageFilter.BrowserEvaluation.Allowed)
        assertEquals("m.1xbet.ir", (evalScrolled as BrowserPageFilter.BrowserEvaluation.Allowed).sanitizedSnapshot.verifiedBrowserUrl)

        // 4. Navigate to google.com -> Blocked AND signals clearCachedVerification = true
        clock.advanceByMs(2_000L)
        val evalNavAway = BrowserPageFilter.evaluateServiceSnapshot(
            snapshot = ScreenSnapshot(
                packageName = "com.android.chrome",
                sourceMethod = ObservationSource.ACCESSIBILITY,
                rootNode = chromeWindow("www.google.com", listOf(webNode("Google", 400, 200))),
                observedAt = clock.now()
            ),
            allowedDomains = domains,
            lastVerifiedPackage = "com.android.chrome",
            lastVerifiedHost = allowedHost,
            lastVerifiedMonoNs = verifiedTime.monoNs
        )
        assertTrue(evalNavAway is BrowserPageFilter.BrowserEvaluation.Blocked)
        assertTrue((evalNavAway as BrowserPageFilter.BrowserEvaluation.Blocked).clearCachedVerification)
    }

    @Test
    fun `switching from native 1xBet app to Chrome web preserves same match ID and append-only history`() = runTest {
        val clock = FakeClockProvider()
        val repo = FakeMatchRepository(clock)
        val tracker = SequentialMatchTracker(MatchScreenParser(), repo, clock, newTestStateController())

        // Frame 1: Native 1xBet app (org.xbet.client1)
        val nativeFrame = ScreenSnapshot(
            packageName = "org.xbet.client1",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            observedAt = clock.now(),
            rootNode = UiNodeSnapshot(
                className = "android.widget.FrameLayout",
                children = listOf(
                    webNode("Basketball. NBA 2K27. Cyber League. №33", 20, 100),
                    webNode("New York Knicks (cyber)", 20, 260, right = 340),
                    webNode("68 : 51", 380, 220, right = 660),
                    webNode("time elapsed:", 400, 270, right = 640),
                    webNode("28 : 58", 410, 310, right = 630),
                    webNode("Miami Heat (cyber)", 700, 260, right = 1040),
                    webNode("3rd quarter", 540, 520, isSelected = true),
                    webNode("Handicap", 20, 580),
                    webNode("1 (-8.5)", 20, 640),
                    webNode("2.93", 20, 680)
                )
            )
        )
        val r1 = tracker.processSnapshot(nativeFrame)
        val matchId1 = r1.matchRecord!!.matchId

        // Frame 2: Same match opened in Google Chrome (com.android.chrome) after a 2-point basket & odds move
        clock.advanceByMs(15_000L)
        val chromeFrame = ScreenSnapshot(
            packageName = "com.android.chrome",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            observedAt = clock.now(),
            rootNode = chromeWindow(
                urlText = "1xbet.com/en/live/basketball/nba-cyber-33",
                webViewChildren = listOf(
                    webNode("Basketball. NBA 2K27. Cyber League. №33", 20, 180),
                    webNode("New York Knicks (cyber)", 20, 260, right = 340),
                    webNode("70 : 51", 380, 220, right = 660),
                    webNode("time elapsed: 29 : 13", 390, 290, right = 660),
                    webNode("Miami Heat (cyber)", 700, 260, right = 1040),
                    webNode("3rd quarter", 540, 520, isSelected = true),
                    webNode("Handicap", 20, 580),
                    webNode("1 (-8.5) 2.65", 20, 640)
                )
            )
        )
        val r2 = tracker.processSnapshot(chromeFrame)

        assertEquals(matchId1, r2.matchRecord!!.matchId)
        assertEquals(1, repo.getAllMatches().size)

        val events = repo.getScoringEvents(matchId1)
        assertEquals(1, events.size)
        assertEquals(TeamSide.HOME, events[0].teamSide)
        assertEquals(2, events[0].pointsScored)
        assertEquals(29, events[0].matchMinute)
        assertEquals(13, events[0].matchSecond)

        val odds = repo.getOddsHistory(matchId1)
        assertEquals(2, odds.size)
        assertEquals("2.93", odds[0].newOddsRaw)
        assertEquals("2.93", odds[1].previousOddsRaw)
        assertEquals("2.65", odds[1].newOddsRaw)
    }

    private fun chromeWindow(urlText: String, webViewChildren: List<UiNodeSnapshot>): UiNodeSnapshot =
        UiNodeSnapshot(
            className = "android.widget.FrameLayout",
            children = listOf(
                UiNodeSnapshot(
                    viewIdResourceName = "com.android.chrome:id/control_container",
                    className = "android.widget.FrameLayout",
                    children = listOf(
                        UiNodeSnapshot(
                            viewIdResourceName = "com.android.chrome:id/url_bar",
                            className = "android.widget.EditText",
                            text = urlText,
                            bounds = NodeBounds(120, 40, 860, 110)
                        ),
                        UiNodeSnapshot(
                            viewIdResourceName = "com.android.chrome:id/tab_switcher_button",
                            className = "android.widget.ImageButton",
                            contentDescription = "3 open tabs",
                            text = "3",
                            bounds = NodeBounds(870, 40, 960, 110)
                        ),
                        UiNodeSnapshot(
                            viewIdResourceName = "com.android.chrome:id/menu_button",
                            className = "android.widget.ImageButton",
                            contentDescription = "More options",
                            bounds = NodeBounds(970, 40, 1060, 110)
                        )
                    )
                ),
                UiNodeSnapshot(
                    className = "android.webkit.WebView",
                    bounds = NodeBounds(0, 120, 1080, 2200),
                    children = webViewChildren
                )
            )
        )

    private fun webNode(
        text: String,
        left: Int,
        top: Int,
        right: Int = left + 300,
        bottom: Int = top + 36,
        isSelected: Boolean = false
    ): UiNodeSnapshot = UiNodeSnapshot(
        className = "android.view.View",
        text = text,
        bounds = NodeBounds(left, top, right, bottom),
        isSelected = isSelected
    )
}
