package com.fahadali.lumora.ui.search

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.moods.Mood
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.common.posterGridColumns
import com.fahadali.lumora.ui.common.posterTileDp
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.details.PersonRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** R2-16's pure parts of phone search (SearchR2). */
class SearchRound2Test {

    // ── B15: what is a query ──

    @Test fun punctuationIsNotAQuery() {
        assertFalse(SearchR2.isQuery("--"))
        assertFalse(SearchR2.isQuery("!!"))
        assertFalse(SearchR2.isQuery(" - "))
        assertFalse(SearchR2.isQuery(""))
        assertFalse(SearchR2.isQuery("a"))
    }

    @Test fun lettersDigitsAndArabicAre() {
        assertTrue(SearchR2.isQuery("du"))
        assertTrue(SearchR2.isQuery("24"))
        assertTrue(SearchR2.isQuery("Spider-Man"))
        assertTrue(SearchR2.isQuery("الأولى"))
        assertTrue(SearchR2.isQuery(" bbc "))
    }

    @Test fun theGuideWaitsForThreeLetters() {
        assertFalse(SearchR2.guideQuery("ne"))
        assertFalse(SearchR2.guideQuery("a-b"))
        assertFalse(SearchR2.guideQuery("--"))
        assertTrue(SearchR2.guideQuery("new"))
        assertTrue(SearchR2.guideQuery("Arsenal v Chelsea"))
    }

    // ── D-09: the idle header's lift ──

    @Test fun theFieldIsLoweredUnderTheTitle() {
        // The Fold's cover screen, density 450 (2.8125): one 40dp line of "Find something.".
        val d = 2.8125f
        val line = Math.round(40 * d)
        val lift = SearchR2.idleLiftPx(line, d)
        assertTrue(Math.abs(lift - 68 * d) <= 1f)
        assertEquals(Math.round(28 * d) + line, lift)
        // Two lines at a large font size: the lift follows the title, not a fixed 68dp.
        assertEquals(Math.round(28 * d) + 2 * line, SearchR2.idleLiftPx(2 * line, d))
        assertEquals(Math.round(28 * d), SearchR2.idleLiftPx(-1, d))
    }

    // ── P34: the guide's lines ──

    @Test fun minutesLeftAreWholeAndAtLeastOne() {
        val now = 1_000_000_000L
        assertEquals(20, SearchR2.minutesLeft(now + 20 * 60_000L + 30_000L, now))
        assertEquals(1, SearchR2.minutesLeft(now + 10_000L, now))
        assertEquals(1, SearchR2.minutesLeft(now - 5_000L, now))
    }

    @Test fun hoursAndMinutes() {
        assertEquals(1 to 20, SearchR2.leftParts(80))
        assertEquals(0 to 45, SearchR2.leftParts(45))
        assertEquals(2 to 0, SearchR2.leftParts(120))
    }

    @Test fun tomorrowIsALaterCalendarDay() {
        val utc = TimeZone.getTimeZone("UTC")
        fun at(y: Int, m: Int, d: Int, h: Int, min: Int) = Calendar.getInstance(utc).apply {
            clear()
            set(y, m, d, h, min)
        }.timeInMillis
        val now = at(2026, Calendar.OCTOBER, 25, 23, 30)
        assertTrue(SearchR2.laterDay(at(2026, Calendar.OCTOBER, 26, 0, 30), now, utc))
        assertFalse(SearchR2.laterDay(at(2026, Calendar.OCTOBER, 25, 23, 50), now, utc))
        // Over the year's end too.
        assertTrue(SearchR2.laterDay(at(2027, Calendar.JANUARY, 1, 0, 10), at(2026, Calendar.DECEMBER, 31, 22, 0), utc))
        // The same moment is another day in another zone: the zone decides.
        val dubai = TimeZone.getTimeZone("Asia/Dubai")
        assertTrue(SearchR2.laterDay(at(2026, Calendar.OCTOBER, 25, 21, 0), at(2026, Calendar.OCTOBER, 25, 19, 0), dubai))
    }

    // ── P33: a grouped title's versions ──

    private fun ch(name: String, group: String, url: String) =
        ChannelEntity(playlistId = 1, position = 0, name = name, groupTitle = group, url = url, kind = Kind.MOVIE)

    @Test fun versionsGoByTheirRawNames() {
        val labels = SearchR2.versionLabels(listOf(
            ch("4K| Dune (2021)", "4K Movies", "a"),
            ch("EN| Dune (2021)", "EN Movies", "b"),
            ch("  NETFLIX|  Dune (2021)  [MULTI] ", "Netflix", "c"),
        ))
        assertEquals(listOf("4K| Dune (2021)", "EN| Dune (2021)", "NETFLIX| Dune (2021) [MULTI]"), labels)
    }

