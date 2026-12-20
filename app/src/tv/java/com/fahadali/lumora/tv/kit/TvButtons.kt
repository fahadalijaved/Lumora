@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.tv.kit

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.m3e.components.HaloTarget
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.lumoraGlow

/*
 * The TV's M3E buttons (TV wave 1, W1-LOOK). Every one: focus = lift ([TvLiftKind.BUTTON]) + the
 * Lumora glow in the page's (or the title's) colour; the M3E press morph on OK (a focused M3 button
 * takes DPAD_CENTER / ENTER as a press: its corners squish, the click lands on release); at least
 * 48dp tall; labels in the TV labelLarge. No white outline or white fill: the fills are the scheme's
 * roles (primary / onPrimary, secondaryContainer / onSecondaryContainer), which LumoraSchemes keeps
 * legible. Text on an accent fill is onPrimary, never white.
 *
 * [modifier] goes on the button itself (a focusRequester, a testTag or a key handler reach the
 * focused node), inside HaloTarget, so the halo hugs the visible pill. The lift sits on HaloTarget's
 * box, the button's outermost node, so its raised z-order counts among the button's siblings in a
 * Row or a LazyRow (the next button never covers the focused one's halo). No elevation (null: no
 * shadow layer in any state, the TV GPU rule).
 */

/** The TV buttons' sizes. */
object TvButtonDefaults {
    /** Buttons (M3E medium): 56dp tall. */
    val Height: Dp = 56.dp

    /** A dense place (a side sheet's footer): 48dp, the TV minimum. */
    val SmallHeight: Dp = 48.dp

    /** Icon buttons: a 56dp circle. */
    val IconButtonSize: Dp = 56.dp

    /** The glyph in an icon button. */
    val IconSize: Dp = 24.dp
}

/**
 * THE main action (Play / Resume / Continue S1 E3 / Play now): an M3E filled button in the scheme's
 * primary with onPrimary ink, the screen's ONE resting halo ([TvGlow.ACTION_REST]; over the moving
 * picture [overArt]: [TvGlow.ACTION_REST_OVER_ART]) that lights in full on focus, inside HaloTarget
 * (the halo hugs the visible pill). [restGlow] false where another action on the screen already
 * carries the resting halo. [glowColor]: a fixed glow (the title's art.glow where the scheme is not
 * the title's); Unspecified: the page glow.
 *
 * [fill]: the countdown (Up next's Play now): read in DRAW only, 0..1. The button is then the tonal
 * button (secondaryContainer) with the primary fill sweeping across it from the start, and the label
 * drawn twice, each copy clipped to its part (onPrimary on the fill, onSecondaryContainer on the
 * rest), so it reads all the way through. A State read inside [fill] redraws the button, never
 * recomposes it.
 */
@Composable
fun TvPlayButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = LumoraIcons.play,
    enabled: Boolean = true,
    overArt: Boolean = false,
    restGlow: Boolean = true,
    glowColor: Color = Color.Unspecified,
    fill: (() -> Float)? = null,
    height: Dp = TvButtonDefaults.Height,
    interactionSource: MutableInteractionSource? = null,
) {
    val cs = MaterialTheme.colorScheme
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val shapes = ButtonDefaults.shapesFor(height)
    val rest = when {
        !restGlow || !enabled -> 0f
        overArt -> TvGlow.ACTION_REST_OVER_ART
        else -> TvGlow.ACTION_REST
    }
    HaloTarget(Modifier.tvLift(TvLiftKind.BUTTON, src)) {
        Button(
            onClick = onClick,
            shapes = shapes,
            modifier = modifier
                .lumoraGlow(shapes.shape, src, color = glowColor, rest = rest, halo = TvGlow.ACTION, rim = false)
                .height(height),
            enabled = enabled,
            elevation = null,
            colors = if (fill == null) {
                ButtonDefaults.buttonColors()
            } else {
                ButtonDefaults.buttonColors(containerColor = cs.secondaryContainer, contentColor = cs.onPrimary)
            },
            contentPadding = if (fill == null) ButtonDefaults.contentPaddingFor(height, hasStartIcon = icon != null) else PaddingValues(0.dp),
            interactionSource = src,
        ) {
            if (fill == null) {
                ButtonLabel(label, icon, height)
            } else {
                CountdownFill(label, icon, height, fill, cs.primary, cs.onPrimary, cs.onSecondaryContainer)
            }
        }
    }
}

