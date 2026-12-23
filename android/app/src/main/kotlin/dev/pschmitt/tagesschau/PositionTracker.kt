@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package dev.pschmitt.tagesschau

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * What to remember of the running playback. Each edition's last seen duration is kept, because the
 * player already knows only the next edition when one ends or another is chosen.
 */
class PositionTracker(private val save: (date: String, position: Long, duration: Long) -> Unit) {
    private var date: String? = null
    private var duration = 0L

    /** The player is at [position] of the edition aired at [date] (null: not an edition). */
    fun at(date: String?, position: Long, duration: Long) {
        if (date != this.date) this.duration = 0L
        this.date = date
        if (duration > 0) this.duration = duration
        if (date != null) save(date, position, this.duration)
    }

    /** The player left the edition aired at [date] at [position]. */
    fun left(date: String?, position: Long) {
        if (date != null) save(date, position, if (date == this.date) duration else 0L)
    }
}

/**
 * Saves the playback position from the service that plays, so listening with the screen off, in the
 * car or from Tasker is remembered too, not only what the open app shows.
 */
class PositionSaver(
    private val player: Player,
    private val scope: CoroutineScope,
    private val tracker: PositionTracker,
) : Player.Listener {
    private var job: Job? = null

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        job?.cancel()
        job = null
        if (!isPlaying) {
            saveNow()
            return
        }
        job = scope.launch {
            while (isActive) {
                saveNow()
                delay(STEP_MS)
            }
        }
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (oldPosition.mediaItem?.mediaId != newPosition.mediaItem?.mediaId)
            tracker.left(date(oldPosition.mediaItem), oldPosition.positionMs)
    }

    fun saveNow() {
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        tracker.at(date(player.currentMediaItem), player.currentPosition, duration)
    }

    private fun date(item: MediaItem?) = item?.mediaMetadata?.extras?.getString(Playlist.EXTRA_DATE)

    private companion object {
        const val STEP_MS = 1_000L
    }
}
