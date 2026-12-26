@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.playlists

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.annotation.StringRes
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.os.bundleOf
import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.xtream.Xtream
import com.fahadali.lumora.data.xtream.XtreamAccount
import com.fahadali.lumora.data.xtream.XtreamClient
import com.fahadali.lumora.data.xtream.XtreamException
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.settings.DialogBusyRow
import com.fahadali.lumora.ui.m3e.settings.DialogFields
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import com.fahadali.lumora.ui.m3e.settings.FormField
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.ui.m3e.settings.notice
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Add / edit an Xtream login, a Material 3 Expressive dialog that survives a fold
 * ([M3eDialogFragment]: what was typed, an error under a field, "Save anyway"). A new or changed
 * login is checked with the server before it's saved; the save runs on the app's scope: it must
 * not die with the screen.
 */
class XtreamDialog : M3eDialogFragment() {

    @Composable
    override fun Content() {
        val args = requireArguments()
        val id = args.getLong(ARG_ID, -1)
        XtreamForm(
            isNew = id < 0,
            initial = XtreamFields(
                name = args.getString(ARG_NAME).orEmpty(),
                host = args.getString(ARG_HOST).orEmpty(),
                user = args.getString(ARG_USER).orEmpty(),
                pass = args.getString(ARG_PASS).orEmpty(),
                ua = args.getString(ARG_UA).orEmpty(),
                epg = args.getString(ARG_EPG).orEmpty(),
            ),
            onCancel = { dismiss() },
            check = { host, user, pass, ua ->
                com.fahadali.lumora.data.xtream.PlainHttp.orPlain(host.toString(), everLoaded = id >= 0) { at ->
                    XtreamClient(checkHttp(app), at.toHttpUrl(), user, pass, ua.ifEmpty { PlaylistRepository.DEFAULT_USER_AGENT }).account()
                }
            },
            changed = { host, user, pass ->
                id < 0 || host.toString().trimEnd('/') != args.getString(ARG_HOST) ||
                    user != args.getString(ARG_USER) || pass != args.getString(ARG_PASS)
            },
            onSave = { f, host, account ->
                val screen = activity
                val app = app
                dismiss()
                if (account != null) notice(screen, accountLine(app, account))
                saveXtream(app, id, f, host)
            },
        )
    }

    companion object {
        const val TAG = "xtream_login"
        private const val ARG_ID = "id"
        private const val ARG_NAME = "name"
        private const val ARG_HOST = "host"
        private const val ARG_USER = "user"
        private const val ARG_PASS = "pass"
        private const val ARG_UA = "ua"
        private const val ARG_EPG = "epg"

        fun newInstance(existing: PlaylistEntity?) = XtreamDialog().apply {
            arguments = if (existing == null) bundleOf(ARG_ID to -1L) else bundleOf(
                ARG_ID to existing.id,
                ARG_NAME to existing.name,
                ARG_HOST to existing.source.trimEnd('/'),
                ARG_USER to existing.xtreamUser,
                ARG_PASS to existing.xtreamPass,
                ARG_UA to existing.userAgent,
                ARG_EPG to existing.epgOverride,
            )
        }
    }
}

/** What an Xtream form holds (the typed text). */
internal data class XtreamFields(val name: String, val host: String, val user: String, val pass: String, val ua: String, val epg: String)

/**
 * The Xtream login form. [check] asks the server (the dialog waits, "Checking…"); a failure goes
 * under its field and the button becomes "Save anyway" until a checked field changes again.
 * [changed]: whether the login needs a check at all (a rename doesn't). [onSave]: the account the
 * check found, or null when it wasn't checked.
 */
