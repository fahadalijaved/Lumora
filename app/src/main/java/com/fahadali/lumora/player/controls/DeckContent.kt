@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.player.controls

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.Transcript
import com.fahadali.lumora.ui.m3e.components.LumoraChipDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraSeekSlider
import com.fahadali.lumora.ui.m3e.components.LumoraSeekState
import com.fahadali.lumora.ui.m3e.components.lumoraGlow

/**
 * What the tabletop deck's films-and-episodes half shows (TabletopDeck writes it): transport, the
 * scrubber, the actions, the episodes, "What was that?" and the last lines said.
 */
@Stable
class DeckState {
    /** One labelled action ("Audio", "Subtitles", "Speed", "Sources", "Sleep timer"). */
    class Action(val icon: ImageVector, val label: String, val hold: (() -> Unit)? = null, val run: () -> Unit)

    /** "10 s" on the skip buttons; null: nothing to seek in (no skips, no scrubber, no "What was that?"). */
    var seekLabel by mutableStateOf<String?>(null)
    var stepMs by mutableLongStateOf(10_000L)
    var playing by mutableStateOf(true)
    val seek = LumoraSeekState()
    var start by mutableStateOf("--:--")
    var end by mutableStateOf("--:--")
    var actions by mutableStateOf<List<Action>>(emptyList())
    var episodes by mutableStateOf<List<String>>(emptyList())
    var current by mutableIntStateOf(0)
    var catchingUp by mutableStateOf(false)
    var lines by mutableStateOf<List<Transcript.Line>>(emptyList())

    var onSeekSide: (Boolean) -> Unit = {}
    var onPlayPause: () -> Unit = {}
    var onEpisode: (Int) -> Unit = {}
    var onLine: (Transcript.Line) -> Unit = {}
    var onScrub: (Long) -> Unit = {}
    var onWhatWasThat: () -> Unit = {}
}

/**
 * The tabletop deck's films-and-episodes half in M3E: the SAME transport as the controls (the step
 * written on the skips, play / pause morphing on what was asked for), the kit's seek bar (keys seek
 * at once, a drag on its lift, inert until there is a timeline), the actions and the last lines as
 * the controls' labelled buttons ([LabelledAction]), the episodes as the kit's filter chips (the
 * one playing selected), the last lines as tonal containers, all in the title's dark scheme, centred on one
 * axis. Scrolls when the half is short.
 */
@Composable
fun DeckContent(s: DeckState) {
    val cs = MaterialTheme.colorScheme
    // Lumora light: the scheme's primary washes down from the hinge over the deck's own gradient
    // (deep colour to black, TabletopDeck), so the deck reads as the same title as the picture.
    // TabletopDeck wraps this in LumoraLightTheme like the controls over the picture: with no
    // title palette (no art yet, Living art off) the primary is Lumora's amber fallback, the same
    // one the top bar, "Reconnecting…" and the locked state use, so the two halves never show two
    // colour families (round 4 critics: a graphite deck under an amber notice). One static brush,
    // redrawn only when the colour changes.
    val wash = remember(cs.primary) {
        Brush.verticalGradient(0f to cs.primary.copy(alpha = DECK_WASH), 0.7f to Color.Transparent)
    }
    // One centred composition (DESIGN: a designed deck, not a dump of chips): every row centred on
    // the deck's axis, the whole group centred in the half when it's taller than they are (it
    // scrolls when the half is short).
    BoxWithConstraints(Modifier.fillMaxSize().background(wash)) {
        val half = maxHeight
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = half)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Transport(s)
            if (s.seekLabel != null) Scrubber(s)
            if (s.actions.isNotEmpty()) Actions(s)
            if (s.episodes.size > 1) Episodes(s)
            if (s.seekLabel != null) WhatWasThat(s)
            Lines(s)
        }
    }
}

