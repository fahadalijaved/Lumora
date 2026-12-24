@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.stremio

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.data.ParentalPin
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import com.fahadali.lumora.ui.m3e.settings.DialogBusyRow
import com.fahadali.lumora.ui.m3e.settings.DialogFields
import com.fahadali.lumora.ui.m3e.settings.FormField
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.ui.m3e.settings.notice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Paste an addon link (or come from a stremio:// link), a Material 3 Expressive dialog that
 * survives a fold ([M3eDialogFragment]) and stays open saying "Installing…" until it worked; a
 * failure is said under the field and the link stays there to fix.
 *
 * The parental PIN (R2-13, R3-05): every way of adding an addon ends here (the Addons page, a link
 * pasted into Search, the Sources sheet's Add addon, a stremio:// link, an addon's Configure page
 * sending its link back), so this is where it is asked. While a PIN is set the dialog has a second
 * field, "Parental PIN", and Install checks it first: a wrong one is said under the field and
 * nothing is installed. Without a PIN (always, on the TV, which keeps its own prefs) the dialog is
 * the link alone.
 */
class InstallAddonDialog : M3eDialogFragment() {

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val args = requireArguments()
        val profileId = args.getLong(ARG_PROFILE, -1).takeIf { it >= 0 }
        val askPin = remember { ParentalPin(ctx).isSet }
        var link by rememberSaveable {
            // The first time only: the link handed over, or one on the clipboard.
            val clip = runCatching {
                ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()
            }.getOrNull().orEmpty().trim()
            mutableStateOf(args.getString(ARG_PREFILL) ?: clip.takeIf { it.contains("manifest.json") || it.startsWith("stremio://") }.orEmpty())
        }
        var pin by rememberSaveable { mutableStateOf("") }
        var linkError by rememberSaveable { mutableStateOf<String?>(null) }
        var pinError by rememberSaveable { mutableStateOf<String?>(null) }
        val busy = running.collectAsStateWithLifecycle().value != null
        // A failure that came back while this dialog was up (it can be the one rebuilt after a fold).
        val failure = failures.collectAsStateWithLifecycle().value
        LaunchedEffect(failure) {
            if (failure != null) {
                linkError = ctx.getString(R.string.addon_failed, failure)
                failures.value = null
            }
        }
        val valid = Stremio.normalizeManifestUrl(link) != null
        val submit: () -> Unit = submit@{
            if (!valid || busy) return@submit
            // The parental PIN, when the dialog asks one: right, or said under its field.
            if (askPin) {
                val error = when {
                    pin.isEmpty() -> ctx.getString(R.string.r3s_addon_pin_empty)
                    // check() is true again once the PIN has been taken off meanwhile.
                    !ParentalPin(ctx).check(pin) -> ctx.getString(R.string.pin_wrong)
                    else -> null
                }
                if (error != null) {
                    pin = ""
                    pinError = error
                    return@submit
                }
            }
            linkError = null
            install(link, profileId)
        }
        val linkFocus = remember { FocusRequester() }
        val pinFocus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        FormDialog(
            onDismissRequest = { dismiss() },
            // Install is the main action: the kit's filled pill with Lumora's halo (as Play a link and
            // the playlist dialog's Refresh), Cancel a text button beside it.
            confirmButton = { LumoraDialogMainAction(stringResource(R.string.addon_install), onClick = submit, enabled = valid && !busy) },
            dismissButton = { TextButton(onClick = { dismiss() }, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
            title = { Text(stringResource(R.string.addon_add)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DialogFields {
                        // The kit's field (FormField: the pill of Explore's search bar, no underline),
                        // the same as Play a link's and every form's.
                        FormField(
                            link, { link = it; linkError = null }, stringResource(R.string.addon_add_hint),
                            Modifier.focusRequester(linkFocus), error = linkError, keyboardType = KeyboardType.Uri,
                            enabled = !busy, last = !askPin, onDone = submit,
                        )
                        if (askPin) {
                            FormField(
                                pin, { v -> pin = v.filter { it.isDigit() }.take(PIN_MAX); if (pin.isNotEmpty()) pinError = null },
                                stringResource(R.string.r3s_addon_pin_hint), Modifier.focusRequester(pinFocus),
                                error = pinError, keyboardType = KeyboardType.NumberPassword, password = true,
                                enabled = !busy, last = true, onDone = submit,
                            )
                        }
                    }
                    if (busy) DialogBusyRow(stringResource(R.string.addon_installing))
                }
            },
        )
        LaunchedEffect(Unit) {
            // Ready to type (or paste) straight away; a link already there: straight to the PIN.
            runCatching { if (askPin && valid) pinFocus.requestFocus() else linkFocus.requestFocus() }
            keyboard?.show()
        }
    }

    private fun install(link: String, profileId: Long?) {
        if (Stremio.normalizeManifestUrl(link) == null || running.value != null) return
        val app = app
        running.value = link
        app.appScope.launch {
            val repo = profileId?.let { app.stremioFor(it) } ?: app.stremio
            val outcome = try {
                Result.success(repo.install(link))
            } catch (e: CancellationException) {
                running.value = null
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            withContext(Dispatchers.Main) {
                running.value = null
                // The dialog on screen now: this one, or the one rebuilt after a fold.
                val front = app.frontActivity
                val shown = (front as? FragmentActivity)?.supportFragmentManager?.findFragmentByTag(TAG) as? InstallAddonDialog
                outcome.onSuccess { addon ->
                    AddonsFragment.reload(app, profileId)
                    shown?.dismiss()
                    notice(front, app.getString(R.string.addon_installed, addon.manifest.name))
                }.onFailure { e ->
                    val msg = e.message ?: e.javaClass.simpleName
                    if (shown != null) failures.value = msg
                    else notice(front, app.getString(R.string.addon_failed, msg), long = true)
                }
            }
        }
    }

    companion object {
        const val TAG = "install_addon"
        private const val ARG_PREFILL = "prefill"
        private const val ARG_PROFILE = "profile"
        /** PinDialog's own limit: PINs are 4 to 8 digits. */
        private const val PIN_MAX = 8

        /** The link being installed right now (one at a time); kept for a dialog rebuilt after a fold. */
        private val running = MutableStateFlow<String?>(null)
        /** A failure for the dialog on screen (it says it under the field). */
        private val failures = MutableStateFlow<String?>(null)

        /** False when there is nowhere to show it (no FragmentManager): the caller shows a plain dialog. */
        fun show(context: Context, prefill: String?, profileId: Long? = null): Boolean {
            val fm = managerOf(context) ?: return false
            show(fm, InstallAddonDialog().apply { arguments = bundleOf(ARG_PREFILL to prefill, ARG_PROFILE to (profileId ?: -1L)) }, TAG)
            return true
        }
    }
}

/**
 * Stremio email + password (sent only to Stremio's API; only the session key is kept). Survives a
 * fold; blank fields are pointed out on the field; while signing in the buttons wait and the M3E
 * loading indicator says so; a refusal is shown under the password and the dialog stays. Done: the
 * account's addons are brought over, and [StremioLinkDialog.KEY_RESULT] tells the page behind.
 */
class PasswordSignInDialog : M3eDialogFragment() {

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val profileId = requireArguments().getLong(ARG_PROFILE, -1).takeIf { it >= 0 }
        var email by rememberSaveable { mutableStateOf("") }
        var password by rememberSaveable { mutableStateOf("") }
        var emailError by rememberSaveable { mutableStateOf<String?>(null) }
        var passwordError by rememberSaveable { mutableStateOf<String?>(null) }
        val busy = signingIn.collectAsStateWithLifecycle().value
        val failure = failures.collectAsStateWithLifecycle().value
        LaunchedEffect(failure) {
            if (failure != null) {
                passwordError = failure
                failures.value = null
            }
        }
        val submit: () -> Unit = submit@{
            if (busy) return@submit
            val mail = email.trim()
            when {
                mail.isBlank() -> emailError = ctx.getString(R.string.xtream_required)
                password.isEmpty() -> passwordError = ctx.getString(R.string.xtream_required)
                else -> signIn(mail, password, profileId)
            }
        }
        val first = remember { FocusRequester() }
        FormDialog(
            onDismissRequest = { if (!busy) dismiss() },
            confirmButton = { LumoraDialogMainAction(stringResource(R.string.sign_in), onClick = submit, enabled = !busy) },
            dismissButton = { TextButton(onClick = { dismiss() }, enabled = !busy, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
            title = { Text(stringResource(R.string.stremio_sign_in)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DialogFields {
                        FormField(email, { email = it; emailError = null }, stringResource(R.string.email), Modifier.focusRequester(first),
                            error = emailError, keyboardType = KeyboardType.Email, enabled = !busy)
                        FormField(password, { password = it; passwordError = null }, stringResource(R.string.password),
                            error = passwordError, password = true, enabled = !busy, last = true, onDone = submit)
                    }
                    if (busy) DialogBusyRow(stringResource(R.string.stremio_link_signing_in))
                    Text(
                        stringResource(R.string.stremio_password_note),
                        Modifier.padding(top = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }

    private fun signIn(mail: String, pass: String, profileId: Long?) {
        if (signingIn.value) return
        val app = app
        val enterAfter = requireArguments().getBoolean(ARG_ENTER)
        signingIn.value = true
        // On the app's scope: leaving the page mid-way used to cancel it and show "cancelled".
        app.appScope.launch {
            val repo = profileId?.let { app.stremioFor(it) } ?: app.stremio
            val outcome = try {
                repo.signIn(mail, pass)
                Result.success(runCatching { repo.importFromAccount() }.getOrDefault(0))
            } catch (e: CancellationException) {
                signingIn.value = false
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            withContext(Dispatchers.Main) {
                signingIn.value = false
                val front = app.frontActivity
                val shown = (front as? FragmentActivity)?.supportFragmentManager?.findFragmentByTag(TAG) as? PasswordSignInDialog
                outcome.onSuccess { n ->
                    AddonsFragment.reload(app, profileId)
                    notice(front, app.resources.getQuantityString(R.plurals.stremio_imported, n, n))
                    shown?.signedIn(profileId, enterAfter)
                }.onFailure { e ->
                    val msg = app.getString(R.string.stremio_signin_failed, e.message ?: "")
                    if (shown != null) failures.value = msg
                    else notice(front, msg, long = true)
                }
            }
        }
    }

    private fun signedIn(profileId: Long?, enterAfter: Boolean) {
        if (!isAdded) return
        result(StremioLinkDialog.KEY_RESULT, StremioLinkDialog.resultOf(profileId, enterAfter, skipped = false))
        dismiss()
    }

    companion object {
        const val TAG = "stremio_password"
        private const val ARG_PROFILE = "profile"
        private const val ARG_ENTER = "enter"

        private val signingIn = MutableStateFlow(false)
        private val failures = MutableStateFlow<String?>(null)

        fun show(context: Context, profileId: Long?, enterAfter: Boolean = false) {
            val fm = managerOf(context) ?: return
            show(fm, PasswordSignInDialog().apply {
                arguments = bundleOf(ARG_PROFILE to (profileId ?: -1L), ARG_ENTER to enterAfter)
            }, TAG)
        }
    }
}
