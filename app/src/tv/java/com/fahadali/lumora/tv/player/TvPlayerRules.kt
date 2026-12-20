package com.fahadali.lumora.tv.player

import com.fahadali.lumora.data.SkipSegments
import com.fahadali.lumora.player.BedtimeController
import java.util.Locale

/**
 * The TV player parts' rules (R3-09), pure and unit tested (TvPlayerRulesTest): how far a held
 * Left / Right moves the scrub target, where the next-episode card comes, which skip segment is
 * playing, and when to ask "Are you still watching?". No Android in here.
 */
object TvPlayerRules {

    // ── Scrubbing (T40) ──

    /** One seek this long after the last Left / Right (or at once on OK). */
    const val SCRUB_SETTLE_MS = 600L
    /** A target never goes closer to the end than this (a seek there ended the film at once). */
    const val SCRUB_END_GUARD_MS = 2_000L
    /** Files longer than this get the 90 s step on a long hold. */
    const val SCRUB_LONG_FILE_MS = 2 * 60 * 60_000L

    /**
     * How far one Left / Right moves the target: the user's seek step for the first presses
     * (repeats 0-2), then 20 s, 30 s and 60 s as the key is held, and 90 s after 20 repeats on a
     * file over two hours. Never less than [baseStepMs] (a 30 s seek step never slows down to 20 s)
     * and never more than the top step (or the seek step, when that is bigger).
     */
    fun scrubStep(repeatCount: Int, baseStepMs: Long, durationMs: Long): Long {
        val base = baseStepMs.coerceAtLeast(1_000L)
        val long = durationMs > SCRUB_LONG_FILE_MS
        val tier = when {
            repeatCount <= 2 -> base
            repeatCount <= 7 -> 20_000L
            repeatCount <= 14 -> 30_000L
            repeatCount <= 20 || !long -> 60_000L
            else -> 90_000L
        }
        val cap = maxOf(base, if (long) 90_000L else 60_000L)
        return maxOf(base, tier).coerceAtMost(cap)
    }

    /**
     * [fromMs] moved by [deltaMs] (negative: back), kept inside the file: 0 at the start and
     * [SCRUB_END_GUARD_MS] before the end. An unknown length ([durationMs] <= 0) only stops at 0.
     */
    fun scrubTarget(fromMs: Long, deltaMs: Long, durationMs: Long): Long {
        val max = if (durationMs > 0) (durationMs - SCRUB_END_GUARD_MS).coerceAtLeast(0L) else Long.MAX_VALUE
        val to = fromMs.coerceAtLeast(0L) + deltaMs
        return to.coerceIn(0L, max)
    }

    // ── Next episode (T41) and the post-play card (T56) ──

    /** Credits are believed only when they start in the last 30% (one crowd-sourced time is all some titles have). */
    const val CREDITS_FROM = 0.7
    /** No credits known: the last ~3.5%, at least 45 s and at most 2.5 min (today's rule). */
    const val NEXT_OFFER_SHARE = 0.035
    const val NEXT_OFFER_MIN_MS = 45_000L
    const val NEXT_OFFER_MAX_MS = 150_000L

    /**
     * Where in the file (ms) the next-episode card shows: [creditsStartMs] when SkipSegments knows
     * the credits and they are believable (they start in the last 30% and before the end), else the
     * last ~3.5% (45 s to 2.5 min). A short file keeps the card to its last quarter. Unknown length:
     * [Long.MAX_VALUE] (never). See [creditsStartAt] for the credits' start from a segment list.
     */
    fun nextOfferAt(durationMs: Long, creditsStartMs: Long?): Long {
        if (durationMs <= 0) return Long.MAX_VALUE
        val from = (durationMs * CREDITS_FROM).toLong()
        if (creditsStartMs != null && creditsStartMs >= from && creditsStartMs < durationMs) return creditsStartMs
        val window = (durationMs * NEXT_OFFER_SHARE).toLong()
            .coerceIn(NEXT_OFFER_MIN_MS, NEXT_OFFER_MAX_MS)
            .coerceAtMost(durationMs / 4)
        return durationMs - window
    }

    /**
     * The credits' start in [segments] for a file of [durationMs], when believable (in its last
     * 30%); with a scene in or after them ([SkipSegments.Type.POST_CREDITS]), once that is over (the
     * phone's rule: nobody is sent on before the scene). Null: not known. Pass it to [nextOfferAt].
     */
    fun creditsStartAt(segments: List<SkipSegments.Segment>, durationMs: Long): Long? {
        if (durationMs <= 0) return null
        val credits = segments.firstOrNull {
            it.type == SkipSegments.Type.CREDITS && it.startMs < durationMs && it.startMs >= durationMs * CREDITS_FROM
        } ?: return null
        val scene = segments.filter { it.type == SkipSegments.Type.POST_CREDITS && it.endMs > credits.startMs }
            .maxOfOrNull { it.endMs }
        return maxOf(credits.startMs, scene ?: 0L)
    }

