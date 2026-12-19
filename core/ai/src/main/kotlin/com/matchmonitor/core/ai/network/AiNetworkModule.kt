package com.matchmonitor.core.ai.network

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AiOkHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AiRetrofit

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AiJson

@Module
@InstallIn(SingletonComponent::class)
object AiNetworkModule {

    @Provides
    @Singleton
    @AiJson
    fun provideAiJson(): Json = AiJsonProvider.json

    @Provides
    @Singleton
    @AiOkHttpClient
    fun provideAiOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        // Explicitly disable disk caching so Live-mode payloads and responses never touch disk.
        .cache(null)
        // Zero HttpLoggingInterceptor attached: API keys and Live data must never be logged to Logcat.
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    @AiRetrofit
    fun provideAiRetrofit(
        @AiOkHttpClient okHttpClient: OkHttpClient,
        @AiJson json: Json
    ): Retrofit {
        val contentType = "application/json; charset=utf-8".toMediaType()
        return Retrofit.Builder()
            .baseUrl("https://localhost/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
    }

    @Provides
    @Singleton
    fun provideAiRetrofitApi(
        @AiRetrofit retrofit: Retrofit
    ): AiRetrofitApi = retrofit.create(AiRetrofitApi::class.java)

    /**
     * Convenience factory for unit tests without Hilt.
     */
    fun createApiForTest(okHttpClient: OkHttpClient = provideAiOkHttpClient()): AiRetrofitApi {
        val clientNoCache = okHttpClient.newBuilder().cache(null).build()
        return provideAiRetrofitApi(provideAiRetrofit(clientNoCache, AiJsonProvider.json))
    }
}
