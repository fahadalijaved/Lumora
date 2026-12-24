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

/** Downloads with two picked: the floating toolbar over the list. A class of its own: before [DownloadsScreenTest]'s it left that one's list still. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class DownloadsPickedScreenTest {

    @org.junit.Before fun freeFrames() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        Screens.unstickCompose()
        LumoraGlowDebug.lit = true
    }

    @After fun unlit() {
        LumoraGlowDebug.lit = false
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
                System.err.println("DownloadsPickedScreenTest: a destroyed screen's queued task threw: $e")
            }
        }
    }
}
