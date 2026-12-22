package com.matchmonitor.core.extraction.parser

import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.model.LabeledPair
import com.matchmonitor.core.model.MatchStatus
import com.matchmonitor.core.model.ParserRuleConfig
import com.matchmonitor.core.model.PersianTextNormalizer
import com.matchmonitor.core.model.QuarterSegment
import com.matchmonitor.core.model.TeamSide
import javax.inject.Inject
import javax.inject.Singleton

data class ParsedOddsEntry(
    val marketName: String,
    val selectionName: String,
    val oddsValueRaw: String,
    val oddsValueNumeric: Double?,
    val quarter: QuarterSegment? = null
)

data class ParsedScoringLine(
    val quarter: QuarterSegment,
    val teamName: String,
    val teamSide: TeamSide,
    val pointsScored: Int?,
    val matchMinute: Int?,
    val matchSecond: Int?,
    val homeScoreAfter: Int?,
    val awayScoreAfter: Int?,
    val sourceReportedTime: String?,
    val rawSourceText: String
)

data class ParsedScreenResult(
    val packageName: String,
    val homeTeamName: String?,
    val awayTeamName: String?,
    val title: String?,
    val sourceMatchId: String?,
    val homeScore: Int?,
    val awayScore: Int?,
    val quarter: QuarterSegment,
    val activeMarketQuarter: QuarterSegment? = null,
    val status: MatchStatus,
    val sourceReportedDate: String?,
    val sourceReportedClock: String?,
    val isElapsedClock: Boolean = false,
    val matchMinute: Int?,
    val matchSecond: Int?,
    val explicitQuarterScores: Map<QuarterSegment, Pair<Int, Int>>,
    val explicitScoringLines: List<ParsedScoringLine>,
    val oddsEntries: List<ParsedOddsEntry>,
    val visibleMarketHeaders: Set<String> = emptySet(),
    val labeledPairs: List<LabeledPair>,
    val extractedNumbers: ExtractedNumbers,
    val rawText: String
) {
    val hasIdentifiableTeams: Boolean
        get() = !homeTeamName.isNullOrBlank() && !awayTeamName.isNullOrBlank()
}

@Singleton
class MatchScreenParser @Inject constructor() {
    private val labelValueExtractor = LabelValueExtractor()

