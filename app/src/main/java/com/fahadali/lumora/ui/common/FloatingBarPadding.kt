package com.fahadali.lumora.ui.common

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.view.View
import android.view.ViewTreeObserver
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Keeps a scrolling view's last row clear of the floating tab bar (ported from SamFontsPro's
 * FloatingBarPadding): bottom padding = screen bottom - bar top + [gapDp]. 0 extra when the bar
 * is hidden.
 * The view should have clipToPadding=false so rows still scroll behind the frosted bar.
 */
fun View.padForFloatingBar(bar: View?, gapDp: Int = 12) {
    if (bar == null) return
    val gap = (gapDp * resources.displayMetrics.density).toInt()
    val loc = IntArray(2)
    val target = this
    val update = fun() {
        if (!target.isAttachedToWindow) return
        // Edge-to-edge: lists run to the screen bottom, under the gesture bar.
        val navInset = ViewCompat.getRootWindowInsets(target)
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        // Anything that rides on the bar and takes room above it (the download pill, W6-DLVISIBLE).
        val extra = FloatingBarHider.of(bar).extraRoom
        val want = if (bar.visibility != View.VISIBLE || bar.height == 0) navInset + gap + extra else {
            val root = target.rootView
            root.getLocationOnScreen(loc)
            val screenBottom = loc[1] + root.height
            bar.getLocationOnScreen(loc)
            // Room for the bar as it SETTLED: never per frame of a shrink / collapse (that re-laid out
            // every list on every frame). The bar settles with drop 0 in every mode, so this is the
            // full bar's room: it grows back on every scroll stop, and a list parked at its end would
            // not scroll to follow a room that grew (the last row ended up under the labelled bar).
            val hider = FloatingBarHider.of(bar)
            if (!hider.compacted) hider.fullHeight = maxOf(hider.fullHeight, bar.height)
            val room = (hider.settledHeight.takeIf { it > 0 } ?: maxOf(bar.height, hider.fullHeight)) + extra
            val barTop = loc[1] - bar.translationY.toInt() + bar.height - room
            (screenBottom - barTop + gap).coerceAtLeast(gap)
        }
        if (target.paddingBottom != want) {
            target.setPadding(target.paddingLeft, target.paddingTop, target.paddingRight, want)
        }
    }
    val globalListener = ViewTreeObserver.OnGlobalLayoutListener { update() }
    // The bar settling (shrunk / collapsed / back to full) changes no layout of its own: hear it.
    val settledListener: () -> Unit = { update() }
    val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            target.viewTreeObserver.addOnGlobalLayoutListener(globalListener)
            FloatingBarHider.of(bar).addSettledListener(settledListener)
            target.post { update() }
        }

        override fun onViewDetachedFromWindow(v: View) {
            if (target.viewTreeObserver.isAlive) target.viewTreeObserver.removeOnGlobalLayoutListener(globalListener)
            FloatingBarHider.of(bar).removeSettledListener(settledListener)
        }
    }
    addOnAttachStateChangeListener(attachListener)
    if (isAttachedToWindow) attachListener.onViewAttachedToWindow(this)
    // Every list that pads for the bar also tucks it away while scrolling down (Nuvio-style).
    (this as? androidx.recyclerview.widget.RecyclerView)?.let { FloatingBarHider.of(bar).attach(it) }
}

/**
 * The room the shell's bottom bar takes, as it SETTLED (pure: FloatingBarHiderModeTest).
 * [full]: the bar's full height (its host's, gesture bar included). [settle] is called when a
 * shrink / collapse / expand has finished, with how far the visible bar's top sits under the host's
 * top ([dropPx]: "Shrink to icons" sinks the bar by its label room; a collapsed pill keeps the
 * host's top, 0). Nothing here moves while the bar animates: lists re-pad once, on the settle.
 */
class FloatingBarRoom {
    var full = 0
        private set

    /** -1: settled expanded (the room follows [full]); else the settled compact bar's drop. */
    private var drop = -1

    /** The room to keep now: the settled bar's visible height. */
    val settled: Int get() = if (drop < 0) full else (full - drop).coerceAtLeast(0)

