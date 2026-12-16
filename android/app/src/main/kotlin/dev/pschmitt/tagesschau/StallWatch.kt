package dev.pschmitt.tagesschau

import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Restarts loading when the player should be playing but buffers without any progress and without
 * an error, which otherwise lasts until the app is killed. Gives up after [MAX_RETRIES] per
 * edition.
 */
class StallWatch(private val player: Player, private val scope: CoroutineScope) : Player.Listener {
    private var job: Job? = null
    private var retries = 0

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        retries = 0
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (!waiting()) {
            job?.cancel()
            job = null
        } else if (job?.isActive != true) {
            job = scope.launch { watch() }
        }
    }

    private fun waiting() = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady

    private suspend fun watch() {
        var last = player.currentPosition to player.bufferedPosition
        var still = 0L
        while (retries < MAX_RETRIES) {
            delay(STEP_MS)
            if (!waiting()) return
            val now = player.currentPosition to player.bufferedPosition
            still = if (now == last) still + STEP_MS else 0L
            last = now
            if (still < STALL_MS) continue
            retries++
            still = 0L
            Log.w(
                "StallWatch",
                "no progress for ${STALL_MS / 1000} s at ${now.first} ms (buffered " +
                    "${now.second} ms, loading ${player.isLoading}): retry $retries",
            )
            // stop() keeps the items and the position, prepare() creates new loaders.
            player.stop()
            player.prepare()
        }
    }

    private companion object {
        const val STEP_MS = 5_000L
        const val STALL_MS = 20_000L
        const val MAX_RETRIES = 2
    }
}
