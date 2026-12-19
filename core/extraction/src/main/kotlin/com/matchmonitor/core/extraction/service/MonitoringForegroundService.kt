package com.matchmonitor.core.extraction.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.matchmonitor.core.extraction.ocr.MediaProjectionController
import com.matchmonitor.core.model.MatchRepository
import com.matchmonitor.core.model.MonitoringConfigRepository
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.RetentionMode
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MonitoringForegroundService : LifecycleService() {

    @Inject lateinit var matchRepository: MatchRepository
    @Inject lateinit var configRepository: MonitoringConfigRepository
    @Inject lateinit var stateController: MonitoringStateController
    @Inject lateinit var mediaProjectionController: MediaProjectionController

    private var notificationUpdateJob: Job? = null
    @Volatile
    private var capturingActive: Boolean = false

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        stateController.updateServiceRunning(true)
        mediaProjectionController.setOnProjectionStoppedListener {
            downgradeForegroundToDataSync()
        }
        startForegroundCompat(includeMediaProjection = mediaProjectionController.hasActiveProjection())
        observeNotificationState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START_MONITORING, null -> {
                capturingActive = true
                stateController.updateCapturing(true)
                lifecycleScope.launch {
                    val config = runCatching { configRepository.getConfig() }.getOrNull()
                    val targetPackages = config?.targetPackages ?: emptySet()
                    runCatching { matchRepository.startSession(targetPackages) }
                }
                startForegroundCompat(includeMediaProjection = mediaProjectionController.hasActiveProjection())
            }

            ACTION_STOP_CAPTURE -> {
                capturingActive = false
                stateController.updateCapturing(false)
                mediaProjectionController.stopProjection()
                lifecycleScope.launch {
                    try {
                        runCatching { matchRepository.stopCapturePauseSession() }
                    } finally {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
                return START_NOT_STICKY
            }

            ACTION_GRANT_MEDIA_PROJECTION -> {
                val resultCode = intent.getIntExtra(EXTRA_PROJECTION_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val dataIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
                }
                if (resultCode == Activity.RESULT_OK && dataIntent != null) {
                    // API 34+ requires promotion to MEDIA_PROJECTION foreground type before starting capture,
                    // AFTER user consent RESULT_OK has been received.
                    startForegroundCompat(includeMediaProjection = true)
                    val started = mediaProjectionController.startProjection(resultCode, dataIntent)
                    if (!started) {
                        stateController.updateOcrConsentGranted(false)
                        downgradeForegroundToDataSync()
                    }
                } else {
                    stateController.updateOcrConsentGranted(false)
                    downgradeForegroundToDataSync()
                }
            }

            ACTION_REVOKE_MEDIA_PROJECTION -> {
                mediaProjectionController.stopProjection()
                downgradeForegroundToDataSync()
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (capturingActive) {
            val restartIntent = Intent(applicationContext, MonitoringForegroundService::class.java).apply {
                action = ACTION_START_MONITORING
            }
            runCatching {
                ContextCompat.startForegroundService(applicationContext, restartIntent)
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        notificationUpdateJob?.cancel()
        mediaProjectionController.setOnProjectionStoppedListener(null)
        stateController.updateCapturing(false)
        stateController.updateServiceRunning(false)
        super.onDestroy()
    }

    private fun observeNotificationState() {
        notificationUpdateJob?.cancel()
        notificationUpdateJob = lifecycleScope.launch {
            combine(
                matchRepository.observeRetentionConfig(),
                matchRepository.observeMatches(),
                stateController.observeStatus()
            ) { retention, matches, status ->
                Triple(retention.mode, matches.size, status.isOcrConsentGranted)
            }.collect { (mode, matchCount, ocrGranted) ->
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                manager?.notify(
                    NOTIFICATION_ID,
                    buildNotification(mode, matchCount, ocrGranted)
                )
            }
        }
    }

    private fun downgradeForegroundToDataSync() {
        runCatching {
            startForegroundCompat(includeMediaProjection = false)
        }
    }

    private fun startForegroundCompat(includeMediaProjection: Boolean) {
        val notification = buildNotification(
            retentionMode = RetentionMode.ARCHIVE,
            matchCount = 0,
            ocrGranted = includeMediaProjection
        )
        val serviceType = resolveForegroundServiceType(includeMediaProjection, Build.VERSION.SDK_INT)
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun buildNotification(
        retentionMode: RetentionMode,
        matchCount: Int,
        ocrGranted: Boolean
    ): Notification {
        val modeLabel = when (retentionMode) {
            RetentionMode.LIVE -> "حافظه موقت زنده"
            RetentionMode.ARCHIVE -> "آرشیو SQLite"
        }
        val ocrSuffix = if (ocrGranted) " | OCR فعال" else ""
        val contentText = "حالت: $modeLabel | مسابقات ثبت‌شده: $matchCount$ocrSuffix"

        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = launchIntent?.let { intent ->
            PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val stopIntent = Intent(this, MonitoringForegroundService::class.java).apply {
            action = ACTION_STOP_CAPTURE
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("پایش فعال مسابقه")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (pendingIntent != null) setContentIntent(pendingIntent)
                addAction(android.R.drawable.ic_media_pause, "توقف پایش", stopPendingIntent)
            }
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "وضعیت پایش مسابقه",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "نمایش وضعیت سرویس پایشگر فقط‌خواندنی مسابقه"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "match_monitor_channel"
        const val NOTIFICATION_ID = 4101

        const val ACTION_START_MONITORING = "com.matchmonitor.action.START_MONITORING"
        const val ACTION_STOP_CAPTURE = "com.matchmonitor.action.STOP_CAPTURE"
        const val ACTION_GRANT_MEDIA_PROJECTION = "com.matchmonitor.action.GRANT_MEDIA_PROJECTION"
        const val ACTION_REVOKE_MEDIA_PROJECTION = "com.matchmonitor.action.REVOKE_MEDIA_PROJECTION"

        const val EXTRA_PROJECTION_RESULT_CODE = "extra_projection_result_code"
        const val EXTRA_PROJECTION_DATA = "extra_projection_data"

        fun resolveForegroundServiceType(
            includeMediaProjection: Boolean,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): Int {
            return if (sdkInt >= Build.VERSION_CODES.Q) {
                if (includeMediaProjection) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                }
            } else {
                0
            }
        }

        fun startMonitoringIntent(context: Context): Intent =
            Intent(context, MonitoringForegroundService::class.java).apply {
                action = ACTION_START_MONITORING
            }

        fun stopCaptureIntent(context: Context): Intent =
            Intent(context, MonitoringForegroundService::class.java).apply {
                action = ACTION_STOP_CAPTURE
            }

        fun grantMediaProjectionIntent(
            context: Context,
            resultCode: Int,
            data: Intent
        ): Intent = Intent(context, MonitoringForegroundService::class.java).apply {
            action = ACTION_GRANT_MEDIA_PROJECTION
            putExtra(EXTRA_PROJECTION_RESULT_CODE, resultCode)
            putExtra(EXTRA_PROJECTION_DATA, data)
        }
    }
}
