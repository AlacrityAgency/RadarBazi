package com.matchmonitor.core.extraction.simulation

import com.matchmonitor.core.extraction.model.NodeBounds
import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.model.IsoTimeFormatter
import com.matchmonitor.core.model.ObservationSource
import com.matchmonitor.core.model.TimeSnapshot

data class SimulatedScreenFrame(
    val label: String,
    val delayStepMs: Long,
    val snapshot: ScreenSnapshot
)

object SimulationFixtures {

    const val DEFAULT_SIM_PACKAGE = "com.example.targetapp.demo"

    fun buildSequentialSwitchScenarioFrames(
        packageName: String = DEFAULT_SIM_PACKAGE,
        baseWallMs: Long = 1_766_000_000_000L,
        baseMonoNs: Long = 10_000_000_000L
    ): List<SimulatedScreenFrame> {
        var wall = baseWallMs
        var mono = baseMonoNs

        fun snap(
            stepMs: Long,
            title: String,
            homeTeam: String,
            awayTeam: String,
            homeScore: Int,
            awayScore: Int,
            quarterLabel: String,
            statusLabel: String,
            clock: String?,
            date: String?,
            homeOdds: String,
            awayOdds: String,
            explicitPlayByPlay: String? = null
        ): SimulatedScreenFrame {
            wall += stepMs
            mono += stepMs * 1_000_000L
            val ts = TimeSnapshot(
                wallMs = wall,
                wallIso = IsoTimeFormatter.formatUtcMs(wall),
                monoNs = mono
            )
            val root = buildMatchScreenNode(
                title = title,
                homeTeam = homeTeam,
                awayTeam = awayTeam,
                homeScore = homeScore,
                awayScore = awayScore,
                quarterLabel = quarterLabel,
                statusLabel = statusLabel,
                clock = clock,
                date = date,
                homeOdds = homeOdds,
                awayOdds = awayOdds,
                explicitPlayByPlay = explicitPlayByPlay
            )
            return SimulatedScreenFrame(
                label = "$homeTeam vs $awayTeam ($quarterLabel: $homeScore-$awayScore)",
                delayStepMs = stepMs,
                snapshot = ScreenSnapshot(
                    packageName = packageName,
                    sourceMethod = ObservationSource.SIMULATION,
                    rootNode = root,
                    observedAt = ts,
                    isRtlHint = true
                )
            )
        }

        return listOf(
            // Match 1 — Q1 Start
            snap(
                stepMs = 1_000L,
                title = "لیگ برتر بسکتبال ایران",
                homeTeam = "شهرداری گرگان",
                awayTeam = "ذوب‌آهن اصفهان",
                homeScore = 0,
                awayScore = 0,
                quarterLabel = "کوارتر ۱",
                statusLabel = "در حال برگزاری",
                clock = "09:30",
                date = "۱۴۰۳/۰۹/۲۸",
                homeOdds = "1.85",
                awayOdds = "2.05"
            ),
            // Match 1 — Q1 2pt Home + Persian digit equivalent odds (must NOT duplicate odds!)
            snap(
                stepMs = 15_000L,
                title = "لیگ برتر بسکتبال ایران",
                homeTeam = "شهرداری گرگان",
                awayTeam = "ذوب‌آهن اصفهان",
                homeScore = 2,
                awayScore = 0,
                quarterLabel = "کوارتر ۱",
                statusLabel = "در حال برگزاری",
                clock = "08:45",
                date = "۱۴۰۳/۰۹/۲۸",
                homeOdds = "۱.۸۵",
                awayOdds = "2.05"
            ),
            // Match 1 — Q1 3pt Away + Odds shift 1.85 -> 1.72
            snap(
                stepMs = 22_000L,
                title = "لیگ برتر بسکتبال ایران",
                homeTeam = "شهرداری گرگان",
                awayTeam = "ذوب‌آهن اصفهان",
                homeScore = 2,
                awayScore = 3,
                quarterLabel = "کوارتر ۱",
                statusLabel = "در حال برگزاری",
                clock = "08:12",
                date = "۱۴۰۳/۰۹/۲۸",
                homeOdds = "1.72",
                awayOdds = "2.20"
            ),
            // Switch away to Match 2 in Q2
            snap(
                stepMs = 30_000L,
                title = "لیگ برتر بسکتبال ایران",
                homeTeam = "مهرام تهران",
                awayTeam = "پالایش نفت آبادان",
                homeScore = 24,
                awayScore = 21,
                quarterLabel = "کوارتر ۲",
                statusLabel = "در حال برگزاری",
                clock = "07:10",
                date = "۱۴۰۳/۰۹/۲۸",
                homeOdds = "1.60",
                awayOdds = "2.35"
            ),
            // Match 2 — Q2 3pt Home + Odds shift
            snap(
                stepMs = 18_000L,
                title = "لیگ برتر بسکتبال ایران",
                homeTeam = "مهرام تهران",
                awayTeam = "پالایش نفت آبادان",
                homeScore = 27,
                awayScore = 21,
                quarterLabel = "کوارتر ۲",
                statusLabel = "در حال برگزاری",
                clock = "06:40",
                date = "۱۴۰۳/۰۹/۲۸",
                homeOdds = "1.52",
                awayOdds = "2.50"
            ),
            // Return to Match 1 in Q3 (date omitted on live scoreboard tab -> must still resolve to Match 1!)
            // Score jumped from 2-3 to 48-44 across missed quarters -> NO bogus +46 scoring event fabricated!
            snap(
                stepMs = 45_000L,
                title = "لیگ برتر بسکتبال ایران",
                homeTeam = "شهرداری گرگان",
                awayTeam = "ذوب‌آهن اصفهان",
                homeScore = 48,
                awayScore = 44,
                quarterLabel = "کوارتر ۳",
                statusLabel = "در حال برگزاری",
                clock = "09:05",
                date = null,
                homeOdds = "1.45",
                awayOdds = "2.75"
            ),
            // Match 1 — Q3 +2 Home -> appends Q3 event cleanly to original Match 1
            snap(
                stepMs = 20_000L,
                title = "لیگ برتر بسکتبال ایران",
                homeTeam = "شهرداری گرگان",
                awayTeam = "ذوب‌آهن اصفهان",
                homeScore = 50,
                awayScore = 44,
                quarterLabel = "کوارتر ۳",
                statusLabel = "در حال برگزاری",
                clock = "08:20",
                date = null,
                homeOdds = "1.38",
                awayOdds = "2.95"
            ),
            // Match 1 — Q4 Final
            snap(
                stepMs = 60_000L,
                title = "لیگ برتر بسکتبال ایران",
                homeTeam = "شهرداری گرگان",
                awayTeam = "ذوب‌آهن اصفهان",
                homeScore = 78,
                awayScore = 72,
                quarterLabel = "کوارتر ۴",
                statusLabel = "پایان یافته",
                clock = "00:00",
                date = "۱۴۰۳/۰۹/۲۸",
                homeOdds = "1.18",
                awayOdds = "4.80"
            )
        )
    }

