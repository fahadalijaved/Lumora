package com.fahadali.lumora.ui.home

import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.cine.CineCopy
import java.util.Locale

/**
 * Home's row headers (Lumora Cinematic, docs/DESIGN_CINEMATIC.md 5.2 and 4.4). One system
 * (docs/DESIGN_ONE_SYSTEM.md 3, 2026-10-28): a plain title, and a subtitle ONLY on rows that explain
 * themselves (Because you watched, More from <category>, mood rows); the table's other subtitles
 * are gone ([continueWatching], [myList], [top10], [newTitles], [topRated], [channels], [editorial]
 * give none; [catalog] still splits the raw name, and Home shows its title alone). Pure
 * Kotlin (no Android), unit-tested in RowTitlesTest; the copy comes in through [Words]
 * (strings_cine_home in the app, plain words in the tests).
 *
 * | Row | Title | Subtitle |
 * |---|---|---|
 * | Continue watching | Continue watching | Pick up where you left off |
 * | My List | My List | "12 titles" |
 * | Because you watched | More epic sci-fi like Dune (Lumora G.7; no phrase: Because you watched Dune) | Similar stories, cast and kind |
 * | Top 10 (Stremio) | Top 10 movies / series | Most popular right now |
 * | Catalog "TMDB Top Rated · Series" | Top Rated | Series · TMDB |
 * | Catalog "Popular · Movies" (no known provider) | Popular | Movies · <addon name> |
 * | Popular in <genre> | Popular in Sci-Fi | Movies |
 * | Stremio TV catalog "<name> · Live TV" | <name> | Live TV |
 * | IPTV New movies / series | New movies | Added this week (else: Recently added) |
 * | IPTV Top rated | Top rated movies | <playlist name> |
 * | Favourite / recent channels | Favourite channels | Live TV |
 * | More from <category> (IPTV) | More from <category> | Because you watched <title> |
 *
 * A row's raw title (Row.title) stays what it was: it is what keys, Edit rows and "<row> hidden"
 * use. Only the header shows the split.
 */
internal object RowTitles {

    /** [word] as it stands inside a line: "Popular movies". Not in German, whose nouns keep their capital ("Beliebte Filme"). */
    fun midLine(word: String, locale: java.util.Locale): String =
        if (locale.language == "de") word else word.lowercase(locale)

    /** What a row header shows: [title] (never empty unless the raw name was) and [subtitle] (null: none). */
    data class Heading(val title: String, val subtitle: String?)

    /** The table's copy: the app's strings, or plain words in tests. */
    class Words(
        /** The kind labels a Home catalog name ends with ("Top Rated · Series"): Movies, Series, Live TV. */
        val kinds: Collection<String>,
        /** "Live TV": the channel rows' subtitle. */
        val liveTv: String,
        /** "Pick up where you left off". */
        val continueWatching: String,
        /** "Similar stories, cast and kind". */
        val because: String,
        /** "Most popular right now". */
        val top10: String,
        /** "Added this week": every title of a New row was added in the last 7 days. */
        val newThisWeek: String,
        /** "Recently added": a New row with older titles in it too (or no dates at all). */
        val newRecently: String,
        /** "12 titles" (a plural). */
        val titles: (count: Int) -> String,
        /** "Because you watched Dune". */
        val becauseYouWatched: (title: String) -> String,
        /** Two parts of a subtitle: "Series · TMDB". */
        val pair: (first: String, second: String) -> String,
        /**
         * Lumora's name for a catalog every addon has ([editorial]): "Popular movies", "Movies from
         * around the world"; [kind] is the catalog's kind label as written, null when it named none.
         * A function, not fixed words, so a translation can put the kind wherever its grammar wants it.
         */
        val editorial: (which: Editorial, kind: String?) -> String,
        /** A streaming service's row ("Netflix movies"); [kind] null (a tab of one kind): its name. */
        val service: (name: String, kind: String?) -> String = { name, kind -> listOfNotNull(name, kind).joinToString(KIND_SEPARATOR) },
    )

    /** The catalogs every addon has, by what they are rather than by what each addon calls them. */
    enum class Editorial { POPULAR, TOP_RATED, TRENDING, NEW, WORLD, ON_TV_TODAY }

