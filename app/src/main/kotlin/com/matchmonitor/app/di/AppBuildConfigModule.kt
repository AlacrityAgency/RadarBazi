package com.matchmonitor.app.di

import com.matchmonitor.app.BuildConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Named

@Module
@InstallIn(SingletonComponent::class)
object AppBuildConfigModule {

    @Provides
    @Named("defaultKayaApiKey")
    fun provideDefaultKayaApiKey(): String = BuildConfig.DEFAULT_KAYA_API_KEY
}
