package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.ui.guide.EpgGridView
import com.fahadali.lumora.ui.guide.GuideActivity
import com.fahadali.lumora.ui.guide.ProgrammeDialog
import com.fahadali.lumora.ui.m3e.components.OwnHeaderPage
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.work.Reminders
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

/**
 * The TV guide, one channel's guide and the programme sheet in Material 3 Expressive (W1-GUIDE), on
 * the cover screen and unfolded, dark, with Screens.seedIptvPlaylist (today's guide, plus yesterday
 * and tomorrow seeded here so the day tabs have somewhere to go):
 *
 * - the guide section at now (the kit's top bar: its title, "Live TV" under it, under the chip row's back, the category, Now, the days,
 *   the grid in the scheme's colours) and on another day (Tomorrow tapped);
 * - the category sheet, the channel list's (UK's categories under "UK", the prefix stripped; All channels picked: the grid follows);
 * - the programme sheet for a show on now (Watch live), an aired show with catch-up (Catch up) and an
 *   upcoming one (Remind me + Watch live; tapped: the reminder is set, with Undo); the same sheet through
 *   ProgrammeDialog.show (Search's way, the overlay);
 * - the channel's own guide (GuideActivity): its rows, an upcoming show's sheet, and that sheet still
 *   open after the activity is made again, as a fold does it;
 * - no guide yet (Load guide), and offline (the guide download waiting for a connection).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class GuideScreenTest {

    // ── The guide section ──

    @Test fun guideCover() = guide("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun guideUnfolded() = guide("unfolded")

    private fun guide(size: String) {
        Screens.watchdog("guide_$size", 400)
        val pid = Screens.seedIptvPlaylist()
        seedOtherDays(pid)
        withMain { a ->
            a.select(R.id.nav_guide)
            fakeBars(a)
            waitFor(30_000) { grid(a)?.channels?.isNotEmpty() == true }
            Screens.settle(2500)
            val page = section(a, R.id.nav_guide)
            assertTrue("the guide draws its own header", page is OwnHeaderPage)
            assertTrue("no SESL collapsing header", noSeslHeader(a))
            assertTrue("the strip's back is its back", a.topBar.value.back)
            val t = texts(page(a))
            assertTrue("its title: $t", a.getString(R.string.tv_guide) in t)
            assertTrue("the destination it belongs to, over the title: $t", a.getString(R.string.tab_live) in t)
            assertTrue("the category and Now: $t", a.getString(R.string.favorites) in t && a.getString(R.string.now) in t)
            assertTrue("the days: $t", a.getString(R.string.today) in t && a.getString(R.string.tomorrow) in t)
            fakeBars(a)
            landGrid(a)
            Screens.captureWindows(a, "guide_now_${size}_dark")

            // Another day: its evening.
            click(nodesIn(page(a)), a.getString(R.string.tomorrow))
            Screens.settle(1000)
            // The grid's jump runs in its draws: one draw after the jump's time has passed lands it.
            drawOnce(a)
            Screens.settle(1000)
            val tomorrow = java.time.LocalDate.now().plusDays(1)
            val center = java.time.Instant.ofEpochMilli(grid(a)!!.centerTime).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            assertEquals("the grid went to tomorrow", tomorrow, center)
            landGrid(a)
            fakeBars(a)
            Screens.captureWindows(a, "guide_tomorrow_${size}_dark")
            click(nodesIn(page(a)), a.getString(R.string.now))
            Screens.settle(1000)
            drawOnce(a)
            Screens.settle(1000)

            // The category sheet: All channels picked, the grid follows.
            click(nodesIn(page(a)), a.getString(R.string.m3e_guide_category_cd, a.getString(R.string.favorites)))
            waitFor(10_000) { "Sports" in popupTexts(a) }
            Screens.settle(1500)
            val sheet = popupTexts(a)
            // THE category sheet (the channel list's): its title, the prefix groups with the prefix
            // stripped, never the provider's raw "UK | Sports".
            assertTrue(
                "the categories: $sheet",
                a.getString(R.string.all_channels) in sheet && a.getString(R.string.all_categories) in sheet &&
                    "UK" in sheet && "UK | Sports" !in sheet,
            )
            Screens.captureWindows(a, "guide_category_sheet_${size}_dark")
            click(popups(a).flatMap { nodesIn(it) }, a.getString(R.string.all_channels))
            waitFor(10_000) { (grid(a)?.channels?.size ?: 0) > 3 }
            Screens.settle(1500)
            assertEquals("all 30 channels", 30, grid(a)!!.channels.size)
            assertTrue("the button says so", a.getString(R.string.all_channels) in texts(page(a)))
            fakeBars(a)
            landGrid(a)
            Screens.captureWindows(a, "guide_all_channels_${size}_dark")

            // The programme sheet: on now (Watch live).
            val listener = page as EpgGridView.Listener
            val bbc = grid(a)!!.channels.indexOfFirst { it.name == "BBC One HD" }
            val now = System.currentTimeMillis()
            val shows = programmesOf(pid, grid(a)!!.channels[bbc])
            val onNow = shows.first { now in it.startMs until it.endMs }
            listener.onProgrammeLongClick(bbc, onNow)
            waitFor(10_000) { a.getString(R.string.watch_live) in popupTexts(a) }
            Screens.settle(1500)
            assertTrue("on now: ${popupTexts(a)}", onNow.title in popupTexts(a) && "BBC One HD" in popupTexts(a))
            Screens.captureWindows(a, "guide_programme_on_now_${size}_dark")
            closePopups(a)
            // A window closed: the shell under the real bars again (r4: a stale, shifted shell).
            fakeBars(a)

            // An aired show on a channel with catch-up (Catch up).
            val aired = shows.last { it.endMs <= now }
            listener.onProgrammeLongClick(bbc, aired)
            waitFor(10_000) { a.getString(R.string.catch_up) in popupTexts(a) }
            Screens.settle(1500)
            assertTrue("aired, with catch-up: ${popupTexts(a)}", a.getString(R.string.m3e_guide_catch_up_ready) in popupTexts(a))
            Screens.captureWindows(a, "guide_programme_catch_up_${size}_dark")
            closePopups(a)
            // A window closed: the shell under the real bars again (r4: a stale, shifted shell).
            fakeBars(a)

            // An upcoming show (Remind me + Watch live), and Remind me tapped: set, with Undo.
            val upcoming = shows.first { it.startMs > now + 60 * 60_000L }
            listener.onProgrammeLongClick(bbc, upcoming)
            waitFor(10_000) { a.getString(R.string.remind_me) in popupTexts(a) }
            Screens.settle(1500)
            assertTrue("upcoming: ${popupTexts(a)}", a.getString(R.string.watch_live) in popupTexts(a))
            Screens.captureWindows(a, "guide_programme_upcoming_${size}_dark")
            click(popups(a).flatMap { nodesIn(it) }, a.getString(R.string.remind_me))
            Screens.settle(2000)
            val ch = grid(a)!!.channels[bbc]
            assertTrue("the reminder is set", Reminders.isSet(a, ch, upcoming))
            // What the user sees (round 3 critics: the render looked like the plain grid): the M3
            // snackbar with Undo, and the grid gone to the programme, whose bell and rim show.
            waitFor(10_000) { has(a.window.decorView, a.getString(R.string.reminder_set)) }
            assertTrue("the notice with Undo: ${texts(a.window.decorView)}",
                has(a.window.decorView, a.getString(R.string.reminder_set)) && has(a.window.decorView, a.getString(R.string.undo)))
            // The grid's scroll runs in its draws: a draw, its time, and one more lands it.
            landGrid(a)
            landGrid(a)
            val shownAt = grid(a)!!.centerTime
            assertTrue("the grid shows the programme", shownAt in (upcoming.startMs - 2 * 60 * 60_000L)..(upcoming.endMs + 2 * 60 * 60_000L))
            fakeBars(a)
            Screens.captureWindows(a, "guide_reminder_set_${size}_dark")
            Reminders.cancel(a, ch, upcoming)

            // The same sheet the way Search opens it (lambdas: the overlay).
            ProgrammeDialog.show(a, ch, upcoming, canCatchUp = false, onWatchLive = {}, onCatchUp = {})
            waitFor(10_000) { a.getString(R.string.remind_me) in popupTexts(a) }
            Screens.settle(1500)
            Screens.captureWindows(a, "guide_programme_overlay_${size}_dark")
            closePopups(a)
            // A window closed: the shell under the real bars again (r4: a stale, shifted shell).
            fakeBars(a)
        }
    }

    // ── One channel's guide ──

    @Test fun channelGuideCover() = channelGuide("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun channelGuideUnfolded() = channelGuide("unfolded")

    private fun channelGuide(size: String) {
        Screens.watchdog("guide_channel_$size", 400)
        val pid = Screens.seedIptvPlaylist()
        seedOtherDays(pid)
        val ch = runBlocking { Screens.app().repository.channelsForZapping(pid, Kind.LIVE, null, false) }.first { it.name == "BBC One HD" }
        val intent = GuideActivity.intent(ApplicationProvider.getApplicationContext(), ch.id)
        var controller: ActivityController<GuideActivity> = Robolectric.buildActivity(GuideActivity::class.java, intent).setup()
        val all = mutableListOf(controller)
        try {
            Screens.settle(2000)
            var a: Activity = controller.get()
            fakeBars(a)
            val now = System.currentTimeMillis()
            val shows = programmesOf(pid, ch)
            val onNow = shows.first { now in it.startMs until it.endMs }
            waitFor(30_000) { has(a.window.decorView, onNow.title) }
            Screens.settle(2000)
            Screens.captureWindows(a, "guide_channel_${size}_dark")
            val t = texts(a.window.decorView)
            assertTrue("the channel and its days: $t", "BBC One HD" in t && a.getString(R.string.today) in t && a.getString(R.string.tomorrow) in t)
            assertTrue("Watch live on the show on now: $t", a.getString(R.string.watch_live) in t)

            // An upcoming show's sheet (a long press), then the activity made again as a fold does it.
            // The next show on TODAY's list (late in the evening the next one is after midnight,
            // on Tomorrow's: then the one on now, which has a sheet too, stands in).
            val today = java.time.LocalDate.now()
            fun dayOf(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            val next = shows.firstOrNull { it.startMs > now && dayOf(it.startMs) == today } ?: onNow
            // Its sheet's own action: Remind me on a show to come, Watch live on the one on now.
            val action = a.getString(if (next.startMs > now) R.string.remind_me else R.string.watch_live)
            val tf = android.text.format.DateFormat.getTimeFormat(a)
            val range = "${tf.format(next.startMs)} – ${tf.format(next.endMs)}"
            val row = nodesIn(a.window.decorView).firstOrNull { n ->
                SemanticsActions.OnLongClick in n.config && next.title in texts(n) && range in texts(n)
            }
            assertNotNull("the next show's row: $t", row)
            row!!.config[SemanticsActions.OnLongClick].action?.invoke()
            waitFor(10_000) { action in popupTexts(a) }
            Screens.settle(1500)
            assertTrue("its sheet: ${popupTexts(a)}", next.title in popupTexts(a))
            Screens.captureWindows(a, "guide_channel_sheet_${size}_dark")

            val saved = Bundle()
            controller.pause().stop().saveInstanceState(saved).destroy()
            drain(300)
            controller = Robolectric.buildActivity(GuideActivity::class.java, intent).setup(saved)
            all += controller
            Screens.settle(2000)
            a = controller.get()
            fakeBars(a)
            waitFor(30_000) { action in popupTexts(a) }
            Screens.settle(1500)
            val again = popupTexts(a)
            assertTrue("the sheet is still open after the fold: $again", next.title in again && action in again)
            Screens.captureWindows(a, "guide_channel_sheet_recreated_${size}_dark")
        } finally {
            for (c in all) runCatching { if (!c.get().isDestroyed) c.pause().stop().destroy() }
            drain(500)
        }
    }

    // ── No guide, offline ──

    @Test fun noGuideCover() = noGuide("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun noGuideUnfolded() = noGuide("unfolded")

    private fun noGuide(size: String) {
        Screens.watchdog("guide_empty_$size", 300)
        val pid = Screens.seedIptvPlaylist()
        runBlocking { Screens.app().database.programmes().deleteForPlaylist(pid) }
        withMain { a ->
            a.select(R.id.nav_guide)
            fakeBars(a)
            waitFor(30_000) { has(page(a), a.getString(R.string.no_epg)) }
            Screens.settle(1500)
            val t = texts(page(a))
            assertTrue("no guide yet, with Load guide: $t", a.getString(R.string.guide_not_loaded) in t && a.getString(R.string.load_guide) in t)
            fakeBars(a)
            Screens.captureWindows(a, "guide_no_epg_${size}_dark")

            // Offline: Load guide queues the download, which waits for a connection.
            val cm = shadowOf(a.getSystemService(ConnectivityManager::class.java))
            cm.setDefaultNetworkActive(false)
            try {
                click(nodesIn(page(a)), a.getString(R.string.load_guide))
                waitFor(15_000) { has(page(a), a.getString(R.string.curtain_waiting_network)) }
                Screens.settle(1500)
                assertTrue("offline: ${texts(page(a))}", a.getString(R.string.guide_waiting_hint) in texts(page(a)))
                fakeBars(a)
                Screens.captureWindows(a, "guide_offline_${size}_dark")
            } finally {
                cm.setDefaultNetworkActive(true)
            }
        }
    }

    // ── Helpers ──

    /**
     * Robolectric draws only when a test captures: the grid asks for its rows' programmes in its
     * draws (as on the phone, where it draws at once), so one draw first, then their load.
     */
    private fun landGrid(a: Activity) {
        drawOnce(a)
        Screens.settle(1500)
    }

    /** Yesterday's and tomorrow's guide for every live channel (hour-long shows, clear of today's). */
    private fun seedOtherDays(pid: Long) = runBlocking {
        val app = Screens.app()
        val hour = 60 * 60_000L
        val day = 24 * hour
        val midnight = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val titles = listOf("Film Club", "Late Show", "World Cup Live", "Nature's Way", "Quiz Night", "Late News")
        val channels = app.repository.channelsForZapping(pid, Kind.LIVE, null, false)
        val rows = ArrayList<ProgrammeEntity>()
        channels.forEachIndexed { c, ch ->
            // Yesterday: up to half an hour before today's first show. Tomorrow: from 2 a.m.
            for ((from, to) in listOf(midnight - day to midnight - hour / 2, midnight + day + 2 * hour to midnight + 2 * day)) {
                var start = from
                var n = c
                while (start + hour <= to) {
                    rows += ProgrammeEntity(
                        playlistId = pid, channelKey = ch.tvgId!!, startMs = start, endMs = start + hour,
                        title = titles[n % titles.size], description = "${ch.name}: ${titles[n % titles.size]}.",
                    )
                    start += hour
                    n++
                }
            }
        }
        app.database.programmes().insertAll(rows)
    }

    private fun programmesOf(pid: Long, ch: ChannelEntity): List<ProgrammeEntity> = runBlocking {
        val now = System.currentTimeMillis()
        Screens.app().database.programmes().forChannels(pid, listOf(ch.tvgId!!), now - 2 * 24 * 3_600_000L, now + 3 * 24 * 3_600_000L)
            .sortedBy { it.startMs }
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

    /** [Screens.settle] through anything a screen that went left queued (its task may throw). */
    private fun drain(ms: Long) {
        repeat(5) {
            try {
                Screens.settle(ms)
                return
            } catch (e: IllegalStateException) {
                System.err.println("GuideScreenTest: a destroyed screen's queued task threw: $e")
            }
        }
    }

    private fun section(a: MainActivity, id: Int) = a.supportFragmentManager.findFragmentByTag("section_$id")

    /** The guide section's own view. */
    private fun page(a: MainActivity): View = section(a, R.id.nav_guide)?.view ?: a.window.decorView

    /** The guide's grid (the AndroidView in the page). */
    private fun grid(a: MainActivity): EpgGridView? {
        fun find(v: View): EpgGridView? {
            if (v is EpgGridView) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }
            return null
        }
        return section(a, R.id.nav_guide)?.view?.let(::find)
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

    /** Back on every popup: the sheets close. */
    private fun closePopups(a: Activity) {
        for (p in popups(a)) {
            p.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            p.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        }
        Screens.settle(1200)
    }

    /** The Compose nodes under [root] that are on screen (merged: a row is one node with its words). */
    private fun nodesIn(root: View, merged: Boolean = true): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                // Compose lays out (and so subcomposes: lazy lists, BoxWithConstraints) in its draws,
                // and Robolectric only draws on a capture: lay out first, as a frame would.
                v.measureAndLayoutForTest()
                out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = merged)
            }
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

    /** Taps the node among [pool] that says [text]. */
    private fun click(pool: List<SemanticsNode>, text: String) {
        val node = pool.firstOrNull { n -> SemanticsActions.OnClick in n.config && texts(n).any { it == text } }
        assertNotNull("nothing says \"$text\": ${pool.flatMap { texts(it) }}", node)
        node!!.config[SemanticsActions.OnClick].action?.invoke()
    }

    private fun waitFor(ms: Long, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            Screens.settle(200)
            if (done()) return
        }
    }
}
