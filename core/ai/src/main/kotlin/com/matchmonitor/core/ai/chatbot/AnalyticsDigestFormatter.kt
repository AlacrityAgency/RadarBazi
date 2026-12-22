package com.matchmonitor.core.ai.chatbot

import com.matchmonitor.core.ai.analytics.CorrelationDirection
import com.matchmonitor.core.ai.analytics.GlobalAnalyticsRollup
import com.matchmonitor.core.ai.analytics.MatchAnalyticsCalculator
import com.matchmonitor.core.ai.analytics.MatchAnalyticsReport
import com.matchmonitor.core.ai.analytics.ScorerSummary
import com.matchmonitor.core.model.IntervalPrecision
import com.matchmonitor.core.model.PairedMarketTableBuilder
import com.matchmonitor.core.model.PairedTableLayout
import com.matchmonitor.core.model.QuarterSegment
import java.util.Locale

internal object AnalyticsDigestFormatter {

    fun formatMatchDigest(report: MatchAnalyticsReport, includeDetailedEvents: Boolean): String {
        val m = report.match
        val sb = StringBuilder()
        sb.appendLine("### مسابقه: ${m.title} [ID=${m.matchId}]")
        sb.appendLine(
            "- میزبان: ${m.homeTeamName} | میهمان: ${m.awayTeamName} | وضعیت: ${m.status.toPersianLabel()} | کوارتر فعلی: ${m.currentQuarter.toPersianLabel()}"
        )
        val scoreHome = m.homeScore?.toString() ?: UNKNOWN
        val scoreAway = m.awayScore?.toString() ?: UNKNOWN
        sb.appendLine(
            "- نتیجه ثبت‌شده: میزبان=$scoreHome، میهمان=$scoreAway | تاریخ گزارش‌شده: ${m.sourceReportedDate ?: UNKNOWN} | ساعت بازی گزارش‌شده: ${m.sourceReportedClock ?: UNKNOWN}"
        )
        sb.appendLine(
            "- زمان مشاهده: شروع ${m.startedWallIso} تا آخرین مشاهده ${m.lastObservedWallIso}"
        )

        val pb = report.pointsBreakdown
        sb.appendLine(
            "- آمار نوع امتیاز: ۲امتیازی=${pb.twoPointCount} (میزبان ${pb.homeTwoPointCount}, میهمان ${pb.awayTwoPointCount}) | ۳امتیازی=${pb.threePointCount} (میزبان ${pb.homeThreePointCount}, میهمان ${pb.awayThreePointCount}) | سایر=${pb.otherPointsCount} | نامشخص=${pb.unknownPointsCount}"
        )

        sb.append("- روند کوارترها (Q1..Q4): ")
        sb.appendLine(
            report.quarterTrends.joinToString(" | ") { qt ->
                val explicit = if (qt.explicitHomeQuarterScore != null || qt.explicitAwayQuarterScore != null) {
                    " [جدول: میزبان=${qt.explicitHomeQuarterScore ?: UNKNOWN}، میهمان=${qt.explicitAwayQuarterScore ?: UNKNOWN}]"
                } else ""
                "${qt.quarter.toPersianLabel()}: رویداد=${qt.eventCount} (میزبان=${qt.homeEventPoints}, میهمان=${qt.awayEventPoints}, نامشخص=${qt.unknownPointsEventCount})$explicit"
            }
        )

        sb.appendLine(
            "- اولین امتیازآور (مشاهده): ${formatScorerShort(report.earliestScorer)} | آخرین امتیازآور (مشاهده): ${formatScorerShort(report.latestScorer)}"
        )
        if (report.earliestScorerByMatchClock != null || report.latestScorerByMatchClock != null) {
            sb.appendLine(
                "- اولین/آخرین امتیازآور (ساعت بازی): ${formatScorerShort(report.earliestScorerByMatchClock)} -> ${formatScorerShort(report.latestScorerByMatchClock)}"
            )
        }

        if (includeDetailedEvents) {
            if (report.eventsByObservationOrder.isNotEmpty()) {
                val totalEv = report.eventsByObservationOrder.size
                val shownEv = report.eventsByObservationOrder.take(MAX_DETAILED_SCORING_EVENTS)
                sb.appendLine("- ترتیب رویدادهای امتیاز (مشاهده / ساعت بازی — نمایش ${shownEv.size} از $totalEv):")
                shownEv.forEachIndexed { idx, ev ->
                    val clock = formatClock(ev.matchMinute, ev.matchSecond)
                    val pts = ev.pointsScored?.let { "+$it" } ?: UNKNOWN
                    val scoreSnap = if (ev.homeScoreAfter != null || ev.awayScoreAfter != null) {
                        "${ev.homeScoreAfter ?: UNKNOWN}-${ev.awayScoreAfter ?: UNKNOWN}"
                    } else UNKNOWN
                    sb.appendLine(
                        "  ${idx + 1}. [${ev.quarter.toPersianLabel()}] ${ev.scoringTeamName} (${ev.teamSide.toPersianLabel()}) امتیاز=$pts ساعت=$clock نتیجه=$scoreSnap زمان=${ev.observedWallIso}"
                    )
                }
                if (totalEv > shownEv.size) {
                    sb.appendLine("  ... و ${totalEv - shownEv.size} رویداد امتیاز دیگر در پایگاه داده ثبت شده است.")
                }
            } else {
                sb.appendLine("- رویداد امتیاز: ثبت نشده")
            }

            if (report.interScoreIntervals.isNotEmpty()) {
                val shownIntervals = report.interScoreIntervals.take(MAX_DETAILED_INTERVALS)
                sb.appendLine("- فواصل زمانی بین امتیازها (نمایش ${shownIntervals.size} از ${report.interScoreIntervals.size}):")
                shownIntervals.forEachIndexed { idx, iv ->
                    sb.appendLine(
                        "  ${idx + 1}. ${iv.earlierTeam} -> ${iv.laterTeam}: مشاهده=${iv.displayDuration} | ساعت‌بازی=${iv.matchClockDisplay}"
                    )
                }
            }

            if (report.chronologicalOddsChanges.isNotEmpty()) {
                val pairedTables = PairedMarketTableBuilder.buildTables(
                    records = report.chronologicalOddsChanges.map { it.odds },
                    homeTeamName = m.homeTeamName,
                    awayTeamName = m.awayTeamName,
                    groupByQuarter = true
                )
                if (pairedTables.isNotEmpty()) {
                    sb.appendLine("- جداول ۲ستونه متغیرها و ضرایب به تفکیک کوارتر و سمت:")
                    for (t in pairedTables) {
                        if (t.layout == PairedTableLayout.TWO_COLUMN_PAIRED) {
                            sb.appendLine(
                                "  * [${t.quarter.toPersianLabel()}] جدول ${t.marketName}: ${t.sideOneHeader} (${t.sideOneOptionCount} متغیر، ${t.sideOneTotalRecords} ثبت) | ${t.sideTwoHeader} (${t.sideTwoOptionCount} متغیر، ${t.sideTwoTotalRecords} ثبت)"
                            )
                            val shownRows = t.pairedRows.take(MAX_PAIRED_ROWS_IN_DIGEST)
                            for (row in shownRows) {
                                val leftStr = row.sideOne?.let {
                                    "${it.selectionName}=${it.latestOddsRaw} (ثبت=${it.totalRecords}، تغییر=${it.valueChangeCount}، شروع=${it.firstOddsRaw})"
                                } ?: "—"
                                val rightStr = row.sideTwo?.let {
                                    "${it.selectionName}=${it.latestOddsRaw} (ثبت=${it.totalRecords}، تغییر=${it.valueChangeCount}، شروع=${it.firstOddsRaw})"
                                } ?: "—"
                                sb.appendLine("    ردیف ${row.rowIndex}: $leftStr  ||  $rightStr")
                            }
                            if (t.pairedRows.size > shownRows.size) {
                                sb.appendLine("    ... و ${t.pairedRows.size - shownRows.size} ردیف متغیر دیگر در این جدول.")
                            }
                        } else {
                            val itemsStr = t.flatOutcomes.take(MAX_PAIRED_ROWS_IN_DIGEST).joinToString(" | ") {
                                "${it.selectionName}=${it.latestOddsRaw} (ثبت=${it.totalRecords}، تغییر=${it.valueChangeCount})"
                            }
                            sb.appendLine("  * [${t.quarter.toPersianLabel()}] ${t.marketName}: $itemsStr")
                        }
                    }
                }

                val allOdds = report.chronologicalOddsChanges
                val shownOdds = if (allOdds.size <= MAX_DETAILED_ODDS_LINES) {
                    allOdds
                } else {
                    val topDeltaIds = allOdds
                        .filter { it.numericDelta != null }
                        .sortedByDescending { kotlin.math.abs(it.numericDelta!!) }
                        .take(MAX_DETAILED_ODDS_LINES / 2)
                        .map { it.odds.oddsId }
                        .toSet()
                    val tailIds = allOdds.takeLast(MAX_DETAILED_ODDS_LINES / 2).map { it.odds.oddsId }.toSet()
                    val keepIds = topDeltaIds + tailIds
                    allOdds.filter { it.odds.oddsId in keepIds }.take(MAX_DETAILED_ODDS_LINES)
                }
                sb.appendLine("- تاریخچه زمانی تغییرات ضرایب (نمایش ${shownOdds.size} رکورد کلیدی از مجموع ${allOdds.size}):")
                shownOdds.forEachIndexed { idx, oc ->
                    val prev = oc.odds.previousOddsRaw ?: UNKNOWN
                    val deltaStr = oc.numericDelta?.let { formatSignedDouble(it) } ?: UNKNOWN
                    val sameOptInterval = formatInterval(oc.intervalSincePrevSameOptionMs, oc.intervalSincePrevSameOptionPrecision)
                    val scoreCtx = oc.odds.sourceReportedTime ?: UNKNOWN
                    sb.appendLine(
                        "  ${idx + 1}. [${oc.odds.quarter.toPersianLabel()}] ${oc.odds.marketName}/${oc.odds.selectionName}: $prev -> ${oc.odds.newOddsRaw} (تغییر=$deltaStr, بازی=$scoreCtx, فاصله‌گزینه=$sameOptInterval, زمان=${oc.odds.observedWallIso})"
                    )
                }
                if (allOdds.size > shownOdds.size) {
                    sb.appendLine("  ... مجموعاً ${allOdds.size} رکورد ضریب در دیتابیس حفظ شده است.")
                }
            } else {
                sb.appendLine("- تاریخچه ضرایب: ثبت نشده")
            }

            val nonEmptyCorrelations = report.scoringOddsCorrelations
                .filter { it.correlatedOdds.isNotEmpty() }
                .take(MAX_CORRELATION_EVENTS)
            if (nonEmptyCorrelations.isNotEmpty()) {
                sb.appendLine("- همزمانی امتیاز و تغییر ضریب (پنجره ۶۰ ثانیه):")
                for (corr in nonEmptyCorrelations) {
                    val ev = corr.scoringEvent
                    val evClock = formatClock(ev.matchMinute, ev.matchSecond)
                    val pairs = corr.correlatedOdds.take(MAX_CORRELATED_ODDS_PER_EVENT).joinToString("; ") { c ->
                        val dirLabel = when (c.direction) {
                            CorrelationDirection.BEFORE_SCORE -> "قبل از امتیاز"
                            CorrelationDirection.AT_SCORE -> "هم‌زمان"
                            CorrelationDirection.AFTER_SCORE -> "بعد از امتیاز"
                        }
                        val deltaStr = c.numericDelta?.let { formatSignedDouble(it) } ?: UNKNOWN
                        "${c.odds.marketName}/${c.odds.selectionName}=${c.odds.newOddsRaw} ($dirLabel، فاصله ${c.deltaMs}ms، تغییر=$deltaStr)"
                    }
                    sb.appendLine("  * امتیاز ${ev.scoringTeamName} [${ev.quarter.toPersianLabel()} $evClock]: $pairs")
                }
            }
        } else {
            val intervalSummary = if (report.interScoreIntervals.isNotEmpty()) {
                val exactDurations = report.interScoreIntervals.mapNotNull { it.durationMs }
                if (exactDurations.isNotEmpty()) {
                    "تعداد=${report.interScoreIntervals.size}, میانگین=${exactDurations.average().toLong()}ms"
                } else {
                    "تعداد=${report.interScoreIntervals.size}, همگی $UNKNOWN"
                }
            } else "۰"
            sb.appendLine(
                "- خلاصه فواصل: $intervalSummary | تغییرات ضریب: ${report.chronologicalOddsChanges.size} | همبستگی امتیاز-ضریب: ${report.scoringOddsCorrelations.sumOf { it.correlatedOdds.size }}"
            )
            if (report.chronologicalOddsChanges.isNotEmpty()) {
                val pairedTables = PairedMarketTableBuilder.buildTables(
                    records = report.chronologicalOddsChanges.map { it.odds },
                    homeTeamName = m.homeTeamName,
                    awayTeamName = m.awayTeamName,
                    groupByQuarter = true
                )
                if (pairedTables.isNotEmpty()) {
                    val summaryLine = pairedTables.joinToString(" ; ") { t ->
                        if (t.layout == PairedTableLayout.TWO_COLUMN_PAIRED) {
                            "[${t.quarter.toPersianLabel()}] ${t.marketName}: سمت۱=${t.sideOneOptionCount}متغیر/${t.sideOneTotalRecords}ثبت، سمت۲=${t.sideTwoOptionCount}متغیر/${t.sideTwoTotalRecords}ثبت"
                        } else {
                            "[${t.quarter.toPersianLabel()}] ${t.marketName}: ${t.sideOneOptionCount}گزینه/${t.sideOneTotalRecords}ثبت"
                        }
                    }
                    sb.appendLine("- خلاصه جداول ضرایب: $summaryLine")
                }
                val firstOdds = report.chronologicalOddsChanges.first()
                val lastOdds = report.chronologicalOddsChanges.last()
                sb.appendLine(
                    "- نمونه ضرایب: اولین=${firstOdds.odds.marketName}/${firstOdds.odds.selectionName}:${firstOdds.odds.newOddsRaw} | آخرین=${lastOdds.odds.marketName}/${lastOdds.odds.selectionName}:${lastOdds.odds.newOddsRaw} (تغییر=${lastOdds.numericDelta?.let(::formatSignedDouble) ?: UNKNOWN})"
                )
            }
        }

        return sb.toString().trimEnd()
    }

