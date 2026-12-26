@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.main

import android.text.format.DateUtils
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.data.ExpiryNotice
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraSegmentedItem
import com.fahadali.lumora.ui.m3e.components.LumoraSheetBottom
import com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraSheetTitle
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.ui.playlists.PlaylistDeletes
import com.fahadali.lumora.ui.playlists.PlaylistUndo
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.launch

/**
 * The avatar on an IPTV playlist (MainActivity.showProfile): every IPTV playlist as a single-choice
 * segmented row (the one in use selected, with its expiry or channel count, "Updating…" while it
 * refreshes), then Refresh (filled primary, the one main action), Manage and Account (tonal, the scheme's secondary
 * container, like the hero's + and info) for the one in use. An M3E modal bottom sheet.
 *
 * On IPTV this IS the avatar's "profile" sheet, titled Playlists: an IPTV playlist is the profile
 * (MainActivity.showProfile). Stremio's avatar opens "Who's watching?" (ProfilePicker) instead, and
 * with no IPTV playlist yet it opens Add. A render of the avatar on an IPTV playlist showing this
 * sheet is the right state, not the wrong sheet.
 *
 * Survives a fold. It is built from nothing but the app's state: the playlists from the repository,
 * the one in use from the settings (MainActivity writes the resolved choice back there), what is
 * refreshing from RefreshScheduler, all followed live, so a refresh started here shows on its row.
 * What the user picks goes back as a fragment result ([KEY_RESULT]: [RESULT_ACTION] and
 * [RESULT_PLAYLIST]) that MainActivity listens for from onCreate, never through a callback of the
 * screen that opened it (gone after a fold). The actions themselves stay MainActivity's.
 */
class ProfileSwitchSheet : M3eDialogFragment() {

