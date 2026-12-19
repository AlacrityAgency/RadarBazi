package com.matchmonitor.core.extraction.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.matchmonitor.core.extraction.model.NodeBounds
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.TimeSnapshot
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

data class OcrLineBox(
    val text: String,
    val bounds: NodeBounds
)

interface OcrRecognizer {
    suspend fun recognize(
        bitmap: Bitmap,
        packageName: String,
        observedAt: TimeSnapshot
    ): ScreenSnapshot
}

@Singleton
class MlKitOcrRecognizer @Inject constructor() : OcrRecognizer {

    private val client: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun recognize(
        bitmap: Bitmap,
        packageName: String,
        observedAt: TimeSnapshot
    ): ScreenSnapshot {
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val visionText = awaitTextRecognition(image)
            val lineBoxes = extractLineBoxes(visionText)
            val rootNode = buildRowSnapshotsFromLines(lineBoxes)
            ScreenSnapshot(
                packageName = packageName,
                sourceMethod = ObservationSource.OCR_MLKIT,
                rootNode = rootNode,
                observedAt = observedAt,
                isRtlHint = detectRtl(lineBoxes)
            )
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private suspend fun awaitTextRecognition(image: InputImage): Text =
        suspendCancellableCoroutine { cont ->
            client.process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { error ->
                    if (cont.isActive) cont.resumeWithException(error)
                }
        }

    private fun extractLineBoxes(visionText: Text): List<OcrLineBox> {
        val boxes = mutableListOf<OcrLineBox>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val trimmed = line.text.trim()
                val rect = line.boundingBox
                if (trimmed.isNotEmpty() && rect != null) {
                    boxes.add(
                        OcrLineBox(
                            text = trimmed,
                            bounds = NodeBounds(rect.left, rect.top, rect.right, rect.bottom)
                        )
                    )
                }
            }
        }
        return boxes
    }

    companion object {
        private val rtlRegex = Regex("[\u0600-\u06FF]")

        fun detectRtl(lines: List<OcrLineBox>): Boolean? {
            val hasRtl = lines.any { rtlRegex.containsMatchIn(it.text) }
            return if (hasRtl) true else null
        }

        /**
         * Groups OCR [OcrLineBox]es by horizontal Y-band (`|centerY_a - centerY_b| <= lineTolerancePx`)
         * and orders elements within each band by X-distance (right-to-left for RTL, left-to-right for LTR)
         * into [UiNodeSnapshot] row containers so [LabelValueExtractor] pairs them accurately.
         */
        fun buildRowSnapshotsFromLines(
            lines: List<OcrLineBox>,
            lineTolerancePx: Int = 24
        ): UiNodeSnapshot {
            if (lines.isEmpty()) {
                return UiNodeSnapshot(className = "OcrRoot")
            }

            val isRtl = lines.any { rtlRegex.containsMatchIn(it.text) }
            val sortedByY = lines.sortedBy { it.bounds.centerY }
            val bands = mutableListOf<MutableList<OcrLineBox>>()

            for (box in sortedByY) {
                val matchingBand = bands.firstOrNull { band ->
                    val bandAvgCenterY = band.map { it.bounds.centerY }.average()
                    val dynamicTolerance = maxOf(
                        lineTolerancePx.toDouble(),
                        band.map { it.bounds.height }.average() * 0.75
                    )
                    abs(box.bounds.centerY - bandAvgCenterY) <= dynamicTolerance
                }
                if (matchingBand != null) {
                    matchingBand.add(box)
                } else {
                    bands.add(mutableListOf(box))
                }
            }

            val rowNodes = bands.map { band ->
                val orderedInBand = if (isRtl) {
                    band.sortedByDescending { it.bounds.centerX }
                } else {
                    band.sortedBy { it.bounds.centerX }
                }

                // Merge tightly adjacent tokens in the same horizontal run if needed, while preserving distinct label/value boxes
                val children = orderedInBand.map { box ->
                    UiNodeSnapshot(
                        text = box.text,
                        className = "OcrTextLine",
                        bounds = box.bounds
                    )
                }

                if (children.size == 1) {
                    children.first()
                } else {
                    val rowBounds = NodeBounds(
                        left = orderedInBand.minOf { it.bounds.left },
                        top = orderedInBand.minOf { it.bounds.top },
                        right = orderedInBand.maxOf { it.bounds.right },
                        bottom = orderedInBand.maxOf { it.bounds.bottom }
                    )
                    UiNodeSnapshot(
                        className = "OcrRowContainer",
                        bounds = rowBounds,
                        children = children
                    )
                }
            }

            return UiNodeSnapshot(
                className = "OcrRoot",
                children = rowNodes
            )
        }
    }
}
