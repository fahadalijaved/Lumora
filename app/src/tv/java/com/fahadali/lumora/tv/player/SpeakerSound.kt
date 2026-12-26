package com.fahadali.lumora.tv.player

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.core.content.edit
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.preference.PreferenceManager

/**
 * Dolby for the TV's OWN speakers is decoded by us, never handed over raw (the owner's Xiaomi, 2026-12-25: every film's sound out
 * of step until a seek, in every app). Such a TV takes E-AC3 as it is and decodes it itself, and the clock it reports for that
 * path is wrong: measured there, 27,443 samples a second for 48,000, where its ordinary output said 48,005. The picture is
 * timed by that clock. Decoded here (the TV's separate Dolby decoders, or FFmpeg), the sound takes the ordinary output.
 *
 * With anything else connected (a soundbar or receiver on HDMI, optical, a stick in a TV: its output IS HDMI) nothing changes:
 * that gets real Dolby.
 */
@UnstableApi
internal object SpeakerSound {
    /** On: the TV may decode for its own speakers again (its Dolby effects; the sound may be out of step). */
    const val KEY = "tv_dolby_by_tv"

    fun byTv(context: Context) = PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY, false)

    fun setByTv(context: Context, on: Boolean) = PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY, on) }

    fun wrap(context: Context, sink: AudioSink): AudioSink = Decoded(sink) {
        !byTv(context) && speakersOnly(context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.map { it.type }.orEmpty())
    }

    /** Whether the TV's speakers are all there is to hear a film on. Nothing listed says nothing: then all stays as it was. */
    internal fun speakersOnly(types: List<Int>): Boolean =
        types.isNotEmpty() && types.all { it in OWN } && AudioDeviceInfo.TYPE_BUILTIN_SPEAKER in types

    /** The kinds whose clock was measured wrong, and that Lumora can decode anywhere. Others (DTS:X, AC-4) might have no decoder: silence. */
    internal fun dolby(mime: String?) = mime == MimeTypes.AUDIO_AC3 || mime == MimeTypes.AUDIO_E_AC3 || mime == MimeTypes.AUDIO_E_AC3_JOC

    private val OWN = setOf(
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, AudioDeviceInfo.TYPE_TELEPHONY,
        AudioDeviceInfo.TYPE_REMOTE_SUBMIX, AudioDeviceInfo.TYPE_BUS, AudioDeviceInfo.TYPE_TV_TUNER, AudioDeviceInfo.TYPE_FM,
    )

    /** Says it can't take sound that isn't decoded while [decodeHere]: the renderers then find a decoder for it. */
    private class Decoded(sink: AudioSink, private val decodeHere: () -> Boolean) : ForwardingAudioSink(sink) {
        private fun ours(format: Format) = dolby(format.sampleMimeType) && decodeHere()

        override fun supportsFormat(format: Format): Boolean = !ours(format) && super.supportsFormat(format)

        override fun getFormatSupport(format: Format): Int = if (ours(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)
    }
}
