package com.fahadali.lumora.ui.main

import android.view.View
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.ui.playlists.PlaylistDialogs
import kotlinx.coroutines.flow.StateFlow

/**
 * What the playlist / settings pages need from the screen hosting them: the main screen, or a
 * Settings page ([com.fahadali.lumora.ui.settings.SettingsActivity]).
 */
interface PlaylistHost {
    val playlists: StateFlow<List<PlaylistEntity>>
    val activePlaylist: StateFlow<PlaylistEntity?>
    val refreshing: StateFlow<Set<Long>>
    val dialogs: PlaylistDialogs

    /** The playlist table has answered at least once. */
    val listsReady: Boolean

    /**
     * The playlists, or null until the table has answered. [playlists] starts as an empty list, and
     * a StateFlow never re-emits an equal value, so a page deciding "none yet" from it flashed
     * "No playlists yet" before every real list. Default null = the host doesn't offer it.
     */
    val playlistsOrNull: StateFlow<List<PlaylistEntity>?>? get() = null

    /** The floating tab bar lists keep clear of; null where there is none (Settings). */
    val floatingBar: View?

    /** The big collapsing header has scrolled away (kept across a theme change). */
    fun isHeaderCollapsed(): Boolean

    /** Back to Home (e.g. after picking another playlist). */
    fun goHome()

    /**
     * A hero page (Home / Movies / Series) says where its art ends on screen: window y in px (the
     * hero's bottom; with no hero, the top of its first row). Only the shown section's calls count.
     * The main screen turns it into the solid top band once the art has passed under the chips
     * (docs/DESIGN_CINEMATIC.md 4.11 and 15); other hosts ignore it.
     */
    fun onArtBottom(page: androidx.fragment.app.Fragment, artBottomPx: Int) = Unit

    /**
     * Settings' profile card: open "Who's watching?" (Stremio) or the IPTV playlist sheet. False
     * where the host can't.
     */
    fun openProfiles(): Boolean = false
}
