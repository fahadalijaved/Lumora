package com.fahadali.lumora.player

import com.fahadali.lumora.data.Transcript

/**
 * "Where were we?" (Catch-up kit): back after a while, a title starts a little before where it
 * stopped, more the longer you were away; after a few days a recap comes first.
 */
object SmartResume {
    private const val MINUTE = 60_000L
    private const val DAY = 24 * 60 * MINUTE

    /** Away at least this long: the recap card. */
    const val RECAP_GAP_MS = 2 * DAY

    /** How far back to start after [gapMs] away: nothing under 5 minutes, 10 s at a day, 45 s from a week. */
    fun rewindMs(gapMs: Long): Long = when {
        gapMs < 5 * MINUTE -> 0L
        gapMs <= DAY -> 10_000L * (gapMs - 5 * MINUTE) / (DAY - 5 * MINUTE)
        gapMs <= 7 * DAY -> 10_000L + 35_000L * (gapMs - DAY) / (6 * DAY)
        else -> 45_000L
    }

    /**
     * Where to start for a title left at [positionMs] [gapMs] ago. With [lines] (only ones timed to
     * this very file: an embedded track; the addons' files drift), it starts at the beginning of
     * the line being said there, so it never begins mid-sentence.
     */
    fun adjust(positionMs: Long, gapMs: Long, lines: List<Transcript.Line>? = null): Long {
        val back = rewindMs(gapMs)
        if (back == 0L) return positionMs
        val target = (positionMs - back).coerceAtLeast(0)
        val line = lines?.lastOrNull { it.startMs <= target && target < it.endMs } ?: return target
        // Not more than a few seconds further back for it.
        return if (target - line.startMs <= 5_000) line.startMs else target
    }

    /** How long a recap stays up before playing on its own: by its words, 3 to 6 seconds. */
    fun readingMs(words: Int): Long = (words * 250L).coerceIn(3_000L, 6_000L)
}
