package com.fahadali.lumora.data

import android.content.SharedPreferences
import androidx.core.content.edit
import com.fahadali.lumora.data.db.Kind

/**
 * What of an IPTV playlist is loaded: live channels, films, series. Somebody who only watches TV spares the download and the
 * room of a hundred thousand films (the owner, 2026-12-26). Everything, until something is switched off; never nothing.
 */
class ListParts(private val prefs: SharedPreferences) {
    private fun key(playlistId: Long) = "iptv_left_out_$playlistId"

    fun leftOut(playlistId: Long): Set<String> = prefs.getStringSet(key(playlistId), emptySet()).orEmpty()

    fun loads(playlistId: Long, kind: String): Boolean = kind !in leftOut(playlistId)

    /** False: it was the last one that is loaded. */
    fun set(playlistId: Long, kind: String, load: Boolean): Boolean {
        val now = if (load) leftOut(playlistId) - kind else leftOut(playlistId) + kind
        if (now.containsAll(Kind.ALL)) return false
        prefs.edit { putStringSet(key(playlistId), now) }
        return true
    }
}
