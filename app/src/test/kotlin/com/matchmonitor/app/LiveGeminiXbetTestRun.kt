package com.matchmonitor.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.matchmonitor.core.ai.adapter.AiAdapterRegistry
import com.matchmonitor.core.data.local.MatchMonitorDatabase
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.extraction.tracker.SequentialMatchTracker
import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.AiProviderConfigRepository
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.ChatbotEngine
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.RetentionMode
import com.matchmonitor.core.model.TimeSnapshot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import javax.inject.Inject

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class)
class LiveGeminiXbetTestRun {

    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var matchRepository: MatchRepository
    @Inject lateinit var tracker: SequentialMatchTracker
    @Inject lateinit var aiProviderRepo: AiProviderConfigRepository
    @Inject lateinit var adapterRegistry: AiAdapterRegistry
    @Inject lateinit var chatbotEngine: ChatbotEngine

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(MatchMonitorDatabase.DATABASE_NAME)
        hiltRule.inject()
    }

    @Serializable
    data class LiveRunOutput(
        val providerName: String,
        val modelId: String,
        val connectionTestSuccess: Boolean,
        val connectionStatusCode: Int?,
        val connectionLatencyMs: Long,
        val matchId: String,
        val homeTeam: String,
        val awayTeam: String,
        val totalScore: String,
        val currentQuarter: String,
        val quarterScores: Map<String, String>,
        val scoringEvents: List<String>,
        val q3OddsCount: Int,
        val q4OddsCount: Int,
        val sampleDynamicOddsEvents: List<String>,
        val question: String,
        val batchesExecuted: Int,
        val geminiAnswer: String
    )

    @Test
    fun runsFullLive1xBetExtractionAndGeminiAnalysis() = runBlocking {
        val apiKey = System.getenv("LIVE_GEMINI_API_KEY")?.trim()
        Assume.assumeTrue("Set LIVE_GEMINI_API_KEY to execute live Gemini test run", !apiKey.isNullOrBlank())

        matchRepository.setRetentionMode(RetentionMode.ARCHIVE)

        val geminiConfig = AiProviderConfig(
            id = "live-gemini-user",
            providerType = AiProviderType.GEMINI,
            displayName = "Google Gemini (Live)",
            baseUrl = "https://generativelanguage.googleapis.com",
            modelId = "gemini-3.5-flash-lite",
            endpointPath = "/v1beta/models/{model}:generateContent",
            authHeaderName = "x-goog-api-key",
            authScheme = "",
            temperature = 0.1,
            maxTokens = 1024,
            timeoutSeconds = 60,
            isEnabled = true,
            isDefault = true,
            apiKeyAlias = "live_gemini_user_key"
        )
        aiProviderRepo.upsertProvider(geminiConfig, apiKey)
        aiProviderRepo.setDefaultProvider(geminiConfig.id)

        // 1. Live connection test via production GeminiAdapter
        val adapter = adapterRegistry.get(AiProviderType.GEMINI)
        val connResult = adapter.testConnection(geminiConfig, apiKey!!)
        println("LIVE GEMINI CONNECTION TEST: success=${connResult.isSuccess}, http=${connResult.httpStatusCode}, latency=${connResult.latencyMs}ms, msg=${connResult.message}")
        assertTrue("Gemini live connection failed: ${connResult.message}", connResult.isSuccess)

        // 2. Feed 3 real 1xBet Cyber League snapshots into production SequentialMatchTracker (Room/SQLite)
        val s1 = buildXbetSnap(
            clock = "28 : 58",
            score = "68 : 51",
            breakdown = "Including Overtime, 3rd quarter, (28-18, 24-18, 16-15)",
            tab = "3rd quarter",
            handicap = listOf(
                "1 (-8.5)" to "2.93", "2 (8.5)" to "1.34",
                "1 (-6.5)" to "2.31", "2 (6.5)" to "1.53",
                "1 (-3.5)" to "1.8",  "2 (3.5)" to "2.01",
                "1 (-1.5)" to "1.416","2 (1.5)" to "2.625",
                "1 (1.5)" to "1.085", "2 (-1.5)" to "5.29"
            ),
            wallMs = 1_766_000_001_000L
        )
        val s2 = buildXbetSnap(
            clock = "29 : 12",
            score = "71 : 51",
            breakdown = "Including Overtime, 3rd quarter, (28-18, 24-18, 19-15)",
            tab = "3rd quarter",
            handicap = listOf(
                "1 (-9.5)" to "3.40", "2 (8.5)" to "1.34",
                "1 (-6.5)" to "2.31", "2 (6.5)" to "1.53",
                "1 (-3.5)" to "1.75", "2 (3.5)" to "2.01",
                "1 (-1.5)" to "1.38", "2 (1.5)" to "2.75",
                "1 (1.5)" to "1.06",  "2 (-1.5)" to "5.80"
            ),
            wallMs = 1_766_000_015_000L
        )
        val s3 = buildXbetSnap(
            clock = "35 : 50",
            score = "71 : 51",
            breakdown = "Including Overtime, 3rd quarter, (28-18, 24-18, 19-15)",
            tab = "4th quarter",
            handicap = listOf(
                "1 (-2.5)" to "1.91", "2 (2.5)" to "1.89",
                "1 (-1.5)" to "1.76", "2 (1.5)" to "2.05"
            ),
            oneXTwo = listOf("W1" to "1.55", "X" to "11", "W2" to "2.65"),
            total = listOf("Over (42.5)" to "1.85", "Under (42.5)" to "1.90"),
            wallMs = 1_766_000_040_000L
        )

        val r1 = tracker.processSnapshot(s1)
        val r2 = tracker.processSnapshot(s2)
        val r3 = tracker.processSnapshot(s3)
        val match = r3.matchRecord!!
        assertEquals(1, r2.recordedScoringEvents)

        val summaries = matchRepository.getQuarterSummaries(match.matchId)
        val events = matchRepository.getScoringEvents(match.matchId)
        val odds = matchRepository.getOddsHistory(match.matchId)
        val q3Odds = odds.filter { it.quarter == QuarterSegment.Q3 }
        val q4Odds = odds.filter { it.quarter == QuarterSegment.Q4 }

        // 3. Ask real Persian analytical question via production BatchedChatbotQueryEngine -> Live Gemini
        val question = "گزارش دقیق مسابقه New York Knicks (cyber) مقابل Miami Heat (cyber) را به فارسی خلاصه و دقیق بده: امتیاز کل و کوارترهای ۱ تا ۳، امتیازگیری ثبت‌شده، تغییرات ضرایب و گزینه‌های اضافه‌شده یا حذف‌شده در کوارتر ۳، و ضرایب ثبت‌شده زیر سربرگ کوارتر ۴؟"
        val answer = chatbotEngine.ask(question = question, scopeMatchIds = listOf(match.matchId))
        println("LIVE GEMINI ANSWER (isLocalFallback=${answer.isLocalFallback}, provider=${answer.providerUsed}, batches=${answer.batchCount}):\n${answer.content}")
        assertTrue("Expected non-empty Gemini answer", answer.content.isNotBlank())
        assertTrue("Expected live Gemini (not local fallback): ${answer.errorMessage}", !answer.isLocalFallback)

        val dynamicHighlights = odds.filter {
            it.previousOddsRaw != null || it.selectionName == "1 (-9.5)" || it.quarter == QuarterSegment.Q4
        }.take(10).map {
            "[${it.quarter.name}] ${it.marketName} | ${it.selectionName}: ${it.previousOddsRaw ?: "NEW"} -> ${it.newOddsRaw}"
        }

        val out = LiveRunOutput(
            providerName = geminiConfig.displayName,
            modelId = geminiConfig.modelId,
            connectionTestSuccess = connResult.isSuccess,
            connectionStatusCode = connResult.httpStatusCode,
            connectionLatencyMs = connResult.latencyMs,
            matchId = match.matchId,
            homeTeam = match.homeTeamName,
            awayTeam = match.awayTeamName,
            totalScore = "${match.homeScore} : ${match.awayScore}",
            currentQuarter = match.currentQuarter.name,
            quarterScores = summaries.associate { it.quarter.name to "${it.homeQuarterScore ?: "?"}-${it.awayQuarterScore ?: "?"}" },
            scoringEvents = events.map { "[${it.quarter.name} ${it.sourceReportedTime ?: ""}] ${it.scoringTeamName} +${it.pointsScored} (${it.homeScoreAfter}:${it.awayScoreAfter})" },
            q3OddsCount = q3Odds.size,
            q4OddsCount = q4Odds.size,
            sampleDynamicOddsEvents = dynamicHighlights,
            question = question,
            batchesExecuted = answer.batchCount,
            geminiAnswer = answer.content
        )

        val outFile = File("""d:\project\Alacrity\match_monitor\promo_video\live_run_result.json""")
        outFile.parentFile?.mkdirs()
        outFile.writeText(Json { prettyPrint = true }.encodeToString(out), Charsets.UTF_8)
        println("Saved live run trace to ${outFile.absolutePath}")
    }

    @Test
    fun runsFullLive1xBetExtractionAndKayaAiDeepSeekAnalysis() = runBlocking {
        val apiKey = System.getenv("LIVE_KAYAAI_API_KEY")?.trim()
        Assume.assumeTrue("Set LIVE_KAYAAI_API_KEY to execute live KayaAI DeepSeek test run", !apiKey.isNullOrBlank())

        matchRepository.setRetentionMode(RetentionMode.ARCHIVE)

        val kayaConfig = AiProviderConfig(
            id = "live-kayaai-deepseek",
            providerType = AiProviderType.OPENAI,
            displayName = "KayaAI (DeepSeek v4.1 Flash)",
            baseUrl = "https://kayaai.ir/api/v1",
            modelId = "deepseek/deepseek-v4.1-flash-1214",
            endpointPath = "chat/completions",
            authHeaderName = "Authorization",
            authScheme = "Bearer",
            temperature = 0.1,
            maxTokens = 4096,
            timeoutSeconds = 90,
            isEnabled = true,
            isDefault = true,
            apiKeyAlias = "live_kayaai_deepseek_key"
        )
        aiProviderRepo.upsertProvider(kayaConfig, apiKey)
        aiProviderRepo.setDefaultProvider(kayaConfig.id)

        // 1. Live connection test via production OpenAiAdapter
        val adapter = adapterRegistry.get(AiProviderType.OPENAI)
        val connResult = adapter.testConnection(kayaConfig, apiKey!!)
        println("LIVE KAYAAI CONNECTION TEST: success=${connResult.isSuccess}, http=${connResult.httpStatusCode}, latency=${connResult.latencyMs}ms, msg=${connResult.message}")
        assertTrue("KayaAI live connection failed: ${connResult.message}", connResult.isSuccess)

        // 2. Feed 3 real 1xBet Cyber League snapshots into production SequentialMatchTracker (Room/SQLite)
        val s1 = buildXbetSnap(
            clock = "28 : 58",
            score = "68 : 51",
            breakdown = "Including Overtime, 3rd quarter, (28-18, 24-18, 16-15)",
            tab = "3rd quarter",
            handicap = listOf(
                "1 (-8.5)" to "2.93", "2 (8.5)" to "1.34",
                "1 (-6.5)" to "2.31", "2 (6.5)" to "1.53",
                "1 (-3.5)" to "1.8",  "2 (3.5)" to "2.01",
                "1 (-1.5)" to "1.416","2 (1.5)" to "2.625",
                "1 (1.5)" to "1.085", "2 (-1.5)" to "5.29"
            ),
            wallMs = 1_766_000_001_000L
        )
        val s2 = buildXbetSnap(
            clock = "29 : 12",
            score = "71 : 51",
            breakdown = "Including Overtime, 3rd quarter, (28-18, 24-18, 19-15)",
            tab = "3rd quarter",
            handicap = listOf(
                "1 (-9.5)" to "3.40", "2 (8.5)" to "1.34",
                "1 (-6.5)" to "2.31", "2 (6.5)" to "1.53",
                "1 (-3.5)" to "1.75", "2 (3.5)" to "2.01",
                "1 (-1.5)" to "1.38", "2 (1.5)" to "2.75",
                "1 (1.5)" to "1.06",  "2 (-1.5)" to "5.80"
            ),
            wallMs = 1_766_000_015_000L
        )
        val s3 = buildXbetSnap(
            clock = "35 : 50",
            score = "71 : 51",
            breakdown = "Including Overtime, 3rd quarter, (28-18, 24-18, 19-15)",
            tab = "4th quarter",
            handicap = listOf(
                "1 (-2.5)" to "1.91", "2 (2.5)" to "1.89",
                "1 (-1.5)" to "1.76", "2 (1.5)" to "2.05"
            ),
            oneXTwo = listOf("W1" to "1.55", "X" to "11", "W2" to "2.65"),
            total = listOf("Over (42.5)" to "1.85", "Under (42.5)" to "1.90"),
            wallMs = 1_766_000_040_000L
        )

        tracker.processSnapshot(s1)
        val r2 = tracker.processSnapshot(s2)
        val r3 = tracker.processSnapshot(s3)
        val match = r3.matchRecord!!
        assertEquals(1, r2.recordedScoringEvents)

        val summaries = matchRepository.getQuarterSummaries(match.matchId)
        val events = matchRepository.getScoringEvents(match.matchId)
        val odds = matchRepository.getOddsHistory(match.matchId)
        val q3Odds = odds.filter { it.quarter == QuarterSegment.Q3 }
        val q4Odds = odds.filter { it.quarter == QuarterSegment.Q4 }

        // 3. Ask real Persian analytical question via production BatchedChatbotQueryEngine -> Live KayaAI DeepSeek
        val question = "گزارش دقیق مسابقه New York Knicks (cyber) مقابل Miami Heat (cyber) را به فارسی خلاصه و دقیق بده: امتیاز کل و کوارترهای ۱ تا ۳، امتیازگیری ثبت‌شده، تغییرات ضرایب و گزینه‌های اضافه‌شده یا حذف‌شده در کوارتر ۳، و ضرایب ثبت‌شده زیر سربرگ کوارتر ۴؟"
        val answer = chatbotEngine.ask(question = question, scopeMatchIds = listOf(match.matchId))
        println("LIVE KAYAAI DEEPSEEK ANSWER (isLocalFallback=${answer.isLocalFallback}, provider=${answer.providerUsed}):\n${answer.content}")
        assertTrue("Expected non-empty KayaAI answer", answer.content.isNotBlank())
        assertTrue("Expected live KayaAI (not local fallback): ${answer.errorMessage}", !answer.isLocalFallback)

        val dynamicHighlights = odds.filter {
            it.previousOddsRaw != null || it.selectionName == "1 (-9.5)" || it.quarter == QuarterSegment.Q4
        }.take(10).map {
            "[${it.quarter.name}] ${it.marketName} | ${it.selectionName}: ${it.previousOddsRaw ?: "NEW"} -> ${it.newOddsRaw}"
        }

        val out = LiveRunOutput(
            providerName = kayaConfig.displayName,
            modelId = kayaConfig.modelId,
            connectionTestSuccess = connResult.isSuccess,
            connectionStatusCode = connResult.httpStatusCode,
            connectionLatencyMs = connResult.latencyMs,
            matchId = match.matchId,
            homeTeam = match.homeTeamName,
            awayTeam = match.awayTeamName,
            totalScore = "${match.homeScore} : ${match.awayScore}",
            currentQuarter = match.currentQuarter.name,
            quarterScores = summaries.associate { it.quarter.name to "${it.homeQuarterScore ?: "?"}-${it.awayQuarterScore ?: "?"}" },
            scoringEvents = events.map { "[${it.quarter.name} ${it.sourceReportedTime ?: ""}] ${it.scoringTeamName} +${it.pointsScored} (${it.homeScoreAfter}:${it.awayScoreAfter})" },
            q3OddsCount = q3Odds.size,
            q4OddsCount = q4Odds.size,
            sampleDynamicOddsEvents = dynamicHighlights,
            question = question,
            batchesExecuted = answer.batchCount,
            geminiAnswer = answer.content
        )

        val outFile = File("""d:\project\Alacrity\match_monitor\promo_video\live_run_kayaai.json""")
        outFile.parentFile?.mkdirs()
        outFile.writeText(Json { prettyPrint = true }.encodeToString(out), Charsets.UTF_8)
        println("Saved live KayaAI run trace to ${outFile.absolutePath}")
    }

    private fun buildXbetSnap(
        clock: String,
        score: String,
        breakdown: String,
        tab: String,
        handicap: List<Pair<String, String>>,
        oneXTwo: List<Pair<String, String>> = listOf("W1" to "1.29", "X" to "13", "W2" to "4.12"),
        total: List<Pair<String, String>> = listOf("Over (45.5)" to "1.87", "Under (45.5)" to "1.87"),
        wallMs: Long
    ): ScreenSnapshot {
        val nodes = mutableListOf(
            UiNodeSnapshot(text = "Basketball. NBA 2K27. Cyber League. №33"),
            UiNodeSnapshot(text = "Including Overtime"),
            UiNodeSnapshot(text = "New York Knicks (cyber)"),
            UiNodeSnapshot(text = score),
            UiNodeSnapshot(text = "time elapsed:"),
            UiNodeSnapshot(text = clock),
            UiNodeSnapshot(text = "Miami Heat (cyber)"),
            UiNodeSnapshot(text = breakdown),
            UiNodeSnapshot(text = "All markets"),
            UiNodeSnapshot(text = "Popular"),
            UiNodeSnapshot(text = "Total"),
            UiNodeSnapshot(text = "Handicap"),
            UiNodeSnapshot(text = "Overtime", isSelected = tab == "Overtime"),
            UiNodeSnapshot(text = "3rd quarter", isSelected = tab == "3rd quarter"),
            UiNodeSnapshot(text = "4th quarter", isSelected = tab == "4th quarter"),
            UiNodeSnapshot(text = "Handicap")
        )
        handicap.forEach { (s, o) -> nodes.add(UiNodeSnapshot(text = s)); nodes.add(UiNodeSnapshot(text = o)) }
        nodes.add(UiNodeSnapshot(text = "1X2"))
        oneXTwo.forEach { (s, o) -> nodes.add(UiNodeSnapshot(text = s)); nodes.add(UiNodeSnapshot(text = o)) }
        nodes.add(UiNodeSnapshot(text = "Total"))
        total.forEach { (s, o) -> nodes.add(UiNodeSnapshot(text = s)); nodes.add(UiNodeSnapshot(text = o)) }

        return ScreenSnapshot(
            packageName = "org.xbet.client1",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = UiNodeSnapshot(children = nodes),
            observedAt = TimeSnapshot(wallMs, "2026-12-19T03:11:00.000Z", wallMs * 1_000_000L)
        )
    }
}
