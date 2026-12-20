@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.m3e.components.ChoiceDialog
import com.fahadali.lumora.ui.m3e.components.ChoiceDialogFragment
import com.fahadali.lumora.ui.m3e.components.ChoiceItem
import com.fahadali.lumora.ui.m3e.components.ChoiceSheet
import com.fahadali.lumora.ui.m3e.components.ConfirmDialogFragment
import com.fahadali.lumora.ui.m3e.components.LumoraEmptyState
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraOverlay
import com.fahadali.lumora.ui.m3e.components.LumoraSeekSlider
import com.fahadali.lumora.ui.m3e.components.LumoraSegmentedItem
import com.fahadali.lumora.ui.m3e.components.LumoraSubheader
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBar
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBarSearch
import com.fahadali.lumora.ui.m3e.components.rememberLumoraSeekState
import com.fahadali.lumora.ui.m3e.lumoraPage
import com.fahadali.lumora.ui.settings.SettingsActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The shared M3E kit (docs/M3E_MIGRATION.md "Shared kit") on the cover screen and unfolded, dark:
 * the top app bar (expanded, collapsed, searching), the seek slider (no timeline, buffered, marks,
 * dragging), filter chips, segmented rows under a subheader, the empty state, the choice dialog and
 * sheet, the confirm dialog, a menu at a still spot, and the choice dialog fragment across a fold.
 * The kit is shown on Settings' activity through LumoraOverlay (the overlay is part of the kit).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class KitScreenTest {

    // ── The gallery page ──

    @Test fun pageCover() = page("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun pageUnfolded() = page("unfolded")

    private fun page(size: String) {
        Screens.watchdog("kit_page_$size", 300)
        Screens.seedStremioProfile()
        withHost { _, activity ->
            LumoraOverlay.show(activity, "kit_gallery") { KitGallery() }
            Screens.settle(2000)
            Screens.captureNow(activity, "kit_bar_expanded_${size}_dark")

            // The seek bar under a finger: the thumb follows it, nothing seeks until the lift.
            assertNotNull("the dragged slider was laid out", Gallery.dragBounds)
            val b = Gallery.dragBounds!!
            val y = b.centerY()
            val down = android.os.SystemClock.uptimeMillis()
            touch(activity, MotionEvent.ACTION_DOWN, b.left + b.width() * 0.25f, y, down)
            for (i in 1..12) {
                Screens.settle(32)
                touch(activity, MotionEvent.ACTION_MOVE, b.left + b.width() * (0.25f + i * 0.04f), y, down)
            }
            Screens.settle(300)
            Screens.captureNow(activity, "kit_seek_dragging_${size}_dark")
            assertTrue("scrubbing reported", Gallery.scrubs > 0)
            assertTrue("no seek before the lift: ${Gallery.seeks}", Gallery.seeks.isEmpty())
            touch(activity, MotionEvent.ACTION_UP, b.left + b.width() * 0.73f, y, down)
            Screens.settle(300)
            assertEquals("one seek, on the lift", 1, Gallery.seeks.size)
            val ms = Gallery.seeks.single()
            assertTrue("seeks near 73%: $ms", ms in 3_000_000L..3_600_000L)

            Gallery.collapse?.invoke()
            Screens.settle(1200)
            Screens.captureNow(activity, "kit_bar_collapsed_${size}_dark")

            Gallery.toEnd?.invoke()
            Screens.settle(1200)
            Screens.captureNow(activity, "kit_empty_${size}_dark")

            Gallery.searching = true
            Screens.settle(1200)
            Screens.captureWindows(activity, "kit_bar_search_${size}_dark")
        }
    }

    // ── Choices: dialog, sheet, confirm, menu ──

    @Test fun choicesCover() = choices("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun choicesUnfolded() = choices("unfolded")

    private fun choices(size: String) {
        Screens.watchdog("kit_choices_$size", 300)
        Screens.seedStremioProfile()
        withHost { _, activity ->
            val feeds = listOf("No backup", "BBC One HD (Gold IPTV)", "BBC One FHD (Free TV)", "BBC One (Sports)", "BBC One +1 HD")
            LumoraOverlay.show(activity, "kit_choice") { close ->
                ChoiceDialog("Backup feed", feeds, checked = 1, onPick = {}, onDismiss = close)
            }
            Screens.settle(1500)
            Screens.captureWindows(activity, "kit_choice_dialog_${size}_dark")
            LumoraOverlay.dismiss(activity, "kit_choice")
            Screens.settle(600)

            val groups = listOf(
                "All channels" to "312", "UK | Entertainment" to "48", "UK | Sports" to "36", "UK | News" to "12",
                "US | Entertainment" to "64", "US | News" to "18", "AR | Bein Sports" to "22", "AR | General" to "40",
                "DE | Allgemein" to "30", "FR | Cinéma" to "16", "Kids" to "24", "Music" to "9",
            ).map { (g, n) -> ChoiceItem(g, "$n channels") }
            LumoraOverlay.show(activity, "kit_sheet") { close ->
                ChoiceSheet("Category", groups, checked = 2, onPick = {}, onDismiss = close)
            }
            Screens.settle(2000)
            Screens.captureWindows(activity, "kit_choice_sheet_${size}_dark")
            LumoraOverlay.dismiss(activity, "kit_sheet")
            Screens.settle(600)

            // A menu at a still spot: where a pressed poster was, a third of the way down.
            val w = activity.window.decorView.width
            val h = activity.window.decorView.height
            val spot = android.graphics.Rect(w / 6, h / 3, w / 6 + w / 4, h / 3 + w / 3)
            var picked = ""
            LumoraOverlay.menuAt(
                activity,
                spot,
                listOf<Pair<CharSequence, () -> Unit>>(
                    "Play" to { picked = "play" },
                    "Add to My List" to { picked = "list" },
                    "Mark as watched" to { picked = "watched" },
                    "Hide this title" to { picked = "hide" },
                ),
            )
            Screens.settle(1500)
            Screens.captureWindows(activity, "kit_menu_${size}_dark")
            LumoraOverlay.dismiss(activity, LumoraOverlay.MENU_TAG)
            Screens.settle(600)
            assertFalse(LumoraOverlay.isShowing(activity, LumoraOverlay.MENU_TAG))
            assertEquals("", picked)

            // Confirm: its answer is a fragment result with the payload echoed.
            var answer: Bundle? = null
            activity.supportFragmentManager.setFragmentResultListener("kit_delete", activity) { _, b -> answer = b }
            ConfirmDialogFragment.newInstance(
                "kit_delete", "Delete Gold IPTV?", "Its channels, favourites and guide go with it.", "Delete",
                Bundle().apply { putLong("playlist", 7L) }, destructive = true,
            ).show(activity.supportFragmentManager)
            Screens.settle(1500)
            Screens.captureWindows(activity, "kit_confirm_${size}_dark")
            val confirm = activity.supportFragmentManager.findFragmentByTag(ConfirmDialogFragment.TAG) as ConfirmDialogFragment
            confirm.answer(true)
            confirm.dismiss()
            Screens.settle(600)
            assertEquals(true, answer?.getBoolean(ConfirmDialogFragment.KEY_CONFIRMED))
            assertEquals(7L, answer?.getLong("playlist"))
        }
    }

    // ── A follow-up dialog from a result, with the same tag ──

    @Test fun followUpDialogsOpen() {
        Screens.watchdog("kit_follow_up", 300)
        Screens.seedStremioProfile()
        withHost { _, activity ->
            val fm = activity.supportFragmentManager

            // Choice -> choice: the first one's remove is still pending when its listener shows the next.
            var second: Bundle? = null
            fm.setFragmentResultListener("kit_first", activity) { _, _ ->
                ChoiceDialogFragment.newInstance("kit_second", "Then", listOf("A", "B", "C"), 0).show(fm)
            }
            fm.setFragmentResultListener("kit_second", activity) { _, b -> second = b }
            ChoiceDialogFragment.newInstance("kit_first", "First", listOf("One", "Two"), 0).show(fm)
            Screens.settle(600)
            val first = fm.findFragmentByTag(ChoiceDialogFragment.TAG) as ChoiceDialogFragment
            // A double tap does not make a second one.
            ChoiceDialogFragment.newInstance("kit_first", "First", listOf("One", "Two"), 0).show(fm)
            Screens.settle(300)
            assertEquals(1, fm.fragments.count { it is ChoiceDialogFragment })
            // As a row tap does: the dismiss first, then the pick (whose listener shows the follow-up).
            first.dismiss()
            first.pick(1)
            first.pick(0) // a second tap before the remove ran: nothing more
            Screens.settle(600)
            val next = fm.findFragmentByTag(ChoiceDialogFragment.TAG)
            assertTrue("the follow-up choice opened: $next", next is ChoiceDialogFragment && next !== first)
            assertEquals(1, fm.fragments.count { it is ChoiceDialogFragment })
            (next as ChoiceDialogFragment).pick(2)
            next.dismiss()
            Screens.settle(600)
            assertEquals(2, second?.getInt(ChoiceDialogFragment.KEY_INDEX))
            assertTrue(fm.findFragmentByTag(ChoiceDialogFragment.TAG) == null)

            // Confirm -> confirm: the answer goes out before the dismiss.
            var sure: Bundle? = null
            fm.setFragmentResultListener("kit_delete_1", activity) { _, _ ->
                ConfirmDialogFragment.newInstance("kit_delete_2", "Really?", null, "Delete").show(fm)
            }
            fm.setFragmentResultListener("kit_delete_2", activity) { _, b -> sure = b }
            ConfirmDialogFragment.newInstance("kit_delete_1", "Delete Gold IPTV?", null, "Delete").show(fm)
            Screens.settle(600)
            val ask = fm.findFragmentByTag(ConfirmDialogFragment.TAG) as ConfirmDialogFragment
            ask.answer(true)
            ask.dismiss()
            Screens.settle(600)
            val again = fm.findFragmentByTag(ConfirmDialogFragment.TAG)
            assertTrue("the follow-up confirm opened: $again", again is ConfirmDialogFragment && again !== ask)
            (again as ConfirmDialogFragment).answer(false)
            again.dismiss()
            Screens.settle(600)
            assertEquals(false, sure?.getBoolean(ConfirmDialogFragment.KEY_CONFIRMED))
            assertTrue(fm.findFragmentByTag(ConfirmDialogFragment.TAG) == null)
        }
    }

    // ── The fold rule ──

    @Test fun choiceFragmentSurvivesFold() {
        Screens.watchdog("kit_fold", 300)
        Screens.seedStremioProfile()
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java)
            .putExtra("page", SettingsActivity.Page.MAIN.name)
        val before = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup()
        var after: org.robolectric.android.controller.ActivityController<SettingsActivity>? = null
        try {
            Screens.settle(2000)
            val first = before.get()
            ChoiceDialogFragment.newInstance(
                "kit_sort", "Sort by", listOf("Provider order", "A to Z", "Recently added", "Rating"), 0,
                Bundle().apply { putString("row", "movies") },
            ).show(first.supportFragmentManager)
            // An overlay holds lambdas: it must NOT come back after the fold.
            LumoraOverlay.show(first, "kit_lambda") { close -> ChoiceDialog("Lambdas", listOf("A", "B"), 0, {}, close) }
            Screens.settle(1500)
            Screens.captureWindows(first, "kit_choice_fragment_before_fold_cover_dark")

            // The fold, as the system does it: the old activity saves its state and goes, a new one
            // is made from that state. (ActivityScenario.recreate trips over Robolectric's window
            // focus here: the recreated window is never attached.)
            val saved = Bundle()
            before.pause().stop().saveInstanceState(saved).destroy()
            Screens.settle(300)
            after = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup(saved)
            Screens.settle(2000)
            val second = after.get()
            assertTrue("a new activity", second !== first)
            assertFalse("the overlay is not restored", LumoraOverlay.isShowing(second, "kit_lambda"))
            val dialog = second.supportFragmentManager.findFragmentByTag(ChoiceDialogFragment.TAG)
            assertTrue("the choice dialog came back: $dialog", dialog is ChoiceDialogFragment)
            Screens.captureWindows(second, "kit_choice_fragment_after_fold_cover_dark")

            var result: Bundle? = null
            second.supportFragmentManager.setFragmentResultListener("kit_sort", second) { _, b -> result = b }
            (dialog as ChoiceDialogFragment).pick(2)
            dialog.dismiss()
            Screens.settle(600)
            assertEquals(2, result?.getInt(ChoiceDialogFragment.KEY_INDEX))
            assertEquals("movies", result?.getString("row"))
            assertTrue(second.supportFragmentManager.findFragmentByTag(ChoiceDialogFragment.TAG) == null)
        } finally {
            // Close both as ActivityScenario would, then let the frames run out: a Compose frame left
            // pending when the test ends is dropped with the Choreographer, and the next test's
            // Compose never draws again.
            runCatching { if (!before.get().isDestroyed) before.pause().stop().destroy() }
            after?.let { a -> runCatching { a.pause().stop().destroy() } }
            Screens.settle(500)
        }
    }

    // ── The IPTV seed ──

    @Test fun iptvSeed() = runBlocking {
        val pid = Screens.seedIptvPlaylist()
        val db = Screens.app().database
        val live = db.channels().observeGroups(pid, Kind.LIVE, false).first()
        val films = db.channels().observeGroups(pid, Kind.MOVIE, false).first()
        val shows = db.channels().observeGroups(pid, Kind.SERIES, false).first()
        assertTrue("live categories: $live", live.size >= 8 && live.any { it.name == "UK | Sports" } && live.any { it.name == "Kids" })
        assertTrue("film categories: $films", films.isNotEmpty())
        assertTrue("series categories: $shows", shows.isNotEmpty())
        val channels = live.sumOf { it.count }
        assertTrue("about 30 channels: $channels", channels in 28..32)
        val rows = db.channels().groupPreview(pid, Kind.LIVE, "UK | Entertainment", 10)
        assertTrue("logos", rows.all { !it.logo.isNullOrBlank() })
        assertTrue("catch-up on BBC One", rows.first { it.name == "BBC One HD" }.catchupDays == 7)
        assertTrue("favourite", db.channels().isFavorite(pid, rows.first().url))
        val now = System.currentTimeMillis()
        val keys = rows.mapNotNull { it.tvgId }
        val guide = db.programmes().forChannels(pid, keys, now, now + 3 * 60 * 60 * 1000L)
        for (key in keys) {
            val mine = guide.filter { it.channelKey == key }
            assertTrue("$key airs now", mine.any { it.startMs <= now && it.endMs > now })
            assertTrue("$key has an upcoming programme", mine.any { it.startMs > now })
        }
        assertEquals(pid, Screens.app().settings.activePlaylistId)
    }

    // ── Helpers ──

    private fun withHost(block: (ActivityScenario<SettingsActivity>, AppCompatActivity) -> Unit) {
        Gallery.reset()
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java)
            .putExtra("page", SettingsActivity.Page.MAIN.name)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            Screens.settle(2000)
            var activity: AppCompatActivity? = null
            scenario.onActivity { activity = it }
            block(scenario, activity!!)
        }
    }

    private fun touch(activity: Activity, action: Int, x: Float, y: Float, downTime: Long) {
        val ev = MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
        activity.window.decorView.dispatchTouchEvent(ev)
        ev.recycle()
    }
}

