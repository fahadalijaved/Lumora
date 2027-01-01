package com.fahadali.lumora.player

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.preference.PreferenceManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Even sound: voices you can follow on the phone's speaker without riding the volume.
 *
 * - Dialogue: a surround mix is folded onto the front pair with the centre (the voices) lifted and
 *   the surrounds / LFE lowered; stereo gets its middle lifted against its sides.
 * - Night: a gentle compressor (loud scenes down, quiet ones up) and a 1-4 kHz presence lift.
 * - Level channels: a live channel's loudness is measured over its first ~20 s of sound and evened
 *   from then on (kept per stream, cut or lifted a few dB, refined on every visit).
 * - Auto: dialogue + night on the phone's own speaker, the untouched mix on headphones / Buds.
 *
 * It's all one audio processor in the player's sink ([Output.renderersFactory]): the same on every
 * Android version, no AudioEffect. The channel count never changes (folded channels are silenced,
 * not dropped), so a change of mode or route never rebuilds the audio track, and headphones keep
 * the real surround channels for spatial audio. Main thread only (the processor has its own).
 */
@androidx.annotation.OptIn(UnstableApi::class)
class EvenSound(context: Context) {
    enum class Mode(val pref: String) {
        OFF("off"), AUTO("auto"), DIALOGUE("dialogue"), NIGHT("night");

        companion object {
            fun of(pref: String?) = entries.firstOrNull { it.pref == pref } ?: OFF
        }
    }

    private val app = context.applicationContext
    private val prefs = PreferenceManager.getDefaultSharedPreferences(app)
    private val levels = app.getSharedPreferences(LEVELS_FILE, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private val outputs = mutableListOf<Output>()

    /** Settings › Playback › Even sound, and the player's Sound panel (one setting). */
    var mode: Mode
        get() = Mode.of(prefs.getString(KEY_MODE, Mode.OFF.pref))
        set(value) {
            prefs.edit { putString(KEY_MODE, value.pref) }
            outputs.forEach { it.apply() }
        }

    var levelChannels: Boolean
        get() = prefs.getBoolean(KEY_LEVEL, false)
        set(value) {
            prefs.edit { putBoolean(KEY_LEVEL, value) }
            outputs.forEach { it.restartLevel() }
        }

    /** Bedtime armed (BedtimeController): Night on, whatever the mode. */
    var bedtime = false
        set(value) {
            if (field == value) return
            field = value
            outputs.forEach { it.apply() }
        }

    /** Headphones, Buds, a Bluetooth speaker, a TV over HDMI: anything but the phone's own speaker. */
    var headphones = false
        private set

    /** Bluetooth is late by its own nature: its delay is kept apart from the speaker's and the cable's. */
    var bluetooth = false
        private set

    /** How much later (or, below 0, earlier) the sound comes than the picture ([SoundDelay]), for what is listened with now. */
    var delayMs: Long
        get() = prefs.getLong(if (bluetooth) KEY_DELAY_BLUETOOTH else KEY_DELAY, 0L)
        set(value) {
            prefs.edit { putLong(if (bluetooth) KEY_DELAY_BLUETOOTH else KEY_DELAY, value) }
            delayNow = value
        }

    /** [delayMs] as the playback thread reads it. */
    @Volatile private var delayNow = 0L

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = route()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = route()
    }

    fun start() {
        runCatching { audio?.registerAudioDeviceCallback(devices, main) }
        route()
    }

    fun stop() {
        runCatching { audio?.unregisterAudioDeviceCallback(devices) }
    }

    private fun route() {
        val outs = runCatching { audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()
        headphones = outs.any { it.type in ELSEWHERE }
        bluetooth = outs.any { it.type in BLUETOOTH }
        delayNow = delayMs
        outputs.forEach { it.apply() }
    }

    /** One player's sound (multi-view has one per tile). */
    /** [sink]: what a player puts round its audio sink (the TV: SpeakerSound); as it is without one. */
    fun output(sink: (AudioSink) -> AudioSink = { it }): Output = Output(sink).also { outputs += it; it.apply() }

    fun remove(output: Output) {
        outputs -= output
    }

    inner class Output internal constructor(private val wrap: (AudioSink) -> AudioSink) {
        internal val processor = EvenSoundProcessor { token, loudness -> main.post { measured(token, loudness) } }
        /** Hears the voices, for subtitles out of step ([SubtitleLineUp]). */
        val ear = SpeechEar()
        private var key: String? = null
        private var live = false
        private var token = 0

        /** The player's renderers, with Even sound in their audio sink. */
        val renderersFactory: DefaultRenderersFactory = object : DefaultRenderersFactory(app) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                wrap(EarSink(SoundDelay.Sink(DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf<AudioProcessor>(processor))
                    .build()) { delayNow }, ear))
        }

