package com.matchmonitor.core.extraction.parser

import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.model.LabeledPair
import com.matchmonitor.core.model.PersianTextNormalizer
import kotlin.math.abs

data class ExtractedNumbers(
    val integers: List<Int>,
    val decimals: List<Double>,
    val percentages: List<Double>,
    val ratios: List<Pair<Int, Int>>,
    val odds: List<Double>,
    val clocks: List<String>
)

class LabelValueExtractor {

    companion object {
        const val RELATION_INLINE_COLON = "INLINE_COLON"
        const val RELATION_SIBLING_CONTAINER = "SIBLING_CONTAINER"
        const val RELATION_RESOURCE_ID_TAG = "RESOURCE_ID_TAG"
        const val RELATION_SPATIAL_PROXIMITY = "SPATIAL_PROXIMITY"

        private val persianOrArabicCharRegex = Regex("[\u0600-\u06FF]")
        private val anyLetterRegex = Regex("[A-Za-z\u0600-\u06FF]")
        private val pureNumericOrFormattedValueRegex =
            Regex("""^[+\-]?\d+(?:[.,:/]\d+)*(?:\s*[%٪])?$""")
        private val spacedClockOrScoreValueRegex =
            Regex("""^\d{1,3}\s*[:–-]\s*\d{1,3}$""")
        private val xbetSelectionLabelRegex =
            Regex("""^(?:[12]\s*\([+\-]?\d+(?:\.\d+)?\)|[Ww][12]|[Xx]|1[Xx]|2[Xx]|12|[Tt][OoUu]\s*\(\d+(?:\.\d+)?\)|(?:Over|Under)\s*\(\d+(?:\.\d+)?\))$""")
        private val inlineColonSplitRegex = Regex("""^(.+?)\s*[:：]\s*(.+)$""")
        private val inlineDashSplitRegex = Regex("""^(.+?)\s+[–—-]\s+(.+)$""")
    }

    fun extractLabeledPairs(
        rootNode: UiNodeSnapshot,
        isRtlHint: Boolean? = null
    ): List<LabeledPair> {
        val pairs = linkedSetOf<LabeledPair>()
        val pairedLeafTexts = mutableSetOf<UiNodeSnapshot>()

        // Rule 1 & Rule 2 & Rule 3 across the UI tree
        traverseForTreeRules(rootNode, pairs, pairedLeafTexts)

        // Rule 4: Spatial bounding-box proximity for flat/OCR nodes not yet paired as sibling rows
        val leafNodes = collectBoundedLeafNodes(rootNode)
        if (leafNodes.size >= 2) {
            extractSpatialPairs(
                nodes = leafNodes,
                alreadyPaired = pairedLeafTexts,
                isRtlHint = isRtlHint,
                outPairs = pairs
            )
        }

        return pairs.toList()
    }

    fun extractAllNumbers(lines: List<String>): ExtractedNumbers {
        val joined = lines.joinToString("\n")
        return ExtractedNumbers(
            integers = PersianTextNormalizer.extractIntegers(joined),
            decimals = PersianTextNormalizer.extractDecimals(joined),
            percentages = PersianTextNormalizer.extractPercentages(joined),
            ratios = PersianTextNormalizer.extractRatios(joined),
            odds = PersianTextNormalizer.extractOdds(joined),
            clocks = PersianTextNormalizer.extractClockStrings(joined)
        )
    }

