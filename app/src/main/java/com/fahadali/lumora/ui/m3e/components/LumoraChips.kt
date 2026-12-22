@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastForEach
import com.fahadali.lumora.ui.m3e.lumoraAccent
import kotlin.math.max
import kotlin.math.min

/** The colours of [LumoraFilterChip]: tonal, never outlined. */
object LumoraChipDefaults {
    /**
     * ONE chip height for a page's chips (round 1 critics: Search stacked 40dp mood chips, 32dp
     * filter chips and 32dp genre chips within 250dp): the mood chips' height, which the filter and
     * tag chips beside them take too ([LumoraTagChip], Search's drop-down chips).
     */
    val Height: Dp = 40.dp

    /**
     * Not selected: surfaceContainerHigh with onSurfaceVariant ink; selected: a TONAL accent fill
     * ([lumoraAccent]: the title's primary, Lumora's amber without one, at [SELECTED_TINT] over surfaceContainerHighest, Search / Discover's recipe) with
     * a label that reads on it at 4.5:1 or more ([legibleTonal]: onSurface, else white, the tint
     * stepping down until one passes; round 1 critics measured 4.3:1 on an olive fill). The
     * drop-down arrow is the label's ink (chrome is monochrome: a yellow arrow read as a second
     * accent); the tick of a selected chip keeps the accent (it says state). Round 3 critics:
     * secondaryContainer was near-neutral in the no-art graphite scheme. Disabled: the same fill
     * when not selected (a brighter fill read as "on"), onSurface 12% when selected, ink at 38%.
     *
     * [containerColor] / [labelColor]: the unselected fill and its ink, for a surface whose other
     * tonal controls wear another tone (the tabletop deck: secondaryContainer, the tone of its
     * skips, action pills and "What was that?"; round 3 critics: graphite episode chips there read
     * as dull grey beside them). Pass a pair the scheme keeps legible (a container and an ink made
     * for it). The selected fill stays the kit's ONE "in use" fill ([checkedTonal]) either way.
     */
    @Composable
    fun colors(
        containerColor: Color = restFill(MaterialTheme.colorScheme),
        labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    ): SelectableChipColors {
        val cs = MaterialTheme.colorScheme
        // The title's accent, or Lumora's amber where the scheme is the no-art graphite: a selected
        // chip never reads as a flat grey step (kit_bar_expanded, round 2 critics).
        val accent = lumoraAccent()
        val (tonal, label) = checkedTonal()
        return FilterChipDefaults.filterChipColors(
            containerColor = containerColor,
            labelColor = labelColor,
            iconColor = labelColor,
            disabledContainerColor = containerColor,
            disabledLabelColor = cs.onSurface.copy(alpha = 0.38f),
            disabledLeadingIconColor = cs.onSurface.copy(alpha = 0.38f),
            disabledTrailingIconColor = cs.onSurface.copy(alpha = 0.38f),
            selectedContainerColor = tonal,
            disabledSelectedContainerColor = cs.onSurface.copy(alpha = 0.12f),
            selectedLabelColor = label,
            selectedLeadingIconColor = tickInk(accent, tonal, label),
            selectedTrailingIconColor = label,
        )
    }

    /**
     * THE fill of a choice in use, and the ink on it: one role wherever a value is shown picked
     * (round 3 critics: Discover wore three for one job, the set chip's tonal accent #806442, the
     * type menu's checked row in secondaryContainer #5d4426 and the genre sheet's in
     * primaryContainer #653e00, the most saturated thing on the page: two systems side by side).
     * The page accent ([lumoraAccent]: the title's primary, Lumora's amber without one) at up to
     * [SELECTED_TINT] over surfaceContainerHighest, with a label ink that reads at 4.5:1 or more
     * ([legibleTonal]). A set chip ([colors], Search / Discover's drop-down chips), a checked menu
     * row ([LumoraDropMenuItem]) and a selected segmented row ([LumoraListDefaults.colors]:
     * ChoiceSheet, ChoiceDialog) all wear it. Text on it uses the returned ink at full strength
     * (a quieter ink can fall under 4.5:1 on the lighter fills); a leading / trailing glyph too.
     */
    @Composable
    fun checkedTonal(): Pair<Color, Color> {
        val cs = MaterialTheme.colorScheme
        val accent = lumoraAccent()
        val base = cs.surfaceContainerHighest
        val ink = cs.onSurface
        return remember(accent, base, ink) { legibleTonal(accent, base, ink) }
    }

