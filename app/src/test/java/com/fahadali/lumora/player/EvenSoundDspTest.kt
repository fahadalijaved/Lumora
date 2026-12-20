package com.fahadali.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class EvenSoundDspTest {
    private val rate = 48_000

    /** [seconds] of frames from [fill] (frame, channel), run through [dsp]. */
    private fun run(dsp: EvenSoundDsp, seconds: Float, fill: (Int, Int) -> Float): FloatArray {
        val n = dsp.channels
        val frames = (rate * seconds).toInt()
        val buf = FloatArray(frames * n) { i -> fill(i / n, i % n) }
        dsp.process(buf, frames)
        return buf
    }

    private fun tone(frame: Int, hz: Double, amp: Double) = (amp * sin(2 * PI * hz * frame / rate)).toFloat()

    @Test
    fun idleUntilSomethingIsOn() {
        val d = EvenSoundDsp(rate, 2)
        assertTrue(d.idle)
        d.dialogue = true
        assertFalse(d.idle)
    }

    @Test
    fun surroundFoldsOntoTheFrontPairWithTheCentreUp() {
        val d = EvenSoundDsp(rate, 6).apply { dialogue = true }
        // A voice in the centre only.
        val out = run(d, 0.2f) { _, c -> if (c == 2) 0.5f else 0f }
        val last = out.size - 6
        assertEquals(0.5f * EvenSoundDsp.CENTRE, out[last], 1e-4f)
        assertEquals(out[last], out[last + 1], 1e-6f)
        for (c in 2 until 6) assertEquals(0f, out[last + c], 1e-6f)
    }

    @Test
    fun surroundsGoToTheirSideAndDown() {
        val d = EvenSoundDsp(rate, 6).apply { dialogue = true }
        val out = run(d, 0.2f) { _, c -> if (c == 4) 0.5f else 0f } // left surround
        val last = out.size - 6
        assertEquals(0.5f * EvenSoundDsp.SURROUND, out[last], 1e-4f)
        assertEquals(0f, out[last + 1], 1e-6f)
    }

    @Test
    fun sevenOneSharesTheSurroundWeight() {
        val d = EvenSoundDsp(rate, 8).apply { dialogue = true }
        // Back + side surrounds share one surround's weight (by power), so 7.1 isn't louder behind.
        val out = run(d, 0.2f) { _, c -> if (c == 4 || c == 6) 0.5f else 0f }
        assertEquals(0.5f * EvenSoundDsp.SURROUND * 2 / kotlin.math.sqrt(2f), out[out.size - 8], 1e-4f)
    }

    @Test
    fun stereoMiddleUpSidesDown() {
        val centred = run(EvenSoundDsp(rate, 2).apply { dialogue = true }, 0.2f) { _, _ -> 0.4f }
        assertEquals(0.4f * EvenSoundDsp.MID, centred[centred.size - 2], 1e-4f)
        val wide = run(EvenSoundDsp(rate, 2).apply { dialogue = true }, 0.2f) { _, c -> if (c == 0) 0.4f else -0.4f }
        assertEquals(0.4f * EvenSoundDsp.SIDE, wide[wide.size - 2], 1e-4f)
        assertEquals(-0.4f * EvenSoundDsp.SIDE, wide[wide.size - 1], 1e-4f)
    }

    @Test
    fun monoIsNeverFolded() {
        val d = EvenSoundDsp(rate, 1).apply { dialogue = true }
        val out = run(d, 0.2f) { _, _ -> 0.3f }
        assertEquals(0.3f, out.last(), 1e-6f)
    }

    @Test
    fun switchingWhilePlayingFadesInsteadOfJumping() {
        val d = EvenSoundDsp(rate, 6)
        run(d, 0.1f) { _, c -> if (c == 2) 0.5f else 0f }
        d.dialogue = true
        val out = run(d, 0.01f) { _, c -> if (c == 2) 0.5f else 0f }
        // 10 ms into the fade the centre channel is still mostly there.
        assertTrue(out[out.size - 6 + 2] > 0.3f)
    }

    @Test
    fun aNewStreamStartsAtItsSettings() {
        val d = EvenSoundDsp(rate, 2).apply { levelDb = -6f }
        val first = run(d, 0.01f) { _, _ -> 0.5f }
        // Straight at -6 dB from the first sample (a zap), not ramped from 0 dB.
        assertEquals(0.5f * 0.501f, first[0], 1e-3f)
        // A seek / the next stream: the same again.
        d.levelDb = 3f
        d.reset()
        val next = run(d, 0.01f) { _, _ -> 0.2f }
        assertEquals(0.2f * 1.413f, next[0], 1e-3f)
    }

    @Test
    fun liftsNeverClip() {
        val d = EvenSoundDsp(rate, 2).apply { levelDb = 6f; dialogue = true; night = true }
        val out = run(d, 2f) { f, _ -> tone(f, 440.0, 0.95) }
        assertTrue(out.all { abs(it) <= EvenSoundDsp.LIMIT + 1e-4f })
    }

    @Test
    fun levellingRampsGently() {
        val d = EvenSoundDsp(rate, 2)
        run(d, 0.1f) { _, _ -> 0f }
        // Measured while it plays: the new level comes in gently.
        d.levelDb = 6f
        val out = run(d, 0.5f) { f, _ -> tone(f, 1000.0, 0.1) }
        // Half a second in: about half way (6 dB a second), so about +3 dB.
        val peak = out.takeLast(2_000).maxOf { abs(it) }
        assertEquals(1.41f, peak / 0.1f, 0.06f)
    }

    @Test
    fun measuresLoudnessOverTwentySecondsOfSound() {
        val d = EvenSoundDsp(rate, 2)
        d.measure(7)
        // Silence doesn't count...
        run(d, 5f) { _, _ -> 0f }
        assertNull(d.takeResult())
        // ...then a 1 kHz tone at 0.1 in both channels: -20 dB.
        run(d, 21f) { f, _ -> tone(f, 1000.0, 0.1) }
        val r = d.takeResult()!!
        assertEquals(7, r.first)
        assertEquals(-20f, r.second, 0.3f)
        assertNull(d.takeResult())
        // Measured and nothing else on: back to passing the samples straight through.
        assertTrue(d.idle)
    }

    @Test
    fun measuringIsUntouchedSound() {
        val d = EvenSoundDsp(rate, 2)
        d.measure(1)
        val out = run(d, 0.5f) { f, _ -> tone(f, 300.0, 0.5) }
        assertEquals(tone(rate / 2 - 1, 300.0, 0.5), out.last(), 1e-6f)
    }

    @Test
    fun levelGainIsCappedBothWays() {
        assertEquals(0f, EvenSoundDsp.levelGainDb(-20f), 1e-6f)
        assertEquals(6f, EvenSoundDsp.levelGainDb(-40f), 1e-6f)
        assertEquals(-9f, EvenSoundDsp.levelGainDb(0f), 1e-6f)
    }

    @Test
    fun compressorHasASoftKnee() {
        assertEquals(0f, EvenSoundDsp.compressorGainDb(-50f, -30f, 3f, 10f), 1e-6f)
        assertEquals(-20f * 2f / 3f, EvenSoundDsp.compressorGainDb(-10f, -30f, 3f, 10f), 1e-4f)
        val atThreshold = EvenSoundDsp.compressorGainDb(-30f, -30f, 3f, 10f)
        assertTrue(atThreshold < 0f && atThreshold > -1f)
    }

    @Test
    fun nightLiftsQuietAndCalmsLoudButNotSilence() {
        assertTrue(EvenSoundDsp.nightGainDb(-45f) > 4f)
        assertTrue(EvenSoundDsp.nightGainDb(-8f) < -5f)
        assertEquals(0f, EvenSoundDsp.nightGainDb(-80f), 1e-6f)
    }
}
