package com.matchmonitor.core.extraction.model

import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.PersianTextNormalizer
import com.matchmonitor.core.model.TimeSnapshot
import kotlinx.serialization.Serializable

@Serializable
data class NodeBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

@Serializable
data class UiNodeSnapshot(
    val text: String? = null,
    val contentDescription: String? = null,
    val viewIdResourceName: String? = null,
    val className: String? = null,
    val bounds: NodeBounds? = null,
    val isPassword: Boolean = false,
    val isSelected: Boolean = false,
    val children: List<UiNodeSnapshot> = emptyList()
) {
    fun primaryDisplayText(): String? =
        text?.let { PersianTextNormalizer.stripBidiControlChars(it).trim() }?.takeIf { it.isNotEmpty() }
            ?: contentDescription?.let { PersianTextNormalizer.stripBidiControlChars(it).trim() }?.takeIf { it.isNotEmpty() }

    fun collectReadableLines(): List<String> {
        if (isPassword) return emptyList()
        val result = mutableListOf<String>()
        primaryDisplayText()?.let { result.add(it) }
        for (child in children) {
            result.addAll(child.collectReadableLines())
        }
        return result
    }

    fun flatten(): List<UiNodeSnapshot> {
        if (isPassword) return emptyList()
        val list = mutableListOf(this)
        for (child in children) {
            list.addAll(child.flatten())
        }
        return list
    }
}

data class ScreenSnapshot(
    val packageName: String,
    val sourceMethod: ObservationSource,
    val rootNode: UiNodeSnapshot,
    val observedAt: TimeSnapshot,
    val isRtlHint: Boolean? = null,
    val verifiedBrowserUrl: String? = null
) {
    fun readableLines(): List<String> = rootNode.collectReadableLines()
}