    private val vsMatchRegex = Regex("""^(.+?)\s+(?:vs\.?|v\.|مقابل|در\s+برابر|×)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val scoreboardInlineRegex = Regex("""^([^\d\n:–\-]{2,}?)\s+(\d{1,3})\s*[-:–]\s*(\d{1,3})\s+([^\d\n:–\-]{2,})$""")
    private val dateRegex = Regex("""(?<!\d)(\d{4}[/\-]\d{1,2}[/\-]\d{1,2}|\d{1,2}[/\-]\d{1,2}[/\-]\d{2,4})(?!\d)""")
    private val explicitPointsRegex = Regex("""(?i)(?:\+?([1-4])\s*(?:pt|pts|point|points|امتیاز|امتیازی)?|([1-4])\s*امتیازی|دو\s*امتیازی|سه\s*امتیازی)""")
    private val quarterBreakdownParenRegex = Regex("""\(\s*(\d{1,3}\s*[-:–]\s*\d{1,3}(?:\s*,\s*\d{1,3}\s*[-:–]\s*\d{1,3}){0,4})\s*\)""")
    private val xbetHandicapSelectionRegex = Regex("""^[12]\s*\([+\-]?\d+(?:\.\d+)?\)$""")
    private val persianHandicapSelectionRegex = Regex(
        """^هندیکپ\s*(?:\([+\-]?\d+(?:\.\d+)?\)\s*تیم\s*[12]|[12]\s*\([+\-]?\d+(?:\.\d+)?\))$"""
    )
    private val xbet1x2SelectionRegex = Regex("""^(?:[Ww][12]|[Xx]|1[Xx]|2[Xx]|12)$""")
    private val persianDoubleChanceSelectionRegex = Regex(
        """^برد\s+تیم\s+[12]\s+یا\s+(?:مساوی|تیم\s+[12])$"""
    )
    private val persianOutcomeSelectionRegex = Regex(
        """^(?:برد\s+تیم\s+[12]|مساوی|تیم\s+[12]\s+برنده)$"""
    )
    private val xbetTotalSelectionRegex = Regex(
        """^(?:(?:[Tt][OoUu]|Total\s+Over|Total\s+Under|Over|Under)\s*\(?\d+(?:\.\d+)?\)?|\(?\d+(?:\.\d+)?\)?\s*(?:Over|Under|[OoUu])|Even|Odd)$""",
        RegexOption.IGNORE_CASE
    )
    private val persianTotalSelectionRegex = Regex(
        """^(?:(?:بیشتر|کمتر)\s+از\s*\(\d+(?:\.\d+)?\)(?:\s*است)?|زوج|فرد)$"""
    )
    private val persianComboSelectionRegex = Regex(
        """^برد\s+تیم\s+[12]\s+و\s+مجموع\s+(?:بیشتر|کمتر)\s+از\s*\(\d+(?:\.\d+)?\)(?:\s*[-–]\s*(?:بله|خیر))?$"""
    )
    private val standaloneOddsNumberRegex = Regex("""^\d{1,3}(?:\.\d{1,3})?$""")
    private val xbetCombinedSelectionOddsRegex = Regex(
        """^(.+?)\s+([0-9\u06F0-\u06F9\u0660-\u0669]{1,3}(?:[.\u066B][0-9\u06F0-\u06F9\u0660-\u0669]{1,3})?)$""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val dashTeamsRegex = Regex("""^(.{2,40}?)\s+[-–—]\s+(.{2,40})$""")
    private val genericUiTokens = setOf(
        "add to favorites", "favorites", "favourites", "notifications", "back", "navigate up",
        "share", "more options", "statistics", "stats", "broadcast", "video", "live", "settings",
        "search", "filter", "markets", "all markets", "popular", "bet slip", "history", "menu",
        "regular time", "full time", "including overtime", "overtime", "1st half", "2nd half",
        "points", "special", "players", "asian markets", "result + total", "quarters", "halves", "interval",
        "team wins", "1x2 in regular time",
        "افزودن به علاقه‌مندی‌ها", "علاقه مندی های شما", "علاقه‌مندی‌های شما",
        "بازگشت", "آمار", "پخش زنده", "ویدیو", "تنظیمات", "جستجو",
        "همه بازارها", "بازیکنان", "محبوب ها", "محبوب‌ها", "بازارهای آسیایی",
        "نتیجه + مجموع", "تیم برنده", "نتیجه در زمان اصلی", "دابل شانس",
        "شا مل وقت اضافه", "شامل وقت اضافه", "مشهور", "برگه شرط", "تاریخچه", "منو",
        "1 نیمه", "2 نیمه", "نیمه 1", "نیمه 2", "نیمه اول", "نیمه دوم", "به پایان رسید"
    )
    private val webChromeNavTokens = setOf(
        "1xbet", "log in", "login", "sign in", "registration", "register", "deposit",
        "bet slip", "betslip", "favorites", "favourites", "history", "menu", "search",
        "sports", "esports", "casino", "promo", "home", "live", "top", "more",
        "settings", "download app", "open in app", "all markets", "popular",
        "ورود", "ثبت نام", "ثبت‌نام", "واریز", "منو", "جستجو", "علاقه‌مندی‌ها",
        "علاقه مندی های شما", "تاریخچه", "مشهور", "برگه شرط", "همه بازارها",
        "بازیکنان", "محبوب ها", "محبوب‌ها", "بازارهای آسیایی"
    )
    private val filterChipTokens = setOf(
        "همه بازارها", "بازیکنان", "محبوب ها", "محبوب‌ها", "مجموع", "هندیکپ",
        "نتیجه + مجموع", "بازارهای آسیایی", "امتیازات",
        "all markets", "popular", "total", "handicap", "players", "points", "special",
        "asian markets", "result + total", "quarters", "halves", "interval"
    )

    fun parse(
        snapshot: ScreenSnapshot,
        rules: ParserRuleConfig = ParserRuleConfig.default()
    ): ParsedScreenResult {
        val rawAllLines = snapshot.readableLines().map { PersianTextNormalizer.stripBidiControlChars(it) }
        val isStandaloneRecommendationsListPage = rawAllLines.take(3).any { line ->
            val norm = PersianTextNormalizer.normalizePersianChars(line).lowercase().trim()
            norm == "similar events" || norm == "live events" || norm == "popular live" ||
                norm == "recommended" || norm == "other events" ||
                norm == "رویدادهای مشابه" || norm == "رویدادهای زنده" || norm == "پیشنهادها"
        }
        val hasClosedMarketsBanner = rawAllLines.withIndex().any { (idx, line) ->
            idx >= 5 && isClosedMarketsRecommendationBanner(
                PersianTextNormalizer.normalizePersianChars(line).lowercase().trim()
            )
        }

        // Skip transient bet-slip / login bottom sheets, standalone "Similar events" / "رویدادهای مشابه"
        // pages that 1xBet opens after a match finishes, and true multi-match Live List screens BEFORE
        // pruning secondary cards (otherwise pruning Card #2 of a Live List would leave only Card #1).
        // A single-match screen whose late-Q4 markets closed is ALWAYS distinguished by its standalone
        // "time elapsed:" / "زمان سپری شده:" header OR its closed-markets banner below the header (idx >= 5).
        if (isStandaloneRecommendationsListPage ||
            isBetSlipOrAuthPopup(rawAllLines) ||
            (!hasClosedMarketsBanner && isMultiMatchListScreen(rawAllLines))
        ) {
            return ParsedScreenResult(
                packageName = snapshot.packageName,
                homeTeamName = null,
                awayTeamName = null,
                title = null,
                sourceMatchId = null,
                homeScore = null,
                awayScore = null,
                quarter = QuarterSegment.UNKNOWN,
                activeMarketQuarter = null,
                status = MatchStatus.UNKNOWN,
                sourceReportedDate = null,
                sourceReportedClock = null,
                matchMinute = null,
                matchSecond = null,
                explicitQuarterScores = emptyMap(),
                explicitScoringLines = emptyList(),
                oddsEntries = emptyList(),
                visibleMarketHeaders = emptySet(),
                labeledPairs = emptyList(),
                extractedNumbers = labelValueExtractor.extractAllNumbers(rawAllLines),
                rawText = rawAllLines.joinToString("\n")
            )
        }

        // Prune embedded "No bets available / Similar Events / Live Events" recommendation cards from BOTH
        // the UiNode tree (used by LabelValueExtractor) AND readable lines BEFORE Pass 1 extraction.
        // Otherwise, in late Q4 (~46:15–48:00) when 1xBet closes markets and renders live recommended cards
        // below the open match header, a foreign card's inline "time elapsed: 19:22" hijacks Pass 1 before
        // Pass 2 can read the primary match's 3-node "46 : 29" clock.
        val effectiveRoot = pruneEmbeddedSecondaryMatchTree(snapshot.rootNode)
        val lines = truncateAtEmbeddedSecondaryMatch(
            effectiveRoot.collectReadableLines().map { PersianTextNormalizer.stripBidiControlChars(it) }
        )
        val rawText = lines.joinToString("\n")
        val labeledPairs = labelValueExtractor.extractLabeledPairs(effectiveRoot, snapshot.isRtlHint)
        val extractedNumbers = labelValueExtractor.extractAllNumbers(lines)

        val scoreRegex = runCatching { Regex(rules.scoreSeparatorRegex) }
            .getOrElse { Regex("""(\d{1,3})\s*[-:–]\s*(\d{1,3})""") }
        val oddsRegex = runCatching { Regex(rules.oddsNumericRegex) }
            .getOrElse { Regex("""(?<!\d)\d{1,3}\.\d{1,3}(?!\d)""") }

        var homeTeam: String? = null
        var awayTeam: String? = null
        var title: String? = null
        var sourceMatchId: String? = null
        var homeScore: Int? = null
        var awayScore: Int? = null
        var quarter = QuarterSegment.UNKNOWN
        var status = MatchStatus.UNKNOWN
        var sourceDate: String? = null
        var sourceClock: String? = null
        var isElapsedClock = false
        var matchMinute: Int? = null
        var matchSecond: Int? = null
        val explicitQuarterScores = linkedMapOf<QuarterSegment, Pair<Int, Int>>()

        // Pass 1: Extract strongly-typed fields from LabeledPairs (Resource-ID, Inline, Sibling, Spatial)
        for (pair in labeledPairs) {
            val rawLabelTrim = pair.label.trim()
            val rawValueTrim = pair.value.trim()
            val labelNorm = PersianTextNormalizer.normalizePersianChars(pair.label).lowercase().trim()
            val isExplicitScorePair = labelNorm == "نتیجه" &&
                scoreRegex.containsMatchIn(PersianTextNormalizer.normalizeForNumericParsing(rawValueTrim))
            if (!isExplicitScorePair && (
                    detectMarketSectionHeader(rawLabelTrim) != null ||
                        isXbetSelectionToken(rawLabelTrim) ||
                        isStructuredSelectionWithoutBare12(rawValueTrim) ||
                        extractCombinedXbetSelectionAndOdds(rawLabelTrim) != null ||
                        extractCombinedXbetSelectionAndOdds(rawValueTrim) != null
                    )
            ) {
                continue
            }
            val rawValueTrimmed = pair.value.trim()
            val valueTrimmed = if (pair.relationType == LabelValueExtractor.RELATION_RESOURCE_ID_TAG) {
                labelValueExtractor.parseInlinePair(rawValueTrimmed)?.second?.trim() ?: rawValueTrimmed
            } else {
                rawValueTrimmed
            }
            val valueNorm = PersianTextNormalizer.normalizeForNumericParsing(valueTrimmed)

            when {
                labelNorm == "home_team" ||
                    isHomeTeamLabel(labelNorm) -> {
                    if (homeTeam == null && !isPureNumeric(valueNorm)) homeTeam = cleanTeamName(valueTrimmed)
                }

                labelNorm == "away_team" ||
                    isAwayTeamLabel(labelNorm) -> {
                    if (awayTeam == null && !isPureNumeric(valueNorm)) awayTeam = cleanTeamName(valueTrimmed)
                }

                labelNorm == "home_score" ||
                    isHomeScoreLabel(labelNorm) -> {
                    if (homeScore == null) {
                        homeScore = PersianTextNormalizer.extractIntegers(valueNorm).firstOrNull()
                    }
                }

                labelNorm == "away_score" ||
                    isAwayScoreLabel(labelNorm) -> {
                    if (awayScore == null) {
                        awayScore = PersianTextNormalizer.extractIntegers(valueNorm).firstOrNull()
                    }
                }

                labelNorm == "score" || labelNorm == "نتیجه" || labelNorm == "امتیاز کل" -> {
                    val m = scoreRegex.find(valueNorm)
                    if (m != null) {
                        if (homeScore == null) homeScore = m.groupValues[1].toIntOrNull()
                        if (awayScore == null) awayScore = m.groupValues[2].toIntOrNull()
                    }
                }

                labelNorm == "clock" || labelNorm == "زمان" || labelNorm == "ساعت" ||
                    labelNorm == "وقت بازی" || labelNorm == "time" ||
                    labelNorm.contains("time elapsed") || labelNorm.contains("زمان سپری") -> {
                    val elapsedLabeled = labelNorm.contains("time elapsed") || labelNorm.contains("زمان سپری")
                    if (sourceClock == null) {
                        val parsedClock = PersianTextNormalizer.parseSpacedClockMinuteSecond(valueTrimmed)
                        if (parsedClock != null) {
                            if (elapsedLabeled) isElapsedClock = true
                            matchMinute = parsedClock.first
                            matchSecond = parsedClock.second
                            sourceClock = "${parsedClock.first.toString().padStart(2, '0')}:${parsedClock.second.toString().padStart(2, '0')}"
                        }
                    }
                    // Collapsed 1xBet header can carry quarter info in the label part: "کوارتر 1ام, (8-9). زمان سپری شده"
                    if (quarter == QuarterSegment.UNKNOWN) {
                        val qFromLabel = detectQuarter(pair.label, rules)
                        if (qFromLabel.isConcreteQuarter()) quarter = qFromLabel
                    }
                }

                labelNorm == "quarter" || labelNorm.contains("کوارتر") || labelNorm.contains("ربع") ||
                    labelNorm.contains("quarter") || labelNorm.contains("period") -> {
                    val q = detectQuarter(valueTrimmed, rules)
                    // Only treat a LabeledPair as an explicit per-quarter score when it is an inline colon pair
                    // (e.g. "کوارتر ۱: 22-18" or "Q1 Score: 22-18") and not a spatial pairing with a clock (21:29).
                    val labelQuarter = detectQuarter(pair.label, rules)
                    val qScoreMatch = scoreRegex.find(valueNorm)
                    val explicitScoreLabel = labelNorm.contains("امتیاز") || labelNorm.contains("score") || labelNorm.contains("نتیجه")
                    val looksLikeClockValue = valueNorm.contains(':') && !explicitScoreLabel
                    if (pair.relationType == LabelValueExtractor.RELATION_INLINE_COLON &&
                        labelQuarter.isConcreteQuarter() &&
                        qScoreMatch != null &&
                        !looksLikeClockValue
                    ) {
                        val hq = qScoreMatch.groupValues[1].toIntOrNull()
                        val aq = qScoreMatch.groupValues[2].toIntOrNull()
                        if (hq != null && aq != null) {
                            explicitQuarterScores[labelQuarter] = hq to aq
                        }
                    } else if (!labelQuarter.isConcreteQuarter() && q.isConcreteQuarter() && quarter == QuarterSegment.UNKNOWN) {
                        quarter = q
                    }
                }

                labelNorm == "status" || labelNorm == "وضعیت" || labelNorm == "وضعیت مسابقه" -> {
                    val detected = detectStatus(valueTrimmed, rules)
                    if (detected != MatchStatus.UNKNOWN) status = detected
                }

                labelNorm == "date" || labelNorm == "تاریخ" || labelNorm == "تاریخ مسابقه" -> {
                    if (sourceDate == null) sourceDate = valueTrimmed
                }

                labelNorm == "title" || labelNorm == "عنوان" || labelNorm == "لیگ" ||
                    labelNorm == "مسابقه" || labelNorm == "رقابت" || labelNorm == "league" -> {
                    if (title == null) title = valueTrimmed
                }

                labelNorm == "source_match_id" || labelNorm == "شناسه مسابقه" -> {
                    if (sourceMatchId == null) sourceMatchId = valueTrimmed
                }
            }
        }

        // Pass 2: Fallback team/score/quarter/status/clock/date scanning from raw lines
        val clockLineIndices = mutableSetOf<Int>()
        for ((idx, line) in lines.withIndex()) {
            val lowerLine = PersianTextNormalizer.normalizePersianChars(line).lowercase().trim()
            val elapsedIdx = lowerLine.indexOf("time elapsed").takeIf { it >= 0 }
                ?: lowerLine.indexOf("زمان سپری").takeIf { it >= 0 }
            if (elapsedIdx != null) {
                val afterKeyword = lowerLine.substring(elapsedIdx)
                val inlineClock = PersianTextNormalizer.parseSpacedClockMinuteSecond(afterKeyword)
                if (inlineClock != null) {
                    if (!quarterBreakdownParenRegex.containsMatchIn(PersianTextNormalizer.normalizeForNumericParsing(line))) {
                        clockLineIndices.add(idx)
                    }
                    if (sourceClock == null) {
                        isElapsedClock = true
                        matchMinute = inlineClock.first
                        matchSecond = inlineClock.second
                        sourceClock = "${inlineClock.first.toString().padStart(2, '0')}:${inlineClock.second.toString().padStart(2, '0')}"
                    }
                } else if (idx + 1 < lines.size) {
                    val parsedClock = PersianTextNormalizer.parseSpacedClockMinuteSecond(lines[idx + 1])
                    if (parsedClock != null) {
                        clockLineIndices.add(idx)
                        clockLineIndices.add(idx + 1)
                        if (sourceClock == null) {
                            isElapsedClock = true
                            matchMinute = parsedClock.first
                            matchSecond = parsedClock.second
                            sourceClock = "${parsedClock.first.toString().padStart(2, '0')}:${parsedClock.second.toString().padStart(2, '0')}"
                        }
                    } else if (idx + 3 < lines.size) {
                        // 1xBet split 3-node clock: "06", ":", "00" immediately after "زمان سپری شده:"
                        val minStr = PersianTextNormalizer.normalizeForNumericParsing(lines[idx + 1]).trim()
                        val sepStr = lines[idx + 2].trim()
                        val secStr = PersianTextNormalizer.normalizeForNumericParsing(lines[idx + 3]).trim()
                        if (sepStr == ":" && Regex("""^\d{1,2}$""").matches(minStr) && Regex("""^\d{2}$""").matches(secStr)) {
                            val min = minStr.toIntOrNull()
                            val sec = secStr.toIntOrNull()
                            if (min != null && sec != null && min in 0..99 && sec in 0..59) {
                                clockLineIndices.add(idx)
                                clockLineIndices.add(idx + 1)
                                clockLineIndices.add(idx + 2)
                                clockLineIndices.add(idx + 3)
                                if (sourceClock == null) {
                                    isElapsedClock = true
                                    matchMinute = min
                                    matchSecond = sec
                                    sourceClock = "${min.toString().padStart(2, '0')}:${sec.toString().padStart(2, '0')}"
                                }
                            }
                        }
                    }
                }
            }
        }

        var parsedParenQuarterBreakdown = false
        for ((idx, line) in lines.withIndex()) {
            val normLine = PersianTextNormalizer.normalizeForNumericParsing(line)

            // Parse ONLY the primary match's parenthesized quarter breakdown:
            // "Including Overtime, 3rd quarter, (28-18, 24-18, 16-15)"
            // Require either >= 2 comma-separated pairs OR scoreboard context keywords so market options
            // like "Winning Margin (1-5)" or secondary embedded cards never corrupt explicitQuarterScores.
            if (!parsedParenQuarterBreakdown && !isXbetSelectionToken(line.trim()) && detectMarketSectionHeader(line.trim()) == null) {
                quarterBreakdownParenRegex.find(normLine)?.let { pm ->
                    val quarterPairs = pm.groupValues[1].split(',')
                    val lowerNorm = normLine.lowercase()
                    val hasScoreboardContext = lowerNorm.contains("quarter") ||
                        lowerNorm.contains("کوارتر") ||
                        lowerNorm.contains("ربع") ||
                        lowerNorm.contains("overtime") ||
                        lowerNorm.contains("وقت اضافه") ||
                        lowerNorm.contains("time elapsed") ||
                        lowerNorm.contains("زمان سپری")
                    if (quarterPairs.size >= 2 || hasScoreboardContext) {
                        val orderedQuarters = listOf(QuarterSegment.Q1, QuarterSegment.Q2, QuarterSegment.Q3, QuarterSegment.Q4)
                        quarterPairs.take(4).forEachIndexed { qIdx, token ->
                            scoreRegex.find(token.trim())?.let { sm ->
                                val hq = sm.groupValues[1].toIntOrNull()
                                val aq = sm.groupValues[2].toIntOrNull()
                                if (hq != null && aq != null) {
                                    explicitQuarterScores[orderedQuarters[qIdx]] = hq to aq
                                }
                            }
                        }
                        if (explicitQuarterScores.isNotEmpty()) {
                            parsedParenQuarterBreakdown = true
                        }
                    }
                }
            }

            if (homeTeam == null || awayTeam == null) {
                scoreboardInlineRegex.matchEntire(normLine.trim())?.let { match ->
                    // Recover display text from original line using same regex on digit-normalized copy
                    val origMatch = scoreboardInlineRegex.matchEntire(PersianTextNormalizer.normalizeDigits(line).trim())
                    if (origMatch != null) {
                        homeTeam = cleanTeamName(origMatch.groupValues[1])
                        if (homeScore == null) homeScore = origMatch.groupValues[2].toIntOrNull()
                        if (awayScore == null) awayScore = origMatch.groupValues[3].toIntOrNull()
                        awayTeam = cleanTeamName(origMatch.groupValues[4])
                    } else {
                        homeTeam = cleanTeamName(match.groupValues[1])
                        if (homeScore == null) homeScore = match.groupValues[2].toIntOrNull()
                        if (awayScore == null) awayScore = match.groupValues[3].toIntOrNull()
                        awayTeam = cleanTeamName(match.groupValues[4])
                    }
                }
            }

            if (homeTeam == null || awayTeam == null) {
                vsMatchRegex.matchEntire(line.trim())?.let { m ->
                    val left = cleanTeamName(m.groupValues[1])
                    val right = cleanTeamName(m.groupValues[2])
                    if (left.isNotEmpty() && right.isNotEmpty() &&
                        !isPureNumeric(left) && !isPureNumeric(right)
                    ) {
                        if (homeTeam == null) homeTeam = left
                        if (awayTeam == null) awayTeam = right
                    }
                }
            }

            // Explicit per-quarter score line (e.g. "Q1 Score: 22-18" or "امتیاز کوارتر ۱: ۲۲ - ۱۸")
            val lineQuarter = detectQuarter(line, rules)
            if (lineQuarter.isConcreteQuarter()) {
                val lowerNorm = PersianTextNormalizer.normalizePersianChars(line).lowercase()
                val looksLikeQuarterOnlyScore =
                    lowerNorm.contains("امتیاز کوارتر") ||
                        lowerNorm.contains("quarter score") ||
                        Regex("""^(?:q[1-4]|کوارتر\s*[1-4]|ربع\s*(?:اول|دوم|سوم|چهارم))\s*[:：]\s*\d{1,3}\s*[-:–]\s*\d{1,3}$""")
                            .matches(lowerNorm.trim())
                if (looksLikeQuarterOnlyScore) {
                    scoreRegex.find(normLine)?.let { sm ->
                        val hq = sm.groupValues[1].toIntOrNull()
                        val aq = sm.groupValues[2].toIntOrNull()
                        if (hq != null && aq != null) {
                            explicitQuarterScores.putIfAbsent(lineQuarter, hq to aq)
                        }
                    }
                } else if (quarter == QuarterSegment.UNKNOWN) {
                    // Do NOT let a horizontal market tab ("2nd quarter", "3rd quarter") or inline market section
                    // header ("2nd quarter" right above "Handicap" or next to "Overtime" / filter chips) hijack
                    // the match's real playing quarter, while still accepting standalone quarter badges like "کوارتر ۴"
                    // next to score/clock fields.
                    val isStandaloneShortTab = detectStandaloneQuarterSectionHeader(line.trim(), rules) != null
                    val prevNorm = if (idx > 0) PersianTextNormalizer.normalizePersianChars(lines[idx - 1]).lowercase().trim() else null
                    val nextNorm = if (idx + 1 < lines.size) PersianTextNormalizer.normalizePersianChars(lines[idx + 1]).lowercase().trim() else null
                    val adjacentToQuarterOrMarket = isStandaloneShortTab && (
                        (idx > 0 && (
                            detectStandaloneQuarterSectionHeader(lines[idx - 1].trim(), rules) != null ||
                                (prevNorm != null && prevNorm in filterChipTokens)
                            )) ||
                            (idx + 1 < lines.size && (
                                detectStandaloneQuarterSectionHeader(lines[idx + 1].trim(), rules) != null ||
                                    detectMarketSectionHeader(lines[idx + 1].trim()) != null ||
                                    (nextNorm != null && nextNorm in filterChipTokens)
                                ))
                        )
                    if (!adjacentToQuarterOrMarket) {
                        quarter = lineQuarter
                    }
                }
            }

            val detectedStatus = detectStatus(line, rules)
            if (detectedStatus == MatchStatus.FINISHED || (status == MatchStatus.UNKNOWN && detectedStatus != MatchStatus.UNKNOWN)) {
                status = detectedStatus
            }

            if (sourceClock == null && idx !in clockLineIndices && !isPlayByPlayEventLine(line, rules)) {
                val parsedClock = PersianTextNormalizer.parseClockMinuteSecond(line)
                if (parsedClock != null) {
                    matchMinute = parsedClock.first
                    matchSecond = parsedClock.second
                    sourceClock = "${parsedClock.first.toString().padStart(2, '0')}:${parsedClock.second.toString().padStart(2, '0')}"
                }
            }

            if (sourceDate == null) {
                dateRegex.find(normLine)?.let { dm ->
                    sourceDate = line.substring(dm.range.first, dm.range.last + 1).trim()
                }
            }
        }

        // 1xBet-style header fallback: detect standalone score ("68 : 51") and flanking team names when no explicit labels exist
        if (homeScore == null || awayScore == null || homeTeam == null || awayTeam == null) {
            var scoreLineIdx = -1
            for ((idx, line) in lines.withIndex()) {
                if (idx in clockLineIndices || isPlayByPlayEventLine(line, rules)) continue
                val normLine = PersianTextNormalizer.normalizeForNumericParsing(line).trim()
                if (dateRegex.matches(normLine)) continue
                if (sourceClock != null && normLine.replace(" ", "") == sourceClock.replace(" ", "")) continue
                if (detectQuarter(line, rules).isConcreteQuarter() && explicitQuarterScores.containsKey(detectQuarter(line, rules))) {
                    continue
                }
                val match = Regex("""^(\d{1,3})\s*[-:–]\s*(\d{1,3})$""").matchEntire(normLine)
                if (match != null) {
                    if (homeScore == null) homeScore = match.groupValues[1].toIntOrNull()
                    if (awayScore == null) awayScore = match.groupValues[2].toIntOrNull()
                    scoreLineIdx = idx
                    break
                }
            }
            var scoreSpanEnd = scoreLineIdx

            // Split scoreboard (Compose/WebView renders "68" ":" "51" or "68" "51" as separate nodes)
            if (scoreLineIdx < 0) {
                val split = findSplitScoreboard(lines, clockLineIndices, rules, oddsRegex)
                if (split != null) {
                    if (homeScore == null) homeScore = split.home
                    if (awayScore == null) awayScore = split.away
                    scoreLineIdx = split.startIdx
                    scoreSpanEnd = split.endIdx
                }
            }

            if ((homeTeam == null || awayTeam == null) && scoreLineIdx >= 0) {
                val before = ((scoreLineIdx - 1) downTo (scoreLineIdx - 5).coerceAtLeast(0))
                    .filter { it !in clockLineIndices }
                    .map { lines[it].trim() }
                    .firstOrNull { isLikelyStandaloneTeamName(it, rules, oddsRegex) }
                val after = ((scoreSpanEnd + 1)..(scoreSpanEnd + 7).coerceAtMost(lines.lastIndex))
                    .filter { it !in clockLineIndices }
                    .map { lines[it].trim() }
                    .filter { isLikelyStandaloneTeamName(it, rules, oddsRegex) }

                if (before != null && after.isNotEmpty()) {
                    if (homeTeam == null) homeTeam = cleanTeamName(before)
                    if (awayTeam == null) awayTeam = cleanTeamName(after.first())
                } else if (after.size >= 2) {
                    // Both names listed after the score (e.g. score header first, names below)
                    if (homeTeam == null) homeTeam = cleanTeamName(after[0])
                    if (awayTeam == null) awayTeam = cleanTeamName(after[1])
                }
            }
        }

        // Title-style "Team A - Team B" / "Team A — Team B" fallback (common on 1xBet mobile web)
        if (homeTeam == null || awayTeam == null) {
            for (line in lines) {
                val m = dashTeamsRegex.matchEntire(line.trim()) ?: continue
                val left = m.groupValues[1].trim()
                val right = m.groupValues[2].trim()
                if (isLikelyStandaloneTeamName(left, rules, oddsRegex) &&
                    isLikelyStandaloneTeamName(right, rules, oddsRegex)
                ) {
                    if (homeTeam == null) homeTeam = cleanTeamName(left)
                    if (awayTeam == null) awayTeam = cleanTeamName(right)
                    break
                }
            }
        }

        // Title fallback: first non-team, non-numeric header line if no explicit title pair existed
        if (title == null) {
            title = lines.firstOrNull { line ->
                val trimmed = line.trim()
                val lowerNorm = PersianTextNormalizer.normalizePersianChars(trimmed).lowercase()
                trimmed.length in 4..80 &&
                    trimmed != homeTeam &&
                    trimmed != awayTeam &&
                    !trimmed.contains(homeTeam ?: "\u0000") &&
                    !trimmed.contains(awayTeam ?: "\u0000") &&
                    lowerNorm !in webChromeNavTokens &&
                    !looksLikeBareUrl(lowerNorm) &&
                    !isPureNumeric(PersianTextNormalizer.normalizeForNumericParsing(trimmed)) &&
                    detectQuarter(trimmed, rules) == QuarterSegment.UNKNOWN &&
                    detectStatus(trimmed, rules) == MatchStatus.UNKNOWN &&
                    labelValueExtractor.parseInlinePair(trimmed) == null &&
                    !isOddsLine(trimmed, rules, oddsRegex)
            }
        }

        // Cross-check / recover total score from contiguous visible quarter breakdown (Q1..Qk)
        // when the main scoreboard scrolled off-screen or a smaller number was misread as total score.
        if (explicitQuarterScores.isNotEmpty() && explicitQuarterScores.containsKey(QuarterSegment.Q1)) {
            val orderedConcrete = listOf(QuarterSegment.Q1, QuarterSegment.Q2, QuarterSegment.Q3, QuarterSegment.Q4)
            var contiguousSumH = 0
            var contiguousSumA = 0
            var contiguousCount = 0
            for (q in orderedConcrete) {
                val pair = explicitQuarterScores[q] ?: break
                contiguousSumH += pair.first
                contiguousSumA += pair.second
                contiguousCount++
            }
            if (contiguousCount == explicitQuarterScores.size && contiguousCount > 0) {
                if (homeScore == null || awayScore == null) {
                    homeScore = contiguousSumH
                    awayScore = contiguousSumA
                } else if (homeScore!! < contiguousSumH - 4 || awayScore!! < contiguousSumA - 4) {
                    // Main total score can never be drastically smaller than the sum of visible quarters
                    homeScore = contiguousSumH
                    awayScore = contiguousSumA
                }
            }
        }

        // Detect active market/quarter tab from selected UI node (e.g. 1xBet "3rd quarter" / "4th quarter" sub-tab)
        val activeMarketQuarter = detectSelectedMarketQuarterTab(snapshot.copy(rootNode = effectiveRoot), rules)

        // Authoritative 12-minute basketball/cyber-league elapsed clock quarter rule:
        // 00:00..12:00 -> Q1, 12:01..24:00 -> Q2, 24:01..36:00 -> Q3, 36:01..48:00+ -> Q4.
        // Any match clock > 12:00 in 12-minute quarters is guaranteed cumulative elapsed time even if
        // the "time elapsed" label scrolled out of view in a collapsed header.
        val effectiveElapsedClock = isElapsedClock || (matchMinute != null && matchMinute!! > 12)
        if (effectiveElapsedClock && matchMinute != null) {
            val clockQuarter = inferQuarterFromElapsedClock(matchMinute!!, matchSecond ?: 0)
            if (clockQuarter.isConcreteQuarter()) {
                quarter = clockQuarter
            }
        } else if (quarter == QuarterSegment.UNKNOWN && matchMinute != null) {
            quarter = inferQuarterFromElapsedClock(matchMinute!!, matchSecond ?: 0)
        } else if (quarter == QuarterSegment.UNKNOWN && explicitQuarterScores.isNotEmpty()) {
            quarter = explicitQuarterScores.keys.last()
        }

        // If the scoreboard breakdown "(q1, q2, ...)" already reports a higher concrete quarter
        // (e.g., clock at 24:00 while Q3 has already begun "(29-30, 28-31, 0-1)", or 4 pairs in Q4),
        // the match has definitely reached at least that quarter.
        val highestExplicitQuarter = explicitQuarterScores.keys
            .filter { it.isConcreteQuarter() }
            .maxByOrNull { concreteQuarterRank(it) }
        if (highestExplicitQuarter != null && concreteQuarterRank(highestExplicitQuarter) > concreteQuarterRank(quarter)) {
            quarter = highestExplicitQuarter
        }

        // Never allow a stale past-quarter tab selection (e.g. "2nd quarter" left over when "4th quarter" closes at 46:19)
        // to attribute live Q4 odds back into a finished quarter. Future quarter tabs (e.g. Q4 while in Q3) remain allowed.
        val effectiveActiveMarketQuarter = if (
            activeMarketQuarter != null &&
            activeMarketQuarter.isConcreteQuarter() &&
            quarter.isConcreteQuarter() &&
            concreteQuarterRank(activeMarketQuarter) < concreteQuarterRank(quarter)
        ) {
            QuarterSegment.OVERALL
        } else {
            activeMarketQuarter
        }

        // Extract odds entries from LabeledPairs and raw lines, scoped to effectiveActiveMarketQuarter if a tab is selected
        val oddsQuarter = effectiveActiveMarketQuarter ?: quarter
        val (oddsEntries, visibleMarketHeaders) = extractOddsEntries(
            labeledPairs = labeledPairs,
            lines = lines,
            rules = rules,
            oddsRegex = oddsRegex,
            activeQuarter = oddsQuarter,
            matchPlayingQuarter = quarter,
            hasExplicitSelectedQuarterTab = effectiveActiveMarketQuarter != null,
            homeTeam = homeTeam,
            awayTeam = awayTeam
        )

        // Extract explicit play-by-play scoring event lines (if present)
        val explicitScoringLines = extractExplicitScoringLines(
            lines = lines,
            rules = rules,
            scoreRegex = scoreRegex,
            activeQuarter = quarter,
            homeTeam = homeTeam,
            awayTeam = awayTeam
        )

        return ParsedScreenResult(
            packageName = snapshot.packageName,
            homeTeamName = homeTeam,
            awayTeamName = awayTeam,
            title = title,
            sourceMatchId = sourceMatchId,
            homeScore = homeScore,
            awayScore = awayScore,
            quarter = quarter,
            activeMarketQuarter = effectiveActiveMarketQuarter,
            status = status,
            sourceReportedDate = sourceDate,
            sourceReportedClock = sourceClock,
            isElapsedClock = effectiveElapsedClock,
            matchMinute = matchMinute,
            matchSecond = matchSecond,
            explicitQuarterScores = explicitQuarterScores,
            explicitScoringLines = explicitScoringLines,
            oddsEntries = oddsEntries,
            visibleMarketHeaders = visibleMarketHeaders,
            labeledPairs = labeledPairs,
            extractedNumbers = extractedNumbers,
            rawText = rawText
        )
    }

    private fun extractOddsEntries(
        labeledPairs: List<LabeledPair>,
        lines: List<String>,
        rules: ParserRuleConfig,
        oddsRegex: Regex,
        activeQuarter: QuarterSegment,
        matchPlayingQuarter: QuarterSegment,
        hasExplicitSelectedQuarterTab: Boolean,
        homeTeam: String?,
        awayTeam: String?
    ): Pair<List<ParsedOddsEntry>, Set<String>> {
        val entries = linkedMapOf<String, ParsedOddsEntry>()
        val visibleHeaders = linkedSetOf<String>()
        val targetQuarter = if (activeQuarter.isConcreteQuarter()) activeQuarter else QuarterSegment.OVERALL

        val homeTeamKey = homeTeam?.let { PersianTextNormalizer.canonicalTeamKey(it) }?.takeIf { it.isNotEmpty() }
        val awayTeamKey = awayTeam?.let { PersianTextNormalizer.canonicalTeamKey(it) }?.takeIf { it.isNotEmpty() }

        for (pair in labeledPairs) {
            val rawLabelTrim = pair.label.trim()
            val rawValueTrim = pair.value.trim()
            if (detectMarketSectionHeader(rawLabelTrim) != null ||
                isXbetSelectionToken(rawLabelTrim) ||
                isStructuredSelectionWithoutBare12(rawValueTrim) ||
                extractCombinedXbetSelectionAndOdds(rawLabelTrim) != null ||
                extractCombinedXbetSelectionAndOdds(rawValueTrim) != null
            ) {
                continue
            }
            val labelNorm = PersianTextNormalizer.normalizePersianChars(pair.label).lowercase()
            val labelTeamKey = PersianTextNormalizer.canonicalTeamKey(pair.label)
            val valueNorm = PersianTextNormalizer.normalizeForNumericParsing(pair.value)
            val oddsMatch = oddsRegex.find(valueNorm) ?: continue
            val numeric = oddsMatch.value.toDoubleOrNull()
            if (numeric == null || numeric < MIN_VALID_ODDS || numeric > MAX_VALID_ODDS) continue

            val isOddsTagged = labelNorm.startsWith("odds:") ||
                rules.oddsMarketKeywords.any { kw ->
                    labelNorm.contains(PersianTextNormalizer.normalizePersianChars(kw).lowercase())
                } ||
                labelNorm.contains("برد میزبان") ||
                labelNorm.contains("برد میهمان") ||
                labelNorm.contains("home win") ||
                labelNorm.contains("away win") ||
                (homeTeamKey != null && labelTeamKey.contains(homeTeamKey)) ||
                (awayTeamKey != null && labelTeamKey.contains(awayTeamKey))

            if (!isOddsTagged) continue

            val (marketName, selectionName) = inferMarketAndSelection(pair.label, homeTeam, awayTeam)
            val rawOddsToken = extractRawOddsSubstring(pair.value, oddsMatch.range)
            val dedupKey = "${marketName.lowercase()}::${selectionName.lowercase()}::${targetQuarter.name}"
            entries.putIfAbsent(
                dedupKey,
                ParsedOddsEntry(
                    marketName = marketName,
                    selectionName = selectionName,
                    oddsValueRaw = rawOddsToken,
                    oddsValueNumeric = numeric,
                    quarter = targetQuarter
                )
            )
            visibleHeaders.add(marketName)
        }

        // Also inspect lines formatted like "ضریب برنده | میزبان: ۱.۸۵" or "Moneyline Home 1.85"
        for (line in lines) {
            val trimmedLine = line.trim()
            if (isXbetSelectionToken(trimmedLine) ||
                extractCombinedXbetSelectionAndOdds(trimmedLine) != null
            ) {
                continue
            }
            val lineNorm = PersianTextNormalizer.normalizeForNumericParsing(line)
            // Never treat a line/spread number inside parentheses like "(196.5)" or "(-4.5)" as an odds value
            val lineWithoutParens = lineNorm.replace(Regex("""\([^)]*\)"""), { " ".repeat(it.value.length) })
            if (!isOddsLine(lineWithoutParens, rules, oddsRegex)) continue
            val oddsMatch = oddsRegex.find(lineWithoutParens) ?: continue
            val numeric = oddsMatch.value.toDoubleOrNull() ?: continue
            if (numeric < MIN_VALID_ODDS || numeric > MAX_VALID_ODDS) continue

            val labelPart = line.substring(0, oddsMatch.range.first).trim().trimEnd(':', '：', '-', '|', '–')
            if (labelPart.isBlank()) continue
            val (marketName, selectionName) = inferMarketAndSelection(labelPart, homeTeam, awayTeam)
            val rawOddsToken = extractRawOddsSubstring(line, oddsMatch.range)
            val dedupKey = "${marketName.lowercase()}::${selectionName.lowercase()}::${targetQuarter.name}"
            entries.putIfAbsent(
                dedupKey,
                ParsedOddsEntry(
                    marketName = marketName,
                    selectionName = selectionName,
                    oddsValueRaw = rawOddsToken,
                    oddsValueNumeric = numeric,
                    quarter = targetQuarter
                )
            )
            visibleHeaders.add(marketName)
        }

        // 1xBet-style section-based odds extraction: Market Header ("Handicap", "هندیکپ", "مجموع", ...) followed by Selection + Odds lines
        var currentSectionMarket: String? = null
        var currentSectionQuarter: QuarterSegment = targetQuarter
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()

            // In market-filter views (where no quarter tab is selected), 1xBet prints inline quarter headers
            // ("شا مل وقت اضافه", "کوارتر 1ام", ...) directly before a market section header (and NOT right after another quarter tab).
            if (!hasExplicitSelectedQuarterTab && i + 1 < lines.size && detectMarketSectionHeader(lines[i + 1].trim()) != null) {
                val prevIsQuarterTab = i > 0 && detectStandaloneQuarterSectionHeader(lines[i - 1].trim(), rules) != null
                if (!prevIsQuarterTab) {
                    val inlineSectionQuarter = detectStandaloneQuarterSectionHeader(line, rules)
                    if (inlineSectionQuarter != null) {
                        // Never allow a leftover past-quarter tab (e.g., "2nd quarter" remaining above "Handicap"
                        // after Q3/Q4 tabs disappear at 46:19) to re-route live odds into an already-closed quarter.
                        val isStalePastQuarter = inlineSectionQuarter.isConcreteQuarter() &&
                            matchPlayingQuarter.isConcreteQuarter() &&
                            concreteQuarterRank(inlineSectionQuarter) < concreteQuarterRank(matchPlayingQuarter)
                        currentSectionQuarter = if (isStalePastQuarter) QuarterSegment.OVERALL else inlineSectionQuarter
                        i += 1
                        continue
                    }
                }
            }

            val detectedHeader = detectMarketSectionHeader(line)
            if (detectedHeader != null) {
                if (!isPartOfFilterChipBar(lines, i)) {
                    currentSectionMarket = detectedHeader
                    visibleHeaders.add(detectedHeader)
                }
                i += 1
                continue
            }

            // Single-node combined button in mobile Chrome WebView (e.g. "1 (-8.5) 2.93", "Over (45.5) 1.85", "W1\n1.29")
            val combined = extractCombinedXbetSelectionAndOdds(line)
            if (combined != null) {
                val (selPart, oddsRaw, numeric) = combined
                val effectiveMarket = resolveMarketForSelection(selPart, currentSectionMarket)
                if (effectiveMarket != null) {
                    val dedupKey = "${effectiveMarket.lowercase()}::${selPart.lowercase()}::${currentSectionQuarter.name}"
                    entries.putIfAbsent(
                        dedupKey,
                        ParsedOddsEntry(
                            marketName = effectiveMarket,
                            selectionName = selPart,
                            oddsValueRaw = oddsRaw,
                            oddsValueNumeric = numeric,
                            quarter = currentSectionQuarter
                        )
                    )
                    i += 1
                    continue
                }
            }

            if (i + 1 < lines.size) {
                val nextLine = lines[i + 1].trim()
                val nextNorm = PersianTextNormalizer.normalizeForNumericParsing(nextLine).trim()
                val isXbetSelection = isXbetSelectionToken(line)
                if (isXbetSelection && standaloneOddsNumberRegex.matches(nextNorm)) {
                    val numeric = nextNorm.toDoubleOrNull()
                    if (numeric != null && numeric in MIN_VALID_ODDS..MAX_VALID_ODDS) {
                        val effectiveMarket = resolveMarketForSelection(line, currentSectionMarket)
                        if (effectiveMarket != null) {
                            val dedupKey = "${effectiveMarket.lowercase()}::${line.lowercase()}::${currentSectionQuarter.name}"
                            entries.putIfAbsent(
                                dedupKey,
                                ParsedOddsEntry(
                                    marketName = effectiveMarket,
                                    selectionName = line,
                                    oddsValueRaw = nextLine,
                                    oddsValueNumeric = numeric,
                                    quarter = currentSectionQuarter
                                )
                            )
                            i += 2
                            continue
                        }
                    }
                }
            }
            i += 1
        }

        return entries.values.toList() to visibleHeaders
    }

