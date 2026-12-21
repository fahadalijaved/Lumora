package com.fahadali.lumora.ui.home

import com.fahadali.lumora.ui.home.RowTitles.Heading
import org.junit.Assert.assertEquals
import org.junit.Test

class RowTitlesEditorialTest {
    private val words = RowTitles.Words(
        kinds = listOf("Movies", "Series", "Live TV"), liveTv = "Live TV", continueWatching = "", because = "",
        top10 = "", newThisWeek = "", newRecently = "", titles = { "$it titles" }, becauseYouWatched = { it },
        pair = { a, b -> "$a · $b" }, editorial = ::english,
    )

    /** The app's row_* strings, in English. */
    private fun english(which: RowTitles.Editorial, kind: String?): String {
        val k = kind?.lowercase()
        return when (which) {
            RowTitles.Editorial.POPULAR -> listOfNotNull("Popular", k).joinToString(" ")
            RowTitles.Editorial.TOP_RATED -> listOfNotNull("Top rated", k).joinToString(" ")
            RowTitles.Editorial.TRENDING -> listOfNotNull("Trending", k).joinToString(" ")
            RowTitles.Editorial.NEW -> listOfNotNull("New", k).joinToString(" ")
            RowTitles.Editorial.WORLD -> kind?.let { "$it from around the world" } ?: "From around the world"
            RowTitles.Editorial.ON_TV_TODAY -> "On TV today"
        }
    }
    private fun ed(raw: String, addon: String? = null) = RowTitles.editorial(RowTitles.catalog(raw, words, addon), words)

    @Test fun theCatalogsEveryoneHasReadAsWords() {
        // One system (docs/DESIGN_ONE_SYSTEM.md 3): the title rewrite stays, no subtitles.
        assertEquals(Heading("Popular movies", null), ed("Popular · Movies", "Cinemeta"))
        assertEquals(Heading("Top rated series", null), ed("Featured · Series", "Cinemeta"))
        assertEquals(Heading("Trending movies", null), ed("Trending · Movies", "The Movie Database Addon"))
        assertEquals(Heading("New movies", null), ed("Year · Movies", "The Movie Database Addon"))
        assertEquals(Heading("Movies from around the world", null), ed("Language · Movies", "The Movie Database Addon"))
        assertEquals(Heading("Top rated series", null), ed("TMDB Top Rated · Series"))
    }

    @Test fun neverTheAddonsName() {
        assertEquals(Heading("Best of 2024", null), ed("Best of 2024 · Movies", "Cinemeta"))
        assertEquals(Heading("Kitsunebi", null), ed("Kitsunebi", "Some Addon"))
    }
}
