package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.SORT_AZ
import com.fahadali.lumora.data.db.FavoriteEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.channels.ChannelsActivity
import com.fahadali.lumora.ui.channels.ChannelsViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Channels in Material 3 Expressive (W1-CHANNELS), cover screen and unfolded, dark:
 *
 * - a Stremio profile's My List grid (films and series, from the recorded Cinemeta fixtures), its
 *   sort menu, the page recreated with the menu open (it opens again), a sort picked, and a
 *   poster's long-press menu with its trailer-moment ghost at the tile;
 * - an IPTV playlist's live list (Screens.seedIptvPlaylist: logos, what's on now, favourites), the
 *   category sheet, a category picked, and a row's long-press menu;
 * - a category grid (EN | Action) with its filter row, the search with typed text, the page
 *   recreated (the search and what was typed are kept), and a search that finds nothing;
 * - the multi-view picker: it opens with the search, a typed name, and a tap answers RESULT_OK with
 *   the picked channel's id;
 * - every empty state: favourites, live, a film category, everything watched, an empty My List.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class ChannelsScreenTest {

    // ── My List (Stremio): the grid, the sort menu, a recreate, a long press ──

    @Test fun myListCover() = myList("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun myListUnfolded() = myList("unfolded")

    private fun myList(size: String) {
        Screens.watchdog("channels_my_list_$size", 400)
        val pid = Screens.seedStremioProfile()
        favourite(pid, Kind.MOVIE, 6)
        favourite(pid, Kind.SERIES, 4)
        val intent = ChannelsActivity.intent(
            Screens.app(), pid, Kind.MOVIE, "My List", favoritesOnly = true, kinds = listOf(Kind.MOVIE, Kind.SERIES),
        )
        launch(intent) { page, first ->
            waitFor(10_000) { tiles(first).size >= 3 }
            Screens.settle(3000)
            assertTrue("My List shows its posters", tiles(first).size >= 3)
            assertTrue("its name is the bar's", has(first, first.getString(R.string.my_list)))
            capture(first, "channels_my_list_${size}_dark")

            // The sort: an M3 dropdown at its button, My List's own terms.
            click(first, first.getString(R.string.sort), inPopup = false)
            Screens.settle(1200)
            assertTrue("the sort menu is up", first.getString(R.string.r1_lib_sort_added) in popupTexts(first))
            capture(first, "channels_sort_menu_${size}_dark")

            // Recreated with the menu open: the menu opens again.
            val second = recreate(page)
            Screens.settle(2500)
            assertTrue("a new activity", second !== first)
            waitFor(5_000) { first.getString(R.string.r1_lib_sort_added) in popupTexts(second) }
            assertTrue("the sort menu is open again", second.getString(R.string.r1_lib_sort_added) in popupTexts(second))
            capture(second, "channels_sort_menu_recreated_${size}_dark")

            // A-Z picked: the grid in its new order.
            click(second, second.getString(R.string.sort_az), inPopup = true)
            Screens.settle(2500)
            assertEquals(SORT_AZ, vm(second).sortBy.value)
            waitFor(10_000) { tiles(second).size >= 3 }
            Screens.settle(1500)
            capture(second, "channels_my_list_az_${size}_dark")

            // A long press: the still menu at the tile, the moment's ghost at the same spot.
            val tile = tiles(second)[1]
            val at = tile.boundsInWindow
            tile.config[SemanticsActions.OnLongClick].action?.invoke()
            Screens.settle(1500)
            val texts = popupTexts(second)
            assertTrue("the poster's menu is up: $texts", second.getString(R.string.r1_lib_remove_my_list) in texts)
            val ghost = ghostOf(second)
            assertNotNull("the moment's ghost is placed", ghost)
            val g = IntArray(2).also { ghost!!.getLocationInWindow(it) }
            assertTrue("the ghost is at the tile (${g.toList()} vs $at)", abs(g[0] - at.left) <= 2f && abs(g[1] - at.top) <= 2f)
            capture(second, "channels_long_press_${size}_dark")
        }
    }

    // ── A live list (IPTV): rows, the category sheet, a category, a long press ──

    @Test fun liveCover() = live("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun liveUnfolded() = live("unfolded")

    private fun live(size: String) {
        Screens.watchdog("channels_live_$size", 400)
        val pid = Screens.seedIptvPlaylist()
        launch(ChannelsActivity.intent(Screens.app(), pid, Kind.LIVE, "Live TV")) { _, a ->
            waitFor(10_000) { has(a, "BBC One HD") }
            Screens.settle(3000)
            capture(a, "channels_live_${size}_dark")
            assertTrue("the live rows", has(a, "BBC Two HD"))
            assertTrue("what's on now (${texts(a)})", texts(a).any { it.startsWith("Now: ") })

            // The category sheet: All channels, then one group per provider prefix ("UK") with the
            // prefix stripped from its categories ("Sports"), each with its count.
            click(a, a.getString(R.string.all_categories), inPopup = false)
            Screens.settle(2500)
            val sheet = popupTexts(a)
            assertTrue("the category sheet is up: $sheet", a.getString(R.string.all_channels) in sheet && "UK" in sheet && "Sports" in sheet)
            capture(a, "channels_group_sheet_${size}_dark")
            click(a, "Sports", inPopup = true)
            Screens.settle(2500)
            assertEquals("UK | Sports", vm(a).group.value)
            waitFor(10_000) { has(a, "TNT Sports 1") }
            Screens.settle(1500)
            // The bar says the category as Live TV does: "Sports", its prefix "UK" as the subtitle,
            // never the provider's raw "UK | Sports" (that is only the filter key, above).
            assertTrue("the category is the bar's name (${texts(a)})", has(a, "Sports") && has(a, "UK"))
            assertTrue("no raw category name on the page", !has(a, "UK | Sports"))
            capture(a, "channels_live_group_${size}_dark")

            // A row's long press: the channel's actions at the row.
            val row = longPressables(a).first { n -> texts(n).any { it == "Sky Sports Premier League" } }
            row.config[SemanticsActions.OnLongClick].action?.invoke()
            Screens.settle(1500)
            val menu = popupTexts(a)
            assertTrue("the row's menu is up: $menu", a.getString(R.string.action_watch) in menu)
            capture(a, "channels_live_menu_${size}_dark")
        }
    }

    // ── A category grid: the filter row, the search, a recreate, nothing found ──

    @Test fun gridCover() = grid("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun gridUnfolded() = grid("unfolded")

    private fun grid(size: String) {
        Screens.watchdog("channels_grid_$size", 400)
        val pid = Screens.seedIptvPlaylist()
        val intent = ChannelsActivity.intent(Screens.app(), pid, Kind.MOVIE, "EN | Action", group = "EN | Action")
        launch(intent) { page, first ->
            waitFor(10_000) { tiles(first).size >= 3 }
            Screens.settle(3000)
            assertEquals("the category's three films", 3, tiles(first).size)
            assertTrue("the category is the bar's name, its prefix the subtitle (${texts(first)})", has(first, "Action") && has(first, "EN"))
            assertTrue("the Unwatched chip", has(first, first.getString(R.string.r3g_unwatched)))
            capture(first, "channels_category_grid_${size}_dark")

            // The search: the bar's own field, the filter row put away while it is open.
            click(first, first.getString(R.string.search), inPopup = false)
            Screens.settle(1200)
            type(first, "Pulp")
            Screens.settle(2000)
            assertEquals("Pulp", vm(first).query.value)
            waitFor(10_000) { tiles(first).size == 1 }
            Screens.settle(1500)
            capture(first, "channels_search_${size}_dark")
            assertEquals("one film matches (${texts(first)})", 1, tiles(first).size)

            // Recreated: still searching, with what was typed.
            val second = recreate(page)
            Screens.settle(2500)
            assertTrue("a new activity", second !== first)
            assertTrue("the search is open", vm(second).searching.value)
            assertEquals("what was typed is kept", "Pulp", fieldText(second))
            waitFor(10_000) { tiles(second).size == 1 }
            Screens.settle(1000)
            capture(second, "channels_search_recreated_${size}_dark")

            // Nothing matches: the search's own empty state.
            type(second, "zzzz")
            val none = second.getString(R.string.r2g_no_match, "zzzz")
            waitFor(10_000) { has(second, none) }
            Screens.settle(1000)
            assertTrue("no titles match", has(second, none))
            capture(second, "channels_empty_search_${size}_dark")
        }
    }

    // ── The multi-view picker ──

    @Test fun pickCover() = pick("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun pickUnfolded() = pick("unfolded")

    private fun pick(size: String) {
        Screens.watchdog("channels_pick_$size", 300)
        val pid = Screens.seedIptvPlaylist()
        val id = channelId(pid, "BBC News")
        val controller = Robolectric.buildActivity(ChannelsActivity::class.java, ChannelsActivity.pickIntent(Screens.app(), pid)).setup()
        try {
            Screens.settle(2500)
            val a = controller.get()
            assertTrue("the picker opens with the search", vm(a).searching.value)
            waitFor(10_000) { has(a, "BBC One HD") }
            type(a, "BBC")
            waitFor(10_000) { has(a, "BBC News") && !has(a, "ITV1 HD") }
            Screens.settle(2000)
            capture(a, "channels_pick_${size}_dark")
            click(a, "BBC News", inPopup = false)
            Screens.settle(800)
            assertTrue("the picker is done", a.isFinishing)
            val shadow = shadowOf(a)
            assertEquals(Activity.RESULT_OK, shadow.resultCode)
            assertEquals("the result carries the picked channel's id", id, shadow.resultIntent.getLongExtra(ChannelsActivity.RESULT_CHANNEL_ID, -1))
        } finally {
            runCatching { controller.pause().stop().destroy() }
            Screens.settle(500)
        }
    }

    // ── Every empty state ──

    @Test fun emptyCover() = empty("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun emptyUnfolded() = empty("unfolded")

    private fun empty(size: String) {
        Screens.watchdog("channels_empty_$size", 500)
        val app = Screens.app()
        val iptv = Screens.seedIptvPlaylist()

        // Live favourites with none here: how to add one (the heart beside a channel), and the way to
        // the channels (Browse channels).
        shot(ChannelsActivity.intent(app, iptv, Kind.LIVE, "Favourites", group = "Kids", favoritesOnly = true), "channels_empty_favourites_$size") { a ->
            has(a, a.getString(R.string.channels_no_favorites)) && has(a, a.getString(R.string.channels_no_favorites_hint)) &&
                has(a, a.getString(R.string.r2l_browse_channels))
        }
        // A live category with nothing in it.
        shot(ChannelsActivity.intent(app, iptv, Kind.LIVE, "Radio", group = "Radio"), "channels_empty_live_$size") { a ->
            has(a, a.getString(R.string.no_channels))
        }
        // A film category with nothing in it: its own words, not "No channels".
        shot(ChannelsActivity.intent(app, iptv, Kind.MOVIE, "Westerns", group = "Westerns"), "channels_empty_movies_$size") { a ->
            has(a, a.getString(R.string.r2g_empty_grid, "Westerns"))
        }
        // Everything here watched with Hide watched on: say so, and Show watched.
        runBlocking {
            val ticks = app.watchedFor(iptv)
            for (url in urls(iptv, Kind.MOVIE, group = "EN | Action")) ticks.set(url, true)
        }
        app.settings.prefs.edit().putBoolean("grid_unwatched_${iptv}_movie", true).commit()
        shot(ChannelsActivity.intent(app, iptv, Kind.MOVIE, "EN | Action", group = "EN | Action"), "channels_empty_unwatched_$size") { a ->
            // The category by its name ("Action"; its prefix is the bar's subtitle), never "EN | Action".
            has(a, a.getString(R.string.r2g_no_unwatched_in, "Action")) && has(a, a.getString(R.string.r1_lib_show_watched))
        }
        // An empty My List: how to add to it, and a way to something to add.
        val stremio = Screens.seedStremioProfile()
        val myList = ChannelsActivity.intent(app, stremio, Kind.MOVIE, "My List", favoritesOnly = true, kinds = listOf(Kind.MOVIE, Kind.SERIES))
        shot(myList, "channels_empty_my_list_$size") { a ->
            has(a, a.getString(R.string.r1_lib_my_list_empty)) && has(a, a.getString(R.string.r1_lib_browse_movies))
        }
    }

    // ── Helpers ──

    /** A page and the controller that runs it (a recreate swaps the controller). */
    private class Page(val intent: Intent, var controller: ActivityController<ChannelsActivity>)

    private fun launch(intent: Intent, block: (Page, AppCompatActivity) -> Unit) {
        val page = Page(intent, Robolectric.buildActivity(ChannelsActivity::class.java, intent).setup())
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
     * page gone, a new one made from that state. (ActivityScenario.recreate under Robolectric 4.17
     * finds no view root for the new window here: an NPE in ActivityController.windowFocusChanged.)
     * The view model goes too, so this is the harder case: everything comes back from the saved
     * state (the search and what was typed, the category, the open menu or sheet).
     */
    private fun recreate(page: Page): AppCompatActivity {
        val state = Bundle()
        val old = page.controller.get()
        page.controller.saveInstanceState(state)
        page.controller.pause().stop().destroy()
        // The system takes the old window away (Robolectric doesn't): its composition and the
        // menus and sheets it opened go with it, so nothing of the old page is read as the new one's.
        runCatching { old.windowManager.removeViewImmediate(old.window.decorView) }
        Screens.settle(300)
        page.controller = Robolectric.buildActivity(ChannelsActivity::class.java, page.intent).setup(state)
        return page.controller.get()
    }

    /** The page for [intent], up until [ready] says so, then its picture as [name]. */
    private fun shot(intent: Intent, name: String, ready: (Activity) -> Boolean) {
        val controller = Robolectric.buildActivity(ChannelsActivity::class.java, intent).setup()
        try {
            Screens.settle(1500)
            val a = controller.get()
            waitFor(10_000) { ready(a) }
            Screens.settle(1000)
            // The picture first: a page that isn't ready still leaves one to look at.
            capture(a, "${name}_dark")
            assertTrue("$name: the empty state is up (${texts(a)})", ready(a))
        } finally {
            runCatching { controller.pause().stop().destroy() }
            Screens.settle(500)
        }
    }

    /**
     * [Screens.captureWindows] once every window is laid out and has had its frames: a menu at a
     * tile is placed from its anchor's bounds, which Robolectric only works out when asked (it never
     * draws a window), and stays transparent until it is placed.
     */
    private fun capture(activity: Activity, name: String) {
        // A status bar and a gesture bar as real insets, as Live TV's and Edit categories' renders
        // have: without them the bar was drawn where the status bar is (round 2 critics).
        fakeBars(activity)
        repeat(2) {
            for (r in roots()) nodesIn(r)
            Screens.settle(400)
        }
        Screens.captureWindows(activity, name)
    }

    private fun vm(activity: AppCompatActivity): ChannelsViewModel = ViewModelProvider(activity)[ChannelsViewModel::class.java]

    /** The first [n] titles of [kind] in [pid] put in My List, newest first. */
    private fun favourite(pid: Long, kind: String, n: Int) = runBlocking {
        val db = Screens.app().database
        val now = System.currentTimeMillis()
        urls(pid, kind).take(n).forEachIndexed { i, url -> db.channels().addFavorite(FavoriteEntity(pid, url, now - i * 60_000L)) }
    }

    /** The urls of [kind] in [pid] (in [group] when given), in the playlist's order, each once. */
    private fun urls(pid: Long, kind: String, group: String? = null): List<String> {
        val db = Screens.app().database.openHelper.readableDatabase
        val sql = "SELECT DISTINCT url FROM channels WHERE playlistId = ? AND kind = ?" +
            (if (group != null) " AND groupTitle = ?" else "") + " ORDER BY position"
        val args: Array<Any> = if (group != null) arrayOf(pid, kind, group) else arrayOf(pid, kind)
        return db.query(sql, args).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
    }

    private fun channelId(pid: Long, name: String): Long {
        val db = Screens.app().database.openHelper.readableDatabase
        return db.query("SELECT id FROM channels WHERE playlistId = ? AND name = ?", arrayOf<Any>(pid, name)).use { c ->
            assertTrue("$name is seeded", c.moveToFirst())
            c.getLong(0)
        }
    }

    /** Every window root of the app (the activity's, popups, sheets). */
    private fun roots(): List<View> {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
        return names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? View }
            .filter { it.isAttachedToWindow && it.width > 0 && it.height > 0 }
    }

    /**
     * The Compose nodes under [root] (merged: a tile or a row is one node with its words), laid out
     * first as compose-ui-test does: Robolectric never draws a window, and Compose measures what only
     * asked for a redraw (a lazy list's new items) in its draw pass, so the tree would be stale.
     */
    private fun nodesIn(root: View, merged: Boolean = true): List<SemanticsNode> {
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

    /** The windows over [activity]'s page: its menus (they carry its token) and its sheets and dialogs. */
    private fun popups(activity: Activity): List<View> {
        val decor = activity.window.decorView
        return roots().filter { it !== decor && ownedBy(it, activity, decor) }
    }

    /** [root] is [activity]'s: its window token, else the Compose content in it was made from the activity. */
    private fun ownedBy(root: View, activity: Activity, decor: View): Boolean {
        val token = root.applicationWindowToken
        if (token != null && token === decor.applicationWindowToken) return true
        fun compose(v: View): View? = when {
            v is ViewRootForTest -> v.view
            v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { compose(v.getChildAt(it)) }
            else -> null
        }
        var c: android.content.Context? = compose(root)?.context
        while (c is android.content.ContextWrapper) {
            if (c is Activity) return c === activity
            c = c.baseContext
        }
        return false
    }

    private fun texts(n: SemanticsNode): List<String> =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    /** Every text on the page itself. */
    private fun texts(activity: Activity): List<String> =
        nodesIn(activity.window.decorView, merged = false).flatMap { texts(it) }

    /** Every text in the windows over the page (menus, sheets). */
    private fun popupTexts(activity: Activity): List<String> =
        popups(activity).flatMap { nodesIn(it, merged = false) }.flatMap { texts(it) }

    /** Whether the page itself says [text] (a node's text or description). */
    private fun has(activity: Activity, text: String): Boolean = texts(activity).any { it == text }

    /** What takes a long press on the page (tiles, rows), top-left first. */
    private fun longPressables(activity: Activity): List<SemanticsNode> {
        val h = activity.window.decorView.height
        return nodesIn(activity.window.decorView)
            .filter { SemanticsActions.OnLongClick in it.config && it.size.width > 0 && it.boundsInWindow.top >= 0f && it.boundsInWindow.bottom <= h }
            .sortedWith(compareBy({ it.boundsInWindow.top }, { it.boundsInWindow.left }))
    }

    /** The poster tiles on screen (they take a long press and have a 2:3 picture: taller than wide). */
    private fun tiles(activity: Activity): List<SemanticsNode> =
        longPressables(activity).filter { it.size.height > it.size.width }

    /** Taps the node that says [text]: in a window over the page ([inPopup]), else on the page. */
    private fun click(activity: Activity, text: String, inPopup: Boolean) {
        val pool = if (inPopup) popups(activity).flatMap { nodesIn(it) } else nodesIn(activity.window.decorView)
        val node = pool.firstOrNull { n -> SemanticsActions.OnClick in n.config && texts(n).any { it == text } }
        assertNotNull("nothing says \"$text\" (${if (inPopup) "popup" else "page"})", node)
        node!!.config[SemanticsActions.OnClick].action?.invoke()
    }

    /** The search field (it takes text). */
    private fun field(activity: Activity): SemanticsNode? =
        nodesIn(activity.window.decorView, merged = false).firstOrNull { SemanticsActions.SetText in it.config }

    /** Types [text] into the search field (all of it, as a paste would). */
    private fun type(activity: Activity, text: String) {
        val f = field(activity)
        assertNotNull("the search field is up", f)
        f!!.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text))
    }

    private fun fieldText(activity: Activity): String? = field(activity)?.config?.getOrNull(SemanticsProperties.EditableText)?.text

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
}
