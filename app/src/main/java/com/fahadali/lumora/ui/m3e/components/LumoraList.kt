@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.isSpecified
import com.fahadali.lumora.ui.lumen.Oklch
import com.fahadali.lumora.ui.lumen.Roles
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A list's subheader (over a group of segmented rows): titleSmall in the scheme's primary, 16dp in,
 * [top] above it (20dp between groups, less for the first), 8dp below; [trailing] at its end (Clear,
 * See all). The heading of the rows under it for TalkBack.
 */
@Composable
fun LumoraSubheader(
    text: String,
    modifier: Modifier = Modifier,
    top: Dp = 20.dp,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (trailing != null) 40.dp else 0.dp)
            .padding(start = 16.dp, end = if (trailing != null) 8.dp else 16.dp, top = top, bottom = if (trailing != null) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke()
    }
}

/**
 * The colours of segmented rows: a card one tone above the page (the scheme's surfaceContainerHigh,
 * or [container]: [fieldContainer] on a page that sits on the breathing field); selected rows in the
 * kit's ONE checked fill ([LumoraChipDefaults.checkedTonal]: the page accent's tonal tint, the set
 * chip's fill, with its 4.5:1 ink), so the picked row of a choice sheet or dialog carries the title's
 * colour (not the neutral secondaryContainer, kit_choice_sheet, round 4 critics) and matches the chip
 * that opened it and the drop-down menus' checked row. Round 3 critics (Discover): primaryContainer
 * here was a third "in use" fill beside the chip's tonal accent and the menu's secondaryContainer,
 * and the most saturated thing on the page.
 */
object LumoraListDefaults {
    /**
     * A card on the breathing field (Living art on: the page draws no surface of its own, the field
     * is its colour): the field's own page roles ([page], the `ArtPalette.pageDark` the field is
     * built on) at their mid tone, white [lift] over it. The cards are the title's colour raised a
     * tone, not the scheme's near-neutral surfaceContainerHigh: grey-brown slabs pasted on a
     * blood-red field read as a second palette (categories round 1 critics; Discover's collapsed
     * band had the same "dead grey slab" fix). Opaque; ink stays the scheme's onSurface /
     * onSurfaceVariant (at most L 0.40 under it, every lift here: 5:1 and up).
     * Lifts: [FIELD_CARD] for rows, [FIELD_CARD_RAISED] for the row an open menu acts on,
     * [FIELD_ACTION] for a tonal action or pill on the field or on a card.
     */
    fun fieldContainer(page: Roles, lift: Float = FIELD_CARD, chroma: Float = 1f): Color {
        // [chroma] under 1: the mid tone's OKLCH chroma scaled down first (lightness and hue kept),
        // so a tint low on the ladder is never more saturated than the cards over it.
        val tone = if (chroma >= 1f) {
            page.mid
        } else {
            val lch = Oklch.toLch(page.mid)
            Oklch.fromLch(lch[0], lch[1] * chroma.coerceAtLeast(0f), lch[2])
        }
        return Color.White.copy(alpha = lift).compositeOver(Color(tone).copy(alpha = 1f))
    }

    /**
     * A card that holds other cards (the TV guide's grid card under its cells, the kit's sheets on
     * the field, an aired programme on the channel guide): the field's mid tone at [FIELD_BASE_CHROMA]
     * of its chroma, lifted like every other tint (OKLab L about 0.29, between the deep page's 0.19
     * and [FIELD_CARD]'s 0.31). Round 4 critics: the raw mid tone (no lift, no chroma cap) came out a
     * 100%-saturated #500000 slab, the most saturated surface in the app, and an ended programme on
     * it stood out more than the upcoming ones over [FIELD_CARD] (past must recede).
     */
    const val FIELD_BASE = 0.03f

    /** [FIELD_BASE]'s share of the mid tone's chroma: under the cards' (about 0.75 of theirs). */
    const val FIELD_BASE_CHROMA = 0.75f

    /** A row on the field: the mid tone a little lifted (OKLab L about 0.31 over the field's 0.19-0.21). */
    const val FIELD_CARD = 0.06f

