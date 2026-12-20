@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.fahadali.lumora.screens

import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.LumoraChannelStyle
import com.fahadali.lumora.ui.m3e.components.LumoraChannelTile
import com.fahadali.lumora.ui.m3e.components.LumoraContinueCard
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDebug
import com.fahadali.lumora.ui.m3e.components.LumoraLogoPlate
import com.fahadali.lumora.ui.m3e.components.LumoraOverlay
import com.fahadali.lumora.ui.m3e.components.LumoraPosterGridSpec
import com.fahadali.lumora.ui.m3e.components.LumoraPosterThumb
import com.fahadali.lumora.ui.m3e.components.LumoraPosterTile
import com.fahadali.lumora.ui.m3e.components.LumoraRankedTile
import com.fahadali.lumora.ui.m3e.components.LumoraTileSlot
import com.fahadali.lumora.ui.m3e.components.LumoraWideTile
import com.fahadali.lumora.ui.m3e.components.StillMenu
import com.fahadali.lumora.ui.m3e.components.TileBounds
import com.fahadali.lumora.ui.m3e.components.TileLongPress
import com.fahadali.lumora.ui.m3e.components.rememberPageWidthDp
import com.fahadali.lumora.ui.m3e.components.rememberPosterGrid
import com.fahadali.lumora.ui.m3e.components.rememberTileBounds
import com.fahadali.lumora.ui.m3e.components.rememberTileLongPress
import com.fahadali.lumora.ui.m3e.components.tileBounds
import com.fahadali.lumora.ui.settings.SettingsActivity
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Lumora's tile set (ui/m3e/components/LumoraTiles.kt, W1-KIT-TILES) on the cover screen and
 * unfolded, dark: every tile at rest and lit (LumoraGlowDebug.lit), the poster's states (name and
 * line, rating, My List, ticked, NEW EPISODE, progress, no art: the title card), Top 10 cards, thumbs,
 * the loading slots (quiet and pulsing), wide cards, the Continue card, channel tiles (a logo, the
 * initials) and plates; then a poster grid from rememberPosterGrid with a StillMenu opened on a tile
 * and the grid scrolled under it: the menu stays where the tile was. Shown on Settings' activity
 * through LumoraOverlay, as KitScreenTest does.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class TilesScreenTest {

    @Test fun tilesCover() = tiles("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun tilesUnfolded() = tiles("unfolded")

    private fun tiles(size: String) {
        Screens.watchdog("tiles_$size", 300)
        Screens.seedStremioProfile()
        withHost { activity ->
            try {
                LumoraOverlay.show(activity, "tiles_gallery") { TilesGallery() }
                for (page in TilesPage.entries) {
                    if (page == TilesPage.GRID) continue
                    Tiles.page = page
                    LumoraGlowDebug.lit = false
                    awaitPage(page)
                    Screens.settle(2500)
                    Screens.captureNow(activity, "tiles_${page.shot}_${size}_dark")
                    LumoraGlowDebug.lit = true
                    androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                    Screens.settle(600)
                    Screens.captureNow(activity, "tiles_${page.shot}_lit_${size}_dark")
                }
                LumoraGlowDebug.lit = false

                // The grid, a tile's menu, the grid scrolled under it: the menu stays put.
                Tiles.page = TilesPage.GRID
                awaitPage(TilesPage.GRID)
                val until = System.currentTimeMillis() + 60_000
                while ((Tiles.press == null || Tiles.pressed?.bounds() == null) && System.currentTimeMillis() < until) Screens.settle(200)
                Screens.settle(4000)
                Screens.captureNow(activity, "tiles_grid_${size}_dark")
                val press = Tiles.press
                val bounds = Tiles.pressed
                assertNotNull("the grid's long-press state", press)
                assertNotNull("tile 4 was laid out", bounds?.bounds())
                val before = bounds!!.bounds()!!
                press!!.open("t4", before)
                // The popup's window and its enter animation run on frames, and a frame of this
                // grid takes long in Robolectric: wait for the window (not a fixed 1.2 s, which
                // caught it before its first frame), then for the animation to end.
                // StillMenu opens its popup one frame after the anchor is placed (a LaunchedEffect):
                // step app frames so the key's recomposition and that effect both run.
                layoutComposeViews(activity.window.decorView)
                frames(8)
                assertTrue("the menu's window is up", waitForPopup(activity, 20000))
                // The popup shows (alpha 1) only once it knows where its anchor is, which the
                // page's Compose views report from a layout pass: with the frames paused none came,
                // and the menu sat at alpha 0 (the capture showed only the lit tile, round 2). Lay
                // them out, then step its entrance (MenusScreenTest does the same).
                layoutComposeViews(activity.window.decorView)
                frames(4)
                popups(activity).forEach { layoutComposeViews(it) }
                frames(40)
                Screens.settle(400)
                assertTrue("the menu shows its rows", popups(activity).any { hasText(it, "Play t4") })
                Screens.captureWindows(activity, "tiles_menu_open_${size}_dark")
                Tiles.scroll?.invoke(activity.resources.displayMetrics.density * 140f)
                Screens.settle(1500)
                Screens.captureWindows(activity, "tiles_menu_after_scroll_${size}_dark")
                assertEquals("the menu is still open", "t4", press.key)
                assertEquals("the menu kept the bounds it was opened at", before, press.bounds)
                val now = bounds.bounds()
                assertTrue("the tile moved under the menu: $before -> $now", now == null || now.top < before.top - 10f)
                press.dismiss()
                Screens.settle(600)
            } finally {
                LumoraGlowDebug.lit = false
                LumoraOverlay.dismiss(activity, "tiles_gallery")
                Screens.settle(300)
            }
        }
    }

    /** Steps frames until the gallery has composed [page] (at most 90 s). */
    private fun awaitPage(page: TilesPage) {
        val until = System.currentTimeMillis() + 90_000
        // The page is written from the test thread (the global snapshot). Its apply notification is
        // sent by Compose's GlobalSnapshotManager, which an earlier test in the same sandbox can
        // leave stopped (its main-looper work dropped): in the full run the gallery never heard
        // the change. Send it here, every step.
        while (Tiles.shown != page && System.currentTimeMillis() < until) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            Screens.settle(200)
        }
        assertEquals("the gallery composed the page", page, Tiles.shown)
    }

    /** Measures and lays out every Compose root under [v] now (frames are paused in [Screens.settle]). */
    private fun layoutComposeViews(v: android.view.View) {
        if (v is androidx.compose.ui.platform.ViewRootForTest) v.measureAndLayoutForTest()
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) layoutComposeViews(v.getChildAt(i))
    }

    private fun frames(n: Int) {
        repeat(n) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16)) }
    }

    /** The windows over [activity]'s own (the menu's popup). */
    private fun popups(activity: AppCompatActivity): List<android.view.View> {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
        return names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? android.view.View }
            .filter { it !== activity.window.decorView && it.isAttachedToWindow && it.width > 0 && it.height > 0 }
    }

    /** Whether a Compose window [root] shows [text] (its semantics, unmerged). */
    private fun hasText(root: android.view.View, text: String): Boolean {
        val owners = ArrayList<androidx.compose.ui.platform.ViewRootForTest>()
        fun walk(v: android.view.View) {
            if (v is androidx.compose.ui.platform.ViewRootForTest) owners += v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return owners.any { o ->
            o.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).any { n ->
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.any { text in it.text } == true
            }
        }
    }

    /** Whether a window over [activity]'s (a popup) is laid out within [ms] (frames step meanwhile). */
    private fun waitForPopup(activity: AppCompatActivity, ms: Long): Boolean {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            Screens.settle(100)
            @Suppress("UNCHECKED_CAST")
            val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
            val up = names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? android.view.View }
                .any { it !== activity.window.decorView && it.isAttachedToWindow && it.width > 0 && it.height > 0 }
            if (up) return true
        }
        return false
    }

    private fun withHost(block: (AppCompatActivity) -> Unit) {
        Tiles.reset()
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java)
            .putExtra("page", SettingsActivity.Page.MAIN.name)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            Screens.settle(2000)
            var activity: AppCompatActivity? = null
            scenario.onActivity { activity = it }
            block(activity!!)
        }
    }
}

