package com.fahadali.lumora.data.trakt

import android.content.SharedPreferences
import androidx.core.content.edit
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.stremio.Stremio
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/**
 * Trakt / Simkl per Stremio profile: the tokens (in the `secrets` file, out of backups), the
 * account name, and the two switches (Settings › Sources › Accounts): mark what's finished, and
 * import what the account has watched into the profile's ticks.
 */
class TrackerSync(private val app: LumoraApp) {

    val trakt = TraktClient(app.http)
    val simkl = SimklClient(app.http)
    val all: List<Tracker> get() = listOf(trakt, simkl)

    private val secrets: SharedPreferences get() = app.secrets
    private val prefs: SharedPreferences get() = app.settings.prefs

    private val _version = MutableStateFlow(0)
    /** Moves when an account is linked or signed out (the rows refresh). */
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun tokenKey(t: Tracker, profile: Long) = "${t.id}_token_$profile"
    private fun userKey(t: Tracker, profile: Long) = "${t.id}_user_$profile"
    fun markKey(t: Tracker) = "${t.id}_mark_watched"
    fun importKey(t: Tracker) = "${t.id}_import_history"

    fun tokens(t: Tracker, profile: Long): Tokens? = secrets.getString(tokenKey(t, profile), null)?.let { s ->
        runCatching {
            val o = JsonParser.parseString(s).asJsonObject
            Tokens(o.get("a").asString, o.get("r")?.takeIf { !it.isJsonNull }?.asString, o.get("e")?.takeIf { !it.isJsonNull }?.asLong)
        }.getOrNull()
    }

    fun userName(t: Tracker, profile: Long): String? = secrets.getString(userKey(t, profile), null)

    fun isLinked(t: Tracker, profile: Long) = tokens(t, profile) != null

    fun save(t: Tracker, profile: Long, tokens: Tokens, user: String?) {
        secrets.edit {
            putString(tokenKey(t, profile), JsonObject().apply {
                addProperty("a", tokens.access); addProperty("r", tokens.refresh); addProperty("e", tokens.expiresAtMs)
            }.toString())
            if (user != null) putString(userKey(t, profile), user) else remove(userKey(t, profile))
        }
        _version.value++
    }

    fun signOut(t: Tracker, profile: Long) {
        secrets.edit { remove(tokenKey(t, profile)); remove(userKey(t, profile)) }
        _version.value++
    }

    /** Valid tokens (refreshed when they're about to run out). */
    private suspend fun fresh(t: Tracker, profile: Long): Tokens? {
        val tk = tokens(t, profile) ?: return null
        val soon = tk.expiresAtMs?.let { it - System.currentTimeMillis() < REFRESH_BEFORE_MS } == true
        if (!soon) return tk
        val next = runCatching { t.refresh(tk) }.getOrNull() ?: return tk
        save(t, profile, next, userName(t, profile))
        return next
    }

    /** The title [url] (a Stremio key) was watched to the end in [profile]: tell the linked accounts. */
    fun finished(profile: Long, url: String) {
        val w = watchedOf(url) ?: return
        val key = "$profile|$url"
        if (!sent.add(key)) return
        app.appScope.launch {
            for (t in all) {
                if (!t.configured || !prefs.getBoolean(markKey(t), true)) continue
                val tk = fresh(t, profile) ?: continue
                runCatching { t.markWatched(tk, listOf(w)) }.onFailure { sent.remove(key) }
            }
        }
    }

    private val rating = kotlinx.coroutines.sync.Mutex()

    /** What was said of the title [key] when it ended, told to the linked accounts, in the order it was said; null: taken back. */
    fun rated(profile: Long, key: String, said: com.fahadali.lumora.data.taste.Rating?) {
        val (imdb, film) = ratedOf(key) ?: return
        app.appScope.launch {
            rating.withLock {
                for (t in all) {
                    if (!t.configured || !prefs.getBoolean(markKey(t), true)) continue
                    val tk = fresh(t, profile) ?: continue
                    runCatching { t.rate(tk, imdb, film, said?.let(::outOfTen)) }
                }
            }
        }
    }

    /** Once per run per title: a finish saved twice (credits, then the end) is one mark. */
    private val sent = java.util.Collections.synchronizedSet(HashSet<String>())

    /** What [t]'s account has watched, as ticks in [profile] (when the import switch is on). Returns how many. */
    suspend fun importHistory(t: Tracker, profile: Long): Int {
        if (!prefs.getBoolean(importKey(t), true)) return 0
        val tk = fresh(t, profile) ?: return 0
        val keys = runCatching { t.history(tk) }.getOrNull().orEmpty().map { w ->
            if (w.season == null) Stremio.key(Stremio.TYPE_MOVIE, w.imdb) else Stremio.key(Stremio.TYPE_SERIES, "${w.imdb}:${w.season}:${w.episode}")
        }
        if (keys.isNotEmpty()) app.watchedFor(profile).setAll(keys, true)
        return keys.size
    }

    companion object {
        private const val REFRESH_BEFORE_MS = 24 * 60 * 60 * 1000L

        /** The three answers as both services count: out of ten. */
        fun outOfTen(r: com.fahadali.lumora.data.taste.Rating): Int = when (r) {
            com.fahadali.lumora.data.taste.Rating.LOVED -> 9
            com.fahadali.lumora.data.taste.Rating.FINE -> 7
            com.fahadali.lumora.data.taste.Rating.NOT_FOR_ME -> 3
        }

        /** A film's or a show's IMDb id from its key, and whether it is a film; null: it has none. */
        fun ratedOf(key: String): Pair<String, Boolean>? {
            val (type, id) = Stremio.parseKey(key) ?: return null
            val imdb = id.substringBefore(':').takeIf { it.startsWith("tt") } ?: return null
            return when (type) {
                Stremio.TYPE_MOVIE -> imdb to true
                Stremio.TYPE_SERIES -> imdb to false
                else -> null
            }
        }

        /** A film / episode by IMDb id from its Stremio key ("stremio:movie:tt…", "stremio:series:tt…:1:3"). */
        fun watchedOf(url: String): Watched? {
            val (type, id) = Stremio.parseKey(url) ?: return null
            val parts = id.split(':')
            val imdb = parts.firstOrNull()?.takeIf { it.startsWith("tt") } ?: return null
            return when (type) {
                Stremio.TYPE_MOVIE -> Watched(imdb)
                Stremio.TYPE_SERIES -> {
                    val s = parts.getOrNull(1)?.toIntOrNull() ?: return null
                    val e = parts.getOrNull(2)?.toIntOrNull() ?: return null
                    Watched(imdb, s, e)
                }
                else -> null
            }
        }
    }
}
