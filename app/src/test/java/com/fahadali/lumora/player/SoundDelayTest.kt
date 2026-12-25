package com.fahadali.lumora.player

import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class SoundDelayTest {
    private fun sinkAt(us: Long): AudioSink = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AudioSink::class.java)) { _, m, _ ->
        if (m.name == "getCurrentPositionUs") us else null
    } as AudioSink

    @Test fun thePictureFollowsTheSoundAndTheDelay() {
        var delay = 0L
        val sink = SoundDelay.Sink(sinkAt(5_000_000)) { delay }
        assertEquals("nothing set: nothing changed", 5_000_000, sink.getCurrentPositionUs(false))
        delay = 150
        assertEquals("later sound: the picture is ahead", 5_150_000, sink.getCurrentPositionUs(false))
        delay = -200
        assertEquals("a late soundbar: the picture waits", 4_800_000, sink.getCurrentPositionUs(false))
        assertEquals("not started yet stays not started", AudioSink.CURRENT_POSITION_NOT_SET, SoundDelay.Sink(sinkAt(AudioSink.CURRENT_POSITION_NOT_SET)) { 150 }.getCurrentPositionUs(false))
    }

    @Test fun stepsStopAtASecond() {
        assertEquals(25, SoundDelay.next(0, 1))
        assertEquals(-25, SoundDelay.next(0, -1))
        assertEquals(SoundDelay.MOST_MS, SoundDelay.next(SoundDelay.MOST_MS, 1))
        assertEquals(-SoundDelay.MOST_MS, SoundDelay.next(-SoundDelay.MOST_MS, -1))
        assertEquals(listOf("0\u00A0ms", "+75\u00A0ms", "\u2212150\u00A0ms"), listOf(0L, 75L, -150L).map(SoundDelay::label))
    }
}
