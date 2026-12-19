package com.matchmonitor.core.model

object PersianTextNormalizer {
    private val bidiControlCharsRegex = Regex("[\u200E\u200F\u202A-\u202E\u2066-\u2069]")
    private val zeroWidthAndTatweelRegex = Regex("[\u200B\u200C\u200D\uFEFF\u0640]")
    private val multiSpaceRegex = Regex("\\s+")
    private val integerRegex = Regex("""(?<![.\d])-?\d+(?![.\d])""")
    private val decimalRegex = Regex("""(?<!\d)-?\d+\.\d+(?!\d)""")
    private val percentageRegex = Regex("""(-?\d+(?:\.\d+)?)\s*[%٪]""")
    private val ratioRegex = Regex("""(?<!\d)(\d{1,5})\s*/\s*(\d{1,5})(?!\d)""")
    private val oddsRegex = Regex("""(?<!\d)\d{1,3}\.\d{1,3}(?!\d)""")
    private val clockRegex = Regex("""(?<!\d)(\d{1,2}):(\d{2})(?!\d)""")
    private val spacedClockRegex = Regex("""(?<!\d)(\d{1,2})\s*:\s*(\d{2})(?!\d)""")

    fun stripBidiControlChars(input: String): String =
        if (input.isEmpty()) input else input.replace(bidiControlCharsRegex, "")

    fun normalizeDigits(input: String): String {
        if (input.isEmpty()) return input
        val cleaned = stripBidiControlChars(input)
        val sb = StringBuilder(cleaned.length)
        for (ch in cleaned) {
            sb.append(
                when (ch) {
                    in '۰'..'۹' -> ('0'.code + (ch.code - '۰'.code)).toChar()
                    in '٠'..'٩' -> ('0'.code + (ch.code - '٠'.code)).toChar()
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    fun normalizePersianChars(input: String): String {
        if (input.isEmpty()) return input
        val cleaned = stripBidiControlChars(input)
        val sb = StringBuilder(cleaned.length)
        for (ch in cleaned) {
            sb.append(
                when (ch) {
                    '\u064A', '\u0649' -> '\u06CC' // Arabic ي / ى -> Persian ی
                    '\u0643' -> '\u06A9'           // Arabic ك -> Persian ک
                    in '۰'..'۹' -> ('0'.code + (ch.code - '۰'.code)).toChar()
                    in '٠'..'٩' -> ('0'.code + (ch.code - '٠'.code)).toChar()
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    fun normalizeForNumericParsing(input: String): String {
        val digitsNormalized = normalizePersianChars(input)
        return digitsNormalized
            .replace('\u066B', '.') // Arabic decimal separator ٫
            .replace('\u066C', ',') // Arabic thousands separator ٬
            .replace('\u066A', '%') // Arabic percent sign ٪
    }

    fun canonicalTeamKey(teamName: String): String {
        val normalized = normalizePersianChars(teamName)
            .replace(zeroWidthAndTatweelRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
        return normalized.lowercase()
    }

    fun normalizeDateKey(date: String?): String? {
        if (date.isNullOrBlank()) return null
        val cleaned = normalizePersianChars(date)
            .replace(zeroWidthAndTatweelRegex, "")
            .replace(multiSpaceRegex, " ")
            .trim()
        return cleaned.ifBlank { null }
    }

    fun extractIntegers(input: String): List<Int> {
        val norm = normalizeForNumericParsing(input)
        return integerRegex.findAll(norm)
            .mapNotNull { it.value.toIntOrNull() }
            .toList()
    }

    fun extractDecimals(input: String): List<Double> {
        val norm = normalizeForNumericParsing(input)
        return decimalRegex.findAll(norm)
            .mapNotNull { it.value.toDoubleOrNull() }
            .toList()
    }

    fun extractPercentages(input: String): List<Double> {
        val norm = normalizeForNumericParsing(input)
        return percentageRegex.findAll(norm)
            .mapNotNull { it.groupValues[1].toDoubleOrNull() }
            .toList()
    }

    fun extractRatios(input: String): List<Pair<Int, Int>> {
        val norm = normalizeForNumericParsing(input)
        return ratioRegex.findAll(norm)
            .mapNotNull { match ->
                val num = match.groupValues[1].toIntOrNull()
                val den = match.groupValues[2].toIntOrNull()
                if (num != null && den != null) num to den else null
            }
            .toList()
    }

    fun extractOdds(input: String): List<Double> {
        val norm = normalizeForNumericParsing(input)
        return oddsRegex.findAll(norm)
            .mapNotNull { it.value.toDoubleOrNull() }
            .toList()
    }

    fun extractClockStrings(input: String): List<String> {
        val norm = normalizeDigits(input)
        return clockRegex.findAll(norm)
            .mapNotNull { match ->
                val min = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val sec = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
                if (min in 0..99 && sec in 0..59) {
                    "${min.toString().padStart(2, '0')}:${sec.toString().padStart(2, '0')}"
                } else {
                    null
                }
            }
            .toList()
    }

    fun parseClockMinuteSecond(input: String): Pair<Int, Int>? {
        val norm = normalizeDigits(input)
        val match = clockRegex.find(norm) ?: return null
        val min = match.groupValues[1].toIntOrNull() ?: return null
        val sec = match.groupValues[2].toIntOrNull() ?: return null
        if (min !in 0..99 || sec !in 0..59) return null
        return min to sec
    }

    fun parseSpacedClockMinuteSecond(input: String): Pair<Int, Int>? {
        val norm = normalizeDigits(input)
        val match = spacedClockRegex.find(norm) ?: return null
        val min = match.groupValues[1].toIntOrNull() ?: return null
        val sec = match.groupValues[2].toIntOrNull() ?: return null
        if (min !in 0..99 || sec !in 0..59) return null
        return min to sec
    }
}
