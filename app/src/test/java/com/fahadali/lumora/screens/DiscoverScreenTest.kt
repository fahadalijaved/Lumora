package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ViewModelProvider
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.browse.DiscoverActivity
import com.fahadali.lumora.ui.browse.DiscoverPage
import com.fahadali.lumora.ui.browse.DiscoverScreen
import com.fahadali.lumora.ui.browse.DiscoverTile
import com.fahadali.lumora.ui.browse.DiscoverViewModel
import com.fahadali.lumora.ui.m3e.LumoraTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Discover in Material 3 Expressive (W1-DISCOVER), cover screen and unfolded, dark, on a Stremio
 * profile with Cinemeta from the recorded fixtures: the loaded grid; the type and catalog dropdowns
 * and the genre sheet; a genre picked, then the page recreated from its saved state with the sheet
 * open (the genre and the open sheet are kept); the grid's foot loading the next page and failing it (Try again);
 * the page's error (a genre the fixtures don't have); the empty answer and the profile with no
 * catalog addon; a long-press menu with its trailer-moment ghost placed at the tile.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class DiscoverScreenTest {

    // ── The grid, and a long press ──

    @Test fun gridCover() = grid("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun gridUnfolded() = grid("unfolded")

    private fun grid(size: String) {
        Screens.watchdog("discover_grid_$size", 300)
        val pid = Screens.seedStremioProfile()
        discover(pid) { _, activity ->
            waitFor(10_000) { tiles(activity).size >= 3 }
            // The posters decode slowly here: time for the first screenful.
            Screens.settle(7000)
            capture(activity, "discover_grid_${size}_dark")
            assertTrue("the grid shows posters: ${dump(activity)}", tiles(activity).size >= 3)

            // A long press: the still menu at the tile, the moment's ghost at the same spot.
            val tile = tiles(activity)[1]
            val at = tile.boundsInWindow
            tile.config[SemanticsActions.OnLongClick].action?.invoke()
            Screens.settle(1500)
            val texts = popupTexts(activity)
            capture(activity, "discover_long_press_${size}_dark")
            assertTrue("the poster's menu is up: $texts", activity.getString(R.string.play) in texts)
            val ghost = ghostOf(activity)
            assertNotNull("the moment's ghost is placed", ghost)
            val g = IntArray(2).also { ghost!!.getLocationInWindow(it) }
            assertTrue("the ghost is at the tile (${g.toList()} vs $at)", abs(g[0] - at.left) <= 2f && abs(g[1] - at.top) <= 2f)
            assertTrue("the ghost is the tile's size", abs(ghost!!.width - at.width) <= 2f && abs(ghost.height - at.height) <= 2f)
        }
    }

    // ── The filters: dropdowns, the genre sheet, a pick, a recreate ──

    @Test fun filtersCover() = filters("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun filtersUnfolded() = filters("unfolded")

    private fun filters(size: String) {
        Screens.watchdog("discover_filters_$size", 400)
        val pid = Screens.seedStremioProfile()
        discover(pid) { page, first ->
            waitFor(10_000) { tiles(first).isNotEmpty() }
            Screens.settle(1500)
            val movies = first.getString(R.string.tab_movies)

            // The type: an M3 dropdown at its chip.
            click(first, movies, inPopup = false)
            Screens.settle(1200)
            assertTrue("the type menu is up", first.getString(R.string.tab_series) in popupTexts(first))
            capture(first, "discover_type_menu_${size}_dark")
            click(first, movies, inPopup = true) // the one in use: closes, nothing changes
            Screens.settle(1000)

            // The catalog: every catalog of this type.
            click(first, "Popular · Cinemeta", inPopup = false)
            Screens.settle(1200)
            assertTrue("the catalog menu lists New", popupTexts(first).any { it.startsWith("New") })
            capture(first, "discover_catalog_menu_${size}_dark")
            click(first, "Popular · Cinemeta", inPopup = true)
            Screens.settle(1000)

            // The genre: the kit's sheet, "All genres" first.
            click(first, first.getString(R.string.discover_genre), inPopup = false)
            Screens.settle(2000)
            assertTrue("the genre sheet is up", first.getString(R.string.discover_all_genres) in popupTexts(first))
            capture(first, "discover_genre_sheet_${size}_dark")
            // Thriller is far down the list: the sheet's list scrolled to it first.
            val row = 1 + vm(first).selection.value.filter!!.options.indexOf("Thriller")
            popups(first).flatMap { nodesIn(it, merged = false) }
                .first { SemanticsActions.ScrollToIndex in it.config }
                .config[SemanticsActions.ScrollToIndex].action?.invoke(row)
            Screens.settle(1000)
            click(first, "Thriller", inPopup = true)
            Screens.settle(2000)
            assertEquals("Thriller", vm(first).selection.value.value)
            waitFor(10_000) { tiles(first).isNotEmpty() }
            Screens.settle(2500)
            capture(first, "discover_thriller_${size}_dark")

            // The genre sheet open again, then the page recreated from its saved state (a fold, or
            // a restore after the process went): the genre and the open sheet are kept.
            // The sheet starts with the checked row in view, so "All genres" (far above Thriller)
            // isn't composed: the sheet is told by its title and its checked row.
            val genreTitle = first.getString(R.string.discover_genre)
            fun sheetUp(a: Activity) = popupTexts(a).let { genreTitle in it && "Thriller" in it }
            click(first, "Thriller", inPopup = false)
            waitFor(5_000) { sheetUp(first) }
            assertTrue("the genre sheet is open: ${popupTexts(first)}", sheetUp(first))
            val second = recreate(page)
            Screens.settle(2500)
            assertTrue("a new activity", second !== first)
            assertEquals("the genre is kept", "Thriller", vm(second).selection.value.value)
            waitFor(5_000) { sheetUp(second) }
            assertTrue("the open sheet is open again: ${popupTexts(second)}", sheetUp(second))
            capture(second, "discover_recreated_sheet_${size}_dark")
        }
    }

    // ── The grid's foot: the next page loading, then failing ──

    @Test fun footerCover() = footer("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun footerUnfolded() = footer("unfolded")

    private fun footer(size: String) {
        Screens.watchdog("discover_footer_$size", 400)
        val pid = Screens.seedStremioProfile()
        // The second page (skip=49) isn't recorded: held back a while (the loading foot), then a 404.
        FixtureInterceptor.delayFor = { url -> if ("skip" in url.encodedPath) 7_000L else 0L }
        try {
            discover(pid) { _, activity ->
                waitFor(10_000) { tiles(activity).isNotEmpty() }
                Screens.settle(1500)
                // Down to the foot, a screenful at a time (the next page is held back meanwhile).
                val loadingMore = activity.getString(R.string.discover_loading_more)
                for (step in 0 until 24) {
                    if (has(activity, loadingMore)) break
                    gridNode(activity)?.config?.get(SemanticsActions.ScrollBy)?.action?.invoke(0f, activity.window.decorView.height * 0.8f)
                    Screens.settle(250)
                }
                Screens.settle(800)
                capture(activity, "discover_footer_loading_${size}_dark")
                val range = gridNode(activity)?.config?.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                assertTrue(
                    "the foot is loading (scrolled ${range?.value?.invoke()} of ${range?.maxValue?.invoke()}): ${dump(activity)}",
                    has(activity, loadingMore),
                )
                waitFor(12_000) { has(activity, activity.getString(R.string.discover_load_more_failed)) }
                Screens.settle(800)
                capture(activity, "discover_footer_error_${size}_dark")
                assertTrue("the foot failed: ${dump(activity)}", has(activity, activity.getString(R.string.discover_load_more_failed)))
                assertTrue("with Try again", has(activity, activity.getString(R.string.discover_try_again)))
            }
        } finally {
            FixtureInterceptor.delayFor = { 0L }
        }
    }

    // ── The page's error: a genre the fixtures don't have (a 404) ──

    @Test fun errorCover() = error("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun errorUnfolded() = error("unfolded")

    private fun error(size: String) {
        Screens.watchdog("discover_error_$size", 300)
        val pid = Screens.seedStremioProfile()
        discover(pid, genre = "Action") { _, activity ->
            waitFor(10_000) { has(activity, activity.getString(R.string.discover_error)) }
            Screens.settle(1000)
            capture(activity, "discover_error_${size}_dark")
            assertTrue("the error: ${dump(activity)}", has(activity, activity.getString(R.string.discover_error)))
            assertTrue("with Try again", has(activity, activity.getString(R.string.discover_try_again)))
        }
    }

    // ── Empty, and no catalog addon ──

    @Test fun emptyCover() = empty("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun emptyUnfolded() = empty("unfolded")

    private fun empty(size: String) {
        Screens.watchdog("discover_empty_$size", 300)
        val pid = Screens.seedStremioProfile()
        // The fixtures have no empty catalog: the page itself, on an answer that is empty to its end.
        val sources = Screens.app().stremioFor(pid).discoverSources(Stremio.TYPE_MOVIE)
        val popular = sources.first { it.catalog.id == "top" }
        val genre = popular.extraDefs.first { it.name == "genre" }
        DiscoverEmptyHost.selection = DiscoverViewModel.Selection(Stremio.TYPE_MOVIE, sources, popular, genre, "Thriller")
        DiscoverEmptyHost.playlistId = pid
        register()
        val controller = Robolectric.buildActivity(DiscoverEmptyHost::class.java).setup()
        try {
            Screens.settle(2500)
            val activity = controller.get()
            capture(activity, "discover_empty_${size}_dark")
            assertTrue("the empty state: ${dump(activity)}", has(activity, activity.getString(R.string.discover_empty, "Thriller")))
            assertTrue("back to all genres", has(activity, activity.getString(R.string.discover_all_genres)))
        } finally {
            runCatching { controller.pause().stop().destroy() }
            Screens.settle(500)
        }
    }

    @Test fun noSourcesCover() = noSources("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun noSourcesUnfolded() = noSources("unfolded")

    private fun noSources(size: String) {
        Screens.watchdog("discover_no_sources_$size", 300)
        // A Stremio profile with no addon at all (ensureDefaults never ran).
        val pid = runBlocking {
            val app = Screens.app()
            val p = app.repository.createStremioProfile("Kids")
            app.settings.prefs.edit().putBoolean("ask_source_at_start", false).commit()
            app.stremioProfiles.lastProfile = p.id
            app.settings.activePlaylistId = p.id
            p.id
        }
        discover(pid) { _, activity ->
            Screens.settle(2500)
            assertTrue("nothing to browse", has(activity, activity.getString(R.string.discover_no_sources)))
            assertTrue("Add addon", has(activity, activity.getString(R.string.discover_m3e_add_addon)))
            capture(activity, "discover_no_sources_${size}_dark")
        }
    }

    // ── Helpers ──

    /** A page and the controller that runs it (a recreate swaps the controller). */
    private class Page(val intent: Intent, var controller: ActivityController<DiscoverActivity>)

    private fun discover(pid: Long, genre: String? = null, block: (Page, AppCompatActivity) -> Unit) {
        val intent = DiscoverActivity.intent(Screens.app(), pid, Stremio.TYPE_MOVIE, genre = genre)
        val page = Page(intent, Robolectric.buildActivity(DiscoverActivity::class.java, intent).setup())
        try {
            Screens.settle(2000)
            block(page, page.controller.get())
        } finally {
            runCatching { page.controller.pause().stop().destroy() }
            Screens.settle(500)
        }
    }

    /**
     * The page recreated from its saved state, as after a fold or a restore: the state saved, the
     * page gone, a new one made from that state (ActivityScenario.recreate under Robolectric 4.17
     * finds no view root for the new window: an NPE in ActivityController.windowFocusChanged). The
     * view model goes too, the harder case: the choices come back from its saved state, the open
     * sheet from the page's.
     */
    private fun recreate(page: Page): AppCompatActivity {
        val state = Bundle()
        val old = page.controller.get()
        page.controller.saveInstanceState(state)
        page.controller.pause().stop().destroy()
        // The system takes the old window away (Robolectric doesn't): its composition and the
        // sheets it opened go with it.
        runCatching { old.windowManager.removeViewImmediate(old.window.decorView) }
        Screens.settle(300)
        page.controller = Robolectric.buildActivity(DiscoverActivity::class.java, page.intent).setup(state)
        return page.controller.get()
    }

    /** Every window laid out (Robolectric never draws one, Compose lays out in its draw), then the picture. */
    private fun capture(activity: Activity, name: String) {
        repeat(2) {
            for (r in roots()) nodesIn(r)
            Screens.settle(300)
        }
        // Every window: the menus and the sheet are windows of their own.
        Screens.captureWindows(activity, name)
    }

    private fun vm(activity: AppCompatActivity): DiscoverViewModel = ViewModelProvider(activity)[DiscoverViewModel::class.java]

    /** Every window root of the app (the activity's, popups, sheets). */
    private fun roots(): List<View> {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
        return names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? View }
            .filter { it.isAttachedToWindow && it.width > 0 && it.height > 0 }
    }

    /** The Compose nodes under [root] (merged: a chip or a tile is one node with its words), freshly laid out. */
    private fun nodesIn(root: View, merged: Boolean = true): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                // Laid out first, as compose-ui-test does: Robolectric never draws a window, and
                // Compose lays out what only asked for a redraw (a lazy grid scrolled) in its draw.
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = merged)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun popups(activity: Activity): List<View> = roots().filter { it !== activity.window.decorView }

    private fun texts(n: SemanticsNode): List<String> =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    /** Every text in the windows over the activity (menus, sheets). */
    private fun popupTexts(activity: Activity): List<String> =
        popups(activity).flatMap { nodesIn(it, merged = false) }.flatMap { texts(it) }

    /** What the page holds, for a failed check: its long-pressable tiles and its words. */
    private fun dump(activity: Activity): String {
        val all = nodesIn(activity.window.decorView, merged = false)
        val words = all.flatMap { texts(it) }.distinct().take(40)
        val tiles = nodesIn(activity.window.decorView).filter { SemanticsActions.OnLongClick in it.config }
        return "destroyed=${activity.isDestroyed} shown=${activity.window.decorView.isShown} nodes=${all.size} " +
            "tiles=${tiles.size} ${tiles.take(4).map { it.boundsInWindow }} h=${activity.window.decorView.height} words=$words"
    }

    /** Whether the activity's own window says [text] (a node's text or description). */
    private fun has(activity: Activity, text: String): Boolean =
        nodesIn(activity.window.decorView, merged = false).any { n -> texts(n).any { it == text } }

    /** The poster tiles on screen (they take a long press), top-left first. */
    private fun tiles(activity: Activity): List<SemanticsNode> {
        val h = activity.window.decorView.height
        return nodesIn(activity.window.decorView)
            .filter { SemanticsActions.OnLongClick in it.config && it.size.width > 0 && it.boundsInWindow.top >= 0f && it.boundsInWindow.bottom <= h }
            .sortedWith(compareBy({ it.boundsInWindow.top }, { it.boundsInWindow.left }))
    }

    /** The poster grid (the lazy grid: it scrolls to an index). */
    private fun gridNode(activity: Activity): SemanticsNode? =
        nodesIn(activity.window.decorView, merged = false).firstOrNull { SemanticsActions.ScrollToIndex in it.config }

    /** Taps the node that says [text]: in a window over the page ([inPopup]), else on the page. */
    private fun click(activity: Activity, text: String, inPopup: Boolean) {
        val pool = if (inPopup) popups(activity).flatMap { nodesIn(it) } else nodesIn(activity.window.decorView)
        // The lowest one: the bar's title says "Movies" too (a tap on it goes back to the top), the
        // chip under it is the one meant.
        val node = pool.filter { n -> SemanticsActions.OnClick in n.config && texts(n).any { it == text } }
            .maxByOrNull { it.boundsInWindow.top }
        assertNotNull("nothing says \"$text\" (${if (inPopup) "popup" else "page"})", node)
        node!!.config[SemanticsActions.OnClick].action?.invoke()
    }

    /** The long press's ghost: a plain View in the page's content, where a moment would grow from. */
    private fun ghostOf(activity: Activity): View? {
        val content = activity.findViewById<FrameLayout>(android.R.id.content)
        return (0 until content.childCount).map { content.getChildAt(it) }.firstOrNull { it.javaClass == View::class.java }
    }

    private fun waitFor(ms: Long, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            Screens.settle(200)
            if (done()) return
        }
    }

    /** [DiscoverEmptyHost] is the test's own: the package manager learns of it (with Lumora's theme). */
    private fun register() {
        val app = Screens.app()
        shadowOf(app.packageManager).addOrUpdateActivity(
            ActivityInfo().apply {
                name = DiscoverEmptyHost::class.java.name
                packageName = app.packageName
                theme = R.style.Theme_Lumora
            },
        )
    }
}

/**
 * Discover's page on an answer that is empty to its end ([selection]: Popular · Cinemeta, Thriller),
 * as DiscoverActivity shows it: the recorded fixtures have no empty catalog.
 */
class DiscoverEmptyHost : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Lumora)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val sel = selection!!
        val page = DiscoverPage(playlistId, { null }, {}, {}, {})
        val ended = LoadStates(
            refresh = LoadState.NotLoading(endOfPaginationReached = false),
            prepend = LoadState.NotLoading(endOfPaginationReached = true),
            append = LoadState.NotLoading(endOfPaginationReached = true),
        )
        val pages = flowOf(PagingData.from(emptyList<DiscoverTile>(), sourceLoadStates = ended))
        setContent {
            LumoraTheme {
                DiscoverScreen(this, sel, page, pages.collectAsLazyPagingItems(), asked = null) { finish() }
            }
        }
    }

    companion object {
        var selection: DiscoverViewModel.Selection? = null
        var playlistId: Long = 0
    }
}
