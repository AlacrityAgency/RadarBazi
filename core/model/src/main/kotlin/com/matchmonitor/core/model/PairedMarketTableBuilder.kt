package com.matchmonitor.core.model

import kotlin.math.abs

enum class PairedTableLayout {
    TWO_COLUMN_PAIRED,
    MULTI_OUTCOME_ROW
}

data class OptionOddsSummary(
    val selectionName: String,
    val lineValue: Double?,
    val latestOddsRaw: String,
    val latestOddsNumeric: Double?,
    val firstOddsRaw: String,
    val minOddsNumeric: Double?,
    val maxOddsNumeric: Double?,
    val totalRecords: Int,
    val valueChangeCount: Int,
    val isCurrentlyRemoved: Boolean,
    val latestScoreClock: String?
)

data class PairedMarketRow(
    val rowIndex: Int,
    val pairKeyLabel: String,
    val sideOne: OptionOddsSummary?,
    val sideTwo: OptionOddsSummary?
)

data class PairedMarketTable(
    val marketName: String,
    val quarter: QuarterSegment,
    val layout: PairedTableLayout,
    val sideOneHeader: String,
    val sideTwoHeader: String,
    val sideOneOptionCount: Int,
    val sideOneTotalRecords: Int,
    val sideTwoOptionCount: Int,
    val sideTwoTotalRecords: Int,
    val pairedRows: List<PairedMarketRow>,
    val flatOutcomes: List<OptionOddsSummary>
)

object PairedMarketTableBuilder {
    private val persianHandicapRegex = Regex(
        """^هندیکپ\s*(?:\(([+\-]?\d+(?:\.\d+)?)\)\s*تیم\s*([12])|([12])\s*\(([+\-]?\d+(?:\.\d+)?)\))$"""
    )
    private val englishHandicapRegex = Regex("""^([12])\s*\(([+\-]?\d+(?:\.\d+)?)\)$""")
    private val persianTotalRegex = Regex("""^(بیشتر|کمتر)\s+از\s*\((\d+(?:\.\d+)?)\)(?:\s*است)?$""")
    private val persianComboTotalRegex = Regex(
        """^برد\s+تیم\s+[12]\s+و\s+مجموع\s+(بیشتر|کمتر)\s+از\s*\((\d+(?:\.\d+)?)\)(?:\s*[-–]\s*(?:بله|خیر))?$"""
    )
    private val englishTotalRegex = Regex(
        """^(?:(to|tu|over|under|total\s+over|total\s+under)\s*\(?(\d+(?:\.\d+)?)\)?|\(?(\d+(?:\.\d+)?)\)?\s*(over|under|[ou]))$""",
        RegexOption.IGNORE_CASE
    )

    private data class ClassifiedOption(
        val side: Int, // 1 = Host/Team1/Over, 2 = Away/Team2/Under, 0 = other
        val line: Double?,
        val pairLineKey: Double?,
        val summary: OptionOddsSummary
    )

    fun buildTables(
        records: List<OddsHistoryRecord>,
        homeTeamName: String? = null,
        awayTeamName: String? = null,
        groupByQuarter: Boolean = false
    ): List<PairedMarketTable> {
        if (records.isEmpty()) return emptyList()

        val sorted = records.sortedWith(
            compareBy<OddsHistoryRecord>({ it.observedWallMs }, { it.sequenceIndex }, { it.oddsId })
        )

        val groups = if (groupByQuarter) {
            sorted.groupBy { it.quarter to it.marketName }
        } else {
            val dominantQuarter = sorted.map { it.quarter }.distinct().singleOrNull() ?: QuarterSegment.OVERALL
            sorted.groupBy { dominantQuarter to it.marketName }
        }

        val homeHeader = homeTeamName?.takeIf { it.isNotBlank() }?.let { "تیم ۱ ($it)" } ?: "سمت میزبان (تیم ۱)"
        val awayHeader = awayTeamName?.takeIf { it.isNotBlank() }?.let { "تیم ۲ ($it)" } ?: "سمت میهمان (تیم ۲)"

        return groups.entries
            .sortedWith(compareBy({ quarterOrder(it.key.first) }, { marketOrder(it.key.second) }, { it.key.second }))
            .map { (key, marketRecords) ->
                val (quarter, marketName) = key
                buildSingleTable(
                    quarter = quarter,
                    marketName = marketName,
                    marketRecords = marketRecords,
                    homeHeader = homeHeader,
                    awayHeader = awayHeader
                )
            }
    }

