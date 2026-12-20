package com.fahadali.lumora.ui.channels

import com.fahadali.lumora.data.TitleFacts
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.common.posterLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The poster grids' filter row, its memory, the grouped All lists and the tiles' lines (R3-07). */
class GridFiltersTest {

    private fun row(
        canFilter: Boolean = true,
        canHideWatched: Boolean = true,
        genres: Int? = 12,
        decades: Int? = 5,
        genre: String? = null,
        decade: Int? = null,
        expected: Boolean = true,
        searching: Boolean = false,
    ) = GridFilters.row(canFilter, canHideWatched, genres, decades, genre, decade, expected, searching)

    // ── What the row shows ──

    @Test
    fun aFilmCategoryWithFactsShowsAllThree() {
        val r = row()
        assertTrue(r.genre && r.decade && r.unwatched)
        assertFalse(r.reserved)
        assertTrue(r.visible)
    }

    @Test
    fun aSeriesCategoryHasNoUnwatched() {
        val r = row(canHideWatched = false)
        assertTrue(r.genre && r.decade)
        assertFalse(r.unwatched)
    }

    @Test
    fun aGridWithNoFactsYetShowsUnwatchedOnly() {
        val films = row(genres = 0, decades = 0)
        assertEquals(GridFilters.Row(genre = false, decade = false, unwatched = true, reserved = false), films)
        // A series grid with none: no row at all.
        val series = row(canHideWatched = false, genres = 0, decades = 0)
        assertFalse(series.visible)
    }

    @Test
    fun onlyFiltersWithOptionsShow() {
        val r = row(genres = 4, decades = 0)
        assertTrue(r.genre)
        assertFalse(r.decade)
    }

    @Test
    fun aPickKeepsItsChipEvenWithNoOptionsLeft() {
        // Remembered "Comedy" and the 1990s, and no title has facts any more: still there to clear.
        val r = row(genres = 0, decades = 0, genre = "Comedy", decade = 1990)
        assertTrue(r.genre)
        assertTrue(r.decade)
    }

    @Test
    fun whileTheOptionsAreReadTheRowKeepsItsRoom() {
        val films = row(genres = null, decades = null)
        assertTrue(films.reserved)
        assertTrue(films.visible)
        // Nothing in it yet: the chips arrive together.
        assertFalse(films.genre || films.decade || films.unwatched)
        // A series grid holds the room when the last visit had options (or it isn't known)...
        assertTrue(row(canHideWatched = false, genres = null, decades = null, expected = true).reserved)
        // ...and not when the last visit found none.
        assertFalse(row(canHideWatched = false, genres = null, decades = null, expected = false).visible)
        // A remembered pick always holds it.
        assertTrue(row(canHideWatched = false, genres = null, decades = null, expected = false, genre = "Drama").reserved)
        // Half read is still being read.
        assertTrue(row(genres = 3, decades = null).reserved)
    }

    @Test
    fun myListHasUnwatchedOnly() {
        // My List's pages take no filter: no Genre or Decade, whatever is known.
        val films = row(canFilter = false, genres = null, decades = null)
        assertEquals(GridFilters.Row(genre = false, decade = false, unwatched = true, reserved = false), films)
        // A series-only My List: no row.
        assertFalse(row(canFilter = false, canHideWatched = false).visible)
    }

    @Test
    fun theSearchPutsTheRowAway() {
        assertEquals(GridFilters.Row.NONE, row(searching = true))
        assertEquals(GridFilters.Row.NONE, row(searching = true, genre = "Drama", decade = 2000))
        assertFalse(row(canFilter = false, searching = true).visible)
    }

    @Test
    fun longListsOpenTheChoiceSheet() {
        assertFalse(GridFilters.longList(0))
        assertFalse(GridFilters.longList(GridFilters.LONG_LIST))
        assertTrue(GridFilters.longList(GridFilters.LONG_LIST + 1))
        assertTrue(GridFilters.longList(25))
    }

    // ── The options ──

