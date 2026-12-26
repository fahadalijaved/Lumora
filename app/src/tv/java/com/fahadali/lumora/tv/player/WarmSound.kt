package com.fahadali.lumora.tv.player

import android.os.Handler
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player

/**
 * A film's sound started twice when it goes out raw (Dolby to a soundbar or receiver), the first time unheard behind the loading cover (the owner, 2026-12-25: "on almost all apps on
 * tv ... if i load a movie sometimes audio is ahead or behind. And scrolling a few seconds back fixes it").
 *
 * The picture is timed by what the TV says of the sound it is putting out. While its sound path wakes up (a soundbar, a switch to
 * Dolby) that answer can be wrong, and the player goes on from it. A seek cures it because it throws the audio output away and
 * makes a new one on a path that is awake by then. So: play on for [WARM_MS] silently under the cover, go back to where it
 * started (all of it is loaded), and only then is the film shown.
 */
internal class WarmSound(private val player: Player, private val handler: Handler) {
    private var then: (() -> Unit)? = null
    private var from = 0L
    private var began = 0L
    private var volume = 1f
    private var back = false
    private var played = 0L
    private var lastTime = 0L
    private var lastAt = 0L
    private var raw: () -> Boolean = { true }

    val running: Boolean get() = then != null

    /**
     * The stream is ready under its cover: [done] once the film may be seen (at once when it isn't playing, a moment later when
     * its sound isn't [raw]: which it is, is known just after the stream is ready).
     */
    fun begin(raw: () -> Boolean, done: () -> Unit) {
        if (running) return
        if (!player.playWhenReady || !player.isCurrentMediaItemSeekable) return done()
        then = done
        from = player.currentPosition
        began = SystemClock.elapsedRealtime()
        back = false
        played = 0
        lastTime = began
        lastAt = from
        this.raw = raw
        volume = player.volume
        player.volume = 0f
        handler.postDelayed(tick, TICK_MS)
    }

    /** The cover went for another reason (an error, another film), or the player closes. */
    fun cancel() {
        if (!running) return
        then = null
        handler.removeCallbacks(tick)
        if (!back) player.volume = volume
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            val at = player.currentPosition
            val now = SystemClock.elapsedRealtime()
            // By the time it played, not by its position: a sound delay moves that by up to a second at the start.
            if (player.isPlaying) played += now - lastTime
            lastTime = now
            val jumped = kotlin.math.abs(at - lastAt) > JUMP_MS
            lastAt = at
            when (if (!back && !raw()) Step.SHOW else step(back, player.isPlaying, player.playWhenReady, player.playbackState == Player.STATE_READY, played, jumped, now - began)) {
                Step.WAIT -> handler.postDelayed(this, TICK_MS)
                Step.GO_BACK -> {
                    back = true
                    player.seekTo(from)
                    player.volume = volume
                    handler.postDelayed(this, TICK_MS)
                }
                Step.SHOW -> {
                    Log.i("Lumora", "sound start: ${SystemClock.elapsedRealtime() - began} ms, ${if (back) "started again" else "left as it was"}")
                    if (!back) player.volume = volume
                    val show = then
                    then = null
                    show?.invoke()
                }
            }
        }
    }

    internal enum class Step { WAIT, GO_BACK, SHOW }

    internal companion object {
        /** As long as a sound path needs to wake: Media3 itself trusts the TV's clock after half a second. */
        const val WARM_MS = 800L
        /** However slow the TV, the film isn't kept back longer than this. */
        const val MOST_MS = 4_000L
        private const val TICK_MS = 50L
        /** Further than any sound delay: the viewer jumped. */
        private const val JUMP_MS = 3_000L

        /** [playedMs]: how long it has played. A pause or a jump by the viewer ends it: the film is theirs. */
        fun step(back: Boolean, playing: Boolean, wanted: Boolean, ready: Boolean, playedMs: Long, jumped: Boolean, tookMs: Long): Step = when {
            !wanted || tookMs >= MOST_MS -> Step.SHOW
            back -> if (ready) Step.SHOW else Step.WAIT
            jumped -> Step.SHOW
            playing && playedMs >= WARM_MS -> Step.GO_BACK
            else -> Step.WAIT
        }
    }
}
