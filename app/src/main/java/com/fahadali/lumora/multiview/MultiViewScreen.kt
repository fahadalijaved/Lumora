@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package com.fahadali.lumora.multiview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.LumoraLightTheme
import com.fahadali.lumora.ui.m3e.components.LumoraBarActionPill
import com.fahadali.lumora.ui.m3e.components.LumoraBarButton
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.rememberArt
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.lumoraGlow

/*
 * Multi-view's chrome in Material 3 Expressive (Compose over Views): the pictures stay PlayerViews
 * (SurfaceViews) laid out by TileGridLayout; over each tile a ComposeView draws its name, its sound
 * and close buttons, the loading indicator and the error card, and marks the tile with the sound
 * with Lumora light (the outer halo drawn by [MultiViewPage] in the gutters, a thin rim) and a
 * filled speaker (its selected state). The kit's header (tonal Back, Multi-view, Add in the action
 * pill) spans the grid in its own band above the tiles and fades out 3.5 s after the last tap. A
 * tile before its first picture shows its channel's logo in Lumora light ([TilePlaceholder]).
 * Always dark. Multi-view has no title, so its colour is Lumora's own warm light
 * ([LumoraLightTheme], as the list pages without a title colour): the sound's halo and rim, the
 * speaker disc and the loading indicators are amber, not the graphite fallback's white and grey
 * (round 2 critics: "no Lumora colour", "reads as the TV focus ring").
 */

/** The toolbar's state: shown or not (it hides 3.5 s after the last tap), and whether there is room to add. */
@Stable
class MultiViewBarUi {
    var shown by mutableStateOf(true)
    var canAdd by mutableStateOf(true)
}

/** One tile's state. [key] / [logo]: the channel's palette key and picture, for its glow's colour. */
@Stable
class MultiViewTileUi(val name: String, val key: String, val logo: String?) {
    private var _buffering by mutableStateOf(false)

    /**
     * The player is buffering. Its first end (buffering, then not) means the picture is coming up:
     * [started] turns on and the tile's placeholder gives way to the picture for good.
     */
    var buffering: Boolean
        get() = _buffering
        set(v) {
            if (_buffering && !v) started = true
            _buffering = v
        }

    /**
     * The player has got past its first buffering (it plays, or it failed). Until then the picture
     * is the PlayerView's black shutter, so the tile shows its channel instead ([TilePlaceholder]).
     */
    var started by mutableStateOf(false)
        private set
    var error by mutableStateOf(false)

    /** This tile's sound is the one heard. */
    var audio by mutableStateOf(false)

    /** Marked as the one with the sound (only with more than one tile). */
    var marked by mutableStateOf(false)

    /** On screen (not behind a maximised tile): nothing animates in a hidden tile. */
    var visible by mutableStateOf(true)
}

/** What a tile's chrome does. */
interface MultiViewTileActions {
    /** A tap (or its sound button): this tile's sound. */
    fun onSound()

    /** A double tap: maximise / restore. */
    fun onMaximise()
    fun onClose()

    /** The error card's Retry. */
    fun onRetry()
}

/**
 * The page's header: the kit's tonal Back circle, the page's name and how it works, Add a channel in
 * the kit's action pill ([LumoraBarButton], [LumoraBarActionPill]: the same components as every
 * page's top bar). It spans the grid exactly (the tiles' own outer edges, [edge] = the grid's
 * margin), so its ends line up with the first and last tile, in its own band above them
 * ([TOOLBAR_BAND_DP]: the grid lays no tile there), never over a picture or inside a tile's ring.
 */