    // ── Skip intro / recap / credits (T51) ──

    /** The pill shows this long before a segment starts (it is there when the intro begins). */
    const val SKIP_LEAD_IN_MS = 1_000L
    /** ...and goes with less than this left of it (nothing worth skipping). */
    const val SKIP_END_MS = 1_000L
    /** Segments shorter than this are never offered (a jump of a few seconds isn't worth a press). */
    const val SKIP_MIN_MS = 5_000L

    /**
     * The segment to offer skipping at [positionMs]: an intro, recap or credits segment playing now
     * (from [SKIP_LEAD_IN_MS] before its start to [SKIP_END_MS] before its end), at least
     * [SKIP_MIN_MS] long. An intro or recap wins over credits; the earlier start wins between two.
     * A post-credits scene is never skipped: credits with one inside them end at the scene's start
     * (the returned segment is cut there), so "Skip credits" lands on the scene; a scene right at
     * the credits' start leaves nothing to skip. The caller drops
     * CREDITS from [segments] when something is queued after (the next-episode card owns them).
     */
    fun skipSegmentAt(segments: List<SkipSegments.Segment>, positionMs: Long): SkipSegments.Segment? {
        if (segments.isEmpty()) return null
        val scenes = segments.filter { it.type == SkipSegments.Type.POST_CREDITS }
        return segments.asSequence()
            .filter { it.type != SkipSegments.Type.POST_CREDITS }
            .map { seg ->
                if (seg.type != SkipSegments.Type.CREDITS) seg
                else scenes.filter { it.startMs >= seg.startMs && it.startMs < seg.endMs }
                    .minOfOrNull { it.startMs }?.let { seg.copy(endMs = it) } ?: seg
            }
            .filter { it.endMs - it.startMs >= SKIP_MIN_MS }
            .filter { positionMs >= it.startMs - SKIP_LEAD_IN_MS && positionMs < it.endMs - SKIP_END_MS }
            .minWithOrNull(compareBy<SkipSegments.Segment>({ it.type == SkipSegments.Type.CREDITS }, { it.startMs }))
    }

    /** Only the segments the skip pill may offer: [queuedAfter] (an episode follows) leaves the credits to the next card. */
    fun skippable(segments: List<SkipSegments.Segment>, queuedAfter: Boolean): List<SkipSegments.Segment> =
        if (!queuedAfter) segments else segments.filter { it.type != SkipSegments.Type.CREDITS }

    // ── "Are you still watching?" (T52) ──

    /** The third autoplay in a row with no key pressed asks. */
    const val STILL_AUTOPLAYS = 3
    /** No key for an hour and a half asks, however many episodes it was (the phone's number). */
    const val STILL_IDLE_MS = BedtimeController.STILL_WATCHING_ANY_MS
    /** The question waits this long for a key, then the player stops (never starts anything). */
    const val STILL_GIVE_UP_MS = 10 * 60_000L

    /**
     * At an episode's end, before the next one starts by itself: ask when this is the
     * [STILL_AUTOPLAYS]rd autoplay in a row without a key press ([untouchedAutoplays] counts this one
     * too: the autoplays since the last key, this one included), or when no key was pressed for
     * [STILL_IDLE_MS] ([msSinceLastKey]).
     */
    fun askStillWatching(untouchedAutoplays: Int, msSinceLastKey: Long): Boolean =
        untouchedAutoplays >= STILL_AUTOPLAYS || msSinceLastKey >= STILL_IDLE_MS

    // ── Words and numbers on the parts ──

    /**
     * A position as the player's labels write it: "42:10" / "05:03" under an hour, "1:02:13" from
     * an hour (ASCII digits; draw them with tabular figures). Negative: "--:--".
     */
    fun clock(ms: Long): String {
        if (ms < 0) return "--:--"
        val s = ms / 1000
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }

    /** A jump: "+2:30", "−0:40" (a true minus sign), "+1:02:13", "+0:00". Rounded to the second. */
    fun delta(ms: Long): String {
        val s = (kotlin.math.abs(ms) + 500) / 1000
        val sign = if (ms < 0 && s > 0) "−" else "+"
        val body = if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
        return sign + body
    }

    /** Whole minutes left, rounded up, at least 1 ("23 min left"). */
    fun minutesLeft(leftMs: Long): Int = ((leftMs.coerceAtLeast(0L) + 59_999L) / 60_000L).toInt().coerceAtLeast(1)

    /** Seasons in the Episodes panel's order: 1, 2, 3 ... and Specials (season 0) last. */
    fun seasonOrder(seasons: Collection<Int>): List<Int> =
        seasons.distinct().sortedWith(compareBy<Int>({ it <= 0 }, { it }))

    /** How far a countdown of [totalMs] has run with [leftMs] to go, 0..1 (no countdown: full). */
    fun sweep(leftMs: Long, totalMs: Long): Float =
        if (totalMs <= 0) 1f else (1f - leftMs.toFloat() / totalMs).coerceIn(0f, 1f)
}
