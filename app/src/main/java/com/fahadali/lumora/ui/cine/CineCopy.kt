package com.fahadali.lumora.ui.cine

import android.content.Context
import com.fahadali.lumora.R

/**
 * The phone's ONE copy for episode codes and time left (UX Round 3, R3-03; docs/DESIGN_CINEMATIC.md
 * 14.6, 2 and 3). Before it, Home, Library and the title page each wrote these their own way, with
 * duplicate strings, and the same screen could say "S2 E8" on a card and "S2 · E8" on the row
 * under it, or "23 min left" in the hero and "23m left" on the card:
 *
 *  - an episode: "S2 E8" ([episode]); no season (anime): "E8";
 *  - time LEFT, never a percentage (docs 1.8): "23m left", "2h left", "1h 51m left" ([timeLeft]),
 *    rounded UP to the minute, so under a minute is "1m left" and nothing ever says "0m";
 *  - the same read out: "23 minutes left", "1 hour 51 minutes left" ([timeLeftSpoken], plurals);
 *  - the Play pill of something being watched: "Resume · 23m left" ([resume]; [resumeSpoken] for
 *    TalkBack).
 *
 * The shared strings (episode_short "S2 · E8", minutes_left "23 min left", ResumeLabels' words) stay
 * as they are: the TV app uses them, and the phone changes by calling this instead. The owner was
 * asked which forms he wants (docs/DESIGN_CINEMATIC_CHECKS.md, "Two small questions about the
 * words") and hasn't answered; these are the forms most of the phone already showed. Each question
 * is ONE switch here ([EPISODE_DOTTED], [MINUTES_SPELLED]); the other form's strings are in
 * strings_r3_home.xml.
 */
object CineCopy {

    /** The owner's first copy question: true writes "S2 · E8" everywhere on the phone. */
    internal val EPISODE_DOTTED: Boolean = false

    /** The owner's second copy question: true writes "23 min left" / "1 h 51 min left". */
    internal val MINUTES_SPELLED: Boolean = false

    /** "S2 E8"; an episode with no season (season 0, anime): "E8". */
    fun episode(context: Context, season: Int, episode: Int): String =
        if (season > 0) {
            context.getString(if (EPISODE_DOTTED) R.string.r3_copy_episode_dotted else R.string.r3_copy_episode, season, episode)
        } else {
            context.getString(R.string.r3_copy_episode_only, episode)
        }

    /** "23m left", "2h left", "1h 51m left"; under a minute "1m left" ([parts]). */
    fun timeLeft(context: Context, leftMs: Long): String {
        val (h, m) = parts(leftMs)
        return when (form(h, m)) {
            Form.MINUTES -> context.getString(if (MINUTES_SPELLED) R.string.r3_copy_left_minutes_long else R.string.r3_copy_left_minutes, m)
            Form.HOURS -> context.getString(if (MINUTES_SPELLED) R.string.r3_copy_left_hours_long else R.string.r3_copy_left_hours, h)
            Form.HOURS_MINUTES -> context.getString(
                if (MINUTES_SPELLED) R.string.r3_copy_left_hours_minutes_long else R.string.r3_copy_left_hours_minutes, h, m,
            )
        }
    }

    /** The same, read out (TalkBack reads "23m" as letters): "23 minutes left", "1 hour 51 minutes left". */
    fun timeLeftSpoken(context: Context, leftMs: Long): String {
        val (h, m) = parts(leftMs)
        val res = context.resources
        val amount = when (form(h, m)) {
            Form.MINUTES -> res.getQuantityString(R.plurals.r3_copy_spoken_minutes, m, m)
            Form.HOURS -> res.getQuantityString(R.plurals.r3_copy_spoken_hours, h, h)
            Form.HOURS_MINUTES -> context.getString(
                R.string.r3_copy_spoken_hours_minutes,
                res.getQuantityString(R.plurals.r3_copy_spoken_hours, h, h),
                res.getQuantityString(R.plurals.r3_copy_spoken_minutes, m, m),
            )
        }
        return context.getString(R.string.r3_copy_spoken_left, amount)
    }

    /** The Play pill of something being watched: "Resume · 23m left" (the hero's HeroPill keeps "Resume" when it can't fit). */
    fun resume(context: Context, leftMs: Long): String = context.getString(R.string.r3_copy_resume, timeLeft(context, leftMs))

    /** [resume], read out: "Resume, 23 minutes left". */
    fun resumeSpoken(context: Context, leftMs: Long): String =
        context.getString(R.string.r3_copy_resume_spoken, timeLeftSpoken(context, leftMs))

    /**
     * [leftMs] as (hours, minutes), rounded UP to the whole minute and never under one ("1m left",
     * never "0m left"): hours from 60 minutes up (1h 51m), else (0, minutes). Negative is 0 (one
     * minute); absurd lengths are capped (a broken duration never overflows). Pure.
     */
    internal fun parts(leftMs: Long): Pair<Int, Int> {
        val ms = leftMs.coerceIn(0L, MAX_LEFT_MS)
        val minutes = ((ms + MINUTE_MS - 1) / MINUTE_MS).toInt().coerceAtLeast(1)
        return if (minutes >= 60) (minutes / 60) to (minutes % 60) else 0 to minutes
    }

    /** Which words a time left takes. */
    internal enum class Form { MINUTES, HOURS, HOURS_MINUTES }

    /** Under an hour: minutes; whole hours: hours; else both. Pure. */
    internal fun form(hours: Int, minutes: Int): Form = when {
        hours <= 0 -> Form.MINUTES
        minutes == 0 -> Form.HOURS
        else -> Form.HOURS_MINUTES
    }

    private const val MINUTE_MS = 60_000L
    /** A thousand hours: nothing real is longer, and the minutes stay well inside an Int. */
    private const val MAX_LEFT_MS = 1_000L * 60 * MINUTE_MS
}