    @Test fun twinsAreToldApartByCategoryThenNumber() {
        val labels = SearchR2.versionLabels(listOf(
            ch("Dune (2021)", "4K Movies", "a"),
            ch("Dune (2021)", "Arabic Movies", "b"),
            ch("Dune 2021", "Movies", "c"),
        ))
        assertEquals(listOf("Dune (2021) · 4K Movies", "Dune (2021) · Arabic Movies", "Dune 2021"), labels)
        val same = SearchR2.versionLabels(listOf(
            ch("Dune (2021)", "Movies", "a"),
            ch("Dune (2021)", "Movies", "b"),
        ))
        assertEquals(listOf("Dune (2021) · Movies (1)", "Dune (2021) · Movies (2)"), same)
        // No category to tell them apart: the number alone.
        val bare = SearchR2.versionLabels(listOf(ch("Dune", "", "a"), ch("Dune", " ", "b")))
        assertEquals(listOf("Dune (1)", "Dune (2)"), bare)
    }

    // ── P18: the person a query names ──

    private fun meta(
        id: String,
        cast: List<String> = emptyList(),
        director: List<String> = emptyList(),
        writers: List<String> = emptyList(),
    ) = MetaPreview(
        id = id, type = "movie", name = id, poster = null, background = null, logo = null,
        description = null, releaseInfo = null, imdbRating = null, genres = emptyList(),
        cast = cast, director = director, writers = writers,
    )

    private fun credits(vararg metas: MetaPreview): Pair<List<String>, Map<String, SearchR2.Credits>> {
        val urls = metas.map { "stremio:movie:" + it.id }
        val map = HashMap<String, SearchR2.Credits>()
        metas.forEachIndexed { i, m -> SearchR2.Credits.of(m)?.let { map[urls[i]] = it } }
        return urls to map
    }

    @Test fun aDirectorOfTwoOrMoreResultsIsAPerson() {
        val (urls, map) = credits(
            meta("tt1", director = listOf("Denis Villeneuve"), cast = listOf("Ryan Gosling")),
            meta("tt2", director = listOf("Denis Villeneuve"), writers = listOf("Hampton Fancher")),
            meta("tt3", cast = listOf("Amy Adams")),
            meta("tt4", director = listOf("Denis Villeneuve")),
        )
        val p = SearchR2.findPerson("denis villeneuve", urls) { map[it] }
        assertNotNull(p)
        p!!
        assertEquals("Denis Villeneuve", p.name)
        assertEquals(PersonRole.DIRECTOR, p.role)
        assertEquals(setOf(urls[0], urls[1], urls[3]), p.urls)
    }

    @Test fun oneResultIsNotEnough() {
        val (urls, map) = credits(
            meta("tt1", director = listOf("Denis Villeneuve")),
            meta("tt2", cast = listOf("Someone Else")),
        )
        assertNull(SearchR2.findPerson("Denis Villeneuve", urls) { map[it] })
    }

    @Test fun alwaysTheWholeName() {
        val (urls, map) = credits(
            meta("tt1", cast = listOf("Pedro Pascal")),
            meta("tt2", cast = listOf("Pedro Pascal")),
            meta("tt3", director = listOf("Pascal Laugier")),
        )
        assertNull(SearchR2.findPerson("Pascal", urls) { map[it] })
        val p = SearchR2.findPerson("pedro pascal", urls) { map[it] }
        assertEquals(PersonRole.CAST, p?.role)
        assertEquals(2, p?.urls?.size)
    }

    @Test fun accentsCaseAndDotsDontMatter() {
        val (urls, map) = credits(
            meta("tt1", cast = listOf("Timothée Chalamet")),
            meta("tt2", cast = listOf("Timothée Chalamet")),
            meta("tt3", cast = listOf("Timothee Chalamet")),
        )
        val p = SearchR2.findPerson("timothee chalamet", urls) { map[it] }
        // The spelling most results use.
        assertEquals("Timothée Chalamet", p?.name)
        assertEquals(3, p?.urls?.size)
        val (u2, m2) = credits(meta("a", director = listOf("J.J. Abrams")), meta("b", director = listOf("J.J. Abrams")))
        assertEquals("J.J. Abrams", SearchR2.findPerson("JJ Abrams", u2) { m2[it] }?.name)
    }