@Composable
internal fun XtreamForm(
    isNew: Boolean,
    initial: XtreamFields,
    onCancel: () -> Unit,
    check: suspend (HttpUrl, String, String, String) -> XtreamAccount,
    changed: (HttpUrl, String, String) -> Boolean,
    onSave: (XtreamFields, HttpUrl, XtreamAccount?) -> Unit,
) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var host by rememberSaveable { mutableStateOf(initial.host) }
    var user by rememberSaveable { mutableStateOf(initial.user) }
    var pass by rememberSaveable { mutableStateOf(initial.pass) }
    var ua by rememberSaveable { mutableStateOf(initial.ua) }
    var epg by rememberSaveable { mutableStateOf(initial.epg) }
    var hostError by rememberSaveable { mutableStateOf<String?>(null) }
    var userError by rememberSaveable { mutableStateOf<String?>(null) }
    var passError by rememberSaveable { mutableStateOf<String?>(null) }
    var epgError by rememberSaveable { mutableStateOf<String?>(null) }
    val check0 = rememberLoginCheck()
    val label = stringResource(if (isNew) R.string.add else R.string.save)

    val submit: () -> Unit = submit@{
        if (check0.checking) return@submit
        val url = Xtream.normalizeHost(host)
        val u = user.trim()
        val p = pass.trim()
        val e = epg.trim()
        when {
            url == null -> hostError = context.getString(R.string.xtream_host_invalid)
            u.isEmpty() -> userError = context.getString(R.string.xtream_required)
            p.isEmpty() -> passError = context.getString(R.string.xtream_required)
            !guideValid(e) -> epgError = context.getString(R.string.playlist_epg_invalid)
            else -> {
                val fields = XtreamFields(name.trim().ifEmpty { url.host }, url.toString(), u, p, ua.trim(), e)
                // Only a new or changed login is checked: a rename doesn't need the server.
                if (!changed(url, u, p) || check0.skip) return@submit onSave(fields, url, null)
                // A wrong password used to be saved and only failed later, in an import, with no field to fix.
                check0.run(
                    work = { check(url, u, p, ua.trim()) },
                    failed = { ex ->
                        when {
                            ex.loginRefused() -> passError =
                                ex.message?.takeUnless { HTTP_ONLY.matches(it) } ?: context.getString(R.string.playlist_login_wrong)
                            ex is XtreamException -> hostError = context.getString(R.string.playlist_server_said, ex.message)
                            ex is IOException -> hostError = com.fahadali.lumora.data.xtream.LoginReason.after(context.getString(R.string.playlist_unreachable), ex)
                            else -> hostError = context.getString(R.string.playlist_not_xtream)
                        }
                    },
                    done = { account -> onSave(fields, url, account) },
                )
            }
        }
    }
    val first = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    FormDialog(
        onDismissRequest = onCancel,
        confirmButton = {
            // The main action stands out (filled, with the Lumora halo, like every dialog's main action); Cancel stays a text button.
            LumoraDialogMainAction(
                label = if (check0.skip) stringResource(R.string.save_anyway) else label,
                onClick = submit,
                enabled = !check0.checking,
            )
        },
        dismissButton = { TextButton(onClick = onCancel, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(if (isNew) R.string.source_xtream else R.string.edit_playlist)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DialogFields {
                    FormField(name, { name = it }, stringResource(R.string.playlist_name), Modifier.focusRequester(first),
                        capitalization = KeyboardCapitalization.Words, enabled = !check0.checking)
                    FormField(host, { host = it; hostError = null; check0.edited() }, stringResource(R.string.xtream_host),
                        error = hostError, keyboardType = KeyboardType.Uri, enabled = !check0.checking)
                    FormField(user, { user = it; userError = null; check0.edited() }, stringResource(R.string.xtream_username),
                        error = userError, enabled = !check0.checking)
                    FormField(pass, { pass = it; passError = null; check0.edited() }, stringResource(R.string.xtream_password),
                        error = passError, password = true, enabled = !check0.checking)
                    FormField(ua, { ua = it; check0.edited() }, optionalLabel(R.string.m3e_playlist_user_agent),
                            enabled = !check0.checking)
                    FormField(epg, { epg = it; epgError = null }, optionalLabel(R.string.m3e_playlist_epg_url), error = epgError,
                        keyboardType = KeyboardType.Uri, last = true, onDone = submit, enabled = !check0.checking)
                }
                if (check0.checking) DialogBusyRow(stringResource(R.string.playlist_checking))
            }
        },
    )
    LaunchedEffect(Unit) {
        // A new login: straight to typing. An edit opens calm (the fields are already filled).
        if (isNew) {
            runCatching { first.requestFocus() }
            keyboard?.show()
        }
    }
}

