@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.screens

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.ChoiceDialogFragment
import com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.rememberArt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Proves the TV harness ([TvScreens], [TvRemote]) on a 1080p TV, leanback on, out of touch mode:
 * - D-pad presses move Compose focus (focusedTag follows), and the focused tile is lit (lift +
 *   Lumora glow, measured in the picture); `lit { }` lights every glow. tv_harness_focus*.png.
 * - A LazyRow with no spec pivots its focused card to ~30% of the row on a TV (foundation's
 *   leanback default), where a spec holds it at a fixed left anchor: why every TV list names one
 *   (TvComposeRulesTest). tv_harness_pivot_vs_anchor_pivot.png (the pivot row focused),
 *   tv_harness_pivot_vs_anchor.png (then the anchor row).
 * - A held D-pad, real repeats every 25 ms, is paced by a TV activity to one step per 85 ms
 *   (TvGridActivity's pacer; the composable counts what reaches it). tv_harness_hold.png.
 * - pressTop reaches a dialog window (the kit's ChoiceDialogFragment, as the phone dialogs the TV
 *   opens): the D-pad walks its rows while the page under it keeps its focus, Back closes it.
 *   tv_harness_dialog.png.
 * Hosted privately (wave 1): the TV kit lands in the same wave.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = TvScreens.TV)
class TvHarnessSelfTest {

    private val values = ArrayList<String>()

    private fun record(line: String) {
        values += line
        println("TvHarnessSelfTest: $line")
        File(Screens.out).mkdirs()
        File(Screens.out, "tv_harness_values.txt").appendText(line + "\n")
    }

    // ── Focus and light ──

    @Test fun dpadMovesFocusAndTheFocusedTileLights() {
        TvScreens.tvSetup("tv_harness_focus")
        TvScreens.kitHost("tv_harness_focus", settleMs = 2500) {
            Page("The remote moves focus: the focused card lifts and glows") {
                TileRow("tile", count = 12, spec = rememberAnchor(), focusFirst = true)
            }
        }.use { h ->
            val a = h.activity
            val decor = a.window.decorView
            assertEquals("1080p TV width", 1920, decor.width)
            assertEquals("1080p TV height", 1080, decor.height)
            TvRemote.assertFocused(a, "tile_0")
            TvRemote.press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
            TvRemote.assertFocused(a, "tile_1")
            TvRemote.press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
            TvRemote.assertFocused(a, "tile_2")
            TvRemote.press(a, KeyEvent.KEYCODE_DPAD_LEFT)
            TvRemote.assertFocused(a, "tile_1")
            assertTrue("bounds of the focused tile", TvRemote.focusedBounds(a)?.let { it.width() > 0 } == true)
            // The posters (fixtures) and their palettes.
            h.settle(2000)
            val litBand = belowTile(a, "tile_1")
            val restBand = belowTile(a, "tile_3")
            record("focus: band under the focused tile ${"%.1f".format(litBand)}, under a resting one ${"%.1f".format(restBand)}")
            assertTrue("the focused tile glows (band $litBand vs rest $restBand)", litBand > restBand + 12)
            h.capture()
            TvScreens.lit {
                h.settle(300)
                val allLit = belowTile(a, "tile_3")
                record("lit { }: band under a resting tile ${"%.1f".format(allLit)}")
                assertTrue("lit { } lights every glow ($allLit vs $restBand)", allLit > restBand + 12)
                h.capture("all_lit")
            }
            h.settle(300)
            assertTrue("lit { } switched back", belowTile(a, "tile_3") < restBand + 6)
            // assertNoFocusable: a still picture passes, the page with its tiles doesn't.
            val still = TvScreens.overlay(a, settleMs = 300) { Box(Modifier.fillMaxSize()) { Text("A still picture") } }
            TvRemote.assertNoFocusable(still)
            assertTrue("the tiles are focusable", runCatching { TvRemote.assertNoFocusable(a.window.decorView) }.isFailure)
            (still.parent as android.view.ViewGroup).removeView(still)
        }
    }

    // ── Pivot vs anchor ──

