@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.data.sync.SyncFound
import com.fahadali.lumora.data.sync.SyncHub
import com.fahadali.lumora.data.sync.SyncInvite
import com.fahadali.lumora.data.sync.SyncUnreached
import com.fahadali.lumora.data.sync.SyncPairing
import com.fahadali.lumora.data.sync.SyncPeer
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import com.fahadali.lumora.ui.m3e.settings.LumoraFieldDefaults
import com.fahadali.lumora.ui.m3e.settings.MessageDialog
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Settings › Sources › Phone and TV (the owner, 2026-12-26): the TVs this phone is paired with, how it is with each, and what
 * is kept the same on both. A TV is added by the number it shows, or by its QR code, which the phone's camera opens here
 * ([link]): such a link can come from anywhere, so it is asked first.
 */
@Composable
internal fun DevicesPage(env: SettingsEnv, host: SettingsHost, link: SyncInvite? = null) {
    host.version
    val hub = env.app.sync
    val invite = remember(link) { link?.takeIf { !hub.isMine(it.host) } }
    // Who is asking: the TV's name when it can be found, its address in any case.
    var asking by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(invite) { if (invite != null) hub.nearby().collect { if (it.host == invite.host && it.port == invite.port) asking = it.name } }
    val scope = rememberCoroutineScope()
    val moved by hub.version.collectAsStateWithLifecycle()
    val how by hub.how.collectAsStateWithLifecycle()
    val tvs = remember(moved) { hub.peers.all().filter { it.tv } }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(invite) {
        if (invite != null && !asked) {
            asked = true
            host.open(ASK)
        }
    }

    fun paired(pair: suspend () -> SyncPeer) = scope.launch {
        try {
            host.snack(env.s(R.string.devices_paired, pair().name))
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncUnreached) {
            host.snack(env.s(R.string.devices_unreached))
        } catch (e: IOException) {
            host.snack(env.s(R.string.devices_pair_failed))
        }
    }

    SettingsPage(title = stringResource(R.string.devices)) {
        description(env.s(R.string.devices_intro), "intro")
        for (tv in tvs) {
            header(tv.name, "tv:${tv.id}")
            group("tv:${tv.id}") {
                val now = how[tv.id]
                val working = now == SyncHub.How.WORKING
                action(
                    "sync:${tv.id}", env.s(R.string.devices_now),
                    when {
                        working -> env.s(R.string.devices_syncing)
                        now == SyncHub.How.AWAY || tv.syncedAt == 0L -> env.s(R.string.devices_away)
                        else -> env.s(R.string.devices_in_sync, DateUtils.getRelativeTimeSpanString(tv.syncedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
                    },
                    enabled = !working,
                    trailing = if (working) ({ LoadingIndicator() }) else null,
                ) { scope.launch { hub.sync(tv.id) } }
                for ((area, title, line) in AREAS) {
                    switch("share:${tv.id}:$area", env.s(title), line?.let { env.s(it) }, checked = area in tv.share) { on -> hub.share(tv.id, area, on) }
                }
                action("remove:${tv.id}", env.s(R.string.devices_remove), destructive = true) { host.open(REMOVE + tv.id) }
            }
            dialog(REMOVE + tv.id) {
                MessageDialog(
                    title = tv.name, text = stringResource(R.string.devices_remove_line),
                    confirm = stringResource(R.string.devices_remove) to { env.app.appScope.launch { hub.remove(tv.id) }; Unit },
                    dismissLabel = stringResource(R.string.cancel), destructive = true,
                )
            }
        }
        group("add") { action("add", env.s(R.string.devices_add), env.s(R.string.devices_add_how)) { host.open(ADD) } }
        dialog(ADD) { AddTvDialog(hub, onClose = { host.dismiss() }) { tv, number -> paired { hub.pair(tv, number) } } }
        if (invite != null) dialog(ASK) {
            MessageDialog(
                title = stringResource(R.string.devices_pair_ask),
                text = listOfNotNull(asking, invite.host).joinToString("  \u00b7  ") + "\n\n" + stringResource(R.string.devices_pair_ask_line),
                confirm = stringResource(R.string.devices_pair) to { paired { hub.pair(invite) }; Unit },
                dismissLabel = stringResource(R.string.cancel),
            )
        }
    }
}

/** The number the TV shows. The TV is looked for meanwhile: only one with its code on screen counts. */
@Composable
private fun AddTvDialog(hub: SyncHub, onClose: () -> Unit, onPair: (SyncFound, String) -> Unit) {
    var number by rememberSaveable { mutableStateOf("") }
    // All that show a code: with more than one, which it is is the user's to say.
    var all by remember { mutableStateOf<List<SyncFound>>(emptyList()) }
    var chosen by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { hub.nearby().collect { tv -> all = all.filterNot { it.id == tv.id } + listOf(tv).filter { it.open } } }
    val tv = all.singleOrNull() ?: all.firstOrNull { it.id == chosen }
    val ready = tv != null && number.length == SyncPairing.DIGITS
    val pair = {
        if (tv != null && ready) {
            onClose()
            onPair(tv, number)
        }
    }
    FormDialog(
        onDismissRequest = onClose,
        confirmButton = { LumoraDialogMainAction(stringResource(R.string.devices_pair), onClick = pair, enabled = ready) },
        dismissButton = { TextButton(onClick = onClose, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.devices_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.devices_add_how), style = MaterialTheme.typography.bodyMedium)
                TextField(
                    value = number,
                    onValueChange = { typed -> number = typed.filter { it in '0'..'9' }.take(SyncPairing.DIGITS) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.devices_number)) },
                    supportingText = { Text(if (tv != null) stringResource(R.string.devices_found, tv.name) else if (all.size > 1) stringResource(R.string.devices_which) else stringResource(R.string.devices_looking)) },
                    singleLine = true,
                    shape = LumoraFieldDefaults.shape,
                    colors = LumoraFieldDefaults.colors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { pair() }),
                )
                if (all.size > 1) for (one in all) TextButton(onClick = { chosen = one.id }, shapes = ButtonDefaults.shapes()) { Text(if (one.id == chosen) "\u2713  ${one.name}" else one.name) }
            }
        },
    )
}

private const val ADD = "add_tv"
private const val ASK = "ask_pair"
private const val REMOVE = "remove_tv:"

private val AREAS = listOf(
    Triple("lists", R.string.devices_lists, R.string.devices_lists_line),
    Triple("plugins", R.string.plugins, null),
    Triple("profiles", R.string.devices_profiles, R.string.devices_profiles_line),
    Triple("favourites", R.string.devices_favourites, null),
    Triple("watching", R.string.home_continue, null),
)
