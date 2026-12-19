package com.matchmonitor.core.extraction.accessibility

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.matchmonitor.core.extraction.model.NodeBounds
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.model.ParserRuleConfig
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccessibilityNodeExtractor @Inject constructor() {

    private class TraversalBudget(var remainingNodes: Int)

    fun extractTree(
        rootNode: AccessibilityNodeInfo?,
        rules: ParserRuleConfig = ParserRuleConfig.default(),
        sdkInt: Int = Build.VERSION.SDK_INT
    ): UiNodeSnapshot? {
        if (rootNode == null) return null
        val budget = TraversalBudget(rules.maxNodesPerSnapshot.coerceAtLeast(1))
        return extractNodeRecursive(
            node = rootNode,
            depth = 0,
            maxDepth = rules.maxNodeDepth.coerceAtLeast(1),
            budget = budget,
            sdkInt = sdkInt
        )
    }

    private fun extractNodeRecursive(
        node: AccessibilityNodeInfo,
        depth: Int,
        maxDepth: Int,
        budget: TraversalBudget,
        sdkInt: Int
    ): UiNodeSnapshot? {
        if (budget.remainingNodes <= 0 || depth > maxDepth) return null
        if (node.isPassword) return null

        budget.remainingNodes -= 1

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val bounds = if (!rect.isEmpty) {
            NodeBounds(rect.left, rect.top, rect.right, rect.bottom)
        } else {
            null
        }

        val childSnapshots = mutableListOf<UiNodeSnapshot>()
        if (depth < maxDepth && budget.remainingNodes > 0) {
            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (budget.remainingNodes <= 0) break
                val child = node.getChild(i) ?: continue
                try {
                    extractNodeRecursive(
                        node = child,
                        depth = depth + 1,
                        maxDepth = maxDepth,
                        budget = budget,
                        sdkInt = sdkInt
                    )?.let { childSnapshots.add(it) }
                } finally {
                    safeRecycle(child, sdkInt)
                }
            }
        }

        return UiNodeSnapshot(
            text = node.text?.toString(),
            contentDescription = node.contentDescription?.toString(),
            viewIdResourceName = node.viewIdResourceName,
            className = node.className?.toString(),
            bounds = bounds,
            isPassword = false,
            isSelected = node.isSelected || node.isChecked,
            children = childSnapshots
        )
    }

    companion object {
        @Suppress("DEPRECATION")
        fun safeRecycle(node: AccessibilityNodeInfo?, sdkInt: Int = Build.VERSION.SDK_INT) {
            if (node == null) return
            if (sdkInt < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching { node.recycle() }
            }
        }
    }
}
