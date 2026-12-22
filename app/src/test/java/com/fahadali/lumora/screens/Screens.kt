package com.fahadali.lumora.screens

import android.app.Activity
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.test.core.app.ApplicationProvider
import com.fahadali.lumora.data.HistoryEntry
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.FavoriteEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.data.db.RecentChannelEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.stremio.EpisodeFeeds
import com.fahadali.lumora.data.stremio.FeedData
import com.fahadali.lumora.data.stremio.FeedStore
import com.fahadali.lumora.data.stremio.StoredEpisode
import com.fahadali.lumora.data.stremio.StoredShow
import com.fahadali.lumora.data.stremio.Stremio
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Shared steps of the screen renders. Only shared seeds and captures live here: a package's own
 * helpers go in its own test file.
 */
object Screens {
    val out: String get() = System.getProperty("screens.out") ?: "build/screens"

    /** The Fold's cover screen (and the desk's left pane), dark, at the phone's density. */
    const val COVER = "w384dp-h896dp-port-night-450dpi"

    /** The cover screen held sideways: how the player is always seen there (it is landscape only). */
    const val SIDEWAYS = "w896dp-h384dp-land-night-450dpi"

    /** Every page in light mode (-Pscreens.light): the pictures keep their names, "_dark" included. */
    val light: Boolean get() = System.getProperty("screens.light") == "true"

    /** Every page in another language (-Pscreens.lang=ar), "" for English. Tests that look for English words fail there. */
    val lang: String get() = System.getProperty("screens.lang").orEmpty()

    /** The Fold unfolded, landscape, dark, at the phone's density. */
    const val UNFOLDED = "w802dp-h890dp-land-night-450dpi"

    fun app(): ScreensApp = ApplicationProvider.getApplicationContext()

    private const val WATCHDOG_GEN = "lumora.screens.watchdog"

    /**
     * After [seconds], writes every thread's stack to <out>/hang-<name>.txt (a render that hangs
     * says where). Robolectric only lets the test thread drive the main looper, so this is a plain
     * daemon thread rather than a JUnit timeout.
     */
    fun watchdog(name: String, seconds: Long = 180) {
        // Only the latest watchdog may fire: the next test's call means this one finished (they run
        // one after another in a JVM), so an old timer can't blame the test running 180 s later.
        // A system property, because Robolectric may load this object in more than one class loader.
        val gen = synchronized(System.getProperties()) {
            ((System.getProperty(WATCHDOG_GEN)?.toLongOrNull() ?: 0L) + 1).also { System.setProperty(WATCHDOG_GEN, it.toString()) }
        }
        Thread {
            Thread.sleep(seconds * 1000)
            if (System.getProperty(WATCHDOG_GEN) != gen.toString()) return@Thread
            File(out).mkdirs()
            // Twenty snapshots of the main thread 0.5 s apart: a loop shows the frames it goes through.
            val main = StringBuilder()
            repeat(20) { n ->
                Thread.getAllStackTraces().entries.firstOrNull { it.key.name.contains("Main Thread") }?.let { (t, st) ->
                    main.append("=== snapshot $n \"${t.name}\" ${t.state}\n")
                    st.forEach { main.append("    at ").append(it).append('\n') }
                }
                Thread.sleep(500)
            }
            File(out, "hang-$name.txt").writeText(main.toString())
        }.apply { isDaemon = true }.start()
    }

    /** A Stremio profile named "Me" with Cinemeta installed and refreshed from the fixtures. */
    fun seedStremioProfile(): Long = runBlocking {
        val app = app()
        val p = app.repository.createStremioProfile("Me")
        app.stremioFor(p.id).ensureDefaults()
        runCatching { app.repository.refresh(p.id) }
        // Straight into that profile: no IPTV / Stremio question, no "Who's watching?".
        app.settings.prefs.edit().putBoolean("ask_source_at_start", false).commit()
        app.stremioProfiles.lastProfile = p.id
        app.settings.activePlaylistId = p.id
        p.id
    }

