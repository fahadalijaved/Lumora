@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.player.controls

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.IconToggleButtonShapes
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import kotlin.math.ceil
import androidx.compose.material3.Button
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fahadali.lumora.R
import com.fahadali.lumora.player.PlayerActions
import com.fahadali.lumora.player.overlays.PlayerOverlay
import com.fahadali.lumora.player.overlays.PlayerOverlaysListener
import com.fahadali.lumora.player.overlays.PlayerOverlaysState
import com.fahadali.lumora.player.overlays.PlayerUnderlay
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.rowHeader
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraSeekSlider
import com.fahadali.lumora.ui.m3e.components.LumoraSeekSliderDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraStateAction
import com.fahadali.lumora.ui.m3e.components.LumoraStateBadge
import kotlin.math.roundToInt

/*
 * The phone player's on-video controls in Material 3 Expressive (M3E wave 1): ONE Compose overlay
 * (activity_player.xml `controls`, over the gesture layer and the loading cover), in LumoraTheme's
 * dark scheme seeded by the title on show. PlayerActivity's state drives it ([PlayerControlsState]).
 *
 *  - Up: a scrim (one drawable's worth: the top 140dp and bottom 200dp ramps over a 16% dim), the
 *    top bar, the centre transport, the seek row and the labelled actions. They come and go on the
 *    motion scheme's springs (the bars slide, the actions rise in start to end).
 *  - Down: nothing is composed but the pill and the unlock button when they're wanted. Nothing in
 *    the overlay takes a touch where it has no control, so taps on the picture (up or down) fall
 *    through to the GestureLayer under it: side strips, double taps, pinch, two fingers as before.
 *  - It is a child of the player's root: half-folded on a table it lives in the picture's half (the
 *    root's bottom padding). Insets come from Compose (display cutout + system bars).
 */

/** The overlay in [this] (activity_player.xml's `controls`), dark, in the title's colours. */
fun ComposeView.setPlayerControls(
    state: PlayerControlsState,
    listener: PlayerControlsListener,
    notice: PlayerNotice? = null,
    overlays: PlayerOverlaysState? = null,
    overlaysListener: PlayerOverlaysListener? = null,
    /** Tabletop: the deck is below the hinge (the full-screen cards put their choices there). */
    deck: com.fahadali.lumora.player.overlays.PlayerDeckSlot? = null,
) {
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    setContent {
        // No title colour (a live channel with no art): Lumora's own warm light, never the hue-free
        // graphite (the Unlock pill and "Reconnecting…" read flat grey, an unbranded app).
        LumoraTheme(dark = true) { com.fahadali.lumora.ui.m3e.LumoraLightTheme {
            // One composition for the whole screen over the picture (W2-PLAYER-OVERLAYS): the
            // loading cover, buffering, audio-only and the ripple under the controls; the HUDs, the
            // last lines said and the cards (recap, "Still watching?", tonight's limit) over them.
            Box(Modifier.fillMaxSize()) {
                if (overlays != null) PlayerUnderlay(
                    overlays,
                    busyNotice = notice != null && notice.shown && notice.busy && notice.text != null,
                    title = state.title,
                    opening = state.opening,
                )
                PlayerControls(state, listener, notice = notice)
                if (overlays != null && overlaysListener != null) PlayerOverlay(overlays, overlaysListener, deck = deck)
            }
        } }
    }
}

/**
 * The player's own notices ("Reconnecting…", "Screen locked", the zap line, a cast warning): an M3
 * snackbar-style tonal surface in the title's dark scheme, drawn by the controls overlay (the old
 * View pill was off the palette). PlayerActivity writes it; [busy] adds the M3E LoadingIndicator
 * (reconnecting, finding a source) so a wait never looks frozen.
 */
@Stable
class PlayerNotice {
    var text by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var shown by mutableStateOf(false)

    /** How far it lifts (px) to clear the seek row, the actions and the last lines said while they're up. */
    var liftPx by mutableFloatStateOf(0f)

    fun show(text: String, busy: Boolean) {
        this.text = text
        this.busy = busy
        shown = true
    }

    fun hide() {
        shown = false
    }
}

/** The overlay: controls, the error card, the pill, the notice and the way out of the lock. */
@Composable
fun PlayerControls(
    state: PlayerControlsState,
    listener: PlayerControlsListener,
    modifier: Modifier = Modifier,
    notice: PlayerNotice? = null,
) {
    val focus = remember { ControlsFocus() }
    Box(modifier.fillMaxSize()) {
        OpeningLayer(state, listener)
        // The error's dim sits UNDER the controls (the top bar stays at full strength over it, not
        // a half-disabled screen); its card sits over them (the centre and the seek row step out).
        ErrorDim(state)
        ControlsLayer(state, listener, focus)
        ErrorLayer(state)
        PillLayer(state, listener)
        if (notice != null) NoticeLayer(state, notice)
        UnlockLayer(state, listener)
    }
    FocusAsks(state, focus)
}

/** The focus targets a key can be sent to: play / pause, and each action by its key. */
internal class ControlsFocus {
    val play = FocusRequester()
    var playPlaced = false
    private val actions = HashMap<String, FocusRequester>()
    val placedActions = LinkedHashSet<String>()

    fun action(key: String): FocusRequester = actions.getOrPut(key) { FocusRequester() }
    fun placed(key: String): FocusRequester? = actions[key]?.takeIf { key in placedActions }
}

/** Focus to what was asked, a frame after it's composed and laid out; never from a focus callback. */
@Composable
private fun FocusAsks(state: PlayerControlsState, focus: ControlsFocus) {
    val ask = state.focusAsk
    LaunchedEffect(ask) {
        ask ?: return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        val target = when {
            ask.key != null -> focus.placed(ask.key)
            focus.playPlaced -> focus.play
            else -> null
        } ?: focus.placedActions.firstOrNull()?.let { focus.placed(it) }
        target?.let { runCatching { it.requestFocus() } }
    }
}

/** The page inset at the sides (16 / 24 / 32dp, as every page): the cover screen, unfolded, larger. */
@Composable
private fun pageInset(): Dp {
    val w = LocalConfiguration.current.screenWidthDp
    return when {
        w >= 840 -> 32.dp
        w >= 600 -> 24.dp
        else -> 16.dp
    }
}

/** What the bars keep clear of: the camera cutout and the system bars (hidden while immersive). */
@Composable
private fun safeInsets(): WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

private val White72 = Color.White.copy(alpha = 0.72f)
private val White85 = Color.White.copy(alpha = 0.85f)
private val Tabular = TextStyle(fontFeatureSettings = "tnum")

// ── The controls ──

@Composable
private fun ControlsLayer(state: PlayerControlsState, listener: PlayerControlsListener, focus: ControlsFocus) {
    val motion = MaterialTheme.motionScheme
    val density = LocalDensity.current
    val topIn = with(density) { TOP_SLIDE_IN.roundToPx() }
    val topOut = with(density) { TOP_SLIDE_OUT.roundToPx() }
    val bottomIn = with(density) { BOTTOM_SLIDE_IN.roundToPx() }
    val bottomOut = with(density) { BOTTOM_SLIDE_OUT.roundToPx() }
    AnimatedVisibility(
        visible = state.shown,
        enter = fadeIn(motion.defaultEffectsSpec()),
        exit = fadeOut(motion.fastEffectsSpec()),
    ) {
        val inset = pageInset()
        val entrance: AnimatedVisibilityScope = this
        Box(Modifier.fillMaxSize().scrim()) {
            TopBar(
                state, listener, inset,
                Modifier
                    .align(Alignment.TopCenter)
                    .animateEnterExit(
                        enter = slideInVertically(motion.defaultSpatialSpec()) { -topIn },
                        exit = slideOutVertically(motion.fastSpatialSpec()) { -topOut },
                    ),
            )
            // Tabletop: the deck below the hinge owns the transport, the seek bar and the actions;
            // the picture's half keeps the top bar only (nothing doubled on one screen).
            if (state.tabletop) {
                androidx.compose.runtime.LaunchedEffect(Unit) { state.measured(bottom = 0) }
            } else {
                // Hidden behind the error card (it takes the centre).
                if (state.error == null) {
                    val middle = Modifier.align(Alignment.Center)
                    com.fahadali.lumora.ui.m3e.components.FilmDirection { Centre(state, listener, focus, middle) }
                }
                BottomArea(
                    state, listener, focus, inset, entrance,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .animateEnterExit(
                            enter = slideInVertically(motion.slowSpatialSpec()) { bottomIn },
                            exit = slideOutVertically(motion.fastSpatialSpec()) { bottomOut },
                        ),
                )
            }
        }
    }
}

