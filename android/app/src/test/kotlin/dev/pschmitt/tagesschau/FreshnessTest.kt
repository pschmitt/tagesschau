package dev.pschmitt.tagesschau

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreshnessTest {
    @Test
    fun staleUntilLoadedAndAgainAfterTheMaximumAge() {
        val freshness = Freshness(1_000)
        assertTrue(freshness.stale(0))
        freshness.loaded(5_000)
        assertFalse(freshness.stale(5_999))
        assertTrue(freshness.stale(6_000))
    }
}