    /**
     * Something in every section a Stremio profile's Library tab has (round 3 critics: the tab was
     * only ever rendered empty): Continue watching (a film part-way: the Continue card; two episodes
     * under it), My List with films AND shows (its Movies | Series toggle and sort), New episodes
     * and Coming up (the episode feed as its last answer left it, fresh: the page asks nothing),
     * Watched (the history) and the Downloads card (finished and paused ones only: nothing starts
     * downloading). Written straight to Room and the files (no account, no network); call after
     * [seedStremioProfile] and before the activity starts.
     */
    fun seedLibrary(pid: Long) = runBlocking {
        val app = app()
        val db = app.database
        val repo = app.repository
        val now = System.currentTimeMillis()
        val minute = 60_000L
        val hour = 60 * minute
        val day = 24 * hour
        fun poster(id: String) = "https://images.metahub.space/poster/medium/$id/img"
        fun backdrop(id: String) = "https://images.metahub.space/background/medium/$id/img"

        // Downloads first (the app reads its file once, the first time anything asks): two finished
        // episodes as the title page stores them ("Show · S1 · E1" over "Pilot · 1080p · 1.4 GB"),
        // a finished film and a paused one. The finished ones have a (tiny) file on disk: a DONE
        // row whose file is gone becomes "missing" (Downloads.verifyFiles, W6-DLFIX).
        val dlDir = File(app.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: app.filesDir, "Lumora").apply { mkdirs() }
        fun file(name: String) = File(dlDir, name).apply { writeBytes(ByteArray(16) { 0x1A }) }.path
        fun episode(e: Int, name: String) = DownloadItem(
            id = "stremio:series:tt0903747:1:$e|https://dl.example.com/bb-1-$e.mkv",
            title = "Breaking Bad · S1 · E$e", subtitle = "$name · 1080p · 1.4 GB", poster = poster("tt0903747"),
            url = "https://dl.example.com/bb-1-$e.mkv", total = 1_400_000_000L, done = 1_400_000_000L,
            path = file("Breaking Bad · S1 · E$e.mkv"),
            state = DownloadItem.State.DONE, createdAt = now - day, downloaded = true,
            progressKey = "stremio:series:tt0903747:1:$e", playlistId = pid,
            showKey = "stremio:series:tt0903747", showTitle = "Breaking Bad", season = 1, episode = e,
            still = backdrop("tt0903747"),
        )
        val downloads = listOf(
            DownloadItem(
                id = "stremio:movie:tt0133093|https://dl.example.com/matrix.mkv",
                title = "The Matrix", subtitle = "1080p · 2.0 GB", poster = poster("tt0133093"),
                url = "https://dl.example.com/matrix.mkv", total = 2_000_000_000L, done = 900_000_000L,
                state = DownloadItem.State.PAUSED, createdAt = now - hour,
                progressKey = "stremio:movie:tt0133093", playlistId = pid,
            ),
            DownloadItem(
                id = "stremio:movie:tt1375666|https://dl.example.com/inception.mkv",
                title = "Inception", subtitle = "4K · 3.1 GB", poster = poster("tt1375666"),
                url = "https://dl.example.com/inception.mkv", total = 3_100_000_000L, done = 3_100_000_000L,
                path = file("Inception.mkv"),
                state = DownloadItem.State.DONE, createdAt = now - 3 * day, downloaded = true,
                progressKey = "stremio:movie:tt1375666", playlistId = pid,
            ),
            episode(1, "Pilot"),
            episode(2, "Cat's in the Bag..."),
        )
        File(app.filesDir, "downloads.json").writeText(Gson().toJson(downloads))

        // My List: titles the catalogs may not list get their row (as PlaylistRepository.setFavorite
        // stores them), then the favourite. Newest first: the order below.
        val films = listOf(
            Triple("tt0133093", "The Matrix", "8.7"), Triple("tt1375666", "Inception", "8.8"),
            Triple("tt0468569", "The Dark Knight", "9.0"), Triple("tt0111161", "The Shawshank Redemption", "9.3"),
            Triple("tt0137523", "Fight Club", "8.8"), Triple("tt0110912", "Pulp Fiction", "8.9"),
        )
        val shows = listOf(
            Triple("tt0903747", "Breaking Bad", "9.5"), Triple("tt0944947", "Game of Thrones", "9.2"),
            Triple("tt2861424", "Rick and Morty", "9.1"),
        )
        var n = 0
        for ((list, kind, type) in listOf(Triple(films, Kind.MOVIE, Stremio.TYPE_MOVIE), Triple(shows, Kind.SERIES, Stremio.TYPE_SERIES))) {
            for ((id, name, rating) in list) {
                val url = Stremio.key(type, id)
                if (db.channels().byUrl(pid, url) == null) {
                    db.channels().insertAll(listOf(
                        ChannelEntity(
                            playlistId = pid, position = Int.MAX_VALUE, name = name,
                            groupTitle = PlaylistRepository.STREMIO_LIBRARY_GROUP, logo = poster(id), url = url,
                            kind = kind, rating = rating,
                        ),
                    ))
                }
                db.channels().addFavorite(FavoriteEntity(pid, url, now - n++ * hour))
            }
        }

        // Continue watching: The Matrix 54 min in (the card), two episodes under it as the player
        // saves them ("3. <episode>" under "<show> · Season 2").
        val film = Stremio.key(Stremio.TYPE_MOVIE, "tt0133093")
        repo.saveProgress(
            pid, film, 54 * minute, 136 * minute,
            WatchProgressEntity(film, 54 * minute, 136 * minute, playlistId = pid, title = "The Matrix (1999)", poster = poster("tt0133093")),
            push = false,
        )
        val bb = Stremio.key(Stremio.TYPE_SERIES, "tt0903747:2:3")
        repo.saveProgress(
            pid, bb, 20 * minute, 47 * minute,
            WatchProgressEntity(bb, 20 * minute, 47 * minute, updatedAt = now - hour, playlistId = pid,
                title = "3. Bit by a Dead Bee", subtitle = "Breaking Bad · Season 2", poster = poster("tt0903747")),
            push = false,
        )
        val got = Stremio.key(Stremio.TYPE_SERIES, "tt0944947:8:4")
        repo.saveProgress(
            pid, got, 31 * minute, 78 * minute,
            WatchProgressEntity(got, 31 * minute, 78 * minute, updatedAt = now - 3 * hour, playlistId = pid,
                title = "4. The Last of the Starks", subtitle = "Game of Thrones · Season 8", poster = poster("tt0944947")),
            push = false,
        )

        // Watched: oldest first, each one goes to the front.
        val h = repo.history(pid)
        h.loaded()
        h.record(HistoryEntry("stremio:movie:tt0111161", "The Shawshank Redemption", poster("tt0111161"), Kind.MOVIE, null, now - 9 * day))
        h.record(HistoryEntry("stremio:series:tt2861424", "Rick and Morty", poster("tt2861424"), Kind.SERIES, "S7 · E10", now - 4 * day))
        h.record(HistoryEntry("stremio:movie:tt1375666", "Inception", poster("tt1375666"), Kind.MOVIE, null, now - 2 * day))
        h.record(HistoryEntry("stremio:movie:tt0468569", "The Dark Knight", poster("tt0468569"), Kind.MOVIE, null, now - day / 2))

        // The episode feed: episodes out in the last days (New episodes) and in the next weeks
        // (Coming up), for exactly the shows the profile follows (My List's and the resumed ones).
        fun show(id: String, name: String, vararg eps: StoredEpisode) = StoredShow(
            id = id, name = name, poster = poster(id), logo = "https://images.metahub.space/logo/medium/$id/img",
            status = "Continuing", episodes = eps.toList(),
        )
        fun ep(show: String, s: Int, e: Int, title: String, at: Long) = StoredEpisode("$show:$s:$e", s, e, at, title, backdrop(show))
        val feed = FeedData(
            fetchedAt = now,
            shows = listOf(
                show("tt0903747", "Breaking Bad", ep("tt0903747", 5, 15, "Granite State", now - 2 * day), ep("tt0903747", 5, 16, "Felina", now - 5 * day)),
                show("tt0944947", "Game of Thrones", ep("tt0944947", 8, 5, "The Bells", now - 3 * day)),
            ),
            calendar = listOf(
                show("tt2861424", "Rick and Morty", ep("tt2861424", 8, 2, "Valkyrick", now + 2 * day), ep("tt2861424", 8, 3, "The Rick, The Mort & The Ugly", now + 9 * day)),
                show("tt0944947", "Game of Thrones", ep("tt0944947", 8, 6, "The Iron Throne", now + 4 * day)),
            ),
            asked = setOf("tt0903747", "tt0944947", "tt2861424"),
        )
        FeedStore.writeFile(File(File(app.filesDir, "episodes"), "$pid.json"), FeedStore.write(feed))
        // A feed made by an earlier test of this JVM belongs to an app that is gone (and one made
        // before the file was written read nothing): the page makes its own from the file.
        val feeds = EpisodeFeeds::class.java.getDeclaredField("feeds").apply { isAccessible = true }
        (feeds.get(EpisodeFeeds) as MutableMap<*, *>).clear()
    }

