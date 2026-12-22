package com.matchmonitor.app.acceptance

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.matchmonitor.core.ai.adapter.AiAdapterRegistry
import com.matchmonitor.core.data.di.DataModule
import com.matchmonitor.core.data.local.MatchMonitorDatabase
import com.matchmonitor.core.data.memory.LiveMemoryStore
import com.matchmonitor.core.data.repository.DualModeMatchRepository
import com.matchmonitor.core.data.repository.RetentionPreferences
import com.matchmonitor.core.data.time.AndroidClockProvider
import com.matchmonitor.core.extraction.model.NodeBounds
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.extraction.ocr.MediaProjectionController
import com.matchmonitor.core.extraction.ocr.OcrFallbackEngine
import com.matchmonitor.core.extraction.ocr.OcrRecognizer
import com.matchmonitor.core.extraction.parser.MatchScreenParser
import com.matchmonitor.core.extraction.simulation.SimulationEngine
import com.matchmonitor.core.extraction.simulation.SimulationFixtures
import com.matchmonitor.core.extraction.tracker.SequentialMatchTracker
import com.matchmonitor.core.model.AiProviderConfigRepository
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.ChatbotEngine
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.MonitoringConfigRepository
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionConfig
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.SecretStore
import com.matchmonitor.core.model.TimeSnapshot
import dagger.Lazy
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import javax.inject.Inject

