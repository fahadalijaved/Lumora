package com.fahadali.lumora.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.fahadali.lumora.data.db.ChannelEntity
import kotlin.math.abs

/**
 * The picture of one live channel with the sound of another (asked for on X, 2026-12: a match with your own
 * commentary). A second player without a picture; the first one goes silent as soon as the second is heard. Two
 * broadcasts are seldom level, so either can be held back ([moveBy]). Phone and TV; main thread.
 */
@UnstableApi
class OtherSound(
    private val context: Context,
    private val sources: StreamSourceFactory,
    private val main: Player,
    /** The other channel gave up: the first one's own sound is back. */
    private val onLost: (ChannelEntity) -> Unit,
) {
    private var player: ExoPlayer? = null
    private val handler = Handler(Looper.getMainLooper())

    /** The channel heard instead; null: the picture's own sound. */
    var channel: ChannelEntity? = null
        private set

    /** How much later than it arrived the sound plays against the picture (ms; negative: earlier). */
    var offsetMs = 0L
        private set

    /** The volume both would have (Bedtime fades it). */
    private var level = 1f

    /** Asked for and not made yet; the hold going on now, and when it ends. */
    private var pending = 0L
    private var holdingMain = false
    private var holdUntil = 0L

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!holdingMain) follow()
        }
    }

    private val settle = Runnable {
        val by = pending
        pending = 0
        if (by != 0L) hold(by)
    }

    private val release = Runnable {
        holdUntil = 0
        if (holdingMain) {
            holdingMain = false
            main.play()
        }
        follow()
    }

    fun start(ch: ChannelEntity, userAgent: String?) {
        stop()
        channel = ch
        val p = ExoPlayer.Builder(context)
            // The first player keeps the audio focus and the headset's buttons: this one only follows it.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)
            .build()
        player = p
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        p.volume = level
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // Heard: only now the first one goes quiet, so there is no silence while this one loads.
                if (isPlaying && player === p) main.volume = 0f
            }

            override fun onPlayerError(error: PlaybackException) {
                if (player !== p) return
                stop()
                onLost(ch)
            }
        })
        p.setMediaSource(sources.create(ch, userAgent))
        p.prepare()
        main.addListener(listener)
        follow()
    }

    /** Back to the picture's own sound. */
    fun stop() {
        if (player == null) return
        handler.removeCallbacksAndMessages(null)
        main.removeListener(listener)
        player?.release()
        player = null
        channel = null
        offsetMs = 0
        pending = 0
        holdUntil = 0
        if (holdingMain) {
            holdingMain = false
            main.play()
        }
        main.volume = level
    }

    /** The volume of what is heard. */
    fun setLevel(v: Float) {
        level = v
        val p = player
        if (p == null) main.volume = v else p.volume = v
    }

    /** The sound [ms] later (or earlier) than now; made once the taps stop. */
    fun moveBy(ms: Long) {
        if (player == null) return
        val to = (offsetMs + ms).coerceIn(-MAX_MS, MAX_MS)
        pending += to - offsetMs
        offsetMs = to
        handler.removeCallbacks(settle)
        handler.postDelayed(settle, SETTLE_MS)
    }

    /** Live streams can't be wound: what should come later waits for [by]. */
    private fun hold(by: Long) {
        // One hold at a time: the rest of one still going on is made good with this one.
        val now = android.os.SystemClock.uptimeMillis()
        val left = (holdUntil - now).coerceAtLeast(0) * if (holdingMain) -1 else 1
        val total = by + left
        handler.removeCallbacks(release)
        if (holdingMain && total >= 0) {
            holdingMain = false
            main.play()
        }
        holdUntil = now + abs(total)
        if (total < 0 && main.playWhenReady) {
            holdingMain = true
            player?.playWhenReady = true
            main.pause()
        } else {
            player?.playWhenReady = false
        }
        handler.postDelayed(release, abs(total))
    }

    /** Pausing or buffering the picture stops the sound with it, so they stay as far apart as they were. */
    private fun follow() {
        if (holdUntil > android.os.SystemClock.uptimeMillis()) return
        player?.playWhenReady = main.isPlaying
    }

    /** "+0.5 s", "−1.2 s", "0.0 s". */
    fun offsetLabel(): String = label(offsetMs)

    companion object {
        const val MAX_MS = 60_000L
        private const val SETTLE_MS = 450L

        internal fun label(ms: Long): String =
            (if (ms > 0) "+" else if (ms < 0) "\u2212" else "") + String.format(java.util.Locale.getDefault(), "%.1f s", abs(ms) / 1000f)
    }
}