/** The countdown's sweep: the primary fill to [fill] of the width, the label once on each part. */
@Composable
private fun CountdownFill(
    label: String,
    icon: ImageVector?,
    height: Dp,
    fill: () -> Float,
    fillColor: Color,
    onFill: Color,
    onRest: Color,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val w = size.width * fill().coerceIn(0f, 1f)
                if (w > 0f) {
                    drawRect(fillColor, topLeft = Offset(if (rtl) size.width - w else 0f, 0f), size = size.copy(width = w))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // On the part still to fill.
        Row(
            Modifier
                .padding(ButtonDefaults.contentPaddingFor(height, hasStartIcon = icon != null))
                .drawWithContent {
                    val w = size.width * fill().coerceIn(0f, 1f)
                    if (w >= size.width) return@drawWithContent
                    clipRect(left = if (rtl) 0f else w, right = if (rtl) size.width - w else size.width) {
                        this@drawWithContent.drawContent()
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) { ButtonLabel(label, icon, height, onRest) }
        // On the fill (read once: TalkBack hears the label one time).
        Row(
            Modifier
                .padding(ButtonDefaults.contentPaddingFor(height, hasStartIcon = icon != null))
                .clearAndSetSemantics { }
                .drawWithContent {
                    val w = size.width * fill().coerceIn(0f, 1f)
                    if (w <= 0f) return@drawWithContent
                    clipRect(left = if (rtl) size.width - w else 0f, right = if (rtl) size.width else w) {
                        this@drawWithContent.drawContent()
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) { ButtonLabel(label, icon, height, onFill) }
    }
}

/** A button's glyph and label in the TV labelLarge ([color] Unspecified: the button's content colour). */
@Composable
private fun RowScope.ButtonLabel(label: String, icon: ImageVector?, height: Dp, color: Color = Color.Unspecified) {
    if (icon != null) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (color == Color.Unspecified) androidx.compose.material3.LocalContentColor.current else color,
            modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)),
        )
        Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(height)))
    }
    Text(label, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * A second action (Start over, My List, Mark watched, Trailer): an M3E filled tonal button
 * (secondaryContainer), lift + a [TvGlow.PILL] halo on focus, none at rest. [shapes]: a TvButtonGroup
 * piece's connected shapes; null: the pill that squishes on press.
 */
@Composable
fun TvTonalButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = TvButtonDefaults.Height,
    shapes: ButtonShapes? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val s = shapes ?: ButtonDefaults.shapesFor(height)
    HaloTarget(Modifier.tvLift(TvLiftKind.BUTTON, src)) {
        FilledTonalButton(
            onClick = onClick,
            shapes = s,
            modifier = modifier
                // The halo follows the pill's outline: a connected piece's halo takes its round end
                // (the glow reads one corner, and a smaller one left a dark notch at the round end).
                .lumoraGlow(if (shapes == null) s.shape else CircleShape, src, halo = TvGlow.PILL, rim = false)
                .height(height),
            enabled = enabled,
            elevation = null,
            contentPadding = ButtonDefaults.contentPaddingFor(height, hasStartIcon = icon != null),
            interactionSource = src,
        ) { ButtonLabel(label, icon, height) }
    }
}

/**
 * A quiet action (Cancel, Not now, Details): an M3E text button. Focused it takes a tonal fill
 * (surfaceContainerHighest, never white) with the lift and a [TvGlow.PILL] halo, so a focused text
 * button reads as clearly as the others from the sofa.
 */
@Composable
fun TvTextButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = TvButtonDefaults.Height,
    interactionSource: MutableInteractionSource? = null,
) {
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val shapes = ButtonDefaults.shapesFor(height)
    HaloTarget(Modifier.tvLift(TvLiftKind.BUTTON, src)) {
        TextButton(
            onClick = onClick,
            shapes = shapes,
            modifier = modifier
                .lumoraGlow(shapes.shape, src, halo = TvGlow.PILL, rim = false)
                .tvFocusFill(shapes.shape, src)
                .height(height),
            enabled = enabled,
            contentPadding = ButtonDefaults.contentPaddingFor(height, hasStartIcon = icon != null),
            interactionSource = src,
        ) { ButtonLabel(label, icon, height) }
    }
}

