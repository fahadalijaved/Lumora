package com.fahadali.lumora.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ScrubbingModeParameters
import kotlin.math.abs

/**
 * While the timeline is dragged the film itself goes to the finger's spot (the owner, 2026-12-25, of small pictures read beside
 * the player: "Seek preview is same. Very late"). The player already has the file open, its index read and its decoder running,
 * so a spot costs one read; a second reader had to do all of it again. Media3's scrubbing mode shows one picture after another
 * and drops the spots the finger has already left. Playback waits meanwhile, and [end] always goes somewhere: the place picked,
 * or back to where the drag began.
 */
@OptIn(UnstableApi::class)
class LiveScrub(private val player: ExoPlayer) {
    /** Where the film was when the drag began; null: no drag. While there is one, THIS is the title's place. */
    var from: Long? = null
        private set
    private var last = -1L

    val active: Boolean get() = from != null

    fun to(targetMs: Long) {
        val duration = player.duration
        if (duration <= 0) return
        if (from == null) {
            from = player.currentPosition
            last = -1L
            // The nearest whole picture is enough: an exact one has to be worked out from it.
            player.setScrubbingModeParameters(ScrubbingModeParameters.Builder().setFractionalSeekTolerance(TOLERANCE, TOLERANCE).build())
            player.setScrubbingModeEnabled(true)
        }
        val spot = spot(targetMs, duration)
        if (!moves(last, spot, duration)) return
        last = spot
        player.seekTo(spot)
    }

    /** The finger lifted at [atMs]; null: the drag came to nothing, the film goes on from where it was. */
    fun end(atMs: Long?) {
        val start = from ?: return
        from = null
        player.setScrubbingModeEnabled(false)
        player.seekTo(atMs ?: start)
    }

    companion object {
        /** Of the film's length, on either side of the finger. */
        private const val TOLERANCE = 0.02
        /** A drag to the very end must not end the film (and tick it, or start the next episode). */
        const val END_ROOM_MS = 5_000L
        private const val STEP_MIN_MS = 1_000L

        fun spot(targetMs: Long, durationMs: Long): Long = targetMs.coerceIn(0L, (durationMs - END_ROOM_MS).coerceAtLeast(0L))

        /** Whether [spot] is far enough from the one shown to be worth a picture: a 600th of the film, a second at least. */
        fun moves(last: Long, spot: Long, durationMs: Long): Boolean = last < 0 || abs(spot - last) >= maxOf(STEP_MIN_MS, durationMs / 600)
    }
}
