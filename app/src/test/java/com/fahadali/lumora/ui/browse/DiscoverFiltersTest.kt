package com.fahadali.lumora.ui.browse

import androidx.paging.LoadState
import com.fahadali.lumora.data.stremio.Addon
import com.fahadali.lumora.data.stremio.CatalogDef
import com.fahadali.lumora.data.stremio.DiscoverSource
import com.fahadali.lumora.data.stremio.ExtraDef
import com.fahadali.lumora.data.stremio.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Discover's rules that moved out of the View page (W1-DISCOVER, [DiscoverFilters]): what the page
 * shows for its load states, an empty answer's way out, the genre / year sheet's rows, the catalog
 * menu's keys and the grid's foot.
 */
class DiscoverFiltersTest {

    private val loading = LoadState.Loading
    private val more = LoadState.NotLoading(endOfPaginationReached = false)
    private val end = LoadState.NotLoading(endOfPaginationReached = true)
    private val failed = LoadState.Error(RuntimeException("HTTP 404"))

    private val genres = ExtraDef("genre", required = false, options = listOf("Action", "Comedy", "Thriller"))
    private val years = ExtraDef("genre", required = true, options = listOf("2026", "2025", "2024"))

    private fun source(id: String, name: String, extra: ExtraDef?, addon: String = "Cinemeta"): DiscoverSource {
        val catalog = CatalogDef("movie", id, name, listOfNotNull(extra?.name, "skip"), if (extra?.required == true) listOf(extra.name) else emptyList())
        val manifest = Manifest("com.linvo.cinemeta", addon, "3.0.0", null, null, listOf("movie"), null, listOf(catalog), emptyList(), false)
        return DiscoverSource(Addon("https://v3-cinemeta.strem.io/manifest.json", manifest), catalog, name, listOfNotNull(extra))
    }

    private val popular = source("top", "Popular", genres)
    private val new = source("year", "New", years)

    private fun sel(src: DiscoverSource?, filter: ExtraDef?, value: String?) =
        DiscoverViewModel.Selection("movie", listOfNotNull(popular, new), src, filter, value)

    // ── What the page shows ──

    @Test fun noCatalogOfThisKindIsNoSources() {
        assertEquals(DiscoverShown.NO_SOURCES, DiscoverFilters.shown(false, end, end, 0, false))
        // Whatever the (empty) pages say.
        assertEquals(DiscoverShown.NO_SOURCES, DiscoverFilters.shown(false, failed, failed, 0, false))
    }

    @Test fun firstPageLoadingIsLoading() {
        assertEquals(DiscoverShown.LOADING, DiscoverFilters.shown(true, loading, more, 0, false))
        // Before the first load state arrives (NotLoading, not the end yet).
        assertEquals(DiscoverShown.LOADING, DiscoverFilters.shown(true, more, more, 0, false))
    }

    @Test fun titlesAreTheGrid() {
        assertEquals(DiscoverShown.GRID, DiscoverFilters.shown(true, more, more, 49, false))
        // The next page loading or failing is the grid's foot, not the page.
        assertEquals(DiscoverShown.GRID, DiscoverFilters.shown(true, more, loading, 49, false))
        assertEquals(DiscoverShown.GRID, DiscoverFilters.shown(true, more, failed, 49, false))
    }

    @Test fun anOlderAnswerStaysHiddenWhileTheNewOneLoads() {
        assertEquals(DiscoverShown.LOADING, DiscoverFilters.shown(true, more, more, 49, changing = true))
        assertEquals(DiscoverShown.LOADING, DiscoverFilters.shown(true, loading, more, 49, changing = true))
        // The new answer failed: its error, not the old posters.
        assertEquals(DiscoverShown.ERROR, DiscoverFilters.shown(true, failed, more, 49, changing = true))
    }

    @Test fun aFailedFirstPageIsTheError() {
        assertEquals(DiscoverShown.ERROR, DiscoverFilters.shown(true, failed, more, 0, false))
        // The first pages all filtered out, and the next one failed.
        assertEquals(DiscoverShown.ERROR, DiscoverFilters.shown(true, more, failed, 0, false))
    }