    private fun traverseForTreeRules(
        node: UiNodeSnapshot,
        outPairs: MutableSet<LabeledPair>,
        pairedNodes: MutableSet<UiNodeSnapshot>
    ) {
        if (node.isPassword) return

        val displayText = node.primaryDisplayText()

        // Rule 3: Resource-ID Semantic Tagging
        if (!node.viewIdResourceName.isNullOrBlank() && !displayText.isNullOrBlank()) {
            mapResourceIdToSemanticLabel(node.viewIdResourceName)?.let { semanticTag ->
                outPairs.add(
                    LabeledPair(
                        label = semanticTag,
                        value = displayText,
                        relationType = RELATION_RESOURCE_ID_TAG
                    )
                )
            }
        }

        // Rule 1: Inline Delimiter ("امتیاز میزبان: 74", "Odds: 1.85", "Home - Gorgan")
        if (!displayText.isNullOrBlank()) {
            parseInlinePair(displayText)?.let { (label, value) ->
                outPairs.add(
                    LabeledPair(
                        label = label,
                        value = value,
                        relationType = RELATION_INLINE_COLON
                    )
                )
                pairedNodes.add(node)
            }
        }

        // Rule 2: Container Row / Sibling Pairing (2-child or adjacent label-value children)
        val nonPasswordChildren = node.children.filter { !it.isPassword }
        val readableChildren = nonPasswordChildren.filter { !it.primaryDisplayText().isNullOrBlank() }
        if (readableChildren.size == 2 && nonPasswordChildren.size <= 3) {
            val first = readableChildren[0]
            val second = readableChildren[1]
            val t1 = first.primaryDisplayText()!!
            val t2 = second.primaryDisplayText()!!

            val paired = tryPairChildren(t1, t2)
            if (paired != null) {
                outPairs.add(
                    LabeledPair(
                        label = paired.first,
                        value = paired.second,
                        relationType = RELATION_SIBLING_CONTAINER
                    )
                )
                pairedNodes.add(first)
                pairedNodes.add(second)
            }
        }

        for (child in nonPasswordChildren) {
            traverseForTreeRules(child, outPairs, pairedNodes)
        }
    }

    private fun tryPairChildren(firstText: String, secondText: String): Pair<String, String>? {
        val firstInline = parseInlinePair(firstText) != null
        val secondInline = parseInlinePair(secondText) != null
        if (firstInline || secondInline) return null

        val firstIsValue = isValueLike(firstText)
        val secondIsValue = isValueLike(secondText)
        val firstIsLabel = isLabelLike(firstText)
        val secondIsLabel = isLabelLike(secondText)

        return when {
            firstIsLabel && secondIsValue -> firstText to secondText
            secondIsLabel && firstIsValue -> secondText to firstText
            // Both non-numeric strings (e.g., "میزبان" -> "شهرداری گرگان" or "Home" -> "Lakers")
            firstIsLabel && !firstIsValue && !secondIsValue && looksLikeFieldLabel(firstText) ->
                firstText to secondText
            secondIsLabel && !firstIsValue && !secondIsValue && looksLikeFieldLabel(secondText) ->
                secondText to firstText
            else -> null
        }
    }

    private fun collectBoundedLeafNodes(node: UiNodeSnapshot): List<UiNodeSnapshot> {
        if (node.isPassword) return emptyList()
        val result = mutableListOf<UiNodeSnapshot>()
        val hasReadableChildren = node.children.any { !it.isPassword && it.collectReadableLines().isNotEmpty() }
        if (!hasReadableChildren && !node.primaryDisplayText().isNullOrBlank() && node.bounds != null && !node.bounds.isEmpty) {
            result.add(node)
        }
        for (child in node.children) {
            if (!child.isPassword) {
                result.addAll(collectBoundedLeafNodes(child))
            }
        }
        return result
    }

