package com.fahadali.lumora.ui.details

import com.fahadali.lumora.data.stremio.Meta
import com.fahadali.lumora.data.stremio.MetaPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** D-04: the title page's Facts table (TitleFacts). */
class TitleFactsTest {

    private val en = Locale.ENGLISH

    // ── The meta line on the art ──

    @Test fun metaLineLeadsWithTheKind() {
        val m = TitleFacts.metaLine("Movie", "2021-10-22T00:00:00.000Z", null, "155", listOf("Sci-Fi", "Adventure", "Drama"))
        assertEquals("Movie · 2021 · 2h 35m · Sci-Fi, Adventure", m.line)
        assertEquals("the player's subtitle has no kind", "2021 · 2h 35m · Sci-Fi, Adventure", m.subtitle)
    }

    @Test fun metaLineOfASeries() {
        val m = TitleFacts.metaLine("Series", "2008–2013", null, "5 Seasons", listOf("Drama", "Crime"))
        assertEquals("Series · 2008 · 5 Seasons · Drama, Crime", m.line)
    }

    @Test fun metaLineLeavesOutWhatIsMissing() {
        // The first frame: only the kind (and the year an IPTV name carries).
        assertEquals("Movie", TitleFacts.metaLine("Movie", null, null, null, emptyList()).line)
        assertEquals("", TitleFacts.metaLine("Movie", null, null, null, emptyList()).subtitle)
        assertEquals("Movie · 2021", TitleFacts.metaLine("Movie", null, "2021", null, emptyList()).line)
        assertEquals("not a year: the name's", "Movie · 2019", TitleFacts.metaLine("Movie", "N/A", "2019", null, emptyList()).line)
        assertEquals("Movie · 49m", TitleFacts.metaLine("Movie", "", null, "49 min", listOf(" ", "")).line)
    }

    @Test fun metaLineGenresTrimmedOnceTwoAtMost() {
        val m = TitleFacts.metaLine("Movie", "2026", null, null, listOf(" Thriller ", "thriller", "Crime", "Drama"))
        assertEquals("Movie · 2026 · Thriller, Crime", m.line)
        assertFalse("never the rating", m.line.contains("★"))
    }

    // ── Country names ──

    @Test fun countryCodesBecomeNames() {
        assertEquals("United States", TitleFacts.countryName("usa", en))
        assertEquals("United States", TitleFacts.countryName("USA", en))
        assertEquals("United States", TitleFacts.countryName("US", en))
        assertEquals("United States", TitleFacts.countryName("us", en))
        assertEquals("United Kingdom", TitleFacts.countryName("GB", en))
        assertEquals("United Kingdom", TitleFacts.countryName("gb", en))
        assertEquals("United Kingdom", TitleFacts.countryName("GBR", en))
        assertEquals("a common short form", "United Kingdom", TitleFacts.countryName("UK", en))
    }

    @Test fun namesPassThroughAndUnknownCodesStay() {
        assertEquals("United Kingdom", TitleFacts.countryName("United Kingdom", en))
        assertEquals("Iran", TitleFacts.countryName("Iran", en))
        assertEquals("unknown code kept as given", "xx", TitleFacts.countryName("xx", en))
        assertEquals("XQZ", TitleFacts.countryName("XQZ", en))
        assertEquals("not a code", "U.S.", TitleFacts.countryName("U.S.", en))
    }

    @Test fun countryNameFollowsTheAppsLanguage() {
        assertEquals(Locale.Builder().setRegion("DE").build().getDisplayCountry(Locale.GERMAN), TitleFacts.countryName("de", Locale.GERMAN))
        assertEquals("Deutschland", TitleFacts.countryName("DEU", Locale.GERMAN))
    }

    @Test fun severalCountries() {
        assertEquals("United States, United Kingdom", TitleFacts.countries("usa, gb", en))
        assertEquals("United States, France", TitleFacts.countries("United States / FR", en))
        assertEquals("each once", "United States", TitleFacts.countries("US, USA, United States", en))
        assertNull(TitleFacts.countries(" , ", en))
    }

    // ── Released ──