    /**
     * A selected chip's tonal fill and the ink for its label: [accent] at [tint] (at most) over
     * [base], with [ink] when it reads at [MIN_CONTRAST] or more, else white; when neither does,
     * the tint steps down by [TINT_STEP] until one passes (the fill stays the accent's tint, a
     * little quieter). Pure: callers remember it per (accent, base, ink).
     */
    fun legibleTonal(accent: Color, base: Color, ink: Color, tint: Float = SELECTED_TINT): Pair<Color, Color> {
        var t = tint
        while (t > 0f) {
            val fill = accent.copy(alpha = t).compositeOver(base)
            if (contrast(ink, fill) >= MIN_CONTRAST) return fill to ink
            if (contrast(Color.White, fill) >= MIN_CONTRAST) return fill to Color.White
            t -= TINT_STEP
        }
        return base to if (contrast(ink, base) >= contrast(Color.White, base)) ink else Color.White
    }

    /**
     * An unselected chip's fill. On a light page a step of ink: the container has the tone of a page
     * in a title's colour there, and the chip read as loose text (2026-12-22).
     */
    fun restFill(cs: androidx.compose.material3.ColorScheme): Color =
        if (cs.surface.luminance() > 0.5f) cs.onSurface.copy(alpha = 0.08f) else cs.surfaceContainerHigh

    /**
     * A selected chip's tick: the [accent] while it shows on the chip's own [fill] (3:1, a graphic),
     * else the [label]'s ink (light mode: pale amber on pale amber, 2026-12-22).
     */
    fun tickInk(accent: Color, fill: Color, label: Color): Color = if (contrast(accent, fill) >= MIN_GRAPHIC) accent else label

    /** WCAG contrast of two opaque colours. */
    fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    private const val SELECTED_TINT = 0.36f
    private const val TINT_STEP = 0.04f
    private const val MIN_CONTRAST = 4.5f
    private const val MIN_GRAPHIC = 3f
}

/**
 * Lumora's filter chip (sort, filter, category and genre pickers): an M3E FilterChip, tonal, with NO
 * border in any state (DESIGN_ONE_SYSTEM 2: any outlined box is a bug). Selected fills with
 * the page accent's tonal tint ([LumoraChipDefaults.colors]); the corners squish on press (FilterChipDefaults.shapes, the expressive spring)
 * and the chip dips to [LumoraPressScale.CHIP] on the fast spatial spring (W4-MOTION).
 *
 * [leadingIcon]: shown always; without one a selected chip shows a tick, as M3 filter chips do.
 * [dropDown]: a trailing arrow, for a chip that opens a menu or a sheet of choices (the chip's own
 * label then says the current choice).
 * [colors]: [LumoraChipDefaults.colors], with another unselected fill where the surface's other
 * controls wear one. [pill]: fully round at rest and selected (the corners still squish on press),
 * for a surface whose other controls are all pills (the tabletop deck).
 * [onLongClick]: a chip whose long press opens a menu of its own (the title page's seasons: Mark
 * season watched...), read out as a long-click action labelled [onLongClickLabel]. The same chip,
 * look and motion: M3's chips take a click only, so the long press is watched ahead of the chip's
 * own click ([chipLongPress]) and a long press never also clicks. Null: no long press (no
 * pointer handler of ours at all).
 * [trailingIcon]: a glyph of the chip's own at its end in place of the drop-down arrow (Search's ×
 * that clears a value), in the arrow's ink and size ([FilterChipDefaults.IconSize]).
 *
 * ONE chip for every choice on the phone (round 1 critics: Library's My List was an amber button
 * group, Search's type chip a private drop chip without a tick, the title page's seasons this chip,
 * three "selected" looks for one Movies / Series choice): a value in use is the kit's tonal fill
 * ([LumoraChipDefaults.checkedTonal]) with the tick in the accent, drop-down or not.
 */
@Composable
fun LumoraFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    dropDown: Boolean = false,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    colors: SelectableChipColors = LumoraChipDefaults.colors(),
    pill: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    LumoraFilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = modifier,
        leadingIcon = leadingIcon,
        dropDown = dropDown,
        enabled = enabled,
        interactionSource = interactionSource,
        colors = colors,
        pill = pill,
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        trailingIcon = trailingIcon,
    )
}

/**
 * [LumoraFilterChip] with a label of the caller's own (a value and its quieter count, Search's
 * Type / Genre / Year; a weight of its own): the same chip, colours, tick, arrow, shapes and motion.
 * The label takes the chip's text style and ink; keep it to one line (maxLines = 1, ellipsis).
 */
