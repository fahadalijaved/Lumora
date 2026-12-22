package com.fahadali.lumora.tv

import android.view.KeyEvent

/**
 * The shell's arrow-key rules (TvMainActivity.dispatchKeyEvent / pageKey), kept free of views so
 * they are unit-tested (TvShellKeysTest). The bar is at the top (TvTopBar, 2026-12-22): Up from the
 * top of a page, with nothing further up, goes to the bar on the current page's tab; Left / Right /
 * Down never do; Down from the bar goes back to where you were. ("Rail" in the names below is that bar.)
 *
 * Two kinds of page:
 * - View pages take the FocusFinder route (pageKey): [viewPassesFirst] before the focus search,
 *   [viewRoute] after it.
 * - Compose pages (the page's view is an AbstractComposeView: TvComposePage) have the arrow
 *   first, after the activity's held-D-pad pace. What Compose leaves unconsumed is the shell's
 *   ([composeRoute]): Up goes to the bar, Left / Down / Right are consumed and focus stays.
 *   Returning true is what stops ViewRootImpl's own focus search from carrying focus out of the
 *   page (into the rail).
 *
 * The bar's own keys (Down back into the page: [barDownSearches]) and Back are the shell's,
 * whichever kind the page is.
 */
internal object TvShellKeys {
    enum class Arrow { LEFT, UP, DOWN, RIGHT }

    /** What the shell does with an arrow pressed while focus is inside the current page. */
    enum class Route {
        /** Not the shell's: the key goes on (the page's own handling, ViewRootImpl's focus search). Not consumed. */
        PASS,

        /** A Compose page used it (moved focus inside the page, typed, scrolled). Consumed. */
        PAGE,

        /** Focus onto the current page's rail item ([TvShellHost.openRail]). Consumed. */
        OPEN_RAIL,

        /** Consumed, and focus stays where it is (never into the rail). */
        STAY,
    }

    /** The D-pad arrow [keyCode] is, or null for any other key. */
    fun arrow(keyCode: Int): Arrow? = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> Arrow.LEFT
        KeyEvent.KEYCODE_DPAD_UP -> Arrow.UP
        KeyEvent.KEYCODE_DPAD_DOWN -> Arrow.DOWN
        KeyEvent.KEYCODE_DPAD_RIGHT -> Arrow.RIGHT
        else -> null
    }

    /**
     * View pages, before any focus search. True: [Route.PASS] at once. Right is always the page's
     * own (its next card, or the nearest view on the right), and so is Left in a text field whose
     * cursor isn't at its start ([cursorAfterStart]): Left moves the cursor until it reaches the start.
     */
    fun viewPassesFirst(arrow: Arrow, cursorAfterStart: Boolean): Boolean =
        arrow == Arrow.RIGHT || (arrow == Arrow.LEFT && cursorAfterStart)

    /**
     * View pages, after the focus search. [leaves]: it found nothing inside the page that way (or
     * only the bar, or the focused view itself). [firstInRow]: Left on a card of a horizontal row
     * that is the row's first, or whose next view that way isn't in the same row (only its own
     * row's cards count as "further left"): it stays, it doesn't jump to another row.
     */
    fun viewRoute(arrow: Arrow, leaves: Boolean, firstInRow: Boolean): Route = when (arrow) {
        Arrow.LEFT -> if (leaves || firstInRow) Route.STAY else Route.PASS
        Arrow.UP -> if (leaves) Route.OPEN_RAIL else Route.PASS
        // Down from the bottom: stay put.
        Arrow.DOWN -> if (leaves) Route.STAY else Route.PASS
        Arrow.RIGHT -> Route.PASS
    }

    /** Compose pages: the arrow went to Compose first, and [consumed] is what it said. */
    fun composeRoute(arrow: Arrow, consumed: Boolean): Route = when {
        consumed -> Route.PAGE
        arrow == Arrow.UP -> Route.OPEN_RAIL
        else -> Route.STAY
    }

    /**
     * Down on the bar when the page's focusDefault() had nothing to land on. True: try the nearest
     * view below first (View pages); false: only wait for the page's content
     * (wantsPageFocus), as a Compose page does: a View focus search into it would land on whatever
     * it puts first, never where you were.
     */
    fun barDownSearches(composePage: Boolean): Boolean = !composePage
}

/**
 * [TvShellHost.openRail] made idempotent: a call while one is posted, or while the rail already
 * holds focus, does nothing. A Compose row that redirects Left itself and the shell bridge
 * therefore never open the rail twice.
 */
internal class TvRailOpener(
    private val railHasFocus: () -> Boolean,
    private val openNow: () -> Unit,
) {
    /** An open is posted and hasn't run yet. */
    var posted = false
        private set

    /** Opens the rail now. False: it did nothing (one is posted, or the rail has focus already). */
    fun open(): Boolean {
        if (posted || railHasFocus()) return false
        openNow()
        return true
    }

    /**
     * Opens it on the next turn of [post] (Back: never move focus inside a key handler or a focus
     * callback). A second post before the first has run does nothing.
     */
    fun post(post: (Runnable) -> Unit) {
        if (posted) return
        posted = true
        post(Runnable {
            posted = false
            open()
        })
    }
}
