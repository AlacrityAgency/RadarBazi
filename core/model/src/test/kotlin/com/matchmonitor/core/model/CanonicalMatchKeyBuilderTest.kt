package com.matchmonitor.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CanonicalMatchKeyBuilderTest {

    @Test
    fun `same teams with and without date produce identical canonical key and UUID`() {
        val keyWithDate = CanonicalMatchKeyBuilder.buildKey(
            homeTeamName = "شهرداری گرگان",
            awayTeamName = "ذوب‌آهن اصفهان",
            incomingDate = "۱۴۰۵/۰۹/۲۸",
            existingDate = null
        )
        val keyWithoutDate = CanonicalMatchKeyBuilder.buildKey(
            homeTeamName = "شهرداري گرگان",
            awayTeamName = "ذوب آهن اصفهان",
            incomingDate = null,
            existingDate = "1405/09/28"
        )
        assertEquals(keyWithDate, keyWithoutDate)
        assertEquals(
            DeterministicUuid.fromCanonicalKey(keyWithDate),
            DeterministicUuid.fromCanonicalKey(keyWithoutDate)
        )
    }

    @Test
    fun `conflicting non-null dates yield different canonical keys`() {
        val matchDay1 = CanonicalMatchKeyBuilder.buildKey(
            homeTeamName = "مهرام تهران",
            awayTeamName = "پالایش نفت آبادان",
            incomingDate = "2026-12-18",
            existingDate = null
        )
        val matchDay2 = CanonicalMatchKeyBuilder.buildKey(
            homeTeamName = "مهرام تهران",
            awayTeamName = "پالایش نفت آبادان",
            incomingDate = "2026-12-25",
            existingDate = "2026-12-18"
        )
        assertNotEquals(matchDay1, matchDay2)
        assertNotEquals(
            DeterministicUuid.fromCanonicalKey(matchDay1),
            DeterministicUuid.fromCanonicalKey(matchDay2)
        )
    }

    @Test
    fun `resolveKey handles sub-screen date omission and rematch splitting against existing records`() {
        val key1 = CanonicalMatchKeyBuilder.resolveKey(
            homeTeamName = "Team A",
            awayTeamName = "Team B",
            incomingDate = "2026-12-18",
            existingMatches = emptyList()
        )
        val existingMatch1 = MatchRecord(
            matchId = DeterministicUuid.fromCanonicalKey(key1),
            canonicalMatchKey = key1,
            sessionId = "s1",
            packageName = "pkg",
            title = "Team A vs Team B",
            homeTeamName = "Team A",
            awayTeamName = "Team B",
            sourceReportedDate = "2026-12-18",
            startedWallMs = 1000L,
            startedWallIso = "2026-12-18T10:00:00.000Z",
            startedMonoNs = 1_000_000L,
            lastObservedWallMs = 1000L,
            lastObservedWallIso = "2026-12-18T10:00:00.000Z",
            lastObservedMonoNs = 1_000_000L
        )

        // Sub-screen without date resolves to Match 1
        val subScreenKey = CanonicalMatchKeyBuilder.resolveKey(
            homeTeamName = "Team A",
            awayTeamName = "Team B",
            incomingDate = null,
            existingMatches = listOf(existingMatch1)
        )
        assertEquals(key1, subScreenKey)

        // Rematch on a conflicting date splits into a new key
        val rematchKey = CanonicalMatchKeyBuilder.resolveKey(
            homeTeamName = "Team A",
            awayTeamName = "Team B",
            incomingDate = "2026-12-25",
            existingMatches = listOf(existingMatch1)
        )
        assertNotEquals(key1, rematchKey)

        val existingMatch2 = existingMatch1.copy(
            matchId = DeterministicUuid.fromCanonicalKey(rematchKey),
            canonicalMatchKey = rematchKey,
            sourceReportedDate = "2026-12-25"
        )

        // Subsequent observation with matching rematch date resolves back to rematchKey
        val rematchReturnKey = CanonicalMatchKeyBuilder.resolveKey(
            homeTeamName = "Team A",
            awayTeamName = "Team B",
            incomingDate = "2026-12-25",
            existingMatches = listOf(existingMatch1, existingMatch2)
        )
        assertEquals(rematchKey, rematchReturnKey)
    }

    @Test
    fun `sourceMatchId distinguishes matches with identical team names`() {
        val k1 = CanonicalMatchKeyBuilder.baseKey("Team A", "Team B", sourceMatchId = "101")
        val k2 = CanonicalMatchKeyBuilder.baseKey("Team A", "Team B", sourceMatchId = "102")
        assertNotEquals(k1, k2)
    }
}
