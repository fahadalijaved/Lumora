package com.fahadali.lumora.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/**
 * The sound moved against the picture, by hand and while watching (a soundbar or Bluetooth that is always a little late). The
 * picture is timed by where the sound says it is: a delay is added to that, so with a positive one the picture runs ahead
 * and the sound comes later; with a negative one the picture waits for a sound that is late.
 */
object SoundDelay {
    const val STEP_MS = 25L
    const val MOST_MS = 1_000L

    fun next(now: Long, direction: Int): Long = (now + direction * STEP_MS).coerceIn(-MOST_MS, MOST_MS)

    /** "0 ms", "+75 ms", "−150 ms" (a real minus: it lines up with the plus; the number and its "ms" stay on one line). */
    fun label(ms: Long): String = when {
        ms > 0 -> "+$ms\u00A0ms"
        ms < 0 -> "\u2212${-ms}\u00A0ms"
        else -> "0\u00A0ms"
    }

    @OptIn(UnstableApi::class)
    internal class Sink(sink: AudioSink, private val delayMs: () -> Long) : ForwardingAudioSink(sink) {
        override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
            val at = super.getCurrentPositionUs(sourceEnded)
            return if (at == AudioSink.CURRENT_POSITION_NOT_SET) at else at + delayMs() * 1_000
        }
    }
}