    @Test fun theRoleIsTheOneMostResultsGive() {
        // A writer-director: a tie goes to director.
        val (urls, map) = credits(
            meta("tt1", director = listOf("Christopher Nolan"), writers = listOf("Christopher Nolan")),
            meta("tt2", director = listOf("Christopher Nolan"), writers = listOf("Christopher Nolan")),
        )
        assertEquals(PersonRole.DIRECTOR, SearchR2.findPerson("Christopher Nolan", urls) { map[it] }?.role)
        // Mostly in front of the camera: cast.
        val (u2, m2) = credits(
            meta("a", cast = listOf("Clint Eastwood")),
            meta("b", cast = listOf("Clint Eastwood")),
            meta("c", cast = listOf("Clint Eastwood"), director = listOf("Clint Eastwood")),
        )
        assertEquals(PersonRole.CAST, SearchR2.findPerson("Clint Eastwood", u2) { m2[it] }?.role)
        // Only written: writer.
        val (u3, m3) = credits(meta("a", writers = listOf("Hampton Fancher")), meta("b", writers = listOf("Hampton Fancher")))
        assertEquals(PersonRole.WRITER, SearchR2.findPerson("Hampton Fancher", u3) { m3[it] }?.role)
    }

    @Test fun aTitleCountsOnceAndShortQueriesNever() {
        val (urls, map) = credits(
            meta("tt1", director = listOf("Zendaya"), cast = listOf("Zendaya")),
            meta("tt1", cast = listOf("Zendaya")),
        )
        // The same url twice is one title.
        assertNull(SearchR2.findPerson("Zendaya", urls) { map[it] })
        val (u2, m2) = credits(meta("a", cast = listOf("Al")), meta("b", cast = listOf("Al")))
        assertNull(SearchR2.findPerson("Al", u2) { m2[it] })
        assertNull(SearchR2.findPerson("--", u2) { m2[it] })
    }

    @Test fun noPeopleNoCredits() {
        assertNull(SearchR2.Credits.of(meta("tt1")))
        assertEquals(listOf("A"), SearchR2.Credits.of(meta("tt1", cast = listOf("A")))?.cast)
    }

    @Test fun entitiesAreDecodedInTheName() {
        val (urls, map) = credits(
            meta("a", cast = listOf("Deirdre O&apos;Connell")),
            meta("b", cast = listOf("Deirdre O'Connell")),
            meta("c", cast = listOf("Deirdre O&apos;Connell")),
        )
        assertEquals("Deirdre O'Connell", SearchR2.findPerson("deirdre o'connell", urls) { map[it] }?.name)
    }

    // ── Lumora L-09: moods first, then type-ahead (SearchMoods) ──

    @Test fun anEmptyFieldIsIdleOrTheMoodsTitles() {
        assertEquals(SearchMoods.Mode.IDLE, SearchMoods.mode("", restored = false, mood = false, link = false))
        assertEquals(SearchMoods.Mode.MOOD, SearchMoods.mode("", restored = false, mood = true, link = false))
        // One character is typing already (the field rises), with or without a mood.
        assertEquals(SearchMoods.Mode.TYPING, SearchMoods.mode("d", restored = false, mood = true, link = false))
        assertEquals(SearchMoods.Mode.TYPING, SearchMoods.mode("dune", restored = false, mood = false, link = false))
        // A query about to come back after a fold keeps the typing look (no idle flash).
        assertEquals(SearchMoods.Mode.TYPING, SearchMoods.mode("", restored = true, mood = true, link = false))
        assertEquals(SearchMoods.Mode.LINK, SearchMoods.mode("https://x.y/manifest.json", restored = false, mood = true, link = true))
    }

    @Test fun theDialShowsIdleAndOnAMoodAndDimsOverTypedResults() {
        assertTrue(SearchMoods.dialShown(SearchMoods.Mode.IDLE, available = true, mood = false))
        assertTrue(SearchMoods.dialShown(SearchMoods.Mode.MOOD, available = true, mood = true))
        assertTrue("typing over a mood keeps it", SearchMoods.dialShown(SearchMoods.Mode.TYPING, available = true, mood = true))
        assertFalse("plain typing: the results have the room", SearchMoods.dialShown(SearchMoods.Mode.TYPING, available = true, mood = false))
        assertFalse(SearchMoods.dialShown(SearchMoods.Mode.LINK, available = true, mood = true))
        assertFalse("IPTV has no moods", SearchMoods.dialShown(SearchMoods.Mode.IDLE, available = false, mood = false))
        assertEquals(SearchMoods.DIMMED, SearchMoods.dialAlpha(SearchMoods.Mode.TYPING), 0f)
        assertEquals(1f, SearchMoods.dialAlpha(SearchMoods.Mode.IDLE), 0f)
        assertEquals(1f, SearchMoods.dialAlpha(SearchMoods.Mode.MOOD), 0f)
    }

