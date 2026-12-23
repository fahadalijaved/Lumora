@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.m3e.components

import android.graphics.drawable.Drawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.fragment.app.FragmentActivity
import androidx.graphics.shapes.Morph
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.findActivity
import kotlin.math.roundToInt

/**
 * One button of the top bar: a menu action ([icon], a Material Symbol; else [drawable] tinted), or
 * the profile ([avatar]: [drawable] is its own picture and keeps its colours; [tint] is the
 * profile's own colour pair, top-left to bottom-right, painted under a character or an initial
 * drawn without its tile; null for a photo, which covers the shape whole).
 */
@Stable
class TopBarItem(
    val key: Int,
    val title: String,
    val icon: ImageVector?,
    val drawable: Drawable?,
    val avatar: Boolean = false,
    val tint: Pair<Int, Int>? = null,
)

/**
 * What the top bar shows (the shell's ShellTopStrip owns it, from MainActivity's ShellTopBarModel;
 * the composables only read it).
 * - [nav]: the back button on the start side;
 * - [items]: the actions on the end side, in order;
 * - [anchor]: the profile the actions fold into (hero pages), drawn last;
 * - [expanded]: the actions are out ([snapToken] bumps make the next change jump, no animation);
 * - [vibrant]: the bar floats over art (hero pages): its host gives it a dark scheme;
 * - [download] on the button keyed [ringKey]: a wavy progress ring;
 * - [alphas]: per-button alpha set from the View side (the profile flight hides the landing spot).
 */
@Stable
class TopBarState {
    var nav by mutableStateOf<TopBarItem?>(null)
    var items by mutableStateOf<List<TopBarItem>>(emptyList())
    var more by mutableStateOf<TopBarItem?>(null)
    var anchor by mutableStateOf<TopBarItem?>(null)
    var foldable by mutableStateOf(false)
    var expanded by mutableStateOf(true)
    var snapToken by mutableIntStateOf(0)
    var snap = false
    var vibrant by mutableStateOf(false)
    var download by mutableStateOf<Float?>(null)
    var ringKey by mutableStateOf<Int?>(null)
    val alphas = mutableStateMapOf<Int, Float>()
}

/** Where a button was placed, in the ComposeView's pixels (the profile flight's landing spot). */
typealias OnButtonPlaced = (key: Int, left: Int, top: Int, right: Int, bottom: Int) -> Unit

/** The avatar's hairline ring: white 10%. */
private val AvatarHairline = Color.White.copy(alpha = 0.10f)

/** The bar's height: 52dp, buttons 44dp inside it (4dp around). */
val TopBarHeight: Dp = 52.dp
private val ButtonSize = 44.dp
/** An action's tonal container inside its [ButtonSize] spot. */
private val ActionSize = 40.dp
private val Inset = 4.dp

/** The bar's container and content colours. */
@Immutable
class BarColors(val container: Color, val content: Color)

/**
 * One tonal container for every bar, from the scheme: surfaceContainerHigh with onSurface icons.
 * Not the vibrant toolbar colours (primaryContainer): in the 2025 spec they came out a light grey
 * pill with dark icons over a dark page, or the title's raw accent (an orange back button on one
 * title, a grey one on the next). Lumora is always dark.
 * On a page on the title's light ([LocalLumoraFieldTints]) the field's tonal action, as the page's
 * own tonal buttons (round 4 critics: neutral discs over the field-tinted rows).
 */
@Composable
fun barColors(): BarColors {
    val s = MaterialTheme.colorScheme
    val tints = LocalLumoraFieldTints.current
    return BarColors(tints?.action ?: s.surfaceContainerHigh, s.onSurface)
}

