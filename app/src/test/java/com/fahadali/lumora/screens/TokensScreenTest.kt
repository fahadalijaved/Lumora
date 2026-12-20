package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.HistoryEntry
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.stremio.EpisodeFeeds
import com.fahadali.lumora.data.stremio.FeedData
import com.fahadali.lumora.data.stremio.FeedStore
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.StoredEpisode
import com.fahadali.lumora.data.stremio.StoredShow
import com.fahadali.lumora.ui.details.DetailsActivity
import com.fahadali.lumora.ui.details.QuickLookSheet
import com.fahadali.lumora.ui.downloads.DownloadsActivity
import com.fahadali.lumora.ui.library.CalendarActivity
import com.fahadali.lumora.ui.library.HistoryActivity
import com.fahadali.lumora.ui.library.NewEpisodesActivity
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDebug
import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Lumora's tokens on the pages W1-TOKENS touched (docs/M3E_MIGRATION.md): Roboto Flex everywhere,
 * and the Lumora light on their pictures (Downloads' posters and episode stills, the episode lists'
 * pictures, the quick look's card), every glow lit (LumoraGlowDebug) so the renders show it. Cover
 * screen and unfolded, dark.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class)
class TokensScreenTest {

    private val day = 24 * 60 * 60 * 1000L

    @Before fun lit() {
        unstickCompose()
        LumoraGlowDebug.lit = true
        // A feed made by an earlier render of this run (same sandbox) belongs to an app that is gone.
        val f = EpisodeFeeds::class.java.getDeclaredField("feeds").apply { isAccessible = true }
        (f.get(EpisodeFeeds) as MutableMap<*, *>).clear()
    }

    @After fun unlit() {
        LumoraGlowDebug.lit = false
    }

    /**
     * Compose's main-thread dispatcher outlives a test (a static, like the sandbox), and Robolectric
     * empties the main looper between tests. A dispatch or frame it had asked for when a test ended
     * was dropped with the queue while its "already asked" flags stayed set, so it never asked again:
     * every later page drew its first frame and nothing after (a page on its loading indicator with
     * its data ready, a sheet that never rose). Clear the flags and ask once more, so whatever it
     * still holds runs; the snapshot manager's "sent" flag likewise. Test harness only.
     */
    private fun unstickCompose() {
        val main = AndroidUiDispatcher.Main[ContinuationInterceptor] as? AndroidUiDispatcher ?: return
        val cls = AndroidUiDispatcher::class.java
        val stuck = listOf("scheduledTrampolineDispatch", "scheduledFrameDispatch").filter { name ->
            val f = cls.getDeclaredField(name).apply { isAccessible = true }
            f.getBoolean(main).also { f.setBoolean(main, false) }
        }
        val sent = Class.forName("androidx.compose.ui.platform.GlobalSnapshotManager").getDeclaredField("sent")
            .apply { isAccessible = true }.get(null) as java.util.concurrent.atomic.AtomicBoolean
        val wasSent = sent.getAndSet(false)
        if (stuck.isNotEmpty() || wasSent) System.err.println("TokensScreenTest: Compose's dispatcher was stuck ($stuck, sent=$wasSent)")
        main.dispatch(EmptyCoroutineContext, Runnable { })
        Snapshot.sendApplyNotifications()
        drain(300)
    }

    /**
     * [cls] built from [intent] and set up, then [block]; destroyed after, its last frames left to
     * run out. Robolectric's controller as ShellDialogsScreenTest has it, not the androidx scenario:
     * with that, a test after the first lost its later frames (the Downloads page stayed on its
     * loading indicator with its data ready, the quick look's window never drew).
     */
    private fun <A : Activity> launch(cls: Class<A>, intent: Intent, block: (A) -> Unit) {
        val c = Robolectric.buildActivity(cls, intent).setup()
        try {
            block(c.get())
        } finally {
            runCatching { if (!c.get().isDestroyed) c.pause().stop().destroy() }
            drain(500)
        }
    }

    /**
     * [Screens.settle] that also hands Compose the state written outside a composition (a Room
     * flow's answer, a feed, a sheet's open) every 100 ms, as Compose's own test rule does when it
     * waits: under Robolectric the global snapshot's apply notifications were never sent, so a page
     * that showed its loading indicator first stayed on it with its data ready (the recomposer idle,
     * the change unseen) unless something else drew a frame. The app itself is unchanged.
     */
    private fun settle(ms: Long) {
        var left = ms
        while (left > 0) {
            Snapshot.sendApplyNotifications()
            val step = minOf(100L, left)
            Screens.settle(step)
            left -= step
        }
        Snapshot.sendApplyNotifications()
    }