    /**
     * The providers a catalog name may start with ("TMDB Top Rated"), stripped into the subtitle
     * (case-insensitive, whole word), spelled as the brands spell themselves.
     */
    val PROVIDERS = listOf("TMDB", "TVmaze", "Trakt", "Cinemeta", "IMDb", "AniList", "Kitsu", "MAL")

    /** How Home joins a catalog's name and its kind ("Popular · Movies"). */
    const val KIND_SEPARATOR = " · "

    /** One system (docs/DESIGN_ONE_SYSTEM.md 3): rows that don't explain themselves have no subtitle. */
    @Suppress("UNUSED_PARAMETER")
    fun continueWatching(title: String, w: Words) = Heading(title, null)

    /** My List: the title alone (One system: no "12 titles" line). */
    @Suppress("UNUSED_PARAMETER")
    fun myList(title: String, count: Int?, w: Words) = Heading(title, null)

    /**
     * Because you watched (P1), titled by mood (Lumora, docs/DESIGN_IDENTITY.md "As built" G.7):
     * [moodTitle] ("More tense thrillers like Sicario", MoodTitles.because) when the seed's genres
     * give a phrase, else today's [title] ("Because you watched Sicario"). The subtitle stays.
     */
    fun because(title: String, w: Words, moodTitle: String? = null) =
        Heading(moodTitle?.trim()?.takeIf { it.isNotEmpty() } ?: title, w.because)

    @Suppress("UNUSED_PARAMETER")
    fun top10(title: String, w: Words) = Heading(title, null)

    /** A New movies / series row: the title alone (One system). */
    @Suppress("UNUSED_PARAMETER")
    fun newTitles(title: String, allThisWeek: Boolean, w: Words) = Heading(title, null)

    /** IPTV's Top rated: the title alone (One system: no playlist line). */
    @Suppress("UNUSED_PARAMETER")
    fun topRated(title: String, playlist: String?) = Heading(title, null)

    /** Favourite and recently watched channels: the title alone (One system). */
    @Suppress("UNUSED_PARAMETER")
    fun channels(title: String, w: Words) = Heading(title, null)

    /** [h]'s title alone: a row that doesn't explain itself (docs/DESIGN_ONE_SYSTEM.md 3). */
    fun plain(h: Heading) = Heading(h.title, null)

    /** IPTV's "More from <category>": the title it was picked for ([seed] blank: no subtitle). */
    fun moreFrom(title: String, seed: String?, w: Words) =
        Heading(title, seed?.trim()?.takeIf { it.isNotEmpty() }?.let(w.becauseYouWatched))

    /**
     * A Stremio catalog that didn't answer the last refresh (R1-10's B8: it keeps the titles it had):
     * its line says so in front of what it says anyway, "Couldn't update · Movies · Cinemeta"
     * ([withLine], r1_data_catalog_stale), or [alone] ("Couldn't update") when it has no line. The
     * title stays; a refresh that answered gives the plain heading back.
     */
    fun stale(h: Heading, withLine: (subtitle: String) -> String, alone: String) =
        Heading(h.title, h.subtitle?.takeIf { it.isNotBlank() }?.let(withLine) ?: alone)

    /**
     * A catalog row's raw name split into a title and a subtitle:
     *  1. the kind suffix Home adds (" · Movies", " · Series", " · Live TV", any of [Words.kinds])
     *     goes to the subtitle;
     *  2. a trailing "(Cinemeta)" that names the [addon] or a known provider (Stremio's way of
     *     telling two "Popular" catalogs apart) goes to the subtitle;
     *  3. a leading known provider ([PROVIDERS], case-insensitive, a whole word followed by a space
     *     or a separator such as ":" or "-") goes to the subtitle, in the brand's own spelling;
     *  4. with no provider, the [addon]'s name is the source ("Movies · Cinemeta").
     * The rest of the name keeps the addon's own casing (it may not be English). A name that is
     * only a provider stays the title ("TMDB"), and a name with nothing before its kind suffix is
     * titled by the kind; the title is never empty unless the raw name was.
     */
    fun catalog(raw: String, w: Words, addon: String? = null): Heading {
        val full = raw.trim()
        if (full.isEmpty()) return Heading(raw, null)
        var name = full
        var kind: String? = null
        for (k in w.kinds) {
            if (k.isNotBlank() && name.endsWith(KIND_SEPARATOR + k)) {
                kind = k
                name = name.dropLast(KIND_SEPARATOR.length + k.length).trim()
                break
            }
        }
        val addonName = addon?.trim()?.takeIf { it.isNotEmpty() }
        var source: String? = null
        TRAILING.matchEntire(name)?.let { m ->
            val inner = m.groupValues[2].trim()
            val provider = providerOf(inner)
            if (provider != null || (addonName != null && inner.equals(addonName, ignoreCase = true))) {
                source = provider ?: inner
                name = m.groupValues[1].trim()
            }
        }
        LEADING.find(name)?.let { m ->
            val rest = m.groupValues[2].trim()
            if (rest.isNotEmpty()) {
                // The trailing name, when there was one, was the addon's: the prefix says more.
                source = providerOf(m.groupValues[1]) ?: source
                name = rest
            }
        }
        if (name.isEmpty()) {
            // Nothing but the kind (" · Movies"): the kind is the title.
            name = kind ?: full
            kind = null
        }
        if (source == null && addonName != null && !addonName.equals(name, ignoreCase = true)) source = addonName
        val subtitle = listOfNotNull(kind, source).takeIf { it.isNotEmpty() }?.reduce(w.pair)
        return Heading(name, subtitle)
    }