        /** A new stream ([url]; levelled when it's a [live] channel). The same one again (a retry) carries on. */
        fun play(url: String?, live: Boolean) {
            val k = url?.let(::levelKey)
            if (k == key && live == this.live) return
            key = k
            this.live = live
            restartLevel()
        }

        internal fun restartLevel() {
            val k = key
            val on = levelChannels && live && k != null
            token++
            processor.levelDb = if (on && k != null) storedLoudness(k)?.let(EvenSoundDsp::levelGainDb) ?: 0f else 0f
            processor.measureToken = if (on) token else 0
        }

        internal fun apply() {
            val speaker = !headphones
            val m = mode
            processor.dialogue = m == Mode.DIALOGUE || (m == Mode.AUTO && speaker)
            processor.night = m == Mode.NIGHT || (m == Mode.AUTO && speaker) || bedtime
        }

        private fun measured(t: Int, loudness: Float) {
            if (t != token) return
            val k = key ?: return
            // Later visits refine it (a channel's loudness moves with its programmes).
            val blended = storedLoudness(k)?.let { it * 0.6f + loudness * 0.4f } ?: loudness
            store(k, blended)
            if (levelChannels && live) processor.levelDb = EvenSoundDsp.levelGainDb(blended)
        }
    }

    /** No stream urls on disk (they carry log-ins): a short hash of it. */
    private fun levelKey(url: String): String =
        MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    private fun storedLoudness(k: String): Float? = levels.getString(k, null)?.substringBefore(';')?.toFloatOrNull()

    private fun store(k: String, loudness: Float) {
        val day = System.currentTimeMillis() / 86_400_000L
        levels.edit { putString(k, "$loudness;$day") }
        val all = levels.all
        if (all.size > MAX_LEVELS) {
            val oldest = all.entries.sortedBy { (it.value as? String)?.substringAfter(';')?.toLongOrNull() ?: 0L }
            levels.edit { oldest.take(all.size - MAX_LEVELS + 100).forEach { remove(it.key) } }
        }
    }

    companion object {
        const val KEY_MODE = "even_sound"
        const val KEY_DELAY = "sound_delay_ms"
        const val KEY_DELAY_BLUETOOTH = "sound_delay_bluetooth_ms"

        /** A2DP, a hearing aid, and LE Audio's headset, speaker and broadcast (by number: newer than minSdk). */
        private val BLUETOOTH = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 23, 26, 27, 30)
        const val KEY_LEVEL = "even_sound_level"
        private const val LEVELS_FILE = "even_sound_levels"
        private const val MAX_LEVELS = 600

        /** Outputs that aren't the phone's speaker (they get the untouched mix in Auto). */
        private val ELSEWHERE = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC,
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST,
            AudioDeviceInfo.TYPE_HDMI_EARC,
        )
    }
}