    fun buildBulkSequentialScenarioFrames(
        matchCount: Int = 92,
        packageName: String = DEFAULT_SIM_PACKAGE,
        baseWallMs: Long = 1_766_100_000_000L,
        baseMonoNs: Long = 50_000_000_000L
    ): List<SimulatedScreenFrame> {
        require(matchCount in 1..200) { "matchCount must be in 1..200" }

        val persianTeams = listOf(
            "شهرداری گرگان", "ذوب‌آهن اصفهان", "مهرام تهران", "پالایش نفت آبادان",
            "کاله مازندران", "فولاد هرمزگان", "طبیعت اسلامشهر", "پتروشیمی بندر امام",
            "سپاهان اصفهان", "مس رفسنجان", "آینده‌سازان تهران", "رعد پدافند"
        )
        val englishTeams = listOf(
            "Tehran Eagles", "Shiraz Falcons", "Tabriz Wolves", "Isfahan Lions",
            "Mashhad Hawks", "Kerman Royals", "Ahvaz Tigers", "Rasht Mariners"
        )
        val allTeams = persianTeams + englishTeams
        val quarterLabels = listOf("کوارتر ۱", "کوارتر ۲", "کوارتر ۳", "کوارتر ۴")

        val frames = ArrayList<SimulatedScreenFrame>(matchCount * 6)
        var wall = baseWallMs
        var mono = baseMonoNs

        for (index in 0 until matchCount) {
            val homeIdx = (index * 3) % allTeams.size
            var awayIdx = (index * 3 + 1 + (index / allTeams.size)) % allTeams.size
            if (awayIdx == homeIdx) awayIdx = (homeIdx + 1) % allTeams.size

            val homeTeam = "${allTeams[homeIdx]} ${if (index >= allTeams.size) "B${index / allTeams.size}" else ""}".trim()
            val awayTeam = "${allTeams[awayIdx]} ${if (index >= allTeams.size) "A${index / allTeams.size}" else ""}".trim()
            val isEnglish = homeTeam.first().isLetter() && homeTeam.first().code < 128
            val title = if (isEnglish) "Super League Round ${(index % 15) + 1}" else "لیگ بسکتبال - هفته ${(index % 15) + 1}"
            val date = "1403/10/${((index % 28) + 1).toString().padStart(2, '0')}"

            var homeScore = 10 + (index % 8)
            var awayScore = 9 + ((index + 2) % 8)
            var homeOdds = 1.90 - ((index % 5) * 0.05)
            var awayOdds = 1.95 + ((index % 5) * 0.05)

            // 6 sequential frames per match spanning Q1 -> Q4 (with deliberate missing clock on every 7th match)
            for (step in 0..5) {
                val stepMs = 12_000L + (step * 1_500L)
                wall += stepMs
                mono += stepMs * 1_000_000L

                val qIndex = when (step) {
                    0, 1 -> 0
                    2, 3 -> 1
                    4 -> 2
                    else -> 3
                }
                val qLabel = if (isEnglish) "Q${qIndex + 1}" else quarterLabels[qIndex]
                val isFinal = step == 5
                val statusLabel = when {
                    isFinal && isEnglish -> "Final"
                    isFinal -> "پایان یافته"
                    isEnglish -> "Live"
                    else -> "در حال برگزاری"
                }

                // Deliberately omit clock on step 2 of every 7th match to test no-guessing invariant
                val omitClock = (index % 7 == 0 && step == 2)
                val clock = when {
                    omitClock -> null
                    isFinal -> "00:00"
                    else -> {
                        val min = (9 - step).coerceAtLeast(1)
                        val sec = ((index * 11 + step * 17) % 50) + 5
                        "${min.toString().padStart(2, '0')}:${sec.toString().padStart(2, '0')}"
                    }
                }

                var explicitPlayByPlay: String? = null
                when (step) {
                    1 -> {
                        val pts = if (index % 2 == 0) 2 else 3
                        homeScore += pts
                        homeOdds = (homeOdds - 0.08).coerceAtLeast(1.15)
                    }
                    2 -> {
                        val pts = if (index % 3 == 0) 3 else 2
                        awayScore += pts
                        awayOdds = (awayOdds - 0.06).coerceAtLeast(1.15)
                    }
                    3 -> {
                        // Every 10th match records an explicit line with unobserved points to test unknownPointsCount
                        if (index % 10 == 0) {
                            homeScore += 2
                            explicitPlayByPlay = "$homeTeam scored basket ${clock ?: ""}".trim()
                        } else {
                            homeScore += 3
                        }
                        homeOdds = (homeOdds - 0.05).coerceAtLeast(1.12)
                    }
                    4 -> {
                        // Simulate a larger multi-possession jump (+6) between Q2 and Q3 on every 5th match
                        // to ensure tracker does not fabricate a bogus +6 single scoring event
                        if (index % 5 == 0) {
                            homeScore += 6
                            awayScore += 5
                        } else {
                            awayScore += 2
                        }
                    }
                    5 -> {
                        val pts = if (index % 2 == 0) 3 else 2
                        homeScore += pts
                        homeOdds = (homeOdds - 0.10).coerceAtLeast(1.05)
                    }
                }

                val ts = TimeSnapshot(
                    wallMs = wall,
                    wallIso = IsoTimeFormatter.formatUtcMs(wall),
                    monoNs = mono
                )

                frames.add(
                    SimulatedScreenFrame(
                        label = "Match ${index + 1} ($homeTeam vs $awayTeam) - Step $step",
                        delayStepMs = stepMs,
                        snapshot = ScreenSnapshot(
                            packageName = packageName,
                            sourceMethod = ObservationSource.SIMULATION,
                            rootNode = buildMatchScreenNode(
                                title = title,
                                homeTeam = homeTeam,
                                awayTeam = awayTeam,
                                homeScore = homeScore,
                                awayScore = awayScore,
                                quarterLabel = qLabel,
                                statusLabel = statusLabel,
                                clock = clock,
                                date = date,
                                homeOdds = String.format(java.util.Locale.US, "%.2f", homeOdds),
                                awayOdds = String.format(java.util.Locale.US, "%.2f", awayOdds),
                                explicitPlayByPlay = explicitPlayByPlay
                            ),
                            observedAt = ts,
                            isRtlHint = !isEnglish
                        )
                    )
                )
            }
        }
        return frames
    }