    /**
     * Lumora's words for the catalogs every addon has, from a [catalog] heading: "Popular · Movies ·
     * Cinemeta" reads "Popular movies", "Featured" (Cinemeta's IMDb rating list) "Top rated movies",
     * "Year" "New movies". Never the addon's name (it's plumbing, not a reason to watch), and no
     * subtitle (docs/DESIGN_ONE_SYSTEM.md 3: only rows that explain themselves have one); any other
     * catalog keeps its own title.
     */
    fun editorial(h: Heading, w: Words): Heading {
        val parts = h.subtitle?.split(SUB_SEPARATOR)?.map { it.trim() }.orEmpty()
        val kind = parts.firstOrNull { p -> w.kinds.any { it.equals(p, ignoreCase = true) } }
        val which = when (h.title.trim().lowercase()) {
            "popular", "most popular", "top" -> Editorial.POPULAR
            "featured", "top rated", "imdb rating", "highest rated", "best rated" -> Editorial.TOP_RATED
            "trending", "trending now" -> Editorial.TRENDING
            "year", "by year", "new", "new releases", "latest", "latest releases" -> Editorial.NEW
            "language", "by language" -> Editorial.WORLD
            "airing today" -> Editorial.ON_TV_TODAY
            else -> {
                val service = com.fahadali.lumora.data.stremio.StreamingServices.serviceOf(h.title) ?: return Heading(h.title, null)
                return Heading(w.service(service, kind), null)
            }
        }
        return Heading(w.editorial(which, if (which == Editorial.ON_TV_TODAY) null else kind), null)
    }

    private const val SUB_SEPARATOR = "·"

    /** [word] as one of [PROVIDERS] (its brand spelling), or null. */
    private fun providerOf(word: String): String? =
        PROVIDERS.firstOrNull { it.equals(word.trim(), ignoreCase = true) }

    /** "Popular (Cinemeta)": the name, then what is in the brackets at its very end. */
    private val TRAILING = Regex("""^(.*\S)\s*\(([^()]+)\)$""")

    /**
     * A known provider at the start, as a whole word, then a separator (":", "-", "–", "—", "|",
     * "/", "·", spaces around it allowed) or at least one space, and the rest. The separator is
     * tried first, so "TMDB - Popular" leaves "Popular", not "- Popular". "Malcolm" and "IMDb's"
     * don't match.
     */
    private val LEADING = Regex(
        "^(" + PROVIDERS.joinToString("|") { Regex.escape(it) } + """)(?:\s*[:\-–—|/·]+\s*|\s+)(.*)$""",
        RegexOption.IGNORE_CASE,
    )
}

/**
 * Which of a page's rows is its one FEATURED row (docs 5.2: "big, normal, normal, big"): the first
 * catalog row after the first Top 10 row, or the first catalog row when there is no Top 10 (the
 * Movies / Series tabs without one, IPTV pages) or none after it (the user moved the Top 10 down).
 * Pure; [ranked] and [candidate] are per row, in the page's order. -1: no row is featured.
 */
internal object HomeRowLayout {
    fun featuredIndex(ranked: List<Boolean>, candidate: List<Boolean>): Int {
        val n = minOf(ranked.size, candidate.size)
        val top = (0 until n).firstOrNull { ranked[it] }
        if (top != null) {
            for (i in top + 1 until n) if (candidate[i] && !ranked[i]) return i
        }
        for (i in 0 until n) if (candidate[i] && !ranked[i]) return i
        return -1
    }

