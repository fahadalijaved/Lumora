package com.fahadali.lumora.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.main.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration
import kotlin.math.abs

/**
 * The bottom bar's "Navigation bar on scroll" modes (W4-NAVBAR) on Home, posters under the bar,
 * cover screen and unfolded, dark, under the Fold's bars ([fakeBars]):
 * - the labelled bar;
 * - "Shrink to icons" settled: ONE fill from the strip's top down, no band or fade above it (pixels
 *   just above the compact bar are the page's, not the bar's fill); and at the list's end, the last
 *   row just above the compact bar (the settled room);
 * - "Collapse to one" mid-spring (the paused clock stepped a few frames), settled (one pill at the
 *   start edge, content beside it), and expanded again by a tap on the pill. Settled, the pill is
 *   the lit tab (W5-NAVPILL): a WHITE filled icon and label on the bar's selected tone, no dark
 *   glyph, no glow smudge around the icon; the bar's tabs stay composed but no touch beside the
 *   pill reaches them and TalkBack doesn't see them. All from the page's top, after a scroll on
 *   past it with no finger (an accessibility scroll) that leaves no pull behind.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class NavBarModesScreenTest {

    @Test fun modesCover() = modes("cover")

    /** Unfolded (~890dp): the rail. Neither compact mode does anything there (as shrink always did). */
    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun modesUnfolded() = modes("unfolded")

    /** A medium window (600dp to 799dp): the Centered bar, which collapses too. */
    @Test @Config(qualifiers = MEDIUM)
    fun modesMedium() = modes("medium")

    private fun modes(size: String) {
        Screens.watchdog("navbar_modes_$size", 400)
        Screens.seedStremioProfile()
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(6000)
            // Down the page, so posters run under the bar.
            scenario.onActivity { a -> scrollPage(a, a.resources.displayMetrics.heightPixels * 1.3f) }
            Screens.settle(2500)
            scenario.onActivity { a -> FloatingBarHider.of(a.floatingBar).show() }
            Screens.settle(900)
            scenario.onActivity { a ->
                fakeBars(a)
                assertFalse("labelled", a.navigationBar.compact)
                Screens.captureNow(a, "navbar_labelled_${size}_dark")
            }

            var rail = false
            scenario.onActivity { a -> rail = a.resources.configuration.screenWidthDp >= com.fahadali.lumora.ui.lumen.DeskMetrics.RAIL_DP }
            if (rail) {
                // The rail (FloatingBarHider.railed): neither compact mode shrinks or collapses
                // anything there; both behave as "Hide" and the rail itself never moves.
                for (mode in listOf(FloatingBarHider.MODE_SHRINK, FloatingBarHider.MODE_COLLAPSE)) {
                    scenario.onActivity { a ->
                        fakeBars(a)
                        setMode(a, mode)
                        val h = FloatingBarHider.of(a.floatingBar)
                        assertTrue("rail: railed", h.railed)
                        assertFalse("rail: $mode is no compact mode", h.shrinkMode)
                        assertFalse("rail: $mode does not collapse", h.collapseMode)
                        h.hide()
                    }
                    Screens.settle(600)
                    scenario.onActivity { a ->
                        fakeBars(a)
                        assertFalse("rail: $mode, not compact", a.navigationBar.compact)
                        assertTrue("rail: no pill", pill(a) == null)
                        Screens.captureNow(a, "navbar_${mode}_rail_${size}_dark")
                        FloatingBarHider.of(a.floatingBar).show()
                    }
                    Screens.settle(600)
                }
                scenario.onActivity { a -> setMode(a, FloatingBarHider.MODE_HIDE) }
                return@use
            }

            // ── Shrink to icons ──
            scenario.onActivity { a ->
                setMode(a, FloatingBarHider.MODE_SHRINK)
                val h = FloatingBarHider.of(a.floatingBar)
                assertTrue("shrink is a compact mode", h.shrinkMode)
                assertFalse(h.collapseMode)
                h.hide()
            }
            // The shrink's fast effects spring is over in a few frames: that the room only moves on
            // the settle is FloatingBarHiderModeTest's (here: the settled value).
            Screens.settle(900)
            scenario.onActivity { a ->
                fakeBars(a)
                val h = FloatingBarHider.of(a.floatingBar)
                assertTrue("compact", a.navigationBar.compact)
                val wide = a.resources.configuration.screenWidthDp >= 600
                val drop = (16 * a.resources.displayMetrics.density).toInt()
                // The room stays the full bar's: it grows back on every scroll stop, and a list
                // parked at its end would not follow a room that grew back (review fix).
                assertEquals("settled shrunk: still the full bar's room", h.fullHeight, h.settledHeight)
                val bmp = draw(a)
                save(bmp, "navbar_shrink_settled_${size}_dark")
                if (!wide) noBandAbove(a, bmp, drop)
                bmp.recycle()
            }
            // At the list's end: the last row above the bar (the full bar's room).
            repeat(8) {
                scenario.onActivity { a -> scrollPage(a, a.resources.displayMetrics.heightPixels * 3f) }
                Screens.settle(600)
            }
            scenario.onActivity { a -> FloatingBarHider.of(a.floatingBar).hide() }
            Screens.settle(1200)
            scenario.onActivity { a ->
                fakeBars(a)
                assertTrue("still compact at the end", a.navigationBar.compact)
                Screens.captureNow(a, "navbar_shrink_list_end_${size}_dark")
            }
            scenario.onActivity { a -> FloatingBarHider.of(a.floatingBar).show() }
            Screens.settle(900)
            scenario.onActivity { a ->
                val h = FloatingBarHider.of(a.floatingBar)
                assertEquals("expanded: the full bar's room again", h.fullHeight, h.settledHeight)
            }

            // ── Collapse to one ──
            scenario.onActivity { a -> scrollPage(a, -a.resources.displayMetrics.heightPixels * 2.5f) }
            Screens.settle(1500)
            // At the top for sure, then a scroll on past it with no finger on the page (as TalkBack's
            // "scroll backward" makes; ScrollBy goes through nested scroll as UserInput and never
            // flings). It never starts a pull that nothing lets go of (round 2 critics: the pull's
            // indicator stuck on the wordmark's line, the hero's card ~105px taller, and the page
            // held on the last row card's palette through every collapse render). HomeScreen's
            // FingerOnlyPull.
            scenario.onActivity { a -> scrollTop(a) }
            Screens.settle(600)
            scenario.onActivity { a -> scrollPage(a, -a.resources.displayMetrics.heightPixels.toFloat()) }
            Screens.settle(1500)
            scenario.onActivity { a ->
                assertEquals("at the page's top", 0f, scrollValue(a), 0.5f)
                val pulls = pullIndicators(a)
                assertTrue("an overshoot with no finger leaves no pull under the strip: $pulls", pulls.isEmpty())
            }
            // Robolectric runs with animator scale 0 (the bar snaps then, as with animations off on a
            // phone): the real scale for the spring.
            android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f)
            scenario.onActivity { a ->
                android.provider.Settings.Global.putFloat(a.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            }
            scenario.onActivity { a ->
                fakeBars(a)
                setMode(a, FloatingBarHider.MODE_COLLAPSE)
                val h = FloatingBarHider.of(a.floatingBar)
                assertTrue("collapse counts as shrink (strip, profile)", h.shrinkMode)
                assertTrue(h.collapseMode)
                h.hide()
            }
            // Mid-spring: the paused clock stepped frame by frame until the container is part way.
            var mid = false
            for (frame in 0 until 40) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                var k = 0f
                scenario.onActivity { a -> k = a.navigationBar.foldProgress }
                if (k in 0.3f..0.85f) {
                    System.err.println("NavBarModesScreenTest: mid-spring at frame $frame, progress $k")
                    scenario.onActivity { a -> Screens.captureNow(a, "navbar_collapse_mid_${size}_dark") }
                    mid = true
                    break
                }
            }
            scenario.onActivity { a ->
                System.err.println("NavBarModesScreenTest: snapped=${a.navigationBar.snapped} animators=${android.animation.ValueAnimator.areAnimatorsEnabled()} progress=${a.navigationBar.foldProgress}")
            }
            if (!mid) scenario.onActivity { a -> Screens.captureNow(a, "navbar_collapse_mid_${size}_dark") }
            // The spring's overshoot: past 1 on the way in.
            var peak = 0f
            for (frame in 0 until 60) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                scenario.onActivity { a -> peak = maxOf(peak, a.navigationBar.foldProgress) }
            }
            System.err.println("NavBarModesScreenTest: collapse spring peak $peak")
            assertTrue("caught the spring mid-way", mid)
            Screens.settle(1500)
            scenario.onActivity { a ->
                fakeBars(a)
                assertTrue("collapsed", a.navigationBar.collapsed)
                val pill = pill(a)
                assertNotNull("the pill, '<Tab>, expand navigation'", pill)
                val b = pill!!.boundsInWindow
                val w = a.window.decorView.width
                assertTrue("the pill at the start edge: $b", b.left < w * 0.1f)
                assertTrue("a single pill, content beside it: $b of $w", b.width < w * 0.6f)
                assertTrue("only the pill: no hidden tab of the bar reaches TalkBack (${tabs(a)})", tabs(a).isEmpty())
                Screens.captureNow(a, "navbar_collapse_settled_${size}_dark")
                val bmp = draw(a)
                litPill(a, bmp, b)
                bmp.recycle()
                // Touches: the pill takes one on it; beside it nothing of the bar does (the hidden
                // tabs are composed, but their layer's outline is empty), so the page under it gets it.
                val bar = a.floatingBar
                val loc = IntArray(2)
                bar.getLocationInWindow(loc)
                assertTrue("a touch on the pill is the pill's", touchTaken(bar, b.center.x - loc[0], b.center.y - loc[1], cancel = true))
                for (share in listOf(0.5f, 0.75f, 0.95f)) {
                    val x = bar.width * share
                    val y = b.center.y - loc[1]
                    assertFalse("beside the pill (${(share * 100).toInt()}% across): no hidden tab takes the touch", touchTaken(bar, x, y, cancel = false))
                }
                assertTrue("still collapsed", a.navigationBar.collapsed)
                assertEquals("still Home", R.id.nav_home, a.navigationBar.selected)
            }
            // A tap on the pill: back to the full bar (no scroll, no reselect).
            scenario.onActivity { a ->
                pill(a)?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
            }
            Screens.settle(160)
            scenario.onActivity { a -> Screens.captureNow(a, "navbar_collapse_expanding_${size}_dark") }
            Screens.settle(1500)
            scenario.onActivity { a ->
                fakeBars(a)
                assertFalse("expanded again", a.navigationBar.compact)
                assertEquals("Home still lit", R.id.nav_home, a.navigationBar.selected)
                assertTrue("the tabs are back", tabs(a).isNotEmpty())
                Screens.captureNow(a, "navbar_expanded_again_${size}_dark")
                setMode(a, FloatingBarHider.MODE_HIDE)
            }
        }
    }

    private fun setMode(a: MainActivity, mode: String) {
        PreferenceManager.getDefaultSharedPreferences(a).edit().putString(FloatingBarHider.KEY_SCROLL_MODE, mode).commit()
    }

    /**
     * Shrunk: the rows just above the compact bar are the page's (posters, the field), not a band of
     * the bar's fill (the old 12dp solid band + 20dp fade).
     */
    private fun noBandAbove(a: MainActivity, bmp: Bitmap, drop: Int) {
        val loc = IntArray(2)
        a.floatingBar.getLocationInWindow(loc)
        val top = loc[1] + a.floatingBar.translationY.toInt() + drop
        val d = a.resources.displayMetrics.density
        // The bar's own fill: just inside its top edge, in the middle of it (above the icons).
        val fill = bmp.getPixel(bmp.width / 2, (top + 3 * d).toInt().coerceAtMost(bmp.height - 1))
        for (above in listOf(3, 8, 16)) {
            val y = (top - above * d).toInt()
            var same = 0
            for (x in 0 until bmp.width) if (close(bmp.getPixel(x, y), fill)) same++
            val share = same.toFloat() / bmp.width
            System.err.println("NavBarModesScreenTest: ${above}dp above the compact bar, ${(share * 100).toInt()}% fill-coloured")
            assertTrue("${above}dp above the compact bar is the page, not a band of fill (${(share * 100).toInt()}%)", share < 0.9f)
        }
    }

    /**
     * The settled pill (W5-NAVPILL, the owner: "the tint on it is weird"): its icon is white (no
     * dark glyph: the old Icon outside the bar fell back to LocalContentColor's black) and sits on
     * the pill's own flat tone (no glow oval's smudge beside it).
     */
    private fun litPill(a: MainActivity, bmp: Bitmap, b: androidx.compose.ui.geometry.Rect) {
        val d = a.resources.displayMetrics.density
        val cy = b.center.y.toInt()
        // The pill's tone, inside it near its start (before the icon).
        val tone = bmp.getPixel((b.left + 6 * d).toInt(), cy)
        val toneLum = lum(tone)
        // The icon's 24dp box: 16dp in from the pill's start, centred on its height.
        val x0 = (b.left + 16 * d).toInt()
        val x1 = (b.left + 40 * d).toInt()
        val y0 = (cy - 12 * d).toInt()
        val y1 = (cy + 12 * d).toInt()
        var white = 0
        var dark = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            val c = bmp.getPixel(x, y)
            if (((c shr 16) and 0xFF) > 225 && ((c shr 8) and 0xFF) > 225 && (c and 0xFF) > 225) white++
            if (lum(c) < toneLum - 0.04) dark++
        }
        System.err.println("NavBarModesScreenTest: pill tone #${Integer.toHexString(tone)}, icon white px $white, darker px $dark")
        assertTrue("the pill's icon is white ($white px)", white > (24 * d) * (24 * d) * 0.15f)
        assertTrue("no dark glyph on the pill ($dark px darker than its tone)", dark == 0)
        // The glow oval reached ~20dp either side of the icon's centre: beside the icon is the tone.
        for (dx in listOf(10f, 13f)) {
            val c = bmp.getPixel((b.left + dx * d).toInt(), cy)
            assertTrue("no smudge beside the icon (${dx}dp in: #${Integer.toHexString(c)} vs #${Integer.toHexString(tone)})", close(c, tone, 4))
        }
        val gap = bmp.getPixel((b.left + 43 * d).toInt(), (cy - 10 * d).toInt())
        assertTrue("no smudge between the icon and the label (#${Integer.toHexString(gap)})", close(gap, tone, 4))
    }

    private fun lum(c: Int): Double = com.fahadali.lumora.ui.common.ShellInk.luminance(c)

    /** A finger down at ([x], [y]) in [bar]'s px: true when something in the bar took it. Then cancel / up. */
    private fun touchTaken(bar: View, x: Float, y: Float, cancel: Boolean): Boolean {
        val t = android.os.SystemClock.uptimeMillis()
        val took = bar.dispatchTouchEvent(finger(t, t, android.view.MotionEvent.ACTION_DOWN, x, y))
        bar.dispatchTouchEvent(finger(t, t + 40, if (cancel) android.view.MotionEvent.ACTION_CANCEL else android.view.MotionEvent.ACTION_UP, x, y))
        shadowOf(Looper.getMainLooper()).idle()
        return took
    }

    private fun finger(down: Long, at: Long, action: Int, x: Float, y: Float): android.view.MotionEvent {
        val props = android.view.MotionEvent.PointerProperties().apply {
            id = 0
            toolType = android.view.MotionEvent.TOOL_TYPE_FINGER
        }
        val coords = android.view.MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            pressure = 1f
            size = 1f
        }
        return android.view.MotionEvent.obtain(
            down, at, action, 1, arrayOf(props), arrayOf(coords), 0, 0, 1f, 1f, 0, 0,
            android.view.InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
    }

    private fun close(c1: Int, c2: Int, tol: Int): Boolean =
        abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF)) <= tol &&
            abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF)) <= tol &&
            abs((c1 and 0xFF) - (c2 and 0xFF)) <= tol

    private fun close(c1: Int, c2: Int): Boolean =
        abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF)) <= 3 &&
            abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF)) <= 3 &&
            abs((c1 and 0xFF) - (c2 and 0xFF)) <= 3

    private fun draw(a: MainActivity): Bitmap {
        val v = a.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        return bmp
    }

    private fun save(bmp: Bitmap, name: String) {
        File(Screens.out).mkdirs()
        File(Screens.out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Home's list scrolled by [dy] px (its semantics, as HomeScreenTest). */
    private fun scrollPage(a: MainActivity, dy: Float) {
        homeList(a)?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, dy)
    }

    /** Home's list back to its first item (ScrollToIndex: the state's own scroll, no nested scroll). */
    private fun scrollTop(a: MainActivity) {
        homeList(a)?.config?.getOrNull(SemanticsActions.ScrollToIndex)?.action?.invoke(0)
    }

    /** How far down Home's list is, px (0 at its top). */
    private fun scrollValue(a: MainActivity): Float =
        homeList(a)?.config?.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.value?.invoke() ?: -1f

    private fun homeList(a: MainActivity): SemanticsNode? = nodes(a.window.decorView, merged = false)
        .firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == LIST_TAG && it.boundsInWindow.width > 0f }

    /**
     * A progress indicator in the top band of the page (the strip's line and the hero's header): only
     * the pull's ContainedLoadingIndicator is ever there (HomePullIndicator, composed only while a
     * pull or a refresh is on).
     */
    private fun pullIndicators(a: MainActivity): List<androidx.compose.ui.geometry.Rect> {
        val band = 160 * a.resources.displayMetrics.density
        return nodes(a.window.decorView, merged = false)
            .filter { it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null }
            .map { it.boundsInWindow }
            .filter { it.width > 0f && it.center.y < band }
    }

    /** The collapsed bar's pill (its TalkBack text ends with "expand navigation"). */
    private fun pill(a: MainActivity): SemanticsNode? {
        val want = a.getString(R.string.nav_collapsed_pill, a.getString(R.string.nav_home))
        return nodes(a.floatingBar, merged = true).firstOrNull { n ->
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == want }
        }
    }

    /** The bar's tabs as composed (selectable items). */
    private fun tabs(a: MainActivity): List<SemanticsNode> =
        nodes(a.floatingBar, merged = true).filter { it.config.getOrNull(SemanticsProperties.Selected) != null }

    private fun nodes(root: View, merged: Boolean): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = merged)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private companion object {
        /** HomeScreen's list tag (ui.home.LIST_TAG). */
        const val LIST_TAG = "home_list"

        /** A medium-width window (the Centered bar, not the rail). */
        const val MEDIUM = "w720dp-h1000dp-port-night-450dpi"
    }
}
