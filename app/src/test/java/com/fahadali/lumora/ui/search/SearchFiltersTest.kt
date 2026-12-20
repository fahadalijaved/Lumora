package com.fahadali.lumora.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search's Genre and Year filters (D-09, SearchFilters). */
class SearchFiltersTest {

    private data class T(val name: String, val genres: List<String> = emptyList(), val release: String? = null)

    private val facts: (T) -> SearchFilters.Facts? = { SearchFilters.Facts(it.genres, it.release) }

    // ── Decades ──

    @Test fun aYearIsItsDecade() {
        assertEquals("2020s", SearchFilters.decadeOf("2021"))
        assertEquals("2020s", SearchFilters.decadeOf(" 2020 "))
        assertEquals("2010s", SearchFilters.decadeOf("2019"))
        assertEquals("2000s", SearchFilters.decadeOf("2000"))
        assertEquals("1990s", SearchFilters.decadeOf("1990"))
    }

    @Test fun aSeriesIsTheDecadeItStarted() {
        assertEquals("2010s", SearchFilters.decadeOf("2019-2023"))
        assertEquals("2010s", SearchFilters.decadeOf("2019–2023"))
        assertEquals("1990s", SearchFilters.decadeOf("1999-"))
        assertEquals("2020s", SearchFilters.decadeOf("2026–"))
    }

    @Test fun aDateIsItsYearsDecade() {
        assertEquals("2020s", SearchFilters.decadeOf("2021-05-03"))
        assertEquals("2020s", SearchFilters.decadeOf("2021-05-03T00:00:00.000Z"))
    }

    @Test fun before1990IsOlder() {
        assertEquals(SearchFilters.OLDER, SearchFilters.decadeOf("1989"))
        assertEquals(SearchFilters.OLDER, SearchFilters.decadeOf("1972-1980"))
        assertEquals(SearchFilters.OLDER, SearchFilters.decadeOf("1925"))
    }

    @Test fun noYearIsNoDecade() {
        assertNull(SearchFilters.decadeOf(""))
        assertNull(SearchFilters.decadeOf("   "))
        assertNull(SearchFilters.decadeOf(null))
        assertNull(SearchFilters.decadeOf("TBA"))
        assertNull(SearchFilters.decadeOf("12345"))
        assertNull(SearchFilters.decadeOf("0420"))
    }

    @Test fun decadeStarts() {
        assertEquals(2020, SearchFilters.decadeStart("2020s"))
        assertEquals(1990, SearchFilters.decadeStart("1990s"))
        assertNull(SearchFilters.decadeStart(SearchFilters.OLDER))
        assertNull(SearchFilters.decadeStart("2020"))
    }

    @Test fun decadeOptionsAreNewestFirstWithCountsAndOlderLast() {
        val items = listOf(
            T("a", release = "2021"), T("b", release = "2023"), T("c", release = "2019-2023"),
            T("d", release = "1985"), T("e", release = null), T("f", release = "2004"),
        )
        val opts = SearchFilters.decadeOptions(items, facts = facts)
        assertEquals(listOf("2020s", "2010s", "2000s", SearchFilters.OLDER), opts.map { it.key })
        assertEquals(listOf(2, 1, 1, 1), opts.map { it.count })
    }

    @Test fun aSelectedDecadeStaysAnOption() {
        val opts = SearchFilters.decadeOptions(listOf(T("a", release = "2021")), selected = "1990s", facts = facts)
        assertEquals(listOf("2020s", "1990s"), opts.map { it.key })
        assertEquals(0, opts.first { it.key == "1990s" }.count)
    }

    // ── Genres ──

    @Test fun scienceFictionIsSciFi() {
        val items = listOf(T("a", listOf("Science Fiction")), T("b", listOf("Sci-Fi")), T("c", listOf("Drama")))
        val opts = SearchFilters.genreOptions(items, facts = facts)
        assertEquals("Sci-Fi", opts.first().label)
        assertEquals(2, opts.first().count)
        assertEquals(listOf("a", "b"), SearchFilters.apply(items, "Sci-Fi", null, facts).map { it.name })
        assertEquals(listOf("a", "b"), SearchFilters.apply(items, "Science Fiction", null, facts).map { it.name })
    }

    @Test fun aCombinedGenreCountsAsBothAndOnceEach() {
        val items = listOf(T("a", listOf("Sci-Fi & Fantasy", "Sci-Fi")), T("b", listOf("Fantasy")))
        val opts = SearchFilters.genreOptions(items, facts = facts).associate { it.label to it.count }
        assertEquals(mapOf("Fantasy" to 2, "Sci-Fi" to 1), opts)
        assertEquals(listOf("a", "b"), SearchFilters.apply(items, "Fantasy", null, facts).map { it.name })
    }

