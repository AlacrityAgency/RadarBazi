package com.matchmonitor.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp

object MatchMonitorColors {
    val Primary = Color(0xFF0F4C81)
    val OnPrimary = Color(0xFFFFFFFF)
    val PrimaryContainer = Color(0xFFD6E4FF)
    val OnPrimaryContainer = Color(0xFF001B3E)

    val Secondary = Color(0xFF1D6F5F)
    val OnSecondary = Color(0xFFFFFFFF)
    val SecondaryContainer = Color(0xFFC5EFE4)
    val OnSecondaryContainer = Color(0xFF00201A)

    val WarningRedBg = Color(0xFFFDECEA)
    val WarningRedBorder = Color(0xFFB3261E)
    val WarningRedText = Color(0xFF8C1D18)

    val WarningAmberBg = Color(0xFFFFF4E5)
    val WarningAmberBorder = Color(0xFFB25E09)
    val WarningAmberText = Color(0xFF663C00)

    val SuccessGreenBg = Color(0xFFE8F5E9)
    val SuccessGreenText = Color(0xFF1B5E20)

    val NeutralBg = Color(0xFFF6F7FA)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceVariant = Color(0xFFECEFF4)
    val Outline = Color(0xFFC5CCD6)
}

private val LightColorScheme = lightColorScheme(
    primary = MatchMonitorColors.Primary,
    onPrimary = MatchMonitorColors.OnPrimary,
    primaryContainer = MatchMonitorColors.PrimaryContainer,
    onPrimaryContainer = MatchMonitorColors.OnPrimaryContainer,
    secondary = MatchMonitorColors.Secondary,
    onSecondary = MatchMonitorColors.OnSecondary,
    secondaryContainer = MatchMonitorColors.SecondaryContainer,
    onSecondaryContainer = MatchMonitorColors.OnSecondaryContainer,
    background = MatchMonitorColors.NeutralBg,
    surface = MatchMonitorColors.Surface,
    surfaceVariant = MatchMonitorColors.SurfaceVariant,
    outline = MatchMonitorColors.Outline,
    error = MatchMonitorColors.WarningRedBorder
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF9ECAFF),
    onPrimary = Color(0xFF003258),
    primaryContainer = Color(0xFF00497D),
    onPrimaryContainer = Color(0xFFD1E4FF),
    secondary = Color(0xFF7FD6C2),
    onSecondary = Color(0xFF00382E)
)

private val AppTypography = Typography(
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
)

val TabularNumberStyle = TextStyle(
    fontFeatureSettings = "tnum"
)

@Composable
fun MatchMonitorTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            content = content
        )
    }
}