    /** The row an open menu acts on: a tone over [FIELD_CARD] (as surfaceContainerHighest over High). */
    const val FIELD_CARD_RAISED = 0.12f

    /** A tonal action or a pill (Edit categories, an event's feeds) on the field or on a card. */
    const val FIELD_ACTION = 0.16f

    @Composable
    fun colors(container: Color = Color.Unspecified): ListItemColors {
        val cs = MaterialTheme.colorScheme
        val c = if (container.isSpecified) container else cs.surfaceContainerHigh
        val (checked, ink) = LumoraChipDefaults.checkedTonal()
        return ListItemDefaults.segmentedColors(
            containerColor = c,
            disabledContainerColor = c,
            selectedContainerColor = checked,
            selectedContentColor = ink,
            selectedLeadingContentColor = ink,
            selectedTrailingContentColor = ink,
            selectedSupportingContentColor = ink,
        )
    }
}

/**
 * The containers of a page that stands on the title's light (the breathing field, or the guides'
 * deep page colour), all from the field's own page roles ([LumoraListDefaults.fieldContainer]), so
 * every card on Live TV, its category lists, Edit categories and both guides is the field's colour
 * lifted a tone, never the scheme's grey-brown containers beside it (round 2 critics: the Guide's
 * #211A16 grid and brown buttons on a maroon page next to Live TV's red cards).
 * [base]: a card that holds other cards (the guide's grid card, the kit's sheets on the field), an
 * aired programme on the channel guide's page: lifted and a little less saturated than [card], so it
 * recedes under the rows ([LumoraListDefaults.FIELD_BASE]); [card]: a row, an upcoming programme on
 * the page, an ended cell on [base]; [raised]:
 * the row an open menu acts on, a cell on [base], the show on now under its accent touch (both
 * guides); [action]: a tonal action or pill, where the scheme would use secondaryContainer (Edit
 * categories, the guide's category and All channels buttons, an event's feeds, a programme's round
 * action, a reminder, the top bars' round buttons on these pages). Ink on all of them stays the
 * scheme's onSurface / onSurfaceVariant.
 * Worked out once per palette (no per-frame work). Callers hold null with Living art off (the
 * scheme's containers on its plain surface).
 */
@Immutable
class LumoraFieldTints(val base: Color, val card: Color, val raised: Color, val action: Color) {
    companion object {
        fun of(page: Roles) = LumoraFieldTints(
            base = LumoraListDefaults.fieldContainer(page, LumoraListDefaults.FIELD_BASE, LumoraListDefaults.FIELD_BASE_CHROMA),
            card = LumoraListDefaults.fieldContainer(page, LumoraListDefaults.FIELD_CARD),
            raised = LumoraListDefaults.fieldContainer(page, LumoraListDefaults.FIELD_CARD_RAISED),
            action = LumoraListDefaults.fieldContainer(page, LumoraListDefaults.FIELD_ACTION),
        )
    }
}

/**
 * Row [index] of a group of [count] segmented rows (Android 16 / M3E lists, as Settings' groups):
 * ListItemDefaults' segmented shapes (large outer corners on the first and last row, small ones
 * between), one item per row of a LazyColumn.
 *
 * [gap]: the 2dp segmented gap above every row but the first is part of the row, so the LazyColumn
 * adds no spacing of its own (false when the list already spaces its items).
 * [onClick] null: a plain row. [selected] non-null: a selectable row (radio-like, the M3E selected
 * shape and colours). [onLongClick]: a long press (a menu at a still spot, see LumoraOverlay.menuAt).
 */
