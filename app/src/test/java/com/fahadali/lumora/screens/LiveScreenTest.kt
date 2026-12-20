package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.ui.browse.EditCategoriesActivity
import com.fahadali.lumora.ui.m3e.components.OwnHeaderPage
import com.fahadali.lumora.ui.main.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Live TV, the IPTV categories and Edit categories in Material 3 Expressive (W1-LIVE), on the cover
 * screen and unfolded, dark, with Screens.seedIptvPlaylist:
 *
 * - the Live tab at the top (its own title and the playlist's name, no SESL header, no back),
 *   Recently watched and Favourites as strips of channel tiles, a channel tile's long-press menu,
 *   then scrolled down to the prefix groups and Edit categories, and a category's long-press menu
 *   (Pin to top picked: it moves to Pinned);
 * - Movies' categories (a sub page: the chip row's back is its only back arrow);
 * - the empty states: the last update failed (Try again), and a playlist with nothing (Refresh);
 * - Edit categories: a pinned row dragged by its handle (the new order saved on the lift), a row's
 *   long-press menu, the search, a category pinned from the results, and the page recreated as a
 *   fold does it (the search, what was typed and the pin are all still there).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class LiveScreenTest {

    // ── Live TV and Movies' categories ──

    @Test fun liveCover() = live("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun liveUnfolded() = live("unfolded")

    private fun live(size: String) {
        Screens.watchdog("live_$size", 400)
        val pid = Screens.seedIptvPlaylist()
        withMain { a ->
            a.select(R.id.nav_live)
            fakeBars(a)
            waitFor(a, 30_000) { has(page(a, R.id.nav_live), a.getString(R.string.home_recent_channels)) }
            settle(a, 2500)
            val live = section(a, R.id.nav_live)
            assertTrue("Live TV draws its own header", live is OwnHeaderPage)
            assertTrue("no SESL collapsing header", noSeslHeader(a))
            assertTrue("Live TV is a tab: no back button", !a.topBar.value.back)
            val top = texts(page(a, R.id.nav_live))
            assertTrue("its title: $top", a.getString(R.string.tab_live) in top)
            assertTrue("the playlist's name: $top", "Gold IPTV" in top)
            assertTrue("the favourites strip: $top", a.getString(R.string.favorites) in top && "BBC One HD" in top)
            fakeBars(a)
            Screens.captureWindows(a, "live_top_${size}_dark")

            // A channel tile's long press: its actions in the still menu at the tile.
            val tile = longPressables(page(a, R.id.nav_live)).first { "BBC One HD" in texts(it) }
            tile.config[SemanticsActions.OnLongClick].action?.invoke()
            waitFor(a, 15_000) { a.getString(R.string.action_watch) in popupTexts(a) }
            settle(a, 800)
            assertTrue("the channel's menu is up: ${popupTexts(a)}", a.getString(R.string.action_watch) in popupTexts(a))
            Screens.captureWindows(a, "live_channel_menu_${size}_dark")
            closePopups(a)
            // A window closed: the shell under the real bars again (r4: a stale, shifted shell).
            fakeBars(a)

            // Scrolled down: the prefix groups, then Edit categories at the end.
            scroll(a, R.id.nav_live, 0.8f)
            fakeBars(a)
            Screens.captureWindows(a, "live_scrolled_${size}_dark")
            scroll(a, R.id.nav_live, 20f)
            fakeBars(a)
            val end = texts(page(a, R.id.nav_live))
            assertTrue("Edit categories at the end: $end", a.getString(R.string.categories_edit) in end)
            Screens.captureWindows(a, "live_end_${size}_dark")

            // A category's long press: Pin to top / Hide; pinned, it moves to Pinned at the top.
            val row = longPressableUp(a, R.id.nav_live, "Bein Sports")
            row.config[SemanticsActions.OnLongClick].action?.invoke()
            waitFor(a, 15_000) { a.getString(R.string.category_pin) in popupTexts(a) }
            settle(a, 800)
            val menu = popupTexts(a)
            assertTrue("the category's menu is up: $menu", a.getString(R.string.category_pin) in menu && a.getString(R.string.category_hide) in menu)
            Screens.captureWindows(a, "live_category_menu_${size}_dark")
            click(popups(a).flatMap { nodesIn(it) }, a.getString(R.string.category_pin))
            settle(a, 1500)
            fakeBars(a)
            assertEquals(listOf("AR | Bein Sports"), Screens.app().categoryPrefs.pinned(pid, Kind.LIVE))
            (live as MainActivity.Section).scrollToTop()
            settle(a, 1500)
            scroll(a, R.id.nav_live, 0.5f)
            assertTrue("Pinned shows it", a.getString(R.string.categories_pinned) in texts(page(a, R.id.nav_live)))
            fakeBars(a)
            Screens.captureWindows(a, "live_pinned_${size}_dark")

            // Movies' categories: a sub page, its title under the chip row's back (the only back arrow).
            a.select(R.id.nav_movie_categories)
            fakeBars(a)
            waitFor(a, 30_000) { has(page(a, R.id.nav_movie_categories), a.getString(R.string.all_movies)) }
            settle(a, 2000)
            val movies = texts(page(a, R.id.nav_movie_categories))
            assertTrue("Movies draws its own header", section(a, R.id.nav_movie_categories) is OwnHeaderPage)
            assertTrue("no SESL collapsing header", noSeslHeader(a))
            assertTrue("the strip's back", a.topBar.value.back)
            assertTrue("no back arrow of the page's own: $movies", a.getString(R.string.back) !in movies)
            assertTrue("My List, All movies and the prefix groups: $movies", a.getString(R.string.browse_my_list) in movies && "EN" in movies && "Action" in movies)
            fakeBars(a)
            Screens.captureWindows(a, "live_movie_categories_${size}_dark")
        }
    }

    // ── Empty states ──

    @Test fun emptyCover() = empty("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun emptyUnfolded() = empty("unfolded")

    private fun empty(size: String) {
        Screens.watchdog("live_empty_$size", 300)
        val app = Screens.app()
        val pid = runBlocking {
            app.database.playlists().insert(
                PlaylistEntity(
                    name = "Empty TV",
                    source = "http://empty.example.com:8080",
                    xtreamUser = "fahad",
                    xtreamPass = "secret",
                    updatedAt = System.currentTimeMillis() - 60_000L,
                    lastError = "HTTP 401 Unauthorized",
                )
            )
        }
        app.settings.prefs.edit().putBoolean("ask_source_at_start", false).commit()
        app.settings.activePlaylistId = pid
        withMain { a ->
            a.select(R.id.nav_live)
            fakeBars(a)
            val failed = a.getString(R.string.live_update_failed, "Empty TV")
            waitFor(a, 30_000) { has(page(a, R.id.nav_live), failed) }
            settle(a, 1500)
            val t = texts(page(a, R.id.nav_live))
            assertTrue("update failed, with the error and Try again: $t", failed in t && "HTTP 401 Unauthorized" in t && a.getString(R.string.live_try_again) in t)
            fakeBars(a)
            Screens.captureWindows(a, "live_update_failed_${size}_dark")

            // The error cleared, still nothing: no channels, with Refresh.
            runBlocking { app.database.playlists().get(pid)?.let { app.database.playlists().update(it.copy(lastError = null)) } }
            waitFor(a, 30_000) { has(page(a, R.id.nav_live), a.getString(R.string.no_channels)) }
            settle(a, 1500)
            val e = texts(page(a, R.id.nav_live))
            assertTrue("no channels, with Refresh: $e", a.getString(R.string.refresh) in e)
            fakeBars(a)
            Screens.captureWindows(a, "live_empty_${size}_dark")
        }
    }

    // ── Edit categories ──

    @Test fun editCategoriesCover() = editCategories("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun editCategoriesUnfolded() = editCategories("unfolded")

    private fun editCategories(size: String) {
        Screens.watchdog("live_edit_$size", 400)
        val pid = Screens.seedIptvPlaylist()
        val cats = Screens.app().categoryPrefs
        listOf("UK | Sports", "US | News", "Kids").forEach { cats.setPinned(pid, Kind.LIVE, it, true) }
        cats.setHidden(pid, Kind.LIVE, "DE | Allgemein", true)
        val intent = EditCategoriesActivity.intent(ApplicationProvider.getApplicationContext(), pid, Kind.LIVE)
        var controller: ActivityController<EditCategoriesActivity> = Robolectric.buildActivity(EditCategoriesActivity::class.java, intent).setup()
        val all = mutableListOf(controller)
        try {
            Screens.settle(2000)
            var a: Activity = controller.get()
            fakeBars(a)
            // Every prefix's categories on one page: each says its own ("Sports · UK"), never the raw "UK | Sports".
            waitFor(a, 30_000) { has(a.window.decorView, "Sports · UK") }
            settle(a, 1500)
            val t = texts(a.window.decorView)
            assertTrue("Pinned and All categories: $t", a.getString(R.string.categories_pinned) in t && a.getString(R.string.categories_all) in t)
            Screens.captureWindows(a, "live_edit_categories_${size}_dark")

            // The first pinned row dragged by its handle past the next one: saved when the finger lifts.
            val row = nodesIn(a.window.decorView).first { n -> "Sports · UK" in texts(n) && SemanticsActions.OnLongClick in n.config }
            val d = a.resources.displayMetrics.density
            // The handle is the first of the row's controls (handle, pin, switch): just before the
            // pin's button (40dp, in its 48dp touch target), the middle of its 40dp box.
            val unpin = a.getString(R.string.category_unpin)
            val pin = nodesIn(a.window.decorView).first { n ->
                unpin in n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() &&
                    n.boundsInWindow.center.y in row.boundsInWindow.top..row.boundsInWindow.bottom
            }
            val x = pin.boundsInWindow.left - 24 * d
            val y0 = row.boundsInWindow.center.y
            val step = row.boundsInWindow.height / 10f
            val down = SystemClock.uptimeMillis()
            touch(a, MotionEvent.ACTION_DOWN, x, y0, down)
            // Past the touch slop (8dp) at once: the handle's drag starts before the row's long
            // press can (unfolded, the slower draws between small moves let the long press win).
            val slop = 12 * d
            touch(a, MotionEvent.ACTION_MOVE, x, y0 + slop, down)
            for (i in 1..16) {
                settle(a, 32)
                touch(a, MotionEvent.ACTION_MOVE, x, y0 + maxOf(slop, i * step), down)
            }
            settle(a, 300)
            Screens.captureNow(a, "live_edit_categories_dragging_${size}_dark")
            touch(a, MotionEvent.ACTION_UP, x, y0 + 16 * step, down)
            settle(a, 1500)
            val order = cats.pinned(pid, Kind.LIVE)
            assertEquals("dragged order saved (handle at $x, ${y0}; pin ${pin.boundsInWindow}; row ${row.boundsInWindow})", listOf("US | News", "UK | Sports", "Kids"), order)
            Screens.captureWindows(a, "live_edit_categories_dropped_${size}_dark")

            // A row's long press: its still menu (Unpin / Hide).
            nodesIn(a.window.decorView).first { n -> "Kids" in texts(n) && SemanticsActions.OnLongClick in n.config }
                .config[SemanticsActions.OnLongClick].action?.invoke()
            waitFor(a, 15_000) { a.getString(R.string.category_unpin) in popupTexts(a) }
            settle(a, 800)
            assertTrue("the row's menu: ${popupTexts(a)}", a.getString(R.string.category_unpin) in popupTexts(a) && a.getString(R.string.category_hide) in popupTexts(a))
            Screens.captureWindows(a, "live_edit_categories_menu_${size}_dark")
            closePopups(a)
            // A window closed: the shell under the real bars again (r4: a stale, shifted shell).
            fakeBars(a)

            // The search: only what matches.
            click(nodesIn(a.window.decorView), a.getString(R.string.search))
            settle(a, 800)
            type(a, "bein")
            settle(a, 1500)
            val found = texts(a.window.decorView)
            assertTrue("the match: $found", "Bein Sports · AR" in found && "Entertainment · UK" !in found)
            Screens.captureWindows(a, "live_edit_categories_search_${size}_dark")

            // Pinned from the results.
            click(nodesIn(a.window.decorView), a.getString(R.string.category_pin))
            settle(a, 1500)
            assertTrue("pinned: ${cats.pinned(pid, Kind.LIVE)}", "AR | Bein Sports" in cats.pinned(pid, Kind.LIVE))
            Screens.captureWindows(a, "live_edit_categories_pinned_${size}_dark")

            // A fold: the page saved and made again. The search, what was typed and the pin are still there.
            val saved = Bundle()
            controller.pause().stop().saveInstanceState(saved).destroy()
            drain(300)
            controller = Robolectric.buildActivity(EditCategoriesActivity::class.java, intent).setup(saved)
            all += controller
            Screens.settle(2500)
            a = controller.get()
            fakeBars(a)
            waitFor(a, 30_000) { has(a.window.decorView, "Bein Sports · AR") }
            settle(a, 1000)
            Screens.captureWindows(a, "live_edit_categories_recreated_${size}_dark")
            assertEquals("what was typed survived", "bein", fieldText(a))
            val again = texts(a.window.decorView)
            assertTrue("still pinned: $again", a.getString(R.string.categories_pinned) in again)
        } finally {
            for (c in all) runCatching { if (!c.get().isDestroyed) c.pause().stop().destroy() }
            drain(500)
        }
    }

    // ── Helpers ──

    /** [Screens.settle], then one draw of [a]'s window (a layout pass: see [waitFor]). */
    private fun settle(a: Activity, ms: Long) {
        Screens.settle(ms)
        drawWindows(a)
    }

    /** One draw of the activity's window and of every window over it (a menu is a popup window of its own). */
    private fun drawWindows(a: Activity) {
        drawOnce(a)
        for (v in popups(a)) {
            val bmp = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp))
            bmp.recycle()
        }
    }

    /** MainActivity built and settled; closed (and its leftovers run out) afterwards. */
    private fun withMain(block: (MainActivity) -> Unit) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
        val c: ActivityController<MainActivity> = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        try {
            Screens.settle(3000)
            block(c.get())
        } finally {
            runCatching { if (!c.get().isDestroyed) c.pause().stop().destroy() }
            drain(500)
        }
    }

    /**
     * [Screens.settle] after a screen went, through anything it left queued (a destroyed page's task
     * that throws is not this test's subject; stopping on it left frames pending for the next test).
     */
    private fun drain(ms: Long) {
        repeat(5) {
            try {
                Screens.settle(ms)
                return
            } catch (e: IllegalStateException) {
                System.err.println("LiveScreenTest: a destroyed screen's queued task threw: $e")
            }
        }
    }

    private fun section(a: MainActivity, id: Int) = a.supportFragmentManager.findFragmentByTag("section_$id")

    /** The section's own view (its Compose page). */
    private fun page(a: MainActivity, id: Int): View = section(a, id)?.view ?: a.window.decorView



    /** The page's list scrolled by [screens] of its height (ScrollBy, as TalkBack scrolls). */
    private fun scroll(a: MainActivity, id: Int, screens: Float) {
        val list = nodesIn(page(a, id)).firstOrNull {
            SemanticsActions.ScrollBy in it.config && it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null
        }
        assertNotNull("the page's list", list)
        list!!.config[SemanticsActions.ScrollBy].action?.invoke(0f, list.size.height * screens)
        Screens.settle(1500)
        drawWindows(a)
    }

    /** The long-pressable node that says [text], scrolling the page back up a little at a time until it is on screen. */
    private fun longPressableUp(a: MainActivity, id: Int, text: String): SemanticsNode {
        repeat(8) {
            longPressables(page(a, id)).firstOrNull { text in texts(it) }?.let { return it }
            scroll(a, id, -0.4f)
        }
        throw AssertionError("\"$text\" never came on screen: ${texts(page(a, id))}")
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

    private fun popups(a: Activity): List<View> = roots().filter { it !== a.window.decorView }

    /** Back on every popup: the still menus close. */
    private fun closePopups(a: Activity) {
        for (p in popups(a)) {
            p.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            p.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        }
        Screens.settle(800)
    }

    /** The Compose nodes under [root] that are on screen (merged: a tile or a row is one node with its words). */
    private fun nodesIn(root: View, merged: Boolean = true): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = merged)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun texts(n: SemanticsNode): List<String> =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun texts(root: View): List<String> = nodesIn(root, merged = false).flatMap { texts(it) }

    private fun has(root: View, text: String): Boolean = texts(root).any { it == text }

    private fun popupTexts(a: Activity): List<String> = popups(a).flatMap { nodesIn(it, merged = false) }.flatMap { texts(it) }

    /**
     * What takes a long press under [root] (tiles, rows) and is on screen, top-left first. Placed
     * nodes only: a list item scrolled out of view can stay composed (kept for reuse) with the
     * bounds it had when it was last placed, and a press on it goes nowhere.
     */
    private fun longPressables(root: View): List<SemanticsNode> {
        val h = root.rootView.height
        return nodesIn(root)
            .filter { it.layoutInfo.isPlaced && it.layoutInfo.isAttached }
            .filter { SemanticsActions.OnLongClick in it.config && it.size.width > 0 && it.boundsInWindow.top >= 0f && it.boundsInWindow.bottom <= h }
            .sortedWith(compareBy({ it.boundsInWindow.top }, { it.boundsInWindow.left }))
    }

    /** Taps the node among [pool] that says [text]. */
    private fun click(pool: List<SemanticsNode>, text: String) {
        val node = pool.firstOrNull { n -> SemanticsActions.OnClick in n.config && texts(n).any { it == text } }
        assertNotNull("nothing says \"$text\"", node)
        node!!.config[SemanticsActions.OnClick].action?.invoke()
    }

    private fun field(a: Activity): SemanticsNode? =
        nodesIn(a.window.decorView, merged = false).firstOrNull { SemanticsActions.SetText in it.config }

    private fun type(a: Activity, text: String) {
        val f = field(a)
        assertNotNull("the search field is up", f)
        f!!.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text))
    }

    private fun fieldText(a: Activity): String? = field(a)?.config?.getOrNull(SemanticsProperties.EditableText)?.text

    private fun touch(a: Activity, action: Int, x: Float, y: Float, down: Long) {
        val ev = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
        a.window.decorView.dispatchTouchEvent(ev)
        ev.recycle()
    }

    /**
     * Until [done], up to [ms]. Each step draws [a]'s window once: Robolectric's paused frames don't
     * always run a layout pass, and a Compose list only measures (and makes its items' semantics)
     * when the window is laid out or drawn.
     */
    private fun waitFor(a: Activity, ms: Long, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            Screens.settle(200)
            drawWindows(a)
            if (done()) return
        }
    }
}
