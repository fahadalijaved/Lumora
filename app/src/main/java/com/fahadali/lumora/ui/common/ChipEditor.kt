@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.common

import android.app.Activity
import android.os.Bundle
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraListDefaults
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.ui.m3e.settings.ReorderState
import com.fahadali.lumora.ui.m3e.settings.groupItemKey
import com.fahadali.lumora.ui.m3e.settings.longPressReorder
import com.fahadali.lumora.ui.m3e.settings.rememberReorderState

/**
 * "Top bar buttons": long-press the profile picture in the top chip to put its buttons in your own
 * order (drag the handle) and hide the ones you don't use. Settings always stays (it's the way back
 * to everything). Applies to the folding strip on the hero pages (Home, Movies, Series).
 */
object ChipEditor {
    private const val KEY_ORDER = "chip_order"
    private const val KEY_HIDDEN = "chip_hidden"

    /** The buttons the strip can show, in their default order. */
    val CANDIDATES = listOf(
        R.id.action_categories, R.id.action_edit_rows,
        R.id.action_downloads, R.id.action_switch_source, R.id.action_settings,
    )

    /** Off until turned on in the editor. */
    private val HIDDEN_BY_DEFAULT = setOf(R.id.action_downloads, R.id.action_switch_source)

    /** Can't be hidden. */
    private val ALWAYS = setOf(R.id.action_settings)

    private fun prefs(activity: Activity) = PreferenceManager.getDefaultSharedPreferences(activity)
    private fun nameOf(activity: Activity, id: Int) = runCatching { activity.resources.getResourceEntryName(id) }.getOrDefault(id.toString())