    private fun buildSingleTable(
        quarter: QuarterSegment,
        marketName: String,
        marketRecords: List<OddsHistoryRecord>,
        homeHeader: String,
        awayHeader: String
    ): PairedMarketTable {
        val bySelection = marketRecords.groupBy { it.selectionName.trim() }
        val summaries = bySelection.map { (sel, history) -> summarizeSelection(sel, history) }

        val marketLower = PersianTextNormalizer.normalizePersianChars(marketName).lowercase().trim()
        val isHandicapMarket = marketLower.contains("هندیکپ") || marketLower.contains("handicap")
        val isTotalMarket = marketLower.contains("مجموع") || marketLower.contains("total")

        if (isHandicapMarket || isTotalMarket) {
            val classified = summaries.map { summary -> classifySelection(summary, isHandicapMarket) }
            val side1Items = classified.filter { it.side == 1 }
            val side2Items = classified.filter { it.side == 2 }

            if (side1Items.isNotEmpty() || side2Items.isNotEmpty()) {
                val side1ByKey = side1Items.associateBy { normalizeLineKey(it.pairLineKey) }
                val side2ByKey = side2Items.associateBy { normalizeLineKey(it.pairLineKey) }
                val allKeys = (side1ByKey.keys + side2ByKey.keys).distinct()
                    .sortedWith(compareBy<String> { it.toDoubleOrNull() ?: Double.MAX_VALUE }.thenBy { it })

                val rows = allKeys.mapIndexed { idx, key ->
                    val s1 = side1ByKey[key]?.summary
                    val s2 = side2ByKey[key]?.summary
                    val keyLabel = if (isHandicapMarket) {
                        val v = key.toDoubleOrNull()
                        if (v != null) formatSignedLine(v) else key
                    } else {
                        key
                    }
                    PairedMarketRow(
                        rowIndex = idx + 1,
                        pairKeyLabel = keyLabel,
                        sideOne = s1,
                        sideTwo = s2
                    )
                }

                return PairedMarketTable(
                    marketName = marketName,
                    quarter = quarter,
                    layout = PairedTableLayout.TWO_COLUMN_PAIRED,
                    sideOneHeader = if (isHandicapMarket) homeHeader else "بیشتر (Over)",
                    sideTwoHeader = if (isHandicapMarket) awayHeader else "کمتر (Under)",
                    sideOneOptionCount = side1Items.size,
                    sideOneTotalRecords = side1Items.sumOf { it.summary.totalRecords },
                    sideTwoOptionCount = side2Items.size,
                    sideTwoTotalRecords = side2Items.sumOf { it.summary.totalRecords },
                    pairedRows = rows,
                    flatOutcomes = emptyList()
                )
            }
        }

        // Outcome markets (تیم برنده, نتیجه, دابل شانس, 1X2, Even/Odd, etc.)
        val orderedOutcomes = summaries.sortedBy { outcomeOrder(it.selectionName) }
        return PairedMarketTable(
            marketName = marketName,
            quarter = quarter,
            layout = PairedTableLayout.MULTI_OUTCOME_ROW,
            sideOneHeader = "گزینه‌ها",
            sideTwoHeader = "",
            sideOneOptionCount = orderedOutcomes.size,
            sideOneTotalRecords = orderedOutcomes.sumOf { it.totalRecords },
            sideTwoOptionCount = 0,
            sideTwoTotalRecords = 0,
            pairedRows = emptyList(),
            flatOutcomes = orderedOutcomes
        )
    }

    private fun summarizeSelection(
        selectionName: String,
        history: List<OddsHistoryRecord>
    ): OptionOddsSummary {
        val nonRemoved = history.filter { it.newOddsRaw != "REMOVED" && it.oddsValueRaw != "REMOVED" }
        val numericValues = nonRemoved.mapNotNull { it.newOddsNumeric ?: it.oddsValueNumeric }
        val latest = history.last()
        val first = nonRemoved.firstOrNull() ?: history.first()
        val isRemoved = latest.newOddsRaw == "REMOVED" || latest.oddsValueRaw == "REMOVED"
        val valueChangeCount = (nonRemoved.size - 1).coerceAtLeast(0)

        return OptionOddsSummary(
            selectionName = selectionName,
            lineValue = extractLineNumber(selectionName),
            latestOddsRaw = if (isRemoved) "حذف‌شده" else latest.newOddsRaw,
            latestOddsNumeric = if (isRemoved) null else (latest.newOddsNumeric ?: latest.oddsValueNumeric),
            firstOddsRaw = first.newOddsRaw,
            minOddsNumeric = numericValues.minOrNull(),
            maxOddsNumeric = numericValues.maxOrNull(),
            totalRecords = history.size,
            valueChangeCount = valueChangeCount,
            isCurrentlyRemoved = isRemoved,
            latestScoreClock = latest.sourceReportedTime
        )
    }

