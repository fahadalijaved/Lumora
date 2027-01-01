package com.fahadali.lumora.player

import com.fahadali.lumora.data.Transcript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class SpeechMatchTest {
    /** When somebody speaks, in a made-up film of [seconds]. */
    private fun talk(seconds: Int, seed: Int): List<Transcript.Line> {
        val r = Random(seed)
        val out = ArrayList<Transcript.Line>()
        var t = 3_000L
        while (t < seconds * 1000L) {
            val long = r.nextLong(900, 4_200)
            out += Transcript.Line(t, t + long, "line ${out.size}")
            t += long + if (r.nextInt(4) == 0) r.nextLong(4_000, 15_000) else r.nextLong(150, 1_800)
        }
        return out
    }

    /** The film's sound: a murmur, a swell of music, and syllables while somebody speaks. */
    private fun sound(lines: List<Transcript.Line>, seconds: Int, seed: Int, heard: (Int) -> Boolean = { true }): FloatArray {
        val r = Random(seed)
        return FloatArray(seconds * 1000 / SpeechMatch.BIN_MS) { i ->
            val ms = i * SpeechMatch.BIN_MS
            if (!heard(ms)) return@FloatArray Float.NaN
            val music = 46 + 7 * sin(i / 130.0) + r.nextDouble(-2.5, 2.5)
            val voice = if (lines.any { ms in it.startMs..it.endMs }) 52 + 9 * sin(i * 2 * PI / 5) + r.nextDouble(-4.0, 4.0) else 0.0
            maxOf(music, voice).toFloat()
        }
    }

    private fun List<Transcript.Line>.moved(ms: Long, scale: Double = 1.0) = map { Transcript.Line(((it.startMs + ms) * scale).toLong(), ((it.endMs + ms) * scale).toLong(), it.text) }

    @Test
    fun findsHowFarAFileIsOff() {
        val film = talk(400, 1)
        val levels = sound(film, 400, 2)
        for (ms in listOf(0L, 2_400L, -7_300L, 31_000L)) {
            val f = SpeechMatch.find(levels, film.moved(ms))
            assertNotNull("$ms", f)
            assertEquals(1.0, f!!.scale, 0.0)
            assertTrue("$ms: ${f.laterMs}", abs(f.laterMs + ms) <= 250)
        }
    }

    @Test
    fun findsAFileMadeForAnotherFrameRate() {
        val film = talk(500, 3)
        val f = SpeechMatch.find(sound(film, 500, 4), film.moved(1_500, 23.976 / 25.0))
        assertNotNull(f)
        assertEquals(23.976 / 25.0, f!!.scale, 1e-9)
        assertTrue("${f.laterMs}", abs(f.laterMs + 1_500) <= 300)
    }

    @Test
    fun anotherFilmsSubtitlesSayNothing() {
        for (seed in 10..15) assertNull("$seed", SpeechMatch.find(sound(talk(400, seed), 400, seed), talk(400, seed + 100)))
    }

    @Test
    fun tooLittleHeardSaysNothingAndASeekIsNoTrouble() {
        val film = talk(900, 5)
        assertNull(SpeechMatch.find(sound(film, 900, 6) { it < 100_000 }, film.moved(3_000)))
        val f = SpeechMatch.find(sound(film, 900, 6) { it < 120_000 || it > 700_000 }, film.moved(3_000))
        assertTrue("$f", f != null && abs(f.laterMs + 3_000) <= 250)
    }

    @Test
    fun whatNobodySays() {
        assertFalse(SpeechMatch.said("[door slams]"))
        assertFalse(SpeechMatch.said("♪ la la ♪"))
        assertFalse(SpeechMatch.said("(sighs)"))
        assertTrue(SpeechMatch.said("[whispers] Come here"))
    }

    @Test
    fun theEarKeepsTheFilmsTime() {
        val ear = SpeechEar()
        val rate = 48_000
        fun play(fromMs: Long, ms: Int, hz: Double) {
            var at = fromMs
            repeat(ms / 20) {
                ear.hear(at * 1000, rate / 50, rate) { i -> (0.5 * sin(2 * PI * hz * ((at * rate / 1000) + i) / rate)).toFloat() }
                at += 20
            }
        }
        play(10_000, 2_000, 1_000.0)
        play(60_000, 2_000, 60.0)
        val l = ear.heard()
        assertTrue(l[100].isNaN())
        // A voice's pitch is heard, a rumble hardly.
        assertTrue("${l[220]}", l[220] > 75f)
        assertTrue("${l[1220]}", l[1220] < l[220] - 20)
        assertTrue(SpeechMatch.heardS(l) in 3..4)
        ear.clear()
        assertEquals(0, ear.heard().size)
    }
}