    /**
     * Compose's main-thread dispatcher outlives a test (a static, like the sandbox), and Robolectric
     * empties the main looper between tests: a dispatch or frame it had asked for when a test ended
     * was dropped with the queue while its "already asked" flags stayed set, so a later test's page
     * drew its first frame and nothing after (TokensScreenTest has the same). Clears the flags and
     * the snapshot manager's "sent", and asks once more. Call first in a test that may not be the
     * first of its JVM. Test harness only.
     */
    fun unstickCompose() {
        val main = AndroidUiDispatcher.Main[ContinuationInterceptor] as? AndroidUiDispatcher ?: return
        val cls = AndroidUiDispatcher::class.java
        for (name in listOf("scheduledTrampolineDispatch", "scheduledFrameDispatch")) {
            cls.getDeclaredField(name).apply { isAccessible = true }.setBoolean(main, false)
        }
        val sent = Class.forName("androidx.compose.ui.platform.GlobalSnapshotManager").getDeclaredField("sent")
            .apply { isAccessible = true }.get(null) as java.util.concurrent.atomic.AtomicBoolean
        sent.set(false)
        main.dispatch(EmptyCoroutineContext, Runnable { })
        settleCompose(300)
    }

    /**
     * [settle] that also hands Compose the state written outside a composition (a Room flow's
     * answer, a feed) every 100 ms, as Compose's own test rule does when it waits: under
     * Robolectric the global snapshot's apply notifications aren't always sent, and a page that
     * showed its loading shapes first could stay on them with its data ready.
     */
    fun settleCompose(ms: Long) {
        var left = ms
        while (left > 0) {
            Snapshot.sendApplyNotifications()
            val step = minOf(100L, left)
            settle(step)
            left -= step
        }
        Snapshot.sendApplyNotifications()
    }

