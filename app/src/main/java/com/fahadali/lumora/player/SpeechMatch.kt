package com.fahadali.lumora.player

import com.fahadali.lumora.data.Transcript
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Where a subtitle file belongs, from what was heard of the film: when somebody speaks, a line is up. The sound's measure is how
 * loud the voices' band is and how much it goes up and down within a second (syllables do; music and noise much less). Tried on
 * Tears of Steel (2027-01-01): right in 14 of 14 places after 150 s, its lead over the next best place 0.14 or more; the
 * subtitles of another film never led by more than 0.12. Pure.
 */
object SpeechMatch {
    /** One measure of the sound is this long. */
    const val BIN_MS = 50

    /** [laterMs]: how much later (below 0: earlier) the lines have to come, once their times are divided by [scale]. */
    data class Found(val laterMs: Long, val scale: Double, val r: Float, val lead: Float)

    /** Less than this was heard: too little to say anything. */
    const val ENOUGH_S = 150
    private const val LEAD = 0.15f
    /** Another frame rate is a bigger claim. */
    private const val LEAD_SCALED = 0.18f
    private const val CELL = 4
    private const val CELL_MS = BIN_MS * CELL
    /** How far off a file is looked for. */
    private const val REACH_MS = 45_000
    /** A file made for 25 pictures a second, on a film with 23.976; and the other way round. */
    private val SCALES = doubleArrayOf(1.0, 23.976 / 25.0, 25.0 / 23.976)

    /** How much of [levels] (dB a bin, NaN: not heard) was heard, in seconds. */
    fun heardS(levels: FloatArray): Int = levels.count { !it.isNaN() } * BIN_MS / 1000

    /** The place for [lines], or null while it isn't sure. */
    fun find(levels: FloatArray, lines: List<Transcript.Line>): Found? {
        if (heardS(levels) < ENOUGH_S) return null
        val cells = cells(levels)
        val spoken = lines.filter { said(it.text) }
        if (cells.at.size < ENOUGH_S * 1000 / CELL_MS / 2 || spoken.size < 8) return null
        val all = SCALES.map { scale -> place(cells, spoken, scale) }
        val best = all.maxBy { it.r }
        val need = if (best.scale == 1.0) LEAD else LEAD_SCALED
        // Another frame rate also has to beat the plain reading clearly.
        if (best.lead < need || (best.scale != 1.0 && best.r - all.first().r < need)) return null
        return best
    }

    /** "[door slams]", "♪ ... ♪": nobody speaks. */
    internal fun said(text: String): Boolean = text.replace(NOISES, "").any(Char::isLetterOrDigit) && '♪' !in text
    private val NOISES = Regex("""\[[^\]]*]|\([^)]*\)""")

    private class Cells(val at: IntArray, val v: FloatArray)

    private fun cells(levels: FloatArray): Cells {
        val loud = FloatArray(levels.size) { if (levels[it].isNaN()) Float.NaN else max(levels[it], FLOOR_DB) }
        val moves = FloatArray(levels.size) { i -> if (loud[i].isNaN()) Float.NaN else spread(loud, i - 10, i + 10) }
        val a = scaled(loud)
        val b = scaled(moves)
        val at = ArrayList<Int>()
        val v = ArrayList<Float>()
        for (c in 0 until levels.size / CELL) {
            var sum = 0f
            for (i in c * CELL until (c + 1) * CELL) sum += a[i] + 0.7f * b[i]
            if (!sum.isNaN()) { at += c; v += sum / CELL }
        }
        // Against what it is like around it: a loud scene is no conversation.
        val before = DoubleArray(v.size + 1)
        for (i in v.indices) before[i + 1] = before[i] + v[i]
        return Cells(at.toIntArray(), FloatArray(v.size) { i ->
            val from = max(0, i - AROUND)
            val to = min(v.size, i + AROUND)
            (v[i] - (before[to] - before[from]) / (to - from)).toFloat()
        })
    }

    private const val FLOOR_DB = 25f
    private const val AROUND = 75

    private fun spread(x: FloatArray, from: Int, to: Int): Float {
        var n = 0
        var sum = 0.0
        var squares = 0.0
        for (i in max(0, from) until min(x.size, to)) {
            val v = x[i]
            if (v.isNaN()) continue
            n++; sum += v; squares += v * v
        }
        return if (n < 2) 0f else sqrt(max(0.0, squares / n - (sum / n) * (sum / n))).toFloat()
    }

    private fun scaled(x: FloatArray): FloatArray {
        var n = 0
        var sum = 0.0
        var squares = 0.0
        for (v in x) if (!v.isNaN()) { n++; sum += v; squares += v * v }
        val mean = sum / max(1, n)
        val sd = sqrt(max(1e-9, squares / max(1, n) - mean * mean))
        return FloatArray(x.size) { ((x[it] - mean) / sd).toFloat() }
    }