    /**
     * The ONE Top 10 of a page (docs 5.2: "one featured row and one Top 10 per page"; D-08 left
     * Stremio Home with two): a tab ranks its own kind ([pageKind]); Home ranks movies when the
     * profile has a movie chart, else series. [charts]: the kinds that have a popularity chart.
     * Null: no Top 10 on this page. The other kind's chart stays a plain catalog row.
     */
    fun top10Kind(pageKind: String?, charts: Collection<String>): String? = when {
        pageKind != null -> pageKind.takeIf { it in charts }
        Kind.MOVIE in charts -> Kind.MOVIE
        Kind.SERIES in charts -> Kind.SERIES
        else -> null
    }

    /**
     * The first row's top margin under the hero, so its header's TEXT starts [textGap] under the
     * hero (docs 3.2: 24dp; every row's 28dp margin put it about 30dp down, docs 14.6, 4). The
     * header is at least [headerMin] tall (48dp) and centres its text block ([block]: the title's
     * line, plus 2dp and the subtitle's line when it has one), so what it leaves above the text
     * comes off. Never negative (a big font fills the header: the margin is the whole gap). Any unit.
     */
    fun firstGap(textGap: Float, headerMin: Float, block: Float): Float =
        (textGap - ((headerMin - block) / 2f).coerceAtLeast(0f)).coerceAtLeast(0f)
}

/**
 * The time chip on a Continue-watching card (docs 4.5), top-end on the art: the time LEFT ("23m
 * left", "1h 51m left": CineCopy.timeLeft) for anything being watched; "Up next" for an episode nothing of which was
 * played yet; the accent "New episode" for a new one, unless the card's NEW EPISODE status pill
 * (top-start, TileBadges) already says so ([pillSaysNew]): two badges never say the same thing,
 * so the chip then says the time left, or "Up next" when there is no time yet. Pure.
 */
internal object ResumeChip {

    enum class Kind { TIME, NEW_EPISODE, UP_NEXT }

    /** [minutes]: the time left, for [Kind.TIME] only (0 otherwise). */
    data class Chip(val kind: Kind, val minutes: Int = 0)

    /**
     * [minutesLeft]: whole minutes left, rounded up (null: nothing played yet, no duration);
     * [newEpisode]: the episode feed calls it new; [pillSaysNew]: the status pill shows NEW EPISODE.
     */
    fun of(minutesLeft: Int?, newEpisode: Boolean, pillSaysNew: Boolean): Chip = when {
        minutesLeft != null && minutesLeft > 0 -> Chip(Kind.TIME, minutesLeft)
        newEpisode && !pillSaysNew -> Chip(Kind.NEW_EPISODE)
        else -> Chip(Kind.UP_NEXT)
    }
}

/**
 * Time left, as the cinematic copy says it (docs 1.8: time LEFT, never a percentage). Pure. The
 * words are the phone's one copy (R3-03: CineCopy.timeLeft, "23m left", "1h 51m left"); this only
 * says whether there is time left to say, and how it splits.
 */
internal object TimeLeft {

    /**
     * Whole minutes left of [durationMs] at [positionMs], rounded up (never "0 min"); null when the
     * length isn't known (an Up next, nothing played) or nothing is left.
     */
    fun minutes(durationMs: Long, positionMs: Long): Int? {
        if (durationMs <= 0L) return null
        val left = durationMs - positionMs.coerceAtLeast(0L)
        if (left <= 0L) return null
        return ((left + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
    }

    /**
     * [minutes] as (hours, minutes): hours from 60 minutes up (111 -> 1h 51m), else (0, minutes);
     * CineCopy's split, so the chip and the hero can't disagree. Nothing left: (0, 0).
     */
    fun split(minutes: Int): Pair<Int, Int> =
        if (minutes <= 0) 0 to 0 else CineCopy.parts(minutes * MINUTE_MS)

    private const val MINUTE_MS = 60_000L

    /** For logs and tests: "1h 51m", "2h", "23m". */
    fun short(minutes: Int): String {
        val (h, m) = split(minutes)
        return when {
            h == 0 -> "${m}m"
            m == 0 -> "${h}h"
            else -> String.format(Locale.ROOT, "%dh %dm", h, m)
        }
    }
}