/**
 * The field tints of the shell's sub pages (the movie / series categories and the TV guide: the
 * strip's back is on, [active]), which stand on the title's light: the activity's LumenHost palette
 * (the one those pages put into it while shown, the field's) at its dark page roles, as the pages'
 * own cards and buttons ([LumoraFieldTints]). The shell's chrome is a composition of its own, so it
 * never sees the page's [LocalLumoraFieldTints] (round 4 critics: the guide's back chip was a
 * grey-brown #302824 disc over the maroon page). Null on every other page and with Living art off:
 * the scheme's containers, as before. Read only while [active]; worked out once per palette.
 */
@Composable
private fun subPageTints(active: Boolean): LumoraFieldTints? {
    val context = LocalContext.current
    val living = remember(context) { LumoraPrefs.livingArt(context) }
    val host = remember(context) { (context.findActivity() as? FragmentActivity)?.let { LumenHost.of(it) } }
    val palette = if (active && living) host?.palette?.collectAsStateWithLifecycle()?.value else null
    val nightMode = com.fahadali.lumora.ui.m3e.isNight()
    return remember(palette, nightMode) { palette?.let { LumoraFieldTints.of(it.page(nightMode)) } }
}

/**
 * A sub page's field tint ([target]) eased in on the motion scheme's effects spring when the palette
 * changes, at once the first time. Only for the field tints: the scheme's own containers follow the
 * chrome's host fade frame by frame and are used as they are (a spring would lag behind that fade).
 */
@Composable
private fun followColor(target: Color, label: String): Color =
    animateColorAsState(target, MaterialTheme.motionScheme.defaultEffectsSpec(), label = label).value

/** The back button's size (an M3 icon button's 48dp target), centred in the 52dp row. */
val BackButtonSize: Dp = 48.dp

/**
 * The start side: the back button, the same everywhere: an M3E FilledTonalIconButton (48dp, the
 * Material arrow) on the scheme's surfaceContainerHigh, squishing on press. Never the accent fill.
 * On the shell's sub pages on the title's light ([subPageTints]) the field's tonal action, the tone
 * of the page's own tonal buttons (the guide's category button, the pages' menus).
 */
@Composable
fun TopBarStart(state: TopBarState, onClick: (Int) -> Unit, onPlaced: OnButtonPlaced) {
    val nav = state.nav ?: return
    val base = barColors()
    val field = subPageTints(active = true)
    val colors = if (field != null) BarColors(followColor(field.action, "backChip"), base.content) else base
    val a = state.alphas[nav.key] ?: 1f
    Box(Modifier.size(TopBarHeight), contentAlignment = Alignment.Center) {
        FilledTonalIconButton(
            onClick = { onClick(nav.key) },
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = colors.container,
                contentColor = colors.content,
            ),
            modifier = Modifier
                .size(BackButtonSize)
                .placed(nav.key, onPlaced)
                .graphicsLayer { alpha = a },
        ) {
            val v = nav.icon
            if (v != null) Icon(v, contentDescription = nav.title, modifier = Modifier.size(24.dp))
            else nav.drawable?.let { d ->
                Icon(remember(d) { DrawablePainter(d) }, contentDescription = nav.title, modifier = Modifier.size(24.dp))
            }
        }
    }
}

/**
 * The end side: an M3E floating toolbar with the actions, and on hero pages the profile as its
 * anchor. Folded, only the profile shows (a 52dp cookie, no container: nothing frames the face);
 * opening, the container grows out of it toward the start on the expressive spatial spring, the
 * avatar settles to 44dp (keeping its cookie), and the actions (tonal) arrive one by one
 * from the avatar outward. Folding is the same motion backwards. One [Animatable], so a tap
 * mid-way turns it around from where it is.
 */
