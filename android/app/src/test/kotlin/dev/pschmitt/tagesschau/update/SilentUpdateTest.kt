package dev.pschmitt.tagesschau.update

import org.junit.Assert.assertEquals
import org.junit.Test

class SilentUpdateTest {
    @Test
    fun waitsForPlaybackToEnd() {
        assertEquals(SilentUpdate.LATER, SilentUpdate.next(silent = true, playing = true))
        assertEquals(SilentUpdate.INSTALL, SilentUpdate.next(silent = true, playing = false))
    }

    @Test
    fun offersTheUpdateWhenItCannotInstallSilently() {
        assertEquals(SilentUpdate.OFFER, SilentUpdate.next(silent = false, playing = true))
        assertEquals(SilentUpdate.OFFER, SilentUpdate.next(silent = false, playing = false))
    }
}