/**
 * Media3's side of [EvenSound]: 16-bit or float PCM in, the same format out, through
 * [EvenSoundDsp]. Its settings are written from the main thread and read on the playback thread.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class EvenSoundProcessor(private val onMeasured: (token: Int, loudnessDb: Float) -> Unit) : BaseAudioProcessor() {
    @Volatile var dialogue = false
    @Volatile var night = false
    @Volatile var levelDb = 0f
    /** Not 0: measure this stream's loudness and report it with this token. */
    @Volatile var measureToken = 0

    private var dsp: EvenSoundDsp? = null
    private var scratch = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val pcm = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT || inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        // Anything else passes by untouched (never an error: that would stop playback).
        if (!pcm || inputAudioFormat.channelCount !in 1..8 || inputAudioFormat.sampleRate <= 0) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val start = inputBuffer.position()
        val limit = inputBuffer.limit()
        val size = limit - start
        if (size <= 0) return
        val format = inputAudioFormat
        val d = dsp ?: EvenSoundDsp(format.sampleRate, format.channelCount).also { dsp = it }
        d.dialogue = dialogue
        d.night = night
        d.levelDb = levelDb
        d.measure(measureToken)
        val out = replaceOutputBuffer(size)
        if (d.idle) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val src = if (inputBuffer.order() == ByteOrder.nativeOrder()) inputBuffer else inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        val float = format.encoding == C.ENCODING_PCM_FLOAT
        val samples = size / if (float) 4 else 2
        if (scratch.size < samples) scratch = FloatArray(samples)
        val s = scratch
        if (float) for (i in 0 until samples) s[i] = src.getFloat(start + i * 4)
        else for (i in 0 until samples) s[i] = src.getShort(start + i * 2) / 32768f
        inputBuffer.position(limit)
        d.process(s, samples / format.channelCount)
        if (float) for (i in 0 until samples) out.putFloat(s[i])
        else for (i in 0 until samples) out.putShort((s[i] * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
        out.flip()
        d.takeResult()?.let { (token, db) -> onMeasured(token, db) }
    }

    override fun onFlush() {
        val f = inputAudioFormat
        dsp = dsp?.takeIf { it.sampleRate == f.sampleRate && it.channels == f.channelCount }?.also { it.reset() }
    }

    override fun onReset() {
        dsp = null
        scratch = FloatArray(0)
    }
}

/**
 * The sums behind [EvenSound], on interleaved float frames (-1..1), in place. No Android or Media3
 * in here (unit tested). Every change is ramped, so switching never clicks.
 */
class EvenSoundDsp(val sampleRate: Int, val channels: Int) {
    var dialogue = false
    var night = false
    /** Channel levelling, cut (-) or lift (+), in dB. */
    var levelDb = 0f

    private val roles = rolesFor(channels)
    /** Stereo or a known surround layout: something to fold. */
    private val foldable = channels == 2 || roles != null
    private val surround = roles?.let { r -> SURROUND / sqrt(max(1, r.count { it == SL }).toFloat()) } ?: 0f

    // What's applied now (ramped towards the settings above).
    private var dlg = 0f
    private var nt = 0f
    private var lvl = 0f
    private val fadeStep = 1f / (FADE_S * sampleRate)
    private val levelStep = LEVEL_DB_PER_S / sampleRate

    private val presence = if (sampleRate >= 8_000) Array(channels) { Biquad.peaking(sampleRate, 2_500.0, 0.8, PRESENCE_DB) } else null
    private val detectorHp = Array(channels) { Biquad.highPass(sampleRate, 120.0, 0.707) }
    private var env = 0f
    private val attack = (1 - exp(-1.0 / (0.010 * sampleRate))).toFloat()
    private val release = (1 - exp(-1.0 / (0.250 * sampleRate))).toFloat()
    private var gain = 1f
    private var gainFrames = 0
    private var peak = 0f
    private val peakRelease = exp(-1.0 / (0.120 * sampleRate)).toFloat()

    // Loudness meter (levelling): 100 ms blocks, silence left out, ~20 s of sound.
    private var meterToken = 0
    private var meterDone = true
    private val meterHp = Array(channels) { Biquad.highPass(sampleRate, 120.0, 0.707) }
    private val blockFrames = max(1, sampleRate / 10)
    private var blockPos = 0
    private var blockSum = 0.0
    private var keptBlocks = 0
    private var keptSum = 0.0
    private var result: Pair<Int, Float>? = null

    /** Nothing to do: the samples can go through untouched. */
    val idle: Boolean
        get() = !dialogue && !night && levelDb == 0f && dlg == 0f && nt == 0f && lvl == 0f && meterDone

    /** Starts measuring for [token] (0 = don't); the same token again carries on. */
    fun measure(token: Int) {
        if (token == meterToken) return
        meterToken = token
        meterDone = token == 0
        blockPos = 0; blockSum = 0.0; keptBlocks = 0; keptSum = 0.0
        meterHp.forEach { it.reset() }
    }

    /** The finished measurement (token to loudness dB), once. */
    fun takeResult(): Pair<Int, Float>? = result.also { result = null }

    /** The next samples start a stream: no fades, everything straight at its setting. */
    private var snap = true

    /** After a seek / a new stream: the filters and followers start afresh (the settings stay). */
    fun reset() {
        presence?.forEach { it.reset() }
        detectorHp.forEach { it.reset() }
        env = 0f
        peak = 0f
        gainFrames = 0
        snap = true
    }

