@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.ParentalPin
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsNotices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Settings' own dialogs, in Compose: they are part of the page's saved state (the open dialog's
// key, what was typed), so a fold brings them back as they were, as the old dialog fragments did.
// Every one is the kit's dialog (FormDialog: 24dp of screen on each side, the kit's dim) with the
// kit's main action (LumoraDialogMainAction): a stock AlertDialog took the platform's default
// width and ran edge to edge on the cover screen (the licence notice, round 1 critics).

/** The dialog key of a PIN prompt: mode, profile (-1: the parental PIN) and purpose ("" none). */
internal fun pinKey(mode: String, profile: Long = -1, purpose: String? = null) = "pin|$mode|$profile|${purpose.orEmpty()}"

/** [pinKey] read back: (mode, profile, purpose). */
internal fun parsePinKey(key: String): Triple<String, Long, String?>? {
    val parts = key.split('|', limit = 4)
    if (parts.size != 4 || parts[0] != "pin") return null
    return Triple(parts[1], parts[2].toLongOrNull() ?: -1, parts[3].ifEmpty { null })
}

/**
 * The parental PIN, or a profile's ([profile] >= 0): choose (then confirm) one, or enter it to take
 * it off / to get past it. The same steps as [PinDialog]: a wrong or mismatched PIN says so under
 * the field and the dialog stays; the keyboard is up from the start. [onDone] gets the event
 * (PinDialog.EVENT_*) once the PIN was right (or set), after the dialog has closed.
 */
@Composable
fun PinPrompt(mode: String, profile: Long, onDone: (String) -> Unit) {
    val host = LocalSettingsHost.current
    val context = LocalContext.current
    var first by rememberSaveable { mutableStateOf<String?>(null) }
    var entered by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    val focus = remember { FocusRequester() }
    val title = when (mode) {
        PinDialog.MODE_REMOVE -> R.string.pin_enter_current
        PinDialog.MODE_UNLOCK -> R.string.pin_enter
        else -> if (first == null) R.string.pin_choose else R.string.pin_confirm
    }
    fun finish(event: String) {
        host.dismiss()
        onDone(event)
        host.changed()
    }
    val pin = remember { ParentalPin(context) }
    val lock = context.app.profileLock
    fun right(p: String) = if (profile >= 0) lock.check(profile, p) else pin.check(p)
    val submit: () -> Unit = submit@{
        if (mode == PinDialog.MODE_SET) {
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
                    finish(PinDialog.EVENT_SET)
                }
            }
            return@submit
        }
        if (right(entered)) {
            if (mode == PinDialog.MODE_REMOVE) { if (profile >= 0) lock.clear(profile) else pin.clear() }
            finish(if (mode == PinDialog.MODE_REMOVE) PinDialog.EVENT_REMOVED else PinDialog.EVENT_UNLOCKED)
        } else {
            entered = ""
            error = R.string.pin_wrong
        }
    }
    FormDialog(
        onDismissRequest = { host.dismiss() },
        // The kit's confirm rule (as Play a link and the PIN fragment): a filled main action with Lumora's halo.
        confirmButton = { LumoraDialogMainAction(label = stringResource(android.R.string.ok), onClick = submit) },
        dismissButton = { TextButton(onClick = { host.dismiss() }, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
        title = { Text(stringResource(title)) },
        text = {
            val keyboard = LocalSoftwareKeyboardController.current
            PinField(
                value = entered,
                onValueChange = { v ->
                    val more = v.length > entered.length
                    entered = v.filter { it.isDigit() }.take(PinDialog.MAX_DIGITS)
                    error = null
                    // The right last digit is enough: OK is for a PIN that isn't right (or a new one's first round).
                    if (more && entered.length >= 4 && if (mode == PinDialog.MODE_SET) entered == first else right(entered)) submit()
                },
                error = error,
                modifier = Modifier.focusRequester(focus),
                onDone = submit,
            )
            LaunchedEffect(Unit) {
                runCatching { focus.requestFocus() }
                keyboard?.show()
            }
        },
    )
}

/**
 * Linking Trakt / Simkl for [profile]: the code to enter on the service's site, waited for on the
 * app's scope ([TrackerLinkSession]), so a fold loses nothing. Signed in: the dialog closes and the
 * page says so (with how much history came over).
 */
@Composable
fun TrackerLinkPrompt(trackerId: String, profile: Long) {
    val host = LocalSettingsHost.current
    val context = LocalContext.current
    val app = context.app
    val tracker = remember(trackerId) { app.trackers.all.first { it.id == trackerId } }
    val flow = remember(tracker, profile) { TrackerLinkSession.attach(app, tracker, profile) }
    val s by flow.collectAsStateWithLifecycle()
    LaunchedEffect(s.done) {
        if (!s.done) return@LaunchedEffect
        host.dismiss()
        SettingsNotices.post(
            listOfNotNull(
                s.user?.let { u -> context.getString(R.string.tracker_signed_in_as, u) } ?: context.getString(R.string.tracker_signed_in),
                s.imported.takeIf { n -> n > 0 }?.let { n -> context.getString(R.string.tracker_imported, n) },
            ).joinToString("  ·  "),
        )
    }
    FormDialog(
        onDismissRequest = { host.dismiss() },
        confirmButton = {
            LumoraDialogMainAction(
                label = stringResource(R.string.tracker_open_site),
                onClick = { s.code?.let { l -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l.url))) } } },
                enabled = s.code != null,
            )
        },
        dismissButton = {
            TextButton(onClick = {
                TrackerLinkSession.cancel(tracker, profile)
                host.dismiss()
            }, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) }
        },
        title = { Text(stringResource(R.string.tracker_link_title, tracker.name())) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val code = s.code
                Text(
                    code?.let { stringResource(R.string.tracker_link_where, it.url.removePrefix("https://")) }
                        ?: stringResource(R.string.tracker_link_getting),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(Modifier.heightIn(min = 72.dp).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    if (code != null) {
                        SelectionContainer {
                            Text(code.userCode, style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 4.sp), textAlign = TextAlign.Center)
                        }
                    } else if (s.error == null) {
                        LoadingIndicator()
                    }
                }
                (s.error ?: s.status)?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = if (s.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    )
}

/**
 * One licence notice, as text that scrolls (About › Lumora's licence, Licences), in the kit's dialog
 * window. Close is its one action, so it is the main action (the kit's pill), as every kit dialog's.
 */
@Composable
fun NoticePrompt(id: String, title: String) {
    val host = LocalSettingsHost.current
    val context = LocalContext.current
    val text by produceState<String?>(null, id) {
        value = withContext(Dispatchers.IO) { Notices.text(context, id) }
    }
    FormDialog(
        onDismissRequest = { host.dismiss() },
        confirmButton = { LumoraDialogMainAction(label = stringResource(R.string.close), onClick = { host.dismiss() }) },
        title = { Text(title) },
        text = {
            val body = text
            if (body == null) {
                Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
            } else {
                Text(body, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium)
            }
        },
    )
}

/** The dialog key of a licence notice. */
internal fun noticeKey(id: String, title: String) = "notice|$id|$title"