    /** Settled compact (shrunk or collapsed). */
    val compact: Boolean get() = drop >= 0

    /** The bar's full height changed (a layout, the gesture bar's inset). True: [settled] changed. */
    fun setFull(px: Int): Boolean {
        val before = settled
        full = px.coerceAtLeast(0)
        return settled != before
    }

    /** The bar's animation finished: compact ([dropPx] under the host's top) or full size. */
    fun settle(compact: Boolean, dropPx: Int = 0): Boolean {
        val before = settled
        drop = if (compact) dropPx.coerceAtLeast(0) else -1
        return settled != before
    }
}

/**
 * The "Navigation bar on scroll" setting ([FloatingBarHider.KEY_SCROLL_MODE]) as a cached [mode]:
 * read once, then kept current by a change listener (the key, or the whole file cleared). Its owner
 * holds it (and so the listener) in a field: SharedPreferences keeps its listeners in a weak map.
 * Pure enough for FloatingBarHiderModeTest (any SharedPreferences).
 */
class FloatingBarModeSetting(private val prefs: android.content.SharedPreferences) {
    /** [FloatingBarHider.MODE_HIDE], [FloatingBarHider.MODE_SHRINK] or [FloatingBarHider.MODE_COLLAPSE]. */
    var mode: String = read()
        private set

    private val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        // null: the file was cleared (API 30+): back to the default.
        if (key == null || key == FloatingBarHider.KEY_SCROLL_MODE) mode = read()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    private fun read(): String =
        FloatingBarHider.modeOf(prefs.getString(FloatingBarHider.KEY_SCROLL_MODE, FloatingBarHider.MODE_HIDE))
}

/**
 * Hide-on-scroll for the shell's bottom bar (the M3E ShortNavigationBar in MainActivity's
 * `floating_tab_bar` host, LumoraNavigationBar): a facade over the bar's View host, kept so the
 * View pages (Browse, Live, Guide, Library, Search, Home) and Hud need no edits.
 * Hide-on-scroll for the floating tab bar: slides it below the screen while the user scrolls
 * (either way), brings it back when scrolling stops, at the top, and on tab switches.
 * One instance per bar (shared by every list). Pure RenderNode translation: no relayout.
 */
class FloatingBarHider private constructor(private val bar: View) {
    private val slop = 18 * bar.resources.displayMetrics.density
    private var travelled = 0f
    var hidden = false
        private set

    /**
     * The bar's fold as it runs (LumoraNavigationBar's own animation: 0 full, 1 compact, a little past 1 in the
     * collapse spring) and which way it folds: what rides on the bar reads it while placing and drawing, so the two
     * can't drift apart (the profile button; the owner, 2026-12-22: "it doesnt follow the bottombars settings").
     */
    class Fold(val progress: () -> Float, val collapses: () -> Boolean)

    /** See [Fold]; Compose state, set once by the bar. */
    var fold by androidx.compose.runtime.mutableStateOf(Fold({ 0f }, { false }))

    /** Also tuck away other chrome (the top action chip) in step with the bar. */
    var onHiddenChanged: ((Boolean) -> Unit)? = null

    /**
     * "Shrink to icons" (Settings > Appearance > Navigation bar on scroll): instead of sliding away,
     * the bar folds into a compact icons-only pill. Set by the owner of the tabs.
     */
    var compact: ((Boolean) -> Unit)? = null

    /** The bar's height at full size (lists keep that much room, see padForFloatingBar). */
    var fullHeight = 0
        set(value) {
            field = value
            if (heightState.intValue != value) heightState.intValue = value
            if (room.setFull(value)) publishSettled()
        }

    /** [fullHeight] as Compose state: written by the bar's host on layout. */
    val heightState = androidx.compose.runtime.mutableIntStateOf(0)

    private val room = FloatingBarRoom()

    /**
     * The bar's height as it SETTLED (W4-NAVBAR): [fullHeight] minus the settle's drop (the bar
     * passes 0 in every mode, so the full room). Changes in one step, never per animation frame
     * (rememberShellBarPadding, padForFloatingBar).
     */
    val settledHeight: Int get() = room.settled

