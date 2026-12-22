package com.matchmonitor.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class RadarColorPalette(
    val isDark: Boolean,
    val primary: Color,
    val primarySolid: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val warningRedBg: Color,
    val warningRedBorder: Color,
    val warningRedText: Color,
    val warningAmberBg: Color,
    val warningAmberBorder: Color,
    val warningAmberText: Color,
    val successGreenBg: Color,
    val successGreenText: Color,
    val neutralBg: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val heroSurface: Color,
    val scorePillBg: Color,
    val scorePillBorder: Color,
    val outline: Color,
    val outlineVariant: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color
)

/**
 * Light Theme — Broadcast Paper (WCAG AA >= 4.5:1)
 */
val RadarLightPalette = RadarColorPalette(
    isDark = false,
    primary = Color(0xFF0B5394),
    primarySolid = Color(0xFF0B5394),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCEBFA),
    onPrimaryContainer = Color(0xFF062849),
    secondary = Color(0xFF157347),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD8F3E5),
    onSecondaryContainer = Color(0xFF07331E),
    warningRedBg = Color(0xFFFDECEC),
    warningRedBorder = Color(0xFFDC2626),
    warningRedText = Color(0xFFB42318),
    warningAmberBg = Color(0xFFFEF4E2),
    warningAmberBorder = Color(0xFFD97706),
    warningAmberText = Color(0xFF9A4D06),
    successGreenBg = Color(0xFFE6F6EC),
    successGreenText = Color(0xFF157347),
    neutralBg = Color(0xFFF3F6FA),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFECF1F7),
    heroSurface = Color(0xFFF7FAFF),
    scorePillBg = Color(0xFFE4EEF9),
    scorePillBorder = Color(0xFF9CC3EA),
    outline = Color(0xFFD0DCEB),
    outlineVariant = Color(0xFFE2EBF5),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569)
)

/**
 * Dark Theme — Deep Court Slate (WCAG AA >= 4.5:1)
 */
val RadarDarkPalette = RadarColorPalette(
    isDark = true,
    primary = Color(0xFF38BDF8),
    primarySolid = Color(0xFF0284C7),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF12344D),
    onPrimaryContainer = Color(0xFFD2EFFF),
    secondary = Color(0xFF34D399),
    onSecondary = Color(0xFF04291E),
    secondaryContainer = Color(0xFF10362C),
    onSecondaryContainer = Color(0xFFC5F7E4),
    warningRedBg = Color(0xFF31161C),
    warningRedBorder = Color(0xFFEF4444),
    warningRedText = Color(0xFFFCA5A5),
    warningAmberBg = Color(0xFF2D220E),
    warningAmberBorder = Color(0xFFF59E0B),
    warningAmberText = Color(0xFFFCD34D),
    successGreenBg = Color(0xFF102B22),
    successGreenText = Color(0xFF4ADE80),
    neutralBg = Color(0xFF0B111C),
    surface = Color(0xFF121B2B),
    surfaceVariant = Color(0xFF182438),
    heroSurface = Color(0xFF162338),
    scorePillBg = Color(0xFF0B1220),
    scorePillBorder = Color(0xFF275A7E),
    outline = Color(0xFF283852),
    outlineVariant = Color(0xFF1E2C42),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF94A3B8)
)

val LocalRadarColors = staticCompositionLocalOf { RadarLightPalette }

/**
 * Theme-adaptive semantic color tokens used across all RadarBazi screens.
 * Every property automatically resolves to Dark or Light tokens via [LocalRadarColors].
 */
object MatchMonitorColors {
    val Primary: Color @Composable get() = LocalRadarColors.current.primary
    val PrimarySolid: Color @Composable get() = LocalRadarColors.current.primarySolid
    val OnPrimary: Color @Composable get() = LocalRadarColors.current.onPrimary
    val PrimaryContainer: Color @Composable get() = LocalRadarColors.current.primaryContainer
    val OnPrimaryContainer: Color @Composable get() = LocalRadarColors.current.onPrimaryContainer

    val Secondary: Color @Composable get() = LocalRadarColors.current.secondary
    val OnSecondary: Color @Composable get() = LocalRadarColors.current.onSecondary
    val SecondaryContainer: Color @Composable get() = LocalRadarColors.current.secondaryContainer
    val OnSecondaryContainer: Color @Composable get() = LocalRadarColors.current.onSecondaryContainer

