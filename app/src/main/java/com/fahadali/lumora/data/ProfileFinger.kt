package com.fahadali.lumora.data

import android.content.SharedPreferences
import androidx.core.content.edit
import java.security.MessageDigest

/**
 * Profiles this phone's fingerprint opens instead of their PIN (the owner, 2026-12-27), here and on a paired TV. Only after the
 * PIN was typed on this phone and the user wanted it, and only for that very lock: a new PIN has to be typed once again. In
 * [secrets], which no backup takes: another phone has other fingers.
 */
class ProfileFinger(private val secrets: SharedPreferences, private val lock: ProfileLock) {
    private fun key(profileId: Long) = "profile_finger_$profileId"

    private fun of(profileId: Long): String? = lock.carried(profileId)?.let { l ->
        MessageDigest.getInstance("SHA-256").digest("finger:$l".toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun opens(profileId: Long): Boolean = of(profileId)?.let { it == secrets.getString(key(profileId), null) } == true

    fun set(profileId: Long, on: Boolean) = secrets.edit { if (on) putString(key(profileId), of(profileId)) else remove(key(profileId)) }
}
