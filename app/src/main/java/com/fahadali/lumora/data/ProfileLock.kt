package com.fahadali.lumora.data

import android.content.SharedPreferences
import androidx.core.content.edit
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * A Stremio profile locked with a PIN (a parent's account away from the kids). Kept as a salted
 * SHA-256 hash under `stremio_profile_pin_<id>`, so deleting the profile wipes it with the rest
 * (StremioProfiles.forget); the salt is random per install. A short PIN is a lock for little
 * hands, not security: the settings text says so.
 */
class ProfileLock(private val prefs: SharedPreferences) {

    private fun key(profileId: Long) = "stremio_profile_pin_$profileId"

    private val salt: String
        get() = prefs.getString(KEY_SALT, null) ?: ByteArray(16).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
            .also { prefs.edit(commit = true) { putString(KEY_SALT, it) } }

    fun isLocked(profileId: Long): Boolean = prefs.getString(key(profileId), null) != null

    fun set(profileId: Long, pin: String) = prefs.edit { putString(key(profileId), hash(pin)) }

    /** The lock as another device can keep it (its salt with it; never the PIN), or null: not locked. */
    fun carried(profileId: Long): String? = prefs.getString(key(profileId), null)?.let { if (SEP in it) it else "$salt$SEP$it" }

    /** A lock that came from another device ([carried] there): the same PIN opens it. */
    fun carry(profileId: Long, lock: String) = prefs.edit(commit = true) { putString(key(profileId), lock) }

    fun clear(profileId: Long) = prefs.edit { remove(key(profileId)) }

    /** Right PIN (or no lock at all). */
    fun check(profileId: Long, pin: String): Boolean = prefs.getString(key(profileId), null)?.let {
        // One of another device has that device's salt in front.
        if (SEP in it) it.substringAfter(SEP) == hash(pin, it.substringBefore(SEP)) else it == hash(pin)
    } ?: true

    private fun hash(pin: String, salt: String = this.salt): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val KEY_SALT = "profile_pin_salt"
        const val SEP = ":"
    }
}