@Composable
fun LumoraSegmentedItem(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean? = null,
    enabled: Boolean = true,
    gap: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    overline: String? = null,
    supporting: String? = null,
    role: Role? = null,
    colors: ListItemColors = LumoraListDefaults.colors(),
    /** How many lines [supporting] may take before it is ellipsised (a selected row's one-line meta: 1). */
    supportingLines: Int = 2,
    content: @Composable () -> Unit,
) {
    val shapes = ListItemDefaults.segmentedShapes(index = index, count = count)
    // A tappable row dips a little while pressed (W4-MOTION), as its corners morph (segmentedShapes).
    val press = remember { MutableInteractionSource() }
    val m = modifier
        .then(if (gap && index > 0) Modifier.padding(top = ListItemDefaults.SegmentedGap) else Modifier)
        .then(if (onClick != null && enabled) Modifier.lumoraPressScale(press, LumoraPressScale.ROW) else Modifier)
        .then(if (role != null) Modifier.semantics { this.role = role } else Modifier)
    val overlineSlot: (@Composable () -> Unit)? = overline?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    val supportingSlot: (@Composable () -> Unit)? = supporting?.let { { Text(it, maxLines = supportingLines, overflow = TextOverflow.Ellipsis) } }
    when {
        onClick == null -> SegmentedListItem(
            shapes = shapes,
            modifier = m,
            enabled = enabled,
            leadingContent = leading,
            trailingContent = trailing,
            overlineContent = overlineSlot,
            supportingContent = supportingSlot,
            colors = colors,
            content = content,
        )
        selected != null -> SegmentedListItem(
            selected = selected,
            onClick = onClick,
            shapes = shapes,
            modifier = m,
            enabled = enabled,
            leadingContent = leading,
            trailingContent = trailing,
            overlineContent = overlineSlot,
            supportingContent = supportingSlot,
            onLongClick = onLongClick,
            colors = colors,
            interactionSource = press,
            content = content,
        )
        else -> SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            modifier = m,
            enabled = enabled,
            leadingContent = leading,
            trailingContent = trailing,
            overlineContent = overlineSlot,
            supportingContent = supportingSlot,
            onLongClick = onLongClick,
            colors = colors,
            interactionSource = press,
            content = content,
        )
    }
}

/** [LumoraSegmentedItem] with a plain one- or two-line headline. */
@Composable
fun LumoraSegmentedItem(
    index: Int,
    count: Int,
    headline: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean? = null,
    enabled: Boolean = true,
    gap: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    overline: String? = null,
    supporting: String? = null,
    role: Role? = null,
    colors: ListItemColors = LumoraListDefaults.colors(),
) = LumoraSegmentedItem(
    index = index,
    count = count,
    modifier = modifier,
    onClick = onClick,
    onLongClick = onLongClick,
    selected = selected,
    enabled = enabled,
    gap = gap,
    leading = leading,
    trailing = trailing,
    overline = overline,
    supporting = supporting,
    role = role,
    colors = colors,
) { Text(headline, maxLines = 2, overflow = TextOverflow.Ellipsis) }

/**
 * A favourite's filled heart in a row's leading slot: in the scheme's primary (the title's accent
 * under LumoraTheme, Lumora light), never onSurfaceVariant: a grey heart read as disabled (round 1
 * critics). [contentDescription] null when the row says it already.
 */
@Composable
fun LumoraFavouriteMark(modifier: Modifier = Modifier, contentDescription: String? = null) {
    Icon(LumoraIcons.favouriteFilled, contentDescription = contentDescription, tint = MaterialTheme.colorScheme.primary, modifier = modifier)
}

/**
 * A subheader's action (Reorder, Clear): the M3E tonal icon button, the same filled tonal circle
 * the top bar's back and actions sit in, so a header action is never a bare glyph next to them
 * (round 3 critics). Pass it as [LumoraSubheader]'s `trailing`.
 */
@Composable
fun LumoraSubheaderAction(icon: ImageVector, contentDescription: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = modifier,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) { Icon(icon, contentDescription = contentDescription) }
}

/**
 * A group of things that are not list rows (a seek bar's states, a form's fields) on the page: the
 * same raised tonal card the segmented rows are ([LumoraListDefaults.colors]' surfaceContainerHigh,
 * the segmented group's large corners), never a black or page-coloured hole. Content in [padding].
 */
@Composable
fun LumoraGroupCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(ListItemDefaults.segmentedShapes(index = 0, count = 1).shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(padding),
        content = content,
    )
}
