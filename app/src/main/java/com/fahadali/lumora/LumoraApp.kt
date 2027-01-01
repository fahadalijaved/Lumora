package com.fahadali.lumora

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.fahadali.lumora.multiview.MultiViewActivity
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.common.requestMaxRefreshRate
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.Settings
import com.fahadali.lumora.data.db.LumoraDatabase
import com.fahadali.lumora.data.epg.EpgRepository
import com.fahadali.lumora.work.RefreshScheduler
import com.fahadali.lumora.work.RefreshWorker
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** How often other devices' progress is asked for while the app stays open. */
private const val FOLLOW_MS = 2 * 60_000L

open class LumoraApp : Application(), SingletonImageLoader.Factory {

    /**
     * Extra interceptors for every HTTP client (addons, artwork, everything). Empty in the app; the
     * server-side screen renders (src/test/.../screens) serve recorded responses through it.
     */
    protected open fun extraInterceptors(): List<okhttp3.Interceptor> = emptyList()

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .apply { extraInterceptors().forEach { addInterceptor(it) } }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Artwork's own client. Every poster, backdrop and logo of a Stremio title comes from ONE host
     * (images.metahub.space), and that host speaks HTTP/1.1, so each request in flight needs its own
     * connection. OkHttp allows 5 per host by default, and [http] is shared with downloads, EPG and
     * addon calls: a logo asked for after Home had queued a screenful of posters waited behind all of
     * them (that was the "logos take ages and sometimes never show" bug). Images get their own
     * dispatcher and pool, so artwork can't be starved by — or starve — the rest of the app.
     */
    private val imageHttp: OkHttpClient by lazy {
        http.newBuilder()
            .dispatcher(Dispatcher().apply { maxRequests = 32; maxRequestsPerHost = IMAGE_PER_HOST })
            // Room to keep every one of those connections warm (the default idle cap is 5, so the
            // extra ones would handshake again on every screen).
            .connectionPool(ConnectionPool(IMAGE_PER_HOST, 5, TimeUnit.MINUTES))
            // An image is small: a stalled one must not hold a slot for the 60 s the rest allows.
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /**
     * When the WHOLE app last went to the background, or 0 while any screen of ours is up.
     * MainActivity used to stamp this in its own onStop — which also fires when our own Player or
     * Details page opens, so coming back from a long film looked like coming back from hours away
     * and replayed the loading curtain.
     */
    @Volatile
    var backgroundedAt = 0L
        private set

    /**
     * Settings › Parental controls › "Ask for the PIN again" (P40): the app came back to the front
     * after longer than that with a locked Stremio profile open. Decided in onActivityStarted
     * itself, because [backgroundedAt] is reset there; MainActivity takes it ([takeRelock]) as it
     * starts and puts "Who's watching?" up with the profile's PIN. Never set by a fold (the screen
     * is away for milliseconds), and dropped when the app goes away again unanswered.
     */
    @Volatile
    var relockPending = false
        private set

    /** [relockPending], once: true for the screen that puts the gate up. */
    fun takeRelock(): Boolean = relockPending.also { relockPending = false }

    /**
     * Coming back right now would ask for the PIN again: away past the setting's time, with the
     * open Stremio profile locked. Phone only (the TV app has no profile lock). MainActivity asks
     * this in onRestart, before onStart decides, so it rebuilds behind the gate without a curtain.
     */
    fun relockDue(): Boolean =
        !TV_APP &&
            Relock.due(settings.prefs.getString(Relock.KEY, null), backgroundedAt, android.os.SystemClock.elapsedRealtime()) &&
            openProfileLocked()

    /** The app is in a Stremio profile (the one used last is the active playlist) and it is locked. */
    private fun openProfileLocked(): Boolean {
        val last = stremioProfiles.lastProfile
        return last > 0 && settings.activePlaylistId == last && profileLock.isLocked(last)
    }

    /** The screen the user is looking at, so app-scope work can put a notice on it. */
    @Volatile
    var foregroundActivity: java.lang.ref.WeakReference<Activity>? = null
        private set

    /** The screen in front right now, if it is still alive (for a notice when the one that asked is gone). */
    val frontActivity: Activity? get() = foregroundActivity?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    private var startedActivities = 0
    private var following: kotlinx.coroutines.Job? = null

    /**
     * What was watched on another device ([com.fahadali.lumora.data.PlaylistRepository.catchUp]): as the app comes to the front,
     * once the screen has had its first moments, and every [FOLLOW_MS] while it stays there (a TV is left open on Home). Not
     * behind a film, and on mobile data only as the app opens: the account sends its whole list each time.
     */
    private fun followOtherDevices() {
        following?.cancel()
        following = appScope.launch {
            kotlinx.coroutines.delay(1_500L)
            var first = true
            while (true) {
                val film = frontActivity?.javaClass?.simpleName?.endsWith("PlayerActivity") == true
                if (first || (!film && !isMetered())) try {
                    repository.catchUp()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("Lumora", "catch up failed", e)
                }
                first = false
                kotlinx.coroutines.delay(FOLLOW_MS)
            }
        }
    }

    /** A screen of this process has been created / started (see onActivityStarted's launch gate). */
    private var sawFirstScreen = false
    private var firstScreenRestored = false
    private var startedOnce = false

    /** Outlives activities: e.g. the player's last resume point is written after it finishes. */
    val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

    val database: LumoraDatabase by lazy { LumoraDatabase.create(this) }

    val settings: Settings by lazy { Settings(this) }

    /** Trakt / Simkl accounts per Stremio profile. */
    val trackers: com.fahadali.lumora.data.trakt.TrackerSync by lazy { com.fahadali.lumora.data.trakt.TrackerSync(this) }

    /** Stremio profiles locked with a PIN. */
    val profileLock: com.fahadali.lumora.data.ProfileLock by lazy { com.fahadali.lumora.data.ProfileLock(settings.prefs) }

    /** Which profiles this phone's fingerprint opens. */
    val profileFinger: com.fahadali.lumora.data.ProfileFinger by lazy { com.fahadali.lumora.data.ProfileFinger(secrets, profileLock) }
    private val tvUnlock by lazy { com.fahadali.lumora.ui.main.TvUnlock(this) }

    /** Where episodes' intros, recaps and credits are (anime, AniSkip): kept per episode. */
    val skips: com.fahadali.lumora.data.SkipSegments by lazy { com.fahadali.lumora.data.SkipSegments(http, java.io.File(filesDir, "skip")) }

    /** Hidden / pinned categories (every category list follows, see PlaylistRepository.observeGroups). */
    val channelNames: com.fahadali.lumora.data.ChannelNames by lazy { com.fahadali.lumora.data.ChannelNames(settings.prefs) }
    val listStates by lazy { com.fahadali.lumora.data.ListStates(settings.prefs) }
    val wrongVideos by lazy { com.fahadali.lumora.data.stremio.WrongVideos(settings.prefs) }
    val listParts: com.fahadali.lumora.data.ListParts by lazy { com.fahadali.lumora.data.ListParts(settings.prefs) }
    val categoryPrefs: com.fahadali.lumora.data.CategoryPrefs by lazy { com.fahadali.lumora.data.CategoryPrefs(settings.prefs) }

    /** On mobile data (or another metered network) right now. */
    fun isMetered(): Boolean = runCatching {
        getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true
    }.getOrDefault(false)

    /** Sign-in keys (Stremio, later Trakt): kept on this phone only, out of device backups. */
    val secrets: android.content.SharedPreferences by lazy { getSharedPreferences("secrets", MODE_PRIVATE) }

    /** How much each profile watched, day by day ("Your year"). On the device only. */
    val tally: com.fahadali.lumora.data.WatchTally by lazy { com.fahadali.lumora.data.WatchTally(getSharedPreferences("watch_tally", MODE_PRIVATE)) }

    /** Movies / episodes watched to the end (ticks in the UI), kept per profile. */
    val watchedStores: com.fahadali.lumora.data.WatchedStores by lazy { com.fahadali.lumora.data.WatchedStores(this) }

    /** [playlistId]'s ticks: the title's own playlist or Stremio profile. */
    fun watchedFor(playlistId: Long): com.fahadali.lumora.data.WatchedStore = watchedStores.forProfile(playlistId)

    /** The ticks of the profile in use (src/tv). The phone asks for the title's own: [watchedFor]. */
    val watched: com.fahadali.lumora.data.WatchedStore
        get() = watchedFor(settings.activePlaylistId.takeIf { it > 0 } ?: stremioProfiles.lastProfile.coerceAtLeast(0))

    /** Phone and TV in sync, and "Play on that device". */
    val sync: com.fahadali.lumora.data.sync.SyncHub by lazy { com.fahadali.lumora.data.sync.SyncHub(this, TV_APP) }

    val repository: PlaylistRepository by lazy { PlaylistRepository(this, database, http, settings) }

    /**
     * What is known about titles beyond their rows (B5, Room v6): year, genres, synopsis, people,
     * air dates. Written by refreshes and every meta fetched; read by the grids, the hero and the
     * title pages without the network.
     */
    val facts: com.fahadali.lumora.data.FactsStore by lazy { com.fahadali.lumora.data.FactsStore(database.facts(), appScope) }

    val stremioProfiles: com.fahadali.lumora.data.stremio.StremioProfiles by lazy {
        com.fahadali.lumora.data.stremio.StremioProfiles(settings.prefs, listOf(stremioAddonPrefs, stremioStreamPrefs))
    }

    /**
     * Every profile's addon lists and the sources remembered per title, out of the default settings
     * file (which is read whole at start and rewritten whole on every settings change). See
     * [com.fahadali.lumora.data.stremio.StremioStores]; moved once by [onCreate]'s migration.
     */
    private val stremioAddonPrefs: android.content.SharedPreferences by lazy {
        getSharedPreferences(com.fahadali.lumora.data.stremio.StremioStores.ADDONS_FILE, MODE_PRIVATE)
    }
    private val stremioStreamPrefs: android.content.SharedPreferences by lazy {
        getSharedPreferences(com.fahadali.lumora.data.stremio.StremioStores.STREAMS_FILE, MODE_PRIVATE)
    }

    /**
     * The ONE HTTP cache for addon catalog pages (search, Discover, genre pages), shared by every
     * profile's repository: two Cache instances on one folder corrupt each other. Catalog pages
     * only; metas, streams and subtitles never go through it (StremioClient). In cacheDir, so
     * never in a device backup.
     */
    val addonCache: okhttp3.Cache by lazy { okhttp3.Cache(java.io.File(cacheDir, "addon-http"), 30L * 1024 * 1024) }

    private val stremioRepos = java.util.concurrent.ConcurrentHashMap<Long, com.fahadali.lumora.data.stremio.StremioRepository>()

    /** An actor's or director's titles, and what age a film is for (one of each for every profile). */
    private val filmography by lazy { com.fahadali.lumora.data.stremio.Filmography(::askWikidata) }
    /** What goes with a title that isn't in English. */
    val sameLanguage by lazy { com.fahadali.lumora.data.stremio.SameLanguage(::askWikidata) }

    /** The films of a film's series, asked once a month at most. */
    val filmSeries by lazy { com.fahadali.lumora.data.stremio.SeriesShelf(java.io.File(cacheDir, "series"), com.fahadali.lumora.data.stremio.FilmSeries(::askWikidata)::of) }
    val ageRatings by lazy { com.fahadali.lumora.data.stremio.AgeRating(::askWikidata) }

    private suspend fun askWikidata(url: String, read: (java.io.Reader) -> Unit) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val request = okhttp3.Request.Builder().url(url).header("User-Agent", "Lumora/${BuildConfig.VERSION_NAME} (Android)").build()
        try {
            http.newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw java.io.IOException("Wikidata answered ${r.code}")
                read((r.body ?: throw java.io.IOException("empty")).charStream())
            }
        } catch (e: Exception) {
            android.util.Log.w("Lumora", "Wikidata: no answer", e)
            throw e
        }
    }

    /**
     * One Stremio repository per profile (its addons, sign-in and remembered sources). Built once:
     * computeIfAbsent makes a second asker (the main thread, while [onCreate]'s warm-up builds the
     * open profile's on IO) wait for that one instead of parsing every manifest again.
     */
    fun stremioFor(profileId: Long): com.fahadali.lumora.data.stremio.StremioRepository =
        stremioRepos.computeIfAbsent(profileId) {
            com.fahadali.lumora.data.stremio.StremioRepository(
                http, settings.prefs, appScope, profileId,
                // Per profile: each has its own addons, so its own metas.
                metaDir = java.io.File(cacheDir, "metas/$profileId"),
                secrets = secrets,
                metered = { isMetered() },
                httpCache = addonCache,
                // Every meta fetched (or read back from disk) is facts for every page (B5). Worked
                // out on the app's scope, not the asker's thread: a copy from disk is heard on the
                // page's main thread, and a long show's meta has hundreds of air dates to read.
                onMeta = { m ->
                    val at = System.currentTimeMillis()
                    appScope.launch {
                        try {
                            facts.put(listOf(com.fahadali.lumora.data.Facts.fromMeta(m, at)))
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            android.util.Log.w("Lumora", "facts: meta ${m.preview.type}:${m.preview.id} not kept", e)
                        }
                    }
                },
                addonPrefs = stremioAddonPrefs,
                streamPrefs = stremioStreamPrefs,
                filmography = filmography,
            )
        }

    /** The current Stremio profile's repository. */
    val stremio: com.fahadali.lumora.data.stremio.StremioRepository get() = stremioFor(stremioProfiles.lastProfile)

    /** Built-in torrent streaming for Stremio torrent sources. */
    private val torrentsLazy = lazy {
        com.fahadali.lumora.data.torrent.TorrentEngine(this).also { engine ->
            // A download of the torrent the player streamed waited for it: it may start now.
            engine.onStreamStopped = { if (downloadsLazy.isInitialized()) downloads.streamReleased() }
        }
    }
    val torrents: com.fahadali.lumora.data.torrent.TorrentEngine by torrentsLazy

    /**
     * The torrent engine only if something already started it. Stopping, pausing or resuming "the
     * torrent" must never build the engine (and load libtorrent's native code) for a stream that
     * isn't one: the player did that on every start, so every playback went through libtorrent.
     */
    val torrentsIfStarted: com.fahadali.lumora.data.torrent.TorrentEngine? get() = if (torrentsLazy.isInitialized()) torrents else null

    /** Downloads (direct links + torrents). */
    private val downloadsLazy = lazy {
        // Pausing, holding or deleting a torrent download never loads libtorrent for nothing.
        com.fahadali.lumora.data.download.Downloads(this, http, { torrents }, appScope, { torrentsIfStarted })
    }
    val downloads: com.fahadali.lumora.data.download.Downloads by downloadsLazy

    val epg: EpgRepository by lazy { EpgRepository(this, database, http) }

    override fun onCreate() {
        super.onCreate()
        // Robolectric's looper stands still: not in unit tests.
        if (BuildConfig.DEBUG && android.os.Build.FINGERPRINT != "robolectric") com.fahadali.lumora.data.StuckLog.start()
        com.fahadali.lumora.ui.main.AvatarDrawable.roundFace = { androidx.core.content.res.ResourcesCompat.getFont(this, R.font.google_sans_rounded_bold) }
        // The room for a torrent, where it is written while it plays; a list asks for each of its rows.
        com.fahadali.lumora.data.stremio.SourcePrefs.freeBytes = object : () -> Long? {
            private var at = 0L
            private var free: Long? = null
            override fun invoke(): Long? {
                val now = android.os.SystemClock.elapsedRealtime()
                if (at == 0L || now - at > 5_000) {
                    free = runCatching { cacheDir.usableSpace }.getOrNull()?.takeIf { it > 0 }
                    at = now
                }
                return free
            }
        }
        // Light / dark choice before the first screen is created.
        com.fahadali.lumora.data.ThemePrefs.apply(this)
        // Where each TMDB-keyed title's logo lives, so it is known before its meta loads.
        com.fahadali.lumora.data.stremio.TitleLogos.init(this)
        com.fahadali.lumora.data.stremio.TitleBackdrops.init(this)
        // Plugin scrapers (Settings > Sources > Plugins): set up on appScope, nothing on this thread.
        com.fahadali.lumora.data.plugins.Plugins.install(this, { http }, appScope)
        // Once: the watched ticks from before each profile had its own go to every Stremio profile.
        appScope.launch {
            try {
                watchedStores.adoptLegacy(repository.stremioProfiles().map { it.id })
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "watched ticks: per-profile move failed (next start retries)", e)
            }
        }
        // Off the main thread: none of it is needed for the first frame, and each piece was a
        // blocking first touch there (the whole settings file, WorkManager's database, binder calls,
        // OkHttp's TLS set-up, every addon manifest parsed with Gson).
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) { warmUp() }
        // The queries' copy of what groups are hidden, now and after every change.
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            categoryPrefs.version.collect {
                try {
                    categoryPrefs.mirror(database.hiddenGroups())
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("Lumora", "hidden groups: not written", e)
                }
            }
        }
        // Browse screens run at the panel's top refresh rate (120 Hz on the Fold) for silky
        // scrolling. Players are left alone so ExoPlayer can match the video's frame rate.
        // Not in the TV app: on a TV the "refresh rate" is the HDMI mode, and the TV player resets
        // it, so every trip between the player and a browse screen switched modes (a black flash).
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {

            override fun onActivityResumed(activity: Activity) {
                foregroundActivity = java.lang.ref.WeakReference(activity)
                if (!TV_APP) tvUnlock.look()
                if (!TV_APP && activity !is PlayerActivity && activity !is MultiViewActivity) activity.requestMaxRefreshRate()
            }
            // Remote / keyboard focus ring on every screen (Android TV).
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                // Before Android 10 there is no onActivityPreCreated: warm the downloads here.
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) warmDownloads()
                // The process's first screen: a fresh launch, or put back after Android killed the app.
                if (!sawFirstScreen) {
                    sawFirstScreen = true
                    firstScreenRestored = savedInstanceState != null
                }
                com.fahadali.lumora.ui.common.FocusRing.install(activity)
            }

            // Fold / unfold safety net (same fix as SamDecryptor): state saved on one screen class and restored
            // on the other can carry view state for a different internal layout (oneui-design picks large-screen
            // variants at 600dp) and crash with "Wrong state class" on a cold start. Stamp the class on save and
            // drop the saved view hierarchy if it no longer matches. Runs before the activity's onCreate.
            override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
                warmDownloads()
                val saved = savedInstanceState ?: return
                if (saved.getBoolean(KEY_LARGE, isLarge(activity)) != isLarge(activity)) {
                    saved.remove(KEY_VIEW_HIERARCHY)
                }
            }
            // Counted across the whole app: moving between our own screens is not "backgrounded".
            // Runs after the activity's own onStart, so MainActivity.onRestart still sees the stamp.
            override fun onActivityStarted(activity: Activity) {
                val firstStart = !startedOnce
                startedOnce = true
                if (startedActivities++ == 0) {
                    followOtherDevices()
                    sync.onFront()
                    if (!TV_APP) tvUnlock.start()
                    // Back from away: "Ask for the PIN again" (P40), decided here, before the stamp goes.
                    // Also the process's first screen put back after Android killed the app, when it
                    // is a page above the main screen (the Player, a title page): the same gate a
                    // cold start and a restored main screen have (MainActivity.gateLockedProfile).
                    // Fresh launches (the widget's channels, notifications) are left as they are.
                    val restoredAbove = firstStart && firstScreenRestored && !TV_APP &&
                        activity !is com.fahadali.lumora.ui.main.MainActivity && openProfileLocked()
                    if (relockDue() || restoredAbove) {
                        relockPending = true
                        // The Player, a title page, Settings…: back to the main screen, where the gate
                        // goes up (CLEAR_TOP closes what was on top; the player saves its place in
                        // onPause / onStop as it always does).
                        if (activity !is com.fahadali.lumora.ui.main.MainActivity) {
                            try {
                                activity.startActivity(com.fahadali.lumora.ui.main.MainActivity.relockIntent(activity))
                            } catch (e: RuntimeException) {
                                android.util.Log.w("Lumora", "relock: couldn't open the main screen", e)
                            }
                        }
                    }
                    backgroundedAt = 0L
                }
            }

            override fun onActivityPaused(activity: Activity) = Unit

            override fun onActivityStopped(activity: Activity) {
                if (--startedActivities <= 0) {
                    startedActivities = 0
                    following?.cancel()
                    sync.onAway()
                    backgroundedAt = android.os.SystemClock.elapsedRealtime()
                    // A gate nobody put up never waits for a later visit: the next return decides again.
                    relockPending = false
                }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {
                outState.putBoolean(KEY_LARGE, isLarge(activity))
            }
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /**
     * [onCreate]'s start-up work, on IO. Each step on its own: one failing never stops the rest.
     * Everything here is lazy and synchronized (or computeIfAbsent), so a screen that asks first
     * simply waits for the build in progress instead of doing it twice.
     */
    private fun warmUp() {
        fun step(name: String, block: () -> Unit) {
            try {
                block()
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "start-up: $name failed", e)
            }
        }
        // Most wanted first. The default settings file (every screen reads it), then the open
        // Stremio profile's addons (Gson over every manifest: Home and MainActivity ask for them
        // right away), OkHttp's client (TLS set-up) and the repository that holds it.
        step("settings") { settings.prefs }
        step("stremio") { stremioProfiles.lastProfile.let { stremioFor(it) } }
        step("http") { http; repository }
        // Once: the big Stremio values move out of the settings file (StremioStores).
        step("stremio stores") {
            com.fahadali.lumora.data.stremio.StremioStores.migrate(settings.prefs, stremioAddonPrefs, stremioStreamPrefs)
        }
        // The refresh notification channel, the periodic jobs (WorkManager's database) and the
        // system's copy of the theme (the splash).
        step("channel") { RefreshWorker.ensureChannel(this) }
        step("schedule") { RefreshScheduler.schedulePeriodic(this) }
        step("theme") { com.fahadali.lumora.data.ThemePrefs.syncSystem(this) }
    }

    /**
     * The downloads list (read and parsed from its file) is built on IO as the first screen is
     * created: MainActivity.onStart asks for it, and that was a file read + Gson on the main thread.
     * Not at process start: a background start (a refresh job) shouldn't start following the
     * network or tidying downloads.
     */
    private fun warmDownloads() {
        if (downloadsWarmed) return
        downloadsWarmed = true
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                downloads
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "start-up: downloads failed", e)
            }
        }
    }
    private var downloadsWarmed = false

    /** One image pipeline: shared OkHttp, big memory cache, disk cache for posters/backdrops. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { imageHttp }))
                // Some of TMDB's title logos are SVG (Law & Order: SVU): without this they failed
                // and the page fell back to the text title.
                add(coil3.svg.SvgDecoder.Factory())
            }
            // 20% of the app's memory class: plenty for smooth scrolling without starving the
            // player and torrent engine (30% got the app killed by lmkd under load).
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.20).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("artwork"))
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
}

val Context.app: LumoraApp get() = applicationContext as LumoraApp

/**
 * Settings › Parental controls › "Ask for the PIN again" (P40, the `relock_after` row): when a
 * locked Stremio profile asks for its PIN again. "Only when Lumora starts" is the default (the cold
 * start, process death and links already ask, R1-11), so nobody is nagged who didn't choose it.
 * Plain rules, so they are unit-tested.
 */
