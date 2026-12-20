package com.fahadali.lumora.ui.search

import android.content.SharedPreferences

/**
 * The last few searches, shown while the search field is empty: tap one to search it again, × to
 * drop one, Clear for all. Kept per source (IPTV and Stremio separately), [MAX] each. The phone's
 * Search draws them as M3 list items (SearchScreen's idle column); the TV app draws its own.
 */
class RecentSearches(private val prefs: SharedPreferences) {

    private fun key(stremio: Boolean) = if (stremio) "recent_searches_stremio" else "recent_searches_iptv"

    fun list(stremio: Boolean): List<String> =
        prefs.getString(key(stremio), null).orEmpty().split('\n').filter { it.isNotBlank() }

    fun add(stremio: Boolean, query: String) {
        val q = query.trim()
        if (q.length < 2) return
        val next = (listOf(q) + list(stremio).filterNot { it.equals(q, ignoreCase = true) }).take(MAX)
        prefs.edit().putString(key(stremio), next.joinToString("\n")).apply()
    }

    fun remove(stremio: Boolean, query: String) =
        prefs.edit().putString(key(stremio), list(stremio).filterNot { it == query }.joinToString("\n")).apply()

    fun clear(stremio: Boolean) = prefs.edit().remove(key(stremio)).apply()

    companion object {
        private const val MAX = 8
    }
}
