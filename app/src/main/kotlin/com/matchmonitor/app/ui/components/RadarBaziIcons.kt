package com.matchmonitor.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight Material-style 24dp vector icons used in bottom navigation so the app avoids
 * bundling the ~42 MB `material-icons-extended` DEX library.
 */
object RadarBaziIcons {

    val Matches: ImageVector by lazy {
        ImageVector.Builder(
            name = "Matches",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                // Outer circle (basketball / live match arena)
                moveTo(12f, 2.5f)
                arcToRelative(9.5f, 9.5f, 0f, isMoreThanHalf = true, isPositiveArc = false, 0f, 19f)
                arcToRelative(9.5f, 9.5f, 0f, isMoreThanHalf = true, isPositiveArc = false, 0f, -19f)
                // Horizontal seam
                moveTo(2.5f, 12f)
                horizontalLineTo(21.5f)
                // Vertical seam
                moveTo(12f, 2.5f)
                verticalLineTo(21.5f)
                // Left curved seam
                moveTo(5.6f, 5.1f)
                curveTo(8.5f, 8.2f, 8.5f, 15.8f, 5.6f, 18.9f)
                // Right curved seam
                moveTo(18.4f, 5.1f)
                curveTo(15.5f, 8.2f, 15.5f, 15.8f, 18.4f, 18.9f)
            }
        }.build()
    }

    val Chatbot: ImageVector by lazy {
        ImageVector.Builder(
            name = "Chatbot",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(20f, 2f)
                horizontalLineTo(4f)
                curveTo(2.9f, 2f, 2.01f, 2.9f, 2.01f, 4f)
                lineTo(2f, 22f)
                lineTo(6f, 18f)
                horizontalLineTo(20f)
                curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f)
                verticalLineTo(4f)
                curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f)
                close()
                moveTo(6f, 9f)
                horizontalLineTo(18f)
                verticalLineTo(11f)
                horizontalLineTo(6f)
                verticalLineTo(9f)
                close()
                moveTo(14f, 14f)
                horizontalLineTo(6f)
                verticalLineTo(12f)
                horizontalLineTo(14f)
                verticalLineTo(14f)
                close()
                moveTo(18f, 8f)
                horizontalLineTo(6f)
                verticalLineTo(6f)
                horizontalLineTo(18f)
                verticalLineTo(8f)
                close()
            }
        }.build()
    }

    val AiModels: ImageVector by lazy {
        ImageVector.Builder(
            name = "AiModels",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(20f, 9f)
                verticalLineTo(7f)
                curveTo(20f, 5.9f, 19.1f, 5f, 18f, 5f)
                horizontalLineTo(15f)
                curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f)
                curveTo(10.34f, 2f, 9f, 3.34f, 9f, 5f)
                horizontalLineTo(6f)
                curveTo(4.9f, 5f, 4f, 5.9f, 4f, 7f)
                verticalLineTo(9f)
                curveTo(2.34f, 9f, 1f, 10.34f, 1f, 12f)
                curveTo(1f, 13.66f, 2.34f, 15f, 4f, 15f)
                verticalLineTo(19f)
                curveTo(4f, 20.1f, 4.9f, 21f, 6f, 21f)
                horizontalLineTo(18f)
                curveTo(19.1f, 21f, 20f, 20.1f, 20f, 19f)
                verticalLineTo(15f)
                curveTo(21.66f, 15f, 23f, 13.66f, 23f, 12f)
                curveTo(23f, 10.34f, 21.66f, 9f, 20f, 9f)
                close()
                moveTo(7.5f, 11.5f)
                curveTo(7.5f, 10.67f, 8.17f, 10f, 9f, 10f)
                curveTo(9.83f, 10f, 10.5f, 10.67f, 10.5f, 11.5f)
                curveTo(10.5f, 12.33f, 9.83f, 13f, 9f, 13f)
                curveTo(8.17f, 13f, 7.5f, 12.33f, 7.5f, 11.5f)
                close()
                moveTo(16f, 17f)
                horizontalLineTo(8f)
                verticalLineTo(15f)
                horizontalLineTo(16f)
                verticalLineTo(17f)
                close()
                moveTo(15f, 13f)
                curveTo(14.17f, 13f, 13.5f, 12.33f, 13.5f, 11.5f)
                curveTo(13.5f, 10.67f, 14.17f, 10f, 15f, 10f)
                curveTo(15.83f, 10f, 16.5f, 10.67f, 16.5f, 11.5f)
                curveTo(16.5f, 12.33f, 15.83f, 13f, 15f, 13f)
                close()
            }
        }.build()
    }

    val RadarPulse: ImageVector by lazy {
        ImageVector.Builder(
            name = "RadarPulse",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3f, 12f)
                horizontalLineTo(7f)
                lineTo(9.5f, 6f)
                lineTo(13.5f, 18f)
                lineTo(16f, 12f)
                horizontalLineTo(21f)
            }
        }.build()
    }

    val Sun: ImageVector by lazy {
        ImageVector.Builder(
            name = "Sun",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 8f)
                arcToRelative(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = false, 0f, 8f)
                arcToRelative(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = false, 0f, -8f)
                moveTo(12f, 2f); verticalLineTo(4f)
                moveTo(12f, 20f); verticalLineTo(22f)
                moveTo(4.93f, 4.93f); lineTo(6.34f, 6.34f)
                moveTo(17.66f, 17.66f); lineTo(19.07f, 19.07f)
                moveTo(2f, 12f); horizontalLineTo(4f)
                moveTo(20f, 12f); horizontalLineTo(22f)
                moveTo(6.34f, 17.66f); lineTo(4.93f, 19.07f)
                moveTo(19.07f, 4.93f); lineTo(17.66f, 6.34f)
            }
        }.build()
    }

    val Moon: ImageVector by lazy {
        ImageVector.Builder(
            name = "Moon",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(20.5f, 14.2f)
                arcToRelative(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, -10.7f, -10.7f)
                arcToRelative(6.7f, 6.7f, 0f, isMoreThanHalf = false, isPositiveArc = false, 10.7f, 10.7f)
                close()
            }
        }.build()
    }
}
