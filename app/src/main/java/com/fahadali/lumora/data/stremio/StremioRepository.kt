package com.fahadali.lumora.data.stremio

import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

/**
 * Installed Stremio addons and everything asked of them: catalogs for Home, meta for the
 * details page, streams (gathered from every stream addon in parallel, like Stremio / Nuvio),
 * subtitles and search. Addons are kept in prefs with their manifests, in the user's order.
 */
class StremioRepository(
    http: OkHttpClient,
    private val prefs: SharedPreferences,
    private val scope: kotlinx.coroutines.CoroutineScope,
    /** The Stremio profile (its playlist row id) this instance belongs to: everything is kept per profile. */
    val profileId: Long,
    /** Where metas are kept between runs (null: memory only, e.g. unit tests). */
    private val metaDir: java.io.File? = null,
    /**
     * Where the Stremio sign-in key lives: a file of its own, left out of device backups
     * (res/xml/data_extraction_rules.xml). Null: [prefs] (unit tests).
     */
    secrets: SharedPreferences? = null,
    /** On mobile data now (torrent rules, smaller files first: SourcePrefs). */
    private val metered: () -> Boolean = { false },
    /**
     * The app's ONE HTTP cache for catalog pages (LumoraApp.addonCache), shared by every profile:
     * two caches on one folder corrupt each other. Null: no cache (unit tests).
     */
    httpCache: okhttp3.Cache? = null,
    /**
     * Hears every meta this repository gets: fetched from an addon, or read back from disk (those
     * once per run). LumoraApp keeps their facts (B5). Keyed by the title asked for. Must not throw
     * (it is caught and logged) and must not block: it runs on the fetch's thread.
     */
    private val onMeta: ((Meta) -> Unit)? = null,
    /**
     * Where the addon lists live ([StremioStores.ADDONS_FILE]); defaults to [prefs] (unit tests).
     * Read with a fall-back to [prefs], where they were kept before (StremioStores).
     */
    private val addonPrefs: SharedPreferences = prefs,
    /** Where the sources remembered per title live ([StremioStores.STREAMS_FILE]); same rules. */
    private val streamPrefs: SharedPreferences = prefs,
    /** What someone is known for ([titlesWith]); null: only the addons are asked (unit tests). */
    private val filmography: Filmography? = null,
) {
    private val keys: SharedPreferences = secrets ?: prefs
    // Per-profile keys. The first profile adopts what was saved before profiles existed.
    private val KEY_ADDONS = "stremio_addons_$profileId"
    private val KEY_DEFAULTS_DONE = "stremio_defaults_done_$profileId"
    /** Every default addon really got in (or the list is the user's own by now): nothing is added by itself any more. */
    private val KEY_DEFAULTS_WHOLE = "stremio_defaults_whole_$profileId"
    private val KEY_MEMORY = "stremio_stream_memory_$profileId"
    private val KEY_AUTH = "stremio_auth_key_$profileId"
    /** Account entries we can't use ourselves but must push back untouched (Local Files). */
    private val KEY_HIDDEN = "stremio_addons_hidden_$profileId"
    /** Our addon list hasn't reached the account yet: a pull must not overwrite it. */
    private val KEY_DIRTY = "stremio_addons_dirty_$profileId"
    private val KEY_ACCOUNT_EMAIL = "stremio_account_email_$profileId"

    init {
        if (!prefs.getBoolean(LEGACY_MIGRATED, false)) {
            prefs.edit {
                for ((old, new) in listOf(
                    "stremio_addons" to KEY_ADDONS, "stremio_defaults_done" to KEY_DEFAULTS_DONE,
                    "stremio_stream_memory" to KEY_MEMORY, "stremio_auth_key" to KEY_AUTH, "stremio_account_email" to KEY_ACCOUNT_EMAIL,
                )) {
                    when (val v = prefs.all[old]) {
                        is String -> putString(new, v)
                        is Boolean -> putBoolean(new, v)
                    }
                    remove(old)
                }
                putBoolean(LEGACY_MIGRATED, true)
            }
        }
        // The sign-in key moves out of the backed-up settings into its own file (once).
        if (keys !== prefs) prefs.getString(KEY_AUTH, null)?.let { key ->
            keys.edit(commit = true) { putString(KEY_AUTH, key) }
            prefs.edit { remove(KEY_AUTH) }
        }
    }

    val client = StremioClient(http, httpCache)
    private val gson = Gson()

    private data class Stored(val url: String, val manifest: Manifest, val raw: String? = null, val flags: String? = null)

    private val _addons = MutableStateFlow(load())
    val addons: StateFlow<List<Addon>> = _addons.asStateFlow()

    init {
        // Parsed once, off the main thread: recall() is the default argument of autoPick, so the
        // player used to parse the whole memory on whatever thread asked for the next episode.
        scope.launch(Dispatchers.IO) { runCatching { memory() } }
    }

    /**
     * The saved addons. Addons saved before catalogs kept their extras' options (the genres, the
     * years of Cinemeta's "New") come back without them (Gson leaves CatalogDef.extraDefs null):
     * those are read again from the manifest exactly as the addon sent it, and saved, so this
     * happens once, not on every start.
     */
    private fun load(): List<Addon> = runCatching {
        val json = StremioStores.read(addonPrefs, prefs, KEY_ADDONS) ?: return emptyList()
        var upgraded = false
        val list = gson.fromJson<List<Stored>>(json, object : TypeToken<List<Stored>>() {}.type).orEmpty().map { s ->
            val reparsed = runCatching {
                val raw = s.raw
                if (raw != null && s.manifest.catalogs.any { it.extraDefs == null }) {
                    StremioClient.parseManifest(JsonParser.parseString(raw).asJsonObject)
                } else null
            }.getOrNull()
            if (reparsed != null) upgraded = true
            Addon(s.url, reparsed ?: s.manifest, s.raw, s.flags)
        }
        if (upgraded) store(list)
        list
    }.getOrDefault(emptyList())

    private fun store(list: List<Addon>) =
        StremioStores.write(addonPrefs, KEY_ADDONS, gson.toJson(list.map { Stored(it.manifestUrl, it.manifest, it.rawManifest, it.rawFlags) }))

    /** The push in flight, so [pullFromAccount] can wait for it instead of racing it. */
    @Volatile private var pushJob: Job? = null

    private fun hiddenRaw(): List<String> = runCatching {
        val json = StremioStores.read(addonPrefs, prefs, KEY_HIDDEN) ?: return emptyList()
        gson.fromJson<List<String>>(json, object : TypeToken<List<String>>() {}.type).orEmpty()
    }.getOrDefault(emptyList())

    /** Saves locally and, when signed in, to the Stremio account too (the account is the source of truth). */
    private fun save(list: List<Addon>, push: Boolean = true) {
        _addons.value = list
        store(list)
        val key = keys.getString(KEY_AUTH, null)
        if (push && key != null) {
            // Marked dirty until the account confirms: a pull landing first would hand us back the
            // list we just changed and silently undo the add or remove.
            prefs.edit { putBoolean(KEY_DIRTY, true) }
            pushJob = scope.launch {
                runCatching { client.setAccountAddons(key, list, hiddenRaw()) }
                    .onSuccess { prefs.edit { putBoolean(KEY_DIRTY, false) } }
                    .onFailure { android.util.Log.w("Lumora", "Stremio addon sync failed", it) }
            }
        }
    }

    /** Signed in: the account's addon list replaces the local one (startup / catalog reload). */
    suspend fun pullFromAccount() {
        val key = keys.getString(KEY_AUTH, null) ?: return
        // A push of ours may still be in the air; let it land first.
        runCatching { pushJob?.join() }
        if (prefs.getBoolean(KEY_DIRTY, false)) {
            // It never reached the account. Send our list again rather than lose the user's edit.
            save(_addons.value, push = true)
            return
        }
        val (remote, hidden) = runCatching { client.accountCollection(key) }.getOrNull() ?: return
        StremioStores.write(addonPrefs, KEY_HIDDEN, gson.toJson(hidden))
        save(remote, push = false)
    }

    /**
     * First run of Stremio mode: the official metadata + subtitles addons. Best effort, offline-safe: one that didn't
     * answer is asked again on the next refresh. "Done" used to be written as soon as ONE was in, so a single lost
     * request to Cinemeta left a new profile with subtitles and nothing to browse, for good (2026-12-22). A profile
     * that was left like that is put right once; an addon taken out by hand never comes back by itself ([remove]).
     *
     * Returns false when one of them couldn't be reached.
     */
    suspend fun ensureDefaults(): Boolean {
        if (keys.getString(KEY_AUTH, null) != null) {
            pullFromAccount()
            return true
        }
        if (prefs.getBoolean(KEY_DEFAULTS_WHOLE, false)) return true
        val untouched = prefs.getBoolean(KEY_DEFAULTS_DONE, false) && browsableCatalogsWithDefaults().isNotEmpty()
        val whole = untouched || Stremio.DEFAULT_ADDONS.map { url ->
            _addons.value.any { it.manifestUrl == url } || installPatiently(url)
        }.all { it }
        if (whole) defaultsSettled()
        return whole
    }

    /** [install], asked up to [DEFAULT_TRIES] times: a first run has nothing else to show. */
    private suspend fun installPatiently(url: String): Boolean {
        repeat(DEFAULT_TRIES) { n ->
            if (n > 0) kotlinx.coroutines.delay(DEFAULT_RETRY_MS * n)
            try {
                install(url)
                return true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Asked again, now or on the next refresh.
            }
        }
        return false
    }

    private fun defaultsSettled() = prefs.edit {
        putBoolean(KEY_DEFAULTS_DONE, true)
        putBoolean(KEY_DEFAULTS_WHOLE, true)
    }

    /** Installs (or updates) the addon at [input]; returns it. Throws with a readable message on failure. */
    suspend fun install(input: String): Addon {
        val url = Stremio.normalizeManifestUrl(input) ?: throw StremioException("Not an addon link")
        val addon = client.fetchAddon(url)
        val manifest = addon.manifest
        val list = _addons.value.toMutableList()
        val at = list.indexOfFirst { it.manifestUrl == url || it.manifest.id == manifest.id }
        if (at >= 0) list[at] = addon else list += addon
        save(list)
        return addon
    }

    /**
     * Removes an addon. Protected ones (Cinemeta and friends) belong to the Stremio account: taking
     * one out of our list would delete it from the user's real account on the next push.
     * Returns false when it was refused.
     */
    fun remove(addon: Addon): Boolean {
        if (addon.isProtected) return false
        if (addon.manifestUrl in Stremio.DEFAULT_ADDONS) defaultsSettled()
        save(_addons.value.filterNot { it.manifestUrl == addon.manifestUrl })
        return true
    }

    /** Puts back any of Stremio's own addons that are missing (after removing one by mistake). */
    suspend fun restoreDefaults() {
        val have = _addons.value.map { it.manifestUrl }.toSet()
        Stremio.DEFAULT_ADDONS.filterNot { it in have }.forEach { runCatching { install(it) } }
    }

    /** A removed addon back where it was (Undo). */
    fun reinsert(addon: Addon, index: Int) {
        val list = _addons.value.filterNot { it.manifestUrl == addon.manifestUrl }.toMutableList()
        list.add(index.coerceIn(0, list.size), addon)
        save(list)
    }

    /** The user's own order (dragged in Settings › Stremio addons), by manifest url; the rest after. */
    fun reorder(manifestUrls: List<String>) {
        val byUrl = _addons.value.associateBy { it.manifestUrl }
        val ordered = manifestUrls.mapNotNull { byUrl[it] }
        val next = ordered + _addons.value.filterNot { it.manifestUrl in manifestUrls }
        if (next != _addons.value) save(next)
    }

    fun move(addon: Addon, delta: Int) {
        val list = _addons.value.toMutableList()
        val i = list.indexOfFirst { it.manifestUrl == addon.manifestUrl }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        save(list)
    }

    // ── Stremio account ──

    /** Email of the signed-in Stremio account, or null. Only its session key is stored, never the password. */
    val accountEmail: String? get() = prefs.getString(KEY_ACCOUNT_EMAIL, null)?.takeIf { keys.getString(KEY_AUTH, null) != null }

    suspend fun signIn(email: String, password: String) {
        val (key, mail) = client.login(email, password)
        keys.edit { putString(KEY_AUTH, key) }
        prefs.edit { putString(KEY_ACCOUNT_EMAIL, mail) }
    }

    /** Signs in with a session key from Stremio's link flow (QR / code approved on another device). */
    suspend fun signInWithKey(authKey: String) {
        val mail = client.userEmail(authKey) ?: "Stremio"
        keys.edit { putString(KEY_AUTH, authKey) }
        prefs.edit { putString(KEY_ACCOUNT_EMAIL, mail) }
    }

    suspend fun linkCode() = client.linkCreate()
    suspend fun linkRead(code: String) = client.linkRead(code)

    /** The account's key, for a paired device of the same person (data/sync): with it the account's addons and Library are there too. */
    internal val accountKey: String? get() = keys.getString(KEY_AUTH, null)

    /** Signed in as on the paired device. */
    internal suspend fun adoptAccount(authKey: String, email: String) {
        keys.edit { putString(KEY_AUTH, authKey) }
        prefs.edit { putString(KEY_ACCOUNT_EMAIL, email) }
        defaultsSettled()
        pullFromAccount()
    }

    /** A profile that came from a paired device has the addons it had there, not the first-run ones on top. */
    internal fun settled() = defaultsSettled()

    fun signOut() {
        keys.edit { remove(KEY_AUTH) }
        prefs.edit { remove(KEY_ACCOUNT_EMAIL) }
    }

    /**
     * Brings the account's addons over, in Stremio's order (like NuvioSync): account addons first,
     * then any added here only. Returns how many came from the account.
     */
    suspend fun importFromAccount(): Int {
        val key = keys.getString(KEY_AUTH, null) ?: throw StremioException("Not signed in")
        val remote = client.accountAddons(key)
        val local = _addons.value.filter { l -> remote.none { it.manifestUrl == l.manifestUrl || it.manifest.id == l.manifest.id } }
        // First sign-in: addons added here before signing in go up to the account as well.
        save(remote + local, push = local.isNotEmpty())
        defaultsSettled()
        return remote.size
    }

    /**
     * A new profile set up from another one (P42): this profile's addon list becomes a copy of
     * [other]'s, in its order, and [other]'s pinned addons (SourcePrefs) become this profile's.
     * Never copied: [other]'s sign-in, its account email, the account entries it keeps hidden
     * (Local Files: they belong to ITS account and would be pushed into a stranger's), and the
     * sources it remembers per title. Nothing goes to an account (push = false), and the defaults
     * are marked done so Cinemeta isn't added again on top of the copy.
     *
     * Does nothing (0) for a profile that is signed in (its account's list wins at the next pull,
     * so a copy would only be undone), for [other] being this profile, or when [other] has no
     * addons (a copy would leave this profile with nothing). Returns how many addons it copied.
     */
    fun copyAddonsFrom(other: StremioRepository): Int {
        if (other === this || other.profileId == profileId) return 0
        if (keys.getString(KEY_AUTH, null) != null) return 0
        val list = other.addons.value.toList()
        if (list.isEmpty()) return 0
        save(list, push = false)
        defaultsSettled()
        SourcePrefs.setPins(prefs, profileId, SourcePrefs.pins(other.prefs, other.profileId))
        return list.size
    }

    // ── Library + watch progress, kept in the Stremio account ──

    /** One title in the account's library / continue-watching list. */
    data class LibraryEntry(
        val id: String,
        val type: String,
        val name: String,
        val poster: String?,
        /** In the user's Library (= Lumora favourite), not just watched. */
        val inLibrary: Boolean,
        /** Episode being watched ("tt…:1:2"), for series. */
        val videoId: String?,
        val offsetMs: Long,
        val durationMs: Long,
        val lastWatched: Long,
        /**
         * The account's own `removed` flag: a title taken out of the Library (a tombstone, kept by
         * Stremio for a year), or one only watched (then `temp` is set too and [inLibrary] is false).
         */
        val removed: Boolean = false,
        /** The account's `temp` flag: with [removed], a title only watched there, never in its Library. */
        val temp: Boolean = false,
        /** When the account's item last changed (`_mtime`: ANY change, progress too). */
        val mtimeMs: Long? = null,
        /** When the account's item was made (`_ctime`; missing on some items). */
        val ctimeMs: Long? = null,
    )

    /**
     * Every item of the account's library, removals included: a title removed from the Library on
     * another device has to reach My List here too. A removal has no progress, so the resume-point
     * pull skips it, and only [LibraryEntry.inLibrary] items become favourites.
     */
    suspend fun pullLibrary(): List<LibraryEntry> {
        val key = keys.getString(KEY_AUTH, null) ?: return emptyList()
        return client.libraryGet(key).mapNotNull { o ->
            val id = o.str("_id") ?: return@mapNotNull null
            val state = o.get("state") as? JsonObject
            val removed = o.bool("removed")
            val temp = o.bool("temp")
            LibraryEntry(
                id = id,
                type = o.str("type") ?: return@mapNotNull null,
                name = o.str("name").orEmpty(),
                poster = o.str("poster"),
                inLibrary = !removed && !temp,
                videoId = state?.str("video_id"),
                offsetMs = state?.long("timeOffset") ?: 0,
                durationMs = state?.long("duration") ?: 0,
                lastWatched = state?.str("lastWatched")?.let(::parseIso) ?: 0,
                removed = removed,
                temp = temp,
                mtimeMs = o.str("_mtime")?.let(::parseIso),
                ctimeMs = o.str("_ctime")?.let(::parseIso),
            )
        }
    }

    /**
     * Adds to / removes from the account's Library (Lumora favourites). A change that doesn't reach
     * the account (offline, Stremio down) is kept in [pendingLibrary] and sent again by
     * [replayPendingLibrary]: lost, a removal came back at the next pull and an add never arrived.
     */
    fun pushLibrary(type: String, id: String, name: String, poster: String?, inLibrary: Boolean) {
        val key = Stremio.key(type, id)
        val change = PendingLib(inLibrary, System.currentTimeMillis(), name.ifBlank { null }, poster)
        updateLibraryItem(type, id, name, poster, onDone = { ok -> if (ok) clearPending(key, change.at) else recordPending(key, change) }) { item, _ ->
            setInLibrary(item, inLibrary)
        }
    }

    private fun setInLibrary(item: JsonObject, inLibrary: Boolean) {
        item.addProperty("removed", !inLibrary)
        item.addProperty("temp", false)
    }

    /** Resume point for a movie or episode, so Stremio / Nuvio / a reinstall continue from here. */
    fun pushProgress(type: String, id: String, name: String, poster: String?, videoId: String?, offsetMs: Long, durationMs: Long) =
        updateLibraryItem(type, id, name, poster) { item, state ->
            // Watched but never added to the Library: stremio-core's Continue-watching-only item is
            // removed = true AND temp = true. `removed` is never cleared here: that put every title
            // watched in Lumora into Stremio's Library, and brought back titles removed elsewhere.
            if (item.bool("removed") || !item.has("removed")) {
                item.addProperty("removed", true)
                item.addProperty("temp", true)
            }
            state.addProperty("timeOffset", offsetMs)
            state.addProperty("duration", durationMs)
            state.addProperty("lastWatched", iso(System.currentTimeMillis()))
            if (videoId != null) {
                state.addProperty("video_id", videoId)
                val parts = videoId.split(':')
                parts.getOrNull(parts.size - 2)?.toIntOrNull()?.let { state.addProperty("season", it) }
                parts.lastOrNull()?.toIntOrNull()?.let { state.addProperty("episode", it) }
            } else state.addProperty("video_id", id)
        }

    /**
     * Stremio's own "remove from Continue watching": the account's item goes back to 0:00
     * (state.timeOffset = 0, and _mtime). Nothing else changes: not lastWatched, not removed or
     * temp, so a Library title stays in the Library. Does nothing when the account has no such
     * item (unlike [pushProgress], it never makes one), or when not signed in with sync on.
     * [id] is the library item's id: an episode rewinds its SERIES.
     */
    fun rewind(@Suppress("UNUSED_PARAMETER") type: String, id: String) {
        val auth = keys.getString(KEY_AUTH, null) ?: return
        if (!prefs.getBoolean(com.fahadali.lumora.data.PlaylistRepository.KEY_STREMIO_SYNC, true)) return
        launchLibrary {
            syncLibrary {
                val item = client.libraryGet(auth, listOf(id)).firstOrNull() ?: return@syncLibrary
                val state = item.get("state") as? JsonObject ?: return@syncLibrary
                if ((state.long("timeOffset") ?: 0L) == 0L) return@syncLibrary
                item.addProperty("_mtime", iso(System.currentTimeMillis()))
                state.addProperty("timeOffset", 0)
                client.libraryPut(auth, listOf(item))
            }
        }
    }

    // A Library change that hasn't reached the account yet, by title key ("stremio:movie:tt…").
    private data class PendingLib(val inLibrary: Boolean, val at: Long, val name: String? = null, val poster: String? = null)

    private val KEY_PENDING_LIB = "stremio_pending_lib_$profileId"
    private val pendingLock = Any()

    // Gson can hand back a null value for a damaged entry, whatever the type says.
    @Suppress("SENSELESS_COMPARISON")
    private fun readPending(): LinkedHashMap<String, PendingLib> {
        val saved: Map<String, PendingLib>? = try {
            prefs.getString(KEY_PENDING_LIB, null)
                ?.let { gson.fromJson<Map<String, PendingLib>>(it, object : TypeToken<Map<String, PendingLib>>() {}.type) }
        } catch (_: Exception) {
            null
        }
        return LinkedHashMap<String, PendingLib>().also { out -> saved?.forEach { (k, v) -> if (v != null) out[k] = v } }
    }

    private fun writePending(map: Map<String, PendingLib>) =
        prefs.edit { if (map.isEmpty()) remove(KEY_PENDING_LIB) else putString(KEY_PENDING_LIB, gson.toJson(map)) }

    /** A failed push, unless a newer change of the same title is already waiting. */
    private fun recordPending(key: String, change: PendingLib) = synchronized(pendingLock) {
        val map = readPending()
        val waiting = map[key]
        if (waiting == null || waiting.at <= change.at) {
            map[key] = change
            writePending(map)
        }
    }

    /** A push made at [at] reached the account: what was waiting from then or before is done. */
    private fun clearPending(key: String, at: Long) = synchronized(pendingLock) {
        val map = readPending()
        val waiting = map[key] ?: return@synchronized
        if (waiting.at <= at) {
            map.remove(key)
            writePending(map)
        }
    }

    /**
     * Library changes made here that haven't reached the account yet: title key
     * ("stremio:movie:tt…") -> in the Library (true) or removed (false).
     */
    fun pendingLibrary(): Map<String, Boolean> = synchronized(pendingLock) { readPending().mapValues { it.value.inLibrary } }

    /**
     * Sends every waiting Library change again (before a pull, so the pull doesn't undo them) and
     * forgets those that got through. The ones that fail again keep waiting.
     */
    suspend fun replayPendingLibrary() {
        val auth = keys.getString(KEY_AUTH, null) ?: return
        val waiting = synchronized(pendingLock) { readPending() }
        for ((key, change) in waiting) {
            val parsed = Stremio.parseKey(key)
            if (parsed == null) {
                clearPending(key, change.at)
                continue
            }
            val (type, id) = parsed
            // Checked again under the library lock: a newer change of this title may have reached
            // the account since the copy above (re-added while the replay went through the others).
            // Sent anyway, the old removal undid it there and at the pull right after.
            val stillWaiting = { synchronized(pendingLock) { readPending()[key]?.at == change.at } }
            val ok = putLibraryItem(auth, type, id, change.name.orEmpty(), change.poster, stillWaiting) { item, _ ->
                setInLibrary(item, change.inLibrary)
            }
            if (ok) clearPending(key, change.at)
        }
    }

    /** One at a time: each change reads the item and writes it back, and two at once lost one. */
    private val libraryLock = kotlinx.coroutines.sync.Mutex()
    private val libraryWritesRunning: MutableSet<Job> = ConcurrentHashMap.newKeySet()

    /** Tests: every library change started has finished. */
    internal suspend fun flushLibraryWrites() {
        while (true) {
            // Copied through toArray: toList() on a one-job set reads size() then next(), and the job
            // finishing in between threw NoSuchElementException (as flushMetaWrites did).
            val running = ArrayList(libraryWritesRunning).ifEmpty { return }
            running.forEach { it.join() }
        }
    }

    private fun launchLibrary(block: suspend () -> Unit) {
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) { block() }
        libraryWritesRunning += job
        job.invokeOnCompletion { libraryWritesRunning -= job }
        job.start()
    }

    /** Runs one account change, one at a time. False when it failed (logged); cancellation is never swallowed. */
    private suspend fun syncLibrary(change: suspend () -> Unit): Boolean = libraryLock.withLock {
        try {
            change()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            warn("Stremio library sync failed", e)
            false
        }
    }

    /**
     * Reads the account's item (or makes it), applies [change] and writes it back. [wanted]: asked
     * first, under the lock; false = nothing is sent (it's out of date).
     */
    private suspend fun putLibraryItem(
        auth: String, type: String, id: String, name: String, poster: String?,
        wanted: (() -> Boolean)? = null,
        change: (item: JsonObject, state: JsonObject) -> Unit,
    ): Boolean = syncLibrary {
        if (wanted != null && !wanted()) return@syncLibrary
        val now = iso(System.currentTimeMillis())
        val item = client.libraryGet(auth, listOf(id)).firstOrNull() ?: JsonObject().apply {
            addProperty("_id", id)
            addProperty("_ctime", now)
            addProperty("posterShape", "poster")
            add("behaviorHints", JsonObject())
        }
        item.addProperty("type", type)
        if (name.isNotBlank()) item.addProperty("name", name)
        poster?.let { item.addProperty("poster", it) }
        item.addProperty("_mtime", now)
        val state = item.get("state") as? JsonObject ?: JsonObject().also { item.add("state", it) }
        for ((k, v) in DEFAULT_STATE) if (!state.has(k)) when (v) {
            is Number -> state.addProperty(k, v)
            is Boolean -> state.addProperty(k, v)
            else -> state.addProperty(k, v.toString())
        }
        change(item, state)
        client.libraryPut(auth, listOf(item))
    }

    /** Fire and forget (when signed in); [onDone] hears whether it reached the account. */
    private fun updateLibraryItem(
        type: String, id: String, name: String, poster: String?,
        onDone: ((Boolean) -> Unit)? = null,
        change: (item: JsonObject, state: JsonObject) -> Unit,
    ) {
        val auth = keys.getString(KEY_AUTH, null) ?: return
        launchLibrary {
            val ok = putLibraryItem(auth, type, id, name, poster, change = change)
            onDone?.invoke(ok)
        }
    }

    /** Logcat, when there is one (JVM unit tests have no android.util.Log). */
    private fun warn(message: String, e: Throwable) {
        try { android.util.Log.w("Lumora", message, e) } catch (_: RuntimeException) { }
    }

    private fun com.google.gson.JsonObject.str(k: String): String? =
        get(k)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
    private fun com.google.gson.JsonObject.bool(k: String): Boolean = runCatching { get(k)?.asBoolean }.getOrNull() == true
    private fun com.google.gson.JsonObject.long(k: String): Long? = runCatching { get(k)?.asDouble?.toLong() }.getOrNull()

    private fun iso(ms: Long): String = java.time.Instant.ofEpochMilli(ms).toString()
    private fun parseIso(s: String): Long? = runCatching { java.time.Instant.parse(s).toEpochMilli() }.getOrNull()

    // ── Catalogs (Home rows) ──

    /** Every browsable catalog, in addon order (search-only catalogs are skipped). */
    fun browsableCatalogs(): List<Pair<Addon, CatalogDef>> = _addons.value.flatMap { a ->
        a.manifest.catalogs.filter { it.required.isEmpty() && it.type in IMPORT_TYPES }.map { a to it }
    }

    /**
     * Every catalog that can be browsed, in addon order, with the extras to ask it with: the ones
     * that need nothing (empty defaults), PLUS those whose required extras all offer options, like
     * Cinemeta's "New" (genre = a year). A year list is asked for THIS year, not its first option:
     * a manifest kept with the account can be a year old. Search-only catalogs and the ones that
     * need a list of ids (last videos, calendar) are left out.
     */
    fun browsableCatalogsWithDefaults(): List<BrowsableCatalog> = _addons.value.flatMap { a ->
        a.manifest.catalogs.filter { it.type in IMPORT_TYPES }
            .mapNotNull { c -> browseDefaults(c)?.let { BrowsableCatalog(a, c, it) } }
    }

    /** The extras [c] is browsed with (empty: none needed), or null when it can't be browsed. */
    private fun browseDefaults(c: CatalogDef): Map<String, String>? {
        if (c.required.isEmpty()) return emptyMap()
        if (c.required.any { it in UNBROWSABLE_EXTRAS }) return null
        val out = LinkedHashMap<String, String>()
        for (name in c.required) {
            val options = c.extraDefs?.firstOrNull { it.name == name }?.options.orEmpty()
            if (options.isEmpty()) return null
            out[name] = if (options.all { YEAR.matches(it) }) java.time.Year.now().value.toString() else options[0]
        }
        return out
    }

    /**
     * What Discover can browse for [type]: every browsable catalog of that type (see
     * [browsableCatalogsWithDefaults]), named exactly as its Home row is (Stremio.catalogGroupName
     * over all of them), with its extras and their options.
     */
    fun discoverSources(type: String): List<DiscoverSource> {
        val all = browsableCatalogsWithDefaults()
        val pairs = all.map { it.addon to it.catalog }
        return all.filter { it.catalog.type == type }.map { b ->
            val c = b.catalog
            DiscoverSource(
                addon = b.addon,
                catalog = c,
                label = Stremio.catalogGroupName(b.addon, c, pairs),
                extraDefs = c.extraDefs ?: c.extras.map { ExtraDef(it, it in c.required, emptyList()) },
                defaults = b.defaults,
            )
        }
    }

    /** The Discover source behind a Home row ([groupName] as the row is titled), for See all. */
    fun catalogFor(type: String, groupName: String): DiscoverSource? =
        discoverSources(type).firstOrNull { it.label == groupName }

    /**
     * The group (Home row) that is a real popularity ranking for [type], for Top 10 (P2): Cinemeta's
     * "top" catalog ("Popular"), named exactly as the import names its row (Stremio.catalogGroupName
     * over every browsable catalog: "Popular", or "Popular (Cinemeta)" when another addon also has a
     * "Popular"). Null when Cinemeta isn't installed or has no such catalog: another addon's first
     * row is the account's order, not a chart, and must never be called "Top 10".
     */
    fun rankedGroup(type: String): String? {
        val all = browsableCatalogsWithDefaults()
        val top = all.firstOrNull {
            it.addon.manifest.id == GenreCatalogs.CINEMETA_ID && it.catalog.id == RANKED_CATALOG_ID && it.catalog.type == type
        } ?: return null
        return Stremio.catalogGroupName(top.addon, top.catalog, all.map { it.addon to it.catalog })
    }

    // ── Meta ──

    /** Keys whose meta in [metaCache] is a copy from disk that its addons haven't confirmed yet. */
    private val metaFromDisk: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Metas in memory, the least recently used dropped first once they weigh more than
     * [META_MEMORY_WEIGHT] (a meta weighs 1 + its episodes: one talk show is thousands). The map
     * used to keep every title opened for the whole run. A meta dropped is no longer "from disk".
     */
    private val metaCache = MetaMemory(META_MEMORY_WEIGHT) { metaFromDisk -= it }

    /**
     * The copy of a title's meta already here: in memory or on disk. Never the network, and no
     * refresh behind it (for work that only needs the genres and names, e.g. the import's taste).
     */
    suspend fun savedMeta(type: String, id: String): Meta? {
        val key = Stremio.key(type, id)
        return metaCache[key] ?: readMeta(key, type)
    }

    /** Addon fetches running right now, one per title, shared by everyone asking. */
    private val metaInFlight = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<Meta?>>()

    /**
     * A title's meta. [saved]: a copy kept from an earlier run may answer at once, refreshed behind
     * it (see [refreshedMeta]). Re-opening a title, even after the app was swiped away, then no
     * longer waits a whole round trip to its addon (one metadata addon took 1.3 s) for its info, its
     * Play button and its episodes. Without it, the addons' answer: the players build their episode
     * queues from it, and a copy saved before last night's episode aired doesn't have it.
     */
    suspend fun meta(type: String, id: String, saved: Boolean = false): Meta? {
        val key = Stremio.key(type, id)
        metaCache[key]?.let { cached ->
            if (saved || key !in metaFromDisk) return cached
            return joinFetch(type, id, key) ?: cached
        }
        if (saved) readMeta(key, type)?.let { copy ->
            metaFromDisk += key
            // Someone else's answer got there first: theirs.
            metaCache.putIfAbsent(key, copy)?.let { return it }
            com.fahadali.lumora.data.PerfLog.log("meta $key: from disk")
            fetchShared(type, id, key)
            return copy
        }
        // No answer from the addons (offline): the copy from an earlier run, if there is one.
        return joinFetch(type, id, key) ?: readMeta(key, type)
    }

    /**
     * The fresh copy of a meta served from disk ([shown]): waits for its refresh and gives the new
     * answer. Null when there is none (nothing was refreshing, or the addons didn't answer).
     */
    suspend fun refreshedMeta(type: String, id: String, shown: Meta): Meta? {
        val key = Stremio.key(type, id)
        metaInFlight[key]?.let { running ->
            try { running.await() } catch (e: CancellationException) { throw e } catch (_: Throwable) { }
        }
        return metaCache[key]?.takeIf { it !== shown }
    }

    private suspend fun joinFetch(type: String, id: String, key: String): Meta? {
        val t = com.fahadali.lumora.data.PerfLog.now()
        val joined = metaInFlight.containsKey(key)
        return fetchShared(type, id, key).await().also {
            if (joined) com.fahadali.lumora.data.PerfLog.log("meta $key: joined the fetch already running, +${com.fahadali.lumora.data.PerfLog.now() - t}ms")
        }
    }

    /**
     * The addons' answer for a title: one fetch at a time, shared. Tapping a title starts it
     * (Navigator.warmMeta) and its page asks a moment later: with no sharing the page made a second,
     * identical round trip beside the first, and the head start was wasted. On the repository's
     * scope, not the asker's: the page closing doesn't throw away an answer the next open is
     * waiting for.
     */
    private fun fetchShared(type: String, id: String, key: String): kotlinx.coroutines.Deferred<Meta?> {
        metaInFlight[key]?.let { return it }
        val job = scope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) { fetchMeta(type, id, key) }
        metaInFlight.putIfAbsent(key, job)?.let { other ->
            job.cancel()
            return other
        }
        job.invokeOnCompletion { metaInFlight.remove(key, job) }
        job.start()
        return job
    }

    /** Titles whose disk copy [onMeta] has already heard this run (a fetched one always is). */
    private val metaHeard: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * [m] to [onMeta], under the title it was asked as ([type], [id]): the facts must land on the
     * row's url even when an addon answers with another id or type.
     */
    private fun heard(type: String, id: String, m: Meta) {
        val listener = onMeta ?: return
        try {
            val keyed = if (m.preview.id == id && m.preview.type == type) m else m.copy(preview = m.preview.copy(id = id, type = type))
            listener(keyed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            warn("meta listener failed", e)
        }
    }

    private fun metaFile(key: String): java.io.File? =
        metaDir?.let { java.io.File(it, key.replace(UNSAFE_FILE_CHARS, "_") + ".json") }

    /** Read back through the same parser as an addon's answer, so an old copy can't surprise the app. */
    private suspend fun readMeta(key: String, type: String): Meta? {
        val f = metaFile(key) ?: return null
        val m = kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                if (!f.exists()) null
                else StremioClient.parseMeta(com.google.gson.JsonParser.parseString(f.readText()).asJsonObject, type)
            } catch (_: Exception) {
                null
            }
        } ?: return null
        // A copy from an earlier run counts as facts too, once per run.
        if (onMeta != null && metaHeard.add(key)) Stremio.parseKey(key)?.let { (t, id) -> heard(t, id, m) }
        return m
    }

    private fun writeMeta(key: String, m: Meta) {
        val f = metaFile(key) ?: return
        val job = scope.launch(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val dir = f.parentFile ?: return@launch
                dir.mkdirs()
                // Its own temporary file: two writes of one title at once can't mix.
                val tmp = java.io.File(dir, "${f.name}.${System.nanoTime()}.tmp")
                tmp.writeText(StremioClient.metaJson(m).toString())
                // Replacing the older copy (File.renameTo won't over an existing file everywhere).
                try {
                    java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                } catch (e: Exception) {
                    tmp.delete()
                    throw e
                }
                if (metaWrites.getAndIncrement() % PRUNE_EVERY == 0) pruneMetas(dir)
            } catch (_: Exception) {
            }
        }
        metaWritesRunning += job
        job.invokeOnCompletion { metaWritesRunning -= job }
        job.start()
    }

    private val metaWrites = java.util.concurrent.atomic.AtomicInteger()
    private val metaWritesRunning: MutableSet<Job> = ConcurrentHashMap.newKeySet()

    /** Tests: every meta copy being written is on disk. */
    // ArrayList(...) copies through toArray(), which is safe while writes finish; toList() read
    // size, then the iterator, and threw when the one write finished in between.
    internal suspend fun flushMetaWrites() = ArrayList(metaWritesRunning).forEach { it.join() }

    /** Kept bounded: the oldest go past META_FILES or META_BYTES (a long talk show's is ~1 MB). */
    private fun pruneMetas(dir: java.io.File) {
        val now = System.currentTimeMillis()
        val files = dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }
        var kept = 0
        var bytes = 0L
        for (f in files) {
            if (!f.name.endsWith(".json")) {
                // A write that never finished (the app was killed mid-way).
                if (now - f.lastModified() > 60_000L) f.delete()
                continue
            }
            kept++
            bytes += f.length()
            if (kept > META_FILES || bytes > META_BYTES) f.delete()
        }
    }

    private suspend fun fetchMeta(type: String, id: String, key: String): Meta? {
        val t = com.fahadali.lumora.data.PerfLog.now()
        for (a in _addons.value.filter { it.supports("meta", type, id) }) {
            val m = try {
                client.meta(a, type, id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            } ?: continue
            metaCache[key] = m
            metaFromDisk -= key
            writeMeta(key, m)
            metaHeard += key
            heard(type, id, m)
            // Its artwork for next time, known before its meta loads (TitleLogos / TitleBackdrops).
            // No logo / backdrop of its own but an IMDb id: MetaHub's.
            TitleLogos.put(key, m.preview.logo?.takeIf { it.isNotBlank() } ?: m.imdbId?.let(TitleArt::metahubLogo))
            TitleBackdrops.put(key, m.preview.background?.takeIf { it.isNotBlank() } ?: m.imdbId?.let(TitleArt::metahubBackdrop))
            com.fahadali.lumora.data.PerfLog.log("meta $key: from ${a.manifest.name}, +${com.fahadali.lumora.data.PerfLog.now() - t}ms")
            return m
        }
        com.fahadali.lumora.data.PerfLog.log("meta $key: no addon had it, +${com.fahadali.lumora.data.PerfLog.now() - t}ms")
        return null
    }

    // ── Streams ──

    /**
     * The ids a title can be asked for: its own, plus its IMDb id when the catalogue keyed it by
     * something else ("tmdb:603" -> "tt0133093", an episode "tmdb:1399:1:2" -> "tt0944947:1:2").
     * Torrentio / Comet only take IMDb ids, so those titles used to get no sources at all.
     */
    private suspend fun idsFor(type: String, id: String): List<String> {
        val (base, suffix) = Stremio.splitForImdb(id) ?: return listOf(id)
        val imdb = runCatching { meta(type, base)?.imdbId }.getOrNull() ?: return listOf(id)
        return listOf(id, imdb + suffix)
    }

    /**
     * Each addon that serves [resource] for [type], with the id it understands (null = none).
     * [plugins]: the plugin scrapers that are on, as stream sources too (the sources list asks
     * them; autoplay never waits on one).
     */
    private suspend fun targets(resource: String, type: String, id: String, plugins: Boolean = false): List<Pair<Addon, String?>> {
        val ids = idsFor(type, id)
        val sources = _addons.value.filter { it.supports(resource, type) } +
            if (plugins && resource == "stream") com.fahadali.lumora.data.plugins.Plugins.streamAddons(type) else emptyList()
        return sources.map { a -> a to ids.firstOrNull { a.supports(resource, type, it) } }
    }

    /**
     * Every source the sources list asks for [type]: the stream addons, then the plugin scrapers
     * that are on. What the list counts its answers against.
     */
    fun streamSources(type: String): List<Addon> =
        _addons.value.filter { it.supports("stream", type) } + com.fahadali.lumora.data.plugins.Plugins.streamAddons(type)

    /** What one addon said. A [Failed] answer is NOT the same as "this title has no sources". */
    sealed interface AddonResult {
        val addon: Addon

        data class Ok(override val addon: Addon, val items: List<StreamItem>) : AddonResult
        data class Failed(override val addon: Addon, val reason: String? = null) : AddonResult
    }

    /**
     * A title's TMDB id, for plugin scrapers: the copy kept on disk first, then a fresh one, then
     * Cinemeta itself. A copy kept by a build older than 2026-12-21 never stored the id, and the
     * meta can come from an addon that doesn't send one; without this the plugin was skipped
     * without a word (the owner: FlixIndia never showed in the sources list).
     */
    private suspend fun tmdbIdOf(type: String, imdbId: String): String? {
        meta(type, imdbId, saved = true)?.tmdbId?.let { return it }
        meta(type, imdbId)?.tmdbId?.let { return it }
        val cinemeta = _addons.value.firstOrNull { it.manifest.id == GenreCatalogs.CINEMETA_ID } ?: PUBLIC_CINEMETA
        return client.meta(cinemeta, type, imdbId)?.tmdbId
    }

    /**
     * One attempt at an addon's streams. Null means it failed or timed out (as opposed to an empty
     * list, which means it answered and had nothing). Cancellation is never swallowed.
     */
    private suspend fun tryStreams(a: Addon, type: String, id: String, title: String): List<StreamItem>? =
        answer(a, type, id)?.let { wrongVideos.flag(Stremio.key(type, title), it) }

    private val wrongVideos = WrongVideos(prefs)

    /** "Wrong video" on [s] (or not any more): left out of every list and never picked by itself, for this title. */
    fun setWrong(titleKey: String, s: StreamItem, wrong: Boolean) {
        wrongVideos.mark(titleKey, s, wrong)
        if (wrong && recall(titleKey)?.let { it.sameAs(s) || WrongVideos.ids(it).any(WrongVideos.ids(s)::contains) } == true) forget(titleKey)
    }

    private suspend fun answer(a: Addon, type: String, id: String): List<StreamItem>? {
        // A plugin runs in Lumora's own sandbox, on its own clock (PluginRuntime.TIMEOUT_MS).
        if (com.fahadali.lumora.data.plugins.Plugins.isPlugin(a)) {
            return com.fahadali.lumora.data.plugins.Plugins.streams(a, type, id, ::tmdbIdOf)
        }
        return addonStreams(a, type, id)
    }

    private suspend fun addonStreams(a: Addon, type: String, id: String): List<StreamItem>? =
        withTimeoutOrNull(STREAM_TIMEOUT_MS) {
            try {
                client.streams(a, type, id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }

    /**
     * One addon's streams. An empty or timed-out answer is asked again once, a moment later:
     * scrapers (Torrentio, Comet) often answer the first request for a title before they have
     * looked it up (what Nuvio's refresh does by hand). Null only when it FAILED both times; an
     * addon that answered once (with nothing) and then failed answered: an empty list.
     */
    private suspend fun streamsOrFailed(a: Addon, type: String, id: String, title: String): List<StreamItem>? {
        val first = tryStreams(a, type, id, title)
        if (!first.isNullOrEmpty()) return first
        delay(STREAM_RETRY_DELAY_MS)
        return tryStreams(a, type, id, title) ?: first
    }

    /** One worker's answer in [autoPickOutcome]: [items] null = that addon failed. */
    private class PickAnswer(val items: List<StreamItem>?)

    /**
     * Each addon's answer as it arrives, saying whether it ANSWERED or failed: every addon failing
     * used to look exactly like a title with no sources.
     */
    fun streamResults(type: String, id: String, plugins: Boolean = true): Flow<AddonResult> = channelFlow {
        targets("stream", type, id, plugins = plugins).forEach { (a, useId) ->
            launch {
                if (useId == null) { send(AddonResult.Ok(a, emptyList())); return@launch }
                val first = tryStreams(a, type, useId, id)
                if (first == null) { send(AddonResult.Failed(a)); return@launch }
                // A plugin isn't asked twice: a scraper's run is long, and its answer is its answer.
                if (com.fahadali.lumora.data.plugins.Plugins.isPlugin(a)) { send(AddonResult.Ok(a, first)); return@launch }
                if (first.isNotEmpty()) { send(AddonResult.Ok(a, first)); return@launch }
                delay(STREAM_RETRY_DELAY_MS)
                val again = tryStreams(a, type, useId, id)
                send(if (again == null) AddonResult.Failed(a) else AddonResult.Ok(a, again))
            }
        }
    }

    /** One addon asked again (the sources list's retry on an addon that failed). */
    suspend fun streamResultFrom(a: Addon, type: String, id: String): AddonResult {
        val useId = targets("stream", type, id, plugins = true).firstOrNull { it.first === a }?.second
            ?: return AddonResult.Ok(a, emptyList())
        return tryStreams(a, type, useId, id)?.let { AddonResult.Ok(a, it) } ?: AddonResult.Failed(a)
    }

    /**
     * ONE answer per stream addon, a failure as an empty list - exactly what this always sent. The
     * sources sheet and src/tv's TvSources count answers against [streamAddonCount] to know when the
     * search is over. (The first version of this dropped the failed ones, so any addon failing left
     * "Searching... 2 of 3" on screen for good, on the phone and on the TV.) Callers that need to
     * tell a failure from "nothing found" use [streamResults].
     */
    fun streams(type: String, id: String, plugins: Boolean = true): Flow<Pair<Addon, List<StreamItem>>> =
        streamResults(type, id, plugins).map { r ->
            when (r) {
                is AddonResult.Ok -> r.addon to r.items
                is AddonResult.Failed -> r.addon to emptyList()
            }
        }

    /** The last [autoPick] found only torrents (so the player can say why nothing plays). */
    @Volatile var lastTorrentOnly = false
        private set

    /** How many answers [streams] will send (every stream addon for the type; unusable ones answer empty at once). */
    fun streamAddonCount(type: String, id: String) = streamSources(type).size

    /**
     * Picks a stream without asking (next episode, Continue watching, live zapping): the source
     * used last time for this title if it still answers, else the same binge group / addon as
     * [hint], else the best playable stream.
     *
     * It no longer waits for every addon. The exact remembered source ends it at once; otherwise it
     * takes what has arrived [PICK_GRACE_MS] after the first playable answer and cancels the rest,
     * so one slow scraper can't hold up the next episode for a minute.
     *
     * [exclude] are keys ([key]) of sources already known to be dead. [onProgress] reports
     * answered / total for a "finding a source" line. [autoPickOutcome] also says why nothing was
     * picked (no stream addon, every addon down, or simply no sources yet).
     */
    suspend fun autoPick(
        type: String,
        id: String,
        hint: StreamItem? = recall(Stremio.key(type, id)),
        exclude: Set<String> = emptySet(),
        onProgress: ((answered: Int, total: Int) -> Unit)? = null,
    ): StreamItem? = autoPickOutcome(type, id, hint, exclude, onProgress).stream

    /**
     * [autoPick] (the very same pick: the remembered source, its binge group, the grace after the
     * first playable answer, SourcePrefs.rank) with how the search went, so the player's no-source
     * card can tell the truth (P56): [PickOutcome.addons] 0 = no stream addon serves this title,
     * every addon failed = offline or the addons are down (a Retry, not "add an addon"), else the
     * addons answered and simply had nothing playable (an episode not out yet, a fresh release).
     */
    suspend fun autoPickOutcome(
        type: String,
        id: String,
        hint: StreamItem? = recall(Stremio.key(type, id)),
        exclude: Set<String> = emptySet(),
        onProgress: ((answered: Int, total: Int) -> Unit)? = null,
    ): PickOutcome {
        val addons = pickAmong(false, type, id, hint, exclude, onProgress)
        // Something to play, or something to choose: the plugins aren't needed.
        if (addons.stream != null || addons.needsChoice || com.fahadali.lumora.data.plugins.Plugins.streamAddons(type).isEmpty()) return addons
        val plugins = withTimeoutOrNull(PLUGIN_PICK_MS) { pickAmong(true, type, id, hint, exclude, onProgress) } ?: return addons
        if (plugins.stream != null) return plugins
        return PickOutcome(null, addons.addons + plugins.addons, addons.failed + plugins.failed, addons.empty + plugins.empty, plugins.needsChoice)
    }

    /** [autoPickOutcome] among the addons, or among the plugins ([plugins]) that are on. */
    private suspend fun pickAmong(
        plugins: Boolean,
        type: String,
        id: String,
        hint: StreamItem?,
        exclude: Set<String>,
        onProgress: ((answered: Int, total: Int) -> Unit)?,
    ): PickOutcome = coroutineScope {
        lastTorrentOnly = false
        // Last time's source is only taken again when the user still allows its kind (a remembered
        // torrent never starts the on-device engine once torrents are off: the TV has them off).
        val mobile = metered()
        fun allowed(s: StreamItem) = SourcePrefs.automatic(prefs, s, mobile)
        val targets = targets("stream", type, id, plugins = plugins)
            .filter { com.fahadali.lumora.data.plugins.Plugins.isPlugin(it.first) == plugins }.mapNotNull { (a, useId) -> useId?.let { a to it } }
        if (targets.isEmpty()) return@coroutineScope PickOutcome(null, addons = 0, failed = 0, empty = 0)

        val answers = Channel<PickAnswer>(Channel.UNLIMITED)
        val workers = targets.map { (a, useId) ->
            // trySend, not send: the channel is unlimited, and once we've picked a winner we cancel
            // and close it — a worker finishing in that window would throw on a closed channel and
            // take the whole scope down with it.
            // A plugin isn't asked twice: its run is long, and its answer is its answer.
            launch { val answer = if (plugins) tryStreams(a, type, useId, id) else streamsOrFailed(a, type, useId, id); answers.trySend(PickAnswer(answer)) }
        }
        // With nothing remembered this is a fresh "play the best one": wait a little longer, so the
        // choice isn't made from whichever addon happened to be quickest.
        val graceMs = if (hint != null) PICK_GRACE_MS else PICK_GRACE_FRESH_MS
        val pool = ArrayList<StreamItem>()
        var answered = 0
        var failed = 0
        var empty = 0
        var graceFrom = 0L
        fun outcome(stream: StreamItem?) = PickOutcome(stream, addons = targets.size, failed = failed, empty = empty)
        try {
            while (answered < targets.size) {
                val left = if (graceFrom == 0L) null
                else (graceMs - (System.nanoTime() - graceFrom) / 1_000_000L).coerceAtLeast(0L)
                val next = if (left == null) answers.receive()
                else withTimeoutOrNull(left) { answers.receive() } ?: break
                answered++
                val items = next.items
                if (items == null) failed++ else if (items.none { it.playable }) empty++
                if (items != null) pool += items
                onProgress?.invoke(answered, targets.size)
                if (hint != null) {
                    // The exact source watched last time: nothing ranks above it, stop looking.
                    pool.firstOrNull { allowed(it) && it.sameAs(hint) && it.key() !in exclude }
                        ?.let { return@coroutineScope outcome(it) }
                    // The next episode out of the same pack, from the addon that served the last one.
                    hint.bingeGroup?.takeIf { it.isNotBlank() }?.let { group ->
                        pool.firstOrNull {
                            allowed(it) && it.bingeGroup == group && it.addonName == hint.addonName &&
                                it.key() !in exclude
                        }?.let { return@coroutineScope outcome(it) }
                    }
                }
                if (graceFrom == 0L && items?.any { allowed(it) && it.key() !in exclude } == true) graceFrom = System.nanoTime()
            }
            // As the user ranks them (Settings > Playback > Sources): no camera copies, within the
            // quality cap, pinned addons first, then best first.
            val best = SourcePrefs.rank(prefs, pool, profileId, mobile).firstOrNull { it.key() !in exclude }
            outcome(best).copy(needsChoice = best == null && pool.any {
                it.playable && it.key() !in exclude && !(it.torrent && SourcePrefs.torrentsBlocked(prefs, mobile)) && !allowed(it)
            })
        } finally {
            workers.forEach { it.cancel() }
            answers.close()
        }
    }

    private val seedsRe = Regex("""👤\s*(\d+)""")
    private fun seeds(s: StreamItem): Int = seedsRe.find(listOfNotNull(s.name, s.title).joinToString(" "))?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /**
     * The sources chosen per title. Access-ordered, so the cap drops what hasn't been touched for
     * longest; the old map was insertion-ordered, so "keep the most recent 300" actually kept the
     * 300 oldest. Parsed once (see the init block) instead of on every recall.
     */
    @Volatile private var memoryCache: LinkedHashMap<String, StreamItem>? = null
    private val memoryLock = Any()

    private fun memory(): LinkedHashMap<String, StreamItem> {
        memoryCache?.let { return it }
        return synchronized(memoryLock) { memoryCache ?: loadMemory().also { memoryCache = it } }
    }

    private fun loadMemory(): LinkedHashMap<String, StreamItem> {
        val saved = runCatching {
            val json = StremioStores.read(streamPrefs, prefs, KEY_MEMORY) ?: return@runCatching null
            gson.fromJson<LinkedHashMap<String, StreamItem>>(
                json, object : TypeToken<LinkedHashMap<String, StreamItem>>() {}.type,
            )
        }.getOrNull()
        // accessOrder = true: reading a key moves it to the end.
        val map = LinkedHashMap<String, StreamItem>(MEMORY_MAX, 0.75f, true)
        saved?.forEach { (k, v) -> map[k] = v }
        return map
    }

    private fun writeMemory(snapshot: Map<String, StreamItem>) {
        scope.launch(Dispatchers.IO) {
            runCatching { StremioStores.write(streamPrefs, KEY_MEMORY, gson.toJson(snapshot)) }
        }
    }

    /** The stream last chosen for a title / episode key, so resuming reopens the same source. */
    fun remember(key: String, s: StreamItem) {
        val snapshot = synchronized(memoryLock) {
            val map = memory()
            map[key] = s
            while (map.size > MEMORY_MAX) map.remove(map.keys.first())
            LinkedHashMap(map)
        }
        writeMemory(snapshot)
    }

    /** Forget a title's remembered source (it turned out to be dead). */
    fun forget(key: String) {
        val snapshot = synchronized(memoryLock) {
            val map = memory()
            if (map.remove(key) == null) return
            LinkedHashMap(map)
        }
        writeMemory(snapshot)
    }

    fun recallAllowed(key: String) = recall(key)?.takeIf { SourcePrefs.automatic(prefs, it, metered()) }

    fun recall(key: String): StreamItem? = synchronized(memoryLock) { memory()[key] }

    // ── Subtitles / search ──

    /** The subtitle addons' answers for a title; [file]: the one playing, so what was made for exactly it can be told apart. */
    suspend fun subtitles(type: String, id: String, file: VideoFile? = null): List<SubtitleItem> = coroutineScope {
        targets("subtitles", type, id).mapNotNull { (a, useId) -> useId?.let { a to it } }.map { (a, useId) ->
            async { withTimeoutOrNull(STREAM_TIMEOUT_MS) { runCatching { client.subtitles(a, type, useId, file) }.getOrNull() }.orEmpty() }
        }.awaitAll().flatten()
    }

    fun canSearch() = searchCatalogs().isNotEmpty()

    /**
     * Every catalog that takes a "search" extra, in addon order. Not one that also REQUIRES
     * something a search can't give it (a title for "similar", a list of ids): asked with only a
     * search it can't answer, and counted as an addon that failed.
     */
    private fun searchCatalogs(): List<Pair<Addon, CatalogDef>> = _addons.value.flatMap { a ->
        a.manifest.catalogs.filter { c ->
            "search" in c.extras && c.type in IMPORT_TYPES && c.required.none { it != "search" && it in UNBROWSABLE_EXTRAS }
        }.map { c -> a to c }
    }

    /** One ask of a search catalog: [items] null = it failed; [retry] = worth asking again. */
    private class SearchTry(val items: List<MetaPreview>?, val retry: Boolean)

    private suspend fun trySearch(a: Addon, c: CatalogDef, query: String, budgetMs: Long): SearchTry {
        // Stays true for a timeout.
        var retry = true
        val items = withTimeoutOrNull(budgetMs) {
            try {
                client.catalog(a, c, mapOf("search" to query))
            } catch (e: CancellationException) {
                throw e
            } catch (e: StremioException) {
                // 5xx: the addon (Cinemeta's search, cold) gave up on its side; 4xx or not JSON: it won't change.
                retry = (e.code ?: 0) >= 500
                null
            } catch (_: java.io.IOException) {
                retry = true
                null
            } catch (_: Exception) {
                retry = false
                null
            }
        }
        return SearchTry(items, retry)
    }

    /**
     * One search catalog's answer, null when it failed. A 5xx, a network error or a timeout is
     * asked once more a second later, with a time budget of its own: Cinemeta answers a search it
     * hasn't seen before with a 504 after ~6 s and has it ready a moment later (The Holdovers,
     * 2026-10-24). Before, that search simply came back empty.
     */
    private suspend fun searchCatalog(a: Addon, c: CatalogDef, query: String): List<MetaPreview>? {
        val first = trySearch(a, c, query, SEARCH_TIMEOUT_MS)
        first.items?.let { return it }
        if (!first.retry) return null
        delay(SEARCH_RETRY_DELAY_MS)
        return trySearch(a, c, query, SEARCH_RETRY_TIMEOUT_MS).items
    }

    /** [searchResults], each answer with its catalog's place in addon order. */
    private fun indexedSearch(query: String): Flow<IndexedValue<SearchAnswer>> = channelFlow {
        searchCatalogs().forEachIndexed { i, (a, c) ->
            launch {
                val items = searchCatalog(a, c, query)?.filterNot { Stremio.isPlaceholder(it) }
                if (items != null) rememberArt(items)
                send(IndexedValue(i, if (items == null) SearchAnswer.Failed(a.manifest.name) else SearchAnswer.Ok(a.manifest.name, items)))
            }
        }
    }

    /**
     * Each search catalog's answer as it arrives (one per catalog), saying whether it ANSWERED or
     * failed: every addon failing used to look exactly like "No results".
     */
    fun searchResults(query: String): Flow<SearchAnswer> = indexedSearch(query).map { it.value }

    /**
     * Every search catalog's answer, merged in addon order. The same title from two addons is
     * shown once (merged on its IMDb id), under its IMDb-keyed entry when there is one: that is
     * the key MetaHub's art and most stream addons use. [SearchOutcome.failed] counts the catalogs
     * that didn't answer, even when asked twice.
     */
    suspend fun searchOutcome(query: String): SearchOutcome = mergeAnswers(indexedSearch(query).toList())

    /**
     * [searchOutcome] as it grows: the answers in so far, merged the same way (addon order), after
     * each catalog's answer. The TV shows them as they come: waiting for every catalog, one addon
     * that hangs (asked twice, ~20 s) held back the results the others already gave.
     */
    fun searchProgress(query: String): Flow<SearchOutcome> = kotlinx.coroutines.flow.flow {
        val answers = ArrayList<IndexedValue<SearchAnswer>>()
        indexedSearch(query).collect { answer ->
            answers += answer
            emit(mergeAnswers(answers))
        }
    }

    private fun mergeAnswers(indexed: List<IndexedValue<SearchAnswer>>): SearchOutcome {
        val answers = indexed.sortedBy { it.index }.map { it.value }
        val merged = LinkedHashMap<String, MetaPreview>()
        for (answer in answers) {
            if (answer !is SearchAnswer.Ok) continue
            for (m in answer.items) {
                val k = m.imdbId ?: (m.type + ":" + m.id)
                val have = merged[k]
                merged[k] = when {
                    have == null -> m
                    // Same place in the list, the IMDb-keyed entry.
                    !have.id.startsWith("tt") && m.id.startsWith("tt") -> m.filledFrom(have)
                    else -> have.filledFrom(m)
                }
            }
        }
        return SearchOutcome(merged.values.toList(), asked = answers.size, failed = answers.count { it is SearchAnswer.Failed })
    }

    /** Searches every catalog that takes a "search" extra (see [searchOutcome]). */
    suspend fun search(query: String): List<MetaPreview> = searchOutcome(query).items

    /** What one copy of a title lacks, from another addon's copy. */
    private fun MetaPreview.filledFrom(o: MetaPreview) = copy(
        poster = poster ?: o.poster,
        background = background ?: o.background,
        logo = logo ?: o.logo,
        description = description ?: o.description,
        releaseInfo = releaseInfo ?: o.releaseInfo,
        imdbRating = imdbRating ?: o.imdbRating,
        genres = genres.ifEmpty { o.genres },
        imdbId = imdbId ?: o.imdbId,
        cast = cast.ifEmpty { o.cast },
        director = director.ifEmpty { o.director },
        writers = writers.ifEmpty { o.writers },
    )

    /**
     * A found title's logo and backdrop, for the titles MetaHub can't serve by id (not IMDb-keyed),
     * so its page opens with them, as the import does for catalog rows. Addresses only, nothing
     * is fetched.
     */
    private fun rememberArt(items: List<MetaPreview>) {
        val own = items.filterNot { it.id.startsWith("tt") }
        if (own.isEmpty()) return
        TitleLogos.putAll(own.mapNotNull { m -> m.logo?.takeIf { it.isNotBlank() }?.let { Stremio.key(m.type, m.id) to it } }.toMap())
        TitleBackdrops.putAll(own.mapNotNull { m -> m.background?.takeIf { it.isNotBlank() }?.let { Stremio.key(m.type, m.id) to it } }.toMap())
    }

    // ── People (B3) ──

    /**
     * [titlesWith]'s answers by People.norm name, least recently used out first. Only complete
     * answers (every catalog answered) that found something: a failure or a "nothing" is asked
     * again next time.
     */
    private val peopleMemory = object : LinkedHashMap<String, PersonTitles>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PersonTitles>?) = size > PEOPLE_MEMORY
    }

    /**
     * The titles in this profile's addons with [name] in them, by role (directed, written,
     * starring; one title can be in two), newest first. [excludeKey]: the title the person was
     * tapped on ("stremio:movie:tt…"), left out, and so is its IMDb twin when its meta is in memory.
     *
     * Its own fan-out over the movie / series search catalogs, asked for the full name (each one
     * through searchCatalog: a 5xx or a timeout is asked once more), keeping only the items whose
     * OWN people include that person (People.same: the whole name, never a part of one).
     * Merged on the IMDb id like [searchOutcome]; placeholders dropped.
     *
     * [look]: someone was picked. Cinemeta's search still finds a person's titles but stopped saying who is in them (seen
     * 2026-12-23: Keanu Reeves had "no other titles"), so the ones that name nobody are looked up, [PEOPLE_LOOK] per type at
     * most, and their own people decide. Not for a page's own rows: that would be a page of requests for each title opened.
     *
     * Honest limits, for the UI (measured 2026-10-24): Cinemeta's search gives about 20 titles per
     * type and ignores skip, and its items list only the top-3 billed cast (some none: The Last of
     * Us has no cast in search). Directors and writers come out near complete (Villeneuve 14 of
     * 14, Nolan 12 of 14), mid-career leads decently (Chalamet 10), big stars poorly (DiCaprio: 2
     * obscure titles, no Titanic; Hanks 8, no Forrest Gump). So it is "In your addons", never a
     * "Filmography", and the UI always offers a full search for the name.
     *
     * Null when no catalog answered (offline, every addon down, or no search catalog at all); a
     * [PersonTitles] with empty lists when they answered and none of their titles has the person.
     */
    suspend fun titlesWith(name: String, excludeKey: String? = null, look: Boolean = false): PersonTitles? {
        val query = Stremio.decodeEntities(name).trim().replace(SPACES, " ")
        val norm = People.norm(query)
        if (norm.isEmpty()) return null
        val excluded = excludedIds(excludeKey)
        val kept = if (look) "look:$norm" else norm
        synchronized(peopleMemory) { peopleMemory[kept] }?.let { return it.without(excluded) }
        // Someone was picked: what they are known for, whatever the addons' searches make of the name.
        if (look) filmography?.of(query, TitleArt.imdbId(excludeKey))?.takeIf { !it.isEmpty }?.let { all ->
            synchronized(peopleMemory) { peopleMemory[kept] = all }
            return all.without(excluded)
        }
        val catalogs = searchCatalogs().filter { (_, c) -> c.type == Stremio.TYPE_MOVIE || c.type == Stremio.TYPE_SERIES }
        if (catalogs.isEmpty()) return null
        val t = com.fahadali.lumora.data.PerfLog.now()
        val answers = coroutineScope {
            // One slow addon doesn't hold up the others' answers.
            catalogs.map { (a, c) -> async { kotlinx.coroutines.withTimeoutOrNull(PEOPLE_WAIT_MS) { searchCatalog(a, c, query) } } }.awaitAll()
        }
        val failed = answers.count { it == null }
        if (failed == answers.size) {
            com.fahadali.lumora.data.PerfLog.log("people \"$query\": no catalog answered (${answers.size}), +${com.fahadali.lumora.data.PerfLog.now() - t}ms")
            return null
        }
        val items = answers.filterNotNull().let { if (look) withTheirPeople(it) else it }
        val found = personTitles(items, norm, asked = answers.size, failed = failed)
        com.fahadali.lumora.data.PerfLog.log(
            "people \"$query\": ${found.directed.size} directed, ${found.written.size} written, ${found.starring.size} starring " +
                "from ${answers.size - failed} of ${answers.size} catalogs, +${com.fahadali.lumora.data.PerfLog.now() - t}ms",
        )
        if (failed == 0 && !found.isEmpty) synchronized(peopleMemory) { peopleMemory[kept] = found }
        return found.without(excluded)
    }

    /** [answers] with the people of the titles that came without any, from their own pages (kept copies first). */
    private suspend fun withTheirPeople(answers: List<List<MetaPreview>>): List<List<MetaPreview>> {
        fun nobody(m: MetaPreview) = m.cast.isEmpty() && m.director.isEmpty() && m.writers.isEmpty() && !Stremio.isPlaceholder(m)
        val asked = answers.flatten().filter(::nobody).distinctBy { it.type to it.id }.groupBy { it.type }.values.flatMap { it.take(PEOPLE_LOOK) }
        if (asked.isEmpty()) return answers
        val gate = kotlinx.coroutines.sync.Semaphore(PEOPLE_LOOK_AT_ONCE)
        val people = coroutineScope {
            asked.map { m ->
                async {
                    gate.acquire()
                    val full = try {
                        meta(m.type, m.id, saved = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    } finally {
                        gate.release()
                    }
                    (m.type to m.id) to full
                }
            }.awaitAll().toMap()
        }
        return answers.map { list ->
            list.map { m ->
                val full = people[m.type to m.id]
                if (full == null || !nobody(m)) m
                else m.copy(cast = full.castMembers.map { it.name }.ifEmpty { full.cast }, director = full.director, writers = full.writers)
            }
        }
    }

    /** The catalogs' items that name the person ([norm]: People.norm of the name), by role, newest first. */
    private fun personTitles(answers: List<List<MetaPreview>>, norm: String, asked: Int, failed: Int): PersonTitles {
        class Found(var item: MetaPreview, var directed: Boolean, var written: Boolean, var starring: Boolean)

        fun named(people: List<String>) = people.any { People.norm(it) == norm }
        val byKey = LinkedHashMap<String, Found>()
        for (items in answers) for (m in items) {
            if (Stremio.isPlaceholder(m)) continue
            val directed = named(m.director)
            val written = named(m.writers)
            val starring = named(m.cast)
            if (!directed && !written && !starring) continue
            val k = m.imdbId ?: (m.type + ":" + m.id)
            val have = byKey[k]
            if (have == null) {
                byKey[k] = Found(m, directed, written, starring)
                continue
            }
            // The same title from two addons: under its IMDb-keyed entry, each filling the other in.
            have.item = if (!have.item.id.startsWith("tt") && m.id.startsWith("tt")) m.filledFrom(have.item) else have.item.filledFrom(m)
            have.directed = have.directed || directed
            have.written = have.written || written
            have.starring = have.starring || starring
        }
        val found = byKey.values.sortedWith(
            compareBy<Found> { People.yearOf(it.item.releaseInfo) == null }
                .thenByDescending { People.yearOf(it.item.releaseInfo) ?: 0 },
        )
        rememberArt(found.map { it.item })
        return PersonTitles(
            directed = found.filter { it.directed }.map { it.item },
            written = found.filter { it.written }.map { it.item },
            starring = found.filter { it.starring }.map { it.item },
            asked = asked,
            failed = failed,
        )
    }

    /** The ids a title key stands for: its own (an episode's show), and its IMDb id when its meta is in memory. */
    private fun excludedIds(key: String?): Set<String> {
        val (type, id) = key?.let(Stremio::parseKey) ?: return emptySet()
        val show = Stremio.showIdOf(id)
        return setOfNotNull(show, metaCache[Stremio.key(type, show)]?.imdbId)
    }

    private fun PersonTitles.without(ids: Set<String>): PersonTitles {
        if (ids.isEmpty()) return this
        fun List<MetaPreview>.kept() = filterNot { m -> m.id in ids || m.imdbId?.let { it in ids } == true }
        return copy(directed = directed.kept(), written = written.kept(), starring = starring.kept())
    }

    // ── Explore addons (P35) ──

    /** [exploreAddons]' list for the session, once every list asked answered. */
    @Volatile private var exploreCache: List<ExploreAddon>? = null

    /**
     * The addons Stremio's Addons page lists, Official first, then Community (P35), each marked
     * installed when its manifest id is already in this profile. Asked of the installed addons
     * that serve an addon catalog (Cinemeta), else of Stremio's public Cinemeta: "all/official"
     * and "all/community", together.
     *
     * Cleaned (see [cleanExplore]): only http(s) addons this phone can reach (no 127.0.0.1 /
     * localhost), none with a configuration in its address (one community Trakt entry carries a
     * stranger's access token), one per manifest id (the plain address), and only addons with
     * something for this app (a movie / series / tv / channel catalog, metadata, streams or
     * subtitles). Many still need configuring on their own site first
     * ([ExploreAddon.configurationRequired]: 48 of 97 community ones on 2026-10-24), and some
     * hosts are dead: installing one is what finds that out.
     *
     * Null when no list answered (offline). Kept for the session once both lists answered; a list
     * that failed is asked again next time.
     */
    suspend fun exploreAddons(): List<ExploreAddon>? {
        exploreCache?.let { return withInstalled(it) }
        val sources = _addons.value.filter { a -> a.manifest.resources.any { it.name == ADDON_CATALOG } }
            .ifEmpty { listOf(PUBLIC_CINEMETA) }
        val asks = sources.flatMap { a -> listOf(a to EXPLORE_OFFICIAL, a to EXPLORE_COMMUNITY) }
        val answers = coroutineScope {
            asks.map { (a, list) -> async { list to askAddonCatalog(a, list) } }.awaitAll()
        }
        if (answers.all { it.second == null }) return null
        // Official first (a stable sort keeps the addons' own order within each list).
        val lists = answers.sortedBy { if (it.first == EXPLORE_OFFICIAL) 0 else 1 }
            .mapNotNull { (list, addons) -> addons?.let { (list == EXPLORE_OFFICIAL) to it } }
        val cleaned = cleanExplore(lists)
        if (answers.none { it.second == null }) exploreCache = cleaned
        return withInstalled(cleaned)
    }

    private fun withInstalled(list: List<ExploreAddon>): List<ExploreAddon> {
        val ids = _addons.value.mapTo(HashSet()) { it.manifest.id }
        return list.map { e ->
            val installed = e.addon.manifest.id in ids
            if (installed == e.installed) e else e.copy(installed = installed)
        }
    }

    /** One addon catalog, null when it failed or timed out. Cancellation is never swallowed. */
    private suspend fun askAddonCatalog(a: Addon, list: String): List<Addon>? =
        withTimeoutOrNull(EXPLORE_TIMEOUT_MS) {
            try {
                client.addonCatalog(a, "all", list)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warn("Addon catalog $list from ${a.manifest.name} failed", e)
                null
            }
        }

    companion object {
        private const val LEGACY_MIGRATED = "stremio_profiles_migrated"
        private const val STREAM_TIMEOUT_MS = 20_000L

        /** Autoplay waits this long for the plugins, when no addon had anything. */
        private const val PLUGIN_PICK_MS = 45_000L
        /** The default addons on a first run: how often each is asked, and the wait before asking again (longer each time). */
        private const val DEFAULT_TRIES = 3
        private const val DEFAULT_RETRY_MS = 600L
        private const val STREAM_RETRY_DELAY_MS = 2_500L
        /** How long [autoPick] keeps collecting after the first playable answer. */
        private const val PICK_GRACE_MS = 2_500L
        /** Nothing remembered: a little longer, so the best one has a chance to arrive. */
        private const val PICK_GRACE_FRESH_MS = 4_000L
        /** Titles whose chosen source is remembered. */
        private const val MEMORY_MAX = 300
        /** Metas kept on disk: at most this many, and this much. */
        private const val META_FILES = 400
        private const val META_BYTES = 48L * 1024 * 1024
        /** The meta folder is tidied on the first write of a run, then every this many. */
        private const val PRUNE_EVERY = 50
        private val UNSAFE_FILE_CHARS = Regex("[^A-Za-z0-9._-]")
        /** A slow addon shouldn't hold everyone's search results hostage. */
        private const val SEARCH_TIMEOUT_MS = 10_000L
        /** A search that failed for a reason worth retrying is asked again this much later... */
        private const val SEARCH_RETRY_DELAY_MS = 1_000L
        /** ...with a budget of its own (the first ask may have used all of its 10 s). */
        private const val SEARCH_RETRY_TIMEOUT_MS = 9_000L
        /** Metas kept in memory, weighed as 1 + episodes (a few hundred titles, or a few long shows). */
        private const val META_MEMORY_WEIGHT = 25_000
        /**
         * Required extras a catalog can't be browsed with: search, lists of ids, and "similar": a
         * title's neighbours (AIOMetadata's "More Like This", similar=<id>). Related asks those per
         * title (R2-01, SimilarCatalogs); as a Home row, an import or a Discover source there is no
         * title to ask them with, and they are never a search catalog either.
         */
        private val UNBROWSABLE_EXTRAS = setOf("search", "lastVideosIds", "calendarVideosIds", "similar")
        private val YEAR = Regex("^[0-9]{4}$")
        private val SPACES = Regex("\\s+")
        /** Names whose [titlesWith] answer is kept in memory. */
        private const val PEOPLE_MEMORY = 32
        /** [titlesWith]'s look-ups: titles per type, and how many at once. */
        private const val PEOPLE_LOOK = 16
        private const val PEOPLE_LOOK_AT_ONCE = 6
        private const val PEOPLE_WAIT_MS = 8_000L
        /** Cinemeta's popularity catalog ("Popular"), the one ranking [rankedGroup] trusts. */
        private const val RANKED_CATALOG_ID = "top"

        // ── Explore addons ──
        private const val ADDON_CATALOG = "addon_catalog"
        private const val EXPLORE_OFFICIAL = "official"
        private const val EXPLORE_COMMUNITY = "community"
        /** One addon catalog (the community list is ~100 manifests). */
        private const val EXPLORE_TIMEOUT_MS = 15_000L
        /** Hosts no phone can install from: the desktop app's own server. */
        private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "0.0.0.0", "::1")
        /** A path segment this long is a configuration or a key, not a folder. */
        private const val CONFIG_SEGMENT_LEN = 24
        private const val CONFIG_CHARS = "=|{}[],:;\"' "

        /**
         * Stremio's public Cinemeta, asked for the addon lists when no installed addon serves an
         * addon catalog. Only its address matters (Addon.url); nothing else of it is read.
         */
        private val PUBLIC_CINEMETA = Addon(
            Stremio.DEFAULT_ADDONS[0],
            Manifest(
                id = GenreCatalogs.CINEMETA_ID, name = "Cinemeta", version = "", description = null, logo = null,
                types = listOf(Stremio.TYPE_MOVIE, Stremio.TYPE_SERIES), idPrefixes = null, catalogs = emptyList(),
                resources = listOf(ResourceDef(ADDON_CATALOG, null, null)), configurable = false,
            ),
        )

        /**
         * The addon lists as [StremioRepository.exploreAddons] shows them: [lists] are (official,
         * its addons), official first. Kept: http(s) addresses ending in manifest.json, off this
         * phone (no localhost / 127.0.0.1), with no configuration in the address (no query, no
         * path segment that is a key or a config blob: [looksLikeConfig]); one per manifest id
         * (the plainest address: fewest folders, https, shortest; official when either copy is);
         * and only addons with a movie / series / tv / channel catalog, metadata, streams or
         * subtitles. [ExploreAddon.installed] is false here: the repository fills it in.
         */
        internal fun cleanExplore(lists: List<Pair<Boolean, List<Addon>>>): List<ExploreAddon> {
            val byId = LinkedHashMap<String, ExploreAddon>()
            for ((official, addons) in lists) for (a in addons) {
                val url = plainTransport(a.manifestUrl) ?: continue
                val kinds = kindsOf(a.manifest)
                if (kinds.isEmpty()) continue
                val entry = ExploreAddon(
                    addon = if (url == a.manifestUrl) a else a.copy(manifestUrl = url),
                    official = official,
                    installed = false,
                    configurationRequired = configurationRequired(a.rawManifest),
                    configurable = a.manifest.configurable,
                    kinds = kinds,
                )
                val have = byId[a.manifest.id]
                byId[a.manifest.id] = when {
                    have == null -> entry
                    PLAINEST.compare(url, have.addon.manifestUrl) < 0 -> entry.copy(official = official || have.official)
                    official && !have.official -> have.copy(official = true)
                    else -> have
                }
            }
            return byId.values.toList()
        }

        /** [raw] trimmed when it is an address this app can install from as it is, else null. */
        private fun plainTransport(raw: String): String? {
            val url = raw.trim()
            // http and https only: toHttpUrlOrNull refuses every other scheme.
            val http = url.toHttpUrlOrNull() ?: return null
            val host = http.host.lowercase()
            if (host in LOCAL_HOSTS || host.startsWith("127.") || host.endsWith(".localhost")) return null
            if (http.encodedQuery != null) return null
            val segments = http.pathSegments
            if (segments.lastOrNull() != "manifest.json") return null
            val folders = segments.dropLast(1)
            if (folders.any(::looksLikeConfig)) return null
            if (http.encodedPathSegments.dropLast(1).any { '%' in it }) return null
            return url
        }

        /**
         * A path segment that carries a configuration or a key rather than naming a folder:
         * Stremio's configured addons put theirs before manifest.json (a base64 JSON "eyJ…", an
         * encoded {…}, "lang=en|…", a debrid key).
         */
        private fun looksLikeConfig(segment: String): Boolean =
            segment.length >= CONFIG_SEGMENT_LEN || segment.startsWith("eyJ") || segment.any { it in CONFIG_CHARS } ||
                (segment.length >= 16 && segment.any(Char::isDigit) && segment.any(Char::isLetter))

        /** The plainer address first: fewer folders, then https, then shorter. */
        private val PLAINEST: Comparator<String> = compareBy<String>(
            { it.substringAfter("://").count { c -> c == '/' } },
            { if (it.startsWith("https://", ignoreCase = true)) 0 else 1 },
            { it.length },
        )

        /** What an addon has for this app, as ExploreAddon.KIND_*; empty: nothing. */
        private fun kindsOf(m: Manifest): Set<String> {
            fun serves(resource: String) = m.resources.any { r ->
                r.name == resource && (r.types ?: m.types).any { it in IMPORT_TYPES }
            }
            val kinds = LinkedHashSet<String>()
            if (serves("stream")) kinds += ExploreAddon.KIND_SOURCES
            if (m.catalogs.any { it.type in IMPORT_TYPES }) kinds += ExploreAddon.KIND_CATALOGS
            if (serves("subtitles")) kinds += ExploreAddon.KIND_SUBTITLES
            if (serves("meta")) kinds += ExploreAddon.KIND_METADATA
            return kinds
        }

        /** behaviorHints.configurationRequired of a manifest as sent: it must be set up on its own site first. */
        private fun configurationRequired(raw: String?): Boolean {
            raw ?: return false
            return try {
                (JsonParser.parseString(raw).asJsonObject.get("behaviorHints") as? JsonObject)
                    ?.get("configurationRequired")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            } catch (_: Exception) {
                false
            }
        }
        private val DEFAULT_STATE = mapOf<String, Any>(
            "timeWatched" to 0, "overallTimeWatched" to 0, "timesWatched" to 0, "flaggedWatched" to 0,
            "watched" to "", "noNotif" to false, "season" to 0, "episode" to 0,
        )
        val IMPORT_TYPES = setOf(Stremio.TYPE_MOVIE, Stremio.TYPE_SERIES, Stremio.TYPE_TV, Stremio.TYPE_CHANNEL)
    }
}