    /** [settledHeight] as Compose state (rememberShellBarPadding). */
    val settledHeightState = androidx.compose.runtime.mutableIntStateOf(0)

    private val settledListeners = ArrayList<() -> Unit>()

    /**
     * Room taken ABOVE the bar by what rides on it (W6-DLVISIBLE: the download pill while it has
     * something to say, its height and gap, also while it steps aside for a moment), px. Lists keep it on top of the bar's own room ([padForFloatingBar],
     * rememberShellBarPadding), so their last row stays reachable. Changes in one step (the pill
     * coming or going), never per frame; 0 for every other caller.
     */
    var extraRoom = 0
        set(value) {
            val v = value.coerceAtLeast(0)
            if (field == v) return
            field = v
            if (extraRoomState.intValue != v) extraRoomState.intValue = v
            for (l in settledListeners.toList()) l()
        }

    /** [extraRoom] as Compose state (rememberShellBarPadding). */
    val extraRoomState = androidx.compose.runtime.mutableIntStateOf(0)

    /** padForFloatingBar: re-pad when the bar settles (a settle lays nothing out by itself). */
    fun addSettledListener(l: () -> Unit) {
        if (l !in settledListeners) settledListeners += l
    }

    fun removeSettledListener(l: () -> Unit) {
        settledListeners -= l
    }

    /**
     * The bar's own animation finished (LumoraNavigationBar): [compact] = shrunk / collapsed, its
     * visible top [dropPx] under the host's top. Lists re-pad once, now.
     */
    fun settle(compact: Boolean, dropPx: Int = 0) {
        if (room.settle(compact, dropPx)) publishSettled()
    }

    private fun publishSettled() {
        val v = room.settled
        if (settledHeightState.intValue != v) settledHeightState.intValue = v
        for (l in settledListeners.toList()) l()
    }

    /** Shrunk to icons (or shrinking): its height is not the one to make room for. */
    var compacted = false
        private set

    /**
     * The setting, cached and kept current by its listener (W5-NAVPILL: read on every scroll start /
     * stop, never a prefs lookup per call). Held in this field: SharedPreferences keeps only weak
     * references to its listeners.
     */
    private val modeSetting = FloatingBarModeSetting(
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(bar.context),
    )

    /** The "Navigation bar on scroll" setting now: [MODE_HIDE], [MODE_SHRINK] or [MODE_COLLAPSE]. */
    val mode: String
        get() = modeSetting.mode

    /**
     * True when the bar stays on screen while scrolling (shrunk to icons, or collapsed to one pill)
     * instead of sliding away. The profile FAB shrinks or comes down with it ([fold]); the top strip tucks away up in
     * every mode (ShellTopStrip.setScrollHidden, round 4 critics).
     */
    val shrinkMode: Boolean
        get() = compact != null && !railed && isCompactMode(mode)

    /** "Collapse to one": the bar folds into a single pill (the current tab) at the start edge. */
    val collapseMode: Boolean
        get() = compact != null && !railed && mode == MODE_COLLAPSE

    /**
     * The shell shows the navigation rail (expanded width, LumoraNavigationBar): nothing there
     * shrinks or collapses, so the compact modes behave as "Hide" (round 2 critics: on the rail the
     * strip stayed in place in Collapse mode while the page scrolled under it, the avatar sitting on
     * the hero's peek card; in Hide mode it tucks away with the page). The rail itself never moves.
     */
    var railed = false

    private val showAgain = Runnable { show() }

    fun attach(list: androidx.recyclerview.widget.RecyclerView) {
        list.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: androidx.recyclerview.widget.RecyclerView, dx: Int, dy: Int) {
                if (!rv.isShown) return
                // Back at the top: always reachable (also after a jump, which reports dy == 0).
                // Down tucks the bars away, up brings them straight back (no waiting for the fling
                // to end); a change of direction starts the distance count over.
                onScrolled(dy, atTop = !rv.canScrollVertically(-1))
            }

