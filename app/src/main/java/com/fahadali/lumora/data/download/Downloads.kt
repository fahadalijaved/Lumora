package com.fahadali.lumora.data.download

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Environment
import android.util.Log
import com.fahadali.lumora.app
import com.fahadali.lumora.data.AirDates
import com.fahadali.lumora.data.EpisodeOrder
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.data.stremio.Video
import com.fahadali.lumora.data.torrent.TorrentEngine
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException

/** One download: a direct link (debrid / https) or a torrent file. */
data class DownloadItem(
    val id: String,
    val title: String,
    val subtitle: String?,
    val poster: String?,
    /** Direct link, or null for torrents. */
    val url: String?,
    val headers: Map<String, String>? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val trackers: List<String>? = null,
    /** Where it's written (known for direct links from the start; for torrents once metadata arrives). */
    val path: String? = null,
    val total: Long = 0,
    val done: Long = 0,
    val state: State = State.QUEUED,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** HTTP segments still to fetch: [start, end] inclusive, resumed from where they stopped. */
    val segments: List<LongArray>? = null,
    /**
     * The bytes are on disk and the file is complete. Set the moment the .part is renamed, so a
     * later step failing (moving it to the chosen folder) can never start the download again —
     * that deleted the finished file and fetched the whole thing a second time.
     */
    val downloaded: Boolean = false,
    /** Something the user should know about a finished download ("couldn't move it to ..."). */
    val notice: String? = null,
    // ── Which title it is (W2-F): watching it counts as watching that title ──
    // (Nullable, every one: older saved lists have none of them, and Gson fills a missing field
    // with null whatever its Kotlin type says.)
    /** The title's own key ("stremio:series:tt…:1:3"): its resume point, tick and sync. */
    val progressKey: String? = null,
    /** Its playlist / Stremio profile (resume points and ticks are per profile). */
    val playlistId: Long? = null,
    /** Its movie / series row, to reopen from Continue watching. */
    val detailsChannelId: Long? = null,
    /** Why it failed ([ErrorKind]), for words the user can act on. */
    val errorKind: String? = null,
    /**
     * At most this many connections at once (null: [Downloads.PARALLEL]). Xtream providers allow
     * one or two per account: four ranged ones got 403 / 509, or knocked live TV off.
     */
    val connections: Int? = null,
    // Which show and episode (Downloads groups a season as one show, in order). Null: a film, or
    // a download from before these were kept (read from its key then, see Downloads.episodeOf).
    val showKey: String? = null,
    val showTitle: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    // ── Smart downloads and show cards (R2-06). Nullable too, for the same reason. ──
    /** The addon the source came from and its binge group: the next episode comes out of the same pack. */
    val addonName: String? = null,
    val bingeGroup: String? = null,
    /** An episode's own 16:9 picture (the show view in Downloads). */
    val still: String? = null,
    /** "Download now" on mobile data: this one doesn't wait for Wi-Fi ([Downloads.KEY_WIFI_ONLY]). */
    val wifiOverride: Boolean? = null,
    /**
     * When its title was first seen ticked watched (Delete watched downloads counts from here).
     * [Downloads.PRE_WATCHED]: it was ticked already when it was downloaded (a film saved to see
     * again is not deleted for it).
     */
    val watchedAt: Long? = null,
    /** Download the next episode has looked at this one since it was ticked (it doesn't look twice). */
    val nextChecked: Boolean? = null,
    // ── The file it should be (W6-DLFIX). Nullable with defaults: older downloads.json files read back. ──
    /**
     * The size the addon advertised ([DownloadItem.advertisedBytes]: behaviorHints.videoSize, else
     * its title's "💾 2.1 GB"): a file under a quarter of it is not the title ([DownloadGate]).
     */
    val expectedBytes: Long? = null,
    /**
     * The link after its redirects: a Stremio download's segments go there. Any wrong answer from
     * it (an expired redirect: 404, 5xx, a page) goes back to [url] before it counts as a failure,
     * and an Xtream run always starts from [url] ([DirectFetch]).
     */
    val finalUrl: String? = null,
    /** What the server said it is (a page or a playlist never becomes the file). */
    val contentType: String? = null,
    /** The validators the probe saw: an answer with others is another file (start again). */
    val etag: String? = null,
    val lastModified: String? = null,
    /**
     * When and on which kind of network ("wifi", "cellular"…) the source was picked: a Stremio
     * link picked long ago or elsewhere is picked again before it starts (debrid links are made
     * for the network they're asked on; W6-DLFIX).
     */
    val pickedAt: Long? = null,
    val pickedOn: String? = null,
    /** An error clip was already answered by picking again once (it isn't picked a second time). */
    val repicked: Boolean? = null,
) {
    enum class State { QUEUED, RUNNING, PAUSED, DONE, FAILED }

    /** Why a download failed. */
    enum class ErrorKind {
        /** The link answered 401 / 403 / 404 / 410: debrid links expire. Another source, not a retry. */
        LINK_EXPIRED,
        /** A torrent nobody is sharing right now. */
        NO_PEERS,
        /** The connection, after every retry. */
        NETWORK,
        /** No room left on the phone. */
        STORAGE_FULL,
        /**
         * The link gave a few MB, not a film: addons answer a dead link with a short error video
         * ("IP doesn't match", "not found"; see ErrorClip). Another source, not a retry.
         */
        ERROR_CLIP,
        /**
         * An IPTV (Xtream) link answered with something that isn't the title (a page, a few MB, a
         * clip): there is no other source to choose, so Retry (W6-DLFIX).
         */
        BAD_FILE,
        /** It was downloaded, and the file is gone from the phone (W6-DLFIX: no longer "Downloaded"). */
        MISSING,
    }

    companion object {
        /**
         * A download of source [s] for the title [key]: its resume point, tick and profile go with
         * it. (The id starts with the key: older downloads are read the same way, see [key].)
         * The source's addon and binge group are kept, so the next episode can come out of the
         * same pack; [still] is an episode's picture.
         */
        fun of(
            s: com.fahadali.lumora.data.stremio.StreamItem, title: String, subtitle: String?, poster: String?,
            key: String, playlistId: Long?, detailsChannelId: Long?,
            still: String? = null,
        ): DownloadItem {
            val info = com.fahadali.lumora.data.stremio.StreamInfo.of(s)
            val ep = Downloads.episodeKey(key)
            return DownloadItem(
                id = key + "|" + (s.infoHash?.let { "$it:${s.fileIdx}" } ?: s.url),
                title = title,
                subtitle = listOfNotNull(subtitle, info.quality, info.size).joinToString(" · ").ifEmpty { null },
                poster = poster,
                url = s.url.takeIf { s.direct },
                headers = s.headers.takeIf { it.isNotEmpty() },
                infoHash = s.infoHash.takeIf { s.torrent },
                fileIdx = s.fileIdx,
                trackers = s.trackers,
                progressKey = key,
                playlistId = playlistId?.takeIf { it > 0 },
                detailsChannelId = detailsChannelId?.takeIf { it > 0 },
                showKey = ep?.first,
                showTitle = title.substringBefore(" · ").takeIf { ep != null && " · " in title },
                season = ep?.second,
                episode = ep?.third,
                addonName = s.addonName.takeIf { it.isNotBlank() },
                bingeGroup = s.bingeGroup?.takeIf { it.isNotBlank() },
                still = still?.takeIf { it.isNotBlank() },
                expectedBytes = advertisedBytes(s),
            )
        }

        /**
         * The size of [s]'s file as its addon gives it: behaviorHints.videoSize (the file's exact
         * size) first. The "💾 45 GB" read from its text only without one: some addons print the
         * torrent's or the season pack's size there, and a 2 GB episode measured against it was
         * refused as "not the title" before a byte was fetched.
         */
        fun advertisedBytes(s: com.fahadali.lumora.data.stremio.StreamItem): Long? =
            s.videoSize?.takeIf { it > 0 } ?: com.fahadali.lumora.data.stremio.StreamInfo.of(s).sizeBytes.takeIf { it > 0 }

        /** A plain link (an Xtream film or episode: its own URL, the playlist's User-Agent). */
        fun ofLink(
            url: String, title: String, subtitle: String?, poster: String?, key: String,
            playlistId: Long?, detailsChannelId: Long?, headers: Map<String, String>, connections: Int?,
            showKey: String? = null, showTitle: String? = null, season: Int? = null, episode: Int? = null,
            still: String? = null,
        ) = DownloadItem(
            id = "$key|$url",
            title = title,
            subtitle = subtitle,
            poster = poster,
            url = url,
            headers = headers.takeIf { it.isNotEmpty() },
            progressKey = key,
            playlistId = playlistId?.takeIf { it > 0 },
            detailsChannelId = detailsChannelId?.takeIf { it > 0 },
            connections = connections,
            showKey = showKey,
            showTitle = showTitle,
            season = season,
            episode = episode,
            still = still?.takeIf { it.isNotBlank() },
        )
    }

    /** A copy that exists or is on its way (a second one is refused, see [Downloads.enqueue]). */
    val isCopy: Boolean get() = state == State.QUEUED || state == State.RUNNING || state == State.PAUSED || state == State.DONE

    /** The title's key (older downloads: the first part of the id, which always started with it). */
    val key: String get() = progressKey ?: id.substringBefore('|')
    val kind: ErrorKind? get() = errorKind?.let { runCatching { ErrorKind.valueOf(it) }.getOrNull() }

    val isTorrent get() = url == null && infoHash != null
    val progress: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f

    /**
     * Failed, and fixed by choosing another source (W6-DLFIX): a Stremio download whose link
     * expired, that was an addon's error clip, or whose file is gone (its old link has long
     * expired). An IPTV title has no other source to choose: Retry.
     */
    val needsNewSource: Boolean
        get() = state == State.FAILED && Stremio.parseKey(key) != null &&
            (kind == ErrorKind.LINK_EXPIRED || kind == ErrorKind.ERROR_CLIP || kind == ErrorKind.MISSING)

    /** Failed, and Retry may fix it (the network, no peers, a full phone, any IPTV failure). */
    val canRetry: Boolean get() = state == State.FAILED && !needsNewSource
}

/** What [Downloads.enqueueResult] did with a download (W6-DLFIX). */
enum class EnqueueResult {
    /** A new download, at the end of the queue. */
    ADDED,
    /** The same source had failed: it starts again (in place, at the end of the queue). */
    RETRIED,
    /** This profile already has the title downloaded. */
    ALREADY_HERE,
    /** This profile's copy is queued, running or paused. */
    ON_ITS_WAY,
}

/**
 * What one look at the ticks does to the finished downloads ([Downloads.tickPlan], pure; the
 * repository applies it). Ids, all of them.
 */