    @Test fun releasedIsTheFullDateInUtc() {
        val iso = "2021-10-22T00:00:00.000Z"
        val day = java.time.Instant.parse(iso).toEpochMilli()
        val expected = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.UK).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(day))
        val shown = TitleFacts.releasedText(iso, Locale.UK)
        assertEquals(expected, shown)
        assertTrue("$shown", shown!!.contains("22") && shown.contains("2021"))
        // A plain day (Xtream) is the same day.
        assertEquals(expected, TitleFacts.releasedText("2021-10-22", Locale.UK))
    }

    @Test fun releasedNeverShiftsADayWestOfGreenwich() {
        val before = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val shown = TitleFacts.releasedText("2021-10-22T00:00:00.000Z", Locale.US)!!
            assertTrue("$shown", shown.contains("22"))
            assertFalse("$shown", shown.contains("21,"))
        } finally {
            TimeZone.setDefault(before)
        }
    }

    @Test fun aBareYearIsNoReleasedRow() {
        assertNull("the year is in the meta line", TitleFacts.releasedText("2021", en))
        assertNull(TitleFacts.releasedText("2019–2023", en))
        assertNull(TitleFacts.releasedText(null, en))
        assertNull(TitleFacts.releasedText("N/A", en))
    }

    // ── The table ──

    private fun meta(
        released: String? = "2021-10-22T00:00:00.000Z",
        status: String? = "Released",
        country: String? = "usa",
        awards: String? = "Won 6 Oscars. 173 wins & 289 nominations total",
        writers: List<String> = listOf("Jon Spaihts", "Denis Villeneuve", "Eric Roth"),
        certification: String? = "PG-13",
    ) = Meta(
        preview = MetaPreview(
            id = "tt1160419", type = "movie", name = "Dune", poster = null, background = null, logo = null,
            description = "Paul Atreides...", releaseInfo = "2021", imdbRating = "8.0",
            genres = listOf("Sci-Fi", "Adventure", "Drama"),
            director = listOf("Denis Villeneuve"), writers = writers,
        ),
        runtime = "2h 35m",
        cast = listOf("Timothée Chalamet", "Rebecca Ferguson"),
        director = listOf("Denis Villeneuve"),
        videos = emptyList(),
        country = country,
        released = released,
        status = status,
        writers = writers,
        awards = awards,
        certification = certification,
    )

    @Test fun aFilmsFactsInOrder() {
        val rows = TitleFacts.forMeta(meta(), series = false, locale = en)
        assertEquals(
            listOf(TitleFacts.Label.RELEASED, TitleFacts.Label.STATUS, TitleFacts.Label.COUNTRY, TitleFacts.Label.AWARDS, TitleFacts.Label.WRITERS),
            rows.map { it.label },
        )
        assertEquals("United States", rows.first { it.label == TitleFacts.Label.COUNTRY }.value)
        val writers = rows.first { it.label == TitleFacts.Label.WRITERS }
        assertEquals("Jon Spaihts, Denis Villeneuve, Eric Roth", writers.value)
        assertEquals("tappable: the people it names", listOf("Jon Spaihts", "Denis Villeneuve", "Eric Roth"), writers.people)
        assertEquals("the whole awards line", "Won 6 Oscars. 173 wins & 289 nominations total", rows.first { it.label == TitleFacts.Label.AWARDS }.value)
    }

    @Test fun aSeriesWritersAreItsCreators() {
        val rows = TitleFacts.forMeta(meta(writers = listOf("Vince Gilligan")), series = true, locale = en)
        assertTrue(rows.any { it.label == TitleFacts.Label.CREATORS && it.value == "Vince Gilligan" })
        assertFalse(rows.any { it.label == TitleFacts.Label.WRITERS })
    }

    @Test fun whatTheMetaLineShowsIsNeverRepeated() {
        val m = meta()
        val rows = TitleFacts.forMeta(m, series = false, locale = en)
        val values = rows.joinToString("|") { it.value }
        // Year (alone), runtime, genres, rating, certification and the director are the header's.
        assertFalse(values, values.contains("2h 35m"))
        assertFalse(values, values.contains("Sci-Fi"))
        assertFalse(values, values.contains("8.0"))
        assertFalse(values, values.contains("PG-13"))
        assertFalse("the director has the crew line", rows.any { it.value == "Denis Villeneuve" })
        // Only a full date makes a Released row: a year alone is the meta line's.
        val yearOnly = TitleFacts.forMeta(meta(released = "2021"), series = false, locale = en)
        assertFalse(yearOnly.any { it.label == TitleFacts.Label.RELEASED })
    }

    @Test fun emptyValuesAreDropped() {
        val rows = TitleFacts.forMeta(
            meta(released = "", status = "  ", country = "N/A", awards = null, writers = listOf(" ", "N/A")),
            series = false, locale = en,
        )
        assertEquals(emptyList<TitleFacts.Row>(), rows)
        assertEquals(emptyList<TitleFacts.Row>(), TitleFacts.forIptv(null, " ", "", en))
    }

    @Test fun writersAreTrimmedAndOnce() {
        val rows = TitleFacts.forMeta(meta(writers = listOf(" Eric Roth ", "eric roth", "Jon Spaihts")), series = false, locale = en)
        assertEquals(listOf("Eric Roth", "Jon Spaihts"), rows.first { it.label == TitleFacts.Label.WRITERS }.people)
    }

    @Test fun anIptvFilmsFacts() {
        val rows = TitleFacts.forIptv("2019-05-03", "gb", "1080p · H.264", en)
        assertEquals(listOf(TitleFacts.Label.RELEASED, TitleFacts.Label.COUNTRY, TitleFacts.Label.VIDEO), rows.map { it.label })
        assertEquals("United Kingdom", rows[1].value)
        assertEquals("1080p · H.264", rows[2].value)
        assertTrue(rows.all { it.people.isEmpty() })
    }

    @org.junit.Test
    fun `certification and a provider's score are plain text in the line, never the subtitle`() {
        val m = TitleFacts.metaLine("Movie", "2010", null, "148", listOf("Sci-Fi"), certification = " pg-13 ", score = "★ 7.6")
        assertEquals("Movie · 2010 · ★ 7.6 · PG-13 · 2h 28m · Sci-Fi", m.line)
        assertEquals("2010 · 2h 28m · Sci-Fi", m.subtitle)
        assertEquals("Movie · 2010", TitleFacts.metaLine("Movie", "2010", null, null, emptyList(), certification = "N/A", score = " ").line)
    }
}
