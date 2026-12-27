@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.ParentalPin
import com.fahadali.lumora.ui.m3e.components.LumoraIcons

/**
 * The PIN questions of the profile screens ("Who's watching?", its editor, "Set up <name>",
 * Downloads' other profiles) in Material 3 Expressive: the Compose prompt of Settings
 * (ui/settings/SettingsPrompts.PinPrompt) without the settings page around it. The caller keeps
 * which one is open in its own saved state (a fold brings it back); what was typed is saved here.
 *
 * The household's parental PIN ([profile] < 0) or a profile's own ([ProfileLock], [profile] >= 0).
 * [ProfilePin.MODE_UNLOCK]: enter it to get past it; [ProfilePin.MODE_SET]: choose one, then the
 * same again; [ProfilePin.MODE_REMOVE]: enter it to take it off. A wrong or mismatched PIN says so
 * under the field and the dialog stays; the keyboard is up from the start. [onDone] hears the
 * event ([ProfilePin.EVENT_UNLOCKED], [ProfilePin.EVENT_SET], [ProfilePin.EVENT_REMOVED]) once
 * the PIN was right (or set); the caller closes the dialog (it stops composing it).
 */
@Composable
fun ProfilePinDialog(
    mode: String,
    profile: Long,
    /** The question's own title ("Enter Dad's PIN"); null: the plain one for [mode]. */
    title: String? = null,
    /** What the fingerprint sheet says ("Open Dad") where a finger may do instead of the PIN; null: only the PIN. */
    finger: String? = null,
    onDismiss: () -> Unit,
    onDone: (event: String) -> Unit,
) {
    val context = LocalContext.current
    var first by rememberSaveable(mode, profile) { mutableStateOf<String?>(null) }
    var entered by rememberSaveable(mode, profile) { mutableStateOf("") }
    var error by rememberSaveable(mode, profile) { mutableStateOf<Int?>(null) }
    val focus = remember { FocusRequester() }
    val activity = LocalActivity.current
    val canFinger = remember(mode, profile) { finger != null && profile >= 0 && mode == ProfilePin.MODE_UNLOCK && activity != null && Fingerprint.ready(context) }
    var byPin by rememberSaveable(mode, profile) { mutableStateOf(!canFinger || !context.app.profileFinger.opens(profile)) }
    var next by rememberSaveable(mode, profile) { mutableStateOf(true) }
    if (!byPin && activity != null && finger != null) {
        val done by rememberUpdatedState(onDone)
        val dismiss by rememberUpdatedState(onDismiss)
        DisposableEffect(profile) {
            val end = Fingerprint.ask(activity, finger, onOk = { done(ProfilePin.EVENT_UNLOCKED) }, onPin = { byPin = true }, onCancel = { dismiss() })
            onDispose { end() }
        }
        return
    }
    val heading = when (mode) {
        ProfilePin.MODE_REMOVE -> stringResource(R.string.pin_enter_current)
        ProfilePin.MODE_UNLOCK -> title ?: stringResource(R.string.pin_enter)
        else -> stringResource(if (first == null) R.string.pin_choose else R.string.pin_confirm)
    }
    val parental = remember { ParentalPin(context) }
    val lock = context.app.profileLock
    fun right(p: String) = if (profile >= 0) lock.check(profile, p) else parental.check(p)
    val submit: () -> Unit = submit@{
        if (mode == ProfilePin.MODE_SET) {
            when {
                first == null && entered.length < MIN_DIGITS -> error = R.string.pin_too_short
                first == null -> {
                    // Now the same again: the same dialog, an empty field.
                    first = entered
                    entered = ""
                    error = null
                }
                entered != first -> {
                    entered = ""
                    error = R.string.pin_mismatch
                }
                else -> {
                    if (profile >= 0) lock.set(profile, entered) else parental.set(entered)
                    onDone(ProfilePin.EVENT_SET)
                }
            }
            return@submit
        }
        if (right(entered)) {
            if (mode == ProfilePin.MODE_REMOVE) {
                if (profile >= 0) lock.clear(profile) else parental.clear()
            }
            if (canFinger) context.app.profileFinger.set(profile, next)
            onDone(if (mode == ProfilePin.MODE_REMOVE) ProfilePin.EVENT_REMOVED else ProfilePin.EVENT_UNLOCKED)
        } else {
            entered = ""
            error = R.string.pin_wrong
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = submit, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
        title = { Text(heading) },
        text = {
            val keyboard = LocalSoftwareKeyboardController.current
            Column {
                LumoraPinField(
                    value = entered,
                    onValueChange = { v ->
                        val more = v.length > entered.length
                        entered = v.filter { it.isDigit() }.take(MAX_DIGITS)
                        error = null
                        // The right last digit is enough: OK is for a PIN that isn't right (or a new one's first round).
                        if (more && entered.length >= MIN_DIGITS && if (mode == ProfilePin.MODE_SET) entered == first else right(entered)) submit()
                    },
                    error = error,
                    modifier = Modifier.focusRequester(focus),
                    onDone = { submit() },
                )
                if (canFinger) Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp).toggleable(next, role = Role.Checkbox) { next = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = next, onCheckedChange = null)
                    Text(stringResource(R.string.finger_next), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
            LaunchedEffect(Unit) {
                runCatching { focus.requestFocus() }
                keyboard?.show()
            }
        },
    )
}

/**
 * THE PIN field (M3E filled text field): the lock at the start, the floating "PIN" label, and the
 * dots typed on the same start line as the label (not centred out of line with it), in
 * headlineSmall with a little tracking. A filled field's active indicator under it: the accent
 * while focused, the error colour on a wrong PIN, outline-variant at rest; the container is the
 * dialog's tonal surfaceContainerHighest with the M3 filled shape (top corners only). The error
 * (or the 4 to 8 digits hint) goes under it.
 */
@Composable
internal fun LumoraPinField(
    value: String,
    onValueChange: (String) -> Unit,
    error: Int?,
    modifier: Modifier = Modifier,
    onDone: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(stringResource(R.string.m3e_pin_label)) },
        leadingIcon = { Icon(LumoraIcons.lock, contentDescription = null) },
        textStyle = MaterialTheme.typography.headlineSmall.copy(letterSpacing = 4.sp),
        shape = TextFieldDefaults.shape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerHighest,
            unfocusedContainerColor = cs.surfaceContainerHighest,
            errorContainerColor = cs.surfaceContainerHighest,
            focusedIndicatorColor = cs.primary,
            unfocusedIndicatorColor = cs.outlineVariant,
            errorIndicatorColor = cs.error,
            focusedLabelColor = cs.primary,
            cursorColor = cs.primary,
        ),
        visualTransformation = PasswordVisualTransformation(),
        isError = error != null,
        supportingText = { Text(error?.let { stringResource(it) } ?: stringResource(R.string.settings_pin_hint)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}

private const val MIN_DIGITS = 4
private const val MAX_DIGITS = 8

/** The modes and events of [ProfilePinDialog] (the same words PinDialog uses). */
object ProfilePin {
    const val MODE_SET = "set"
    const val MODE_REMOVE = "remove"
    const val MODE_UNLOCK = "unlock"
    const val EVENT_SET = "set"
    const val EVENT_REMOVED = "removed"
    const val EVENT_UNLOCKED = "unlocked"

    /**
     * A PIN question as one saved string (an open dialog's key, kept across a fold): mode, profile
     * (-1: the parental PIN) and what it was asked for.
     */
    fun key(mode: String, profile: Long, purpose: String): String = "pin|$mode|$profile|$purpose"

    /** [key] read back: (mode, profile, purpose); null when it isn't one. */
    fun parse(key: String?): Triple<String, Long, String>? {
        val parts = key?.split('|', limit = 4) ?: return null
        if (parts.size != 4 || parts[0] != "pin") return null
        return Triple(parts[1], parts[2].toLongOrNull() ?: -1L, parts[3])
    }
}
