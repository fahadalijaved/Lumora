package com.fahadali.lumora.tv

import android.view.KeyEvent
import com.fahadali.lumora.tv.TvSourcesRules.Line
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** R3-15: the TV Sources page's rules (status line, focus that waits, rows that keep their places). */
class TvSourcesRulesTest {

    // ── The status line ──

    @Test
    fun searchingCountsTheAnswersSoFar() {
        val st = TvSourcesRules.status(total = 5, pending = 3, failed = 1, retrying = 0, sources = 4, anyItems = true)
        assertEquals(Line.SEARCHING, st.line)
        assertEquals(2, st.answered)
        assertEquals(5, st.total)
    }

    @Test
    fun sourcesWithOneAddonThatDidNotAnswer() {
        // "12 sources · 1 addon didn't answer"
        val st = TvSourcesRules.status(total = 4, pending = 0, failed = 1, retrying = 0, sources = 12, anyItems = true)
        assertEquals(Line.SOURCES, st.line)
        assertEquals(12, st.sources)
        assertEquals(1, st.failed)
        assertEquals(0, st.retrying)
    }

    @Test
    fun sourcesWithEveryAddonAnsweringSaysNoFailure() {
        val st = TvSourcesRules.status(total = 3, pending = 0, failed = 0, retrying = 0, sources = 7, anyItems = true)
        assertEquals(Line.SOURCES, st.line)
        assertEquals(0, st.failed)
    }

    @Test
    fun everyAddonFailingIsNotTheSameAsNoAddon() {
        // Was "Add a stream addon": the profile has three, they just didn't answer.
        val st = TvSourcesRules.status(total = 3, pending = 0, failed = 3, retrying = 0, sources = 0, anyItems = false)
        assertEquals(Line.ALL_FAILED, st.line)
        assertEquals(3, st.failed)
    }

    @Test
    fun allFailedAndAskedAgainSaysSo() {
        val st = TvSourcesRules.status(total = 3, pending = 0, failed = 1, retrying = 2, sources = 0, anyItems = false)
        assertEquals(Line.ASKING_AGAIN, st.line)
        assertEquals(2, st.retrying)
    }

    @Test
    fun onlyAProfileWithoutStreamAddonsHearsAboutAddingOne() {
        assertEquals(Line.NO_ADDONS, TvSourcesRules.status(0, 0, 0, 0, 0, anyItems = false).line)
        assertEquals(Line.ALL_FAILED, TvSourcesRules.status(1, 0, 1, 0, 0, anyItems = false).line)
    }

    @Test
    fun answeredWithNothingKeepsTheFailuresInTheLine() {
        val st = TvSourcesRules.status(total = 3, pending = 0, failed = 1, retrying = 0, sources = 0, anyItems = false)
        assertEquals(Line.NONE_FOUND, st.line)
        assertEquals(1, st.failed)
        assertEquals(Line.NONE_FOUND, TvSourcesRules.status(2, 0, 0, 0, 0, anyItems = false).line)
    }

    @Test
    fun onlyTorrentsFoundStillCountsAsFound() {
        // Torrent-only answers: "0 sources" plus the "show them anyway" row, not "No sources found".
        val st = TvSourcesRules.status(total = 2, pending = 0, failed = 0, retrying = 0, sources = 0, anyItems = true)
        assertEquals(Line.SOURCES, st.line)
        assertEquals(0, st.sources)
    }

    @Test
    fun aRetryOfOneAddonShowsInTheLineOfAFinishedSearch() {
        val st = TvSourcesRules.status(total = 4, pending = 0, failed = 0, retrying = 1, sources = 9, anyItems = true)
        assertEquals(Line.SOURCES, st.line)
        assertEquals(1, st.retrying)
    }

    @Test
    fun anEpisodeNotOutYetAsksNothingAndSaysWhenItAirs() {
        assertEquals(Line.AIRS, TvSourcesRules.status(5, 5, 0, 0, 0, anyItems = false, notOutYet = true).line)
        // Even with no stream addon at all: when it airs is the answer to "why nothing?".
        assertEquals(Line.AIRS, TvSourcesRules.status(0, 0, 0, 0, 0, anyItems = false, notOutYet = true).line)
    }

    @Test
    fun lookingUpTheAirDateSaysNothingYet() {
        assertEquals(Line.CHECKING, TvSourcesRules.status(5, 5, 0, 0, 0, anyItems = false, checking = true).line)
    }

    // ── Focus that waits for you ──

