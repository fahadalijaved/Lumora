package com.fahadali.lumora.ui.common

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding

/**
 * Edge to edge for the main shell (W2-SHELL: no SESL toolbar any more). Content scrolls under
 * the status bar and the gesture bar. The status bar gets the M3 protection ([TopProtectionView],
 * every page's one top treatment: a soft fade in the page's deep colour at rest, all that a page
 * which never reports content under the top gets over its scrolled rows; with content reported
 * under the top the status bar filled plus a short fade, or, under a strip with buttons, the page
 * colour behind the strip's line fading out just under its band (a gradient, never a solid band);
 * a dark scrim over art); the gesture bar a plain fade in the same colour ([FrostedEdgeView], no
 * page capture), only when there is a gesture bar.
 *
 * ONE insets listener, on the activity's content frame: it pads the page host ([pageHost]: left /
 * right cutouts unless [fullBleed], the keyboard), and hands the bars' sizes to whoever listens
 * ([onTopInset] / [onBottomInset]: the top strip, the bottom bar's Compose state). Children still
 * receive the insets; no listener is set on a ComposeView.
 *
 * The two protections are added to [shellRoot] right above the page host, under the shell's own
 * strip and bar.
 */
class EdgeToEdge private constructor(
    private val activity: Activity,
    private val shellRoot: ViewGroup,
    private val pageHost: View,
    private val frostedEdges: Boolean,
) {
    /** Navigation (gesture) bar height; lists pad by this so the last row clears it. */
    var bottomInset = 0
        private set
    private val listeners = mutableListOf<(Int) -> Unit>()
    private val topListeners = mutableListOf<(Int) -> Unit>()
    var topInset = 0
        private set

    /** Status-bar height (the top strip sits under it; Home's hero leaves room for it). */
    fun onTopInset(listener: (Int) -> Unit) {
        topListeners += listener
        listener(topInset)
    }

    fun onBottomInset(listener: (Int) -> Unit) {
        listeners += listener
        listener(bottomInset)
    }

    /**
     * Hero pages: no left/right inset padding at all, so artwork runs under a side cutout /
     * landscape nav area to the physical screen edge. Text in the hero keeps its own margins.
     */
    var fullBleed = false
        set(value) {
            if (field == value) return
            field = value
            ViewCompat.requestApplyInsets(activity.findViewById(android.R.id.content))
        }

    /**
     * Hero pages (Home / Movies / Series / Library / Search) and pages that draw their own title:
     * edge to edge horizontally ([fullBleed]). A page that isn't one drops Home's over-art scrim.
     * (There is no collapsing header to hide any more: W2-SHELL.)
     */
    fun setHeroMode(hero: Boolean) {
        if (!hero) setOverArt(false)
        fullBleed = hero
    }

    private lateinit var top: TopProtectionView
    private lateinit var bottom: FrostedEdgeView

    /** The last insets the listener saw: the bottom protection's visibility is re-decided from them. */
    private var navPx = 0
    private var imePx = 0

    /**
     * The shell has a bottom bar (false: the navigation rail on an expanded screen). The gesture
     * bar's protection only seats that bar: with the rail there is no bar, and its solid strip and
     * fade only darkened the last row (round 1 critics: "Top 10 series" muddy at the bottom edge).
     */
    var bottomBarShown = true
        set(value) {
            if (field == value) return
            field = value
            if (::bottom.isInitialized) applyBottom()
        }

    /** The bottom bar slid away ([away]): only the gesture bar is left to cover, so its cover sinks to it. */
    fun setBarAway(away: Boolean) {
        if (!::bottom.isInitialized) return
        val to = if (away) NavMetrics.GAP_DP * bottom.resources.displayMetrics.density else 0f
        bottom.animate().translationY(to).setDuration(FloatingBarHider.SHOW_MS).start()
    }

    private fun applyBottom() {
        // No gesture bar (or the keyboard up): nothing at the bottom. With a 0 inset it was only
        // its 28dp tail over the last row, which read as an opaque nav bar (round 4).
        val on = imePx == 0 && frostedEdges && navPx > 0 && bottomBarShown
        val vis = if (on) View.VISIBLE else View.GONE
        if (bottom.visibility != vis) bottom.visibility = vis
    }

    private fun install() {
        val window = activity.window
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        val light = (activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_NO
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }

        val content = activity.findViewById<FrameLayout>(android.R.id.content)
        val edgeVisibility = if (frostedEdges) View.VISIBLE else View.GONE
        val density = activity.resources.displayMetrics.density
        val fade = (FADE_DP * density).toInt()
        val foot = (NavMetrics.GAP_DP * density).toInt()
        val reach = (TopScrim.MAX_EXTENT_DP * density).toInt()
        // Right above the page host: under the shell's strip and bar (added after it in the layout).
        val at = shellRoot.indexOfChild(pageHost).let { if (it < 0) shellRoot.childCount else it + 1 }
        top = TopProtectionView(activity).also {
            shellRoot.addView(it, at, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, reach, Gravity.TOP))
            it.visibility = edgeVisibility
            it.restEndPx = restFadeEndPx
        }
        bottom = FrostedEdgeView(activity).also {
            shellRoot.addView(it, at + 1, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.BOTTOM))
            // Shown once the insets say there is a gesture bar to cover.
            it.visibility = View.GONE
        }

        // Listener on the content frame: we read the insets, children still receive them.
        ViewCompat.setOnApplyWindowInsetsListener(content) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val side = if (fullBleed) 0 else 1
            pageHost.updatePadding(left = bars.left * side, top = 0, right = bars.right * side, bottom = ime)
            top.statusPx = bars.top
            if (top.layoutParams.height != bars.top + reach) top.updateLayoutParams { height = bars.top + reach }
            // Solid to the floating bar's foot, clear again behind the bar: nothing peeks out under it.
            bottom.updateLayoutParams { height = bars.bottom + foot + fade }
            bottom.solidPx = bars.bottom + foot
            navPx = bars.bottom
            imePx = ime
            applyBottom()
            if (bars.top != topInset) {
                topInset = bars.top
                topListeners.forEach { it(topInset) }
            }
            if (bars.bottom != bottomInset) {
                bottomInset = bars.bottom
                listeners.forEach { it(bottomInset) }
            }
            insets
        }
        ViewCompat.requestApplyInsets(content)
    }

    private var overArt = false

    /**
     * Hero artwork behind the status bar: a light dark scrim under the white icons instead of the
     * page colour (cross-faded), back to the page's protection once the picture has scrolled away.
     */
    fun setOverArt(on: Boolean) {
        if (on == overArt || !::top.isInitialized) return
        overArt = on
        top.setOverArt(on)
        val window = activity.window
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars =
            !on && (activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_NO
    }

    /** The desk's stage used to say so; the desk is gone (W2-SHELL). Kept for its last callers. */
    @Suppress("UNUSED_PARAMETER")
    fun setStageOverArt(on: Boolean) = Unit

    /**
     * Full-screen things of our own over the page (the source chooser, "Who's watching?", the
     * loading curtain). Dark only: the status-bar icons stay light, so there is nothing to switch;
     * kept for their callers.
     */
    fun pushOverlay() = Unit

    fun popOverlay() = Unit

    /** A page-coloured row starts right under the band (Discover's / Channels' filters). */
    private var rowBelow = false
    private var bandBottom = 0
    private var bandProgress = 0f

    /**
     * Non-zero: a page-coloured sticky row continues the band right under it. The band then stops
     * at its bottom, where the row begins, instead of fading over the row's chips.
     */
    var bandLineOffsetPx: Int = 0
        set(value) {
            val v = value.coerceAtLeast(0)
            if (field == v) return
            field = v
            rowBelow = v > 0
            applyTopBand()
        }

    /**
     * Content under the top: [bottomPx] = where the strip's band ends (the status bar's bottom while
     * the strip is empty or tucked away), [progress] = how far the content is in (a soft gradient
     * with a short tail: never a solid band).
     */
    fun setTopBand(bottomPx: Int, progress: Float) {
        bandBottom = bottomPx
        bandProgress = progress.coerceIn(0f, 1f)
        applyTopBand()
    }

    /**
     * Non-zero: the page on screen draws its own title on the strip's line, its top at rest at this
     * window y (MainActivity.onOwnTitle: Live TV). The resting fade ends above it instead of running
     * [TopScrim.FADE_DP] past the status bar over the title. 0: the full resting fade.
     */
    var restFadeEndPx: Int = 0
        set(value) {
            val v = value.coerceAtLeast(0)
            if (field == v) return
            field = v
            if (::top.isInitialized) top.restEndPx = v
        }

    /** The band now (0..1), for ShellScreenTest. */
    val topBandProgress: Float get() = bandProgress

    /** Where the page's top protection reaches clear now (window px; 0 before install), for ProfileFabScreenTest. */
    internal val topFadeEndPx: Float get() = if (::top.isInitialized) top.fadeEndPx else 0f

    /** Where its solid part ends and the fade starts (window px; 0 at rest), for ProfileFabScreenTest. */
    internal val topFadeStartPx: Float get() = if (::top.isInitialized) top.fadeStartPx else 0f

    private fun applyTopBand() {
        if (!::top.isInitialized) return
        top.setBand(bandBottom, bandProgress, rowBelow)
    }

    /** Kept for callers that asked the frost to re-sample (it no longer captures anything). */
    fun refresh() = Unit

    companion object {
        /** How far the gesture bar's fade runs in past the bar itself. */
        private const val FADE_DP = 28f

        /**
         * [shellRoot]: the activity's shell root (the protections go in it, right above
         * [pageHost], the sections' container, which is padded for cutouts and the keyboard).
         */
        fun install(activity: Activity, shellRoot: ViewGroup, pageHost: View, frostedEdges: Boolean = true): EdgeToEdge =
            EdgeToEdge(activity, shellRoot, pageHost, frostedEdges).also { it.install() }
    }
}

/** Bottom padding = gesture bar + [extraDp], keeping clipToPadding=false so rows scroll under it. */
fun View.padForNavBar(edge: EdgeToEdge, extraDp: Int = 8) {
    val extra = (extraDp * resources.displayMetrics.density).toInt()
    if (this is ViewGroup) clipToPadding = false
    edge.onBottomInset { inset -> updatePadding(bottom = inset + extra) }
}