@Composable
private fun Transport(s: DeckState) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val seeks = s.seekLabel != null
    val step = (s.stepMs / 1000L).toInt()
    // Off and dimmed until the length is known, as the controls' side buttons (sidesEnabled) and
    // the scrubber beside them: an inert bar next to live skips showed two states at once.
    val timeline = s.seek.hasTimeline
    com.fahadali.lumora.ui.m3e.components.FilmDirection {
        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (seeks) SkipButton(forward = false, step = step, enabled = timeline) { s.onSeekSide(false) }
            Spacer(Modifier.width(28.dp))
            val playing = s.playing
            val description = stringResource(if (playing) R.string.m3p_pause else R.string.m3p_play)
            val press = remember { MutableInteractionSource() }
            // The same play / pause as the controls (the filled primary at full weight in every scheme,
            // the toggle's morph), with Lumora's main-action halo at rest in the title's glow. The halo
            // wears the button's own shape as it morphs ([PlayMorph]): a fixed rounded square round the
            // circle left a dark notched ring between the disc and its light.
            val morph = rememberPlayMorph(playing, press, DECK_PLAY)
            FilledIconToggleButton(
                checked = playing,
                onCheckedChange = { s.onPlayPause() },
                shapes = morph.shapes,
                interactionSource = press,
                colors = IconButtonDefaults.filledIconToggleButtonColors(
                    containerColor = cs.primary,
                    contentColor = cs.onPrimary,
                    checkedContainerColor = cs.primary,
                    checkedContentColor = cs.onPrimary,
                ),
                modifier = Modifier
                    .lumoraGlow(morph.glow, press, rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false)
                    .size(DECK_PLAY)
                    .clearAndSetSemantics {
                        contentDescription = description
                        role = Role.Button
                        onClick { s.onPlayPause(); true }
                    },
            ) {
                AnimatedContent(
                    targetState = playing,
                    transitionSpec = {
                        (scaleIn(motion.fastSpatialSpec(), initialScale = 0.6f) + fadeIn(motion.fastEffectsSpec())) togetherWith
                            (scaleOut(motion.fastSpatialSpec(), targetScale = 0.6f) + fadeOut(motion.fastEffectsSpec()))
                    },
                    label = "deckPlay",
                ) { p -> Icon(if (p) LumoraIcons.pause else LumoraIcons.play, contentDescription = null, modifier = Modifier.size(36.dp)) }
            }
            Spacer(Modifier.width(28.dp))
            if (seeks) SkipButton(forward = true, step = step, enabled = timeline) { s.onSeekSide(true) }
        }
    }
}

/**
 * Back / forward by the step: the controls' own button (the round arrow with the step in its ring on a
 * round tonal disc, 64dp, the same press morph). The controls' disc is a dark veil over the picture;
 * on the deck's solid surface the same disc is the actions' tonal pill (secondaryContainer): one
 * surface tone for every tonal control on the deck. Until there is a timeline ([enabled] false) the disc
 * and its ink are at [DISABLED_ALPHA], as the controls' side buttons.
 */
@Composable
private fun SkipButton(forward: Boolean, step: Int, enabled: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val description = pluralStringResource(
        if (forward) R.plurals.r1_player_seek_forward else R.plurals.r1_player_seek_back, step, step,
    )
    IconButton(
        onClick = onClick,
        enabled = enabled,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = cs.secondaryContainer,
            contentColor = cs.onSurface,
            disabledContainerColor = cs.secondaryContainer.copy(alpha = DISABLED_ALPHA),
            disabledContentColor = cs.onSurface.copy(alpha = DISABLED_ALPHA),
        ),
        modifier = Modifier.size(64.dp).semantics { contentDescription = description },
    ) { SeekStepGlyph(forward, step) }
}

private val DeckTabular = TextStyle(fontFeatureSettings = "tnum")

/** The deck's play / pause. */
private val DECK_PLAY = 72.dp

/** The last lines said keep a readable measure on a wide deck (centred under the rest). */
private val LINES_MAX_W = 640.dp

/** How strongly the title's primary washes the top of the deck. */
private const val DECK_WASH = 0.22f

/**
 * The scrubber: the times at both ends (fixed widths: a new second never moves the bar), labelLarge
 * in the page's full ink, as the controls' seek row and the Cast remote show them (one seek row).
 */
@Composable
private fun Scrubber(s: DeckState) = com.fahadali.lumora.ui.m3e.components.FilmDirection {
    val cs = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelLarge.merge(DeckTabular)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val timeW = remember(style) { with(density) { (measurer.measure("0:00:00", style).size.width + 8.dp.roundToPx()).toDp() } }
    Row(
        Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            s.start, style = style, color = cs.onSurface, maxLines = 1, textAlign = TextAlign.End,
            modifier = Modifier.width(timeW).clearAndSetSemantics { },
        )
        val name = stringResource(R.string.lumora_deck_scrubber)
        Box(Modifier.weight(1f).padding(horizontal = 6.dp).semantics { contentDescription = name }) {
            LumoraSeekSlider(state = s.seek, onSeek = { s.onScrub(it) }, stepMs = s.stepMs)
        }
        Text(
            s.end, style = style, color = cs.onSurface, maxLines = 1,
            modifier = Modifier.width(timeW).clearAndSetSemantics { },
        )
    }
}

/**
 * The actions: the controls' own component ([LabelledAction], icon over label, slots of one width,
 * centred, never scrolling), so the deck and the cover screen show the same buttons. On the deck's
 * own surface the tonal pill shows at rest.
 */