    @Test fun theFieldsLiftStaysItsOwnAndTheChipsGoUnderTheDial() {
        val d = 2.8125f
        val lift = SearchR2.idleLiftPx((40 * d).toInt(), d)
        val dial = (24 + 14 + 8 + 44) * d
        // Idle: the stack under the lowered field AND the dial; the field itself still 68dp down.
        assertEquals(lift + dial.toInt(), SearchMoods.stackOffset(lift, dial.toInt(), dialShown = true))
        assertEquals(68f, lift / d, 0.5f)
        // A mood's titles: the field at its place, the dial under it.
        assertEquals(dial.toInt(), SearchMoods.stackOffset(0, dial.toInt(), dialShown = true))
        // Plain typing (or IPTV): as before the dial.
        assertEquals(0, SearchMoods.stackOffset(0, dial.toInt(), dialShown = false))
        assertEquals(lift, SearchMoods.stackOffset(lift, dial.toInt(), dialShown = false))
        assertEquals(0, SearchMoods.stackOffset(-5, -5, dialShown = true))
    }

    @Test fun theTypeChipPicksTheMoodsType() {
        assertEquals("movie", SearchMoods.typeFor(Kind.MOVIE))
        assertEquals("series", SearchMoods.typeFor(Kind.SERIES))
        assertNull("Live TV: films and series", SearchMoods.typeFor(Kind.LIVE))
    }

    @Test fun aMoodsAreaShowsTitlesThenLoadingThenTheErrorThenNothing() {
        assertEquals(SearchMoods.Show.GRID, SearchMoods.show(loading = true, failed = false, count = 4))
        assertEquals(SearchMoods.Show.GRID, SearchMoods.show(loading = false, failed = true, count = 4))
        assertEquals(SearchMoods.Show.LOADING, SearchMoods.show(loading = true, failed = false, count = 0))
        assertEquals(SearchMoods.Show.ERROR, SearchMoods.show(loading = false, failed = true, count = 0))
        assertEquals(SearchMoods.Show.EMPTY, SearchMoods.show(loading = false, failed = false, count = 0))
    }

    @Test fun titlesOnScreenAreNeverSwappedUnderTheUser() {
        val shown = listOf(meta("tt1"), meta("tt2"))
        val fresh = listOf(meta("tt9"))
        assertEquals(shown to false, SearchMoods.settle(shown, fresh, failed = false))
        assertEquals("a failure keeps what is shown", shown to false, SearchMoods.settle(shown, null, failed = true))
        assertEquals(fresh to false, SearchMoods.settle(emptyList(), fresh, failed = false))
        assertEquals(emptyList<MetaPreview>() to true, SearchMoods.settle(emptyList(), null, failed = true))
        assertEquals("nothing fits is not an error", emptyList<MetaPreview>() to false, SearchMoods.settle(emptyList(), emptyList(), failed = false))
    }

    @Test fun aMoodPickedOverTypedResultsEmptiesTheField() {
        assertTrue(SearchMoods.pickClearsQuery(SearchMoods.Mode.TYPING, Mood.TENSE))
        assertFalse("deselecting keeps the text", SearchMoods.pickClearsQuery(SearchMoods.Mode.TYPING, null))
        assertFalse(SearchMoods.pickClearsQuery(SearchMoods.Mode.IDLE, Mood.COSY))
        assertFalse(SearchMoods.pickClearsQuery(null, Mood.COSY))
    }

    @Test fun theFieldsBackdropIsAStremioTitlesOnly() {
        assertEquals("stremio:movie:tt123", SearchMoods.backdropKeyUrl("movie:tt123", ArtPalette.Source.BACKDROP))
        assertEquals("stremio:series:tt9", SearchMoods.backdropKeyUrl("series:tt9", ArtPalette.Source.POSTER))
        assertNull(SearchMoods.backdropKeyUrl("mood:tense", ArtPalette.Source.MOOD))
        assertNull(SearchMoods.backdropKeyUrl("system:ff0000ff", ArtPalette.Source.SYSTEM))
        assertNull("an IPTV url", SearchMoods.backdropKeyUrl("http://host/movie/1.mkv", ArtPalette.Source.POSTER))
        assertNull(SearchMoods.backdropKeyUrl("movie:", ArtPalette.Source.BACKDROP))
    }

    @Test fun theFieldOverscansSixPercentEachSide() {
        assertEquals(1.12f, SearchMoods.FIELD_SCALE, 0f)
    }

    // ── The cover screen's grid, and the unfolded screen's own (no desk: a page is the window's width) ──

    @Test fun theCoverScreenAndTheUnfoldedScreenKeepTheirOwnGrids() {
        val cover = 384
        val inset = CineSizes.insetDp(cover)
        assertEquals(16, inset)
        val content = cover - 2f * inset
        val cols = posterGridColumns(content, cover)
        assertEquals(3, cols)
        assertEquals(112f, posterTileDp(content, cols), 0.01f)
        // Unfolded (802dp), the page is the whole window: five columns.
        assertEquals(5, posterGridColumns(802f - 48f, 802))
    }
}