object Relock {
    const val KEY = "relock_after"
    /** Only when Lumora starts (the default). Any other value is minutes away. */
    const val ON_START = "start"

    /** How long away before the PIN is asked again; null: only when Lumora starts. */
    fun limitMs(value: String?): Long? = value?.toLongOrNull()?.takeIf { it > 0 }?.let { it * 60_000L }

    /**
     * The app comes back now ([now], elapsedRealtime) after being away since [backgroundedAt]
     * (0: it never went away, e.g. a cold start, which asks by itself) for at least the limit.
     */
    fun due(value: String?, backgroundedAt: Long, now: Long): Boolean {
        val limit = limitMs(value) ?: return false
        return backgroundedAt > 0L && now - backgroundedAt >= limit
    }

    /** [to] asks less often than [from]: with a parental PIN set, that needs the PIN. */
    fun loosens(from: String?, to: String?): Boolean = (limitMs(to) ?: Long.MAX_VALUE) > (limitMs(from) ?: Long.MAX_VALUE)
}

/** Artwork requests in flight to one host; see [LumoraApp.imageHttp]. */
private const val IMAGE_PER_HOST = 12

/** The Android TV app (flavor tv), as opposed to the touch app. */
private val TV_APP = BuildConfig.FLAVOR == "tv"

private const val KEY_LARGE = "lumora:large_screen"
private const val KEY_VIEW_HIERARCHY = "android:viewHierarchyState"

private fun isLarge(activity: Activity) = activity.resources.configuration.smallestScreenWidthDp >= 600
