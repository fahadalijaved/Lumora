package com.fahadali.lumora.screens

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDebug
import com.fahadali.lumora.ui.main.MainActivity
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Library's Downloads section (W6-DLVISIBLE), the tab's FIRST section, cover screen and unfolded,
 * dark: live rows (a running one's percent and speed in its ring, a failed one's reason with Retry
 * or Choose another source, a finished one's art lit with its glow and Play), the line with the
 * failed and paused counts first, See all; and with no downloads, the one compact "nothing yet"
 * line above the rest of the library.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class LibraryDownloadsScreenTest {

    @org.junit.Before fun freeFrames() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        Screens.unstickCompose()
    }

    @After fun unlit() {
        LumoraGlowDebug.lit = false
    }

    @Test fun liveCover() = live("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun liveUnfolded() = live("unfolded")

    @Test fun noneCover() {
        Screens.watchdog("library_downloads_none", 300)
        val pid = Screens.seedStremioProfile()
        Screens.seedLibrary(pid)
        DownloadSeeds.none()
        withLibrary { a ->
            Screens.captureNow(a, "library_downloads_none_cover_dark")
            val t = texts(a)
            assertTrue("the compact line: ${t.take(20)}", a.getString(R.string.dlv_lib_nothing_yet) in t)
            assertFalse("not the empty library: the rest of it is still there", a.getString(R.string.r2l_empty_title) in t)
        }
    }

    private fun live(size: String) {
        Screens.watchdog("library_downloads_$size", 400)
        val pid = Screens.seedStremioProfile()
        Screens.seedLibrary(pid)
        val items = DownloadSeeds.live(pid)
        // The finished ones' glow lit, so the render shows it.
        LumoraGlowDebug.lit = true
        withLibrary(before = { DownloadSeeds.force(items) }) { a ->
            Screens.captureNow(a, "library_downloads_${size}_dark")
            val t = texts(a)
            System.err.println("LibraryDownloadsScreenTest: ${t.take(40)}")
            assertTrue("Downloads is a section: ${t.take(20)}", a.getString(R.string.downloads) in t)
            // Four rows: the two running, the one waiting, then the oldest failed one (a dropped connection: Retry).
            assertTrue("a failed one has its button in words", a.getString(R.string.download_retry) in t || a.getString(R.string.dlv_choose_another) in t)
            val failedFirst = a.resources.getQuantityString(R.plurals.dlv_lib_failed, 2, 2)
            assertTrue("the line starts with the failed count: ${t.filter { "failed" in it }}", t.any { it.startsWith(failedFirst) })
            assertTrue("a running one's percent: ${t.filter { "%" in it }}", t.any { it.startsWith("41%") })
            // At rest its own Downloads section is on screen: the shell's pill steps aside (it says
            // the same; over the cover screen it sat on the Continue card's Play), its room kept.
            assertFalse("the pill steps aside for the section", a.downloadPill.isShown)
            assertTrue("the room stays", FloatingBarHider.of(a.floatingBar).extraRoom > 0)
        }
    }

    private fun withLibrary(before: () -> Unit = {}, block: (MainActivity) -> Unit) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val c = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        try {
            before()
            Screens.settle(3000)
            c.get().select(R.id.nav_library)
            Screens.settleCompose(3500)
            fakeBars(c.get())
            frames(c.get(), 1500)
            block(c.get())
        } finally {
            runCatching { if (!c.get().isDestroyed) c.pause().stop().destroy() }
            drain(500)
        }
    }

    /** Every text and description on the screen. */
    private fun texts(a: MainActivity): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).forEach { n ->
                    n.config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
                    n.config.getOrNull(SemanticsProperties.ContentDescription)?.let { out += it }
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        return out
    }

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
                System.err.println("LibraryDownloadsScreenTest: a destroyed screen's queued task threw: $e")
            }
        }
    }
}