    private fun isPartOfFilterChipBar(lines: List<String>, index: Int): Boolean {
        val prevWindow = ((index - 5).coerceAtLeast(0) until index)
            .map { PersianTextNormalizer.normalizePersianChars(lines[it]).lowercase().trim() }
        val nextLine = lines.getOrNull(index + 1)
            ?.let { PersianTextNormalizer.normalizePersianChars(it).lowercase().trim() }
        val prevHasAnchorChip = prevWindow.any {
            it == "همه بازارها" || it == "بازیکنان" || it == "محبوب ها" || it == "محبوب‌ها" ||
                it == "all markets" || it == "popular"
        }
        val nextIsChipOrQuarterTab = nextLine != null && (
            nextLine in filterChipTokens ||
                nextLine == "شا مل وقت اضافه" || nextLine == "شامل وقت اضافه" ||
                nextLine == "including overtime" || nextLine == "regular time" ||
                nextLine.startsWith("کوارتر ")
            )
        return (prevHasAnchorChip && nextIsChipOrQuarterTab) ||
            (nextLine != null && nextLine in setOf("نتیجه + مجموع", "بازارهای آسیایی", "هندیکپ", "مجموع", "handicap", "total") &&
                prevWindow.any { it in filterChipTokens })
    }

    private fun resolveMarketForSelection(selectionRaw: String, currentSectionMarket: String?): String? {
        val norm = PersianTextNormalizer.normalizeForNumericParsing(selectionRaw).trim()
        return when {
            persianHandicapSelectionRegex.matches(norm) -> "هندیکپ"
            xbetHandicapSelectionRegex.matches(norm) -> "Handicap"
            persianComboSelectionRegex.matches(norm) -> {
                when {
                    currentSectionMarket != null && currentSectionMarket.contains("نتیجه + مجموع") -> currentSectionMarket
                    norm.startsWith("برد تیم 1") -> "1، نتیجه + مجموع"
                    norm.startsWith("برد تیم 2") -> "2، نتیجه + مجموع"
                    else -> "نتیجه + مجموع"
                }
            }
            persianTotalSelectionRegex.matches(norm) -> {
                if (currentSectionMarket == "مجموع تیم 1" || currentSectionMarket == "مجموع تیم 2" || currentSectionMarket == "زوج و فرد") {
                    currentSectionMarket
                } else if (norm == "زوج" || norm == "فرد") {
                    "زوج و فرد"
                } else {
                    "مجموع"
                }
            }
            xbetTotalSelectionRegex.matches(norm) -> {
                if (currentSectionMarket == "Total 1" || currentSectionMarket == "Total 2" || currentSectionMarket == "Even/Odd") {
                    currentSectionMarket
                } else if (norm.equals("even", ignoreCase = true) || norm.equals("odd", ignoreCase = true)) {
                    "Even/Odd"
                } else {
                    "Total"
                }
            }
            persianDoubleChanceSelectionRegex.matches(norm) -> "دابل شانس"
            persianOutcomeSelectionRegex.matches(norm) -> {
                if (currentSectionMarket in setOf("تیم برنده", "نتیجه در زمان اصلی", "نتیجه")) {
                    currentSectionMarket
                } else {
                    "نتیجه"
                }
            }
            xbet1x2SelectionRegex.matches(norm) -> {
                if (currentSectionMarket in setOf("1X2", "1X2 In Regular Time", "Team Wins", "Double Chance")) {
                    currentSectionMarket
                } else if (norm.lowercase() in setOf("1x", "2x", "12")) {
                    "Double Chance"
                } else {
                    "1X2"
                }
            }
            else -> currentSectionMarket
        }
    }

