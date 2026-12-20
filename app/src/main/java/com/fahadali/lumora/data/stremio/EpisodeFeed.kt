package com.fahadali.lumora.data.stremio

import androidx.core.content.edit
import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.AirDates
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * One episode of a followed show, as the episode feed knows it (R2-04, B4): a new one (aired, not
 * watched) or an upcoming one (the calendar). [videoId] is the addon's video id ("tt0096697:38:4"),
 * [episodeKey] the key it is played, ticked and resumed under. [still] is the episode's own picture
 * (episodes.metahub.space), [poster] / [logo] the show's.
 */
data class FeedEpisode(
    val showKey: String,
    val showName: String,
    val poster: String?,
    val logo: String?,
    val season: Int,
    val episode: Int,
    val title: String,
    val still: String?,
    val releasedMs: Long,
    val videoId: String,
) {
    val episodeKey: String get() = Stremio.key(Stremio.TYPE_SERIES, videoId)
}

/**
 * What the feed says right now. [newByShow]: show key -> its new episodes in (season, episode)
 * order, the show with the most recent one first. [upcoming]: episodes out between a day ago and
 * 45 days from now, by date. [fetchedAt]: the last answer from the addon (0: never).
 * [available] false: no addon of this profile has the catalogs (or an IPTV playlist): hide it all.
 */
data class FeedState(
    val newByShow: Map<String, List<FeedEpisode>>,
    val upcoming: List<FeedEpisode>,
    val fetchedAt: Long,
    val available: Boolean,
)

/** An addon answered with an error status ([code]; a 5xx is worth one more try, a 4xx is not). */
internal class FeedHttpException(val code: Int) : IOException("HTTP $code")

/**
 * New episodes and upcoming dates of the shows a Stremio profile follows (R2-04, B4 / P3 / P4 /
 * P20's data). The idea comes from Stremio's own Calendar and "new episode" badges: the profile's
 * metadata addon (Cinemeta) has two catalogs that take a list of show ids, "last-videos" (each
 * show's latest episodes, `lastVideosIds`) and "calendar-videos" (the episodes around today,
 * `calendarVideosIds`). Both answer `metasDetailed`: whole metas, read with [StremioClient.parseMeta].
 *
 * Followed shows (IMDb tt ids only, at most [MAX_SHOWS]): My List series newest first, then series
 * with a resume point, then series with watched ticks; minus shows the last answer called "Ended"
 * with nothing aired for a year (asked again every 30 days: revivals happen).
 *
 * "New" (see [FeedRules.newEpisodes]): a real season (specials are mixed in), already out
 * (last-videos lists episodes a few days ahead), not ticked, after the furthest-ticked episode in
 * (season, episode) order (The Office's season 9 is dated 2001), not seen, and out within the last
 * 21 days OR after the first time the feed saw the show (its baseline: without it the first run
 * would flag a whole back catalogue).
 *
 * Kept per profile in filesDir/episodes/<profileId>.json (a slim copy, not the 1 MB answers), fresh
 * for 6 h. A failed or cancelled refresh keeps the last good state and is never stored. Nothing here
 * fetches a picture: stills and posters load when a row is on screen. [refresh] is never on a
 * loading-curtain path; pages start it once they are up.
 */
