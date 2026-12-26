package com.fahadali.lumora.tv.player

import android.media.AudioDeviceInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerSoundTest {
    private val speaker = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER

    @Test fun onlyTheTvsOwnSpeakersAreDecodedFor() {
        assertTrue(SpeakerSound.speakersOnly(listOf(speaker)))
        assertTrue(SpeakerSound.speakersOnly(listOf(speaker, AudioDeviceInfo.TYPE_REMOTE_SUBMIX)))
    }

    @Test fun aSoundbarAReceiverOrAStickKeepsRealDolby() {
        for (t in listOf(AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC, AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
            assertFalse("$t", SpeakerSound.speakersOnly(listOf(speaker, t)))
        assertFalse("a stick in a TV", SpeakerSound.speakersOnly(listOf(AudioDeviceInfo.TYPE_HDMI)))
        assertFalse("nothing listed", SpeakerSound.speakersOnly(emptyList()))
    }

    @Test fun onlyWhatIsSurelyDecodedHere() {
        assertTrue(listOf("audio/ac3", "audio/eac3", "audio/eac3-joc").all(SpeakerSound::dolby))
        assertFalse("a film with no decoder for it would be silent", listOf("audio/ac4", "audio/vnd.dts.uhd;profile=p2", "audio/raw", null).any(SpeakerSound::dolby))
    }
}