@Composable
fun TopBarEnd(
    state: TopBarState,
    onClick: (Int) -> Unit,
    onLongClick: (Int) -> Unit,
    onPlaced: OnButtonPlaced,
) {
    val anchor = state.anchor
    val items = state.items
    if (anchor == null && items.isEmpty()) return
    val open = !state.foldable || state.expanded
    val t = remember { Animatable(if (open) 1f else 0f) }
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(open, state.snapToken) {
        val target = if (open) 1f else 0f
        if (state.snap) t.snapTo(target) else t.animateTo(target, spatial)
    }
    // On the shell's sub pages (the back is on) on the title's light: the open toolbar in the
    // field's raised tone and its buttons in the field's tonal action, one family with the back chip
    // and the page's cards ([subPageTints]); elsewhere the scheme's containers, as before.
    val field = subPageTints(active = state.nav != null)
    val base = barColors()
    val colors = if (field != null) BarColors(followColor(field.raised, "toolbar"), base.content) else base
    val actionFill = if (field != null) followColor(field.action, "toolbarAction") else MaterialTheme.colorScheme.secondaryContainer
    val actionInk = if (field != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSecondaryContainer
    // The fold spring [t] is read only in the layout, layer and draw lambdas below (W5-TOPFADE):
    // folding and opening relayout and redraw the bar, they never recompose it. Composition only
    // hears when the actions are fully folded away (for TalkBack), twice per fold at most.
    val folding = state.foldable && anchor != null
    val foldedAwayState = remember { derivedStateOf { t.value.coerceIn(0f, 1f) == 0f } }
    val foldedAway = foldedAwayState.value
    // ONE top treatment (the owner, 2026-10-31): the avatar never has a shade of its own over the
    // shell's protection. Its container is only the open toolbar's (it grows in with [t]); folded,
    // or with nothing to fold out, the avatar stands alone on the protection. Rows without a profile
    // (a page's actions only) keep the floating toolbar's container.
    val container = colors.container
    val foldable = state.foldable
    Row(
        Modifier
            .height(TopBarHeight)
            .drawBehind {
                val containerAlpha = when {
                    anchor == null -> 1f
                    foldable -> t.value.coerceIn(0f, 1f)
                    else -> 0f
                }
                if (containerAlpha > 0f) {
                    drawRoundRect(
                        container.copy(alpha = container.alpha * containerAlpha),
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                }
            }
            // The container's side room, as [t] opens it (the padding modifier, measured in layout).
            .layout { m, c ->
                val k = if (anchor != null) (if (foldable) t.value.coerceIn(0f, 1f) else 0f) else 1f
                val side = (Inset * k).roundToPx()
                val p = m.measure(c.offset(horizontal = -2 * side))
                layout(c.constrainWidth(p.width + 2 * side), c.constrainHeight(p.height)) { p.place(side, 0) }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!open) state.more?.let { BarButton(it, actionFill, actionInk, state, onClick, onPlaced) }
        if (items.isNotEmpty()) {
            // The actions' strip, as wide as [t] lets it be, anchored at its end (by the avatar).
            Row(
                Modifier
                    .clipToBounds()
                    .layout { m, c ->
                        val p = m.measure(c.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity))
                        val shown = if (folding) t.value.coerceIn(0f, 1f) else 1f
                        val w = (p.width * shown).roundToInt()
                        layout(w, p.height) { p.place(w - p.width, 0) }
                    }
                    .semantics { if (foldedAway) hideFromAccessibility() },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val n = items.size
                items.forEachIndexed { i, item ->
                    // Nearest the avatar first: each one comes in over the last part of the open.
                    Box(Modifier.graphicsLayer {
                        val k = if (folding) (t.value * 1.6f - 0.6f - 0.12f * (n - 1 - i)).coerceIn(0f, 1.05f) else 1f
                        alpha = k.coerceIn(0f, 1f)
                        scaleX = 0.6f + 0.4f * k
                        scaleY = scaleX
                    }) {
                        BarButton(item, actionFill, actionInk, state, onClick, onPlaced)
                    }
                }
            }
        }
        if (anchor != null) {
            // Folded the avatar is the 52dp cookie, open it settles to 44dp: measured in layout.
            val sizing = if (foldable) {
                Modifier.layout { m, c ->
                    val px = lerp(TopBarHeight, ButtonSize, t.value.coerceIn(0f, 1f)).roundToPx()
                    val p = m.measure(c.constrain(androidx.compose.ui.unit.Constraints.fixed(px, px)))
                    layout(p.width, p.height) { p.place(0, 0) }
                }
            } else Modifier.size(ButtonSize)
            // The avatar keeps its cookie in every state (round 3 critics: it turned into a plain
            // circle inside the open bar, the same control changing shape between states).
            // Its ring's wave is worked out for the size it rests at folded (the fold's frames never change it).
            Avatar(anchor, sizing, ringBox = if (foldable) TopBarHeight else ButtonSize, morph = 0f, state, onClick, onLongClick, onPlaced)
        }
    }
}

/** An action: an M3E icon button whose shape squishes on press (IconButtonDefaults.shapes()). */
@Composable
private fun BarButton(
    item: TopBarItem,
    fill: Color,
    ink: Color,
    state: TopBarState,
    onClick: (Int) -> Unit,
    onPlaced: OnButtonPlaced,
) {
    if (item.avatar) {
        Avatar(item, Modifier.size(ButtonSize), ringBox = ButtonSize, morph = 0f, state, onClick, {}, onPlaced)
        return
    }
    val a = state.alphas[item.key] ?: 1f
    // With the download ring round it (no profile on the strip: the ring falls to the last action),
    // the tonal button steps inside the ring's room on the spatial spring, as the avatar's face does:
    // the wave never runs over its container.
    val ringOn = state.ringKey == item.key && state.download != null
    val face by animateDpAsState(
        if (ringOn) ButtonSize - LumoraDownloadIndicatorDefaults.RingRoom * 2 else ActionSize,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "actionRingFace",
    )
    Box(
        Modifier
            .size(ButtonSize)
            .placed(item.key, onPlaced)
            .graphicsLayer { alpha = a },
        contentAlignment = Alignment.Center,
    ) {
        // Every action says what it is: its name in an M3 plain tooltip on long-press (and to TalkBack).
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
            tooltip = { PlainTooltip { Text(item.title) } },
            state = rememberTooltipState(),
        ) {
            // A tonal M3E icon button in the page's (the title's) scheme, like the hero's My List and
            // Details right under it (round 3 critics: bare grey glyphs on a flat neutral pill).
            // 40dp inside its 44dp spot, so neighbours keep air between their containers.
            FilledTonalIconButton(
                onClick = { onClick(item.key) },
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(face),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = fill,
                    contentColor = ink,
                ),
            ) {
                val glyph = minOf(24.dp, face * ACTION_GLYPH_SHARE)
                val v = item.icon
                if (v != null) Icon(v, contentDescription = item.title, modifier = Modifier.size(glyph))
                else item.drawable?.let { d ->
                    Icon(remember(d) { DrawablePainter(d) }, contentDescription = item.title, modifier = Modifier.size(glyph))
                }
            }
        }
        Ring(item.key, state, ButtonSize)
    }
}