    /** [settle]s in 200 ms steps until [done] (true), or false after [ms]. */
    private fun waitFor(ms: Long, done: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (done()) return true
            settle(200)
        }
        return done()
    }

    /** The windows over [a] (dialogs, sheets), not its own. */
    private fun windows(a: Activity): List<View> {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
        return names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? View }
            .filter { it !== a.window.decorView && it.isAttachedToWindow && it.width > 0 && it.height > 0 }
    }

    /** Where [text] starts (its top) in any window over [a], or null when it isn't on one. */
    private fun textTop(a: Activity, text: String): Float? {
        val nodes = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (v is ViewRootForTest) nodes += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        windows(a).forEach(::walk)
        // As text, or as the logo that stands for it (its description).
        return nodes.firstOrNull { n ->
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } ||
                n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == text }
        }?.boundsInWindow?.top
    }

    /** True once a window over [a] shows [text] at the same place twice in a row (the sheet has risen). */
    private fun sheetSettled(a: Activity, text: String): Boolean {
        var last: Float? = null
        return waitFor(15_000) {
            val top = textTop(a, text)
            val still = top != null && top == last
            last = top
            still
        }
    }

    /**
     * [settle] after the screen went, through anything it left queued (as
     * ShellDialogsScreenTest does): a destroyed page's queued task that throws is reported and the
     * queue run to the end. Stopping on it left frames pending, and every later test's Compose drew
     * nothing after its first frame (the Downloads page stayed on its loading indicator).
     */
    private fun drain(ms: Long) {
        repeat(5) {
            try {
                settle(ms)
                return
            } catch (e: RuntimeException) {
                System.err.println("TokensScreenTest: a destroyed screen's queued task threw: $e")
            }
        }
    }

    // ── Downloads ──

    @Test @Config(qualifiers = Screens.COVER)
    fun downloadsCover() = downloads("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun downloadsUnfolded() = downloads("unfolded")

    /** A show's episodes (their stills), straight into its view. One launch per test: a second one in the same test lost its window. */
    @Test @Config(qualifiers = Screens.COVER)
    fun downloadsShowCover() = downloads("cover", show = "stremio:series:tt0903747")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun downloadsShowUnfolded() = downloads("unfolded", show = "stremio:series:tt0903747")

    private fun downloads(size: String, show: String? = null) {
        val name = if (show == null) "tokens_downloads_${size}_dark" else "tokens_downloads_show_${size}_dark"
        Screens.watchdog(name, 300)
        val pid = Screens.seedStremioProfile()
        seedDownloads(pid)
        launch(DownloadsActivity::class.java, DownloadsActivity.intent(Screens.app(), show)) { a ->
            // The profiles (Room) come a moment after the first frame, a show's view once its saved
            // meta is read; then the posters (Coil).
            val ready = waitFor(15_000) { a.page(a.ui.shownShow).ready && a.ui.shownShow == show }
            assertTrue("$name: the page never left its loading indicator", ready)
            settle(3000)
            Screens.captureNow(a, name)
        }
    }

    /** A paused film, a failed episode, a finished film and two finished shows (one with three episodes). */
    private fun seedDownloads(pid: Long) {
        val now = System.currentTimeMillis()
        fun poster(id: String) = "https://images.metahub.space/poster/medium/$id/img"
        fun backdrop(id: String) = "https://images.metahub.space/background/medium/$id/img"
        val gb = 1_000_000_000L
        fun episode(show: String, name: String, s: Int, e: Int, title: String, state: DownloadItem.State, at: Long) = DownloadItem(
            id = "stremio:series:$show:$s:$e|https://dl.example.com/$show-$s-$e.mkv",
            title = "$name · S$s E$e · $title",
            subtitle = "1080p · 1.4 GB",
            poster = poster(show),
            url = "https://dl.example.com/$show-$s-$e.mkv",
            total = 1_400_000_000L,
            done = if (state == DownloadItem.State.DONE) 1_400_000_000L else 300_000_000L,
            state = state,
            createdAt = at,
            progressKey = "stremio:series:$show:$s:$e",
            playlistId = pid,
            showKey = "stremio:series:$show",
            showTitle = name,
            season = s,
            episode = e,
            still = backdrop(show),
            error = if (state == DownloadItem.State.FAILED) "HTTP 403" else null,
        )
        val items = listOf(
            DownloadItem(
                id = "stremio:movie:tt0133093|https://dl.example.com/matrix.mkv",
                title = "The Matrix", subtitle = "1080p · 2.0 GB", poster = poster("tt0133093"),
                url = "https://dl.example.com/matrix.mkv", total = 2 * gb, done = 9 * gb / 10,
                state = DownloadItem.State.PAUSED, createdAt = now - 60_000,
                progressKey = "stremio:movie:tt0133093", playlistId = pid,
            ),
            episode("tt0944947", "Game of Thrones", 1, 1, "Winter Is Coming", DownloadItem.State.FAILED, now - 120_000),
            DownloadItem(
                id = "stremio:movie:tt1375666|https://dl.example.com/inception.mkv",
                title = "Inception", subtitle = "4K · 3.1 GB", poster = poster("tt1375666"),
                url = "https://dl.example.com/inception.mkv", total = 3_100_000_000L, done = 3_100_000_000L,
                state = DownloadItem.State.DONE, createdAt = now - 3 * day,
                progressKey = "stremio:movie:tt1375666", playlistId = pid, downloaded = true,
            ),
            episode("tt0903747", "Breaking Bad", 1, 1, "Pilot", DownloadItem.State.DONE, now - day),
            episode("tt0903747", "Breaking Bad", 1, 2, "Cat's in the Bag...", DownloadItem.State.DONE, now - day),
            episode("tt0903747", "Breaking Bad", 1, 3, "...And the Bag's in the River", DownloadItem.State.DONE, now - day),
            episode("tt2861424", "Rick and Morty", 1, 1, "Pilot", DownloadItem.State.DONE, now - 2 * day),
        )
        File(Screens.app().filesDir, "downloads.json").writeText(Gson().toJson(items))
    }

    // ── Coming up and New episodes (the episode feed) ──

    @Test @Config(qualifiers = Screens.COVER)
    fun calendarCover() = feedPage("calendar", "cover", CalendarActivity::class.java) { pid -> CalendarActivity.intent(Screens.app(), pid) }

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun calendarUnfolded() = feedPage("calendar", "unfolded", CalendarActivity::class.java) { pid -> CalendarActivity.intent(Screens.app(), pid) }

    @Test @Config(qualifiers = Screens.COVER)
    fun newEpisodesCover() = feedPage("new_episodes", "cover", NewEpisodesActivity::class.java) { pid -> NewEpisodesActivity.intent(Screens.app(), pid) }

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun newEpisodesUnfolded() = feedPage("new_episodes", "unfolded", NewEpisodesActivity::class.java) { pid -> NewEpisodesActivity.intent(Screens.app(), pid) }

    private fun <A : Activity> feedPage(name: String, size: String, cls: Class<A>, intent: (Long) -> Intent) {
        Screens.watchdog("tokens_${name}_$size", 300)
        val pid = Screens.seedStremioProfile()
        seedFeed(pid)
        launch(cls, intent(pid)) { a ->
            settle(3500)
            Screens.captureNow(a, "tokens_${name}_${size}_dark")
        }
    }

    /**
     * The profile's feed as the last answer left it (fresh: the page asks nothing): Breaking Bad and
     * Game of Thrones with episodes out in the last days (new), and episodes of them and Rick and
     * Morty coming in the next weeks.
     */
    private fun seedFeed(pid: Long) {
        val now = System.currentTimeMillis()
        fun show(id: String, name: String, vararg eps: StoredEpisode) = StoredShow(
            id = id, name = name,
            poster = "https://images.metahub.space/poster/medium/$id/img",
            logo = "https://images.metahub.space/logo/medium/$id/img",
            status = "Continuing", episodes = eps.toList(),
        )
        fun ep(show: String, s: Int, e: Int, title: String, at: Long) = StoredEpisode("$show:$s:$e", s, e, at, title, null)
        val shows = listOf(
            show("tt0903747", "Breaking Bad", ep("tt0903747", 5, 15, "Granite State", now - 2 * day), ep("tt0903747", 5, 16, "Felina", now - 5 * day)),
            show("tt0944947", "Game of Thrones", ep("tt0944947", 8, 5, "The Bells", now - 3 * day)),
            show("tt2861424", "Rick and Morty", ep("tt2861424", 8, 1, "Summer of All Fears", now - 40 * day)),
        )
        val calendar = listOf(
            show("tt2861424", "Rick and Morty", ep("tt2861424", 8, 2, "Valkyrick", now + 2 * day), ep("tt2861424", 8, 3, "The Rick, The Mort & The Ugly", now + 9 * day)),
            show("tt0944947", "Game of Thrones", ep("tt0944947", 8, 6, "The Iron Throne", now + 4 * day)),
            show("tt0903747", "Breaking Bad", ep("tt0903747", 6, 1, "Ozymandias II", now + 20 * day)),
        )
        val data = FeedData(fetchedAt = now, shows = shows, calendar = calendar, asked = setOf("tt0903747", "tt0944947", "tt2861424"))
        val f = File(File(Screens.app().filesDir, "episodes"), "$pid.json")
        FeedStore.writeFile(f, FeedStore.write(data))
    }

    // ── History ──

    @Test @Config(qualifiers = Screens.COVER)
    fun historyCover() = history("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun historyUnfolded() = history("unfolded")

    private fun history(size: String) {
        Screens.watchdog("tokens_history_$size", 300)
        val pid = Screens.seedStremioProfile()
        val now = System.currentTimeMillis()
        val h = Screens.app().repository.history(pid)
        runBlocking { h.loaded() }
        fun poster(id: String) = "https://images.metahub.space/poster/medium/$id/img"
        // Oldest first: each one goes to the front.
        h.record(HistoryEntry("stremio:series:tt0944947", "Game of Thrones", poster("tt0944947"), Kind.SERIES, "S8 · E6", now - 60 * day))
        h.record(HistoryEntry("stremio:movie:tt0133093", "The Matrix", poster("tt0133093"), Kind.MOVIE, null, now - 12 * day))
        h.record(HistoryEntry("stremio:series:tt2861424", "Rick and Morty", poster("tt2861424"), Kind.SERIES, "S7 · E10", now - 4 * day))
        h.record(HistoryEntry("stremio:movie:tt1375666", "Inception", poster("tt1375666"), Kind.MOVIE, null, now - 2 * day))
        h.record(HistoryEntry("stremio:series:tt0903747", "Breaking Bad", poster("tt0903747"), Kind.SERIES, "S5 · E16", now - day / 2))
        launch(HistoryActivity::class.java, HistoryActivity.intent(Screens.app(), pid)) { a ->
            settle(3000)
            Screens.captureNow(a, "tokens_history_${size}_dark")
        }
    }

    // ── Quick look (over Inception's title page) ──

    @Test @Config(qualifiers = Screens.COVER)
    fun quickLookCover() = quickLook("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun quickLookUnfolded() = quickLook("unfolded")

    private fun quickLook(size: String) {
        Screens.watchdog("tokens_quick_look_$size", 300)
        val pid = Screens.seedStremioProfile()
        val intent = Intent(Screens.app(), DetailsActivity::class.java)
            .putExtra("channel_id", -1L)
            .putExtra("playlist_id", pid)
            .putExtra("fallback_url", "stremio:movie:tt1375666")
            .putExtra("fallback_name", "Inception")
            .putExtra("fallback_poster", "https://images.metahub.space/poster/medium/tt1375666/img")
        val preview = MetaPreview(
            id = "tt0133093", type = "movie", name = "The Matrix",
            poster = "https://images.metahub.space/poster/medium/tt0133093/img",
            background = null, logo = null,
            description = "When a beautiful stranger leads computer hacker Neo to a forbidding underworld, he discovers " +
                "the shocking truth: the life he knows is the elaborate deception of an evil cyber-intelligence.",
            releaseInfo = "1999", imdbRating = "8.7", genres = listOf("Action", "Sci-Fi"), imdbId = "tt0133093",
        )
        launch(DetailsActivity::class.java, intent) { a ->
            settle(7000)
            // One quick look at a time, app-wide: a render before this one in the same sandbox may have left it set.
            QuickLookSheet::class.java.getDeclaredField("showing").apply { isAccessible = true }.setBoolean(null, false)
            QuickLookSheet.show(a, pid, preview, null)
            // The sheet rises on a spring in its own window: shot once its title has stopped moving.
            assertTrue("the quick look never settled on screen", sheetSettled(a, preview.name))
            settle(2000)
            Screens.captureWindows(a, "tokens_quick_look_${size}_dark")
        }
    }
}
