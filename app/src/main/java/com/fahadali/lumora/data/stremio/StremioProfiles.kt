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

    /**
     * [avatar]: the sign on it (ProfileSigns), or its first letter ([initial], what a profile has until one is chosen);
     * [color]: its light (any RGB); [photo]: a picture of its own, over both; [shape]: what it is cut to (ProfileShapes).
     */
    data class Look(val avatar: Int, val color: Int, val photo: String? = null, val initial: String? = null, val shape: Int = 0)

    /** [name]: whose it is, for the letter. */
    fun look(id: Long, name: String?): Look = Look(
        prefs.getInt("stremio_profile_avatar_$id", com.fahadali.lumora.ui.main.ProfileSigns.INITIAL),
        prefs.getInt("stremio_profile_rgb_$id", PALETTE[(id % PALETTE.size).toInt()]),
        prefs.getString("stremio_profile_photo_$id", null)?.takeIf { java.io.File(it).exists() },
        com.fahadali.lumora.ui.main.ProfileSigns.initial(name),
        // Everybody starts with a shape of their own.
        prefs.getInt("stremio_profile_shape_$id", (id % com.fahadali.lumora.ui.main.ProfileShapes.COUNT).toInt().coerceAtLeast(0)),
    )

    fun setLook(id: Long, look: Look) = prefs.edit {
        putInt("stremio_profile_avatar_$id", look.avatar)
        putInt("stremio_profile_rgb_$id", look.color)
        putInt("stremio_profile_shape_$id", look.shape)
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
         * profiles 0 and 1 (`look` picks by id), so they are Lumora-warm tones (ember, deep
         * teal), never One UI blue / indigo. Shared with the TV app's profile tiles. Each is the middle of a light
         * (AvatarDrawable makes the deep and the glows of it).
         */
        val PALETTE = listOf(
            0xFFE8734A, 0xFF17B7A6, 0xFF9A6BFF, 0xFFE5486B, 0xFFF2A93B, 0xFF5B7CFF, 0xFFD957B8, 0xFF3DBB6B,
            0xFF2FA8E8, 0xFF9BBF3A, 0xFFD9C7A5, 0xFF8A97A8,
        ).map { it.toInt() }
    }
}
