package com.matchmonitor.core.extraction.ocr

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.matchmonitor.core.extraction.FakeClockProvider
import com.matchmonitor.core.extraction.model.NodeBounds
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.extraction.newTestStateController
import com.matchmonitor.core.extraction.parser.MatchScreenParser
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.TimeSnapshot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OcrGroupingTest {

    private val parser = MatchScreenParser()
    private val clock = FakeClockProvider()

    @Test
    fun `groups OCR text lines by Y-band and X-order for RTL and LTR parsing`() {
        val rtlBoxes = listOf(
            OcrLineBox("میزبان", NodeBounds(750, 100, 950, 140)),
            OcrLineBox("شهرداری گرگان", NodeBounds(350, 105, 700, 142)),
            OcrLineBox("میهمان", NodeBounds(750, 200, 950, 240)),
            OcrLineBox("ذوب‌آهن اصفهان", NodeBounds(350, 204, 700, 242)),
            OcrLineBox("امتیاز میزبان", NodeBounds(700, 300, 950, 340)),
            OcrLineBox("76", NodeBounds(560, 304, 620, 340)),
            OcrLineBox("امتیاز میهمان", NodeBounds(700, 380, 950, 420)),
            OcrLineBox("71", NodeBounds(560, 383, 620, 420)),
            OcrLineBox("ضریب برد میزبان", NodeBounds(680, 460, 950, 500)),
            OcrLineBox("1.65", NodeBounds(520, 462, 620, 500))
        )

        val root = MlKitOcrRecognizer.buildRowSnapshotsFromLines(rtlBoxes)
        val snapshot = ScreenSnapshot(
            packageName = "com.target",
            sourceMethod = ObservationSource.OCR_MLKIT,
            rootNode = root,
            observedAt = clock.now(),
            isRtlHint = true
        )
        val parsed = parser.parse(snapshot)
        assertEquals("شهرداری گرگان", parsed.homeTeamName)
        assertEquals("ذوب‌آهن اصفهان", parsed.awayTeamName)
        assertEquals(76, parsed.homeScore)
        assertEquals(71, parsed.awayScore)
        assertEquals(1, parsed.oddsEntries.size)
        assertEquals("1.65", parsed.oddsEntries.first().oddsValueRaw)
    }

    @Test
    fun `detects insufficient accessibility output correctly for OCR fallback gate`() {
        val emptySnapshot = ScreenSnapshot(
            packageName = "com.target",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = UiNodeSnapshot(),
            observedAt = clock.now()
        )
        val richSnapshot = ScreenSnapshot(
            packageName = "com.target",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = UiNodeSnapshot(
                children = listOf(UiNodeSnapshot(text = "شهرداری گرگان 74 - 68 ذوب‌آهن اصفهان"))
            ),
            observedAt = clock.now()
        )

        val isEmptyInsufficient = emptySnapshot.readableLines().sumOf { it.length } < OcrFallbackEngine.MIN_READABLE_CHARS_THRESHOLD
        val isRichInsufficient = richSnapshot.readableLines().sumOf { it.length } < OcrFallbackEngine.MIN_READABLE_CHARS_THRESHOLD
        assertTrue(isEmptyInsufficient)
        assertFalse(isRichInsufficient)
    }

    @Test
    fun `tryCaptureFallback invokes OcrRecognizer only when enabled, insufficient, and projection active, and recycles bitmap`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val stateController = newTestStateController()
        var projectionActive = true
        val capturedBitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

        val fakeProjectionController = object : MediaProjectionController(context, stateController) {
            override fun hasActiveProjection(): Boolean = projectionActive
            override fun captureInMemoryBitmap(): Bitmap? = if (projectionActive) capturedBitmap else null
        }

        var recognizerCalls = 0
        val fakeRecognizer = object : OcrRecognizer {
            override suspend fun recognize(
                bitmap: Bitmap,
                packageName: String,
                observedAt: TimeSnapshot
            ): ScreenSnapshot {
                recognizerCalls += 1
                assertFalse(bitmap.isRecycled)
                return ScreenSnapshot(
                    packageName = packageName,
                    sourceMethod = ObservationSource.OCR_MLKIT,
                    rootNode = UiNodeSnapshot(
                        children = listOf(UiNodeSnapshot(text = "Tehran Eagles 80 - 74 Shiraz Falcons"))
                    ),
                    observedAt = observedAt
                )
            }
        }

        val engine = OcrFallbackEngine(fakeProjectionController, fakeRecognizer, clock)
        val emptyA11y = ScreenSnapshot(
            packageName = "com.target",
            sourceMethod = ObservationSource.ACCESSIBILITY,
            rootNode = UiNodeSnapshot(),
            observedAt = clock.now()
        )

        // Disabled -> skips OCR
        assertNull(
            engine.tryCaptureFallback("com.target", emptyA11y, MonitoringConfig(ocrFallbackEnabled = false))
        )
        assertEquals(0, recognizerCalls)

        // Sufficient accessibility output -> skips OCR
        val richA11y = emptyA11y.copy(
            rootNode = UiNodeSnapshot(children = listOf(UiNodeSnapshot(text = "Tehran Eagles 80 - 74 Shiraz Falcons")))
        )
        assertNull(
            engine.tryCaptureFallback("com.target", richA11y, MonitoringConfig(ocrFallbackEnabled = true))
        )
        assertEquals(0, recognizerCalls)

        // Enabled + insufficient + projection active -> runs in-memory OCR and recycles bitmap
        val result = engine.tryCaptureFallback("com.target", emptyA11y, MonitoringConfig(ocrFallbackEnabled = true))
        assertNotNull(result)
        assertEquals(ObservationSource.OCR_MLKIT, result!!.sourceMethod)
        assertEquals(1, recognizerCalls)
        assertTrue(capturedBitmap.isRecycled)

        // Inactive projection -> skips OCR
        projectionActive = false
        assertNull(
            engine.tryCaptureFallback("com.target", emptyA11y, MonitoringConfig(ocrFallbackEnabled = true))
        )
        assertEquals(1, recognizerCalls)
    }
}