/** The save itself, on the app's scope: a new login becomes the one in use and imports at once. */
private fun saveXtream(app: LumoraApp, id: Long, f: XtreamFields, host: HttpUrl) {
    app.appScope.launch {
        val repo = app.repository
        if (id < 0) {
            val newId = repo.addXtream(f.name, host.toString(), f.user, f.pass, f.ua)
            repo.setEpgOverride(newId, f.epg)
            app.settings.activePlaylistId = newId
            RefreshScheduler.refreshNow(app, newId, replace = true)
        } else {
            val guide = repo.setEpgOverride(id, f.epg)
            if (repo.editPlaylist(id, f.name, host.toString(), f.ua, f.user, f.pass)) {
                // The credentials changed: the import already running is using the old ones, so
                // this one has to follow it rather than be dropped.
                RefreshScheduler.refreshNow(app, id, replace = true)
            } else if (guide) {
                RefreshScheduler.refreshGuide(app, id)
            }
        }
    }
}

/** "Active · Expires 1 Jan 2027 · 2 connections": what the provider says about the login. */
private fun accountLine(ctx: Context, a: XtreamAccount): String = listOfNotNull(
    a.status?.replaceFirstChar { it.uppercase() },
    a.expiresAt?.let {
        ctx.getString(R.string.expires_on, DateUtils.formatDateTime(ctx, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR))
    } ?: ctx.getString(R.string.never_expires),
    a.maxConnections?.let { ctx.resources.getQuantityString(R.plurals.connections, it, it) },
).joinToString("  ·  ")

/**
 * Add an M3U link / file, or edit an M3U playlist (survives a fold, see [M3eDialogFragment]).
 * A new or changed link is looked at before it's saved (a dead one used to fail later, in an import).
 */
class M3uDialog : M3eDialogFragment() {

    @Composable
    override fun Content() {
        val args = requireArguments()
        val id = args.getLong(ARG_ID, -1)
        val isFile = args.getBoolean(ARG_FILE)
        M3uForm(
            isNew = id < 0,
            isFile = isFile,
            initial = M3uFields(
                name = args.getString(ARG_NAME).orEmpty(),
                source = args.getString(ARG_SOURCE).orEmpty(),
                ua = args.getString(ARG_UA).orEmpty(),
                epg = args.getString(ARG_EPG).orEmpty(),
            ),
            changed = { source -> id < 0 || source != args.getString(ARG_SOURCE) },
            check = { source, ua -> com.fahadali.lumora.data.xtream.PlainHttp.orPlain(source, everLoaded = id >= 0) { firstBytes(app, it, ua) } },
            onCancel = { dismiss() },
            onSave = { f ->
                val app = app
                dismiss()
                saveM3u(app, id, f)
            },
        )
    }

    companion object {
        const val TAG = "m3u_playlist"
        private const val ARG_ID = "id"
        private const val ARG_NAME = "name"
        private const val ARG_SOURCE = "source"
        private const val ARG_UA = "ua"
        private const val ARG_FILE = "file"
        private const val ARG_EPG = "epg"

        /** [fileName]: a picked file's name, for the suggested playlist name. */
        fun newInstance(existing: PlaylistEntity?, fileUri: Uri?, fileName: String?) = M3uDialog().apply {
            arguments = when {
                existing != null -> bundleOf(
                    ARG_ID to existing.id, ARG_NAME to existing.name, ARG_SOURCE to existing.source,
                    ARG_UA to existing.userAgent, ARG_FILE to existing.isLocalFile, ARG_EPG to existing.epgOverride,
                )
                fileUri != null -> bundleOf(
                    ARG_ID to -1L, ARG_SOURCE to fileUri.toString(), ARG_NAME to fileName?.substringBeforeLast('.'), ARG_FILE to true,
                )
                else -> bundleOf(ARG_ID to -1L)
            }
        }
    }
}

internal data class M3uFields(val name: String, val source: String, val ua: String, val epg: String)