    private fun classifySelection(
        summary: OptionOddsSummary,
        isHandicap: Boolean
    ): ClassifiedOption {
        val norm = PersianTextNormalizer.normalizeForNumericParsing(summary.selectionName).trim()
        if (isHandicap) {
            persianHandicapRegex.matchEntire(norm)?.let { m ->
                val team = (m.groupValues[2].ifEmpty { m.groupValues[3] }).toIntOrNull() ?: 0
                val line = (m.groupValues[1].ifEmpty { m.groupValues[4] }).toDoubleOrNull()
                // Pair Team 1 (line) with Team 2 (-line) so -4.5 sits next to +4.5
                val pairKey = if (line != null) {
                    if (team == 2) normalizeZero(-line) else normalizeZero(line)
                } else null
                return ClassifiedOption(side = team, line = line, pairLineKey = pairKey, summary = summary)
            }
            englishHandicapRegex.matchEntire(norm)?.let { m ->
                val team = m.groupValues[1].toIntOrNull() ?: 0
                val line = m.groupValues[2].toDoubleOrNull()
                val pairKey = if (line != null) {
                    if (team == 2) normalizeZero(-line) else normalizeZero(line)
                } else null
                return ClassifiedOption(side = team, line = line, pairLineKey = pairKey, summary = summary)
            }
        } else {
            persianTotalRegex.matchEntire(norm)?.let { m ->
                val side = if (m.groupValues[1] == "بیشتر") 1 else 2
                val line = m.groupValues[2].toDoubleOrNull()
                return ClassifiedOption(side = side, line = line, pairLineKey = line, summary = summary)
            }
            persianComboTotalRegex.matchEntire(norm)?.let { m ->
                val side = if (m.groupValues[1] == "بیشتر") 1 else 2
                val line = m.groupValues[2].toDoubleOrNull()
                return ClassifiedOption(side = side, line = line, pairLineKey = line, summary = summary)
            }
            englishTotalRegex.matchEntire(norm)?.let { m ->
                val prefix = m.groupValues[1].lowercase()
                val suffix = m.groupValues[4].lowercase()
                val line = (m.groupValues[2].ifEmpty { m.groupValues[3] }).toDoubleOrNull()
                val isOver = prefix.contains("over") || prefix == "to" || suffix == "o" || suffix == "over"
                return ClassifiedOption(
                    side = if (isOver) 1 else 2,
                    line = line,
                    pairLineKey = line,
                    summary = summary
                )
            }
        }
        return ClassifiedOption(side = 0, line = summary.lineValue, pairLineKey = summary.lineValue, summary = summary)
    }

    private fun extractLineNumber(selectionName: String): Double? {
        val norm = PersianTextNormalizer.normalizeForNumericParsing(selectionName)
        return Regex("""\(([+\-]?\d+(?:\.\d+)?)\)""").find(norm)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    }

    private fun normalizeZero(v: Double): Double = if (abs(v) < 1e-9) 0.0 else v

    private fun normalizeLineKey(value: Double?): String {
        if (value == null) return "?"
        val clean = normalizeZero(value)
        return if (clean % 1.0 == 0.0) clean.toInt().toString() else clean.toString()
    }

    private fun formatSignedLine(v: Double): String {
        val clean = normalizeZero(v)
        val body = if (clean % 1.0 == 0.0) clean.toInt().toString() else clean.toString()
        return if (clean > 0) "+$body" else body
    }

    private fun quarterOrder(q: QuarterSegment): Int = when (q) {
        QuarterSegment.OVERALL -> 0
        QuarterSegment.Q1 -> 1
        QuarterSegment.Q2 -> 2
        QuarterSegment.Q3 -> 3
        QuarterSegment.Q4 -> 4
        QuarterSegment.UNKNOWN -> 5
    }

    private fun marketOrder(marketName: String): Int {
        val lower = PersianTextNormalizer.normalizePersianChars(marketName).lowercase().trim()
        return when {
            lower.contains("هندیکپ") || lower.contains("handicap") -> 0
            lower == "مجموع" || lower == "total" -> 1
            lower.contains("مجموع تیم 1") || lower.contains("total 1") -> 2
            lower.contains("مجموع تیم 2") || lower.contains("total 2") -> 3
            lower.contains("تیم برنده") || lower == "team wins" -> 4
            lower == "1x2" || lower.contains("1x2 in regular time") || lower.contains("نتیجه") -> 5
            lower.contains("دابل شانس") || lower.contains("double chance") -> 6
            else -> 10
        }
    }

    private fun outcomeOrder(selectionName: String): Int {
        val norm = PersianTextNormalizer.normalizePersianChars(selectionName).lowercase().trim()
        return when {
            norm == "برد تیم 1" || norm == "w1" || norm == "برد تیم 1 یا مساوی" || norm == "1x" -> 0
            norm == "مساوی" || norm == "x" || norm == "برد تیم 1 یا تیم 2" || norm == "12" -> 1
            norm == "برد تیم 2" || norm == "w2" || norm == "برد تیم 2 یا مساوی" || norm == "2x" -> 2
            else -> 10
        }
    }
}
