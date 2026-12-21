@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.m3e.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenu
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenuItem

// Rows for the list / management pages (Edit rows, Playlists, Addons), on top of the settings kit:
// a row with a menu, a row that can be dragged into a new order, and their leading pictures.

/** One entry of a row's menu (the kit's menu at the row: [RowMenu]). */
class MenuAction(val label: String, val icon: ImageVector? = null, val destructive: Boolean = false, val onClick: () -> Unit)

/**
 * A row with a leading picture, two lines (the second can be styled and run to [maxLines]), and
 * an optional trailing part. A tap runs [onClick]; when [menu] is given a long-press opens it as an
 * M3 dropdown at the row ([menuOnClick]: a tap opens it too). [verticalAlignment]: where the
 * leading picture, the text and the trailing part sit against each other; null keeps the list
 * item's own rule (Settings' lists), the Library's poster pages pass CenterVertically (as History
 * and Downloads), so a tall poster doesn't leave the text and the bell riding at its top.
 */
fun GroupScope.entry(
    key: String,
    title: String,
    subtitle: AnnotatedString? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    maxLines: Int = 2,
    menu: (() -> List<MenuAction>)? = null,
    menuOnClick: Boolean = false,
    verticalAlignment: Alignment.Vertical? = null,
    /** The page shown beside the list (two-pane Settings): the row wears the selected container. */
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
) = custom(key, PageBlock.TYPE_LINK) { shapes ->
    EntryRow(title, subtitle, leading, trailing, enabled, maxLines, menu, menuOnClick, verticalAlignment, shapes, onClick, selected)
}

@Composable
private fun EntryRow(
    title: String,
    subtitle: AnnotatedString?,
    leading: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?,
    enabled: Boolean,
    maxLines: Int,
    menu: (() -> List<MenuAction>)?,
    menuOnClick: Boolean,
    verticalAlignment: Alignment.Vertical?,
    shapes: ListItemShapes,
    onClick: (() -> Unit)?,
    selected: Boolean = false,
) {
    val host = LocalSettingsHost.current
    val haptics = LocalHapticFeedback.current
    var open by remember { mutableStateOf(false) }
    Box {
        SegmentedListItem(
            onClick = {
                if (menu != null && menuOnClick) open = true
                else {
                    onClick?.invoke()
                    host.changed()
                }
            },
            shapes = shapes,
            enabled = enabled,
            leadingContent = leading,
            trailingContent = trailing,
            supportingContent = subtitle?.let { { Text(it, maxLines = maxLines, overflow = TextOverflow.Ellipsis) } },
            onLongClick = menu?.let {
                {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    open = true
                }
            },
            verticalAlignment = verticalAlignment ?: ListItemDefaults.verticalAlignment(),
            colors = if (selected) settingsRowColors(MaterialTheme.colorScheme.secondaryContainer) else settingsRowColors(),
            content = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        )
        if (menu != null) RowMenu(open, { open = false }, menu)
    }
}

/**
 * A row's menu (Settings' lists, History, Coming up, New episodes, Playlists, Addons): THE kit menu
 * look every long-press menu of the app wears (LumoraDropMenu: LumoraAnchoredMenu's expressive group,
 * page-tinted container, lift and item shapes, Material Symbols), so a row's long-press reads the
 * same as a poster's on Library or Search (round 1 critics: a plain grey DropdownMenu here was a
 * fourth menu look). It opens under the row's end, 16dp in (as Live TV's row menus), on a still
 * spot of the row; destructive actions stay in the error colour.
 */
@Composable
fun BoxScope.RowMenu(expanded: Boolean, onDismiss: () -> Unit, actions: () -> List<MenuAction>) {
    val host = LocalSettingsHost.current
    // The anchor: a point at the row's bottom end, 16dp in (the menu ends there).
    Box(Modifier.align(Alignment.BottomEnd).offset(x = -ROW_MENU_END)) {
        LumoraDropMenu(expanded = expanded, onDismiss = onDismiss) {
            if (expanded) {
                val list = actions()
                val icons = list.any { it.icon != null }
                list.forEachIndexed { i, a ->
                    LumoraDropMenuItem(
                        label = a.label,
                        onClick = {
                            onDismiss()
                            a.onClick()
                            host.changed()
                        },
                        index = i,
                        count = list.size,
                        icon = a.icon,
                        iconColumn = icons,
                        destructive = a.destructive,
                    )
                }
            }
        }
    }
}

/** How far in from the row's end its menu ends. */
private val ROW_MENU_END = 16.dp

/**
 * A row of a group whose order is dragged ([ReorderState]): the drag handle first (drags at once),
 * a long-press anywhere on the row lifts it too. [checked] non-null: a switch at the end and the
 * row toggles it (shown / hidden). [moves]: Move up / Move down / Move to top for screen readers
 * (drag has no voice) as the row's custom actions.
 */
