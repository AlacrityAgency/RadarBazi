package com.matchmonitor.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ParserRuleConfig(
    val scoreSeparatorRegex: String,
    val quarterKeywords: Map<QuarterSegment, List<String>>,
    val statusInProgressKeywords: List<String>,
    val statusFinishedKeywords: List<String>,
    val oddsMarketKeywords: List<String>,
    val clockRegex: String,
    val oddsNumericRegex: String,
    val percentageRegex: String,
    val ratioRegex: String,
    val scoreEventKeywords: List<String>,
    val maxNodeDepth: Int = 24,
    val maxNodesPerSnapshot: Int = 400
) {
    companion object {
        fun default(): ParserRuleConfig = ParserRuleConfig(
            scoreSeparatorRegex = """(\d{1,3})\s*[-:–]\s*(\d{1,3})""",
            quarterKeywords = mapOf(
                QuarterSegment.Q1 to listOf("Q1", "1st Quarter", "Quarter 1", "کوارتر ۱", "کوارتر 1", "کوارتر 1ام", "کوارتر ۱ام", "ربع اول"),
                QuarterSegment.Q2 to listOf("Q2", "2nd Quarter", "Quarter 2", "کوارتر ۲", "کوارتر 2", "کوارتر 2ام", "کوارتر ۲ام", "ربع دوم"),
                QuarterSegment.Q3 to listOf("Q3", "3rd Quarter", "Quarter 3", "کوارتر ۳", "کوارتر 3", "کوارتر 3ام", "کوارتر ۳ام", "ربع سوم"),
                QuarterSegment.Q4 to listOf("Q4", "4th Quarter", "Quarter 4", "کوارتر ۴", "کوارتر 4", "کوارتر 4ام", "کوارتر ۴ام", "ربع چهارم")
            ),
            statusInProgressKeywords = listOf(
                "live", "in progress", "in-progress", "playing", "time elapsed", "time-out",
                "زنده", "در حال برگزاری", "در جریان", "زمان سپری شده"
            ),
            statusFinishedKeywords = listOf(
                "final", "finished", "ended", "ft", "full time", "game over", "event finished", "match finished",
                "پایان یافته", "تمام شده", "نتیجه نهایی", "به پایان رسید", "پایان یافت", "پایان بازی"
            ),
            oddsMarketKeywords = listOf(
                "odds", "moneyline", "spread", "handicap", "total", "over", "under", "winner",
                "1x2", "w1", "w2",
                "ضریب", "ضرایب", "برنده", "تیم برنده", "مجموع", "هندیکپ", "دابل شانس", "نتیجه در زمان اصلی"
            ),
            clockRegex = """(?<!\d)(\d{1,2}):(\d{2})(?!\d)""",
            oddsNumericRegex = """(?<!\d)\d{1,3}\.\d{1,3}(?!\d)""",
            percentageRegex = """(\d+(?:\.\d+)?)\s*[%٪]""",
            ratioRegex = """(?<!\d)(\d{1,4})\s*/\s*(\d{1,4})(?!\d)""",
            scoreEventKeywords = listOf(
                "2pt", "3pt", "1pt", "ft", "points", "scored", "basket",
                "امتیاز", "پرتاب", "دو امتیازی", "سه امتیازی", "آزاد"
            ),
            maxNodeDepth = 24,
            maxNodesPerSnapshot = 400
        )
    }
}

@Serializable
data class BrowserPreset(
    val packageName: String,
    val displayLabelFa: String
)

@Serializable
data class MonitoringConfig(
    val targetPackages: Set<String> = DEFAULT_TARGET_PACKAGES,
    val allowedBrowserDomains: Set<String> = DEFAULT_BROWSER_DOMAINS,
    val ocrFallbackEnabled: Boolean = true,
    val autoStartOnBoot: Boolean = false,
    val debounceMs: Long = 350L,
    val parserRules: ParserRuleConfig = ParserRuleConfig.default()
) {
    companion object {
        val SUPPORTED_BROWSER_PRESETS: List<BrowserPreset> = listOf(
            BrowserPreset("com.android.chrome", "گوگل کروم (Chrome)"),
            BrowserPreset("org.mozilla.firefox", "فایرفاکس (Firefox)"),
            BrowserPreset("com.sec.android.app.sbrowser", "مرورگر سامسونگ (Samsung)"),
            BrowserPreset("com.microsoft.emmx", "مایکروسافت اج (Edge)"),
            BrowserPreset("com.brave.browser", "مرورگر بریو (Brave)"),
            BrowserPreset("com.opera.browser", "اپرا (Opera)")
        )

        val KNOWN_BROWSER_PACKAGES: Set<String> = SUPPORTED_BROWSER_PRESETS
            .map { it.packageName }
            .toSet() + setOf(
            "com.chrome.beta",
            "com.chrome.dev",
            "com.chrome.canary",
            "org.mozilla.firefox_beta",
            "org.mozilla.fenix",
            "com.opera.mini.native",
            "com.kiwibrowser.browser",
            "com.yandex.browser",
            "com.duckduckgo.mobile.android"
        )

        val DEFAULT_BROWSER_DOMAINS: Set<String> = setOf(
            "1xbet",
            "1x-bet",
            "xbet",
            "melbet",
            "betwinner",
            "linebet",
            "megapari",
            "22bet",
            "888starz"
        )

        val DEFAULT_TARGET_PACKAGES: Set<String> = setOf(
            "org.xbet.client1",
            "org.xbet.vac.ir",
            "com.android.chrome",
            "org.xbet.client",
            "org.xbet.client_kz",
            "com.xbet.client",
            "org.melbet.client",
            "com.melbet.client",
            "org.betwinner.client",
            "org.linebet.client",
            "org.megapari.client",
            "org.bet22.client",
            "org.starz888.client",
            "com.example.targetapp.demo"
        )

        fun isBrowserPackage(packageName: String?): Boolean =
            packageName != null && packageName in KNOWN_BROWSER_PACKAGES
    }
}

@Serializable
data class RetentionConfig(
    val mode: RetentionMode = RetentionMode.ARCHIVE,
    val archiveRetentionDays: Int = 14,
    val liveMaxObservations: Int = 2000,
    val liveMaxMatches: Int = 200,
    val liveMaxChatMessages: Int = 200
)

@Serializable
data class AiProviderConfig(
    val id: String,
    val providerType: AiProviderType,
    val displayName: String,
    val baseUrl: String,
    val modelId: String,
    val endpointPath: String,
    val authHeaderName: String,
    val authScheme: String,
    val customHeaders: Map<String, String> = emptyMap(),
    val temperature: Double = 0.1,
    val maxTokens: Int = 4096,
    val timeoutSeconds: Int = 60,
    val isEnabled: Boolean = true,
    val isDefault: Boolean = false,
    val apiKeyAlias: String
)