    private fun extractSpatialPairs(
        nodes: List<UiNodeSnapshot>,
        alreadyPaired: Set<UiNodeSnapshot>,
        isRtlHint: Boolean?,
        outPairs: MutableSet<LabeledPair>
    ) {
        val candidates = nodes.filter { it !in alreadyPaired && parseInlinePair(it.primaryDisplayText()!!) == null }
        if (candidates.size < 2) return

        // Group into horizontal Y-bands
        val sortedByY = candidates.sortedBy { it.bounds!!.centerY }
        val bands = mutableListOf<MutableList<UiNodeSnapshot>>()

        for (node in sortedByY) {
            val bounds = node.bounds!!
            val matchingBand = bands.firstOrNull { band ->
                val bandCenterY = band.map { it.bounds!!.centerY }.average()
                val avgHeight = band.map { it.bounds!!.height }.average().coerceAtLeast(16.0)
                val tolerance = (avgHeight * 0.75).coerceAtLeast(18.0)
                abs(bounds.centerY - bandCenterY) <= tolerance
            }
            if (matchingBand != null) {
                matchingBand.add(node)
            } else {
                bands.add(mutableListOf(node))
            }
        }

        val usedInSpatial = mutableSetOf<UiNodeSnapshot>()

        for (band in bands) {
            if (band.size < 2) continue
            val rtlBand = isRtlHint ?: band.any {
                persianOrArabicCharRegex.containsMatchIn(it.primaryDisplayText().orEmpty())
            }
            // In RTL, logical reading order is right-to-left (descending X).
            // In LTR, logical reading order is left-to-right (ascending X).
            val ordered = if (rtlBand) {
                band.sortedByDescending { it.bounds!!.centerX }
            } else {
                band.sortedBy { it.bounds!!.centerX }
            }

            var i = 0
            while (i < ordered.size - 1) {
                val first = ordered[i]
                val second = ordered[i + 1]
                val t1 = first.primaryDisplayText()!!
                val t2 = second.primaryDisplayText()!!

                val paired = tryPairSpatialNeighbors(first, second, t1, t2, rtlBand)
                if (paired != null) {
                    outPairs.add(
                        LabeledPair(
                            label = paired.first,
                            value = paired.second,
                            relationType = RELATION_SPATIAL_PROXIMITY
                        )
                    )
                    usedInSpatial.add(first)
                    usedInSpatial.add(second)
                    i += 2
                } else {
                    i += 1
                }
            }
        }

        // Also check simple vertical label-above-value pairing for remaining unpaired nodes
        val remaining = candidates.filter { it !in usedInSpatial }.sortedBy { it.bounds!!.top }
        for (labelNode in remaining) {
            val lText = labelNode.primaryDisplayText()!!
            if (!isLabelLike(lText) || isValueLike(lText)) continue
            val lBounds = labelNode.bounds!!

            val belowMatch = remaining
                .filter { it != labelNode && it !in usedInSpatial }
                .filter { candidate ->
                    val cBounds = candidate.bounds!!
                    val verticalGap = cBounds.top - lBounds.bottom
                    val xAligned = abs(cBounds.centerX - lBounds.centerX) <=
                        maxOf(lBounds.width, cBounds.width, 80)
                    verticalGap in 0..80 && xAligned && isValueLike(candidate.primaryDisplayText()!!)
                }
                .minByOrNull { it.bounds!!.top - lBounds.bottom }

            if (belowMatch != null) {
                outPairs.add(
                    LabeledPair(
                        label = lText,
                        value = belowMatch.primaryDisplayText()!!,
                        relationType = RELATION_SPATIAL_PROXIMITY
                    )
                )
                usedInSpatial.add(labelNode)
                usedInSpatial.add(belowMatch)
            }
        }
    }

    private fun tryPairSpatialNeighbors(
        first: UiNodeSnapshot,
        second: UiNodeSnapshot,
        t1: String,
        t2: String,
        rtlBand: Boolean
    ): Pair<String, String>? {
        val b1 = first.bounds!!
        val b2 = second.bounds!!
        val horizontalGap = if (rtlBand) b1.left - b2.right else b2.left - b1.right
        if (horizontalGap < -24 || horizontalGap > 700) return null

        val firstIsValue = isValueLike(t1)
        val secondIsValue = isValueLike(t2)
        val firstIsLabel = isLabelLike(t1)
        val secondIsLabel = isLabelLike(t2)

        return when {
            firstIsLabel && secondIsValue -> t1 to t2
            secondIsLabel && firstIsValue -> t2 to t1
            firstIsLabel && !firstIsValue && !secondIsValue && looksLikeFieldLabel(t1) -> t1 to t2
            else -> null
        }
    }

