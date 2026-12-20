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
    fun viewPageRightIsAlwaysThePagesOwn() {
        assertTrue(TvShellKeys.viewPassesFirst(Arrow.RIGHT, cursorAfterStart = false))
        assertTrue(TvShellKeys.viewPassesFirst(Arrow.RIGHT, cursorAfterStart = true))
        for (leaves in listOf(false, true)) for (first in listOf(false, true)) {
            assertEquals(Route.PASS, TvShellKeys.viewRoute(Arrow.RIGHT, leaves, first))
        }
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
    fun viewPageLeftOpensTheRailAtARowStartOrWithNothingFurtherLeft() {
        assertEquals(Route.OPEN_RAIL, TvShellKeys.viewRoute(Arrow.LEFT, leaves = true, firstInRow = false))
        assertEquals(Route.OPEN_RAIL, TvShellKeys.viewRoute(Arrow.LEFT, leaves = false, firstInRow = true))
        assertEquals(Route.OPEN_RAIL, TvShellKeys.viewRoute(Arrow.LEFT, leaves = true, firstInRow = true))
        // A card further left in the same row: the row's own move.
        assertEquals(Route.PASS, TvShellKeys.viewRoute(Arrow.LEFT, leaves = false, firstInRow = false))
    }

    @Test
    fun viewPageUpAndDownStayPutAtTheEdgesAndNeverOpenTheRail() {
        for (arrow in listOf(Arrow.UP, Arrow.DOWN)) {
            assertEquals(Route.STAY, TvShellKeys.viewRoute(arrow, leaves = true, firstInRow = false))
            assertEquals(Route.PASS, TvShellKeys.viewRoute(arrow, leaves = false, firstInRow = false))
            // "First in row" is a Left-only idea: it never sends Up / Down anywhere.
            assertEquals(Route.PASS, TvShellKeys.viewRoute(arrow, leaves = false, firstInRow = true))
            assertEquals(Route.STAY, TvShellKeys.viewRoute(arrow, leaves = true, firstInRow = true))
        }
    }

    // ── Compose pages (the bridge) ──

    @Test
    fun composePageConsumedArrowsAreThePagesWhateverTheDirection() {
        for (arrow in Arrow.entries) assertEquals(Route.PAGE, TvShellKeys.composeRoute(arrow, consumed = true))
    }

    @Test
    fun composePageUnconsumedLeftOpensTheRail() {
        assertEquals(Route.OPEN_RAIL, TvShellKeys.composeRoute(Arrow.LEFT, consumed = false))
    }

    @Test
    fun composePageUnconsumedUpDownRightAreConsumedAndFocusStays() {
        for (arrow in listOf(Arrow.UP, Arrow.DOWN, Arrow.RIGHT)) {
            assertEquals(arrow.name, Route.STAY, TvShellKeys.composeRoute(arrow, consumed = false))
        }
    }

    @Test
    fun theRouteTableNeverSendsUpOrDownIntoTheRail() {
        for (arrow in listOf(Arrow.UP, Arrow.DOWN)) {
            for (consumed in listOf(false, true)) assertTrue(TvShellKeys.composeRoute(arrow, consumed) != Route.OPEN_RAIL)
            for (leaves in listOf(false, true)) for (first in listOf(false, true)) {
                assertTrue(TvShellKeys.viewRoute(arrow, leaves, first) != Route.OPEN_RAIL)
            }
        }
    }

    // ── Right from the rail ──

    @Test
    fun railRightSearchesViewPagesButOnlyWaitsForComposePages() {
        assertTrue(TvShellKeys.railRightSearches(composePage = false))
        assertFalse(TvShellKeys.railRightSearches(composePage = true))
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
