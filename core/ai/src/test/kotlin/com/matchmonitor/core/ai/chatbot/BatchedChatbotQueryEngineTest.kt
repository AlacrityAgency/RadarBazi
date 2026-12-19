package com.matchmonitor.core.ai.chatbot

import com.matchmonitor.core.ai.adapter.AiAdapterRegistry
import com.matchmonitor.core.ai.adapter.ClaudeAdapter
import com.matchmonitor.core.ai.adapter.CustomEndpointAdapter
import com.matchmonitor.core.ai.adapter.GeminiAdapter
import com.matchmonitor.core.ai.adapter.OpenAiAdapter
import com.matchmonitor.core.ai.analytics.MatchAnalyticsCalculator
import com.matchmonitor.core.ai.network.AiJsonProvider
import com.matchmonitor.core.ai.network.AiNetworkModule
import com.matchmonitor.core.model.AiProviderConfig
import com.matchmonitor.core.model.AiProviderConfigRepository
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.AnalyticsReadStore
import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.ChatRole
import com.matchmonitor.core.model.IsoTimeFormatter
import com.matchmonitor.core.model.MatchQuarterSummary
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.MonitoringSessionRecord
import com.matchmonitor.core.model.ObservationRecord
import com.matchmonitor.core.model.OddsHistoryRecord
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.ScoringEventRecord
import com.matchmonitor.core.model.SecretStore
import com.matchmonitor.core.model.TeamSide
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BatchedChatbotQueryEngineTest {

    private lateinit var server: MockWebServer
    private lateinit var adapterRegistry: AiAdapterRegistry

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val api = AiNetworkModule.createApiForTest()
        adapterRegistry = AiAdapterRegistry(
            mapOf(
                AiProviderType.OPENAI to OpenAiAdapter(api),
                AiProviderType.GEMINI to GeminiAdapter(api),
                AiProviderType.CLAUDE to ClaudeAdapter(api),
                AiProviderType.CUSTOM to CustomEndpointAdapter(api)
            )
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `single match query makes 1 AI call, includes bounded recent turns, and preserves unknown fields`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"content":"تحلیل تک‌مسابقه آماده شد."}}]}""")
        )

        val dataset = buildSequentialDataset(matchCount = 1, includeUnknownFields = true)
        val readStore = FakeReadStore(
            matches = dataset.matches,
            summaries = dataset.summaries,
            events = dataset.events,
            odds = dataset.odds,
            chatMessages = (1..6).map { idx ->
                ChatMessageRecord(
                    messageId = "msg-$idx",
                    scopeMatchIds = listOf("match-1"),
                    role = if (idx % 2 == 1) ChatRole.USER else ChatRole.ASSISTANT,
                    content = "turn-$idx",
                    createdWallMs = 1_700_000_000_000L + idx,
                    createdWallIso = IsoTimeFormatter.formatUtcMs(1_700_000_000_000L + idx),
                    createdMonoNs = idx * 1_000_000L
                )
            }
        )

        val engine = buildEngine(readStore, configuredProvider())
        val progressEvents = mutableListOf<Pair<Int, Int>>()

        val answer = engine.ask(
            question = "ترتیب امتیازات و تعداد ۲ و ۳ امتیازی را بگو",
            scopeMatchIds = listOf("match-1"),
            batchSize = 15,
            onBatchProgress = { cur, total -> progressEvents += cur to total }
        )

        assertFalse(answer.isLocalFallback)
        assertEquals("تحلیل تک‌مسابقه آماده شد.", answer.content)
        assertEquals(1, answer.analyzedMatchCount)
        assertEquals(1, answer.batchCount)
        assertEquals(listOf(1 to 1), progressEvents)
        assertEquals(1, server.requestCount)

        val req = server.takeRequest()
        val body = AiJsonProvider.json.parseToJsonElement(req.body.readUtf8()).jsonObject
        val msgs = body["messages"]!!.jsonArray
        // 1 system + 4 bounded recent turns + 1 current user prompt = 6
        assertEquals(6, msgs.size)
        val userPrompt = msgs.last().jsonObject["content"]!!.jsonPrimitive.content
        // Verify missing fields are explicitly labeled نامشخص and not guessed
        assertTrue(userPrompt.contains("نامشخص"))
        // Verify snapshot ID fetch was called once and no offset paging was used
        assertEquals(1, readStore.orderedIdsCalls)
        assertEquals(0, readStore.offsetBatchCalls)
    }

    @Test
    fun `92-match query executes ceil(92_15)+1 = 8 AI calls with batch progress and zero DB mutation`() = runTest {
        // 7 batch summarization responses + 1 final synthesis response = 8 HTTP calls
        repeat(7) { idx ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"choices":[{"message":{"content":"خلاصه دسته ${idx + 1}"}}]}""")
            )
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"content":"تحلیل یکپارچه ۹۲ مسابقه تکمیل شد."}}]}""")
        )

        val dataset = buildSequentialDataset(matchCount = 92, includeUnknownFields = true)
        val initialMatchIds = dataset.matches.map { it.matchId }
        val initialEventCount = dataset.events.size
        val initialOddsCount = dataset.odds.size

        val readStore = FakeReadStore(
            matches = dataset.matches,
            summaries = dataset.summaries,
            events = dataset.events,
            odds = dataset.odds
        )

        val engine = buildEngine(readStore, configuredProvider())
        val progressEvents = mutableListOf<Pair<Int, Int>>()

        val answer = engine.ask(
            question = "تحلیل جامع ۹۲ مسابقه شامل اولین و آخرین امتیازآور و روند ضرایب",
            scopeMatchIds = emptyList(),
            batchSize = 15,
            onBatchProgress = { cur, total -> progressEvents += cur to total }
        )

        assertFalse(answer.isLocalFallback)
        assertEquals("تحلیل یکپارچه ۹۲ مسابقه تکمیل شد.", answer.content)
        assertEquals(92, answer.analyzedMatchCount)
        assertEquals(7, answer.batchCount)
        assertEquals(8, server.requestCount)
        assertEquals(
            listOf(1 to 7, 2 to 7, 3 to 7, 4 to 7, 5 to 7, 6 to 7, 7 to 7),
            progressEvents
        )

        // Check final (8th) synthesis request includes global rollup + all 7 batch summaries
        repeat(7) { server.takeRequest() }
        val synthesisReq = server.takeRequest()
        val synthesisBody = AiJsonProvider.json.parseToJsonElement(synthesisReq.body.readUtf8()).jsonObject
        val synthesisPrompt = synthesisBody["messages"]!!.jsonArray.last().jsonObject["content"]!!.jsonPrimitive.content
        assertTrue(synthesisPrompt.contains("92 مسابقه"))
        assertTrue(synthesisPrompt.contains("خلاصه دسته 1"))
        assertTrue(synthesisPrompt.contains("خلاصه دسته 7"))

        // Zero mutation check on readStore
        assertEquals(initialMatchIds, readStore.getAllMatches().map { it.matchId })
        assertEquals(initialEventCount, dataset.events.size)
        assertEquals(initialOddsCount, dataset.odds.size)
        assertEquals(1, readStore.orderedIdsCalls)
        assertEquals(0, readStore.offsetBatchCalls)
    }

    @Test
    fun `falls back cleanly to local Persian report when AI provider returns HTTP 500`() = runTest {
        repeat(8) {
            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":{"message":"Service unavailable"}}"""))
        }

        val dataset = buildSequentialDataset(matchCount = 92, includeUnknownFields = true)
        val readStore = FakeReadStore(
            matches = dataset.matches,
            summaries = dataset.summaries,
            events = dataset.events,
            odds = dataset.odds
        )

        val engine = buildEngine(readStore, configuredProvider())
        val answer = engine.ask(
            question = "آمار ۲ و ۳ امتیازی",
            scopeMatchIds = emptyList(),
            batchSize = 15
        )

        assertTrue(answer.isLocalFallback)
        assertEquals(BatchedChatbotQueryEngine.LOCAL_FALLBACK_PROVIDER, answer.providerUsed)
        assertEquals(92, answer.analyzedMatchCount)
        assertEquals(7, answer.batchCount)
        assertTrue(answer.content.contains("گزارش تحلیلی محلی"))
        assertTrue(answer.content.contains("92 مسابقه"))
        assertTrue(answer.content.contains("نامشخص"))
    }

    @Test
    fun `falls back to local Persian report without HTTP requests when no AI provider is configured`() = runTest {
        val dataset = buildSequentialDataset(matchCount = 3, includeUnknownFields = false)
        val readStore = FakeReadStore(
            matches = dataset.matches,
            summaries = dataset.summaries,
            events = dataset.events,
            odds = dataset.odds
        )

        val engine = buildEngine(readStore, provider = null)
        val answer = engine.ask(question = "گزارش بده")

        assertTrue(answer.isLocalFallback)
        assertEquals(0, server.requestCount)
        assertEquals(3, answer.analyzedMatchCount)
        assertEquals(1, answer.batchCount)
        assertTrue(answer.content.contains("گزارش تحلیلی محلی"))
    }

    @Test
    fun `returns guidance message when scope has zero matches`() = runTest {
        val engine = buildEngine(FakeReadStore(), configuredProvider())
        val answer = engine.ask(question = "چی ثبت شده؟")

        assertTrue(answer.isLocalFallback)
        assertEquals(0, answer.analyzedMatchCount)
        assertEquals(0, answer.batchCount)
        assertEquals(0, server.requestCount)
        assertTrue(answer.content.contains("هیچ مسابقه‌ای"))
    }

    @Test
    fun `excludes trailing persisted USER prompt and enforces strict USER-ASSISTANT alternation`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"content":"پاسخ جدید"}}]}""")
        )

        val dataset = buildSequentialDataset(matchCount = 1, includeUnknownFields = false)
        val base = 1_700_000_000_000L
        val persistedHistory = listOf(
            // Orphan leading ASSISTANT message -> ignored
            ChatMessageRecord(
                messageId = "m0",
                scopeMatchIds = listOf("match-1"),
                role = ChatRole.ASSISTANT,
                content = "orphan-assistant",
                createdWallMs = base,
                createdWallIso = IsoTimeFormatter.formatUtcMs(base),
                createdMonoNs = 100L
            ),
            // Consecutive USER turns before ASSISTANT -> latest USER before reply paired
            ChatMessageRecord(
                messageId = "m1",
                scopeMatchIds = listOf("match-1"),
                role = ChatRole.USER,
                content = "unanswered-u1",
                createdWallMs = base + 1,
                createdWallIso = IsoTimeFormatter.formatUtcMs(base + 1),
                createdMonoNs = 200L
            ),
            ChatMessageRecord(
                messageId = "m2",
                scopeMatchIds = listOf("match-1"),
                role = ChatRole.USER,
                content = "u2",
                createdWallMs = base + 2,
                createdWallIso = IsoTimeFormatter.formatUtcMs(base + 2),
                createdMonoNs = 300L
            ),
            ChatMessageRecord(
                messageId = "m3",
                scopeMatchIds = listOf("match-1"),
                role = ChatRole.ASSISTANT,
                content = "a2",
                createdWallMs = base + 3,
                createdWallIso = IsoTimeFormatter.formatUtcMs(base + 3),
                createdMonoNs = 400L
            ),
            // Duplicate trailing ASSISTANT -> ignored
            ChatMessageRecord(
                messageId = "m4",
                scopeMatchIds = listOf("match-1"),
                role = ChatRole.ASSISTANT,
                content = "extra-a2",
                createdWallMs = base + 4,
                createdWallIso = IsoTimeFormatter.formatUtcMs(base + 4),
                createdMonoNs = 500L
            ),
            ChatMessageRecord(
                messageId = "m5",
                scopeMatchIds = listOf("match-1"),
                role = ChatRole.USER,
                content = "u3",
                createdWallMs = base + 5,
                createdWallIso = IsoTimeFormatter.formatUtcMs(base + 5),
                createdMonoNs = 600L
            ),
            ChatMessageRecord(
                messageId = "m6",
                scopeMatchIds = listOf("match-1"),
                role = ChatRole.ASSISTANT,
                content = "a3",
                createdWallMs = base + 6,
                createdWallIso = IsoTimeFormatter.formatUtcMs(base + 6),
                createdMonoNs = 700L
            ),
            // Just-persisted current USER question stored by ViewModel right before ask()
            ChatMessageRecord(
                messageId = "m7",
                scopeMatchIds = listOf("match-1"),
                role = ChatRole.USER,
                content = "سوال فعلی کاربر",
                createdWallMs = base + 7,
                createdWallIso = IsoTimeFormatter.formatUtcMs(base + 7),
                createdMonoNs = 800L
            )
        )

        val readStore = FakeReadStore(
            matches = dataset.matches,
            summaries = dataset.summaries,
            events = dataset.events,
            odds = dataset.odds,
            chatMessages = persistedHistory
        )

        val engine = buildEngine(readStore, configuredProvider())
        val answer = engine.ask(
            question = "سوال فعلی کاربر",
            scopeMatchIds = listOf("match-1")
        )

        assertFalse(answer.isLocalFallback)
        val req = server.takeRequest()
        val body = AiJsonProvider.json.parseToJsonElement(req.body.readUtf8()).jsonObject
        val msgs = body["messages"]!!.jsonArray
        // Expected: [system, user("u2"), assistant("a2"), user("u3"), assistant("a3"), user(prompt containing "سوال فعلی کاربر")]
        val roles = msgs.map { it.jsonObject["role"]!!.jsonPrimitive.content }
        assertEquals(listOf("system", "user", "assistant", "user", "assistant", "user"), roles)
        assertEquals("u2", msgs[1].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("a2", msgs[2].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("u3", msgs[3].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("a3", msgs[4].jsonObject["content"]!!.jsonPrimitive.content)
        assertTrue(msgs[5].jsonObject["content"]!!.jsonPrimitive.content.contains("پرسش کاربر: سوال فعلی کاربر"))
    }

    private fun configuredProvider(): AiProviderConfig = AiProviderConfig(
        id = "p-openai",
        providerType = AiProviderType.OPENAI,
        displayName = "TestOpenAI",
        baseUrl = server.url("/v1").toString(),
        modelId = "gpt-4o-mini",
        endpointPath = "v1/chat/completions",
        authHeaderName = "Authorization",
        authScheme = "Bearer",
        isEnabled = true,
        isDefault = true,
        apiKeyAlias = "test_key_alias"
    )

    private fun buildEngine(
        readStore: AnalyticsReadStore,
        provider: AiProviderConfig?
    ): BatchedChatbotQueryEngine {
        val calculator = MatchAnalyticsCalculator(readStore)
        val providerRepo = object : AiProviderConfigRepository {
            override fun observeProviders(): Flow<List<AiProviderConfig>> = emptyFlow()
            override suspend fun getProviders(): List<AiProviderConfig> = listOfNotNull(provider)
            override suspend fun getDefaultActiveProvider(): AiProviderConfig? = provider
            override suspend fun upsertProvider(config: AiProviderConfig, plainApiKey: String?) = Unit
            override suspend fun deleteProvider(id: String) = Unit
            override suspend fun setDefaultProvider(id: String) = Unit
        }
        val secretStore = object : SecretStore {
            override fun saveSecret(alias: String, secret: String) = Unit
            override fun getSecret(alias: String): String? =
                if (alias == "test_key_alias") "sk-test-123" else null
            override fun deleteSecret(alias: String) = Unit
            override fun hasSecret(alias: String): Boolean = alias == "test_key_alias"
        }
        return BatchedChatbotQueryEngine(
            readStore = readStore,
            analyticsCalculator = calculator,
            providerConfigRepository = providerRepo,
            secretStore = secretStore,
            adapterRegistry = adapterRegistry
        )
    }

    private data class Dataset(
        val matches: List<MatchRecord>,
        val summaries: List<MatchQuarterSummary>,
        val events: List<ScoringEventRecord>,
        val odds: List<OddsHistoryRecord>
    )

    private fun buildSequentialDataset(matchCount: Int, includeUnknownFields: Boolean): Dataset {
        val matches = mutableListOf<MatchRecord>()
        val summaries = mutableListOf<MatchQuarterSummary>()
        val events = mutableListOf<ScoringEventRecord>()
        val odds = mutableListOf<OddsHistoryRecord>()
        val baseWall = 1_700_000_000_000L

        for (i in 1..matchCount) {
            val mId = "match-$i"
            val mStart = baseWall + i * 100_000L
            matches += MatchRecord(
                matchId = mId,
                canonicalMatchKey = "home-$i::away-$i",
                sessionId = "session-1",
                packageName = "com.example.targetapp.demo",
                title = "تیم میزبان $i - تیم میهمان $i",
                homeTeamName = "تیم میزبان $i",
                awayTeamName = "تیم میهمان $i",
                status = if (i == matchCount) MatchStatus.IN_PROGRESS else MatchStatus.FINISHED,
                currentQuarter = QuarterSegment.Q4,
                homeScore = 72,
                awayScore = 68,
                startedWallMs = mStart,
                startedWallIso = IsoTimeFormatter.formatUtcMs(mStart),
                startedMonoNs = i * 100_000_000_000L,
                lastObservedWallMs = mStart + 50_000L,
                lastObservedWallIso = IsoTimeFormatter.formatUtcMs(mStart + 50_000L),
                lastObservedMonoNs = i * 100_000_000_000L + 50_000_000_000L
            )
            summaries += MatchQuarterSummary(
                id = MatchQuarterSummary.idFor(mId, QuarterSegment.Q1),
                matchId = mId,
                quarter = QuarterSegment.Q1,
                homeQuarterScore = 20,
                awayQuarterScore = 18,
                startedWallMs = mStart,
                startedWallIso = IsoTimeFormatter.formatUtcMs(mStart),
                startedMonoNs = i * 100_000_000_000L,
                lastObservedWallMs = mStart + 10_000L,
                lastObservedWallIso = IsoTimeFormatter.formatUtcMs(mStart + 10_000L),
                lastObservedMonoNs = i * 100_000_000_000L + 10_000_000_000L
            )
            events += ScoringEventRecord(
                eventId = "ev-${i}-1",
                matchId = mId,
                sessionId = "session-1",
                quarter = QuarterSegment.Q1,
                scoringTeamName = "تیم میزبان $i",
                teamSide = TeamSide.HOME,
                matchMinute = 2,
                matchSecond = 15,
                pointsScored = 2,
                homeScoreAfter = 2,
                awayScoreAfter = 0,
                sequenceIndex = 1,
                observedWallMs = mStart + 5_000L,
                observedWallIso = IsoTimeFormatter.formatUtcMs(mStart + 5_000L),
                observedMonoNs = i * 100_000_000_000L + 5_000_000_000L,
                rawSourceText = "+2"
            )
            events += ScoringEventRecord(
                eventId = "ev-${i}-2",
                matchId = mId,
                sessionId = "session-1",
                quarter = QuarterSegment.Q2,
                scoringTeamName = "تیم میهمان $i",
                teamSide = TeamSide.AWAY,
                matchMinute = if (includeUnknownFields && i % 2 == 1) null else 5,
                matchSecond = if (includeUnknownFields && i % 2 == 1) null else 40,
                pointsScored = if (includeUnknownFields && i % 2 == 1) null else 3,
                homeScoreAfter = 2,
                awayScoreAfter = 3,
                sequenceIndex = 2,
                observedWallMs = mStart + 25_000L,
                observedWallIso = IsoTimeFormatter.formatUtcMs(mStart + 25_000L),
                observedMonoNs = i * 100_000_000_000L + 25_000_000_000L,
                rawSourceText = "score"
            )
            odds += OddsHistoryRecord(
                oddsId = "od-${i}-1",
                matchId = mId,
                sessionId = "session-1",
                quarter = QuarterSegment.OVERALL,
                marketName = "برنده",
                selectionName = "تیم میزبان $i",
                oddsValueRaw = "1.85",
                oddsValueNumeric = 1.85,
                previousOddsRaw = "1.95",
                previousOddsNumeric = 1.95,
                newOddsRaw = "1.85",
                newOddsNumeric = 1.85,
                sequenceIndex = 1,
                observedWallMs = mStart + 8_000L,
                observedWallIso = IsoTimeFormatter.formatUtcMs(mStart + 8_000L),
                observedMonoNs = i * 100_000_000_000L + 8_000_000_000L
            )
        }
        return Dataset(matches, summaries, events, odds)
    }

    private class FakeReadStore(
        private val matches: List<MatchRecord> = emptyList(),
        private val summaries: List<MatchQuarterSummary> = emptyList(),
        private val events: List<ScoringEventRecord> = emptyList(),
        private val odds: List<OddsHistoryRecord> = emptyList(),
        private val chatMessages: List<ChatMessageRecord> = emptyList()
    ) : AnalyticsReadStore {

        var orderedIdsCalls = 0
        var offsetBatchCalls = 0

        override fun observeMatches(): Flow<List<MatchRecord>> = emptyFlow()
        override suspend fun getAllMatches(): List<MatchRecord> = matches

        override suspend fun getOrderedMatchIds(scopeMatchIds: List<String>): List<String> {
            orderedIdsCalls++
            val scoped = if (scopeMatchIds.isEmpty()) matches else matches.filter { it.matchId in scopeMatchIds }
            return scoped.sortedWith(compareBy<MatchRecord> { it.startedWallMs }.thenBy { it.matchId }).map { it.matchId }
        }

        override suspend fun getMatchesByIds(matchIds: List<String>): List<MatchRecord> =
            matches.filter { it.matchId in matchIds }

        override suspend fun getMatchesBatch(limit: Int, offset: Int): List<MatchRecord> {
            offsetBatchCalls++
            return matches.drop(offset).take(limit)
        }

        override suspend fun getMatchById(matchId: String): MatchRecord? =
            matches.firstOrNull { it.matchId == matchId }

        override suspend fun getQuarterSummaries(matchId: String): List<MatchQuarterSummary> =
            summaries.filter { it.matchId == matchId }

        override suspend fun getQuarterSummariesForMatches(matchIds: List<String>): Map<String, List<MatchQuarterSummary>> =
            summaries.filter { it.matchId in matchIds }.groupBy { it.matchId }

        override fun observeQuarterSummaries(matchId: String): Flow<List<MatchQuarterSummary>> = emptyFlow()

        override suspend fun getScoringEvents(matchId: String, quarter: QuarterSegment?): List<ScoringEventRecord> =
            events.filter { it.matchId == matchId && (quarter == null || it.quarter == quarter) }

        override suspend fun getScoringEventsForMatches(matchIds: List<String>): Map<String, List<ScoringEventRecord>> =
            events.filter { it.matchId in matchIds }.groupBy { it.matchId }

        override fun observeScoringEvents(matchId: String?): Flow<List<ScoringEventRecord>> = emptyFlow()

        override suspend fun getOddsHistory(matchId: String, quarter: QuarterSegment?): List<OddsHistoryRecord> =
            odds.filter { it.matchId == matchId && (quarter == null || it.quarter == quarter) }

        override suspend fun getOddsHistoryForMatches(matchIds: List<String>): Map<String, List<OddsHistoryRecord>> =
            odds.filter { it.matchId in matchIds }.groupBy { it.matchId }

        override fun observeOddsHistory(matchId: String?): Flow<List<OddsHistoryRecord>> = emptyFlow()

        override suspend fun getLatestOddsForOption(
            matchId: String,
            quarter: QuarterSegment,
            marketName: String,
            selectionName: String
        ): OddsHistoryRecord? = null

        override suspend fun getObservations(matchId: String?, limit: Int): List<ObservationRecord> = emptyList()
        override fun observeChatMessages(): Flow<List<ChatMessageRecord>> = emptyFlow()
        override suspend fun getChatMessages(): List<ChatMessageRecord> = chatMessages
        override fun observeSessions(): Flow<List<MonitoringSessionRecord>> = emptyFlow()
    }
}