    /**
     * An Xtream playlist ("Gold IPTV") written straight into Room, with no network: live, VOD and
     * series categories with country prefixes ("UK | Sports", "AR | Bein Sports", one without:
     * "Kids"), 30 live channels with logos (MetaHub logos the fixtures have), a few films and shows
     * with posters, 3 favourites and 4 recent channels, a day of guide around now (12 hours back,
     * 12 ahead: a render after 23:00 still has tonight and tomorrow morning) for every live channel (one
     * programme airing now and the next ones upcoming) and catch-up (7 days) on 2 channels.
     * [activate]: it becomes the playlist in use, with no start question.
     */
    fun seedIptvPlaylist(activate: Boolean = true): Long = runBlocking {
        val app = app()
        val db = app.database
        val now = System.currentTimeMillis()
        val hour = 60 * 60 * 1000L
        val day = 24 * hour
        val base = "http://gold.example.com:8080"
        val pid = db.playlists().insert(
            PlaylistEntity(
                name = "Gold IPTV",
                source = base,
                xtreamUser = "fahad",
                xtreamPass = "secret",
                updatedAt = now - 2 * hour,
                expiresAt = now + 30 * day,
                maxConnections = 2,
                accountStatus = "Active",
                serverTimezone = "UTC",
                epgUpdatedAt = now - hour,
            )
        )
        val logos = listOf(
            "tt0066993", "tt0074285", "tt0077651", "tt0080761", "tt0081505", "tt0093177", "tt0096563", "tt0096697",
            "tt0098844", "tt0102926", "tt0107120", "tt0107688", "tt0108778", "tt0110912", "tt0111161", "tt0114369",
            "tt0117571", "tt0120663", "tt0120791", "tt0121955", "tt0133093", "tt0137523", "tt0141842", "tt0147800",
            "tt0162661", "tt0167404", "tt0203259", "tt0238784", "tt0239195", "tt0285335",
        )
        val live = listOf(
            "UK | Entertainment" to listOf("BBC One HD", "BBC Two HD", "ITV1 HD", "Channel 4 HD", "Sky Max"),
            "UK | Sports" to listOf("Sky Sports Main Event", "Sky Sports Premier League", "TNT Sports 1"),
            "UK | News" to listOf("BBC News", "Sky News"),
            "US | Entertainment" to listOf("ABC", "NBC", "CBS", "FOX"),
            "US | News" to listOf("CNN", "MSNBC", "Fox News"),
            "AR | Bein Sports" to listOf("beIN Sports 1", "beIN Sports 2", "beIN Sports MAX 1"),
            "AR | General" to listOf("MBC 1", "MBC 4", "Al Jazeera"),
            "DE | Allgemein" to listOf("Das Erste HD", "ZDF HD"),
            "FR | Cinéma" to listOf("Canal+", "Ciné+ Premier"),
            "Kids" to listOf("Cartoon Network", "Nickelodeon", "Disney Junior"),
        )
        val catchUp = setOf("BBC One HD", "Sky Sports Main Event")
        val rows = ArrayList<ChannelEntity>()
        var position = 0
        var streamId = 1000L
        for ((group, names) in live) {
            for (name in names) {
                val id = streamId++
                rows += ChannelEntity(
                    playlistId = pid,
                    position = position,
                    name = name,
                    groupTitle = group,
                    logo = "https://images.metahub.space/logo/medium/${logos[position % logos.size]}/img",
                    tvgId = name.lowercase().replace(Regex("[^a-z0-9]+"), "") + ".tv",
                    url = "$base/live/fahad/secret/$id.ts",
                    catchupDays = if (name in catchUp) 7 else null,
                    kind = Kind.LIVE,
                    streamId = id,
                )
                position++
            }
        }
        val films = listOf(
            Triple("EN | Movies 2025", "The Shawshank Redemption", "tt0111161"),
            Triple("EN | Movies 2025", "The Matrix", "tt0133093"),
            Triple("EN | Movies 2025", "Inception", "tt1375666"),
            Triple("EN | Action", "The Dark Knight", "tt0468569"),
            Triple("EN | Action", "Pulp Fiction", "tt0110912"),
            Triple("EN | Action", "Fight Club", "tt0137523"),
            Triple("4K | Movies", "The Matrix (4K)", "tt0133093"),
            Triple("4K | Movies", "Inception (4K)", "tt1375666"),
        )
        for ((group, name, imdb) in films) {
            val id = streamId++
            rows += ChannelEntity(
                playlistId = pid,
                position = position++,
                name = name,
                groupTitle = group,
                logo = "https://images.metahub.space/poster/medium/$imdb/img",
                url = "$base/movie/fahad/secret/$id.mkv",
                kind = Kind.MOVIE,
                streamId = id,
                containerExt = "mkv",
                rating = "8.${id % 9}",
                addedAt = now - (id % 20) * day,
            )
        }
        val shows = listOf(
            Triple("EN | Series", "Breaking Bad", "tt0903747"),
            Triple("EN | Series", "Game of Thrones", "tt0944947"),
            Triple("EN | Series", "Friends", "tt0108778"),
            Triple("AR | Series", "The Office", "tt0386676"),
            Triple("AR | Series", "The Simpsons", "tt0096697"),
        )
        for ((group, name, imdb) in shows) {
            val id = streamId++
            rows += ChannelEntity(
                playlistId = pid,
                position = position++,
                name = name,
                groupTitle = group,
                logo = "https://images.metahub.space/poster/medium/$imdb/img",
                url = "xtream-series:$id",
                kind = Kind.SERIES,
                streamId = id,
                rating = "8.${id % 9}",
            )
        }
        db.channels().insertAll(rows)
        db.playlists().get(pid)?.let { db.playlists().update(it.copy(channelCount = rows.size)) }

        val liveRows = rows.filter { it.kind == Kind.LIVE }
        listOf(0, 5, 11).forEach { db.channels().addFavorite(FavoriteEntity(pid, liveRows[it].url, now - it * hour)) }
        listOf(0, 1, 5, 17).forEachIndexed { n, i -> db.channels().markWatched(RecentChannelEntity(pid, liveRows[i].url, now - n * hour)) }

        // A day of guide around now (now - 12 h to now + 12 h, from the hour): back to back, each
        // channel's own rhythm, so every channel has one programme airing now and the next ones
        // upcoming, whatever time the render runs ('today' ran out after 23:00).
        val from = now / hour * hour - 12 * hour
        val titles = listOf(
            "Breakfast", "Morning Live", "Homes Under the Hammer", "News at One", "Doctors", "Escape to the Country",
            "Pointless", "Six O'Clock News", "The One Show", "EastEnders", "Match of the Day", "Late Night Film",
        )
        val programmes = ArrayList<ProgrammeEntity>()
        liveRows.forEachIndexed { c, ch ->
            val length = (30 + (c % 4) * 15) * 60 * 1000L
            var start = from - (c % 3) * 10 * 60 * 1000L
            var n = c
            while (start < from + day) {
                programmes += ProgrammeEntity(
                    playlistId = pid,
                    channelKey = ch.tvgId!!,
                    startMs = start,
                    endMs = start + length,
                    title = titles[n % titles.size],
                    description = "${ch.name}: ${titles[n % titles.size]}.",
                )
                start += length
                n++
            }
        }
        db.programmes().insertAll(programmes)

        if (activate) {
            app.settings.prefs.edit().putBoolean("ask_source_at_start", false).commit()
            app.settings.activePlaylistId = pid
        }
        pid
    }

