package com.fahadali.lumora.screens

import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.core.view.isVisible
import com.fahadali.lumora.ui.common.SearchPill
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.NavMetrics
import com.fahadali.lumora.ui.main.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * Glide on the real screen: a finger along the floating bar carries the selection and the pages with
 * it (drawn half way, and past the bar's end), let go it lands on one tab with every other page at
 * rest; a tap slides the two pages side by side.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class GlideScreenTest {
    @Test fun stremioCover() = glide("cover", iptv = false)

    @Test fun iptvCover() = glide("iptv_cover", iptv = true)

    /** 600dp to 799dp: the same bar, a group in the middle. */
    @Test @Config(qualifiers = "w720dp-h1000dp-port-night-450dpi")
    fun stremioMedium() = glide("medium", iptv = false)

    /** Light mode: the bar stands off a pale page, and its selection still reads. */
    @Test @Config(qualifiers = "w384dp-h896dp-port-notnight-450dpi")
    fun stremioCoverLight() {
        Screens.watchdog("glide_light", 200)
        Screens.seedStremioProfile()
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val theme = com.fahadali.lumora.data.ThemePrefs
        val before = theme.get(context)
        try {
            theme.set(context, com.fahadali.lumora.data.ThemePrefs.Mode.LIGHT)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                Screens.settle(6000)
                for ((id, name) in listOf(R.id.nav_home to "home", R.id.nav_library to "library", R.id.nav_search to "search")) {
                    scenario.onActivity { a -> a.select(id, fromUser = false) }
                    Screens.settle(1500)
                    scenario.onActivity { a ->
                        fakeBars(a)
                        Screens.captureNow(a, "glide_bar_${name}_cover_light")
                    }
                }
            }
        } finally {
            theme.set(context, before)
        }
    }

    /** Between two pages that have both been open, as it mostly is: their art is on them. */
    @Test fun betweenTwoSeenPages() {
        Screens.watchdog("glide_seen", 400)
        Screens.seedStremioProfile()
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(6000)
            for (page in listOf(R.id.nav_series, R.id.nav_movies)) {
                scenario.onActivity { it.select(page, fromUser = false) }
                Screens.settle(7000)
            }
            var bar = Finger(0f, 0f, 0f)
            var movies = 0
            scenario.onActivity { a ->
                fakeBars(a)
                val tabs = a.navigationBar.visibleIds
                movies = tabs.indexOf(R.id.nav_movies)
                bar = fingerOn(a, tabs.size)
                bar.down(a, movies.toFloat())
            }
            for (i in 1..12) scenario.onActivity { a -> bar.move(a, movies + 0.6f * i / 12f) }
            scenario.onActivity { a ->
                assertTrue(a.navigationBar.isGliding)
                Screens.captureNow(a, "glide_seen_cover_dark")
                bar.up(a, movies + 0.6f)
            }
            Screens.settle(1500)
            scenario.onActivity { atRest(it) }
        }
    }

    private fun glide(name: String, iptv: Boolean) {
        Screens.watchdog("glide_$name", 400)
        if (iptv) Screens.seedIptvPlaylist() else Screens.seedStremioProfile()
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(6000)
            android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f)
            scenario.onActivity { a ->
                android.provider.Settings.Global.putFloat(a.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
                fakeBars(a)
                Screens.captureNow(a, "glide_bar_${name}_dark")
            }
            var bar = Finger(0f, 0f, 0f)
            var tabs = emptyList<Int>()
            scenario.onActivity { a ->
                tabs = a.navigationBar.visibleIds
                bar = fingerOn(a, tabs.size)
            }
            val series = tabs.indexOf(R.id.nav_series)

            // From Home, half way between two tabs further on.
            scenario.onActivity { a -> bar.down(a, 0f) }
            for (i in 1..12) scenario.onActivity { a -> bar.move(a, (series - 0.5f) * i / 12f) }
            scenario.onActivity { a ->
                assertTrue("the bar follows the finger", a.navigationBar.isGliding)
                val at = a.navigationBar.glidePlace
                assertEquals("one to one with the finger (less the slop)", series - 0.5f, at, 0.35f)
                assertEquals("still Home underneath: nothing was switched", R.id.nav_home, a.section)
                Screens.captureNow(a, "glide_half_${name}_dark")
            }
            // On to Series, held a moment, let go.
            for (i in 1..6) scenario.onActivity { a -> bar.move(a, series - 0.5f + 0.7f * i / 6f) }
            repeat(12) { scenario.onActivity { a -> bar.move(a, series + 0.2f) } }
            scenario.onActivity { a -> bar.up(a, series + 0.2f) }
            Screens.settle(1500)
            scenario.onActivity { a ->
                assertFalse(a.navigationBar.isGliding)
                assertEquals("landed on Series", R.id.nav_series, a.section)
                assertEquals(R.id.nav_series, a.navigationBar.selected)
                assertEquals(series.toFloat(), a.navigationBar.glidePlace, 0.01f)
                atRest(a)
                Screens.captureNow(a, "glide_landed_${name}_dark")
            }

            // Past the last tab (Search): the selection gives way, the page stays, no keyboard.
            scenario.onActivity { a -> bar.down(a, series.toFloat()) }
            val last = tabs.lastIndex
            for (i in 1..12) scenario.onActivity { a -> bar.move(a, series + (last + 1.2f - series) * i / 12f) }
            scenario.onActivity { a ->
                assertEquals("held at the last tab", last.toFloat(), a.navigationBar.glidePlace, 0.01f)
                // Search's page was made just now, and asked the window for its real insets (none here).
                fakeBars(a)
                assertTrue("the field came with its page", field(a).isVisible)
                assertEquals(0f, field(a).translationX, 1f)
                assertEquals("nothing was switched yet", R.id.nav_series, a.section)
                Screens.captureNow(a, "glide_past_end_${name}_dark")
            }
            scenario.onActivity { a -> bar.up(a, last + 1.2f) }
            Screens.settle(1500)
            scenario.onActivity { a ->
                assertEquals("Search", R.id.nav_search_results, a.section)
                atRest(a)
                fakeBars(a)
                Screens.captureNow(a, "glide_search_${name}_dark")
            }

            // A tap on Home: the two pages slide side by side, Search's field on its page.
            scenario.onActivity { a -> bar.down(a, 0f); bar.up(a, 0f) }
            midSlide(scenario, "glide_tap_${name}_dark", to = R.id.nav_home, from = R.id.nav_search_results) { a, _, left ->
                assertEquals("the field leaves on its page", left.translationX, field(a).translationX, 0.5f)
                assertTrue(field(a).isVisible)
            }
            Screens.settle(1500)
            scenario.onActivity { a ->
                assertEquals(R.id.nav_home, a.section)
                atRest(a)
            }

            // And back to Search by a tap: the field comes in on its page.
            scenario.onActivity { a -> bar.down(a, last.toFloat()); bar.up(a, last.toFloat()) }
            midSlide(scenario, "glide_tap_search_${name}_dark", to = R.id.nav_search_results, from = R.id.nav_home) { a, coming, _ ->
                assertEquals("the field comes on its page", coming.translationX, field(a).translationX, 0.5f)
                assertTrue(field(a).isVisible)
            }
            Screens.settle(1500)
            scenario.onActivity { a ->
                assertEquals(R.id.nav_search_results, a.section)
                atRest(a)
                bar.down(a, 0f)
                bar.up(a, 0f)
            }
            Screens.settle(1500)

            // The page picked again mid-glide (a notification, a link): it is never left hidden.
            scenario.onActivity { a -> bar.down(a, 0f) }
            for (i in 1..8) scenario.onActivity { a -> bar.move(a, 1.4f * i / 8f) }
            scenario.onActivity { a -> a.select(R.id.nav_home, fromUser = false) }
            scenario.onActivity { a -> bar.up(a, 1.4f) }
            Screens.settle(1500)
            scenario.onActivity { a ->
                assertEquals(R.id.nav_home, a.section)
                assertEquals(R.id.nav_home, a.navigationBar.selected)
                assertEquals(0f, a.navigationBar.glidePlace, 0.01f)
                atRest(a)
            }
        }
    }

    private fun pages(a: MainActivity): List<Pair<String, View>> =
        a.supportFragmentManager.fragments.mapNotNull { f -> f.tag?.takeIf { it.startsWith("section_") }?.let { t -> f.view?.let { t to it } } }

    /** One page on screen, in its place; every other one hidden and in its place too. */
    private fun atRest(a: MainActivity) {
        val all = pages(a)
        assertEquals("one page on screen", listOf("section_${a.section}"), all.filter { it.second.visibility == View.VISIBLE }.map { it.first })
        for ((tag, v) in all) assertEquals("$tag in its place", 0f, v.translationX, 0f)
        assertEquals("Search's field only on Search", a.section == R.id.nav_search_results, field(a).isVisible)
        assertEquals("the field in its place", 0f, field(a).translationX, 0f)
    }

    private fun field(a: MainActivity): View = SearchPill.of(a)!!.view

    /** Runs a tap's slide to about its middle: both pages on screen, side by side; then a picture. */
    private fun midSlide(scenario: ActivityScenario<MainActivity>, shot: String, to: Int, from: Int, check: (MainActivity, View, View) -> Unit) {
        var mid = false
        for (frame in 0 until 60) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            scenario.onActivity { a ->
                val w = a.window.decorView.width
                val all = pages(a).toMap()
                val coming = all["section_$to"]
                val left = all["section_$from"]
                if (coming != null && left != null && kotlin.math.abs(coming.translationX) in 0.2f * w..0.75f * w) {
                    assertEquals("the page left is still there to see", View.VISIBLE, left.visibility)
                    check(a, coming, left)
                    Screens.captureNow(a, shot)
                    mid = true
                }
            }
            if (mid) break
        }
        assertTrue("a tap slides the pages", mid)
    }

    private fun fingerOn(a: MainActivity, tabs: Int): Finger {
        val d = a.resources.displayMetrics.density
        val w = a.floatingBar.width / d
        val tab = NavMetrics.tabWidthDp(w, tabs)
        val first = (w - NavMetrics.barWidthDp(w, tabs)) / 2f + NavMetrics.PAD_DP + tab / 2f
        return Finger(first * d, tab * d, NavMetrics.BAR_DP / 2f * d)
    }

    /** A finger on the bar, in tabs from the first one's middle. */
    private class Finger(val first: Float, val tab: Float, val y: Float) {
        private var t0 = 0L
        private var t = 0L

        fun down(a: MainActivity, at: Float) {
            t0 = android.os.SystemClock.uptimeMillis()
            t = t0
            send(a, MotionEvent.ACTION_DOWN, at)
        }

        fun move(a: MainActivity, at: Float) = send(a, MotionEvent.ACTION_MOVE, at)

        fun up(a: MainActivity, at: Float) = send(a, MotionEvent.ACTION_UP, at)

        private fun send(a: MainActivity, action: Int, at: Float) {
            if (action != MotionEvent.ACTION_DOWN) t += 16
            val e = MotionEvent.obtain(t0, t, action, first + at * tab, y, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            a.floatingBar.dispatchTouchEvent(e)
            e.recycle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        }
    }
}