@Composable
private fun Actions(s: DeckState) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
        val density = LocalDensity.current
        val slotPx = com.fahadali.lumora.player.PlayerActions.slotWidth(
            constraints.maxWidth, s.actions.size,
            with(density) { DECK_ACTION_MIN_W.roundToPx() }, with(density) { DECK_ACTION_MAX_W.roundToPx() },
        )
        val slot = with(density) { slotPx.toDp() }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            s.actions.forEach { a ->
                LabelledAction(
                    icon = a.icon,
                    label = a.label,
                    description = a.label,
                    width = slot,
                    onClick = { a.run() },
                    onHold = a.hold,
                    restLit = 1f,
                )
            }
        }
    }
}

private val DECK_ACTION_MIN_W = 64.dp
private val DECK_ACTION_MAX_W = 112.dp

/**
 * The episodes: the kit's filter chips ([LumoraFilterChip], the Episodes panel's season chips and
 * Sources' filters), 32dp like the action pills above them and, like every other deck control, full
 * pills (round 3 critics: 8dp corners beside the pills). Not playing: the deck's one tonal tone
 * (secondaryContainer, onSurface ink, as the skips, the action pills and "What was that?"; the
 * kit's graphite read as dull grey and out of the title's colour). The one playing is the selected
 * chip (the kit's ONE "in use" fill, [LumoraChipDefaults.checkedTonal], as a set chip anywhere in
 * the app; never a full primary fill beside Play: one primary action per region, round 1 critics)
 * with the equaliser glyph, never a tick (a tick means "watched" on an episode). Scrolled into view.
 */
@Composable
private fun Episodes(s: DeckState) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (s.current - 1).coerceAtLeast(0))
    LaunchedEffect(s.current, s.episodes) { list.animateScrollToItem((s.current - 1).coerceAtLeast(0)) }
    val playingSaid = stringResource(R.string.r3p_drawer_playing)
    val cs = MaterialTheme.colorScheme
    val colors = LumoraChipDefaults.colors(containerColor = cs.secondaryContainer, labelColor = cs.onSurface)
    LazyRow(
        state = list,
        // The chips carry a 48dp touch height of their own around their 32dp.
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        // Centred while they all fit; from the start (and scrolling) when they don't.
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        itemsIndexed(s.episodes) { i, name ->
            val on = i == s.current
            LumoraFilterChip(
                selected = on,
                onClick = { if (!on) s.onEpisode(i) },
                label = name,
                leadingIcon = if (on) Icons.Rounded.GraphicEq else null,
                colors = colors,
                pill = true,
                modifier = Modifier.widthIn(max = 240.dp).then(
                    if (on) Modifier.semantics { stateDescription = playingSaid } else Modifier,
                ),
            )
        }
    }
}

/**
 * "What was that?": back 10 s with the words on; "Catching up" while it does (wide enough for either).
 * Off and dimmed ([DISABLED_ALPHA]) until there is a timeline, with the skips and the scrubber.
 */
@Composable
private fun WhatWasThat(s: DeckState) {
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val ask = stringResource(R.string.lumora_what_was_that)
    val busy = stringResource(R.string.lumora_catching_up)
    val minW = remember(ask, busy, style) {
        val widest = maxOf(measurer.measure(ask, style).size.width, measurer.measure(busy, style).size.width)
        with(density) { widest.toDp() } + (14 + 18 + 20 + 8).dp
    }
    val description = stringResource(R.string.lumora_what_was_that_desc)
    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp), contentAlignment = Alignment.Center) {
        val cs = MaterialTheme.colorScheme
        FilledTonalButton(
            onClick = { s.onWhatWasThat() },
            enabled = s.seek.hasTimeline,
            shapes = ButtonDefaults.shapes(),
            // The deck's one tonal tone (the actions' pill, the skips, the episodes not playing).
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = cs.secondaryContainer,
                contentColor = cs.onSurface,
                disabledContainerColor = cs.secondaryContainer.copy(alpha = DISABLED_ALPHA),
                disabledContentColor = cs.onSurface.copy(alpha = DISABLED_ALPHA),
            ),
            contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
            modifier = Modifier.heightIn(min = 40.dp).widthIn(min = minW).semantics { contentDescription = description },
        ) {
            Icon(PlayerIcons.seekRing, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(if (s.catchingUp) busy else ask, style = style, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/** The last lines said, each a tonal chip; a tap goes back to it. */
@Composable
private fun Lines(s: DeckState) {
    val lines = s.lines
    if (lines.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Column(Modifier.widthIn(max = LINES_MAX_W).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        lines.forEach { l ->
            Surface(
                onClick = { s.onLine(l) },
                shape = RoundedCornerShape(16.dp),
                color = cs.secondaryContainer,
                contentColor = cs.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    l.text.replace('\n', ' '),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp).graphicsLayer { alpha = 0.92f },
                )
            }
        }
    }
}
