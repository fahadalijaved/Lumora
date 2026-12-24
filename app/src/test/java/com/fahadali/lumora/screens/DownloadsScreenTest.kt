package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.download.EXTRA_ITEM_ID
import com.fahadali.lumora.ui.downloads.DownloadsActivity
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDebug
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Downloads page (W6-DLVISIBLE), cover screen and unfolded, dark: live rows ("x of y · n% ·
 * speed"; with no total, what arrived and the speed, no percent), failed rows with their short
 * reason and ONE clear button (Retry or Choose another source), finished rows with their REAL size
 * (never the addon's claim); opened at a download (EXTRA_ITEM_ID) it scrolls to it and lights it
 * up, and a second intent (singleTop: a notification) moves to the one it names.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class DownloadsScreenTest {

    @org.junit.Before fun freeFrames() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        Screens.unstickCompose()
        LumoraGlowDebug.lit = true
    }

    @After fun unlit() {
        LumoraGlowDebug.lit = false
    }

    @Test fun liveCover() = live("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun liveUnfolded() = live("unfolded")

    @Test fun atItemCover() {
        Screens.watchdog("downloads_at_item", 300)
        val pid = Screens.seedStremioProfile()
        val items = DownloadSeeds.live(pid)
        DownloadSeeds.force(items)
        val intent = DownloadsActivity.intent(Screens.app()).putExtra(EXTRA_ITEM_ID, DownloadSeeds.NO_TOTAL_ID)
        launch(intent) { c ->
            val a = c.get()
            assertTrue("the page loads", waitFor(15_000) { a.page(a.ui.shownShow).ready })
            // The light lasts HIGHLIGHT_MS of REAL time (a Compose delay) from the moment the scroll
            // lets the target go, and a loaded machine draws these frames at a fraction of real
            // time: look at it when the scroll has landed, not after a fixed number of frames.
            assertTrue("scrolled to it", frames(a, SCROLL_MS) { a.ui.target == null })
            assertEquals("still lit", DownloadSeeds.NO_TOTAL_ID, a.ui.highlight)
            val row = node(a, "Pulp Fiction")
            assertNotNull("scrolled to it: its row is on screen (${texts(a)}; the page: ${a.isDestroyed}, light ${Screens.light})", row)
            val h = a.window.decorView.height
            assertTrue("its row inside the window (${row!!.boundsInWindow})", row.boundsInWindow.top >= 0f && row.boundsInWindow.bottom <= h)
            frames(a, LIGHT_IN_MS)
            Screens.captureNow(a, "downloads_at_item_cover_dark")
            // Its line: the file's real size (it has no total), never the addon's "4.0 GB".
            val t = texts(a)
            assertTrue("the real size of a finished one with no total (${t.filter { "2.5" in it }})", t.any { "2.5 MB" in it })
            assertFalse("never the addon's claim on it", t.any { "4.0 GB" in it })

            // A notification while the page is open (singleTop): the same page, at the one it names.
            c.newIntent(DownloadsActivity.intent(Screens.app()).putExtra(EXTRA_ITEM_ID, DownloadSeeds.EXPIRED_ID))
            assertEquals("the new one is the target", DownloadSeeds.EXPIRED_ID, a.ui.target)
            assertTrue("scrolled to the new one", frames(a, SCROLL_MS) { a.ui.target == null })
            assertEquals("the new one is lit", DownloadSeeds.EXPIRED_ID, a.ui.highlight)
            frames(a, LIGHT_IN_MS)
            Screens.captureNow(a, "downloads_at_item_new_intent_cover_dark")
        }
    }

    @Test fun pickedCover() = picked("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun pickedUnfolded() = picked("unfolded")

    /** Two picked: the toolbar over the list's foot has what can be done with them. */
    private fun picked(size: String) {
        Screens.watchdog("downloads_picked_$size", 300)
        val pid = Screens.seedStremioProfile()
        val items = DownloadSeeds.live(pid)
        DownloadSeeds.force(items)
        launch(DownloadsActivity.intent(Screens.app())) { c ->
            val a = c.get()
            assertTrue("the page loads", waitFor(15_000) { a.page(a.ui.shownShow).ready })
            a.startSelecting(a.page(a.ui.shownShow).ids.take(2))
            frames(a, 2500)
            Screens.captureNow(a, "downloads_picked_${size}_dark")
            val t = texts(a)
            for (id in listOf(R.string.delete, R.string.download_pause, R.string.download_resume)) assertTrue(a.getString(id), a.getString(id) in t)
        }
    }

    private fun live(size: String) {
        Screens.watchdog("downloads_live_$size", 300)
        val pid = Screens.seedStremioProfile()
        val items = DownloadSeeds.live(pid)
        DownloadSeeds.force(items)
        launch(DownloadsActivity.intent(Screens.app())) { c ->
            val a = c.get()
            assertTrue("the page loads", waitFor(15_000) { a.page(a.ui.shownShow).ready })
            frames(a, 2500)
            Screens.captureNow(a, "downloads_live_${size}_dark")
            val t = texts(a)
            System.err.println("DownloadsScreenTest: ${t.take(60)}")
            assertTrue("Retry for a dropped connection", a.getString(R.string.download_retry) in t)
            assertTrue("Choose another source for an expired link", a.getString(R.string.dlv_choose_another) in t)
            assertTrue("a running row: x of y · n% · speed (${t.filter { "/s" in it }})", t.any { " of " in it && "41%" in it && "/s" in it })
            assertTrue("no total known: bytes and speed, no percent (${t.filter { "/s" in it }})", t.any { "/s" in it && "%" !in it })

        }
    }

    private fun launch(intent: Intent, block: (ActivityController<DownloadsActivity>) -> Unit) {
        val c = Robolectric.buildActivity(DownloadsActivity::class.java, intent).setup()
        try {
            block(c)
        } finally {
            runCatching { if (!c.get().isDestroyed) c.pause().stop().destroy() }
            drain(500)
        }
    }

    private fun waitFor(ms: Long, done: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (done()) return true
            Screens.settleCompose(200)
        }
        return done()
    }

    private fun nodes(a: Activity): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        return out
    }

    private fun texts(a: Activity): List<String> = nodes(a).flatMap { n ->
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }

    private fun node(a: Activity, text: String): SemanticsNode? =
        nodes(a).firstOrNull { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } }

    /** About [ms] of frames, each one drawn; stops early once [until] holds. Returns [until]. */
    private fun frames(a: Activity, ms: Long, until: () -> Boolean = { false }): Boolean {
        val v = a.window.decorView
        val bmp = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        try {
            repeat((ms / 32).toInt().coerceAtLeast(1)) {
                if (until()) return true
                Screens.settleCompose(32)
                v.draw(canvas)
            }
        } finally {
            bmp.recycle()
        }
        return until()
    }

    private companion object {
        /** Long enough for the scroll to land; under the page's give-up (TARGET_GIVE_UP_MS, 6 s). */
        const val SCROLL_MS = 4_000L

        /** The row's light coming in (fastEffectsSpec) before the picture. */
        const val LIGHT_IN_MS = 250L
    }

    private fun drain(ms: Long) {
        repeat(5) {
            try {
                Screens.settle(ms)
                return
            } catch (e: RuntimeException) {
                System.err.println("DownloadsScreenTest: a destroyed screen's queued task threw: $e")
            }
        }
    }
}
