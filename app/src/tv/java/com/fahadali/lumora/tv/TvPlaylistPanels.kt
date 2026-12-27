package com.fahadali.lumora.tv

import android.net.Uri
import android.text.format.DateUtils
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.ui.playlists.PlaylistDialogs
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.launch

/**
 * IPTV playlists, TV style: Settings' playlist rows and a long OK on a playlist in Who's watching
 * open a TV menu (Open / Refresh now / Edit login / the PIN rows / Delete playlist), Delete asks in
 * one, and Add playlist picks the kind in one: "From your phone" first (a QR code, R3-16 T20), then
 * the typed forms (Xtream login, M3U link), which stay the shared dialog fragments: they keep what
 * was typed through a recreation. Same calls as the phone's dialogs. A PIN-locked playlist asks
 * its PIN before it opens, shows its login or goes (R3-16 T18).
 */
class TvPlaylistPanels(private val activity: TvMainActivity, private val pickFile: () -> Unit) {
    /** The shared add / edit forms. */
    val forms = PlaylistDialogs(activity, pickFile)
    private val repo get() = activity.app.repository
    private val settings get() = activity.app.settings

    fun showAddChooser() {
        val a = activity
        TvMenu.show(a, a.getString(R.string.add_playlist), a.getString(R.string.tv_add_iptv_hint), listOf(
            // No login typed with the remote: the phone fills it in.
            TvMenu.Item(a.getString(R.string.tv_r3_shell_from_phone), R.drawable.tv_ic_qr_code) { showFromPhone() },
        ) + typedItems())
    }

    /** "Add from your phone": a QR code and a one-time page on the home Wi-Fi ([TvAddFromPhone]). */
    fun showFromPhone() {
        val a = activity
        TvAddFromPhone.show(a, onAdded = { id -> a.playlistAdded(id) }) { kind ->
            when (kind) {
                TvPhoneForm.KIND_XTREAM -> forms.showXtream()
                TvPhoneForm.KIND_M3U -> forms.showM3u()
                else -> showTypedChooser()
            }
        }
    }

    /** The typed forms on their own (the phone page's "Type it with the remote"). */
    fun showTypedChooser() {
        val a = activity
        TvMenu.show(a, a.getString(R.string.tv_r3_shell_typed_title), a.getString(R.string.tv_add_iptv_hint), typedItems())
    }

    private fun typedItems(): List<TvMenu.Item> {
        val a = activity
        return listOf(
            TvMenu.Item(a.getString(R.string.source_xtream), R.drawable.ic_source_iptv) { forms.showXtream() },
            TvMenu.Item(a.getString(R.string.source_m3u_link), R.drawable.tv_ic_list) { forms.showM3u() },
            TvMenu.Item(a.getString(R.string.source_m3u_file), R.drawable.tv_ic_video_file) { pickFile() },
        )
    }

    fun showXtream(existing: PlaylistEntity? = null) = forms.showXtream(existing)

    fun showM3u(existing: PlaylistEntity? = null, fileUri: Uri? = null) = forms.showM3u(existing, fileUri)

    fun showEdit(playlist: PlaylistEntity) = forms.showEdit(playlist)