    fun process(buf: FloatArray, frames: Int) {
        val n = channels
        var i = 0
        // Never a stale gain from before an idle spell.
        gainFrames = 0
        // A zapped-to channel plays at its own level from its first sound (the sound breaks there
        // anyway, so nothing clicks); changes while it plays are ramped.
        if (snap) {
            snap = false
            dlg = if (dialogue && foldable) 1f else 0f
            nt = if (night) 1f else 0f
            lvl = levelDb
        }
        for (f in 0 until frames) {
            dlg = toward(dlg, if (dialogue && foldable) 1f else 0f, fadeStep)
            nt = toward(nt, if (night) 1f else 0f, fadeStep)
            if (lvl != levelDb) lvl = toward(lvl, levelDb, levelStep)

            if (!meterDone) meter(buf, i)
            if (dlg > 0f) fold(buf, i)
            if (nt > 0f) {
                presence?.let { eq -> for (c in 0 until n) { val x = buf[i + c]; buf[i + c] = x + nt * (eq[c].run(x) - x) } }
                // The night compressor listens to the summed power without the bass (no pumping).
                var p = 0f
                for (c in 0 until n) {
                    if (roles != null && roles[c] == LFE) continue
                    val h = detectorHp[c].run(buf[i + c])
                    p += h * h
                }
                if (n == 1) p *= 2f
                env += (if (p > env) attack else release) * (p - env)
            }
            if (gainFrames-- <= 0) {
                gainFrames = GAIN_EVERY
                val comp = if (nt > 0f) nt * nightGainDb(10f * log10(env + 1e-10f)) else 0f
                gain = dbToGain(comp + lvl)
            }
            if (gain != 1f) for (c in 0 until n) buf[i + c] *= gain
            // Only when something lifts the level: never let it clip.
            if (dlg > 0f || nt > 0f || lvl > 0f) {
                var m = 0f
                for (c in 0 until n) m = max(m, abs(buf[i + c]))
                peak = max(m, peak * peakRelease)
                if (peak > LIMIT) {
                    val g = LIMIT / peak
                    for (c in 0 until n) buf[i + c] *= g
                }
            }
            i += n
        }
    }

    /** The dialogue fold, crossfaded by [dlg]: front pair = the mix, the other channels silent. */
    private fun fold(b: FloatArray, i: Int) {
        val l: Float
        val r: Float
        if (channels == 2) {
            val mid = (b[i] + b[i + 1]) * 0.5f
            val side = (b[i] - b[i + 1]) * 0.5f
            l = MID * mid + SIDE * side
            r = MID * mid - SIDE * side
        } else {
            val ro = roles ?: return
            var ll = 0f
            var rr = 0f
            for (c in 0 until channels) {
                val x = b[i + c]
                when (ro[c]) {
                    L -> ll += FRONT * x
                    R -> rr += FRONT * x
                    C -> { ll += CENTRE * x; rr += CENTRE * x }
                    LFE -> { ll += LFE_W * x; rr += LFE_W * x }
                    SL -> ll += surround * x
                    SR -> rr += surround * x
                    BC -> { ll += BACK * x; rr += BACK * x }
                }
            }
            l = ll
            r = rr
        }
        val d = dlg
        b[i] += d * (l - b[i])
        b[i + 1] += d * (r - b[i + 1])
        for (c in 2 until channels) b[i + c] *= 1f - d
    }

    private fun meter(b: FloatArray, i: Int) {
        var p = 0.0
        for (c in 0 until channels) {
            if (roles != null && roles[c] == LFE) continue
            val x = meterHp[c].run(b[i + c])
            p += (x * x).toDouble()
        }
        // Mono plays on both speakers.
        if (channels == 1) p *= 2
        blockSum += p
        if (++blockPos < blockFrames) return
        val power = blockSum / blockPos
        if (power > GATE_POWER) { keptBlocks++; keptSum += power }
        blockPos = 0
        blockSum = 0.0
        if (keptBlocks >= MEASURE_BLOCKS) {
            result = meterToken to (10 * log10(keptSum / keptBlocks)).toFloat()
            meterDone = true
        }
    }

    internal class Biquad(private val b0: Float, private val b1: Float, private val b2: Float, private val a1: Float, private val a2: Float) {
        private var z1 = 0f
        private var z2 = 0f

        fun run(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }

        fun reset() { z1 = 0f; z2 = 0f }

