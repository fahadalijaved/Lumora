package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fahadali.lumora.R
import com.fahadali.lumora.multiview.MultiViewActivity
import com.fahadali.lumora.player.cast.CastNow
import com.fahadali.lumora.player.cast.CastRemoteActivity
import com.fahadali.lumora.ui.channels.ChannelsActivity
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumenHost
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.common.images.WebImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Cast remote and Multi-view in Material 3 Expressive (W1-CAST-MULTIVIEW), cover screen and
 * unfolded, dark:
 *
 * - the Cast remote with no TV (Robolectric has no Cast session: "Disconnected from the TV"), then
 *   with a faked media status (a film with subtitles and two audio languages, playing at 12:34 of
 *   2:12:00, in the title's palette), and its D-pad order: with keys in use it starts on play /
 *   pause, then Left / Right / Up / Down reach every control;
 * - Multi-view with 2 link tiles (the first has the sound and is marked), the add flow (the "+"
 *   opens the channel picker, its result simulated) up to 4 tiles, the connection-limit notice, and
 *   the sound given to another tile (it is the marked one now).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class CastMultiViewScreenTest {

    // ── The Cast remote ──

    @Test fun castRemoteCover() = castRemote("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun castRemoteUnfolded() = castRemote("unfolded")

    private fun castRemote(size: String) {
        Screens.watchdog("cast_remote_$size", 300)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Keys in use (a TV's remote, a keyboard): the window starts out of touch mode, as on a TV
        // (Robolectric doesn't leave touch mode on a key press as a device does).
        instrumentation.setInTouchMode(false)
        val controller = Robolectric.buildActivity(CastRemoteActivity::class.java).setup()
        try {
            Screens.settle(1500)
            val a = controller.get()
            // No TV: says so, and the way out.
            assertTrue("disconnected: ${texts(a)}", has(a, a.getString(R.string.cast_disconnected)))
            assertTrue("a way out", has(a, a.getString(R.string.close)))
            capture(a, "cast_remote_disconnected_${size}_dark")

            // A faked media status: a film on "Living Room TV", playing.
            a.ui.apply(fakeNow(a))
            // The title's colours (PaletteStore would have them from its page).
            LumenHost.of(a).show(ArtPalette.fromSeed("movie:tt0111161", 0xFF3D6FA8.toInt(), ArtPalette.Source.BACKDROP), a, animate = false)
            Screens.settle(3500)
            assertTrue("the title: ${texts(a)}", has(a, "The Shawshank Redemption"))
            assertTrue("the TV", has(a, a.getString(R.string.casting_to, "Living Room TV")))
            assertTrue("pause while it plays", has(a, a.getString(R.string.cmv_pause)))
            assertTrue("the times", has(a, "12:34") && has(a, "2:12:00"))
            assertTrue("stop casting", has(a, a.getString(R.string.stop_casting)))
            capture(a, "cast_remote_playing_${size}_dark")

            // Keys: the controls start on play / pause.
            assertFalse("keys in use", a.window.decorView.isInTouchMode)
            val pause = a.getString(R.string.cmv_pause)
            val back10 = a.getString(R.string.back_10)
            val fwd10 = a.getString(R.string.forward_10)
            val seek = a.getString(R.string.kit_seek_bar)
            val back = a.getString(R.string.back)
            val subtitles = a.getString(R.string.subtitles)
            val audio = a.getString(R.string.cmv_audio)
            val stop = a.getString(R.string.stop_casting)
            val order = ArrayList<String>()
            fun press(code: Int): String {
                key(a, code)
                val f = focused(a)
                order += f
                return f
            }
            assertEquals("it starts on play / pause", pause, focused(a))
            capture(a, "cast_remote_keys_${size}_dark")
            assertEquals("left of play: back 10 ($order)", back10, press(KeyEvent.KEYCODE_DPAD_LEFT))
            assertEquals("back to play ($order)", pause, press(KeyEvent.KEYCODE_DPAD_RIGHT))
            assertEquals("right of play: forward 10 ($order)", fwd10, press(KeyEvent.KEYCODE_DPAD_RIGHT))
            assertEquals("back to play ($order)", pause, press(KeyEvent.KEYCODE_DPAD_LEFT))
            assertEquals("above play: the seek bar ($order)", seek, press(KeyEvent.KEYCODE_DPAD_UP))
            assertEquals("above the bar: Back ($order)", back, press(KeyEvent.KEYCODE_DPAD_UP))
            assertEquals("down again: the bar ($order)", seek, press(KeyEvent.KEYCODE_DPAD_DOWN))
            assertEquals("down: play ($order)", pause, press(KeyEvent.KEYCODE_DPAD_DOWN))
            // The bottom row: Stop casting under play, Subtitles to its left, Audio to its right.
            assertEquals("under play: Stop casting ($order)", stop, press(KeyEvent.KEYCODE_DPAD_DOWN))
            assertEquals("left: Subtitles ($order)", subtitles, press(KeyEvent.KEYCODE_DPAD_LEFT))
            assertEquals("right: Stop casting ($order)", stop, press(KeyEvent.KEYCODE_DPAD_RIGHT))
            assertEquals("right: Audio ($order)", audio, press(KeyEvent.KEYCODE_DPAD_RIGHT))
            capture(a, "cast_remote_keys_end_${size}_dark")
            val every = setOf(pause, back10, fwd10, seek, back, subtitles, audio, stop)
            assertTrue("every control reached: $order", order.toSet().containsAll(every))
        } finally {
            instrumentation.setInTouchMode(true)
            runCatching { controller.pause().stop().destroy() }
            Screens.settle(300)
        }
    }

    /** The Shawshank Redemption on "Living Room TV": playing, English subtitles on, two audio languages. */
    private fun fakeNow(a: Activity): CastNow {
        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, "The Shawshank Redemption")
            putString(MediaMetadata.KEY_SUBTITLE, "1994 · Drama")
            addImage(WebImage(android.net.Uri.parse("https://images.metahub.space/poster/medium/tt0111161/img")))
        }
        val tracks = listOf(
            MediaTrack.Builder(1, MediaTrack.TYPE_TEXT).setSubtype(MediaTrack.SUBTYPE_SUBTITLES).setLanguage("en").setContentId("https://cdn.example.com/en.vtt").build(),
            MediaTrack.Builder(2, MediaTrack.TYPE_AUDIO).setLanguage("en").build(),
            MediaTrack.Builder(3, MediaTrack.TYPE_AUDIO).setLanguage("fr").build(),
        )
        val info = MediaInfo.Builder("https://cdn.example.com/shawshank.mp4")
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType("video/mp4")
            .setMetadata(meta)
            .setMediaTracks(tracks)
            .build()
        return CastNow.from(
            device = "Living Room TV",
            info = info,
            playerState = MediaStatus.PLAYER_STATE_PLAYING,
            activeTrackIds = longArrayOf(1, 2),
            canPause = true,
            canSeek = true,
            live = false,
            positionMs = (12 * 60 + 34) * 1000L,
            durationMs = (2 * 3600 + 12 * 60) * 1000L,
            trackName = { n -> a.getString(R.string.cmv_track, n) },
        )
    }

    // ── Multi-view ──

    @Test fun multiViewCover() = multiView("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun multiViewUnfolded() = multiView("unfolded")

    private fun multiView(size: String) {
        Screens.watchdog("multiview_$size", 400)
        val pid = Screens.seedIptvPlaylist()
        val ids = listOf("BBC One HD", "Sky Sports Main Event", "CNN", "beIN Sports 1").map { channelId(pid, it) }
        val intent = MultiViewActivity.intent(Screens.app(), pid, longArrayOf(ids[0], ids[1]))
        val controller = Robolectric.buildActivity(MultiViewActivity::class.java, intent).setup()
        try {
            val a = controller.get()
            waitFor(10_000) { a.tileStates().size == 2 }
            Screens.settle(1500)
            val two = a.tileStates()
            assertEquals("two tiles", 2, two.size)
            assertTrue("the first has the sound", two[0].audio)
            assertTrue("and is marked", two[0].marked)
            assertFalse("the second isn't", two[1].marked)
            assertTrue("marked for TalkBack too", selected(a, "BBC One HD"))
            assertTrue("the + slot", has(a, a.getString(R.string.add_channel)))
            assertTrue("the toolbar's name", has(a, a.getString(R.string.multiview)))
            capture(a, "multiview_2_${size}_dark")

            // Add: the + opens the channel picker; its answer (simulated) is a third tile.
            pickAndAdd(a, ids[2])
            assertEquals("three tiles", 3, a.tileStates().size)
            // Gold IPTV allows 2 connections: the notice says so (through Hud).
            val notice = Hud.shownOn(a)?.toString()
            assertEquals(a.resources.getQuantityString(R.plurals.connection_limit_warning, 2, 2), notice)
            pickAndAdd(a, ids[3])
            val four = a.tileStates()
            assertEquals("four tiles", 4, four.size)
            assertFalse("no room left: no + slot", hasClickable(a, a.getString(R.string.add_channel), slotOnly = true))
            assertFalse("and the toolbar's Add is off", a.barState.canAdd)

            // A tap on CNN's tile: its sound (after the double-tap wait), and it is the marked one.
            click(a, "CNN")
            Screens.settle(1200)
            assertTrue("CNN has the sound", four[2].audio && four[2].marked)
            assertFalse("BBC One doesn't", four[0].audio || four[0].marked)
            a.barState.shown = true
            Screens.settle(800)
            capture(a, "multiview_4_${size}_dark")
        } finally {
            runCatching { controller.pause().stop().destroy() }
            Screens.settle(500)
        }
    }

    /** Taps "Add channel", checks the picker was asked for, and answers it with [channelId]. */
    private fun pickAndAdd(a: MultiViewActivity, channelId: Long) {
        val before = a.tileStates().size
        a.barState.shown = true
        Screens.settle(300)
        click(a, a.getString(R.string.add_channel))
        Screens.settle(500)
        val started = shadowOf(a).nextStartedActivityForResult
        assertNotNull("the picker was opened", started)
        assertEquals(ChannelsActivity::class.java.name, started.intent.component?.className)
        shadowOf(a).receiveResult(started.intent, Activity.RESULT_OK, Intent().putExtra(ChannelsActivity.RESULT_CHANNEL_ID, channelId))
        waitFor(10_000) { a.tileStates().size == before + 1 }
        Screens.settle(1200)
    }

    // ── Helpers ──

    private fun channelId(pid: Long, name: String): Long {
        val db = Screens.app().database.openHelper.readableDatabase
        return db.query("SELECT id FROM channels WHERE playlistId = ? AND name = ?", arrayOf<Any>(pid, name)).use { c ->
            assertTrue("$name is seeded", c.moveToFirst())
            c.getLong(0)
        }
    }

    /** One press of [code] on a remote's D-pad. */
    private fun key(a: Activity, code: Int) {
        val t = SystemClock.uptimeMillis()
        a.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD))
        a.dispatchKeyEvent(KeyEvent(t, t + 40, KeyEvent.ACTION_UP, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD))
        Screens.settle(300)
    }

    /** What the focused control says (its description or text); "" with nothing focused. */
    private fun focused(a: Activity): String =
        nodes(a).filter { it.config.getOrNull(SemanticsProperties.Focused) == true }.flatMap(::texts).firstOrNull().orEmpty()

    private fun capture(a: Activity, name: String) {
        repeat(2) {
            nodes(a)
            Screens.settle(300)
        }
        Screens.captureWindows(a, name)
    }

    /** Every Compose node in [a]'s window (merged), laid out first (Robolectric never draws a window). */
    private fun nodes(a: Activity, merged: Boolean = true): List<SemanticsNode> {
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

    private fun texts(n: SemanticsNode): List<String> =
        n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun texts(a: Activity): List<String> = nodes(a, merged = false).flatMap(::texts)

    private fun has(a: Activity, text: String): Boolean = texts(a).any { it == text }

    /** The merged node that says [text] and takes a tap. [slotOnly]: not a toolbar button (a description). */
    private fun clickable(a: Activity, text: String, slotOnly: Boolean = false): SemanticsNode? =
        nodes(a).firstOrNull { n ->
            SemanticsActions.OnClick in n.config &&
                (n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } ||
                    (!slotOnly && texts(n).any { it == text }))
        }

    private fun hasClickable(a: Activity, text: String, slotOnly: Boolean): Boolean = clickable(a, text, slotOnly) != null

    private fun click(a: Activity, text: String) {
        val n = clickable(a, text)
        assertNotNull("nothing to tap says \"$text\" (${texts(a)})", n)
        n!!.config[SemanticsActions.OnClick].action?.invoke()
    }

    /** The tile that says [name] is marked selected (the one with the sound). */
    private fun selected(a: Activity, name: String): Boolean =
        nodes(a).any { n -> texts(n).contains(name) && n.config.getOrNull(SemanticsProperties.Selected) == true }

    private fun waitFor(ms: Long, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            Screens.settle(200)
            if (done()) return
        }
    }
}
