package com.fahadali.lumora.screens

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.doOnPreDraw
import androidx.test.core.app.ApplicationProvider
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.m3e.components.TileLaunch
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.main.SectionMotion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Card → title page (W4-MOTION) with a real activity (Robolectric: under -Pscreens, whose JVM flags
 * it needs on JDK 25): [TileLaunch]'s take-once rule and fallbacks (stale, another activity, a host
 * out of the window), Navigator keeping the tapped View's zoom without a tile, and [SectionMotion]'s
 * settle on a plain View (W5-MOTION: translation only, no scale, no alpha: the page is opaque on
 * every frame, so no full-screen offscreen layer; it starts on the page's first drawn frame, laid out
 * and shown; cancel leaves it at rest), and MainActivity's own tab switch: the transaction at once,
 * the settle from the page's first drawn frame, opaque throughout, while the app's own switches keep
 * the short quick rise. The pure checks are ui/m3e/TileLaunchTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class TileLaunchScreenTest {

    @After fun clear() = TileLaunch.clear()

    private fun activity(): Activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun hostIn(a: Activity): View {
        val root = FrameLayout(a)
        val v = View(a)
        root.addView(v, FrameLayout.LayoutParams(200, 300))
        a.setContentView(root)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        return v
    }

    /**
     * Frames only when the clock moves, 16 ms each (Screens.settle's mode), so a test can stop
     * mid-settle: free-running, Robolectric answers every frame request at once and a whole settle
     * ran inside one idle. Robolectric resets it after each test.
     */
    private fun steppedFrames() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
    }

    /**
     * [ms] of app time, one 16 ms frame at a time (with [steppedFrames]). One idleFor(ms) jumps the
     * clock at once: that is ONE frame, and an animator's first frame is its start (fraction 0).
     */
    private fun frames(ms: Long) {
        val looper = shadowOf(Looper.getMainLooper())
        repeat((ms / 16 + 1).toInt()) { looper.idleFor(java.time.Duration.ofMillis(16)) }
    }

    @Test fun takesAFreshPressOnce() {
        val a = activity()
        val host = hostIn(a)
        TileLaunch.record(host, 10, 20, 110, 170, at = 5_000)
        val l = TileLaunch.take(a, now = 5_200)
        assertNotNull(l)
        assertSame(host, l!!.host)
        assertEquals(100, l.bounds.width())
        assertNull("used once", TileLaunch.take(a, now = 5_210))
    }

    @Test fun fallsBackWhenStaleOtherActivityOrDetached() {
        val a = activity()
        val b = activity()
        val host = hostIn(a)
        TileLaunch.record(host, 0, 0, 50, 50, at = 1_000)
        assertNull("stale", TileLaunch.take(a, now = 1_000 + TileLaunch.FRESH_MS + 1))
        TileLaunch.record(host, 0, 0, 50, 50, at = 1_000)
        assertNull("another activity", TileLaunch.take(b, now = 1_100))
        val loose = View(a)
        TileLaunch.record(loose, 0, 0, 50, 50, at = 1_000)
        assertNull("host not in a window", TileLaunch.take(a, now = 1_100))
        TileLaunch.record(host, 0, 0, 0, 50, at = 1_000)
        assertNull("empty bounds are no press", TileLaunch.peekForTest())
    }

    @Test fun navigatorKeepsTheViewPathWithoutATile() {
        val a = activity()
        val host = hostIn(a)
        // No tile: the tapped View's zoom, as before.
        Navigator.from(host).start(a, Intent(a, Activity::class.java))
        val started = shadowOf(a).nextStartedActivityForResult
        assertNotNull(started)
        assertNotNull("zooms out of the tapped View", started.options)
        // Nothing at all: the page's own transition.
        Navigator.start(a, Intent(a, Activity::class.java))
        assertNull(shadowOf(a).nextStartedActivityForResult.options)
    }

    @Test fun sectionMotionCancelLeavesThePageAtRest() {
        val a = activity()
        val page = hostIn(a)
        // A quick rise cut short left the page part-faded: the settle puts it back at 1.
        page.alpha = 0.5f
        SectionMotion.enter(page, forward = true)
        assertTrue("it moves in from the side", page.translationX > 0f)
        assertEquals("opaque: no alpha layer (W5-MOTION)", 1f, page.alpha, 0f)
        assertEquals("no scale (W5-MOTION)", 1f, page.scaleX, 0f)
        assertEquals("no scale (W5-MOTION)", 1f, page.scaleY, 0f)
        assertTrue(SectionMotion.isRunning(page))
        SectionMotion.cancel(page)
        assertFalse(SectionMotion.isRunning(page))
        assertEquals(0f, page.translationX, 0f)
        assertEquals(1f, page.alpha, 0f)
        assertEquals(1f, page.scaleX, 0f)
        assertEquals(1f, page.scaleY, 0f)
    }

    @Test fun sectionMotionBackwardStartsFromTheOtherSideAndLands() {
        val a = activity()
        val page = hostIn(a)
        steppedFrames()
        SectionMotion.enter(page, forward = false)
        val from = page.translationX
        assertTrue(from < 0f)
        assertEquals("opaque from the start", 1f, page.alpha, 0f)
        // Frame by frame through its early part (the animator's first frame is its start): the page
        // is opaque (exactly 1, no layer) and unscaled on every frame while it moves.
        val looper = shadowOf(Looper.getMainLooper())
        repeat(10) { f ->
            looper.idleFor(java.time.Duration.ofMillis(16))
            assertEquals("opaque on frame $f", 1f, page.alpha, 0f)
            assertEquals("never scaled (frame $f)", 1f, page.scaleX, 0f)
        }
        assertTrue("still settling", SectionMotion.isRunning(page))
        assertTrue("on its way: ${page.translationX}", page.translationX > from && page.translationX != 0f)
        frames(SectionMotion.DURATION_MS)
        assertFalse(SectionMotion.isRunning(page))
        assertEquals(0f, page.translationX, 0f)
        assertEquals(1f, page.alpha, 0f)
        assertEquals(1f, page.scaleX, 0f)
        assertEquals(1f, page.scaleY, 0f)
    }

    @Test fun sectionMotionStartsOnThePagesFirstDrawnFrame() {
        val a = activity()
        val page = hostIn(a)
        steppedFrames()
        val looper = shadowOf(android.os.Looper.getMainLooper())
        // A hidden section (GONE), as MainActivity has it before its transaction runs.
        page.visibility = View.GONE
        looper.idleFor(java.time.Duration.ofMillis(50))
        var atStart: String? = null
        SectionMotion.whenDrawn(page, still = { true }) { v ->
            atStart = "laidOut=${v.isLaidOut} shown=${v.isShown} layoutRequested=${v.isLayoutRequested} w=${v.width}"
            SectionMotion.enter(v, forward = true)
        }
        assertNull("nothing before a frame", atStart)
        assertFalse(SectionMotion.isRunning(page))
        assertEquals(0f, page.translationX, 0f)
        // The transaction shows it; the next frame lays it out, then the settle starts on its pre-draw.
        page.visibility = View.VISIBLE
        looper.idleFor(java.time.Duration.ofMillis(50))
        assertEquals("laid out and shown when the settle starts", "laidOut=true shown=true layoutRequested=false w=200", atStart)
        assertTrue(SectionMotion.isRunning(page))
        SectionMotion.cancel(page)

        // A newer switch (or the page hidden again) before the frame: nothing runs.
        var ran = false
        SectionMotion.whenDrawn(page, still = { false }) { ran = true }
        page.invalidate()
        page.requestLayout()
        looper.idleFor(java.time.Duration.ofMillis(50))
        assertFalse(ran)
        assertFalse(SectionMotion.isRunning(page))
        assertEquals(0f, page.translationX, 0f)
        // Dropped before the frame: nothing either.
        val dropped = SectionMotion.whenDrawn(page, still = { true }) { ran = true }
        dropped.removeListener()
        page.requestLayout()
        looper.idleFor(java.time.Duration.ofMillis(50))
        assertFalse(ran)
    }

    /**
     * MainActivity's own switch (W5-MOTION): the transaction runs at once (the page is shown and the
     * one it left hidden when select returns, nothing moved yet), and the settle starts on the page's
     * first drawn frame, with the page laid out and shown, from its tab's side, opaque on every frame
     * (no alpha layer), no scale; the page it left is at rest. The app's own switch keeps the quick
     * rise (a short fade, no translation), and a user's tap back to a page still rising is opaque at
     * once. Animations off (the renders' default, as a phone can set them): the page is simply there.
     * Unfolded: the rail keeps this settle, the floating bar slides both pages (PageGlide, GlideScreenTest).
     */
    @Test
    @Config(application = ScreensApp::class, qualifiers = Screens.UNFOLDED)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aTabSwitchSettlesFromThePagesFirstDrawnFrame() {
        Screens.watchdog("tile_launch_tab_switch", 300)
        Screens.seedStremioProfile()
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
        val c = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        val looper = shadowOf(Looper.getMainLooper())
        try {
            Screens.settle(3000)
            val a = c.get()
            fun section(id: Int) = a.supportFragmentManager.findFragmentByTag("section_$id")

            // Animations off: no settle, the page is simply there.
            a.select(R.id.nav_library)
            Screens.settle(600)
            a.select(R.id.nav_home)
            val home = section(R.id.nav_home)!!
            assertFalse("shown at once", home.isHidden)
            repeat(3) { looper.idleFor(java.time.Duration.ofMillis(16)) }
            assertFalse(SectionMotion.isRunning(home.requireView()))
            assertEquals(0f, home.requireView().translationX, 0f)
            assertEquals(1f, home.requireView().alpha, 0f)

            // Animations on: the user's switch to a page that already has a view settles in.
            animatorScale(1f)
            a.select(R.id.nav_library)
            val lib = section(R.id.nav_library)!!
            val page = lib.requireView()
            assertFalse("the transaction ran at once", lib.isHidden)
            assertTrue(home.isHidden)
            assertEquals(View.VISIBLE, page.visibility)
            assertFalse("the settle waits for the page's frame", SectionMotion.isRunning(page))
            assertEquals(0f, page.translationX, 0f)
            var first: String? = null
            var from = 0f
            // Added after select's own listener: runs right after it, on the same pre-draw.
            page.doOnPreDraw { v ->
                first = "running=${SectionMotion.isRunning(v)} laidOut=${v.isLaidOut} layoutRequested=${v.isLayoutRequested} shown=${v.isShown}"
                from = v.translationX
            }
            // The alpha on every drawn frame of the settle (it must never go under 1: a full-screen layer).
            val libAlpha = DrawnAlpha(page)
            var frames = 0
            while (first == null && frames++ < 10) looper.idleFor(java.time.Duration.ofMillis(16))
            assertEquals("laid out and shown on the settle's first frame", "running=true laidOut=true layoutRequested=false shown=true", first)
            assertTrue("from the end (Library lies after Home): $from", from > 0f)
            assertEquals("never scaled", 1f, page.scaleX, 0f)
            assertEquals("the page it left is at rest", 0f, home.requireView().translationX, 0f)
            // App time, frame by frame (Screens.settle counts real time: a render's frame is slow).
            frames(SectionMotion.DURATION_MS + 100)
            libAlpha.stop()
            assertTrue("drawn while it settled: ${libAlpha.frames}", libAlpha.frames > 1)
            assertEquals("opaque on every frame of the settle (no alpha layer)", 1f, libAlpha.min, 0f)
            assertFalse(SectionMotion.isRunning(page))
            assertEquals(0f, page.translationX, 0f)
            assertEquals(1f, page.alpha, 0f)
            assertEquals(1f, page.scaleX, 0f)
            assertEquals(1f, page.scaleY, 0f)

            // The app's own switch (a profile opening on Home, a tab that went away): the quick rise,
            // a short fade from its floor, no translation, exactly 1 once it ends.
            a.select(R.id.nav_home, fromUser = false)
            val homePage = home.requireView()
            var riseAlpha = 0f
            var riseFirst: String? = null
            homePage.doOnPreDraw { v ->
                riseFirst = "settling=${SectionMotion.isRunning(v)} x=${v.translationX}"
                riseAlpha = v.alpha
            }
            frames = 0
            while (riseFirst == null && frames++ < 10) looper.idleFor(java.time.Duration.ofMillis(16))
            assertEquals("the rise doesn't move the page", "settling=false x=0.0", riseFirst)
            assertEquals("the rise's short fade from its floor", SectionMotion.FROM_ALPHA, riseAlpha, 0f)

            // The user taps away and straight back while that rise still fades Home: Home settles in
            // opaque from its first frame (the rise stops), never under 1 on any frame.
            a.select(R.id.nav_library)
            looper.idleFor(java.time.Duration.ofMillis(16))
            a.select(R.id.nav_home)
            val homeAlpha = DrawnAlpha(homePage)
            var settled: String? = null
            homePage.doOnPreDraw { v -> settled = "running=${SectionMotion.isRunning(v)} alpha=${v.alpha}" }
            frames = 0
            while (settled == null && frames++ < 10) looper.idleFor(java.time.Duration.ofMillis(16))
            assertEquals("settling, opaque on its first frame", "running=true alpha=1.0", settled)
            frames(SectionMotion.DURATION_MS + 100)
            homeAlpha.stop()
            assertTrue("drawn while it settled: ${homeAlpha.frames}", homeAlpha.frames > 1)
            assertEquals("opaque on every frame, the rise's fade included", 1f, homeAlpha.min, 0f)
            assertFalse(SectionMotion.isRunning(homePage))
            assertEquals(0f, homePage.translationX, 0f)
            assertEquals(1f, homePage.alpha, 0f)
        } finally {
            animatorScale(0f)
            runCatching { c.pause().stop().destroy() }
            runCatching { Screens.settle(300) }
        }
    }

    /**
     * The lowest alpha [v] has on each of its window's drawn frames while shown (a pre-draw listener,
     * kept until [stop]).
     */
    private class DrawnAlpha(private val v: View) : android.view.ViewTreeObserver.OnPreDrawListener {
        var min = 1f
        var frames = 0
        private val observer = v.viewTreeObserver

        init {
            observer.addOnPreDrawListener(this)
        }

        override fun onPreDraw(): Boolean {
            if (v.isShown) {
                frames++
                min = minOf(min, v.alpha)
            }
            return true
        }

        fun stop() {
            if (observer.isAlive) observer.removeOnPreDrawListener(this) else v.viewTreeObserver.removeOnPreDrawListener(this)
        }
    }

    /** ValueAnimator's duration scale (ScreensApp sets 0, as a phone with animations off). */
    private fun animatorScale(scale: Float) {
        android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, scale)
    }
}
