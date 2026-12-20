package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.TitleFactsEntity
import com.fahadali.lumora.data.stremio.Meta
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.People
import com.fahadali.lumora.data.stremio.Stremio
import java.time.Instant
import java.time.ZoneOffset

/**
 * What is known about one title beyond its row (B5, Room v6's title_facts): enough for a page to
 * say it without the network. The year (and a series' last year), the genres in the addon's own
 * words and order, the synopsis, the runtime, the rating, the age rating, the status, the awards,
 * the country, the release, when the next episode airs and when the newest one did, and the
 * people (directors, writers, the top-billed cast, [People.norm]'d for matching).
 *
 * [owner]: 0 for a Stremio key (the same title in every profile), else the playlist the url is
 * from ([Facts.ownerOf]). [depth]: what wrote it ([Facts.DEPTH_CATALOG] < [Facts.DEPTH_LIST] <
 * [Facts.DEPTH_META]); [updatedAt]: when they last changed.
 */
data class TitleFacts(
    val owner: Long,
    val url: String,
    val imdbId: String? = null,
    val year: Int? = null,
    val yearEnd: Int? = null,
    val genres: List<String> = emptyList(),
    val description: String? = null,
    val runtimeMin: Int? = null,
    val imdbRating: String? = null,
    val certification: String? = null,
    val status: String? = null,
    val awards: String? = null,
    val country: String? = null,
    val releasedMs: Long? = null,
    val nextAirMs: Long? = null,
    val lastAirMs: Long? = null,
    val people: List<String> = emptyList(),
    val depth: Int = Facts.DEPTH_CATALOG,
    val updatedAt: Long = 0,
)

/**
 * The rules of [TitleFacts], pure (no Android, no database: FactsTest runs them): where facts come
 * from (a catalog item, an Xtream list item or info answer, a full meta), how two copies merge,
 * and the line a poster shows ("2021 · Sci-Fi").
 */
object Facts {
    /** A catalog item (an addon's list page): a few fields, a synopsis when the addon sends one. */
    const val DEPTH_CATALOG = 0

    /** A provider's own list (Xtream get_vod_streams / get_series items). */
    const val DEPTH_LIST = 1

    /** A full meta (an addon's meta, Xtream's get_vod_info / get_series_info). */
    const val DEPTH_META = 2

    /** Top-billed cast kept per title (Cinemeta's catalog items name three, its metas more). */
    private const val CAST_KEPT = 5

    private const val MIN_YEAR = 1870
    private const val MAX_YEAR = 2100

    /** At most a day: "1440 min" is a provider's typo for something else. */
    private const val MAX_RUNTIME_MIN = 24 * 60

    private const val STREMIO_PREFIX = "stremio:"

    /** Whose facts these are: 0 for a Stremio key (every profile's), else [playlistId]. */
    fun ownerOf(playlistId: Long, url: String): Long = if (url.startsWith(STREMIO_PREFIX)) 0L else playlistId

    // ── Sources ──

    /**
     * A catalog item's facts (a refresh's catalog and genre pages, search pages): its key, IMDb
     * id, year(s), genres, synopsis, rating and people. Owner 0 (a Stremio key), [DEPTH_CATALOG].
     */
    fun fromPreview(m: MetaPreview, now: Long): TitleFacts {
        val (year, yearEnd) = years(m.releaseInfo)
        val url = Stremio.key(m.type, m.id)
        return TitleFacts(
            owner = ownerOf(0, url),
            url = url,
            imdbId = text(m.imdbId),
            year = year,
            yearEnd = yearEnd,
            genres = cleanList(m.genres),
            description = text(m.description),
            imdbRating = rating(m.imdbRating),
            people = people(m.director, m.writers, m.cast),
            depth = DEPTH_CATALOG,
            updatedAt = now,
        )
    }

