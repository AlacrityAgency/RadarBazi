package com.matchmonitor.core.model

import java.nio.charset.StandardCharsets
import java.util.UUID

object DeterministicUuid {
    fun fromCanonicalKey(canonicalMatchKey: String): String =
        UUID.nameUUIDFromBytes(canonicalMatchKey.toByteArray(StandardCharsets.UTF_8)).toString()
}

object CanonicalMatchKeyBuilder {
    fun baseKey(
        homeTeamName: String,
        awayTeamName: String,
        sourceMatchId: String? = null
    ): String {
        val home = PersianTextNormalizer.canonicalTeamKey(homeTeamName)
        val away = PersianTextNormalizer.canonicalTeamKey(awayTeamName)
        val sourceId = sourceMatchId
            ?.let { PersianTextNormalizer.normalizePersianChars(it).trim().lowercase() }
            ?.takeIf { it.isNotEmpty() }
        return if (sourceId != null) {
            "$home::$away::$sourceId"
        } else {
            "$home::$away"
        }
    }

    /**
     * Implements §3.3 / §5.4 non-conflicting date rule:
     * - Omitting date on a sub-screen (either [incomingDate] or [existingDate] is null/blank)
     *   keeps the same canonical key.
     * - Only when BOTH [existingDate] and [incomingDate] are non-null and conflict after
     *   normalization does the key split by appending the normalized incoming date.
     */
    fun buildKey(
        homeTeamName: String,
        awayTeamName: String,
        incomingDate: String? = null,
        existingDate: String? = null,
        sourceMatchId: String? = null
    ): String {
        val base = baseKey(homeTeamName, awayTeamName, sourceMatchId)
        val normIncoming = PersianTextNormalizer.normalizeDateKey(incomingDate)
        val normExisting = PersianTextNormalizer.normalizeDateKey(existingDate)
        return if (normIncoming != null && normExisting != null && normIncoming != normExisting) {
            "$base::$normIncoming"
        } else {
            base
        }
    }

    /**
     * Resolves the canonical key against existing [MatchRecord]s using the §5.4 rule:
     * matches primarily on normalized `(homeTeamName, awayTeamName)` (plus `sourceMatchId` when present),
     * reuses an existing match if either side omits date or dates match, and splits into a dated key
     * only when every candidate on the base key has a non-null conflicting date.
     */
    fun resolveKey(
        homeTeamName: String,
        awayTeamName: String,
        incomingDate: String? = null,
        sourceMatchId: String? = null,
        existingMatches: List<MatchRecord> = emptyList()
    ): String {
        val base = baseKey(homeTeamName, awayTeamName, sourceMatchId)
        val normIncoming = PersianTextNormalizer.normalizeDateKey(incomingDate) ?: return base

        val candidates = existingMatches.filter {
            it.canonicalMatchKey == base || it.canonicalMatchKey.startsWith("$base::")
        }
        if (candidates.isEmpty()) return base

        // Exact date match reuses that record's key.
        candidates.firstOrNull {
            PersianTextNormalizer.normalizeDateKey(it.sourceReportedDate) == normIncoming
        }?.let { return it.canonicalMatchKey }

        // A candidate without a recorded date does not conflict -> attach to base key.
        candidates.firstOrNull {
            PersianTextNormalizer.normalizeDateKey(it.sourceReportedDate) == null &&
                it.canonicalMatchKey == base
        }?.let { return base }

        // All candidates report a non-null conflicting date -> split record.
        return "$base::$normIncoming"
    }
}