    @Test fun genreSpellingIgnoresCase() {
        val items = listOf(T("a", listOf("drama")), T("b", listOf("Drama ")))
        val opts = SearchFilters.genreOptions(items, facts = facts)
        assertEquals(1, opts.size)
        assertEquals(2, opts[0].count)
        assertEquals(2, SearchFilters.apply(items, "DRAMA", null, facts).size)
    }

    @Test fun genreOptionsAreMostCommonFirstThenByName() {
        val items = listOf(
            T("a", listOf("Drama", "Crime")), T("b", listOf("Drama")), T("c", listOf("Action")), T("d", listOf("Comedy")),
        )
        assertEquals(listOf("Drama", "Action", "Comedy", "Crime"), SearchFilters.genreOptions(items, facts = facts).map { it.label })
    }

    @Test fun aSelectedGenreStaysAnOption() {
        val items = listOf(T("a", listOf("Drama")))
        val opts = SearchFilters.genreOptions(items, selected = "Horror", facts = facts)
        assertEquals(listOf("Drama", "Horror"), opts.map { it.label })
        assertEquals(0, opts.last().count)
        // Another spelling of a genre already listed isn't added twice.
        assertEquals(1, SearchFilters.genreOptions(listOf(T("a", listOf("Sci-Fi"))), selected = "Science Fiction", facts = facts).size)
    }

    // ── Applying and clearing ──

    @Test fun bothFiltersTogether() {
        val items = listOf(
            T("a", listOf("Drama"), "2021"), T("b", listOf("Drama"), "2012"), T("c", listOf("Comedy"), "2022"),
        )
        assertEquals(listOf("a"), SearchFilters.apply(items, "Drama", "2020s", facts).map { it.name })
        assertTrue(SearchFilters.apply(items, "Comedy", "2010s", facts).isEmpty())
    }

    @Test fun unknownsOnlyShowWithoutThatFilter() {
        val items = listOf(T("known", listOf("Drama"), "2021"), T("noGenre", emptyList(), "2021"), T("noYear", listOf("Drama"), null))
        assertEquals(listOf("known", "noYear"), SearchFilters.apply(items, "Drama", null, facts).map { it.name })
        assertEquals(listOf("known", "noGenre"), SearchFilters.apply(items, null, "2020s", facts).map { it.name })
        assertEquals(listOf("known"), SearchFilters.apply(items, "Drama", "2020s", facts).map { it.name })
        // No facts at all (a title only on the phone): only without filters.
        val withNone: (T) -> SearchFilters.Facts? = { if (it.name == "known") facts(it) else null }
        assertEquals(listOf("known"), SearchFilters.apply(items, "Drama", null, withNone).map { it.name })
        assertEquals(3, SearchFilters.apply(items, null, null, withNone).size)
    }

    @Test fun clearingGivesEverythingBackInOrder() {
        val items = listOf(T("c", listOf("Comedy"), "2022"), T("a"), T("b", listOf("Drama"), "1980"))
        assertEquals(items, SearchFilters.apply(items, null, null, facts))
        assertEquals(items, SearchFilters.apply(items, "  ", null, facts))
    }

    @Test fun countsFollowTheOtherFilter() {
        // The Genre chip's counts are over the titles the Year filter leaves, and the other way round.
        val items = listOf(T("a", listOf("Drama"), "2021"), T("b", listOf("Drama"), "2012"), T("c", listOf("Comedy"), "2022"))
        val in2020s = SearchFilters.apply(items, null, "2020s", facts)
        assertEquals(mapOf("Comedy" to 1, "Drama" to 1), SearchFilters.genreOptions(in2020s, facts = facts).associate { it.label to it.count })
        val dramas = SearchFilters.apply(items, "Drama", null, facts)
        assertEquals(mapOf("2020s" to 1, "2010s" to 1), SearchFilters.decadeOptions(dramas, facts = facts).associate { it.key to it.count })
    }

    @Test fun canonicalNames() {
        assertEquals(listOf("Sci-Fi"), SearchFilters.canonical("Science Fiction"))
        assertEquals(listOf("Sci-Fi"), SearchFilters.canonical("Sci-Fi"))
        assertEquals(listOf("Action", "Adventure"), SearchFilters.canonical("Action & Adventure"))
        assertEquals(listOf("Family"), SearchFilters.canonical("Kids"))
        assertTrue(SearchFilters.canonical("  ").isEmpty())
    }
}