    fun formatBatchDigest(
        batchIndex: Int,
        totalBatches: Int,
        reports: List<MatchAnalyticsReport>
    ): String {
        val includeDetail = reports.size <= 3
        val sb = StringBuilder()
        sb.appendLine("== دسته $batchIndex از $totalBatches (${reports.size} مسابقه) ==")
        for (report in reports) {
            sb.appendLine(formatMatchDigest(report, includeDetailedEvents = includeDetail))
        }
        return sb.toString().trimEnd()
    }

    fun formatGlobalRollupDigest(rollup: GlobalAnalyticsRollup): String {
        val sb = StringBuilder()
        sb.appendLine("## جمع‌بندی قطعی کل محدوده (${rollup.matchCount} مسابقه)")
        sb.appendLine(
            "- کل رویدادهای امتیاز: ${rollup.totalScoringEvents} | کل تغییرات ضرایب: ${rollup.totalOddsChanges} | زوج‌های هم‌بسته امتیاز-ضریب (۶۰ثانیه): ${rollup.totalCorrelatedPairs}"
        )
        val pb = rollup.pointsBreakdown
        sb.appendLine(
            "- تفکیک امتیازها: ۲امتیازی=${pb.twoPointCount} (میزبان=${pb.homeTwoPointCount}, میهمان=${pb.awayTwoPointCount}) | ۳امتیازی=${pb.threePointCount} (میزبان=${pb.homeThreePointCount}, میهمان=${pb.awayThreePointCount}) | سایر=${pb.otherPointsCount} | نامشخص=${pb.unknownPointsCount}"
        )
        sb.appendLine(
            "- مسابقات دارای امتیاز نامشخص: ${rollup.matchesWithUnknownPointsCount} | مسابقات دارای رویداد بدون ساعت بازی: ${rollup.matchesWithMissingClockCount}"
        )
        sb.appendLine("- جمع امتیازهای ثبت‌شده بر اساس کوارتر (Q1..Q4):")
        for (qt in rollup.quarterTotals) {
            sb.appendLine(
                "  * ${qt.quarter.toPersianLabel()}: رویداد=${qt.eventCount} | امتیاز شناخته‌شده=${qt.totalKnownEventPoints} (میزبان=${qt.homeEventPoints}, میهمان=${qt.awayEventPoints}, نامشخص=${qt.unknownSideEventPoints}) | رویداد بدون مقدار امتیاز=${qt.unknownPointsEventCount}"
            )
        }
        sb.appendLine("- اولین امتیازآور کل محدوده: ${formatScorerShort(rollup.globalEarliestScorer)}")
        sb.appendLine("- آخرین امتیازآور کل محدوده: ${formatScorerShort(rollup.globalLatestScorer)}")
        if (rollup.topOddsSwings.isNotEmpty()) {
            sb.appendLine("- بزرگ‌ترین تغییرات ضرایب:")
            for (swing in rollup.topOddsSwings.take(5)) {
                sb.appendLine(
                    "  * ${swing.matchTitle} [${swing.quarter.toPersianLabel()}] ${swing.marketName}/${swing.selectionName}: ${swing.previousRaw ?: UNKNOWN} -> ${swing.newRaw} (${formatSignedDouble(swing.numericDelta)})"
                )
            }
        }
        return sb.toString().trimEnd()
    }

