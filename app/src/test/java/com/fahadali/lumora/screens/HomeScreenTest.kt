package com.fahadali.lumora.screens

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.moods.TonightPlanner
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.home.HomeFragment
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.main.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Home, Movies and Series in Compose M3E (W2-HOME), on the cover screen and unfolded, dark, under
 * the Fold's status and gesture bars ([fakeBars] before EVERY capture: round 4's "header under the
 * status bar" was found here):
 * - Stremio Home: the hero, Continue watching with progress, the Top 10's ink numerals, the rows
 *   further down, a tile's long-press StillMenu (every window), a pull half way;
 * - the cover screen's remote (Now card, moods, Tonight);
 * - each empty state (no playlist, update failed, no catalog addons, live TV only);
 * - the IPTV subscription notice;
 * - Movies and Series at the top with the bar out and the top strip open.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class HomeScreenTest {

    // ── Stremio Home ──

    @Test fun homeCoverDark() = stremioHome("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun homeUnfoldedDark() = stremioHome("unfolded")

    /** Pure black: the glow at the top only, and #000 under the rows. */
    @Test fun homePureBlackCover() {
        Screens.watchdog("home_pure_black", 300)
        val pid = Screens.seedStremioProfile()
        seedProgress(pid)
        val theme = com.fahadali.lumora.data.ThemePrefs
        theme.setPureBlack(Screens.app(), true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                Screens.settle(6000)
                scenario.onActivity { shot(it, "home_pure_black_cover_1") }
                scenario.onActivity { a -> scrollPage(a, a.resources.displayMetrics.heightPixels * 0.9f) }
                Screens.settle(2500)
                scenario.onActivity { shot(it, "home_pure_black_cover_2") }
            }
        } finally {
            theme.setPureBlack(Screens.app(), false)
        }
    }

    private fun stremioHome(size: String) {
        Screens.watchdog("home_$size", 400)
        val pid = Screens.seedStremioProfile()
        seedProgress(pid)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(6000)
            scenario.onActivity { shot(it, "home_${size}_dark_1") }
            // Down the page: Continue watching, the Top 10, the catalogs.
            for (n in 2..4) {
                scenario.onActivity { a -> scrollPage(a, (a.resources.displayMetrics.heightPixels * 0.7f)) }
                Screens.settle(2500)
                scenario.onActivity { shot(it, "home_${size}_dark_$n") }
            }
            // W3-POLISH-A / W5-HOME: the ONE top treatment mid-scroll (one and two screens down), the
            // strip and the bar out as a small scroll up brings them: only the SHELL's protection
            // (TopProtectionView, fed by the page's art bottom) under the status bar, no band of the
            // page's own (HomeTopProtection is gone) and no shade of the avatar's own; the bar fading
            // up into the page.
            scenario.onActivity { a -> scrollTop(a) }
            Screens.settle(1500)
            for (n in 1..2) {
                scenario.onActivity { a -> scrollPage(a, a.resources.displayMetrics.heightPixels.toFloat()) }
                Screens.settle(2000)
                scenario.onActivity { a ->
                    FloatingBarHider.of(a.floatingBar).show()
                    a.topStrip.setScrollHidden(false)
                }
                Screens.settle(900)
                scenario.onActivity { shot(it, "home_${size}_scroll$n") }
            }
            // Back where the long-press expects the page (three screens down).
            scenario.onActivity { a -> scrollPage(a, a.resources.displayMetrics.heightPixels * 0.1f) }
            Screens.settle(1500)
            // A tile's long-press: the StillMenu at its still spot (every window).
            scenario.onActivity { a ->
                val tile = tiles(a).firstOrNull()
                tile?.config?.getOrNull(SemanticsActions.OnLongClick)?.action?.invoke()
            }
            // The popup's window and its enter animation run on frames, and a frame of this page
            // takes long in Robolectric: wait for the window, then for the animation (TilesScreenTest).
            var act: MainActivity? = null
            scenario.onActivity { act = it }
            val up = act?.let { waitForPopup(it, 20_000) } ?: false
            // Robolectric draws no frames of its own, and a Compose popup is positioned (and shown:
            // it stays transparent until then) from its anchor's onGloballyPositioned, which the
            // page's AndroidComposeView dispatches from its draw pass. Home's page had no draw after
            // the long-press, so the popup's window was up but empty (round 2 critics: "no menu").
            // A phone draws every frame: draw the window on every frame here too, then capture.
            act?.let { a -> frames(90) { drawOnce(a) } }
            val key = act?.let { home(it) }?.let { menuKey(it) }
            check(up && key != null) { "home_${size}_menu: the long-press menu didn't open (popup=$up, key=$key)" }
            scenario.onActivity { a -> fakeBars(a); Screens.captureWindows(a, "home_${size}_menu") }
            scenario.onActivity { a -> a.onBackPressedDispatcher.onBackPressed() }
            Screens.settle(800)

            // Back to the top, then a pull half way (the contained LoadingIndicator, the hero stretched).
            scenario.onActivity { a -> scrollTop(a) }
            Screens.settle(1500)
            pullAndCapture(scenario, "home_${size}_pulling")

            // Movies and Series at the top: the bar out, then the top strip opened.
            for ((id, name) in listOf(R.id.nav_movies to "movies", R.id.nav_series to "series")) {
                scenario.onActivity { it.select(id) }
                Screens.settle(4000)
                scenario.onActivity { a -> FloatingBarHider.of(a.floatingBar).show() }
                Screens.settle(600)
                scenario.onActivity { shot(it, "home_${name}_${size}_bar") }
                scenario.onActivity { it.topStrip.expand() }
                Screens.settle(1500)
                scenario.onActivity { shot(it, "home_${name}_${size}_bar_open") }
                scenario.onActivity { it.topStrip.collapseSoon(now = true) }
                Screens.settle(800)
            }
        }
    }

    // ── The cover screen's remote ──

    @Test fun homeRemoteCoverDark() = remote("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun homeRemoteUnfoldedDark() = remote("unfolded")

    private fun remote(size: String) {
        Screens.watchdog("home_remote_$size", 400)
        val pid = Screens.seedStremioProfile()
        LumoraPrefs.prefs(Screens.app()).edit().putString(LumoraPrefs.KEY_COVER_HOME, LumoraPrefs.COVER_REMOTE).commit()
        seedProgress(pid)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(6000)
            scenario.onActivity { shot(it, "home_remote_${size}_dark_1") }
            // Tonight (its window opens at 17:00, so the render hands the page a plan): two films.
            scenario.onActivity { a ->
                fun film(id: String, title: String, min: Int) = TonightPlanner.FilmPick(
                    TonightPlanner.FilmCandidate(
                        url = Stremio.key(Stremio.TYPE_MOVIE, id), title = title, minutes = min, started = false, inMyList = true, addedAt = 0L,
                        backdrop = "https://images.metahub.space/background/medium/$id/img",
                    ),
                )
                val plan = TonightPlanner.Plan(show = null, film = film("tt0137523", "Fight Club", 139), minutes = 282)
                home(a)?.showTonightForTest(plan)
            }
            Screens.settle(3000)
            scenario.onActivity { shot(it, "home_remote_${size}_tonight") }
            scenario.onActivity { a -> scrollPage(a, a.resources.displayMetrics.heightPixels * 0.5f) }
            Screens.settle(2500)
            scenario.onActivity { shot(it, "home_remote_${size}_dark_2") }
        }
    }

    // ── Empty states (the first thing a new user sees) ──

    @Test fun emptyNoPlaylistCover() = empty("cover", "no_playlist") { noQuestion() }

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun emptyNoPlaylistUnfolded() = empty("unfolded", "no_playlist") { noQuestion() }

    @Test fun emptyUpdateFailedCover() = empty("cover", "update_failed") { failedPlaylist() }

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun emptyUpdateFailedUnfolded() = empty("unfolded", "update_failed") { failedPlaylist() }

    @Test fun emptyNoCatalogsCover() = empty("cover", "no_catalogs") { bareStremio() }

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun emptyNoCatalogsUnfolded() = empty("unfolded", "no_catalogs") { bareStremio() }

    @Test fun emptyLiveOnlyCover() = empty("cover", "live_only") { liveOnly() }

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun emptyLiveOnlyUnfolded() = empty("unfolded", "live_only") { liveOnly() }

    private fun empty(size: String, name: String, seed: () -> Unit) {
        Screens.watchdog("home_empty_${name}_$size", 240)
        seed()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(4000)
            scenario.onActivity { shot(it, "home_empty_${name}_$size") }
        }
    }

    // ── The IPTV subscription notice ──

    @Test fun expiryNoticeCover() = expiry("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun expiryNoticeUnfolded() = expiry("unfolded")

    private fun expiry(size: String) {
        Screens.watchdog("home_expiry_$size", 300)
        val pid = Screens.seedIptvPlaylist()
        runBlocking {
            val db = Screens.app().database
            db.playlists().get(pid)?.let { db.playlists().update(it.copy(expiresAt = System.currentTimeMillis() + 2 * DAY + HOUR)) }
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(5000)
            scenario.onActivity { shot(it, "home_expiry_${size}_1") }
            scenario.onActivity { a -> scrollPage(a, a.resources.displayMetrics.heightPixels * 0.5f) }
            Screens.settle(2000)
            scenario.onActivity { shot(it, "home_expiry_${size}_2") }
        }
    }

    // ── Seeds ──

    /** The Matrix 40% in, and an episode part-way: Continue watching with progress (and the Now card). */
    private fun seedProgress(pid: Long) = runBlocking {
        val repo = Screens.app().repository
        val film = Stremio.key(Stremio.TYPE_MOVIE, "tt0133093")
        repo.saveProgress(
            pid, film, 54 * MINUTE, 136 * MINUTE,
            WatchProgressEntity(film, 54 * MINUTE, 136 * MINUTE, playlistId = pid, title = "The Matrix (1999)",
                poster = "https://images.metahub.space/poster/medium/tt0133093/img"),
            push = false,
        )
        // An episode as the player saves it (PlayerActivity.progressMeta from the queue item, as
        // NextEpisode builds it): "3. <episode>" under "<show> · Season 2".
        val ep = Stremio.key(Stremio.TYPE_SERIES, "tt0903747:2:3")
        repo.saveProgress(
            pid, ep, 20 * MINUTE, 47 * MINUTE,
            WatchProgressEntity(ep, 20 * MINUTE, 47 * MINUTE, updatedAt = System.currentTimeMillis() - HOUR, playlistId = pid,
                title = "3. Bit by a Dead Bee", subtitle = "Breaking Bad · Season 2", poster = "https://images.metahub.space/poster/medium/tt0903747/img"),
            push = false,
        )
    }

    private fun noQuestion() {
        Screens.app().settings.prefs.edit().putBoolean("ask_source_at_start", false).commit()
    }

    /** An M3U playlist whose only update failed: nothing in it, and the error. */
    private fun failedPlaylist() = runBlocking {
        val app = Screens.app()
        val pid = app.database.playlists().insert(
            PlaylistEntity(name = "My TV", source = "http://tv.example.com/list.m3u", lastError = "HTTP 404 Not Found", updatedAt = System.currentTimeMillis() - HOUR)
        )
        noQuestion()
        app.settings.activePlaylistId = pid
    }

    /** A Stremio profile with no addons at all. */
    private fun bareStremio() = runBlocking {
        val app = Screens.app()
        val p = app.repository.createStremioProfile("Me")
        noQuestion()
        app.settings.prefs.edit().putBoolean(MainActivity.stremioOfferedKey(p.id), true).commit()
        app.stremioProfiles.lastProfile = p.id
        app.settings.activePlaylistId = p.id
    }

    /** An M3U playlist of live channels only (no favourites, nothing watched). */
    private fun liveOnly() = runBlocking {
        val app = Screens.app()
        val db = app.database
        val pid = db.playlists().insert(PlaylistEntity(name = "Free TV", source = "http://free.example.com/tv.m3u", updatedAt = System.currentTimeMillis() - HOUR))
        val rows = listOf("BBC One", "BBC Two", "ITV1", "Channel 4", "Sky News", "CNN").mapIndexed { i, name ->
            ChannelEntity(
                playlistId = pid, position = i, name = name, groupTitle = "UK",
                logo = "https://images.metahub.space/logo/medium/tt0133093/img",
                url = "http://free.example.com/live/$i.ts", kind = Kind.LIVE,
            )
        }
        db.channels().insertAll(rows)
        db.playlists().get(pid)?.let { db.playlists().update(it.copy(channelCount = rows.size)) }
        noQuestion()
        app.settings.activePlaylistId = pid
    }

    // ── Steps ──

    /** The bars where the phone has them, then the window as drawn (every capture). */
    private fun shot(a: MainActivity, name: String) {
        fakeBars(a)
        Screens.captureNow(a, name)
    }

    /** The Home page on show (Home, Movies or Series). */
    private fun home(a: MainActivity): HomeFragment? =
        a.supportFragmentManager.fragments.filterIsInstance<HomeFragment>().firstOrNull { !it.isHidden && it.isAdded }

    /** A pull from the top of the page, half way, captured; then let go short of a refresh. */
    private fun pullAndCapture(scenario: ActivityScenario<MainActivity>, name: String) {
        var downAt = 0L
        var y = 0f
        var x = 0f
        scenario.onActivity { a ->
            val d = a.resources.displayMetrics.density
            x = a.window.decorView.width / 2f
            y = 420 * d
            downAt = android.os.SystemClock.uptimeMillis()
            touch(a, MotionEvent.ACTION_DOWN, downAt, downAt, x, y)
        }
        repeat(10) {
            Screens.settle(16)
            scenario.onActivity { a ->
                y += 12 * a.resources.displayMetrics.density
                touch(a, MotionEvent.ACTION_MOVE, downAt, android.os.SystemClock.uptimeMillis(), x, y)
            }
        }
        Screens.settle(48)
        scenario.onActivity { shot(it, name) }
        scenario.onActivity { a -> touch(a, MotionEvent.ACTION_UP, downAt, android.os.SystemClock.uptimeMillis(), x, y) }
        Screens.settle(1500)
        scenario.onActivity { shot(it, "${name}_after") }
    }

    private fun touch(a: MainActivity, action: Int, downAt: Long, t: Long, x: Float, y: Float) {
        MotionEvent.obtain(downAt, t, action, x, y, 0).also { a.window.decorView.dispatchTouchEvent(it); it.recycle() }
    }

    /** [n] frames of app time on the main looper (no wall time: a slow frame still counts as one), [each] after every one. */
    private fun frames(n: Int, each: () -> Unit = {}) {
        repeat(n) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16))
            each()
        }
    }

    /** The open long-press menu's key on [f]'s page (null: none), read through its HomeUi. */
    private fun menuKey(f: HomeFragment): String? = runCatching {
        val field = HomeFragment::class.java.declaredFields.first { it.name == "ui" }.apply { isAccessible = true }
        val ui = field.get(f) as? com.fahadali.lumora.ui.home.HomeUi
        ui?.longPress?.key
    }.getOrNull()

    /** True once a window other than the activity's (the StillMenu's popup) is up, within [ms]. */
    private fun waitForPopup(a: MainActivity, ms: Long): Boolean {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            Screens.settle(100)
            @Suppress("UNCHECKED_CAST")
            val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
            val up = names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? View }
                .any { it !== a.window.decorView && it.isAttachedToWindow && it.width > 0 && it.height > 0 }
            if (up) return true
        }
        return false
    }

    /** The page's list scrolled by [dy] px through its semantics (a LazyColumn has no View to scroll). */
    private fun scrollPage(a: MainActivity, dy: Float) {
        val list = nodes(a, merged = false).firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == LIST_TAG && !hiddenPage(it) }
        list?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, dy)
    }

    private fun scrollTop(a: MainActivity) {
        val list = nodes(a, merged = false).firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == LIST_TAG && !hiddenPage(it) }
        list?.config?.getOrNull(SemanticsActions.ScrollToIndex)?.action?.invoke(0)
    }

    /** A node of a page that isn't shown (hidden sections keep their composition). */
    private fun hiddenPage(n: SemanticsNode): Boolean = n.boundsInWindow.width <= 0f

    /** Row tiles fully on screen (narrower than the page: not a row header, not the hero), top to bottom. */
    private fun tiles(a: MainActivity): List<SemanticsNode> {
        val d = a.resources.displayMetrics.density
        val w = a.window.decorView.width
        val h = a.window.decorView.height
        return nodes(a, merged = true)
            .filter { it.config.getOrNull(SemanticsActions.OnLongClick) != null }
            .filter { n ->
                val b = n.boundsInWindow
                b.width > 0f && b.width < w * 0.6f && b.top > 120 * d && b.bottom < h - 120 * d
            }
            .sortedWith(compareBy({ it.boundsInWindow.top }, { it.boundsInWindow.left }))
    }

    /** The Compose nodes in [a]'s window, laid out first (Robolectric draws no frames of its own). */
    private fun nodes(a: MainActivity, merged: Boolean): List<SemanticsNode> {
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
        walk(a.window.decorView)
        return out
    }

    private companion object {
        /** HomeScreen's list tag (ui.home.LIST_TAG). */
        const val LIST_TAG = "home_list"
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
    }
}

/** One draw of the window into a throwaway bitmap (a render pass, as the phone makes every frame). */
fun drawOnce(a: android.app.Activity) {
    val v = a.window.decorView
    val bmp = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
    v.draw(android.graphics.Canvas(bmp))
    bmp.recycle()
}
