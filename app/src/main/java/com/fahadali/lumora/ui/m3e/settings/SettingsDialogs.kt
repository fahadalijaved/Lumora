@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.m3e.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.m3e.components.ActionItem
import com.fahadali.lumora.ui.m3e.components.LumoraActionSheet
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.components.LumoraListDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraSegmentedItem
import com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults

// Settings' dialogs and sheets are the kit's (docs/M3E_MIGRATION.md "Shared kit": pages use the
// kit, no private copies): the sheets are the kit's ChoiceSheet / LumoraActionSheet, the dialogs sit
// in the kit's window (FormDialog: 24dp of screen on each side, the kit's dim) with the kit's main
// action (LumoraDialogMainAction: the filled pill with Lumora's halo) and Cancel / Close as a text
// button. Round 1 critics: these were bare ModalBottomSheets and stock AlertDialogs, so a Settings
// choice and a kit choice looked like two apps, and the licence notice ran edge to edge on the cover
// screen. Each one keeps its Settings wiring: the open dialog is the host's saved key (a fold brings
// it back), a choice or an action closes it first, then runs, then rebuilds the page.

/**
 * A modal bottom sheet with one choice (the kit's [com.fahadali.lumora.ui.m3e.components.ChoiceSheet]):
 * a tap selects, the sheet slides away, then [onPick] runs with the new index (nothing when the same
 * one is tapped again). [info]: a line of help under the title.
 */
@Composable
fun ChoiceSheet(
    title: String,
    labels: List<String>,
    selectedIndex: Int,
    info: String? = null,
    onPick: (Int) -> Unit,
) {
    val host = LocalSettingsHost.current
    com.fahadali.lumora.ui.m3e.components.ChoiceSheet(
        title = title,
        labels = labels,
        checked = selectedIndex,
        onPick = { index ->
            if (index != selectedIndex) {
                onPick(index)
                host.changed()
            }
        },
        onDismiss = { host.dismiss() },
        info = info,
    )
}

/**
 * Several choices (Source filters › Hide): ticked in the dialog, applied with OK. Kept across a fold.
 * The kit's dialog with ChoiceDialog's rows (segmented tonal rows, a ticked one filled in the
 * accent container), a checkbox on each; OK is the main action.
 */
@Composable
fun MultiChoiceDialog(
    title: String,
    labels: List<String>,
    checked: Set<Int>,
    onDone: (Set<Int>) -> Unit,
) {
    val host = LocalSettingsHost.current
    var picked by rememberSaveable { mutableStateOf(checked.sorted()) }
    FormDialog(
        onDismissRequest = { host.dismiss() },
        confirmButton = {
            LumoraDialogMainAction(stringResource(android.R.string.ok), onClick = {
                host.dismiss()
                onDone(picked.toSet())
                host.changed()
            })
        },
        dismissButton = {
            TextButton(onClick = { host.dismiss() }, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) }
        },
        title = { Text(title) },
        // The rows carry their own padding: no dead band above the buttons (as ChoiceDialog).
        bodyGap = 4.dp,
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                labels.forEachIndexed { index, label ->
                    val on = index in picked
                    LumoraSegmentedItem(
                        index = index,
                        count = labels.size,
                        selected = on,
                        gap = false,
                        onClick = { picked = if (on) picked - index else (picked + index).sorted() },
                        // The row is the toggle target: the checkbox itself takes no clicks.
                        trailing = { Checkbox(checked = on, onCheckedChange = null) },
                        role = Role.Checkbox,
                        colors = LumoraListDefaults.colors(LumoraSheetDefaults.rowColor()),
                    ) {
                        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
    )
}

/**
 * A line of text to type (an API key, words to hide), in the kit's field ([LumoraFieldDefaults]).
 * What was typed survives a fold; the keyboard is up from the start, its Done saves as OK does.
 */
@Composable
fun PromptDialog(
    title: String,
    initial: String,
    message: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    onDone: (String) -> Unit,
) {
    val host = LocalSettingsHost.current
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
    }
    val focusRequester = remember { FocusRequester() }
    val done = {
        host.dismiss()
        onDone(value.text)
        host.changed()
    }
    FormDialog(
        onDismissRequest = { host.dismiss() },
        confirmButton = { LumoraDialogMainAction(stringResource(android.R.string.ok), onClick = done) },
        dismissButton = { TextButton(onClick = { host.dismiss() }, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
        title = { Text(title) },
        text = {
            val keyboard = LocalSoftwareKeyboardController.current
            Column {
                if (message != null) {
                    Text(message, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyMedium)
                }
                TextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    singleLine = true,
                    shape = LumoraFieldDefaults.shape,
                    colors = LumoraFieldDefaults.colors(),
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                )
            }
            // In the dialog's own composition, so the field is attached when this runs.
            LaunchedEffect(Unit) {
                runCatching { focusRequester.requestFocus() }
                keyboard?.show()
            }
        },
    )
}

/**
 * A short message with up to three buttons: [confirm] (the main action: the kit's haloed pill;
 * [destructive]: the error-coloured pill without the halo, as ConfirmDialog's), [neutral] (a text
 * button at the start of the row, apart from the others), and [dismissLabel] (Close / Cancel, a text
 * button). With no [confirm], [dismissLabel] is the one action, so it is the main action. Each
 * button closes the dialog, then runs its action.
 */
@Composable
fun MessageDialog(
    title: String?,
    text: String?,
    confirm: Pair<String, () -> Unit>? = null,
    neutral: Pair<String, () -> Unit>? = null,
    dismissLabel: String,
    destructive: Boolean = false,
) {
    val host = LocalSettingsHost.current
    val dismiss = { host.dismiss() }
    FormDialog(
        onDismissRequest = dismiss,
        confirmButton = {
            if (confirm != null) {
                val (label, action) = confirm
                LumoraDialogMainAction(label, onClick = {
                    host.dismiss()
                    action()
                    host.changed()
                }, destructive = destructive)
            } else {
                LumoraDialogMainAction(dismissLabel, onClick = dismiss)
            }
        },
        dismissButton = if (confirm != null) {
            { TextButton(onClick = dismiss, shapes = ButtonDefaults.shapes()) { Text(dismissLabel) } }
        } else null,
        neutralButton = neutral?.let { (label, action) ->
            {
                TextButton(onClick = {
                    host.dismiss()
                    action()
                    host.changed()
                }, shapes = ButtonDefaults.shapes()) { Text(label) }
            }
        },
        title = title?.let { { Text(it) } },
        text = text?.let { { Text(it) } },
    )
}

/**
 * A sheet of actions (Download folder: choose one, or the app's own), the kit's
 * [LumoraActionSheet]: a tap closes it, then runs the action.
 */
@Composable
fun ActionSheet(title: String, actions: List<Triple<ImageVector, String, () -> Unit>>) {
    val host = LocalSettingsHost.current
    val items = remember(actions) {
        actions.map { (icon, label, action) ->
            ActionItem(icon, label) {
                action()
                host.changed()
            }
        }
    }
    LumoraActionSheet(title, items, onDismiss = { host.dismiss() })
}