    private fun isMultiMatchListScreen(lines: List<String>): Boolean {
        val hasSingleMatchIndicator = lines.any { line ->
            val norm = PersianTextNormalizer.normalizePersianChars(line).lowercase().trim()
            norm == "all markets" || norm == "همه بازارها" ||
                norm == "time elapsed:" || norm == "time elapsed" ||
                norm == "زمان سپری شده:" || norm == "زمان سپری شده"
        }
        if (hasSingleMatchIndicator) return false
        var breakdownCount = 0
        for (line in lines) {
            val normLine = PersianTextNormalizer.normalizeForNumericParsing(line)
            val m = quarterBreakdownParenRegex.find(normLine) ?: continue
            val pairs = m.groupValues[1].split(',')
            val lower = normLine.lowercase()
            if (pairs.size >= 2 || lower.contains("quarter") || lower.contains("کوارتر") || lower.contains("overtime")) {
                breakdownCount++
                if (breakdownCount >= 2) return true
            }
        }
        return false
    }

    private fun isClosedMarketsRecommendationBanner(normLower: String): Boolean =
        normLower == "similar events" || normLower == "live events" || normLower == "popular live" ||
            normLower == "recommended" || normLower == "other events" ||
            normLower == "رویدادهای مشابه" || normLower == "رویدادهای زنده" || normLower == "پیشنهادها" ||
            normLower.contains("شرط های در دسترسی ندارید") ||
            normLower.contains("شرط‌های در دسترسی ندارید") ||
            normLower.contains("شرط در دسترسی ندارید") ||
            normLower.contains("رویدادهای دیگری را انتخاب") ||
            normLower.contains("مورد علاقه شما باشند") ||
            normLower.contains("no bets available") ||
            normLower.contains("no available bets") ||
            normLower.contains("no betting options") ||
            normLower.contains("no markets available") ||
            normLower.contains("selected other events") ||
            normLower.contains("might interest you") ||
            normLower.contains("may interest you") ||
            normLower.contains("might be interested in") ||
            normLower.contains("other events for you")

