package com.fahadali.lumora.screens

import android.content.Intent
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fahadali.lumora.data.m3u.M3uEntry
import com.fahadali.lumora.player.PlayerActions
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.player.PlayerSheet
import com.fahadali.lumora.player.controls.PlayerControls
import com.fahadali.lumora.player.controls.PlayerControlsListener
import com.fahadali.lumora.player.controls.PlayerControlsState
import com.fahadali.lumora.player.controls.PlayerIcons
import com.fahadali.lumora.player.controls.PlayerNotice
import com.fahadali.lumora.player.overlays.CoverField
import com.fahadali.lumora.player.overlays.PlayerOverlay
import com.fahadali.lumora.player.overlays.PlayerOverlaysListener
import com.fahadali.lumora.player.overlays.PlayerOverlaysState
import com.fahadali.lumora.player.overlays.PlayerUnderlay
import com.fahadali.lumora.player.overlays.RecapUi
import com.fahadali.lumora.player.overlays.StillWatchingUi
import com.fahadali.lumora.player.overlays.TimerBar
import com.fahadali.lumora.player.overlays.TonightUi
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDebug
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The phone player's controls in M3E (player/controls), dark, on the cover screen and unfolded:
 *
 *  - the real player with a VOD link and a live link, controls brought up by a key; the live one
 *    locked, unlocked, and its error card once the link has failed;
 *  - the overlay on its own, over a still, driven state by state: a film with a timeline, marks and
 *    its buffered part, the scrub bubble, the pill (lifted over the controls, and alone), the error
 *    card, locked / unlocked, a live channel; the action row at 384dp and 802dp;
 *  - More and Sources (window captures: no outlined boxes) and the Episodes panel's lit stills;
 *  - the tabletop deck at the Fold's split (the real player, half-folded);
 *  - D-pad keys moving focus and seeking (keys in use: the window out of touch mode).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class PlayerControlsScreenTest {

    // ── The real player ──

    @Test fun vodCover() = vod("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun vodUnfolded() = vod("unfolded")

    @Test @Config(qualifiers = Screens.SIDEWAYS)
    fun vodSideways() = vod("sideways")

    private fun vod(size: String) {
        Screens.watchdog("player_controls_vod_$size", 300)
        val pid = Screens.seedStremioProfile()
        val ctx = Screens.app()
        ActivityScenario.launch<PlayerActivity>(episodes(ctx, pid)).use { s ->
            s.onActivity { shown = it }
            pump(2000)
            s.onActivity { key(it, KeyEvent.KEYCODE_DPAD_CENTER) }
            pump(1500)
            s.onActivity {
                assertTrue("the controls came up on Enter", controls(it).shown)
                Screens.captureNow(it, "player_controls_vod_link_${size}_dark")
            }
        }
    }

    @Test fun liveCover() {
        Screens.watchdog("player_controls_live", 300)
        Screens.seedStremioProfile()
        val ctx = Screens.app()
        val links = listOf(
            M3uEntry("BBC One HD", "https://example.com/live/bbc1.m3u8"),
            M3uEntry("BBC Two HD", "https://example.com/live/bbc2.m3u8"),
        )
        ActivityScenario.launch<PlayerActivity>(PlayerActivity.linksIntent(ctx, links)).use { s ->
            s.onActivity { shown = it }
            pump(1500)
            s.onActivity { key(it, KeyEvent.KEYCODE_DPAD_CENTER) }
            pump(1500)
            s.onActivity { Screens.captureNow(it, "player_controls_live_link_cover_dark") }

            // Lock (the top bar's Lock): the controls go, the way out sits in Lock's spot.
            s.onActivity { call(it, "lock") }
            pump(900)
            s.onActivity {
                val ui = controls(it)
                assertFalse("locked: no controls", ui.shown)
                assertTrue("locked: the way out is offered", ui.unlockShown)
                Screens.captureNow(it, "player_controls_locked_cover_dark")
            }
            s.onActivity {
                PlayerActivity::class.java.getDeclaredMethod("unlock", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(it, false)
            }
            pump(1200)
            s.onActivity {
                val ui = controls(it)
                assertFalse(ui.unlockShown)
                assertTrue("unlocked: the controls are back", ui.shown)
                Screens.captureNow(it, "player_controls_unlocked_cover_dark")
            }

            // The link can't be fetched (no network in a render): after its retries, the error card.
            pump(11_000)
            s.onActivity { key(it, KeyEvent.KEYCODE_DPAD_CENTER) }
            pump(1000)
            s.onActivity { Screens.captureNow(it, "player_controls_live_error_cover_dark") }
        }
    }

    // ── The overlay on its own, state by state ──

    @Test fun statesCover() = states("cover", 384)

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun statesUnfolded() = states("unfolded", 802)

    @Test @Config(qualifiers = Screens.SIDEWAYS)
    fun statesSideways() = states("sideways", 896)

    private fun states(size: String, widthDp: Int) {
        Screens.watchdog("player_controls_states_$size", 300)
        withHost { activity ->
            val ui = PlayerControlsState()
            vodState(ui, widthDp)
            stage(activity, ui, Recorder())
            pump(1500)
            Screens.captureNow(activity, "player_controls_vod_timeline_${size}_dark")

            // A finger on the bar: the bubble over the thumb (where, and how far from here).
            ui.seek.scrubbing = true
            ui.seek.slider.value = 0.62f
            ui.scrubTime = "29:08"
            ui.scrubJump = "+8:18"
            pump(600)
            Screens.captureNow(activity, "player_controls_scrub_${size}_dark")
            ui.seek.scrubbing = false
            ui.seek.update(1_250_000, 1_600_000, 2_820_000)

            // Paused, resumed by itself: the pill lifted over the seek row and the actions.
            ui.playing = false
            ui.pill = PlayerControlsState.Pill("Resumed at 42:10", "Start over", startOver = true, description = "Resumed at 42:10. Start over")
            ui.pillShown = true
            pump(1200)
            Screens.captureNow(activity, "player_controls_pill_up_${size}_dark")

            // The controls go: the pill comes down to its own spot (Skip intro).
            ui.shown = false
            ui.playing = true
            ui.pill = PlayerControlsState.Pill(null, "Skip intro", startOver = false, description = "Skip intro")
            pump(1200)
            Screens.captureNow(activity, "player_controls_skip_pill_${size}_dark")

            // The no-source card: the centre steps aside, Filled + Tonal from the scheme.
            ui.pillShown = false
            ui.shown = true
            ui.error = PlayerControlsState.ErrorCard(
                "No sources for S1 · E6 yet", "Choose source", {}, "Other episodes", {},
            )
            pump(1200)
            Screens.captureNow(activity, "player_controls_error_${size}_dark")

            // Locked: nothing but the way out, in Lock's spot.
            ui.error = null
            ui.shown = false
            ui.unlockShown = true
            pump(1200)
            Screens.captureNow(activity, "player_controls_locked_state_${size}_dark")
            ui.unlockShown = false
            ui.shown = true
            pump(1200)
            Screens.captureNow(activity, "player_controls_unlocked_state_${size}_dark")

            // A live channel: LIVE, previous / next channel, the heart.
            liveState(ui, widthDp)
            pump(1200)
            Screens.captureNow(activity, "player_controls_live_state_${size}_dark")
        }
    }

    // ── Panels ──

    @Test fun panelsCover() = panels("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun panelsUnfolded() = panels("unfolded")

    @Test @Config(qualifiers = Screens.SIDEWAYS)
    fun panelsSideways() = panels("sideways")

    private fun panels(size: String) {
        Screens.watchdog("player_panels_$size", 300)
        withHost { activity ->
            val ui = PlayerControlsState()
            vodState(ui, when (size) { "cover" -> 384; "sideways" -> 896; else -> 802 })
            stage(activity, ui, Recorder())
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            val slot = FrameLayout(activity)
            root.addView(slot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            // As PlayerActivity's sheet: a panel opening puts the controls away (the More sheet is
            // never drawn over the transport) and they come back when it closes.
            val sheet = PlayerSheet(slot, onOpened = { ui.shown = false }, onClosed = { ui.shown = true })
            pump(800)

            sheet.menu(
                "More",
                listOf(
                    PlayerSheet.MenuItem(PlayerIcons.quality, "Quality", "1080p"),
                    PlayerSheet.MenuItem(PlayerIcons.boost, "Boost", "Off"),
                    PlayerSheet.MenuItem(LumoraIcons.sleep, "Sleep timer", "30 min"),
                    PlayerSheet.MenuItem(LumoraIcons.info, "Stream info"),
                    PlayerSheet.MenuItem(PlayerIcons.openIn, "Open in"),
                    PlayerSheet.MenuItem(LumoraIcons.aspect, "Picture shape", "Fit"),
                ),
            ) {}
            pump(1500)
            Screens.captureWindows(activity, "player_more_${size}_dark")
            sheet.close()
            pump(800)

            val live = sheet.live("Sources", onChip = {}, onPick = { false })
            live.update(
                listOf(
                    PlayerSheet.LiveRow("a", "Breaking Bad S01E06 2160p\n12.4 GB   👤 120   Torrentio", checked = true, badges = listOf("4K", "DV", "5.1", "WEB-DL", "Instant")),
                    PlayerSheet.LiveRow("b", "Breaking Bad S01E06 1080p BluRay x265\n2.1 GB   👤 340   Torrentio", badges = listOf("1080p", "5.1", "BluRay")),
                    PlayerSheet.LiveRow("c", "Breaking.Bad.S01E06.720p\n900 MB   Comet", badges = listOf("720p", "AAC")),
                    PlayerSheet.LiveRow("d", "3 more · Re-sort", PlayerSheet.RowKind.ACTION),
                    PlayerSheet.LiveRow("e", "1 addon didn't answer", PlayerSheet.RowKind.NOTE, action = "Retry"),
                ),
                "Asking addons… (3 of 5)",
                listOf(
                    PlayerSheet.LiveChip("all", "All", on = true),
                    PlayerSheet.LiveChip("t", "Torrentio  12"),
                    PlayerSheet.LiveChip("c", "Comet  4"),
                    PlayerSheet.LiveChip("m", "MediaFusion", state = PlayerSheet.ChipState.ASKING),
                    PlayerSheet.LiveChip("o", "Orion", state = PlayerSheet.ChipState.FAILED),
                    PlayerSheet.LiveChip("j", "Jackett  0", state = PlayerSheet.ChipState.EMPTY),
                    PlayerSheet.LiveChip("q4", "4K", on = true, state = PlayerSheet.ChipState.QUALITY),
                    PlayerSheet.LiveChip("q1", "1080p", state = PlayerSheet.ChipState.QUALITY),
                ),
                search = true,
            )
            pump(1800)
            Screens.captureWindows(activity, "player_sources_${size}_dark")
            sheet.close()
            pump(800)

            // The Episodes panel: the one playing selected, its still lit (and a pressed one would be).
            LumoraGlowDebug.lit = true
            val still = "https://images.metahub.space/background/medium/tt0903747/img"
            sheet.episodes(
                "Episodes",
                (1..6).map { n ->
                    PlayerSheet.Episode(
                        title = "E$n · Episode $n", detail = if (n < 3) "Watched · 47 min" else "47 min · 12 Oct", image = still,
                        progress = if (n == 3) 0.4f else 0f, watched = n < 3, synopsis = "Walt and Jesse try again.",
                    )
                },
                checked = 2, filters = listOf("Season 1", "Season 2", "Season 3", "Season 4", "Season 5"), filter = 0, onFilter = {},
            ) {}
            pump(2500)
            Screens.captureWindows(activity, "player_episodes_${size}_dark")
            LumoraGlowDebug.lit = false
            sheet.close()
            pump(600)
        }
    }

    // ── The overlays (W2-PLAYER-OVERLAYS): cover, buffering, HUDs, audio-only, cards ──

    @Test fun overlaysCover() = overlays("cover", 384)

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun overlaysUnfolded() = overlays("unfolded", 802)

    @Test @Config(qualifiers = Screens.SIDEWAYS)
    fun overlaysSideways() = overlays("sideways", 896)

    /** Half-folded on a table: everything over the picture lives in its half (the root's padding). */
    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun overlaysTabletop() = overlays("tabletop", 802, tabletop = true)

    /** Who the film is for, as it begins: at the top right over the picture, gone while the controls are up. */
    @Test @Config(qualifiers = Screens.SIDEWAYS)
    fun ageAsItBegins() {
        Screens.watchdog("player_age", 200)
        withHost { activity ->
            val ui = PlayerControlsState()
            vodState(ui, 896)
            ui.shown = false
            val o = PlayerOverlaysState()
            stage(activity, ui, Recorder(), o)
            pump(600)
            o.age = PlayerOverlaysState.AgeUi("17+", "R", "Action · Sci-Fi")
            pump(1200)
            Screens.captureNow(activity, "player_age_sideways_dark")
        }
    }

    private fun overlays(size: String, widthDp: Int, tabletop: Boolean = false) {
        Screens.watchdog("player_overlays_$size", 400)
        withHost { activity ->
            val ui = PlayerControlsState()
            vodState(ui, widthDp)
            ui.shown = false
            ui.tabletop = tabletop
            val o = PlayerOverlaysState()
            val notice = PlayerNotice()
            val v = stage(activity, ui, Recorder(), o, notice, picture = null)
            if (tabletop) {
                // The deck's half below the hinge: the overlay keeps to the picture's half.
                val root = activity.findViewById<ViewGroup>(android.R.id.content)
                root.setPadding(0, 0, 0, root.height / 2)
            }
            pump(800)
            val backdropUrl = "https://images.metahub.space/background/medium/tt0903747/img"
            val palette = ArtPalette.fromSeed("player-test", 0xFF3E7C5A.toInt())

            // (1) The cover with its art: the still field from the cached backdrop, the backdrop at
            // 38%, the logo, the episode line, the fill a third in, a status line.
            primeCache(activity, backdropUrl)
            o.cover.title = "Breaking Bad"
            o.cover.episode = "S1 E6 · Crazy Handful of Nothin'"
            o.cover.field = CoverField(palette, backdropUrl, null)
            o.cover.backdrop = fixture("images.metahub.space_background_medium_tt0903747_img")
            o.cover.backdropInstant = true
            o.cover.logo = fixture("images.metahub.space_logo_medium_tt0096697_img")
            o.cover.progress = 0.34f
            o.cover.status = "Finding peers… 12 peers · 2.1 MB/s · 34%"
            o.cover.shown = true
            pump(2500)
            Screens.captureNow(activity, "player_overlays_cover_art_${size}_dark")
            assertFalse("taps fall through the cover", o.cover.contentHidden)

            // The controls over it: the cover's words step back (dimmed), the controls read.
            ui.shown = true
            o.controlsUp = true
            pump(1200)
            Screens.captureNow(activity, "player_overlays_cover_controls_${size}_dark")
            ui.shown = false
            o.controlsUp = false

            // Without art: the flat field of the title's colours, the name, the wave running.
            o.cover.backdrop = null
            o.cover.logo = null
            o.cover.progress = 0f
            o.cover.status = ""
            o.cover.field = CoverField(null, null, null)
            pump(1500)
            Screens.captureNow(activity, "player_overlays_cover_noart_${size}_dark")

            // Living art off: black under the name.
            o.cover.field = null
            pump(1200)
            Screens.captureNow(activity, "player_overlays_cover_livingoff_${size}_dark")
            o.cover.fadeOut = false
            o.cover.shown = false
            pump(600)

            // (2) Buffering: the contained LoadingIndicator in the centre.
            o.buffering = true
            pump(900)
            Screens.captureNow(activity, "player_overlays_buffering_${size}_dark")
            o.buffering = false

            // (3) The HUDs: brightness, volume, mute, the seek preview, the zap, the ripple, the notice.
            o.level = PlayerOverlaysState.Level(PlayerOverlaysState.LevelKind.BRIGHTNESS, 64)
            o.levelShown = true
            pump(700)
            Screens.captureNow(activity, "player_overlays_hud_brightness_${size}_dark")
            o.level = PlayerOverlaysState.Level(PlayerOverlaysState.LevelKind.VOLUME, 40)
            pump(500)
            Screens.captureNow(activity, "player_overlays_hud_volume_${size}_dark")
            o.levelShown = false
            o.indicator = PlayerOverlaysState.Indicator(PlayerOverlaysState.IndicatorKind.SEEK_FORWARD, "21:40  (+50s)")
            pump(700)
            Screens.captureNow(activity, "player_overlays_hud_seek_${size}_dark")
            o.indicator = PlayerOverlaysState.Indicator(PlayerOverlaysState.IndicatorKind.NEXT, "Next channel")
            pump(500)
            Screens.captureNow(activity, "player_overlays_hud_zap_${size}_dark")
            o.indicator = null
            val w = v.width.toFloat()
            val h = v.height.toFloat()
            o.ripple(true, "+20s", w * 0.8f, h * 0.45f)
            pump(250)
            Screens.captureNow(activity, "player_overlays_ripple_${size}_dark")
            pump(1500)
            assertTrue("the ripple goes by itself", o.ripple == null)
            notice.show("Reconnecting…", busy = true)
            pump(700)
            Screens.captureNow(activity, "player_overlays_notice_${size}_dark")
            notice.hide()

            // (4) Audio only: the art with Lumora's glow, the name, the equaliser.
            o.audio = PlayerOverlaysState.AudioOnly("Radio 1", "https://images.metahub.space/logo/medium/tt0096697/img")
            o.audioPlaying = true
            pump(1500)
            Screens.captureNow(activity, "player_overlays_audio_${size}_dark")
            o.audio = null

            // (8) The last lines said, paused with the controls up.
            ui.shown = true
            ui.playing = false
            o.controlsUp = true
            pump(900)
            o.saidBottomPx = ui.bottomAreaPx + (10 * activity.resources.displayMetrics.density).toInt()
            o.said = listOf(
                PlayerOverlaysState.SaidLine("You know the business and I know the chemistry.", 1_200_000, 1_250_000),
                PlayerOverlaysState.SaidLine("I'm thinking maybe you and I could partner up.", 1_220_000, 1_250_000),
                PlayerOverlaysState.SaidLine("Say my name.", 1_240_000, 1_250_000),
            )
            pump(1200)
            Screens.captureNow(activity, "player_overlays_said_${size}_dark")
            assertTrue("the said card measured itself", o.saidHeightPx > 0)
            o.said = emptyList()
            ui.shown = false
            o.controlsUp = false

            // (5) The recap: the words, the last lines, Replay, the reading bar running.
            val recap = RecapUi("You stopped 9 days ago at 1:12:40", "Breaking Bad", replay = true)
            recap.synopsis = "Walt and Jesse look for a new way to sell their product, while Hank closes in on a meth dealer."
            recap.lines = listOf("We're done when I say we're done.", "Tread lightly.")
            recap.timer = TimerBar(0.3f, 60_000)
            o.recap = recap
            pump(1500)
            Screens.captureNow(activity, "player_overlays_recap_${size}_dark")
            o.recap = null
            pump(600)

            // (6) "Still watching?": Stop, Continue (the halo), the minute's bar.
            val sw = StillWatchingUi("Still watching Breaking Bad?", "Next: S1 · E7 · A No-Rough-Stuff-Type Deal")
            sw.timer = TimerBar(0f, 60_000)
            o.stillWatching = sw
            pump(1500)
            Screens.captureNow(activity, "player_overlays_still_watching_${size}_dark")
            o.stillWatching = null
            pump(600)

            // (7) That's all for tonight.
            o.tonight = TonightUi(2, pinSet = true)
            pump(1200)
            Screens.captureNow(activity, "player_overlays_tonight_${size}_dark")
            o.tonight = null
            pump(400)
        }
    }

    /** Tonight's limit's PIN: the kit's fold-safe PinDialog over the real player (no SESL dialog). */
    @Test fun tonightPinCover() {
        Screens.watchdog("player_tonight_pin", 300)
        Screens.seedStremioProfile()
        val ctx = Screens.app()
        com.fahadali.lumora.data.ParentalPin(ctx).set("1234")
        try {
            val links = listOf(M3uEntry("Test", "https://example.com/video.mp4"))
            ActivityScenario.launch<PlayerActivity>(PlayerActivity.linksIntent(ctx, links)).use { s ->
                s.onActivity { shown = it }
                pump(1500)
                s.onActivity {
                    overlaysOf(it).tonight = TonightUi(2, pinSet = true)
                    call(it, "tonightWatch")
                }
                pump(1500)
                s.onActivity {
                    val pin = it.supportFragmentManager.findFragmentByTag(com.fahadali.lumora.ui.settings.PinDialog.TAG)
                    assertTrue("the PIN is the kit's dialog", pin is com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment)
                    Screens.captureWindows(it, "player_overlays_tonight_pin_cover_dark")
                }
            }
        } finally {
            com.fahadali.lumora.data.ParentalPin(ctx).clear()
        }
    }

    /** Sleep › At a time…: the kit's time picker, kept across a recreate (a fold), arming Bedtime. */
    @Test fun sleepPickerCover() = sleepPicker("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun sleepPickerUnfolded() = sleepPicker("unfolded")

    @Test @Config(qualifiers = Screens.SIDEWAYS)
    fun sleepPickerSideways() = sleepPicker("sideways")

    private fun sleepPicker(size: String) {
        Screens.watchdog("player_sleep_picker_$size", 300)
        Screens.seedStremioProfile()
        val ctx = Screens.app()
        val links = listOf(M3uEntry("Test", "https://example.com/video.mp4"))
        val intent = PlayerActivity.linksIntent(ctx, links)
        // A fold done by hand (state saved, the activity gone, a new one from that state):
        // ActivityScenario.recreate under Robolectric 4.17 finds no view root for the new window
        // (an NPE in ActivityController.windowFocusChanged), see DiscoverScreenTest.recreate.
        var controller = org.robolectric.Robolectric.buildActivity(PlayerActivity::class.java, intent).setup()
        try {
            val first = controller.get()
            shown = first
            pump(1500)
            call(first, "pickBedtime")
            pump(1500)
            assertNotNull("the picker is up", picker(first))
            Screens.captureWindows(first, "player_sleep_picker_${size}_dark")

            // A fold: the activity is made again, the picker with it.
            val state = android.os.Bundle()
            controller.saveInstanceState(state)
            controller.pause().stop().destroy()
            runCatching { first.windowManager.removeViewImmediate(first.window.decorView) }
            shown = null
            Screens.settle(300)
            controller = org.robolectric.Robolectric.buildActivity(PlayerActivity::class.java, intent).setup(state)
            val second = controller.get()
            shown = second
            pump(1500)
            val p = picker(second)
            assertNotNull("the picker survived the recreate", p)
            Screens.captureWindows(second, "player_sleep_picker_recreated_${size}_dark")
            p!!.answer(com.fahadali.lumora.ui.m3e.components.TimePickerDialogFragment.ACTION_SAVE, 23, 30)
            pump(600)
            val bedtime = PlayerActivity::class.java.getDeclaredField("bedtime").apply { isAccessible = true }.get(second)
                as com.fahadali.lumora.player.BedtimeController
            assertEquals("armed for 23:30", com.fahadali.lumora.player.BedtimeController.Mode.At(23, 30), bedtime.mode)
        } finally {
            shown = null
            runCatching { controller.pause().stop().destroy() }
            Screens.settle(300)
        }
    }

    private fun picker(a: PlayerActivity) =
        a.supportFragmentManager.findFragmentByTag("player_sleep_at_picker") as? com.fahadali.lumora.ui.m3e.components.TimePickerDialogFragment

    private fun overlaysOf(activity: PlayerActivity): PlayerOverlaysState =
        PlayerActivity::class.java.getDeclaredField("overlays").apply { isAccessible = true }.get(activity) as PlayerOverlaysState

    /** [url] into Coil's caches (the field only reads what's cached). */
    private fun primeCache(activity: AppCompatActivity, url: String) {
        kotlinx.coroutines.runBlocking {
            coil3.SingletonImageLoader.get(activity).execute(coil3.request.ImageRequest.Builder(activity).data(url).build())
        }
    }

    private fun fixture(name: String): ImageBitmap? {
        val dir = System.getProperty("screens.fixtures") ?: return null
        val f = File(dir, "http/$name").takeIf { it.isFile } ?: return null
        return android.graphics.BitmapFactory.decodeFile(f.path)?.asImageBitmap()
    }

    /** The overlays' own controls, unanswered (the renders only look). */
    private object NoOverlays : PlayerOverlaysListener {
        override fun onSaidLine(line: PlayerOverlaysState.SaidLine) = Unit
        override fun onRecapPlay() = Unit
        override fun onRecapReplay() = Unit
        override fun onStillWatchingContinue() = Unit
        override fun onStillWatchingStop() = Unit
        override fun onTonightClose() = Unit
        override fun onTonightWatch() = Unit
    }

    // ── The tabletop deck ──

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun tabletopUnfolded() {
        Screens.watchdog("player_tabletop", 300)
        val pid = Screens.seedStremioProfile()
        val ctx = Screens.app()
        ActivityScenario.launch<PlayerActivity>(episodes(ctx, pid)).use { s ->
            s.onActivity { shown = it }
            pump(2000)
            // Half-folded with the hinge across the middle (WindowInfoTracker's tabletop).
            s.onActivity {
                val root = it.window.decorView.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                val at = IntArray(2).also { a -> root.getLocationInWindow(a) }
                val mid = at[1] + root.height / 2
                PlayerActivity::class.java.getDeclaredField("tabletopFold").apply { isAccessible = true }
                    .set(it, android.graphics.Rect(0, mid, root.width, mid))
                call(it, "applyTabletop")
            }
            pump(1500)
            s.onActivity { key(it, KeyEvent.KEYCODE_DPAD_CENTER) }
            pump(1500)
            s.onActivity {
                val root = it.window.decorView.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                assertTrue("the picture takes the top half: ${root.paddingBottom}", root.paddingBottom > root.height / 4)
                Screens.captureNow(it, "player_tabletop_unfolded_dark")
            }
        }
    }

    // ── Keys ──

    @Test fun dpadCover() {
        Screens.watchdog("player_controls_dpad", 300)
        // Keys in use: the window starts out of touch mode (clickables take focus).
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        try {
            withHost { activity ->
                val ui = PlayerControlsState()
                vodState(ui, 384)
                val rec = Recorder()
                stage(activity, ui, rec)
                pump(1500)
                ui.focusPlay()
                pump(400)
                key(activity, KeyEvent.KEYCODE_DPAD_CENTER)
                pump(300)
                assertEquals("Enter on play / pause", 1, rec.playPause)

                // Down to the bar, Right: it seeks at once by the step (no lift for a key).
                key(activity, KeyEvent.KEYCODE_DPAD_DOWN)
                pump(300)
                key(activity, KeyEvent.KEYCODE_DPAD_RIGHT)
                pump(300)
                Screens.captureNow(activity, "player_controls_dpad_bar_cover_dark")
                assertEquals("one key seek: ${rec.seeks}", 1, rec.seeks.size)
                // The bar keeps its spot as a fraction of the length: within a second of the step.
                assertTrue("forward by the step: ${rec.seeks}", kotlin.math.abs(rec.seeks.single() - 1_260_000L) < 1_000L)
                key(activity, KeyEvent.KEYCODE_DPAD_LEFT)
                pump(300)
                assertTrue("back by the step: ${rec.seeks}", rec.seeks.size == 2 && kotlin.math.abs(rec.seeks.last() - 1_250_000L) < 1_000L)

                // Down into the actions; Enter runs one, Right then Enter another.
                key(activity, KeyEvent.KEYCODE_DPAD_DOWN)
                pump(300)
                Screens.captureNow(activity, "player_controls_dpad_action_cover_dark")
                key(activity, KeyEvent.KEYCODE_DPAD_CENTER)
                pump(300)
                assertEquals("an action ran: ${rec.actions}", 1, rec.actions.size)
                // Along the row (back from More, the row's end; on from anything else).
                key(activity, if (rec.actions[0] == PlayerControlsState.MORE_KEY) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
                pump(300)
                key(activity, KeyEvent.KEYCODE_DPAD_CENTER)
                pump(300)
                assertEquals(2, rec.actions.size)
                assertTrue("focus moved along the row: ${rec.actions}", rec.actions[0] != rec.actions[1])
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        }
    }

    // ── Helpers ──

    /** The activity on screen, drawn by [pump]. */
    private var shown: android.app.Activity? = null

    /**
     * Lets [ms] pass as the phone would: the window is drawn every few frames. Robolectric draws
     * nothing by itself, and Compose lays out (and subcomposes the action row) when it's drawn.
     */
    private fun pump(ms: Long) {
        var left = ms
        while (left > 0) {
            shown?.window?.decorView?.takeIf { it.width > 0 && it.height > 0 }?.let { d ->
                val b = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
                d.draw(android.graphics.Canvas(b))
                b.recycle()
            }
            val step = minOf(left, 64L)
            Screens.settle(step)
            left -= step
        }
    }

    /** A season's three episodes as plain links (a queue of a show, no cover: films and episodes' controls). */
    private fun episodes(ctx: android.content.Context, pid: Long): Intent = PlayerActivity.queueIntent(
        ctx, pid,
        (1..3).map { n ->
            PlayerActivity.QueueItem(
                "$n. Episode $n", "Breaking Bad · Season 1", "https://example.com/series/u/p/10$n.mp4",
                "https://images.metahub.space/background/medium/tt0903747/img", null,
            )
        },
        1,
    )

    private fun key(activity: android.app.Activity, code: Int) {
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun call(activity: PlayerActivity, name: String) {
        PlayerActivity::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity)
    }

    private fun controls(activity: PlayerActivity): PlayerControlsState =
        PlayerActivity::class.java.getDeclaredField("controlsUi").apply { isAccessible = true }.get(activity) as PlayerControlsState

    /** A film with a timeline: 20:50 of 47:00, buffered to 26:40, intro and credits marked; its actions at [widthDp]. */
    private fun vodState(ui: PlayerControlsState, widthDp: Int) {
        ui.shown = true
        ui.title = "Breaking Bad"
        ui.subtitle = "S1 E6 · Crazy Handful of Nothin'"
        ui.endsAt = "Ends at 22:41"
        ui.badges = "4K · DV · 5.1 · Torrentio"
        ui.badgesDescription = "Playing 4K, DV, 5.1, Torrentio"
        ui.live = false
        ui.centreSeeks = true
        ui.stepSeconds = 10
        ui.stepMs = 10_000L
        ui.sidesShown = true
        ui.sidesEnabled = true
        ui.playing = true
        ui.seek.update(1_250_000, 1_600_000, 2_820_000)
        ui.seek.setMarks(listOf(0.02f, 0.05f, 0.93f))
        ui.position = "20:50"
        ui.duration = "47:00"
        val labels = mapOf(
            PlayerActions.Id.NEXT to (LumoraIcons.next to listOf("Next episode", "Next")),
            PlayerActions.Id.EPISODES to (PlayerIcons.episodes to listOf("Episodes")),
            PlayerActions.Id.SUBTITLES to (LumoraIcons.subtitles to listOf("Subtitles · EN", "EN")),
            PlayerActions.Id.AUDIO to (LumoraIcons.audio to listOf("Audio · EN 5.1", "EN 5.1")),
            PlayerActions.Id.SOURCES to (PlayerIcons.sources to listOf("Sources")),
            PlayerActions.Id.SPEED to (LumoraIcons.speed to listOf("Speed")),
            PlayerActions.Id.QUALITY to (PlayerIcons.quality to listOf("Quality")),
            PlayerActions.Id.BOOST to (PlayerIcons.boost to listOf("Boost")),
            PlayerActions.Id.SLEEP to (LumoraIcons.sleep to listOf("Sleep timer")),
            PlayerActions.Id.ASPECT to (LumoraIcons.aspect to listOf("Picture shape")),
        )
        ui.actions = slots(labels, widthDp)
    }

    /** A live channel: LIVE, its now and next, the heart, previous / next channel; its actions at [widthDp]. */
    private fun liveState(ui: PlayerControlsState, widthDp: Int) {
        ui.title = "BBC One HD"
        ui.subtitle = "Now: News at One  ·  Next: Doctors"
        ui.endsAt = null
        ui.badges = null
        ui.favoriteShown = true
        ui.favorite = true
        ui.live = true
        ui.centreSeeks = false
        ui.sidesEnabled = true
        ui.seek.update(0, 0, 0)
        val labels = mapOf(
            PlayerActions.Id.CHANNELS to (PlayerIcons.channels to listOf("Channels")),
            PlayerActions.Id.SUBTITLES to (LumoraIcons.subtitles to listOf("Subtitles")),
            PlayerActions.Id.AUDIO to (LumoraIcons.audio to listOf("Audio")),
            PlayerActions.Id.GUIDE to (LumoraIcons.guide to listOf("Guide")),
            PlayerActions.Id.FROM_START to (PlayerIcons.fromStart to listOf("From start")),
            PlayerActions.Id.LAST_CHANNEL to (PlayerIcons.lastChannel to listOf("Last channel")),
            PlayerActions.Id.STREAM_INFO to (LumoraIcons.info to listOf("Stream info")),
        )
        ui.actions = slots(labels, widthDp)
    }

    private fun slots(labels: Map<PlayerActions.Id, Pair<androidx.compose.ui.graphics.vector.ImageVector, List<String>>>, widthDp: Int) =
        PlayerActions.slots(PlayerActions.split(labels.keys.toList(), widthDp)).map { slot ->
            when (slot) {
                is PlayerActions.Slot.Action -> {
                    val (icon, l) = labels.getValue(slot.id)
                    PlayerControlsState.ActionSlot(slot.id, icon, l, l.first()) {}
                }
                PlayerActions.Slot.More -> PlayerControlsState.ActionSlot(null, LumoraIcons.more, listOf("More"), "More options") {}
            }
        }

    /** The overlay over a still of a title (as the picture would be), in the title's colours. */
    private fun stage(
        activity: AppCompatActivity,
        ui: PlayerControlsState,
        listener: PlayerControlsListener,
        overlays: PlayerOverlaysState? = null,
        notice: PlayerNotice? = null,
        picture: ImageBitmap? = still(),
    ): ComposeView {
        LumenHost.of(activity).show(ArtPalette.fromSeed("player-test", 0xFF3E7C5A.toInt()), this, animate = false, priority = 100)
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val v = ComposeView(activity).apply {
            setContent {
                LumoraTheme(dark = true) {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        if (picture != null) Image(picture, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        // The player's one composition (setPlayerControls): under, controls, over.
                        if (overlays != null) PlayerUnderlay(overlays, busyNotice = notice != null && notice.shown && notice.busy && notice.text != null)
                        PlayerControls(ui, listener, notice = notice)
                        if (overlays != null) PlayerOverlay(overlays, NoOverlays)
                    }
                }
            }
        }
        root.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return v
    }

    private fun still(): ImageBitmap? {
        val dir = System.getProperty("screens.fixtures") ?: return null
        val f = File(dir, "http/images.metahub.space_background_medium_tt0903747_img").takeIf { it.isFile } ?: return null
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
        return android.graphics.BitmapFactory.decodeFile(f.path, opts)?.asImageBitmap()
    }

    private fun withHost(block: (AppCompatActivity) -> Unit) {
        Screens.seedStremioProfile()
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java)
            .putExtra("page", SettingsActivity.Page.MAIN.name)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            pump(1500)
            var activity: AppCompatActivity? = null
            scenario.onActivity { activity = it }
            assertNotNull(activity)
            shown = activity
            block(activity!!)
        }
    }

    /** What the overlay asked for. */
    private class Recorder : PlayerControlsListener {
        var playPause = 0
        val seeks = ArrayList<Long>()
        val actions = ArrayList<String>()
        override fun onBack() = Unit
        override fun onPlayPause() { playPause++ }
        override fun onSide(forward: Boolean, xInWindow: Float, yInWindow: Float) = Unit
        override fun onSeek(ms: Long) { seeks += ms }
        override fun onScrub(ms: Long) = Unit
        override fun onTimeToggle() = Unit
        override fun onCast() = Unit
        override fun onFavorite() = Unit
        override fun onLock() = Unit
        override fun onUnlock() = Unit
        override fun onAction(slot: PlayerControlsState.ActionSlot) { actions += slot.key }
        override fun onPill() = Unit
    }
}
