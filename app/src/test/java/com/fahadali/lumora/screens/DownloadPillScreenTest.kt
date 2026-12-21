package com.fahadali.lumora.screens

import android.content.Intent
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.download.DownloadEvent
import com.fahadali.lumora.data.download.DownloadSummary
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.main.DownloadPillRules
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * The shell's download pill (W6-DLVISIBLE), cover screen, unfolded and on the rail, dark, under the
 * Fold's bars ([fakeBars]):
 * - on every main tab while this profile downloads (Stremio: Home, which is the remote on the cover
 *   screen, Movies, Series, Library once its Downloads section has scrolled away, Search; IPTV: Live
 *   TV too), a small gap above the labelled bar; stepped aside over a hero page's first screen while
 *   more of the page is under it (Home at rest: it sat on the Continue row; the profile's ring says
 *   it there) and on Library while its own Downloads section is on screen (at rest), the room kept
 *   every time it steps aside; the profile's ring gone while the pill says it (41% once);
 * - Library parked at its end follows the room coming back (FollowBottomRoom);
 * - a failure: this profile's is the pill's, another profile's is the "Couldn't download" notice;
 * - with the bar sliding away (mid-hide) and hidden (still above the gesture bar), shrunk to icons
 *   (settled) and collapsed to one (settled: the other edge, beside the nav pill, never on it);
 * - with the profile FAB at the bottom (closed: never under or over it; open: gone, the room kept),
 *   a notice above it, and the "Couldn't download X · View" flash (a finished one is Downloads' own
 *   notice);
 * - cover (384dp), medium (700dp: the centred bar) and expanded (the rail: "unfolded" is the 890dp
 *   wide inner screen, and RAIL), with and without the FAB.
 * - gone, with nothing composed, for a profile with nothing running.
 * Never over the bar, the nav pill or the FAB: checked on the bounds, not only by eye.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class DownloadPillScreenTest {

    @org.junit.Before fun freeFrames() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
    }

    @Test fun stremioCover() = stremio("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun stremioUnfolded() = stremio("unfolded")

    /** Expanded width (840dp and wider): the rail; the pill at the bottom end, clear of it. */
    @Test @Config(qualifiers = RAIL)
    fun stremioRail() = stremio("rail")

    /** Medium width (600 to 839dp): the centred labelled bar, no rail. */
    @Test @Config(qualifiers = MEDIUM)
    fun stremioMedium() = stremio("medium")

    @Test fun iptvFabCover() = iptvFab("cover")

    @Test @Config(qualifiers = MEDIUM)
    fun iptvFabMedium() = iptvFab("medium")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun iptvFabUnfolded() = iptvFab("unfolded")

    @Test fun idleCover() {
        Screens.watchdog("dlpill_idle", 300)
        Screens.seedStremioProfile()
        DownloadSeeds.none()
        withMain { a ->
            Screens.settle(3000)
            fakeBars(a)
            frames(a, 600)
            assertFalse("nothing running: no pill", a.downloadPill.isShown)
            assertEquals("gone: its host is GONE (nothing composed or drawn)", View.GONE, a.findViewById<View>(R.id.shell_download_pill).visibility)
            assertEquals("no room kept for it", 0, FloatingBarHider.of(a.floatingBar).extraRoom)
            Screens.captureNow(a, "dlpill_idle_cover_dark")
        }
    }

    private fun stremio(size: String) {
        Screens.watchdog("dlpill_stremio_$size", 600)
        val pid = Screens.seedStremioProfile()
        Screens.seedLibrary(pid)
        val items = DownloadSeeds.live(pid)
        withMain { a ->
            DownloadSeeds.force(items)
            Screens.settle(2500)
            fakeBars(a)
            frames(a, 900)
            val pill = a.downloadPill
            assertEquals(DownloadPillRules.Say.DOWNLOADING, pill.content.say)
            // Home at rest: over its first screen, with more of the page under the pill's spot, the
            // pill steps aside (it sat on the Continue row's cards) and the profile's ring says it.
            val (v0, max0) = pageScroll(a) ?: throw AssertionError("no scrolling list on Home")
            if (max0 > v0) {
                assertFalse("Home's first screen, more under it: the pill steps aside", pill.isShown)
                assertTrue("the room stays", FloatingBarHider.of(a.floatingBar).extraRoom > 0)
                assertNotNull("the profile's ring says it there", a.topBar.value.download)
            }
            Screens.captureNow(a, "dlpill_home_${size}_dark")
            toPageEnd(a)
            assertTrue("downloading: the pill is on Home once it scrolls on", pill.isShown)
            assertNull("the pill says it: no ring round the profile as well", a.topBar.value.download)
            checkClear(a, "home_$size")
            Screens.captureNow(a, "dlpill_home_scrolled_${size}_dark")

            for ((id, name) in listOf(R.id.nav_movies to "movies", R.id.nav_series to "series", R.id.nav_library to "library", R.id.nav_search to "search")) {
                if (id != R.id.nav_search && id !in a.navigationBar.visibleIds) continue
                a.select(id)
                Screens.settleCompose(2500)
                fakeBars(a)
                frames(a, 600)
                val room = FloatingBarHider.of(a.floatingBar).extraRoom
                assertTrue("$name: the room stays while it has something to say ($room)", room > 0)
                when (id) {
                    R.id.nav_search -> {
                        assertTrue("Search keeps its room: the pill is there too", pill.isShown)
                        checkClear(a, "${name}_$size")
                    }
                    R.id.nav_library -> assertFalse("Library at rest: its own Downloads section is on screen, the pill steps aside", pill.isShown)
                    else -> {
                        // A hero page: past its first screen (or at its end) the pill is there.
                        toPageEnd(a)
                        assertTrue("the pill on $name", pill.isShown)
                        checkClear(a, "${name}_$size")
                    }
                }
                Screens.captureNow(a, "dlpill_${name}_${size}_dark")
                if (id == R.id.nav_library) library(a, size)
                if (id == R.id.nav_search) {
                    a.onBackPressedDispatcher.onBackPressed()
                    Screens.settle(1200)
                }
            }
            a.select(R.id.nav_home)
            Screens.settleCompose(2000)
            fakeBars(a)
            frames(a, 600)
            toPageEnd(a)

            val rail = a.resources.configuration.screenWidthDp >= com.fahadali.lumora.ui.lumen.DeskMetrics.RAIL_DP
            if (rail) {
                val b = pill.bounds()!!
                val w = a.window.decorView.width
                assertTrue("on the rail: at the bottom end ($b of $w)", b.right > w * 0.7f)
                assertTrue("above the gesture bar", b.bottom <= a.window.decorView.height - px(a, 16))
                Screens.captureNow(a, "dlpill_rail_dark")
            }

            // Another profile's failure: never the pill (its summary is this profile's), the notice instead.
            val other = items.first { it.id == DownloadSeeds.NETWORK_ID }.copy(playlistId = pid + 1000)
            assertTrue("the main screen says failures itself while started", a.showsDownloadNotices())
            a.onDownloadEvent(DownloadEvent.Failed(other))
            // Checked while it is up: a notice lasts 5 s of REAL time, and drawing every frame of a
            // wide window (frames()) takes longer than that. Its overlay attaching re-sends the
            // window's own (empty, under Robolectric) insets: the fake bars again after it.
            Screens.settle(300)
            fakeBars(a)
            assertEquals("another profile's failure: the pill still says what runs", DownloadPillRules.Say.DOWNLOADING, pill.content.say)
            val couldnt = a.getString(R.string.dlfix_couldnt_download, other.title)
            assertEquals("another profile's failure: the notice (${noticeState(a)})", couldnt, Hud.shownOn(a)?.toString())
            Screens.captureNow(a, "dlpill_other_profile_failed_${size}_dark")
            Screens.settle(4500)
            frames(a, 600)

            // A finished one: no flash (Downloads' own "Downloaded" notice says it, once).
            pill.flash(DownloadEvent.Finished(items.first { it.state == com.fahadali.lumora.data.download.DownloadItem.State.DONE }))
            frames(a, 600)
            assertEquals("finished: still what runs", DownloadPillRules.Say.DOWNLOADING, pill.content.say)
            // A failed one of this profile's: "Couldn't download X · View" on the pill, no notice.
            val expired = items.first { it.id == DownloadSeeds.EXPIRED_ID }
            a.onDownloadEvent(DownloadEvent.Failed(expired))
            Screens.settle(600)
            assertFalse("said once: no notice as well", Hud.shownOn(a)?.toString() == a.getString(R.string.dlfix_couldnt_download, expired.title))
            frames(a, 600)
            assertEquals(DownloadPillRules.Say.FAILED, pill.content.say)
            assertEquals("it names the download", expired.title, pill.content.title)
            Screens.captureNow(a, "dlpill_flash_failed_${size}_dark")
            // About three seconds later it is back to what is running.
            Screens.settle(3300)
            frames(a, 300)
            assertEquals("after the flash: what runs", DownloadPillRules.Say.DOWNLOADING, pill.content.say)

            // A notice sits above it.
            Hud.show(a, "Saved to My List")
            Screens.settle(300)
            fakeBars(a)
            assertEquals("the notice is up for the render", "Saved to My List", Hud.shownOn(a)?.toString())
            Screens.captureNow(a, "dlpill_notice_${size}_dark")
            Screens.settle(4500)

            if (rail) return@withMain

            // ── Hide: mid-slide and hidden, the pill above the gesture bar ──
            toPageEnd(a)
            animatorsOn(a)
            setMode(a, FloatingBarHider.MODE_HIDE)
            FloatingBarHider.of(a.floatingBar).hide()
            stepFrames(a, 7)
            Screens.captureNow(a, "dlpill_hide_mid_${size}_dark")
            Screens.settle(800)
            frames(a, 300)
            val hidden = pill.bounds()
            assertNotNull("hidden bar: the pill stays", hidden)
            val bottomLimit = a.window.decorView.height - px(a, 16)
            assertTrue("hidden bar: the pill stays above the gesture bar (${hidden!!.bottom} <= $bottomLimit)", hidden.bottom <= bottomLimit)
            Screens.captureNow(a, "dlpill_hidden_${size}_dark")
            FloatingBarHider.of(a.floatingBar).show()
            Screens.settle(800)
            frames(a, 300)

            // ── Shrink to icons, settled ──
            toPageEnd(a)
            setMode(a, FloatingBarHider.MODE_SHRINK)
            FloatingBarHider.of(a.floatingBar).hide()
            Screens.settle(1200)
            frames(a, 900)
            assertTrue("shrunk", a.navigationBar.compact)
            checkClear(a, "shrink_$size")
            Screens.captureNow(a, "dlpill_shrink_${size}_dark")
            FloatingBarHider.of(a.floatingBar).show()
            Screens.settle(1200)
            frames(a, 600)

            // ── Collapse to one, settled: the other edge, beside the nav pill ──
            toPageEnd(a)
            setMode(a, FloatingBarHider.MODE_COLLAPSE)
            FloatingBarHider.of(a.floatingBar).hide()
            Screens.settle(1500)
            frames(a, 1500)
            assertTrue("collapsed", a.navigationBar.collapsed)
            val b = pill.bounds()!!
            assertTrue("collapsed: at the end edge ($b)", b.centerX() > a.window.decorView.width / 2)
            assertTrue("never on the nav pill (${b.left} >= ${a.navigationBar.collapsedPillEndPx})", b.left >= a.navigationBar.collapsedPillEndPx)
            Screens.captureNow(a, "dlpill_collapse_${size}_dark")
            FloatingBarHider.of(a.floatingBar).show()
            Screens.settle(1500)
            setMode(a, FloatingBarHider.MODE_HIDE)
        }
    }

    /** IPTV (Live TV too) with the profile button at the bottom: the pill beside the FAB, gone while its menu is open. */
    private fun iptvFab(size: String) {
        Screens.watchdog("dlpill_iptv_$size", 500)
        val pid = Screens.seedIptvPlaylist()
        Screens.app().settings.prefs.edit().putString(ShellProfilePlacement.KEY, ShellProfilePlacement.BOTTOM).commit()
        val items = DownloadSeeds.live(pid)
        withMain { a ->
            DownloadSeeds.force(items)
            Screens.settle(2500)
            fakeBars(a)
            frames(a, 900)
            val pill = a.downloadPill
            val fab = a.profileFab
            assertTrue("the FAB is there", fab.isShown)
            // Past Home's first screen (or at its end): the pill too.
            toPageEnd(a)
            assertTrue("the pill too", pill.isShown)
            checkClear(a, "iptv_home_$size")
            Screens.captureNow(a, "dlpill_fab_closed_${size}_dark")

            val room = FloatingBarHider.of(a.floatingBar).extraRoom
            assertTrue("lists keep its room ($room)", room > 0)
            a.select(R.id.nav_live)
            Screens.settleCompose(2500)
            fakeBars(a)
            frames(a, 600)
            assertTrue("Live TV keeps its room: the pill is there too", pill.isShown)
            assertEquals("the same room", room, FloatingBarHider.of(a.floatingBar).extraRoom)
            checkClear(a, "live_$size")
            Screens.captureNow(a, "dlpill_live_${size}_dark")

            a.select(R.id.nav_home)
            Screens.settleCompose(2000)
            fakeBars(a)
            frames(a, 600)
            toPageEnd(a)
            fab.open()
            frames(a, 2000)
            assertTrue("open", fab.isOpen)
            assertFalse("the FAB's menu is open: the pill steps aside", pill.isShown)
            assertEquals("the room stays while it steps aside (a list parked at its end keeps its last row clear)", room, FloatingBarHider.of(a.floatingBar).extraRoom)
            Screens.captureNow(a, "dlpill_fab_open_${size}_dark")
            fab.close()
            frames(a, 1200)
            assertTrue("back once the menu closes", pill.isShown)
            assertEquals(room, FloatingBarHider.of(a.floatingBar).extraRoom)
            // A failure while the menu is open (the pill can't say it): the notice says it.
            fab.open()
            frames(a, 1200)
            val failed = items.first { it.id == DownloadSeeds.NETWORK_ID }
            a.onDownloadEvent(DownloadEvent.Failed(failed))
            Screens.settle(300)
            fakeBars(a)
            assertEquals("the pill stepped aside: the notice says it (${noticeState(a)})", a.getString(R.string.dlfix_couldnt_download, failed.title), Hud.shownOn(a)?.toString())
            assertEquals("and the pill doesn't", DownloadPillRules.Say.DOWNLOADING, pill.content.say)
            fab.close()
            frames(a, 600)
        }
    }

    /**
     * Library (on screen, at rest: the pill stepped aside for its Downloads section): scrolled past
     * the section the pill comes back; parked at the end, the list follows the room going and coming
     * back (FollowBottomRoom), its last row never left under the pill.
     */
    private fun library(a: MainActivity, size: String) {
        val pill = a.downloadPill
        // Continue watching comes first: how far down Downloads is depends on the width.
        var down = 0
        do {
            scrollPage(a, px(a, 350).toFloat())
            frames(a, 900)
        } while (!pill.isShown && ++down < 5)
        assertTrue("Library scrolled past its Downloads section: the pill is back", pill.isShown)
        checkClear(a, "library_scrolled_$size")
        Screens.captureNow(a, "dlpill_library_scrolled_${size}_dark")
        // Parked at the end, the room goes (nothing to say) and comes back (a download starts).
        scrollPage(a, 100_000f)
        frames(a, 900)
        val (v0, max0) = pageScroll(a) ?: throw AssertionError("no scrolling list on Library")
        assertEquals("parked at the end", max0, v0, 1f)
        val summary = pill.ui.summary
        pill.setSummary(DownloadSummary.EMPTY)
        frames(a, 900)
        assertEquals("nothing to say: no room", 0, FloatingBarHider.of(a.floatingBar).extraRoom)
        pill.setSummary(summary)
        frames(a, 1500)
        assertEquals(DownloadPillRules.Say.DOWNLOADING, pill.content.say)
        assertTrue("room back", FloatingBarHider.of(a.floatingBar).extraRoom > 0)
        // (Compose's estimate: max == value only when the list can't scroll on; else value + 100.)
        val (v1, max1) = pageScroll(a)!!
        assertEquals("still at the end: the last row followed the room ($v0 -> $v1)", max1, v1, 1f)
        checkClear(a, "library_end_$size")
        Screens.captureNow(a, "dlpill_library_end_${size}_dark")
        scrollPage(a, -100_000f)
        frames(a, 600)
    }

    /** The page's list at its end (a hero page past its first screen, or ending above the pill), drawn. */
    private fun toPageEnd(a: MainActivity) {
        scrollPage(a, 100_000f)
        frames(a, 900)
    }

    /** The page's vertical list (the biggest one that scrolls vertically, on screen). */
    private fun pageList(a: MainActivity): SemanticsNode? {
        var best: SemanticsNode? = null
        forEachNode(a) { n ->
            if (n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null && n.config.getOrNull(SemanticsActions.ScrollBy) != null) {
                if (best == null || n.size.height * n.size.width > best!!.size.height * best!!.size.width) best = n
            }
        }
        return best
    }

    private fun scrollPage(a: MainActivity, dy: Float) {
        val n = pageList(a) ?: throw AssertionError("no scrolling list on screen")
        n.config[SemanticsActions.ScrollBy].action?.invoke(0f, dy)
    }

    /** The page list's scroll (value, max), px. */
    private fun pageScroll(a: MainActivity): Pair<Float, Float>? =
        pageList(a)?.config?.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { it.value() to it.maxValue() }

    private fun forEachNode(a: MainActivity, block: (SemanticsNode) -> Unit) {
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).forEach(block)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
    }

    /** What decides the notice, for a failing check. */
    private fun noticeState(a: MainActivity): String =
        "front ${Screens.app().frontActivity}, this $a, started ${a.showsDownloadNotices()}, canAnnounce ${a.downloadPill.canAnnounce}, " +
            "up ${Hud.shownOn(a)}, texts ${texts(a).takeLast(8)}"

    /** Every text and description on screen. */
    private fun texts(a: MainActivity): List<String> {
        val out = ArrayList<String>()
        forEachNode(a) { n ->
            n.config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.let { out += it }
        }
        return out
    }

    /** The pill never sits on the bar (its visible top), the FAB, or off the window. */
    private fun checkClear(a: MainActivity, what: String) {
        val pill = a.downloadPill.bounds() ?: throw AssertionError("$what: no pill bounds")
        val bar = a.floatingBar
        val loc = IntArray(2)
        bar.getLocationInWindow(loc)
        val drop = if (a.navigationBar.compact && !a.navigationBar.collapsed) px(a, 16) else 0
        val barTop = loc[1] + drop
        val rail = a.resources.configuration.screenWidthDp >= com.fahadali.lumora.ui.lumen.DeskMetrics.RAIL_DP
        System.err.println("DownloadPillScreenTest: $what pill $pill bar top $barTop rail $rail fab ${a.profileFab.profileBounds()}")
        if (!rail && !a.navigationBar.collapsed) assertTrue("$what: above the bar (${pill.bottom} <= $barTop)", pill.bottom <= barTop)
        a.profileFab.profileBounds()?.takeIf { a.profileFab.isShown }?.let { f ->
            assertFalse("$what: never under or over the FAB ($pill vs $f)", Rect.intersects(pill, f))
        }
        val w = a.window.decorView.width
        assertTrue("$what: inside the window ($pill of $w)", pill.left >= 0 && pill.right <= w)
    }

    private fun px(a: MainActivity, dp: Int) = (dp * a.resources.displayMetrics.density).toInt()

    private fun setMode(a: MainActivity, mode: String) {
        PreferenceManager.getDefaultSharedPreferences(a).edit().putString(FloatingBarHider.KEY_SCROLL_MODE, mode).commit()
    }

    /** Robolectric runs with animator scale 0 (everything snaps): the real scale, for the mid-slide. */
    private fun animatorsOn(a: MainActivity) {
        android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f)
        android.provider.Settings.Global.putFloat(a.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    /** [n] frames of the paused clock, drawn. */
    private fun stepFrames(a: MainActivity, n: Int) {
        val v = a.window.decorView
        val bmp = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        repeat(n) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            v.draw(canvas)
        }
        bmp.recycle()
    }

    private fun withMain(block: (MainActivity) -> Unit) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val c: ActivityController<MainActivity> = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        try {
            Screens.settle(1000)
            block(c.get())
        } finally {
            runCatching { if (!c.get().isDestroyed) c.pause().stop().destroy() }
            drain(500)
        }
    }

    /** Settles while drawing the window every frame (Robolectric never draws on its own; placements run on a draw). */
    private fun frames(a: MainActivity, ms: Long) {
        val v = a.window.decorView
        val bmp = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        try {
            repeat((ms / 32).toInt().coerceAtLeast(1)) {
                Screens.settleCompose(32)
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
                System.err.println("DownloadPillScreenTest: a destroyed screen's queued task threw: $e")
            }
        }
    }

    private companion object {
        /** Expanded width: the rail (840dp and wider). */
        const val RAIL = "w900dp-h800dp-land-night-450dpi"

        /** Medium width (600 to 839dp): the centred labelled bar (the Fold unfolded in portrait, a tablet). */
        const val MEDIUM = "w700dp-h890dp-port-night-450dpi"
    }
}
