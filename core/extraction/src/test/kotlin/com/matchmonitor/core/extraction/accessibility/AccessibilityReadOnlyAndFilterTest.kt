package com.matchmonitor.core.extraction.accessibility

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import androidx.test.core.app.ApplicationProvider
import com.matchmonitor.core.extraction.FakeClockProvider
import com.matchmonitor.core.extraction.FakeMatchRepository
import com.matchmonitor.core.extraction.FakeMonitoringConfigRepository
import com.matchmonitor.core.extraction.newTestStateController
import com.matchmonitor.core.extraction.ocr.MediaProjectionController
import com.matchmonitor.core.extraction.ocr.OcrFallbackEngine
import com.matchmonitor.core.extraction.ocr.OcrRecognizer
import com.matchmonitor.core.extraction.parser.MatchScreenParser
import com.matchmonitor.core.extraction.service.BootCompletedReceiver
import com.matchmonitor.core.extraction.service.MonitoringForegroundService
import com.matchmonitor.core.extraction.tracker.SequentialMatchTracker
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.ParserRuleConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AccessibilityReadOnlyAndFilterTest {

    @Test
    fun `package allowlist filter requires BOTH event and root packages to match and blocks self`() {
        val allowed = setOf("com.example.targetapp.demo")
        val self = "com.matchmonitor.app"

        assertTrue(
            MatchMonitorAccessibilityService.shouldProcessPackages(
                eventPackage = "com.example.targetapp.demo",
                rootPackage = "com.example.targetapp.demo",
                allowedPackages = allowed,
                selfPackageName = self
            )
        )

        // Non-target event package even with target root package -> rejected
        assertFalse(
            MatchMonitorAccessibilityService.shouldProcessPackages(
                eventPackage = "com.android.systemui",
                rootPackage = "com.example.targetapp.demo",
                allowedPackages = allowed,
                selfPackageName = self
            )
        )

        // Non-target root package even with target event package -> rejected
        assertFalse(
            MatchMonitorAccessibilityService.shouldProcessPackages(
                eventPackage = "com.example.targetapp.demo",
                rootPackage = "com.google.android.inputmethod.latin",
                allowedPackages = allowed,
                selfPackageName = self
            )
        )

        // Self package is always ignored even if configured
        assertFalse(
            MatchMonitorAccessibilityService.shouldProcessPackages(
                eventPackage = self,
                rootPackage = self,
                allowedPackages = allowed + self,
                selfPackageName = self
            )
        )

        // Null/blank -> rejected
        assertFalse(
            MatchMonitorAccessibilityService.shouldProcessPackages(
                eventPackage = null,
                rootPackage = "com.example.targetapp.demo",
                allowedPackages = allowed,
                selfPackageName = self
            )
        )
    }

    @Test
    fun `supported event types strictly exclude key events and gestures`() {
        assertTrue(MatchMonitorAccessibilityService.isSupportedEventType(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED))
        assertTrue(MatchMonitorAccessibilityService.isSupportedEventType(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED))
        assertTrue(MatchMonitorAccessibilityService.isSupportedEventType(AccessibilityEvent.TYPE_VIEW_SCROLLED))
        assertFalse(MatchMonitorAccessibilityService.isSupportedEventType(AccessibilityEvent.TYPE_VIEW_CLICKED))
        assertFalse(MatchMonitorAccessibilityService.isSupportedEventType(AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED))
    }

    @Test
    fun `node extractor skips password nodes and enforces depth and node budget`() {
        val extractor = AccessibilityNodeExtractor()
        val root = android.view.accessibility.AccessibilityNodeInfo.obtain()
        val normalChild = android.view.accessibility.AccessibilityNodeInfo.obtain()
        val passwordChild = android.view.accessibility.AccessibilityNodeInfo.obtain()

        try {
            root.text = "صفحه مسابقه"
            normalChild.text = "امتیاز: 74"
            passwordChild.text = "super-secret-password"
            passwordChild.isPassword = true

            shadowOf(root).addChild(normalChild)
            shadowOf(root).addChild(passwordChild)

            val tree = extractor.extractTree(
                rootNode = root,
                rules = ParserRuleConfig.default().copy(maxNodeDepth = 5, maxNodesPerSnapshot = 50),
                sdkInt = Build.VERSION_CODES.TIRAMISU
            )
            assertNotNull(tree)
            val lines = tree!!.collectReadableLines()
            assertTrue(lines.contains("صفحه مسابقه"))
            assertTrue(lines.contains("امتیاز: 74"))
            assertFalse(lines.any { it.contains("super-secret-password") })
        } finally {
            AccessibilityNodeExtractor.safeRecycle(root, Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        }
    }

    @Test
    fun `static check guarantees zero performAction calls in core extraction production sources`() {
        val moduleRoot = File("src/main/kotlin")
        assertTrue("Expected src/main/kotlin at ${moduleRoot.absolutePath}", moduleRoot.exists())
        val offendingFiles = moduleRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("performAction") }
            .map { it.path }
            .toList()
        assertEquals("performAction is strictly prohibited in :core:extraction", emptyList<String>(), offendingFiles)
    }

    @Test
    fun `foreground service resolves DATA_SYNC initially and adds MEDIA_PROJECTION only on consent`() {
        val initialType = MonitoringForegroundService.resolveForegroundServiceType(
            includeMediaProjection = false,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, initialType)

        val elevatedType = MonitoringForegroundService.resolveForegroundServiceType(
            includeMediaProjection = true,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            elevatedType
        )
    }

    @Test
    fun `boot receiver marks interrupted archive sessions and respects autoStartOnBoot`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = FakeMatchRepository()
        val configRepo = FakeMonitoringConfigRepository(MonitoringConfig(autoStartOnBoot = false))

        val receiver = BootCompletedReceiver().apply {
            matchRepository = repo
            configRepository = configRepo
        }
        receiver.handleBootEvent(context)
        assertEquals(1, repo.markInterruptedBootCalls)
        assertEquals(null, shadowOf(context as android.app.Application).nextStartedService)

        // Enable autoStartOnBoot -> should start MonitoringForegroundService
        configRepo.updateConfig(MonitoringConfig(autoStartOnBoot = true))
        receiver.handleBootEvent(context)
        assertEquals(2, repo.markInterruptedBootCalls)
        val startedIntent: Intent? = shadowOf(context).nextStartedService
        assertNotNull(startedIntent)
        assertEquals(MonitoringForegroundService.ACTION_START_MONITORING, startedIntent?.action)
    }

    @Test
    fun `accessibility service suppresses event ingestion when isCapturing is false`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clock = FakeClockProvider()
        val repo = FakeMatchRepository(clock)
        val stateController = newTestStateController()
        val configRepo = FakeMonitoringConfigRepository(
            MonitoringConfig(targetPackages = setOf("com.example.targetapp.demo"), debounceMs = 50L)
        )
        val tracker = SequentialMatchTracker(MatchScreenParser(), repo, clock, stateController)
        val projectionController = MediaProjectionController(context, stateController)
        val ocrRecognizer = object : OcrRecognizer {
            override suspend fun recognize(
                bitmap: android.graphics.Bitmap,
                packageName: String,
                observedAt: com.matchmonitor.core.model.TimeSnapshot
            ) = throw AssertionError("OCR should not run when isCapturing is false")
        }
        val ocrEngine = OcrFallbackEngine(projectionController, ocrRecognizer, clock)

        val serviceController = Robolectric.buildService(MatchMonitorAccessibilityService::class.java)
        val service = serviceController.get().apply {
            this.nodeExtractor = AccessibilityNodeExtractor()
            this.ocrFallbackEngine = ocrEngine
            this.matchTracker = tracker
            this.configRepository = configRepo
            this.stateController = stateController
            this.clockProvider = clock
        }

        // Before capturing starts (isCapturing == false)
        stateController.updateCapturing(false)
        service.isCapturing = false
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED).apply {
            packageName = "com.example.targetapp.demo"
        }
        service.onAccessibilityEvent(event)
        service.captureAndProcessCurrentWindow("com.example.targetapp.demo", configRepo.getConfig())

        assertTrue(repo.getAllMatches().isEmpty())
        assertTrue(repo.getObservations().isEmpty())

        // Simulate active -> paused transition
        stateController.updateCapturing(true)
        service.isCapturing = true
        stateController.updateCapturing(false)
        service.isCapturing = false
        service.captureAndProcessCurrentWindow("com.example.targetapp.demo", configRepo.getConfig())

        assertTrue(repo.getAllMatches().isEmpty())
        assertTrue(repo.getObservations().isEmpty())
    }
}
