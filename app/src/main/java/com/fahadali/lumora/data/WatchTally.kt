package com.fahadali.lumora.data

import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.media3.common.Player
import java.time.LocalDate

/**
 * How much a profile watched, a line per day (2026-12-24, for "Your year"): the time a picture really ran (not the
 * place in the film: a seek is no watching), and the episodes and films seen to their end. It stays on the device, in a
 * preferences file of its own, and goes with the profile. Main thread or any other: each change is one small write.
 */
class WatchTally internal constructor(
    private val read: (String) -> String?,
    private val write: (String, String?) -> Unit,
    private val keys: () -> Set<String>,
    private val today: () -> LocalDate = { LocalDate.now() },
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    constructor(prefs: SharedPreferences) : this(
        { prefs.getString(it, null) },
        { k, v -> prefs.edit { if (v == null) remove(k) else putString(k, v) } },
        { prefs.all.keys.toSet() },
    )

    /** One day: [titlesMs] of films and episodes, [liveMs] of live channels, and what was finished. */
    data class Day(val date: LocalDate, val titlesMs: Long = 0, val liveMs: Long = 0, val episodes: Int = 0, val films: Int = 0) {
        internal fun line() = "$titlesMs,$liveMs,$episodes,$films"
    }

    private val counted = HashMap<String, Long>()

    @Synchronized
    fun played(owner: Long, ms: Long, live: Boolean) {
        // A clock that jumped is no film: one run is never longer than a day.
        if (ms < MIN_MS || ms > DAY_MS) return
        change(owner) { if (live) it.copy(liveMs = it.liveMs + ms) else it.copy(titlesMs = it.titlesMs + ms) }
    }

    /** [url] seen to its end. The credits say so every few seconds: once counts. */
    @Synchronized
    fun finished(owner: Long, url: String, series: Boolean) {
        val at = now()
        val before = counted.put("$owner/$url", at)
        if (before != null && at - before in 0 until WatchHistory.RESAVE_MS) return
        change(owner) { if (series) it.copy(episodes = it.episodes + 1) else it.copy(films = it.films + 1) }
    }

    /** [owner]'s days of [year] with anything in them, in order. */
    fun year(owner: Long, year: Int): List<Day> = keys().mapNotNull { k ->
        k.takeIf { it.startsWith("$owner/$year-") }?.let { dayOf(it) }
    }.sortedBy { it.date }

    fun forget(owner: Long) = keys().filter { it.startsWith("$owner/") }.forEach { write(it, null) }

    private fun change(owner: Long, op: (Day) -> Day) {
        val key = "$owner/${today()}"
        write(key, op(dayOf(key) ?: Day(today())).line())
    }

    private fun dayOf(key: String): Day? {
        val date = runCatching { LocalDate.parse(key.substringAfter('/')) }.getOrNull() ?: return null
        val p = read(key)?.split(',') ?: return null
        fun n(i: Int) = p.getOrNull(i)?.toLongOrNull() ?: 0L
        return Day(date, n(0), n(1), n(2).toInt(), n(3).toInt())
    }

    /**
     * Listens to a player: each stretch a picture ran is counted when it stops (pause, buffering, another title, the
     * end). [who]: the profile and whether it is live, for what is playing; null: not to be counted.
     */
    class Clock(private val tally: WatchTally, private val clock: () -> Long, private val who: () -> Pair<Long, Boolean>?) : Player.Listener {
        private var since = 0L
        private var owner: Pair<Long, Boolean>? = null

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            stop()
            if (!isPlaying) return
            owner = who()
            since = clock()
        }

        /** What ran so far is counted (the player goes away). */
        fun stop() {
            owner?.let { (id, live) -> tally.played(id, clock() - since, live) }
            owner = null
        }
    }

    private companion object {
        const val MIN_MS = 1_000L
        const val DAY_MS = 24 * 3_600_000L
    }
}
