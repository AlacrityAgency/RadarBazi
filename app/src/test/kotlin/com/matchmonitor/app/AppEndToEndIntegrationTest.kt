package com.matchmonitor.app

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.matchmonitor.app.viewmodel.AiProvidersViewModel
import com.matchmonitor.app.viewmodel.ChatbotViewModel
import com.matchmonitor.app.viewmodel.MatchDetailViewModel
import com.matchmonitor.app.viewmodel.MatchesViewModel
import com.matchmonitor.app.viewmodel.MonitoringSettingsViewModel
import com.matchmonitor.app.viewmodel.OddsHistoryViewModel
import com.matchmonitor.app.viewmodel.RetentionSettingsViewModel
import com.matchmonitor.app.viewmodel.ScoringEventsViewModel
import com.matchmonitor.core.ai.adapter.AiAdapterRegistry
import com.matchmonitor.core.data.local.MatchMonitorDatabase
import com.matchmonitor.core.data.worker.ArchiveCleanupScheduler
import com.matchmonitor.core.extraction.simulation.SimulationEngine
import com.matchmonitor.core.model.AiProviderConfigRepository
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.ChatbotEngine
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MonitoringConfigRepository
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.SecretStore
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class)
class AppEndToEndIntegrationTest {

    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var matchRepository: MatchRepository
    @Inject lateinit var configRepository: MonitoringConfigRepository
    @Inject lateinit var stateController: MonitoringStateController
    @Inject lateinit var secretStore: SecretStore
    @Inject lateinit var aiProviderRepo: AiProviderConfigRepository
    @Inject lateinit var simulationEngine: SimulationEngine
    @Inject lateinit var chatbotEngine: ChatbotEngine
    @Inject lateinit var adapterRegistry: AiAdapterRegistry
    @Inject lateinit var clockProvider: ClockProvider
    @Inject lateinit var archiveCleanupScheduler: ArchiveCleanupScheduler