    @Test fun nothingToTheEndIsEmpty() {
        assertEquals(DiscoverShown.EMPTY, DiscoverFilters.shown(true, end, end, 0, false))
        assertEquals(DiscoverShown.EMPTY, DiscoverFilters.shown(true, more, end, 0, false))
        // Still loading the next page of a filtered catalog: not empty yet.
        assertEquals(DiscoverShown.LOADING, DiscoverFilters.shown(true, more, loading, 0, false))
    }

    // ── An empty answer's way out ──

    @Test fun emptyGenreOffersAllGenres() {
        assertEquals(DiscoverFilters.EmptyAction.ALL, DiscoverFilters.emptyAction(sel(popular, genres, "Thriller")))
    }

    @Test fun emptyRequiredYearOffersAnotherYear() {
        assertEquals(DiscoverFilters.EmptyAction.PICK, DiscoverFilters.emptyAction(sel(new, years, "2026")))
    }

    @Test fun emptyWithNothingPickedOffersNothing() {
        assertEquals(DiscoverFilters.EmptyAction.NONE, DiscoverFilters.emptyAction(sel(popular, genres, null)))
        assertEquals(DiscoverFilters.EmptyAction.NONE, DiscoverFilters.emptyAction(sel(popular, null, null)))
    }

    // ── The genre / year sheet ──

    @Test fun genresStartWithAllAndCheckTheOneInUse() {
        val c = DiscoverFilters.valueChoices(sel(popular, genres, "Comedy"), "All genres")!!
        assertEquals(listOf("All genres", "Action", "Comedy", "Thriller"), c.labels)
        assertEquals(2, c.checked)
        assertNull("All genres", c.valueAt(0))
        assertEquals("Action", c.valueAt(1))
        assertEquals("Thriller", c.valueAt(3))
    }

    @Test fun noGenrePickedChecksAll() {
        val c = DiscoverFilters.valueChoices(sel(popular, genres, null), "All genres")!!
        assertEquals(0, c.checked)
    }

    @Test fun aRequiredYearHasNoAll() {
        val c = DiscoverFilters.valueChoices(sel(new, years, "2025"), "All years")!!
        assertEquals(listOf("2026", "2025", "2024"), c.labels)
        assertEquals(1, c.checked)
        assertEquals("2026", c.valueAt(0))
        assertEquals("2024", c.valueAt(2))
    }

    @Test fun aValueTheListDoesNotHaveChecksNothingOrAll() {
        assertEquals(0, DiscoverFilters.valueChoices(sel(popular, genres, "Western"), "All genres")!!.checked)
        assertEquals(-1, DiscoverFilters.valueChoices(sel(new, years, "1999"), "All years")!!.checked)
    }

    @Test fun noFilterNoSheet() {
        assertNull(DiscoverFilters.valueChoices(sel(popular, null, null), "All genres"))
    }

    // ── The catalog menu and the foot ──

    @Test fun catalogKeysTellCatalogsOfOneAddonApart() {
        assertNotEquals(DiscoverFilters.sourceKey(popular), DiscoverFilters.sourceKey(new))
        assertEquals(DiscoverFilters.sourceKey(popular), DiscoverFilters.sourceKey(source("top", "Popular", genres)))
    }

    @Test fun theEndLineOnlyUnderTitles() {
        assertEquals("Thriller", DiscoverFilters.endName(sel(popular, genres, "Thriller"), 12))
        assertEquals("Popular", DiscoverFilters.endName(sel(popular, genres, null), 12))
        assertNull(DiscoverFilters.endName(sel(popular, genres, "Thriller"), 0))
    }

    @Test fun footShowsLoadingFailureAndTheEnd() {
        assertTrue(DiscoverFilters.hasFooter(loading, null))
        assertTrue(DiscoverFilters.hasFooter(failed, null))
        assertTrue(DiscoverFilters.hasFooter(end, "Popular"))
        assertEquals(false, DiscoverFilters.hasFooter(end, null))
        assertEquals(false, DiscoverFilters.hasFooter(more, "Popular"))
    }

    @Test fun yearsAreYears() {
        assertTrue(sel(new, years, "2026").isYear)
        assertEquals(false, sel(popular, genres, null).isYear)
    }
}
