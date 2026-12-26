@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.playlists

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.bundleOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.app
import com.fahadali.lumora.data.ExpiryNotice
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.ui.m3e.components.LumoraSheetBottom
import com.fahadali.lumora.ui.m3e.components.LumoraSheetTitle
import com.fahadali.lumora.ui.m3e.sheetTitle
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.ui.m3e.settings.RowIcon
import com.fahadali.lumora.ui.m3e.settings.IconStyle
import com.fahadali.lumora.ui.m3e.settings.Tone
import com.fahadali.lumora.ui.m3e.settings.settingsRowColors
import com.fahadali.lumora.ui.settings.SettingsActivity
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * A playlist's kind as its row's icon (the playlist sheet, the Playlists page; W3-POLISH-A): an
 * Xtream line is live TV ([LumoraIcons.live]), an M3U file a playlist ([LumoraIcons.playlist]), an
 * M3U read from a link the link ([LumoraIcons.link]). Never a person's account glyph: a playlist is
 * not a profile. (PlaylistUndo.iconFor keeps the TV's.)
 */
fun playlistIcon(p: PlaylistEntity): ImageVector = when {
    p.isXtream -> com.fahadali.lumora.ui.m3e.components.LumoraIcons.live
    // On the phone (content:// or file://, or a path): RefreshScheduler.isLocal's rule.
    p.isLocalFile || p.source.startsWith("/") -> com.fahadali.lumora.ui.m3e.components.LumoraIcons.playlist
    else -> com.fahadali.lumora.ui.m3e.components.LumoraIcons.link
}

/**
 * Add a playlist (an M3 bottom sheet): Xtream login, M3U link, or an M3U file on the device. A tap
 * slides the sheet away, then opens that form; the file picker belongs to the screen, so "M3U file"
 * is a fragment result ([KEY_PICK_FILE]) that [PlaylistDialogs] answers.
 */
class AddPlaylistSheet : M3eDialogFragment() {

    @Composable
    override fun Content() {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        val cs = MaterialTheme.colorScheme
        val options = listOf(
            AddOption(com.fahadali.lumora.ui.m3e.components.LumoraIcons.live, R.string.source_xtream, R.string.fix_add_xtream_summary, 0),
            AddOption(Icons.Rounded.Link, R.string.source_m3u_link, R.string.fix_add_m3u_link_summary, 1),
            AddOption(com.fahadali.lumora.ui.m3e.components.LumoraIcons.playlist, R.string.source_m3u_file, R.string.fix_add_m3u_file_summary, 2),
        )
        // The kit's sheet look (LumoraSheetDefaults, as ChoiceSheet): the page behind dims as under
        // the form dialogs, the sheet is a raised surfaceContainerHigh, its rows one step up again.
        ModalBottomSheet(
            onDismissRequest = { dismiss() },
            sheetState = sheet,
            containerColor = LumoraSheetDefaults.containerColor(),
            contentColor = cs.onSurface,
            scrimColor = LumoraSheetDefaults.scrimColor(),
        ) {
            // The kit's sheet title (sheetTitle on the header face, a heading), 24dp in from the
            // sheet's edges and 12dp over the rows, as LumoraActionSheet / ChoiceSheet place it: the
            // sheet reads as the same kit as the Xtream / M3U dialogs it opens (round 4 critics: a
            // regular-weight Roboto Flex titleLarge here).
            LumoraSheetTitle(
                stringResource(R.string.add_playlist),
                Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
            )
            // 8dp + the kit's sheet foot (the nav bar, at least 16dp): the last row clears the gesture
            // bar on a phone; on the TV (no nav bar) the same 24dp as before.
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    options.forEachIndexed { index, o ->
                        SegmentedListItem(
                            onClick = {
                                scope.launch { sheet.hide() }.invokeOnCompletion { choose(o.which) }
                            },
                            shapes = ListItemDefaults.segmentedShapes(index = index, count = options.size),
                            verticalAlignment = Alignment.CenterVertically,
                            leadingContent = { RowIcon(o.icon, IconStyle.TONAL, if (index == 0) Tone.PRIMARY else Tone.SECONDARY) },
                            trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant) },
                            supportingContent = { Text(stringResource(o.summary)) },
                            colors = settingsRowColors(LumoraSheetDefaults.rowColor()),
                            content = { Text(stringResource(o.label)) },
                        )
                    }
                }
                LumoraSheetBottom()
            }
        }
    }

    private class AddOption(val icon: ImageVector, @StringRes val label: Int, @StringRes val summary: Int, val which: Int)

    private fun choose(which: Int) {
        if (!isAdded) return
        val fm = parentFragmentManager
        dismiss()
        when (which) {
            0 -> if (!fm.isStateSaved) show(fm, XtreamDialog.newInstance(null), XtreamDialog.TAG)
            1 -> if (!fm.isStateSaved) show(fm, M3uDialog.newInstance(null, null, null), M3uDialog.TAG)
            else -> fm.setFragmentResult(KEY_PICK_FILE, bundleOf())
        }
    }

    companion object {
        const val TAG = "add_playlist"
        const val KEY_PICK_FILE = "add_playlist_pick_file"
    }
}