/**
 * The controls' scrim (DESIGN_CINEMATIC 3.4, bg_player_scrim's numbers): a 16% dim over the
 * picture, the top 140dp from 72% to clear and the bottom 200dp from 80% to clear, each easing out
 * through its middle. Drawn behind the controls, built once per size.
 */
private fun Modifier.scrim(): Modifier = drawWithCache {
    val top = SCRIM_TOP.toPx().coerceAtMost(size.height)
    val bottom = SCRIM_BOTTOM.toPx().coerceAtMost(size.height)
    val topBrush = Brush.verticalGradient(
        0f to Color(0xB8000000), 0.5f to Color(0x4A000000), 1f to Color.Transparent,
        startY = 0f, endY = top,
    )
    val bottomBrush = Brush.verticalGradient(
        0f to Color.Transparent, 0.5f to Color(0x57000000), 1f to Color(0xCC000000),
        startY = size.height - bottom, endY = size.height,
    )
    // A soft pool of shade behind the centre transport (the ±seek glyphs and the play halo read over
    // a bright picture): radial, wider than the 304dp row, gone at its edge.
    val poolR = CENTRE_POOL.toPx()
    val pool = Brush.radialGradient(
        0f to Color(0x66000000), 0.55f to Color(0x33000000), 1f to Color.Transparent,
        center = Offset(size.width / 2f, size.height / 2f), radius = poolR,
    )
    onDrawBehind {
        drawRect(Color(0x29000000))
        drawRect(pool, topLeft = Offset(size.width / 2f - poolR, size.height / 2f - poolR), size = Size(poolR * 2, poolR * 2))
        drawRect(topBrush, size = Size(size.width, top))
        drawRect(bottomBrush, topLeft = Offset(0f, size.height - bottom), size = Size(size.width, bottom))
    }
}

/**
 * A keyboard's or a remote's focus, said clearly over the picture: the tonal container lights
 * behind the control, a 2dp ring in the scheme's primary goes round it, and it grows by [grow] on
 * the fast spatial spring (a bare ring on a bare icon got lost over the picture, round 2). Nothing
 * runs while focus stays put.
 */
@Composable
private fun Modifier.keyRing(interaction: InteractionSource, shape: Shape, grow: Float = KEY_GROW): Modifier {
    val focused by interaction.collectIsFocusedAsState()
    val cs = MaterialTheme.colorScheme
    val scale by animateFloatAsState(if (focused) grow else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "keyRing")
    return this
        .then(if (grow != 1f) Modifier.graphicsLayer { scaleX = scale; scaleY = scale } else Modifier)
        .then(
            if (focused) Modifier.background(cs.secondaryContainer.copy(alpha = KEY_FILL), shape).border(2.dp, cs.primary, shape)
            else Modifier,
        )
}

/** A 48dp M3E icon button in white over the picture (its corners squish on press). */
@Composable
private fun BarButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
) {
    val src = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        modifier = modifier.size(48.dp).keyRing(src, CircleShape),
        colors = IconButtonDefaults.iconButtonColors(contentColor = tint),
        interactionSource = src,
    ) { Icon(icon, contentDescription = description, modifier = Modifier.size(24.dp)) }
}

// ── (1) Top bar ──