    @Test fun aListWithNoSpecPivotsOnATvAndASpecHoldsTheAnchor() {
        TvScreens.tvSetup("tv_harness_pivot")
        val target = mutableIntStateOf(0)
        var defaultSpec = ""
        TvScreens.kitHost("tv_harness_pivot_vs_anchor", settleMs = 2500) {
            Page("Leanback on: a list with no spec vs an anchor spec") {
                Label("No spec: foundation's TV default parks the focused card at 30%")
                defaultSpec = LocalBringIntoViewSpec.current.javaClass.name
                TileRow("pivot", count = 24, spec = null, focusFirst = true, focusWhen = { target.intValue == 0 }, small = true)
                Label("An anchor spec: the focused card stays at the left anchor")
                TileRow("anchor", count = 24, spec = rememberAnchor(), focusWhen = { target.intValue == 1 }, small = true)
            }
        }.use { h ->
            val a = h.activity
            record("pivot: the default BringIntoViewSpec on leanback is $defaultSpec")
            assertTrue("leanback must give foundation's pivot spec, got $defaultSpec", "Pivot" in defaultSpec)
            TvRemote.assertFocused(a, "pivot_0")
            repeat(6) { TvRemote.press(a, KeyEvent.KEYCODE_DPAD_RIGHT) }
            TvRemote.assertFocused(a, "pivot_6")
            // The focused card's left edge as drawn (scaled by the lift): what the spec was handed.
            val row = TvRemote.boundsOf(a, "pivot_row")!!
            val pivotAt = (drawnLeft(TvRemote.focusedBounds(a)!!) - row.left) / row.width()
            record("pivot: the focused card's left edge at ${"%.3f".format(pivotAt)} of the row")
            assertEquals("no spec: the focused card pivots to 30% on a TV", 0.30f, pivotAt, 0.02f)
            val scrolled = TvRemote.scrollOffset(a, "pivot_row")
            record("pivot: the row's scroll position $scrolled")
            assertTrue("scrollOffset reads the row's scroll ($scrolled)", (scrolled ?: 0f) > 0f)
            h.capture("pivot")

            target.intValue = 1
            h.settle(400)
            TvRemote.assertFocused(a, "anchor_0")
            repeat(6) { TvRemote.press(a, KeyEvent.KEYCODE_DPAD_RIGHT) }
            TvRemote.assertFocused(a, "anchor_6")
            val arow = TvRemote.boundsOf(a, "anchor_row")!!
            val anchorLeft = drawnLeft(TvRemote.focusedBounds(a)!!) - arow.left
            val anchorPx = ANCHOR_DP * a.resources.displayMetrics.density
            record("anchor: the focused card's left edge at ${"%.1f".format(anchorLeft)} px (anchor $anchorPx px)")
            assertEquals("a spec holds the focused card at the anchor", anchorPx, anchorLeft, 3f)
            // The pivot row kept its scroll when focus left it: the 30% is where focus put it.
            h.capture()
        }
    }

    // ── A held D-pad, paced by a TV activity ──

