@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.m3e.components

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentManager
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.m3e.LumoraLightTheme
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.sheetTitle
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import kotlinx.coroutines.launch

/*
 * One choice out of a list, the Lumora way (docs/M3E_MIGRATION.md "Shared kit").
 *
 * THE FOLD RULE. Folding or unfolding the Fold recreates the activity, and everything that holds a
 * lambda of the old screen dies with it (that is also what the SESL PopupMenu / AlertDialog it
 * replaces did). So:
 *  - A View caller whose choice must survive a fold uses [ChoiceDialogFragment] /
 *    [ConfirmDialogFragment]: built ONLY from arguments, the answer comes back as a fragment result
 *    on a request key (with a payload of the caller's own, echoed), never through a callback.
 *  - A Compose page uses the composables ([ChoiceDialog], [ChoiceSheet], [ConfirmDialog]) in-page,
 *    with "is it open" in rememberSaveable state, so the recreated page opens it again.
 *  - A caller that only has lambdas (a long-press menu on a View) uses LumoraOverlay: the overlay is
 *    never restored after a recreate, so the choice simply closes on a fold, as the old popup did.
 */

/**
 * A single choice as an M3E dialog: ChoiceSheet's segmented tonal rows (the checked one in the kit's
 * checked fill, [LumoraChipDefaults.checkedTonal], a radio on every row) in Lumora light ([LumoraLightTheme]),
 * in a list at most 420dp tall, a tap on a row picks it
 * and closes the dialog, Cancel is the only button. In the kit's dialog window ([FormDialog]: 280-560dp
 * wide, 24dp of screen on each side), as ConfirmDialog and the form dialogs. THE backup feed picker's
 * look, wherever it opens (Search's in-page one and the fold-safe BackupChannelDialog alike).
 *
 * A tap calls [onDismiss] first, then [onPick] with the row's index (so a pick that opens a follow-up
 * dialog is not closed by the dismiss). [checked] is the row shown selected (-1: none); the list
 * opens with it in view (a backup feed far down a group of hundreds).
 */
@Composable
fun ChoiceDialog(
    title: String,
    labels: List<String>,
    checked: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val items = remember(labels) { labels.map { ChoiceItem(it) } }
    ChoiceDialog(title = title, items = items, checked = checked, onPick = onPick, onDismiss = onDismiss)
}

/**
 * [ChoiceDialog] whose rows may carry a second line ([ChoiceItem.supporting]: what tells two
 * rows of the same name apart, e.g. two feeds of one channel) and an icon.
 */