    fun buildLocalFallbackReport(
        question: String,
        reports: List<MatchAnalyticsReport>,
        rollup: GlobalAnalyticsRollup,
        batchCount: Int,
        fallbackReason: String?
    ): String {
        val sb = StringBuilder()
        sb.appendLine("گزارش تحلیلی محلی (قطعی / بدون اتصال به سرویس هوش مصنوعی)")
        if (!fallbackReason.isNullOrBlank()) {
            sb.appendLine("دلیل استفاده از تحلیلگر محلی: $fallbackReason")
        }
        sb.appendLine("پرسش: $question")
        sb.appendLine("محدوده بررسی‌شده: ${rollup.matchCount} مسابقه در $batchCount دسته")
        sb.appendLine()
        sb.appendLine(formatGlobalRollupDigest(rollup))

        if (reports.size == 1) {
            sb.appendLine()
            sb.appendLine(formatMatchDigest(reports.first(), includeDetailedEvents = true))
        } else if (reports.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("## نمونه جزئیات مسابقات ابتدایی و انتهایی")
            val preview = if (reports.size <= 5) reports else reports.take(3) + reports.takeLast(2)
            for (r in preview.distinctBy { it.match.matchId }) {
                sb.appendLine(formatMatchDigest(r, includeDetailedEvents = false))
            }
        }
        sb.appendLine()
        sb.appendLine("توضیح دقت داده‌ها: تمامی فیلدهای ثبت‌نشده با برچسب «$UNKNOWN» نمایش داده شده‌اند و هیچ مقداری حدس زده نشده است.")
        val result = sb.toString().trimEnd()
        return if (result.length > MAX_FALLBACK_CHARS) {
            result.take(MAX_FALLBACK_CHARS) + "\n\n... (ادامه گزارش برای جلوگیری از سنگین‌شدن نمایش خلاصه شد؛ تمام داده‌های خام در دیتابیس محفوظ‌اند.)"
        } else {
            result
        }
    }

