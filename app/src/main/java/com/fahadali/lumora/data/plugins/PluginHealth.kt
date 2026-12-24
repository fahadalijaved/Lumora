package com.fahadali.lumora.data.plugins

import android.content.SharedPreferences
import java.util.concurrent.ConcurrentHashMap

/**
 * How each plugin has been doing on this phone, so a dead one stops holding up the good ones (2026-12-24, the owner:
 * plugins "feel weak and wonky"): it is asked last and given less time, and one good answer brings it back. Kept in a
 * small file of its own; never sent anywhere.
 */
class PluginHealth(private val prefs: SharedPreferences?) {
    private val fails = ConcurrentHashMap<String, Int>()

    /** Failures in a row. */
    fun failsOf(key: String): Int = fails.getOrPut(key) { prefs?.getInt(key, 0) ?: 0 }

    /** [key] ran: it answered (also with nothing), or it failed. */
    fun note(key: String, failed: Boolean) {
        val before = failsOf(key)
        val now = if (failed) (before + 1).coerceAtMost(MOST) else 0
        if (now == before) return
        fails[key] = now
        prefs?.edit()?.putInt(key, now)?.apply()
    }

    /** [list] with the ones that keep failing at its end; the rest stay in the user's order. */
    fun <T> ordered(list: List<T>, key: (T) -> String): List<T> = list.sortedBy { if (failsOf(key(it)) >= SHAKY) 1 else 0 }

    /** How long [key] may take now. */
    fun timeoutMs(key: String): Long = when (failsOf(key)) {
        in 0 until SHAKY -> PluginRuntime.TIMEOUT_MS
        in SHAKY until DEAD -> 15_000L
        else -> 8_000L
    }

    companion object {
        const val SHAKY = 3
        const val DEAD = 6
        private const val MOST = 20
    }
}
