package dev.pschmitt.tagesschau

import org.junit.Assert.assertEquals
import org.junit.Test

class PositionTrackerTest {
    private val saved = mutableListOf<Triple<String, Long, Long>>()
    private val tracker = PositionTracker { date, position, duration ->
        saved += Triple(date, position, duration)
    }

    @Test
    fun savesTheRunningEdition() {
        tracker.at("a", 10_000, 900_000)
        assertEquals(listOf(Triple("a", 10_000L, 900_000L)), saved)
    }

    @Test
    fun ignoresPlaybackThatIsNoEdition() {
        tracker.at(null, 10_000, 0)
        tracker.left(null, 10_000)
        assertEquals(emptyList<Triple<String, Long, Long>>(), saved)
    }

    @Test
    fun leavingAnEditionKeepsItsOwnDuration() {
        tracker.at("a", 10_000, 900_000)
        tracker.left("a", 899_000)
        tracker.at("b", 0, 600_000)
        assertEquals(Triple("a", 899_000L, 900_000L), saved[1])
        assertEquals(Triple("b", 0L, 600_000L), saved[2])
    }

    @Test
    fun durationIsNotCarriedOverToAnotherEdition() {
        tracker.at("a", 10_000, 900_000)
        tracker.at("b", 5_000, 0)
        tracker.left("c", 7_000)
        assertEquals(Triple("b", 5_000L, 0L), saved[1])
        assertEquals(Triple("c", 7_000L, 0L), saved[2])
    }
}