@Composable
@JvmName("ChoiceDialogItems")
fun ChoiceDialog(
    title: String,
    items: List<ChoiceItem>,
    checked: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (checked - 2).coerceAtLeast(0))
    // Lumora light: the title's scheme when one is on show, else Lumora's own amber, never the
    // hue-free graphite (a fully grey list with a grey selected slab read as a stock list, round 2).
    // The kit's dialog window (FormDialog): inset from the screen's sides like every kit dialog (an
    // AlertDialog took the activity theme's width and laid its full-width rows edge to edge).
    LumoraLightTheme {
    FormDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
        // The kit's dim comes with FormDialog.
        title = { Text(title) },
        // The rows carry 12dp of their own padding: no dead band above Cancel.
        bodyGap = 4.dp,
        text = {
            // The rows are the kit's one "pick one" row, the same as ChoiceSheet's: M3E segmented
            // tonal rows, the checked one in the kit's checked fill (the set chip's tonal accent), labels in
            // onSurface (a bare radio list read grey and disabled next to the sheet, round 1 critics).
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = ChoiceDialogMaxListHeight),
                state = list,
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                itemsIndexed(items) { i, item ->
                    val on = i == checked
                    LumoraSegmentedItem(
                        index = i,
                        count = items.size,
                        selected = on,
                        gap = false,
                        onClick = {
                            onDismiss()
                            onPick(i)
                        },
                        leading = item.icon?.let { icon -> @Composable { Icon(icon, contentDescription = null) } },
                        supporting = item.supporting,
                        // A radio on every row (the single-choice affordance), the picked one in
                        // the accent; the row itself is the touch target (the radio takes no clicks).
                        trailing = { RadioButton(selected = on, onClick = null) },
                        role = Role.RadioButton,
                        // The dialog window's own tone (FormDialog is never field-tinted): the
                        // scheme's row colour, not LumoraSheetDefaults' (a page's field tints).
                        colors = LumoraListDefaults.colors(MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        Text(item.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
    )
    }
}

/**
 * One row of a [ChoiceSheet] / [GroupedChoiceSheet]: its label, an optional second line, an optional
 * icon ([LumoraIcons.favouriteFilled] is drawn as the kit's [LumoraFavouriteMark], as on Live TV's
 * rows) and an optional short value at the row's end ([trailing]: a count, as Live TV's rows end).
 */
@Immutable
data class ChoiceItem(
    val label: String,
    val supporting: String? = null,
    val icon: ImageVector? = null,
    val trailing: String? = null,
    /** A colour to choose: a disc of it before the words. */
    val colour: Color? = null,
)

/**
 * One group of a [GroupedChoiceSheet]: its subheader ([header], a [LumoraSubheader]; null: none, a
 * gap above the group instead) and its rows, one segmented group.
 */
@Immutable
data class ChoiceGroup(val header: String?, val items: List<ChoiceItem>)

/**
 * A single choice out of a list (genres, groups, categories, every Settings ▾ row) as a modal bottom
 * sheet of segmented rows; the checked one is selected and carries a trailing tick. The list starts
 * with the checked row in view. A tap slides the sheet away, then calls [onDismiss] and [onPick]
 * (once: a second tap while it slides does nothing, as [LumoraActionSheet]).
 * [info]: a line of help under the title (what the choice does), in onSurfaceVariant.
 */
@Composable
@JvmName("ChoiceSheetItems")
fun ChoiceSheet(
    title: String,
    items: List<ChoiceItem>,
    checked: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
    info: String? = null,
) {
    val sheetState = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (checked - 2).coerceAtLeast(0))
    var picked by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LumoraSheetDefaults.containerColor(),
        contentColor = cs.onSurface,
        scrimColor = LumoraSheetDefaults.scrimColor(),
    ) {
        LumoraSheetHeader(title, info)
        LazyColumn(
            state = list,
            // One radio group for TalkBack (each row is a RadioButton).
            modifier = Modifier.selectableGroup(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            itemsIndexed(items) { i, item ->
                ChoiceSheetRow(item, index = i, count = items.size, on = i == checked, gap = false) {
                    if (!picked) {
                        picked = true
                        scope.launch { sheetState.hide() }.invokeOnCompletion {
                            onDismiss()
                            onPick(i)
                        }
                    }
                }
            }
            item { LumoraSheetBottom() }
        }
    }
}

/**
 * A kit sheet's title: [sheetTitle] (the dialogs' title style, on the header face) in onSurface, a
 * heading for TalkBack, at most two lines. Every kit sheet's title takes it, so sheets and dialogs
 * read as one kit.
 */
@Composable
fun LumoraSheetTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.sheetTitle,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * Inside a kit dialog's window (any of its slots): the window's dim at [DialogScrimAlpha], so the
 * dialog stands clearly apart from an always-dark page (the theme's ~60% dim left the Settings rows
 * around "Delete Gold IPTV?" fully readable, round 1 critics). One write per composition, nothing
 * per frame. [FormDialog] applies it itself, so every kit dialog has it.
 */
@Composable
fun LumoraDialogScrim(amount: Float = DialogScrimAlpha) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect { window?.setDimAmount(amount) }
}

/** How much a kit dialog dims the page behind it (the sheets' scrim clamps to the same top). */
const val DialogScrimAlpha = 0.8f

/**
 * The title's light of the page an overlay opens over: the field tints of a page that stands on the
 * breathing field or the guides' deep page (Live TV, its category lists, the TV guide), provided by
 * that page around itself AND its in-page sheets and menus. The kit's sheets
 * ([LumoraSheetDefaults]) and the page's menus ([LumoraPageMenuDefaults]) then wear the field's own
 * colour lifted a tone, never the scheme's grey-brown neutrals: on a maroon page the menu came up
 * khaki, the sheets #211A16 and the checked row brown (round 3 critics: the page's second colour
 * family came back the moment anything opened). Null (the default, and Living art off): the
 * scheme's containers, as before. Overlays opened through LumoraOverlay (a composition of their
 * own) never see it.
 */
