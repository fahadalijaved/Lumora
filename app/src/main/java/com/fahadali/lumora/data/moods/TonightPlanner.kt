package com.fahadali.lumora.data.moods

import java.util.Calendar
import java.util.TimeZone

/**
 * Tonight (docs/DESIGN_IDENTITY.md "As built" G.5): how long there is until bedtime, and what fits
 * in it: 2-3 episodes of the show being watched, or a film. Pure (no Android, no formatting: the
 * card formats with the phone's 12 / 24-hour clock). Unit-tested in TonightPlannerTest.
 *
 * - A night belongs to its evening, as BedtimeController.nightOf has it: until 05:59 it is still
 *   last night.
 * - Bedtime is per profile ("HH:mm", LumoraPrefs.bedtime); without one it is 23:30 on Sunday to
 *   Thursday nights and 00:30 on Friday and Saturday nights. A bedtime before noon is after
 *   midnight (the next day).
 * - Tonight shows from 17:00 until 20 minutes before bedtime; it has the whole minutes until
 *   bedtime, less 5.
 * - Every date is worked out on the zone's own calendar (never "+24 h"), so a night across a DST
 *   change has its real length.
 */
object TonightPlanner {

    /** Shown from this hour of the evening. */
    const val FROM_HOUR = 17

    /** Hidden this long before bedtime. */
    const val HIDE_BEFORE_MIN = 20

    /** Kept free before bedtime. */
    const val SPARE_MIN = 5

    /** A film fits when it is this much shorter than the time there is. */
    const val FILM_SPARE_MIN = 5

    /** An episode whose runtime nobody knows. */
    const val UNKNOWN_EPISODE_MIN = 45

    /** The most episodes Tonight suggests. */
    const val MAX_EPISODES = 3

    /** "Time for something short": an episode at most this long. */
    const val SHORT_MAX_MIN = 25

    /** Until this hour it is still last night (BedtimeController.NIGHT_TO_HOUR). */
    private const val NIGHT_ENDS_HOUR = 6

    /**
     * Tonight's window: from [fromMs] (17:00 of the evening), shown until [toMs] (bedtime - 20 min),
     * and [minutes] to spend (whole minutes until bedtime, less 5).
     */
    data class Window(val fromMs: Long, val toMs: Long, val minutes: Int) {
        /** Bedtime itself. */
        val bedtimeMs: Long get() = toMs + HIDE_BEFORE_MIN * 60_000L
    }

    /** One next episode: [label] ("S2 E4"), its runtime when known, and its numbers when known. */
    data class Episode(
        val label: String,
        val runtimeMin: Int?,
        val season: Int? = null,
        val episode: Int? = null,
        /** The episode's own url (a Stremio key), to play it. */
        val url: String? = null,
    )

    /**
     * The show being watched (the first Continue-watching series with a known next episode):
     * [nextEpisodes] in order, from the one to play. [seriesRuntimeMin]: the show's own runtime
     * (Meta.runtime), for episodes without theirs. [backdrop] / [poster] / [paletteKey]: its art,
     * for the card's thumb and glow.
     */
    data class ShowCandidate(
        val url: String,
        val title: String,
        val nextEpisodes: List<Episode>,
        val seriesRuntimeMin: Int? = null,
        val backdrop: String? = null,
        val poster: String? = null,
        val paletteKey: String? = null,
    )

    /**
     * A film that could fit: [minutes] (its runtime from a saved meta, or what's left of a started
     * one), [started], [inMyList] (with [addedAt], newest first).
     */
    data class FilmCandidate(
        val url: String,
        val title: String,
        val minutes: Int,
        val started: Boolean,
        val inMyList: Boolean,
        val addedAt: Long,
        val backdrop: String? = null,
        val poster: String? = null,
        val paletteKey: String? = null,
    )

    /** One of the card's rows: a show's episodes or a film. */
    sealed interface Pick {
        val url: String
        val title: String
        val minutes: Int
    }

