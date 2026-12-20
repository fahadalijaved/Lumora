package com.fahadali.lumora.ui.playlists

import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import android.provider.OpenableColumns
import androidx.appcompat.app.AppCompatActivity
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.TimeUnit

/**
 * Add / edit / manage playlist dialogs, shared by the Playlists page, the main screen and the TV.
 * Every one is a Material 3 Expressive dialog that survives a fold ([M3eDialogFragment]); what a
 * dialog can't do itself (open the system file picker) comes back as a fragment result.
 */
class PlaylistDialogs(
    private val activity: AppCompatActivity,
    /** Launches the system file picker; the result comes back through [showM3u] with a file URI. */
    private val pickFile: () -> Unit,
) {

    init {
        // The add sheet's "M3U file" (the sheet can outlive the screen that opened it: a fold).
        activity.supportFragmentManager.setFragmentResultListener(AddPlaylistSheet.KEY_PICK_FILE, activity) { _, _ -> pickFile() }
    }

    /** Add a playlist: Xtream login, M3U link or M3U file, in an M3 bottom sheet. */
    fun showAddChooser() {
        val fm = M3eDialogFragment.managerOf(activity) ?: return
        M3eDialogFragment.show(fm, AddPlaylistSheet(), AddPlaylistSheet.TAG)
    }

    /** The system file picker for an M3U file (its answer opens [showM3u]). */
    fun pickM3uFile() = pickFile()

    /**
     * Add (existing == null) or edit an Xtream login. A dialog fragment ([XtreamDialog]): folding
     * the phone with a login half typed used to throw it away.
     */
    fun showXtream(existing: PlaylistEntity? = null) {
        val fm = M3eDialogFragment.managerOf(activity) ?: return
        M3eDialogFragment.show(fm, XtreamDialog.newInstance(existing), XtreamDialog.TAG)
    }

    /** Add an M3U link / file, or edit an existing M3U playlist ([M3uDialog], survives a fold). */
    fun showM3u(existing: PlaylistEntity? = null, fileUri: Uri? = null) {
        val fm = M3eDialogFragment.managerOf(activity) ?: return
        val dialog = M3uDialog.newInstance(existing, fileUri, fileUri?.let(::displayName))
        M3eDialogFragment.show(fm, dialog, M3uDialog.TAG)
    }

    fun showEdit(playlist: PlaylistEntity) {
        if (playlist.isXtream) showXtream(playlist) else showM3u(playlist)
    }

    /**
     * Account summary (the Home card, the Playlists page's menu): status, expiry, connections and
     * quick actions ([AccountDialog]). [onSwitch]: what "Switch playlist" does; after a fold (the
     * screen that passed it is gone) it opens Settings › Playlists, which is what every caller did.
     * [onPlaylistsPage]: shown from the page that switches: "Switch playlist" just closes it.
     */
    fun showAccount(playlist: PlaylistEntity, onPlaylistsPage: Boolean = false, onSwitch: () -> Unit) {
        val fm = M3eDialogFragment.managerOf(activity) ?: return
        M3eDialogFragment.show(fm, AccountDialog.newInstance(playlist.id, onPlaylistsPage).also { it.onSwitch = onSwitch }, AccountDialog.TAG)
    }

    /**
     * The provider's account answer, live (connections in use aren't stored); null when it can't
     * be reached or refuses. Short: a dialog is waiting on it.
     */
    internal suspend fun liveAccount(playlist: PlaylistEntity): com.fahadali.lumora.data.xtream.XtreamAccount? {
        val user = playlist.xtreamUser ?: return null
        val pass = playlist.xtreamPass ?: return null
        val base = playlist.source.toHttpUrlOrNull() ?: return null
        val http = activity.app.http.newBuilder().callTimeout(LIVE_TIMEOUT_S, TimeUnit.SECONDS).build()
        return try {
            com.fahadali.lumora.data.xtream.XtreamClient(
                http, base, user, pass, playlist.userAgent ?: com.fahadali.lumora.data.PlaylistRepository.DEFAULT_USER_AGENT,
            ).account()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * The user asked for this one, so it must not be dropped because a refresh is already queued
     * (ExistingWorkPolicy.KEEP did exactly that). A playlist stored on the device needs no network.
     */
    fun refresh(playlist: PlaylistEntity) = RefreshScheduler.refreshNow(
        activity,
        playlist.id,
        replace = true,
        requiresNetwork = !RefreshScheduler.isLocal(playlist.source),
    )

    /**
     * Delete with Undo (P49), the way Samsung's own lists do it: the row goes at once (the page
     * leaves out [PlaylistDeletes.pending]) and a notice offers Undo for [Hud.ACTION_MS]. Deleting
     * wipes the playlist's channels, My List, progress and history (and an Xtream login would have
     * to be typed again), so nothing is deleted until the notice has gone without its Undo.
     *
     * One job on the app's scope (the page can close meanwhile) waits for the notice's answer: Undo
     * ends it and the row comes back; the notice going any other way (timed out, swiped, replaced by
     * the next one, the page closing) deletes for real. If that answer never comes, the page being
     * gone after [Hud.ACTION_MS] plus a margin is the answer (TalkBack keeps a notice up longer, so
     * a page still there is waited for). The process dying inside the window: nothing was deleted,
     * the playlist simply stays.
     */
    fun deleteWithUndo(
        playlist: PlaylistEntity,
        /**
         * Shows the notice: its text, the Undo label, then Undo pressed / the notice gone without it.
         * Default: the View screens' notice; a Compose page passes its own snackbar.
         */
        notice: ((String, String, () -> Unit, () -> Unit) -> Unit)? = null,
    ) {
        val app = activity.app
        val id = playlist.id
        val answer = PlaylistDeletes.begin(id) ?: return
        val page = java.lang.ref.WeakReference<android.app.Activity>(activity)
        app.appScope.launch {
            val undone = awaitAnswer(answer, page)
            if (undone) {
                PlaylistDeletes.end(id)
                return@launch
            }
            try {
                commitDelete(app, id)
            } finally {
                // After the row has left the table: it never shows again in between.
                PlaylistDeletes.end(id)
            }
        }
        val text = activity.getString(R.string.r3_lists_playlist_deleted, playlist.name)
        val undo = activity.getString(R.string.undo)
        if (notice != null) {
            notice(text, undo, { answer.complete(true) }, { answer.complete(false) })
        } else {
            com.fahadali.lumora.ui.common.Hud.show(
                activity, text, undo,
                onAction = { answer.complete(true) },
                onDismissed = { byAction -> if (!byAction) answer.complete(false) },
            )
        }
    }

    /** True: Undo. False: the notice went without it, or [page] is gone and can't ask any more. */
    private suspend fun awaitAnswer(answer: kotlinx.coroutines.CompletableDeferred<Boolean>, page: java.lang.ref.WeakReference<android.app.Activity>): Boolean {
        var waited = 0L
        var limit = com.fahadali.lumora.ui.common.Hud.ACTION_MS + UNDO_MARGIN_MS
        while (true) {
            kotlinx.coroutines.withTimeoutOrNull(limit) { answer.await() }?.let { return it }
            waited += limit
            val p = page.get()
            if (p == null || p.isFinishing || p.isDestroyed || waited >= UNDO_MAX_MS) return false
            limit = UNDO_RECHECK_MS
        }
    }

    /**
     * The real delete: its refresh and guide jobs stop (they would carry on importing into a
     * playlist that is no longer there), the one in use hands over to the next IPTV playlist FIRST
     * (one switch, not the resolver's fallback and then ours), then the rows go.
     */
    private suspend fun commitDelete(app: com.fahadali.lumora.LumoraApp, id: Long) {
        val settings = app.settings
        try {
            RefreshScheduler.cancelFor(app, id)
            if (settings.activePlaylistId == id) {
                val all = try {
                    app.repository.getPlaylists()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w(TAG, "playlists not read before deleting $id", e)
                    emptyList()
                }
                // The next IPTV playlist, NEVER -1: that let the resolver fall through into a Stremio
                // profile, so deleting a playlist changed which app you were in. None left: the
                // setting stays and the resolver falls back as it does for any missing row.
                PlaylistUndo.nextActive(all, id, PlaylistDeletes.pending.value)?.let { settings.activePlaylistId = it }
            }
            app.repository.deletePlaylist(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w(TAG, "playlist $id not deleted", e)
        }
    }

    private fun displayName(uri: Uri): String? =
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    private companion object {
        /** The live account question in the account dialog: an answer later than this is dropped. */
        const val LIVE_TIMEOUT_S = 8L
        const val TAG = "Lumora-Playlists"

        /** Past the notice's own time ([Hud.ACTION_MS]): its slide in and out. */
        const val UNDO_MARGIN_MS = 1_500L
        /** The page is still there but the notice hasn't answered (TalkBack): looked at again this often. */
        const val UNDO_RECHECK_MS = 2_000L
        /** No answer at all by then: the delete goes ahead. */
        const val UNDO_MAX_MS = 120_000L
    }
}

/**
 * Playlists waiting out their Undo (P49), for the whole process: a Playlists page built again
 * meanwhile (a fold) still leaves them out until the real delete. Nothing is stored, so a process
 * that dies inside the window simply keeps the playlist.
 */
internal object PlaylistDeletes {
    private val _pending = kotlinx.coroutines.flow.MutableStateFlow<Set<Long>>(emptySet())

    /** The ids waiting to be deleted; the page's list leaves them out ([PlaylistUndo.shown]). */
    val pending: kotlinx.coroutines.flow.StateFlow<Set<Long>> = _pending

    private val answers = java.util.concurrent.ConcurrentHashMap<Long, kotlinx.coroutines.CompletableDeferred<Boolean>>()

    /** [id] starts waiting; its answer (true = Undo). Null: it is already waiting. */
    fun begin(id: Long): kotlinx.coroutines.CompletableDeferred<Boolean>? {
        val answer = kotlinx.coroutines.CompletableDeferred<Boolean>()
        if (answers.putIfAbsent(id, answer) != null) return null
        _pending.update { it + id }
        return answer
    }

    /** [id] is done waiting (undone, or deleted for real). */
    fun end(id: Long) {
        answers.remove(id)
        _pending.update { it - id }
    }
}

/** The pending-delete rules, pure (PlaylistUndoTest). */
internal object PlaylistUndo {

    /** What the Playlists page lists: the IPTV playlists, minus those waiting out their Undo. */
    fun shown(all: List<PlaylistEntity>, pending: Set<Long>): List<PlaylistEntity> =
        all.filter { !it.isStremio && it.id !in pending }

    /**
     * The row under "In use": the active playlist, or (while that one waits to be deleted) the one
     * that will take over, so the page already reads as it will after. Null: none of the listed
     * ones (a Stremio profile is in use, or nothing would be left).
     */
    fun inUse(all: List<PlaylistEntity>, activeId: Long?, pending: Set<Long>): Long? {
        val id = activeId ?: return null
        if (id in pending) return nextActive(all, id, pending)
        return id.takeIf { shown(all, pending).any { it.id == id } }
    }

    /**
     * What becomes active when [deleting] (the one in use) really goes: the first other IPTV
     * playlist, in the table's order, that isn't waiting to go itself. Null: there is none, and the
     * active setting is left alone (never -1, PlaylistDialogs.commitDelete).
     */
    fun nextActive(all: List<PlaylistEntity>, deleting: Long, pending: Set<Long>): Long? =
        all.firstOrNull { !it.isStremio && it.id != deleting && it.id !in pending }?.id

    /** The row's icon: an Xtream login, an M3U file on the phone, or an M3U link. */
    fun iconFor(p: PlaylistEntity): androidx.compose.ui.graphics.vector.ImageVector = when {
        p.isXtream -> Icons.Rounded.AccountCircle
        // On the phone (content:// or file://, or a path): RefreshScheduler.isLocal's rule.
        p.isLocalFile || p.source.startsWith("/") -> Icons.Rounded.FolderOpen
        else -> Icons.Rounded.Link
    }
}
