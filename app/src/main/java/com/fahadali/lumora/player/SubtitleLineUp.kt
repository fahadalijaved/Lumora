package com.fahadali.lumora.player

import android.content.SharedPreferences
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.fahadali.lumora.data.Transcript
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Hands the decoded sound to [ear] on its way out, with the film's time. Sound that goes out as it is (to a soundbar) can't be heard. */
@OptIn(UnstableApi::class)
internal class EarSink(sink: AudioSink, private val ear: SpeechEar) : ForwardingAudioSink(sink) {
    private var format: Format? = null
    private var last = C.TIME_UNSET

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        format = inputFormat.takeIf { it.sampleMimeType == MimeTypes.AUDIO_RAW && (it.pcmEncoding == C.ENCODING_PCM_16BIT || it.pcmEncoding == C.ENCODING_PCM_FLOAT) }
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val f = format
        // The same buffer comes again until the sink has room for it.
        if (f != null && ear.on && presentationTimeUs != last) {
            last = presentationTimeUs
            runCatching { listen(buffer, presentationTimeUs, f) }
        }
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    private fun listen(buffer: ByteBuffer, timeUs: Long, f: Format) {
        val float = f.pcmEncoding == C.ENCODING_PCM_FLOAT
        val size = if (float) 4 else 2
        val channels = f.channelCount
        if (channels < 1 || f.sampleRate <= 0) return
        val b = buffer.duplicate().order(ByteOrder.nativeOrder())
        val start = b.position()
        fun at(i: Int) = if (float) b.getFloat(start + i * 4) else b.getShort(start + i * 2) / 32768f
        // A surround film speaks out of its centre (the third channel); a stereo one out of both.
        val voice: (Int) -> Float = if (channels >= 6) { i -> at(i * channels + 2) } else if (channels == 1) { i -> at(i) } else { i -> (at(i * channels) + at(i * channels + 1)) / 2 }
        // The player counts from a start of its own, a whole number of these.
        ear.hear(timeUs % PLAYER_START_US, b.remaining() / (size * channels), f.sampleRate, voice)
    }

    override fun flush() {
        last = C.TIME_UNSET
        super.flush()
    }

    private companion object { const val PLAYER_START_US = 1_000_000_000_000L }
}

/**
 * Subtitles that came from an addon and are out of step line themselves up: the film is listened to while it plays
 * ([SpeechEar]), and once their place is sure ([SpeechMatch], the same answer twice) they are moved there, one time. Not sure:
 * they stay as they came. Never touched: the film's own, those made for exactly this file, and any moved by hand. What was
 * found is kept for the next time with this file. Main thread.
 */
class SubtitleLineUp(private val scope: CoroutineScope, private val ear: SpeechEar, private val prefs: SharedPreferences, private val host: Host) {
    interface Host {
        /** The subtitles showing when they may be moved: their track's id; null: none, the film's own, or moved by hand. */
        fun showing(): String?
        /** What both are known by next time. */
        fun known(id: String): String?
        suspend fun lines(id: String): List<Transcript.Line>?
        fun move(id: String, laterMs: Long, scale: Double)
    }

    private var job: Job? = null
    private var film: String? = null
    /** Done with these (moved, or found in step). */
    private val done = HashSet<String>()
    private var lines: Pair<String, List<Transcript.Line>>? = null
    private var before: SpeechMatch.Found? = null

    /** Another film, or another source of it. The same one again (its subtitles changed): what was heard stays. */
    fun film(url: String?) {
        if (url == film) return
        film = url
        ear.clear()
        done.clear()
        lines = null
        before = null
    }

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            while (true) {
                delay(if (lines == null) 3_000 else LOOK_MS)
                look()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        ear.on = false
    }

    private suspend fun look() {
        val id = host.showing()?.takeIf { it !in done && prefs.getBoolean(KEY_ON, true) }
        ear.on = id != null
        if (id == null) return
        val key = host.known(id)
        if (lines?.first != id) {
            before = null
            val kept = key?.let(::kept)
            if (kept != null) {
                done += id
                move(id, kept.first, kept.second)
                return
            }
            lines = id to (host.lines(id) ?: emptyList())
        }
        val said = lines?.second.orEmpty()
        val levels = ear.heard()
        if (said.isEmpty() || SpeechMatch.heardS(levels) > MOST_S) {
            done += id
            return
        }
        val playing = film
        val found = withContext(Dispatchers.Default) { SpeechMatch.find(levels, said) }
        // Somebody moved them, or chose others, meanwhile.
        if (film != playing || host.showing() != id) return
        val last = before
        before = found
        if (found == null || last == null || last.scale != found.scale || abs(last.laterMs - found.laterMs) > SAME_MS) return
        done += id
        com.fahadali.lumora.data.PerfLog.log("subtitles lined up: ${found.laterMs} ms, x${found.scale}, r ${found.r}, lead ${found.lead}")
        if (key != null) keep(key, found)
        move(id, found.laterMs, found.scale)
    }

    private fun move(id: String, laterMs: Long, scale: Double) {
        // As good as right: a pause in the film is worse.
        if (scale == 1.0 && abs(laterMs) < SMALL_MS) return
        host.move(id, laterMs, scale)
    }

    private fun all() = prefs.getString(KEY_KEPT, null).orEmpty().split('\n').filter { it.isNotEmpty() }

    private fun kept(key: String): Pair<Long, Double>? = all().firstOrNull { it.startsWith("$key ") }?.split(' ')?.let { p ->
        (p.getOrNull(1)?.toLongOrNull() ?: return null) to (p.getOrNull(2)?.toDoubleOrNull() ?: return null)
    }

    private fun keep(key: String, f: SpeechMatch.Found) = prefs.edit {
        putString(KEY_KEPT, (listOf("$key ${f.laterMs} ${f.scale}") + all().filterNot { it.startsWith("$key ") }).take(MOST_KEPT).joinToString("\n"))
    }

    companion object {
        const val KEY_ON = "subtitles_line_up"
        private const val KEY_KEPT = "subtitles_lined_up"
        private const val LOOK_MS = 20_000L
        private const val SAME_MS = 350L
        private const val SMALL_MS = 400L
        /** Listened this long and still not sure: it won't be. */
        private const val MOST_S = 20 * 60
        private const val MOST_KEPT = 200

        /** Two things as one word for [Host.known]; their addresses (with logins in them) never end up in the settings. */
        fun word(vararg parts: String): String = java.security.MessageDigest.getInstance("SHA-256").digest(parts.joinToString("\n").toByteArray())
            .take(9).joinToString("") { "%02x".format(it) }
    }
}
