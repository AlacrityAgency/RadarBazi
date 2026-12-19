package com.matchmonitor.core.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.matchmonitor.core.data.local.MatchMonitorDatabase
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.RetentionMode
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@HiltWorker
class ArchiveCleanupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val matchRepository: MatchRepository,
    private val clockProvider: ClockProvider
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val config = matchRepository.getRetentionConfig()
        val dbExists = applicationContext.getDatabasePath(MatchMonitorDatabase.DATABASE_NAME).exists()
        if (config.mode == RetentionMode.LIVE && !dbExists) {
            return Result.success()
        }
        return runCatching {
            matchRepository.purgeExpiredArchiveData(clockProvider.now().wallMs)
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    companion object {
        const val PERIODIC_WORK_NAME = "match_monitor_archive_cleanup_periodic"
        const val IMMEDIATE_WORK_NAME = "match_monitor_archive_cleanup_now"
    }
}

@Singleton
class ArchiveCleanupScheduler @Inject constructor() {
    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<ArchiveCleanupWorker>(24, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            ArchiveCleanupWorker.PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun enqueueImmediate(context: Context) {
        val request = OneTimeWorkRequestBuilder<ArchiveCleanupWorker>()
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ArchiveCleanupWorker.IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