    fun showActions(playlist: PlaylistEntity, onOpen: () -> Unit) {
        val a = activity
        val status = when {
            playlist.id in a.refreshing.value -> a.getString(R.string.updating)
            playlist.updatedAt == 0L -> a.getString(R.string.tv_never_updated)
            else -> a.getString(R.string.tv_items_updated, playlist.channelCount, DateUtils.getRelativeTimeSpanString(playlist.updatedAt))
        }
        val locked = a.app.profileLock.isLocked(playlist.id)
        TvMenu.show(a, playlist.name, if (locked) a.getString(R.string.tv_r3_shell_locked_line, status) else status, buildList {
            add(TvMenu.Item(a.getString(R.string.tv_open), R.drawable.tv_ic_play) { a.unlockThen(playlist, phone = true) { onOpen() } })
            add(TvMenu.Item(a.getString(R.string.tv_avatar), R.drawable.tv_ic_palette) { a.editPicture(playlist) })
            add(TvMenu.Item(a.getString(R.string.tv_r1_shell_refresh_now), R.drawable.tv_ic_refresh) { refresh(playlist) })
            if (!playlist.isStremio) add(TvMenu.Item(a.getString(R.string.iptv_loads), R.drawable.tv_ic_list) { showLoads(playlist) })
            add(TvMenu.Item(a.getString(if (playlist.isXtream) R.string.tv_r1_shell_edit_login else R.string.edit_playlist), R.drawable.tv_ic_edit) {
                a.unlockThen(playlist) { forms.showEdit(playlist) }
            })
            addAll(a.pinItems(playlist))
            add(TvMenu.Item(a.getString(R.string.tv_r1_shell_delete_playlist), R.drawable.tv_ic_delete) {
                a.unlockThen(playlist) { confirmDelete(playlist) }
            })
        })
    }

    /** What of the playlist is loaded: live TV, films, series. The list is fetched again once something changed. */
    private fun showLoads(playlist: PlaylistEntity, changed: Boolean = false, focus: Int = 0) {
        val a = activity
        val parts = a.app.listParts
        TvMenu.show(a, a.getString(R.string.iptv_loads), a.getString(R.string.iptv_loads_line), listOf(
            com.fahadali.lumora.data.db.Kind.LIVE to R.string.tab_live, com.fahadali.lumora.data.db.Kind.MOVIE to R.string.tab_movies, com.fahadali.lumora.data.db.Kind.SERIES to R.string.tab_series,
        ).mapIndexed { i, (kind, name) ->
            val on = parts.loads(playlist.id, kind)
            TvMenu.Item(a.getString(name) + "  ·  " + a.getString(if (on) R.string.tv_on else R.string.tv_off), if (on) R.drawable.tv_ic_check else R.drawable.tv_ic_close) {
                if (parts.set(playlist.id, kind, !on)) showLoads(playlist, changed = true, focus = i)
                else {
                    TvNotice.show(a, R.string.iptv_loads_one)
                    showLoads(playlist, changed, i)
                }
            }
        } + if (changed) listOf(TvMenu.Item(a.getString(R.string.tv_r1_shell_refresh_now), R.drawable.tv_ic_refresh) { refresh(playlist) }) else emptyList(), focus)
    }

    /**
     * The user asked for this one: it replaces a refresh already queued (KEEP dropped it), and a
     * playlist stored on the device needs no network.
     */
    private fun refresh(playlist: PlaylistEntity) {
        RefreshScheduler.refreshNow(activity, playlist.id, replace = true, requiresNetwork = !RefreshScheduler.isLocal(playlist.source))
        TvNotice.show(activity, R.string.tv_refresh_started)
    }

    private fun confirmDelete(playlist: PlaylistEntity) {
        val a = activity
        TvMenu.confirm(
            a, a.getString(R.string.tv_r1_shell_delete_title, playlist.name), a.getString(R.string.tv_r1_shell_delete_playlist_hint),
            a.getString(R.string.delete), R.drawable.tv_ic_delete,
        ) {
            a.lifecycleScope.launch {
                // Its refresh and guide jobs would carry on importing into a playlist that is gone.
                RefreshScheduler.cancelFor(a, playlist.id)
                repo.deletePlaylist(playlist.id)
                a.app.profileLock.clear(playlist.id)
                if (settings.activePlaylistId == playlist.id) {
                    // Another IPTV playlist first, else any profile left.
                    val rest = repo.getPlaylists().filter { it.id != playlist.id }
                    val next = rest.firstOrNull { !it.isStremio } ?: rest.firstOrNull()
                    if (next != null) a.useProfile(next) else settings.activePlaylistId = -1
                }
            }
        }
    }
}
