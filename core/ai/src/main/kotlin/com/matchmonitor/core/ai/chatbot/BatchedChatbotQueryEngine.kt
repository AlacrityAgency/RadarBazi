package com.matchmonitor.core.ai.chatbot

import com.matchmonitor.core.ai.adapter.AiAdapterRegistry
import com.matchmonitor.core.ai.analytics.MatchAnalyticsCalculator
import com.matchmonitor.core.ai.analytics.MatchAnalyticsReport
import com.matchmonitor.core.model.AiCompletionRequest
import com.matchmonitor.core.model.AiMessage
import com.matchmonitor.core.model.AiProviderConfigRepository
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.AnalyticsReadStore
import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.ChatRole
import com.matchmonitor.core.model.ChatbotAnswer
import com.matchmonitor.core.model.ChatbotEngine
import com.matchmonitor.core.model.SecretStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BatchedChatbotQueryEngine @Inject constructor(
    private val readStore: AnalyticsReadStore,
    private val analyticsCalculator: MatchAnalyticsCalculator,
    private val providerConfigRepository: AiProviderConfigRepository,
    private val secretStore: SecretStore,
    private val adapterRegistry: AiAdapterRegistry
) : ChatbotEngine {

    override suspend fun ask(
        question: String,
        scopeMatchIds: List<String>,
        batchSize: Int,
        onBatchProgress: (current: Int, total: Int) -> Unit
    ): ChatbotAnswer = withContext(Dispatchers.Default) {
        val cleanQuestion = question.trim().ifBlank {
            "تحلیل جامع مسابقات ثبت‌شده شامل ترتیب امتیازها، فواصل زمانی، ۲ و ۳ امتیازی و روند ضرایب را ارائه بده."
        }
        val safeBatchSize = batchSize.coerceAtLeast(1)

        // Snapshot ordered IDs once (zero OFFSET drift, zero N+1)
        val orderedMatchIds = readStore.getOrderedMatchIds(scopeMatchIds)
        if (orderedMatchIds.isEmpty()) {
            onBatchProgress(0, 0)
            return@withContext ChatbotAnswer(
                content = "هیچ مسابقه‌ای در محدوده انتخابی ثبت نشده است. لطفاً ابتدا پایش را اجرا کنید یا داده‌های شبیه‌ساز را بارگذاری نمایید.",
                providerUsed = LOCAL_FALLBACK_PROVIDER,
                isLocalFallback = true,
                analyzedMatchCount = 0,
                batchCount = 0
            )
        }

        val chunks = orderedMatchIds.chunked(safeBatchSize)
        val totalBatches = chunks.size

        val allReports = ArrayList<MatchAnalyticsReport>(orderedMatchIds.size)
        val batchDigests = ArrayList<String>(totalBatches)

        for ((index, chunk) in chunks.withIndex()) {
            val matchesById = readStore.getMatchesByIds(chunk).associateBy { it.matchId }
            val summariesByMatch = readStore.getQuarterSummariesForMatches(chunk)
            val eventsByMatch = readStore.getScoringEventsForMatches(chunk)
            val oddsByMatch = readStore.getOddsHistoryForMatches(chunk)

            val chunkReports = ArrayList<MatchAnalyticsReport>(chunk.size)
            for (matchId in chunk) {
                val match = matchesById[matchId] ?: continue
                val report = analyticsCalculator.computeMatchReport(
                    match = match,
                    quarterSummaries = summariesByMatch[matchId].orEmpty(),
                    scoringEvents = eventsByMatch[matchId].orEmpty(),
                    oddsHistory = oddsByMatch[matchId].orEmpty()
                )
                chunkReports += report
                allReports += report
            }
            batchDigests += AnalyticsDigestFormatter.formatBatchDigest(
                batchIndex = index + 1,
                totalBatches = totalBatches,
                reports = chunkReports
            )
        }

        val globalRollup = analyticsCalculator.buildGlobalRollup(allReports)
        val recentTurns = selectBoundedRecentTurns(
            allMessages = readStore.getChatMessages(),
            scopeMatchIds = scopeMatchIds
        )

        val activeProvider = runCatching { providerConfigRepository.getDefaultActiveProvider() }.getOrNull()
        val apiKey = activeProvider?.let {
            runCatching { secretStore.getSecret(it.apiKeyAlias) }.getOrNull()
        }?.trim().orEmpty()
        val hasUsableProvider = activeProvider != null &&
            activeProvider.isEnabled &&
            (apiKey.isNotBlank() ||
                (activeProvider.providerType == AiProviderType.CUSTOM && activeProvider.authHeaderName.isBlank()))

        if (activeProvider == null || !hasUsableProvider) {
            onBatchProgress(totalBatches, totalBatches)
            val fallbackReason = when {
                activeProvider == null -> "هیچ ارائه‌دهنده هوش مصنوعی فعالی تنظیم نشده است."
                !activeProvider.isEnabled -> "ارائه‌دهنده هوش مصنوعی (${activeProvider.displayName}) غیرفعال است."
                else -> "کلید API برای ارائه‌دهنده ${activeProvider.displayName} در Keystore ثبت نشده است."
            }
            val localReport = AnalyticsDigestFormatter.buildLocalFallbackReport(
                question = cleanQuestion,
                reports = allReports,
                rollup = globalRollup,
                batchCount = totalBatches,
                fallbackReason = fallbackReason
            )
            return@withContext ChatbotAnswer(
                content = localReport,
                providerUsed = LOCAL_FALLBACK_PROVIDER,
                isLocalFallback = true,
                analyzedMatchCount = allReports.size,
                batchCount = totalBatches,
                errorMessage = fallbackReason
            )
        }

        val adapter = adapterRegistry.get(activeProvider.providerType)
        val globalDigest = AnalyticsDigestFormatter.formatGlobalRollupDigest(globalRollup)

        // Single-batch path (e.g. 1 match or <= 15 matches)
        if (totalBatches == 1) {
            onBatchProgress(1, 1)
            val userPrompt = buildString {
                appendLine("پرسش کاربر: $cleanQuestion")
                appendLine()
                appendLine(globalDigest)
                appendLine()
                appendLine(batchDigests.first())
            }
            val request = AiCompletionRequest(
                systemPrompt = STRICT_SYSTEM_PROMPT,
                messages = recentTurns + AiMessage(ChatRole.USER, userPrompt)
            )
            val result = try {
                adapter.complete(activeProvider, apiKey, request)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                com.matchmonitor.core.model.AiCompletionResult(
                    isSuccess = false,
                    providerName = activeProvider.displayName,
                    modelUsed = activeProvider.modelId,
                    errorMessage = "خطای غیرمنتظره در فراخوانی مدل: ${t.message ?: t::class.simpleName}"
                )
            }
            return@withContext if (result.isSuccess) {
                val modelLabel = result.modelUsed ?: activeProvider.modelId
                ChatbotAnswer(
                    content = result.content,
                    providerUsed = "${activeProvider.displayName} ($modelLabel)",
                    isLocalFallback = false,
                    analyzedMatchCount = allReports.size,
                    batchCount = 1
                )
            } else {
                val localReport = AnalyticsDigestFormatter.buildLocalFallbackReport(
                    question = cleanQuestion,
                    reports = allReports,
                    rollup = globalRollup,
                    batchCount = 1,
                    fallbackReason = result.errorMessage
                )
                ChatbotAnswer(
                    content = localReport,
                    providerUsed = LOCAL_FALLBACK_PROVIDER,
                    isLocalFallback = true,
                    analyzedMatchCount = allReports.size,
                    batchCount = 1,
                    errorMessage = result.errorMessage
                )
            }
        }

        // Multi-step batch reduction path (e.g., 86–100 matches -> ceil(N / 15) batch calls + 1 synthesis call)
        val batchSummaries = ArrayList<String>(totalBatches)
        var successfulBatchCalls = 0
        var lastError: String? = null

        for ((index, digest) in batchDigests.withIndex()) {
            onBatchProgress(index + 1, totalBatches)
            val batchPrompt = buildString {
                appendLine("این مرحله خلاصه‌سازی دسته ${index + 1} از $totalBatches است.")
                appendLine("پرسش نهایی کاربر: $cleanQuestion")
                appendLine("لطفاً فقط حقایق دقیق همین دسته (امتیازها، اولین/آخرین امتیازآور، فواصل، ۲/۳امتیازی، تغییرات ضریب و هم‌بستگی ۶۰ ثانیه) را بدون حدس‌زدن فیلدهای «نامشخص» استخراج و خلاصه کن:")
                appendLine()
                appendLine(digest)
            }
            val batchRequest = AiCompletionRequest(
                systemPrompt = STRICT_BATCH_SYSTEM_PROMPT,
                messages = listOf(AiMessage(ChatRole.USER, batchPrompt)),
                temperatureOverride = 0.0
            )
            val batchResult = adapter.complete(activeProvider, apiKey, batchRequest)
            if (batchResult.isSuccess) {
                successfulBatchCalls++
                batchSummaries += "### خلاصه دسته ${index + 1} از $totalBatches\n${batchResult.content}"
            } else {
                lastError = batchResult.errorMessage
                batchSummaries += "### داده خام قطعی دسته ${index + 1} از $totalBatches\n$digest"
            }
        }

        // If every single batch call failed (e.g. offline/network error), avoid hanging on another call and fall back cleanly
        if (successfulBatchCalls == 0) {
            val localReport = AnalyticsDigestFormatter.buildLocalFallbackReport(
                question = cleanQuestion,
                reports = allReports,
                rollup = globalRollup,
                batchCount = totalBatches,
                fallbackReason = lastError ?: "خطا در ارتباط با ارائه‌دهنده هوش مصنوعی"
            )
            return@withContext ChatbotAnswer(
                content = localReport,
                providerUsed = LOCAL_FALLBACK_PROVIDER,
                isLocalFallback = true,
                analyzedMatchCount = allReports.size,
                batchCount = totalBatches,
                errorMessage = lastError
            )
        }

        // Final synthesis call combining all batch summaries + exact GlobalAnalyticsRollup
        val synthesisPrompt = buildString {
            appendLine("پرسش کاربر: $cleanQuestion")
            appendLine()
            appendLine("توجه: داده‌های زیر حاصل ترکیب خلاصه $totalBatches دسته (${allReports.size} مسابقه) همراه با جمع‌بندی قطعی محاسبه‌شده از پایگاه داده است.")
            appendLine(globalDigest)
            appendLine()
            appendLine(batchSummaries.joinToString("\n\n"))
        }
        val synthesisRequest = AiCompletionRequest(
            systemPrompt = STRICT_SYSTEM_PROMPT,
            messages = recentTurns + AiMessage(ChatRole.USER, synthesisPrompt)
        )
        val synthesisResult = try {
            adapter.complete(activeProvider, apiKey, synthesisRequest)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            com.matchmonitor.core.model.AiCompletionResult(
                isSuccess = false,
                providerName = activeProvider.displayName,
                modelUsed = activeProvider.modelId,
                errorMessage = "خطای غیرمنتظره در ترکیب نهایی: ${t.message ?: t::class.simpleName}"
            )
        }

        return@withContext if (synthesisResult.isSuccess) {
            val modelLabel = synthesisResult.modelUsed ?: activeProvider.modelId
            ChatbotAnswer(
                content = synthesisResult.content,
                providerUsed = "${activeProvider.displayName} ($modelLabel)",
                isLocalFallback = false,
                analyzedMatchCount = allReports.size,
                batchCount = totalBatches
            )
        } else {
            val localReport = AnalyticsDigestFormatter.buildLocalFallbackReport(
                question = cleanQuestion,
                reports = allReports,
                rollup = globalRollup,
                batchCount = totalBatches,
                fallbackReason = synthesisResult.errorMessage ?: lastError
            )
            ChatbotAnswer(
                content = localReport,
                providerUsed = LOCAL_FALLBACK_PROVIDER,
                isLocalFallback = true,
                analyzedMatchCount = allReports.size,
                batchCount = totalBatches,
                errorMessage = synthesisResult.errorMessage ?: lastError
            )
        }
    }

    private fun selectBoundedRecentTurns(
        allMessages: List<ChatMessageRecord>,
        scopeMatchIds: List<String>
    ): List<AiMessage> {
        val targetScope = scopeMatchIds.toSet()
        val filtered = allMessages
            .asSequence()
            .filter { it.role == ChatRole.USER || it.role == ChatRole.ASSISTANT }
            .filter { msg ->
                targetScope.isEmpty() || msg.scopeMatchIds.isEmpty() || msg.scopeMatchIds.toSet() == targetScope
            }

        val completedPairs = mutableListOf<Pair<AiMessage, AiMessage>>()
        var pendingUser: ChatMessageRecord? = null
        for (msg in filtered) {
            when (msg.role) {
                ChatRole.USER -> pendingUser = msg
                ChatRole.ASSISTANT -> {
                    val userMsg = pendingUser
                    if (userMsg != null) {
                        completedPairs += AiMessage(ChatRole.USER, userMsg.content) to
                            AiMessage(ChatRole.ASSISTANT, msg.content)
                        pendingUser = null
                    }
                }
                ChatRole.SYSTEM_ERROR -> Unit
            }
        }

        val maxPairs = (MAX_RECENT_TURNS / 2).coerceAtLeast(1)
        return completedPairs
            .takeLast(maxPairs)
            .flatMap { (userTurn, assistantTurn) -> listOf(userTurn, assistantTurn) }
    }

    companion object {
        const val LOCAL_FALLBACK_PROVIDER = "تحلیلگر محلی قطعی"
        private const val MAX_RECENT_TURNS = 4

        private const val STRICT_SYSTEM_PROMPT =
            "شما دستیار تحلیلی فقط‌خواندنی سامانه پایش مسابقات هستید. قوانین الزامی:\n" +
                "۱) فقط بر اساس داده‌های ساختاریافته ارسال‌شده پاسخ دهید و هرگز داده‌ای را تغییر ندهید یا جعل نکنید.\n" +
                "۲) اگر فیلدی «نامشخص» یا ثبت‌نشده است، دقیقاً «نامشخص» گزارش دهید و هرگز مقدار امتیاز (۲ یا ۳ امتیازی)، زمان یا ضریب را حدس نزنید.\n" +
                "۳) ترتیب ساعت بازی را از ترتیب زمان مشاهده و فواصل مونو‌تونیک داخل نشست را از فواصل تقریبی بین‌نشستی تفکیک کنید.\n" +
                "۴) پاسخ را به فارسی روشن، دقیق و مستند ارائه دهید."

        private const val STRICT_BATCH_SYSTEM_PROMPT =
            "شما خلاصه‌ساز دسته‌ای فقط‌خواندنی هستید. فقط اطلاعات دقیق همین دسته را بدون حدس‌زدن مقادیر «نامشخص» و بدون افزودن داده خارجی به فارسی مختصر خلاصه کنید."
    }
}