    /**
     * A full meta's facts: [fromPreview]'s plus the runtime ("59min", "1h 49m", "109 min",
     * "01:49:00"), age rating, status, awards, country and release, the next episode not out yet
     * at [now] and the newest one out (specials left out when the show has regular seasons).
     * [DEPTH_META]. The year falls back to the release's when the meta has no release line.
     */
    fun fromMeta(m: Meta, now: Long): TitleFacts {
        val base = fromPreview(m.preview, now)
        val released = AirDates.parse(m.released)
        val regular = m.videos.any { it.season > 0 }
        val aired = m.videos.asSequence()
            .filter { !regular || it.season > 0 }
            .mapNotNull { AirDates.parse(it.released) }
            .toList()
        return base.copy(
            imdbId = text(m.imdbId) ?: base.imdbId,
            year = base.year ?: released?.let(::utcYear),
            runtimeMin = runtimeMin(m.runtime),
            certification = text(m.certification),
            status = text(m.status),
            awards = text(m.awards),
            country = text(m.country),
            releasedMs = released,
            nextAirMs = aired.filter { AirDates.upcoming(it, now) }.minOrNull(),
            lastAirMs = aired.filter { !AirDates.upcoming(it, now) }.maxOrNull(),
            people = people(m.director, m.writers, m.cast).ifEmpty { base.people },
            depth = DEPTH_META,
        )
    }

    /**
     * An Xtream title's facts, from a list item ([depth] [DEPTH_LIST]) or its info call
     * ([DEPTH_META]): the plot, the genres ("Action, Drama" / "Action / Drama"; "Action &
     * Adventure" is one), the release ("2021-10-22", "2021"), the rating, the cast and directors
     * ("A, B"), the runtime ("01:52:00", "112", "45 min"). Owned by [playlistId].
     */
    fun fromXtream(
        playlistId: Long,
        url: String,
        plot: String?,
        genre: String?,
        releaseDate: String?,
        rating: String?,
        cast: String?,
        director: String?,
        duration: String?,
        depth: Int,
        now: Long,
    ): TitleFacts {
        val released = AirDates.parse(releaseDate)
        return TitleFacts(
            owner = ownerOf(playlistId, url),
            url = url,
            year = years(releaseDate).first ?: released?.let(::utcYear) ?: anyYear(releaseDate),
            genres = cleanList(genre?.split(GENRE_SEPARATORS).orEmpty()),
            description = text(plot),
            runtimeMin = runtimeMin(duration),
            imdbRating = rating(rating),
            releasedMs = released,
            people = people(names(director), emptyList(), names(cast)),
            depth = depth,
            updatedAt = now,
        )
    }

    // ── Merging ──

    /**
     * [old] (kept) and [new] (just learned) as one, field by field: a value never turns null (an
     * empty list counts as none), and a shallower source never overwrites a deeper one's value (a
     * catalog page after the meta keeps the meta's synopsis); at the same depth or deeper, the
     * newer value wins. [depth] and [updatedAt] are the larger. Two dates are the exception, so a
     * stale one is never shown as news: the next air date is dropped once it has passed (at
     * [new]'s time), and the newest air date is the later of the two.
     */
    fun merge(old: TitleFacts?, new: TitleFacts): TitleFacts {
        if (old == null) return new
        val newWins = new.depth >= old.depth
        fun <T> pick(o: T?, n: T?): T? = if (newWins) n ?: o else o ?: n
        fun pickList(o: List<String>, n: List<String>): List<String> = if (newWins) n.ifEmpty { o } else o.ifEmpty { n }
        val stillAhead = old.nextAirMs?.takeIf { new.updatedAt <= 0 || it > new.updatedAt }
        return TitleFacts(
            owner = new.owner,
            url = new.url,
            imdbId = pick(old.imdbId, new.imdbId),
            year = pick(old.year, new.year),
            yearEnd = pick(old.yearEnd, new.yearEnd),
            genres = pickList(old.genres, new.genres),
            description = pick(old.description, new.description),
            runtimeMin = pick(old.runtimeMin, new.runtimeMin),
            imdbRating = pick(old.imdbRating, new.imdbRating),
            certification = pick(old.certification, new.certification),
            status = pick(old.status, new.status),
            awards = pick(old.awards, new.awards),
            country = pick(old.country, new.country),
            releasedMs = pick(old.releasedMs, new.releasedMs),
            nextAirMs = pick(stillAhead, new.nextAirMs),
            lastAirMs = listOfNotNull(old.lastAirMs, new.lastAirMs).maxOrNull(),
            people = pickList(old.people, new.people),
            depth = maxOf(old.depth, new.depth),
            updatedAt = maxOf(old.updatedAt, new.updatedAt),
        )
    }