/**
 * Black-box acceptance suite mapping directly to the Acceptance Criteria in ORIGINAL_REQUEST.md.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class)
class MatchMonitorAcceptanceTest {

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

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(MatchMonitorDatabase.DATABASE_NAME)
        context.getSharedPreferences("match_monitor_retention_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("match_monitor_monitoring_config", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("EncryptedSecrets", Context.MODE_PRIVATE).edit().clear().commit()
        hiltRule.inject()
    }

    private fun resolveProjectRoot(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").exists() && File(dir, "docs").exists()) {
                return dir
            }
            dir = dir.parentFile
        }
        error("Unable to locate match_monitor project root from ${File(".").absolutePath}")
    }

    @Test
    fun ac01_architectureManifestAndReadOnlyAccessibilityInvariants_hold() {
        val root = resolveProjectRoot()

        // :core:model must contain zero android.* imports
        val modelSrc = File(root, "core/model/src/main/kotlin")
        assertTrue(modelSrc.exists())
        val androidImports = modelSrc.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("import android.") }
            .map { it.name }
            .toList()
        assertEquals(":core:model must stay pure Kotlin without android.* imports", emptyList<String>(), androidImports)

        // Read-only Accessibility config check
        val a11yXml = File(root, "core/extraction/src/main/res/xml/accessibility_service_config.xml").readText()
        assertTrue(a11yXml.contains("""android:canPerformGestures="false""""))
        assertTrue(a11yXml.contains("""android:canRetrieveWindowContent="true""""))
        assertFalse(a11yXml.contains("typeViewClicked"))

        // Zero performAction or dispatchGesture calls in extraction or app production sources
        listOf(File(root, "core/extraction/src/main/kotlin"), File(root, "app/src/main/kotlin")).forEach { srcDir ->
            val forbidden = srcDir.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .filter { txt ->
                    val content = txt.readText()
                    content.contains("performAction(") || content.contains("dispatchGesture(")
                }
                .map { it.name }
                .toList()
            assertEquals("Zero synthetic input injection allowed in ${srcDir.path}", emptyList<String>(), forbidden)
        }

        // App manifest: allowBackup=false and no ad/analytics/location permissions
        val appManifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        assertTrue(appManifest.contains("""android:allowBackup="false""""))
        assertFalse(appManifest.contains("ACCESS_FINE_LOCATION"))
        assertFalse(appManifest.contains("AD_ID"))
    }

    @Test
    fun ac02_ocrFallbackEngine_respectsConfigSufficiencyAndConsentGates() = runBlocking {
        var ocrInvoked = false
        val fakeRecognizer = object : OcrRecognizer {
            override suspend fun recognize(
                bitmap: android.graphics.Bitmap,
                packageName: String,
                observedAt: TimeSnapshot
            ): ScreenSnapshot {
                ocrInvoked = true
                return ScreenSnapshot(
                    packageName = packageName,
                    sourceMethod = ObservationSource.OCR_MLKIT,
                    rootNode = UiNodeSnapshot(text = "Home 10 - 8 Away"),
                    observedAt = observedAt
                )
            }
        }
        val projectionController = MediaProjectionController(context, stateController)
        val engine = OcrFallbackEngine(projectionController, fakeRecognizer, clockProvider)

        val emptyA11y = ScreenSnapshot(
            packageName = SimulationFixtures.DEFAULT_SIM_PACKAGE,
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = UiNodeSnapshot(),
            observedAt = clockProvider.now()
        )
        val richA11y = ScreenSnapshot(
            packageName = SimulationFixtures.DEFAULT_SIM_PACKAGE,
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = UiNodeSnapshot(text = "شهرداری گرگان 74 - 68 ذوب‌آهن"),
            observedAt = clockProvider.now()
        )

        // 1. Disabled in config -> never runs OCR
        assertNull(
            engine.tryCaptureFallback(
                SimulationFixtures.DEFAULT_SIM_PACKAGE,
                emptyA11y,
                MonitoringConfig(ocrFallbackEnabled = false)
            )
        )
        // 2. Sufficient Accessibility text -> never runs OCR
        assertNull(
            engine.tryCaptureFallback(
                SimulationFixtures.DEFAULT_SIM_PACKAGE,
                richA11y,
                MonitoringConfig(ocrFallbackEnabled = true)
            )
        )
        // 3. Insufficient Accessibility text without MediaProjection consent -> never runs OCR
        assertFalse(projectionController.hasActiveProjection())
        assertNull(
            engine.tryCaptureFallback(
                SimulationFixtures.DEFAULT_SIM_PACKAGE,
                emptyA11y,
                MonitoringConfig(ocrFallbackEnabled = true)
            )
        )
        assertFalse(ocrInvoked)
    }

    @Test
    fun ac03_persianAndEnglishExtraction_preservesLabelsNumericFieldsAndClock() {
        val parser = MatchScreenParser()
        val mixedNode = UiNodeSnapshot(
            children = listOf(
                UiNodeSnapshot(text = "لیگ برتر بسکتبال - Week 12", viewIdResourceName = "com.app:id/tv_title"),
                UiNodeSnapshot(text = "میزبان", bounds = NodeBounds(700, 100, 950, 140)),
                UiNodeSnapshot(text = "شهرداری گرگان", bounds = NodeBounds(350, 100, 680, 140)),
                UiNodeSnapshot(text = "میهمان", bounds = NodeBounds(700, 170, 950, 210)),
                UiNodeSnapshot(text = "Tehran Eagles", bounds = NodeBounds(350, 170, 680, 210)),
                UiNodeSnapshot(text = "امتیاز میزبان: ۸۱"),
                UiNodeSnapshot(text = "Away Score: 77"),
                UiNodeSnapshot(text = "کوارتر ۴"),
                UiNodeSnapshot(text = "01:18", viewIdResourceName = "com.app:id/tv_clock"),
                UiNodeSnapshot(text = "در حال برگزاری"),
                UiNodeSnapshot(text = "ضریب برد میزبان: ۱.۴۵"),
                UiNodeSnapshot(text = "مالکیت توپ: ۵۸٪"),
                UiNodeSnapshot(text = "پرتاب موفق: ۱۴/۲۳")
            )
        )
        val parsed = parser.parse(
            ScreenSnapshot(
                packageName = SimulationFixtures.DEFAULT_SIM_PACKAGE,
                sourceMethod = ObservationSource.SIMULATION,
                rootNode = mixedNode,
                observedAt = clockProvider.now(),
                isRtlHint = true
            )
        )

        assertTrue(parsed.hasIdentifiableTeams)
        assertEquals("شهرداری گرگان", parsed.homeTeamName)
        assertEquals("Tehran Eagles", parsed.awayTeamName)
        assertEquals(81, parsed.homeScore)
        assertEquals(77, parsed.awayScore)
        assertEquals(QuarterSegment.Q4, parsed.quarter)
        assertEquals(MatchStatus.IN_PROGRESS, parsed.status)
        assertEquals("01:18", parsed.sourceReportedClock)
        assertEquals(1, parsed.matchMinute)
        assertEquals(18, parsed.matchSecond)
        assertTrue(parsed.extractedNumbers.percentages.contains(58.0))
        assertTrue(parsed.extractedNumbers.ratios.contains(14 to 23))
        assertTrue(parsed.extractedNumbers.odds.contains(1.45))
        assertTrue(parsed.labeledPairs.any { it.label == "میزبان" && it.value == "شهرداری گرگان" })
        assertTrue(parsed.labeledPairs.any { it.label == "ضریب برد میزبان" && it.value == "۱.۴۵" })
    }

    @Test
    fun ac04_ac05_archivePersistsAcrossDbRestart_andResumesMatchWithoutOverwriting() = runBlocking {
        val retentionPrefs = RetentionPreferences(context)
        val defaultConfig = RetentionConfig()
        assertEquals(14, defaultConfig.archiveRetentionDays)

        val db1 = DataModule.provideMatchMonitorDatabase(context)
        val repo1 = DualModeMatchRepository(
            context = context,
            databaseLazy = Lazy { db1 },
            liveMemoryStore = LiveMemoryStore(),
            retentionPreferences = retentionPrefs,
            clockProvider = AndroidClockProvider()
        )
        repo1.setRetentionMode(RetentionMode.ARCHIVE)
        val tracker1 = SequentialMatchTracker(MatchScreenParser(), repo1, clockProvider, stateController)
        val sim1 = SimulationEngine(tracker1, repo1, configRepository, clockProvider)

        val summary = sim1.runSequentialSwitchScenario()
        assertEquals(2, summary.distinctMatchIds.size)
        val gorganBefore = repo1.getAllMatches().first { it.homeTeamName == "شهرداری گرگان" }
        val mahramBefore = repo1.getAllMatches().first { it.homeTeamName == "مهرام تهران" }
        assertNotEquals(gorganBefore.matchId, mahramBefore.matchId)
        val gorganEventsBefore = repo1.getScoringEvents(gorganBefore.matchId)
        val gorganOddsBefore = repo1.getOddsHistory(gorganBefore.matchId)
        val gorganQuartersBefore = repo1.getQuarterSummaries(gorganBefore.matchId)
        assertTrue(gorganEventsBefore.isNotEmpty())
        assertTrue(gorganOddsBefore.isNotEmpty())
        assertTrue(gorganQuartersBefore.any { it.quarter == QuarterSegment.Q1 })
        assertTrue(gorganQuartersBefore.any { it.quarter == QuarterSegment.Q3 })
        assertTrue(gorganEventsBefore.all { it.observedMonoNs > 0L && it.observedWallIso.endsWith("Z") })
        db1.javaClass.getMethod("close").invoke(db1)

        // Reopen DB from disk (simulates process restart)
        assertTrue(context.getDatabasePath(MatchMonitorDatabase.DATABASE_NAME).exists())
        val db2 = DataModule.provideMatchMonitorDatabase(context)
        try {
            val repo2 = DualModeMatchRepository(
                context = context,
                databaseLazy = Lazy { db2 },
                liveMemoryStore = LiveMemoryStore(),
                retentionPreferences = retentionPrefs,
                clockProvider = AndroidClockProvider()
            )
            val restoredMatch = repo2.getMatchById(gorganBefore.matchId)
            assertNotNull(restoredMatch)
            assertEquals(gorganBefore.homeScore, restoredMatch?.homeScore)
            assertEquals(gorganBefore.awayScore, restoredMatch?.awayScore)
            assertEquals(gorganEventsBefore.size, repo2.getScoringEvents(gorganBefore.matchId).size)
            assertEquals(gorganOddsBefore.size, repo2.getOddsHistory(gorganBefore.matchId).size)
            assertEquals(gorganQuartersBefore.size, repo2.getQuarterSummaries(gorganBefore.matchId).size)

            // Full user deletion wipes match data without touching AI provider config table
            repo2.deleteAllMonitoringData()
            assertTrue(repo2.getAllMatches().isEmpty())
            assertTrue(repo2.getObservations().isEmpty())
            assertTrue(repo2.observeSessions().first().isEmpty())
        } finally {
            db2.javaClass.getMethod("close").invoke(db2)
            context.deleteDatabase(MatchMonitorDatabase.DATABASE_NAME)
        }
    }

    @Test
    fun ac06_liveModeWritesZeroSqliteFiles_keepsRamReadableOnPause_clearsOnEnd() = runBlocking {
        matchRepository.setRetentionMode(RetentionMode.LIVE)
        simulationEngine.runSequentialSwitchScenario()

        // Pause capture: RAM remains readable and Room DB file does not exist
        matchRepository.stopCapturePauseSession()
        assertEquals(2, matchRepository.getAllMatches().size)
        val dbFile = context.getDatabasePath(MatchMonitorDatabase.DATABASE_NAME)
        assertFalse(
            "SQLite DB file must NOT exist during LIVE mode ingestion/pause",
            dbFile.exists()
        )

        // Append chat message in LIVE mode: still zero disk writes
        val now = clockProvider.now()
        matchRepository.appendChatMessage(
            com.matchmonitor.core.model.ChatMessageRecord(
                messageId = "live-chat-1",
                role = com.matchmonitor.core.model.ChatRole.USER,
                content = "اولین و آخرین امتیازآور را بگو",
                createdWallMs = now.wallMs,
                createdWallIso = now.wallIso,
                createdMonoNs = now.monoNs
            )
        )
        assertFalse("Appending chat in LIVE mode must NOT create SQLite DB", dbFile.exists())

        // Chatbot query works against LIVE RAM; if DB is opened solely to read AI provider config,
        // zero screen/match/event/odds/observation/session/chat rows may exist on disk.
        val answer = chatbotEngine.ask(question = "اولین و آخرین امتیازآور را بگو")
        assertEquals(2, answer.analyzedMatchCount)
        if (dbFile.exists()) {
            val sqlite = android.database.sqlite.SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                android.database.sqlite.SQLiteDatabase.OPEN_READONLY
            )
            sqlite.use { db ->
                listOf(
                    "matches",
                    "match_quarters",
                    "scoring_events",
                    "odds_history",
                    "observations",
                    "monitoring_sessions",
                    "chat_messages"
                ).forEach { table ->
                    db.rawQuery("SELECT COUNT(*) FROM $table", null).use { cursor ->
                        assertTrue(cursor.moveToFirst())
                        assertEquals("Table $table must have 0 rows on disk in LIVE mode", 0, cursor.getInt(0))
                    }
                }
            }
        }

        // Explicit session end wipes RAM
        matchRepository.endSessionAndClearLiveMemory()
        assertTrue(matchRepository.getAllMatches().isEmpty())
        assertTrue(matchRepository.getChatMessages().isEmpty())
    }

    @Test
    fun ac07_ac08_multiProviderSwitchingAndBatched92MatchSqlChatbot_doNotMutateOrGuess() = runBlocking {
        matchRepository.setRetentionMode(RetentionMode.ARCHIVE)
        matchRepository.deleteAllMonitoringData()

        // Seed 92 sequential simulated matches into real Room SQLite
        val bulkSummary = simulationEngine.runBulkSequentialScenario(matchCount = 92)
        assertEquals(92, bulkSummary.distinctMatchIds.size)

        val snapshotMatches = matchRepository.getAllMatches()
        assertEquals(92, snapshotMatches.size)
        val firstMatchId = snapshotMatches.first().matchId
        val snapshotEventsFirst = matchRepository.getScoringEvents(firstMatchId)
        val snapshotOddsFirst = matchRepository.getOddsHistory(firstMatchId)

        val server = MockWebServer()
        server.start()
        try {
            val initialProviders = aiProviderRepo.getProviders()
            assertEquals(1, initialProviders.size)
            assertEquals("deepseek/deepseek-v4.1-flash-1214", initialProviders.single().modelId)

            val openAi = com.matchmonitor.app.viewmodel.AiProvidersViewModel.templateForType(AiProviderType.OPENAI).copy(
                id = "openai-added",
                baseUrl = server.url("/v1").toString(),
                isEnabled = true,
                isDefault = true,
                apiKeyAlias = "ai_key_openai-added"
            )
            val gemini = com.matchmonitor.app.viewmodel.AiProvidersViewModel.templateForType(AiProviderType.GEMINI).copy(
                id = "gemini-added",
                baseUrl = server.url("/v1beta").toString(),
                isEnabled = true,
                isDefault = false,
                apiKeyAlias = "ai_key_gemini-added"
            )
            val claude = com.matchmonitor.app.viewmodel.AiProvidersViewModel.templateForType(AiProviderType.CLAUDE).copy(
                id = "claude-added",
                baseUrl = server.url("/").toString(),
                isEnabled = true,
                isDefault = false,
                apiKeyAlias = "ai_key_claude-added"
            )

            aiProviderRepo.upsertProvider(openAi, "sk-openai-acc")
            aiProviderRepo.upsertProvider(gemini, "AIza-gemini-acc")
            aiProviderRepo.upsertProvider(claude, "sk-ant-claude-acc")

            // Verify Keystore secret storage
            assertEquals("sk-openai-acc", secretStore.getSecret(openAi.apiKeyAlias))
            assertEquals("AIza-gemini-acc", secretStore.getSecret(gemini.apiKeyAlias))
            assertEquals("sk-ant-claude-acc", secretStore.getSecret(claude.apiKeyAlias))

            // 1. Test connection on OpenAI
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"OK"}}]}"""))
            val openAiConn = adapterRegistry.get(AiProviderType.OPENAI)
                .testConnection(openAi, secretStore.getSecret(openAi.apiKeyAlias)!!)
            assertTrue(openAiConn.isSuccess)
            assertEquals("/v1/chat/completions", server.takeRequest().path)

            // 2. Runtime switch to Gemini -> single-match query
            aiProviderRepo.setDefaultProvider(gemini.id)
            assertEquals(gemini.id, aiProviderRepo.getDefaultActiveProvider()?.id)
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""{"candidates":[{"content":{"parts":[{"text":"تحلیل جمنای تک‌مسابقه"}]}}]}""")
            )
            val singleAnswer = chatbotEngine.ask(
                question = "ترتیب امتیازات این مسابقه چیست؟",
                scopeMatchIds = listOf(firstMatchId),
                batchSize = 15
            )
            assertFalse(singleAnswer.isLocalFallback)
            assertEquals(1, singleAnswer.analyzedMatchCount)
            assertEquals(1, singleAnswer.batchCount)
            val geminiReq = server.takeRequest()
            assertTrue(geminiReq.path!!.startsWith("/v1beta/models/"))
            assertNotNull(geminiReq.getHeader("x-goog-api-key"))

            // 3. Runtime switch to Claude -> 92-match batched SQL analysis (7 batches + 1 synthesis = 8 calls)
            aiProviderRepo.setDefaultProvider(claude.id)
            assertEquals(claude.id, aiProviderRepo.getDefaultActiveProvider()?.id)
            repeat(7) { idx ->
                server.enqueue(
                    MockResponse().setResponseCode(200)
                        .setBody("""{"content":[{"type":"text","text":"خلاصه دسته ${idx + 1}"}]}""")
                )
            }
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""{"content":[{"type":"text","text":"تحلیل کلود ۹۲ مسابقه"}]}""")
            )

            val progress = mutableListOf<Pair<Int, Int>>()
            val bulkAnswer = chatbotEngine.ask(
                question = "آمار ۲ و ۳ امتیازی و فواصل تغییرات ضرایب همه ۹۲ مسابقه را بررسی کن",
                scopeMatchIds = emptyList(),
                batchSize = 15,
                onBatchProgress = { cur, tot -> progress += cur to tot }
            )
            assertFalse(bulkAnswer.isLocalFallback)
            assertEquals(92, bulkAnswer.analyzedMatchCount)
            assertEquals(7, bulkAnswer.batchCount)
            assertEquals(listOf(1 to 7, 2 to 7, 3 to 7, 4 to 7, 5 to 7, 6 to 7, 7 to 7), progress)

            // Verify Claude headers & no-guess "نامشخص" marker in request payload
            val claudeBatchReq = server.takeRequest()
            assertEquals("/v1/messages", claudeBatchReq.path)
            assertEquals("sk-ant-claude-acc", claudeBatchReq.getHeader("x-api-key"))
            assertEquals("2023-06-01", claudeBatchReq.getHeader("anthropic-version"))
            assertTrue(claudeBatchReq.body.readUtf8().contains("نامشخص"))

            // Verify raw Room DB records were NOT mutated by chatbot analysis
            assertEquals(snapshotMatches, matchRepository.getAllMatches())
            assertEquals(snapshotEventsFirst, matchRepository.getScoringEvents(firstMatchId))
            assertEquals(snapshotOddsFirst, matchRepository.getOddsHistory(firstMatchId))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun ac09_technicalDocs_containArticle16DisclosuresAndClientHandoffChecklist() {
        val root = resolveProjectRoot()
        val archDoc = File(root, "docs/TECHNICAL_ARCHITECTURE.md").readText()
        val schemaDoc = File(root, "docs/DATABASE_SCHEMA.md").readText()
        val handoffDoc = File(root, "docs/CLIENT_HANDOFF_CHECKLIST.md").readText()

        // Article 16 disclosures
        assertTrue(archDoc.contains("Article 16"))
        assertTrue(archDoc.contains("Doze"))
        assertTrue(archDoc.contains("MIUI"))
        assertTrue(archDoc.contains("ML Kit"))
        assertTrue(archDoc.contains("MediaProjection"))
        assertTrue(archDoc.contains("No 100% Accuracy"))

        // Database schema completeness
        assertTrue(schemaDoc.contains("matches"))
        assertTrue(schemaDoc.contains("match_quarters"))
        assertTrue(schemaDoc.contains("scoring_events"))
        assertTrue(schemaDoc.contains("odds_history"))
        assertTrue(schemaDoc.contains("observations"))
        assertTrue(schemaDoc.contains("monitoring_sessions"))
        assertTrue(schemaDoc.contains("ai_provider_configs"))

        // Client handoff checklist items
        assertTrue(handoffDoc.contains("packageName"))
        assertTrue(handoffDoc.contains("uiautomator dump"))
        assertTrue(handoffDoc.contains("Q1"))
        assertTrue(handoffDoc.contains("Q4"))
        assertTrue(handoffDoc.contains("ParserRuleConfig"))
    }
}