    internal fun parseInlinePair(text: String): Pair<String, String>? {
        val trimmed = text.trim()
        if (trimmed.length < 3) return null

        val colonMatch = inlineColonSplitRegex.matchEntire(trimmed)
        if (colonMatch != null) {
            val left = colonMatch.groupValues[1].trim()
            val right = colonMatch.groupValues[2].trim()
            // Never split clocks (07:42) or numeric ratios/scores (74:68)
            if (anyLetterRegex.containsMatchIn(left) && left.length <= 48 && right.isNotEmpty()) {
                return left to right
            }
        }

        val dashMatch = inlineDashSplitRegex.matchEntire(trimmed)
        if (dashMatch != null) {
            val left = dashMatch.groupValues[1].trim()
            val right = dashMatch.groupValues[2].trim()
            // Only treat "Label - Value" as inline pair when left looks like a field label and right is value-like
            if (anyLetterRegex.containsMatchIn(left) &&
                looksLikeFieldLabel(left) &&
                isValueLike(right)
            ) {
                return left to right
            }
        }
        return null
    }

    internal fun mapResourceIdToSemanticLabel(viewIdResourceName: String): String? {
        val id = viewIdResourceName.substringAfterLast('/').trim().lowercase()
        if (id.isEmpty()) return null
        return when {
            id.contains("home_team") || id.contains("team_home") || id.contains("home_name") -> "home_team"
            id.contains("away_team") || id.contains("team_away") || id.contains("away_name") -> "away_team"
            id.contains("home_score") || id.contains("score_home") -> "home_score"
            id.contains("away_score") || id.contains("score_away") -> "away_score"
            id == "score" || id.endsWith("_score") || id.contains("scoreboard") -> "score"
            id.contains("quarter") || id.contains("period") -> "quarter"
            id.contains("clock") || id.contains("timer") || id.contains("match_time") -> "clock"
            id.contains("status") -> "status"
            id.contains("date") -> "date"
            id.contains("title") || id.contains("league") || id.contains("tournament") -> "title"
            id.contains("match_id") || id.contains("source_id") -> "source_match_id"
            id.contains("odds") || id.contains("market") || id.contains("coeff") -> "odds:$id"
            else -> null
        }
    }

    private fun isValueLike(raw: String): Boolean {
        val norm = PersianTextNormalizer.normalizeForNumericParsing(raw).trim()
        if (norm.isEmpty()) return false
        if (pureNumericOrFormattedValueRegex.matches(norm)) return true
        if (spacedClockOrScoreValueRegex.matches(norm)) return true
        if (PersianTextNormalizer.extractClockStrings(norm).isNotEmpty() && norm.length <= 8) return true
        if (PersianTextNormalizer.extractPercentages(norm).isNotEmpty() && norm.length <= 10) return true
        if (PersianTextNormalizer.extractRatios(norm).isNotEmpty() && norm.length <= 14) return true
        if (PersianTextNormalizer.extractOdds(norm).isNotEmpty() && norm.length <= 10) return true
        return false
    }

    private fun isLabelLike(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (xbetSelectionLabelRegex.matches(trimmed)) return true
        return anyLetterRegex.containsMatchIn(trimmed)
    }

    private fun looksLikeFieldLabel(raw: String): Boolean {
        val norm = PersianTextNormalizer.normalizePersianChars(raw).lowercase()
        val labelHints = listOf(
            "میزبان", "میهمان", "مهمان", "تیم", "امتیاز", "نتیجه", "ضریب", "ضرایب",
            "وضعیت", "کوارتر", "ربع", "ساعت", "زمان", "تاریخ", "مسابقه", "برنده", "مجموع", "هندیکپ",
            "home", "away", "team", "score", "odds", "status", "quarter", "period",
            "clock", "time", "time elapsed", "date", "match", "title", "league", "winner", "total", "handicap", "spread",
            "possession", "shots", "fg%", "3p%", "ft%"
        )
        return labelHints.any { norm.contains(it) }
    }
}