    private fun isSportOrLeagueHeaderLine(normLower: String): Boolean =
        normLower.startsWith("basketball.") ||
            normLower.startsWith("football.") ||
            normLower.startsWith("volleyball.") ||
            normLower.startsWith("tennis.") ||
            normLower.startsWith("بسکتبال.") ||
            normLower.startsWith("فوتبال.") ||
            normLower.startsWith("nba 2k")

    private fun pruneEmbeddedSecondaryMatchTree(root: com.matchmonitor.core.extraction.model.UiNodeSnapshot): com.matchmonitor.core.extraction.model.UiNodeSnapshot {
        var seenTextCount = 0
        var seenPrimaryLeagueHeader = false
        var boundaryNodeIndex = -1
        var boundaryTopY: Int? = null

        fun scan(node: com.matchmonitor.core.extraction.model.UiNodeSnapshot) {
            if (boundaryNodeIndex >= 0 || node.isPassword) return
            val text = node.primaryDisplayText()
            if (text != null) {
                val idx = seenTextCount++
                val norm = PersianTextNormalizer.normalizePersianChars(text).lowercase().trim()
                if (idx >= 5 && isClosedMarketsRecommendationBanner(norm)) {
                    boundaryNodeIndex = idx
                    boundaryTopY = node.bounds?.top?.takeIf { it > 0 }
                    return
                }
                if (isSportOrLeagueHeaderLine(norm)) {
                    if (seenPrimaryLeagueHeader && idx >= 6) {
                        boundaryNodeIndex = idx
                        boundaryTopY = node.bounds?.top?.takeIf { it > 0 }
                        return
                    }
                    seenPrimaryLeagueHeader = true
                }
            }
            for (child in node.children) {
                scan(child)
                if (boundaryNodeIndex >= 0) return
            }
        }

        scan(root)
        if (boundaryNodeIndex < 0) return root

        var copyTextCount = 0
        fun prune(node: com.matchmonitor.core.extraction.model.UiNodeSnapshot): com.matchmonitor.core.extraction.model.UiNodeSnapshot? {
            if (node.isPassword) return null
            val text = node.primaryDisplayText()
            if (text != null) {
                val idx = copyTextCount++
                if (idx >= boundaryNodeIndex) return null
                val top = node.bounds?.top
                if (boundaryTopY != null && top != null && top >= boundaryTopY!!) return null
            }
            val prunedChildren = mutableListOf<com.matchmonitor.core.extraction.model.UiNodeSnapshot>()
            for (child in node.children) {
                if (copyTextCount >= boundaryNodeIndex) break
                val kept = prune(child)
                if (kept != null) prunedChildren.add(kept)
            }
            return if (text != null || prunedChildren.isNotEmpty()) {
                node.copy(children = prunedChildren)
            } else {
                null
            }
        }

        return prune(root) ?: root.copy(children = emptyList())
    }

