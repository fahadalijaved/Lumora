@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.core.os.bundleOf
import com.fahadali.lumora.R
import com.fahadali.lumora.data.ParentalPin
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import com.fahadali.lumora.ui.m3e.settings.LumoraFieldDefaults
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment

/**
 * The parental PIN, or a profile's ([ARG_PROFILE]): choose (then confirm) one, or enter it to take
 * it off / to get past it. A Material 3 dialog that survives a fold ([M3eDialogFragment]: what was
 * typed, the first entry while confirming and the error under the field come back). A wrong or
 * mismatched PIN says so under the field and the dialog stays, and the keyboard is up from the
 * start. What happened goes back as [KEY_RESULT] (parental) or [KEY_PROFILE_RESULT] (a profile,
 * with its id and what the PIN was asked for). Settings' own prompt is [PinPrompt] (same steps).
 */
class PinDialog : M3eDialogFragment() {

    @Composable
    override fun Content() {
        val args = requireArguments()
        val mode = args.getString(ARG_MODE) ?: MODE_SET
        val profile = args.getLong(ARG_PROFILE, -1)
        val purpose = args.getString(ARG_PURPOSE)
        val unlockTitle = args.getString(ARG_TITLE)
        // Choosing a new PIN: the first entry, kept while it is confirmed.
        var first by rememberSaveable { mutableStateOf<String?>(null) }
        var entered by rememberSaveable { mutableStateOf("") }
        var error by rememberSaveable { mutableStateOf<Int?>(null) }
        val focus = remember { FocusRequester() }
        val title = when (mode) {
            MODE_REMOVE -> stringResource(R.string.pin_enter_current)
            MODE_UNLOCK -> unlockTitle ?: stringResource(R.string.pin_enter)
            else -> stringResource(if (first == null) R.string.pin_choose else R.string.pin_confirm)
        }
        fun done(event: String) {
            if (profile >= 0) result(KEY_PROFILE_RESULT, bundleOf(RESULT_EVENT to event, RESULT_PROFILE to profile, RESULT_PURPOSE to purpose))
            else result(KEY_RESULT, bundleOf(RESULT_EVENT to event, RESULT_PURPOSE to purpose))
            dismiss()
        }
        val pin = remember { ParentalPin(requireContext()) }
        val lock = app.profileLock
        fun right(p: String) = if (profile >= 0) lock.check(profile, p) else pin.check(p)
        val submit: () -> Unit = submit@{
            if (mode == MODE_SET) {
                when {
                    first == null && entered.length < 4 -> error = R.string.pin_too_short
                    first == null -> {
                        // Now the same again: same dialog, empty field.
                        first = entered
                        entered = ""
                        error = null
                    }
                    entered != first -> {
                        entered = ""
                        error = R.string.pin_mismatch
                    }
                    else -> {
                        if (profile >= 0) lock.set(profile, entered) else pin.set(entered)
                        done(EVENT_SET)
                    }
                }
                return@submit
            }
            if (right(entered)) {
                if (mode == MODE_REMOVE) { if (profile >= 0) lock.clear(profile) else pin.clear() }
                done(if (mode == MODE_REMOVE) EVENT_REMOVED else EVENT_UNLOCKED)
            } else {
                entered = ""
                error = R.string.pin_wrong
            }
        }
        // The kit's dialog window (24dp of screen on each side, 280-560dp wide), like every other
        // form dialog: a plain AlertDialog in this fragment ran edge to edge on the cover screen.
        FormDialog(
            onDismissRequest = { dismiss() },
            // The kit's confirm rule (as Play a link): the main action is a filled M3E button with
            // Lumora's halo (lit at rest, brighter pressed), Cancel a text button beside it.
            confirmButton = {
                LumoraDialogMainAction(label = stringResource(android.R.string.ok), onClick = submit)
            },
            dismissButton = { TextButton(onClick = { dismiss() }, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
            title = { Text(title) },
            text = {
                val keyboard = LocalSoftwareKeyboardController.current
                PinField(
                    value = entered,
                    onValueChange = { v ->
                        val more = v.length > entered.length
                        entered = v.filter { it.isDigit() }.take(MAX_DIGITS)
                        error = null
                        // The right last digit is enough: OK is for a PIN that isn't right (or a new one's first round).
                        if (more && entered.length >= 4 && if (mode == MODE_SET) entered == first else right(entered)) submit()
                    },
                    error = error,
                    modifier = Modifier.focusRequester(focus),
                    onDone = submit,
                )
                // The keyboard is up from the start (the old dialog's SOFT_INPUT_STATE_ALWAYS_VISIBLE).
                LaunchedEffect(Unit) {
                    runCatching { focus.requestFocus() }
                    keyboard?.show()
                }
            },
        )
    }

    companion object {
        const val TAG = "parental_pin"
        const val KEY_RESULT = "parental_pin_result"
        /** A profile's PIN (see [ARG_PROFILE]): its result, with [RESULT_PROFILE] and [RESULT_PURPOSE]. */
        const val KEY_PROFILE_RESULT = "profile_pin_result"
        const val RESULT_PROFILE = "profile"
        const val RESULT_PURPOSE = "purpose"
        const val RESULT_EVENT = "event"
        const val EVENT_SET = "set"
        const val EVENT_REMOVED = "removed"
        const val EVENT_UNLOCKED = "unlocked"

        /** Choose a new PIN (twice). */
        const val MODE_SET = "set"
        /** Enter the PIN to take it off. */
        const val MODE_REMOVE = "remove"
        /** Enter the PIN to show adult content again. */
        const val MODE_UNLOCK = "unlock"

        private const val ARG_MODE = "mode"
        private const val ARG_PROFILE = "profile"
        private const val ARG_PURPOSE = "purpose"
        private const val ARG_TITLE = "title"

        /** PINs are 4 to 8 digits. */
        internal const val MAX_DIGITS = 8

        /** The parental PIN; [purpose] comes back with the result (what it was asked for; null: the adult filter). */
        fun newInstance(mode: String, purpose: String? = null) = PinDialog().apply { arguments = bundleOf(ARG_MODE to mode, ARG_PURPOSE to purpose) }

        /** A profile's PIN: [purpose] comes back with the result ("open", "edit", …); [title] for unlocking. */
        fun forProfile(mode: String, profileId: Long, purpose: String, title: String? = null) = PinDialog().apply {
            arguments = bundleOf(ARG_MODE to mode, ARG_PROFILE to profileId, ARG_PURPOSE to purpose, ARG_TITLE to title)
        }
    }
}

/** The empty PIN field's slots (four: the shortest PIN); only measured, never drawn ([PinSlots]). */
private const val PIN_SLOTS = "\u2022\u2022\u2022\u2022"

/**
 * The PIN field of [PinDialog] and Settings' [PinPrompt]: the kit's field look, as every form
 * dialog's ([LumoraFieldDefaults]: a pill on surfaceContainerHighest, no underline, the same label
 * colours), with the PIN's own big digits start-aligned under the label (like every M3 filled
 * field's value), a lock and four EMPTY slots ([PinSlots]: hollow rings) until the first digit.
 * [error] (a string id) or the hint goes under it.
 */
@Composable
internal fun PinField(
    value: String,
    onValueChange: (String) -> Unit,
    error: Int?,
    modifier: Modifier = Modifier,
    onDone: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    // Start-aligned, so the dots sit under the "PIN" label (centred, they floated apart from it).
    val digits = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Start, letterSpacing = 4.sp)
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(stringResource(R.string.m3e_pin_label)) },
        leadingIcon = { Icon(LumoraIcons.lock, contentDescription = null) },
        placeholder = { PinSlots(digits) },
        shape = LumoraFieldDefaults.shape,
        colors = LumoraFieldDefaults.colors(cs),
        textStyle = digits,
        visualTransformation = PasswordVisualTransformation(),
        isError = error != null,
        supportingText = { Text(error?.let { stringResource(it) } ?: stringResource(R.string.settings_pin_hint)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}

/** FormField's colours: the kit's field look ([LumoraFieldDefaults.colors]), for a dialog's own field. */
@Composable
internal fun formFieldColors(cs: ColorScheme = MaterialTheme.colorScheme): TextFieldColors = LumoraFieldDefaults.colors(cs)

/**
 * The empty field's four slots: hollow rings where the typed PIN's filled dots will be, so a
 * dialog that has just opened never looks as if a PIN were already typed in (round 3 critics: the
 * old placeholder was the same bullets, size and tracking as a typed PIN, in a near-identical
 * colour). The row takes the typed dots' line ([digits], measured from an invisible copy that
 * TalkBack skips), so the rings sit where the first digit appears and the field never jumps.
 */
@Composable
private fun PinSlots(digits: TextStyle) {
    val ring = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    Box(contentAlignment = Alignment.CenterStart) {
        Text(PIN_SLOTS, style = digits, color = Color.Transparent, modifier = Modifier.clearAndSetSemantics {})
        Row(Modifier.padding(start = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(PIN_SLOTS.length) { Box(Modifier.size(9.dp).border(1.5.dp, ring, CircleShape)) }
        }
    }
}
