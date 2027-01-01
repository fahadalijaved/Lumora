package com.fahadali.lumora.data.sync

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.plugins.Plugins
import com.fahadali.lumora.work.RefreshScheduler
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

/**
 * Phone and TV in sync (the owner, 2026-12-26), as the app uses it. The TV ([tv]) listens while Lumora is open there; the phone
 * calls it when Lumora comes to the front, every minute while it is, and once more as it goes. Without a paired device nothing
 * of this runs, and nothing of it ever leaves the home network.
 */
class SyncHub(private val app: LumoraApp, val tv: Boolean) {
    enum class How { IDLE, WORKING, AWAY }

    val peers = SyncPeers(app.secrets)
    private val finder = SyncFinder(app)
    private val ids = SyncIds(app.getSharedPreferences("sync_ids", Context.MODE_PRIVATE))

    val me: SyncMe by lazy {
        // Kept with the keys: a phone set up from another one's backup is a device of its own.
        val id = app.secrets.getString(KEY_ME, null) ?: ((if (tv) "0" else "1") + SyncPeers.hex(ByteArray(16).also(SecureRandom()::nextBytes))).also {
            app.secrets.edit().putString(KEY_ME, it).commit()
        }
        val called = runCatching { Settings.Global.getString(app.contentResolver, "device_name") }.getOrNull()
        SyncMe(id, called?.trim()?.ifEmpty { null } ?: Build.MODEL ?: "Lumora")
    }

    private val talk by lazy {
        SyncTalk(
            // The logins are in it: where no backup looks.
            File(app.noBackupFilesDir, "sync/ledger.json"), me.id,
            listOf(
                ListsArea(app, ids) { RefreshScheduler.refreshNow(app, it, replace = true) }, PluginsArea(app.wrongVideos) { Plugins.store },
                ProfilesArea(app, ids), FavouritesArea(app, ids), WatchingArea(app, ids),
            ),
        )
    }
    private val caller by lazy { SyncCaller(me, peers, talk) }

    /** Moves on whenever a paired device came, went or was talked to: the pages read [peers] again. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    /** How it is with each paired TV right now, by its id. */
    private val _how = MutableStateFlow<Map<String, How>>(emptyMap())
    val how: StateFlow<Map<String, How>> = _how.asStateFlow()

    // ── The TV ──

    /** What the TV's code page shows: null, no page. */
    data class Shown(val number: String?, val invite: SyncInvite?, val paired: SyncPeer? = null)

    private val _shown = MutableStateFlow<Shown?>(null)
    val shown: StateFlow<Shown?> = _shown.asStateFlow()

    /** Set by the TV app: plays what a phone sent, and says what is playing. */
    @Volatile var player: Player? = null

    interface Player {
        fun play(what: JsonObject): Boolean
        fun playing(): String
    }

    private val listener by lazy {
        SyncListener(me, peers, talk, events = object : SyncListener.Events {
            override fun number(number: String?) { _shown.value = _shown.value?.copy(number = number) }
            override fun paired(peer: SyncPeer) {
                _shown.value = _shown.value?.copy(paired = peer)
                _version.value++
            }
            override fun synced(peer: SyncPeer) { _version.value++ }
            override fun play(what: JsonObject) = player?.play(what) == true
            override fun playing() = player?.playing().orEmpty()
            override fun unlock(id: String, lock: String) = opened(id, lock)
        })
    }

    /** The page with the code opens. False: no home network to be found on. */
    fun invite(): Boolean {
        val host = address() ?: return false
        listener.start()
        val (secret, number) = listener.invite()
        _shown.value = Shown(number, SyncInvite(host, listener.port, secret))
        finder.show(me, listener.port, open = true)
        return true
    }

    fun uninvite() {
        listener.uninvite()
        _shown.value = null
        if (front && peers.all().isNotEmpty()) finder.show(me, listener.port, open = false) else rest()
    }

    // A profile's PIN is asked on the TV: a paired phone can open it (the owner, 2026-12-27).

    private class Asked(val id: String, val profile: Long, val open: () -> Unit)
    @Volatile private var asking: Asked? = null

    /** The PIN of [profile] is asked here. [open], on the main thread: a phone opened it. Returns what ends the question. */
    fun askPhones(profile: Long, open: () -> Unit): () -> Unit {
        val mine = Asked(SyncPeers.hex(ByteArray(16).also(SecureRandom()::nextBytes)), profile, open)
        asking = mine
        app.appScope.launch(Dispatchers.IO) {
            val owner = ownerOf(profile) ?: return@launch
            val lock = app.profileLock.carried(profile) ?: return@launch
            synchronized(this@SyncHub) { if (asking === mine) listener.asks.value = SyncAsk(mine.id, owner, SyncAsk.proof(mine.id, lock)) }
        }
        return { over(mine) }
    }

