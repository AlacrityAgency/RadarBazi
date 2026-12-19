package com.matchmonitor.core.extraction.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.ocr.OcrFallbackEngine
import com.matchmonitor.core.extraction.tracker.SequentialMatchTracker
import com.matchmonitor.core.model.ClockProvider
import com.matchmonitor.core.model.MonitoringConfig
import com.matchmonitor.core.model.MonitoringConfigRepository
import com.matchmonitor.core.model.MonitoringStateController
import com.matchmonitor.core.model.ObservationSource
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Strictly read-only [AccessibilityService].
 * - Enforces target package allowlist on BOTH `event.packageName` AND `rootInActiveWindow.packageName`.
 * - Gates all capture on active monitoring (`stateController.observeStatus().isCapturing`).
 * - Skips all password nodes (`node.isPassword == true`).
 * - Never dispatches UI actions, clicks, touches, gestures, or key events.
 */
@AndroidEntryPoint
class MatchMonitorAccessibilityService : AccessibilityService() {

    @Inject lateinit var nodeExtractor: AccessibilityNodeExtractor
    @Inject lateinit var ocrFallbackEngine: OcrFallbackEngine
    @Inject lateinit var matchTracker: SequentialMatchTracker
    @Inject lateinit var configRepository: MonitoringConfigRepository
    @Inject lateinit var stateController: MonitoringStateController
    @Inject lateinit var clockProvider: ClockProvider

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val debounceLock = Any()
    private var debounceJob: Job? = null

    // Throttle state (guarded by debounceLock). Live 1xBet pages fire content-change events
    // several times per second, so a cancel-and-restart debounce would never reach the capture.
    // Instead a single capture loop runs and re-captures while new events keep arriving.
    private var captureLoopRunning: Boolean = false
    private var captureLoopGeneration: Long = 0L
    private var pendingDirty: Boolean = false
    private var pendingPackage: String? = null

    private var configObserverJob: Job? = null
    private var statusObserverJob: Job? = null

    @Volatile
    private var cachedConfig: MonitoringConfig? = null

    @Volatile
    internal var isCapturing: Boolean = false

    @Volatile
    private var lastVerifiedBrowserPackage: String? = null

    @Volatile
    private var lastVerifiedBrowserHost: String? = null

    @Volatile
    private var lastVerifiedBrowserMonoNs: Long = 0L

