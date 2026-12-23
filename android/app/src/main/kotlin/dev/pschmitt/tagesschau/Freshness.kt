package dev.pschmitt.tagesschau

/** Whether something loaded earlier is old enough to load again. */
class Freshness(private val maxAgeMs: Long) {
    private var loadedAt: Long? = null

    fun loaded(now: Long) {
        loadedAt = now
    }

    /** True until the first [loaded], so a failed load is tried again on the next occasion. */
    fun stale(now: Long): Boolean = loadedAt.let { it == null || now - it >= maxAgeMs }
}