val LocalLumoraFieldTints = compositionLocalOf<LumoraFieldTints?> { null }

/**
 * The kit's modal sheets, one look (ChoiceSheet, Add playlist, ...): a raised surfaceContainerHigh
 * sheet over the page dimmed as much as under the form dialogs (the theme's window dim, 50-80%),
 * not M3's light 32% scrim, so its top edge reads over a near-black page; its rows one tone up
 * again (surfaceContainerHighest). Over a page on the title's light ([LocalLumoraFieldTints]): the
 * same ladder in the field's own colour (the sheet the field's base tint, as the guide's grid card:
 * lifted and a little under the rows' chroma, never the raw mid tone's saturated slab, round 4
 * critics; its rows Live TV's cards; the checked row the page accent's touch over them, as the
 * guide's selected programme), so a sheet never brings a second colour family onto a maroon page.
 */
object LumoraSheetDefaults {
    @Composable
    fun containerColor(): Color = LocalLumoraFieldTints.current?.base ?: MaterialTheme.colorScheme.surfaceContainerHigh

    @Composable
    fun rowColor(): Color = LocalLumoraFieldTints.current?.card ?: MaterialTheme.colorScheme.surfaceContainerHighest

    /** A sheet about the title behind it, and a card on it: a step lower, leaning into the title's own colour, never a neutral grey slab. */
    @Composable
    fun titleColor(): Color = lerp(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.colorScheme.primaryContainer, TITLE_TINT)

    @Composable
    fun titleRowColor(): Color = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.primaryContainer, TITLE_TINT)

    /** A field or an unpicked chip on it: the step above its cards. */
    @Composable
    fun titleChipColor(): Color = lerp(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.primaryContainer, TITLE_TINT)

    private const val TITLE_TINT = 0.32f

    /**
     * A kit sheet's rows: [rowColor], the checked one in the title's primaryContainer
     * ([LumoraListDefaults.colors]); on the title's light the checked row is the accent's touch
     * ([SELECTED_TOUCH]) over the field's row with the page's light ink, never a container of
     * another hue (an orange primaryContainer slab on a red page).
     */
    @Composable
    fun rowColors(): ListItemColors {
        val tints = LocalLumoraFieldTints.current ?: return LumoraListDefaults.colors(rowColor())
        val cs = MaterialTheme.colorScheme
        val selected = cs.primary.copy(alpha = SELECTED_TOUCH).compositeOver(tints.card)
        return ListItemDefaults.segmentedColors(
            containerColor = tints.card,
            disabledContainerColor = tints.card,
            selectedContainerColor = selected,
            selectedContentColor = cs.onSurface,
            selectedLeadingContentColor = cs.onSurface,
            selectedTrailingContentColor = cs.onSurface,
            selectedSupportingContentColor = cs.onSurface,
        )
    }

    /** How much of the page's accent lies over a field-tinted checked row (the guide's selected cell's). */
    const val SELECTED_TOUCH = 0.30f

    @Composable
    fun scrimColor(): Color {
        val context = LocalContext.current
        val dim = remember(context) {
            val a = context.obtainStyledAttributes(intArrayOf(android.R.attr.backgroundDimAmount))
            try { a.getFloat(0, 0.6f) } finally { a.recycle() }
        }
        return Color.Black.copy(alpha = dim.coerceIn(0.5f, DialogScrimAlpha))
    }
}

/**
 * The foot of every kit sheet (a [ModalBottomSheet]'s last child): the navigation bar's height, and
 * never less than [SheetBottomFloor], so the last row (a button group, a list's last item) always
 * sits clear of the gesture handle, also where the sheet's window reports no (or an already
 * consumed) navigation-bar inset: the last row sat ~18dp from the edge, on the handle (round 4).
 */
