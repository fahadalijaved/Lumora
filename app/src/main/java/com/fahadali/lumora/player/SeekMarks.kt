package com.fahadali.lumora.player

/**
 * Where the seek bar's marks go (R2-08, P60): a dot where a title's intro starts and ends, and where
 * its credits start (IntroDB, AniSkip), as fractions of the bar (LumoraSeekState.setMarks draws
 * them on the kit's bar). Pure: unit-tested.
 */
object SeekMarkMath {
    /** A known stretch of a title: [credits] or [intro] (anything else is left off the bar). */
    data class Span(val credits: Boolean, val intro: Boolean, val startMs: Long, val endMs: Long)

    /** Marks closer than this (a fraction of the bar) are one mark. */
    private const val SAME = 0.004f

    /**
     * The marks, as fractions of the bar (0..1, in order, no two in the same spot): an intro's
     * start and end, a credits' start (they run to the end, which needs no mark). The very start
     * and end of the bar get no mark either (the bar's own ends say it). Nothing for an unknown
     * length.
     */
    fun marks(spans: List<Span>, durationMs: Long): List<Float> {
        if (durationMs <= 0) return emptyList()
        val at = ArrayList<Float>()
        fun add(ms: Long) {
            if (ms <= 0 || ms >= durationMs) return
            at += ms.toFloat() / durationMs
        }
        for (s in spans) {
            if (s.endMs <= s.startMs && !s.credits) continue
            when {
                s.intro -> { add(s.startMs); add(s.endMs) }
                s.credits -> add(s.startMs)
            }
        }
        at.sort()
        val out = ArrayList<Float>()
        for (f in at) if (out.isEmpty() || f - out.last() > SAME) out += f
        return out
    }
}