    /** Episodes of [show] to watch tonight, [minutes] in all. */
    data class ShowPick(val show: ShowCandidate, val episodes: List<Episode>, override val minutes: Int) : Pick {
        override val url: String get() = show.url
        override val title: String get() = show.title
    }

    /** A [film] that fits. */
    data class FilmPick(val film: FilmCandidate) : Pick {
        override val url: String get() = film.url
        override val title: String get() = film.title
        override val minutes: Int get() = film.minutes
    }

    /**
     * What Tonight suggests in [minutes]: the [show]'s episodes and / or a [film]. When neither
     * fits, [shortPick]: one episode of 25 minutes or less ("Time for something short").
     */
    data class Plan(val show: ShowPick?, val film: FilmPick?, val minutes: Int, val shortPick: ShowPick? = null) {
        /** Nothing fits; only something short. */
        val short: Boolean get() = show == null && film == null && shortPick != null

        /** The rows the card shows, in order (at most two). */
        val picks: List<Pick> get() = if (short) listOfNotNull(shortPick) else listOfNotNull(show, film)
    }

    /**
     * Tonight's window at [now] in [zone], with [bedtime] ("HH:mm"; null or not a time: the
     * default). Null outside 17:00 .. bedtime - 20 min.
     */
    fun window(now: Long, zone: TimeZone, bedtime: String?): Window? {
        val evening = Calendar.getInstance(zone).apply {
            timeInMillis = now
            if (get(Calendar.HOUR_OF_DAY) < NIGHT_ENDS_HOUR) add(Calendar.DAY_OF_YEAR, -1)
        }
        val y = evening.get(Calendar.YEAR)
        val m = evening.get(Calendar.MONTH)
        val d = evening.get(Calendar.DAY_OF_MONTH)
        val (bedH, bedM) = parse(bedtime) ?: defaultBedtime(evening.get(Calendar.DAY_OF_WEEK))
        val from = at(zone, y, m, d, FROM_HOUR, 0, nextDay = false)
        val bed = at(zone, y, m, d, bedH, bedM, nextDay = bedH < 12)
        val to = bed - HIDE_BEFORE_MIN * 60_000L
        if (now < from || now >= to) return null
        val minutes = ((bed - now) / 60_000L).toInt() - SPARE_MIN
        if (minutes <= 0) return null
        return Window(from, to, minutes)
    }

    /** 23:30, or 00:30 on Friday and Saturday nights ([eveningDay]: the evening's Calendar.DAY_OF_WEEK). */
    internal fun defaultBedtime(eveningDay: Int): Pair<Int, Int> =
        if (eveningDay == Calendar.FRIDAY || eveningDay == Calendar.SATURDAY) 0 to 30 else 23 to 30

    /** "HH:mm" (or "H:mm") -> hour, minute; anything else: null. */
    internal fun parse(hhmm: String?): Pair<Int, Int>? {
        val m = Regex("""^\s*(\d{1,2}):(\d{2})\s*$""").matchEntire(hhmm ?: return null) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        return if (h in 0..23 && min in 0..59) h to min else null
    }