    val WarningRedBg: Color @Composable get() = LocalRadarColors.current.warningRedBg
    val WarningRedBorder: Color @Composable get() = LocalRadarColors.current.warningRedBorder
    val WarningRedText: Color @Composable get() = LocalRadarColors.current.warningRedText

    val WarningAmberBg: Color @Composable get() = LocalRadarColors.current.warningAmberBg
    val WarningAmberBorder: Color @Composable get() = LocalRadarColors.current.warningAmberBorder
    val WarningAmberText: Color @Composable get() = LocalRadarColors.current.warningAmberText

    val SuccessGreenBg: Color @Composable get() = LocalRadarColors.current.successGreenBg
    val SuccessGreenText: Color @Composable get() = LocalRadarColors.current.successGreenText

    val NeutralBg: Color @Composable get() = LocalRadarColors.current.neutralBg
    val Surface: Color @Composable get() = LocalRadarColors.current.surface
    val SurfaceVariant: Color @Composable get() = LocalRadarColors.current.surfaceVariant
    val HeroSurface: Color @Composable get() = LocalRadarColors.current.heroSurface
    val ScorePillBg: Color @Composable get() = LocalRadarColors.current.scorePillBg
    val ScorePillBorder: Color @Composable get() = LocalRadarColors.current.scorePillBorder
    val Outline: Color @Composable get() = LocalRadarColors.current.outline
}

private val LightColorScheme = lightColorScheme(
    primary = RadarLightPalette.primarySolid,
    onPrimary = RadarLightPalette.onPrimary,
    primaryContainer = RadarLightPalette.primaryContainer,
    onPrimaryContainer = RadarLightPalette.onPrimaryContainer,
    secondary = RadarLightPalette.secondary,
    onSecondary = RadarLightPalette.onSecondary,
    secondaryContainer = RadarLightPalette.secondaryContainer,
    onSecondaryContainer = RadarLightPalette.onSecondaryContainer,
    background = RadarLightPalette.neutralBg,
    onBackground = RadarLightPalette.onSurface,
    surface = RadarLightPalette.surface,
    onSurface = RadarLightPalette.onSurface,
    surfaceVariant = RadarLightPalette.surfaceVariant,
    onSurfaceVariant = RadarLightPalette.onSurfaceVariant,
    outline = RadarLightPalette.outline,
    outlineVariant = RadarLightPalette.outlineVariant,
    error = RadarLightPalette.warningRedBorder,
    onError = Color.White,
    errorContainer = RadarLightPalette.warningRedBg,
    onErrorContainer = RadarLightPalette.warningRedText
)

private val DarkColorScheme = darkColorScheme(
    primary = RadarDarkPalette.primarySolid,
    onPrimary = RadarDarkPalette.onPrimary,
    primaryContainer = RadarDarkPalette.primaryContainer,
    onPrimaryContainer = RadarDarkPalette.onPrimaryContainer,
    secondary = RadarDarkPalette.secondary,
    onSecondary = RadarDarkPalette.onSecondary,
    secondaryContainer = RadarDarkPalette.secondaryContainer,
    onSecondaryContainer = RadarDarkPalette.onSecondaryContainer,
    background = RadarDarkPalette.neutralBg,
    onBackground = RadarDarkPalette.onSurface,
    surface = RadarDarkPalette.surface,
    onSurface = RadarDarkPalette.onSurface,
    surfaceVariant = RadarDarkPalette.surfaceVariant,
    onSurfaceVariant = RadarDarkPalette.onSurfaceVariant,
    outline = RadarDarkPalette.outline,
    outlineVariant = RadarDarkPalette.outlineVariant,
    error = RadarDarkPalette.warningRedBorder,
    onError = Color.White,
    errorContainer = RadarDarkPalette.warningRedBg,
    onErrorContainer = RadarDarkPalette.warningRedText
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

private val AppTypography = Typography(
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 28.sp),
    titleMedium = TextStyle(fontSize = 15.5.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontSize = 14.5.sp, fontWeight = FontWeight.Normal, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 15.sp)
)

val TabularNumberStyle = TextStyle(
    fontFeatureSettings = "tnum"
)

@Composable
fun MatchMonitorTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) RadarDarkPalette else RadarLightPalette
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalRadarColors provides palette
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