    private fun clearVerifiedBrowserState() {
        lastVerifiedBrowserPackage = null
        lastVerifiedBrowserHost = null
        lastVerifiedBrowserMonoNs = 0L
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        stateController.updateAccessibilityConnected(true)
        configObserverJob?.cancel()
        configObserverJob = serviceScope.launch {
            cachedConfig = runCatching { configRepository.getConfig() }.getOrNull()
            configRepository.observeConfig().collectLatest { updated ->
                cachedConfig = updated
            }
        }
        statusObserverJob?.cancel()
        statusObserverJob = serviceScope.launch {
            stateController.observeStatus().collectLatest { status ->
                isCapturing = status.isCapturing
                if (!status.isCapturing) {
                    clearVerifiedBrowserState()
                    stopCaptureLoop()
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (!isCapturing) return
        if (!isSupportedEventType(event.eventType)) return

        val eventPkg = event.packageName?.toString()
        val rootNode = rootInActiveWindow ?: return

        try {
            val rootPkg = rootNode.packageName?.toString()
            val quickConfig = cachedConfig
            if (quickConfig != null && !shouldProcessPackages(eventPkg, rootPkg, quickConfig.targetPackages, applicationContext.packageName)) {
                return
            }
            if (eventPkg.isNullOrBlank() || rootPkg.isNullOrBlank()) return

            requestCapture(rootPkg)
        } finally {
            AccessibilityNodeExtractor.safeRecycle(rootNode, Build.VERSION.SDK_INT)
        }
    }

    /**
     * Throttled capture request. Never cancels a capture that is already in progress; if events keep
     * arriving while the loop runs, the loop captures again after `debounceMs`. This guarantees
     * periodic snapshots on constantly-updating live pages and never aborts a half-written record.
     */
    private fun requestCapture(packageName: String) {
        synchronized(debounceLock) {
            pendingPackage = packageName
            if (captureLoopRunning) {
                pendingDirty = true
                return
            }
            captureLoopRunning = true
            pendingDirty = true
            val generation = ++captureLoopGeneration
            debounceJob = serviceScope.launch { runCaptureLoop(generation) }
        }
    }

    private suspend fun runCaptureLoop(generation: Long) {
        try {
            while (true) {
                val activeConfig = cachedConfig ?: runCatching { configRepository.getConfig() }
                    .getOrDefault(MonitoringConfig())
                    .also { cachedConfig = it }
                delay(activeConfig.debounceMs.coerceIn(50L, 5000L))

                val pkg = synchronized(debounceLock) {
                    pendingDirty = false
                    pendingPackage
                }
                if (!isCapturing || pkg.isNullOrBlank()) return

                if (shouldProcessPackages(pkg, pkg, activeConfig.targetPackages, applicationContext.packageName)) {
                    try {
                        captureAndProcessCurrentWindow(pkg, activeConfig)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        stateController.updateLastExtractionError(e.message ?: "خطا در استخراج صفحه")
                    }
                }

                synchronized(debounceLock) {
                    if (!pendingDirty) {
                        captureLoopRunning = false
                        return
                    }
                }
            }
        } finally {
            synchronized(debounceLock) {
                if (captureLoopGeneration == generation) {
                    captureLoopRunning = false
                }
            }
        }
    }

    private fun stopCaptureLoop() {
        synchronized(debounceLock) {
            debounceJob?.cancel()
            debounceJob = null
            captureLoopRunning = false
            pendingDirty = false
            pendingPackage = null
            captureLoopGeneration++
        }
    }

    internal suspend fun captureAndProcessCurrentWindow(
        expectedPackage: String,
        config: MonitoringConfig
    ) {
        if (!isCapturing) return

        val currentRoot = rootInActiveWindow
        val snapshot: ScreenSnapshot? = if (currentRoot != null) {
            try {
                val rootPkg = currentRoot.packageName?.toString()
                if (!shouldProcessPackages(expectedPackage, rootPkg, config.targetPackages, applicationContext.packageName)) {
                    clearVerifiedBrowserState()
                    return
                }
                val isBrowser = MonitoringConfig.isBrowserPackage(rootPkg)
                if (!isBrowser) {
                    clearVerifiedBrowserState()
                }
                val effectiveRules = if (isBrowser) {
                    config.parserRules.copy(
                        maxNodeDepth = maxOf(config.parserRules.maxNodeDepth, BROWSER_MIN_MAX_DEPTH),
                        maxNodesPerSnapshot = maxOf(config.parserRules.maxNodesPerSnapshot, BROWSER_MIN_MAX_NODES)
                    )
                } else {
                    config.parserRules
                }
                val tree = nodeExtractor.extractTree(currentRoot, effectiveRules, Build.VERSION.SDK_INT)
                val rawSnapshot = tree?.let {
                    ScreenSnapshot(
                        packageName = rootPkg!!,
                        sourceMethod = ObservationSource.ACCESSIBILITY,
                        rootNode = it,
                        observedAt = clockProvider.now()
                    )
                }
                if (rawSnapshot != null && isBrowser) {
                    when (
                        val eval = BrowserPageFilter.evaluateServiceSnapshot(
                            snapshot = rawSnapshot,
                            allowedDomains = config.allowedBrowserDomains,
                            lastVerifiedPackage = lastVerifiedBrowserPackage,
                            lastVerifiedHost = lastVerifiedBrowserHost,
                            lastVerifiedMonoNs = lastVerifiedBrowserMonoNs
                        )
                    ) {
                        is BrowserPageFilter.BrowserEvaluation.Blocked -> {
                            if (eval.clearCachedVerification) {
                                clearVerifiedBrowserState()
                            }
                            return
                        }
                        is BrowserPageFilter.BrowserEvaluation.Allowed -> {
                            if (eval.urlWasObservedNow && !eval.resolvedHost.isNullOrBlank()) {
                                lastVerifiedBrowserPackage = rootPkg
                                lastVerifiedBrowserHost = eval.resolvedHost
                                lastVerifiedBrowserMonoNs = rawSnapshot.observedAt.monoNs
                            }
                            eval.sanitizedSnapshot
                        }
                    }
                } else {
                    rawSnapshot
                }
            } finally {
                AccessibilityNodeExtractor.safeRecycle(currentRoot, Build.VERSION.SDK_INT)
            }
        } else {
            // Fail closed for browsers when no active window root is available to verify the URL.
            if (MonitoringConfig.isBrowserPackage(expectedPackage) && config.allowedBrowserDomains.isNotEmpty()) {
                return
            }
            null
        }

        val effectiveSnapshot = if (ocrFallbackEngine.isAccessibilityOutputInsufficient(snapshot)) {
            val fallback = ocrFallbackEngine.tryCaptureFallback(
                packageName = expectedPackage,
                accessibilitySnapshot = snapshot,
                config = config
            )
            fallback?.copy(verifiedBrowserUrl = snapshot?.verifiedBrowserUrl) ?: snapshot
        } else {
            snapshot
        }

        if (effectiveSnapshot == null) return
        try {
            // Once a snapshot is captured it is always written completely (never half-cancelled).
            withContext(NonCancellable) {
                matchTracker.processSnapshot(effectiveSnapshot, config)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            stateController.updateLastExtractionError(e.message ?: "خطا در استخراج صفحه")
        }
    }

    override fun onInterrupt() {
        stopCaptureLoop()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        isCapturing = false
        clearVerifiedBrowserState()
        stateController.updateAccessibilityConnected(false)
        stopCaptureLoop()
        configObserverJob?.cancel()
        statusObserverJob?.cancel()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isCapturing = false
        clearVerifiedBrowserState()
        stateController.updateAccessibilityConnected(false)
        stopCaptureLoop()
        configObserverJob?.cancel()
        statusObserverJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val BROWSER_MIN_MAX_DEPTH = 48
        const val BROWSER_MIN_MAX_NODES = 800

        fun isSupportedEventType(eventType: Int): Boolean =
            eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED

        fun shouldProcessPackages(
            eventPackage: String?,
            rootPackage: String?,
            allowedPackages: Set<String>,
            selfPackageName: String
        ): Boolean {
            if (eventPackage.isNullOrBlank() || rootPackage.isNullOrBlank()) return false
            if (eventPackage == selfPackageName || rootPackage == selfPackageName) return false
            return eventPackage in allowedPackages && rootPackage in allowedPackages
        }
    }
}