@Composable
fun LumoraFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    dropDown: Boolean = false,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    colors: SelectableChipColors = LumoraChipDefaults.colors(),
    pill: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val lead: (@Composable () -> Unit)? = when {
        leadingIcon != null -> {
            { Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        }
        selected -> {
            { Icon(LumoraIcons.check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        }
        else -> null
    }
    val trail: (@Composable () -> Unit)? = when {
        trailingIcon != null -> trailingIcon
        dropDown -> {
            { Icon(LumoraIcons.dropDown, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        }
        else -> null
    }
    val src = interactionSource ?: remember { MutableInteractionSource() }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        shapes = if (pill) FilterChipDefaults.shapes().copy(shape = CircleShape, selectedShape = CircleShape) else FilterChipDefaults.shapes(),
        modifier = modifier
            .lumoraPressScale(src, LumoraPressScale.CHIP)
            .then(if (onLongClick != null && enabled) Modifier.chipLongPress(onLongClick, onLongClickLabel) else Modifier),
        enabled = enabled,
        leadingIcon = lead,
        trailingIcon = trail,
        colors = colors,
        border = null,
        interactionSource = src,
    )
}

/**
 * A kit chip's long press ([LumoraFilterChip]'s `onLongClick`). M3's chips take a click only, so
 * this sits OUTSIDE the chip's own click and watches the gesture in the Initial pass, ahead of it:
 * the chip keeps its ripple, squish and press dip. Held for the long-press timeout without leaving
 * the chip (its touch target) or a parent taking the drag (a scrolling row: checked in the Final
 * pass, as foundation's tap detector does): the long-press haptic, [onLong], and the rest of
 * the gesture is consumed, so the chip's click cancels (never a tap after a long press). Released
 * sooner: nothing consumed, the chip clicks as ever. TalkBack: a long-click action ([label]).
 * The newest lambda is the one called (a recomposition never restarts a press in progress).
 */
@Composable
private fun Modifier.chipLongPress(onLong: () -> Unit, label: String?): Modifier {
    val action by rememberUpdatedState(onLong)
    val haptics = LocalHapticFeedback.current
    return this
        .semantics {
            onLongClick(label = label) {
                action()
                true
            }
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    awaitPressEnd()
                    false
                } ?: true
                if (!held) return@awaitEachGesture
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                action()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.fastForEach { it.consume() }
                } while (event.changes.fastAny { it.pressed })
            }
        }
}

/**
 * Waits until the press ends before it could be a long one: every finger up, a change already
 * taken, a finger off the chip's touch target, or a parent taking the gesture (a scroll).
 */
private suspend fun AwaitPointerEventScope.awaitPressEnd() {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (event.changes.fastAll { it.changedToUpIgnoreConsumed() }) return
        if (event.changes.fastAny { it.isConsumed || it.isOutOfBounds(size, extendedTouchPadding) }) return
        val after = awaitPointerEvent(PointerEventPass.Final)
        if (after.changes.fastAny { it.isConsumed }) return
    }
}

/**
 * A tag you can tap (a genre, a category: DESIGN_ONE_SYSTEM 2 "Tags you can tap: pills filled, no
 * arrow, no outline"): a round chip in the fill of the kit's other chips (surfaceContainerHigh, as
 * an unset [LumoraFilterChip] and the mood chips), its label in onSurface,
 * [LumoraChipDefaults.Height] tall like the filter and mood chips beside it, NO trailing chevron and
 * no border; it dips a little on press ([lumoraPressScale]). A link, not a choice (an AssistChip: a
 * button, never a checkbox). Where it goes is the tap's business (Discover, a category).
 * [onClick] null (or [enabled] false): a plain tag, the SAME look, not tappable (the title page's
 * genres no catalog lists; a dimmed one read as "off").
 * [containerColor] / [labelColor]: the fill and its ink, for a page whose other unselected controls
 * wear another tonal fill (the title page: secondaryContainer, the title's tone, like its action
 * group, season chips and cast circles; round 2 critics: graphite genre pills there read as left
 * out of the title's colour). Pass a pair the scheme keeps legible (a container and its on-colour).
 */
@Composable
fun LumoraTagChip(
    label: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = onClick != null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    labelColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val press = remember { MutableInteractionSource() }
    AssistChip(
        onClick = { onClick?.invoke() },
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = modifier
            .height(LumoraChipDefaults.Height)
            .lumoraPressScale(press, LumoraPressScale.CHIP),
        enabled = enabled && onClick != null,
        shape = CircleShape,
        colors = AssistChipDefaults.assistChipColors(
            containerColor = containerColor,
            labelColor = labelColor,
            disabledContainerColor = containerColor,
            disabledLabelColor = labelColor,
        ),
        border = null,
        interactionSource = press,
    )
}

