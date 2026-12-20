package com.fahadali.lumora.ui.channels

import com.fahadali.lumora.data.SORT_AZ
import com.fahadali.lumora.data.SORT_DEFAULT
import com.fahadali.lumora.data.SORT_NEWEST
import com.fahadali.lumora.data.SORT_TOP
import com.fahadali.lumora.data.SORT_YEAR
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.channels.GridSort.Label
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GridSortTest {

    @Test
    fun stremioGridsHaveNoRecentlyAdded() {
        val options = GridSort.options(myList = false, stremio = true)
        assertEquals(listOf(SORT_DEFAULT, SORT_YEAR, SORT_TOP, SORT_AZ), options.map { it.sort })
        assertEquals(listOf(Label.CATALOG_ORDER, Label.NEWEST_RELEASE, Label.TOP_RATED, Label.AZ), options.map { it.label })
        assertFalse(options.any { it.sort == SORT_NEWEST })
    }

    @Test
    fun iptvGridsKeepTheirFourAndGainNewestRelease() {
        val options = GridSort.options(myList = false, stremio = false)
        assertEquals(listOf(SORT_DEFAULT, SORT_NEWEST, SORT_YEAR, SORT_TOP, SORT_AZ), options.map { it.sort })
        assertEquals(
            listOf(Label.PROVIDER_ORDER, Label.RECENTLY_ADDED, Label.NEWEST_RELEASE, Label.TOP_RATED, Label.AZ),
            options.map { it.label },
        )
    }

    @Test
    fun myListHasItsOwnTerms() {
        assertEquals(
            listOf(Label.DATE_ADDED, Label.NEWEST_RELEASE, Label.AZ, Label.IMDB_RATING),
            GridSort.options(myList = true, stremio = true).map { it.label },
        )
        assertEquals(
            listOf(Label.DATE_ADDED, Label.NEWEST_RELEASE, Label.AZ, Label.RATING),
            GridSort.options(myList = true, stremio = false).map { it.label },
        )
        assertEquals(listOf(SORT_DEFAULT, SORT_YEAR, SORT_AZ, SORT_TOP), GridSort.options(myList = true, stremio = true).map { it.sort })
    }

    @Test
    fun newestReleaseIsOnEveryGrid() {
        for (myList in listOf(true, false)) for (stremio in listOf(true, false)) {
            val options = GridSort.options(myList, stremio)
            assertEquals(1, options.count { it.sort == SORT_YEAR })
            assertEquals(Label.NEWEST_RELEASE, options.first { it.sort == SORT_YEAR }.label)
            // It is never the default (each grid opens in its own order).
            assertEquals(SORT_DEFAULT, options.first().sort)
            // One option per sort and per label.
            assertEquals(options.size, options.map { it.sort }.distinct().size)
            assertEquals(options.size, options.map { it.label }.distinct().size)
        }
        // "Last watched" (R1-15) is not one of them: it needs a history join.
        assertFalse(Label.values().any { it.name.contains("WATCHED") })
    }

    @Test
    fun aSortThatIsNotOfferedShowsAsTheDefault() {
        val stremio = GridSort.options(myList = false, stremio = true)
        // Home's "New" See all on a Stremio profile: the catalog's order is what it lists.
        assertEquals(SORT_DEFAULT, GridSort.shownAs(SORT_NEWEST, stremio))
        assertEquals(SORT_TOP, GridSort.shownAs(SORT_TOP, stremio))
        assertEquals(SORT_YEAR, GridSort.shownAs(SORT_YEAR, stremio))
        val iptv = GridSort.options(myList = false, stremio = false)
        assertEquals(SORT_NEWEST, GridSort.shownAs(SORT_NEWEST, iptv))
        assertEquals(SORT_DEFAULT, GridSort.shownAs(42, iptv))
        // My List's "recently added" is its date added.
        assertEquals(SORT_DEFAULT, GridSort.shownAs(SORT_NEWEST, GridSort.options(myList = true, stremio = false)))
    }

    @Test
    fun onlyTheFiveSortsAreValid() {
        listOf(SORT_DEFAULT, SORT_NEWEST, SORT_TOP, SORT_AZ, SORT_YEAR).forEach { assertEquals(it, GridSort.valid(it)) }
        assertNull(GridSort.valid(-1))
        assertNull(GridSort.valid(5))
        assertNull(GridSort.valid(99))
    }

    @Test
    fun keysArePerProfileAndKind() {
        assertEquals("grid_sort_7_movie", GridSort.prefKey(7, listOf(Kind.MOVIE), myList = false))
        assertEquals("grid_sort_7_series", GridSort.prefKey(7, listOf(Kind.SERIES), myList = false))
        assertEquals("grid_sort_8_movie", GridSort.prefKey(8, listOf(Kind.MOVIE), myList = false))
        // My List's sorts mean other things: its own key, the same whatever order the kinds come in.
        val mixed = GridSort.prefKey(7, listOf(Kind.SERIES, Kind.MOVIE), myList = true)
        assertEquals(mixed, GridSort.prefKey(7, listOf(Kind.MOVIE, Kind.SERIES), myList = true))
        assertTrue(mixed.startsWith("grid_sort_7_mylist_"))
        assertFalse(mixed == GridSort.prefKey(7, listOf(Kind.MOVIE), myList = true))
        assertFalse(GridSort.prefKey(7, listOf(Kind.MOVIE), myList = true) == GridSort.prefKey(7, listOf(Kind.MOVIE), myList = false))
    }
}
