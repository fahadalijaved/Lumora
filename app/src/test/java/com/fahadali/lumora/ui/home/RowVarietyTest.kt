package com.fahadali.lumora.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RowVarietyTest {

    private fun titles(vararg n: Int) = n.map { "t$it" }

    private fun arrange(cards: List<String>, seen: Set<String> = emptySet(), mayHide: Boolean = true, done: Set<String> = emptySet()) =
        RowVariety.arrange(cards, seen, mayHide, key = { it }, done = { it in done })

    /** The owner's Home: Popular and New opened with the same three films. */
    @Test fun aRowLeadsWithWhatThePageHasNotShown() {
        val popular = arrange((1..40).map { "t$it" }).cards
        val new = arrange(titles(1, 2, 3, 50, 4, 51, 52, 53, 54), seen = RowVariety.head(popular) { it }.toSet())
        assertEquals(titles(50, 51, 52, 53, 54, 1, 2, 3, 4), new.cards)
        assertFalse(new.copy)
    }

    @Test fun aRowWithNothingOfItsOwnIsACopy() {
        val seen = (1..10).map { "t$it" }.toSet()
        assertTrue(arrange(titles(2, 1, 3, 5, 4, 6, 77), seen).copy)
        assertFalse("a playlist's own shelf stays", arrange(titles(1, 2, 3), seen, mayHide = false).copy)
        assertFalse("a short catalog of new titles isn't one", arrange(titles(80, 81), seen).copy)
        assertFalse("nor an untouched one", arrange(titles(80)).copy)
    }

    @Test fun finishedTitlesGoToTheEnd() {
        assertEquals(titles(2, 4, 1, 3), arrange(titles(1, 2, 3, 4), done = titles(1, 3).toSet()).cards)
    }

    /** Nothing is lost: only the order changes, one card per title, at most a row's worth. */
    @Test fun nothingIsTakenOut() {
        val a = arrange(titles(3, 1, 2, 3, 1), seen = setOf("t3"))
        assertEquals(titles(1, 2, 3), a.cards)
        assertEquals(RowVariety.ROW, arrange((1..200).map { "t$it" }).cards.size)
    }

    @Test fun anEpisodeCountsAsItsShow() {
        assertEquals("series:tt0903747", RowVariety.titleKey("stremio:series:tt0903747:5:14"))
        assertEquals(RowVariety.titleKey("stremio:series:tt0903747"), RowVariety.titleKey("stremio:series:tt0903747:1:1"))
        assertEquals("movie:tt1375666", RowVariety.titleKey("stremio:movie:tt1375666"))
        assertEquals("http://host/movie/1.mkv", RowVariety.titleKey("http://host/movie/1.mkv"))
    }
}