/** The M3U form: a link (or a picked file, which can't be changed), its name, user agent and guide. */
@Composable
internal fun M3uForm(
    isNew: Boolean,
    isFile: Boolean,
    initial: M3uFields,
    changed: (String) -> Boolean,
    check: suspend (String, String) -> Unit,
    onCancel: () -> Unit,
    onSave: (M3uFields) -> Unit,
) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var source by rememberSaveable { mutableStateOf(initial.source) }
    var ua by rememberSaveable { mutableStateOf(initial.ua) }
    var epg by rememberSaveable { mutableStateOf(initial.epg) }
    var urlError by rememberSaveable { mutableStateOf<String?>(null) }
    var epgError by rememberSaveable { mutableStateOf<String?>(null) }
    val check0 = rememberLoginCheck()
    val label = stringResource(if (isNew) R.string.add else R.string.save)

    val submit: () -> Unit = submit@{
        if (check0.checking) return@submit
        val s = source.trim()
        if (!isFile && !s.matches(Regex("(?i)^https?://.+"))) {
            urlError = context.getString(R.string.playlist_url_invalid)
            return@submit
        }
        val e = epg.trim()
        if (!guideValid(e)) {
            epgError = context.getString(R.string.playlist_epg_invalid)
            return@submit
        }
        val fields = M3uFields(name.trim().ifEmpty { Uri.parse(s).host ?: context.getString(R.string.app_name) }, s, ua.trim(), e)
        if (isFile || !changed(s) || check0.skip) return@submit onSave(fields)
        check0.run(
            work = { check(s, ua.trim()) },
            failed = { ex ->
                val refused = ex.loginRefused()
                val said = context.getString(
                    if (ex is NotAPlaylist) R.string.playlist_not_m3u else if (refused) R.string.playlist_login_wrong else R.string.playlist_unreachable,
                )
                urlError = when {
                    refused -> ex.message?.takeUnless { HTTP_ONLY.matches(it) } ?: said
                    ex is NotAPlaylist -> said
                    else -> com.fahadali.lumora.data.xtream.LoginReason.after(said, ex)
                }
            },
            done = { onSave(fields) },
        )
    }
    val first = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    FormDialog(
        onDismissRequest = onCancel,
        confirmButton = {
            // The main action stands out (filled, with the Lumora halo, like every dialog's main action); Cancel stays a text button.
            LumoraDialogMainAction(
                label = if (check0.skip) stringResource(R.string.save_anyway) else label,
                onClick = submit,
                enabled = !check0.checking,
            )
        },
        dismissButton = { TextButton(onClick = onCancel, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(if (isNew) R.string.add_playlist else R.string.edit_playlist)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DialogFields {
                    FormField(name, { name = it }, stringResource(R.string.playlist_name), Modifier.focusRequester(first),
                        capitalization = KeyboardCapitalization.Words, enabled = !check0.checking)
                    FormField(
                        // A file shows its name, not its content:// address.
                        if (isFile) Uri.parse(source).lastPathSegment?.substringAfterLast('/') ?: source else source,
                        { source = it; urlError = null; check0.edited() },
                        stringResource(R.string.playlist_url),
                        error = urlError, keyboardType = KeyboardType.Uri, enabled = !isFile && !check0.checking,
                    )
                    if (!isFile) {
                        FormField(ua, { ua = it; check0.edited() }, optionalLabel(R.string.m3e_playlist_user_agent),
                            enabled = !check0.checking)
                    }
                    FormField(epg, { epg = it; epgError = null }, optionalLabel(R.string.m3e_playlist_epg_url), error = epgError,
                        keyboardType = KeyboardType.Uri, last = true, onDone = submit, enabled = !check0.checking)
                }
                if (check0.checking) DialogBusyRow(stringResource(R.string.playlist_checking))
            }
        },
    )
    LaunchedEffect(Unit) {
        if (isNew) {
            runCatching { first.requestFocus() }
            keyboard?.show()
        }
    }
}

private fun saveM3u(app: LumoraApp, id: Long, f: M3uFields) {
    app.appScope.launch {
        val repo = app.repository
        // A file picked on the device imports with no connection at all.
        val network = !RefreshScheduler.isLocal(f.source)
        if (id < 0) {
            val newId = repo.addPlaylist(f.name, f.source, f.ua)
            repo.setEpgOverride(newId, f.epg)
            app.settings.activePlaylistId = newId
            RefreshScheduler.refreshNow(app, newId, replace = true, requiresNetwork = network)
        } else {
            val guide = repo.setEpgOverride(id, f.epg)
            if (repo.editPlaylist(id, f.name, f.source, f.ua, null, null)) {
                RefreshScheduler.refreshNow(app, id, replace = true, requiresNetwork = network)
            } else if (guide) {
                RefreshScheduler.refreshGuide(app, id)
            }
        }
    }
}