/**
 * A playlist's account: status, expiry, connections, channels, last update; Refresh, Edit and
 * Switch playlist. An Xtream line also asks its provider how many connections are in use right now
 * ("1 of 2 connections in use", R2-13): that line takes the stored "2 connections" line's place when
 * the answer comes, and offline it simply stays as it was. Nothing is stored. The playlist is read
 * live from the table, so a refresh started here shows when it lands.
 */
class AccountDialog : M3eDialogFragment() {

    /** "Switch playlist" (from the screen that opened it; gone after a fold). */
    internal var onSwitch: (() -> Unit)? = null

    @Composable
    override fun Content() {
        val id = requireArguments().getLong(ARG_ID)
        val onPage = requireArguments().getBoolean(ARG_ON_PAGE)
        val app = app
        val flow = remember(id) { app.repository.observePlaylists().map { list -> list.firstOrNull { it.id == id } } }
        val playlist = flow.collectAsStateWithLifecycle(null).value ?: return
        val context = LocalContext.current
        val dialogs = (activity as? com.fahadali.lumora.ui.main.PlaylistHost)?.dialogs
        val live by produceState<String?>(null, id) {
            if (!playlist.isXtream) return@produceState
            val forms = dialogs ?: return@produceState
            val account = forms.liveAccount(playlist) ?: return@produceState
            val max = account.maxConnections ?: playlist.maxConnections
            val active = account.activeConnections ?: return@produceState
            value = if (max != null && max > 0) {
                context.resources.getQuantityString(R.plurals.r2acc_connections_in_use, max, active, max)
            } else {
                context.resources.getQuantityString(R.plurals.r2acc_connections_active, active, active)
            }
        }
        val cs = MaterialTheme.colorScheme
        val lines = accountLines(playlist, live)
        val close = {
            val act = activity
            val switch = onSwitch
            dismiss()
            when {
                onPage -> Unit
                switch != null -> switch()
                act != null -> SettingsActivity.open(act, SettingsActivity.Page.PLAYLISTS)
            }
        }
        // An M3 basic dialog with 24dp of the screen on each side (as the form dialogs): the
        // account as icon rows, an Edit playlist tonal button, then the actions in M3's order
        // (the dismissing one, then the confirming one, at the end).
        Dialog(onDismissRequest = { dismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Surface(
                    modifier = Modifier.widthIn(min = 280.dp, max = 560.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = cs.surfaceContainerHigh,
                    contentColor = cs.onSurfaceVariant,
                ) {
                    Column(Modifier.padding(top = 24.dp, bottom = 16.dp)) {
                        Text(
                            playlist.name,
                            style = MaterialTheme.typography.sheetTitle,
                            color = cs.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
                        )
                        Column(
                            Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                                .padding(top = 12.dp),
                        ) {
                            for (l in lines) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        l.icon,
                                        contentDescription = null,
                                        tint = if (l.error) cs.error else cs.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        l.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (l.error) cs.error else cs.onSurface,
                                        modifier = Modifier.padding(start = 16.dp),
                                    )
                                }
                            }
                        }
                        if (!playlist.isStremio) WhatItLoads(playlist.id)
                        // Edit playlist: a tonal button of the content (not a settings row inside
                        // the dialog), under the account lines.
                        FilledTonalButton(
                            onClick = {
                                dismiss()
                                dialogs?.showEdit(playlist)
                            },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp),
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                            Text(stringResource(R.string.edit_playlist), modifier = Modifier.padding(start = ButtonDefaults.IconSpacing))
                        }
                        // The actions as in every form dialog: the dismissing one a text button, the
                        // confirming one (Refresh) filled, at the end.
                        Row(
                            Modifier.align(Alignment.End).padding(top = 24.dp, start = 24.dp, end = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(onClick = close, shapes = ButtonDefaults.shapes()) {
                                Text(stringResource(if (onPage) R.string.close else R.string.switch_playlist))
                            }
                            // Refresh is the main action: filled, with the Lumora halo, like every dialog's main action.
                            LumoraDialogMainAction(
                                label = stringResource(R.string.refresh),
                                onClick = {
                                    dismiss()
                                    RefreshScheduler.refreshNow(app, playlist.id, replace = true, requiresNetwork = !RefreshScheduler.isLocal(playlist.source))
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    /** One line of the account: its icon, its words, and whether it is a problem (the error colour). */
    private class AccountLine(val icon: ImageVector, val text: String, val error: Boolean = false)

    /** The account's lines; [connections]: the live answer, in the stored line's place. */
    private fun accountLines(playlist: PlaylistEntity, connections: String?): List<AccountLine> {
        val ctx = requireContext()
        val fmt = { ms: Long -> DateUtils.formatDateTime(ctx, ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR) }
        // Ending soon / ended: said with the date (P47), else the plain date.
        val expiryState = if (playlist.isXtream) ExpiryNotice.state(playlist) else null
        val expiry: String? = if (playlist.isXtream) {
            playlist.expiresAt?.let { end ->
                val days = ExpiryNotice.daysLeft(playlist)
                when (expiryState) {
                    ExpiryNotice.State.SOON -> days?.let { ctx.resources.getQuantityString(R.plurals.r2acc_ends_line, it, fmt(end), it) }
                    ExpiryNotice.State.EXPIRED -> ctx.getString(R.string.r2acc_expired_line, fmt(end))
                    else -> null
                } ?: ctx.getString(R.string.expires_on, fmt(end))
            } ?: ctx.getString(R.string.never_expires)
        } else null
        val stored = playlist.maxConnections?.let { ctx.resources.getQuantityString(R.plurals.connections, it, it) }
        return listOfNotNull(
            playlist.accountStatus?.let { AccountLine(Icons.Rounded.VerifiedUser, ctx.getString(R.string.account_status_line, it)) },
            expiry?.let { AccountLine(Icons.Rounded.Event, it, error = expiryState == ExpiryNotice.State.EXPIRED) },
            (connections ?: stored)?.let { AccountLine(Icons.Rounded.Devices, it) },
            AccountLine(Icons.Rounded.LiveTv, ctx.getString(R.string.channel_count, playlist.channelCount)),
            AccountLine(
                Icons.Rounded.Update,
                if (playlist.updatedAt > 0) ctx.getString(R.string.last_updated, DateUtils.getRelativeTimeSpanString(playlist.updatedAt))
                else ctx.getString(R.string.never_updated),
            ),
            playlist.lastError?.let { AccountLine(Icons.Rounded.ErrorOutline, playlistError(ctx.resources, it), error = true) },
        )
    }

    companion object {
        const val TAG = "playlist_account"
        private const val ARG_ID = "id"
        private const val ARG_ON_PAGE = "on_page"

        fun newInstance(id: Long, onPlaylistsPage: Boolean) = AccountDialog().apply {
            arguments = bundleOf(ARG_ID to id, ARG_ON_PAGE to onPlaylistsPage)
        }
    }
}

/** Live TV, films, series: what of the list is loaded ([com.fahadali.lumora.data.ListParts]). Refresh, right below, brings it. */
@Composable
private fun WhatItLoads(playlistId: Long) {
    val context = LocalContext.current
    val parts = context.app.listParts
    var out by remember { mutableStateOf(parts.leftOut(playlistId)) }
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp)) {
        Text(stringResource(R.string.iptv_loads), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(stringResource(R.string.iptv_loads_line), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        // Their names are as long as the language makes them: over two lines, never cut.
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((kind, name) in listOf(Kind.LIVE to R.string.tab_live, Kind.MOVIE to R.string.tab_movies, Kind.SERIES to R.string.tab_series)) {
                val on = kind !in out
                LumoraFilterChip(selected = on, onClick = {
                    if (!parts.set(playlistId, kind, !on)) Hud.show(context, R.string.iptv_loads_one)
                    out = parts.leftOut(playlistId)
                }, label = stringResource(name))
            }
        }
    }
}
