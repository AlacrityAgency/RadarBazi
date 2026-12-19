package com.matchmonitor.core.data.di

import android.content.Context
import androidx.room.Room
import com.matchmonitor.core.data.local.MatchMonitorDatabase
import com.matchmonitor.core.data.repository.DataAiProviderConfigRepository
import com.matchmonitor.core.data.repository.DataMonitoringConfigRepository
import com.matchmonitor.core.data.repository.DefaultMonitoringStateController
import com.matchmonitor.core.data.repository.DualModeMatchRepository
import com.matchmonitor.core.data.security.AndroidKeystoreSecretStore
import com.matchmonitor.core.data.time.AndroidClockProvider
import com.matchmonitor.core.model.AiProviderConfigRepository
import com.matchmonitor.core.model.AnalyticsReadStore
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MonitoringConfigRepository
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.SecretStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {

    @Binds
    @Singleton
    abstract fun bindMatchRepository(impl: DualModeMatchRepository): MatchRepository

    @Binds
    @Singleton
    abstract fun bindAnalyticsReadStore(impl: DualModeMatchRepository): AnalyticsReadStore

    @Binds
    @Singleton
    abstract fun bindMonitoringConfigRepository(
        impl: DataMonitoringConfigRepository
    ): MonitoringConfigRepository

    @Binds
    @Singleton
    abstract fun bindSecretStore(impl: AndroidKeystoreSecretStore): SecretStore

    @Binds
    @Singleton
    abstract fun bindAiProviderConfigRepository(
        impl: DataAiProviderConfigRepository
    ): AiProviderConfigRepository

    @Binds
    @Singleton
    abstract fun bindMonitoringStateController(
        impl: DefaultMonitoringStateController
    ): MonitoringStateController

    @Binds
    @Singleton
    abstract fun bindClockProvider(impl: AndroidClockProvider): ClockProvider

    companion object {
        @Provides
        @Singleton
        fun provideMatchMonitorDatabase(
            @ApplicationContext context: Context
        ): MatchMonitorDatabase = Room.databaseBuilder(
            context,
            MatchMonitorDatabase::class.java,
            MatchMonitorDatabase.DATABASE_NAME
        ).build()
    }
}
