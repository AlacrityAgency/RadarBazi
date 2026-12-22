package com.matchmonitor.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matchmonitor.app.ui.navigation.MatchMonitorAppScaffold
import com.matchmonitor.app.ui.theme.AppThemeMode
import com.matchmonitor.app.ui.theme.MatchMonitorTheme
import com.matchmonitor.app.ui.theme.ThemePreferences
import com.matchmonitor.app.util.SystemStatusHelper
import com.matchmonitor.core.extraction.service.MonitoringForegroundService
import com.matchmonitor.core.model.MonitoringStateController
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var stateController: MonitoringStateController

    @Inject
    lateinit var themePreferences: ThemePreferences

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Permission result observed by HomeViewModel on resume / refresh */ }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ContextCompat.startForegroundService(
                this,
                MonitoringForegroundService.grantMediaProjectionIntent(
                    context = this,
                    resultCode = result.resultCode,
                    data = data
                )
            )
        } else {
            stateController.updateOcrConsentGranted(false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by themePreferences.observe().collectAsStateWithLifecycle(
                initialValue = themePreferences.get()
            )
            val isDark = when (themeMode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            LaunchedEffect(isDark) {
                if (isDark) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
                    )
                } else {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    )
                }
            }

            MatchMonitorTheme(darkTheme = isDark) {
                MatchMonitorAppScaffold(
                    themeMode = themeMode,
                    isDarkTheme = isDark,
                    onSelectThemeMode = themePreferences::setMode,
                    onToggleLightDark = { themePreferences.toggleLightDark(isDark) },
                    onStartMonitoring = ::startMonitoringService,
                    onStopCapture = ::stopCaptureService,
                    onRequestAccessibilitySettings = ::openAccessibilitySettings,
                    onRequestMediaProjection = ::launchMediaProjectionConsent,
                    onRequestNotificationsPermission = ::requestNotificationPermission
                )
            }
        }
    }

    private fun startMonitoringService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !SystemStatusHelper.isPostNotificationsGranted(this)
        ) {
            requestNotificationPermission()
        }
        ContextCompat.startForegroundService(
            this,
            MonitoringForegroundService.startMonitoringIntent(this)
        )
    }

    private fun stopCaptureService() {
        runCatching {
            startService(MonitoringForegroundService.stopCaptureIntent(this))
        }
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(intent) }
    }

    private fun launchMediaProjectionConsent() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: return
        mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