        companion object {
            /** RBJ cookbook peaking EQ. */
            fun peaking(fs: Int, f0: Double, q: Double, gainDb: Double): Biquad {
                val a = 10.0.pow(gainDb / 40)
                val w = 2 * PI * f0 / fs
                val alpha = sin(w) / (2 * q)
                val cs = cos(w)
                val a0 = 1 + alpha / a
                return Biquad(
                    ((1 + alpha * a) / a0).toFloat(), (-2 * cs / a0).toFloat(), ((1 - alpha * a) / a0).toFloat(),
                    (-2 * cs / a0).toFloat(), ((1 - alpha / a) / a0).toFloat(),
                )
            }

            /** RBJ cookbook high-pass. */
            fun highPass(fs: Int, f0: Double, q: Double): Biquad {
                val w = 2 * PI * f0 / fs
                val alpha = sin(w) / (2 * q)
                val cs = cos(w)
                val a0 = 1 + alpha
                return Biquad(
                    ((1 + cs) / 2 / a0).toFloat(), (-(1 + cs) / a0).toFloat(), ((1 + cs) / 2 / a0).toFloat(),
                    (-2 * cs / a0).toFloat(), ((1 - alpha) / a0).toFloat(),
                )
            }
        }
    }

    companion object {
        // Channel roles, in the order Android / Media3 interleave them for each count.
        internal const val L = 0
        internal const val R = 1
        internal const val C = 2
        internal const val LFE = 3
        internal const val SL = 4
        internal const val SR = 5
        internal const val BC = 6

        internal fun rolesFor(n: Int): IntArray? = when (n) {
            3 -> intArrayOf(L, R, C)
            4 -> intArrayOf(L, R, SL, SR)
            5 -> intArrayOf(L, R, C, SL, SR)
            6 -> intArrayOf(L, R, C, LFE, SL, SR)
            7 -> intArrayOf(L, R, C, LFE, SL, SR, BC)
            8 -> intArrayOf(L, R, C, LFE, SL, SR, SL, SR)
            else -> null
        }

        // The dialogue fold: centre (voices) up, the rest down (a phone speaker can't do LFE anyway).
        internal const val CENTRE = 1.0f
        internal const val FRONT = 0.7f
        internal const val SURROUND = 0.5f
        internal const val LFE_W = 0.2f
        internal const val BACK = 0.35f
        // Stereo: the middle (voices) a touch up, the sides down.
        internal const val MID = 1.12f
        internal const val SIDE = 0.5f

        private const val PRESENCE_DB = 3.0
        private const val FADE_S = 0.08f
        private const val LEVEL_DB_PER_S = 6f
        private const val GAIN_EVERY = 16
        /** The peak limiter's ceiling (about -1 dBFS). */
        internal const val LIMIT = 0.9f

        private const val GATE_POWER = 1e-6
        private const val MEASURE_BLOCKS = 200
        /** What levelling aims for (this meter's dB, about -20 LUFS). */
        private const val TARGET_DB = -20f

        /** The gain that brings a measured loudness to the target, within -9..+6 dB. */
        fun levelGainDb(loudnessDb: Float): Float = (TARGET_DB - loudnessDb).coerceIn(-9f, 6f)

        /** Night: a soft-knee 3:1 above -30 dB, +6 dB for the quiet parts (not for near silence). */
        fun nightGainDb(levelDb: Float): Float {
            val makeup = 6f * ((levelDb + 65f) / 10f).coerceIn(0f, 1f)
            return makeup + compressorGainDb(levelDb, -30f, 3f, 10f)
        }

        /** A soft-knee compressor's gain (dB, <= 0) for a level [levelDb]. */
        fun compressorGainDb(levelDb: Float, thresholdDb: Float, ratio: Float, kneeDb: Float): Float {
            val over = levelDb - thresholdDb
            val slope = 1f / ratio - 1f
            return when {
                2 * over < -kneeDb -> 0f
                2 * abs(over) <= kneeDb -> slope * (over + kneeDb / 2).let { it * it } / (2 * kneeDb)
                else -> slope * over
            }
        }

        internal fun dbToGain(db: Float): Float = if (db == 0f) 1f else 10f.pow(db / 20f)

        private fun toward(v: Float, target: Float, step: Float): Float = when {
            v < target -> minOf(target, v + step)
            v > target -> maxOf(target, v - step)
            else -> v
        }
    }
}
