package com.fahadali.lumora.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * What's been watched to the end (movies and episodes, by their play URL / Stremio key). Resume
 * points are deleted when something finishes, so this is the only record of "watched": it drives
 * the ticks on episodes, seasons, posters and the movie page. Set automatically when playback
 * reaches the end, or by hand (long-press an episode, the Watched action on a movie).
 *
 * One per profile ([WatchedStores.forProfile]): a Stremio title has the same key in every profile,
 * and each profile is a different person, so one person's ticks showed for everyone. Each profile
 * keeps its Stremio ticks in `watched_<profileId>`; IPTV urls belong to one provider's playlist and
 * stay in the shared `watched` file, shown by every store.
 */
class WatchedStore internal constructor(private val owner: WatchedStores, private val profileId: Long) {
    private val _keys = MutableStateFlow(owner.keysOf(profileId))

    /** Everything this profile has watched: its own Stremio titles and the shared IPTV urls. */
    val keys: StateFlow<Set<String>> = _keys

    fun isWatched(url: String) = url in _keys.value

    fun set(url: String, watched: Boolean) = setAll(listOf(url), watched)

    fun setAll(urls: Collection<String>, watched: Boolean) = owner.setAll(profileId, urls, watched)

    internal fun refresh() {
        _keys.value = owner.keysOf(profileId)
    }
}

/** Every profile's [WatchedStore], and the files behind them ([prefsFor]: a prefs file by name). */
class WatchedStores(private val prefsFor: (String) -> SharedPreferences) {
    constructor(context: Context) : this({ name -> context.getSharedPreferences(name, Context.MODE_PRIVATE) })

    private val shared = prefsFor("watched")

    /** IPTV urls, and until [adoptLegacy] has run once, the Stremio ticks from before profiles. */
    @Volatile private var common: Set<String> = shared.getStringSet(KEY, emptySet()).orEmpty().toSet()
    private val own = ConcurrentHashMap<Long, Set<String>>()
    private val stores = ConcurrentHashMap<Long, WatchedStore>()
    private val _version = MutableStateFlow(0)

    /** Moves on every change, in any profile (screens showing cards from more than one). */
    val version: StateFlow<Int> = _version

    fun forProfile(profileId: Long): WatchedStore = stores.getOrPut(profileId) { WatchedStore(this, profileId) }

    internal fun keysOf(profileId: Long): Set<String> = common + ownOf(profileId)

    private fun ownOf(id: Long): Set<String> =
        own.getOrPut(id) { prefsOf(id).getStringSet(KEY, emptySet()).orEmpty().toSet() }

    private fun prefsOf(id: Long) = prefsFor("watched_$id")

    @Synchronized
    internal fun setAll(profileId: Long, urls: Collection<String>, watched: Boolean) {
        val (stremio, iptv) = urls.partition(::isStremio)
        var changed = false
        if (stremio.isNotEmpty()) {
            val before = ownOf(profileId)
            val next = if (watched) before + stremio else before - stremio.toSet()
            if (next != before) {
                own[profileId] = next
                prefsOf(profileId).edit().putStringSet(KEY, next).apply()
                changed = true
            }
        }
        // Unticking one of the shared ticks from before profiles (only until adoptLegacy has run).
        val dropped = if (!watched) stremio.filter { it in common } else emptyList()
        if (iptv.isNotEmpty() || dropped.isNotEmpty()) {
            val next = if (watched) common + iptv else common - (iptv + dropped).toSet()
            if (next != common) {
                common = next
                shared.edit().putStringSet(KEY, next).apply()
                changed = true
            }
        }
        if (changed) {
            stores.values.forEach { it.refresh() }
            _version.value++
        }
    }

    /**
     * Once: the Stremio ticks from before each profile had its own go to every Stremio profile that
     * exists now (nobody loses one), and the shared file is left to IPTV urls. A profile made later
     * starts with none of them.
     */
    @Synchronized
    fun adoptLegacy(stremioProfiles: List<Long>) {
        if (shared.getBoolean(KEY_ADOPTED, false)) return
        val legacy = common.filter(::isStremio).toSet()
        if (legacy.isNotEmpty()) {
            for (id in stremioProfiles) {
                val next = ownOf(id) + legacy
                own[id] = next
                prefsOf(id).edit().putStringSet(KEY, next).apply()
            }
        }
        common = common - legacy
        shared.edit().putStringSet(KEY, common).putBoolean(KEY_ADOPTED, true).apply()
        stores.values.forEach { it.refresh() }
        _version.value++
    }

    private fun isStremio(url: String) = url.startsWith("stremio:")

    private companion object {
        const val KEY = "keys"
        const val KEY_ADOPTED = "profiles_adopted"
    }
}