private enum class TilesPage(val shot: String) { POSTERS("posters"), SMALL("small"), WIDE("wide"), CHANNELS("channels"), GRID("grid") }

/** What the test reaches into the gallery with (the test thread is Robolectric's main thread). */
private object Tiles {
    var page by mutableStateOf(TilesPage.POSTERS)
    @Volatile var shown: TilesPage? = null
    var press: TileLongPress? = null
    var pressed: TileBounds? = null
    var scroll: ((Float) -> Unit)? = null

    fun reset() {
        page = TilesPage.POSTERS
        shown = null
        press = null
        pressed = null
        scroll = null
    }
}

private val TITLES = listOf(
    "tt1375666" to "Inception", "tt0111161" to "The Shawshank Redemption", "tt0110912" to "Pulp Fiction",
    "tt0468569" to "The Dark Knight", "tt0102926" to "The Silence of the Lambs", "tt0120663" to "Eyes Wide Shut",
)
private val SHOWS = listOf("tt0121955" to "South Park", "tt0096697" to "The Simpsons", "tt0903747" to "Breaking Bad", "tt1839578" to "Person of Interest")

private fun key(type: String, id: String) = "stremio:$type:$id"
private fun posterOf(id: String) = "https://images.metahub.space/poster/medium/$id/img"

