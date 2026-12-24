package com.fahadali.lumora.tv

import android.view.KeyEvent
import com.fahadali.lumora.tv.TvShellKeys.Arrow
import com.fahadali.lumora.tv.TvShellKeys.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** W1-SPLIT: the shell's arrow routes for View and Compose pages, and openRail's idempotence. */
class TvShellKeysTest {

    // ── Arrows ──

    @Test
    fun onlyTheFourArrowsAreArrows() {
        assertEquals(Arrow.LEFT, TvShellKeys.arrow(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(Arrow.UP, TvShellKeys.arrow(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(Arrow.DOWN, TvShellKeys.arrow(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(Arrow.RIGHT, TvShellKeys.arrow(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertNull(TvShellKeys.arrow(KeyEvent.KEYCODE_DPAD_CENTER))
        assertNull(TvShellKeys.arrow(KeyEvent.KEYCODE_BACK))
        assertNull(TvShellKeys.arrow(KeyEvent.KEYCODE_PAGE_DOWN))
        assertNull(TvShellKeys.arrow(KeyEvent.KEYCODE_SEARCH))
    }

    // ── View pages (the FocusFinder route, as before) ──

    @Test
    fun viewPageRightStaysAtARowsEndOrWithOnlyTheBarFurtherRight() {
        assertEquals(Route.STAY, TvShellKeys.viewRoute(Arrow.RIGHT, leaves = true, rowEnds = false))
        assertEquals(Route.STAY, TvShellKeys.viewRoute(Arrow.RIGHT, leaves = false, rowEnds = true))
        // The next card, or a page's own column on the right: the page's own move.
        assertEquals(Route.PASS, TvShellKeys.viewRoute(Arrow.RIGHT, leaves = false, rowEnds = false))
        // In a field it is the cursor's until the end.
        assertTrue(TvShellKeys.viewPassesFirst(Arrow.RIGHT, cursorAfterStart = true, cursorBeforeEnd = true))
        assertFalse(TvShellKeys.viewPassesFirst(Arrow.RIGHT, cursorAfterStart = true, cursorBeforeEnd = false))
    }

    @Test
    fun viewPageLeftInAFieldMovesTheCursorUntilTheStart() {
        // The EditText cursor rule: Left is the field's while the cursor can still move left.
        assertTrue(TvShellKeys.viewPassesFirst(Arrow.LEFT, cursorAfterStart = true))
        // At the start it is the shell's again (the focus search, then the rail).
        assertFalse(TvShellKeys.viewPassesFirst(Arrow.LEFT, cursorAfterStart = false))
        // Up / Down never care about the cursor.
        assertFalse(TvShellKeys.viewPassesFirst(Arrow.UP, cursorAfterStart = true))
        assertFalse(TvShellKeys.viewPassesFirst(Arrow.DOWN, cursorAfterStart = true))
    }

    @Test
    fun viewPageLeftStaysAtARowStartOrWithNothingFurtherLeft() {
        assertEquals(Route.STAY, TvShellKeys.viewRoute(Arrow.LEFT, leaves = true, rowEnds = false))
        assertEquals(Route.STAY, TvShellKeys.viewRoute(Arrow.LEFT, leaves = false, rowEnds = true))
        assertEquals(Route.STAY, TvShellKeys.viewRoute(Arrow.LEFT, leaves = true, rowEnds = true))
        // A card further left in the same row: the row's own move.
        assertEquals(Route.PASS, TvShellKeys.viewRoute(Arrow.LEFT, leaves = false, rowEnds = false))
    }

    @Test
    fun viewPageUpFromTheTopGoesToTheBarAndDownFromTheBottomStays() {
        for ((arrow, edge) in listOf(Arrow.UP to Route.OPEN_RAIL, Arrow.DOWN to Route.STAY)) {
            // A row's end is for Left and Right only: it never sends Up / Down anywhere.
            for (first in listOf(false, true)) {
                assertEquals(edge, TvShellKeys.viewRoute(arrow, leaves = true, rowEnds = first))
                assertEquals(Route.PASS, TvShellKeys.viewRoute(arrow, leaves = false, rowEnds = first))
            }
        }
    }

    // ── Compose pages (the bridge) ──

    @Test
    fun composePageConsumedArrowsAreThePagesWhateverTheDirection() {
        for (arrow in Arrow.entries) assertEquals(Route.PAGE, TvShellKeys.composeRoute(arrow, consumed = true))
    }

    @Test
    fun composePageUnconsumedUpGoesToTheBar() {
        assertEquals(Route.OPEN_RAIL, TvShellKeys.composeRoute(Arrow.UP, consumed = false))
    }

    @Test
    fun composePageUnconsumedLeftDownRightAreConsumedAndFocusStays() {
        for (arrow in listOf(Arrow.LEFT, Arrow.DOWN, Arrow.RIGHT)) {
            assertEquals(arrow.name, Route.STAY, TvShellKeys.composeRoute(arrow, consumed = false))
        }
    }

    @Test
    fun theRouteTableSendsOnlyUpToTheBar() {
        for (arrow in listOf(Arrow.LEFT, Arrow.DOWN, Arrow.RIGHT)) {
            for (consumed in listOf(false, true)) assertTrue(TvShellKeys.composeRoute(arrow, consumed) != Route.OPEN_RAIL)
            for (leaves in listOf(false, true)) for (first in listOf(false, true)) {
                assertTrue(TvShellKeys.viewRoute(arrow, leaves, first) != Route.OPEN_RAIL)
            }
        }
    }

    // ── Down from the bar ──

    @Test
    fun barDownSearchesViewPagesButOnlyWaitsForComposePages() {
        assertTrue(TvShellKeys.barDownSearches(composePage = false))
        assertFalse(TvShellKeys.barDownSearches(composePage = true))
    }

    // ── openRail is idempotent ──

    private class FakeRail {
        var focused = false
        var opens = 0
        val posted = ArrayList<Runnable>()
        val opener = TvRailOpener({ focused }) {
            opens++
            focused = true
        }

        fun runPosted() {
            val now = posted.toList()
            posted.clear()
            now.forEach { it.run() }
        }
    }

    @Test
    fun aSecondOpenRailIsANoOp() {
        val r = FakeRail()
        assertTrue(r.opener.open())
        assertFalse(r.opener.open())
        assertEquals(1, r.opens)
    }

    @Test
    fun openRailWhileTheRailHoldsFocusIsANoOp() {
        val r = FakeRail()
        r.focused = true
        assertFalse(r.opener.open())
        assertEquals(0, r.opens)
    }

    @Test
    fun openRailWhileOneIsPostedIsANoOpAndThePostedOneOpensOnce() {
        val r = FakeRail()
        r.opener.post { r.posted += it }
        assertTrue(r.opener.posted)
        // The bridge (or a Compose row's own redirect) asks again before the post has run.
        assertFalse(r.opener.open())
        r.opener.post { r.posted += it }
        assertEquals(1, r.posted.size)
        assertEquals(0, r.opens)
        r.runPosted()
        assertFalse(r.opener.posted)
        assertEquals(1, r.opens)
        // And after it, the rail has focus: still one open.
        assertFalse(r.opener.open())
        assertEquals(1, r.opens)
    }

    @Test
    fun aPostedOpenDoesNothingIfTheRailGotFocusMeanwhile() {
        val r = FakeRail()
        r.opener.post { r.posted += it }
        r.focused = true
        r.runPosted()
        assertEquals(0, r.opens)
        assertFalse(r.opener.posted)
    }

    @Test
    fun theRailOpensAgainOnceFocusHasLeftIt() {
        val r = FakeRail()
        assertTrue(r.opener.open())
        // Right back into the page.
        r.focused = false
        assertTrue(r.opener.open())
        assertEquals(2, r.opens)
    }
}
