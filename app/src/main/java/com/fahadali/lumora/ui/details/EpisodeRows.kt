package com.fahadali.lumora.ui.details

/**
 * The title page's episode and download rules, without Android (unit-tested, EpisodeRowsTest):
 * episode runtimes, the episode columns and where a synopsis goes, finding an episode in a long
 * season, Hide spoilers, the downloads by title key and a season's download state, and which
 * installed catalog lists a genre.
 */
internal object EpisodeRows {
    /** A season with more episodes than this gets "Find an episode" (Fallon: up to 208, One Piece 194). */
    const val FIND_FROM = 40

    /** Genre pills under the title at most (more wrapped onto a third line on the cover screen). */
    const val PILLS_MAX = 4

    fun needsFind(count: Int): Boolean = count > FIND_FROM

    /**
     * Two episode columns need this much list width each (dp): the unfolded Fold (773 / 802dp and
     * up) and a tablet. Each is then a cover-screen card (the synopsis under the row), never one
     * ~850dp card with a small still and a one-line synopsis across the page (round 1 critics).
     */
    const val TWO_COLUMNS_DP = 360

    /**
     * A row narrower than this (dp) has its synopsis under it, the download button by the title:
     * beside a still in a narrower row the synopsis held ~50 characters a line.
     */
    const val SIDE_PLOT_DP = 560

    /**
     * How many episode columns a list [listDp] wide (inside its padding) gets. Two when each keeps
     * the cover screen's room (the still, the title and the download button, the synopsis under
     * them): wider than the cover screen's 368dp list less a little.
     */
    fun columns(listDp: Int): Int = if (listDp / 2 >= TWO_COLUMNS_DP) 2 else 1

    /** The synopsis under the row, full width (the cover screen), rather than beside the still. */
    fun plotBelow(listDp: Int, columns: Int): Boolean = listDp / columns.coerceAtLeast(1) < SIDE_PLOT_DP

    /** A row's own side padding: the episode list is inset by the page's inset less this (PageMetrics). */
    const val ROW_PAD_DP = 8

    /**
     * The content width of one episode row (dp) in a list [listDp] wide with [columns]: its column
     * less the row's own padding. The still is CineSizes' STILL in it (cover screen: 352dp, a
     * 134 x 75dp still).
     */
    fun rowContentDp(listDp: Int, columns: Int): Float =
        (listDp.toFloat() / columns.coerceAtLeast(1) - 2 * ROW_PAD_DP).coerceAtLeast(0f)

