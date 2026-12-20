package com.fahadali.lumora.data

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import java.security.MessageDigest

/** Parental PIN, stored only as a salted SHA-256 hash. */
class ParentalPin(context: Context) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)

    val isSet: Boolean get() = prefs.getString(KEY, null) != null

    fun set(pin: String) = prefs.edit { putString(KEY, hash(pin)) }

    fun clear() = prefs.edit { remove(KEY) }

    fun check(pin: String): Boolean = prefs.getString(KEY, null)?.let { it == hash(pin) } ?: true

    private fun hash(pin: String): String =
        MessageDigest.getInstance("SHA-256").digest("lumora:$pin".toByteArray())
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val KEY = "parental_pin_hash"
    }
}