    /**
     * The activity and every window over it (a Compose dialog, sheet or popup is a window of its
     * own), drawn without waiting for idle: a focused text field's cursor blinks for ever and
     * Roborazzi's screen capture (Espresso idle) hung on it. A window smaller than the screen with no
     * position of its own (a dialog) is centred, under its dim.
     */
    fun captureWindows(activity: Activity, name: String) {
        // A window that has just opened (a popup menu, a dialog) may still be on its enter
        // animation, or not have drawn its first frame yet, when the first test of a run is slow:
        // menus_menu caught the page with neither the menu nor its scrim (round 2 critics). Step
        // frames until two renders in a row agree (at most ~0.6 s of app time; a page that never
        // rests, a breathing field, just takes the last render), then keep that one.
        // menus_menu (the first test of its JVM, round 2 critics again) still caught the page alone:
        // the menu and its scrim were up but had not yet drawn a frame of their fade-in (both at alpha
        // 0), and renders of a page that hasn't started moving agree. So first a layout pass on every
        // window and [MIN_CAPTURE_FRAMES] frames of app time (a menu's / dialog's enter is well past
        // its start by then), and only then two agreeing renders count as rest.
        layoutWindows()
        repeat(MIN_CAPTURE_FRAMES) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16)) }
        var last: android.graphics.Bitmap? = null
        for (i in 0 until 40) {
            val now = renderWindows(activity)
            val prev = last
            if (i >= 4 && prev != null && prev.sameAs(now)) {
                prev.recycle()
                last = now
                break
            }
            prev?.recycle()
            last = now
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16))
        }
        val bmp = last!!
        File(out).mkdirs()
        File(out, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    /** Frames [captureWindows] lets pass before it looks for rest (~0.3 s of app time). */
    private const val MIN_CAPTURE_FRAMES = 18

    /** Every window root of the process (the activity's, dialogs', popups'). */
    private fun windowRoots(): List<android.view.View> {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
        return names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? android.view.View }
    }

    /** A measure / layout pass on every Compose view of every window (a just-opened popup included). */
    private fun layoutWindows() {
        fun walk(v: android.view.View) {
            if (v is androidx.compose.ui.platform.ViewRootForTest) v.measureAndLayoutForTest()
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        windowRoots().filter { it.isAttachedToWindow }.forEach(::walk)
    }

    /** The activity's window and every other window of the process over it, as the screen shows them. */
    private fun renderWindows(activity: Activity): android.graphics.Bitmap {
        val roots = windowRoots()
        val main = activity.window.decorView
        val bmp = android.graphics.Bitmap.createBitmap(main.width, main.height, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        main.draw(canvas)
        for (v in roots) {
            if (v === main || v.width == 0 || v.height == 0 || !v.isAttachedToWindow) continue
            val lp = v.layoutParams as? android.view.WindowManager.LayoutParams
            if (lp != null && lp.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) {
                canvas.drawColor(android.graphics.Color.argb((lp.dimAmount * 255).toInt(), 0, 0, 0))
            }
            val at = IntArray(2).also { v.getLocationOnScreen(it) }
            if (at[0] == 0 && at[1] == 0 && (v.width < main.width || v.height < main.height)) {
                at[0] = (main.width - v.width) / 2
                at[1] = (main.height - v.height) / 2
            }
            canvas.save()
            canvas.translate(at[0].toFloat(), at[1].toFloat())
            v.draw(canvas)
            canvas.restore()
        }
        return bmp
    }

    /** Lets real time pass (Coil, coroutines on IO) while the main looper keeps running. */
    fun settle(ms: Long) {
        // From here on, frames only when this loop moves the clock (16 ms each): an animation that
        // never ends (the hero, a TimeAnimator) then steps a bounded number of frames instead of
        // spinning the main thread. Not before: the activity's launch needs free-running frames.
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            // One frame of app time per step, while real time passes for Coil and coroutines.
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16))
            Thread.sleep(16)
        }
    }

    /**
     * [capture] without Espresso: a screen with a running loading indicator never goes idle, and
     * Roborazzi's capture waits for idle (it hung). Draws the window into a bitmap directly.
     */
    fun captureNow(activity: Activity, name: String) {
        File(out).mkdirs()
        val v = activity.window.decorView
        val bmp = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    fun capture(activity: Activity, name: String) {
        File(out).mkdirs()
        activity.window.decorView.captureRoboImage("$out/$name.png")
    }
}