    @Test
    fun movingKeysAreTheDpadAndOk() {
        listOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A,
        ).forEach { assertTrue("key $it", TvSourcesRules.isMoveKey(it)) }
        listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_A)
            .forEach { assertFalse("key $it", TvSourcesRules.isMoveKey(it)) }
    }

    @Test
    fun beforeAnyKeyTheBestSourceTakesTheFocus() {
        assertTrue(TvSourcesRules.autoFocusFirst(keyPressed = false, firstIsSource = true, focusLost = false))
    }

    @Test
    fun afterAKeyPressAnswersNeverPullTheFocusBack() {
        // The user went to the search field or a tab before the first answer: it stays there.
        assertFalse(TvSourcesRules.autoFocusFirst(keyPressed = true, firstIsSource = true, focusLost = false))
    }

    @Test
    fun focusThatWasLostAlwaysGetsAHome() {
        assertTrue(TvSourcesRules.autoFocusFirst(keyPressed = true, firstIsSource = true, focusLost = true))
    }

    @Test
    fun onlyASourceIsAutoFocused() {
        // A note ("didn't answer") or grey rows first: never focused by an answer.
        assertFalse(TvSourcesRules.autoFocusFirst(keyPressed = false, firstIsSource = false, focusLost = false))
        assertFalse(TvSourcesRules.autoFocusFirst(keyPressed = true, firstIsSource = false, focusLost = true))
    }

    // ── Rows that keep their places ──

    @Test
    fun movingThroughTheListKeepsThePlaces() {
        assertTrue(TvSourcesRules.keepPlaces(sameView = true, navigated = true, keyPressed = true, focusInList = true))
        assertTrue(TvSourcesRules.keepPlaces(sameView = true, navigated = true, keyPressed = true, focusInList = false))
    }

    @Test
    fun okOnAskAgainInTheListKeepsThePlaces() {
        assertTrue(TvSourcesRules.keepPlaces(sameView = true, navigated = false, keyPressed = true, focusInList = true))
    }

    @Test
    fun beforeAnyKeyTheListStaysBestFirst() {
        // Auto-focused on the best so far: a better one goes in above and takes the focus.
        assertFalse(TvSourcesRules.keepPlaces(sameView = true, navigated = false, keyPressed = false, focusInList = true))
    }

    @Test
    fun onATabOrInSearchTheListSortsAfresh() {
        assertFalse(TvSourcesRules.keepPlaces(sameView = true, navigated = false, keyPressed = true, focusInList = false))
        assertFalse(TvSourcesRules.keepPlaces(sameView = false, navigated = true, keyPressed = true, focusInList = true))
    }

    @Test
    fun aRetriedAddonsSourcesComeInBelowWhatIsThere() {
        val before = listOf("a", "b", "c")
        val places = before.mapIndexed { i, k -> k to i }.toMap()
        // The addon asked again answers with a better source ("x", ranked first) and another one.
        val fresh = listOf("x", "b", "a", "y", "c")
        assertEquals(listOf("a", "b", "c", "x", "y"), TvSourcesRules.inPlaces(fresh, places) { it })
    }

    @Test
    fun withoutPlacesTheFreshOrderStands() {
        val fresh = listOf("x", "b", "a")
        assertEquals(fresh, TvSourcesRules.inPlaces(fresh, null) { it })
    }

    @Test
    fun aRowThatWentLeavesTheOthersInTheirOrder() {
        val places = mapOf("a" to 0, "b" to 1, "c" to 2)
        assertEquals(listOf("a", "c"), TvSourcesRules.inPlaces(listOf("c", "a"), places) { it })
    }

    // ── Resume point and episodes ──

    @Test
    fun clockReadsLikeThePlayer() {
        assertEquals("0:00", TvSourcesRules.clock(0))
        assertEquals("0:00", TvSourcesRules.clock(-5_000))
        assertEquals("34:12", TvSourcesRules.clock((34 * 60 + 12) * 1000L + 999))
        assertEquals("59:59", TvSourcesRules.clock((59 * 60 + 59) * 1000L))
        assertEquals("1:02:05", TvSourcesRules.clock((3600 + 2 * 60 + 5) * 1000L))
    }

    @Test
    fun anEpisodeIdGivesItsShow() {
        assertEquals("tt0944947", TvSourcesRules.episodeShowId("series", "tt0944947:1:3"))
        assertEquals("tmdb:1399", TvSourcesRules.episodeShowId("series", "tmdb:1399:1:2"))
        // Anime: no season part.
        assertEquals("kitsu:7442", TvSourcesRules.episodeShowId("series", "kitsu:7442:5"))
    }

    @Test
    fun aFilmOrAWholeShowIsNoEpisode() {
        assertNull(TvSourcesRules.episodeShowId("movie", "tt0133093"))
        assertNull(TvSourcesRules.episodeShowId("series", "tt0944947"))
        assertNull(TvSourcesRules.episodeShowId("series", "tmdb:1399"))
    }
}
