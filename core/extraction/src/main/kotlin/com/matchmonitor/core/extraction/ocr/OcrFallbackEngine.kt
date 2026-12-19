package com.matchmonitor.core.extraction.ocr

import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.MonitoringConfig
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OcrFallbackEngine @Inject constructor(
    private val mediaProjectionController: MediaProjectionController,
    private val ocrRecognizer: OcrRecognizer,
    private val clockProvider: ClockProvider
) {
    /**
     * Returns true when Accessibility yielded zero/insufficient readable text for a target window.
     */
    fun isAccessibilityOutputInsufficient(accessibilitySnapshot: ScreenSnapshot?): Boolean {
        if (accessibilitySnapshot == null) return true
        val lines = accessibilitySnapshot.readableLines()
        if (lines.isEmpty()) return true
        val totalReadableChars = lines.sumOf { it.trim().length }
        return totalReadableChars < MIN_READABLE_CHARS_THRESHOLD
    }

    suspend fun tryCaptureFallback(
        packageName: String,
        accessibilitySnapshot: ScreenSnapshot?,
        config: MonitoringConfig
    ): ScreenSnapshot? {
        if (!config.ocrFallbackEnabled) return null
        if (!isAccessibilityOutputInsufficient(accessibilitySnapshot)) return null
        if (!mediaProjectionController.hasActiveProjection()) return null

        val bitmap = mediaProjectionController.captureInMemoryBitmap() ?: return null
        return try {
            ocrRecognizer.recognize(
                bitmap = bitmap,
                packageName = packageName,
                observedAt = clockProvider.now()
            )
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    companion object {
        const val MIN_READABLE_CHARS_THRESHOLD = 4
    }
}