/**
 * The phone's system bars, which Robolectric doesn't have: a 40dp status bar and a 16dp gesture
 * bar (the Fold's cover screen), dispatched to the window as real insets; then a layout pass and
 * [Screens.settle] (300 ms), so a capture right after shows the shell where the bars put it (round
 * 4: captures straight after a stale dispatch showed a shifted shell, labels cut by the gesture bar).
 * Call it again after a window over the page closes.
 */
fun fakeBars(a: android.app.Activity, statusDp: Int = 40, navDp: Int = 16) {
    val d = a.resources.displayMetrics.density
    val insets = androidx.core.view.WindowInsetsCompat.Builder()
        .setInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars(), androidx.core.graphics.Insets.of(0, (statusDp * d).toInt(), 0, 0))
        .setInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars(), androidx.core.graphics.Insets.of(0, 0, 0, (navDp * d).toInt()))
        .setInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars(), androidx.core.graphics.Insets.of(0, (statusDp * d).toInt(), 0, (navDp * d).toInt()))
        .build()
    // To the content frame (what Lumora's EdgeToEdge listens to), not the decor: the decor would
    // pad itself for them as if the window weren't edge to edge.
    val content = a.findViewById<android.view.ViewGroup>(android.R.id.content)
    androidx.core.view.ViewCompat.dispatchApplyWindowInsets(content, insets)
    // A layout pass now (the shell's Compose bar and strip re-measure for the new insets).
    val decor = a.window.decorView
    if (decor.width > 0 && decor.height > 0) {
        decor.requestLayout()
        decor.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(decor.width, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(decor.height, android.view.View.MeasureSpec.EXACTLY),
        )
        decor.layout(decor.left, decor.top, decor.right, decor.bottom)
    }
    Screens.settle(300)
}

/** Every vertical RecyclerView on screen under this view (the page's main list is the tallest). */
fun android.view.View.findAllRecyclers(): List<androidx.recyclerview.widget.RecyclerView> {
    val found = ArrayList<androidx.recyclerview.widget.RecyclerView>()
    fun walk(v: android.view.View) {
        if (v is androidx.recyclerview.widget.RecyclerView && v.isShown &&
            (v.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager)?.orientation != androidx.recyclerview.widget.RecyclerView.HORIZONTAL
        ) found += v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
    }
    walk(this)
    return found
}

/**
 * True when nothing of the old collapsing header (oneui-design's ToolbarLayout, Material's
 * AppBarLayout) is in [a]'s window. By class name: neither library is in the build any more (W3).
 */
fun noSeslHeader(a: android.app.Activity): Boolean {
    fun walk(v: android.view.View): Boolean {
        var c: Class<*>? = v.javaClass
        while (c != null) {
            val n = c.name
            if (n.startsWith("dev.oneuiproject") || n == "com.google.android.material.appbar.AppBarLayout") return false
            c = c.superclass
        }
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) if (!walk(v.getChildAt(i))) return false
        return true
    }
    return walk(a.window.decorView)
}