    @Test
    fun genreOptionsKeepTheirOrderAndThePick() {
        val options = listOf("Drama" to 40, "Comedy" to 12, "Sci-Fi" to 3)
        assertEquals(options, GridFilters.genreOptions(options, null))
        assertEquals(options, GridFilters.genreOptions(options, "Comedy"))
        // Another case is the same genre (the database's LIKE ignores it too).
        assertEquals(options, GridFilters.genreOptions(options, "sci-fi"))
        assertEquals("Sci-Fi", GridFilters.genreKey(options, "sci-fi"))
        // A remembered genre no title has now: first, with no titles.
        assertEquals(listOf("Western" to 0) + options, GridFilters.genreOptions(options, "Western"))
        assertEquals("Western", GridFilters.genreKey(options, "Western"))
        assertNull(GridFilters.genreKey(options, null))
    }

    @Test
    fun decadeOptionsStayNewestFirst() {
        val options = listOf(2020 to 30, 2010 to 80, 1990 to 4)
        assertEquals(options, GridFilters.decadeOptions(options, null))
        assertEquals(options, GridFilters.decadeOptions(options, 2010))
        assertEquals(listOf(2020 to 30, 2010 to 80, 2000 to 0, 1990 to 4), GridFilters.decadeOptions(options, 2000))
        assertEquals(listOf(2020 to 30, 2010 to 80, 1990 to 4, 1950 to 0), GridFilters.decadeOptions(options, 1950))
    }

    @Test
    fun onlyRealDecadesAreRemembered() {
        assertEquals(1990, GridFilters.validDecade(1990))
        assertEquals(2020, GridFilters.validDecade(2020))
        assertNull(GridFilters.validDecade(0))
        assertNull(GridFilters.validDecade(1994))
        assertNull(GridFilters.validDecade(-10))
        assertNull(GridFilters.validDecade(3000))
    }

    // ── The empty state ──

    @Test
    fun theEmptyTextNamesWhatIsSet() {
        assertEquals(
            GridFilters.EmptyText(GridFilters.Empty.GENRE_AND_DECADE, "Comedy", 1990, unwatched = false),
            GridFilters.emptyText("Comedy", 1990, unwatchedHid = false),
        )
        assertEquals(
            GridFilters.EmptyText(GridFilters.Empty.GENRE, "Comedy", null, unwatched = true),
            GridFilters.emptyText("Comedy", null, unwatchedHid = true),
        )
        assertEquals(
            GridFilters.EmptyText(GridFilters.Empty.DECADE, null, 1980, unwatched = false),
            GridFilters.emptyText(null, 1980, unwatchedHid = false),
        )
        // Neither: the page's other empty states apply (Unwatched alone, an empty category).
        assertNull(GridFilters.emptyText(null, null, unwatchedHid = true))
        assertNull(GridFilters.emptyText(null, null, unwatchedHid = false))
    }

    // ── What is remembered where ──

    @Test
    fun filtersAreRememberedPerProfileKindAndCategory() {
        assertEquals("grid_filter_7_movie_g_Action", GridFilters.filterKey(7, Kind.MOVIE, "Action"))
        assertEquals("grid_filter_7_movie_all", GridFilters.filterKey(7, Kind.MOVIE, null))
        assertEquals("grid_filter_7_series_all", GridFilters.filterKey(7, Kind.SERIES, null))
        assertNotEquals(GridFilters.filterKey(7, Kind.MOVIE, "Action"), GridFilters.filterKey(8, Kind.MOVIE, "Action"))
        // A category literally called "all" is not All movies.
        assertNotEquals(GridFilters.filterKey(7, Kind.MOVIE, null), GridFilters.filterKey(7, Kind.MOVIE, "all"))
        // Home's "New" See all keeps its own, apart from All movies'.
        assertEquals("grid_filter_7_movie_all_s1", GridFilters.filterKey(7, Kind.MOVIE, null, explicitSort = 1))
        assertNotEquals(GridFilters.filterKey(7, Kind.MOVIE, null), GridFilters.filterKey(7, Kind.MOVIE, null, explicitSort = 1))
    }

