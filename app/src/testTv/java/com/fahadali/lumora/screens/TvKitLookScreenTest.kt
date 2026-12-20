@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.screens

import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fahadali.lumora.R
import com.fahadali.lumora.tv.kit.ImdbTag
import com.fahadali.lumora.tv.kit.TvButtonGroup
import com.fahadali.lumora.tv.kit.TvFilterChip
import com.fahadali.lumora.tv.kit.TvGroupButton
import com.fahadali.lumora.tv.kit.TvIconButton
import com.fahadali.lumora.tv.kit.TvLoading
import com.fahadali.lumora.tv.kit.TvLumoraLightTheme
import com.fahadali.lumora.tv.kit.TvLumoraTitleTheme
import com.fahadali.lumora.tv.kit.TvPlayButton
import com.fahadali.lumora.tv.kit.TvProgressLine
import com.fahadali.lumora.tv.kit.TvTag
import com.fahadali.lumora.tv.kit.TvTagKind
import com.fahadali.lumora.tv.kit.TvTagTone
import com.fahadali.lumora.tv.kit.TvTextButton
import com.fahadali.lumora.tv.kit.TvTonalButton
import com.fahadali.lumora.tv.kit.TvType
import com.fahadali.lumora.tv.kit.tvCardFocus
import com.fahadali.lumora.tv.kit.tvRowFocus
import com.fahadali.lumora.ui.common.FocusRing
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDebug
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

