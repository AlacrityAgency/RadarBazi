package com.matchmonitor.app.ui.theme

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class AppThemeMode(val persianLabel: String) {
    DARK("تاریک"),
    LIGHT("روشن"),
    SYSTEM("سیستم")
}

@Singleton
class ThemePreferences @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val modeFlow = MutableStateFlow(readMode())

    fun observe(): Flow<AppThemeMode> = modeFlow.asStateFlow()

    fun get(): AppThemeMode = modeFlow.value

    fun setMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        modeFlow.value = mode
    }

    fun toggleLightDark(currentlyDark: Boolean) {
        setMode(if (currentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK)
    }

    private fun readMode(): AppThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, null) ?: return AppThemeMode.DARK
        return runCatching { AppThemeMode.valueOf(raw) }.getOrDefault(AppThemeMode.DARK)
    }

    companion object {
        private const val PREFS_NAME = "radar_bazi_theme_prefs"
        private const val KEY_THEME_MODE = "app_theme_mode"
    }
}