    private lateinit var context: Context
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(MatchMonitorDatabase.DATABASE_NAME)
        context.getSharedPreferences("match_monitor_retention_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("match_monitor_monitoring_config", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("EncryptedSecrets", Context.MODE_PRIVATE).edit().clear().commit()
        hiltRule.inject()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun twoMatchSimulation_drivesMatchesDetailScoringAndOddsViewModels() = runBlocking {
        matchRepository.deleteAllMonitoringData()

        val monSettingsVm = MonitoringSettingsViewModel(
            configRepository = configRepository,
            stateController = stateController,
            simulationEngine = simulationEngine
        )

        monSettingsVm.runTwoMatchScenario()
        val simState = withTimeout(15_000L) {
            monSettingsVm.uiState.first { it.lastSimulationSummary != null && !it.isSimulating }
        }
        assertEquals(2, simState.lastSimulationSummary!!.distinctMatchIds.size)

        val matchesVm = MatchesViewModel(matchRepository, stateController)
        val matches = withTimeout(10_000L) {
            matchesVm.uiState.first { it.items.size == 2 }
        }
        assertEquals(2, matches.items.size)

        // Filter Persian team name
        matchesVm.updateSearchQuery("شهرداری گرگان")
        val filtered = withTimeout(10_000L) {
            matchesVm.uiState.first { it.items.size == 1 }
        }
        val gorganMatchId = filtered.items.first().match.matchId

        val detailVm = MatchDetailViewModel(
            matchRepository = matchRepository,
            stateController = stateController,
            savedStateHandle = SavedStateHandle(mapOf("matchId" to gorganMatchId))
        )
        val detailOverall = withTimeout(10_000L) {
            detailVm.uiState.first { it.match != null && it.totalScoringEventsCount >= 3 }
        }
        assertEquals(78, detailOverall.match?.homeScore)
        assertEquals(72, detailOverall.match?.awayScore)

        detailVm.selectSegment(QuarterSegment.Q1)
        val detailQ1 = withTimeout(10_000L) {
            detailVm.uiState.first { it.selectedSegment == QuarterSegment.Q1 }
        }
        assertTrue(detailQ1.filteredScoringEvents.isNotEmpty())
        assertTrue(detailQ1.filteredScoringEvents.all { it.quarter == QuarterSegment.Q1 })

        val scoringVm = ScoringEventsViewModel(
            matchRepository = matchRepository,
            savedStateHandle = SavedStateHandle(mapOf("matchId" to gorganMatchId))
        )
        val scoringState = withTimeout(10_000L) {
            scoringVm.uiState.first { it.items.isNotEmpty() }
        }
        assertTrue(scoringState.items.any { it.event.quarter == QuarterSegment.Q3 })

        val oddsVm = OddsHistoryViewModel(
            matchRepository = matchRepository,
            savedStateHandle = SavedStateHandle(mapOf("matchId" to gorganMatchId))
        )
        val oddsState = withTimeout(10_000L) {
            oddsVm.uiState.first { it.items.isNotEmpty() }
        }
        assertTrue(oddsState.items.any { it.record.previousOddsRaw != null })

        // Verify OddsHistoryViewModel preserves QuarterSegment.OVERALL instead of collapsing to null
        oddsVm.selectQuarter(QuarterSegment.OVERALL)
        val overallOddsState = withTimeout(10_000L) {
            oddsVm.uiState.first { it.selectedQuarter == QuarterSegment.OVERALL }
        }
        assertEquals(QuarterSegment.OVERALL, overallOddsState.selectedQuarter)
        assertTrue(overallOddsState.items.all { it.record.quarter == QuarterSegment.OVERALL })

        oddsVm.selectQuarter(null)
        val allOddsState = withTimeout(10_000L) {
            oddsVm.uiState.first { it.selectedQuarter == null }
        }
        assertEquals(oddsState.items.size, allOddsState.items.size)
    }

    @Test
    fun bulk92MatchSimulation_andBatchedChatbot_analyzesAllWithoutMutatingData() = runBlocking {
        matchRepository.deleteAllMonitoringData()

        val monSettingsVm = MonitoringSettingsViewModel(
            configRepository = configRepository,
            stateController = stateController,
            simulationEngine = simulationEngine
        )
        monSettingsVm.runBulk92MatchScenario(92)
        withTimeout(30_000L) {
            monSettingsVm.uiState.first { it.lastSimulationSummary != null && !it.isSimulating }
        }

        val allMatchesBefore = matchRepository.getAllMatches()
        assertEquals(92, allMatchesBefore.size)

        // Ensure offline deterministic SQL path (no live network call during unit test)
        aiProviderRepo.getProviders().forEach { p ->
            aiProviderRepo.upsertProvider(p.copy(isEnabled = false, isDefault = false), null)
        }

        val chatbotVm = ChatbotViewModel(
            matchRepository = matchRepository,
            chatbotEngine = chatbotEngine,
            clockProvider = clockProvider
        )
        chatbotVm.setScopeAllMatches(true)
        chatbotVm.sendQuestion("آمار ۲ و ۳ امتیازی و تغییرات ضرایب همه ۹۲ مسابقه را بررسی کن")

        val chatState = withTimeout(20_000L) {
            chatbotVm.uiState.first { it.messages.size >= 2 && !it.isAnalyzing && it.lastAnswerMeta != null }
        }
        assertEquals(2, chatState.messages.size)
        val answerMeta = chatState.lastAnswerMeta
        assertNotNull(answerMeta)
        assertEquals(92, answerMeta!!.analyzedMatchCount)
        assertEquals(7, answerMeta.batchCount) // ceil(92 / 15) = 7

        // Verify raw match records remain completely unmutated
        assertEquals(allMatchesBefore, matchRepository.getAllMatches())
    }

    @Test
    fun retentionSettings_liveModeSwitchAndAiProvidersTestConnection() = runBlocking {
        val retentionVm = RetentionSettingsViewModel(
            matchRepository = matchRepository,
            archiveCleanupScheduler = archiveCleanupScheduler,
            context = context
        )
        retentionVm.confirmSwitchToLive()
        val liveState = withTimeout(10_000L) {
            retentionVm.uiState.first { it.config.mode == RetentionMode.LIVE }
        }
        assertEquals(RetentionMode.LIVE, liveState.config.mode)

        // Run 2-match simulation strictly in LIVE RAM mode without creating SQLite DB
        simulationEngine.runSequentialSwitchScenario()
        assertEquals(2, matchRepository.getAllMatches().size)
        assertFalse(
            "Room DB file must NOT be created in LIVE mode",
            context.getDatabasePath(MatchMonitorDatabase.DATABASE_NAME).exists()
        )

        matchRepository.endSessionAndClearLiveMemory()
        assertTrue(matchRepository.getAllMatches().isEmpty())

        // Test AiProvidersViewModel + MockWebServer connection test
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"id":"chatcmpl-1","model":"gpt-4o-mini","choices":[{"message":{"content":"OK"}}]}""")
        )
        server.start()
        try {
            val aiVm = AiProvidersViewModel(
                providerConfigRepository = aiProviderRepo,
                secretStore = secretStore,
                adapterRegistry = adapterRegistry
            )
            val initial = withTimeout(10_000L) {
                aiVm.uiState.first { it.providers.isNotEmpty() }
            }
            assertEquals(1, initial.providers.size)
            val kaya = initial.providers.single().config
                .copy(baseUrl = server.url("/").toString(), isEnabled = true, isDefault = true)

            aiVm.saveProvider(kaya, "sk-mock-secret-999")
            withTimeout(10_000L) {
                aiVm.uiState.first { state ->
                    state.providers.any { it.config.id == kaya.id && it.hasApiKeyStored }
                }
            }
            aiVm.testConnection(kaya)

            val afterTest = withTimeout(10_000L) {
                aiVm.uiState.first { state ->
                    state.providers.any { it.config.id == kaya.id && it.lastTestResult != null }
                }
            }
            val item = afterTest.providers.first { it.config.id == kaya.id }
            assertTrue(item.hasApiKeyStored)
            assertTrue(item.lastTestResult!!.isSuccess)
            assertFalse(item.isTesting)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun chatbotViewModel_sendQuestionWithMockWebServer_avoidsDuplicateUserTurnsAndRendersAssistantResponse() = runBlocking {
        matchRepository.deleteAllMonitoringData()
        simulationEngine.runSequentialSwitchScenario()

        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"id":"cmpl-1","model":"gpt-4o-mini","choices":[{"message":{"content":"پاسخ اول: شهرداری گرگان با ۷۸ بر ۷۲ پیروز شد."}}]}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"id":"cmpl-2","model":"gpt-4o-mini","choices":[{"message":{"content":"پاسخ دوم: اولین امتیاز در کوارتر ۱ ثبت شد."}}]}""")
        )
        server.start()
        try {
            val defaultProvider = aiProviderRepo.getProviders()
                .first()
                .copy(
                    baseUrl = server.url("/").toString(),
                    isEnabled = true,
                    isDefault = true,
                    timeoutSeconds = 20
                )
            aiProviderRepo.upsertProvider(defaultProvider, "sk-chatbot-test-key")

            val chatbotVm = ChatbotViewModel(
                matchRepository = matchRepository,
                chatbotEngine = chatbotEngine,
                clockProvider = clockProvider
            )
            chatbotVm.setScopeAllMatches(true)

            chatbotVm.sendQuestion("نتیجه مسابقه شهرداری گرگان چه شد؟")
            val afterFirst = withTimeout(15_000L) {
                chatbotVm.uiState.first { it.messages.size == 2 && !it.isAnalyzing && it.lastAnswerMeta != null }
            }
            assertFalse(afterFirst.lastAnswerMeta!!.isLocalFallback)
            assertTrue(afterFirst.messages[1].content.contains("پاسخ اول: شهرداری گرگان"))

            // Follow-up turn tests recent turn continuity + verifies no duplicate consecutive user role
            chatbotVm.sendQuestion("اولین امتیاز چه زمانی بود؟")
            val afterSecond = withTimeout(15_000L) {
                chatbotVm.uiState.first { it.messages.size == 4 && !it.isAnalyzing }
            }
            assertEquals(4, afterSecond.messages.size)
            assertTrue(afterSecond.messages[3].content.contains("پاسخ دوم: اولین امتیاز"))

            repeat(2) { idx ->
                val recorded = server.takeRequest()
                val reqJson = Json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
                val messages = reqJson["messages"]!!.jsonArray
                val roles = messages.map { it.jsonObject["role"]!!.jsonPrimitive.content }
                assertEquals("user", roles.last())
                for (i in 1 until roles.size) {
                    assertFalse(
                        "Request #${idx + 1} has consecutive duplicate user roles: $roles",
                        roles[i - 1] == "user" && roles[i] == "user"
                    )
                }
            }
        } finally {
            server.shutdown()
        }
    }
}
