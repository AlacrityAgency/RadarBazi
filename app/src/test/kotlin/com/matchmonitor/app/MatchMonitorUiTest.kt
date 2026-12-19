package com.matchmonitor.app

import android.app.Application
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.LayoutDirection
import com.matchmonitor.app.ui.screens.ChatbotScreen
import com.matchmonitor.app.ui.screens.HomeScreen
import com.matchmonitor.app.ui.screens.MatchDetailScreen
import com.matchmonitor.app.ui.screens.MatchesListScreen
import com.matchmonitor.app.ui.screens.MonitoringSettingsScreen
import com.matchmonitor.app.ui.screens.OddsHistoryScreen
import com.matchmonitor.app.ui.screens.RetentionSettingsScreen
import com.matchmonitor.app.ui.theme.MatchMonitorTheme
import com.matchmonitor.app.viewmodel.ChatbotUiState
import com.matchmonitor.app.viewmodel.HomeUiState
import com.matchmonitor.app.viewmodel.MatchDetailUiState
import com.matchmonitor.app.viewmodel.MatchListItemUi
import com.matchmonitor.app.viewmodel.MatchesUiState
import com.matchmonitor.app.viewmodel.MonitoringSettingsUiState
import com.matchmonitor.app.viewmodel.OddsHistoryItemUi
import com.matchmonitor.app.viewmodel.OddsHistoryUiState
import com.matchmonitor.app.viewmodel.RetentionSettingsUiState
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MatchMonitorUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun themeAppliesRtlLayoutDirection_andHomeScreenShowsLiveWarningAndActions() {
        var observedDirection: LayoutDirection? = null
        var startClicked = false
        var stopClicked = false

        composeRule.setContent {
            MatchMonitorTheme {
                observedDirection = LocalLayoutDirection.current
                HomeScreen(
                    uiState = HomeUiState(
                        retentionConfig = RetentionConfig(mode = RetentionMode.LIVE),
                        matchCount = 4,
                        scoringEventCount = 12,
                        oddsChangeCount = 9,
                        observationCount = 25
                    ),
                    onStartMonitoring = { startClicked = true },
                    onStopCapture = { stopClicked = true },
                    onEndSessionAndClearLiveMemory = {},
                    onRequestAccessibilitySettings = {},
                    onRequestMediaProjection = {},
                    onRequestNotificationsPermission = {},
                    onRefreshStatus = {},
                    onNavigateToMatchDetail = {},
                    onNavigateToScoringEvents = {},
                    onNavigateToOddsHistory = {},
                    onNavigateToRetentionSettings = {},
                    onNavigateToMonitoringSettings = {}
                )
            }
        }

        assertEquals(LayoutDirection.Rtl, observedDirection)
        composeRule.onNodeWithText("پایشگر هوشمند مسابقات").assertIsDisplayed()
        composeRule.onNodeWithText("هشدار حالت زنده (فقط RAM — بدون ذخیره روی دیسک)").assertIsDisplayed()
        composeRule.onNodeWithText("شروع پایش").performClick()
        composeRule.onNodeWithText("توقف موقت پایش").performClick()
        assertTrue(startClicked)
        assertTrue(stopClicked)
    }

    @Test
    fun matchesListScreen_displaysPersianMatchAndTriggersSelection() {
        var selectedMatchId: String? = null
        val sampleMatch = MatchRecord(
            matchId = "m-persian-1",
            canonicalMatchKey = "gorgan::zobahan",
            sessionId = "s-1",
            packageName = "com.example.targetapp.demo",
            title = "لیگ برتر بسکتبال",
            homeTeamName = "شهرداری گرگان",
            awayTeamName = "ذوب‌آهن اصفهان",
            status = MatchStatus.IN_PROGRESS,
            currentQuarter = QuarterSegment.Q3,
            homeScore = 54,
            awayScore = 48,
            startedWallMs = 1_766_000_000_000L,
            startedWallIso = "2026-12-18T10:00:00.000Z",
            startedMonoNs = 1_000_000L,
            lastObservedWallMs = 1_766_000_060_000L,
            lastObservedWallIso = "2026-12-18T10:01:00.000Z",
            lastObservedMonoNs = 61_000_000_000L
        )

        composeRule.setContent {
            MatchMonitorTheme {
                MatchesListScreen(
                    uiState = MatchesUiState(
                        totalMatchesCount = 1,
                        items = listOf(MatchListItemUi(sampleMatch, scoringEventCount = 5, oddsChangeCount = 3))
                    ),
                    onSearchQueryChange = {},
                    onStatusFilterChange = {},
                    onSelectMatch = { selectedMatchId = it }
                )
            }
        }

        composeRule.onNodeWithText("شهرداری گرگان  54 - 48  ذوب‌آهن اصفهان").assertIsDisplayed()
        composeRule.onNodeWithText("شهرداری گرگان  54 - 48  ذوب‌آهن اصفهان").performClick()
        assertEquals("m-persian-1", selectedMatchId)
    }

    @Test
    fun retentionSettingsScreen_showsConfirmationDialogBeforeLiveSwitch() {
        var confirmedLiveSwitch = false
        composeRule.setContent {
            MatchMonitorTheme {
                RetentionSettingsScreen(
                    uiState = RetentionSettingsUiState(config = RetentionConfig(mode = RetentionMode.ARCHIVE)),
                    onSwitchToArchive = {},
                    onConfirmSwitchToLive = { confirmedLiveSwitch = true },
                    onSaveRetentionAndCaps = { _, _, _, _ -> },
                    onDeleteAllData = {}
                )
            }
        }

        composeRule.onNodeWithText("حالت زنده (فقط RAM)").performClick()
        composeRule.onNodeWithText("تایید تغییر به حالت زنده (فقط RAM)").assertIsDisplayed()
        composeRule.onNodeWithText("بله، فعال‌سازی حالت زنده (فقط RAM)").performClick()
        assertTrue(confirmedLiveSwitch)
    }

    @Test
    fun monitoringSettingsScreen_showsConsentDialogBeforeMediaProjection() {
        composeRule.setContent {
            MatchMonitorTheme {
                MonitoringSettingsScreen(
                    uiState = MonitoringSettingsUiState(),
                    onAddTargetPackage = {},
                    onRemoveTargetPackage = {},
                    onOcrFallbackChange = {},
                    onAutoStartChange = {},
                    onDebounceSave = {},
                    onSaveOddsKeywords = {},
                    onSaveParserRulesJson = {},
                    onResetParserRules = {},
                    onRequestAccessibilitySettings = {},
                    onRequestMediaProjection = {},
                    onRunTwoMatchScenario = {},
                    onRunBulk92Scenario = {}
                )
            }
        }

        composeRule.onNodeWithText("مجوز MediaProjection").performScrollTo().performClick()
        composeRule.onNodeWithText("رضایت MediaProjection برای OCR محلی").assertIsDisplayed()
    }

    @Test
    fun monitoringSettingsScreen_showsBrowserChipsAndInvokesBrowserCallbacks() {
        var toggledBrowser: String? = null
        var savedDomains: String? = null

        composeRule.setContent {
            MatchMonitorTheme {
                MonitoringSettingsScreen(
                    uiState = MonitoringSettingsUiState(),
                    onAddTargetPackage = {},
                    onRemoveTargetPackage = {},
                    onOcrFallbackChange = {},
                    onAutoStartChange = {},
                    onDebounceSave = {},
                    onSaveOddsKeywords = {},
                    onSaveParserRulesJson = {},
                    onResetParserRules = {},
                    onRequestAccessibilitySettings = {},
                    onRequestMediaProjection = {},
                    onRunTwoMatchScenario = {},
                    onRunBulk92Scenario = {},
                    onToggleBrowserPackage = { toggledBrowser = it },
                    onSaveAllowedBrowserDomains = { savedDomains = it }
                )
            }
        }

        composeRule.onNodeWithText("✓ گوگل کروم (Chrome)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("فایرفاکس (Firefox)").performScrollTo().performClick()
        assertEquals("org.mozilla.firefox", toggledBrowser)

        composeRule.onNodeWithText("ذخیره دامنه‌ها").performScrollTo().performClick()
        assertTrue(savedDomains != null && savedDomains!!.contains("1xbet"))
    }

    @Test
    fun chatbotScreen_showsLiveBadgeAndBatchProgress() {
        composeRule.setContent {
            MatchMonitorTheme {
                ChatbotScreen(
                    uiState = ChatbotUiState(
                        retentionConfig = RetentionConfig(mode = RetentionMode.LIVE),
                        isAnalyzing = true,
                        batchCurrent = 3,
                        batchTotal = 7
                    ),
                    onScopeAllSelected = {},
                    onSelectMatch = {},
                    onSendQuestion = {},
                    onClearChat = {}
                )
            }
        }

        composeRule.onNodeWithText("در حال پردازش دسته‌ای: دسته 3 از 7...").assertIsDisplayed()
    }

    @Test
    fun oddsHistoryScreen_selectsOverallQuarterChipAndHighlightsProperly() {
        var clickedQuarter: QuarterSegment? = QuarterSegment.UNKNOWN
        val overallOdds = OddsHistoryRecord(
            oddsId = "odds-overall-1",
            matchId = "m-1",
            sessionId = "s-1",
            quarter = QuarterSegment.OVERALL,
            marketName = "برنده مسابقه",
            selectionName = "شهرداری گرگان",
            oddsValueRaw = "1.75",
            oddsValueNumeric = 1.75,
            previousOddsRaw = "1.85",
            previousOddsNumeric = 1.85,
            newOddsRaw = "1.75",
            newOddsNumeric = 1.75,
            sequenceIndex = 1,
            observedWallMs = 1_766_000_000_000L,
            observedWallIso = "2026-12-18T10:00:00.000Z",
            observedMonoNs = 10_000_000L
        )

        composeRule.setContent {
            MatchMonitorTheme {
                OddsHistoryScreen(
                    uiState = OddsHistoryUiState(
                        selectedQuarter = QuarterSegment.OVERALL,
                        items = listOf(OddsHistoryItemUi(overallOdds, "شهرداری گرگان - ذوب‌آهن"))
                    ),
                    onSelectMatch = {},
                    onSelectQuarter = { clickedQuarter = it },
                    onSelectMarket = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNode(hasText("کلی") and hasClickAction()).assertIsSelected()
        composeRule.onNode(hasText("همه بخش‌ها") and hasClickAction()).assertIsNotSelected()
        composeRule.onNode(hasText("کوارتر ۱") and hasClickAction()).assertIsNotSelected()
        composeRule.onNode(hasText("کلی") and hasClickAction()).performClick()
        assertEquals(QuarterSegment.OVERALL, clickedQuarter)
        composeRule.onNodeWithText("برنده مسابقه — شهرداری گرگان").assertIsDisplayed()
    }

    @Test
    fun matchDetailScreen_switchesBetweenOverallAndQ1ToQ4Tabs() {
        var selectedSegment: QuarterSegment? = null
        val match = MatchRecord(
            matchId = "m-detail-1",
            canonicalMatchKey = "gorgan::mahram",
            sessionId = "s-1",
            packageName = "com.example.targetapp.demo",
            title = "لیگ برتر بسکتبال",
            homeTeamName = "شهرداری گرگان",
            awayTeamName = "مهرام تهران",
            status = MatchStatus.IN_PROGRESS,
            currentQuarter = QuarterSegment.Q2,
            homeScore = 36,
            awayScore = 33,
            startedWallMs = 1_766_000_000_000L,
            startedWallIso = "2026-12-18T10:00:00.000Z",
            startedMonoNs = 1_000_000L,
            lastObservedWallMs = 1_766_000_060_000L,
            lastObservedWallIso = "2026-12-18T10:01:00.000Z",
            lastObservedMonoNs = 61_000_000_000L
        )

        composeRule.setContent {
            MatchMonitorTheme {
                MatchDetailScreen(
                    uiState = MatchDetailUiState(
                        matchId = match.matchId,
                        match = match,
                        selectedSegment = QuarterSegment.OVERALL
                    ),
                    onSelectSegment = { selectedSegment = it },
                    onOpenScoringEvents = { _, _ -> },
                    onOpenOddsHistory = { _, _ -> },
                    onAskChatbotForMatch = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        composeRule.onNode(hasText("کلی") and hasClickAction()).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasText("کوارتر ۱") and hasClickAction()).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasText("کوارتر ۲") and hasClickAction()).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasText("کوارتر ۳") and hasClickAction()).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasText("کوارتر ۴") and hasClickAction()).performScrollTo().assertIsDisplayed()

        composeRule.onNode(hasText("کوارتر ۲") and hasClickAction()).performScrollTo().performClick()
        assertEquals(QuarterSegment.Q2, selectedSegment)
    }
}