class EpisodeFeed internal constructor(
    /** The Stremio profile (its playlist row id) this feed belongs to. */
    val profileId: Long,
    private val env: Env,
    /** Where it is kept between runs; null: memory only. */
    private val file: File?,
    private val scope: CoroutineScope,
    private val retryDelayMs: Long = RETRY_DELAY_MS,
    private val saveDelayMs: Long = SAVE_DELAY_MS,
) {
    /** Everything the feed needs from the app; tests give their own. */
    internal interface Env {
        fun now(): Long
        /** False for an IPTV playlist (or no such row): the feed stays empty and unavailable. */
        suspend fun isStremio(): Boolean
        fun addons(): List<Addon>
        /** My List series' keys, newest first. */
        suspend fun myListShows(limit: Int): List<String>
        /** Urls of this profile's resume points (Continue watching), newest first. */
        suspend fun resumeShows(): List<String>
        /** This profile's watched ticks. */
        fun ticked(): Set<String>
        /** GET [url]: the body, else [FeedHttpException] for a status or an IOException (InterruptedIOException: a timeout). */
        suspend fun get(url: String): String
        /** The show's row in this profile (Continue watching and Details link to it); null: none. */
        suspend fun showRowId(showKey: String): Long?
        /** Any resume point or Up next of the show in this profile. */
        suspend fun hasResumeRow(showId: String, showRowId: Long?): Boolean
        suspend fun saveUpNext(row: WatchProgressEntity)
        /**
         * When the user last removed [showKey] from Continue watching (R1 B12's log), unless the
         * show was finished again since; null: not removed.
         */
        fun dismissedAt(showKey: String): Long? = null
        /** (title, subtitle) of an episode's resume row, exactly as the player writes them. */
        fun upNextLabels(ep: FeedEpisode): Pair<String, String>
        /** Show keys with "Notify me about new episodes" on (read synchronously by Details' switch). */
        fun notifySet(): Set<String>
        fun setNotifySet(keys: Set<String>)
        fun log(message: String, e: Throwable? = null)
    }

    private val _state = MutableStateFlow<FeedState?>(null)

    /** Null until something is known (the stored copy is read, or the first answer comes). */
    val state: StateFlow<FeedState?> = _state.asStateFlow()

    private val lock = Any()
    /** Guarded by [lock]. */
    private var data = FeedData()
    @Volatile private var stremio: Boolean? = null
    /** Every new episode's key, for [isNew] from the main thread. */
    @Volatile private var newSet: Set<String> = emptySet()
    private val loaded = CompletableDeferred<Unit>()
    private val refreshLock = Mutex()
    private val writeLock = Mutex()
    private val saveGate = Any()
    private var saveDirty = false
    private var saving = false

    init {
        scope.launch(Dispatchers.IO) {
            try {
                val isStremio = env.isStremio()
                stremio = isStremio
                if (!isStremio) {
                    _state.value = UNAVAILABLE
                } else {
                    val stored = file?.takeIf { it.isFile }?.let { FeedStore.read(it.readText()) }
                    if (stored != null) synchronized(lock) { data = stored }
                    recompute()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // An unreadable copy: start again (baselines reset, so nothing floods).
                env.log("episode feed $profileId: stored copy not read", e)
            } finally {
                loaded.complete(Unit)
            }
        }
    }

    /**
     * Asks the addon again unless the last answer is under 6 h old and covers every show followed
     * now ([force]: always, except a second ask within a few seconds). Returns the state, or null
     * when the addon couldn't be reached (the last good state stays, nothing is stored).
     * Requests go one after another, never in parallel.
     */
    suspend fun refresh(force: Boolean = false): FeedState? = withContext(Dispatchers.IO) {
        loaded.await()
        refreshLock.withLock { refreshLocked(force) }
    }

    private suspend fun refreshLocked(force: Boolean): FeedState? {
        val isStremio = stremio ?: try {
            env.isStremio().also { stremio = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("episode feed $profileId: profile not read", e)
            return null
        }
        if (!isStremio) return UNAVAILABLE.also { _state.value = it }
        val addons = env.addons()
        val last = FeedRules.source(addons, EXTRA_LAST)
        val calendar = FeedRules.source(addons, EXTRA_CALENDAR)
        if (last == null && calendar == null) {
            // No addon to ask (nothing is fetched): the pages and badges hide. Not stored, so
            // installing Cinemeta shows it at the next look.
            newSet = emptySet()
            return UNAVAILABLE.also { _state.value = it }
        }
        val now = env.now()
        val followed = try {
            val statuses = synchronized(lock) { HashMap(data.statuses) }
            FeedRules.followed(env.myListShows(MAX_SHOWS), env.resumeShows(), env.ticked(), statuses, now, MAX_SHOWS)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("episode feed $profileId: followed shows not read", e)
            return null
        }
        val (fetchedAt, asked) = synchronized(lock) { data.fetchedAt to data.asked }
        val age = now - fetchedAt
        val covers = fetchedAt > 0 && asked.containsAll(followed.asked)
        if (covers && _state.value?.available == true && age in 0 until (if (force) FORCE_AGAIN_MS else FRESH_MS)) {
            recompute()
            return _state.value
        }
        val answer = try {
            Answer(
                shows = last?.let { catalog(it, followed.asked) }.orEmpty(),
                calendar = calendar?.let { catalog(it, followed.asked) }.orEmpty(),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("episode feed $profileId: refresh failed (the last answer stays)", e)
            return null
        }
        synchronized(lock) { data = FeedRules.merge(data, answer.shows, answer.calendar, followed, now) }
        recompute()
        writeUpNext(now)
        try {
            save()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("episode feed $profileId: not saved", e)
        }
        return _state.value
    }

    private class Answer(val shows: List<Meta>, val calendar: List<Meta>)

    /** One catalog for [ids], [CHUNK] at a time. Throws when any part fails (after one more try). */
    private suspend fun catalog(src: FeedSource, ids: List<String>): List<Meta> {
        val out = ArrayList<Meta>()
        for (chunk in FeedRules.chunks(ids, CHUNK)) {
            val url = src.addon.url("catalog", src.catalog.type, src.catalog.id, mapOf(src.extra to chunk.joinToString(",")))
            out += FeedRules.parseDetailed(getWithRetry(url))
        }
        return out
    }

    /** One more try after a 5xx or a timeout; anything else fails at once. */
    private suspend fun getWithRetry(url: String): String {
        try {
            return env.get(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!FeedRules.retryable(e)) throw e
        }
        if (retryDelayMs > 0) delay(retryDelayMs)
        return env.get(url)
    }

    /**
     * P3: a show whose new episode is the one right after its furthest-ticked episode, with nothing
     * in Continue watching, gets ONE "Up next" row for it (Home's Continue watching shows it). Each
     * episode once: a card the user removed stays removed. A show with a resume point already
     * counts as done too (that card is the show's). So does an episode that was already out when
     * the user removed the show from Continue watching: the player's own Up next card for it isn't
     * in [FeedData.upNextWritten], and writing it brought the removed show back.
     */
    private suspend fun writeUpNext(now: Long) {
        val candidates = synchronized(lock) {
            FeedRules.upNextCandidates(data, env.ticked(), now).filter { it.episodeKey !in data.upNextWritten }
        }
        for (ep in candidates) {
            try {
                // Only when the show's row exists: Continue watching and Details link to it.
                val rowId = env.showRowId(ep.showKey) ?: continue
                val showId = Stremio.parseKey(ep.showKey)?.second ?: continue
                val removed = env.dismissedAt(ep.showKey)?.let { ep.releasedMs <= it } == true
                if (!removed && !env.hasResumeRow(showId, rowId)) {
                    val (title, subtitle) = env.upNextLabels(ep)
                    env.saveUpNext(
                        WatchProgressEntity(
                            url = ep.episodeKey, positionMs = 0, durationMs = 0,
                            playlistId = profileId,
                            title = title, subtitle = subtitle, poster = ep.still ?: ep.poster,
                            detailsChannelId = rowId,
                        )
                    )
                }
                synchronized(lock) { data.upNextWritten += ep.episodeKey }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                env.log("episode feed $profileId: Up next not written", e)
            }
        }
    }

    /** [episodeKey] ("stremio:series:tt…:S:E") is a new episode of a followed show. */
    fun isNew(episodeKey: String): Boolean = episodeKey in newSet

    /** How many new episodes [showKey] has (0: none, or not followed). */
    fun newCount(showKey: String): Int = showKeyOf(showKey)?.let { _state.value?.newByShow?.get(it)?.size } ?: 0

    /** The new episodes' keys: [showKey]'s, or every show's (for Undo: [unmarkSeen]). */
    fun newEpisodeKeys(showKey: String? = null): Set<String> {
        val s = _state.value ?: return emptySet()
        if (showKey == null) return newSet
        val key = showKeyOf(showKey) ?: return emptySet()
        return s.newByShow[key].orEmpty().mapTo(LinkedHashSet()) { it.episodeKey }
    }

    /**
     * The show was looked at (its page opened, its new episode played): its new episodes stop
     * being new. Takes a show key or one of its episodes' keys.
     */
    fun markSeen(showKey: String) {
        val key = showKeyOf(showKey) ?: return
        mutate { d -> d.seen.addAll(newEpisodeKeys(key)) }
    }

    /** Every new episode stops being new (the New episodes page's "Mark all as seen"). */
    fun markAllSeen() = mutate { d -> d.seen.addAll(newSet) }

    /** Undo of [markSeen] / [markAllSeen] with the keys [newEpisodeKeys] gave before it. */
    fun unmarkSeen(episodeKeys: Collection<String>) = mutate { d -> d.seen.removeAll(episodeKeys.toSet()) }

    /** "Notify me about new episodes" is on for [showKey]. */
    fun notifyOn(showKey: String): Boolean = showKeyOf(showKey)?.let { it in env.notifySet() } == true

    /**
     * Turns the show's notifications on / off (the daily job follows: NewEpisodeWork). The caller
     * asks for the notification permission first. Episodes that are already new when it is turned
     * on are not announced: only the ones that come out after.
     */
    fun setNotify(showKey: String, on: Boolean) {
        val key = showKeyOf(showKey) ?: return
        val now = env.notifySet()
        val next = if (on) now + key else now - key
        if (next != now) env.setNotifySet(next)
        if (on) mutate { d -> d.notified.addAll(newEpisodeKeys(key)) }
    }

    /** Any show of this profile has notifications on. */
    internal fun hasNotify(): Boolean = env.notifySet().isNotEmpty()

    /** New episodes of shows with notifications on that haven't been announced yet. */
    internal fun pendingNotifications(): List<FeedEpisode> {
        val s = _state.value ?: return emptyList()
        val on = env.notifySet()
        val done = synchronized(lock) { HashSet(data.notified) }
        return s.newByShow.filterKeys { it in on }.values.flatten().filter { it.episodeKey !in done }
    }

    /** Announced: never again. Stored at once (the background job's process may end right after). */
    internal suspend fun markNotified(episodeKeys: Collection<String>) {
        loaded.await()
        synchronized(lock) { data.notified.addAll(episodeKeys) }
        save()
    }

    /** Derives the state again: ticks changed, a day went by, something was marked seen. */
    internal fun recompute() {
        if (stremio != true) return
        val ticked = env.ticked()
        val now = env.now()
        synchronized(lock) {
            if (data.fetchedAt <= 0L) return
            val s = FeedRules.derive(data, ticked, now)
            newSet = s.newByShow.values.flatten().mapTo(HashSet()) { it.episodeKey }
            _state.value = s
        }
    }

    /** Waits until the stored copy is read (tests). */
    internal suspend fun awaitLoaded() = loaded.await()

    /** Writes now (tests; the background job). */
    internal suspend fun flush() = save()

    /** A change from the UI: applied now (or once the stored copy is read), then saved a moment later. */
    private fun mutate(block: (FeedData) -> Boolean) {
        if (!loaded.isCompleted) {
            scope.launch {
                loaded.await()
                mutate(block)
            }
            return
        }
        val changed = synchronized(lock) { block(data) }
        if (changed) {
            recompute()
            scheduleSave()
        }
    }

    private fun scheduleSave() {
        if (file == null) return
        synchronized(saveGate) {
            saveDirty = true
            if (saving) return
            saving = true
        }
        scope.launch(Dispatchers.IO) {
            delay(saveDelayMs)
            while (true) {
                synchronized(saveGate) {
                    if (!saveDirty) {
                        saving = false
                        return@launch
                    }
                    saveDirty = false
                }
                try {
                    save()
                } catch (e: CancellationException) {
                    synchronized(saveGate) { saving = false }
                    throw e
                } catch (e: Exception) {
                    env.log("episode feed $profileId: not saved", e)
                }
            }
        }
    }

    /** The copy is taken inside the write lock: writes land in the order their copies were made. */
    private suspend fun save() {
        val f = file ?: return
        writeLock.withLock {
            val snapshot = synchronized(lock) { data.copy() }
            withContext(Dispatchers.IO) { FeedStore.writeFile(f, FeedStore.write(snapshot)) }
        }
    }

    companion object {
        const val EXTRA_LAST = "lastVideosIds"
        const val EXTRA_CALENDAR = "calendarVideosIds"
        /** Shows asked about at most (Cinemeta silently cuts a list at 100). */
        internal const val MAX_SHOWS = 100
        /** Ids per request: 50 is ~110 KB gzipped and answers in under 0.2 s. */
        internal const val CHUNK = 50
        internal const val CALL_TIMEOUT_S = 15L
        /** Cinemeta's own max-age for these catalogs. */
        internal const val FRESH_MS = 6L * 60 * 60 * 1000
        /** A forced refresh this soon after the last answer takes that answer (Try again tapped twice). */
        internal const val FORCE_AGAIN_MS = 15_000L
        private const val RETRY_DELAY_MS = 1_000L
        private const val SAVE_DELAY_MS = 1_500L

        internal val UNAVAILABLE = FeedState(emptyMap(), emptyList(), 0L, available = false)

        /** "stremio:series:tt1" for a show key or one of its episodes' keys; null for anything else. */
        internal fun showKeyOf(key: String): String? {
            val (type, id) = Stremio.parseKey(key) ?: return null
            if (type != Stremio.TYPE_SERIES) return null
            return Stremio.key(Stremio.TYPE_SERIES, Stremio.showIdOf(id))
        }
    }
}

/** One feed per Stremio profile for the whole run (an IPTV playlist id gets an empty, unavailable one). */
object EpisodeFeeds {
    private val feeds = ConcurrentHashMap<Long, EpisodeFeed>()
    @Volatile private var jobChecked = false

    fun of(app: LumoraApp, profileId: Long): EpisodeFeed {
        if (!jobChecked) {
            jobChecked = true
            // Once a run: the daily new-episode job matches the switches (a restored backup, an
            // update), without waiting for one to be flipped.
            app.appScope.launch { com.fahadali.lumora.work.NewEpisodeWork.sync(app) }
        }
        return feeds.computeIfAbsent(profileId) { id -> create(app, id) }
    }

    private fun create(app: LumoraApp, profileId: Long): EpisodeFeed {
        val file = if (profileId > 0) File(File(app.filesDir, "episodes"), "$profileId.json") else null
        val feed = EpisodeFeed(profileId, AppEnv(app, profileId), file, app.appScope)
        // A tick (an episode finished, marked watched) can end an episode's "new" at once.
        if (profileId > 0) app.appScope.launch { app.watchedFor(profileId).keys.collect { feed.recompute() } }
        return feed
    }

    /**
     * Where a profile's notify-on shows are kept: in the settings, so Details' switch reads them
     * at once, and named "stremio_…_<id>" so deleting the profile (StremioProfiles.forget) wipes it.
     */
    internal fun notifyKey(profileId: Long) = "stremio_episode_notify_$profileId"

    /** Some show in some profile has "Notify me about new episodes" on. */
    internal fun anyNotify(app: LumoraApp): Boolean = app.settings.prefs.all.any { (k, v) ->
        k.startsWith("stremio_episode_notify_") && (v as? Set<*>)?.isNotEmpty() == true
    }

    /** The profiles with notify-on shows. */
    internal fun notifyProfiles(app: LumoraApp): Set<Long> = app.settings.prefs.all.mapNotNullTo(HashSet<Long>()) { (k, v) ->
        if (k.startsWith("stremio_episode_notify_") && (v as? Set<*>)?.isNotEmpty() == true) {
            k.removePrefix("stremio_episode_notify_").toLongOrNull()
        } else null
    }

    private class AppEnv(private val app: LumoraApp, private val profileId: Long) : EpisodeFeed.Env {
        /** A whole call, connect to last byte: a call of unknown ids once hung for 30 s. */
        private val http by lazy { app.http.newBuilder().callTimeout(EpisodeFeed.CALL_TIMEOUT_S, TimeUnit.SECONDS).build() }

        override fun now() = System.currentTimeMillis()

        override suspend fun isStremio() = profileId > 0 && app.repository.getPlaylist(profileId)?.isStremio == true

        override fun addons() = app.stremioFor(profileId).addons.value

        override suspend fun myListShows(limit: Int) =
            app.repository.observeFavoriteTitles(profileId, listOf(Kind.SERIES), limit).first().map { it.url }

        override suspend fun resumeShows() = app.repository.observeContinueWatching(profileId).first().map { it.url }

        override fun ticked() = app.watchedFor(profileId).keys.value

        override suspend fun get(url: String): String {
            val call = http.newCall(Request.Builder().url(url).header("Accept", "application/json").build())
            return suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation { runCatching { call.cancel() } }
                call.enqueue(object : okhttp3.Callback {
                    override fun onFailure(call: okhttp3.Call, e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }

                    override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                        val result = response.use { res ->
                            runCatching {
                                if (!res.isSuccessful) throw FeedHttpException(res.code)
                                res.body?.string().orEmpty()
                            }
                        }
                        if (cont.isActive) result.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
                    }
                })
            }
        }

        override suspend fun showRowId(showKey: String) = app.repository.channelByUrl(profileId, showKey)?.id

        override suspend fun hasResumeRow(showId: String, showRowId: Long?) =
            app.database.progress().forShow(profileId, showRowId, Stremio.key(Stremio.TYPE_SERIES, "$showId:")).isNotEmpty()

        override suspend fun saveUpNext(row: WatchProgressEntity) = app.repository.saveUpNext(row)

        override fun dismissedAt(showKey: String): Long? {
            val at = app.repository.dismissedAt(profileId, showKey) ?: return null
            // Finished one of its episodes since: the show is being watched again.
            val finished = app.repository.history(profileId).entries.value.firstOrNull { it.key == showKey }?.finishedAt
            return at.takeIf { finished == null || finished <= at }
        }

        // The player's own shape (PlayerActivity's episode queue): "8. Title" over "Show · Season 2".
        // Continue watching, Details' fallback lookup and the Stremio push all read the show's
        // name from the subtitle's first part.
        override fun upNextLabels(ep: FeedEpisode) =
            app.getString(R.string.episode_n_title, ep.episode, ep.title) to
                "${ep.showName} · ${app.getString(R.string.season_n, ep.season)}"

        override fun notifySet(): Set<String> = app.settings.prefs.getStringSet(notifyKey(profileId), emptySet()).orEmpty()

        override fun setNotifySet(keys: Set<String>) {
            app.settings.prefs.edit { putStringSet(notifyKey(profileId), keys.toSet()) }
            com.fahadali.lumora.work.NewEpisodeWork.sync(app)
        }

        override fun log(message: String, e: Throwable?) {
            android.util.Log.w("Lumora", message, e)
        }
    }
}

/** The addon catalog asked: [extra] is the id list's name ("lastVideosIds"). */
internal data class FeedSource(val addon: Addon, val catalog: CatalogDef, val extra: String)

/** One episode as kept: [released] in epoch ms (null: no date). */
internal data class StoredEpisode(
    val id: String,
    val season: Int,
    val episode: Int,
    val released: Long?,
    val title: String,
    val still: String?,
)

/** One show as kept: what a row needs, and its episodes from the answer. */
internal data class StoredShow(
    val id: String,
    val name: String,
    val poster: String?,
    val logo: String?,
    val status: String?,
    val episodes: List<StoredEpisode>,
)

/** What the last answer said about a show: "Continuing" / "Ended", its newest video, when. */
internal data class ShowStatus(val status: String?, val lastVideo: Long?, val checkedAt: Long)

/** The followed shows: [asked] (in priority order, capped), [all] (every one found, uncapped). */
internal data class Followed(val asked: List<String>, val all: Set<String>)

/** The feed as kept on disk (guarded by EpisodeFeed's lock). */
internal class FeedData(
    var fetchedAt: Long = 0L,
    /** From last-videos: each show's latest episodes. */
    var shows: List<StoredShow> = emptyList(),
    /** From calendar-videos: only the episodes around today. */
    var calendar: List<StoredShow> = emptyList(),
    /** The ids the last answer was for (a newly followed show makes it stale). */
    var asked: Set<String> = emptySet(),
    /** Show id -> the first time the feed saw it. */
    val baselines: MutableMap<String, Long> = HashMap(),
    /** Episode keys marked seen. */
    val seen: MutableSet<String> = LinkedHashSet(),
    val statuses: MutableMap<String, ShowStatus> = HashMap(),
    /** Episode keys an Up next row was written for (or would have been: the show had a card). */
    val upNextWritten: MutableSet<String> = LinkedHashSet(),
    /** Episode keys already announced by a notification. */
    val notified: MutableSet<String> = LinkedHashSet(),
) {
    fun copy() = FeedData(
        fetchedAt, shows, calendar, asked, HashMap(baselines), LinkedHashSet(seen), HashMap(statuses),
        LinkedHashSet(upNextWritten), LinkedHashSet(notified),
    )
}

/** The feed's rules, pure (no Android): what is followed, new, upcoming, and Up next. */
internal object FeedRules {
    const val DAY_MS = 24L * 60 * 60 * 1000
    /** An episode out this recently is new even without a baseline before it. */
    const val NEW_WINDOW_MS = 21 * DAY_MS
    const val UPCOMING_BEFORE_MS = DAY_MS
    const val UPCOMING_AHEAD_MS = 45 * DAY_MS
    /** The calendar's episodes are kept this far ahead (the window moves on between answers). */
    const val CALENDAR_KEEP_MS = 60 * DAY_MS
    const val ENDED_QUIET_MS = 365 * DAY_MS
    const val ENDED_RECHECK_MS = 30 * DAY_MS
    private const val MAX_SEEN = 4000
    private const val MAX_MARKS = 2000
    private const val MAX_STATUSES = 1500

    private val TT = Regex("^tt\\d+$")
    private const val SERIES_PREFIX = "stremio:series:"

    fun isImdbShow(id: String) = TT.matches(id)

    /** The first addon with a series catalog that requires [extra]. */
    fun source(addons: List<Addon>, extra: String): FeedSource? {
        for (a in addons) {
            val c = a.manifest.catalogs.firstOrNull { it.type == Stremio.TYPE_SERIES && extra in it.required } ?: continue
            return FeedSource(a, c, extra)
        }
        return null
    }

    fun <T> chunks(ids: List<T>, size: Int): List<List<T>> = ids.chunked(size.coerceAtLeast(1))

    fun retryable(e: Throwable): Boolean = (e is FeedHttpException && e.code >= 500) || e is InterruptedIOException

    /** A metasDetailed answer: unknown ids, films and Kitsu ids come back as null entries (skipped). */
    fun parseDetailed(body: String): List<Meta> {
        val o = JsonParser.parseString(body) as? JsonObject ?: throw IOException("Not a catalog answer")
        val arr = o.get("metasDetailed") as? JsonArray ?: return emptyList()
        return arr.mapNotNull { e -> (e as? JsonObject)?.let { StremioClient.parseMeta(it, Stremio.TYPE_SERIES) } }
    }

    /** The show id ("tt1") behind a series key or an episode key; null for anything else. */
    fun showIdOf(key: String): String? {
        val (type, id) = Stremio.parseKey(key) ?: return null
        if (type != Stremio.TYPE_SERIES) return null
        return Stremio.showIdOf(id).takeIf(::isImdbShow)
    }

    /** "Ended" with nothing aired for a year, and asked less than 30 days ago: not asked now. */
    fun quietEnded(st: ShowStatus?, now: Long): Boolean =
        st != null && st.status.equals("Ended", ignoreCase = true) &&
            (st.lastVideo == null || st.lastVideo < now - ENDED_QUIET_MS) &&
            now - st.checkedAt < ENDED_RECHECK_MS

    /**
     * Followed shows, IMDb ids only: My List series (newest first), then shows with a resume point,
     * then shows with ticks (ones still airing first, then ones never asked about, then the rest;
     * most ticks first). Quiet ended shows are left out; at most [max] are asked.
     */
    fun followed(
        myList: List<String>,
        resume: List<String>,
        ticked: Set<String>,
        statuses: Map<String, ShowStatus>,
        now: Long,
        max: Int,
    ): Followed {
        val all = LinkedHashSet<String>()
        myList.mapNotNullTo(all, ::showIdOf)
        resume.mapNotNullTo(all, ::showIdOf)
        val counts = HashMap<String, Int>()
        for (k in ticked) showIdOf(k)?.let { counts[it] = (counts[it] ?: 0) + 1 }
        fun rank(id: String): Int {
            val st = statuses[id] ?: return 1
            return if (st.status.equals("Ended", true) && (st.lastVideo ?: 0L) < now - ENDED_QUIET_MS) 2 else 0
        }
        counts.keys.filter { it !in all }
            .sortedWith(compareBy<String>({ rank(it) }, { -(statuses[it]?.lastVideo ?: 0L) }, { -(counts[it] ?: 0) }, { it }))
            .forEach { all += it }
        val asked = all.filter { !quietEnded(statuses[it], now) }.take(max)
        return Followed(asked, all)
    }

    /** A show as kept, from its meta; [keep] picks the episodes. Null for a non-IMDb id. */
    fun storedShow(m: Meta, keep: (Video, Long?) -> Boolean = { _, _ -> true }): StoredShow? {
        val id = listOfNotNull(m.preview.id, m.imdbId).firstOrNull(::isImdbShow) ?: return null
        return StoredShow(
            id = id,
            name = m.preview.name,
            poster = m.preview.poster,
            logo = m.preview.logo,
            status = m.status,
            episodes = m.videos.mapNotNull { v ->
                val r = AirDates.parse(v.released)
                if (!keep(v, r)) null else StoredEpisode(v.id, v.season, v.episode, r, v.title, v.thumbnail)
            },
        )
    }

    /**
     * A good answer folded into [old]: the shows and calendar replaced, statuses updated, baselines
     * kept for followed shows (a new one starts now), and the seen / Up next / notified marks kept
     * only while they can still mean something (an episode still listed, a show still followed).
     */
    fun merge(old: FeedData, lastVideos: List<Meta>, calendarVideos: List<Meta>, followed: Followed, now: Long): FeedData {
        val shows = lastVideos.mapNotNull { storedShow(it) }.distinctBy { it.id }
        val calendar = calendarVideos.mapNotNull { m ->
            storedShow(m) { v, r -> v.season > 0 && r != null && r >= now - UPCOMING_BEFORE_MS && r <= now + CALENDAR_KEEP_MS }
        }.filter { it.episodes.isNotEmpty() }.distinctBy { it.id }
        val statuses = HashMap(old.statuses)
        for (m in lastVideos + calendarVideos) {
            val id = listOfNotNull(m.preview.id, m.imdbId).firstOrNull(::isImdbShow) ?: continue
            val newest = m.videos.mapNotNull { AirDates.parse(it.released) }.maxOrNull()
            val before = statuses[id]?.takeIf { it.checkedAt == now }
            statuses[id] = ShowStatus(
                status = m.status ?: before?.status,
                lastVideo = listOfNotNull(newest, before?.lastVideo).maxOrNull(),
                checkedAt = now,
            )
        }
        if (statuses.size > MAX_STATUSES) {
            statuses.entries.sortedBy { it.value.checkedAt }.take(statuses.size - MAX_STATUSES).forEach { statuses.remove(it.key) }
        }
        val baselines = HashMap<String, Long>()
        for (id in followed.all) old.baselines[id]?.let { baselines[id] = it }
        for (s in shows) baselines.putIfAbsent(s.id, now)
        val listed = shows.associate { s -> s.id to s.episodes.mapTo(HashSet()) { episodeKey(it) } }
        fun keep(marks: Set<String>, max: Int): LinkedHashSet<String> {
            val out = LinkedHashSet<String>()
            for (k in marks) {
                val sid = showIdOf(k) ?: continue
                val eps = listed[sid]
                if (if (eps != null) k in eps else sid in followed.all) out += k
            }
            return if (out.size <= max) out else LinkedHashSet(out.toList().takeLast(max))
        }
        return FeedData(
            fetchedAt = now,
            shows = shows,
            calendar = calendar,
            asked = followed.asked.toSet(),
            baselines = baselines,
            seen = keep(old.seen, MAX_SEEN),
            statuses = statuses,
            upNextWritten = keep(old.upNextWritten, MAX_MARKS),
            notified = keep(old.notified, MAX_SEEN),
        )
    }

    fun episodeKey(e: StoredEpisode) = Stremio.key(Stremio.TYPE_SERIES, e.id)

    /** (season, episode) of each show's furthest-ticked real episode, from the ticks' keys. */
    fun furthestTicked(ticked: Set<String>): Map<String, Pair<Int, Int>> {
        val out = HashMap<String, Pair<Int, Int>>()
        for (k in ticked) {
            if (!k.startsWith(SERIES_PREFIX)) continue
            val parts = k.substring(SERIES_PREFIX.length).split(':')
            if (parts.size != 3 || !isImdbShow(parts[0])) continue
            val s = parts[1].toIntOrNull() ?: continue
            val e = parts[2].toIntOrNull() ?: continue
            if (s <= 0) continue
            val was = out[parts[0]]
            if (was == null || after(s, e, was.first, was.second)) out[parts[0]] = s to e
        }
        return out
    }

    fun after(s1: Int, e1: Int, s2: Int, e2: Int) = s1 > s2 || (s1 == s2 && e1 > e2)

    private val ORDER = compareBy<StoredEpisode>({ it.season }, { it.episode })

    /**
     * Out, unticked, after the furthest-ticked episode (in (season, episode) order: dates lie),
     * and out within the last 21 days or after the show's [baseline]. [seen] episodes are left out
     * (pass an empty set for Up next, which doesn't care what was looked at).
     */
    fun newEpisodes(
        show: StoredShow,
        ticked: Set<String>,
        furthest: Pair<Int, Int>?,
        seen: Set<String>,
        baseline: Long?,
        now: Long,
    ): List<StoredEpisode> {
        // A ticked episode the ticks' keys don't name the usual way still counts as watched.
        var far = furthest
        for (e in show.episodes) if (e.season > 0 && episodeKey(e) in ticked) {
            if (far == null || after(e.season, e.episode, far.first, far.second)) far = e.season to e.episode
        }
        return show.episodes.filter { e ->
            val r = e.released ?: return@filter false
            val key = episodeKey(e)
            e.season > 0 && r <= now && key !in ticked && key !in seen &&
                (far == null || after(e.season, e.episode, far.first, far.second)) &&
                (r >= now - NEW_WINDOW_MS || (baseline != null && r > baseline))
        }.distinctBy { it.id }.sortedWith(ORDER)
    }

    fun feedEpisode(show: StoredShow, e: StoredEpisode) = FeedEpisode(
        showKey = Stremio.key(Stremio.TYPE_SERIES, show.id),
        showName = show.name,
        poster = show.poster,
        logo = show.logo,
        season = e.season,
        episode = e.episode,
        title = e.title,
        still = e.still,
        releasedMs = e.released ?: 0L,
        videoId = e.id,
    )

    fun derive(data: FeedData, ticked: Set<String>, now: Long): FeedState {
        val furthest = furthestTicked(ticked)
        val fresh = ArrayList<Pair<StoredShow, List<StoredEpisode>>>()
        for (show in data.shows) {
            val eps = newEpisodes(show, ticked, furthest[show.id], data.seen, data.baselines[show.id], now)
            if (eps.isNotEmpty()) fresh += show to eps
        }
        val newByShow = LinkedHashMap<String, List<FeedEpisode>>()
        fresh.sortedWith(compareByDescending<Pair<StoredShow, List<StoredEpisode>>> { (_, eps) -> eps.maxOf { it.released ?: 0L } }
            .thenBy { it.first.name.lowercase() })
            .forEach { (show, eps) -> newByShow[Stremio.key(Stremio.TYPE_SERIES, show.id)] = eps.map { feedEpisode(show, it) } }
        return FeedState(newByShow, upcoming(data, ticked, now), data.fetchedAt, available = true)
    }

    /**
     * Out between a day ago and 45 days from now, real seasons only, not ticked, by date. From the
     * calendar, plus last-videos' episodes a few days ahead (the same episode once).
     */
    fun upcoming(data: FeedData, ticked: Set<String>, now: Long): List<FeedEpisode> {
        val ids = HashSet<String>()
        val out = ArrayList<FeedEpisode>()
        for (show in data.calendar + data.shows) for (e in show.episodes) {
            val r = e.released ?: continue
            if (e.season <= 0 || r < now - UPCOMING_BEFORE_MS || r > now + UPCOMING_AHEAD_MS) continue
            if (episodeKey(e) in ticked || !ids.add(e.id)) continue
            out += feedEpisode(show, e)
        }
        return out.sortedWith(compareBy<FeedEpisode>({ it.releasedMs }, { it.showName.lowercase() }, { it.season }, { it.episode }))
    }

    /**
     * Each show's first new episode when it is the one right after the furthest-ticked episode
     * (the next in the show's own list, or by number when that one isn't listed: E+1, or the next
     * season's E1). Shows nobody has ticked have nothing to continue.
     */
    fun upNextCandidates(data: FeedData, ticked: Set<String>, now: Long): List<FeedEpisode> {
        val furthestAll = furthestTicked(ticked)
        val out = ArrayList<FeedEpisode>()
        for (show in data.shows) {
            var far = furthestAll[show.id]
            for (e in show.episodes) if (e.season > 0 && episodeKey(e) in ticked) {
                if (far == null || after(e.season, e.episode, far.first, far.second)) far = e.season to e.episode
            }
            val furthest = far ?: continue
            val first = newEpisodes(show, ticked, furthest, emptySet(), data.baselines[show.id], now).firstOrNull() ?: continue
            val listed = show.episodes.filter { it.season > 0 }.distinctBy { it.season to it.episode }.sortedWith(ORDER)
            val at = listed.indexOfFirst { it.season == furthest.first && it.episode == furthest.second }
            val adjacent = if (at >= 0) {
                listed.getOrNull(at + 1)?.let { it.season == first.season && it.episode == first.episode } == true
            } else {
                (first.season == furthest.first && first.episode == furthest.second + 1) ||
                    (first.season == furthest.first + 1 && first.episode == 1)
            }
            if (adjacent) out += feedEpisode(show, first)
        }
        return out
    }
}

/** The feed's file: a small JSON of its own (the shows and episodes kept slim, short field names). */
internal object FeedStore {
    private const val VERSION = 1

    fun write(d: FeedData): String = JsonObject().apply {
        addProperty("v", VERSION)
        addProperty("fetchedAt", d.fetchedAt)
        add("asked", strings(d.asked))
        add("shows", shows(d.shows))
        add("calendar", shows(d.calendar))
        add("baselines", JsonObject().also { o -> d.baselines.forEach { (k, v) -> o.addProperty(k, v) } })
        add("seen", strings(d.seen))
        add("statuses", JsonObject().also { o ->
            d.statuses.forEach { (k, s) ->
                o.add(k, JsonObject().apply {
                    addProperty("st", s.status)
                    addProperty("lv", s.lastVideo)
                    addProperty("at", s.checkedAt)
                })
            }
        })
        add("upNext", strings(d.upNextWritten))
        add("notified", strings(d.notified))
    }.toString()

    /** Null when the text isn't a feed of ours (it is then started again). */
    fun read(text: String): FeedData? = try {
        val o = JsonParser.parseString(text) as? JsonObject
        if (o == null || (o.long("v") ?: 0L) > VERSION) null
        else FeedData(
            fetchedAt = o.long("fetchedAt") ?: 0L,
            shows = readShows(o.get("shows")),
            calendar = readShows(o.get("calendar")),
            asked = readStrings(o.get("asked")).toSet(),
            baselines = (o.get("baselines") as? JsonObject)?.entrySet()?.mapNotNull { (k, v) -> long(v)?.let { k to it } }
                ?.toMap(HashMap()) ?: HashMap(),
            seen = LinkedHashSet(readStrings(o.get("seen"))),
            statuses = (o.get("statuses") as? JsonObject)?.entrySet()?.mapNotNull { (k, v) ->
                val s = v as? JsonObject ?: return@mapNotNull null
                k to ShowStatus(s.str("st"), s.long("lv"), s.long("at") ?: 0L)
            }?.toMap(HashMap()) ?: HashMap(),
            upNextWritten = LinkedHashSet(readStrings(o.get("upNext"))),
            notified = LinkedHashSet(readStrings(o.get("notified"))),
        )
    } catch (_: Exception) {
        null
    }

    /** Through a temp file and a replacing move: a write cut short never leaves half a file. */
    fun writeFile(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun strings(values: Collection<String>) = JsonArray().also { a -> values.forEach { a.add(it) } }

    private fun shows(list: List<StoredShow>) = JsonArray().also { a ->
        list.forEach { s ->
            a.add(JsonObject().apply {
                addProperty("id", s.id)
                addProperty("name", s.name)
                addProperty("poster", s.poster)
                addProperty("logo", s.logo)
                addProperty("status", s.status)
                add("eps", JsonArray().also { eps ->
                    s.episodes.forEach { e ->
                        eps.add(JsonObject().apply {
                            addProperty("id", e.id)
                            addProperty("s", e.season)
                            addProperty("e", e.episode)
                            addProperty("r", e.released)
                            addProperty("t", e.title)
                            addProperty("i", e.still)
                        })
                    }
                })
            })
        }
    }

    private fun readShows(e: JsonElement?): List<StoredShow> = (e as? JsonArray)?.mapNotNull { x ->
        val s = x as? JsonObject ?: return@mapNotNull null
        StoredShow(
            id = s.str("id") ?: return@mapNotNull null,
            name = s.str("name").orEmpty(),
            poster = s.str("poster"),
            logo = s.str("logo"),
            status = s.str("status"),
            episodes = (s.get("eps") as? JsonArray)?.mapNotNull { y ->
                val ep = y as? JsonObject ?: return@mapNotNull null
                StoredEpisode(
                    id = ep.str("id") ?: return@mapNotNull null,
                    season = ep.long("s")?.toInt() ?: 0,
                    episode = ep.long("e")?.toInt() ?: 0,
                    released = ep.long("r"),
                    title = ep.str("t").orEmpty(),
                    still = ep.str("i"),
                )
            }.orEmpty(),
        )
    }.orEmpty()

    private fun readStrings(e: JsonElement?): List<String> =
        (e as? JsonArray)?.mapNotNull { x -> x.takeIf { it.isJsonPrimitive }?.asString }.orEmpty()

    private fun JsonObject.str(k: String): String? = get(k)?.takeIf { it.isJsonPrimitive }?.asString
    private fun JsonObject.long(k: String): Long? = long(get(k))
    private fun long(e: JsonElement?): Long? =
        e?.takeIf { it.isJsonPrimitive }?.let { try { it.asLong } catch (_: Exception) { null } }
}
