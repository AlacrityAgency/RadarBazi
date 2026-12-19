package com.matchmonitor.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelSerializationTest {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun `domain records round-trip cleanly through kotlinx serialization`() {
        val match = MatchRecord(
            matchId = DeterministicUuid.fromCanonicalKey("a::b"),
            canonicalMatchKey = "a::b",
            sessionId = "sess-1",
            packageName = "com.example.targetapp.demo",
            title = "شهرداری گرگان - ذوب‌آهن",
            homeTeamName = "شهرداری گرگان",
            awayTeamName = "ذوب‌آهن",
            status = MatchStatus.IN_PROGRESS,
            currentQuarter = QuarterSegment.Q2,
            homeScore = 34,
            awayScore = 29,
            sourceReportedDate = "1405/09/28",
            sourceReportedClock = "04:12",
            startedWallMs = 1700000000123L,
            startedWallIso = "2023-11-14T22:13:20.123Z",
            startedMonoNs = 100_000_000L,
            lastObservedWallMs = 1700000060456L,
            lastObservedWallIso = "2023-11-14T22:14:20.456Z",
            lastObservedMonoNs = 60_433_000_000L
        )
        assertEquals(match, json.decodeFromString<MatchRecord>(json.encodeToString(match)))

        val quarter = MatchQuarterSummary(
            id = MatchQuarterSummary.idFor(match.matchId, QuarterSegment.Q1),
            matchId = match.matchId,
            quarter = QuarterSegment.Q1,
            homeQuarterScore = 20,
            awayQuarterScore = 18,
            startedWallMs = 1700000000123L,
            startedWallIso = "2023-11-14T22:13:20.123Z",
            startedMonoNs = 100_000_000L,
            lastObservedWallMs = 1700000030000L,
            lastObservedWallIso = "2023-11-14T22:13:50.000Z",
            lastObservedMonoNs = 30_000_000_000L
        )
        assertEquals(quarter, json.decodeFromString<MatchQuarterSummary>(json.encodeToString(quarter)))

        val scoringEvent = ScoringEventRecord(
            eventId = "evt-1",
            matchId = match.matchId,
            sessionId = "sess-1",
            quarter = QuarterSegment.Q2,
            scoringTeamName = "شهرداری گرگان",
            teamSide = TeamSide.HOME,
            matchMinute = 4,
            matchSecond = 12,
            pointsScored = 3,
            homeScoreAfter = 34,
            awayScoreAfter = 29,
            sequenceIndex = 1,
            observedWallMs = 1700000060456L,
            observedWallIso = "2023-11-14T22:14:20.456Z",
            observedMonoNs = 60_433_000_000L,
            sourceReportedTime = "04:12",
            rawSourceText = "پرتاب سه امتیازی شهرداری گرگان"
        )
        assertEquals(scoringEvent, json.decodeFromString<ScoringEventRecord>(json.encodeToString(scoringEvent)))

        val odds = OddsHistoryRecord(
            oddsId = "odd-1",
            matchId = match.matchId,
            sessionId = "sess-1",
            quarter = QuarterSegment.OVERALL,
            marketName = "برنده مسابقه",
            selectionName = "شهرداری گرگان",
            oddsValueRaw = "۱.۷۲",
            oddsValueNumeric = 1.72,
            previousOddsRaw = "۱.۸۵",
            previousOddsNumeric = 1.85,
            newOddsRaw = "۱.۷۲",
            newOddsNumeric = 1.72,
            sequenceIndex = 2,
            observedWallMs = 1700000060500L,
            observedWallIso = "2023-11-14T22:14:20.500Z",
            observedMonoNs = 60_477_000_000L,
            sourceReportedTime = "04:12"
        )
        assertEquals(odds, json.decodeFromString<OddsHistoryRecord>(json.encodeToString(odds)))

        val observation = ObservationRecord(
            observationId = "obs-1",
            sessionId = "sess-1",
            matchId = match.matchId,
            quarter = QuarterSegment.Q2,
            sourceMethod = ObservationSource.ACCESSIBILITY,
            packageName = "com.example.targetapp.demo",
            rawText = "امتیاز میزبان: ۳۴",
            labeledPairs = listOf(LabeledPair("امتیاز میزبان", "۳۴", "INLINE_COLON")),
            observedWallMs = 1700000060456L,
            observedWallIso = "2023-11-14T22:14:20.456Z",
            observedMonoNs = 60_433_000_000L
        )
        assertEquals(observation, json.decodeFromString<ObservationRecord>(json.encodeToString(observation)))

        val session = MonitoringSessionRecord(
            sessionId = "sess-1",
            retentionMode = RetentionMode.LIVE,
            targetPackages = listOf("com.example.targetapp.demo"),
            status = SessionStatus.ACTIVE,
            startedWallMs = 1700000000000L,
            startedWallIso = "2023-11-14T22:13:20.000Z",
            startedMonoNs = 100_000_000L,
            observedScreenCount = 12
        )
        assertEquals(session, json.decodeFromString<MonitoringSessionRecord>(json.encodeToString(session)))

        val chat = ChatMessageRecord(
            messageId = "msg-1",
            sessionId = "sess-1",
            scopeMatchIds = listOf(match.matchId),
            role = ChatRole.ASSISTANT,
            content = "تحلیل آماده است",
            providerUsed = "Gemini",
            batchCount = 1,
            createdWallMs = 1700000090000L,
            createdWallIso = "2023-11-14T22:14:50.000Z",
            createdMonoNs = 90_000_000_000L
        )
        assertEquals(chat, json.decodeFromString<ChatMessageRecord>(json.encodeToString(chat)))
    }

    @Test
    fun `config and AI request-response models round-trip cleanly`() {
        val monitoringConfig = MonitoringConfig()
        assertEquals(
            monitoringConfig,
            json.decodeFromString<MonitoringConfig>(json.encodeToString(monitoringConfig))
        )

        val retentionConfig = RetentionConfig(mode = RetentionMode.LIVE, archiveRetentionDays = 7)
        assertEquals(
            retentionConfig,
            json.decodeFromString<RetentionConfig>(json.encodeToString(retentionConfig))
        )

        val aiProvider = AiProviderConfig(
            id = "openai-default",
            providerType = AiProviderType.OPENAI,
            displayName = "OpenAI",
            baseUrl = "https://api.openai.com",
            modelId = "gpt-4o-mini",
            endpointPath = "v1/chat/completions",
            authHeaderName = "Authorization",
            authScheme = "Bearer",
            customHeaders = mapOf("X-Custom" to "1"),
            apiKeyAlias = "openai_key"
        )
        assertEquals(
            aiProvider,
            json.decodeFromString<AiProviderConfig>(json.encodeToString(aiProvider))
        )

        val request = AiCompletionRequest(
            systemPrompt = "Analyze strictly from data",
            messages = listOf(AiMessage(ChatRole.USER, "چه کسی اولین امتیاز را گرفت؟"))
        )
        assertEquals(
            request,
            json.decodeFromString<AiCompletionRequest>(json.encodeToString(request))
        )

        val status = MonitoringStatusSnapshot(
            isServiceRunning = true,
            isCapturing = true,
            isAccessibilityConnected = true,
            isOcrConsentGranted = false,
            lastObservedWallMs = 1700000000000L
        )
        assertEquals(
            status,
            json.decodeFromString<MonitoringStatusSnapshot>(json.encodeToString(status))
        )
    }
}