    /** [ids] (the strip's actions, R.id.action_*, in their default order) without the hidden ones, in the saved order. */
    fun arrangeIds(activity: Activity, ids: List<Int>): List<Int> {
        val p = prefs(activity)
        val order = p.getString(KEY_ORDER, null)?.split(',').orEmpty()
        val hidden = hiddenSet(activity)
        return ids
            .filterNot { it !in ALWAYS && nameOf(activity, it) in hidden }
            .sortedBy { order.indexOf(nameOf(activity, it)).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }

    /** What [arrangeIds] depends on (the saved order and hidden buttons). */
    fun arrangeKey(activity: Activity): Any = prefs(activity).getString(KEY_ORDER, null) to hiddenSet(activity)

    private fun hiddenSet(activity: Activity): Set<String> =
        prefs(activity).getStringSet(KEY_HIDDEN, null) ?: HIDDEN_BY_DEFAULT.map { nameOf(activity, it) }.toSet()

    /** Saved and the strip should be rebuilt (MainActivity listens and rebuilds its ShellTopBarModel). */
    const val KEY_RESULT = "chip_order_saved"

    /**
     * The editor. A dialog fragment ([Dialog]): the order being dragged and the switches survive a
     * fold. What it saves comes back as [KEY_RESULT] (a callback of the screen that opened it would
     * be gone after a fold), which rebuilds the strip.
     */
    fun show(activity: Activity) {
        val fm = M3eDialogFragment.managerOf(activity) ?: return
        M3eDialogFragment.show(fm, Dialog(), Dialog.TAG)
    }

    /** One button of the strip in the editor: which, and whether it is shown. */
    internal data class Chip(val id: Int, val shown: Boolean)

    /**
     * The strip's button for [id] as the top bar draws it (ShellTopBarRules.symbolFor): the same
     * Material Symbol, so a row reads as the button it arranges.
     */
    private fun symbolOf(id: Int): ImageVector = when (id) {
        R.id.action_categories -> Icons.AutoMirrored.Rounded.List
        R.id.action_edit_rows -> Icons.Rounded.EditNote
        R.id.action_downloads -> Icons.Rounded.Download
        R.id.action_switch_source -> Icons.Rounded.SwapHoriz
        else -> Icons.Rounded.Settings
    }

    /**
     * The editor dialog itself (see [show]): Material 3 Expressive, the rows segmented, each with its
     * symbol, an M3 switch and a drag handle (a long press anywhere on the row drags it too; screen
     * readers get Move up / Move down). Done saves, Reset goes back to the default order and set,
     * Cancel leaves everything as it was.
     */
    class Dialog : M3eDialogFragment() {

        /** The rows in the order being arranged, with their switches (kept across a fold). */
        internal val rows = mutableStateListOf<Chip>()

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val activity = requireActivity()
            val hidden = hiddenSet(activity)
            val order = savedInstanceState?.getString(STATE_ORDER)?.split(',')
                ?: prefs(activity).getString(KEY_ORDER, null)?.split(',').orEmpty()
            val shownSaved = savedInstanceState?.getString(STATE_SHOWN)?.split(',')?.toSet()
            rows.clear()
            rows += CANDIDATES.map { id ->
                val name = nameOf(activity, id)
                val shown = shownSaved?.let { name in it } ?: (name !in hidden)
                Chip(id, shown || id in ALWAYS)
            }.sortedBy { order.indexOf(nameOf(activity, it.id)).let { i -> if (i < 0) Int.MAX_VALUE else i } }
        }

        override fun onSaveInstanceState(outState: Bundle) {
            super.onSaveInstanceState(outState)
            val a = activity ?: return
            outState.putString(STATE_ORDER, rows.joinToString(",") { nameOf(a, it.id) })
            outState.putString(STATE_SHOWN, rows.filter { it.shown }.joinToString(",") { nameOf(a, it.id) })
        }

        @Composable
        override fun Content() {
            val listState = rememberLazyListState()
            val reorder = rememberReorderState(
                listState = listState,
                group = GROUP,
                onMove = { from, to -> move(idOf(from), idOf(to)) },
                // Nothing is saved before Done.
                onDrop = {},
            )
            val cs = MaterialTheme.colorScheme
            // The kit's dialog window (inset like every kit dialog); Reset apart at the start of the
            // action row, so it never reads as a confirm beside Done.
            FormDialog(
                onDismissRequest = { dismiss() },
                title = { Text(stringResource(R.string.chip_customize)) },
                text = {
                    Column {
                        Text(
                            stringResource(R.string.chip_customize_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 16.dp),
                        )
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxWidth().heightIn(max = MAX_LIST_HEIGHT),
                            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                        ) {
                            itemsIndexed(rows, key = { _, r -> keyOf(r.id) }) { i, r ->
                                Box(reorder.itemModifier(this, keyOf(r.id))) {
                                    ChipRow(r, i, rows.size, reorder)
                                }
                            }
                        }
                    }
                },
                // Done is the main action: the kit's filled pill with Lumora's halo, as every dialog of
                // the list pages (Install, Refresh, Play a link).
                confirmButton = { LumoraDialogMainAction(stringResource(R.string.done), onClick = { done() }) },
                neutralButton = {
                    TextButton(onClick = { reset() }, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.chip_reset))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { dismiss() }, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        @Composable
        private fun ChipRow(r: Chip, index: Int, count: Int, reorder: ReorderState) {
            val key = keyOf(r.id)
            val interactions = remember { MutableInteractionSource() }
            val haptics = LocalHapticFeedback.current
            val always = r.id in ALWAYS
            val moveUp = stringResource(R.string.r2hp_move_up)
            val moveDown = stringResource(R.string.r2hp_move_down)
            val title = titleOf(r.id)
            SegmentedListItem(
                onClick = {
                    if (always) return@SegmentedListItem
                    haptics.performHapticFeedback(if (r.shown) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                    toggle(r.id)
                },
                shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
                modifier = Modifier
                    .longPressReorder(reorder, key, interactions)
                    .semantics {
                        role = Role.Switch
                        toggleableState = ToggleableState(r.shown)
                        customActions = buildList {
                            if (index > 0) add(CustomAccessibilityAction(moveUp) { moveBy(r.id, -1); true })
                            if (index < count - 1) add(CustomAccessibilityAction(moveDown) { moveBy(r.id, 1); true })
                        }
                    },
                leadingContent = { Icon(symbolOf(r.id), contentDescription = null) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // The row is the switch's touch target (and its voice): the switch only shows it.
                        RowSwitch(r.shown, locked = always)
                        Handle(reorder, key, interactions)
                    }
                },
                supportingContent = if (always) {
                    { Text(stringResource(R.string.shell_chip_always), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                } else null,
                colors = LumoraListDefaults.colors(container = MaterialTheme.colorScheme.surfaceContainerHighest),
                interactionSource = interactions,
                content = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            )
        }

        /**
         * The row's switch, readable on the dialog's rows (surfaceContainerHighest): on = the track in
         * primary, the thumb in onPrimary with its tick in primary (the scheme's own contrast pair; a
         * dark tick on the dark thumb vanished); off = the M3 outline look. [locked] (Settings,
         * always shown) reads as on-but-fixed: a dimmed primary track and a lock on the thumb, made
         * opaque over the row (a translucent disabled track vanished into the row).
         */
        @Composable
        private fun RowSwitch(checked: Boolean, locked: Boolean) {
            val cs = MaterialTheme.colorScheme
            val row = cs.surfaceContainerHighest
            val lockedTrack = cs.primary.copy(alpha = 0.45f).compositeOver(row)
            val lockedThumb = cs.onPrimary.copy(alpha = 0.85f).compositeOver(lockedTrack)
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = !locked,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = cs.onPrimary,
                    checkedTrackColor = cs.primary,
                    checkedIconColor = cs.primary,
                    checkedBorderColor = Color.Transparent,
                    uncheckedThumbColor = cs.outline,
                    uncheckedTrackColor = row,
                    uncheckedBorderColor = cs.outline,
                    uncheckedIconColor = row,
                    disabledCheckedThumbColor = lockedThumb,
                    disabledCheckedTrackColor = lockedTrack,
                    disabledCheckedIconColor = lockedTrack,
                    disabledCheckedBorderColor = Color.Transparent,
                ),
                thumbContent = {
                    Icon(
                        when {
                            locked -> LumoraIcons.lock
                            checked -> LumoraIcons.check
                            else -> LumoraIcons.close
                        },
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                },
            )
        }

        /** The drag handle (LumoraIcons.dragHandle): a touch-and-move on it drags the row at once. */
        @Composable
        private fun Handle(state: ReorderState, key: String, interactions: MutableInteractionSource) {
            Box(
                Modifier
                    .size(HANDLE_SIZE)
                    .pointerInput(state, key) {
                        detectDragGestures(
                            onDragStart = { state.start(key, interactions) },
                            onDrag = { change, amount ->
                                change.consume()
                                state.drag(amount.y)
                            },
                            onDragEnd = { state.end() },
                            onDragCancel = { state.end() },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    LumoraIcons.dragHandle,
                    contentDescription = stringResource(R.string.chip_drag),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        @Composable
        private fun titleOf(id: Int): String = stringResource(
            when (id) {
                R.id.action_categories -> R.string.all_categories
                R.id.action_edit_rows -> R.string.edit_rows
                R.id.action_downloads -> R.string.downloads
                // The way it reads in the strip now: to the other source.
                R.id.action_switch_source -> if (inStremio()) R.string.switch_to_iptv else R.string.switch_to_stremio
                else -> R.string.settings
            }
        )

        /** A Stremio profile is in use (the stored playlist is the last profile; MainActivity's rule). */
        private fun inStremio(): Boolean {
            val last = app.stremioProfiles.lastProfile
            return last > 0 && app.settings.activePlaylistId == last
        }

        /** Moves [fromId]'s row to where [toId]'s is (a drag passing a neighbour). */
        internal fun move(fromId: Int, toId: Int) {
            val from = rows.indexOfFirst { it.id == fromId }
            val to = rows.indexOfFirst { it.id == toId }
            if (from < 0 || to < 0 || from == to) return
            rows.add(to, rows.removeAt(from))
        }

        /** One place up (-1) or down (+1): the screen reader's Move up / Move down. */
        private fun moveBy(id: Int, delta: Int) {
            val from = rows.indexOfFirst { it.id == id }
            val to = from + delta
            if (from < 0 || to !in rows.indices) return
            rows.add(to, rows.removeAt(from))
        }

        /** Turns [id]'s button on or off (Settings stays on). */
        internal fun toggle(id: Int) {
            if (id in ALWAYS) return
            val i = rows.indexOfFirst { it.id == id }
            if (i >= 0) rows[i] = rows[i].copy(shown = !rows[i].shown)
        }

        /** Done: the order and the hidden buttons saved, the strip told. */
        internal fun done() {
            val a = activity ?: return
            prefs(a).edit {
                putString(KEY_ORDER, rows.joinToString(",") { nameOf(a, it.id) })
                putStringSet(KEY_HIDDEN, rows.filter { !it.shown && it.id !in ALWAYS }.map { nameOf(a, it.id) }.toSet())
            }
            result(KEY_RESULT)
            dismiss()
        }

        /** Reset: the default order and set, the strip told. */
        private fun reset() {
            val a = activity ?: return
            prefs(a).edit { remove(KEY_ORDER); remove(KEY_HIDDEN) }
            result(KEY_RESULT)
            dismiss()
        }

        companion object {
            const val TAG = "chip_order"
            private const val STATE_ORDER = "order"
            private const val STATE_SHOWN = "shown"

            /** The rows' group for the reorder (their list keys: [groupItemKey]). */
            private const val GROUP = "chips"
            private val MAX_LIST_HEIGHT = 420.dp
            private val HANDLE_SIZE = 40.dp

            private fun keyOf(id: Int): String = groupItemKey(GROUP, id.toString())
            private fun idOf(key: String): Int = key.removePrefix(groupItemKey(GROUP, "")).toIntOrNull() ?: -1
        }
    }
}
