@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.app
import com.fahadali.lumora.data.moods.Mood
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.HeroBackdrop
import com.fahadali.lumora.ui.m3e.components.HeroItem
import com.fahadali.lumora.ui.m3e.components.HeroShowcase
import com.fahadali.lumora.ui.m3e.components.HeroShowcaseActions
import com.fahadali.lumora.ui.m3e.components.HeroShowcaseSizes
import com.fahadali.lumora.ui.m3e.components.HeroShowcaseState
import com.fahadali.lumora.ui.m3e.components.LumoraChannelStyle
import com.fahadali.lumora.ui.m3e.components.LumoraChannelTile
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDebug
import com.fahadali.lumora.ui.m3e.components.LumoraOverlay
import com.fahadali.lumora.ui.m3e.components.LumoraPosterThumb
import com.fahadali.lumora.ui.m3e.components.LumoraPosterTile
import com.fahadali.lumora.ui.m3e.components.LumoraWideTile
import com.fahadali.lumora.ui.m3e.components.MoodChips
import com.fahadali.lumora.ui.m3e.components.MoodChipsState
import com.fahadali.lumora.ui.settings.SettingsActivity
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import com.fahadali.lumora.ui.common.BarHaptics
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * W4-MOTION's motion and light, frame by frame on a paused main clock (Robolectric's choreographer
 * paused, frames only when the test moves the clock: 16 ms each), with animations ON for this test:
 *  - a poster tile pressed (the squish, the corners a step rounder, the glow growing out of the rim),
 *    a wide card and a channel tile pressed, a focused thumb's glow, a selected poster at rest;
 *  - a filter chip and a mood chip pressed (the mood chip dips, no halo);
 *  - the hero's bloom from item 1 to item 2, mid-transition and settled;
 * at 0 / 50 / 120 / 250 ms and settled, then released and settled: no frame-clock work is left
 * pending (nothing runs while idle). Pictures: build/screens/motion_*.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class MotionScreenTest {

    @Test fun tilesAndChips() {
        Screens.watchdog("motion_tiles", 300)
        Screens.seedStremioProfile()
        withHost { activity ->
            try {
                LumoraOverlay.show(activity, "motion_tiles") { MotionTiles() }
                Screens.settle(4000)
                assertIdle("the gallery at rest")
                val rest = shot(activity, "motion_tiles_rest")

                // Press, focus, touch.
                val press = PressInteraction.Press(Offset(20f, 20f))
                val wide = PressInteraction.Press(Offset(20f, 20f))
                val channel = PressInteraction.Press(Offset(20f, 20f))
                val chip = PressInteraction.Press(Offset(10f, 10f))
                val focus = FocusInteraction.Focus()
                Motion.poster.tryEmit(press)
                Motion.wide.tryEmit(wide)
                Motion.channel.tryEmit(channel)
                Motion.chip.tryEmit(chip)
                Motion.thumb.tryEmit(focus)
                val mood = Motion.moodAt
                val down = SystemClock.uptimeMillis()
                if (mood != null) touch(activity, MotionEvent.ACTION_DOWN, down, mood)
                clock.reset()
                var mid: Bitmap? = null
                for (ms in FRAMES) {
                    clock.to(ms)
                    val b = shot(activity, "motion_tiles_press_${ms.toString().padStart(3, '0')}ms")
                    if (ms == 120L) mid = b else b.recycle()
                }
                clock.to(1_500)
                shot(activity, "motion_tiles_press_settled").recycle()
                assertIdle("pressed, settled")
                assertTrue("the press changed the tile (squish + glow)", differs(rest, mid!!, Motion.posterBounds))

                // Release everything: back to rest, and nothing left running.
                Motion.poster.tryEmit(PressInteraction.Release(press))
                Motion.wide.tryEmit(PressInteraction.Release(wide))
                Motion.channel.tryEmit(PressInteraction.Release(channel))
                Motion.chip.tryEmit(PressInteraction.Release(chip))
                Motion.thumb.tryEmit(FocusInteraction.Unfocus(focus))
                if (mood != null) touch(activity, MotionEvent.ACTION_CANCEL, down, mood)
                clock.reset()
                clock.to(50)
                shot(activity, "motion_tiles_release_050ms").recycle()
                clock.to(2_000)
                assertIdle("released, settled")
                val after = shot(activity, "motion_tiles_released_settled")
                assertTrue("the tile is back at rest", !differs(rest, after, Motion.posterBounds))
                mid.recycle()
                after.recycle()
                rest.recycle()
            } finally {
                LumoraOverlay.dismiss(activity, "motion_tiles")
                Screens.settle(300)
            }
        }
    }

    @Test fun heroBloom() = heroBloomSwipe("motion_hero")

    @Test
    @Config(qualifiers = Screens.UNFOLDED)
    fun heroBloomWide() = heroBloomSwipe("motion_hero_wide")

    private fun heroBloomSwipe(prefix: String) {
        Screens.watchdog(prefix, 300)
        Screens.seedStremioProfile()
        withHost { activity ->
            val ids = listOf("tt1375666" to "Inception", "tt0468569" to "The Dark Knight", "tt0111161" to "The Shawshank Redemption")
            val items = ids.map { (id, name) ->
                val key = "stremio:movie:$id"
                HeroItem(
                    key = key, title = name, eyebrow = "Tonight's pick", meta = "Movie · 2010 · ★ 8.8",
                    backdrop = TitleArt.backdrop(key), poster = "https://images.metahub.space/poster/medium/$id/img",
                    paletteKey = PaletteStore.keyFor(key), playLabel = "Play", listed = false,
                )
            }
            val config = activity.resources.configuration
            val state = HeroShowcaseState(HeroShowcaseSizes.of(config.screenWidthDp, config.screenHeightDp.toFloat(), 16f))
            state.items = items
            state.anchor(items[0].key)
            state.focusedKey = items[0].key
            state.topInsetPx = (40 * activity.resources.displayMetrics.density).toInt()
            try {
                LumoraOverlay.show(activity, "motion_hero") {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                        HeroShowcase(state, heroActions(activity))
                    }
                }
                Screens.settle(6000)
                assertIdle("the hero at rest")
                // Only sample the halo above the artwork. Dimming the overlay or moving the
                // picture inside the card must not be enough to pass this check.
                val density = activity.resources.displayMetrics.density
                val y = state.topInsetPx + ((state.sizes.headerDp - 3f) * density).toInt()
                fun halo(image: Bitmap): List<Int> =
                    (image.width / 4 until image.width * 3 / 4 step 8).map { image.getPixel(it, y) }
                val initial = shot(activity, "${prefix}_item1")
                val rest = halo(initial)

                // Force only the light, avoiding the ripple and the long-press menu. The
                // inner side of the left peek is far from the unmasked item's side.
                val sideX = ((state.sizes.edgeDp + state.sizes.peekDp - 3f) * density).toInt()
                val sideY = y + (80f * density).toInt()
                val before = initial.getPixel(sideX, sideY)
                initial.recycle()
                try {
                    LumoraGlowDebug.lit = true
                    clock.reset()
                    clock.to(64)
                    val lit = shot(activity, "${prefix}_lit")
                    assertTrue("the inner highlight reaches the peek's side", lit.getPixel(sideX, sideY) != before)
                    lit.recycle()
                } finally {
                    LumoraGlowDebug.lit = false
                    clock.reset()
                    clock.to(64)
                }

                // Hold a real swipe before focus changes. An anchor jump alone skips the moving masks.
                val decor = activity.window.decorView
                val down = SystemClock.uptimeMillis()
                fun drag(action: Int, x: Float) = touch(activity, action, down, Offset(decor.width * x, decor.height * 0.3f))
                clock.reset()
                drag(MotionEvent.ACTION_DOWN, 0.8f)
                clock.to(32)
                drag(MotionEvent.ACTION_MOVE, 0.7f)
                clock.to(64)
                drag(MotionEvent.ACTION_MOVE, 0.42f)
                clock.to(160)
                val dragFrame = shot(activity, "${prefix}_drag")
                val held = halo(dragFrame)
                dragFrame.recycle()
                drag(MotionEvent.ACTION_MOVE, 0.65f)
                clock.to(240)
                val reverseFrame = shot(activity, "${prefix}_reverse")
                val reversed = halo(reverseFrame)
                reverseFrame.recycle()
                drag(MotionEvent.ACTION_CANCEL, 0.65f)
                clock.to(2_000)

                assertTrue("the glow moved before the next card took focus", held != rest)
                assertTrue("the glow followed the reversal", reversed != held)

                val felt = BarHaptics.clicks
                state.anchor(items[1].key)
                Snapshot.sendApplyNotifications()
                clock.reset()
                for (ms in FRAMES) {
                    clock.to(ms)
                    shot(activity, "${prefix}_bloom_${ms.toString().padStart(3, '0')}ms").recycle()
                }
                clock.to(2_000)
                shot(activity, "${prefix}_item2_settled").recycle()
                assertIdle("the bloom settled")
                assertEquals("a card the page put there isn't felt", felt, BarHaptics.clicks)

                // A swipe to the next card is one click, with Soft sounds off.
                val again = SystemClock.uptimeMillis()
                fun swipe(action: Int, x: Float) = touch(activity, action, again, Offset(decor.width * x, decor.height * 0.3f))
                clock.reset()
                swipe(MotionEvent.ACTION_DOWN, 0.85f)
                for (i in 1..8) {
                    clock.to(i * 16L)
                    swipe(MotionEvent.ACTION_MOVE, 0.85f - i * 0.08f)
                }
                clock.to(144)
                swipe(MotionEvent.ACTION_UP, 0.21f)
                clock.to(2_000)
                assertEquals("a swiped card is felt once", felt + 1, BarHaptics.clicks)
            } finally {
                LumoraOverlay.dismiss(activity, "motion_hero")
                Screens.settle(300)
            }
        }
    }

    @Test
    @Config(qualifiers = Screens.UNFOLDED)
    fun heroUpgradesItsBackdropWhenTheSameWindowGrows() {
        Screens.seedStremioProfile()
        withHost { activity ->
            val file = java.io.File(activity.cacheDir, "hero-resize.png")
            val source = Bitmap.createBitmap(2200, 1400, Bitmap.Config.ARGB_8888)
            source.eraseColor(Color.BLUE)
            file.outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }
            source.recycle()
            val url = android.net.Uri.fromFile(file).toString()
            val state = HeroShowcaseState(HeroShowcaseSizes.of(802, 890f, 16f))
            state.items = listOf(HeroItem("resize", "Resize", backdrop = url, playLabel = "Play"))
            val density = activity.resources.displayMetrics.density
            val smallSize = IntSize((320 * density).toInt(), (state.sizes.cardHeightDp * density + 0.5f).toInt())
            val small = HeroBackdrop(
                Bitmap.createBitmap(smallSize.width, smallSize.height, Bitmap.Config.ARGB_8888)
                    .apply { eraseColor(Color.RED) }.asImageBitmap(),
                smallSize,
            )
            state.art[url] = small
            // Drawing drives the pending layout under Robolectric's paused clock.
            fun sample(frame: String): Int {
                val image = shot(activity, "motion_hero_$frame")
                return image.getPixel(image.width / 2, (100 * density).toInt()).also { image.recycle() }
            }
            val width = mutableStateOf(384.dp)
            try {
                LumoraOverlay.show(activity, "hero_resize") {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                        HeroShowcase(state, heroActions(activity), Modifier.width(width.value))
                    }
                }
                Screens.settle(500)
                assertTrue("narrow card: ${state.sizes.cardWidthDp}", state.sizes.cardWidthDp <= 320f)
                assertSame(small, state.art[url])
                // A card caught half way through a swipe (0.1.2 crashed here: Play and its neighbours don't fit in it).
                state.cardWidthPx = (93 * density).toInt()
                Screens.settle(300)
                sample("half_way")
                width.value = 802.dp
                clock.reset()
                clock.to(128)
                val expanding = sample("expanding")
                assertTrue("old picture remains during resize", Color.red(expanding) > Color.blue(expanding))
                assertTrue("expanded card: ${state.sizes.cardWidthDp}", state.sizes.cardWidthDp > 560f)
                Screens.settle(2000)
                val expanded = sample("expanded")
                assertTrue("new picture is displayed", Color.blue(expanded) > Color.red(expanded))
                val large = checkNotNull(state.art[url])
                assertTrue("wider card requested a fresh decode", large.requested.width > small.requested.width)
                assertTrue("higher resolution reached the cache", large.bitmap.width > small.bitmap.width)
                width.value = 384.dp
                clock.reset()
                clock.to(128)
                sample("shrunk")
                assertTrue("shrunk card: ${state.sizes.cardWidthDp}", state.sizes.cardWidthDp <= 320f)
                assertSame("shrinking keeps the larger image", large, state.art[url])
            } finally {
                LumoraOverlay.dismiss(activity, "hero_resize")
                Screens.settle(300)
            }
        }
    }

    private fun heroActions(activity: AppCompatActivity) = object : HeroShowcaseActions {
        override fun onOpen(item: HeroItem) = Unit
        override fun onPlay(item: HeroItem) = Unit
        override fun onList(item: HeroItem) = Unit
        override fun onLongPress(item: HeroItem) = Unit
        override fun onFocused(item: HeroItem) = Unit
        override fun onArtShown(item: HeroItem, backdrop: String?) {
            // As the host does: the title's palette from the art Coil just showed (its bloom's colour).
            val key = item.paletteKey ?: return
            activity.app.appScope.launch { runCatching { PaletteStore.of(activity, key, backdrop, item.poster) } }
        }
        override fun onLogoShown(item: HeroItem, url: String) = Unit
        override fun onScrollStarted() = Unit
    }

    // ── The paused clock ──

    /** The main clock, moved by the test only (frames every 16 ms of it). */
    private object clock {
        private var at = 0L
        fun reset() {
            at = 0L
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
        }

        /**
         * Moves the clock to [ms], one 16 ms frame at a time. Every step sends the snapshot's apply
         * notifications itself: a state written outside composition (collectIsPressedAsState) is
         * only heard through Compose's GlobalSnapshotManager, which Robolectric can leave stopped,
         * and the squish then landed a whole step late (after the release).
         */
        fun to(ms: Long) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            while (at < ms) {
                val d = minOf(16L, ms - at)
                Snapshot.sendApplyNotifications()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(d))
                at += d
            }
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    /**
     * No composition of the app has frame work pending (no animation running, nothing to recompose).
     * A finite tail (a ripple's fade, a touch's own timers) may take a little more app time: up to
     * [IDLE_GRACE_MS] of the paused clock, then anything still asking for frames is an animation
     * that never ends.
     */
    private fun assertIdle(what: String) {
        var waited = 0L
        var busy: Int
        while (true) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            busy = Recomposer.runningRecomposers.value.count { it.hasPendingWork }
            if (busy == 0 || waited >= IDLE_GRACE_MS) break
            repeat(6) {
                Snapshot.sendApplyNotifications()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            }
            waited += 128
        }
        println("motion: $what idle after +${waited}ms (busy=$busy)")
        assertTrue("$what: $busy composition(s) still have frame work pending after ${waited}ms", busy == 0)
    }

    private fun shot(activity: AppCompatActivity, name: String): Bitmap {
        val v = activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(bmp))
        java.io.File(Screens.out).mkdirs()
        java.io.File(Screens.out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bmp
    }

    /** Whether more than 1% of [r]'s pixels (grown by 24px: the halo) differ between [a] and [b]. */
    private fun differs(a: Bitmap, b: Bitmap, r: android.graphics.RectF?): Boolean {
        r ?: return true
        val l = (r.left - 24).toInt().coerceAtLeast(0)
        val t = (r.top - 24).toInt().coerceAtLeast(0)
        val rr = (r.right + 24).toInt().coerceAtMost(a.width)
        val bb = (r.bottom + 24).toInt().coerceAtMost(a.height)
        var diff = 0
        var all = 0
        for (y in t until bb step 2) for (x in l until rr step 2) {
            all++
            if (a.getPixel(x, y) != b.getPixel(x, y)) diff++
        }
        return all > 0 && diff * 100 > all
    }

    private fun touch(activity: AppCompatActivity, action: Int, down: Long, at: Offset) {
        val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.x, at.y, 0)
        activity.window.decorView.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun withHost(block: (AppCompatActivity) -> Unit) {
        Motion.reset()
        animations(1f)
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java)
            .putExtra("page", SettingsActivity.Page.MAIN.name)
        try {
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                Screens.settle(2000)
                var activity: AppCompatActivity? = null
                scenario.onActivity { activity = it }
                block(activity!!)
            }
        } finally {
            animations(0f)
        }
    }

    /** ScreensApp turns animations off; this test needs them on (the springs are what it shows). */
    private fun animations(scale: Float) {
        val cr = ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver
        android.provider.Settings.Global.putFloat(cr, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, scale)
        android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, scale)
    }

    private companion object {
        val FRAMES = listOf(0L, 50L, 120L, 250L)
        const val IDLE_GRACE_MS = 5_000L
    }
}