@Composable
private fun TilesGallery() {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(cs.surface)) {
        val page = Tiles.page
        // Tells the test which page was composed (a frame of these pages is slow in Robolectric,
        // and under load a fixed settle captured the previous page: every shot was Posters).
        SideEffect { Tiles.shown = page }
        when (page) {
            TilesPage.POSTERS -> PostersPage()
            TilesPage.SMALL -> SmallPage()
            TilesPage.WIDE -> WidePage()
            TilesPage.CHANNELS -> ChannelsPage()
            TilesPage.GRID -> GridPage()
        }
    }
}

@Composable
private fun Page(title: String, content: @Composable () -> Unit) {
    val inset = CineSizes.insetDp(rememberPageWidthDp()).dp
    // Scrolls (never by itself): a page taller than the screen is cut at the foot instead of
    // squeezing its last rows into the room left (they were drawn over each other).
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = inset, vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(bottom = 16.dp))
        content()
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp, bottom = 10.dp))
}

/** Posters: with name and line, each badge state, progress, no art; then a row with no names (Home's default). */
@Composable
private fun PostersPage() {
    val grid = rememberPosterGrid()
    Page("Posters") {
        val (a, an) = TITLES[0]
        val (b, bn) = TITLES[1]
        val (c, cn) = TITLES[2]
        val (d, dn) = SHOWS[0]
        val (e, en) = TITLES[3]
        GridRows(grid, 6) { i, m ->
            when (i) {
                // Named like the rest of the grid (a nameless tile among named ones left a gap and
                // uneven rows, round 2); no rating here: Inception prints its title at the top,
                // where the pill sits (Shawshank's, printed at the foot, shows the rating).
                0 -> LumoraPosterTile(an, posterOf(a), {}, {}, m, glowKey = PaletteStore.keyFor(key("movie", a)), backdrop = TitleArt.backdrop(key("movie", a)), showName = true, line = "2010 · Sci-Fi", reserveLine = true)
                1 -> LumoraPosterTile(bn, posterOf(b), {}, {}, m, glowKey = PaletteStore.keyFor(key("movie", b)), rating = "9.3", favorite = true, showName = true, line = "1994 · Drama", reserveLine = true)
                2 -> LumoraPosterTile(cn, posterOf(c), {}, {}, m, glowKey = PaletteStore.keyFor(key("movie", c)), ticked = true, showName = true, line = "1994 · Crime", reserveLine = true)
                3 -> LumoraPosterTile(dn, posterOf(d), {}, {}, m, glowKey = PaletteStore.keyFor(key("series", d)), newEpisode = true, favorite = true, showName = true, line = "1997– · Animation", reserveLine = true)
                4 -> LumoraPosterTile(en, posterOf(e), {}, {}, m, glowKey = PaletteStore.keyFor(key("movie", e)), progress = 0.42f, rating = "9.0", showName = true, reserveLine = true)
                else -> LumoraPosterTile("A Film With No Poster At All", null, {}, {}, m, showName = true, line = "2021", reserveLine = true, selected = true)
            }
        }
        // Home's clean rows: no name under any poster, a whole row of them (never mixed with named tiles).
        Label("No names (Home's rows)")
        GridRows(grid, grid.columns) { i, m ->
            val (id, n) = listOf(TITLES[4], TITLES[5], SHOWS[1], SHOWS[2])[i % 4]
            LumoraPosterTile(n, posterOf(id), {}, {}, m, glowKey = PaletteStore.keyFor(key("movie", id)))
        }
    }
}

