package com.matchmonitor.core.extraction.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MonitoringConfigRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class BootCompletedReceiver : BroadcastReceiver() {

    @Inject lateinit var matchRepository: MatchRepository
    @Inject lateinit var configRepository: MonitoringConfigRepository

    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context ?: return
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                handleBootEvent(ctx)
            } finally {
                pendingResult.finish()
            }
        }
    }

    internal suspend fun handleBootEvent(context: Context) {
        // Safely marks interrupted Archive sessions without touching Room in Live mode
        runCatching { matchRepository.markInterruptedArchiveSessionsOnBoot() }

        val config = runCatching { configRepository.getConfig() }.getOrNull()
        if (config?.autoStartOnBoot == true) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    MonitoringForegroundService.startMonitoringIntent(context)
                )
            }
        }
    }
}
