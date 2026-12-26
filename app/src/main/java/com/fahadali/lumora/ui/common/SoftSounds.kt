package com.fahadali.lumora.ui.common

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Lumora's own small sounds (asked for by the owner, 2026-12-25): a soft plucked note for each big card, another one for every card,
 * and a tick for a tap. Made here from sine waves, no files. Off until it is switched on (Settings > Appearance).
 *
 * They are the phone's interface sounds: its silent mode and system volume decide, they take no audio focus, and nothing is
 * played while anything else is (a trailer, music, a film cast away).
 */
internal object SoftSounds {
    const val KEY = "lumora_sounds"

    private val switched = mutableStateOf<Boolean?>(null)

    /** Read in a composition it follows the switch: LumoraTheme quiets Android's own click then (two sounds a tap, 2026-12-25). */
    fun on(context: Context): Boolean = switched.value ?: LumoraPrefs.prefs(context).getBoolean(KEY, false)

    fun set(context: Context, on: Boolean) {
        LumoraPrefs.prefs(context).edit { putBoolean(KEY, on) }
        switched.value = on
    }

    /** The big card number [index] came to the middle under a finger. */
    fun card(context: Context, index: Int) = play(context, noteOf(index))

    fun tap(context: Context) = play(context, TICK)

    /** Up the scale and down again, so neighbours are always one step apart, however many cards. */
    internal fun noteOf(index: Int): Int {
        val top = SCALE.size - 1
        val i = index.mod(top * 2)
        return top - abs(top - i)
    }

    private val line = Executors.newSingleThreadExecutor { r -> Thread(r, "soft-sounds").apply { isDaemon = true } }
    private val tracks = HashMap<Int, AudioTrack>()

    private fun play(context: Context, note: Int) {
        if (!on(context)) return
        val audio = context.applicationContext.getSystemService(AudioManager::class.java) ?: return
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.isMusicActive) return
        line.execute {
            try {
                android.util.Log.i("Lumora", "soft sound ${if (note == TICK) "tick" else "note $note"}")
                val t = tracks.getOrPut(note) { track(if (note == TICK) tick() else pluck(SCALE[note])) }
                if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
                t.reloadStaticData()
                t.play()
            } catch (_: RuntimeException) {
                // The phone has no track to give right now (said in more ways than one): a sound less, never a crash.
                tracks.remove(note)?.release()
            }
        }
    }

    private fun track(pcm: ShortArray): AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC)
        .setBufferSizeInBytes(pcm.size * 2)
        .build()
        .also { it.write(pcm, 0, pcm.size) }

    /** A soft string: the note, a little of its octave and twelfth, a quick start and a long fall to nothing. */
    internal fun pluck(hz: Double): ShortArray = wave(0.42, 0.2) { t ->
        (sin(2 * PI * hz * t) + 0.28 * sin(4 * PI * hz * t) * exp(-t / 0.05) + 0.1 * sin(6 * PI * hz * t) * exp(-t / 0.03)) * exp(-t / 0.1)
    }

    internal fun tick(): ShortArray = wave(0.05, 0.12) { t -> sin(2 * PI * 1_320 * t) * exp(-t / 0.008) }

    /** [seconds] of [shape] at [loud], eased in over 4 ms and out over the last 20 so neither end clicks. */
    private fun wave(seconds: Double, loud: Double, shape: (Double) -> Double): ShortArray {
        val n = (RATE * seconds).toInt()
        return ShortArray(n) { i ->
            val ease = min(1.0, min(i / (RATE * 0.004), (n - 1 - i) / (RATE * 0.02)))
            (shape(i.toDouble() / RATE) * ease * loud * Short.MAX_VALUE).toInt().coerceIn(-32_768, 32_767).toShort()
        }
    }

    /** Five-note scale from C5: any two of them sound well after each other. */
    internal val SCALE = doubleArrayOf(523.25, 587.33, 659.25, 783.99, 880.0, 1046.5, 1174.66)
    private const val TICK = -1
    private const val RATE = 44_100
}