@Composable
fun LumoraSheetBottom() {
    // heightIn first: the inset's exact height is then coerced up to the floor.
    Spacer(Modifier.heightIn(min = SheetBottomFloor).windowInsetsBottomHeight(WindowInsets.navigationBars))
}

/** The least room under a sheet's last row, past its own bottom padding (the gesture handle's band). */
val SheetBottomFloor = 16.dp

/**
 * A single choice out of a long list that falls into groups (THE category sheet: Live TV's channel
 * lists and the TV guide alike) as the kit's modal sheet: [LumoraSheetTitle], then each
 * [ChoiceGroup] as one segmented group under its [LumoraSubheader] (or a gap, without one), every
 * row with its count at its end ([ChoiceItem.trailing]) and the checked one selected with a tick
 * ([LumoraSheetDefaults.rowColors]), [LumoraSheetBottom] under the last. [checked] and the index
 * [onPick] gets count the rows of every group in order (-1: none checked). The list opens with the
 * checked row in view; a tap slides the sheet away, then calls [onDismiss] and [onPick] (once).
 */
@Composable
fun GroupedChoiceSheet(
    title: String,
    groups: List<ChoiceGroup>,
    checked: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
    info: String? = null,
) {
    val lines = remember(groups) { choiceLines(groups) }
    val checkedLine = remember(lines, checked) { lines.indexOfFirst { it is ChoiceLine.Row && it.flat == checked } }
    val sheetState = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (checkedLine - 2).coerceAtLeast(0))
    var picked by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LumoraSheetDefaults.containerColor(),
        contentColor = cs.onSurface,
        scrimColor = LumoraSheetDefaults.scrimColor(),
    ) {
        LumoraSheetHeader(title, info)
        LazyColumn(
            state = list,
            // One radio group for TalkBack (each row is a RadioButton).
            modifier = Modifier.selectableGroup(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        ) {
            itemsIndexed(lines) { _, line ->
                when (line) {
                    is ChoiceLine.Header -> LumoraSubheader(line.text, top = if (line.first) 0.dp else GroupedSheetHeaderTop)
                    ChoiceLine.Gap -> Spacer(Modifier.heightIn(min = GroupedSheetGap))
                    is ChoiceLine.Row -> ChoiceSheetRow(line.item, index = line.index, count = line.size, on = line.flat == checked, gap = true) {
                        if (!picked) {
                            picked = true
                            scope.launch { sheetState.hide() }.invokeOnCompletion {
                                onDismiss()
                                onPick(line.flat)
                            }
                        }
                    }
                }
            }
            item { LumoraSheetBottom() }
        }
    }
}

/** One line of a [GroupedChoiceSheet]'s list. */
private sealed interface ChoiceLine {
    class Header(val text: String, val first: Boolean) : ChoiceLine
    data object Gap : ChoiceLine
    /** [flat]: its index over every group's rows; [index] of [size]: its place in its group. */
    class Row(val item: ChoiceItem, val flat: Int, val index: Int, val size: Int) : ChoiceLine
}

private fun choiceLines(groups: List<ChoiceGroup>): List<ChoiceLine> {
    val out = ArrayList<ChoiceLine>()
    var flat = 0
    groups.filter { it.items.isNotEmpty() }.forEachIndexed { g, group ->
        when {
            group.header != null -> out += ChoiceLine.Header(group.header, first = g == 0)
            g > 0 -> out += ChoiceLine.Gap
        }
        group.items.forEachIndexed { i, item -> out += ChoiceLine.Row(item, flat++, i, group.items.size) }
    }
    return out
}

/** Above a [GroupedChoiceSheet]'s subheader (past the group above it). */
private val GroupedSheetHeaderTop = 16.dp

/** Between two groups of a [GroupedChoiceSheet] when the second has no subheader. */
private val GroupedSheetGap = 12.dp

/**
 * A kit sheet's choice row ([ChoiceSheet], [GroupedChoiceSheet]): the segmented row in
 * [LumoraSheetDefaults.rowColors], its icon (a favourite's heart as [LumoraFavouriteMark]), second
 * line, the [ChoiceItem.trailing] value at its end and, checked, the tick after it.
 */
