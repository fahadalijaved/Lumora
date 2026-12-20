package com.fahadali.lumora.ui.common

import android.util.Log
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.stremio.People
import com.fahadali.lumora.data.stremio.Stremio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Films' release years for the Continue cards' line ("Movie · 2026"), Home's and Library's alike.
 * A Stremio film's resume title is its meta name, with no "(2024)" in it, so the year is read from
 * the profile's saved meta (memory or disk, never the network; no new fetch), asked once per
 * title. Answers arrive through [years] (the page rebinds the line in place). Only real answers
 * are kept: a cancelled read is asked again next time, a failed one isn't kept as an answer.
 */
class FilmYears {
    private val known = MutableStateFlow<Map<String, String>>(emptyMap())
    private val asked = HashSet<String>()

    /** The years found so far, by url. */
    val years: StateFlow<Map<String, String>> get() = known

    /**
     * Reads [url]'s year from profile [profileId]'s saved meta, when it is a Stremio film not
     * asked about yet. Main thread only.
     */
    fun ask(scope: CoroutineScope, app: LumoraApp, profileId: Long, url: String) {
        val (type, id) = Stremio.parseKey(url) ?: return
        if (type != Stremio.TYPE_MOVIE || url in known.value || !asked.add(url)) return
        scope.launch {
            val year = try {
                app.stremioFor(profileId).savedMeta(type, id)?.let { People.yearOf(it.preview.releaseInfo) }
            } catch (e: CancellationException) {
                asked.remove(url)
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "saved meta for the card's year", e)
                null
            }
            if (year != null) known.value = known.value + (url to year.toString())
        }
    }

    private companion object {
        const val TAG = "FilmYears"
    }
}