    /** False: it was over already. */
    @Synchronized private fun over(a: Asked): Boolean {
        if (asking !== a) return false
        asking = null
        listener.asks.value = SyncAsk.NONE
        return true
    }

    private fun opened(id: String, lock: String): Boolean {
        val a = asking?.takeIf { it.id == id } ?: return false
        if (app.profileLock.carried(a.profile) != lock || !over(a)) return false
        app.appScope.launch(Dispatchers.Main) { a.open() }
        return true
    }

    private fun rest() {
        finder.hide()
        listener.stop()
    }

    private fun address(): String? = demo()?.host ?: runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .flatMap { it.inetAddresses.asSequence() }.filterIsInstance<Inet4Address>().map { it.hostAddress.orEmpty() }.firstOrNull(SyncInvite::atHome)
    }.getOrNull()

    // ── In front, and not ──

    @Volatile private var front = false
    private var beat: Job? = null
    private val lastLook = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun onFront() {
        front = true
        beat?.cancel()
        beat = app.appScope.launch(Dispatchers.IO) {
            // Nobody paired: nothing to do, now or in a minute.
            if (peers.all().isEmpty()) return@launch
            if (tv) {
                listener.start()
                finder.show(me, listener.port, open = false)
                // What changes here is written down when it does: the phone may ask hours later.
                while (isActive) {
                    delay(EVERY_MS)
                    talk.note(SyncPeer.AREAS)
                }
            }
            // The TV may be asking for a PIN this very moment.
            else for (p in peers.all()) if (p.tv) launch { listenTo(p.id) }
            // Not in the way of the first screen.
            delay(START_MS)
            while (isActive) {
                syncAll()
                delay(EVERY_MS)
            }
        }
    }

    fun onAway() {
        front = false
        beat?.cancel()
        _asked.value = null
        if (tv) {
            _shown.value = null
            app.appScope.launch(Dispatchers.IO) {
                if (peers.all().isNotEmpty()) talk.note(SyncPeer.AREAS)
                if (!front) rest()
            }
        } else if (peers.all().isNotEmpty()) app.appScope.launch(Dispatchers.IO) { syncAll() }
    }

    private suspend fun syncAll() {
        for (p in peers.all()) if (p.tv) {
            // Switched on again it is in step within the minute: a knock at its last address costs next to nothing. Looking
            // for it all over the network does, so that is only now and then.
            val look = SystemClock.elapsedRealtime() - (lastLook[p.id] ?: -AWAY_MS) >= AWAY_MS
            sync(p.id, look, quiet = _how.value[p.id] == How.AWAY)
        }
    }

    // ── The phone ──

    /** [tv] asks for the PIN of [profile] (this phone's own id of it, called [name]). */
    data class TvAsk(val tv: SyncPeer, val id: String, val profile: Long, val name: String)

    private val _asked = MutableStateFlow<TvAsk?>(null)
    val asked: StateFlow<TvAsk?> = _asked.asStateFlow()

    /** Hears what the TV asks for as long as Lumora is in front. One that is off, or too old for this, is tried again now and then. */
    private suspend fun listenTo(id: String) {
        var seen = ""
        while (true) {
            val from = SystemClock.elapsedRealtime()
            val a = try { caller.waits(id, seen) } catch (e: IOException) { null }
            currentCoroutineContext().ensureActive()
            val same = a != null && a.id == seen
            seen = a?.id.orEmpty()
            if (!same) {
                val tv = peers.get(id) ?: return
                val ask = if (a == null || a.id.isEmpty()) null else playlistOf(a.owner)
                    // The same lock here: else its PIN would be another one.
                    ?.takeIf { p -> app.profileLock.carried(p)?.let { SyncAsk.proof(a.id, it) } == a.proof }
                    ?.let { p -> app.repository.getPlaylist(p)?.let { TvAsk(tv, a.id, p, it.name) } }
                if (ask != null) _asked.value = ask else if (_asked.value?.tv?.id == id) _asked.value = null
            }
            if (a == null) delay(AGAIN_MS) else if (same && SystemClock.elapsedRealtime() - from < SHORT_MS) delay(SHORT_MS)
        }
    }

    /** Opens it there. False: the TV isn't asking any more, or is gone. */
    suspend fun unlock(a: TvAsk): Boolean {
        val lock = app.profileLock.carried(a.profile) ?: return false
        return try { caller.unlock(a.tv.id, a.id, lock) } catch (e: IOException) { false }
    }

    fun nearby() = demo()?.let { kotlinx.coroutines.flow.flowOf(it) } ?: finder.tvs()

    /** A test's TV, where there is no home network (debug builds, `cache/sync-demo.txt`: id, name, address and port, a line each). */
    private fun demo(): SyncFound? = if (!com.fahadali.lumora.BuildConfig.DEBUG) null
    else runCatching { File(app.cacheDir, "sync-demo.txt").readLines() }.getOrNull()?.takeIf { it.size >= 4 }?.let { SyncFound(it[0], it[1], it[2], it[3].toInt(), open = true) }

    suspend fun pair(invite: SyncInvite): SyncPeer = paired(caller.pair(invite))

    suspend fun pair(tv: SyncFound, number: String): SyncPeer = paired(caller.pair(tv.host, tv.port, number))

    private suspend fun paired(peer: SyncPeer): SyncPeer {
        _version.value++
        app.appScope.launch {
            sync(peer.id)
            // The first one: from now on every minute.
            if (front) onFront()
        }
        return peer
    }

    /** True: both are the same now. */
    suspend fun sync(id: String, look: Boolean = true, quiet: Boolean = false): Boolean {
        // One that was away isn't said to be busy every minute.
        if (!quiet) _how.value += id to How.WORKING
        val ok = there(id, look) {
            val left = caller.sync(id)
            if (left > 0) Log.i(TAG, "sync: $left things later")
            true
        } ?: false
        _how.value += id to if (ok) How.IDLE else How.AWAY
        _version.value++
        return ok
    }

    /** What each paired TV is doing; null: off or away. */
    suspend fun playing(id: String): String? = there(id) { caller.playing(id) ?: throw IOException("away") }

    suspend fun play(id: String, what: JsonObject): Boolean = there(id) { caller.play(id, what) } ?: false

    /** What [playlistId] is called between the devices, and which of this device's playlists or profiles [owner] is. */
    suspend fun ownerOf(playlistId: Long): String? = owners().entries.firstOrNull { it.value.id == playlistId }?.key

    suspend fun playlistOf(owner: String): Long? = owners()[owner]?.id

    private suspend fun owners() =
        ids.lists(app.database.playlists().getAll()) + app.syncProfiles(ids)

    /** A title for [send]. [at], [of]: where it was left; [stream]: the source it plays from (none: the TV looks for one). */
    data class Title(
        val playlistId: Long, val url: String, val kind: String, val title: String, val line: String?, val poster: String?,
        val at: Long = 0, val of: Long = 0, val stream: com.fahadali.lumora.data.stremio.StreamItem? = null,
    )

    /** "Play on that device": true, it plays there. */
    suspend fun send(id: String, t: Title): Boolean {
        val owner = ownerOf(t.playlistId) ?: return false
        return play(id, JsonObject().apply {
            addProperty("owner", owner)
            addProperty("url", t.url)
            addProperty("kind", t.kind)
            addProperty("title", t.title)
            addProperty("line", t.line.orEmpty())
            t.poster?.let { addProperty("poster", it) }
            addProperty("at", t.at)
            addProperty("of", t.of)
            t.stream?.let { addProperty("stream", com.google.gson.Gson().toJson(it)) }
        })
    }

    fun share(id: String, area: String, on: Boolean) {
        peers.change(id) { it.copy(share = if (on) it.share + area else it.share - area) }
        _version.value++
        if (on) app.appScope.launch { sync(id) }
    }

    suspend fun remove(id: String) {
        if (tv) peers.remove(id) else caller.remove(id)
        _how.value -= id
        _version.value++
        if (tv && peers.all().isEmpty() && _shown.value == null) rest()
    }

    /** [block], where the TV was last, else where it is found now. Null: it isn't there. */
    private suspend fun <T> there(id: String, look: Boolean = true, block: suspend () -> T): T? {
        try {
            return block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Another address since then, or off; or something else answers at the old one (NotPaired).
        }
        if (!look) return null
        lastLook[id] = SystemClock.elapsedRealtime()
        val was = peers.get(id) ?: return null
        val at = finder.find(id) ?: return null
        if (at.host == was.host && at.port == was.port) return null
        peers.change(id) { it.copy(host = at.host, port = at.port) }
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Anybody can say they are this TV: an address that didn't prove it isn't kept.
            peers.change(id) { it.copy(host = was.host, port = was.port) }
            null
        }
    }

    /** One of this phone's own addresses: a link to it is another app's, never a TV's. */
    fun isMine(host: String): Boolean = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence().flatMap { it.inetAddresses.asSequence() }.any { it.hostAddress?.substringBefore('%') == host }
    }.getOrDefault(false)

    private companion object {
        const val TAG = "Lumora"
        const val KEY_ME = "sync_me"
        const val START_MS = 4_000L
        const val EVERY_MS = 60_000L
        const val AGAIN_MS = 10_000L
        const val SHORT_MS = 1_000L
        const val AWAY_MS = 5 * 60_000L
    }
}
