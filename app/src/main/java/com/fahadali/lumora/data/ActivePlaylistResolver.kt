package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.PlaylistEntity

/**
 * Which playlist row the app should show, given the one stored as active.
 *
 * A fallback has to stay in the SAME source the user was in. The old rule was simply
 * "the stored row, else the first one", so deleting the Stremio profile you were watching dropped
 * you into whichever IPTV playlist happened to be oldest (and the other way round).
 *
 * Pure on purpose: it is the one piece of this that is worth a test.
 */
object ActivePlaylistResolver {

    /**
     * [storedId] is `settings.activePlaylistId`; [lastProfileId] and [lastIptvId] are the last row
     * the user chose in each source. [wasStremio] says which source the stored id belonged to.
     * Null only when there are no playlists at all.
     */
    fun resolve(
        list: List<PlaylistEntity>,
        storedId: Long,
        lastProfileId: Long,
        lastIptvId: Long,
        wasStremio: Boolean,
    ): PlaylistEntity? {
        if (list.isEmpty()) return null
        // Still there: nothing to decide.
        list.firstOrNull { it.id == storedId }?.let { return it }
        return if (wasStremio) {
            list.firstOrNull { it.isStremio && it.id == lastProfileId }
                ?: list.firstOrNull { it.isStremio }
                // No profiles left at all: better an IPTV playlist than nothing.
                ?: list.firstOrNull()
        } else {
            list.firstOrNull { !it.isStremio && it.id == lastIptvId }
                ?: list.firstOrNull { !it.isStremio }
                ?: list.firstOrNull()
        }
    }
}
