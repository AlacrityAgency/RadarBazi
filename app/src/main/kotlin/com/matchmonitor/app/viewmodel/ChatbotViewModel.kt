package com.matchmonitor.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.matchmonitor.core.model.ChatMessageRecord
import com.matchmonitor.core.model.ChatRole
import com.matchmonitor.core.model.ChatbotAnswer
import com.matchmonitor.core.model.ChatbotEngine
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.MatchRecord
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.RetentionConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ChatbotUiState(
    val matches: List<MatchRecord> = emptyList(),
    val messages: List<ChatMessageRecord> = emptyList(),
    val retentionConfig: RetentionConfig = RetentionConfig(),
    val scopeAllMatches: Boolean = true,
    val selectedMatchId: String? = null,
    val isAnalyzing: Boolean = false,
    val batchCurrent: Int = 0,
    val batchTotal: Int = 0,
    val lastAnswerMeta: ChatbotAnswer? = null,
    val errorMessage: String? = null
)

@HiltViewModel
class ChatbotViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val chatbotEngine: ChatbotEngine,
    private val clockProvider: ClockProvider
) : ViewModel() {

    private data class InteractionState(
        val scopeAllMatches: Boolean = true,
        val selectedMatchId: String? = null,
        val isAnalyzing: Boolean = false,
        val batchCurrent: Int = 0,
        val batchTotal: Int = 0,
        val lastAnswerMeta: ChatbotAnswer? = null,
        val errorMessage: String? = null
    )

    private val interactionFlow = MutableStateFlow(InteractionState())

    val uiState: StateFlow<ChatbotUiState> = combine(
        matchRepository.observeMatches(),
        matchRepository.observeChatMessages(),
        matchRepository.observeRetentionConfig(),
        interactionFlow
    ) { matches, messages, retention, interaction ->
        val sortedMatches = matches.sortedByDescending { it.lastObservedWallMs }
        val validSelected = interaction.selectedMatchId?.takeIf { id ->
            sortedMatches.any { it.matchId == id }
        } ?: sortedMatches.firstOrNull()?.matchId

        ChatbotUiState(
            matches = sortedMatches,
            messages = messages,
            retentionConfig = retention,
            scopeAllMatches = interaction.scopeAllMatches,
            selectedMatchId = validSelected,
            isAnalyzing = interaction.isAnalyzing,
            batchCurrent = interaction.batchCurrent,
            batchTotal = interaction.batchTotal,
            lastAnswerMeta = interaction.lastAnswerMeta,
            errorMessage = interaction.errorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ChatbotUiState()
    )

    fun setScopeAllMatches(allMatches: Boolean) {
        interactionFlow.value = interactionFlow.value.copy(scopeAllMatches = allMatches)
    }

    fun selectMatchId(matchId: String) {
        interactionFlow.value = interactionFlow.value.copy(
            scopeAllMatches = false,
            selectedMatchId = matchId
        )
    }

    fun sendQuestion(rawQuestion: String) {
        val question = rawQuestion.trim()
        if (question.isBlank() || interactionFlow.value.isAnalyzing) return

        viewModelScope.launch {
            val currentState = uiState.value
            val scopeIds = if (currentState.scopeAllMatches) {
                emptyList()
            } else {
                listOfNotNull(currentState.selectedMatchId)
            }
            val activeSessionId = runCatching {
                matchRepository.observeActiveSession().firstOrNull()?.sessionId
            }.getOrNull()

            val userTs = clockProvider.now()
            runCatching {
                matchRepository.appendChatMessage(
                    ChatMessageRecord(
                        messageId = UUID.randomUUID().toString(),
                        sessionId = activeSessionId,
                        scopeMatchIds = scopeIds,
                        role = ChatRole.USER,
                        content = question.take(MAX_STORED_MESSAGE_CHARS),
                        providerUsed = null,
                        batchCount = 0,
                        createdWallMs = userTs.wallMs,
                        createdWallIso = userTs.wallIso,
                        createdMonoNs = userTs.monoNs
                    )
                )
            }

            interactionFlow.value = interactionFlow.value.copy(
                isAnalyzing = true,
                batchCurrent = 0,
                batchTotal = 0,
                errorMessage = null
            )

            try {
                val answer = runCatching {
                    chatbotEngine.ask(
                        question = question,
                        scopeMatchIds = scopeIds,
                        batchSize = 15,
                        onBatchProgress = { current, total ->
                            interactionFlow.value = interactionFlow.value.copy(
                                batchCurrent = current,
                                batchTotal = total
                            )
                        }
                    )
                }.getOrElse { error ->
                    ChatbotAnswer(
                        content = "خطا در اجرای تحلیل چت‌بات: ${error.message ?: "خطای نامشخص"}",
                        isLocalFallback = true,
                        errorMessage = error.message
                    )
                }

                val safeContent = if (answer.content.length > MAX_STORED_MESSAGE_CHARS) {
                    answer.content.take(MAX_STORED_MESSAGE_CHARS) + "\n\n... (خلاصه‌شده برای نمایش پایدار)"
                } else {
                    answer.content
                }
                val botTs = clockProvider.now()
                runCatching {
                    matchRepository.appendChatMessage(
                        ChatMessageRecord(
                            messageId = UUID.randomUUID().toString(),
                            sessionId = activeSessionId,
                            scopeMatchIds = scopeIds,
                            role = if (safeContent.isBlank() && answer.errorMessage != null) {
                                ChatRole.SYSTEM_ERROR
                            } else {
                                ChatRole.ASSISTANT
                            },
                            content = safeContent.ifBlank { answer.errorMessage ?: "پاسخی دریافت نشد." },
                            providerUsed = answer.providerUsed,
                            batchCount = answer.batchCount,
                            createdWallMs = botTs.wallMs,
                            createdWallIso = botTs.wallIso,
                            createdMonoNs = botTs.monoNs
                        )
                    )
                }

                interactionFlow.value = interactionFlow.value.copy(
                    isAnalyzing = false,
                    lastAnswerMeta = answer,
                    errorMessage = answer.errorMessage
                )
            } finally {
                if (interactionFlow.value.isAnalyzing) {
                    interactionFlow.value = interactionFlow.value.copy(isAnalyzing = false)
                }
            }
        }
    }

    fun clearChat() {
        viewModelScope.launch {
            matchRepository.clearChatMessages()
            interactionFlow.value = interactionFlow.value.copy(
                lastAnswerMeta = null,
                errorMessage = null
            )
        }
    }

    companion object {
        private const val MAX_STORED_MESSAGE_CHARS = 32_000
        val QUICK_PROMPTS = listOf(
            "ترتیب دقیق امتیازات و کوارتر به کوارتر را فهرست کن",
            "اولین و آخرین امتیازآور و بیشترین فاصله زمانی بین امتیازها را نشان بده",
            "تعداد امتیازهای ۲ امتیازی و ۳ امتیازی هر تیم چقدر است؟",
            "روند تغییرات ضرایب و بیشترین جهش ضریب را تحلیل کن",
            "مقایسه تغییر امتیازها با تغییرات ضریب در بازه ۶۰ ثانیه را ارائه بده"
        )
    }
}
