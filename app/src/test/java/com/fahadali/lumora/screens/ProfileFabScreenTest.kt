package com.fahadali.lumora.screens

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.ChipEditor
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.main.ShellProfilePlacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Settings › Appearance › Profile button (W4-PROFILE), IPTV, cover and unfolded:
 * - Bottom on Home: the FAB above the bar, no avatar on the strip; its menu open (the strip's items
 *   for the page plus the profile); Live TV's menu (guide, link, multi-view); Search (no FAB);
 *   a notice sits above the FAB; a fold with the menu open (no crash, one FAB, nothing left over).
 * - Bottom, Home a screen down with the bars back (W5-TOPFADE): the strip is empty, so the top is
 *   only the status bar filled in plus a short fade, no band, the first row header at full ink.
 * - Top: unchanged (no FAB, the strip's avatar).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class ProfileFabScreenTest {

    /** Screens.settle leaves the Choreographer paused for the next test in the JVM: start free-running. */
    @org.junit.Before fun freeFrames() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
    }

    @Test fun bottomCover() = bottom("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun bottomUnfolded() = bottom("unfolded")

    @Test fun topCover() = top("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun topUnfolded() = top("unfolded")

    /**
     * The button does what the bar does while scrolling, in every "Navigation bar while scrolling" mode, on the bar's own
     * animation; and its menu opens and closes as one thing (the owner's recording, 2026-12-22). Pictures mid-way too.
     */
    @Test fun goesWithTheBar() {
        Screens.watchdog("profile_fab_follow", 600)
        Screens.seedStremioProfile()
        val prefs = Screens.app().settings.prefs
        prefs.edit().putString(ShellProfilePlacement.KEY, ShellProfilePlacement.BOTTOM).commit()
        withMain { a, _ ->
            Screens.settle(6000)
            // Robolectric's animator scale is 0 (everything snaps): the real one, to see the way there.
            android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f)
            android.provider.Settings.Global.putFloat(a.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            fakeBars(a)
            scrollPage(a, a.resources.displayMetrics.heightPixels * 0.7f)
            frames(a, 2500)
            fakeBars(a)
            frames(a, 600)
            val fab = a.profileFab
            val hider = com.fahadali.lumora.ui.common.FloatingBarHider.of(a.floatingBar)
            hider.show()
            frames(a, 900)
            val d = a.resources.displayMetrics.density
            val h = a.window.decorView.height
            val barTop = IntArray(2).also { a.floatingBar.getLocationInWindow(it) }[1]
            val rest = android.graphics.Rect(fab.ui.bounds)
            assertEquals("over the full bar", barTop - 16 * d, rest.bottom.toFloat(), 3f)
            for (mode in listOf("shrink", "collapse", "hide")) {
                prefs.edit().putString(com.fahadali.lumora.ui.common.FloatingBarHider.KEY_SCROLL_MODE, mode).commit()
                hider.hide()
                frames(a, 100)
                Screens.captureNow(a, "profile_fab_${mode}_mid_cover_dark")
                frames(a, 1500)
                val b = android.graphics.Rect(fab.ui.bounds)
                System.err.println("ProfileFabScreenTest: $mode: fab $b (rest $rest) bar top $barTop fold ${a.navigationBar.foldProgress}")
                Screens.captureNow(a, "profile_fab_${mode}_cover_dark")
                when (mode) {
                    "shrink" -> {
                        assertEquals("small", 40 * d, b.width().toFloat(), 3f)
                        assertEquals("over the shrunk bar", barTop + 4 * d, b.bottom.toFloat(), 3f)
                        assertEquals("in its corner", rest.right.toFloat(), b.right.toFloat(), 2f)
                    }
                    "collapse" -> {
                        assertEquals("on the pill's line", barTop + 64 * d, b.bottom.toFloat(), 3f)
                        assertEquals("as it was", rest.width().toFloat(), b.width().toFloat(), 2f)
                    }
                    else -> {
                        assertTrue("away with the bar ($b)", b.isEmpty || b.top >= h - 1)
                        assertNull("no landing for the profile's flight", fab.profileBounds())
                    }
                }
                hider.show()
                frames(a, 1500)
                assertEquals("$mode: back where it was", rest.bottom.toFloat(), fab.ui.bounds.bottom.toFloat(), 2f)
                assertEquals("$mode: and as big", rest.width().toFloat(), fab.ui.bounds.width().toFloat(), 2f)
            }
            // The menu over a compact bar brings the bar back and holds it.
            prefs.edit().putString(com.fahadali.lumora.ui.common.FloatingBarHider.KEY_SCROLL_MODE, "shrink").commit()
            hider.hide()
            frames(a, 900)
            fab.open()
            for (step in 1..4) {
                frames(a, 64)
                Screens.captureNow(a, "profile_fab_menu_in_${step}_cover_dark")
            }
            frames(a, 1200)
            assertTrue(fab.isOpen)
            assertFalse("the full bar under the menu", hider.compacted)
            hider.hide()
            assertFalse("held while the menu is open", hider.compacted)
            Screens.captureNow(a, "profile_fab_menu_open_cover_dark")
            fab.close()
            for (step in 1..4) {
                frames(a, 32)
                Screens.captureNow(a, "profile_fab_menu_out_${step}_cover_dark")
            }
            frames(a, 900)
            hider.hide()
            assertTrue("free again", hider.compacted)
            hider.show()
            frames(a, 600)
        }
    }

    private fun bottom(size: String) {
        Screens.watchdog("profile_fab_$size", 500)
        Screens.seedIptvPlaylist()
        Screens.app().settings.prefs.edit().putString(ShellProfilePlacement.KEY, ShellProfilePlacement.BOTTOM).commit()
        withMain { a, fold ->
            Screens.settle(3000)
            fakeBars(a)
            // The bar's height (FloatingBarHider.heightState) changes with the faked insets: one
            // more frame places the FAB over it.
            frames(a, 600)
            val fab = a.profileFab
            assertTrue("the FAB is on Home", fab.isShown)
            assertNull("no avatar on the strip", a.topStrip.model.profile)
            assertTrue("no actions on the strip", a.topStrip.model.actions.isEmpty())
            assertNotNull("the FAB's bounds (the flight's landing)", fab.profileBounds())
            val bar = a.floatingBar
            val barTop = IntArray(2).also { bar.getLocationInWindow(it) }[1]
            System.err.println("ProfileFabScreenTest: fab ${fab.profileBounds()} bar top $barTop height ${bar.height} ty ${bar.translationY} full ${com.fahadali.lumora.ui.common.FloatingBarHider.of(bar).fullHeight} state ${com.fahadali.lumora.ui.common.FloatingBarHider.of(bar).heightState.intValue} away ${fab.ui.away} hidden ${com.fahadali.lumora.ui.common.FloatingBarHider.of(bar).hidden}")
            assertTrue("the FAB sits above the bar", fab.profileBounds()!!.bottom <= barTop)
            Screens.captureWindows(a, "profile_fab_home_${size}_dark")

            // The menu: the strip's items for Home, then the profile.
            fab.open()
            frames(a, 160)
            Screens.captureWindows(a, "profile_fab_home_opening_${size}_dark")
            frames(a, 2500)
            assertTrue("open", fab.isOpen)
            dumpFab(a)
            assertEquals(a.topBar.value.actions.map { it.id } + R.id.action_profile, fab.itemIds)
            Screens.captureWindows(a, "profile_fab_home_open_${size}_dark")
            fab.close()
            frames(a, 1000)
            assertFalse("closed", fab.isOpen)

            // W5-TOPFADE: mid-scroll (about a screen down, the bars back as a small scroll up brings
            // them). The strip is empty (the profile is down here), so the top is only the status bar
            // filled in plus a short fade: no band, the first row header under it at full ink.
            scrolledHome(a, size)

            // Live TV: guide, link, multi-view, settings, the profile.
            a.select(R.id.nav_live)
            Screens.settle(2500)
            fakeBars(a)
            fab.open()
            frames(a, 1200)
            val ids = fab.itemIds
            assertTrue("Live TV's guide and link: $ids", ids.containsAll(listOf(R.id.action_guide, R.id.action_link, R.id.action_multiview)))
            assertEquals(a.topBar.value.actions.map { it.id } + R.id.action_profile, ids)
            Screens.captureWindows(a, "profile_fab_live_open_${size}_dark")

            // A tab change closes it.
            a.select(R.id.nav_home)
            frames(a, 2000)
            assertFalse("closed by the tab change", fab.isOpen)

            // A notice sits above the FAB. Checked and drawn while it is up: a notice lasts 4 s of REAL
            // time, and drawing every frame of the window (frames(), captureWindows' renders until
            // two agree) takes longer than that (round 2 critics: the render had no notice). As
            // DownloadPillScreenTest: a short settle for its slide in, the fake bars again (its
            // overlay attaching re-sends the window's own, empty, insets), then ONE draw.
            Hud.show(a, "Saved to My List")
            Screens.settle(300)
            fakeBars(a)
            assertEquals("the notice is up for the render", "Saved to My List", Hud.shownOn(a)?.toString())
            val notice = noticeBounds(a, "Saved to My List")
            val fabNow = fab.profileBounds()
            System.err.println("ProfileFabScreenTest: notice $notice fab $fabNow")
            assertNotNull("the notice on screen", notice)
            assertNotNull("the FAB on screen", fabNow)
            assertTrue("the notice sits above the FAB ($notice, FAB $fabNow)", notice!!.bottom <= fabNow!!.top + 1f)
            Screens.captureNow(a, "profile_fab_notice_${size}_dark")
            assertEquals("still up when drawn", "Saved to My List", Hud.shownOn(a)?.toString())
            Screens.settle(4500)

            // Long press: Top bar buttons, as the strip's avatar.
            longPress(a, fab.profileBounds()!!)
            Screens.settle(800)
            val editor = a.supportFragmentManager.findFragmentByTag(ChipEditor.Dialog.TAG)
            System.err.println("ProfileFabScreenTest: long press opened Top bar buttons = ${editor != null}")
            assertFalse("a long press never opens the menu", fab.isOpen)
            editor?.let { a.supportFragmentManager.beginTransaction().remove(it).commitNowAllowingStateLoss() }
            Screens.settle(600)

            // Search: no FAB.
            a.select(R.id.nav_search)
            Screens.settle(2000)
            fakeBars(a)
            assertFalse("no FAB on Search", fab.isShown)
            Screens.captureWindows(a, "profile_fab_search_${size}_dark")
            a.onBackPressedDispatcher.onBackPressed()
            Screens.settle(1500)

            // A fold with the menu open: no crash, one FAB host, the menu still answers.
            a.select(R.id.nav_home)
            Screens.settle(1500)
            fab.open()
            frames(a, 1000)
            val after = fold()
            val host = after.findViewById<ViewGroup>(R.id.shell_profile_fab)
            assertEquals("one ComposeView in the FAB's host", 1, host.childCount)
            assertTrue("the FAB after the fold", after.profileFab.isShown)
            System.err.println("ProfileFabScreenTest: menu open after the fold = ${after.profileFab.isOpen}")
            Screens.captureWindows(after, "profile_fab_after_fold_${size}_dark")
            after.profileFab.close()
            frames(after, 800)
            assertFalse(after.profileFab.isOpen)
            // Back closes an open menu before anything else.
            after.profileFab.open()
            frames(after, 800)
            after.onBackPressedDispatcher.onBackPressed()
            frames(after, 800)
            assertFalse("Back closed the menu", after.profileFab.isOpen)
            assertEquals("and stayed on Home", R.id.nav_home, after.section)
        }
    }

    private fun top(size: String) {
        Screens.watchdog("profile_fab_top_$size", 300)
        Screens.seedIptvPlaylist()
        withMain { a, _ ->
            Screens.settle(3000)
            fakeBars(a)
            assertFalse("Top (the default): no FAB", a.profileFab.isShown)
            assertNotNull("the strip's avatar", a.topStrip.model.profile)
            assertTrue("the strip's actions", a.topStrip.model.actions.isNotEmpty())
            Screens.captureWindows(a, "profile_fab_top_${size}_dark")
        }
    }

    /**
     * Home a screen down with the profile at the bottom, the bars back: the shell's protection is the
     * status bar plus a fade over LUMORA's line (it ends by status + 100dp), there is content under it, and the
     * strip has no band. Captured as `profile_fab_home_scrolled_<size>_dark`; back to the top after.
     */
    private fun scrolledHome(a: MainActivity, size: String) {
        val d = a.resources.displayMetrics.density
        scrollPage(a, a.resources.displayMetrics.heightPixels.toFloat())
        frames(a, 2000)
        com.fahadali.lumora.ui.common.FloatingBarHider.of(a.floatingBar).show()
        a.topStrip.setScrollHidden(false)
        frames(a, 900)
        fakeBars(a)
        frames(a, 200)
        val status = a.edge.topInset.toFloat()
        val start = a.edge.topFadeStartPx
        val end = a.edge.topFadeEndPx
        val headers = nodes(a)
            .filter { it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Heading) }
            .map { it.boundsInWindow }
            .filter { it.width > 0f && it.bottom > status }
            .sortedBy { it.top }
        System.err.println(
            "ProfileFabScreenTest: scrolled: status $status band ${a.edge.topBandProgress} fade ${start}..$end " +
                "(${(end - status) / d}dp under the status bar) strip band ${a.topStrip.bandShown} headers ${headers.take(3)}",
        )
        assertTrue("content is under the top (${a.edge.topBandProgress})", a.edge.topBandProgress > 0f)
        assertEquals("no band behind an empty strip", 0f, a.topStrip.bandShown, 0.001f)
        assertTrue("the status bar is filled in (solid to $start, status $status)", start >= status - 1f)
        // LUMORA stays at the top while the page scrolls (2026-12-25): the fade covers its line and no more (the old top was ~135dp).
        val line = 100 * d
        assertTrue("a fade past LUMORA's line: ends at ${(end - status) / d}dp", end <= status + line)
        headers.firstOrNull { it.top >= status + line }?.let { h ->
            assertTrue("the first row header under the top is clear of the fade ($h, fade end $end)", h.top >= end)
        }
        Screens.captureWindows(a, "profile_fab_home_scrolled_${size}_dark")
        scrollTop(a)
        frames(a, 1500)
    }

    /** Home's list scrolled by [dy] px through its semantics (a LazyColumn has no View to scroll). */
    private fun scrollPage(a: MainActivity, dy: Float) {
        homeList(a)?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsActions.ScrollBy)?.action?.invoke(0f, dy)
    }

    private fun scrollTop(a: MainActivity) {
        homeList(a)?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsActions.ScrollToIndex)?.action?.invoke(0)
    }

    /** Home's LazyColumn (HomeScreen's LIST_TAG) on the page on show. */
    private fun homeList(a: MainActivity): androidx.compose.ui.semantics.SemanticsNode? = nodes(a).firstOrNull {
        it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) == "home_list" && it.boundsInWindow.width > 0f
    }

    /**
     * The notice saying [text] (Hud's snackbar: the node with its live region, around the words), in
     * window px; null when none is up.
     */
    private fun noticeBounds(a: MainActivity, text: String): androidx.compose.ui.geometry.Rect? {
        val words = nodes(a).firstOrNull { n ->
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().any { it.text == text }
        } ?: return null
        var n: androidx.compose.ui.semantics.SemanticsNode? = words
        while (n != null) {
            if (n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.LiveRegion)) return n.boundsInWindow
            n = n.parent
        }
        return words.boundsInWindow
    }

    /** The Compose nodes (unmerged) in [a]'s window, laid out first (Robolectric draws no frames of its own). */
    private fun nodes(a: MainActivity): List<androidx.compose.ui.semantics.SemanticsNode> {
        val out = ArrayList<androidx.compose.ui.semantics.SemanticsNode>()
        fun walk(v: android.view.View) {
            if (!v.isShown) return
            if (v is androidx.compose.ui.platform.ViewRootForTest) {
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        return out
    }

    /** MainActivity built and settled; [block] gets it and a fold (state saved, a new one made from it). */
    private fun withMain(block: (MainActivity, fold: () -> MainActivity) -> Unit) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
        // A launch needs free-running frames (Screens.settle pauses them, also across tests).
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        var current: ActivityController<MainActivity> = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        val all = mutableListOf(current)
        try {
            Screens.settle(1000)
            block(current.get()) {
                val saved = Bundle()
                current.pause().stop().saveInstanceState(saved).destroy()
                drain(300)
                // A launch needs free-running frames (Screens.settle pauses them, also across tests).
                org.robolectric.shadows.ShadowChoreographer.setPaused(false)
                current = Robolectric.buildActivity(MainActivity::class.java, intent).setup(saved)
                all += current
                Screens.settle(2500)
                fakeBars(current.get())
                current.get()
            }
        } finally {
            for (c in all) runCatching { if (!c.get().isDestroyed) c.pause().stop().destroy() }
            drain(500)
        }
    }

    /**
     * Settles while drawing the window every frame. Robolectric never draws on its own, and Compose
     * runs a placement-only invalidation (FloatingActionButtonMenu's staggered items read their
     * Animatable while placing) in the draw pass: without drawing, the menu's items stayed 0 x 0.
     */
    private fun frames(a: MainActivity, ms: Long) {
        val v = a.window.decorView
        val bmp = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        try {
            repeat((ms / 32).toInt().coerceAtLeast(1)) {
                Screens.settle(32)
                v.draw(canvas)
            }
        } finally {
            bmp.recycle()
        }
    }

    private fun drain(ms: Long) {
        repeat(5) {
            try {
                Screens.settle(ms)
                return
            } catch (e: IllegalStateException) {
                System.err.println("ProfileFabScreenTest: a destroyed screen's queued task threw: $e")
            }
        }
    }

    private fun dumpFab(a: MainActivity) {
        fun walk(v: android.view.View) {
            if (v is androidx.compose.ui.platform.ViewRootForTest) {
                v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).forEach { n ->
                    System.err.println("ProfileFabScreenTest: node ${n.boundsInWindow} ${n.config}")
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.findViewById(R.id.shell_profile_fab))
    }

    private fun longPress(a: MainActivity, target: android.graphics.Rect) {
        val x = target.exactCenterX()
        val y = target.exactCenterY()
        val down = SystemClock.uptimeMillis()
        fun send(action: Int) {
            val ev = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            a.window.decorView.dispatchTouchEvent(ev)
            ev.recycle()
        }
        send(MotionEvent.ACTION_DOWN)
        Screens.settle(900)
        send(MotionEvent.ACTION_UP)
    }
}