    private fun place(cells: Cells, lines: List<Transcript.Line>, scale: Double): Found {
        val reach = REACH_MS / CELL_MS
        // The lines as a row of cells, [reach] of them before the film's start.
        val up = BooleanArray((cells.at.last() + 1) + 2 * reach)
        for (l in lines) {
            val from = (l.startMs / scale / CELL_MS).toInt() + reach
            val to = (min(l.endMs, l.startMs + 10_000) / scale / CELL_MS).toInt() + reach
            for (i in max(0, from)..min(up.lastIndex, to)) up[i] = true
        }
        val n = cells.at.size
        var mean = 0.0
        for (v in cells.v) mean += v
        mean /= n
        var power = 0.0
        for (v in cells.v) power += (v - mean) * (v - mean)
        // rs[o]: how well they agree with the lines (o - reach) cells late.
        val rs = FloatArray(2 * reach + 1) { o ->
            var on = 0
            var xy = 0.0
            for (k in 0 until n) if (up[cells.at[k] + o]) { on++; xy += cells.v[k] }
            if (on < n * 0.03 || on > n * 0.97) 0f else ((xy - mean * on) / sqrt(power * on * (1.0 - on.toDouble() / n))).toFloat()
        }
        val best = rs.indices.maxBy { rs[it] }
        val next = rs.indices.filter { abs(it - best) > 2_000 / CELL_MS }.maxOf { rs[it] }
        // Between two cells, by the curve through the best and its neighbours; at the very edge it isn't a peak.
        if (best == 0 || best == rs.lastIndex) return Found(0, scale, rs[best], 0f)
        val bend = rs[best - 1] - 2 * rs[best] + rs[best + 1]
        val part = if (bend < 0) (0.5f * (rs[best - 1] - rs[best + 1]) / bend).coerceIn(-0.5f, 0.5f) else 0f
        return Found(-((best + part - reach) * CELL_MS).toLong(), scale, rs[best], rs[best] - next)
    }

    /** Loudness as [levels] has it, of the mean square of samples between -1 and 1. */
    fun level(meanSquare: Double): Float = (10 * log10(meanSquare * 32768.0 * 32768.0 + 1)).toFloat()
}

/** The voices' band of the film as it plays, measured by its own time. Written on the playback thread, read anywhere. */
class SpeechEar {
    @Volatile private var levels = FloatArray(0)
    private var rate = 0
    private var bin = -1
    private var sum = 0.0
    private var count = 0
    private var nextUs = Long.MIN_VALUE
    private val high = Biquad(high = true, 300.0)
    private val low = Biquad(high = false, 3000.0)
    /** Nothing listens: nothing is measured. */
    @Volatile var on = false
    @Volatile private var forget = false

    /** Another film. */
    fun clear() { forget = true }

    fun heard(): FloatArray = if (forget) FloatArray(0) else levels.copyOf()

    /** [frames] of sound from [timeUs] on; [voice] gives the sample (-1..1) the voices are in, of one frame. */
    fun hear(timeUs: Long, frames: Int, sampleRate: Int, voice: (Int) -> Float) {
        if (forget) {
            forget = false
            levels = FloatArray(0)
            nextUs = Long.MIN_VALUE
        }
        if (timeUs < 0 || timeUs > MOST_US || frames <= 0) return
        if (sampleRate != rate || abs(timeUs - nextUs) > 20_000) {
            rate = sampleRate
            high.tune(rate)
            low.tune(rate)
            bin = -1
        }
        nextUs = timeUs + frames * 1_000_000L / sampleRate
        for (i in 0 until frames) {
            val at = ((timeUs + i * 1_000_000L / sampleRate) / (SpeechMatch.BIN_MS * 1000L)).toInt()
            if (at != bin) {
                if (bin >= 0 && count >= rate * SpeechMatch.BIN_MS / 1000 * 9 / 10) keep(bin, SpeechMatch.level(sum / count))
                bin = at
                sum = 0.0
                count = 0
            }
            val v = low.next(high.next(voice(i).toDouble()))
            sum += v * v
            count++
        }
    }

    private fun keep(at: Int, level: Float) {
        var l = levels
        if (at >= l.size) {
            val longer = FloatArray(max(at + 1, l.size * 3 / 2 + 1200)) { Float.NaN }
            l.copyInto(longer)
            levels = longer
            l = longer
        }
        l[at] = level
    }

    private class Biquad(private val high: Boolean, private val hz: Double) {
        private var b0 = 0.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0

        fun tune(rate: Int) {
            val w = 2 * Math.PI * min(hz, rate * 0.45) / rate
            val c = kotlin.math.cos(w)
            val al = kotlin.math.sin(w) / (2 * 0.707)
            val k = if (high) (1 + c) / 2 else (1 - c) / 2
            b0 = k / (1 + al); b1 = (if (high) -2 * k else 2 * k) / (1 + al); b2 = b0
            a1 = -2 * c / (1 + al); a2 = (1 - al) / (1 + al)
            x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
        }

        fun next(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
    }

    private companion object { const val MOST_US = 12L * 3600 * 1_000_000 }
}