@Composable
private fun TopBar(state: PlayerControlsState, listener: PlayerControlsListener, inset: Dp, modifier: Modifier) {
    val side = (inset - GLYPH_PAD).coerceAtLeast(0.dp)
    // What is really playing, as meta text ("4K · DV · 5.1 · Torrentio · Ends at 22:41"), never
    // boxes: whole words give way from the end (the source first), the time stays.
    val ends = state.endsAt?.removePrefix("·")?.trim()?.takeIf { it.isNotEmpty() }
    val words = state.badges
    val said = state.badgesDescription
    // Back, the title column, the actions; the meta line sits under the title and, once it is
    // below the 48dp actions, runs under them to the bar's end (round 1 critics: on the cover
    // screen it stopped at the cast button's start and cut "Torrentio" in the middle).
    Layout(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { state.measured(top = it.height) }
            .windowInsetsPadding(safeInsets().only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(start = side, end = side, top = 8.dp),
        content = {
            BarButton(LumoraIcons.back, stringResource(R.string.back), { listener.onBack() })
            // Two text lines centred on the 48dp buttons (4dp down); the meta arriving under them
            // never moves the buttons or the title.
            Column(Modifier.padding(start = 4.dp, top = 2.dp)) {
                Text(
                    state.title,
                    // The player's one title face: the header face, SemiBold, as the recap and
                    // "Still watching?" set the same title (round 1 critics: a stock toolbar title).
                    style = MaterialTheme.typography.rowHeader,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // The episode ("S1 E6 · Exit Wounds") has the second line to itself; "Ends at 22:41"
                // rides on the quality line (round 5: on the cover screen it cut the episode's name).
                SubtitleLine(state.subtitle, lines = if (state.live) 2 else 1)
            }
            Row {
                BarButton(
                    LumoraIcons.cast, stringResource(R.string.cast), { listener.onCast() },
                    tint = if (state.castConnected) MaterialTheme.colorScheme.primary else Color.White,
                )
                if (state.favoriteShown) {
                    BarButton(
                        if (state.favorite) LumoraIcons.favouriteFilled else LumoraIcons.favourite,
                        stringResource(if (state.favorite) R.string.remove_favorite else R.string.add_favorite),
                        { listener.onFavorite() },
                    )
                }
                BarButton(LumoraIcons.lock, stringResource(R.string.lock_screen), { listener.onLock() })
            }
            if (words != null || ends != null) {
                TrailLine(
                    lead = words.orEmpty(),
                    trail = ends,
                    base = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .then(if (said != null) Modifier.semantics { contentDescription = if (ends == null) said else "$said, $ends" } else Modifier),
                )
            } else {
                Spacer(Modifier)
            }
        },
    ) { m, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val maxW = constraints.maxWidth
        val back = m[0].measure(loose)
        val actions = m[2].measure(loose)
        val textW = (maxW - back.width - actions.width).coerceAtLeast(0)
        val column = m[1].measure(loose.copy(maxWidth = textW))
        val gap = 4.dp.roundToPx()
        val metaTop = column.height + gap
        // Under the actions only once it starts below them; otherwise the title column's width.
        val metaW = if (metaTop >= actions.height) maxW - back.width else textW
        val meta = m[3].measure(loose.copy(maxWidth = metaW.coerceAtLeast(0)))
        val h = maxOf(back.height, actions.height, if (meta.height > 0) metaTop + meta.height else column.height)
        layout(maxW, h) {
            back.placeRelative(0, 0)
            column.placeRelative(back.width, 0)
            actions.placeRelative(maxW - actions.width, 0)
            meta.placeRelative(back.width, metaTop)
        }
    }
}

/**
 * The top bar's second line: the subtitle on one line (VOD), or live's "Now: … · Next: …" on up to
 * two lines, so the next programme isn't cut away.
 */
@Composable
private fun SubtitleLine(subtitle: String, lines: Int = 1) {
    val style = MaterialTheme.typography.bodyMedium
    if (subtitle.isEmpty()) return
    // Live's "Now: … · Next: …" (PlayerActivity joins the programmes with "  ·  "): each on
    // its own line, so a wrap never strands "Next:" at the end of line 1 (round 2 critics).
    val parts = subtitle.split(PROGRAMME_SEPARATOR).filter { it.isNotBlank() }
    if (parts.size > 1) {
        Column {
            parts.take(2).forEach { part ->
                Text(part.trim(), style = style, color = White72, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    } else {
        Text(subtitle, style = style, color = White72, maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * One meta line: [lead] ("4K · DV · 5.1 · Torrentio") then [trail] ("Ends at 22:41") with " · "
 * between. When it doesn't fit, the lead's " · " parts give way whole from the end (the source
 * name first), never cut in the middle of a word; the trail always stays. One part alone that is
 * still too wide is the only thing ever ellipsized.
 */
@Composable
private fun TrailLine(lead: String, trail: String?, base: TextStyle, modifier: Modifier = Modifier) {
    // One line in two texts: both read the page's way, or the " · " between them lands at the line's far end.
    val style = if (LocalLayoutDirection.current == LayoutDirection.Rtl) base.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Rtl) else base
    val measurer = rememberTextMeasurer()
    val parts = remember(lead) { lead.split(BADGE_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() } }
    val trailStyle = style.merge(Tabular)
    BoxWithConstraints(modifier) {
        val maxW = constraints.maxWidth
        val shown = remember(parts, trail, maxW, style) {
            fun widthOf(text: String, st: TextStyle) =
                measurer.measure(text, st, maxLines = 1, softWrap = false).size.width
            val tail = if (trail == null) 0 else widthOf(trail, trailStyle) + widthOf(BADGE_SEPARATOR, style)
            var keep = parts.size
            while (keep > 1 && widthOf(parts.take(keep).joinToString(BADGE_SEPARATOR), style) + tail > maxW) keep--
            parts.take(keep).joinToString(BADGE_SEPARATOR)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (shown.isNotEmpty()) {
                Text(
                    shown,
                    style = style,
                    color = White72,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            if (trail != null) {
                Text(
                    if (shown.isEmpty()) trail else BADGE_SEPARATOR + trail,
                    style = trailStyle,
                    color = White72,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}


// ── (2) Centre transport ──

/**
 * Back / play / forward by the seek step (anything with a timeline), or previous / play / next
 * channel (live lists): 64 + 48 + 80 + 48 + 64 = 304dp ([CENTRE_ROW]), inside the 384dp cover screen.
 */
@Composable
private fun Centre(state: PlayerControlsState, listener: PlayerControlsListener, focus: ControlsFocus, modifier: Modifier) {
    // A finger on the seek bar: the row steps back, or its buttons sit behind the time bubble.
    val there = animateFloatAsState(if (state.seek.scrubbing) 0f else 1f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "centreScrub")
    Row(modifier.graphicsLayer { alpha = there.value }, verticalAlignment = Alignment.CenterVertically) {
        if (state.sidesShown) SideButton(state, listener, forward = false)
        Spacer(Modifier.width(CENTRE_GAP))
        PlayPause(state, listener, focus)
        Spacer(Modifier.width(CENTRE_GAP))
        if (state.sidesShown) SideButton(state, listener, forward = true)
    }
}

@Composable
private fun SideButton(state: PlayerControlsState, listener: PlayerControlsListener, forward: Boolean) {
    val seeks = state.centreSeeks
    val step = state.stepSeconds
    val description = if (seeks) {
        pluralStringResource(if (forward) R.plurals.r1_player_seek_forward else R.plurals.r1_player_seek_back, step, step)
    } else {
        stringResource(if (forward) R.string.next_channel else R.string.previous_channel)
    }
    val cs = MaterialTheme.colorScheme
    val sideDisc = cs.secondaryContainer.copy(alpha = SIDE_DISC_ALPHA)
    val src = remember { MutableInteractionSource() }
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    IconButton(
        onClick = {
            // The ripple over the picture starts at the button's own centre.
            val c = placed[0]?.takeIf { it.isAttached }
            val at = c?.positionInWindow()
            val x = if (c != null && at != null) at.x + c.size.width / 2f else -1f
            val y = if (c != null && at != null) at.y + c.size.height / 2f else -1f
            listener.onSide(forward, x, y)
        },
        shapes = IconButtonDefaults.shapes(),
        enabled = state.sidesEnabled,
        modifier = Modifier
            .size(SIDE)
            .onPlaced { placed[0] = it }
            .keyRing(src, CircleShape)
            .semantics { contentDescription = description },
        // The scheme's tonal disc (secondaryContainer, the label's full ink), as on the tabletop deck,
        // the Cast remote and the action pills: one seek-button style. Over the picture it is partly
        // see-through so a bright sky still shows round it; bare, the glyph was barely readable there.
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = sideDisc,
            contentColor = cs.onSurface,
            disabledContainerColor = sideDisc.copy(alpha = SIDE_DISC_ALPHA * DISABLED_ALPHA),
            disabledContentColor = cs.onSurface.copy(alpha = DISABLED_ALPHA),
        ),
        interactionSource = src,
    ) {
        if (seeks) {
            SeekStepGlyph(forward, step)
        } else {
            Icon(if (forward) LumoraIcons.next else LumoraIcons.previous, contentDescription = null, modifier = Modifier.size(SIDE_GLYPH))
        }
    }
}

/**
 * The round arrow with the seek step written in its ring (it follows Settings › Playback: 5, 10, 15, 30).
 * The glyph only: every ±step button (the centre row here, the tabletop deck) draws it inside an
 * IconButton whose round container is the disc, so the player has one seek-button style.
 */
@Composable
internal fun SeekStepGlyph(forward: Boolean, step: Int) {
    Box(Modifier.size(SIDE_GLYPH), contentAlignment = Alignment.Center) {
        Icon(
            PlayerIcons.seekRing,
            contentDescription = null,
            modifier = Modifier.size(SIDE_GLYPH).graphicsLayer { if (forward) scaleX = -1f },
        )
        // The ring is centred at (12, 13) of the glyph's 24.
        Text(
            step.toString(),
            style = MaterialTheme.typography.labelSmall.merge(Tabular).copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            color = LocalContentColor.current,
            maxLines = 1,
            modifier = Modifier.offset(y = SIDE_GLYPH / 24f),
        )
    }
}

/**
 * Play / pause: an M3E toggle button whose shape morphs (round while paused, a squircle while it
 * plays) and whose glyph swaps on the spatial spring. It follows what the user asked for
 * (playWhenReady), never isPlaying, so a rebuffer never restarts the morph. The spinner has the
 * centre while the stream buffers.
 */
@Composable
private fun PlayPause(state: PlayerControlsState, listener: PlayerControlsListener, focus: ControlsFocus) {
    if (!state.playVisible) {
        Spacer(Modifier.size(PLAY))
        return
    }
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val playing = state.playing
    val src = remember { MutableInteractionSource() }
    val description = stringResource(if (playing) R.string.m3p_pause else R.string.m3p_play)
    androidx.compose.runtime.DisposableEffect(Unit) {
        focus.playPlaced = true
        onDispose { focus.playPlaced = false }
    }
    // ONE shape for the button, its halo and its key ring, following the toggle's morph.
    val morph = rememberPlayMorph(playing, src, PLAY)
    FilledIconToggleButton(
        checked = playing,
        onCheckedChange = { listener.onPlayPause() },
        shapes = morph.shapes,
        // The main action at full weight in every scheme (a no-art graphite one too): the filled
        // primary, as on the tabletop deck.
        colors = IconButtonDefaults.filledIconToggleButtonColors(
            containerColor = cs.primary,
            contentColor = cs.onPrimary,
            checkedContainerColor = cs.primary,
            checkedContentColor = cs.onPrimary,
        ),
        interactionSource = src,
        modifier = Modifier
            // Lumora's main-action halo, lit in full at rest: over the picture (bright skies, a
            // primary close to the art's own colour) the deck's half-strength halo vanished. The
            // centre pool of the scrim darkens what's behind it, so the light reads.
            .lumoraGlow(morph.glow, src, rest = LumoraGlowDefaults.ACTION_REST_OVER_ART, halo = LumoraGlowDefaults.HaloActionOverArt, rim = false)
            .size(PLAY)
            .focusRequester(focus.play)
            .keyRing(src, morph.shape)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { listener.onPlayPause(); true }
            },
    ) {
        AnimatedContent(
            targetState = playing,
            transitionSpec = {
                (scaleIn(motion.fastSpatialSpec(), initialScale = 0.6f) + fadeIn(motion.fastEffectsSpec())) togetherWith
                    (scaleOut(motion.fastSpatialSpec(), targetScale = 0.6f) + fadeOut(motion.fastEffectsSpec()))
            },
            label = "playPause",
        ) { p ->
            Icon(if (p) LumoraIcons.pause else LumoraIcons.play, contentDescription = null, modifier = Modifier.size(PLAY_GLYPH))
        }
    }
}

/**
 * Play / pause's ONE shape, worn by the button, its halo and its key ring alike (round 1 critics: a
 * fixed rounded-square halo round the toggle's circle left a ragged black ring, notched at the
 * diagonals, between the disc and its light). It is the M3E toggle's own morph
 * ([IconButtonDefaults.toggleableShapes]: round while paused, the checked shape while it plays, the
 * pressed squish, on the spec M3 morphs it with, the default effects), done here so the three
 * follow it frame by frame. The corner is read only where an outline is made (layout / draw): a
 * morph redraws, it never recomposes. The tabletop deck's play / pause wears it too.
 */
@Stable
internal class PlayMorph(private val corner: State<Float>) {
    /** The button's and the key ring's shape. Not corner-based, so M3 wears it as it is (no morph of its own). */
    val shape: Shape = object : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
            val r = corner.value.coerceIn(0f, size.minDimension / 2f)
            return Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r)))
        }
    }

    /**
     * The same corner for [lumoraGlow], which reads a corner-based shape's radius on every draw. In
     * steps of [GLOW_STEP_PX] (one halo mask per step while it morphs, not one per frame), rounded
     * up: a rounder hole lies inside the button's edge, under the disc, so no gap ever shows.
     */
    val glow: Shape = RoundedCornerShape(
        object : CornerSize {
            override fun toPx(shapeSize: Size, density: Density): Float {
                val r = ceil(corner.value.coerceAtLeast(0f) / GLOW_STEP_PX) * GLOW_STEP_PX
                return r.coerceAtMost(shapeSize.minDimension / 2f)
            }
        },
    )

    val shapes = IconToggleButtonShapes(shape, shape, shape)
}

/** [PlayMorph] for a [size] play / pause that is [checked] (playing), pressed through [interaction]. */
@Composable
internal fun rememberPlayMorph(checked: Boolean, interaction: InteractionSource, size: Dp): PlayMorph {
    val toggle = IconButtonDefaults.toggleableShapes()
    val density = LocalDensity.current
    val pressed by interaction.collectIsPressedAsState()
    val side = with(density) { size.toPx() }
    val target = when {
        pressed -> toggle.pressedShape
        checked -> toggle.checkedShape
        else -> toggle.shape
    }.let { s -> (s as? CornerBasedShape)?.topStart?.toPx(Size(side, side), density) ?: (side / 2f) }
    val corner = animateFloatAsState(target, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "playMorph")
    return remember(corner) { PlayMorph(corner) }
}

/** The halo's corner moves in steps of this many px while play / pause morphs. */
private const val GLOW_STEP_PX = 4f

// ── (3) Seek row and (4) actions ──

@Composable
private fun BottomArea(
    state: PlayerControlsState,
    listener: PlayerControlsListener,
    focus: ControlsFocus,
    inset: Dp,
    scope: AnimatedVisibilityScope,
    modifier: Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .onSizeChanged { state.measured(bottom = it.height) }
            .windowInsetsPadding(safeInsets().only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(bottom = 8.dp),
    ) {
        // Nothing plays behind the error card: no bar to seek in, and the action row steps out
        // too (faded pills under the card competed with it and read as a bug, round 2 critics).
        // The card's own choices (Retry / Choose source, Other sources / Next channel / Other
        // episodes) and the top bar's Back are the way on; the row comes back with the card gone.
        if (state.error == null) {
            com.fahadali.lumora.ui.m3e.components.FilmDirection { SeekRow(state, listener, inset) }
            ActionRow(state, listener, focus, inset, scope)
        }
    }
}

/**
 * The seek row: a FIXED 48dp (the bar's touch height; a View stretched it to the whole screen
 * once). Live: the LIVE badge. Else the position, the kit's bar (buffered part, intro / credits
 * marks; seeks only when the finger lifts, keys seek at once by the step, 40% and inert without a
 * timeline) and the length, which a tap turns into the time left. Tabular figures throughout.
 */
@Composable
private fun SeekRow(state: PlayerControlsState, listener: PlayerControlsListener, inset: Dp) {
    Row(
        Modifier.fillMaxWidth().height(SEEK_ROW).padding(horizontal = inset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.live) {
            val programme = state.programme
            if (programme == null) {
                // No guide: the live mark has the row's centre, not a lone badge at its start.
                Spacer(Modifier.weight(1f))
                // A little under the row's middle: with larger text it stood on the play button's foot.
                Box(Modifier.offset(y = 8.dp)) { LiveBadge(state.behindLive, listener::onBackToLive) }
                Spacer(Modifier.weight(1f))
            } else {
                // The programme on now: its start, how far in it is, its end (the same row as a
                // film's position, bar and length; the bar redraws on the tick, nothing recomposes).
                val cs = MaterialTheme.colorScheme
                LiveBadge(state.behindLive, listener::onBackToLive)
                Text(
                    programme.start,
                    style = MaterialTheme.typography.labelLarge.merge(Tabular),
                    color = Color.White,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 12.dp),
                )
                LinearProgressIndicator(
                    progress = { state.programmeProgress },
                    color = cs.primary,
                    trackColor = Color.White.copy(alpha = 0.2f),
                    // The one live-progress look (guide, channels, programme sheet): no gap, no stop dot.
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                )
                Text(
                    programme.end,
                    style = MaterialTheme.typography.labelLarge.merge(Tabular),
                    color = Color.White,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
        } else {
            // While a finger drags the bar, the position reads the drag's spot (the bubble's time):
            // two readouts that disagreed looked broken (round 4 critics).
            val scrubTime = state.scrubTime
            Text(
                if (state.seek.scrubbing && scrubTime.isNotEmpty()) scrubTime else state.position,
                style = MaterialTheme.typography.labelLarge.merge(Tabular),
                color = Color.White,
                maxLines = 1,
            )
            // A key's focus on the bar: the tonal capsule and the primary ring round it (no growth:
            // the bar keeps its spot and its length).
            // The ring keeps clear of the times at its sides and of the actions below (round 1
            // critics: it butted the position label at ~1dp and nearly touched the pills).
            val barSrc = remember { MutableInteractionSource() }
            Box(Modifier.weight(1f).padding(horizontal = BAR_RING_GAP)) {
                Spacer(Modifier.matchParentSize().padding(vertical = BAR_RING_INSET).keyRing(barSrc, CircleShape, grow = 1f))
                Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                LumoraSeekSlider(
                    state = state.seek,
                    onSeek = { listener.onSeek(it) },
                    onScrub = { listener.onScrub(it) },
                    stepMs = state.stepMs,
                    interactionSource = barSrc,
                )
                // The bar left mid-drag (the controls hid, live flipped): end the drag as a lift
                // would, or it stayed "scrubbing" and the position froze.
                val seek = state.seek
                androidx.compose.runtime.DisposableEffect(seek) {
                    onDispose {
                        if (seek.scrubbing) {
                            seek.scrubbing = false
                            listener.onSeek(seek.thumbMs)
                        }
                    }
                }
                BubbleAnchor(state, Modifier.matchParentSize())
                }
            }
            val timeline = state.seek.hasTimeline
            val toggle = stringResource(if (state.timeLeft) R.string.r2p_show_total_time else R.string.r2p_show_time_left)
            val shownTime = state.duration
            val timeSrc = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .heightIn(min = SEEK_ROW)
                    .keyRing(timeSrc, RoundedCornerShape(12.dp), grow = 1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(interactionSource = timeSrc, indication = ripple(), enabled = timeline, role = Role.Button) { listener.onTimeToggle() }
                    .semantics { contentDescription = "$shownTime, $toggle" }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    shownTime,
                    style = MaterialTheme.typography.labelLarge.merge(Tabular),
                    color = Color.White,
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
        }
    }
}

/**
 * LIVE: the stream has no timeline to seek in. In the title's primary (never an error pink), a dot
 * before the word. The one LIVE mark of the player's area: the seek row here and the Cast remote's.
 */
@Composable
internal fun LiveBadge(
    /** How far behind live it is played (LiveHold): said here instead, and a tap goes back to live. */
    behind: String? = null,
    onBackToLive: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    if (behind != null) {
        Surface(onClick = onBackToLive, shape = CircleShape, color = cs.secondaryContainer, contentColor = cs.onSecondaryContainer) {
            // As slim as LIVE: the play button's foot is right above it (its touch room is the row's 48dp).
            Row(Modifier.padding(horizontal = 12.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(behind, style = MaterialTheme.typography.labelMedium.merge(Tabular), maxLines = 1)
                Text(stringResource(R.string.back_to_live), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
            }
        }
        return
    }
    Surface(shape = CircleShape, color = cs.primary, contentColor = cs.onPrimary) {
        Row(Modifier.padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).background(cs.onPrimary, CircleShape))
            Text(
                stringResource(R.string.live),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

/**
 * The scrub bubble over the bar's thumb while a finger drags it: where it would go ("1:12:40") and
 * how far that is ("+2:15"); a file on the phone shows its frame there too. It floats over the
 * controls (placed, never laid out with them), kept on screen at the bar's ends.
 */
@Composable
private fun BubbleAnchor(state: PlayerControlsState, modifier: Modifier) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    // From the bar's centre: half the grown handle, then the kit's clearance (the bubble floats clear
    // of the handle and of the fingertip on it; 18dp from the centre left it 2dp over the handle's
    // top, under the finger, round 4 critics).
    val gap = with(density) { LumoraSeekSliderDefaults.ScrubFloatGap.toPx() }
    val room = with(density) { SCRUB_ROOM.toPx() }
    Layout(content = { ScrubBubble(state) }, modifier = modifier) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        // The bubble composes nothing while no finger is on the bar.
        val p = measurables.firstOrNull()?.measure(Constraints()) ?: return@Layout layout(w, h) {}
        layout(w, h) {
            val d = state.seek.durationMs
            val f = if (d > 0) (state.seek.thumbMs.toFloat() / d).coerceIn(0f, 1f) else 0f
            val x = (if (rtl) 1f - f else f) * w
            val most = (w + room - p.width).coerceAtLeast(-room)
            val left = (x - p.width / 2f).coerceIn(-room, most)
            p.place(left.roundToInt(), (h / 2f - gap - p.height).roundToInt())
        }
    }
}

@Composable
private fun ScrubBubble(state: PlayerControlsState) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = state.seek.scrubbing,
        enter = fadeIn(motion.fastEffectsSpec()) + scaleIn(motion.fastSpatialSpec(), initialScale = 0.92f),
        exit = fadeOut(motion.fastEffectsSpec()),
    ) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = cs.surfaceContainerHigh.copy(alpha = 0.94f),
            contentColor = cs.onSurface,
        ) {
            Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                state.scrubChapter?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = FRAME_W).padding(horizontal = 6.dp),
                    )
                }
                Text(
                    state.scrubTime,
                    style = MaterialTheme.typography.titleMedium.merge(Tabular),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                Text(
                    state.scrubJump,
                    style = MaterialTheme.typography.labelMedium.merge(Tabular),
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The labelled actions (PlayerActions: six from 640dp, four below, then More): each an M3E icon +
 * label button in a slot of one width (an equal share, 64 to 120dp; never scrolling), its label the
 * fullest that fits ("Subtitles · EN", else "EN"), its spoken words full sentences. They rise in
 * start to end when the controls come up. The tonal pill behind each glyph shows at rest (the
 * tabletop deck's look), a key's focus turns it primary and ringed, and its corners squish on press.
 */
@Composable
private fun ActionRow(
    state: PlayerControlsState,
    listener: PlayerControlsListener,
    focus: ControlsFocus,
    inset: Dp,
    scope: AnimatedVisibilityScope,
) {
    val slots = state.actions
    if (slots.isEmpty()) return
    // Unfolded: the row is capped (ACTION_ROW_MAX_W) and centred under the transport, as the
    // tabletop deck groups them; on the cover screen it is the page's width as before.
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    BoxWithConstraints(Modifier.widthIn(max = ACTION_ROW_MAX_W).fillMaxWidth().padding(horizontal = (inset - ACTION_ROW_INSET).coerceAtLeast(0.dp))) {
        val density = LocalDensity.current
        val minPx = with(density) { ACTION_MIN_W.roundToPx() }
        val maxPx = with(density) { ACTION_MAX_W.roundToPx() }
        val slotPx = PlayerActions.slotWidth(constraints.maxWidth, slots.size, minPx, maxPx)
        val slotDp = with(density) { slotPx.toDp() }
        val room = (slotPx - with(density) { (ACTION_SIDE_PAD * 2).roundToPx() }).toFloat()
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelMedium
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            slots.forEachIndexed { i, slot ->
                key(slot.key) {
                    // The fullest label that fits on one line; when even the shortest doesn't
                    // ("Last channel" in a cover-screen slot) it wraps onto a second line rather
                    // than being cut to "Last cha…".
                    val (label, fits) = remember(slot.labels, room, style) {
                        val widths = FloatArray(slot.labels.size) {
                            measurer.measure(slot.labels[it], style, maxLines = 1, softWrap = false).size.width.toFloat()
                        }
                        val at = PlayerActions.fitting(widths, room)
                        slot.labels.getOrElse(at) { "" } to (widths.getOrElse(at) { 0f } <= room)
                    }
                    ActionButton(slot, label, if (fits) 1 else 2, slotDp, i, listener, focus, scope)
                }
            }
        }
    }
    }
}

@Composable
private fun ActionButton(
    slot: PlayerControlsState.ActionSlot,
    label: String,
    labelLines: Int,
    width: Dp,
    index: Int,
    listener: PlayerControlsListener,
    focus: ControlsFocus,
    scope: AnimatedVisibilityScope,
) {
    val motion = MaterialTheme.motionScheme
    val src = remember { MutableInteractionSource() }
    // They rise in with the controls, start to end: the first ones on the fast spatial spring,
    // the middle on the default one, the last on the slow one (the controls' own entrance; an
    // action that joins the row later just appears in its place).
    val riseBy = with(LocalDensity.current) { ACTION_RISE.roundToPx() }
    val rise = with(scope) {
        Modifier.animateEnterExit(
            enter = fadeIn(if (index < 2) motion.fastEffectsSpec() else motion.defaultEffectsSpec()) +
                slideInVertically(
                    when {
                        index < 2 -> motion.fastSpatialSpec()
                        index < 4 -> motion.defaultSpatialSpec()
                        else -> motion.slowSpatialSpec()
                    },
                ) { riseBy },
            exit = ExitTransition.None,
        )
    }
    val requester = remember(slot.key) { focus.action(slot.key) }
    androidx.compose.runtime.DisposableEffect(slot.key) {
        focus.placedActions += slot.key
        onDispose { focus.placedActions -= slot.key }
    }
    LabelledAction(
        icon = slot.icon,
        label = label,
        description = slot.description,
        width = width,
        interaction = src,
        onClick = { listener.onAction(slot) },
        onHold = slot.hold?.let { { listener.onActionHeld(slot) } },
        modifier = Modifier.then(rise).focusRequester(requester),
        // The deck's look over the picture too: one player action component, its tonal pill at rest.
        restLit = 1f,
        labelLines = labelLines,
    )
}

/**
 * THE player action (the controls' row and the tabletop deck alike): an M3E icon-over-label
 * button, the glyph on a 56 x 32dp tonal pill that lights on press or a key's focus and squishes
 * its corners on press, the label under it. [width]: the slot's.
 */
@Composable
internal fun LabelledAction(
    icon: ImageVector,
    label: String,
    description: String,
    width: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
    /** The pill at rest (the deck shows it, on its own surface; over the picture it's off until pressed). */
    restLit: Float = 0f,
    /** 2: the label is too wide for one line in the slot and wraps (never cut mid-word). */
    labelLines: Int = 1,
    /** Held (the subtitles button: off and on again). */
    onHold: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val lit = animateFloatAsState(if (pressed || focused) 1f else restLit, motion.fastEffectsSpec(), label = "actionLit")
    val corner = animateDpAsState(if (pressed) PILL_PRESSED_CORNER else PILL_CORNER, motion.fastSpatialSpec(), label = "actionCorner")
    val pill = cs.secondaryContainer
    val ring = cs.primary
    // A key's focus: the pill turns to the primary container, ringed in primary, and the action grows.
    val lift = animateFloatAsState(if (focused) KEY_GROW else 1f, motion.fastSpatialSpec(), label = "actionFocus")
    val focusPill = cs.primaryContainer
    Column(
        modifier
            .width(width)
            .heightIn(min = ACTION_MIN_H)
            .then(
                if (onHold == null) Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button) { onClick() }
                else Modifier.combinedClickable(interactionSource = interaction, indication = null, role = Role.Button, onLongClick = onHold) { onClick() },
            )
            .semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .padding(top = 4.dp)
                .size(ACTION_PILL_W, ACTION_PILL_H)
                .graphicsLayer { scaleX = lift.value; scaleY = lift.value }
                .drawBehind {
                    val a = lit.value
                    val r = CornerRadius(corner.value.toPx())
                    if (focused) {
                        drawRoundRect(focusPill, cornerRadius = r)
                        drawRoundRect(ring, cornerRadius = r, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                    } else if (a > 0f) {
                        drawRoundRect(pill, alpha = a * 0.92f, cornerRadius = r)
                    }
                }
                .clip(RoundedCornerShape(corner.value))
                .indication(interaction, ripple()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = when {
                    focused -> cs.onPrimaryContainer
                    // Rest-lit: the label's own onSurface (near white), so the glyph reads as
                    // bright as its label over the 92% pill (onSecondaryContainer looked disabled).
                    restLit > 0f -> cs.onSurface
                    else -> Color.White
                },
                modifier = Modifier.size(ACTION_GLYPH),
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (focused || restLit > 0f) cs.onSurface else White85,
            maxLines = labelLines,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(start = ACTION_SIDE_PAD, end = ACTION_SIDE_PAD, top = 4.dp, bottom = 4.dp)
                .clearAndSetSemantics { },
        )
    }
}

// ── (5) The error / no-source card ──

/**
 * What went wrong, over the picture (or the title's cover): an M3E card in the scheme, in the app's
 * state language (LumoraEmptyState's cookie and haloed way out): the error glyph in the cookie, the
 * words as its headline, its first button Filled with Lumora's halo (Retry, or what replaces it:
 * "Choose source", "Add addon"…), an optional second one Tonal ("Other sources", "Next channel",
 * "Other episodes"). The card is opaque (the art no
 * longer ghosts through it), the picture dims evenly behind it (no edge of the picture cutting
 * across the card), the seek row steps out, and the card is as wide as its words (balanced lines).
 */
@Composable
private fun BoxScope.ErrorDim(state: PlayerControlsState) {
    val motion = MaterialTheme.motionScheme
    // One even, near-opaque dim over the whole screen, edge to edge (it takes no touch): the
    // letterboxed picture recedes entirely, so no strip of it shows beside the card.
    AnimatedVisibility(
        visible = state.error != null,
        enter = fadeIn(motion.defaultEffectsSpec()),
        exit = fadeOut(motion.fastEffectsSpec()),
        modifier = Modifier.matchParentSize(),
    ) { Box(Modifier.fillMaxSize().background(ERROR_DIM)) }
}

@Composable
private fun BoxScope.ErrorLayer(state: PlayerControlsState) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val card = state.error
    var last by remember { mutableStateOf(card) }
    if (card != null) last = card
    AnimatedVisibility(
        visible = card != null,
        enter = fadeIn(motion.defaultEffectsSpec()),
        exit = fadeOut(motion.fastEffectsSpec()),
        modifier = Modifier.matchParentSize(),
    ) {
        val c = last ?: return@AnimatedVisibility
        // An M3 alert: centred on the screen (the action row has stepped out, so nothing sits
        // under it), one width (the card's), its choices full width in it: stacked, or side by
        // side on a short (landscape) screen.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxHeight < ERROR_COMPACT_H
            Card(
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerHigh, contentColor = cs.onSurface),
                modifier = Modifier.align(Alignment.Center)
                    .animateEnterExit(enter = scaleIn(motion.defaultSpatialSpec(), initialScale = 0.92f))
                    .padding(ERROR_CARD_MARGIN)
                    .widthIn(max = if (compact) ERROR_MAX_W_COMPACT else ERROR_MAX_W)
                    .fillMaxWidth(),
            ) {
                // The app's state language (LumoraEmptyState's pieces, as the Cast remote's
                // "Disconnected from the TV"): the error glyph in the M3E cookie on primaryContainer
                // over its pool of light, what went wrong as the headline, and the way on as the
                // state's main action with Lumora's halo (round 1 critics: a bare pink glyph and a
                // line of body text read as another app's card).
                Column(
                    Modifier.padding(horizontal = 24.dp, vertical = if (compact) 16.dp else 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // The light stays inside the card (it clips): a shorter reach than a page's.
                    LumoraStateBadge(
                        LumoraIcons.error,
                        size = if (compact) ERROR_BADGE_COMPACT else ERROR_BADGE,
                        poolReach = ERROR_BADGE_POOL,
                    )
                    TightText(
                        c.text,
                        style = MaterialTheme.typography.titleLarge.copy(lineBreak = LineBreak.Heading),
                        modifier = Modifier
                            .padding(top = if (compact) 12.dp else 20.dp)
                            .semantics { heading() },
                    )
                    val other = c.other
                    val otherLabel = c.otherLabel
                    val primary: @Composable (Modifier) -> Unit = { m ->
                        LumoraStateAction(c.primaryLabel, { c.primary() }, m, compact = true, fill = true)
                    }
                    // The second choice is lighter than the first (M3E hierarchy): a tonal fill, as the
                    // player's other secondary controls (the action pills, the chips), never a stroke.
                    val second: @Composable (Modifier) -> Unit = { m ->
                        if (other != null && otherLabel != null) FilledTonalButton(
                            onClick = { other() },
                            shapes = ButtonDefaults.shapes(),
                            modifier = m,
                        ) { Text(otherLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    if (other == null || otherLabel == null) {
                        primary(Modifier.padding(top = if (compact) 16.dp else 24.dp).fillMaxWidth())
                    } else if (compact) {
                        Row(
                            Modifier.padding(top = 16.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            second(Modifier.weight(1f).heightIn(min = 48.dp))
                            primary(Modifier.weight(1f))
                        }
                    } else {
                        Column(Modifier.padding(top = 24.dp).fillMaxWidth()) {
                            primary(Modifier.fillMaxWidth())
                            second(Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 48.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Centred text exactly as wide as its widest line: a wrapped Text keeps the whole width it was
 * offered, which made the error card far wider than its words. One measure: the text's own layout
 * (read while it measures) gives the widest line.
 */
@Composable
private fun TightText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val widest = remember { FloatArray(1) }
    Layout(
        content = {
            Text(
                text,
                style = style,
                textAlign = TextAlign.Center,
                onTextLayout = { r ->
                    var w = 0f
                    for (i in 0 until r.lineCount) w = maxOf(w, r.getLineRight(i) - r.getLineLeft(i))
                    widest[0] = w
                },
            )
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val p = measurables[0].measure(constraints.copy(minWidth = 0))
        val w = kotlin.math.ceil(widest[0]).toInt().coerceIn(constraints.minWidth, p.width.coerceAtLeast(constraints.minWidth))
        layout(w, p.height) { p.placeRelative((w - p.width) / 2, 0) }
    }
}

// ── (6) The pill: Skip intro / Skip recap / "Resumed at 42:10 · Start over" ──

/**
 * One pill at a time at the bottom end, an M3E tonal button: 96dp above the picture's bottom, and
 * lifted over the seek row and the actions while the controls are up (on the spatial spring).
 * PlayerActivity decides when (not in PiP, over the cover, a panel, the lock, Up next or "Still
 * watching?").
 */
@Composable
private fun BoxScope.PillLayer(state: PlayerControlsState, listener: PlayerControlsListener) {
    val motion = MaterialTheme.motionScheme
    val density = LocalDensity.current
    val pill = state.pill
    var last by remember { mutableStateOf(pill) }
    if (pill != null) last = pill
    val target = if (state.shown) {
        (state.bottomAreaObserved + with(density) { (8.dp - PILL_MARGIN).toPx() }).coerceAtLeast(0f)
    } else 0f
    val lift = animateFloatAsState(target, motion.defaultSpatialSpec(), label = "pillLift")
    val slide = with(density) { 24.dp.roundToPx() }
    AnimatedVisibility(
        visible = state.pillShown && pill != null,
        enter = fadeIn(motion.fastEffectsSpec()) + slideInHorizontally(motion.defaultSpatialSpec()) { slide },
        exit = fadeOut(motion.fastEffectsSpec()) + slideOutHorizontally(motion.fastSpatialSpec()) { slide },
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = PILL_END, bottom = PILL_MARGIN)
            .offset { IntOffset(0, -lift.value.roundToInt()) },
    ) {
        val p = last ?: return@AnimatedVisibility
        val joined = p.lead?.let { stringResource(R.string.r3p_pill_join, it, p.action) } ?: p.action
        // The one call to action on screen: a filled M3E button in the title's primary (full-strength
        // onPrimary ink, never a dim tonal), with Lumora's main-action halo at rest.
        val press = remember { MutableInteractionSource() }
        Button(
            onClick = { listener.onPill() },
            shapes = ButtonDefaults.shapes(),
            interactionSource = press,
            contentPadding = PaddingValues(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            modifier = Modifier
                .lumoraGlow(CircleShape, press, rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false)
                .heightIn(min = PILL_H)
                .semantics { contentDescription = p.description },
        ) {
            // The lead in the button's own ink, quieter (read here: the button sets it).
            val quiet = LocalContentColor.current.copy(alpha = 0.8f)
            val lead = p.lead
            val text = if (lead == null) buildAnnotatedString { append(joined) } else buildAnnotatedString {
                val at = joined.indexOf(lead)
                append(joined)
                if (at >= 0) addStyle(SpanStyle(fontWeight = FontWeight.Normal, color = quiet), at, at + lead.length)
            }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(
                if (p.startOver) PlayerIcons.fromStart else LumoraIcons.next,
                contentDescription = null,
                modifier = Modifier.padding(start = 8.dp).size(20.dp),
            )
        }
    }
}

// ── Opening (no loading cover) ──

/**
 * Opening a plain link or a live channel, until its first frame ([PlayerControlsState.opening]):
 * a soft wash of the title's colours from the top and the bottom (the centre stays clear for the
 * player's LoadingIndicator), and, while the controls are down, the way back and the title with
 * its line, where the top bar puts them. One static brush; it takes no touch but Back's.
 */
@Composable
private fun BoxScope.OpeningLayer(state: PlayerControlsState, listener: PlayerControlsListener) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = state.opening,
        enter = fadeIn(motion.defaultEffectsSpec()),
        exit = fadeOut(motion.defaultEffectsSpec()),
        modifier = Modifier.matchParentSize(),
    ) {
        // The title's colour at a deep tone (its hue and chroma kept): a dark tint over the black
        // picture, never a lighter veil (a tone-30 container at 55% read as a grey wash, round 3).
        val container = cs.primaryContainer
        val tint = remember(container) {
            val h = com.materialkolor.hct.Hct.fromInt(container.toArgb())
            Color(com.materialkolor.hct.Hct.from(h.hue, h.chroma, OPENING_WASH_TONE).toInt())
        }
        Box(
            Modifier.fillMaxSize().drawWithCache {
                val wash = Brush.verticalGradient(
                    0f to tint.copy(alpha = OPENING_WASH),
                    0.38f to Color.Transparent,
                    0.62f to Color.Transparent,
                    1f to tint.copy(alpha = OPENING_WASH * 0.7f),
                )
                onDrawBehind { drawRect(wash) }
            },
        ) {
            AnimatedVisibility(
                visible = !state.shown && !state.unlockShown,
                enter = fadeIn(motion.defaultEffectsSpec()),
                exit = fadeOut(motion.fastEffectsSpec()),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                val side = (pageInset() - GLYPH_PAD).coerceAtLeast(0.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(safeInsets().only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                        .padding(start = side, end = side, top = 8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    BarButton(LumoraIcons.back, stringResource(R.string.back), { listener.onBack() })
                    val title = state.title
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(start = 4.dp, end = 12.dp, top = 2.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    ) {
                        Text(
                            title,
                            style = MaterialTheme.typography.rowHeader,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.subtitle.isNotEmpty()) SubtitleLine(state.subtitle, lines = 2)
                    }
                }
            }
        }
    }
}

/** How strongly the title's colour washes the top of the opening screen (the bottom: 70% of it). */
private const val OPENING_WASH = 0.55f

/** The wash's HCT tone: the title's hue, deep enough to stay a shade over the black picture. */
private const val OPENING_WASH_TONE = 10.0

// ── The way out of the lock ──

/**
 * Locked: an M3E button whose end sits exactly where Lock is in the top bar, so the finger that
 * locked finds it: the lock glyph and "Unlock" in the title's filled primary (full-contrast ink,
 * the word says what a tap does).
 */
@Composable
private fun BoxScope.UnlockLayer(state: PlayerControlsState, listener: PlayerControlsListener) {
    val motion = MaterialTheme.motionScheme
    // A filled button brings no glyph padding of its own: the whole page inset, so its pill lines up
    // with the top bar's glyphs (inset - 12dp + the glyphs' 12dp), never flush with the edge.
    val side = pageInset()
    AnimatedVisibility(
        visible = state.unlockShown,
        enter = fadeIn(motion.fastEffectsSpec()),
        exit = fadeOut(motion.defaultEffectsSpec()),
        modifier = Modifier
            .align(Alignment.TopEnd)
            .windowInsetsPadding(safeInsets().only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(top = 8.dp, end = side),
    ) {
        val src = remember { MutableInteractionSource() }
        Button(
            onClick = { listener.onUnlock() },
            shapes = ButtonDefaults.shapes(),
            interactionSource = src,
            contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
            modifier = Modifier.heightIn(min = 48.dp).keyRing(src, CircleShape),
        ) {
            Icon(LumoraIcons.unlock, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                stringResource(R.string.unlock_screen),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

// ── The notice ──

/**
 * The player's notice ([PlayerNotice]): a tonal M3 snackbar surface (surfaceContainerHighest in the
 * title's scheme, the large shape), a centred pill sized to its words inside the page inset, up to
 * 560dp, 72dp above the picture's bottom (24dp over a tabletop deck) and lifted over the bars while
 * they're up, on the spatial spring. Busy: the M3E LoadingIndicator (the title's primary) always
 * leads. It takes no touch (the gesture layer keeps them).
 */
@Composable
private fun BoxScope.NoticeLayer(state: PlayerControlsState, notice: PlayerNotice) {
    val motion = MaterialTheme.motionScheme
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val text = notice.text
    var lastText by remember { mutableStateOf(text) }
    var lastBusy by remember { mutableStateOf(notice.busy) }
    if (text != null) {
        lastText = text
        lastBusy = notice.busy
    }
    // Held sideways, a notice lifted over the bars lands on Play: with the controls up it sits
    // above the centre row instead (2026-12-22).
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val overCentre = state.shown && !state.tabletop && state.error == null && screenH < ERROR_COMPACT_H
    val liftTo = if (overCentre) with(density) { (screenH / 2 + PLAY / 2 + 12.dp - NOTICE_MARGIN).toPx() } else notice.liftPx
    val lift = animateFloatAsState(liftTo, motion.defaultSpatialSpec(), label = "noticeLift")
    val rise = with(density) { 16.dp.roundToPx() }
    val inset = pageInset()
    AnimatedVisibility(
        visible = notice.shown && text != null,
        enter = fadeIn(motion.fastEffectsSpec()) + slideInVertically(motion.defaultSpatialSpec()) { rise },
        exit = fadeOut(motion.fastEffectsSpec()),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(safeInsets().only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(start = inset, end = inset, bottom = if (state.tabletop) NOTICE_MARGIN_TABLETOP else NOTICE_MARGIN)
            .offset { IntOffset(0, -lift.value.roundToInt()) },
    ) {
        val words = lastText.orEmpty()
        // A centred pill sized to its words (not a full-width slab), up to 560dp.
        Row(
            Modifier
                .widthIn(max = NOTICE_MAX_W)
                .heightIn(min = NOTICE_MIN_H)
                .clip(MaterialTheme.shapes.large)
                .background(cs.surfaceContainerHighest)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = words
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Busy: always the M3E LoadingIndicator in the title's primary (the centre buffering
            // indicator's own colour), so a wait in the notice never reads as a frozen line (round
            // 1 critics: "Reconnecting…" showed as a bare slab while the centre one was up).
            if (lastBusy) {
                LoadingIndicator(Modifier.size(28.dp), color = cs.primary)
                Spacer(Modifier.width(12.dp))
            }
            Text(
                words,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
    }
}

// ── Sizes ──

/** The live line's programme separator (PlayerActivity's EPG join: two spaces each side). */
private const val PROGRAMME_SEPARATOR = "  ·  "

private val TOP_SLIDE_IN = 56.dp
private val TOP_SLIDE_OUT = 40.dp
private val BOTTOM_SLIDE_IN = 72.dp
private val BOTTOM_SLIDE_OUT = 48.dp
private val SCRIM_TOP = 140.dp
private val SCRIM_BOTTOM = 200.dp

/** The top bar's glyphs bring 12dp of their own: the page inset less that at its sides. */
private val GLYPH_PAD = 12.dp

/** How PlayerActivity joins the stream badges (" · "). */
private const val BADGE_SEPARATOR = " \u00B7 "

/** The centre row: 64 + 48 + 80 + 48 + 64 = 304dp (PlayerActivity.CENTRE_ROW_DP). */
private val SIDE = 64.dp
private val SIDE_GLYPH = 40.dp

/**
 * The side buttons' disc over the picture: the scheme's secondaryContainer at this strength (the
 * centre pool shades behind it), and the scrim's shade pool behind the centre row.
 */
private const val SIDE_DISC_ALPHA = 0.66f
private val CENTRE_POOL = 200.dp
private val CENTRE_GAP = 48.dp
private val PLAY = 80.dp

/** A key's focus: how much a control grows, and its tonal container's strength over the picture. */
private const val KEY_GROW = 1.08f
private const val KEY_FILL = 0.92f
private val PLAY_GLYPH = 40.dp
/** A control that can't act now (the side buttons, the deck's skips and "What was that?"): its container and ink at this strength. */
internal const val DISABLED_ALPHA = 0.4f

private val SEEK_ROW = 48.dp

/** The seek bar's focus ring: kept this far from the times at its sides, and inset from the row's top and bottom. */
private val BAR_RING_GAP = 6.dp
private val BAR_RING_INSET = 4.dp

/** How far the bubble may go past the bar's ends (over the times) before it stops. */
private val SCRUB_ROOM = 52.dp
private val FRAME_W = 128.dp

/** The actions: slots 64 to 120dp, at least 56dp tall; the pill behind the glyph 56 x 32dp. */
private val ACTION_ROW_INSET = 8.dp
private val ACTION_MIN_W = 64.dp
private val ACTION_MAX_W = 120.dp
private val ACTION_MIN_H = 56.dp
private val ACTION_PILL_W = 56.dp
private val ACTION_PILL_H = 32.dp
private val ACTION_GLYPH = 24.dp
private val ACTION_SIDE_PAD = 4.dp
private val ACTION_RISE = 12.dp
private val PILL_CORNER = 16.dp
private val PILL_PRESSED_CORNER = 10.dp

private val ERROR_MAX_W = 340.dp

/** Below this height (a phone on its side) the error card's two choices sit side by side. */
private val ERROR_COMPACT_H = 480.dp
private val ERROR_MAX_W_COMPACT = 440.dp

private val ERROR_CARD_MARGIN = 24.dp

/** The error card's cookie ([LumoraStateBadge]): smaller than a page's, smaller again on a short screen. */
private val ERROR_BADGE = 72.dp
private val ERROR_BADGE_COMPACT = 56.dp

/** Its light's reach (times the cookie): about gone by the card's top edge, which clips it. */
private const val ERROR_BADGE_POOL = 1f

/**
 * The even dim over the picture behind the error card: near-opaque, so the picture's letterbox
 * edges don't show as strips beside the card (round 2 critics); a trace of the art stays.
 */
private val ERROR_DIM = Color(0xE6000000)

/** The notice: 72dp above the picture's bottom (PlayerActivity.BANNER_MARGIN_DP), 24dp over a deck; at most 560dp wide. */
private val NOTICE_MARGIN = 72.dp
private val NOTICE_MARGIN_TABLETOP = 24.dp
private val NOTICE_MAX_W = 560.dp

/** The action row's cap on wide windows (six 120dp slots, so "Last channel" fits whole): centred under the transport. */
private val ACTION_ROW_MAX_W = 720.dp
private val NOTICE_MIN_H = 48.dp

/** The pill: 52dp tall, 32dp from the end, 96dp above the picture's bottom (PlayerActivity.PILL_MARGIN_DP). */
private val PILL_H = 52.dp
private val PILL_END = 32.dp
private val PILL_MARGIN = 96.dp