    @Test
    fun unwatchedIsRememberedLikeTheSort() {
        assertEquals("grid_unwatched_7_movie", GridFilters.unwatchedKey(7, listOf(Kind.MOVIE), myList = false))
        assertEquals("grid_unwatched_8_movie", GridFilters.unwatchedKey(8, listOf(Kind.MOVIE), myList = false))
        val mixed = GridFilters.unwatchedKey(7, listOf(Kind.SERIES, Kind.MOVIE), myList = true)
        assertEquals(mixed, GridFilters.unwatchedKey(7, listOf(Kind.MOVIE, Kind.SERIES), myList = true))
        assertTrue(mixed.startsWith("grid_unwatched_7_mylist_"))
        assertNotEquals(GridFilters.unwatchedKey(7, listOf(Kind.MOVIE), myList = true), GridFilters.unwatchedKey(7, listOf(Kind.MOVIE), myList = false))
        // Never the sort's own key.
        assertNotEquals(GridSort.prefKey(7, listOf(Kind.MOVIE), myList = false), GridFilters.unwatchedKey(7, listOf(Kind.MOVIE), myList = false))
    }

    // ── One tile per title (P33) ──

    @Test
    fun onlyIptvAllListsAreGrouped() {
        assertTrue(GridFilters.grouped(Kind.MOVIE, null, favoritesOnly = false, stremio = false))
        assertTrue(GridFilters.grouped(Kind.SERIES, null, favoritesOnly = false, stremio = false))
        // Inside a category, on Stremio, in My List and for live channels: every row its own tile.
        assertFalse(GridFilters.grouped(Kind.MOVIE, "4K Movies", favoritesOnly = false, stremio = false))
        assertFalse(GridFilters.grouped(Kind.MOVIE, null, favoritesOnly = false, stremio = true))
        assertFalse(GridFilters.grouped(Kind.MOVIE, null, favoritesOnly = true, stremio = false))
        assertFalse(GridFilters.grouped(Kind.LIVE, null, favoritesOnly = false, stremio = false))
    }

    // ── The tiles' bar (R2-11) ──

    @Test
    fun progressIsForTitlesPartWayThrough() {
        assertEquals(0.5f, GridFilters.progress(30_000, 60_000)!!, 0.0001f)
        // Not started, no length, at the end: no bar.
        assertNull(GridFilters.progress(0, 60_000))
        assertNull(GridFilters.progress(10_000, 0))
        assertNull(GridFilters.progress(60_000, 60_000))
        assertNull(GridFilters.progress(70_000, 60_000))
        // Only just started: still a visible sliver.
        assertEquals(GridFilters.MIN_PROGRESS, GridFilters.progress(1_000, 7_200_000)!!, 0.0001f)
    }

    // ── The second line (P31 phase 2) ──

    private fun facts(year: Int? = null, yearEnd: Int? = null, vararg genres: String) =
        TitleFacts(owner = 0, url = "stremio:movie:tt1", year = year, yearEnd = yearEnd, genres = genres.toList())

    @Test
    fun theLineIsTheYearAndFirstGenre() {
        assertEquals("2021 · Sci-Fi", posterLine(facts(2021, null, "Sci-Fi", "Adventure"), "Dune"))
        // A series that ended.
        assertEquals("2016–2021 · Drama", posterLine(facts(2016, 2021, "Drama"), "The Crown"))
        // The facts' year wins over the one in the name.
        assertEquals("2021 · Sci-Fi", posterLine(facts(2021, null, "Sci-Fi"), "EN| Dune (1984)"))
        assertEquals("2021", posterLine(facts(2021), "Dune"))
    }

    @Test
    fun withoutFactsTheNamesYearTellsTwoDunesApart() {
        assertEquals("2021", posterLine(null, "EN| Dune (2021)"))
        assertEquals("1984", posterLine(null, "Dune (1984)"))
        assertNull(posterLine(null, "Dune"))
        // Facts with a genre but no year: the name's year and the genre.
        assertEquals("2021 · Sci-Fi", posterLine(facts(null, null, "Sci-Fi"), "Dune (2021)"))
        assertEquals("Sci-Fi", posterLine(facts(null, null, "Sci-Fi"), "Dune"))
        // Facts with nothing in them say nothing.
        assertNull(posterLine(facts(), "Dune"))
    }
}