internal data class TickPlan(
    /** Ticked, seen for the first time now: their [DownloadItem.watchedAt] becomes now. */
    val seen: List<String> = emptyList(),
    /** Unticked again: their watchedAt and nextChecked are cleared (a new tick counts afresh). */
    val cleared: List<String> = emptyList(),
    /** Watched a day ago or more, with Delete watched downloads on: they go. */
    val delete: List<String> = emptyList(),
    /** A ticked Stremio episode whose next one hasn't been looked for: look now. */
    val next: List<String> = emptyList(),
    /**
     * Ticked, and there is nothing to look for (Download the next episode off, a film, an IPTV
     * episode): marked as looked at, so turning the setting on later doesn't fetch old ones.
     */
    val looked: List<String> = emptyList(),
) {
    val isEmpty get() = seen.isEmpty() && cleared.isEmpty() && delete.isEmpty() && next.isEmpty() && looked.isEmpty()
}

/** What [Downloads.planEnqueue] decided (pure): the new list, and the old rows whose files go. */
internal data class EnqueuePlan(
    val result: EnqueueResult,
    val items: List<DownloadItem>,
    /** FAILED rows of the same title (another source) that the new one replaces: job cancelled, .part deleted. */
    val replaced: List<DownloadItem> = emptyList(),
    /** The retried row as it was, when its old file can't be resumed (deleted). */
    val discarded: DownloadItem? = null,
) {
    val changed get() = result == EnqueueResult.ADDED || result == EnqueueResult.RETRIED
}

/**
 * Download on Wi-Fi only's view of the network (W6-DLFIX, root cause 7), pure: "no network" is
 * unknown (ignored, the last value stays), and what runs is held only once a metered default
 * network has lasted [graceMs] (a Wi-Fi blip used to stop every download until Lumora was opened).
 */
internal class WifiHold(private val graceMs: Long, initial: Boolean) {
    var metered: Boolean = initial
        private set
    private var meteredAt: Long? = null

    /** [changed]: [metered] flipped; [cancelWaiting]: it is unmetered now (the waiting notice goes). */
    data class Step(val changed: Boolean, val cancelWaiting: Boolean)

    fun report(metered: Boolean?, now: Long): Step {
        if (metered == null || metered == this.metered) return Step(false, false)
        this.metered = metered
        meteredAt = if (metered) now else null
        return Step(true, cancelWaiting = !metered)
    }

    /** Metered for the whole grace period: hold what runs now. */
    fun holdDue(now: Long): Boolean = metered && (meteredAt?.let { now - it >= graceMs } ?: true)

    /** Turned metered less than the grace period ago: the service stays up, Wi-Fi may come back. */
    fun settling(now: Long): Boolean = metered && meteredAt?.let { now - it < graceMs } == true
}

/**
 * Nuvio-style downloads. Direct links are fetched over up to [PARALLEL] ranged connections that
 * resume from the last byte after pauses, network drops or app restarts (with retries, so a stalled
 * connection never hangs the download). Torrents download the chosen file through the built-in
 * engine. State is kept in a small JSON file; [DownloadService] keeps this running in the background.
 *
 * The queue runs oldest first (a season arrives E1, E2, E3), at most [MAX_ACTIVE] at a time and
 * never two one-connection (Xtream) downloads of the same account at once ([nextToRun]). Smart
 * downloads (Settings › Downloads, R2-06): on a metered network with [KEY_WIFI_ONLY] on, queued
 * ones wait ("Waiting for Wi-Fi", unless the user said Download now) and running ones are held;
 * [KEY_DELETE_WATCHED] deletes a finished one a day after its title is ticked; [KEY_NEXT_EPISODE]
 * downloads a ticked episode's next one, on Wi-Fi, at most [NEXT_AHEAD] ahead per show.
 *
 * The network is followed here, once for the whole process (not only while [DownloadService]
 * runs): the rows, the waiting notice and the queue all read the same [metered], and the service
 * can stop itself while everything only waits for Wi-Fi.
 *
 * W6-DLFIX: a direct download is DONE only when [DownloadGate] says the file is the whole title
 * ([DirectFetch]); a DONE row whose file is gone becomes FAILED MISSING ([verifyFiles]); a failed
 * one asked for again starts again ([enqueueResult]); torrents keep their own handles per file
 * ([TorrentEngine], [com.fahadali.lumora.data.torrent.TorrentOwners]).
 */
