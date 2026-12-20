package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.ui.home.EditRowsActivity
import com.fahadali.lumora.ui.home.HomeRowPrefs
import com.fahadali.lumora.ui.playlists.AccountDialog
import com.fahadali.lumora.ui.playlists.AddPlaylistSheet
import com.fahadali.lumora.ui.playlists.XtreamDialog
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.ui.settings.SettingsActivity
import com.fahadali.lumora.ui.stremio.InstallAddonDialog
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Edit rows, Playlists and Addons (Material 3 Expressive), cover screen, dark, and their dialogs. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = "w384dp-h896dp-port-night-450dpi")
class ListPagesScreenTest {

    private val day = 24 * 60 * 60 * 1000L

    /** Three IPTV playlists (an Xtream login in use, an M3U link, an M3U file) besides the Stremio profile. */
    private fun seedPlaylists(): Long = runBlocking {
        val app = Screens.app()
        Screens.seedStremioProfile()
        val repo = app.repository
        val dao = app.database.playlists()
        val now = System.currentTimeMillis()
        val gold = repo.addXtream("Gold IPTV", "http://gold.example.com:8080", "fahad", "secret", null)
        dao.get(gold)?.let {
            dao.update(it.copy(channelCount = 12450, updatedAt = now - 2 * 60 * 60 * 1000L, expiresAt = now + 3 * day, maxConnections = 2, accountStatus = "Active"))
        }
        val free = repo.addPlaylist("Free TV", "https://iptv.example.org/free.m3u", null)
        dao.get(free)?.let { dao.update(it.copy(channelCount = 840, updatedAt = now - 3 * day)) }
        val sports = repo.addPlaylist("Sports", "content://downloads/sports.m3u", null)
        dao.get(sports)?.let { dao.update(it.copy(lastError = "HTTP 404")) }
        app.settings.activePlaylistId = gold
        gold
    }