/** What the test reaches into the gallery with. */
private object Motion {
    var poster = MutableInteractionSource()
    var wide = MutableInteractionSource()
    var channel = MutableInteractionSource()
    var chip = MutableInteractionSource()
    var thumb = MutableInteractionSource()
    var posterBounds: android.graphics.RectF? = null
    var moodAt: Offset? = null

    fun reset() {
        poster = MutableInteractionSource()
        wide = MutableInteractionSource()
        channel = MutableInteractionSource()
        chip = MutableInteractionSource()
        thumb = MutableInteractionSource()
        posterBounds = null
        moodAt = null
    }
}

private fun key(id: String) = "stremio:movie:$id"
private fun posterOf(id: String) = "https://images.metahub.space/poster/medium/$id/img"

@Composable
private fun MotionTiles() {
    val cs = MaterialTheme.colorScheme
    val moods = remember { MoodChipsState().apply { selected = Mood.entries.getOrNull(1) } }
    val density = LocalContext.current.resources.displayMetrics.density
    Box(Modifier.fillMaxSize().background(cs.surface)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("Press · focus · selected", style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                LumoraPosterTile(
                    "Inception", posterOf("tt1375666"), {}, null,
                    Modifier.width(104.dp).onGloballyPositioned { c ->
                        val b = c.boundsInWindow()
                        Motion.posterBounds = android.graphics.RectF(b.left, b.top, b.right, b.bottom)
                    },
                    glowKey = PaletteStore.keyFor(key("tt1375666")), interactionSource = Motion.poster,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LumoraPosterThumb(posterOf("tt0468569"), interaction = Motion.thumb, glowKey = PaletteStore.keyFor(key("tt0468569")))
                    Text("focused", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
                LumoraPosterTile(
                    "Pulp Fiction", posterOf("tt0110912"), {}, null, Modifier.width(104.dp),
                    glowKey = PaletteStore.keyFor(key("tt0110912")), selected = true,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                LumoraWideTile(
                    DpSize(180.dp, 101.dp), listOfNotNull(TitleArt.backdrop(key("tt0111161"))), posterOf("tt0111161"),
                    "The Shawshank Redemption", {}, null, glowKey = PaletteStore.keyFor(key("tt0111161")), interactionSource = Motion.wide,
                )
                LumoraChannelTile(
                    "BBC One", null, {}, null, plate = DpSize(88.dp, 88.dp), style = LumoraChannelStyle.CARD,
                    interactionSource = Motion.channel,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LumoraFilterChip(false, {}, "Pressed", interactionSource = Motion.chip)
                LumoraFilterChip(true, {}, "Selected")
            }
            Box(
                Modifier.fillMaxWidth().onGloballyPositioned { c ->
                    val b = c.boundsInWindow()
                    // The first chip: 16dp in, the chip's middle.
                    Motion.moodAt = Offset(b.left + 40f * density, b.top + b.height / 2f)
                },
            ) {
                MoodChips(moods, onPick = {})
            }
        }
    }
}