    /** The same facts, whenever they were written ([TitleFacts.updatedAt] aside): nothing to store. */
    fun sameFacts(a: TitleFacts, b: TitleFacts): Boolean = a.copy(updatedAt = 0) == b.copy(updatedAt = 0)

    // ── Reading ──

    private val YEARS = Regex("""^\s*(\d{4})(?!\d)(?:\s*[-–—]\s*(?:(\d{4})(?!\d))?)?""")
    private val ANY_YEAR = Regex("""(?<!\d)(1[89]\d{2}|20\d{2})(?!\d)""")

    /**
     * A release line's first and last year: "2016" (2016, null), "2016-2021" / "2016–2021"
     * (2016, 2021), "2016–" / "2021-" (still running: (year, null)), a date "2016-01-05" (2016,
     * null); "N/A", "" and anything else (null, null). A last year before the first is dropped.
     */
    fun years(releaseInfo: String?): Pair<Int?, Int?> {
        val m = releaseInfo?.let { YEARS.find(it) } ?: return null to null
        val start = m.groupValues[1].toInt().takeIf { it in MIN_YEAR..MAX_YEAR } ?: return null to null
        val end = m.groupValues[2].toIntOrNull()?.takeIf { it in start..MAX_YEAR }
        return start to end
    }

    /** The decade a year is in: 1994 -> 1990. */
    fun decade(year: Int?): Int? = year?.let { it / 10 * 10 }

    /**
     * The line under a poster: the year ("2021", a series "2016–2021") and the first [genres]
     * genres, joined with " · " ("2021 · Sci-Fi"). Null when there is neither.
     */
    fun line(f: TitleFacts?, genres: Int = 1): String? {
        f ?: return null
        val years = f.year?.let { start -> f.yearEnd?.takeIf { it != start }?.let { "$start–$it" } ?: start.toString() }
        val parts = listOfNotNull(years) + f.genres.take(genres.coerceAtLeast(0))
        return parts.joinToString(" · ").ifEmpty { null }
    }

    private val HMS = Regex("""^(\d{1,2}):(\d{2}):(\d{2})$""")
    private val HM = Regex("""^(\d{1,2}):(\d{2})$""")
    private val MINUTES = Regex("""^(\d+)\s*(?:m|min|mins|minutes?)?\.?$""", RegexOption.IGNORE_CASE)
    private val HOURS = Regex("""^(\d+)\s*h(?:ours?|rs?)?\.?(?:\s*(\d+)\s*(?:m|min|mins|minutes?)?\.?)?$""", RegexOption.IGNORE_CASE)