/** What the test reaches into the gallery with (the test thread is Robolectric's main thread). */
private object Gallery {
    var collapse: (() -> Unit)? = null
    var toEnd: (() -> Unit)? = null
    var searching by mutableStateOf(false)
    var dragBounds: android.graphics.RectF? = null
    var scrubs = 0
    val seeks = ArrayList<Long>()

    fun reset() {
        collapse = null
        toEnd = null
        searching = false
        dragBounds = null
        scrubs = 0
        seeks.clear()
    }
}

/** Every in-page piece of the kit on one page under a LumoraTopAppBar. */
@Composable
private fun KitGallery() {
    val cs = MaterialTheme.colorScheme
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(snapAnimationSpec = MaterialTheme.motionScheme.fastSpatialSpec())
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    Gallery.collapse = {
        scroll.state.heightOffset = scroll.state.heightOffsetLimit
        scope.launch { list.scrollToItem(3) }
    }
    Gallery.toEnd = { scope.launch { list.scrollToItem(list.layoutInfo.totalItemsCount - 1) } }
    val hour = 60 * 60 * 1000L

    val none = rememberLumoraSeekState()
    val buffered = rememberLumoraSeekState().apply { update(32 * 60 * 1000L, 51 * 60 * 1000L, 2 * hour) }
    val marked = rememberLumoraSeekState().apply {
        update(4 * 60 * 1000L, 9 * 60 * 1000L, 47 * 60 * 1000L)
        setMarks(listOf(0.02f, 0.035f, 0.94f))
    }
    val dragged = rememberLumoraSeekState().apply { update(20 * 60 * 1000L, 40 * 60 * 1000L, 80 * 60 * 1000L) }

    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        // The page surface every Lumora page has (as the tiles fixture), not a container tone.
        containerColor = cs.lumoraPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LumoraTopAppBar(
                title = "Live TV",
                subtitle = "Gold IPTV · 312 channels",
                scrollBehavior = scroll,
                onBack = {},
                actions = {
                    IconButton(onClick = { Gallery.searching = true }) { Icon(LumoraIcons.search, contentDescription = "Search") }
                    IconButton(onClick = {}) { Icon(LumoraIcons.more, contentDescription = "More") }
                },
                search = if (Gallery.searching) {
                    { LumoraTopAppBarSearch(query = query, onQueryChange = { query = it }, onClose = { Gallery.searching = false }) }
                } else {
                    null
                },
                onTitleTap = { scope.launch { list.animateScrollToItem(0) } },
            )
        },
    ) { padding ->
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 32.dp),
        ) {
            item { LumoraSubheader("Seek bar", top = 4.dp) }
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.Black).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text("No timeline (live)", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    LumoraSeekSlider(none, onSeek = {})
                    Text("Buffered", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    LumoraSeekSlider(buffered, onSeek = {})
                    Text("Intro and credits marks", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    LumoraSeekSlider(marked, onSeek = {})
                    Text("Drag me", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    LumoraSeekSlider(
                        dragged,
                        onSeek = { Gallery.seeks += it },
                        onScrub = { Gallery.scrubs++ },
                        modifier = Modifier.onGloballyPositioned { c ->
                            val r = c.boundsInWindow()
                            Gallery.dragBounds = android.graphics.RectF(r.left, r.top, r.right, r.bottom)
                        },
                    )
                }
            }
            item { LumoraSubheader("Filter chips") }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LumoraFilterChip(selected = false, onClick = {}, label = "Movies")
                    LumoraFilterChip(selected = true, onClick = {}, label = "Series")
                    LumoraFilterChip(selected = false, onClick = {}, label = "A to Z", leadingIcon = LumoraIcons.sort, dropDown = true)
                    LumoraFilterChip(selected = true, onClick = {}, label = "UK | Sports", leadingIcon = LumoraIcons.live, dropDown = true)
                    LumoraFilterChip(selected = false, onClick = {}, label = "Catch-up", leadingIcon = LumoraIcons.catchUp)
                    LumoraFilterChip(selected = false, onClick = {}, label = "Off", enabled = false)
                    LumoraFilterChip(selected = true, onClick = {}, label = "Off, picked", enabled = false)
                }
            }
            item { LumoraSubheader("UK") }
            val uk = listOf("Entertainment" to "48 channels", "Sports" to "36 channels", "News" to "12 channels", "Documentaries" to "20 channels")
            uk.forEachIndexed { i, (name, count) ->
                item {
                    LumoraSegmentedItem(
                        index = i,
                        count = uk.size,
                        headline = name,
                        supporting = count,
                        onClick = {},
                        selected = if (i == 1) true else null,
                        leading = { Icon(LumoraIcons.live, contentDescription = null) },
                        trailing = if (i == 1) {
                            { Icon(LumoraIcons.check, contentDescription = null) }
                        } else {
                            null
                        },
                    )
                }
            }
            item { LumoraSubheader("Favourites", trailing = { IconButton(onClick = {}) { Icon(LumoraIcons.reorder, contentDescription = null) } }) }
            val favs = listOf("BBC One HD", "Sky Sports Main Event", "beIN Sports 1")
            favs.forEachIndexed { i, name ->
                item {
                    LumoraSegmentedItem(
                        index = i,
                        count = favs.size,
                        headline = name,
                        overline = "Now · Match of the Day",
                        onClick = {},
                        leading = { Icon(LumoraIcons.favouriteFilled, contentDescription = null) },
                        trailing = { Icon(LumoraIcons.dragHandle, contentDescription = null) },
                    )
                }
            }
            item { LumoraSubheader("Empty state") }
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    LumoraEmptyState(
                        icon = LumoraIcons.offline,
                        title = "You're offline",
                        body = "Lumora needs the internet for the guide and for new episodes.",
                        action = "Try again" to {},
                        secondary = "Open settings" to {},
                    )
                }
            }
        }
    }
}