    private fun settings(page: SettingsActivity.Page, name: String, then: (FragmentActivity) -> Unit = {}, dialog: Boolean = false) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java).putExtra("page", page.name)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            Screens.settle(2500)
            if (dialog) {
                var activity: FragmentActivity? = null
                scenario.onActivity { activity = it }
                then(activity!!)
                Screens.settle(1500)
                captureWindows(activity!!, name)
            } else {
                scenario.onActivity { Screens.capture(it, name) }
            }
        }
    }

    @Test fun playlists() {
        Screens.watchdog("list_playlists", 300)
        seedPlaylists()
        settings(SettingsActivity.Page.PLAYLISTS, "list_playlists_cover_dark")
    }

    @Test fun playlistsEmpty() {
        Screens.watchdog("list_playlists_empty", 300)
        Screens.seedStremioProfile()
        settings(SettingsActivity.Page.PLAYLISTS, "list_playlists_empty_cover_dark")
    }

    @Test fun addPlaylistSheet() {
        Screens.watchdog("list_add_sheet", 300)
        seedPlaylists()
        settings(SettingsActivity.Page.PLAYLISTS, "list_add_sheet_cover_dark", dialog = true, then = {
            M3eDialogFragment.show(it.supportFragmentManager, AddPlaylistSheet(), AddPlaylistSheet.TAG)
        })
    }

    @Test fun xtreamDialog() {
        Screens.watchdog("list_xtream", 300)
        val gold = seedPlaylists()
        settings(SettingsActivity.Page.PLAYLISTS, "list_xtream_cover_dark", dialog = true, then = { a ->
            val p: PlaylistEntity = runBlocking { Screens.app().database.playlists().get(gold)!! }
            M3eDialogFragment.show(a.supportFragmentManager, XtreamDialog.newInstance(p), XtreamDialog.TAG)
        })
    }

    @Test fun accountDialog() {
        Screens.watchdog("list_account", 300)
        val gold = seedPlaylists()
        settings(SettingsActivity.Page.PLAYLISTS, "list_account_cover_dark", dialog = true, then = { a ->
            M3eDialogFragment.show(a.supportFragmentManager, AccountDialog.newInstance(gold, true), AccountDialog.TAG)
        })
    }

    @Test fun addons() {
        Screens.watchdog("list_addons", 300)
        Screens.seedStremioProfile()
        settings(SettingsActivity.Page.ADDONS, "list_addons_cover_dark")
    }

    @Test fun installAddonDialog() {
        Screens.watchdog("list_install_addon", 300)
        Screens.seedStremioProfile()
        settings(SettingsActivity.Page.ADDONS, "list_install_addon_cover_dark", dialog = true, then = { a ->
            InstallAddonDialog.show(a, "https://torrentio.strem.fun/manifest.json")
        })
    }

    /**
     * The activity and every window over it (a Compose dialog or sheet is a window of its own), drawn
     * without waiting for idle: a focused text field's cursor blinks for ever and Roborazzi's screen
     * capture (Espresso idle) hung on it. A dialog smaller than the screen is centred, under its dim.
     */
    private fun captureWindows(activity: Activity, name: String) {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
        val roots = names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? android.view.View }
        val main = activity.window.decorView
        val bmp = android.graphics.Bitmap.createBitmap(main.width, main.height, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        main.draw(canvas)
        for (v in roots) {
            if (v === main || v.width == 0 || v.height == 0) continue
            val lp = v.layoutParams as? android.view.WindowManager.LayoutParams
            if (lp != null && lp.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) {
                canvas.drawColor(android.graphics.Color.argb((lp.dimAmount * 255).toInt(), 0, 0, 0))
            }
            val at = IntArray(2).also { v.getLocationOnScreen(it) }
            if (at[0] == 0 && at[1] == 0) {
                at[0] = (main.width - v.width) / 2
                at[1] = (main.height - v.height) / 2
            }
            canvas.save()
            canvas.translate(at[0].toFloat(), at[1].toFloat())
            v.draw(canvas)
            canvas.restore()
        }
        File(Screens.out).mkdirs()
        File(Screens.out, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    /** A finger on the activity's window: down at ([x], [y]) px, moved by [dy] in steps (a frame each). */
    private fun touch(activity: Activity, action: Int, x: Float, y: Float, time: Long) {
        val ev = android.view.MotionEvent.obtain(time, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
        activity.window.decorView.dispatchTouchEvent(ev)
        ev.recycle()
    }

    private fun editRows(name: String, hidden: Set<String> = emptySet(), many: Boolean = false, act: (Activity) -> Unit = {}) {
        val pid = Screens.seedStremioProfile()
        val app = Screens.app()
        val keys = mutableListOf("resume", "fav", "because:tt1", "because:tt2")
        val titles = mutableListOf("Continue watching", "My List", "Because you watched Tangled", "Because you watched Criminal Minds")
        val blocks = mutableListOf("", "", "", "")
        listOf("Popular" to "movie", "Popular" to "series", "Year" to "movie", "Year" to "series", "Language" to "movie", "Featured" to "movie")
            .let { base -> if (!many) base else base + (1..16).map { "Genre $it" to (if (it % 2 == 0) "series" else "movie") } }
            .forEach { (n, k) ->
                keys += "cat:$k:$n"
                titles += "$n · ${if (k == "movie") "Movies" else "Series"}"
                blocks += HomeRowPrefs.BLOCK_CATEGORIES
            }
        if (hidden.isNotEmpty()) app.settings.setHiddenRows(pid, "home", hidden)
        lastPid = pid
        val intent = EditRowsActivity.intent(ApplicationProvider.getApplicationContext(), pid, "home", keys, titles, blocks)
        ActivityScenario.launch<EditRowsActivity>(intent).use { scenario ->
            Screens.settle(2000)
            // On the test thread (Robolectric's main thread): the steps settle frames in between.
            var activity: Activity? = null
            scenario.onActivity { activity = it }
            act(activity!!)
            Screens.settle(800)
            Screens.captureNow(activity!!, name)
        }
    }

    private var lastPid = -1L

    @Test fun editRowsDrag() {
        Screens.watchdog("list_edit_rows_drag", 300)
        // Continue watching's handle (16dp in, the first row's middle), dragged down past two rows.
        var down = 0L
        val x = 147f
        val y0 = 639f
        editRows("list_edit_rows_dropped_cover_dark", act = { a ->
            down = android.os.SystemClock.uptimeMillis()
            touch(a, android.view.MotionEvent.ACTION_DOWN, x, y0, down)
            for (i in 1..24) {
                Screens.settle(32)
                touch(a, android.view.MotionEvent.ACTION_MOVE, x, y0 + i * 20f, down)
            }
            Screens.settle(300)
            Screens.captureNow(a, "list_edit_rows_dragging_cover_dark")
            touch(a, android.view.MotionEvent.ACTION_UP, x, y0 + 24 * 20f, down)
        })
        val order = HomeRowPrefs.order(Screens.app().settings.prefs, lastPid, "home")
        org.junit.Assert.assertTrue("dragged order saved: $order", order.isNotEmpty() && order.first() != "resume")
    }

    @Test fun editRowsSearch() {
        Screens.watchdog("list_edit_rows_search", 300)
        editRows("list_edit_rows_search_cover_dark", many = true, act = { a ->
            // The bar's Search (left of Reset).
            touch(a, android.view.MotionEvent.ACTION_DOWN, 867f, 89f, android.os.SystemClock.uptimeMillis())
            touch(a, android.view.MotionEvent.ACTION_UP, 867f, 89f, android.os.SystemClock.uptimeMillis())
            Screens.settle(600)
            for (c in "year") {
                val code = android.view.KeyEvent.keyCodeFromString("KEYCODE_" + c.uppercaseChar())
                a.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
                a.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
                Screens.settle(50)
            }
        })
    }

    @Test fun editRows() {
        Screens.watchdog("list_edit_rows", 300)
        editRows("list_edit_rows_cover_dark", hidden = setOf("because:tt2", "cat:movie:Year"))
    }
}