/** A catalog the import can browse, with the extras it is asked with (Cinemeta's "New": genre = this year). */
data class BrowsableCatalog(val addon: Addon, val catalog: CatalogDef, val defaults: Map<String, String>)

/**
 * A catalog Discover / See all can browse. [label] is the name its Home row has
 * (Stremio.catalogGroupName); [extraDefs] its extras with their options (genres, years);
 * [defaults] what the import asks it with (needed for a catalog like "New" that must be given a year).
 */
data class DiscoverSource(
    val addon: Addon,
    val catalog: CatalogDef,
    val label: String,
    val extraDefs: List<ExtraDef>,
    val defaults: Map<String, String> = emptyMap(),
)

/** One search catalog's answer. [Failed]: it didn't answer, even asked twice. That is NOT "nothing found". */
sealed interface SearchAnswer {
    data class Ok(val addonName: String, val items: List<MetaPreview>) : SearchAnswer
    data class Failed(val addonName: String) : SearchAnswer
}

/** Every search catalog's answers, merged. [asked] catalogs were asked; [failed] of them didn't answer. */
data class SearchOutcome(val items: List<MetaPreview>, val asked: Int, val failed: Int)

/**
 * How an automatic pick went (StremioRepository.autoPickOutcome). [stream]: what to play, null when
 * nothing was picked. [addons]: the stream addons asked (0 = no installed addon serves this title:
 * "add a stream addon" is the honest thing to say only then). [failed]: those that didn't answer,
 * even asked twice. [empty]: those that answered with nothing playable. A pick can end before
 * every addon answered (the remembered source came back, or the grace after the first playable
 * answer ran out), so failed + empty never says how many had sources.
 */
