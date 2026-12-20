package com.fahadali.lumora.screens

import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.main.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every main tab, top and one screen down, cover screen, dark, under the Fold's status and gesture
 * bars ([fakeBars]): what sits under the status bar is part of what these check.
 *
 * Round 2 (critics): a batch run once captured every tab from a shell frozen at its first frame
 * (Home lit on the Library page, IPTV's six tabs on a Stremio profile, the page at its 40% rise-in,
 * a blank Library). Each capture now first waits until the bar as DRAWN (its Compose semantics, not
 * only the activity's state) lights the tab that was selected, and fails loudly if it never does,
 * so a stale screen can't pass for a design defect again.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class TabsScreenTest {
    @Test fun tabsCoverDark() {
        Screens.watchdog("tabs", 400)
        Screens.seedStremioProfile()
        // The launch needs free-running frames (Screens.settle pauses them from its first call on).
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(5000)
            scenario.onActivity { a ->
                val tabs = a.navigationBar.visibleIds
                assertFalse("Stremio without TV catalogs: no Live TV ($tabs)", R.id.nav_live in tabs)
                assertTrue("Home, Library and Search at least: $tabs", tabs.containsAll(listOf(R.id.nav_home, R.id.nav_library, R.id.nav_search)))
            }
            for ((id, name) in listOf(R.id.nav_movies to "movies", R.id.nav_series to "series", R.id.nav_library to "library", R.id.nav_search to "search")) {
                scenario.onActivity { it.select(id) }
                Screens.settle(4000)
                scenario.onActivity { fakeBars(it) }
                Screens.settle(400)
                awaitBar(scenario, id, liveShown = false)
                if (id == R.id.nav_library) {
                    // This profile's library is empty: its empty state, once (nothing scrolls). The
                    // tab with something in every section is libraryCoverDark's tab_library_*.
                    scenario.onActivity { Screens.capture(it, "tab_library_empty_cover_dark") }
                    continue
                }
                scenario.onActivity { Screens.capture(it, "tab_${name}_cover_dark_1") }
                scenario.onActivity { a ->
                    a.window.decorView.findAllRecyclers().maxByOrNull { it.height }
                        ?.scrollBy(0, (a.resources.displayMetrics.heightPixels * 0.8).toInt())
                }
                Screens.settle(2500)
                scenario.onActivity { fakeBars(it) }
                Screens.settle(400)
                scenario.onActivity { Screens.capture(it, "tab_${name}_cover_dark_2") }
                scrolledCaptures(scenario, name)
            }
        }
    }

    /**
     * The Library tab with something in every section (Screens.seedLibrary): the Continue card and
     * More to continue, New episodes, My List with its Movies | Series toggle and sort, Coming up,
     * Watched and the Downloads card; top, one screen down and mid-scroll. Round 3 critics: the four
     * Library renders were byte-identical pictures of an empty library, so none of those parts was
     * ever seen. Fails when the page shows its empty state or no section.
     */
    @Test fun libraryCoverDark() {
        Screens.watchdog("tabs_library", 400)
        // Not always the first test of this class's JVM: Compose's dispatcher may be left stuck.
        Screens.unstickCompose()
        val pid = Screens.seedStremioProfile()
        Screens.seedLibrary(pid)
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(5000)
            scenario.onActivity { it.select(R.id.nav_library) }
            Screens.settleCompose(4000)
            scenario.onActivity { fakeBars(it) }
            Screens.settle(400)
            awaitBar(scenario, R.id.nav_library, liveShown = false)
            awaitSections(scenario)
            // Drawn directly (captureNow), as Home's and Live TV's: Roborazzi's Espresso capture waited
            // for an idle main thread the filled Compose page never gives it under Robolectric (it
            // hung here for good in the round 4 batch, hang-tabs_library.txt).
            scenario.onActivity { Screens.captureNow(it, "tab_library_cover_dark_1") }
            // One screen down: the page is Compose (its LazyColumn), not a RecyclerView.
            scenario.onActivity { a -> scrollMid(a, a.resources.displayMetrics.heightPixels * 0.8f) }
            Screens.settleCompose(2500)
            scenario.onActivity { fakeBars(it) }
            Screens.settle(400)
            scenario.onActivity { Screens.captureNow(it, "tab_library_cover_dark_2") }
            scrolledCaptures(scenario, "library", now = true)
        }
    }

    /**
     * W3-POLISH-A: the ONE top treatment mid-scroll, one and two screens down, with the strip and the
     * bar out (a scroll up brings them back): the protection's fade / band only, no shade of the
     * avatar's own; the bar's fill fading up into the page. Back to the top after.
     */
    private fun scrolledCaptures(scenario: ActivityScenario<MainActivity>, name: String, now: Boolean = false) {
        scenario.onActivity { a -> scrollTop(a) }
        Screens.settle(1200)
        for (n in 1..2) {
            scenario.onActivity { a -> scrollMid(a, a.resources.displayMetrics.heightPixels.toFloat()) }
            Screens.settle(1500)
            scenario.onActivity { a -> barsOut(a) }
            Screens.settle(900)
            scenario.onActivity { fakeBars(it) }
            Screens.settle(400)
            scenario.onActivity {
                if (now) Screens.captureNow(it, "tab_${name}_cover_dark_scroll$n")
                else Screens.capture(it, "tab_${name}_cover_dark_scroll$n")
            }
        }
        scenario.onActivity { a -> scrollTop(a) }
        Screens.settle(800)
    }

    /**
     * Waits (up to ~8 s) until the Library page draws its sections (More to continue, New episodes or
     * My List, and a scroller), then checks it isn't its empty state: a seed that didn't take fails
     * here, loudly, instead of passing an empty library off as the filled one. W6-DLVISIBLE put
     * Downloads (four seeded rows) first, so on the cover screen the top shows Downloads and the
     * Continue card's "More to continue" and New episodes / My List are below the fold; the
     * Downloads header alone doesn't count (it comes from the downloads seed, not seedLibrary).
     */
    private fun awaitSections(scenario: ActivityScenario<MainActivity>) {
        var texts: List<String> = emptyList()
        var want: List<String> = emptyList()
        var empty = ""
        var scrolls = false
        for (attempt in 0 until 40) {
            scenario.onActivity { a ->
                want = listOf(
                    a.getString(R.string.cine_lib_more_to_continue),
                    a.getString(R.string.r2e_new_title),
                    a.getString(R.string.my_list),
                )
                empty = a.getString(R.string.r2l_empty_title)
                texts = pageTexts(a)
                scrolls = scrollers(a).isNotEmpty()
            }
            if (scrolls && want.any { w -> texts.any { w in it } }) break
            Screens.settleCompose(200)
        }
        assertFalse("the Library shows its empty state (texts: $texts)", texts.any { empty in it })
        assertTrue("the Library draws its sections ($want; texts: $texts)", scrolls && want.any { w -> texts.any { w in it } })
    }

    /** Every text the page on show draws (its Compose views' semantics, unmerged). */
    private fun pageTexts(a: MainActivity): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                for (n in v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)) {
                    n.config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        return out
    }

    /** IPTV (Screens.seedIptvPlaylist): Live TV and the guide, under the same bars. */
    @Test fun iptvTabsCoverDark() {
        Screens.watchdog("tabs_iptv", 400)
        Screens.seedIptvPlaylist()
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(5000)
            for ((id, name) in listOf(R.id.nav_live to "live", R.id.nav_guide to "guide")) {
                scenario.onActivity { it.select(id) }
                Screens.settle(4000)
                scenario.onActivity { fakeBars(it) }
                // The guide lights Live TV (it is opened from there).
                awaitBar(scenario, if (id == R.id.nav_guide) R.id.nav_live else id, liveShown = true)
                scenario.onActivity { Screens.captureNow(it, "tab_${name}_cover_dark_1") }
                scenario.onActivity { a ->
                    a.window.decorView.findAllRecyclers().maxByOrNull { it.height }
                        ?.scrollBy(0, (a.resources.displayMetrics.heightPixels * 0.8).toInt())
                }
                Screens.settle(2500)
                scenario.onActivity { fakeBars(it) }
                scenario.onActivity { Screens.captureNow(it, "tab_${name}_cover_dark_2") }
            }
        }
    }

    /** The page on show scrolled by [dy] px: its biggest Compose vertical scroller (semantics), else its biggest RecyclerView. */
    private fun scrollMid(a: MainActivity, dy: Float) {
        val node = scrollers(a).maxByOrNull { it.boundsInWindow.width * it.boundsInWindow.height }
        val by = node?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsActions.ScrollBy)
        if (by != null) by.action?.invoke(0f, dy)
        else a.window.decorView.findAllRecyclers().filter { it.isShown }.maxByOrNull { it.height }?.scrollBy(0, dy.toInt())
    }

    /** Back to the page's top (its scroller's first item). */
    private fun scrollTop(a: MainActivity) {
        val node = scrollers(a).maxByOrNull { it.boundsInWindow.width * it.boundsInWindow.height }
        node?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsActions.ScrollToIndex)?.action?.invoke(0)
            ?: a.window.decorView.findAllRecyclers().filter { it.isShown }.forEach { it.scrollToPosition(0) }
    }

    /** The bar and the top strip out again, as a small scroll up brings them (the page stays where it is). */
    private fun barsOut(a: MainActivity) {
        com.fahadali.lumora.ui.common.FloatingBarHider.of(a.floatingBar).show()
        a.topStrip.setScrollHidden(false)
    }

    /** Vertical scrollers of the page on show (laid out first: Robolectric draws no frames of its own). */
    private fun scrollers(a: MainActivity): List<androidx.compose.ui.semantics.SemanticsNode> {
        val out = ArrayList<androidx.compose.ui.semantics.SemanticsNode>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).filter { n ->
                    n.boundsInWindow.width > 0f &&
                        n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null &&
                        n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) != null
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        return out
    }

    /**
     * Waits (up to 6 s of frames) until the bar's composition lights [tab] and shows Live TV only
     * when [liveShown]; then checks the activity's own state agrees.
     */
    private fun awaitBar(scenario: ActivityScenario<MainActivity>, tab: Int, liveShown: Boolean) {
        var drawn: Pair<List<String>, List<String>> = emptyList<String>() to emptyList()
        var want = ""
        var live = ""
        for (attempt in 0 until 30) {
            scenario.onActivity { a ->
                want = a.getString(labelOf(tab))
                live = a.getString(R.string.tab_live)
                drawn = barSemantics(a.floatingBar)
            }
            if (drawn.second == listOf(want) && (live in drawn.first) == liveShown) break
            Screens.settle(200)
        }
        scenario.onActivity { a ->
            assertEquals("the activity's lit tab", tab, a.navigationBar.selected)
        }
        assertEquals("the bar as drawn lights '$want' (tabs drawn: ${drawn.first})", listOf(want), drawn.second)
        assertEquals("Live TV drawn in the bar (tabs drawn: ${drawn.first})", liveShown, live in drawn.first)
    }

    private fun labelOf(tab: Int) = when (tab) {
        R.id.nav_home -> R.string.nav_home
        R.id.nav_live -> R.string.tab_live
        R.id.nav_movies -> R.string.tab_movies
        R.id.nav_series -> R.string.tab_series
        R.id.nav_library -> R.string.library
        else -> R.string.search
    }

    /** The bar's tabs as composed: every tab's label, and the labels of the selected ones. */
    private fun barSemantics(bar: View): Pair<List<String>, List<String>> {
        val all = ArrayList<String>()
        val lit = ArrayList<String>()
        fun walk(v: View) {
            if (v is ViewRootForTest) {
                for (n in v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)) {
                    val selected = n.config.getOrNull(SemanticsProperties.Selected) ?: continue
                    val text = n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text }
                    all += text
                    if (selected) lit += text
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(bar)
        return all to lit
    }
}
