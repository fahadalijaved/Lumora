package com.fahadali.lumora.data

import android.content.SharedPreferences
import androidx.core.content.edit

/** Channels their owner gave another name, by address: a refresh brings the provider's name, and this one goes over it. */
class ChannelNames(private val prefs: SharedPreferences) {
    private fun key(playlistId: Long) = "channel_names_$playlistId"

    fun of(playlistId: Long): Map<String, String> =
        prefs.getStringSet(key(playlistId), emptySet()).orEmpty().associate { it.substringBefore(SEP) to it.substringAfter(SEP) }

    /** Blank: the provider's name again, from the next refresh on. */
    fun set(playlistId: Long, url: String, name: String) {
        val now = of(playlistId) - url + if (name.isBlank()) emptyMap() else mapOf(url to name.trim())
        prefs.edit { putStringSet(key(playlistId), now.map { (u, n) -> u + SEP + n }.toSet()) }
    }

    private companion object {
        const val SEP = "\u001F"
    }
}