/**
 * An icon button: a small solid M3E circle that morphs to a squircle on press (the circle-squircle
 * morph lives only on these small solid buttons). Tonal (secondaryContainer) by default; [filled]:
 * primary with onPrimary (the player's play / pause). Lift + a [halo] glow on focus; [rest] above 0
 * for the one that is a screen's main action (the player's play / pause over the picture:
 * [TvGlow.ACTION_REST_OVER_ART] with [TvGlow.ACTION]). [content]: the glyph (a morphing play / pause
 * painter, or an Icon at [TvButtonDefaults.IconSize]).
 */
@Composable
fun TvIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
    size: Dp = TvButtonDefaults.IconButtonSize,
    rest: Float = 0f,
    halo: Dp = TvGlow.PILL,
    glowColor: Color = Color.Unspecified,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val shapes = IconButtonShapes(IconButtonDefaults.mediumRoundShape, IconButtonDefaults.mediumPressedShape)
    val m = modifier
        .lumoraGlow(shapes.shape, src, color = glowColor, rest = if (enabled) rest else 0f, halo = halo, rim = false)
        .size(size)
    HaloTarget(Modifier.tvLift(TvLiftKind.BUTTON, src)) {
        if (filled) {
            FilledIconButton(onClick = onClick, shapes = shapes, modifier = m, enabled = enabled, interactionSource = src, content = content)
        } else {
            FilledTonalIconButton(onClick = onClick, shapes = shapes, modifier = m, enabled = enabled, interactionSource = src, content = content)
        }
    }
}

/** [TvIconButton] with a Material Symbol: [icon] at [TvButtonDefaults.IconSize], read as [contentDescription]. */
@Composable
fun TvIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
    size: Dp = TvButtonDefaults.IconButtonSize,
    rest: Float = 0f,
    halo: Dp = TvGlow.PILL,
    glowColor: Color = Color.Unspecified,
    interactionSource: MutableInteractionSource? = null,
) {
    TvIconButton(onClick, modifier, enabled, filled, size, rest, halo, glowColor, interactionSource) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(TvButtonDefaults.IconSize))
    }
}

/**
 * One piece of a [TvButtonGroup]. [key]: the action it stands for (a relabel keeps the same piece,
 * and its focus). [interactionSource]: the piece's own source (null: one is made).
 */
@Immutable
class TvGroupButton(
    val key: Any,
    val label: String,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
    val interactionSource: MutableInteractionSource? = null,
)

/**
 * An M3E CONNECTED button group of tonal actions (the title page's Start over / My List / Mark
 * watched / Trailer): pieces 2dp apart, the ends round and the inner corners small, each corner
 * squishing on press (M3E's connected press shapes). Each piece is a [TvTonalButton]: focused, it
 * lifts above its neighbours with its halo. Pieces are keyed by [TvGroupButton.key], so a relabel
 * (My List -> In My List) keeps the same node and its focus. [pieceModifier]: per piece (a
 * focusRequester, a testTag).
 */
@Composable
fun TvButtonGroup(
    buttons: List<TvGroupButton>,
    onClick: (TvGroupButton) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = TvButtonDefaults.Height,
    pieceModifier: (TvGroupButton) -> Modifier = { Modifier },
) {
    val leading = ButtonGroupDefaults.connectedLeadingButtonShapes()
    val middle = ButtonGroupDefaults.connectedMiddleButtonShapes()
    val trailing = ButtonGroupDefaults.connectedTrailingButtonShapes()
    val count = buttons.size
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        buttons.forEachIndexed { i, b ->
            key(b.key) {
                val shapes = when {
                    count == 1 -> null
                    i == 0 -> ButtonShapes(leading.shape, leading.pressedShape)
                    i == count - 1 -> ButtonShapes(trailing.shape, trailing.pressedShape)
                    else -> ButtonShapes(middle.shape, middle.pressedShape)
                }
                TvTonalButton(
                    label = b.label,
                    onClick = { onClick(b) },
                    modifier = pieceModifier(b),
                    icon = b.icon,
                    enabled = b.enabled,
                    height = height,
                    shapes = shapes,
                    interactionSource = b.interactionSource,
                )
            }
        }
    }
}
