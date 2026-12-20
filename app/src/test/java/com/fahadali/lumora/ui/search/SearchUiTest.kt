package com.fahadali.lumora.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search in Compose (M3E round 3): the pure parts of what the page draws (SearchUi, SearchMetrics). */
class SearchUiTest {

    @Test fun chipValueIsTheSelectedOption() {
        val opts = listOf(ChipOption("live", "Live TV", 3), ChipOption("movie", "Movies", 24), ChipOption("series", "Series", null, capped = true))
        val chip = ChipModel("Type", opts, "movie", clearable = false, enabled = true)
        assertEquals("Movies", chip.value?.label)
        assertEquals(24, chip.value?.count)
        assertNull("nothing chosen: the placeholder", chip.copy(selected = null).value)
        assertNull("a key it doesn't offer: the placeholder", chip.copy(selected = "sport").value)
    }

    @Test fun idleColumnShowsOnlyWithSomething() {
        assertFalse(IdleModel().any)
        assertTrue(IdleModel(recents = listOf("dune")).any)
        assertTrue(IdleModel(genres = listOf(BrowseChip("Drama", "movie", genre = "Drama"))).any)
        // A title without rows is no block.
        assertFalse(IdleModel(popularTitle = "Popular right now").any)
    }

    @Test fun posterColumnsFollowThePageWidth() {
        // The Fold's cover screen (and the desk's left pane): 3 columns; unfolded: 5.
        assertEquals(3, SearchMetrics(384).columns)
        assertEquals(5, SearchMetrics(802).columns)
        assertEquals(16f, SearchMetrics(384).inset.value, 0f)
        assertEquals(24f, SearchMetrics(802).inset.value, 0f)
    }
}
