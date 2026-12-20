package com.fahadali.lumora.player

import java.util.Calendar
import java.util.TimeZone

/**
 * Bedtime mode: the sleep timer, grown up. It stops after so many minutes, at a set time, at the
 * end of this episode or after a few episodes. On the clock it waits for a quiet moment (a gap in
 * what's said, at most a minute) and then fades sound and screen out; episodes simply don't go on.
 * Pure state (unit tested); the player does the doing.
 */
class BedtimeController {
    sealed interface Mode {
        data class Minutes(val minutes: Int) : Mode
        data object EndOfEpisode : Mode
        data class Episodes(val count: Int) : Mode
        data class At(val hour: Int, val minute: Int) : Mode
    }

    var mode: Mode? = null
        private set

    /** When it stops (ms since 1970) for [Mode.Minutes] / [Mode.At]; null for the episode modes. */
    var deadline: Long? = null
        private set

    /** Episodes still to end (this one included) for the episode modes. */
    var episodesLeft = 0
        private set

    val armed get() = mode != null

    fun arm(mode: Mode, now: Long, zone: TimeZone = TimeZone.getDefault()) {
        this.mode = mode
        deadline = when (mode) {
            is Mode.Minutes -> now + mode.minutes * 60_000L
            is Mode.At -> nextAt(now, mode.hour, mode.minute, zone)
            else -> null
        }
        episodesLeft = when (mode) {
            Mode.EndOfEpisode -> 1
            is Mode.Episodes -> mode.count
            else -> 0
        }
    }

    fun disarm() {
        mode = null
        deadline = null
        episodesLeft = 0
    }

    private val byEpisodes get() = mode is Mode.EndOfEpisode || mode is Mode.Episodes

    /** An episode played to its end: true when it was the last one allowed (stop, don't go on). */
    fun episodeEnded(): Boolean {
        if (!byEpisodes) return false
        episodesLeft--
        return episodesLeft <= 0
    }

    /** This episode is the last one allowed: no "next episode" offer, no countdown. */
    val onLastEpisode get() = byEpisodes && episodesLeft <= 1

    /** The clock ran out (minutes / a set time). */
    fun due(now: Long) = deadline?.let { now >= it } == true

    companion object {
        /** On the clock: after the deadline, a quiet moment is waited for at most this long. */
        const val GRACE_MS = 60_000L
        /** The fade of sound and screen. */
        const val FADE_MS = 30_000L
        /** No touch for this long while it played on: probably asleep. */
        const val DOZE_MS = 25 * 60_000L

        /** The next [hour]:[minute] after [now]: today, else tomorrow. */
        fun nextAt(now: Long, hour: Int, minute: Int, zone: TimeZone = TimeZone.getDefault()): Long {
            val c = Calendar.getInstance(zone).apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
            return c.timeInMillis
        }

        /** Played on unwatched since [lastTouch]: dozed off. */
        fun dozed(lastTouch: Long, now: Long) = now - lastTouch >= DOZE_MS

        // ── "Still watching?" (R1-03, P53) ──

        /** No touch for this long, with two untouched episode ends before this one: ask. */
        const val STILL_WATCHING_MS = 60 * 60_000L
        /** No touch for this long at an episode's end: ask, however many episodes it was. */
        const val STILL_WATCHING_ANY_MS = 90 * 60_000L
        /** The question waits this long for an answer, then it's goodnight. */
        const val STILL_WATCHING_ANSWER_MS = 60_000L

        /**
         * Asked at an episode's end, before the next one starts by itself: [endedUntouched] episodes
         * already ended with nobody touching anything (2: this end is the third in a row) and no
         * touch for an hour, or no touch at all for an hour and a half.
         */
        fun askStillWatching(endedUntouched: Int, lastTouchAt: Long, now: Long): Boolean =
            (endedUntouched >= 2 && now - lastTouchAt >= STILL_WATCHING_MS) || now - lastTouchAt >= STILL_WATCHING_ANY_MS

        // ── The kids' nightly limit (episodes started between 6 pm and 6 am) ──

        const val NIGHT_FROM_HOUR = 18
        const val NIGHT_TO_HOUR = 6

        fun isNight(now: Long, zone: TimeZone = TimeZone.getDefault()): Boolean {
            val h = Calendar.getInstance(zone).apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
            return h >= NIGHT_FROM_HOUR || h < NIGHT_TO_HOUR
        }

        /** The evening a time belongs to ("2026-10-20"): 1 am still counts as last night. */
        fun nightOf(now: Long, zone: TimeZone = TimeZone.getDefault()): String {
            val c = Calendar.getInstance(zone).apply { timeInMillis = now - NIGHT_TO_HOUR * 3_600_000L }
            return "%04d-%02d-%02d".format(java.util.Locale.ROOT, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        }

        /**
         * Tonight's episodes as stored ("2026-10-20" then one url a line): the urls if [stored] is
         * tonight's, else none (a new night starts from zero).
         */
        fun tonight(stored: String?, night: String): List<String> {
            val rows = stored?.split('\n') ?: return emptyList()
            if (rows.firstOrNull() != night) return emptyList()
            return rows.drop(1).filter { it.isNotEmpty() }
        }

        fun store(night: String, urls: List<String>): String = (listOf(night) + urls).joinToString("\n")
    }
}