@Composable
fun MultiViewToolbar(bar: MultiViewBarUi, edge: Dp, onBack: () -> Unit, onAdd: () -> Unit) = LumoraLightTheme {
    val motion = MaterialTheme.motionScheme
    Box(
        Modifier
            .fillMaxWidth()
            // The same insets the grid pads itself by (the status bar is hidden: only the cut-out's).
            .windowInsetsPadding(
                WindowInsets.navigationBars.union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
            .padding(horizontal = edge)
            .padding(top = edge + TOOLBAR_INSET)
            .height(TOOLBAR_H),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = bar.shown,
            enter = fadeIn(motion.defaultEffectsSpec()) + slideInVertically(motion.defaultSpatialSpec()) { -it / 2 },
            exit = fadeOut(motion.fastEffectsSpec()) + slideOutVertically(motion.fastSpatialSpec()) { -it / 2 },
        ) {
            // The kit's header (round 4: a grey pill of its own read as another app): the tonal back
            // circle, the page's title in the kit's SemiBold with how it works under it, and Add in
            // the grouped action pill, the same components as every other page's top bar.
            Row(
                Modifier.fillMaxWidth().height(TOOLBAR_H),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val back = remember { MutableInteractionSource() }
                LumoraBarButton(
                    LumoraIcons.back,
                    stringResource(R.string.back),
                    onClick = onBack,
                    interactionSource = back,
                    modifier = Modifier.keyRing(back, CircleShape),
                )
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text(
                        stringResource(R.string.multiview),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ToolbarHint()
                }
                LumoraBarActionPill {
                    ToolbarButton(LumoraIcons.add, stringResource(R.string.add_channel), enabled = bar.canAdd, onClick = onAdd)
                }
            }
        }
    }
}

/** From the grid's top edge to the toolbar, and from the toolbar to the tiles under it. */
private val TOOLBAR_INSET = 8.dp
private val TOOLBAR_H = 64.dp

/** The toolbar's band at the grid's top (TileGridLayout lays no tile there): inset + toolbar + inset. */
internal const val TOOLBAR_BAND_DP = 8 + 64 + 8

/**
 * How the page works, under its name: the full hint where it fits on one line, else the short one
 * (two lines at most). On the 384dp cover screen the full one was cut mid-verb, "double-tap to
 * enla…", and it is the only text that explains the page's two gestures (round 1 critics). Measured
 * once per width, before it is drawn: no frame shows the cut hint.
 */
