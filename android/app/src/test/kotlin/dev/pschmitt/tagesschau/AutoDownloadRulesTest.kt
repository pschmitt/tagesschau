package dev.pschmitt.tagesschau

import java.time.OffsetDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoDownloadRulesTest {
    private val now = OffsetDateTime.parse("2026-12-20T20:30:00+01:00")

    private fun edition(id: String, hoursAgo: Long) =
        Edition(id, now.minusHours(hoursAgo), "https://example.com/$id.mp4")

    private fun missing(
        have: Set<String> = emptySet(),
        removed: Set<String> = emptySet(),
    ) =
        AutoDownloadRules.missing(
                listOf(edition("new", 1), edition("older", 20), edition("expired", 72)),
                now.minusHours(48),
                have,
                removed,
            )
            .map { it.id }

    @Test
    fun downloadsWhatIsMissingWithinTheRetention() {
        assertEquals(listOf("new", "older"), missing())
        assertEquals(listOf("older"), missing(have = setOf("new")))
    }

    @Test
    fun aDeletedEditionDoesNotComeBack() {
        assertEquals(listOf("older"), missing(removed = setOf("new")))
    }

    @Test
    fun forgetsDeletionsOnlyAfterTheLongestRetention() {
        val day = 24L * 60 * 60 * 1000
        val at = 100 * day
        val kept =
            AutoDownloadRules.recentRemovals(
                mapOf("today" to at, "twoWeeks" to at - 14 * day, "old" to at - 16 * day),
                at,
            )
        assertEquals(setOf("today", "twoWeeks"), kept.keys)
    }

    private fun mayRun(
        mode: AutoDownload,
        chargingOnly: Boolean = false,
        online: Boolean = true,
        unmetered: Boolean = false,
        charging: Boolean = false,
    ) = AutoDownloadRules.mayRun(mode, chargingOnly, online, unmetered, charging)

    @Test
    fun wifiOnlyStopsOnMobileData() {
        assertFalse(mayRun(AutoDownload.WIFI))
        assertTrue(mayRun(AutoDownload.WIFI, unmetered = true))
        assertTrue(mayRun(AutoDownload.ALWAYS))
        assertFalse(mayRun(AutoDownload.OFF))
    }

    @Test
    fun chargingOnlyStopsWithoutTheCharger() {
        assertFalse(mayRun(AutoDownload.ALWAYS, chargingOnly = true))
        assertTrue(mayRun(AutoDownload.ALWAYS, chargingOnly = true, charging = true))
    }

    @Test
    fun nothingRunsOffline() {
        assertFalse(mayRun(AutoDownload.ALWAYS, online = false, charging = true))
    }
}
