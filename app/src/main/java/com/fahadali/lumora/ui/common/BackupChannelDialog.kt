@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.common

import android.content.Context
import android.content.ContextWrapper
import androidx.annotation.VisibleForTesting
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentActivity
import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.player.LiveRescue
import com.fahadali.lumora.ui.m3e.components.ChoiceDialog
import com.fahadali.lumora.ui.m3e.components.ChoiceItem
import com.fahadali.lumora.ui.m3e.components.LumoraDialogTheme
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

/**
 * Live TV: the channel the player switches to by itself when this one freezes (LiveRescue), picked
 * from the channel's own group (or none). The kit's [ChoiceDialog], the same radio dialog as
 * Search's backup picker (one look for one choice; up to [MAX_OPTIONS] rows, it opens with the
 * checked backup in view). Feeds that share a name (a provider's "BBC One HD" twice) carry their
 * channel number as a second line, so the duplicates can be told apart. In
 * a dialog that survives a fold: it is built only from its arguments (the channel's id,
 * playlist, link, name and group), loads its options itself (the group's channels in zapping order,
 * [MAX_OPTIONS] at most, "No backup" first, the current backup checked), and a pick is saved on the
 * app's scope and said with [Hud]. Nothing goes back to the page that opened it.
 */
class BackupChannelDialog : M3eDialogFragment() {

    /** The channels offered, once read ("No backup" is row 0, these are rows 1...). */
    @VisibleForTesting
    internal var options: List<ChannelEntity>? = null
        private set

    private var answered = false

    @Composable
    override fun Content() {
        val args = requireArguments()
        val playlistId = args.getLong(ARG_PLAYLIST)
        val url = args.getString(ARG_URL).orEmpty()
        val group = args.getString(ARG_GROUP)
        val name = args.getString(ARG_NAME).orEmpty()
        var loaded by remember { mutableStateOf<Pair<List<ChannelEntity>, Int>?>(null) }
        LaunchedEffect(Unit) {
            val app = app
            val read = try {
                withContext(Dispatchers.IO) {
                    val list = app.repository.channelsForZapping(playlistId, Kind.LIVE, group, false)
                        .filter { it.url != url }.take(MAX_OPTIONS)
                    val now = LiveRescue(app.settings.prefs).backup(playlistId, url)
                    list to list.indexOfFirst { it.url == now }.let { if (it < 0) 0 else it + 1 }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w(LOG, "backup options of $name not read", e)
                null
            }
            if (read == null) {
                dismiss()
                return@LaunchedEffect
            }
            options = read.first
            loaded = read
        }
        // Nothing on screen until the options are read (a few ms): no empty dialog that jumps.
        val (list, checked) = loaded ?: return
        val items = remember(list) { choiceItems(getString(R.string.backup_none), list) }
        // The page's own theme (LumoraDialogTheme): Live TV has no title art, so the warm no-art
        // graphite the page wears, the same as every other kit dialog (never a violet seed of its own).
        LumoraDialogTheme {
            ChoiceDialog(
                title = getString(R.string.backup_for, name),
                items = items,
                checked = checked,
                onPick = { pick(it) },
                onDismiss = { dismiss() },
            )
        }
    }

    /**
     * Saves row [index] as the backup (0: none), once, on the app's scope, and says which one it is
     * (also what a test calls instead of a tap).
     */
    @VisibleForTesting
    internal fun pick(index: Int) {
        val list = options ?: return
        // (The kit's ChoiceDialog closes the dialog first, then picks: only the context is needed.)
        val ctx = context ?: return
        if (answered) return
        answered = true
        val args = requireArguments()
        val playlistId = args.getLong(ARG_PLAYLIST)
        val url = args.getString(ARG_URL).orEmpty()
        val choice = list.getOrNull(index - 1)
        val app = ctx.applicationContext as LumoraApp
        // Said on this page while it is up; after a fold, on the page up then (Hud finds it).
        val page = WeakReference(activity)
        app.appScope.launch {
            LiveRescue(app.settings.prefs).setBackup(playlistId, url, choice?.url)
            if (choice != null) withContext(Dispatchers.Main) {
                Hud.show(page.get() ?: app, app.getString(R.string.backup_set, choice.name))
            }
        }
    }

    companion object {
        const val TAG = "backup_channel"

        /** The most channels offered (a provider's group can hold thousands). */
        const val MAX_OPTIONS = 500

        private const val LOG = "Lumora-Backup"
        private const val ARG_CHANNEL = "channel"
        private const val ARG_PLAYLIST = "playlist"
        private const val ARG_URL = "url"
        private const val ARG_NAME = "name"
        private const val ARG_GROUP = "group"

        /** Opens the picker for live channel [ch] on [context]'s activity (once: a double tap opens one). */
        fun show(context: Context, ch: ChannelEntity) {
            val activity = activityOf(context) ?: return
            val fm = managerOf(activity) ?: return
            show(fm, newInstance(ch), TAG)
        }

        fun newInstance(ch: ChannelEntity) = BackupChannelDialog().apply {
            arguments = bundleOf(
                ARG_CHANNEL to ch.id,
                ARG_PLAYLIST to ch.playlistId,
                ARG_URL to ch.url,
                ARG_NAME to ch.name,
                ARG_GROUP to ch.groupTitle,
            )
        }

        /**
         * The rows: [none] first, then each channel by name; a name that appears more than once
         * gets a second line telling its feeds apart: the provider's stream number where it has
         * one ("#10423"), else its turn among the twins in zapping order ("#2").
         */
        @VisibleForTesting
        internal fun choiceItems(none: String, list: List<ChannelEntity>): List<ChoiceItem> {
            fun keyOf(ch: ChannelEntity) = ch.name.trim().lowercase()
            val counts = list.groupingBy(::keyOf).eachCount()
            val seen = HashMap<String, Int>()
            return listOf(ChoiceItem(none)) + list.map { ch ->
                val k = keyOf(ch)
                val turn = (seen[k] ?: 0) + 1
                seen[k] = turn
                val twin = (counts[k] ?: 0) > 1
                ChoiceItem(ch.name, supporting = if (twin) "#${ch.streamId ?: turn}" else null)
            }
        }

        private fun activityOf(context: Context): FragmentActivity? {
            var c: Context? = context
            while (c is ContextWrapper) {
                if (c is FragmentActivity) return c
                c = c.baseContext
            }
            return null
        }
    }
}
