package com.fahadali.lumora.ui.details

import com.fahadali.lumora.data.AirDates
import com.fahadali.lumora.data.stremio.Meta
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The title page's meta line and Facts table (Lumora Cinematic, D-04; docs/DESIGN_CINEMATIC.md
 * 5.3), without Android (unit-tested, TitleFactsTest). The table replaced the About card.
 *
 * Only facts the header doesn't show already: the meta line has the year, the runtime (or the
 * seasons) and the genres, the chips have the rating and the certification, and the crew line under
 * the cast has the director. What is left, in this order: Released (the full date, only when the
 * ISO date is known: a bare year is the meta line's), Status (as the addon gives it), Country (a
 * code becomes its name in the app's language: "usa" and "US" are "United States"), Awards (all of
 * it; the header's callout has only "Won 4 Oscars"), Writers (Creators on a series) and, for an
 * IPTV film, Video ("1080p · H.264"). Blank values and "N/A" are dropped.
 */
internal object TitleFacts {

    /** " · " between the parts of the meta line. */
    const val DOT = " · "

    /** The meta line names two genres at most (the Details tab has them all, as chips). */
    const val LINE_GENRES = 2

    /** The header's meta [line], and the player's [subtitle]: the same without the kind. */
    data class MetaLine(val line: String, val subtitle: String)

    /**
     * The meta dot line on the art (docs 5.3): "<kind> · <year> · <runtime, or the seasons> · <two
     * genres>", e.g. "Movie · 2021 · 2h 35m · Sci-Fi, Adventure". The year is [release]'s first
     * four characters when they are one ("2019-04-14", "2019–2023"), else [nameYear] (an IPTV name
     * carries one: "Dune (2021)"); [extra] is a runtime made readable ("112" is "1h 52m") or a text
     * kept as it is ("3 Seasons"); the genres trimmed, each once, the addon's order. Missing parts
     * are left out, never shown empty. IMDb's rating is its own mark (a chip), never in here.
     *
     * One system (docs/DESIGN_ONE_SYSTEM.md 2: no boxed chips for type / rating / year): the
     * [certification] ("PG-13", upper-cased, "N/A" dropped) and a provider's own [score] ("★ 7.6",
     * an IPTV title's) are plain parts of the [MetaLine.line] after the year: "Movie · 2010 · ★ 7.6
     * · PG-13 · 2h 28m · Sci-Fi". Never in the player's subtitle.
     */
    fun metaLine(
        kind: String,
        release: String?,
        nameYear: String?,
        extra: String?,
        genres: List<String>,
        certification: String? = null,
        score: String? = null,
    ): MetaLine {
        val year = release?.trim()?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) } ?: nameYear?.trim()?.takeIf { it.isNotEmpty() }
        val names = genres.map(String::trim).filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }.take(LINE_GENRES)
        val runtime = com.fahadali.lumora.ui.common.Durations.pretty(extra)
        val genreText = names.joinToString(", ").ifEmpty { null }
        val cert = certification?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() && it != "N/A" }
        val stars = score?.trim()?.removePrefix("★")?.trim()?.takeIf { it.isNotEmpty() }?.let { "★ $it" }
        val rest = listOfNotNull(year, runtime, genreText)
        val shown = listOfNotNull(year, stars, cert, runtime, genreText)
        return MetaLine((listOf(kind) + shown).joinToString(DOT), rest.joinToString(DOT))
    }

    /** A row's label; the page turns it into its string (Writers / Creators by how many names). */
    enum class Label { RELEASED, STATUS, COUNTRY, AWARDS, WRITERS, CREATORS, VIDEO }

    /** One row: [label], the [value] as shown, and the [people] it names (a tap opens their sheet). */
    data class Row(val label: Label, val value: String, val people: List<String> = emptyList())

    /** A Stremio title's facts, from its meta ([series]: its writers are its creators). */
    fun forMeta(meta: Meta, series: Boolean, locale: Locale): List<Row> = rows(
        released = meta.released,
        status = meta.status,
        country = meta.country,
        awards = meta.awards,
        writers = meta.writers,
        series = series,
        video = null,
        locale = locale,
    )

    /** An IPTV title's facts, from the provider's info (no status, awards or writers there). */
    fun forIptv(released: String?, country: String?, video: String?, locale: Locale): List<Row> = rows(
        released = released,
        status = null,
        country = country,
        awards = null,
        writers = emptyList(),
        series = false,
        video = video,
        locale = locale,
    )

    fun rows(
        released: String?,
        status: String?,
        country: String?,
        awards: String?,
        writers: List<String>,
        series: Boolean,
        video: String?,
        locale: Locale,
    ): List<Row> = buildList {
        releasedText(released, locale)?.let { add(Row(Label.RELEASED, it)) }
        clean(status)?.let { add(Row(Label.STATUS, it)) }
        clean(country)?.let { countries(it, locale) }?.let { add(Row(Label.COUNTRY, it)) }
        clean(awards)?.let { add(Row(Label.AWARDS, it)) }
        val names = names(writers)
        if (names.isNotEmpty()) {
            add(Row(if (series) Label.CREATORS else Label.WRITERS, names.joinToString(", "), names))
        }
        clean(video)?.let { add(Row(Label.VIDEO, it)) }
    }

    /**
     * The full date of an ISO [raw] date ("2021-10-22", "2021-10-22T00:00:00.000Z") in the
     * [locale]'s medium style ("22 Oct 2021", "Oct 22, 2021"); null for anything else (a bare year
     * is already in the meta line). Formatted in UTC: addons send the day as midnight UTC, which
     * the phone's own zone would turn into the day before west of Greenwich.
     */
    fun releasedText(raw: String?, locale: Locale): String? {
        val t = AirDates.parse(clean(raw)) ?: return null
        val format = DateFormat.getDateInstance(DateFormat.MEDIUM, locale)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(t))
    }

    /** Each of [raw]'s countries ("usa, gb", "United States / France") by [countryName], once each. */
    fun countries(raw: String, locale: Locale): String? =
        raw.split(',', '/', ';', '|')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { countryName(it, locale) }
            .distinctBy { it.lowercase(locale) }
            .joinToString(", ")
            .ifEmpty { null }

    /**
     * A country's name in [locale]: an ISO code of two letters ("US", "gb") or three ("usa",
     * "GBR"), or a common short form ("UK", "UAE"), becomes the name ("United States"); a name
     * passes through; an unknown code is kept as given.
     */
    fun countryName(raw: String, locale: Locale): String {
        val t = raw.trim()
        if (t.length !in 2..3 || !t.all { it in 'A'..'Z' || it in 'a'..'z' }) return t
        val code = t.uppercase(Locale.ROOT)
        val alpha2 = ALIASES[code] ?: when (code.length) {
            2 -> code.takeIf { it in iso2 }
            else -> iso3[code]
        } ?: return t
        val name = try {
            region(alpha2).getDisplayCountry(locale)
        } catch (e: Exception) {
            null
        }
        return name?.takeIf { it.isNotBlank() && !it.equals(alpha2, ignoreCase = true) } ?: t
    }

    /** Short forms people write that aren't ISO codes. */
    private val ALIASES = mapOf("UK" to "GB", "UAE" to "AE")

    private val iso2: Set<String> by lazy { Locale.getISOCountries().toHashSet() }

    /** "USA" -> "US", for every ISO country that has a three-letter code. */
    private val iso3: Map<String, String> by lazy {
        val map = HashMap<String, String>()
        for (c in Locale.getISOCountries()) {
            val three = try {
                region(c).isO3Country
            } catch (e: Exception) {
                ""
            }
            if (three.length == 3) map[three.uppercase(Locale.ROOT)] = c
        }
        map
    }

    /** A locale of [code]'s country alone (the Builder: the two-string constructor is deprecated on newer JDKs). */
    private fun region(code: String): Locale = Locale.Builder().setRegion(code).build()

    /** Trimmed, with blank and "N/A" (OMDb's "nothing") as null. */
    private fun clean(s: String?): String? =
        s?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", ignoreCase = true) && !it.equals("null", ignoreCase = true) }

    /** Trimmed names, each once, in the addon's order. */
    private fun names(list: List<String>): List<String> =
        list.map(String::trim).filter { it.isNotEmpty() && !it.equals("N/A", ignoreCase = true) }.distinctBy { it.lowercase(Locale.ROOT) }
}