    /** [h]:[min] on the given day ([nextDay]: the day after), on [zone]'s calendar. */
    private fun at(zone: TimeZone, y: Int, mo: Int, d: Int, h: Int, min: Int, nextDay: Boolean): Long =
        Calendar.getInstance(zone).apply {
            clear()
            set(y, mo, d, 0, 0, 0)
            if (nextDay) add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, h)
            set(Calendar.MINUTE, min)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /**
     * What fits in [w]:
     * - the [show]: the most of its next episodes, up to 3, whose total fits in the window's
     *   minutes (each episode its own runtime, else the show's, else 45 min), and no more than
     *   [nightlyLeft] when a kid profile's nightly limit applies (0 or less: no episodes);
     * - a film from [films] that fits in the minutes less 5: a started one first, then My List
     *   (newest first), then the given order;
     * - neither: [Plan.shortPick], the first next episode known to be 25 minutes or less (its own
     *   runtime or the show's; null when the nightly limit is reached).
     * Null when there is nothing at all.
     */
    fun plan(w: Window, show: ShowCandidate?, films: List<FilmCandidate>, nightlyLeft: Int?): Plan? {
        val limit = nightlyLeft?.let { minOf(it, MAX_EPISODES) } ?: MAX_EPISODES
        var showPick: ShowPick? = null
        if (show != null && limit > 0) {
            val eps = ArrayList<Episode>()
            var total = 0
            for (e in show.nextEpisodes) {
                if (eps.size >= limit) break
                val len = episodeMinutes(e, show)
                if (total + len > w.minutes) break
                eps += e
                total += len
            }
            if (eps.isNotEmpty()) showPick = ShowPick(show, eps, total)
        }
        val filmPick = orderFilms(films).firstOrNull { it.minutes in 1..(w.minutes - FILM_SPARE_MIN) }?.let { FilmPick(it) }
        if (showPick != null || filmPick != null) return Plan(showPick, filmPick, w.minutes)
        val short = if (show != null && limit > 0) {
            // A known runtime only (its own or the show's): the 45-minute guess is never "short".
            show.nextEpisodes.firstOrNull { e ->
                (e.runtimeMin?.takeIf { it > 0 } ?: show.seriesRuntimeMin)?.let { it in 1..SHORT_MAX_MIN } == true
            }
                ?.let { ShowPick(show, listOf(it), episodeMinutes(it, show)) }
        } else null
        return short?.let { Plan(null, null, w.minutes, shortPick = it) }
    }

    /** An episode's minutes: its own, else the show's, else 45. */
    fun episodeMinutes(e: Episode, show: ShowCandidate): Int =
        e.runtimeMin?.takeIf { it > 0 } ?: show.seriesRuntimeMin?.takeIf { it > 0 } ?: UNKNOWN_EPISODE_MIN

    /** Started first, then My List (newest addedAt first), then the given order (a stable sort). */
    internal fun orderFilms(films: List<FilmCandidate>): List<FilmCandidate> =
        films.withIndex().sortedWith(
            compareBy<IndexedValue<FilmCandidate>> { if (it.value.started) 0 else if (it.value.inMyList) 1 else 2 }
                .thenByDescending { if (!it.value.started && it.value.inMyList) it.value.addedAt else 0L }
                .thenBy { it.index },
        ).map { it.value }

    private val HM = Regex("""^(\d+)\s*h\s*(?:(\d+)\s*(?:m|min|mins|minutes)?)?$""")
    private val MIN = Regex("""^(\d+)\s*(?:m|min|mins|minutes)?\.?$""")
    private val ISO = Regex("""^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?$""")
    private val CLOCK = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""")

    /**
     * An addon's runtime as minutes: "1h 49m", "1h49", "1 h 49 min", "2h", "109 min", "109min",
     * "59min", "49", "PT1H49M", "01:49:00", "1:49". Anything else (blank, "N/A", 0): null.
     */
    fun runtimeMinutes(raw: String?): Int? {
        val s = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val minutes = HM.matchEntire(s)?.groupValues?.let { it[1].toInt() * 60 + (it[2].toIntOrNull() ?: 0) }
            ?: MIN.matchEntire(s)?.groupValues?.get(1)?.toIntOrNull()
            ?: ISO.matchEntire(s.uppercase())?.groupValues?.takeIf { it[1].isNotEmpty() || it[2].isNotEmpty() }
                ?.let { (it[1].toIntOrNull() ?: 0) * 60 + (it[2].toIntOrNull() ?: 0) + if ((it[3].toIntOrNull() ?: 0) >= 30) 1 else 0 }
            // "01:49:00" and "1:49" are hours and minutes (a runtime is never minutes:seconds here).
            ?: CLOCK.matchEntire(s)?.groupValues?.let { g -> g[1].toInt() * 60 + g[2].toInt() }
        return minutes?.takeIf { it in 1..(24 * 60) }
    }

    /** [now] plus [minutes], rounded up to the next whole minute (a time already on the minute stays). */
    fun endsAt(now: Long, minutes: Int): Long {
        val t = now + minutes * 60_000L
        return Math.floorDiv(t + 59_999L, 60_000L) * 60_000L
    }
}