@Composable
private fun ChoiceSheetRow(item: ChoiceItem, index: Int, count: Int, on: Boolean, gap: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val end = item.trailing
    LumoraSegmentedItem(
        index = index,
        count = count,
        selected = on,
        gap = gap,
        onClick = onClick,
        leading = item.colour?.let { c ->
            @Composable { Box(Modifier.size(24.dp).background(c, CircleShape)) }
        } ?: item.icon?.let { icon ->
            @Composable { if (icon == LumoraIcons.favouriteFilled) LumoraFavouriteMark() else Icon(icon, contentDescription = null) }
        },
        supporting = item.supporting,
        trailing = when {
            end != null -> {
                {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // The count in the row's quieter ink; on the checked row its own ink.
                        Text(end, style = MaterialTheme.typography.labelLarge, color = if (on) androidx.compose.material3.LocalContentColor.current else cs.onSurfaceVariant, maxLines = 1)
                        if (on) {
                            Spacer(Modifier.width(12.dp))
                            Icon(LumoraIcons.check, contentDescription = null)
                        }
                    }
                }
            }
            on -> {
                { Icon(LumoraIcons.check, contentDescription = null) }
            }
            else -> null
        },
        role = Role.RadioButton,
        colors = LumoraSheetDefaults.rowColors(),
    ) {
        Text(item.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** [ChoiceSheet] with plain labels. */
@Composable
fun ChoiceSheet(
    title: String,
    labels: List<String>,
    checked: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
    info: String? = null,
) {
    val items = remember(labels) { labels.map { ChoiceItem(it) } }
    ChoiceSheet(title = title, items = items, checked = checked, onPick = onPick, onDismiss = onDismiss, info = info)
}

/** A kit sheet's head: [LumoraSheetTitle] and, when given, a line of help under it. */
@Composable
private fun LumoraSheetHeader(title: String, info: String?) {
    LumoraSheetTitle(title, Modifier.padding(start = 24.dp, end = 24.dp, bottom = if (info != null) 4.dp else 12.dp))
    if (info != null) {
        Text(
            info,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One row of a [LumoraActionSheet]: its icon, label, an optional second line, and what it does. */
@Immutable
data class ActionItem(
    val icon: ImageVector?,
    val label: String,
    val supporting: String? = null,
    val run: () -> Unit,
)

/**
 * A few actions as the kit's modal sheet (Download folder: choose one, or the app's own): the
 * [ChoiceSheet] look (raised surfaceContainerHigh sheet over the kit's scrim, [LumoraSheetTitle],
 * segmented rows one tone up, [LumoraSheetBottom]), each row's icon in the page's primary. A tap
 * slides the sheet away, then calls [onDismiss] and the row's action (once: a second tap while it
 * slides does nothing).
 */
@Composable
fun LumoraActionSheet(title: String, actions: List<ActionItem>, onDismiss: () -> Unit) {
    LumoraActionSheet(groups = listOf(actions), onDismiss = onDismiss) { LumoraSheetHeader(title, null) }
}

/**
 * [LumoraActionSheet] with its actions in [groups] (a gap between groups) under a [header] of the
 * caller's own, e.g. the long-press sheet's (ItemActions: the title's poster with Lumora's glow beside
 * its [LumoraSheetTitle]). Null: no header. The same sheet, scrim, rows and foot as every kit sheet.
 */
@Composable
fun LumoraActionSheet(
    groups: List<List<ActionItem>>,
    onDismiss: () -> Unit,
    header: (@Composable () -> Unit)?,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LumoraSheetDefaults.containerColor(),
        contentColor = cs.onSurface,
        scrimColor = LumoraSheetDefaults.scrimColor(),
    ) {
        header?.invoke()
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            groups.forEachIndexed { g, group ->
                itemsIndexed(group) { i, a ->
                    LumoraSegmentedItem(
                        index = i,
                        count = group.size,
                        gap = false,
                        modifier = if (g > 0 && i == 0) Modifier.padding(top = ActionSheetGroupGap) else Modifier,
                        onClick = {
                            if (!picked) {
                                picked = true
                                scope.launch { sheetState.hide() }.invokeOnCompletion {
                                    onDismiss()
                                    a.run()
                                }
                            }
                        },
                        leading = a.icon?.let { icon -> @Composable { Icon(icon, contentDescription = null, tint = cs.primary) } },
                        supporting = a.supporting,
                        colors = LumoraListDefaults.colors(LumoraSheetDefaults.rowColor()),
                    ) {
                        Text(a.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item { LumoraSheetBottom() }
        }
    }
}

/** Between two groups of a [LumoraActionSheet] (past the rows' own segmented gap). */
private val ActionSheetGroupGap = 12.dp

/**
 * A yes / no question (Delete this playlist?): [confirmLabel] and Cancel. Either button closes it
 * ([onDismiss]); Confirm then calls [onConfirm]. Confirm is the kit's [LumoraDialogMainAction] (a filled
 * pill with the halo); [destructive]: that pill in the error colour, without the halo.
 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String?,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    ConfirmDialogContent(
        title = title,
        message = message,
        confirmLabel = confirmLabel,
        destructive = destructive,
        onConfirmClick = {
            onDismiss()
            onConfirm()
        },
        onCancel = onDismiss,
    )
}

/** The dialog itself: [onConfirmClick] for the confirm button, [onCancel] for Cancel, Back and outside. */
@Composable
internal fun ConfirmDialogContent(
    title: String,
    message: String?,
    confirmLabel: String,
    destructive: Boolean,
    onConfirmClick: () -> Unit,
    onCancel: () -> Unit,
) {
    LumoraLightTheme {
    FormDialog(
        onDismissRequest = onCancel,
        // The main action as every kit dialog shows it (Play a link, the PIN): a filled M3E pill
        // with Lumora's halo, Cancel a text button beside it. Destructive: the pill in the error
        // colour and NO halo (a glowing Delete read as celebratory, round 1 critics; a plain coral
        // TextButton here was a second dialog kit, round 3).
        confirmButton = { LumoraDialogMainAction(confirmLabel, onConfirmClick, destructive = destructive) },
        dismissButton = { TextButton(onClick = onCancel, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
        title = { Text(title) },
        text = message?.let { { Text(it) } },
    )
    }
}

/**
 * A dialog's main action, the kit's one look for it (docs/M3E_MIGRATION.md "Lumora light": main
 * actions get the halo): a filled M3E Button (press-squish shapes) whose halo is lit at rest
 * ([LumoraGlowDefaults.ACTION_REST]) and brighter while pressed, none while disabled. In a
 * [HaloTarget], so the halo fits the visible pill, not the 48dp touch box around it. [destructive]:
 * error / onError fill and no halo at all (Lumora light celebrates main actions; a destructive one
 * must not glow). [modifier] goes on the target box; [fillWidth]:
 * the pill fills it (a full-width action passes Modifier.fillMaxWidth() too).
 */
@Composable
fun LumoraDialogMainAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    fillWidth: Boolean = false,
) {
    // Lumora light: a main action always reads as THE action. With a title on show it is the title's
    // primary; without one, Lumora's amber with its onPrimary, never the graphite's pale grey pill
    // (Play a link's Play read as disabled, round 2 critics). A no-op where the scheme has a colour.
    LumoraLightTheme { DialogMainActionBody(label, onClick, modifier, enabled, destructive, fillWidth) }
}

@Composable
private fun DialogMainActionBody(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    destructive: Boolean,
    fillWidth: Boolean,
) {
    val cs = MaterialTheme.colorScheme
    val shapes = ButtonDefaults.shapes()
    val press = remember { MutableInteractionSource() }
    HaloTarget(modifier) {
        val base = if (fillWidth) Modifier.fillMaxWidth() else Modifier
        Button(
            onClick = onClick,
            enabled = enabled,
            shapes = shapes,
            interactionSource = press,
            colors = if (destructive) ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError) else ButtonDefaults.buttonColors(),
            modifier = if (enabled && !destructive) {
                base.lumoraGlow(
                    shapes.shape,
                    press,
                    rest = LumoraGlowDefaults.ACTION_REST,
                    halo = LumoraGlowDefaults.HaloAction,
                    rim = false,
                )
            } else base,
        ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/**
 * The theme of a kit dialog that opens in its own fragment (M3eDialogFragment): EXACTLY the page's
 * own LumoraTheme. The title palette while the activity shows one, else Lumora's own amber light
 * ([LumoraLightTheme], as Settings and the list pages wear), never the hue-free graphite (an all-grey
 * dialog with a grey selected row read as a stock list, round 2 critics). It used to fall back to
 * the brand violet seed, which painted art-less dialogs (Delete playlist?, the backup feed) in stock
 * M3 purple with a lavender Cancel over a warm page (round 3 critics). LumoraTheme follows the
 * activity's LumenHost itself; one theme, no branch, so the dialog is not remade when art arrives.
 */
@Composable
fun LumoraDialogTheme(content: @Composable () -> Unit) {
    // Without a title colour: Lumora's own light (as Settings and the list pages), not graphite.
    LumoraTheme(seed = null) { LumoraLightTheme(content) }
}

/** The tallest a [ChoiceDialog]'s list gets before it scrolls. */
private val ChoiceDialogMaxListHeight = 420.dp

/**
 * Shows a kit dialog on [fm] unless one with [tag] is already up (a double tap), like
 * [M3eDialogFragment.show], except that a dialog on its way out does not count as up.
 *
 * Why: a row tap dismisses the dialog (a remove committed with commitAllowingStateLoss, which runs
 * later) and sends the result, and a STARTED listener hears it synchronously. When that listener
 * shows a follow-up with the same tag, the old dialog is still added, so a plain tag guard found it
 * and dropped the follow-up without a word. A dialog that has answered or been cancelled is
 * `closing`, and one whose remove has run is `isRemoving`: the new one is added after the old
 * one's remove, so the tag then finds the new one.
 */
private fun showKitDialog(fm: FragmentManager, dialog: M3eDialogFragment, tag: String) {
    val up = fm.findFragmentByTag(tag)
    val stillUp = up != null && !up.isRemoving &&
        (up as? ChoiceDialogFragment)?.closing != true &&
        (up as? ConfirmDialogFragment)?.closing != true
    if (stillUp) return
    fm.beginTransaction().add(android.R.id.content, dialog, tag).commit()
}

/**
 * [ChoiceDialog] that survives a fold: built only from its arguments, the pick comes back as a
 * fragment result on the request key, on the FragmentManager it was shown on (the activity's):
 * [KEY_INDEX] plus every extra of the caller's payload, echoed. Cancel sends nothing.
 *
 * ```
 * // onCreate (the activity) or onViewCreated (a fragment: requireActivity().supportFragmentManager):
 * fm.setFragmentResultListener("sort", owner) { _, b -> applySort(b.getInt(ChoiceDialogFragment.KEY_INDEX)) }
 * ChoiceDialogFragment.newInstance("sort", title, labels, checked).show(fm)
 * ```
 *
 * The listener may open a follow-up dialog, even another ChoiceDialogFragment with the same tag:
 * see [showKitDialog].
 */
class ChoiceDialogFragment : M3eDialogFragment() {

    @Composable
    override fun Content() {
        val args = requireArguments()
        val labels = remember { args.getStringArrayList(ARG_LABELS)?.toList() ?: emptyList() }
        LumoraDialogTheme { ChoiceDialog(
            title = args.getString(ARG_TITLE).orEmpty(),
            labels = labels,
            checked = args.getInt(ARG_CHECKED, -1),
            onPick = { pick(it) },
            onDismiss = {
                closing = true
                dismiss()
            },
        ) }
    }

    /**
     * True once it has been picked from or cancelled: it is on its way out, though its remove
     * (an asynchronous commit) may not have run yet. It no longer blocks a dialog with its tag.
     */
    internal var closing = false
        private set

    private var answered = false

    /** Sends the pick, once (also what a test calls instead of a tap). */
    internal fun pick(index: Int) {
        if (!isAdded || answered) return
        answered = true
        // Before the result: its listener runs right now and may show a follow-up with this tag.
        closing = true
        val args = requireArguments()
        val out = Bundle(args.getBundle(ARG_PAYLOAD) ?: Bundle()).apply { putInt(KEY_INDEX, index) }
        result(args.getString(ARG_REQUEST_KEY).orEmpty(), out)
    }

    /** Shows it on [fm] unless one with [tag] is already up (a double tap); see [showKitDialog]. */
    fun show(fm: FragmentManager, tag: String = TAG) = showKitDialog(fm, this, tag)

    companion object {
        const val TAG = "lumora_choice"

        /** The picked row's index in the result. */
        const val KEY_INDEX = "index"

        private const val ARG_REQUEST_KEY = "request_key"
        private const val ARG_TITLE = "title"
        private const val ARG_LABELS = "labels"
        private const val ARG_CHECKED = "checked"
        private const val ARG_PAYLOAD = "payload"

        fun newInstance(
            requestKey: String,
            title: String,
            labels: List<String>,
            checked: Int,
            payload: Bundle = Bundle(),
        ): ChoiceDialogFragment = ChoiceDialogFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_REQUEST_KEY, requestKey)
                putString(ARG_TITLE, title)
                putStringArrayList(ARG_LABELS, ArrayList(labels))
                putInt(ARG_CHECKED, checked)
                putBundle(ARG_PAYLOAD, payload)
            }
        }
    }
}

/**
 * [ConfirmDialog] that survives a fold: built only from its arguments, the answer comes back as a
 * fragment result on the request key: [KEY_CONFIRMED] (true for the confirm button, false for Cancel,
 * Back or a tap outside) plus every extra of the caller's payload, echoed. The listener may open a
 * follow-up dialog, even another ConfirmDialogFragment with the same tag: see [showKitDialog].
 */
class ConfirmDialogFragment : M3eDialogFragment() {

    @Composable
    override fun Content() {
        val args = requireArguments()
        LumoraDialogTheme { ConfirmDialogContent(
            title = args.getString(ARG_TITLE).orEmpty(),
            message = args.getString(ARG_MESSAGE),
            confirmLabel = args.getString(ARG_CONFIRM).orEmpty(),
            destructive = args.getBoolean(ARG_DESTRUCTIVE),
            onConfirmClick = {
                answer(true)
                dismiss()
            },
            onCancel = {
                answer(false)
                dismiss()
            },
        ) }
    }

    private var answered = false

    /**
     * True once it has answered: it is on its way out, though its remove (an asynchronous commit,
     * after the answer) has not run yet. It no longer blocks a dialog with its tag.
     */
    internal val closing: Boolean get() = answered

    /** Sends the answer, once (also what a test calls instead of a tap). */
    internal fun answer(confirmed: Boolean) {
        if (!isAdded || answered) return
        // Before the result: its listener runs right now and may show a follow-up with this tag.
        answered = true
        val args = requireArguments()
        val out = Bundle(args.getBundle(ARG_PAYLOAD) ?: Bundle()).apply { putBoolean(KEY_CONFIRMED, confirmed) }
        result(args.getString(ARG_REQUEST_KEY).orEmpty(), out)
    }

    /** Shows it on [fm] unless one with [tag] is already up (a double tap); see [showKitDialog]. */
    fun show(fm: FragmentManager, tag: String = TAG) = showKitDialog(fm, this, tag)

    companion object {
        const val TAG = "lumora_confirm"

        /** True for the confirm button, false for Cancel / Back / outside. */
        const val KEY_CONFIRMED = "confirmed"

        private const val ARG_REQUEST_KEY = "request_key"
        private const val ARG_TITLE = "title"
        private const val ARG_MESSAGE = "message"
        private const val ARG_CONFIRM = "confirm"
        private const val ARG_DESTRUCTIVE = "destructive"
        private const val ARG_PAYLOAD = "payload"

        fun newInstance(
            requestKey: String,
            title: String,
            message: String?,
            confirmLabel: String,
            payload: Bundle = Bundle(),
            destructive: Boolean = false,
        ): ConfirmDialogFragment = ConfirmDialogFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_REQUEST_KEY, requestKey)
                putString(ARG_TITLE, title)
                putString(ARG_MESSAGE, message)
                putString(ARG_CONFIRM, confirmLabel)
                putBoolean(ARG_DESTRUCTIVE, destructive)
                putBundle(ARG_PAYLOAD, payload)
            }
        }
    }
}
