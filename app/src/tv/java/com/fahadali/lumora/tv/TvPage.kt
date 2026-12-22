package com.fahadali.lumora.tv

import android.view.View

/**
 * Settings › Profile › "Ask who's watching at start" (Boolean, default true): the profile picker
 * at every start. Off: the app opens straight into the profile used last (TvMainActivity, R1-09).
 */
const val KEY_TV_ASK_PROFILE = "tv_ask_profile"

/** One screen behind a rail item. */
interface TvPage {
    val view: View
    /** Puts focus on the page's first / last-used item. */
    fun focusDefault(): Boolean
    fun onShown() = Unit
    fun onHidden() = Unit

    /**
     * Back pressed while focus is inside the page. True: the page handled it (back to its top, its
     * field, its groups); false: the shell's turn (it opens the rail).
     */
    fun onBack(): Boolean = false

    /** An arrow with focus inside the page, before the shell's own rules. True: the page used it. */
    fun onArrow(arrow: TvShellKeys.Arrow): Boolean = false

    /** OK on this page's rail item while the page is already up. True: it went to its top itself. */
    fun onReselect(): Boolean = false
}

/**
 * What a page can ask of the shell it sits in ([TvMainActivity]). Compose pages (TvComposePage)
 * are written against it, so they can be tested without a TvMainActivity.
 */
interface TvShellHost {
    /**
     * Focus onto the current page's tab in the bar (Up with nothing further up). Idempotent: a call while one is posted, or while the rail already holds focus, does
     * nothing.
     */
    fun openRail()

    /**
     * The page should take focus as soon as it can: it had nothing focusable when it was shown, so
     * focus was parked on the rail. The page takes it once when its content arrives, and clears it.
     */
    var wantsPageFocus: Boolean

    /** Focus is in the rail: the arrows are the rail's, not the page's. */
    fun railHasFocus(): Boolean
}