/** [count] tiles in rows of the grid's columns, each a column's width (a FlowRow broke its rows on rounding). */
@Composable
private fun GridRows(grid: LumoraPosterGridSpec, count: Int, tile: @Composable (index: Int, modifier: Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        (0 until count).chunked(grid.columns).forEach { row ->
            Row(horizontalArrangement = grid.horizontalArrangement) {
                row.forEach { i -> Box(Modifier.weight(1f)) { tile(i, Modifier.fillMaxWidth()) } }
                repeat(grid.columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Top 10 cards, thumbs, and the loading slots (quiet, pulsing). */
@Composable
private fun SmallPage() {
    val pw = rememberPageWidthDp()
    val ranked = CineSizes.tile(CineSizes.Tile.RANKED, pw)
    val poster = DpSize(ranked.w.dp, ranked.h.dp)
    val grid = rememberPosterGrid()
    Page("Top 10, thumbs, loading") {
        // One row (cut at the edge on the cover screen) so the loading rows below stay on screen.
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val (a, an) = TITLES[4]
            LumoraRankedTile(1, an, posterOf(a), poster, {}, {}, glowKey = PaletteStore.keyFor(key("movie", a)))
            val (b, bn) = SHOWS[2]
            LumoraRankedTile(10, bn, posterOf(b), poster, {}, {}, glowKey = PaletteStore.keyFor(key("series", b)), ticked = true)
        }
        Label("Thumbs")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TITLES.take(4).forEach { (id, _) -> LumoraPosterThumb(posterOf(id), glowKey = PaletteStore.keyFor(key("movie", id))) }
            LumoraPosterThumb(null)
        }
        Label("Loading")
        GridRows(grid, 2 * grid.columns) { i, m ->
            // A quiet row (Search's slots), then a pulsing one (Library's).
            if (i < grid.columns) LumoraTileSlot(m) else LumoraTileSlot(m, pulse = true, lines = if (i == grid.columns) 1 else 2)
        }
    }
}

/**
 * Wide cards (a backdrop with its logo and progress; NEW EPISODE and the bell; no art), the Continue
 * card, and (W5-TILES) a card whose backdrop is dead: its poster whole over the soft stand-in (a tiny
 * decode scaled up), beside the no-art card at the same size.
 */
@Composable
private fun WidePage() {
    val pw = rememberPageWidthDp()
    val inset = CineSizes.insetDp(pw)
    val wide = CineSizes.tile(CineSizes.Tile.WIDE, pw)
    val size = DpSize(wide.w.dp, wide.h.dp)
    val cardW = (pw - 2 * inset).coerceAtMost(560)
    val card = DpSize(cardW.dp, (cardW * 9f / 16f).dp)
    Page("Wide cards") {
        val (s, sn) = SHOWS[1]
        val sk = key("series", s)
        LumoraContinueCard(
            size = card, wide = listOfNotNull(TitleArt.backdrop(sk)), poster = posterOf(s), paletteKey = PaletteStore.keyFor(sk),
            name = sn, chip = "Continue · 12m left", chipAccent = false, onClick = {}, onLongClick = {},
            logo = TitleArt.logo(sk), line = "S34 E5 · The Yellow Badge of Cowardge", progress = 0.6f,
        )
        Label("Landscape")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val (a, an) = TITLES[0]
            val ak = key("movie", a)
            LumoraWideTile(size, listOfNotNull(TitleArt.backdrop(ak)), posterOf(a), an, {}, {}, logo = TitleArt.logo(ak), glowKey = PaletteStore.keyFor(ak), progress = 0.35f, showLine = true, line = "1h 32m left")
            val (b, bn) = SHOWS[3]
            val bk = key("series", b)
            LumoraWideTile(size, listOfNotNull(TitleArt.backdrop(bk)), posterOf(b), bn, {}, {}, logo = TitleArt.logo(bk), glowKey = PaletteStore.keyFor(bk), pill = "NEW EPISODE", pillAccent = true, bell = true, showLine = true, line = "S5 E13 · Return 0")
        }
        // Two half-width cards, so the cover screen keeps both on screen: the poster stand-in (a dead
        // backdrop: not recorded, a 404) and the no-art card.
        Label("Poster stand-in · no art")
        val half = (cardW - 10) / 2f
        val small = DpSize(half.dp, (half * wide.h / wide.w).dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val (c, cn) = TITLES[2]
            val ck = key("movie", c)
            LumoraWideTile(small, listOf("https://images.metahub.space/background/medium/tt0000000/img"), posterOf(c), cn, {}, {}, glowKey = PaletteStore.keyFor(ck), showLine = true, line = "Poster stand-in")
            LumoraWideTile(small, emptyList(), null, "Nothing to Show", {}, {}, showLine = true)
        }
    }
}

/** Channel tiles: a strip (a logo, the initials), cards, and list-row plates. */
@Composable
private fun ChannelsPage() {
    Page("Channels") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LumoraChannelTile("Inception TV", TitleArt.logo(key("movie", "tt1375666")), {}, {}, Modifier.width(84.dp), glowKey = "c1")
            LumoraChannelTile("BBC One HD", null, {}, {}, Modifier.width(84.dp), glowKey = "c2")
            LumoraChannelTile("CNN", null, {}, {}, Modifier.width(84.dp), glowKey = "c3")
            LumoraChannelTile("UK: Sky Sports Main Event FHD", "https://example.invalid/dead.png", {}, {}, Modifier.width(84.dp), glowKey = "c4")
        }
        Label("Cards")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val plate = DpSize(134.dp, 84.dp)
            LumoraChannelTile("Pulp TV", TitleArt.logo(key("movie", "tt0110912")), {}, {}, Modifier.width(plate.width), plate = plate, style = LumoraChannelStyle.CARD, glowKey = "c5")
            LumoraChannelTile("Al Jazeera English", null, {}, {}, Modifier.width(plate.width), plate = plate, style = LumoraChannelStyle.CARD, glowKey = "c6")
        }
        Label("Plates")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LumoraLogoPlate(TitleArt.logo(key("series", "tt0903747")), "Breaking TV", DpSize(56.dp, 40.dp))
            LumoraLogoPlate(null, "MBC 1", DpSize(56.dp, 40.dp))
            LumoraLogoPlate(null, "Netflix", DpSize(56.dp, 40.dp))
        }
    }
}