    private fun formatScorerShort(scorer: ScorerSummary?): String {
        if (scorer == null) return UNKNOWN
        val pts = scorer.pointsScored?.let { "+$it" } ?: UNKNOWN
        val clock = formatClock(scorer.matchMinute, scorer.matchSecond)
        return "${scorer.scoringTeamName} (${scorer.teamSide.toPersianLabel()}، ${scorer.quarter.toPersianLabel()}، امتیاز=$pts، ساعت=$clock، مسابقه=${scorer.matchTitle}، زمان=${scorer.observedWallIso})"
    }

    private fun formatClock(min: Int?, sec: Int?): String =
        if (min != null && sec != null) {
            "${min.toString().padStart(2, '0')}:${sec.toString().padStart(2, '0')}"
        } else {
            UNKNOWN
        }

    private fun formatInterval(durationMs: Long?, precision: IntervalPrecision): String {
        if (durationMs == null || precision == IntervalPrecision.UNKNOWN) return UNKNOWN
        val suffix = when (precision) {
            IntervalPrecision.MONOTONIC_EXACT -> "دقیق"
            IntervalPrecision.WALL_APPROXIMATE -> "تقریبی"
            IntervalPrecision.MATCH_CLOCK -> "ساعت بازی"
            IntervalPrecision.UNKNOWN -> UNKNOWN
        }
        return "${durationMs}ms ($suffix)"
    }

    private fun formatSignedDouble(value: Double): String =
        String.format(Locale.US, "%+.3f", value)

    private const val UNKNOWN = MatchAnalyticsCalculator.UNKNOWN_LABEL
    private const val MAX_DETAILED_SCORING_EVENTS = 140
    private const val MAX_DETAILED_INTERVALS = 60
    private const val MAX_PAIRED_ROWS_IN_DIGEST = 25
    private const val MAX_DETAILED_ODDS_LINES = 80
    private const val MAX_CORRELATION_EVENTS = 35
    private const val MAX_CORRELATED_ODDS_PER_EVENT = 4
    private const val MAX_FALLBACK_CHARS = 24_000
}