            override fun onScrollStateChanged(rv: androidx.recyclerview.widget.RecyclerView, newState: Int) {
                // Scrolling stopped: bring them back shortly after (shrunk too: back to full size).
                if (newState == androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE) onScrollStopped()
            }
        })
    }

    /** Notices sitting on the bar right now (Hud): while any is up the bar stays where it is. */
    private var holds = 0

    /** A notice anchors to the bar (Hud): scrolling no longer tucks it away until [release]. */
    fun hold() {
        holds++
    }

    /** That notice has gone. */
    fun release() {
        if (holds > 0) holds--
    }

    /**
     * Before a notice anchors to the bar (Hud, docs/DESIGN_CINEMATIC.md 15.I): a bar slid away comes
     * back ([show]). Returns how long until it is in place, in ms (0: it is). Shrunk to icons it stays
     * small: it is on screen, and the notice sits on the small bar.
     */
    fun bringBack(): Long {
        if (hidden && !compacted) show()
        return if (bar.translationY != 0f) SHOW_MS else 0L
    }

    fun hide() {
        bar.removeCallbacks(showAgain)
        if (hidden || holds > 0) return
        hidden = true
        onHiddenChanged?.invoke(true)
        if (shrinkMode) {
            compacted = true
            compact?.invoke(true)
            return
        }
        val lp = bar.layoutParams as? android.view.ViewGroup.MarginLayoutParams
        val distance = bar.height + (lp?.bottomMargin ?: 0) + HIDE_PAST_DP * bar.resources.displayMetrics.density
        bar.animate().translationY(distance).setDuration(HIDE_MS)
            .setInterpolator(com.fahadali.lumora.ui.common.Motion.ACCELERATE).start()
    }

    /**
     * A scroll step from a Compose page ([com.fahadali.lumora.ui.m3e.components.shellBarScroll]) or
     * any list: [dy] > 0 down, < 0 up; [atTop] = nothing left above (the bar is always there then,
     * also after a jump that reports dy == 0: r4 home_remote_bar_open).
     */
    fun onScrolled(dy: Int, atTop: Boolean) {
        if (atTop) {
            show()
            return
        }
        if (dy == 0) return
        if ((dy > 0) != (travelled > 0)) travelled = 0f
        travelled += dy
        if (travelled > slop) hide() else if (travelled < -slop) show()
    }

    /** The scroll stopped: a bar tucked away (or shrunk) comes back shortly after. */
    fun onScrollStopped() {
        bar.removeCallbacks(showAgain)
        if (hidden) bar.postDelayed(showAgain, SHOW_DELAY_MS)
    }

    fun show() {
        travelled = 0f
        if (!hidden) return
        hidden = false
        onHiddenChanged?.invoke(false)
        compacted = false
        compact?.invoke(false)
        bar.animate().translationY(0f).setDuration(SHOW_MS)
            .setInterpolator(android.view.animation.PathInterpolator(0f, 0f, 0.2f, 1f)).start()
    }

    companion object {
        private const val SHOW_DELAY_MS = 300L

        /** The slide back up (docs/DESIGN_CINEMATIC.md 15.H: away in 240ms, back in 280ms). */
        /** Hidden: this far past the screen's edge (dp), so none of its shadow is left on it. */
        const val HIDE_PAST_DP = 16

        const val HIDE_MS = 240L
        const val SHOW_MS = 280L
        const val KEY_SCROLL_MODE = "tab_bar_scroll"
        const val MODE_HIDE = "hide"
        const val MODE_SHRINK = "shrink"

        /** W4-NAVBAR: the bar collapses into one pill (the current tab) at the start edge. */
        const val MODE_COLLAPSE = "collapse"

        /** The setting's stored value as a mode (unknown or missing: [MODE_HIDE], the default). */
        fun modeOf(raw: String?): String = when (raw) {
            MODE_SHRINK, MODE_COLLAPSE -> raw
            else -> MODE_HIDE
        }

        /** The bar stays on screen, smaller (shrink to icons, collapse to one). */
        fun isCompactMode(mode: String?): Boolean = modeOf(mode) != MODE_HIDE

        fun of(bar: View): FloatingBarHider =
            (bar.getTag(com.fahadali.lumora.R.id.floating_bar_hider) as? FloatingBarHider)
                ?: FloatingBarHider(bar).also { bar.setTag(com.fahadali.lumora.R.id.floating_bar_hider, it) }
    }
}