@Composable
private fun ToolbarHint() {
    val full = stringResource(R.string.multiview_hint)
    val short = stringResource(R.string.multiview_hint_short)
    val style = MaterialTheme.typography.labelMedium
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val room = constraints.maxWidth
        val fits = remember(full, style, room) {
            !measurer.measure(full, style, maxLines = 1, constraints = Constraints(maxWidth = room)).hasVisualOverflow
        }
        Text(
            if (fits) full else short,
            style = style,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (fits) 1 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ToolbarButton(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        enabled = enabled,
        interactionSource = src,
        modifier = Modifier.keyRing(src, CircleShape),
    ) { Icon(icon, contentDescription = description) }
}

/**
 * A tile's chrome over its picture: a tap gives it the sound (after the double-tap wait), a double
 * tap maximises / restores it. The name and its buttons on a soft dark fade at the bottom; the
 * loading indicator while it buffers; the error card with Retry once it gave up. The rounded
 * corners are drawn over the picture in the page's colour ([multiViewPage]; a SurfaceView can't be
 * clipped), so every tile is a card of its own on the page.
 */
@Composable
fun MultiViewTile(tile: MultiViewTileUi, actions: MultiViewTileActions) = LumoraLightTheme {
    val src = remember { MutableInteractionSource() }
    val shape = TileShape
    val soundLabel = stringResource(R.string.cmv_sound_here)
    val cs = MaterialTheme.colorScheme
    // The M3E selected state is Lumora light, not an outlined box: the halo OUTSIDE the tile is
    // drawn by the page behind the grid ([MultiViewPage] with [MultiViewLight]; this ComposeView is
    // clipped to the tile, and the picture is a SurfaceView). Here only what lies inside the tile's
    // bounds: a thin rim (GlowEdge's 1.5dp) and the halo's share in the corners outside the curve
    // (the mask would otherwise cut dark notches into the light). No inner vignette: it made the
    // black picture look dirty.
    val lit by animateFloatAsState(
        if (tile.marked) 1f else 0f,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "tileLit",
    )
    Box(
        Modifier
            .fillMaxSize()
            .cornerMask(shape, multiViewPage(), cs.primary, lit)
            .semantics { selected = tile.marked }
            .combinedClickable(
                interactionSource = src,
                indication = null,
                onClickLabel = soundLabel,
                onDoubleClick = actions::onMaximise,
                onClick = actions::onSound,
            ),
    ) {
        // Before its first picture the tile is the shutter's black: it shows its channel in Lumora
        // light instead (round 4: three dead black cards). Drawn only until the player has started,
        // so it never covers the picture.
        if (!tile.started && !tile.error) {
            TilePlaceholder(tile, Modifier.fillMaxSize())
        }
        // One thing at the centre, never two at different centres (round 1 critics: the indicator
        // over the lifted logo plate read as two components crashed together). A stall over the
        // picture: the contained indicator at the centre. Before the first picture the centre is
        // the channel's plate, and its label bar says it is connecting.
        if (tile.error) {
            ErrorCard(actions, Modifier.align(Alignment.Center))
        } else if (tile.buffering && tile.visible && tile.started) {
            LumoraLoading(Modifier.align(Alignment.Center))
        }
        LabelBar(
            tile,
            actions,
            connecting = !tile.started && !tile.error && tile.buffering && tile.visible,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/**
 * A tile before its picture: a still pool of Lumora's light on the tile's card and the channel's
 * logo in a round tonal plate (its initial without one). Static: nothing animates or is drawn per
 * frame. The logo is the channel's own small picture through Coil (LumoraApp's loader).
 */
@Composable
private fun TilePlaceholder(tile: MultiViewTileUi, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val pool = cs.primary
    val card = cs.surfaceContainerHigh
    Box(
        modifier.drawWithCache {
            val r = maxOf(size.minDimension * 0.8f, size.maxDimension * 0.55f)
            val light = Brush.radialGradient(
                0f to pool.copy(alpha = PLACEHOLDER_POOL),
                0.55f to pool.copy(alpha = PLACEHOLDER_POOL * 0.3f),
                1f to Color.Transparent,
                center = size.center,
                radius = r,
            )
            onDrawBehind {
                drawRect(card)
                drawRect(light)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        // Lifted a little above the centre: the label bar takes the tile's bottom.
        val logo = rememberArt(tile.logo, LOGO_PX, LOGO_PX)
        Box(
            Modifier
                .padding(bottom = 24.dp)
                .size(LOGO_PLATE)
                .clip(CircleShape)
                .background(cs.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            if (logo != null) {
                Image(
                    logo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(14.dp),
                )
            } else {
                Text(
                    tile.name.trim().take(1).uppercase(),
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.primary,
                )
            }
        }
    }
}

/**
 * The tile's name and its buttons. [connecting]: before the first picture, the bare M3E indicator
 * after the name (the centre is the channel's plate then).
 */
@Composable
private fun LabelBar(tile: MultiViewTileUi, actions: MultiViewTileActions, connecting: Boolean, modifier: Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .drawWithCache {
                val fade = Brush.verticalGradient(0f to Color.Transparent, 1f to LabelFade)
                onDrawBehind { drawRect(fade) }
            }
            // Inset from the tile's rounded corners and its 3dp rim: the heard tile's filled speaker
            // sat on the rim and spilled past the corner's curve at 4dp (round 4). Every tile has the
            // same insets, so the speakers and names line up from tile to tile.
            .padding(start = LABEL_INSET, end = LABEL_INSET, top = 12.dp, bottom = LABEL_INSET),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val sound = remember { MutableInteractionSource() }
        val cs = MaterialTheme.colorScheme
        // The heard tile's speaker is a filled primary disc (selected); the muted ones stay plain.
        // The disc is 32dp inside the 40dp button (round 1 critics: a 40dp filled container sat on
        // the rim at the corner and crowded the name), so every speaker keeps the same slot and
        // centre, and the disc has the same clear space to the rim and to the name as a plain glyph.
        IconButton(
            onClick = actions::onSound,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.iconButtonColors(contentColor = if (tile.audio) cs.onPrimary else White70),
            interactionSource = sound,
            modifier = Modifier.size(40.dp).keyRing(sound, CircleShape),
        ) {
            Box(
                Modifier
                    .size(SPEAKER_DISC)
                    .then(if (tile.audio) Modifier.background(cs.primary, CircleShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (tile.audio) LumoraIcons.volume else LumoraIcons.mute,
                    contentDescription = stringResource(if (tile.audio) R.string.cmv_sound_on else R.string.cmv_sound_here),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Text(
            tile.name,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 8.dp, end = 4.dp),
        )
        if (connecting) {
            // The glyphs' size beside them (the shapes fill ~80% of the box), in the light's primary.
            LumoraLoading(Modifier.padding(end = 4.dp), contained = false, size = CONNECTING)
        }
        val close = remember { MutableInteractionSource() }
        IconButton(
            onClick = actions::onClose,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
            interactionSource = close,
            modifier = Modifier.size(40.dp).keyRing(close, CircleShape),
        ) { Icon(LumoraIcons.close, contentDescription = stringResource(R.string.close), modifier = Modifier.size(20.dp)) }
    }
}

/** "Can't play this channel" and Retry (the tile gave up after its retries). */
@Composable
private fun ErrorCard(actions: MultiViewTileActions, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainerHigh,
        contentColor = cs.onSurface,
        modifier = modifier.padding(16.dp).widthIn(max = 280.dp),
    ) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(LumoraIcons.error, contentDescription = null, tint = cs.error, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.playback_error),
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            val src = remember { MutableInteractionSource() }
            val shapes = ButtonDefaults.shapes()
            FilledTonalButton(
                onClick = actions::onRetry,
                shapes = shapes,
                interactionSource = src,
                modifier = Modifier.keyRing(src, shapes.shape),
            ) {
                Icon(LumoraIcons.refresh, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.retry), maxLines = 1)
            }
        }
    }
}

/** The empty slot while there is room: Add channel (opens the channel picker). */
@Composable
fun MultiViewAddSlot(onAdd: () -> Unit) = LumoraLightTheme {
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val shape = TileShape
    Box(
        Modifier
            .fillMaxSize()
            .lumoraGlow(shape, src, color = cs.primary, inner = true)
            .clip(shape)
            .background(cs.surfaceContainerHigh)
            .clickable(interactionSource = src, indication = ripple(), onClick = onAdd),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(cs.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(LumoraIcons.add, contentDescription = null, tint = cs.onSecondaryContainer, modifier = Modifier.size(32.dp)) }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.add_channel), style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        }
    }
}

/**
 * The page behind the tiles: a dark M3 container, not black, so each tile (a black picture with
 * rounded corners) reads as its own card with a gutter around it. [MultiViewPage] paints it.
 */
@Composable
fun multiViewPage(): Color = MaterialTheme.colorScheme.surfaceContainer

/**
 * Where the tile with the sound is, in the page's pixels (the grid and the page share the root's
 * origin), or null when no tile is marked. The host updates it after every grid layout.
 */
@Stable
class MultiViewLight {
    var bounds by mutableStateOf<IntRect?>(null)
}

/**
 * The page behind the grid (a View: the tiles' SurfaceViews sit over it). Under the tile with the
 * sound it lays a tile-shaped spot with the outer Lumora halo, in the page's primary (one role on
 * every tile, never a channel logo's colour): the tile covers the spot, so only the light around
 * it shows, in the gutters. The spot keeps its last place while the halo fades out.
 */
@Composable
fun MultiViewPage(light: MultiViewLight? = null) = LumoraLightTheme {
    Box(Modifier.fillMaxSize().background(multiViewPage())) {
        val now = light?.bounds
        var last by remember { mutableStateOf<IntRect?>(null) }
        if (now != null) last = now
        val b = now ?: last
        if (b != null) {
            val density = LocalDensity.current
            Box(
                Modifier
                    .offset { IntOffset(b.left, b.top) }
                    .size(with(density) { b.width.toDp() }, with(density) { b.height.toDp() })
                    .lumoraGlow(TileShape, selected = now != null, color = MaterialTheme.colorScheme.primary),
            )
        }
    }
}

/**
 * The page's colour outside [shape], drawn over everything under it (the picture's square corners).
 * Lit ([lit] > 0, the tile with the sound): the corners take the halo's colour at its strength next
 * to the outline, and a thin rim in [glow] follows the curve.
 */
private fun Modifier.cornerMask(shape: Shape, page: Color, glow: Color = Color.Unspecified, lit: Float = 0f): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val curve = Path().apply {
        when (outline) {
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Rectangle -> addRect(outline.rect)
            is Outline.Generic -> addPath(outline.path)
        }
    }
    val mask = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(Offset.Zero, size))
        addPath(curve)
    }
    val rim = TILE_RIM.toPx()
    // The rim's centre line: inset by half its width, so it lies just inside the outline.
    val rimPath = when (outline) {
        is Outline.Rounded -> Path().apply {
            val r = outline.roundRect
            addRoundRect(
                r.copy(
                    left = r.left + rim / 2, top = r.top + rim / 2, right = r.right - rim / 2, bottom = r.bottom - rim / 2,
                    topLeftCornerRadius = CornerRadius((r.topLeftCornerRadius.x - rim / 2).coerceAtLeast(0f)),
                    topRightCornerRadius = CornerRadius((r.topRightCornerRadius.x - rim / 2).coerceAtLeast(0f)),
                    bottomLeftCornerRadius = CornerRadius((r.bottomLeftCornerRadius.x - rim / 2).coerceAtLeast(0f)),
                    bottomRightCornerRadius = CornerRadius((r.bottomRightCornerRadius.x - rim / 2).coerceAtLeast(0f)),
                ),
            )
        }
        else -> curve
    }
    val stroke = Stroke(rim)
    // The halo's share in the corners outside the curve: a radial fall-off around each corner's
    // arc (its strength next to the curve, nothing a halo's reach away), so it carries on the light
    // the page draws round the tile. A flat fill there showed as square grey corners outside the
    // rounded rim (round 2 critics).
    val corners: List<Brush> = if (!glow.isSpecified || outline !is Outline.Rounded) emptyList() else {
        val r = outline.roundRect
        val reach = LumoraGlowDefaults.Halo.toPx()
        fun corner(radius: Float, cx: Float, cy: Float): Brush? {
            if (radius <= 0f) return null
            val outer = radius + reach
            return Brush.radialGradient(
                0f to glow.copy(alpha = CORNER_GLOW),
                radius / outer to glow.copy(alpha = CORNER_GLOW),
                1f to glow.copy(alpha = 0f),
                center = Offset(cx, cy),
                radius = outer,
            )
        }
        listOfNotNull(
            corner(r.topLeftCornerRadius.x, r.left + r.topLeftCornerRadius.x, r.top + r.topLeftCornerRadius.y),
            corner(r.topRightCornerRadius.x, r.right - r.topRightCornerRadius.x, r.top + r.topRightCornerRadius.y),
            corner(r.bottomLeftCornerRadius.x, r.left + r.bottomLeftCornerRadius.x, r.bottom - r.bottomLeftCornerRadius.y),
            corner(r.bottomRightCornerRadius.x, r.right - r.bottomRightCornerRadius.x, r.bottom - r.bottomRightCornerRadius.y),
        )
    }
    onDrawWithContent {
        drawContent()
        drawPath(mask, page)
        if (lit > 0f && glow.isSpecified) {
            // Each corner's gradient is clear long before the next corner: four fills, no overlap.
            corners.forEach { drawPath(mask, it, alpha = lit) }
            drawPath(rimPath, glow, alpha = RIM_ALPHA * lit, style = stroke)
        }
    }
}

