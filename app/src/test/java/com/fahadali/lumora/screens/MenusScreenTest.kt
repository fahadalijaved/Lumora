package com.fahadali.lumora.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.LinkParser
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.player.LiveRescue
import com.fahadali.lumora.ui.channels.ChannelsActivity
import com.fahadali.lumora.ui.common.BackupChannelDialog
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.links.PlayLinks
import com.fahadali.lumora.ui.links.PlayLinksDialog
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.m3e.components.LumoraOverlay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Long-press menus (ItemActions: the M3E menu at a still spot, the sheet without an anchor), the
 * backup channel picker and Play a link across a fold, and Hud.later on the next screen
 * (docs/M3E_MIGRATION.md, W1-ACTIONS), cover screen and unfolded, dark.
 *
 * The menus are opened from Views in a plain host ([MenusHost]: a scrolling page of tiles), as Home's
 * View cards, Channels, Discover and Edit categories open them; and from a real Channels poster.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class MenusScreenTest {

    // ── A menu at a still spot, from a View ──

    @Test fun menuCover() = menu("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun menuUnfolded() = menu("unfolded")

    private fun menu(size: String) {
        Screens.watchdog("menus_menu_$size", 300)
        val pid = Screens.seedIptvPlaylist()
        val live = channel(pid, Kind.LIVE, "UK | Entertainment", "BBC One HD")
        host { activity ->
            val anchor = activity.tile(4)
            val before = IntArray(2).also { anchor.getLocationOnScreen(it) }
            ItemActions.forChannel(activity, activity.lifecycleScope, live, anchor)
            Screens.settle(1500)
            assertTrue("the menu is up", LumoraOverlay.isShowing(activity, LumoraOverlay.MENU_TAG))
            val labels = ItemActions.lastShown.map { it.label.toString() }
            assertEquals(
                listOf(
                    activity.getString(R.string.action_watch), activity.getString(R.string.tv_guide),
                    activity.getString(R.string.backup_channel), activity.getString(R.string.remove_favorite),
                ),
                labels,
            )
            assertTrue("every action has its symbol", ItemActions.lastShown.all { it.icon != null })
            val popup = popupRoot(activity)
            assertNotNull("the menu is a popup window of its own", popup)
            assertTrue("it shows every action", textsOf(popup!!).containsAll(labels))
            val at = IntArray(2).also { popup.getLocationOnScreen(it) }
            Screens.captureWindows(activity, "menus_menu_${size}_dark")

            // The page scrolls under it: the tile moves, the menu stays where the tile was pressed.
            activity.scroller.scrollBy(0, (activity.resources.displayMetrics.density * 160).toInt())
            Screens.settle(800)
            val moved = IntArray(2).also { anchor.getLocationOnScreen(it) }
            assertTrue("the tile moved", moved[1] != before[1])
            val still = IntArray(2).also { popupRoot(activity)!!.getLocationOnScreen(it) }
            assertEquals("the menu did not follow the tile", at.toList(), still.toList())
            Screens.captureWindows(activity, "menus_menu_scrolled_${size}_dark")

            LumoraOverlay.dismiss(activity, LumoraOverlay.MENU_TAG)
            Screens.settle(600)
            assertFalse(LumoraOverlay.isShowing(activity, LumoraOverlay.MENU_TAG))

            // A host's own actions first, in a group of their own (Channels' "Versions (3)").
            var picked = false
            val film = channel(pid, Kind.MOVIE, "EN | Movies 2025", "The Matrix")
            ItemActions.forChannel(activity, activity.lifecycleScope, film, activity.tile(1), listOf("Versions (3)" to { picked = true }))
            Screens.settle(1500)
            assertEquals("Versions (3)", ItemActions.lastShown.first().label.toString())
            assertTrue("the film's actions start a group", ItemActions.lastShown[1].newGroup)
            Screens.captureWindows(activity, "menus_menu_extras_${size}_dark")
            ItemActions.lastShown.first().run()
            assertTrue(picked)
            LumoraOverlay.dismiss(activity, LumoraOverlay.MENU_TAG)
            Screens.settle(600)

            // menuAt (Int labels: Edit categories, Browse): known actions get their symbol.
            ItemActions.menuAt(activity, activity.tile(2), listOf(R.string.category_pin to {}, R.string.category_hide to {}))
            Screens.settle(1200)
            assertTrue(ItemActions.lastShown.all { it.icon != null })
            Screens.captureWindows(activity, "menus_menu_at_${size}_dark")
            LumoraOverlay.dismiss(activity, LumoraOverlay.MENU_TAG)
            Screens.settle(600)
        }
    }

    // ── Without an anchor: the sheet ──

    @Test fun sheetCover() = sheet("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun sheetUnfolded() = sheet("unfolded")

    private fun sheet(size: String) {
        Screens.watchdog("menus_sheet_$size", 300)
        val pid = Screens.seedIptvPlaylist()
        val film = channel(pid, Kind.MOVIE, "EN | Movies 2025", "The Shawshank Redemption")
        host { activity ->
            ItemActions.forChannel(activity, activity.lifecycleScope, film)
            Screens.settle(2000)
            assertTrue("the sheet is up", LumoraOverlay.isShowing(activity, LumoraOverlay.MENU_TAG))
            assertEquals(activity.getString(R.string.play), ItemActions.lastShown.first().label.toString())
            val sheet = popupRoot(activity)
            assertNotNull("the sheet is a window of its own", sheet)
            assertTrue("under the title's name", "The Shawshank Redemption" in textsOf(sheet!!))
            // Up and still (the first test of a run draws its first frames slowly).
            var last: Float? = null
            waitFor(10_000) {
                val top = textTop(sheet, "The Shawshank Redemption")
                (top != null && top < sheet.height && top == last).also { last = top }
            }
            // The last row clears the gesture bar: the kit's sheet foot (LumoraSheetBottom) keeps at
            // least SheetBottomFloor under it, past the list's own 16dp.
            val d = activity.resources.displayMetrics.density
            val lastRow = ItemActions.lastShown.last().label.toString()
            val bottom = rowBottom(sheet, lastRow)
            assertNotNull("the last row ($lastRow) is in the sheet", bottom)
            assertTrue(
                "the last row ends ${sheet.height - bottom!!}px above the sheet's edge (at least ${(16 + 16) * d}px)",
                sheet.height - bottom >= (16 + 16) * d - 1f,
            )
            Screens.captureWindows(activity, "menus_sheet_${size}_dark")
            LumoraOverlay.dismiss(activity, LumoraOverlay.MENU_TAG)
            Screens.settle(600)
        }
    }

    // ── The backup channel picker, across a fold ──

    @Test fun backupCover() = backup("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun backupUnfolded() = backup("unfolded")

    private fun backup(size: String) {
        Screens.watchdog("menus_backup_$size", 300)
        val pid = Screens.seedIptvPlaylist()
        val live = channel(pid, Kind.LIVE, "UK | Entertainment", "BBC One HD")
        fold({ activity ->
            // From the channel's menu, as a person does.
            ItemActions.forChannel(activity, activity.lifecycleScope, live, activity.tile(0))
            Screens.settle(1500)
            val entry = ItemActions.lastShown.first { it.label.toString() == activity.getString(R.string.backup_channel) }
            LumoraOverlay.dismiss(activity, LumoraOverlay.MENU_TAG)
            Screens.settle(400)
            entry.run()
            Screens.settle(1500)
            val dialog = activity.supportFragmentManager.findFragmentByTag(BackupChannelDialog.TAG) as? BackupChannelDialog
            assertNotNull("the picker opened", dialog)
            assertEquals("the group's other channels", 4, dialog!!.options?.size)
            Screens.captureWindows(activity, "menus_backup_${size}_dark")
        }) { after ->
            Screens.settle(1500)
            assertFalse("the menu is not restored", LumoraOverlay.isShowing(after, LumoraOverlay.MENU_TAG))
            val dialog = after.supportFragmentManager.findFragmentByTag(BackupChannelDialog.TAG) as? BackupChannelDialog
            assertNotNull("the picker came back after the fold", dialog)
            val options = dialog!!.options
            assertNotNull("it read its options again", options)
            Screens.captureWindows(after, "menus_backup_after_fold_${size}_dark")
            dialog.pick(2)
            dialog.dismiss()
            Screens.settle(1200)
            assertEquals("the pick is saved", options!![1].url, LiveRescue(Screens.app().settings.prefs).backup(pid, live.url))
            assertEquals(after.getString(R.string.backup_set, options[1].name), Hud.shownOn(after)?.toString())
            Screens.captureWindows(after, "menus_backup_saved_${size}_dark")

            // Open again: the saved one is checked.
            BackupChannelDialog.show(after, live)
            Screens.settle(1500)
            Screens.captureWindows(after, "menus_backup_checked_${size}_dark")
        }
    }

    // ── Play a link, across a fold ──

    @Test fun playLinkCover() = playLink("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun playLinkUnfolded() = playLink("unfolded")

    private fun playLink(size: String) {
        Screens.watchdog("menus_link_$size", 300)
        Screens.seedStremioProfile()
        val app = Screens.app()
        PlayLinks.clear(app)
        PlayLinks.remember(app, LinkParser.parse("Sky News\nhttps://cdn.example.com/sky/news.m3u8\nAl Jazeera\nhttps://live.example.org/aje/index.m3u8"))
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("link", "https://stream.example.net/live/bbc-one.m3u8"))
        val typed = "My channel\nhttps://cdn.example.com/my/channel.m3u8"
        fold({ activity ->
            PlayLinks.show(activity)
            Screens.settle(1500)
            val dialog = activity.supportFragmentManager.findFragmentByTag(PlayLinksDialog.TAG) as? PlayLinksDialog
            assertNotNull("the dialog opened", dialog)
            assertEquals("filled from the clipboard", "https://stream.example.net/live/bbc-one.m3u8", dialog!!.typed)
            Screens.captureWindows(activity, "menus_link_${size}_dark")
            dialog.type!!(typed)
            Screens.settle(600)
            // Something else on the clipboard by now: the fold must keep what was typed.
            clipboard.setPrimaryClip(ClipData.newPlainText("other", "https://elsewhere.example.com/x.m3u8"))
            Screens.captureWindows(activity, "menus_link_typed_${size}_dark")
        }) { after ->
            Screens.settle(1500)
            val dialog = after.supportFragmentManager.findFragmentByTag(PlayLinksDialog.TAG) as? PlayLinksDialog
            assertNotNull("the dialog came back after the fold", dialog)
            assertEquals("what was typed survived", typed, dialog!!.typed)
            Screens.captureWindows(after, "menus_link_after_fold_${size}_dark")
            assertFalse("no link, no play", dialog.play("not a link"))
            assertTrue(dialog.play(dialog.typed))
            Screens.settle(1200)
            val started = shadowOf(after).nextStartedActivity
            assertNotNull("the player opened", started)
            assertEquals(listOf("https://cdn.example.com/my/channel.m3u8"), started.getStringArrayExtra("link_urls")?.toList())
            assertEquals("remembered first", "https://cdn.example.com/my/channel.m3u8", PlayLinks.load(app).first().url)
            assertEquals(3, PlayLinks.load(app).size)
        }
    }

    // ── Hud.later: on the next screen to resume ──

    @Test fun hudLater() {
        Screens.watchdog("menus_hud_later", 300)
        Screens.seedStremioProfile()
        register()
        val under = Robolectric.buildActivity(MenusHost::class.java).setup()
        var over: ActivityController<MenusHost>? = null
        try {
            Screens.settle(1000)
            over = Robolectric.buildActivity(MenusHost::class.java).setup()
            under.pause().stop()
            Screens.settle(600)
            val text = Screens.app().getString(R.string.details_unavailable)
            // A page that closes says why (DetailsActivity with no title).
            Hud.later(over.get(), text, long = true)
            over.get().finish()
            over.pause()
            Screens.settle(300)
            assertEquals("not on the closing page", null, Hud.shownOn(over.get())?.toString())
            under.restart().resume()
            // The closed page goes (its window would cover the picture of the one underneath).
            over.stop().destroy()
            Screens.settle(600)
            assertEquals("on the page underneath", text, Hud.shownOn(under.get())?.toString())
            // Once it has risen into place (app time, whatever the real time a frame takes).
            frames(30)
            assertTrue("drawn on the page underneath", text in textsOf(under.get().window.decorView))
            Screens.captureWindows(under.get(), "menus_hud_later_cover_dark")
        } finally {
            over?.let { runCatching { if (!it.get().isDestroyed) it.pause().stop().destroy() } }
            runCatching { if (!under.get().isDestroyed) under.pause().stop().destroy() }
            Screens.settle(500)
        }
    }

    // ── A real tile: a Channels poster's long press (Channels is Compose: the kit's still menu) ──

    @Test fun channelsPosterCover() = channelsPoster("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun channelsPosterUnfolded() = channelsPoster("unfolded")

    private fun channelsPoster(size: String) {
        Screens.watchdog("menus_channels_$size", 300)
        val pid = Screens.seedIptvPlaylist()
        val intent = ChannelsActivity.intent(Screens.app(), pid, Kind.MOVIE, "EN | Action", group = "EN | Action")
        ActivityScenario.launch<ChannelsActivity>(intent).use { scenario ->
            Screens.settle(2000)
            var current: ChannelsActivity? = null
            scenario.onActivity { current = it }
            val activity = current!!
            // The poster tiles: they take a long press and are taller than wide (2:3).
            fun tiles() = longPressables(activity).filter { it.size.height > it.size.width }
            waitFor(30_000) { tiles().isNotEmpty() }
            Screens.settle(1500)
            val tile = tiles().firstOrNull()
            // Channels' own grid not loading is ChannelsScreenTest's to catch (it fails with it):
            // here it skips, saying what the page held.
            assumeTrue("Channels shows no posters: ${debugNodes(activity)}", tile != null)
            tile!!.config[SemanticsActions.OnLongClick].action?.invoke()
            Screens.settle(1500)
            val popup = popupRoot(activity)
            assertNotNull("the poster's menu is a popup at the tile", popup)
            val texts = textsOf(popup!!)
            assertTrue("it has the film's actions (ItemActions.channelActions): $texts", activity.getString(R.string.play) in texts)
            assertTrue(activity.getString(R.string.r1_lib_add_my_list) in texts || activity.getString(R.string.r1_lib_remove_my_list) in texts)
            frames(30)
            Screens.captureWindows(activity, "menus_channels_poster_${size}_dark")
        }
    }

    // ── The Library's menu (its own M3 dropdown of ItemActions.channelActions) ──

    @Test fun libraryMenu() {
        Screens.watchdog("menus_library", 400)
        Screens.seedIptvPlaylist()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(5000)
            scenario.onActivity { it.select(R.id.nav_library) }
            Screens.settle(4000)
            var main: MainActivity? = null
            scenario.onActivity { main = it }
            val activity = main!!
            // The status bar and the gesture bar as the phone has them (the tab renders' fakeBars):
            // without them the page is drawn as if there were no status bar at all.
            scenario.onActivity { fakeBars(it) }
            Screens.settle(400)
            Screens.captureWindows(activity, "menus_library_cover_dark")
            // A favourite channel's tile (the seed has three; a row header has a long press of its own).
            val tile = longPressables(activity).firstOrNull { n -> nodeTexts(n).any { "BBC One HD" in it } }
            assertNotNull("the Library shows the favourite channel's tile", tile)
            tile!!.config[SemanticsActions.OnLongClick].action?.invoke()
            Screens.settle(1500)
            val popup = popupRoot(activity)
            assertNotNull("the Library's menu is up", popup)
            val texts = textsOf(popup!!)
            assertTrue("ItemActions' actions: $texts", activity.getString(R.string.action_watch) in texts || activity.getString(R.string.play) in texts)
            // The popup shows (alpha 1) only once it knows where its anchor is, which the page's
            // Compose views report from a layout pass: with Main's frames paused here none came,
            // and the menu sat at alpha 0 at the window's corner. Lay them out, then its entrance.
            layoutComposeViews(activity.window.decorView)
            frames(4)
            layoutComposeViews(popup)
            // Its entrance done (Main's frames are slow here: count app time, not real time).
            frames(30)
            Screens.captureWindows(activity, "menus_library_menu_cover_dark")
        }
    }

    // ── Helpers ──

    private fun channel(pid: Long, kind: String, group: String, name: String): ChannelEntity = runBlocking {
        Screens.app().database.channels().groupPreview(pid, kind, group, 50).first { it.name == name }
    }

    /** The host page, up and settled. */
    private fun host(block: (MenusHost) -> Unit) {
        register()
        val c = Robolectric.buildActivity(MenusHost::class.java).setup()
        try {
            Screens.settle(1500)
            block(c.get())
        } finally {
            runCatching { c.pause().stop().destroy() }
            Screens.settle(500)
        }
    }

    /**
     * The fold, as the system does it ([KitScreenTest.choiceFragmentSurvivesFold]): [before] on the
     * first activity, its state saved, the activity gone, a new one made from that state, [after] on it.
     */
    private fun fold(before: (MenusHost) -> Unit, after: (MenusHost) -> Unit) {
        register()
        val first = Robolectric.buildActivity(MenusHost::class.java).setup()
        var second: ActivityController<MenusHost>? = null
        try {
            Screens.settle(1500)
            before(first.get())
            val saved = Bundle()
            first.pause().stop().saveInstanceState(saved).destroy()
            Screens.settle(300)
            second = Robolectric.buildActivity(MenusHost::class.java).setup(saved)
            assertTrue("a new activity", second.get() !== first.get())
            after(second.get())
        } finally {
            runCatching { if (!first.get().isDestroyed) first.pause().stop().destroy() }
            second?.let { s -> runCatching { s.pause().stop().destroy() } }
            Screens.settle(500)
        }
    }

    /** [MenusHost] is the test's own: the package manager learns of it (with Lumora's theme). */
    private fun register() {
        val app = Screens.app()
        shadowOf(app.packageManager).addOrUpdateActivity(
            ActivityInfo().apply {
                name = MenusHost::class.java.name
                packageName = app.packageName
                theme = R.style.Theme_Lumora
            },
        )
    }

    /** The menu's popup window (a window root other than the activity's own). */
    /** A layout pass on every Compose view under [v] (it dispatches their onGloballyPositioned). */
    private fun layoutComposeViews(v: View) {
        if (v is ViewRootForTest) v.measureAndLayoutForTest()
        if (v is ViewGroup) for (i in 0 until v.childCount) layoutComposeViews(v.getChildAt(i))
    }

    private fun popupRoot(activity: Activity): View? {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
        return names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? View }
            .firstOrNull { it !== activity.window.decorView && it.isAttachedToWindow && it.width > 0 && it.height > 0 && activityOf(it) === activity }
    }

    private fun activityOf(v: View): Activity? {
        var c: android.content.Context? = v.context
        while (c is android.content.ContextWrapper && c !is Activity) c = c.baseContext
        return c as? Activity
    }

    /**
     * The Compose nodes on screen in [activity]'s window that take a long press (tiles), top-left
     * first. Hidden sections (a GONE fragment view) are skipped.
     */
    private fun longPressables(activity: Activity): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                // Screens.settle pauses frames: lay out and refresh semantics, or the tree is stale.
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                    .filter { SemanticsActions.OnLongClick in it.config && it.size.width > 0 && it.size.height > 0 }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(activity.window.decorView)
        val h = activity.window.decorView.height
        return out.filter { it.boundsInWindow.top >= 0f && it.boundsInWindow.bottom <= h }
            .sortedWith(compareBy({ it.boundsInWindow.top }, { it.boundsInWindow.left }))
    }

    /** What the page holds, for a failure's message: every node with words or a long press. */
    private fun debugNodes(activity: Activity): String {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is ViewRootForTest) {
                v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).forEach { n ->
                    val words = nodeTexts(n)
                    if (words.isNotEmpty() || SemanticsActions.OnLongClick in n.config) {
                        out += "${words.take(2)} long=${SemanticsActions.OnLongClick in n.config} ${n.size} ${n.boundsInWindow}"
                    }
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(activity.window.decorView)
        return "decor=${activity.window.decorView.width}x${activity.window.decorView.height} " + out.take(40).joinToString(" | ")
    }

    /** A node's own words: its text and its content description. */
    private fun nodeTexts(n: SemanticsNode): List<String> =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    /** The top (window px) of the node saying [text] in the Compose window [root], if there is one. */
    private fun textTop(root: View, text: String): Float? {
        var top: Float? = null
        fun walk(v: View) {
            if (top != null) return
            if (v is ViewRootForTest) {
                top = v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
                    .firstOrNull { n -> nodeTexts(n).any { it == text } }?.boundsInWindow?.top
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return top
    }

    /** The bottom (window px) of the row (a merged node: a clickable row) saying [text] in [root]. */
    private fun rowBottom(root: View, text: String): Float? {
        var bottom: Float? = null
        fun walk(v: View) {
            if (bottom != null) return
            if (v is ViewRootForTest) {
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                bottom = v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                    .filter { n -> nodeTexts(n).any { it == text } }
                    .maxOfOrNull { it.boundsInWindow.bottom }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return bottom
    }

    /**
     * [n] frames of app time (16 ms each) on the main looper, however long each takes to draw: an
     * entrance animation is over after this, where [Screens.settle] counts real time.
     */
    private fun frames(n: Int) {
        repeat(n) { shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16)) }
    }

    /** Lets time pass until [done] (checked every 200 ms), [ms] at most. */
    private fun waitFor(ms: Long, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            Screens.settle(200)
            if (done()) return
        }
    }

    /** Every text in a Compose window ([root]: a popup's root view). */
    private fun textsOf(root: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is ViewRootForTest) {
                v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).forEach { n ->
                    n.config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }
}

/**
 * A plain View page, as Home's View rows and the list pages are: a title over a scrolling grid of
 * poster tiles (3 a row), the anchors the menus are opened from.
 */
class MenusHost : AppCompatActivity() {
    lateinit var scroller: ScrollView
        private set
    private val tiles = ArrayList<View>()

    fun tile(i: Int): View = tiles[i]

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Lumora)
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * d).toInt(), (48 * d).toInt(), (16 * d).toInt(), (600 * d).toInt())
        }
        column.addView(
            TextView(this).apply {
                text = "Movies"
                textSize = 28f
                setTextColor(Color.WHITE)
                setPadding(0, 0, 0, (16 * d).toInt())
            },
        )
        val colours = intArrayOf(0xFF3B4A6B.toInt(), 0xFF6B3B4A.toInt(), 0xFF3B6B55.toInt(), 0xFF6B5A3B.toInt(), 0xFF4A3B6B.toInt(), 0xFF3B636B.toInt())
        val width = resources.displayMetrics.widthPixels - (32 * d).toInt()
        val gap = (8 * d).toInt()
        val tileW = (width - 2 * gap) / 3
        repeat(4) { r ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.START }
            repeat(3) { c ->
                val tile = FrameLayout(this).apply {
                    background = GradientDrawable().apply {
                        cornerRadius = 8 * d
                        setColor(colours[(r * 3 + c) % colours.size])
                    }
                    isLongClickable = true
                }
                tiles += tile
                row.addView(tile, LinearLayout.LayoutParams(tileW, tileW * 3 / 2).apply { if (c > 0) leftMargin = gap })
            }
            column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = gap })
        }
        scroller = ScrollView(this).apply {
            setBackgroundColor(0xFF0E0E12.toInt())
            addView(column)
        }
        setContentView(scroller)
    }
}