fun GroupScope.reorderRow(
    key: String,
    title: String,
    subtitle: String?,
    reorder: ReorderState?,
    draggable: Boolean,
    checked: Boolean? = null,
    moves: List<Pair<String, () -> Unit>> = emptyList(),
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    menu: (() -> List<MenuAction>)? = null,
    /** A tap opens [menu] (an addon's actions) instead of running [onClick]. */
    menuOnClick: Boolean = false,
    maxLines: Int = 3,
    onClick: () -> Unit = {},
) = custom(key, PageBlock.TYPE_SWITCH) { shapes ->
    ReorderRow(title, subtitle, reorder, draggable, checked, moves, leading, trailing, menu, menuOnClick, maxLines, shapes, onClick)
}

@Composable
private fun ReorderRow(
    title: String,
    subtitle: String?,
    reorder: ReorderState?,
    draggable: Boolean,
    checked: Boolean?,
    moves: List<Pair<String, () -> Unit>>,
    leading: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?,
    menu: (() -> List<MenuAction>)?,
    menuOnClick: Boolean,
    maxLines: Int,
    shapes: ListItemShapes,
    onClick: () -> Unit,
) {
    val host = LocalSettingsHost.current
    val haptics = LocalHapticFeedback.current
    val itemKey = LocalBlockKey.current
    val interactions = remember { MutableInteractionSource() }
    var open by remember { mutableStateOf(false) }
    val state = reorder.takeIf { draggable }
    // Held: the row lifts off the card (M3E drag state): a spring scale, a real shadow and one tonal
    // step up (the primary tint of tonal elevation over the card), so the switch's track still
    // reads on it. It sinks back on the same springs as it settles into its slot.
    val cs = MaterialTheme.colorScheme
    val lifted = state != null && itemKey != null && state.held && state.draggingKey == itemKey
    val lift by animateFloatAsState(
        if (lifted) 1f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "rowLift",
    )
    val card = settingsCardColor()
    val liftedColor = cs.primary.copy(alpha = 0.14f).compositeOver(card)
    val container by animateColorAsState(
        if (lifted) liftedColor else card,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "rowLiftColor",
    )
    val rowColors = if (state == null) settingsRowColors() else ListItemDefaults.segmentedColors(
        containerColor = container,
        disabledContainerColor = container,
        draggedContainerColor = container,
        draggedContentColor = cs.onSurface,
        draggedLeadingContentColor = cs.onSurfaceVariant,
        draggedTrailingContentColor = cs.onSurfaceVariant,
        draggedSupportingContentColor = cs.onSurfaceVariant,
    )
    val liftModifier = if (state == null) Modifier else Modifier.graphicsLayer {
        val scale = 1f + 0.02f * lift
        scaleX = scale
        scaleY = scale
        shadowElevation = 8.dp.toPx() * lift.coerceIn(0f, 1f)
        shape = shapes.draggedShape
        clip = false
    }
    Box {
        SegmentedListItem(
            onClick = {
                if (menu != null && menuOnClick) {
                    open = true
                    return@SegmentedListItem
                }
                if (checked != null) {
                    haptics.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                }
                onClick()
                host.changed()
            },
            shapes = shapes,
            modifier = liftModifier
                .longPressReorder(state, itemKey, interactions)
                .semantics {
                    if (checked != null) {
                        role = Role.Switch
                        toggleableState = ToggleableState(checked)
                    }
                    if (moves.isNotEmpty()) {
                        customActions = moves.map { (label, action) ->
                            CustomAccessibilityAction(label) {
                                action()
                                host.changed()
                                true
                            }
                        }
                    }
                },
            leadingContent = if (draggable || leading != null) {
                {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (draggable) DragHandle(state, itemKey, interactions)
                        leading?.invoke()
                    }
                }
            } else null,
            trailingContent = if (checked != null || trailing != null) {
                {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        trailing?.invoke()
                        if (checked != null) SettingsSwitch(checked)
                    }
                }
            } else null,
            supportingContent = subtitle?.let { { Text(it, maxLines = maxLines, overflow = TextOverflow.Ellipsis) } },
            onLongClick = if (state == null && menu != null) {
                {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    open = true
                }
            } else null,
            colors = rowColors,
            interactionSource = interactions,
            content = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        )
        if (menu != null) RowMenu(open, { open = false }, menu)
    }
}

/** A leading picture: an addon's logo in a 40dp rounded square (its tonal icon until it loads). */
@Composable
fun RowPicture(bitmap: ImageBitmap?, fallback: ImageVector) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(cs.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, modifier = Modifier.size(40.dp), contentScale = ContentScale.Crop)
        } else {
            Icon(fallback, contentDescription = null, modifier = Modifier.size(24.dp), tint = cs.onSecondaryContainer)
        }
    }
}
