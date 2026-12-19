package com.matchmonitor.core.ai.di

import com.matchmonitor.core.ai.adapter.ClaudeAdapter
import com.matchmonitor.core.ai.adapter.CustomEndpointAdapter
import com.matchmonitor.core.ai.adapter.GeminiAdapter
import com.matchmonitor.core.ai.adapter.OpenAiAdapter
import com.matchmonitor.core.ai.chatbot.BatchedChatbotQueryEngine
import com.matchmonitor.core.model.AiProviderAdapter
import com.matchmonitor.core.model.AiProviderType
import com.matchmonitor.core.model.ChatbotEngine
import dagger.Binds
import dagger.MapKey
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import javax.inject.Singleton

@MapKey
@Retention(AnnotationRetention.BINARY)
annotation class AiProviderTypeKey(val value: AiProviderType)

@Module
@InstallIn(SingletonComponent::class)
abstract class AiModule {

    @Binds
    @IntoMap
    @AiProviderTypeKey(AiProviderType.OPENAI)
    abstract fun bindOpenAiAdapter(impl: OpenAiAdapter): AiProviderAdapter

    @Binds
    @IntoMap
    @AiProviderTypeKey(AiProviderType.GEMINI)
    abstract fun bindGeminiAdapter(impl: GeminiAdapter): AiProviderAdapter

    @Binds
    @IntoMap
    @AiProviderTypeKey(AiProviderType.CLAUDE)
    abstract fun bindClaudeAdapter(impl: ClaudeAdapter): AiProviderAdapter

    @Binds
    @IntoMap
    @AiProviderTypeKey(AiProviderType.CUSTOM)
    abstract fun bindCustomEndpointAdapter(impl: CustomEndpointAdapter): AiProviderAdapter

    @Binds
    @Singleton
    abstract fun bindChatbotEngine(impl: BatchedChatbotQueryEngine): ChatbotEngine
}