/**
 * The profile: its own picture (photo or character on its colours), clipped to a shape that morphs
 * from the 9-sided cookie ([morph] 0, folded on its own) to a circle (1, inside the open bar) and
 * squishes toward the cookie while pressed. No ripple and no ring around the face (the press
 * squish is the feedback; CLAUDE.md "Pressed states"), only its 1dp hairline. A hidden button (the
 * profile flight's landing spot, alpha 0 from the shell) settles in with a small spring when shown again.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Avatar(
    item: TopBarItem,
    sizing: Modifier,
    /** The size its download ring rests at ([Ring]). */
    ringBox: Dp,
    morph: Float,
    state: TopBarState,
    onClick: (Int) -> Unit,
    onLongClick: (Int) -> Unit,
    onPlaced: OnButtonPlaced,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        if (pressed) 1f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "avatarPress",
    )
    // For what doesn't draw a shape of its own (an IPTV initial, no picture yet).
    val shapes = remember { Morph(MaterialShapes.Cookie9Sided, MaterialShapes.Circle) }
    val progress = (morph - 0.7f * press).coerceIn(0f, 1f)
    val shape = remember(progress) { MorphShape(shapes, progress) }
    val a = state.alphas[item.key] ?: 1f
    val landing = remember { Animatable(1f) }
    var was by remember { mutableFloatStateOf(a) }
    val settle = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(a) {
        if (was < 0.5f && a >= 1f) {
            landing.snapTo(0.9f)
            landing.animateTo(1f, settle)
        }
        was = a
    }
    Box(
        Modifier
            .then(sizing)
            .placed(item.key, onPlaced)
            .graphicsLayer {
                alpha = a
                val s = landing.value * (1f - 0.06f * press)
                scaleX = s
                scaleY = s
            }
            .semantics(mergeDescendants = true) { contentDescription = item.title }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = { onClick(item.key) },
                onLongClick = { onLongClick(item.key) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val ringOn = state.ringKey == item.key && state.download != null
        // The face makes room for the ring and takes it back on the spatial spring: the ring comes
        // and goes with the download pill (it steps back while the pill says the same), so a jump
        // here would show on every scroll past Home's first screen. The room is the ring's stroke,
        // its wave's depth and a gap (LumoraDownloadIndicatorDefaults.RingRoom): with 5dp the
        // troughs ran into the 9-sided cookie (round 1 critics).
        // A SPATIAL spring overshoots at both ends, so on the way back to 0.dp it goes a hair
        // NEGATIVE, and Compose's padding throws on that ("Padding must be non-negative"): the app
        // died every time a download was added or removed (2026-12-20). Clamp what feeds a padding
        // or a size; the clamped sliver is invisible.
        val padRaw by animateDpAsState(
            if (ringOn) LumoraDownloadIndicatorDefaults.RingRoom else 0.dp,
            MaterialTheme.motionScheme.fastSpatialSpec(),
            label = "avatarRingPad",
        )
        val pad = padRaw.coerceAtLeast(0.dp)
        if (!item.avatar) {
            // No picture yet (no playlist, a photo that didn't decode): the Person symbol on a tonal
            // container in the same shape, never the bare glyph stretched over the whole button.
            val fill = MaterialTheme.colorScheme.surfaceContainerHighest
            val glyph = MaterialTheme.colorScheme.onSurface
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .clip(shape)
                    .drawBehind { drawRect(fill) }
                    .border(1.dp, AvatarHairline, shape),
                contentAlignment = Alignment.Center,
            ) {
                val v = item.icon
                if (v != null) Icon(v, contentDescription = null, tint = glyph, modifier = Modifier.size(24.dp))
                else item.drawable?.let { d ->
                    Icon(remember(d) { DrawablePainter(d) }, contentDescription = null, tint = glyph, modifier = Modifier.size(24.dp))
                }
            }
        } else item.drawable?.let { d ->
            ProfileFace(d, item.tint, shape, Modifier.fillMaxSize().padding(pad), press = press, glow = true)
        }
        Ring(item.key, state, ringBox)
    }
}