/**
 * The TV kit's looks (TV wave 1, W1-LOOK) on a 1080p TV: every button, chip, tag and progress at
 * rest, focused and pressed (focus = lift + Lumora glow, never a white outline or a white fill), in
 * three schemes: Lumora light (what the browse pages wear: no title colour, the amber seed), a warm
 * title and a cold title (the title page and the player: TvLumoraTitleTheme). Plus the same sheets
 * with every glow lit (LumoraGlowDebug.lit).
 *
 * One element of each sheet has real focus (a FocusRequester after the first layout, a remote's
 * input: leanback on, out of touch mode); the other focused / pressed ones get their source's
 * FocusInteraction (and PressInteraction) as a focused clickable would emit them. Hosted privately
 * (a wave-1 render: TvScreens lands in the same wave). Pictures: build/screens/tv_kit_look_*.png.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = TvKitLookScreenTest.TV)
class TvKitLookScreenTest {

    companion object {
        /** A 1080p TV: 1920 x 1080 px at xhdpi. */
        const val TV = "w960dp-h540dp-land-television-night-xhdpi"

        /** One state column's width (960dp less the page's 40dp sides, in three). */
        private val COL = 293.dp
    }

    /** The three schemes. */
    private enum class Look(val label: String, val seed: Int?) {
        NEUTRAL("Lumora light", null),
        WARM("Warm title", 0xFFD9822B.toInt()),
        COLD("Cold title", 0xFF2E7D8C.toInt()),
    }

    private enum class State(val label: String) { REST("At rest"), FOCUSED("Focused"), PRESSED("Pressed") }

    /** Every element's interaction source, by (state, element): the test lights them after the first layout. */
    private class Sources {
        val all = LinkedHashMap<Pair<State, String>, MutableInteractionSource>()
        operator fun get(state: State, key: String): MutableInteractionSource = all.getOrPut(state to key) { MutableInteractionSource() }

        fun light() {
            for ((k, s) in all) {
                when (k.first) {
                    State.REST -> Unit
                    State.FOCUSED -> s.tryEmit(FocusInteraction.Focus())
                    State.PRESSED -> {
                        s.tryEmit(FocusInteraction.Focus())
                        s.tryEmit(PressInteraction.Press(Offset(24f, 24f)))
                    }
                }
            }
        }
    }

    @Before fun remote() {
        Screens.unstickCompose()
        val pm = shadowOf(Screens.app().packageManager)
        pm.setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        @Suppress("DEPRECATION")
        pm.setSystemFeature(PackageManager.FEATURE_TELEVISION, true)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    // ── The sheets ──

    @Composable
    private fun Themed(look: Look, content: @Composable () -> Unit) {
        val seed = look.seed
        if (seed == null) {
            TvLumoraLightTheme(content)
        } else {
            TvLumoraTitleTheme(ArtPalette.fromSeed("tvkit:${look.name}", seed, ArtPalette.Source.BACKDROP), content)
        }
    }

    @Composable
    private fun Sheet(title: String, content: @Composable ColumnScope.() -> Unit) {
        val cs = MaterialTheme.colorScheme
        Column(
            Modifier
                .fillMaxSize()
                .background(cs.surface)
                .padding(horizontal = 40.dp, vertical = 28.dp),
        ) {
            Text(title, style = TvType.pageTitle, color = cs.onSurface)
            Spacer(Modifier.height(14.dp))
            content()
        }
    }

    @Composable
    private fun StateHeaders() {
        Row {
            for (s in State.entries) {
                Text(s.label, Modifier.width(COL), style = TvType.rowHeader, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(18.dp))
    }

    @Composable
    private fun StateRow(gapAfter: Boolean = true, cell: @Composable (State) -> Unit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            for (s in State.entries) {
                Box(Modifier.width(COL), contentAlignment = Alignment.CenterStart) { cell(s) }
            }
        }
        if (gapAfter) Spacer(Modifier.height(26.dp))
    }

    /** Buttons: Play, tonal, text, icon (tonal / filled), a selected chip, a connected group. */
    @Composable
    private fun Buttons(look: Look, src: Sources, focus: FocusRequester, focused: (Boolean) -> Unit) {
        Themed(look) {
            Sheet("Buttons · ${look.label}") {
                StateHeaders()
                StateRow { s ->
                    TvPlayButton(
                        "Play",
                        onClick = {},
                        modifier = if (s == State.FOCUSED) Modifier.focusRequester(focus).onFocusChanged { focused(it.isFocused) } else Modifier,
                        interactionSource = src[s, "play"],
                    )
                }
                StateRow { s ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        TvTonalButton("My List", onClick = {}, icon = LumoraIcons.add, interactionSource = src[s, "tonal"])
                        TvTextButton("Cancel", onClick = {}, interactionSource = src[s, "text"])
                    }
                }
                StateRow { s ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        TvIconButton(LumoraIcons.subtitles, "Subtitles", onClick = {}, interactionSource = src[s, "icon"])
                        TvIconButton(LumoraIcons.pause, "Pause", onClick = {}, filled = true, interactionSource = src[s, "iconFilled"])
                        TvFilterChip(selected = true, onClick = {}, label = "Season 1", interactionSource = src[s, "chipOn"])
                    }
                }
                // A connected group: Start over at rest, My List focused, Trailer pressed.
                Text("Connected group", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                TvButtonGroup(
                    buttons = listOf(
                        TvGroupButton("start", "Start over", LumoraIcons.Menu.startOver, interactionSource = src[State.REST, "group"]),
                        TvGroupButton("list", "My List", LumoraIcons.myList, interactionSource = src[State.FOCUSED, "group"]),
                        TvGroupButton("trailer", "Trailer", LumoraIcons.play, interactionSource = src[State.PRESSED, "group"]),
                        TvGroupButton("watched", "Mark watched", LumoraIcons.check),
                    ),
                    onClick = {},
                )
            }
        }
    }

    /** Chips, a poster card and a row (focus looks), then tags, progress and loading (no focus of their own). */
    @Composable
    private fun Surfaces(look: Look, src: Sources, focus: FocusRequester, focused: (Boolean) -> Unit) {
        Themed(look) {
            val cs = MaterialTheme.colorScheme
            val art = Color(look.seed ?: 0xFFB0782F.toInt())
            Sheet("Chips, cards, tags · ${look.label}") {
                StateHeaders()
                StateRow { s ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        TvFilterChip(selected = false, onClick = {}, label = "Season 2", interactionSource = src[s, "chip"])
                        TvFilterChip(selected = false, onClick = {}, label = "Sort", dropDown = true, interactionSource = src[s, "chipDrop"])
                    }
                }
                StateRow { s ->
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        val poster = src[s, "poster"]
                        val shape = RoundedCornerShape(12.dp)
                        Box(
                            Modifier
                                .size(84.dp, 126.dp)
                                .tvCardFocus(shape, poster)
                                .then(if (s == State.FOCUSED) Modifier.focusRequester(focus).onFocusChanged { focused(it.isFocused) } else Modifier)
                                .focusable(interactionSource = poster)
                                .background(Brush.verticalGradient(listOf(art, Color(0xFF101012)))),
                            contentAlignment = Alignment.BottomStart,
                        ) {
                            Text(
                                "DUNE",
                                Modifier.padding(8.dp),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                        val row = src[s, "row"]
                        Row(
                            Modifier
                                .width(172.dp)
                                .height(56.dp)
                                .tvRowFocus(RoundedCornerShape(16.dp), row, rest = cs.surfaceContainer)
                                .focusable(interactionSource = row)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(LumoraIcons.subtitles, null, Modifier.size(22.dp), tint = cs.onSurfaceVariant)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Subtitles", style = MaterialTheme.typography.titleSmall, color = cs.onSurface, maxLines = 1)
                                Text("English", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1)
                            }
                        }
                    }
                }
                // Tags: no focus of their own.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvTag("16+")
                    TvTag("4K")
                    TvTag("HDR")
                    TvTag("5.1")
                    TvTag(TvTagKind.PLAYING)
                    TvTag(TvTagKind.BEST)
                    TvTag(TvTagKind.LAST_USED)
                    TvTag(TvTagKind.P2P)
                    TvTag(TvTagKind.UPCOMING)
                    TvTag("HD", tone = TvTagTone.PRIMARY)
                    ImdbTag("8.7")
                }
                Spacer(Modifier.height(22.dp))
                // Progress (page, over art), loading, and the countdown Play now.
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvProgressLine({ 0.35f }, Modifier.width(220.dp))
                    Box(
                        Modifier
                            .size(200.dp, 40.dp)
                            .background(Brush.horizontalGradient(listOf(art, Color(0xFF202024))), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        TvProgressLine({ 0.6f }, Modifier.width(184.dp).padding(bottom = 8.dp), color = Color(0xFFFFFFFF).copy(alpha = 0.95f), onArt = true)
                    }
                    TvLoading(loading = true)
                    TvPlayButton("Play now", onClick = {}, restGlow = false, fill = { 0.45f }, interactionSource = src[State.REST, "countdown"])
                }
            }
        }
    }

    // ── Running ──

    private fun render(name: String, lit: Boolean = false, sheet: @Composable (Sources, FocusRequester, (Boolean) -> Unit) -> Unit) {
        Screens.watchdog(name)
        val app = Screens.app()
        shadowOf(app.packageManager).addOrUpdateActivity(
            ActivityInfo().apply {
                this.name = TvKitLookHostActivity::class.java.name
                packageName = app.packageName
                theme = R.style.Theme_Lumora_Tv
                screenOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            },
        )
        val sources = Sources()
        val focus = FocusRequester()
        var hasFocus = false
        TvKitLookHostActivity.pending = { sheet(sources, focus) { hasFocus = it } }
        ShadowChoreographer.setPaused(false)
        val controller = try {
            Robolectric.buildActivity(TvKitLookHostActivity::class.java).setup()
        } finally {
            TvKitLookHostActivity.pending = null
        }
        try {
            Screens.settleCompose(1200)
            // After the first layout: the real focus, then the other states through their sources.
            focus.requestFocus()
            Screens.settleCompose(300)
            sources.light()
            if (lit) LumoraGlowDebug.lit = true
            Screens.settleCompose(900)
            assertTrue("$name: the focused element has real focus", hasFocus)
            Screens.captureNow(controller.get(), name)
        } finally {
            LumoraGlowDebug.lit = false
            runCatching { controller.pause().stop().destroy() }
            Screens.settle(400)
        }
    }

    @Test fun buttonsNeutral() = render("tv_kit_look_buttons_neutral") { s, f, h -> Buttons(Look.NEUTRAL, s, f, h) }

    @Test fun buttonsWarm() = render("tv_kit_look_buttons_warm") { s, f, h -> Buttons(Look.WARM, s, f, h) }

    @Test fun buttonsCold() = render("tv_kit_look_buttons_cold") { s, f, h -> Buttons(Look.COLD, s, f, h) }

    @Test fun surfacesNeutral() = render("tv_kit_look_surfaces_neutral") { s, f, h -> Surfaces(Look.NEUTRAL, s, f, h) }

    @Test fun surfacesWarm() = render("tv_kit_look_surfaces_warm") { s, f, h -> Surfaces(Look.WARM, s, f, h) }

    @Test fun surfacesCold() = render("tv_kit_look_surfaces_cold") { s, f, h -> Surfaces(Look.COLD, s, f, h) }

    @Test fun buttonsLit() = render("tv_kit_look_buttons_lit", lit = true) { s, f, h -> Buttons(Look.NEUTRAL, s, f, h) }

    @Test fun surfacesLit() = render("tv_kit_look_surfaces_lit", lit = true) { s, f, h -> Surfaces(Look.COLD, s, f, h) }
}

/** The kit gallery's host: a TV-themed AppCompatActivity that draws its own focus. */
class TvKitLookHostActivity : AppCompatActivity(), FocusRing.Exempt {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Lumora_Tv)
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(null)
        val content = pending ?: {}
        setContent { content() }
    }

    internal companion object {
        var pending: (@Composable () -> Unit)? = null
    }
}
