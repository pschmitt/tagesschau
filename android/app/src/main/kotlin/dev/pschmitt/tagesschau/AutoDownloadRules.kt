package dev.pschmitt.tagesschau

import java.time.OffsetDateTime

/** Decides what the automatic downloads fetch; no Android types, so it can be unit tested. */
object AutoDownloadRules {
    /** Longer than the longest retention: a deleted edition is too old to come back by then. */
    const val REMEMBER_REMOVED_MS = 15L * 24 * 60 * 60 * 1000

    /**
     * The editions to download: published, within the retention period ([cutoff]), not downloaded
     * or on their way ([have]; failed ones do not count, so they are tried again) and not deleted
     * by the user ([removed]).
     */
    fun missing(
        editions: List<Edition>,
        cutoff: OffsetDateTime,
        have: Set<String>,
        removed: Set<String>,
    ): List<Edition> = editions.filter {
        !it.live && it.date.isAfter(cutoff) && it.id !in have && it.id !in removed
    }

    /** Drops remembered deletions (id to time) that are too old to matter. */
    fun recentRemovals(removed: Map<String, Long>, now: Long): Map<String, Long> =
        removed.filterValues {
            now - it < REMEMBER_REMOVED_MS
        }
}
