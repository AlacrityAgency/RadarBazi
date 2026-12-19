package com.matchmonitor.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.matchmonitor.core.data.worker.ArchiveCleanupScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class MatchMonitorApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var archiveCleanupScheduler: ArchiveCleanupScheduler

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // ArchiveCleanupWorker safely checks RetentionMode.LIVE && !dbExists before opening Room,
        // so scheduling periodic cleanup here preserves zero-disk guarantees in LIVE mode.
        runCatching {
            archiveCleanupScheduler.schedulePeriodic(this)
        }
    }
}
