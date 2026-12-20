package com.fahadali.lumora.player

import android.content.SharedPreferences
import androidx.core.content.edit
import com.fahadali.lumora.data.db.ChannelEntity

/**
 * Live TV that freezes moves on by itself: to the backup channel the user set for it (a channel's
 * long-press › Backup channel), else to another feed of the same channel (one that carries the same
 * tvg-id: providers list a channel several times, HD / FHD / backup), else the next feed of the
 * event being watched (Events now).
 */
class LiveRescue(private val prefs: SharedPreferences) {

    private fun key(playlistId: Long, url: String) = "live_backup_${playlistId}_$url"

    fun backup(playlistId: Long, url: String): String? = prefs.getString(key(playlistId, url), null)

    fun setBackup(playlistId: Long, url: String, backupUrl: String?) = prefs.edit {
        if (backupUrl == null) remove(key(playlistId, url)) else putString(key(playlistId, url), backupUrl)
    }

    /** The feeds to try after [current], best first: its backup, then the same channel's other feeds. */
    fun feedsFor(current: ChannelEntity, channels: List<ChannelEntity>, backup: ChannelEntity?): List<ChannelEntity> {
        val out = ArrayList<ChannelEntity>()
        backup?.takeIf { it.url != current.url }?.let(out::add)
        current.tvgId?.takeIf { it.isNotBlank() }?.let { id ->
            channels.filter { it.url != current.url && it.tvgId == id && out.none { o -> o.url == it.url } }.forEach(out::add)
        }
        return out
    }
}
