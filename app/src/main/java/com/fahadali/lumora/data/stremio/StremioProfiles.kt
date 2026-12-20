package com.fahadali.lumora.data.stremio

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Stremio profiles (Netflix / Nuvio style). Each profile is its own Stremio-source playlist row, so
 * catalogs, favourites and Continue watching are naturally separate; its Stremio sign-in, addons and
 * remembered sources live in its own [StremioRepository]. Here: just how each profile looks.
 */
class StremioProfiles(
    private val prefs: SharedPreferences,
    /** The files the big per-profile values moved to (StremioStores): a deleted profile's go too. */
    private val stores: List<SharedPreferences> = emptyList(),
) {

    /** [avatar] = character (see AvatarDrawable), [color] = tile colour (any RGB), [photo] = own picture file. */
    data class Look(val avatar: Int, val color: Int, val photo: String? = null) {
        val gradient: IntArray get() = intArrayOf(color, com.fahadali.lumora.ui.main.AvatarDrawable.shade(color))
    }

    fun look(id: Long): Look = Look(
        prefs.getInt("stremio_profile_avatar_$id", (id % com.fahadali.lumora.ui.main.AvatarDrawable.COUNT).toInt()),
        prefs.getInt("stremio_profile_rgb_$id", PALETTE[(id % PALETTE.size).toInt()]),
        prefs.getString("stremio_profile_photo_$id", null)?.takeIf { java.io.File(it).exists() },
    )

    fun setLook(id: Long, look: Look) = prefs.edit {
        putInt("stremio_profile_avatar_$id", look.avatar)
        putInt("stremio_profile_rgb_$id", look.color)
        if (look.photo != null) putString("stremio_profile_photo_$id", look.photo) else remove("stremio_profile_photo_$id")
    }

    fun forget(id: Long) {
        // The picture itself, not only the pref pointing at it: it stayed in filesDir forever, and
        // a new profile that happened to reuse the id showed the old person's photo.
        prefs.getString("stremio_profile_photo_$id", null)?.let { runCatching { java.io.File(it).delete() } }
        prefs.edit {
            prefs.all.keys.filter { it.endsWith("_$id") && it.startsWith("stremio_") }.forEach { remove(it) }
        }
        StremioStores.forget(stores, id)
    }

    /** The Stremio profile used last (what the player / details talk to). */
    var lastProfile: Long
        get() = prefs.getLong("stremio_last_profile", -1)
        // Only a change, and without waiting for the disk (every tab switch wrote it, synchronously).
        set(value) { if (value != lastProfile) prefs.edit { putLong("stremio_last_profile", value) } }

    companion object {
        /**
         * Ready-made tile colours (any RGB can be picked too). The first ones are the defaults of
         * profiles 0 and 1 (`look` picks by id), so they are Lumora-warm tones (terracotta, deep
         * teal), never One UI blue / indigo. Shared with the TV app's profile tiles.
         */
        val PALETTE = listOf(
            0xFFE07A5F, 0xFF2A9D8F, 0xFFA55EEA, 0xFFF368E0, 0xFFFF6B81, 0xFFEE5253, 0xFFFF9F43, 0xFFFECA57,
            0xFF1DD1A1, 0xFF10AC84, 0xFF48DBFB, 0xFF0ABDE3, 0xFF576574, 0xFF222F3E,
        ).map { it.toInt() }
    }
}