    private fun truncateAtEmbeddedSecondaryMatch(lines: List<String>): List<String> {
        var seenPrimaryLeagueHeader = false
        for ((idx, line) in lines.withIndex()) {
            val norm = PersianTextNormalizer.normalizePersianChars(line).lowercase().trim()
            if (idx >= 5 && isClosedMarketsRecommendationBanner(norm)) {
                return lines.subList(0, idx)
            }
            if (isSportOrLeagueHeaderLine(norm)) {
                if (seenPrimaryLeagueHeader && idx >= 6) {
                    return lines.subList(0, idx)
                }
                seenPrimaryLeagueHeader = true
            }
        }
        return lines
    }

    private fun isBetSlipOrAuthPopup(lines: List<String>): Boolean =
        lines.any { line ->
            val norm = PersianTextNormalizer.normalizePersianChars(line).lowercase().trim()
            norm.contains("به برگه شرط بندی اضافه کنید") ||
                norm.contains("به برگه شرط‌بندی اضافه کنید") ||
                norm.contains("وارد شوید یا ثبت نام کنید") ||
                norm.contains("وارد شوید یا ثبت‌نام کنید") ||
                norm.contains("add to bet slip") ||
                norm.contains("place a bet") ||
                norm.contains("log in or register")
        }

    private fun isXbetSelectionToken(text: String): Boolean {
        val norm = PersianTextNormalizer.normalizeForNumericParsing(text).trim()
        return xbetHandicapSelectionRegex.matches(norm) ||
            persianHandicapSelectionRegex.matches(norm) ||
            persianComboSelectionRegex.matches(norm) ||
            xbet1x2SelectionRegex.matches(norm) ||
            persianDoubleChanceSelectionRegex.matches(norm) ||
            persianOutcomeSelectionRegex.matches(norm) ||
            xbetTotalSelectionRegex.matches(norm) ||
            persianTotalSelectionRegex.matches(norm)
    }

    private fun isStructuredSelectionWithoutBare12(text: String): Boolean {
        val norm = PersianTextNormalizer.normalizeForNumericParsing(text).trim()
        if (norm == "12") return false
        return isXbetSelectionToken(norm)
    }