/**
 * The look at the server before a save: the button waits and "Checking…" shows. A failure puts
 * the error on its field and the button becomes "Save anyway" (a server that is down right now
 * mustn't stop anyone saving), until one of the checked fields changes again ([edited]).
 */
internal class LoginCheck(private val scope: CoroutineScope, private val skipState: androidx.compose.runtime.MutableState<Boolean>) {
    var checking by mutableStateOf(false)
        private set

    /** The last check failed and nothing checked has changed since: the next press just saves. */
    val skip: Boolean get() = skipState.value

    fun edited() {
        if (skipState.value) skipState.value = false
    }

    /** [work] runs while the dialog waits; [failed] / [done] run on the main thread, dialog still up. */
    fun <T : Any> run(work: suspend () -> T, failed: (Exception) -> Unit, done: (T) -> Unit) {
        checking = true
        // The dialog's own scope: closed mid-check (or folded), the answer is dropped.
        scope.launch {
            val value = try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                checking = false
                failed(e)
                skipState.value = true
                return@launch
            }
            checking = false
            done(value)
        }
    }
}

@Composable
internal fun rememberLoginCheck(): LoginCheck {
    val scope = rememberCoroutineScope()
    val skip = rememberSaveable { mutableStateOf(false) }
    return remember(scope, skip) { LoginCheck(scope, skip) }
}

/** An error that is only a status code ("HTTP 401"): the field says it in words instead. */
private val HTTP_ONLY = Regex("HTTP \\d{3}")

/** Empty, or every address in it (comma separated) is http(s). */
internal fun guideValid(epg: String) =
    epg.isEmpty() || epg.split(',').map { it.trim() }.filter { it.isNotEmpty() }.all { it.matches(Regex("(?i)^https?://.+")) }

/** The server answered and said no (wrong login, expired account), rather than not answering. */
private fun Exception.loginRefused(): Boolean {
    if (this !is XtreamException) return false
    val code = Regex("HTTP (\\d{3})").find(message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
    return if (code == null) message != "Empty response" else code == 401 || code == 403
}

/** The shared client, but a check gives up after a while (the dialog is waiting on it). */
private fun checkHttp(app: LumoraApp): OkHttpClient = app.http.newBuilder().callTimeout(CHECK_TIMEOUT_S, TimeUnit.SECONDS).build()

private class NotAPlaylist : IOException("Not an M3U playlist")

/** The link answers, and the start of what it sends could be a playlist (not a web or error page). */
private suspend fun firstBytes(app: LumoraApp, url: String, ua: String): Unit = withContext(Dispatchers.IO) {
    if (com.fahadali.lumora.data.xtream.lookAtLogin(checkHttp(app), url, ua.ifEmpty { PlaylistRepository.DEFAULT_USER_AGENT })) return@withContext
    val request = Request.Builder().url(url)
        .header("User-Agent", ua.ifEmpty { PlaylistRepository.DEFAULT_USER_AGENT })
        // Only the start is wanted (servers that ignore it send it all: only 512 bytes are read).
        .header("Range", "bytes=0-2047")
        .build()
    checkHttp(app).newCall(request).execute().use { r ->
        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
        val head = r.body?.source()?.let { src -> src.request(512); src.buffer.snapshot().utf8() }.orEmpty()
            .trimStart('﻿', ' ', '\t', '\n', '\r')
        // Lenient on purpose: a playlist with no #EXTM3U header still imports. Only what is clearly
        // something else (nothing at all, a web page, a JSON error) is refused.
        if (head.isEmpty() || head.startsWith("<") || head.startsWith("{") || head.startsWith("[")) throw NotAPlaylist()
    }
}

private const val CHECK_TIMEOUT_S = 15L

/**
 * An optional field's label: "User agent (optional)". "Optional" goes IN the label, not under the
 * box as supporting text: a supporting line only on some fields spaced the form unevenly (two
 * field styles in one dialog). Errors still show under the field.
 */
@Composable
private fun optionalLabel(@StringRes name: Int): String =
    stringResource(R.string.m3e_field_optional).lowercase().let { "${stringResource(name)} ($it)" }