class Downloads(
    private val context: Context,
    private val http: OkHttpClient,
    private val torrents: () -> TorrentEngine,
    private val scope: CoroutineScope,
    /** The torrent engine only if something started it: pausing or deleting never loads libtorrent. */
    private val torrentsIfStarted: () -> TorrentEngine? = { null },
) {
    private val gson = Gson()
    private val store = File(context.filesDir, "downloads.json")
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    /** Bytes per second, per item (live). */
    private val _speeds = MutableStateFlow<Map<String, Long>>(emptyMap())
    val speeds: StateFlow<Map<String, Long>> = _speeds.asStateFlow()

    private val _events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** A download finished or failed (W6-DLFIX: for pages that say so themselves, see [DownloadNoticeHost]). */
    val events: SharedFlow<DownloadEvent> = _events.asSharedFlow()

    /** Touched from the UI (pause / resume / delete) and from the queue at the same time. */
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    /** Movies folder in the app's own storage (no permission needed; visible in Files › Android › data). */
    /**
     * Where a download is written while it runs: the app's INTERNAL files, never
     * getExternalFilesDir. Android/data is served by MediaProvider's FUSE daemon, so every open()
     * of a file there goes through it - and on 2026-12-20 a ~600 MB torrent (libtorrent
     * preallocates the whole file and reopens it constantly through its file pool) made
     * MediaProvider abort in pf_open, "Check failed: active_nodes_.find(node) !=
     * active_nodes_.end()", five times in 26 seconds. Android's watchdog then rolled back a staged
     * install and REBOOTED the phone (sys.boot.reason = reboot,rollback_staged_install). Lumora
     * itself never crashed; it was simply the workload that found the bug.
     *
     * Internal storage is on the same partition, so this costs no space - only the FUSE layer. A
     * finished download still goes to the folder the user picked ([exportToChosenFolder]), in one
     * sequential copy, which is a single open instead of thousands.
     */
    val dir: File get() = File(context.filesDir, "Lumora").apply { mkdirs() }

    /** Where downloads were written before 2026-12-20. Their files still play from their own path. */
    private val legacyDir: File get() = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, "Lumora")

    /** The settings (Settings › Downloads) and this class's own small notes (not settings). */
    private val prefs: SharedPreferences = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
    private val notes: SharedPreferences = context.getSharedPreferences(NOTES_FILE, Context.MODE_PRIVATE)

    private val netLock = Any()
    private val hold = WifiHold(WIFI_HOLD_GRACE_MS, readMetered() ?: true)
    private val _metered = MutableStateFlow(hold.metered)
    /** On mobile data (or another metered network) right now. No network keeps the last value. */
    val metered: StateFlow<Boolean> = _metered.asStateFlow()
    /** The hold that waits out [WIFI_HOLD_GRACE_MS] after the network turned metered. */
    @Volatile private var holdJob: Job? = null

    private val _wifiOnly = MutableStateFlow(prefs.getBoolean(KEY_WIFI_ONLY, true))
    /** Settings › Downloads › Download on Wi-Fi only (on unless turned off). */
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    private var lastSave = 0L

    /** Held strongly: SharedPreferences keeps its listeners in a weak map. */
    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> onSetting(key) }

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) = networkChanged(caps)
        override fun onLost(n: Network) = networkChanged(readMetered())
    }

    /** Finished since the last "downloaded" notice: one notice for a batch, not one per file. */
    private val finished = ArrayList<DownloadItem>()

    /** One look at the ticks at a time ([tidy]); the next-episode searches running, by item id. */
    private val tidyLock = Mutex()
    private val lookingForNext: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Direct links, start to finish (the gate included): rows and the device through [Downloads]. */
    private val direct = DirectFetch(http, { dir }, object : DirectFetch.Host {
        override fun get(id: String) = this@Downloads.get(id)
        override fun update(id: String, change: (DownloadItem) -> DownloadItem) = this@Downloads.update(id, change)
        override fun saveNow() = save(force = true)
        override fun speed(id: String, bytesPerSecond: Long) { _speeds.value = _speeds.value + (id to bytesPerSecond) }
        override suspend fun durationOf(file: File): Long? = readDuration(file)
        override suspend fun lastRunOf(item: DownloadItem): Long? = lastRun(item)
        override suspend fun pause(ms: Long) = delay(ms)
    })

    init {
        prefs.registerOnSharedPreferenceChangeListener(settingsListener)
        runCatching {
            context.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(network)
        }.onFailure { Log.w(TAG, "downloads: can't follow the network", it) }
        // "N downloads waiting for Wi-Fi" in the shade while the queue can't go on by itself.
        scope.launch {
            combine(
                items.map { list -> list.count { it.state == DownloadItem.State.QUEUED && it.wifiOverride != true } }.distinctUntilChanged(),
                _metered, _wifiOnly,
            ) { waiting, metered, wifiOnly -> Triple(waiting, metered, wifiOnly) }
                .distinctUntilChanged()
                .collect { (waiting, metered, wifiOnly) ->
                    when {
                        waiting == 0 || !wifiOnly || !metered -> DownloadService.cancelWaiting(context)
                        else -> DownloadService.showWaiting(context, waiting)
                    }
                }
        }
        // The ticks: on app start (the first value) and whenever one changes (finishing an
        // episode in the player): Delete watched downloads and Download the next episode.
        scope.launch(Dispatchers.IO) {
            context.app.watchedStores.version.collect { safeTidy() }
        }
        // A finished download whose file is gone is no longer "Downloaded" (nor blocks a new one).
        verifyFiles()
    }

    private fun load(): List<DownloadItem> = runCatching {
        if (!store.exists()) return emptyList()
        gson.fromJson<List<DownloadItem>>(store.readText(), object : TypeToken<List<DownloadItem>>() {}.type).orEmpty()
            // A download that was running when the app died continues from where it was.
            .map { if (it.state == DownloadItem.State.RUNNING) it.copy(state = DownloadItem.State.QUEUED) else it }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun update(id: String, change: (DownloadItem) -> DownloadItem) {
        _items.value = _items.value.map { if (it.id == id) change(it) else it }
        save()
    }

    @Synchronized
    private fun save(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSave < 1500) return
        lastSave = now
        runCatching {
            val tmp = File(store.path + ".tmp")
            tmp.writeText(gson.toJson(_items.value))
            tmp.renameTo(store)
        }
    }

    fun get(id: String) = _items.value.firstOrNull { it.id == id }

    /**
     * Adds a download and starts the queue. True: added or started again ([enqueueResult]: ADDED
     * or RETRIED); false: this profile already has the title or it is on its way.
     */
    fun enqueue(item: DownloadItem): Boolean = enqueueResult(item).let { it == EnqueueResult.ADDED || it == EnqueueResult.RETRIED }

    /**
     * Adds a download and starts the queue (W6-DLFIX). It goes to the END of the queue (the queue
     * runs oldest first): a season queued episode by episode downloads E1, E2, E3, not E10 first;
     * its createdAt is made later than every other item's, so items queued in the same
     * millisecond keep their order too. Per profile ([planEnqueue]): ALREADY_HERE / ON_ITS_WAY
     * when this profile's copy is done / queued, running or paused; RETRIED when the same source
     * had failed (it starts again in place); ADDED otherwise (a failed copy from another source
     * is replaced: its job cancelled, its .part deleted).
     */
    fun enqueueResult(item: DownloadItem): EnqueueResult {
        val picked = item.copy(pickedAt = item.pickedAt ?: System.currentTimeMillis(), pickedOn = item.pickedOn ?: networkKind())
        val plan = synchronized(this) {
            planEnqueue(_items.value, picked).also { p ->
                if (p.changed) {
                    _items.value = p.items
                    save(force = true)
                }
            }
        }
        for (old in plan.replaced) {
            jobs.remove(old.id)?.cancel()
            discardFiles(old)
        }
        plan.discarded?.let { discardFiles(it) }
        if (plan.changed) kick()
        Log.i(TAG, "enqueue ${item.key}: ${plan.result}${if (plan.replaced.isNotEmpty()) " (replaced ${plan.replaced.size})" else ""}")
        return plan.result
    }

    /**
     * The files of a row that goes or starts over: the .part, an unfinished target, its torrent
     * file. Never a file another row still names ([sharesFile]: another profile's copy of the
     * same torrent file).
     */
    private fun discardFiles(old: DownloadItem) {
        val shared = sharesFile(_items.value, old)
        stopTorrentFile(old, deleteFiles = true, caller = "replaced")
        if (shared) {
            Log.i(TAG, "download ${old.id}: its file is another download's too; kept")
            return
        }
        old.path?.takeIf { !it.startsWith("content://") }?.let { p ->
            File("$p.part").delete()
            if (old.state != DownloadItem.State.DONE) File(p).delete()
        }
    }

    /**
     * [item]'s torrent file leaves the engine ([TorrentEngine.stopDownload]), deleted only when
     * [deleteFiles] and no other row names it ([sharesFile]). Not at all while another row's
     * download of the same file runs: the engine keeps one record per file, and it is that row's.
     */
    private fun stopTorrentFile(item: DownloadItem, deleteFiles: Boolean, caller: String) {
        val h = item.infoHash ?: return
        val items = _items.value
        val runsElsewhere = items.any { o ->
            o.id != item.id && o.state == DownloadItem.State.RUNNING && o.isTorrent && o.infoHash.equals(h, ignoreCase = true) &&
                (o.fileIdx == null || o.fileIdx == item.fileIdx)
        }
        if (runsElsewhere) return
        runCatching { torrentsIfStarted()?.stopDownload(h, item.fileIdx, deleteFiles = deleteFiles && !sharesFile(items, item), caller = caller) }
    }

    /** The download of [key] (a title's key) that matters most (done, then running, …), as it changes. */
    fun stateFor(key: String): kotlinx.coroutines.flow.Flow<DownloadItem?> = items
        .map { list -> list.filter { it.key == key }.minByOrNull { STATE_ORDER.indexOf(it.state) } }
        .distinctUntilChanged()

    /**
     * [stateFor], in one profile (P44): [playlistId]'s own download of [key], or one from before
     * downloads had a profile ([isFor]). Another profile's copy of the same title isn't this
     * profile's to play.
     */
    fun stateFor(playlistId: Long, key: String): kotlinx.coroutines.flow.Flow<DownloadItem?> = items
        .map { list -> list.filter { it.key == key && isFor(it, playlistId) }.minByOrNull { STATE_ORDER.indexOf(it.state) } }
        .distinctUntilChanged()

    /** [playlistId]'s downloads (its own and everyone's older ones, see [isFor]), as they change. */
    fun itemsFor(playlistId: Long): kotlinx.coroutines.flow.Flow<List<DownloadItem>> = items
        .map { list -> list.filter { isFor(it, playlistId) } }
        .distinctUntilChanged()

    /**
     * [playlistId]'s downloads in one summary (W6-DLFIX, for the shell's pill, Library, the title
     * page): counts, bytes, the fraction rounded to 1%. It only moves when one of those changes.
     */
    fun summaryFor(playlistId: Long): Flow<DownloadSummary> =
        combine(items, _metered, _wifiOnly) { list, m, w -> DownloadSummary.of(list, playlistId, holdsForWifi = m && w) }
            .distinctUntilChanged()

    /** The finished file, as something the player opens (null: gone from the phone). */
    fun fileUri(item: DownloadItem): String? {
        val path = item.path ?: return null
        return when (fileExists(path)) {
            false -> null
            else -> if (path.startsWith("content://")) path else android.net.Uri.fromFile(File(path)).toString()
        }
    }

    /**
     * Whether [path] is still there: true / false, null when it can't be told now (the storage
     * isn't mounted, the folder's permission can't be read): then nothing is changed for it.
     */
    private fun fileExists(path: String): Boolean? = runCatching {
        if (path.startsWith("content://")) {
            androidx.documentfile.provider.DocumentFile.fromSingleUri(context, android.net.Uri.parse(path))?.exists()
        } else {
            val f = File(path)
            when {
                f.exists() -> true
                Environment.getExternalStorageState(f) == Environment.MEDIA_UNKNOWN -> false
                Environment.getExternalStorageState(f) != Environment.MEDIA_MOUNTED -> null
                else -> false
            }
        }
    }.getOrNull()

    /**
     * A DONE row whose file is gone (deleted in Files, the folder's permission lost) becomes
     * FAILED MISSING (W6-DLFIX): it no longer says "Downloaded", and a new download isn't refused
     * for it. On load, from [kickIfQueued], and for pages (Downloads, the title page) as they start.
     */
    fun verifyFiles() {
        scope.launch(Dispatchers.IO) {
            try {
                verifyFilesNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "downloads: couldn't look at the files", e)
            }
        }
    }

    /** [verifyFiles], here and now (off the main thread). How many went missing. */
    suspend fun verifyFilesNow(): Int = withContext(Dispatchers.IO) {
        val gone = missingPlan(_items.value) { d -> d.path?.let(::fileExists) }
        if (gone.isEmpty()) return@withContext 0
        val ids = gone.toSet()
        synchronized(this@Downloads) {
            _items.value = _items.value.map { if (it.id in ids && it.state == DownloadItem.State.DONE) markMissing(it) else it }
            save(force = true)
        }
        Log.i(TAG, "downloads: ${gone.size} finished file(s) missing")
        gone.size
    }

    // ── Wi-Fi only (P45) ──

    /** Queued ones wait right now: Wi-Fi only is on and the network is metered. */
    fun holdsForWifi(): Boolean = _wifiOnly.value && _metered.value

    /** [item] waits for Wi-Fi ("Waiting for Wi-Fi" with Download now, in Downloads). */
    fun waitsForWifi(item: DownloadItem): Boolean =
        item.state == DownloadItem.State.QUEUED && item.wifiOverride != true && holdsForWifi()

    /** [item] waits for another download from the same account (one connection each, one at a time). */
    fun waitsForAccount(item: DownloadItem): Boolean =
        item.state == DownloadItem.State.QUEUED && item.connections == 1 &&
            _items.value.any { it.id != item.id && it.state == DownloadItem.State.RUNNING && it.connections == 1 && it.playlistId == item.playlistId }

    /** Download now: [id] goes on mobile data too (the others keep waiting for Wi-Fi). */
    fun downloadNow(id: String) {
        update(id) {
            when (it.state) {
                DownloadItem.State.QUEUED, DownloadItem.State.PAUSED ->
                    it.copy(wifiOverride = true, state = DownloadItem.State.QUEUED, error = null, errorKind = null)
                else -> it.copy(wifiOverride = true)
            }
        }
        save(force = true)
        kick()
    }

    /** The default network's capabilities changed ([network], and [DownloadService]'s own callback). */
    internal fun networkChanged(caps: NetworkCapabilities) = networkChanged(judge(caps))

    /**
     * The network changed ([network], process-wide). Null (no network): unknown, ignored — the
     * last value stays (W6-DLFIX: it used to count as metered, and a Wi-Fi blip held everything).
     * Turned metered with Wi-Fi only on: what runs goes back to waiting after
     * [WIFI_HOLD_GRACE_MS] on that network (keeping what it fetched); queued ones don't start
     * meanwhile. Back on Wi-Fi: the waiting notice goes, a pending hold is called off, and with
     * Lumora in front the queue carries on. In the background it can't (Android 12+ won't start a
     * foreground service from there): a running service carries on by itself, else the next
     * onStart ([kickIfQueued]).
     */
    internal fun networkChanged(metered: Boolean?) {
        // The callback's thread, the queue and the UI all report here.
        val step = synchronized(netLock) {
            hold.report(metered, android.os.SystemClock.elapsedRealtime()).also { if (it.changed) _metered.value = hold.metered }
        }
        if (!step.changed) return
        if (hold.metered) {
            if (_wifiOnly.value) scheduleHold()
        } else {
            holdJob?.cancel()
            if (step.cancelWaiting) DownloadService.cancelWaiting(context)
            if (inForeground()) kick()
        }
    }

    /** What runs is held for Wi-Fi once the metered network has lasted the grace period. */
    private fun scheduleHold() {
        holdJob?.cancel()
        holdJob = scope.launch {
            delay(WIFI_HOLD_GRACE_MS)
            val due = synchronized(netLock) { hold.holdDue(android.os.SystemClock.elapsedRealtime()) }
            if (due && _wifiOnly.value) holdForWifi()
        }
    }

    /** Within the grace period of a metered network with something queued: the service stays up (Wi-Fi may come back). */
    private fun networkSettling(): Boolean =
        _wifiOnly.value && synchronized(netLock) { hold.settling(android.os.SystemClock.elapsedRealtime()) } &&
            _items.value.any { it.state == DownloadItem.State.QUEUED }

    private fun onSetting(key: String?) {
        when (key) {
            KEY_WIFI_ONLY -> {
                val on = prefs.getBoolean(KEY_WIFI_ONLY, true)
                _wifiOnly.value = on
                readMetered()?.let { m ->
                    synchronized(netLock) { hold.report(m, android.os.SystemClock.elapsedRealtime()); _metered.value = hold.metered }
                }
                // Turned off (in Settings, so Lumora is in front): what waited goes now. Turned on
                // on mobile data: held now (it is a real metered network, not a blip).
                if (!on) {
                    holdJob?.cancel()
                    kick()
                } else if (_metered.value) holdForWifi()
            }
            // Delete watched counts a day from the moment it was turned on, not from old ticks.
            KEY_DELETE_WATCHED -> {
                deleteSince(prefs.getBoolean(KEY_DELETE_WATCHED, false), System.currentTimeMillis())
                tidySoon()
            }
            KEY_NEXT_EPISODE -> tidySoon()
        }
    }

    /** Running ones that may not use mobile data go back to the queue (what they fetched stays; torrents paused). */
    private fun holdForWifi() {
        val held = _items.value.filter { it.state == DownloadItem.State.RUNNING && it.wifiOverride != true }
        if (held.isEmpty()) return
        for (item in held) {
            jobs.remove(item.id)?.cancel()
            item.infoHash?.let { h -> runCatching { torrentsIfStarted()?.pauseDownload(h, item.fileIdx) } }
        }
        val ids = held.map { it.id }.toSet()
        synchronized(this) {
            _items.value = _items.value.map {
                if (it.id in ids && it.state == DownloadItem.State.RUNNING) it.copy(state = DownloadItem.State.QUEUED) else it
            }
            save(force = true)
        }
        _speeds.value = _speeds.value - ids
        Log.i(TAG, "downloads: ${held.size} waiting for Wi-Fi")
    }

    /** The network read now, as if the callback had said it (a change to metered still holds what runs). */
    private fun refreshMetered() = networkChanged(readMetered())

    /**
     * The active network, by the same test as the callbacks ([isMetered], a VPN by the network
     * under it). isActiveNetworkMetered ignores TEMPORARILY_NOT_METERED, so on an unmetered 5G
     * plan the two disagreed and the queue started and stopped over and over. No network (or no
     * capabilities): null, unknown.
     */
    private fun readMetered(): Boolean? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching null
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return@runCatching null) ?: return@runCatching null
        judge(caps)
    }.getOrNull()

    /** [isMetered], and a VPN judged by the network(s) it runs over (a VPN on Wi-Fi is Wi-Fi). */
    private fun judge(caps: NetworkCapabilities): Boolean {
        val own = isMetered(caps)
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return own
        val under = runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching emptyList()
            @Suppress("DEPRECATION")
            cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
                .filter { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
                .map { isMetered(it) }
        }.getOrDefault(emptyList())
        return meteredBehindVpn(own, under)
    }

    /** One of our screens is started (starting a foreground service is allowed from there). */
    private fun inForeground(): Boolean = (context.applicationContext as? com.fahadali.lumora.LumoraApp)?.backgroundedAt == 0L

    /** Starts the service when something can start now (nothing to do: no service, no notification). */
    private fun kick() {
        if (hasWorkNow()) DownloadService.start(context)
    }

    /** Something can start now ([nextToRun]); the service's loop asks before it stops. */
    internal fun hasWorkNow(): Boolean = nextToRun(_items.value, MAX_ACTIVE, holdsForWifi(), busyHashes()).isNotEmpty()

    /** The stream let go of a torrent: a download of it that waited may start (Lumora is in front then). */
    fun streamReleased() {
        if (inForeground()) kick()
    }

    /** Hashes a download may not start on now: the one the player streams from the cache. */
    private fun busyHashes(): Set<String> = torrentsIfStarted()?.streamingFromCache()?.let { setOf(it) }.orEmpty()

    /** Everything paused goes back in the queue (the notification's resume-all). */
    fun resumeAll() = resumeAll(_items.value.map { it.id })

    /** The paused ones of [ids] go back in the queue (Downloads' resume-all: only what it shows). */
    fun resumeAll(ids: Collection<String>) {
        val wanted = ids.toSet()
        val paused = _items.value.filter { it.id in wanted && it.state == DownloadItem.State.PAUSED }.map { it.id }
        if (paused.isEmpty()) return
        paused.forEach { id -> update(id) { it.copy(state = DownloadItem.State.QUEUED, error = null, errorKind = null) } }
        save(force = true)
        kick()
    }

    /** A one-connection (Xtream) download is running: playing from the same account now competes with it. */
    fun singleConnectionRunning(): DownloadItem? = _items.value.firstOrNull { it.state == DownloadItem.State.RUNNING && it.connections == 1 }

    /**
     * Android 15 stops a dataSync foreground service after 6 hours. Put everything back in the
     * queue (keeping what has been downloaded) so it can carry on later instead of the app being
     * killed for not stopping. Torrents are paused (their handles and files stay).
     */
    fun suspendAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        val running = _items.value.filter { it.state == DownloadItem.State.RUNNING }
        running.forEach { d -> d.infoHash?.let { h -> runCatching { torrentsIfStarted()?.pauseDownload(h, d.fileIdx) } } }
        synchronized(this) {
            _items.value = _items.value.map {
                if (it.state == DownloadItem.State.RUNNING) it.copy(state = DownloadItem.State.QUEUED) else it
            }
            save(force = true)
        }
        _speeds.value = emptyMap()
    }

    /**
     * Lumora came to the front (MainActivity, Downloads): the queue carries on if something can
     * start (Android 15 may have stopped the service; on mobile data only what may use it), the
     * finished files are looked at ([verifyFiles]), and the ticks are looked at (Delete watched
     * downloads, Download the next episode).
     */
    fun kickIfQueued(@Suppress("UNUSED_PARAMETER") context: Context) {
        refreshMetered()
        kick()
        verifyFiles()
        tidySoon()
    }

    fun pause(id: String) {
        jobs.remove(id)?.cancel()
        get(id)?.let { d -> d.infoHash?.let { h -> runCatching { torrentsIfStarted()?.pauseDownload(h, d.fileIdx) } } }
        update(id) { if (it.state == DownloadItem.State.DONE) it else it.copy(state = DownloadItem.State.PAUSED) }
        save(force = true)
    }

    /** A paused or failed one goes back in the queue. A finished one stays finished (W6-DLFIX), a running one runs. */
    fun resume(id: String) {
        update(id, ::resumed)
        save(force = true)
        kick()
    }

    /** The notification's "Pause all". */
    fun pauseAll() {
        _items.value.filter { it.state == DownloadItem.State.RUNNING || it.state == DownloadItem.State.QUEUED }.forEach { pause(it.id) }
    }

    /** The running and queued ones of [ids] (Downloads' pause-all: only what it shows). */
    fun pauseAll(ids: Collection<String>) {
        val wanted = ids.toSet()
        _items.value.filter { it.id in wanted && (it.state == DownloadItem.State.RUNNING || it.state == DownloadItem.State.QUEUED) }
            .forEach { pause(it.id) }
    }

    /** The notification's "Cancel": what is downloading now goes (finished ones stay). */
    fun cancelRunning() {
        _items.value.filter { it.state == DownloadItem.State.RUNNING || it.state == DownloadItem.State.QUEUED }.forEach { delete(it.id) }
    }

    /**
     * A link that expired: [s], picked again from the sources, takes its place (title and poster
     * stay; what had been fetched of the old file goes), and it starts again.
     */
    fun replaceSource(id: String, s: com.fahadali.lumora.data.stremio.StreamItem) {
        jobs.remove(id)?.cancel()
        val old = get(id) ?: return
        // Another profile's copy of the same torrent file keeps it ([sharesFile]).
        val shared = sharesFile(_items.value, old)
        stopTorrentFile(old, deleteFiles = true, caller = "replaceSource")
        if (!shared) old.path?.takeIf { !it.startsWith("content://") }?.let { File(it).delete(); File("$it.part").delete() }
        update(id) {
            it.copy(
                url = s.url.takeIf { s.direct }, headers = s.headers.takeIf { h -> h.isNotEmpty() },
                infoHash = s.infoHash.takeIf { s.torrent }, fileIdx = s.fileIdx, trackers = s.trackers,
                path = null, total = 0, done = 0, segments = null, downloaded = false,
                state = DownloadItem.State.QUEUED, error = null, errorKind = null,
                addonName = s.addonName.takeIf { a -> a.isNotBlank() }, bingeGroup = s.bingeGroup?.takeIf { g -> g.isNotBlank() },
                expectedBytes = DownloadItem.advertisedBytes(s),
                finalUrl = null, contentType = null, etag = null, lastModified = null, connections = null,
                pickedAt = System.currentTimeMillis(), pickedOn = networkKind(), repicked = null,
            )
        }
        save(force = true)
        kick()
    }

    /**
     * The download goes, with its file. Not a file another row still names ([sharesFile]): two
     * profiles' downloads of one torrent file are one file on disk (the torrent decides where it
     * goes), and Delete, Delete watched downloads or a replaced row in one profile deleted the
     * other's finished film.
     */
    fun delete(id: String) {
        jobs.remove(id)?.cancel()
        val item = get(id) ?: return
        val shared = sharesFile(_items.value, item)
        stopTorrentFile(item, deleteFiles = item.state != DownloadItem.State.DONE, caller = "delete")
        if (shared) Log.i(TAG, "download $id: its file is another download's too; kept")
        else item.path?.let { path ->
            if (path.startsWith("content://")) runCatching {
                androidx.documentfile.provider.DocumentFile.fromSingleUri(context, android.net.Uri.parse(path))?.delete()
            } else { File(path).delete(); File("$path.part").delete() }
        }
        synchronized(this) {
            _items.value = _items.value.filterNot { it.id == id }
            save(force = true)
        }
        // The last download of a torrent: libtorrent's .parts file for it goes too.
        item.infoHash?.lowercase()?.let { h ->
            if (_items.value.none { it.infoHash?.lowercase() == h }) {
                File(File(dir, "torrents"), ".$h.parts").delete()
                runCatching { File(File(legacyDir, "torrents"), ".$h.parts").delete() }
            }
        }
    }

    /**
     * Runs the queue until nothing is left that can start ([nextToRun]: oldest first, [MAX_ACTIVE]
     * at a time, one connection per Xtream account, one download per torrent, nothing new on
     * mobile data with Wi-Fi only). Called by the service, which stops when this returns: also
     * when everything left only waits for Wi-Fi (idling would burn Android 15's daily dataSync
     * budget for nothing) — but not while a metered network is still within its grace period.
     */
    suspend fun runQueue() {
        refreshMetered()
        var loops = 0
        while (scope.isActive) {
            val running = jobs.filterValues { it.isActive }.keys
            jobs.keys.retainAll(running)
            // The callback keeps [metered] current; this is only a backstop.
            if (++loops % METERED_RECHECK_LOOPS == 0) refreshMetered()
            val start = nextToRun(_items.value, MAX_ACTIVE, holdsForWifi(), busyHashes())
            for (id in start) {
                // Only from QUEUED: the user may have paused it between the list above and here,
                // and the old unconditional copy() put it straight back to RUNNING.
                var started = false
                update(id) {
                    if (it.state == DownloadItem.State.QUEUED) {
                        started = true
                        it.copy(state = DownloadItem.State.RUNNING)
                    } else it
                }
                if (started) jobs[id] = scope.launch(Dispatchers.IO) { runGuarded(id) }
            }
            if (start.isNotEmpty() && !holdsForWifi()) DownloadService.cancelWaiting(context)
            val busy = jobs.values.any { it.isActive }
            // A batch is over when nothing is downloading: one notice for all of it.
            if (!busy) announceFinished()
            if (!busy && !hasWorkNow() && !networkSettling()) break
            delay(500)
        }
        announceFinished()
        save(force = true)
    }

    /** [runOne], and an unexpected crash of it fails the item (a RUNNING one with no job held a slot forever). */
    private suspend fun runGuarded(id: String) {
        try {
            runOne(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "download $id crashed", e)
            fail(id, null, e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun runOne(id: String) {
        val item = get(id) ?: return
        if (item.state != DownloadItem.State.RUNNING) return
        // Downloaded and already moved to the chosen folder (paused or killed before DONE was
        // written): it is done; a copy gone from there is fetched again from the start.
        val moved = item.path?.takeIf { item.downloaded && it.startsWith("content://") }
        if (moved != null) {
            if (fileExists(moved) != false) return finish(id, item.total.takeIf { it > 0 } ?: item.done)
            update(id) { it.copy(path = null, downloaded = false, segments = null, total = 0, done = 0) }
        }
        if (!item.isTorrent) freshLink(id)
        var outcome = if (item.isTorrent) runTorrent(id) else direct.run(id)
        // The addon answered with its error clip: pick again once, without that source.
        if (outcome is DirectFetch.Outcome.Failed && outcome.kind == DownloadItem.ErrorKind.ERROR_CLIP && repickAfterClip(id)) {
            outcome = direct.run(id)
        }
        when (outcome) {
            DirectFetch.Outcome.Stopped -> _speeds.value = _speeds.value - id
            is DirectFetch.Outcome.Failed -> fail(id, outcome.kind, outcome.message)
            is DirectFetch.Outcome.Done -> finish(id, outcome.bytes)
        }
    }

    /**
     * The whole title is on disk ([bytes], measured): moved to the chosen folder, then DONE with
     * its real size. Only from RUNNING (paused or deleted meanwhile: nothing is written).
     */
    private suspend fun finish(id: String, bytes: Long) {
        // Moving it to the user's folder is a SEPARATE step: when it threw, the retry loop
        // ran the download again, which deleted the finished file and fetched the whole
        // thing afresh. The download is done either way — keep it where it is and say so.
        val kept = runCatching { exportToChosenFolder(id) }.exceptionOrNull()
        if (kept is CancellationException) throw kept
        if (kept != null) Log.w(TAG, "download $id: couldn't move it to the chosen folder", kept)
        val got = get(id) ?: return
        // Ticked before it was downloaded (saved to see again): not "just watched".
        val ticked = isWatchedNow(got)
        var done = false
        update(id) {
            if (it.state != DownloadItem.State.RUNNING) return@update it
            done = true
            val size = bytes.takeIf { b -> b > 0 } ?: if (it.total > 0) it.total else it.done
            it.copy(
                state = DownloadItem.State.DONE, total = size, done = size, segments = null, error = null, errorKind = null,
                downloaded = true,
                notice = kept?.let { _ -> context.getString(com.fahadali.lumora.R.string.download_kept_here) },
                watchedAt = if (ticked) PRE_WATCHED else null,
                nextChecked = if (ticked) true else it.nextChecked,
            )
        }
        _speeds.value = _speeds.value - id
        save(force = true)
        if (done) announceDone(get(id))
    }

    /** FAILED with [kind] — only while it is still RUNNING (a pause or a delete meanwhile wins) — and said so. */
    private fun fail(id: String, kind: DownloadItem.ErrorKind?, message: String?) {
        var failed = false
        update(id) {
            if (it.state != DownloadItem.State.RUNNING) return@update it
            failed = true
            it.copy(state = DownloadItem.State.FAILED, error = message, errorKind = kind?.name)
        }
        _speeds.value = _speeds.value - id
        save(force = true)
        if (failed) announceFailed(get(id))
    }

    // ── An old link picked again (W6-DLFIX, root cause 9) ──

    /**
     * Before a Stremio direct download starts: a link picked more than [REPICK_AFTER_MS] ago or
     * on another kind of network is picked again from the same addon and pack (a debrid link is
     * made for the network it was asked on, and an addon answers a dead one with its error clip).
     * Only while nothing of it is fetched; a redirect made elsewhere is dropped either way.
     */
    private suspend fun freshLink(id: String) {
        val item = get(id) ?: return
        val (type, sid) = Stremio.parseKey(item.key) ?: return
        val net = networkKind()
        val now = System.currentTimeMillis()
        if (!pickIsStale(item, now, net)) return
        if (item.finalUrl != null) update(id) { it.copy(finalUrl = null) }
        if (item.done > 0 || item.downloaded) return
        val s = repick(item, type, sid, exclude = emptySet())
        if (s == null || s.url == item.url) {
            update(id) { it.copy(pickedAt = now, pickedOn = net ?: it.pickedOn) }
            return
        }
        Log.i(TAG, "download $id: the link was picked ${(now - (item.pickedAt ?: now)) / 60_000} min ago on ${item.pickedOn}; picked again")
        applyPick(id, s, net, repicked = item.repicked)
    }

    /** After an error clip: once, the same addon and pack without the dead link. True: picked, run it again. */
    private suspend fun repickAfterClip(id: String): Boolean {
        val item = get(id) ?: return false
        if (item.state != DownloadItem.State.RUNNING || item.isTorrent || item.repicked == true) return false
        val (type, sid) = Stremio.parseKey(item.key) ?: return false
        val s = repick(item, type, sid, exclude = setOfNotNull(item.url)) ?: return false
        if (s.url == item.url) return false
        Log.i(TAG, "download $id: an error clip; picked another link of the same pack")
        applyPick(id, s, networkKind(), repicked = true)
        return true
    }

    /** The same addon and pack ([sameFamily]) picked now, or null (offline, no answer, nothing like it). */
    private suspend fun repick(item: DownloadItem, type: String, sid: String, exclude: Set<String>): StreamItem? = try {
        val addon = item.addonName?.takeIf { it.isNotBlank() }
        if (addon == null) null else {
            val hint = StreamItem(
                addonName = addon, name = null, title = null, url = null, infoHash = null, ytId = null,
                externalUrl = null, headers = emptyMap(), bingeGroup = item.bingeGroup, filename = null,
            )
            kotlinx.coroutines.withTimeoutOrNull(REPICK_TIMEOUT_MS) {
                context.app.stremioFor(owner(item)).autoPick(type, sid, hint = hint, exclude = exclude)
            }?.takeIf { sameFamily(item, it) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "download ${item.id}: couldn't pick the link again", e)
        null
    }

    /** [s] takes the place of the old link (nothing of it was fetched, or it was the addon's clip). */
    private fun applyPick(id: String, s: StreamItem, net: String?, repicked: Boolean?) {
        update(id) {
            it.copy(
                url = s.url, headers = s.headers.takeIf { h -> h.isNotEmpty() },
                expectedBytes = DownloadItem.advertisedBytes(s) ?: it.expectedBytes,
                bingeGroup = s.bingeGroup?.takeIf { g -> g.isNotBlank() } ?: it.bingeGroup,
                finalUrl = null, contentType = null, etag = null, lastModified = null,
                segments = null, total = 0, done = 0, downloaded = false, connections = null,
                pickedAt = System.currentTimeMillis(), pickedOn = net, repicked = repicked,
            )
        }
        save(force = true)
    }

    /** "wifi", "cellular", "ethernet"… of the default network (null: none / unknown). */
    private fun networkKind(): String? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching null
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return@runCatching null) ?: return@runCatching null
        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            else -> "other"
        }
    }.getOrNull()

    /** MediaMetadataRetriever's length of [file] (null: it can't read one). */
    private suspend fun readDuration(file: File): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(file.path)
                r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
            } finally {
                runCatching { r.release() }
            }
        }.getOrNull()
    }

    /** How long the title ran last time, in its own profile (the player's resume row; null: never played). */
    private suspend fun lastRun(item: DownloadItem): Long? = try {
        context.app.repository.progressFor(owner(item), item.key)?.durationMs?.takeIf { it > 0 }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    // ── Torrents ──

    /** A torrent download with its retries; on giving up its handle goes (no live handle for a failed one). */
    private suspend fun runTorrent(id: String): DirectFetch.Outcome {
        var attempt = 0
        while (true) {
            val item = get(id) ?: return DirectFetch.Outcome.Stopped
            if (item.state != DownloadItem.State.RUNNING) return DirectFetch.Outcome.Stopped
            try {
                val file = File(torrent(item))
                return DirectFetch.Outcome.Done(file, file.length())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempt++
                Log.w(TAG, "download $id failed (attempt $attempt)", e)
                val kind = DirectFetch.kindOf(e)
                // A full phone won't get better by trying the same thing again.
                val hopeless = kind == DownloadItem.ErrorKind.LINK_EXPIRED || kind == DownloadItem.ErrorKind.STORAGE_FULL
                if (attempt >= MAX_ATTEMPTS || hopeless) {
                    val now = get(id)
                    now?.infoHash?.let { h -> runCatching { torrentsIfStarted()?.stopDownload(h, now.fileIdx, deleteFiles = false, caller = "gave up") } }
                    return DirectFetch.Outcome.Failed(kind, e.message ?: e.javaClass.simpleName)
                }
                delay(DirectFetch.backoff(attempt))
            }
        }
    }

    /** One file of a torrent, to the end; its path. */
    private suspend fun torrent(item: DownloadItem): String {
        val engine = torrents()
        val hash = item.infoHash!!
        val dl = engine.startDownload(hash, item.fileIdx, item.trackers.orEmpty(), File(dir, "torrents"))
        // The file's own index from now on (a source without one: the largest video of the pack).
        update(item.id) { it.copy(path = dl.file.path, total = dl.size, fileIdx = it.fileIdx ?: dl.index) }
        var lastProgressAt = System.currentTimeMillis()
        var lastDone = -1L
        while (true) {
            val (done, total, speed) = engine.downloadProgress(hash, dl.index) ?: throw IOException("Torrent stopped")
            update(item.id) { it.copy(done = done, total = total) }
            _speeds.value = _speeds.value + (item.id to speed)
            if (engine.isDownloadComplete(hash, dl.index)) break
            if (done != lastDone) { lastDone = done; lastProgressAt = System.currentTimeMillis() }
            // No progress at all for a long time (no peers): give up with a clear reason, can retry later.
            if (System.currentTimeMillis() - lastProgressAt > STALL_MS) throw IOException("No peers sharing this torrent right now")
            delay(1000)
        }
        engine.stopDownload(hash, dl.index, deleteFiles = false, caller = "finished")
        return dl.file.path
    }

    /**
     * Settings › Download folder: a folder the user picked (any storage). Downloads are written in
     * the app's own folder first (fast, resumable, torrent-friendly), then moved there when done.
     */
    private fun exportToChosenFolder(id: String) {
        val tree = context.getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)
            .getString(KEY_FOLDER, null)?.let(android.net.Uri::parse) ?: return
        val item = get(id) ?: return
        val src = File(item.path ?: return).takeIf { it.exists() } ?: return
        val dir = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, tree) ?: return
        val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(src.extension.lowercase()) ?: "video/*"
        val doc = dir.createFile(mime, src.nameWithoutExtension) ?: throw IOException("Couldn't write to the download folder")
        try {
            context.contentResolver.openOutputStream(doc.uri)?.use { out -> src.inputStream().use { it.copyTo(out, 1 shl 20) } }
                ?: throw IOException("Couldn't write to the download folder")
        } catch (e: Throwable) {
            // A half-written file in the user's folder is worse than none.
            runCatching { doc.delete() }
            throw e
        }
        // Another profile's copy of the same torrent file still plays it from here.
        if (!sharesFile(_items.value, item)) src.delete()
        update(id) { it.copy(path = doc.uri.toString(), downloaded = true) }
    }

    // ── Delete watched downloads, Download the next episode (P45) ──

    /** The profile a download's ticks are read in (one from before profiles: the Stremio profile in use). */
    private fun owner(d: DownloadItem): Long =
        d.playlistId?.takeIf { it > 0 } ?: context.app.stremioProfiles.lastProfile.coerceAtLeast(0)

    private fun isWatchedNow(d: DownloadItem): Boolean = context.app.watchedFor(owner(d)).isWatched(d.key)

    /** [tidy] behind (from the UI thread, a setting, the app's start). */
    private fun tidySoon() {
        scope.launch(Dispatchers.IO) { safeTidy() }
    }

    /** [tidy], never throwing (an exception in an app-scope coroutine would take the app down). */
    private suspend fun safeTidy() {
        try {
            tidy()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "downloads: couldn't look at the ticks", e)
        }
    }

    /**
     * One look at the finished downloads' ticks ([tickPlan]): note when each was first seen
     * ticked, forget it when unticked, delete the ones watched a day ago (Delete watched
     * downloads; "Removed 2 watched downloads" when Downloads is in front), and look for the next
     * episode of the ones just ticked (Download the next episode).
     */
    private suspend fun tidy() {
        tidyLock.withLock {
            val now = System.currentTimeMillis()
            val deleteOn = prefs.getBoolean(KEY_DELETE_WATCHED, false)
            val nextOn = prefs.getBoolean(KEY_NEXT_EPISODE, false)
            val since = deleteSince(deleteOn, now)
            val snapshot = _items.value
            val plan = tickPlan(snapshot, ::isWatchedNow, now, deleteOn, since, nextOn)
            if (plan.isEmpty) return
            val seen = plan.seen.toSet()
            val cleared = plan.cleared.toSet()
            val looked = plan.looked.toSet()
            if (seen.isNotEmpty() || cleared.isNotEmpty() || looked.isNotEmpty()) {
                synchronized(this) {
                    _items.value = _items.value.map { d ->
                        var n = d
                        if (d.id in seen && d.watchedAt == null) n = n.copy(watchedAt = now)
                        if (d.id in cleared) n = n.copy(watchedAt = null, nextChecked = null)
                        if (d.id in looked) n = n.copy(nextChecked = true)
                        n
                    }
                    save(force = true)
                }
            }
            for (id in plan.next) {
                val d = snapshot.firstOrNull { it.id == id } ?: continue
                if (lookingForNext.add(id)) scope.launch(Dispatchers.IO) { lookForNext(d) }
            }
            // Never under a playing video (it may be this very file): the next look deletes them.
            val playing = (context.applicationContext as? com.fahadali.lumora.LumoraApp)?.frontActivity is com.fahadali.lumora.player.PlayerActivity
            if (plan.delete.isNotEmpty() && !playing) {
                plan.delete.forEach(::delete)
                Log.i(TAG, "downloads: removed ${plan.delete.size} watched")
                announceRemoved(plan.delete.size)
            }
        }
    }

    /**
     * When Delete watched downloads was turned on (a day counts from then for what was ticked
     * before); null while it is off.
     */
    private fun deleteSince(on: Boolean, now: Long): Long? {
        if (!on) {
            if (notes.contains(NOTE_DELETE_SINCE)) notes.edit().remove(NOTE_DELETE_SINCE).apply()
            return null
        }
        val at = notes.getLong(NOTE_DELETE_SINCE, 0L)
        if (at > 0) return at
        notes.edit().putLong(NOTE_DELETE_SINCE, now).apply()
        return now
    }

    private suspend fun lookForNext(d: DownloadItem) {
        try {
            if (fetchNext(d)) {
                update(d.id) { it.copy(nextChecked = true) }
                // At once: looked at again after a restart, it would fetch the episode after the one just queued.
                save(force = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "downloads: next episode after ${d.key} not found", e)
        } finally {
            lookingForNext.remove(d.id)
        }
    }

    /**
     * Download the next episode, for the ticked episode [d]: the next aired, unwatched episode
     * with no copy here, from the same addon and pack ([StremioRepository.autoPick] with a hint
     * of [d]'s addon and binge group), when the show has fewer than [NEXT_AHEAD] waiting. The
     * show's meta WITHOUT saved (a copy saved earlier lacks last night's episode). On Wi-Fi only:
     * debrid links are made for the network they're asked on, so never ahead on mobile data.
     * True: done with [d] (queued one, or nothing to queue); false: try again later.
     */
    private suspend fun fetchNext(d: DownloadItem): Boolean {
        val (show, season, episode) = episodeOf(d) ?: return true
        val (type, showId) = Stremio.parseKey(show) ?: return true
        if (type != Stremio.TYPE_SERIES) return true
        val pid = owner(d)
        if (pid <= 0) return true
        val ticks = context.app.watchedFor(pid)
        val mine = _items.value.filter { isFor(it, pid) }
        if (aheadOf(mine, show, season, episode, ticks::isWatched) >= NEXT_AHEAD) return true
        if (readMetered() != false) return false
        // Not now (offline, the addons didn't answer, no source yet for a fresh episode): again at
        // the next look, for two days after the tick; then it gives up on this one.
        val now = System.currentTimeMillis()
        val giveUp = now - (d.watchedAt?.takeIf { it > 0 } ?: now) > NEXT_GIVE_UP_MS
        val repo = context.app.stremioFor(pid)
        val meta = repo.meta(Stremio.TYPE_SERIES, showId) ?: return giveUp
        val copies = mine.filter { it.isCopy }.map { it.key }.toSet()
        // Where [d] is in the meta's own numbering: an anime id has no season (read as 0), and
        // its addon lists the episodes under season 1.
        val ownId = Stremio.parseKey(d.key)?.second
        val at = meta.videos.firstOrNull { it.id == ownId }
        val next = nextEpisodeToFetch(meta.videos, at?.season ?: season, at?.episode ?: episode, ticks::isWatched, copies, now)
            ?: return true
        val hint = d.addonName?.takeIf { it.isNotBlank() }?.let {
            StreamItem(
                addonName = it, name = null, title = null, url = null, infoHash = null, ytId = null,
                externalUrl = null, headers = emptyMap(), bingeGroup = d.bingeGroup, filename = null,
            )
        }
        val picked = if (hint != null) repo.autoPick(Stremio.TYPE_SERIES, next.id, hint = hint)
        else repo.autoPick(Stremio.TYPE_SERIES, next.id)
        val s = picked?.takeIf { it.playable } ?: return giveUp
        if (readMetered() != false) return false
        val name = d.showTitle ?: d.title.substringBefore(" · ")
        val title = "$name · ${context.getString(com.fahadali.lumora.R.string.episode_short, next.season, next.episode)}"
        val added = enqueue(
            DownloadItem.of(
                s, title, next.title.takeIf { it.isNotBlank() }, d.poster, Stremio.key(Stremio.TYPE_SERIES, next.id),
                pid, d.detailsChannelId, still = next.thumbnail,
            ),
        )
        Log.i(TAG, "downloads: next episode ${next.id} after ${d.key}: ${if (added) "queued" else "already here"}")
        return true
    }

    // ── Notices ──

    /**
     * "Couldn't download …" with Retry (it only failed silently in the list), and (W6-DLFIX) a
     * notice on the screen in front, "Couldn't download X · View": not over the player, not on a
     * page that says it itself ([DownloadNoticeHost]); on Downloads a plain notice.
     */
    private fun announceFailed(item: DownloadItem?) {
        item ?: return
        _events.tryEmit(DownloadEvent.Failed(item))
        runCatching {
            DownloadService.ensureChannel(context)
            val b = androidx.core.app.NotificationCompat.Builder(context, "downloads")
                .setSmallIcon(com.fahadali.lumora.R.drawable.ic_notify_error)
                .setColor(com.fahadali.lumora.work.NotificationLook.COLOR)
                .setContentTitle(context.getString(com.fahadali.lumora.R.string.download_failed_title, item.title))
                .setContentText(DownloadText.reason(context, item))
                .setAutoCancel(true)
                .setContentIntent(DownloadService.openDownloads(context, item.id.hashCode(), item.id))
            // An expired link (or an error clip) is fixed by choosing another source, in the list: no Retry for it.
            if (item.canRetry) b.addAction(0, context.getString(com.fahadali.lumora.R.string.download_retry), DownloadService.retryIntent(context, item.id))
            context.getSystemService(android.app.NotificationManager::class.java).notify(item.id.hashCode(), b.build())
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching {
                val front = (context.applicationContext as? com.fahadali.lumora.LumoraApp)?.frontActivity ?: return@runCatching
                val text = front.getString(com.fahadali.lumora.R.string.dlfix_couldnt_download, item.title)
                when {
                    front is com.fahadali.lumora.player.PlayerActivity -> Unit
                    front is DownloadNoticeHost && front.showsDownloadNotices() -> Unit
                    front is com.fahadali.lumora.ui.downloads.DownloadsActivity -> com.fahadali.lumora.ui.m3e.settings.notice(front, text)
                    else -> com.fahadali.lumora.ui.common.Hud.show(front, text, front.getString(com.fahadali.lumora.R.string.download_view)) {
                        front.startActivity(
                            com.fahadali.lumora.ui.downloads.DownloadsActivity.intent(front)
                                .putExtra(EXTRA_ITEM_ID, item.id).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        )
                    }
                }
            }
        }
    }

    /**
     * "Downloaded: …" in the shade, in ONE group with a summary (a season used to post ten
     * separate ones). The notice on screen waits for the batch to end ([announceFinished]).
     */
    private fun announceDone(item: DownloadItem?) {
        item ?: return
        _events.tryEmit(DownloadEvent.Finished(item))
        synchronized(finished) { finished += item }
        runCatching {
            DownloadService.ensureChannel(context)
            val nm = context.getSystemService(android.app.NotificationManager::class.java)
            val n = androidx.core.app.NotificationCompat.Builder(context, "downloads")
                .setSmallIcon(com.fahadali.lumora.R.drawable.ic_notify_download_done)
                .setColor(com.fahadali.lumora.work.NotificationLook.COLOR)
                .setContentTitle(context.getString(com.fahadali.lumora.R.string.download_done, item.title))
                .setContentText(item.subtitle)
                .setAutoCancel(true)
                .setContentIntent(DownloadService.openDownloads(context, item.id.hashCode(), item.id))
                .setGroup(GROUP_DONE)
                .setGroupAlertBehavior(androidx.core.app.NotificationCompat.GROUP_ALERT_SUMMARY)
                .addExtras(android.os.Bundle().apply { putString(EXTRA_TITLE, item.title) })
                .build()
            nm.notify(item.id.hashCode(), n)
            // The group's summary: how many, and their names (expanded). The one just posted may
            // not be listed yet: it is added by hand.
            val titles = nm.activeNotifications
                .filter { it.notification.group == GROUP_DONE && it.id != DONE_SUMMARY_ID && it.id != item.id.hashCode() }
                .mapNotNull { it.notification.extras?.getString(EXTRA_TITLE) } + item.title
            val style = androidx.core.app.NotificationCompat.InboxStyle()
            titles.take(6).forEach { style.addLine(it) }
            val count = titles.size
            val summary = androidx.core.app.NotificationCompat.Builder(context, "downloads")
                .setSmallIcon(com.fahadali.lumora.R.drawable.ic_notify_download_done)
                .setColor(com.fahadali.lumora.work.NotificationLook.COLOR)
                .setContentTitle(context.resources.getQuantityString(com.fahadali.lumora.R.plurals.r2dl_done_n, count, count))
                .setContentText(titles.joinToString(", "))
                .setStyle(style)
                .setGroup(GROUP_DONE)
                .setGroupSummary(true)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(DownloadService.openDownloads(context, DONE_SUMMARY_ID))
                .build()
            nm.notify(DONE_SUMMARY_ID, summary)
        }
    }

    /**
     * The notice on the screen in front, once a batch has finished: "Downloaded: …" for one,
     * "8 episodes of The Bear downloaded" for a season. With a way to Downloads, never over a
     * playing video (a Toast used to sit on the film): the notifications say it there.
     */
    private fun announceFinished() {
        val batch = synchronized(finished) { finished.toList().also { finished.clear() } }
        if (batch.isEmpty()) return
        val res = context.resources
        val episodes = batch.mapNotNull { episodeOf(it) }
        val text = when {
            batch.size == 1 -> context.getString(com.fahadali.lumora.R.string.download_done, batch[0].title)
            episodes.size == batch.size && episodes.map { it.first }.distinct().size == 1 -> {
                val name = batch.firstNotNullOfOrNull { it.showTitle } ?: batch[0].title.substringBefore(" · ")
                res.getQuantityString(com.fahadali.lumora.R.plurals.r2dl_done_show, batch.size, batch.size, name)
            }
            episodes.size == batch.size -> res.getQuantityString(com.fahadali.lumora.R.plurals.r2dl_done_episodes, batch.size, batch.size)
            else -> res.getQuantityString(com.fahadali.lumora.R.plurals.r2dl_done_n, batch.size, batch.size)
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            val front = (context.applicationContext as com.fahadali.lumora.LumoraApp).frontActivity
            when {
                front == null || front is com.fahadali.lumora.player.PlayerActivity -> Unit
                // Already looking at the list: just the notice.
                front is com.fahadali.lumora.ui.downloads.DownloadsActivity -> com.fahadali.lumora.ui.m3e.settings.notice(front, text)
                else -> com.fahadali.lumora.ui.common.Hud.show(front, text, front.getString(com.fahadali.lumora.R.string.download_view)) {
                    front.startActivity(com.fahadali.lumora.ui.downloads.DownloadsActivity.intent(front))
                }
            }
        }
    }

    /** "Removed 2 watched downloads", when Downloads is the page in front. */
    private fun announceRemoved(count: Int) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            val front = (context.applicationContext as com.fahadali.lumora.LumoraApp).frontActivity
            if (front is com.fahadali.lumora.ui.downloads.DownloadsActivity) {
                // The page's own M3 snackbar (it is a Compose page).
                com.fahadali.lumora.ui.m3e.settings.notice(front, front.resources.getQuantityString(com.fahadali.lumora.R.plurals.r2dl_removed_watched, count, count))
            }
        }
    }

    companion object {
        private const val TAG = DlLog.TAG
        const val PARALLEL = 4

        /** Settings › Downloads › Download on Wi-Fi only (default on). */
        const val KEY_WIFI_ONLY = "downloads_wifi_only"
        /** Settings › Downloads › Delete watched downloads (default off): a day after the tick. */
        const val KEY_DELETE_WATCHED = "downloads_delete_watched"
        /** Settings › Downloads › Download the next episode (default off; Stremio shows, on Wi-Fi). */
        const val KEY_NEXT_EPISODE = "downloads_next_episode"

        /** [DownloadItem.watchedAt] of a download whose title was ticked before it was downloaded. */
        const val PRE_WATCHED = -1L
        /** Delete watched downloads: this long after the tick was first seen. */
        const val DELETE_AFTER_MS = 24L * 60 * 60 * 1000
        /** Download the next episode: at most this many unwatched episodes of a show waiting. */
        const val NEXT_AHEAD = 2
        /** Download the next episode stops trying for a tick this long after it (no source, offline). */
        private const val NEXT_GIVE_UP_MS = 2L * 24 * 60 * 60 * 1000
        /**
         * Download on Wi-Fi only holds what runs only after this long on a metered network: a
         * Wi-Fi blip (the phone hopping to mobile data for a few seconds) no longer stops it.
         */
        const val WIFI_HOLD_GRACE_MS = 12_000L
        /** A Stremio link picked longer ago than this is picked again before its download starts. */
        const val REPICK_AFTER_MS = 45L * 60 * 1000
        private const val REPICK_TIMEOUT_MS = 45_000L

        /** The "downloaded" notifications' group, and its summary's id. */
        private const val GROUP_DONE = "com.fahadali.lumora.downloads.DONE"
        private const val DONE_SUMMARY_ID = 4204
        private const val EXTRA_TITLE = "lumora.download_title"
        /** This class's own notes (not settings): when Delete watched was turned on. */
        const val NOTES_FILE = "downloads_notes"
        private const val NOTE_DELETE_SINCE = "delete_watched_since"
        /** runQueue reads the network itself every this many loops (500 ms each), as a backstop. */
        private const val METERED_RECHECK_LOOPS = 10

        /**
         * Show key, season, episode from an episode's Stremio key; null: a film (or a show's own
         * key). "stremio:series:tt1:1:3" (IMDb ids are one part), "…:tmdb:1399:1:3", and
         * "…:kitsu:7442:5" (anime ids have no season: season 0, show "…:kitsu:7442"). Cutting two
         * parts off made every anime one show "stremio:series:kitsu" with season 7442.
         */
        fun episodeKey(key: String): Triple<String, Int, Int>? {
            val (type, id) = Stremio.parseKey(key) ?: return null
            if (type != Stremio.TYPE_SERIES) return null
            val parts = id.split(':')
            val head = if (parts[0].startsWith("tt")) 1 else 2
            val rest = parts.drop(head).map { it.toIntOrNull() ?: return null }
            val (s, e) = when (rest.size) {
                2 -> rest[0] to rest[1]
                1 -> 0 to rest[0]
                else -> return null
            }
            return Triple(Stremio.key(Stremio.TYPE_SERIES, parts.take(head).joinToString(":")), s, e)
        }

        /** An episode key whose id has no season ("…:kitsu:7442:5"): [episodeKey] reads it as season 0. */
        fun seasonless(key: String): Boolean {
            val id = Stremio.parseKey(key)?.second ?: return false
            val parts = id.split(':')
            return episodeKey(key) != null && parts.size - (if (parts[0].startsWith("tt")) 1 else 2) == 1
        }

        /**
         * Whether [item] belongs with [playlistId] (P44, downloads per profile): its own profile's,
         * or one from before downloads had a profile (null: everyone's). [playlistId] 0 or below
         * (no profile known): all of them.
         */
        fun isFor(item: DownloadItem, playlistId: Long): Boolean =
            playlistId <= 0 || item.playlistId == null || item.playlistId == playlistId

        /**
         * Which show and episode [d] is: a Stremio episode from its key (downloads saved before
         * anime ids were read right hold show "stremio:series:kitsu", season 7442), an Xtream one
         * from its own fields.
         */
        fun episodeOf(d: DownloadItem): Triple<String, Int, Int>? {
            episodeKey(d.key)?.let { return it }
            val show = d.showKey
            if (show != null && d.season != null && d.episode != null) return Triple(show, d.season, d.episode)
            return null
        }

        /**
         * The ids to start now, in order (the queue, P24). Oldest first ([DownloadItem.createdAt],
         * then list order for the same moment); at most [max] running at once; never two
         * one-connection downloads ([DownloadItem.connections] 1: an Xtream account) of the same
         * playlist at once, while others go past a blocked one. [metered]: on a metered network
         * with Download on Wi-Fi only on (the caller folds the setting in): only the ones the user
         * said Download now for ([DownloadItem.wifiOverride]). One download per torrent at a time
         * (a pack's episodes one after another), and none of [busyHashes] (the torrent the player
         * streams from the cache).
         */
        internal fun nextToRun(items: List<DownloadItem>, max: Int, metered: Boolean, busyHashes: Set<String> = emptySet()): List<String> {
            val running = items.filter { it.state == DownloadItem.State.RUNNING }
            var free = max - running.size
            if (free <= 0) return emptyList()
            val busyAccounts = running.filter { it.connections == 1 }.map { it.playlistId }.toMutableSet()
            val hashes = (running.mapNotNull { it.infoHash?.lowercase() } + busyHashes.map { it.lowercase() }).toMutableSet()
            val queued = items.withIndex()
                .filter { it.value.state == DownloadItem.State.QUEUED }
                .sortedWith(compareBy({ it.value.createdAt }, { it.index }))
                .map { it.value }
            val out = ArrayList<String>()
            for (item in queued) {
                if (free <= 0) break
                if (metered && item.wifiOverride != true) continue
                if (item.connections == 1 && item.playlistId in busyAccounts) continue
                val hash = item.infoHash?.takeIf { item.isTorrent }?.lowercase()
                if (hash != null && hash in hashes) continue
                if (item.connections == 1) busyAccounts += item.playlistId
                if (hash != null) hashes += hash
                out += item.id
                free--
            }
            return out
        }

        /** Two downloads belong to the same owner (a null playlist is everyone's). */
        private fun together(a: DownloadItem, b: DownloadItem) = a.playlistId == null || b.playlistId == null || a.playlistId == b.playlistId

        /**
         * What [enqueueResult] does with [item] (pure, W6-DLFIX root cause 3). Per owner ([together]):
         * - this owner's copy of the title is done: ALREADY_HERE; queued, running or paused: ON_ITS_WAY;
         * - the same id had failed: RETRIED, reset in place (QUEUED, error cleared, the new source's
         *   fields, at the end of the queue). Its segments are kept only when the link and its
         *   headers are the same and the failure wasn't the file itself (a clip, a page, gone);
         * - otherwise ADDED (another profile's copy doesn't count); this owner's FAILED rows of
         *   the same title from another source are replaced.
         */
        internal fun planEnqueue(items: List<DownloadItem>, item: DownloadItem): EnqueuePlan {
            val copy = items.filter { it.key == item.key && together(it, item) && it.isCopy }.minByOrNull { STATE_ORDER.indexOf(it.state) }
            if (copy != null) {
                return EnqueuePlan(if (copy.state == DownloadItem.State.DONE) EnqueueResult.ALREADY_HERE else EnqueueResult.ON_ITS_WAY, items)
            }
            val createdAt = maxOf(item.createdAt, (items.maxOfOrNull { it.createdAt } ?: 0L) + 1)
            val sameId = items.firstOrNull { it.id == item.id }
            if (sameId != null && together(sameId, item) && sameId.state != DownloadItem.State.FAILED) {
                return EnqueuePlan(if (sameId.state == DownloadItem.State.DONE) EnqueueResult.ALREADY_HERE else EnqueueResult.ON_ITS_WAY, items)
            }
            val retry = sameId?.takeIf { together(it, item) }
            val replaced = items.filter { it.key == item.key && together(it, item) && it.state == DownloadItem.State.FAILED && it.id != retry?.id }
            val kept = items.filterNot { r -> replaced.any { it.id == r.id } }
            if (retry != null) {
                val fileFailed = retry.kind == DownloadItem.ErrorKind.ERROR_CLIP || retry.kind == DownloadItem.ErrorKind.BAD_FILE ||
                    retry.kind == DownloadItem.ErrorKind.MISSING
                val keep = retry.url == item.url && retry.headers == item.headers && retry.infoHash == item.infoHash &&
                    !retry.downloaded && !fileFailed
                val reset = retry.copy(
                    title = item.title, subtitle = item.subtitle, poster = item.poster ?: retry.poster,
                    url = item.url, headers = item.headers, infoHash = item.infoHash,
                    fileIdx = if (item.infoHash == retry.infoHash) item.fileIdx ?: retry.fileIdx else item.fileIdx,
                    trackers = item.trackers, expectedBytes = item.expectedBytes ?: retry.expectedBytes.takeIf { keep },
                    progressKey = item.progressKey ?: retry.progressKey, playlistId = item.playlistId ?: retry.playlistId,
                    detailsChannelId = item.detailsChannelId ?: retry.detailsChannelId,
                    connections = item.connections, addonName = item.addonName ?: retry.addonName,
                    bingeGroup = item.bingeGroup ?: retry.bingeGroup, still = item.still ?: retry.still,
                    wifiOverride = item.wifiOverride,
                    state = DownloadItem.State.QUEUED, error = null, errorKind = null, notice = null, createdAt = createdAt,
                    path = retry.path.takeIf { keep }, segments = retry.segments.takeIf { keep },
                    total = if (keep) retry.total else 0, done = if (keep) retry.done else 0, downloaded = false,
                    finalUrl = retry.finalUrl.takeIf { keep }, contentType = retry.contentType.takeIf { keep },
                    etag = retry.etag.takeIf { keep }, lastModified = retry.lastModified.takeIf { keep },
                    pickedAt = item.pickedAt, pickedOn = item.pickedOn, repicked = null,
                )
                return EnqueuePlan(
                    EnqueueResult.RETRIED, kept.map { if (it.id == retry.id) reset else it }, replaced,
                    discarded = retry.takeIf { !keep },
                )
            }
            // The same id in another profile's list: this profile's own row gets its own id.
            var id = item.id
            if (sameId != null) {
                id = "${item.id}#${item.playlistId ?: 0}"
                var n = 2
                while (items.any { it.id == id }) id = "${item.id}#${item.playlistId ?: 0}-${n++}"
            }
            return EnqueuePlan(EnqueueResult.ADDED, kept + item.copy(id = id, createdAt = createdAt), replaced)
        }

        /**
         * Another row than [item] names [item]'s file on disk, so deleting [item] must leave it:
         * the same path (two profiles' downloads of one torrent file: libtorrent writes a file
         * where the torrent says, so profile B's copy of A's source went DONE on A's very file),
         * or a torrent download of the same hash and file (or not yet known) that is starting
         * now and has no path yet. A copy in the user's chosen folder (content://) is its own.
         */
        internal fun sharesFile(items: List<DownloadItem>, item: DownloadItem): Boolean {
            val path = item.path?.takeIf { !it.startsWith("content://") }
            val hash = item.infoHash?.takeIf { item.isTorrent }?.lowercase()
            return items.any { o ->
                o.id != item.id && (
                    (path != null && o.path != null && !o.path.startsWith("content://") && samePath(o.path, path)) ||
                        (hash != null && o.isTorrent && o.path == null && o.state == DownloadItem.State.RUNNING &&
                            o.infoHash?.lowercase() == hash && (o.fileIdx == null || o.fileIdx == item.fileIdx))
                    )
            }
        }

        private fun samePath(a: String, b: String): Boolean = a == b || File(a).absoluteFile.normalize() == File(b).absoluteFile.normalize()

        /**
         * The DONE rows whose file is gone ([exists] false; null: can't tell now, left alone). A row
         * with no path names no file to look for: left alone too.
         */
        internal fun missingPlan(items: List<DownloadItem>, exists: (DownloadItem) -> Boolean?): List<String> =
            items.filter { it.state == DownloadItem.State.DONE && it.path != null && exists(it) == false }.map { it.id }

        /** A DONE row whose file is gone: FAILED MISSING, nothing of the old file kept. */
        internal fun markMissing(d: DownloadItem): DownloadItem = d.copy(
            state = DownloadItem.State.FAILED, errorKind = DownloadItem.ErrorKind.MISSING.name, error = null,
            path = null, total = 0, done = 0, segments = null, downloaded = false,
            finalUrl = null, contentType = null, etag = null, lastModified = null,
        )

        /** [Downloads.resume]: a paused or failed one goes back in the queue; anything else as it is (DONE stays DONE). */
        internal fun resumed(d: DownloadItem): DownloadItem = when (d.state) {
            DownloadItem.State.PAUSED, DownloadItem.State.FAILED -> d.copy(state = DownloadItem.State.QUEUED, error = null, errorKind = null)
            else -> d
        }

        /**
         * A Stremio direct link to pick again before it starts: picked more than [REPICK_AFTER_MS]
         * ago, or on another kind of network than [net] (both known). Torrents and finished ones never.
         */
        internal fun pickIsStale(item: DownloadItem, now: Long, net: String?): Boolean {
            if (item.isTorrent || item.url == null || item.downloaded || Stremio.parseKey(item.key) == null) return false
            val old = item.pickedAt?.let { now - it > REPICK_AFTER_MS } == true
            val moved = item.pickedOn != null && net != null && net != item.pickedOn
            return old || moved
        }

        /**
         * [s] is the same release as [item]'s (picked again, it must not turn a 2 GB 1080p
         * download into a 20 GB 4K one): the same addon, and the same binge group when there is
         * one, else a size within 15% of the one advertised. Neither known: not the same.
         */
        internal fun sameFamily(item: DownloadItem, s: StreamItem): Boolean {
            if (!s.direct || s.addonName != item.addonName) return false
            val group = item.bingeGroup?.takeIf { it.isNotBlank() }
            if (group != null) return s.bingeGroup == group
            val want = item.expectedBytes?.takeIf { it > 0 } ?: return false
            val size = DownloadItem.advertisedBytes(s) ?: return false
            return kotlin.math.abs(size - want) <= want * 15 / 100
        }

        /** A VPN's metered-ness, by the networks under it ([underlying], each metered or not): metered only if all are. */
        internal fun meteredBehindVpn(own: Boolean, underlying: List<Boolean>): Boolean =
            if (underlying.isEmpty()) own else underlying.all { it }

        /** Delete watched downloads' rule: a day after the tick was first seen, or after the setting was turned on. */
        internal fun watchedLongEnough(seenAt: Long, since: Long?, now: Long): Boolean =
            now - maxOf(seenAt, since ?: Long.MIN_VALUE) >= DELETE_AFTER_MS

        /**
         * One look at the ticks of the finished downloads (pure). [watched]: is the item's title
         * ticked in its own profile. [deleteSince]: when Delete watched downloads was turned on.
         * A download ticked before it was downloaded ([PRE_WATCHED]) counts only after it was
         * unticked and ticked again.
         */
        internal fun tickPlan(
            items: List<DownloadItem>,
            watched: (DownloadItem) -> Boolean,
            now: Long,
            deleteWatched: Boolean,
            deleteSince: Long?,
            nextEpisode: Boolean,
        ): TickPlan {
            val seen = ArrayList<String>()
            val cleared = ArrayList<String>()
            val delete = ArrayList<String>()
            val next = ArrayList<String>()
            val looked = ArrayList<String>()
            for (d in items) {
                if (d.state != DownloadItem.State.DONE) continue
                if (!watched(d)) {
                    if (d.watchedAt != null || d.nextChecked != null) cleared += d.id
                    continue
                }
                if (d.watchedAt == PRE_WATCHED) continue
                val seenAt = d.watchedAt ?: now.also { seen += d.id }
                if (deleteWatched && watchedLongEnough(seenAt, deleteSince, now)) delete += d.id
                if (d.nextChecked != true) {
                    val stremioEpisode = episodeOf(d) != null &&
                        Stremio.parseKey(d.key)?.first == Stremio.TYPE_SERIES
                    if (nextEpisode && stremioEpisode) next += d.id else looked += d.id
                }
            }
            return TickPlan(seen, cleared, delete, next, looked)
        }

        /** How many of [show]'s episodes after (season, episode) are here or on their way, not watched. */
        internal fun aheadOf(items: List<DownloadItem>, show: String, season: Int, episode: Int, watched: (String) -> Boolean): Int =
            items.count { d ->
                val ep = episodeOf(d) ?: return@count false
                d.isCopy && ep.first == show && (ep.second > season || (ep.second == season && ep.third > episode)) && !watched(d.key)
            }

        /**
         * The episode to download after (season, episode), in watching order ([EpisodeOrder]:
         * season by season, specials only while in the specials): the first one that has aired,
         * isn't ticked and has no copy here ([copies]: keys). Null: none.
         */
        internal fun nextEpisodeToFetch(
            videos: List<Video>, season: Int, episode: Int,
            watched: (String) -> Boolean, copies: Set<String>, now: Long,
        ): Video? = EpisodeOrder.whole(videos.groupBy { it.season }, season) { it.episode }.firstOrNull { v ->
            val later = v.season > season || (v.season == season && v.episode > episode)
            val key = Stremio.key(Stremio.TYPE_SERIES, v.id)
            later && !AirDates.upcoming(AirDates.parse(v.released), now) && !watched(key) && key !in copies
        }

        /**
         * Whether a network counts as metered for Download on Wi-Fi only (the one test, for the
         * callbacks and [readMetered]): not NOT_METERED, unless a 5G plan without a cap says it
         * is TEMPORARILY_NOT_METERED (API 30+).
         */
        fun isMetered(caps: NetworkCapabilities): Boolean {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) return false
            return !(android.os.Build.VERSION.SDK_INT >= 30 &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED))
        }

        /** Which of a title's downloads [stateFor] shows: the most useful first. */
        private val STATE_ORDER = listOf(
            DownloadItem.State.DONE, DownloadItem.State.RUNNING, DownloadItem.State.QUEUED,
            DownloadItem.State.PAUSED, DownloadItem.State.FAILED,
        )
        /** Settings key: content:// tree of the chosen download folder (null = app folder). */
        const val KEY_FOLDER = "download_folder"
        const val MAX_ACTIVE = 2
        private const val MAX_ATTEMPTS = DirectFetch.MAX_ATTEMPTS
        private const val STALL_MS = 10 * 60_000L
    }
}