    private val PLAIN = Regex("""^(\d{1,4})$""")
    private val CLOCK = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""")
    private val ISO = Regex("""^pt(?:(\d+)h)?(?:(\d+)m)?(?:\d+s)?$""")
    private val WORDS = Regex("""^(?:(\d+)\s*h(?:ours?|rs?)?\.?)?\s*(?:(\d+)\s*m(?:in(?:ute)?s?)?\.?)?$""")

    /**
     * An addon's runtime in whole minutes: "59min" and "49 min" (the TMDB addon, Cinemeta),
     * "1h 2m", "1 hr 30 min", "01:02:00" / "1:02" (hours and minutes), "PT49M", "62". Null for
     * anything else, and for zero.
     */
    fun minutes(raw: String?): Int? {
        val s = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val m = PLAIN.matchEntire(s)?.groupValues?.get(1)?.toIntOrNull()
            ?: CLOCK.matchEntire(s)?.groupValues?.let { it[1].toInt() * 60 + it[2].toInt() }
            ?: ISO.matchEntire(s)?.groupValues?.takeIf { it[1].isNotEmpty() || it[2].isNotEmpty() }
                ?.let { (it[1].toIntOrNull() ?: 0) * 60 + (it[2].toIntOrNull() ?: 0) }
            ?: WORDS.matchEntire(s)?.groupValues?.takeIf { it[1].isNotEmpty() || it[2].isNotEmpty() }
                ?.let { (it[1].toIntOrNull() ?: 0) * 60 + (it[2].toIntOrNull() ?: 0) }
        return m?.takeIf { it > 0 }
    }

    /** "49m", "1h 2m": the About card's way of writing a runtime (Durations.pretty). */
    fun label(minutes: Int): String = if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"

    /**
     * An episode's runtime in seconds: its own ([own], the TMDB addon sends one per episode), else
     * the show's ([show], Cinemeta has only that), but never the show's for the specials (season
     * 0): they run 3-7 minutes, not an episode's length.
     */
    fun runtimeSecs(own: String?, show: String?, season: Int): Long? =
        (minutes(own) ?: if (season != 0) minutes(show) else null)?.let { it * 60L }

    /** "57", "E57", "ep 57", "Episode 57", "S12E57": an episode number. */
    private val NUMBER = Regex("""^(?:s\d{1,3}\s*)?(?:e|ep|episode)?\s*\.?\s*(\d{1,4})$""", RegexOption.IGNORE_CASE)

    /**
     * The episodes of a season [query] finds: a number ("57", "E57") finds that episode first, then
     * titles with that number as a word; words find the titles holding all of them (guest names),
     * ignoring case and accents ("beyonce" finds "Beyoncé"). In the season's order within each.
     * A blank query: all of them.
     */
    fun <T> find(episodes: List<T>, query: String, number: (T) -> Int, title: (T) -> String): List<T> {
        val q = query.trim()
        if (q.isEmpty()) return episodes
        val n = NUMBER.matchEntire(q)?.groupValues?.get(1)?.toIntOrNull()
        val words = com.fahadali.lumora.data.SearchText.fold(q).split(' ').filter { it.isNotEmpty() }
        if (n == null && words.isEmpty()) return emptyList()
        val byNumber = if (n != null) episodes.filter { number(it) == n } else emptyList()
        val first = byNumber.toHashSet()
        val byTitle = episodes.filter { ep ->
            if (ep in first) return@filter false
            val t = com.fahadali.lumora.data.SearchText.fold(title(ep))
            if (n != null) t.split(' ').contains(n.toString()) else words.all { t.contains(it) }
        }
        return byNumber + byTitle
    }

    /**
     * Hide spoilers: what an episode keeps to itself (its still blurred, its synopsis hidden). Not
     * one watched, nor one not out yet; one part-played is being watched already. An Up next row
     * (nothing of it played yet: durationMs 0) is still unseen (P9): it used to show its still.
     */
    fun spoilerHidden(hide: Boolean, done: Boolean, progress: com.fahadali.lumora.data.db.WatchProgressEntity?, upcoming: Boolean): Boolean =
        hide && !done && !upcoming && (progress == null || progress.durationMs == 0L)

    private val STATE_ORDER = listOf(
        com.fahadali.lumora.data.download.DownloadItem.State.DONE,
        com.fahadali.lumora.data.download.DownloadItem.State.RUNNING,
        com.fahadali.lumora.data.download.DownloadItem.State.QUEUED,
        com.fahadali.lumora.data.download.DownloadItem.State.PAUSED,
        com.fahadali.lumora.data.download.DownloadItem.State.FAILED,
    )

    /** Each title key's download that matters most (on the phone, then running, queued, paused, failed). */
    fun byKey(items: List<com.fahadali.lumora.data.download.DownloadItem>): Map<String, com.fahadali.lumora.data.download.DownloadItem> =
        items.groupBy { it.key }.mapValues { (_, copies) -> copies.minByOrNull { STATE_ORDER.indexOf(it.state) }!! }

    /**
     * A season's downloads ([keys]: its aired episodes, in order): the keys with no copy on the
     * phone or on its way ([missing], a failed one included), how many are on their way and done,
     * and the ring's [fraction]: the average progress of the ones downloading or done.
     */
    data class SeasonState(val missing: List<String>, val inFlight: Int, val done: Int, val fraction: Float) {
        /** Every aired episode of the season is on the phone. */
        val allDone: Boolean get() = missing.isEmpty() && inFlight == 0 && done > 0
    }

    fun season(keys: List<String>, downloads: Map<String, com.fahadali.lumora.data.download.DownloadItem>): SeasonState {
        val missing = ArrayList<String>()
        var inFlight = 0
        var done = 0
        var sum = 0f
        for (k in keys) {
            val d = downloads[k]
            when {
                d == null || !d.isCopy -> missing += k
                d.state == com.fahadali.lumora.data.download.DownloadItem.State.DONE -> { done++; sum += 1f }
                else -> { inFlight++; sum += d.progress }
            }
        }
        val counted = inFlight + done
        return SeasonState(missing, inFlight, done, if (counted == 0) 0f else sum / counted)
    }

    /** The genres shown as pills: trimmed, each once (any case), the addon's order, [max] at most. */
    fun pillGenres(genres: List<String>, max: Int = PILLS_MAX): List<String> =
        genres.map(String::trim).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(max)

    /**
     * The first of [catalogs] (each one's genre options, in the profile's addon order) that lists
     * [genre], with its own spelling ("Science Fiction" is Cinemeta's "Sci-Fi"); null: none does,
     * and the pill stays plain text. A catalog with no options (any value) is no proof.
     */
    fun genreListing(genre: String, catalogs: List<List<String>>): Pair<Int, String>? {
        catalogs.forEachIndexed { i, options ->
            if (options.isEmpty()) return@forEachIndexed
            com.fahadali.lumora.data.stremio.GenreCatalogs.match(genre, options)?.let { return i to it }
        }
        return null
    }
}