/**
 * A profile's face in [shape]: its own colour ([tint], the profile's tile, W4-PROFILE) under its
 * picture ([drawable]: a character or an initial drawn without its tile, or a photo that covers the
 * shape whole), and the avatar's ring (DESIGN_ONE_SYSTEM 4: a 1dp white-10% hairline, no glow).
 * Shared by the strip's avatar and the profile FAB (ShellProfileFab).
 *
 * An IPTV playlist's initial takes the playlist's own colour too (StremioProfiles.PALETTE by its id,
 * MainActivity.profileTint), as Settings' card paints it (SettingsEnv.letterAvatar): one profile,
 * one colour, in the strip, the FAB and Settings alike (W4-PROFILE review).
 */
@Composable
fun ProfileFace(
    drawable: Drawable,
    tint: Pair<Int, Int>?,
    shape: androidx.compose.ui.graphics.Shape,
    modifier: Modifier = Modifier,
    /** A finger on it (a profile's own picture morphs its own shape). */
    press: Float = 0f,
    /** The page's light behind it. */
    glow: Boolean = false,
) {
    val own = remember(drawable) { ownPicture(drawable) }
    if (own != null) {
        // A profile's picture draws its whole self: nothing is painted under it, and nothing cuts it.
        // With its light it stands a little in: a clover fills its whole box, and touched the button beside it.
        Box(if (glow) modifier.padding(3.dp) else modifier, contentAlignment = Alignment.Center) {
            if (glow) Box(
                Modifier.fillMaxSize().padding(5.dp).lumoraGlow(androidx.compose.foundation.shape.CircleShape, color = Color(own.light), rest = 0.8f, halo = 13.dp, rim = false),
            )
            Box(
                Modifier.fillMaxSize().drawBehind {
                    drawIntoCanvas { c ->
                        own.press = press
                        own.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                        own.draw(c.nativeCanvas)
                    }
                },
            )
        }
        return
    }
    val painter = remember(drawable) { DrawablePainter(drawable) }
    // A profile's own colour, as it is everywhere else (the picker, Settings' card, the profile
    // flight, the FAB's closed fill): untoned, so one profile never shows two colours and the flight
    // lands on the same colour it took off with (W4-PROFILE review).
    val fill = profileFaceFill(tint)
    val brush = remember(fill) {
        fill?.let { (top, bottom) -> androidx.compose.ui.graphics.Brush.linearGradient(listOf(top, bottom)) }
    }
    Box(
        modifier
            .clip(shape)
            .drawBehind {
                if (brush != null) drawRect(brush)
                with(painter) { draw(this@drawBehind.size) }
            }
            .border(1.dp, AvatarHairline, shape),
    )
}

