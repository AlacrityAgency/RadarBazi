package com.matchmonitor.core.extraction.ocr

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import com.matchmonitor.core.model.MonitoringStateController
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class MediaProjectionController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val stateController: MonitoringStateController
) {
    private val lock = Any()
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var onStoppedListener: (() -> Unit)? = null
    private val isActive = AtomicBoolean(false)

    fun setOnProjectionStoppedListener(listener: (() -> Unit)?) {
        synchronized(lock) {
            onStoppedListener = listener
        }
    }

    open fun hasActiveProjection(): Boolean = isActive.get() && mediaProjection != null

    /**
     * Initializes [MediaProjection] from explicit user consent (`RESULT_OK`, `data`).
     * Registers [MediaProjection.Callback] BEFORE calling `createVirtualDisplay` (API 34+ invariant).
     */
    fun startProjection(resultCode: Int, data: Intent): Boolean {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: return false

        val projection = runCatching { manager.getMediaProjection(resultCode, data) }.getOrNull()
            ?: return false

        synchronized(lock) {
            stopProjectionInternal(notifyListener = false)

            val metrics = context.resources.displayMetrics
            val width = metrics.widthPixels.coerceAtLeast(720)
            val height = metrics.heightPixels.coerceAtLeast(1280)
            val densityDpi = metrics.densityDpi.coerceAtLeast(160)

            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    stopProjectionInternal(notifyListener = true)
                    stateController.updateOcrConsentGranted(false)
                }
            }

            // API 34+ requirement: registerCallback BEFORE createVirtualDisplay
            projection.registerCallback(callback, Handler(Looper.getMainLooper()))

            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            val display = projection.createVirtualDisplay(
                "MatchMonitorOcrDisplay",
                width,
                height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                Handler(Looper.getMainLooper())
            )

            mediaProjection = projection
            projectionCallback = callback
            imageReader = reader
            virtualDisplay = display
            isActive.set(true)
            stateController.updateOcrConsentGranted(true)
        }
        return true
    }

    /**
     * Captures a single frame strictly in memory. Caller MUST recycle the returned [Bitmap]
     * in a `finally` block. Zero files are written to disk.
     */
    open fun captureInMemoryBitmap(): Bitmap? {
        val reader = synchronized(lock) { imageReader } ?: return null
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return null
        return try {
            val plane = image.planes.firstOrNull() ?: return null
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val fullWidth = image.width + rowPadding / pixelStride
            val rawBitmap = Bitmap.createBitmap(fullWidth, image.height, Bitmap.Config.ARGB_8888)
            rawBitmap.copyPixelsFromBuffer(buffer)
            if (fullWidth == image.width) {
                rawBitmap
            } else {
                val cropped = Bitmap.createBitmap(rawBitmap, 0, 0, image.width, image.height)
                rawBitmap.recycle()
                cropped
            }
        } catch (_: Throwable) {
            null
        } finally {
            image.close()
        }
    }

    fun stopProjection() {
        stopProjectionInternal(notifyListener = true)
        stateController.updateOcrConsentGranted(false)
    }

    private fun stopProjectionInternal(notifyListener: Boolean) {
        val listenerToNotify: (() -> Unit)?
        synchronized(lock) {
            isActive.set(false)
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null

            runCatching { imageReader?.close() }
            imageReader = null

            val proj = mediaProjection
            val cb = projectionCallback
            if (proj != null && cb != null) {
                runCatching { proj.unregisterCallback(cb) }
            }
            runCatching { proj?.stop() }
            mediaProjection = null
            projectionCallback = null
            listenerToNotify = if (notifyListener) onStoppedListener else null
        }
        listenerToNotify?.invoke()
    }
}