    @Composable
    override fun Content() {
        val app = app
        val context = LocalContext.current
        // What the screen behind already knows is only the first frame's (no rows popping in under
        // the title as the sheet rises); from then on the database and the refresh work say.
        val host = remember { activity as? PlaylistHost }
        val all by remember { app.repository.observePlaylists() }
            .collectAsStateWithLifecycle(remember { host?.takeIf { it.listsReady }?.playlistsOrNull?.value })
        val pending by PlaylistDeletes.pending.collectAsStateWithLifecycle()
        val activeId by remember { app.settings.activePlaylistFlow() }.collectAsStateWithLifecycle(app.settings.activePlaylistId)
        val busy by remember { RefreshScheduler.observeRefreshing(app) }
            .collectAsStateWithLifecycle(remember { host?.takeIf { it.listsReady }?.refreshing?.value.orEmpty() })
        // A playlist waiting out its Undo is not offered (the Playlists page leaves it out too).
        val list = all?.let { PlaylistUndo.shown(it, pending) }
        val active = list?.firstOrNull { it.id == activeId }
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()

        /** Slides the sheet away, then answers (a pick that opens something opens it over the page). */
        fun pick(action: String, id: Long) {
            scope.launch { sheet.hide() }.invokeOnCompletion { answer(action, id) }
        }

        // The kit's sheet (ChoiceSheet, the long-press sheet...): raised surfaceContainerHigh over the
        // kit's deep scrim, its title, rows one tone up and its foot (round 3 critics: M3's stock
        // surfaceContainerLow sheet over a light scrim read as a different app).
        ModalBottomSheet(
            onDismissRequest = { dismiss() },
            sheetState = sheet,
            containerColor = LumoraSheetDefaults.containerColor(),
            contentColor = MaterialTheme.colorScheme.onSurface,
            scrimColor = LumoraSheetDefaults.scrimColor(),
        ) {
            Column(Modifier.fillMaxWidth()) {
                LumoraSheetTitle(
                    stringResource(R.string.playlists),
                    Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
                )
                if (list != null) {
                    val start = (list.indexOfFirst { it.id == activeId } - 2).coerceAtLeast(0)
                    val listState = rememberLazyListState(initialFirstVisibleItemIndex = start)
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f, fill = false),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    ) {
                        itemsIndexed(list, key = { _, p -> p.id }) { i, p ->
                            val on = p.id == activeId
                            val refreshing = p.id in busy
                            val inUse = stringResource(R.string.shell_playlist_in_use)
                            LumoraSegmentedItem(
                                index = i,
                                count = list.size,
                                selected = on,
                                gap = false,
                                onClick = { pick(ACTION_SWITCH, p.id) },
                                leading = { Icon(com.fahadali.lumora.ui.playlists.playlistIcon(p), contentDescription = null) },
                                trailing = when {
                                    refreshing -> {
                                        { LumoraLoading(contained = false, size = 28.dp) }
                                    }
                                    on -> {
                                        { Icon(LumoraIcons.check, contentDescription = null) }
                                    }
                                    else -> null
                                },
                                supporting = metaOf(context, p, refreshing),
                                // Up to two lines: one line cut the selected row's channel count off
                                // after its expiry on the cover screen (round 2 critics).
                                supportingLines = 2,
                                role = Role.RadioButton,
                                // The selection is a state, not an action (round 1 critics: the
                                // selected row in primaryContainer read as a second Refresh button):
                                // the scheme's secondaryContainer plus the check; Refresh keeps the
                                // one primary fill.
                                colors = selectedRowColors(),
                                modifier = if (on) Modifier.semantics { stateDescription = inUse } else Modifier,
                            ) {
                                Text(p.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                // The TVs this phone is paired with (the owner: "select devices on the profile").
                PairedTvs(app, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) { pick(ACTION_DEVICES, -1L) }
                Actions(
                    enabled = active != null,
                    onRefresh = { active?.let { pick(ACTION_REFRESH, it.id) } },
                    onManage = { pick(ACTION_MANAGE, active?.id ?: activeId) },
                    onAccount = { active?.let { pick(ACTION_ACCOUNT, it.id) } },
                )
                // The kit's foot: clear of the gesture handle also where the sheet's window reports
                // no navigation-bar inset (Manage and Account sat on it, round 3 critics).
                LumoraSheetBottom()
            }
        }
    }

    /**
     * Refresh (the one in use, the main action), Manage and Account: an M3E button group. Where the
     * three don't fit their labels on one line (the cover screen: 112dp each cut "Manage" and
     * "Account" short), Refresh takes a row of its own and the other two share the next.
     */
    @Composable
    private fun Actions(enabled: Boolean, onRefresh: () -> Unit, onManage: () -> Unit, onAccount: () -> Unit) {
        val refresh = stringResource(R.string.refresh)
        val manage = stringResource(R.string.manage)
        val account = stringResource(R.string.account_info)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
            val oneRow = maxWidth >= ONE_ROW_MIN_WIDTH
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!oneRow) {
                    // The main action: the one filled primary button, so it stands apart from the
                    // selected row (secondaryContainer + check) and from Manage and Account,
                    // which are tonal in the scheme's secondary container (the shell's secondary
                    // actions: the hero's + and info; round 3 critics: no outlined boxes here).
                    Button(
                        onClick = onRefresh,
                        enabled = enabled,
                        colors = refreshColors(),
                        shapes = ButtonDefaults.shapesFor(ACTION_HEIGHT),
                        contentPadding = ButtonDefaults.contentPaddingFor(ACTION_HEIGHT, hasStartIcon = true),
                        modifier = Modifier.fillMaxWidth().heightIn(min = ACTION_HEIGHT),
                    ) { Label(LumoraIcons.refresh, refresh) }
                }
                ButtonGroup(
                    overflowIndicator = { menu -> ButtonGroupDefaults.OverflowIndicator(menu) },
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (oneRow) {
                        customItem(
                            buttonGroupContent = {
                                val src = remember { MutableInteractionSource() }
                                Button(
                                    onClick = onRefresh,
                                    enabled = enabled,
                                    colors = refreshColors(),
                                    shapes = ButtonDefaults.shapesFor(ACTION_HEIGHT),
                                    contentPadding = ButtonDefaults.contentPaddingFor(ACTION_HEIGHT, hasStartIcon = true),
                                    interactionSource = src,
                                    modifier = Modifier.weight(1f).heightIn(min = ACTION_HEIGHT).animateWidth(src),
                                ) { Label(LumoraIcons.refresh, refresh) }
                            },
                            menuContent = { m -> DropdownMenuItem(text = { Text(refresh) }, enabled = enabled, onClick = { m.dismiss(); onRefresh() }) },
                        )
                    }
                    customItem(
                        buttonGroupContent = {
                            val src = remember { MutableInteractionSource() }
                            FilledTonalButton(
                                onClick = onManage,
                                shapes = ButtonDefaults.shapesFor(ACTION_HEIGHT),
                                contentPadding = ButtonDefaults.contentPaddingFor(ACTION_HEIGHT, hasStartIcon = true),
                                interactionSource = src,
                                modifier = Modifier.weight(1f).heightIn(min = ACTION_HEIGHT).animateWidth(src),
                            ) { Label(Icons.Rounded.Tune, manage) }
                        },
                        menuContent = { m -> DropdownMenuItem(text = { Text(manage) }, onClick = { m.dismiss(); onManage() }) },
                    )
                    customItem(
                        buttonGroupContent = {
                            val src = remember { MutableInteractionSource() }
                            FilledTonalButton(
                                onClick = onAccount,
                                enabled = enabled,
                                shapes = ButtonDefaults.shapesFor(ACTION_HEIGHT),
                                contentPadding = ButtonDefaults.contentPaddingFor(ACTION_HEIGHT, hasStartIcon = true),
                                interactionSource = src,
                                modifier = Modifier.weight(1f).heightIn(min = ACTION_HEIGHT).animateWidth(src),
                            ) { Label(Icons.Outlined.Info, account) }
                        },
                        menuContent = { m -> DropdownMenuItem(text = { Text(account) }, enabled = enabled, onClick = { m.dismiss(); onAccount() }) },
                    )
                }
            }
        }
    }