    @Test fun aHeldDpadIsPacedByTheActivity() {
        TvScreens.tvSetup("tv_harness_hold")
        TvScreens.grid(kind = Kind.LIVE, title = "Live TV") { a ->
            var arrived = 0
            val overlay = TvScreens.overlay(a, settleMs = 1500) {
                Page("Held Right, a repeat every 25 ms: one step per 85 ms") {
                    Box(
                        Modifier.onPreviewKeyEvent { e ->
                            if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) arrived++
                            false
                        },
                    ) {
                        TileRow("hold", count = 40, spec = rememberAnchor(), focusFirst = true)
                    }
                }
            }
            TvRemote.assertFocused(a, "hold_0")
            val hold = TvRemote.hold(a, KeyEvent.KEYCODE_DPAD_RIGHT, repeats = 24, everyMs = 25)
            // The activity's rule (TvGridActivity / TvMainActivity, REPEAT_MS = 85): a repeat passes
            // when 85 ms have gone since the last one that passed; the first DOWN always does.
            var last = 0L
            var expected = 1
            for (i in 1 until hold.times.size) {
                val t = hold.times[i]
                if (t - last >= PACE_MS) { last = t; expected++ }
            }
            record("hold: ${hold.times.size} DOWNs (${hold.repeats.last()} repeats, 25 ms apart) -> $arrived reached the page, $expected expected at $PACE_MS ms")
            assertTrue("the pacer dropped repeats ($arrived of ${hold.times.size})", arrived < hold.times.size)
            assertEquals("DOWNs that passed the 85 ms pacer", expected, arrived)
            TvRemote.assertFocused(a, "hold_$expected")
            TvScreens.capture(a, "tv_harness_hold")
            (overlay.parent as android.view.ViewGroup).removeView(overlay)
            Screens.settle(300)
        }
    }

    // ── The topmost window ──

    @Test fun pressTopReachesADialogWindow() {
        TvScreens.tvSetup("tv_harness_dialog")
        TvScreens.kitHost("tv_harness_dialog", settleMs = 2000) {
            Page("A dialog over the page: the remote reaches its window") {
                TileRow("page", count = 8, spec = rememberAnchor(), focusFirst = true)
            }
        }.use { h ->
            val a = h.activity
            TvRemote.assertFocused(a, "page_0")
            val labels = listOf("Provider order", "A to Z", "Recently added", "Rating")
            ChoiceDialogFragment.newInstance("harness_sort", "Sort by", labels, 0).show(a.supportFragmentManager)
            h.settle(1200)
            val top = TvRemote.windowRoots().last()
            assertTrue("the dialog is a window over the page", top !== a.window.decorView)
            // The phone dialogs ask for no first focus: Compose gives the window's focus to a node
            // of its own choosing when the dialog's window gains focus (Cancel today), or none, and
            // then the first Down enters the dialog.
            val rows = labels.map { "compose:$it" }.toSet() + "compose:Cancel"
            var first: String? = TvRemote.focusedTagTop()
            var presses = 0
            while (first !in rows && presses < 4) {
                TvRemote.pressTop(KeyEvent.KEYCODE_DPAD_DOWN)
                presses++
                first = TvRemote.focusedTagTop()
            }
            record("dialog: after $presses Down(s) the dialog's focus is $first")
            assertTrue("a row of the dialog has focus: $first", first in rows)
            assertEquals("focusedTag(activity) reads the topmost of its windows", first, TvRemote.focusedTag(a))
            // Walk inside the dialog: Up (from Cancel, at the bottom), or Down when Up goes nowhere.
            TvRemote.pressTop(KeyEvent.KEYCODE_DPAD_UP)
            var second = TvRemote.focusedTagTop()
            var how = "Up"
            if (second == first) {
                TvRemote.pressTop(KeyEvent.KEYCODE_DPAD_DOWN)
                second = TvRemote.focusedTagTop()
                how = "Down"
            }
            record("dialog: $how -> $second")
            assertNotEquals("the remote moves focus inside the dialog", first, second)
            assertTrue("still in the dialog: $second", second in rows)
            // The page under it saw none of those keys.
            assertEquals("the page's focus stayed on its tile", "page_0", TvRemote.focusedTagIn(a.window.decorView))
            h.capture()
            TvRemote.pressTop(KeyEvent.KEYCODE_BACK)
            h.settle(600)
            assertNull("Back closed the dialog", a.supportFragmentManager.findFragmentByTag(ChoiceDialogFragment.TAG))
            assertTrue("the page is the top window again", TvRemote.windowRoots().last() === a.window.decorView)
        }
    }

    // ── The activities ──

    @Test fun launchHelpersStartTheTvActivities() {
        TvScreens.tvSetup("tv_harness_launch")
        TvScreens.main(TvScreens.Seed.IPTV) { a ->
            val d = a.window.decorView
            record("main: ${d.width}x${d.height} touch=${d.isInTouchMode} windowFocus=${d.hasWindowFocus()} focus=${TvRemote.focusedTag(a)}")
            TvRemote.press(a, KeyEvent.KEYCODE_DPAD_DOWN, 600)
            record("main: Down -> ${TvRemote.focusedTag(a)} ${TvRemote.focusedBounds(a)}")
            TvRemote.press(a, KeyEvent.KEYCODE_DPAD_LEFT, 600)
            record("main: Left -> ${TvRemote.focusedTag(a)} rail=${a.railHasFocus()}")
            TvRemote.press(a, KeyEvent.KEYCODE_DPAD_RIGHT, 600)
            record("main: Right -> ${TvRemote.focusedTag(a)} rail=${a.railHasFocus()}")
            TvScreens.capture(a, "tv_harness_main")
        }
        TvScreens.details { a ->
            val d = a.window.decorView
            record("details: ${d.width}x${d.height} touch=${d.isInTouchMode} windowFocus=${d.hasWindowFocus()} focus=${TvRemote.focusedTag(a)}")
            TvRemote.press(a, KeyEvent.KEYCODE_DPAD_RIGHT, 600)
            record("details: Right -> ${TvRemote.focusedTag(a)}")
        }
    }

    // ── Private hosting (wave 1: the TV kit lands in this wave) ──

    /** Lumora light, always dark, a page title in the header face. */
    @Composable
    private fun Page(title: String, content: @Composable () -> Unit) {
        LumoraTheme(seed = Color(LUMORA_LIGHT_SEED)) {
            Column(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(top = 40.dp),
                verticalArrangement = Arrangement.Top,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = ANCHOR_DP.dp),
                )
                Spacer(Modifier.height(8.dp))
                content()
            }
        }
    }

    @Composable
    private fun Label(text: String) {
        Text(
            text,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = ANCHOR_DP.dp, top = 8.dp),
        )
    }

    /** A fixed left anchor (the TV kit's AnchorSpec does this for real): the card's left edge at [px]. */
    private class AnchorAt(private val px: Float) : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - px
    }

    @Composable
    private fun rememberAnchor(): BringIntoViewSpec {
        val px = with(LocalDensity.current) { ANCHOR_DP.dp.toPx() }
        return remember(px) { AnchorAt(px) }
    }

    /**
     * A row of poster tiles tagged "<prefix>_<i>" in a LazyRow tagged "<prefix>_row", under [spec]
     * (null: whatever the platform gives). [focusFirst] / [focusWhen]: tile 0 asks for focus.
     */
    @Composable
    private fun TileRow(
        prefix: String,
        count: Int,
        spec: BringIntoViewSpec?,
        focusFirst: Boolean = false,
        focusWhen: () -> Boolean = { focusFirst },
        small: Boolean = false,
    ) {
        val first = remember { FocusRequester() }
        val wanted = focusWhen()
        if (wanted) {
            LaunchedEffect(Unit) {
                // After the first layout, with a retry: a request before the node is placed is lost.
                repeat(10) {
                    withFrameNanos { }
                    if (runCatching { first.requestFocus(FocusDirection.Enter) }.getOrDefault(false)) return@LaunchedEffect
                }
            }
        }
        val row: @Composable () -> Unit = {
            LazyRow(
                Modifier.fillMaxWidth().testTag("${prefix}_row"),
                // Room for the lift and the halo above and below the cards.
                contentPadding = PaddingValues(horizontal = ANCHOR_DP.dp, vertical = if (small) 16.dp else 24.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                itemsIndexed(List(count) { POSTERS[it % POSTERS.size] }) { i, id ->
                    Tile(
                        "${prefix}_$i",
                        "https://images.metahub.space/poster/medium/$id/img",
                        if (i == 0) first else null,
                        width = if (small) 96.dp else 120.dp,
                    )
                }
            }
        }
        if (spec == null) row() else CompositionLocalProvider(LocalBringIntoViewSpec provides spec) { row() }
    }

    /** A poster that lifts and glows (the title's colour once its palette is known) while focused. */
    @Composable
    private fun Tile(tag: String, poster: String, requester: FocusRequester?, width: Dp = 120.dp) {
        val src = remember { MutableInteractionSource() }
        val focused by src.collectIsFocusedAsState()
        val shape = RoundedCornerShape(12.dp)
        val density = LocalDensity.current
        val w = width
        val h = width * 1.5f
        val art = with(density) { rememberArt(poster, w.roundToPx(), h.roundToPx()) }
        Box(
            Modifier
                .testTag(tag)
                .zIndex(if (focused) 1f else 0f)
                .graphicsLayer {
                    val s = if (focused) LIFT_SCALE else 1f
                    scaleX = s
                    scaleY = s
                    translationY = if (focused) -6.dp.toPx() else 0f
                }
                .lumoraGlow(shape, src, key = poster, poster = poster, halo = 18.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                .focusable(interactionSource = src)
                .size(w, h),
        ) {
            art?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
    }

    /**
     * The left edge of a focused tile as drawn. Its semantics bounds are its layout bounds (the
     * tag sits outside the lift's graphicsLayer); the lift scales it about its centre.
     */
    private fun drawnLeft(b: android.graphics.Rect): Float = b.left - (LIFT_SCALE - 1f) / 2f * b.width()

    /** Mean luminance of a band just under [tag]'s tile (where its halo falls), in the window as drawn. */
    private fun belowTile(a: Activity, tag: String): Double {
        val r = TvRemote.boundsOf(a, tag) ?: error("no $tag")
        val v = a.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        var sum = 0.0
        var n = 0
        for (y in r.bottom + 4 until r.bottom + 16) {
            for (x in r.left + r.width() / 4 until r.right - r.width() / 4) {
                val c = bmp.getPixel(x, y)
                sum += 0.2126 * ((c shr 16) and 0xFF) + 0.7152 * ((c shr 8) and 0xFF) + 0.0722 * (c and 0xFF)
                n++
            }
        }
        bmp.recycle()
        return sum / n
    }

    private companion object {
        /** The rows' start padding and the anchor spec's anchor (dp). */
        const val ANCHOR_DP = 48

        /** A focused tile's lift scale (the kit's TvLift caps cards at 1.05). */
        const val LIFT_SCALE = 1.05f

        /** The TV activities' held D-pad pace (TvMainActivity / TvGridActivity REPEAT_MS). */
        const val PACE_MS = 85L

        /** Posters the render fixtures have (MetaHub, the IPTV seed's titles). */
        val POSTERS = listOf(
            "tt0133093", "tt1375666", "tt0468569", "tt0111161", "tt0137523", "tt0110912", "tt0903747", "tt0944947",
            "tt0066993", "tt0074285", "tt0077651", "tt0080761", "tt0081505", "tt0093177", "tt0096563", "tt0098844",
        )
    }
}