/** [d] as the picture a profile draws for itself (unwrapped first), or null: an initial or a symbol, which its host paints under and cuts. */
fun ownPicture(d: Drawable?): com.fahadali.lumora.ui.main.AvatarDrawable? {
    var raw: Drawable? = d
    while (raw is android.graphics.drawable.DrawableWrapper) raw = raw.drawable
    return (raw as? com.fahadali.lumora.ui.main.AvatarDrawable)?.takeIf { !it.isLetter }
}

/**
 * The colour pair under a profile's face (top-left, bottom-right): the profile's own [tint], raw
 * (a character's tile, an IPTV playlist's colour), null for a photo. A host painting the face's
 * container (the FAB's closed fill) takes the first colour, so the face and its container never
 * differ, and nothing is toned toward the page's scheme (the picker, Settings' card and the profile
 * flight paint the same raw colour).
 */
fun profileFaceFill(tint: Pair<Int, Int>?): Pair<Color, Color>? =
    tint?.let { Color(it.first) to Color(it.second) }

/**
 * The download ring around the button keyed [key], while one runs and nothing else on the page says
 * it (MainActivity drops it while the download pill speaks: DownloadPillRules.profileRing): the
 * kit's [LumoraDownloadProfileRing], the pill lead's own wave (its stroke, wavelength and depth, held
 * still: nothing redraws between two updates), fading in and out and keeping its last percent while
 * it fades. [box]: the size the button rests at.
 */
@Composable
private fun Ring(key: Int, state: TopBarState, box: Dp) {
    LumoraDownloadProfileRing(
        fraction = if (state.ringKey == key) state.download else null,
        box = box,
        modifier = Modifier.fillMaxSize(),
    )
}

/** An action's glyph as a share of its container while the download ring narrows it (24dp at 40dp). */
private const val ACTION_GLYPH_SHARE = 0.66f

private fun Modifier.placed(key: Int, onPlaced: OnButtonPlaced): Modifier = onGloballyPositioned { c ->
    val p = c.positionInRoot()
    val l = p.x.roundToInt()
    val t = p.y.roundToInt()
    onPlaced(key, l, t, l + c.size.width, t + c.size.height)
}
