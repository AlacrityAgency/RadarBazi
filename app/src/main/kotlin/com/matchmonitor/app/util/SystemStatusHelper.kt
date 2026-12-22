package com.matchmonitor.app.util

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import com.matchmonitor.core.extraction.accessibility.MatchMonitorAccessibilityService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SystemStatusHelper {

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expectedComponent = ComponentName(context, MatchMonitorAccessibilityService::class.java)
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val enabledByManager = manager
            ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.any { info ->
                val serviceInfo = info.resolveInfo?.serviceInfo ?: return@any false
                serviceInfo.packageName == expectedComponent.packageName &&
                    serviceInfo.name == expectedComponent.className
            } == true
        if (enabledByManager) return true

        val settingValue = runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull().orEmpty()
        return settingValue.split(':').any { entry ->
            ComponentName.unflattenFromString(entry) == expectedComponent
        }
    }

    fun isPostNotificationsGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun formatLocalTimeMs(wallMs: Long?): String {
        if (wallMs == null || wallMs <= 0L) return "نامشخص"
        val sdf = SimpleDateFormat("yyyy/MM/dd HH:mm:ss.SSS", Locale.US)
        return sdf.format(Date(wallMs))
    }

    fun formatClockMinuteSecond(minute: Int?, second: Int?): String {
        if (minute == null || second == null) return "نامشخص"
        return "\u2066${String.format(Locale.US, "%02d:%02d", minute, second)}\u2069"
    }

    fun formatScorePair(home: Int?, away: Int?, unknownToken: String = "؟"): String =
        "\u2066${home ?: unknownToken} - ${away ?: unknownToken}\u2069"

    fun formatDelta(previous: Double?, current: Double?): String {
        if (previous == null || current == null) return "نامشخص"
        val delta = current - previous
        val prefix = if (delta > 0) "+" else ""
        return "$prefix${String.format(Locale.US, "%.2f", delta)}"
    }
}