/**
 * The menu a chip or a small header button opens (a type, a sort, a row's actions): the kit's menu
 * look exactly, the one every long-press menu wears (LumoraAnchoredMenu / StillMenu: MenuDefaults'
 * expressive group shape, the page-tinted container [LumoraMenuDefaults.containerColor], its lift
 * [LumoraMenuDefaults.Shadow]), [LumoraMenuDefaults.Gap] under its anchor. The anchor is the box it
 * is composed in (put it in a Box with the chip or button). For SHORT lists only: a long one
 * (genres, years, groups) is the kit's ChoiceSheet. Rows: [LumoraDropMenuItem].
 */
@Composable
fun LumoraDropMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    offset: DpOffset = DpOffset(0.dp, LumoraMenuDefaults.Gap),
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismiss,
        popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(MenuAnchorPosition.Below, offset),
    ) {
        DropdownMenuGroup(
            shapes = MenuDefaults.groupShape(0, 1),
            containerColor = LumoraMenuDefaults.containerColor(),
            shadowElevation = LumoraMenuDefaults.Shadow,
        ) {
            content()
        }
    }
}

/**
 * Row [index] of [count] of a [LumoraDropMenu]: the kit's item shape, [label] (two lines at most).
 * [checked] non-null: a pick-one row; the one in use wears the kit's checked fill
 * ([LumoraChipDefaults.checkedTonal]: the set chip's tonal accent, as a ChoiceSheet's picked row)
 * with the tick in its ink, the others keep their labels in line. [icon]: an action's
 * symbol ([iconColumn]: keep a blank of the same size when this row has none but others do).
 * [destructive]: label and symbol in the error colour (Delete, Remove). [trailingText]: a quiet
 * figure at the row's end (a filter option's count).
 */
@Composable
fun LumoraDropMenuItem(
    label: String,
    onClick: () -> Unit,
    index: Int,
    count: Int,
    checked: Boolean? = null,
    icon: ImageVector? = null,
    iconColumn: Boolean = icon != null,
    destructive: Boolean = false,
    trailingText: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    val shape = MenuDefaults.itemShape(index, count).shape
    val on = checked == true
    // The kit's ONE "in use" fill (round 3 critics: this row was secondaryContainer, the set chip
    // that opened the menu a tonal accent, the genre sheet's row primaryContainer).
    val (checkedFill, checkedInk) = LumoraChipDefaults.checkedTonal()
    val ink = when {
        destructive -> cs.error
        on -> checkedInk
        else -> cs.onSurface
    }
    val glyph = when {
        destructive -> cs.error
        on -> checkedInk
        else -> cs.onSurfaceVariant
    }
    val lead: (@Composable () -> Unit)? = when {
        checked != null -> {
            { if (on) Icon(LumoraIcons.check, contentDescription = null) else Spacer(Modifier.size(LumoraMenuDefaults.IconSize)) }
        }
        icon != null -> {
            { Icon(icon, contentDescription = null, modifier = Modifier.size(LumoraMenuDefaults.IconSize)) }
        }
        iconColumn -> {
            { Spacer(Modifier.size(LumoraMenuDefaults.IconSize)) }
        }
        else -> null
    }
    val trail: (@Composable () -> Unit)? = if (trailingText != null) {
        {
            Text(
                trailingText,
                style = MaterialTheme.typography.labelLarge,
                // A checked row's figure in its full ink: a quieter one can fall under 4.5:1 on the
                // tonal fill (it is lighter than the old secondaryContainer).
                color = if (on) checkedInk else cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
    } else {
        null
    }
    DropdownMenuItem(
        onClick = onClick,
        text = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        shape = shape,
        modifier = Modifier
            .then(if (on) Modifier.clip(shape).background(checkedFill) else Modifier)
            .then(
                if (checked != null) {
                    Modifier.semantics {
                        role = Role.RadioButton
                        selected = on
                    }
                } else {
                    Modifier
                },
            ),
        colors = MenuDefaults.itemColors(textColor = ink, leadingIconColor = glyph),
        leadingIcon = lead,
        trailingContent = trail,
    )
}

/** How far kit controls dip while pressed (W4-MOTION): chips a little, list rows less. */
object LumoraPressScale {
    const val CHIP = 0.95f
    const val ROW = 0.985f
}

/**
 * A small press scale (W4-MOTION): down to [pressed] while [interaction] presses, back on the fast
 * spatial spring (a small bounce). Read in the layer phase only: nothing recomposes per frame, nothing
 * runs at rest. Animations off: the spring snaps (Compose's duration scale).
 */
@Composable
fun Modifier.lumoraPressScale(interaction: InteractionSource, pressed: Float): Modifier {
    val down by interaction.collectIsPressedAsState()
    val s = animateFloatAsState(if (down) pressed else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "pressScale")
    return graphicsLayer {
        val v = s.value
        scaleX = v
        scaleY = v
    }
}