    fun buildMatchScreenNode(
        title: String,
        homeTeam: String,
        awayTeam: String,
        homeScore: Int,
        awayScore: Int,
        quarterLabel: String,
        statusLabel: String,
        clock: String?,
        date: String?,
        homeOdds: String,
        awayOdds: String,
        explicitPlayByPlay: String? = null
    ): UiNodeSnapshot {
        val children = mutableListOf(
            UiNodeSnapshot(
                text = title,
                viewIdResourceName = "com.example.targetapp.demo:id/tv_title",
                bounds = NodeBounds(40, 40, 1040, 110)
            ),
            UiNodeSnapshot(
                className = "android.widget.LinearLayout",
                bounds = NodeBounds(40, 120, 1040, 220),
                children = listOf(
                    UiNodeSnapshot(
                        text = homeTeam,
                        viewIdResourceName = "com.example.targetapp.demo:id/tv_home_team",
                        bounds = NodeBounds(580, 130, 1020, 200)
                    ),
                    UiNodeSnapshot(
                        text = homeScore.toString(),
                        viewIdResourceName = "com.example.targetapp.demo:id/tv_home_score",
                        bounds = NodeBounds(440, 130, 560, 200)
                    )
                )
            ),
            UiNodeSnapshot(
                className = "android.widget.LinearLayout",
                bounds = NodeBounds(40, 230, 1040, 330),
                children = listOf(
                    UiNodeSnapshot(
                        text = awayTeam,
                        viewIdResourceName = "com.example.targetapp.demo:id/tv_away_team",
                        bounds = NodeBounds(580, 240, 1020, 310)
                    ),
                    UiNodeSnapshot(
                        text = awayScore.toString(),
                        viewIdResourceName = "com.example.targetapp.demo:id/tv_away_score",
                        bounds = NodeBounds(440, 240, 560, 310)
                    )
                )
            ),
            UiNodeSnapshot(
                text = "کوارتر: $quarterLabel",
                viewIdResourceName = "com.example.targetapp.demo:id/tv_quarter",
                bounds = NodeBounds(700, 350, 1020, 410)
            ),
            UiNodeSnapshot(
                text = "وضعیت: $statusLabel",
                viewIdResourceName = "com.example.targetapp.demo:id/tv_status",
                bounds = NodeBounds(40, 350, 400, 410)
            ),
            UiNodeSnapshot(
                text = "ضریب برد میزبان: $homeOdds",
                viewIdResourceName = "com.example.targetapp.demo:id/odds_home_win",
                bounds = NodeBounds(560, 440, 1020, 510)
            ),
            UiNodeSnapshot(
                text = "ضریب برد میهمان: $awayOdds",
                viewIdResourceName = "com.example.targetapp.demo:id/odds_away_win",
                bounds = NodeBounds(40, 440, 500, 510)
            )
        )

        if (!clock.isNullOrBlank()) {
            children.add(
                UiNodeSnapshot(
                    text = "زمان: $clock",
                    viewIdResourceName = "com.example.targetapp.demo:id/tv_clock",
                    bounds = NodeBounds(420, 350, 680, 410)
                )
            )
        }
        if (!date.isNullOrBlank()) {
            children.add(
                UiNodeSnapshot(
                    text = "تاریخ: $date",
                    viewIdResourceName = "com.example.targetapp.demo:id/tv_date",
                    bounds = NodeBounds(40, 530, 500, 590)
                )
            )
        }
        if (!explicitPlayByPlay.isNullOrBlank()) {
            children.add(
                UiNodeSnapshot(
                    text = explicitPlayByPlay,
                    viewIdResourceName = "com.example.targetapp.demo:id/tv_feed_line",
                    bounds = NodeBounds(40, 610, 1040, 680)
                )
            )
        }

        return UiNodeSnapshot(
            className = "android.widget.FrameLayout",
            bounds = NodeBounds(0, 0, 1080, 1920),
            children = children
        )
    }
}