    /**
     * Refresh's fill: the scheme's primary, the sheet's ONE filled action (round 1 critics, 2026-11-01:
     * in primaryContainer it shared its colour with the selected row and lost its emphasis).
     */
    @Composable
    private fun refreshColors() = MaterialTheme.colorScheme.let { cs ->
        ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary)
    }

    /**
     * The playlist rows: the kit sheets' row colour ([LumoraSheetDefaults.rowColor], one tone over the
     * sheet), the selected one in secondaryContainer (a state, not an action).
     */
    @Composable
    private fun selectedRowColors() = MaterialTheme.colorScheme.let { cs ->
        val row = LumoraSheetDefaults.rowColor()
        androidx.compose.material3.ListItemDefaults.segmentedColors(
            containerColor = row,
            disabledContainerColor = row,
            selectedContainerColor = cs.secondaryContainer,
            selectedContentColor = cs.onSecondaryContainer,
            selectedLeadingContentColor = cs.onSecondaryContainer,
            selectedTrailingContentColor = cs.onSecondaryContainer,
            selectedSupportingContentColor = cs.onSecondaryContainer.copy(alpha = 0.82f),
        )
    }

    @Composable
    private fun Label(icon: ImageVector, text: String) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(ACTION_HEIGHT)))
        Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(ACTION_HEIGHT)))
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

    /** Sends the pick once (also what a test calls instead of a tap), then closes. */
    internal fun answer(action: String, id: Long) {
        if (!isAdded || answered) return
        answered = true
        result(KEY_RESULT, bundleOf(RESULT_ACTION to action, RESULT_PLAYLIST to id))
        dismiss()
    }

    private var answered = false

    companion object {
        /** The action buttons' height (M3E small buttons: 40dp; these carry a label and an icon). */
        private val ACTION_HEIGHT = 48.dp

        /** The width from which Refresh, Manage and Account fit one row with whole labels. */
        private val ONE_ROW_MIN_WIDTH = 440.dp

        const val TAG = "lumora_profile_switch"

        /** The fragment result MainActivity listens for (from onCreate: it survives a fold). */
        const val KEY_RESULT = "lumora_profile_switch"

        /** One of [ACTION_SWITCH], [ACTION_REFRESH], [ACTION_MANAGE], [ACTION_ACCOUNT]. */
        const val RESULT_ACTION = "action"

        /** The playlist the action is for (the row tapped; the one in use for the buttons). */
        const val RESULT_PLAYLIST = "playlist"

        const val ACTION_SWITCH = "switch"
        const val ACTION_REFRESH = "refresh"
        const val ACTION_MANAGE = "manage"
        const val ACTION_ACCOUNT = "account"
        /** The paired TVs: Settings > Phone and TV. */
        const val ACTION_DEVICES = "devices"

        /** Opens the sheet over [activity] (once: a double tap doesn't stack two). */
        fun show(activity: FragmentActivity) {
            val fm = managerOf(activity) ?: return
            show(fm, ProfileSwitchSheet(), TAG)
        }

        /**
         * The line under a playlist's name: "Updating…" while it refreshes; else when it ends (said
         * as "Ends …, in N days" when that is near, "Expired …" once it has) and how many channels
         * it has. An M3U playlist (no end date): its channels only.
         */
        internal fun metaOf(context: android.content.Context, p: PlaylistEntity, refreshing: Boolean): String {
            if (refreshing) return context.getString(R.string.updating)
            // "43 channels" never splits over two lines (round 1 critics: "· 43" / "channels").
            val channels = context.getString(R.string.channel_count, p.channelCount).replace(' ', '\u00A0')
            val end = p.expiresAt?.takeIf { it > 0 } ?: return channels
            val date = DateUtils.formatDateTime(context, end, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)
            val expiry = when (ExpiryNotice.state(p)) {
                ExpiryNotice.State.SOON -> ExpiryNotice.daysLeft(p)?.let { context.resources.getQuantityString(R.plurals.r2acc_ends_line, it, date, it) }
                ExpiryNotice.State.EXPIRED -> context.getString(R.string.r2acc_expired_line, date)
                ExpiryNotice.State.OK -> null
            } ?: context.getString(R.string.expires_on, date)
            return context.getString(R.string.shell_playlist_meta, expiry, channels)
        }
    }
}