    /**
     * A runtime in minutes, as ui/common/Durations reads them (data never imports ui):
     * "01:52:00" and "1:52" (hours and minutes), "112", "112 min", "59min", and "1h 49m" /
     * "1h49min" / "2h". Null for anything else, nothing, or more than a day.
     */
    fun runtimeMin(raw: String?): Int? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val minutes = HMS.matchEntire(s)?.groupValues?.let { it[1].toInt() * 60 + it[2].toInt() }
            ?: HM.matchEntire(s)?.groupValues?.let { it[1].toInt() * 60 + it[2].toInt() }
            ?: MINUTES.matchEntire(s)?.groupValues?.get(1)?.toIntOrNull()
            ?: HOURS.matchEntire(s)?.groupValues?.let { (it[1].toIntOrNull() ?: 0) * 60 + (it[2].toIntOrNull() ?: 0) }
            ?: return null
        return minutes.takeIf { it in 1..MAX_RUNTIME_MIN }
    }

    /**
     * A grid's genres from its genre lists counted ([lists]: an encoded list, "|Action|Drama|", and
     * how many titles have exactly it): each genre's titles added up, two spellings that differ
     * only in case as one (under the spelling more titles have), most titles first, then A-Z.
     */
    fun genreCounts(lists: List<Pair<String?, Int>>): List<Pair<String, Int>> {
        val totals = HashMap<String, Int>()
        val spellings = HashMap<String, HashMap<String, Int>>()
        for ((encoded, count) in lists) {
            if (count <= 0) continue
            for (g in decodeList(encoded).distinctBy { it.lowercase() }) {
                val key = g.lowercase()
                totals[key] = (totals[key] ?: 0) + count
                val votes = spellings.getOrPut(key) { HashMap() }
                votes[g] = (votes[g] ?: 0) + count
            }
        }
        return totals.map { (key, total) ->
            val spelled = spellings.getValue(key).entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .first().key
            spelled to total
        }.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase() })
    }

    // ── Lists in a column ──

    /**
     * A list as one column: "|A|B|" (so `LIKE '%|A|%'` finds one value whole), each value trimmed,
     * a '|' inside one dropped, blanks and repeats left out. Null when nothing is left.
     */
    fun encodeList(values: List<String>): String? {
        val clean = cleanList(values.map { it.replace("|", "") })
        return if (clean.isEmpty()) null else clean.joinToString("|", prefix = "|", postfix = "|")
    }

    /** [encodeList] read back. */
    fun decodeList(s: String?): List<String> = s?.split('|')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    // ── The table ──

    fun toEntity(f: TitleFacts): TitleFactsEntity = TitleFactsEntity(
        owner = f.owner,
        url = f.url,
        imdbId = f.imdbId,
        year = f.year,
        yearEnd = f.yearEnd,
        genres = encodeList(f.genres),
        description = f.description,
        runtimeMin = f.runtimeMin,
        imdbRating = f.imdbRating,
        certification = f.certification,
        status = f.status,
        awards = f.awards,
        country = f.country,
        releasedMs = f.releasedMs,
        nextAirMs = f.nextAirMs,
        lastAirMs = f.lastAirMs,
        people = encodeList(f.people),
        depth = f.depth,
        updatedAt = f.updatedAt,
    )

    fun fromEntity(e: TitleFactsEntity): TitleFacts = TitleFacts(
        owner = e.owner,
        url = e.url,
        imdbId = e.imdbId,
        year = e.year,
        yearEnd = e.yearEnd,
        genres = decodeList(e.genres),
        description = e.description,
        runtimeMin = e.runtimeMin,
        imdbRating = e.imdbRating,
        certification = e.certification,
        status = e.status,
        awards = e.awards,
        country = e.country,
        releasedMs = e.releasedMs,
        nextAirMs = e.nextAirMs,
        lastAirMs = e.lastAirMs,
        people = decodeList(e.people),
        depth = e.depth,
        updatedAt = e.updatedAt,
    )

    // ── Small rules ──

    /** "Action, Drama", "Action / Drama", "Action|Drama", the Arabic comma; never '&' ("Action & Adventure"). */
    private val GENRE_SEPARATORS = Regex("""\s*[,/|،]\s*""")

    /** Trimmed, without blanks, "N/A" or repeats (the first spelling kept), in order. */
    private fun cleanList(values: List<String>): List<String> {
        val out = ArrayList<String>(values.size)
        val seen = HashSet<String>()
        for (v in values) {
            val t = text(v) ?: continue
            if (seen.add(t.lowercase())) out += t
        }
        return out
    }

    /** Trimmed text; null when blank or "N/A". */
    private fun text(s: String?): String? = s?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", ignoreCase = true) }

    /** A rating as given ("7.5"); null when blank, "N/A" or zero ("0", "0.0": the provider has none). */
    private fun rating(s: String?): String? = text(s)?.takeIf { r -> r.toDoubleOrNull()?.let { it > 0.0 } ?: true }

    /** "A, B" as names. */
    private fun names(s: String?): List<String> = s?.split(',').orEmpty()

    /** Directors, writers, then the top-billed [CAST_KEPT] of the cast, [People.norm]'d, once each. */
    private fun people(directors: List<String>, writers: List<String>, cast: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (n in directors + writers + cast.take(CAST_KEPT)) {
            val p = People.norm(n).replace("|", "")
            if (p.isNotEmpty()) out += p
        }
        return out.toList()
    }

    private fun utcYear(ms: Long): Int? = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).year.takeIf { it in MIN_YEAR..MAX_YEAR }

    private fun anyYear(s: String?): Int? = s?.let { ANY_YEAR.find(it)?.groupValues?.get(1)?.toIntOrNull() }?.takeIf { it in MIN_YEAR..MAX_YEAR }
}