data class PickOutcome(val stream: StreamItem?, val addons: Int, val failed: Int, val empty: Int, val needsChoice: Boolean = false) {
    /** Every stream addon failed: offline, or the addons are down (a Retry, not "no sources"). */
    val allFailed: Boolean get() = addons > 0 && failed == addons
}

/**
 * One addon of Stremio's addon lists (StremioRepository.exploreAddons). [official]: on Stremio's
 * Official list. [installed]: its manifest id is already in this profile. [configurationRequired]:
 * it must be set up on its own site before it can be installed (Configure, not Install).
 * [configurable]: it can be set up, but works as it is. [kinds]: what it has for this app, of
 * [KIND_SOURCES], [KIND_CATALOGS], [KIND_SUBTITLES], [KIND_METADATA] (never empty).
 */
data class ExploreAddon(
    val addon: Addon,
    val official: Boolean,
    val installed: Boolean,
    val configurationRequired: Boolean,
    val configurable: Boolean,
    val kinds: Set<String>,
) {
    companion object {
        const val KIND_SOURCES = "sources"
        const val KIND_CATALOGS = "catalogs"
        const val KIND_SUBTITLES = "subtitles"
        const val KIND_METADATA = "metadata"
    }
}

/**
 * The metas held in memory, least recently used out first, by weight (1 + episodes) rather than
 * count: one talk show's meta is thousands of episodes. [onEvict] hears each key dropped.
 * [putIfAbsent] keeps ConcurrentHashMap's contract (the meta already there, the very same object,
 * or null once the new one is in): StremioRepository.refreshedMeta tells copies apart by identity.
 */
private class MetaMemory(private val capacity: Int, private val onEvict: (String) -> Unit) {
    private val map = LinkedHashMap<String, Meta>(64, 0.75f, true)
    private var weight = 0L

    @Synchronized
    operator fun get(key: String): Meta? = map[key]

    @Synchronized
    operator fun set(key: String, meta: Meta) {
        map.put(key, meta)?.let { weight -= weigh(it) }
        weight += weigh(meta)
        trim(keep = key)
    }

    @Synchronized
    fun putIfAbsent(key: String, meta: Meta): Meta? {
        map[key]?.let { return it }
        set(key, meta)
        return null
    }

    /** Drops the oldest until under [capacity]; never [keep], the one just put (even when it alone is heavier). */
    private fun trim(keep: String) {
        val entries = map.entries.iterator()
        while (weight > capacity && entries.hasNext()) {
            val e = entries.next()
            if (e.key == keep) continue
            entries.remove()
            weight -= weigh(e.value)
            onEvict(e.key)
        }
    }

    private fun weigh(meta: Meta) = 1L + meta.videos.size
}