/** A poster grid in the page's columns (rememberPosterGrid), its long-press menu at a still spot. */
@Composable
private fun GridPage() {
    val grid = rememberPosterGrid()
    val press = rememberTileLongPress()
    val state = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    Tiles.press = press
    Tiles.scroll = { px -> scope.launch { state.scrollBy(px) } }
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(grid.columns),
            state = state,
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = grid.contentPadding(top = 12.dp, bottom = 96.dp),
            horizontalArrangement = grid.horizontalArrangement,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(48, key = { it }) { i ->
                val (id, name) = (TITLES + SHOWS)[i % (TITLES.size + SHOWS.size)]
                val b = rememberTileBounds()
                if (i == 4) Tiles.pressed = b
                LumoraPosterTile(
                    name, posterOf(id), {}, { press.open("t$i", b.bounds()) },
                    Modifier.fillMaxWidth().tileBounds(b),
                    glowKey = PaletteStore.keyFor(key("movie", id)), showName = true, line = "Tile $i", reserveLine = true,
                    // One picture height for the whole grid: a row's captions share a baseline.
                    pictureHeight = grid.posterHeight,
                    // The pressed tile lights while its menu is open (the menu is for it).
                    selected = press.isOpen("t$i"),
                )
            }
        }
        StillMenu(press, items = { k -> listOf("Play $k" to {}, "Add to My List" to {}, "Mark as watched" to {}, "Details" to {}) })
    }
}