    private fun extractCombinedXbetSelectionAndOdds(text: String): Triple<String, String, Double>? {
        val m = xbetCombinedSelectionOddsRegex.matchEntire(text.trim()) ?: return null
        val selPart = m.groupValues[1].trim()
        val oddsRaw = m.groupValues[2].trim()
        if (!isXbetSelectionToken(selPart)) return null
        val oddsNorm = PersianTextNormalizer.normalizeForNumericParsing(oddsRaw).trim()
        if (!standaloneOddsNumberRegex.matches(oddsNorm)) return null
        val numeric = oddsNorm.toDoubleOrNull() ?: return null
        if (numeric !in MIN_VALID_ODDS..MAX_VALID_ODDS) return null
        return Triple(selPart, oddsRaw, numeric)
    }

    private fun looksLikeBareUrl(lowerText: String): Boolean =
        lowerText.startsWith("http://") ||
            lowerText.startsWith("https://") ||
            lowerText.contains(".com/") ||
            lowerText.contains(".ir/") ||
            lowerText.contains("1xbet.") ||
            lowerText.contains("xbet.")

    private fun detectMarketSectionHeader(line: String): String? {
        if (isXbetSelectionToken(line)) return null
        val norm = PersianTextNormalizer.normalizePersianChars(line).lowercase().trim()
        return when {
            norm == "handicap" || norm.startsWith("handicap (") || norm.startsWith("handicap.") -> "Handicap"
            norm == "هندیکپ" || norm.startsWith("هندیکپ (") -> "هندیکپ"
            norm == "team wins" || norm == "winner" -> "Team Wins"
            norm == "1x2 in regular time" -> "1X2 In Regular Time"
            norm == "1x2" || norm.startsWith("1x2 (") || norm.startsWith("1x2.") -> "1X2"
            norm == "تیم برنده" -> "تیم برنده"
            norm == "نتیجه در زمان اصلی" -> "نتیجه در زمان اصلی"
            norm == "نتیجه" -> "نتیجه"
            norm == "دابل شانس" || norm == "شانس دو برابر" -> "دابل شانس"
            norm == "double chance" -> "Double Chance"
            norm == "total" || norm.startsWith("total (") || norm.startsWith("total.") -> "Total"
            norm == "مجموع" || norm == "مجموع امتیازات" || norm.startsWith("مجموع (") -> "مجموع"
            norm == "مجموع تیم 1" || norm == "مجموع انفرادی 1" || norm.startsWith("مجموع تیم 1 (") -> "مجموع تیم 1"
            norm == "مجموع تیم 2" || norm == "مجموع انفرادی 2" || norm.startsWith("مجموع تیم 2 (") -> "مجموع تیم 2"
            norm == "1، نتیجه + مجموع" || norm == "1, نتیجه + مجموع" -> "1، نتیجه + مجموع"
            norm == "2، نتیجه + مجموع" || norm == "2, نتیجه + مجموع" -> "2، نتیجه + مجموع"
            norm == "نتیجه + مجموع" -> "نتیجه + مجموع"
            norm == "total 1" || norm == "team 1 total" || norm == "individual total 1" ||
                norm.startsWith("individual total 1") || norm.startsWith("total 1 (") -> "Total 1"
            norm == "total 2" || norm == "team 2 total" || norm == "individual total 2" ||
                norm.startsWith("individual total 2") || norm.startsWith("total 2 (") -> "Total 2"
            norm == "even/odd" || norm == "total even/odd" || norm == "total even" -> "Even/Odd"
            norm == "زوج و فرد" -> "زوج و فرد"
            else -> null
        }
    }

    private fun isOverallMarketTabLabel(normLower: String): Boolean =
        normLower == "regular time" || normLower == "full time" || normLower == "including overtime" ||
            normLower == "overtime" || normLower == "1st half" || normLower == "2nd half" ||
            normLower == "کلی" || normLower == "شامل وقت اضافه" || normLower == "شا مل وقت اضافه" ||
            normLower == "وقت اضافه" || normLower == "نیمه اول" || normLower == "نیمه دوم" ||
            normLower == "1 نیمه" || normLower == "2 نیمه" || normLower == "نیمه 1" || normLower == "نیمه 2"

    private fun detectStandaloneQuarterSectionHeader(text: String, rules: ParserRuleConfig): QuarterSegment? {
        val norm = PersianTextNormalizer.normalizePersianChars(text).lowercase().trim()
        if (isOverallMarketTabLabel(norm)) {
            return QuarterSegment.OVERALL
        }
        val q = detectQuarter(text, rules)
        return if (q.isConcreteQuarter() && text.length <= 28) q else null
    }

    private fun detectSelectedMarketQuarterTab(
        snapshot: ScreenSnapshot,
        rules: ParserRuleConfig
    ): QuarterSegment? {
        for (node in snapshot.rootNode.flatten()) {
            if (!node.isSelected) continue
            val text = node.primaryDisplayText() ?: continue
            val q = detectQuarter(text, rules)
            if (q.isConcreteQuarter()) return q
            val norm = PersianTextNormalizer.normalizePersianChars(text).lowercase().trim()
            if (isOverallMarketTabLabel(norm)) {
                return QuarterSegment.OVERALL
            }
        }
        return null
    }

    private fun concreteQuarterRank(quarter: QuarterSegment): Int = when (quarter) {
        QuarterSegment.Q1 -> 1
        QuarterSegment.Q2 -> 2
        QuarterSegment.Q3 -> 3
        QuarterSegment.Q4 -> 4
        else -> 0
    }

    private fun inferQuarterFromElapsedClock(minute: Int, second: Int): QuarterSegment {
        val totalSeconds = minute * 60 + second
        return when {
            totalSeconds <= 12 * 60 -> QuarterSegment.Q1
            totalSeconds <= 24 * 60 -> QuarterSegment.Q2
            totalSeconds <= 36 * 60 -> QuarterSegment.Q3
            totalSeconds <= 48 * 60 -> QuarterSegment.Q4
            else -> QuarterSegment.Q4
        }
    }

    private data class SplitScore(val home: Int, val away: Int, val startIdx: Int, val endIdx: Int)

    private fun findSplitScoreboard(
        lines: List<String>,
        clockLineIndices: Set<Int>,
        rules: ParserRuleConfig,
        oddsRegex: Regex
    ): SplitScore? {
        fun intAt(i: Int): Int? {
            if (i !in lines.indices || i in clockLineIndices) return null
            val norm = PersianTextNormalizer.normalizeForNumericParsing(lines[i]).trim()
            return if (Regex("""^\d{1,3}$""").matches(norm)) norm.toIntOrNull()?.takeIf { it <= 300 } else null
        }
        fun isSep(i: Int): Boolean =
            i in lines.indices && lines[i].trim() in setOf(":", "-", "–", "—")
        fun teamAt(i: Int): Boolean =
            i in lines.indices && i !in clockLineIndices &&
                isLikelyStandaloneTeamName(lines[i].trim(), rules, oddsRegex)

        for (i in lines.indices) {
            val a = intAt(i) ?: continue
            // Pattern A: "68" ":" "51"
            if (isSep(i + 1)) {
                val b = intAt(i + 2)
                if (b != null) return SplitScore(a, b, i, i + 2)
            }
            // Pattern B: "68" "51" flanked by team names (guards against odds/counters)
            val b = intAt(i + 1) ?: continue
            val teamBefore = (1..3).any { teamAt(i - it) }
            val teamAfter = (2..4).any { teamAt(i + it) }
            if (teamBefore && teamAfter) return SplitScore(a, b, i, i + 1)
        }
        return null
    }

    private fun isLikelyStandaloneTeamName(
        candidate: String,
        rules: ParserRuleConfig,
        oddsRegex: Regex
    ): Boolean {
        if (candidate.length !in 2..56) return false
        val norm = PersianTextNormalizer.normalizeForNumericParsing(candidate).lowercase().trim()
        if (isPureNumeric(norm)) return false
        if (norm in webChromeNavTokens || looksLikeBareUrl(norm)) return false
        if (genericUiTokens.any { norm == it || norm.startsWith("$it ") }) return false
        if (isXbetSelectionToken(candidate.trim())) return false
        if (detectMarketSectionHeader(candidate) != null) return false
        if (norm.contains("including overtime") || norm.startsWith("time elapsed") ||
            norm.startsWith("all markets") || norm == "popular" || norm == "total" || norm == "handicap" ||
            norm == "1x2" || norm.startsWith("basketball.") || norm.startsWith("overtime") ||
            norm.startsWith("زمان سپری") || norm.contains("شامل وقت اضافه") || norm.contains("شا مل وقت اضافه") ||
            norm.startsWith("بسکتبال.") || norm.startsWith("فوتبال.") || norm.startsWith("والیبال.") ||
            norm.startsWith("تنیس.") || norm.startsWith("هاکی.") ||
            Regex("""^\d+[×x]\d+""").containsMatchIn(norm)
        ) {
            return false
        }
        if (detectQuarter(candidate, rules).isConcreteQuarter()) return false
        if (detectStatus(candidate, rules) != MatchStatus.UNKNOWN) return false
        if (labelValueExtractor.parseInlinePair(candidate) != null) return false
        if (isOddsLine(candidate, rules, oddsRegex)) return false
        return Regex("[A-Za-z\u0600-\u06FF]{2,}").containsMatchIn(candidate)
    }

    private fun extractRawOddsSubstring(original: String, normalizedMatchRange: IntRange): String {
        val digitNormalized = PersianTextNormalizer.normalizeDigits(original)
        val rawOddsRegex = Regex("""(?<!\d)\d{1,3}[.\u066B]\d{1,3}(?!\d)""")
        val found = rawOddsRegex.find(digitNormalized)
        return if (found != null && found.range.last < original.length) {
            original.substring(found.range.first, found.range.last + 1).trim()
        } else if (normalizedMatchRange.last < original.length) {
            original.substring(normalizedMatchRange.first, normalizedMatchRange.last + 1).trim()
        } else {
            original.trim()
        }
    }