/** A keyboard's or a remote's focus: a 2dp ring in the scheme's primary, only while keys are in use. */
@Composable
private fun Modifier.keyRing(interaction: InteractionSource, shape: Shape): Modifier {
    val focused by interaction.collectIsFocusedAsState()
    val keys = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    return if (focused && keys) border(2.dp, MaterialTheme.colorScheme.primary, shape) else this
}

internal val TileCorner = 16.dp

/** The thin rim on the tile with the sound (GlowEdge's selected width), under its halo. */
private val TILE_RIM = LumoraGlowDefaults.WIDE_DP.dp

/** The halo's strength in the masked corners (about where it starts, outside the outline). */
private const val CORNER_GLOW = 0.32f
private const val RIM_ALPHA = 0.9f
private val TileShape = RoundedCornerShape(TileCorner)
private val LabelFade = Color(0xB3000000)

/** The label bar's inset from the tile's edges: clear of the [TileCorner] curve and the [TILE_RIM]. */
private val LABEL_INSET = 12.dp

/** The heard tile's filled speaker disc, inside its 40dp button. */
private val SPEAKER_DISC = 32.dp

/** The label bar's loading indicator before a tile's first picture. */
private val CONNECTING = 28.dp
private val White70 = Color.White.copy(alpha = 0.7f)

/** A placeholder tile's pool of light at its centre, and its logo plate. */
private const val PLACEHOLDER_POOL = 0.18f
private val LOGO_PLATE = 72.dp
private const val LOGO_PX = 160