    private fun inferMarketAndSelection(
        rawLabel: String,
        homeTeam: String?,
        awayTeam: String?
    ): Pair<String, String> {
        val cleaned = rawLabel.removePrefix("odds:").replace('_', ' ').trim()
        val norm = PersianTextNormalizer.normalizePersianChars(cleaned).lowercase()
        val teamSearchKey = PersianTextNormalizer.canonicalTeamKey(cleaned)
        val homeTeamKey = homeTeam?.let { PersianTextNormalizer.canonicalTeamKey(it) }?.takeIf { it.isNotEmpty() }
        val awayTeamKey = awayTeam?.let { PersianTextNormalizer.canonicalTeamKey(it) }?.takeIf { it.isNotEmpty() }

        val market = when {
            norm.contains("مجموع") || norm.contains("total") || norm.contains("over") || norm.contains("under") -> "مجموع امتیازات"
            norm.contains("هندیکپ") || norm.contains("handicap") || norm.contains("spread") -> "هندیکپ"
            else -> "برنده مسابقه"
        }

        val selection = when {
            norm.contains("|") -> cleaned.substringAfterLast("|").trim()
            norm.contains("میزبان") || norm.contains("home") ||
                (homeTeamKey != null && teamSearchKey.contains(homeTeamKey)) ->
                homeTeam ?: "میزبان"
            norm.contains("میهمان") || norm.contains("مهمان") || norm.contains("away") ||
                (awayTeamKey != null && teamSearchKey.contains(awayTeamKey)) ->
                awayTeam ?: "میهمان"
            norm.contains("over") || norm.contains("بالا") -> "بالاتر"
            norm.contains("under") || norm.contains("پایین") -> "پایین‌تر"
            else -> cleaned
        }

        return market to selection.ifBlank { cleaned }
    }

    private fun extractExplicitScoringLines(
        lines: List<String>,
        rules: ParserRuleConfig,
        scoreRegex: Regex,
        activeQuarter: QuarterSegment,
        homeTeam: String?,
        awayTeam: String?
    ): List<ParsedScoringLine> {
        val result = mutableListOf<ParsedScoringLine>()
        for (line in lines) {
            if (!isPlayByPlayEventLine(line, rules)) continue
            val normLine = PersianTextNormalizer.normalizeForNumericParsing(line)
            val lineQuarter = detectQuarter(line, rules).takeIf { it != QuarterSegment.UNKNOWN } ?: activeQuarter
            val clock = PersianTextNormalizer.parseClockMinuteSecond(line)
            val clockStr = clock?.let { "${it.first.toString().padStart(2, '0')}:${it.second.toString().padStart(2, '0')}" }

            val points = parseExplicitPoints(line)
            val scoreMatch = scoreRegex.find(normLine)
            val homeAfter = scoreMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            val awayAfter = scoreMatch?.groupValues?.getOrNull(2)?.toIntOrNull()

            val (teamSide, teamName) = resolveScoringTeam(line, homeTeam, awayTeam)
            if (teamSide != TeamSide.UNKNOWN || points != null) {
                result.add(
                    ParsedScoringLine(
                        quarter = lineQuarter,
                        teamName = teamName,
                        teamSide = teamSide,
                        pointsScored = points,
                        matchMinute = clock?.first,
                        matchSecond = clock?.second,
                        homeScoreAfter = homeAfter,
                        awayScoreAfter = awayAfter,
                        sourceReportedTime = clockStr,
                        rawSourceText = line.trim()
                    )
                )
            }
        }
        return result
    }

    private fun parseExplicitPoints(line: String): Int? {
        val norm = PersianTextNormalizer.normalizeForNumericParsing(line).lowercase()
        return when {
            norm.contains("سه امتیازی") || norm.contains("3pt") -> 3
            norm.contains("دو امتیازی") || norm.contains("2pt") -> 2
            norm.contains("آزاد") || norm.contains("1pt") || norm.contains("free throw") -> 1
            else -> {
                val m = explicitPointsRegex.find(norm)
                m?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toIntOrNull()
            }
        }
    }

    private fun resolveScoringTeam(
        line: String,
        homeTeam: String?,
        awayTeam: String?
    ): Pair<TeamSide, String> {
        val norm = PersianTextNormalizer.canonicalTeamKey(line)
        if (!homeTeam.isNullOrBlank() && norm.contains(PersianTextNormalizer.canonicalTeamKey(homeTeam))) {
            return TeamSide.HOME to homeTeam
        }
        if (!awayTeam.isNullOrBlank() && norm.contains(PersianTextNormalizer.canonicalTeamKey(awayTeam))) {
            return TeamSide.AWAY to awayTeam
        }
        if (norm.contains("میزبان") || norm.contains("home")) {
            return TeamSide.HOME to (homeTeam ?: "میزبان")
        }
        if (norm.contains("میهمان") || norm.contains("مهمان") || norm.contains("away")) {
            return TeamSide.AWAY to (awayTeam ?: "میهمان")
        }
        return TeamSide.UNKNOWN to "نامشخص"
    }

    private fun isPlayByPlayEventLine(line: String, rules: ParserRuleConfig): Boolean {
        val norm = PersianTextNormalizer.normalizePersianChars(line).lowercase()
        // Must contain a scoring event keyword and not be a simple summary header
        val hasEventKw = rules.scoreEventKeywords.any { kw ->
            val kwNorm = PersianTextNormalizer.normalizePersianChars(kw).lowercase()
            containsKeywordSafely(norm, kwNorm)
        }
        if (!hasEventKw) return false
        // Exclude pure label-value header pairs like "امتیاز میزبان: 74"
        if (norm.startsWith("امتیاز میزبان") || norm.startsWith("امتیاز میهمان") || norm.startsWith("home score") || norm.startsWith("away score")) {
            return false
        }
        return norm.contains("+") ||
            containsKeywordSafely(norm, "2pt") || containsKeywordSafely(norm, "3pt") || containsKeywordSafely(norm, "1pt") ||
            norm.contains("دو امتیازی") || norm.contains("سه امتیازی") || norm.contains("پرتاب") ||
            containsKeywordSafely(norm, "scored") || containsKeywordSafely(norm, "basket") ||
            (PersianTextNormalizer.parseClockMinuteSecond(line) != null && (norm.contains("امتیاز") || containsKeywordSafely(norm, "point") || containsKeywordSafely(norm, "points")))
    }

    private fun containsKeywordSafely(textLower: String, keywordLower: String): Boolean {
        if (keywordLower.isEmpty()) return false
        val isAsciiAlphaNum = keywordLower.all { it in 'a'..'z' || it in '0'..'9' || it == ' ' }
        return if (isAsciiAlphaNum) {
            Regex("""(?<![a-z0-9])${Regex.escape(keywordLower)}(?![a-z0-9])""").containsMatchIn(textLower)
        } else {
            textLower.contains(keywordLower)
        }
    }

    private fun isOddsLine(line: String, rules: ParserRuleConfig, oddsRegex: Regex): Boolean {
        val norm = PersianTextNormalizer.normalizeForNumericParsing(line).lowercase()
        return oddsRegex.containsMatchIn(norm) &&
            rules.oddsMarketKeywords.any { kw ->
                norm.contains(PersianTextNormalizer.normalizePersianChars(kw).lowercase())
            }
    }

    private fun detectQuarter(text: String, rules: ParserRuleConfig): QuarterSegment {
        val norm = PersianTextNormalizer.normalizePersianChars(text).lowercase()
        for ((segment, keywords) in rules.quarterKeywords) {
            if (keywords.any { kw ->
                    containsKeywordSafely(norm, PersianTextNormalizer.normalizePersianChars(kw).lowercase())
                }
            ) {
                return segment
            }
        }
        return QuarterSegment.UNKNOWN
    }

    private fun detectStatus(text: String, rules: ParserRuleConfig): MatchStatus {
        val norm = PersianTextNormalizer.normalizePersianChars(text).lowercase()
        if (rules.statusFinishedKeywords.any { kw ->
                norm.contains(PersianTextNormalizer.normalizePersianChars(kw).lowercase())
            }
        ) {
            return MatchStatus.FINISHED
        }
        if (rules.statusInProgressKeywords.any { kw ->
                norm.contains(PersianTextNormalizer.normalizePersianChars(kw).lowercase())
            }
        ) {
            return MatchStatus.IN_PROGRESS
        }
        return MatchStatus.UNKNOWN
    }

    private fun isHomeTeamLabel(labelNorm: String): Boolean =
        labelNorm == "میزبان" || labelNorm == "تیم میزبان" || labelNorm == "home" || labelNorm == "home team"

    private fun isAwayTeamLabel(labelNorm: String): Boolean =
        labelNorm == "میهمان" || labelNorm == "مهمان" || labelNorm == "تیم میهمان" ||
            labelNorm == "تیم مهمان" || labelNorm == "away" || labelNorm == "away team"

    private fun isHomeScoreLabel(labelNorm: String): Boolean =
        labelNorm == "امتیاز میزبان" || labelNorm == "home score"

    private fun isAwayScoreLabel(labelNorm: String): Boolean =
        labelNorm == "امتیاز میهمان" || labelNorm == "امتیاز مهمان" || labelNorm == "away score"

    private fun cleanTeamName(raw: String): String =
        raw.trim().trim(':', '：', '-', '–', '|', ' ')

    private fun isPureNumeric(norm: String): Boolean =
        Regex("""^[+\-]?\d+(?:[.,:/]\d+)*(?:\s*[%٪])?$""").matches(norm.trim())

    companion object {
        private const val MIN_VALID_ODDS = 1.001
        private const val MAX_VALID_ODDS = 500.0
    }
}
