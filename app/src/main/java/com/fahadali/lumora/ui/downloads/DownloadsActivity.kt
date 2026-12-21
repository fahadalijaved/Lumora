package com.fahadali.lumora.ui.downloads

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.download.DownloadText
import com.fahadali.lumora.data.download.EXTRA_ITEM_ID
import com.fahadali.lumora.data.download.Downloads
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.Video
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.details.DetailsActivity
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.settings.M3eNoticeHost
import com.fahadali.lumora.ui.m3e.settings.SettingsNotices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Downloads (Material 3 Expressive, Compose: [DownloadsScreen]): live progress and speed, pause /
 * resume / retry, delete; finished ones play offline.
 *
 * Per profile (P44): the profile in use sees its own downloads (and the ones from before downloads
 * had a profile, which are everyone's). Other profiles' downloads sit folded under "Other
 * profiles", one row per profile; a locked profile's open only after its PIN. Select all, pause /
 * resume all and the storage line count only what is on the page. In IPTV mode the profile in use
 * is the IPTV playlist, so Stremio profiles' downloads are under Other profiles.
 *
 * A show is ONE row (P46, Netflix): its poster once, "4 episodes · 6.2 GB · 2 watched", and a tap
 * opens its view in this page: the show's page and Delete watched on top, then its episodes in
 * order with their 16:9 pictures (blurred with Hide spoilers on while unwatched). The open show is
 * kept over a fold; Back returns to the list ([intent] with a show opens straight into it, and Back
 * then leaves the page, back to where it was opened from). Films get an info button to their page.
 * Waiting for Wi-Fi (Settings › Downloads) says so, with Download now.
 *
 * W6-DLVISIBLE: rows move live ("1.2 GB of 24 GB · 5% · 5.2 MB/s"; no fake percent without a
 * total), a state change shows at once while progress and speed are sampled, and every tap acts on
 * the download as it is now ([Downloads.get]), not the sampled copy. A failed row says why in a
 * few words and has ONE clear button: Retry, or Choose another source. A finished row shows the
 * file's real size. Opened at a download ([EXTRA_ITEM_ID]: a notification, the shell's pill,
 * Library) it scrolls to it and lights it up; it is singleTop, so a notification reuses an open
 * page ([onNewIntent]). Back from it as the task's root opens the app's main screen. The files are
 * checked on every start ([Downloads.verifyFiles]).
 *
 * The activity keeps the page's rules and data ([DownloadsUi]); the composables only draw them.
 * Every open thing (the show, the other profiles opened, a selection, a question, a PIN) is saved
 * state: a fold brings the page back as it was.
 */
class DownloadsActivity : AppCompatActivity(), M3eNoticeHost {

    internal val downloads by lazy { app.downloads }
    internal val ui = DownloadsUi()

    /** The show whose saved meta is being read now. */
    private var metaLoading: String? = null

    /** Each owner's picture, made once (a photo is decoded from its file). */
    private val avatars = HashMap<Long, android.graphics.drawable.Drawable>()

    /** Back as the task's root (opened from a notification): the app's main screen, not out of the app. */
    private val rootBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = back()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, rootBack)
        rootBack.isEnabled = isTaskRoot
        if (savedInstanceState != null) {
            restore(savedInstanceState)
        } else {
            // The intent's show only on the first open (a fold keeps whatever is open then).
            ui.openShow = intent.getStringExtra(EXTRA_SHOW)?.takeIf { it.isNotBlank() }
            ui.startedInShow = ui.openShow != null
        }
        ui.hideSpoilers = app.settings.hideSpoilers
        // What is known now (the next numbers come once a second).
        ui.speeds = downloads.speeds.value
        ui.items = downloads.items.value
        setContent { LumoraTheme { DownloadsScreen(this, ui) } }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Who the other profiles are (names, pictures), in their own order.
                launch {
                    app.repository.observePlaylists().collect { list ->
                        val next = list.associateBy { it.id }
                        if (next.mapValues { it.value.name } != ui.profiles.mapValues { it.value.name }) {
                            avatars.clear()
                            ui.avatarsVersion++
                        }
                        ui.profiles = next
                        ui.profilesRead = true
                        afterItems()
                    }
                }
                // Wi-Fi only: "Waiting for Wi-Fi" comes and goes with the network and the setting.
                launch {
                    combine(downloads.metered, downloads.wifiOnly) { metered, wifiOnly -> metered && wifiOnly }
                        .distinctUntilChanged()
                        .collect { ui.waitingVersion++ }
                }
                // A running download reports progress many times a second: once a second is all the
                // numbers need (every report used to rebuild every row). A change of state (added,
                // started, paused, failed, finished, gone) is never held back (W6-DLVISIBLE).
                launch {
                    com.fahadali.lumora.ui.m3e.components.LumoraDownloadTicks.sampled(
                        combine(downloads.items, downloads.speeds) { items, sp -> items to sp },
                        PROGRESS_TICK_MS,
                    ) { (items, _) -> items.map { listOf(it.id, it.state, it.errorKind, it.wifiOverride, it.path != null, it.total > 0) } }
                        .collect { (items, sp) ->
                            ui.speeds = sp
                            ui.items = items
                            afterItems()
                        }
                }
                // Free space: read at most every few seconds, never on the main thread.
                launch {
                    while (true) {
                        val free = withContext(Dispatchers.IO) {
                            runCatching { android.os.StatFs(downloads.dir.path).availableBytes }.getOrNull()
                        }
                        ui.freeBytes = free
                        delay(STORAGE_EVERY_MS)
                    }
                }
            }
        }
        // The finished ones' resume points and ticks, kept up to date (watching one moves them).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    downloads.items.map { list -> list.filter { it.state == DownloadItem.State.DONE }.map { owner(it) to it.key } }.distinctUntilChanged(),
                    app.repository.observeProgressChanges(),
                    app.watchedStores.version,
                ) { done, _, _ -> done }.collect { done ->
                    ui.progress = done.groupBy({ it.first }, { it.second })
                        .flatMap { (pid, keys) -> app.repository.progressFor(pid, keys).values }
                        .associateBy { it.url }
                    // A show's "2 watched" and Delete watched follow the ticks (a tick changes no map).
                    ui.ticksVersion++
                }
            }
        }
        afterItems()
        // Opened at a download (a notification, the shell's pill, Library): to it, lit up.
        if (savedInstanceState == null) focusItem(intent.getStringExtra(EXTRA_ITEM_ID))
    }

    /** singleTop: a notification (or the pill) while the page is open reuses it, at the download it names. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_SHOW)?.takeIf { it.isNotBlank() }?.let { show ->
            if (ui.selecting) endSelection()
            openShowView(show)
        }
        focusItem(intent.getStringExtra(EXTRA_ITEM_ID))
    }

    override fun onResume() {
        super.onResume()
        rootBack.isEnabled = isTaskRoot
    }

    /**
     * Brings download [id] into view and lights it up: the show view for a finished episode of this
     * profile, another profile's folded downloads opened (a locked one stays folded: its PIN first),
     * picking ends. The list scrolls to it once its row is there ([DownloadsUi.target]).
     */
    private fun focusItem(id: String?) {
        val item = id?.let { downloads.get(it) } ?: return
        if (ui.selecting) endSelection()
        val activeId = app.settings.activePlaylistId
        if (Downloads.isFor(item, activeId)) {
            val show = Downloads.episodeOf(item)?.first
            if (item.state == DownloadItem.State.DONE && show != null) {
                if (ui.openShow != show) {
                    ui.openShow = show
                    ui.startedInShow = false
                    afterItems()
                }
            } else if (ui.openShow != null) {
                closeShow()
            }
        } else {
            if (ui.openShow != null) closeShow()
            val owner = item.playlistId ?: -1L
            if (!isLocked(owner)) ui.openOwners = ui.openOwners + owner
        }
        ui.target = id
        ui.highlight = id
    }

    override fun onStart() {
        super.onStart()
        // A finished download whose file is gone says so (W6-DLFIX), every time the page comes up.
        downloads.verifyFiles()
        ui.hideSpoilers = app.settings.hideSpoilers
        // Android 15 may have stopped the service after six hours; nothing restarts it by itself.
        // Also looks at the ticks (Delete watched downloads: "Removed 2 watched downloads").
        downloads.kickIfQueued(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_SHOW, ui.openShow)
        outState.putBoolean(STATE_STARTED_IN_SHOW, ui.startedInShow)
        outState.putLongArray(STATE_OPEN, ui.openOwners.toLongArray())
        // A PIN given here holds over a fold, not over the process being let go (it asks again then).
        if (isChangingConfigurations) outState.putLongArray(STATE_UNLOCKED, ui.unlocked.toLongArray())
        outState.putBoolean(STATE_SELECTING, ui.selecting)
        outState.putStringArray(STATE_SELECTED, ui.selected.toTypedArray())
        outState.putString(STATE_DIALOG, ui.dialog)
        outState.putString(STATE_PIN, ui.pin)
    }

    private fun restore(b: Bundle) {
        ui.openShow = b.getString(STATE_SHOW)
        ui.startedInShow = b.getBoolean(STATE_STARTED_IN_SHOW, false)
        ui.unlocked = b.getLongArray(STATE_UNLOCKED)?.toSet().orEmpty()
        // Profiles opened before a fold stay open; a locked one not unlocked here asks its PIN again.
        ui.openOwners = b.getLongArray(STATE_OPEN)?.filter { !isLocked(it) }?.toSet().orEmpty()
        ui.selecting = b.getBoolean(STATE_SELECTING, false)
        ui.selected = b.getStringArray(STATE_SELECTED)?.toSet().orEmpty()
        if (ui.selected.isEmpty()) ui.selecting = false
        ui.dialog = b.getString(STATE_DIALOG)
        ui.pin = b.getString(STATE_PIN)
    }

    // ── Back ──

    /** Back (the bar's arrow and the system's): a selection ends, a show view returns to the list, else out. */
    internal fun back() {
        when {
            ui.selecting -> endSelection()
            ui.openShow != null && !ui.startedInShow -> closeShow()
            else -> leave()
        }
    }

    /** Out of the page: as the task's root (a notification opened it), into the app's main screen. */
    private fun leave() {
        if (isTaskRoot) startActivity(Intent(this, com.fahadali.lumora.ui.main.MainActivity::class.java))
        finish()
    }

    /** Whether Back stays on this page (the system's Back is ours then). */
    internal val backStays: Boolean get() = ui.selecting || (ui.openShow != null && !ui.startedInShow)

    // ── The page ──

    /**
     * What the page shows: [show] null, the list (this profile's downloads: in progress in queue
     * order, a row per show, films; then "Other profiles" with a row per owner and, under an opened
     * one, its downloads); else that show's view ([showGroups]). Read in composition: every state it
     * reads redraws it.
     */
    internal fun page(show: String?): DownloadsPage {
        val items = ui.items
        if (items == null || !ui.profilesRead) return DownloadsPage.LOADING
        // Read: these move what the rows say without changing the lists.
        @Suppress("UNUSED_VARIABLE") val ticks = ui.ticksVersion
        @Suppress("UNUSED_VARIABLE") val waiting = ui.waitingVersion
        val activeId = app.settings.activePlaylistId
        val mine = items.filter { Downloads.isFor(it, activeId) }
        val ofShow = show?.let { s -> mine.filter { Downloads.episodeOf(it)?.first == s } }.orEmpty()
        if (show != null && ofShow.isNotEmpty()) return showPage(show, ofShow)

        val theirs = items.filterNot { Downloads.isFor(it, activeId) }.groupBy { it.playlistId ?: -1L }
        val order = ui.profiles.keys.toList()
        val owners = theirs.keys.sortedBy { id -> order.indexOf(id).let { if (it < 0) Int.MAX_VALUE else it } }
        // A profile whose downloads are all gone (or that locked again) doesn't stay open.
        val open = ui.openOwners.filter { it in owners && !isLocked(it) }.toSet()

        val active = queueOrder(mine.filter { it.state != DownloadItem.State.DONE })
        val done = mine.filter { it.state == DownloadItem.State.DONE }
        // Finished: one row per show (its episodes behind it), films on their own; newest first.
        val (episodes, films) = done.partition { Downloads.episodeOf(it) != null }
        val shows = episodes.groupBy { Downloads.episodeOf(it)!!.first }.map { (key, list) ->
            val inOrder = list.sortedWith(compareBy({ Downloads.episodeOf(it)!!.second }, { Downloads.episodeOf(it)!!.third }))
            DlRow.Show(
                showKey = key,
                name = list.firstNotNullOfOrNull { it.showTitle } ?: list.first().title.substringBefore(" · "),
                poster = list.firstNotNullOfOrNull { it.poster },
                ids = inOrder.map { it.id },
                bytes = list.sumOf { it.total.coerceAtLeast(0) },
                watched = list.count(::watched),
            ) to list.maxOf { it.createdAt }
        }.sortedByDescending { it.second }.map { it.first }
        val others = owners.flatMap { id ->
            val list = theirs[id].orEmpty()
            val isOpen = id in open
            val head = DlRow.Owner(
                id = id, name = nameOf(id), count = list.size,
                active = list.count { it.state == DownloadItem.State.RUNNING || it.state == DownloadItem.State.QUEUED },
                locked = isLocked(id), open = isOpen,
            )
            listOf<DlRow>(head) + (if (isOpen) ordered(list).map { DlRow.Item(it, withShow = true) } else emptyList())
        }
        val groups = ArrayList<DlGroup>()
        // Nothing of this profile's, but other profiles have some: said above their rows (the page
        // isn't "empty", and a lone "Other profiles" card read like this profile's).
        if (mine.isEmpty() && others.isNotEmpty()) groups += DlGroup("note", null, listOf(DlRow.Note))
        groups += DlGroup("active", getString(R.string.downloads_active), active.map { DlRow.Item(it) })
        groups += DlGroup("series", getString(R.string.tab_series), shows)
        groups += DlGroup(
            "films",
            if (shows.isEmpty()) getString(R.string.downloads_done) else getString(R.string.downloads_films),
            films.sortedByDescending { it.createdAt }.map { DlRow.Item(it) },
        )
        groups += DlGroup("others", getString(R.string.r1_lib_downloads_others), others)
        val onPage = mine + others.mapNotNull { (it as? DlRow.Item)?.item }
        return DownloadsPage(
            ready = true,
            show = null,
            groups = groups.filter { it.rows.isNotEmpty() },
            onPage = onPage,
            title = getString(R.string.downloads),
            subtitle = storageLine(onPage),
            empty = items.isEmpty(),
            owners = owners,
            openOwners = open,
        )
    }

    /** The show view: its page and Delete watched, what is on its way, then each season in order. */
    private fun showPage(show: String, items: List<DownloadItem>): DownloadsPage {
        val name = items.firstNotNullOfOrNull { it.showTitle } ?: items.first().title.substringBefore(" · ")
        val poster = items.firstNotNullOfOrNull { it.poster }
        val done = items.filter { it.state == DownloadItem.State.DONE }
            .sortedWith(compareBy({ Downloads.episodeOf(it)!!.second }, { Downloads.episodeOf(it)!!.third }))
        val active = queueOrder(items.filter { it.state != DownloadItem.State.DONE })
        val watchedDone = done.filter(::watched)
        val head = listOfNotNull<DlRow>(
            DlRow.ShowPage(show, name, poster),
            watchedDone.takeIf { it.isNotEmpty() }?.let { list ->
                DlRow.DeleteWatched(show, list.map { it.id }, list.sumOf { it.total.coerceAtLeast(0) })
            },
        )
        // Seasons in order, the specials last (they're extras, not where a show starts).
        val seasons = done.groupBy { Downloads.episodeOf(it)!!.second }.entries
            .sortedBy { if (it.key == 0) Int.MAX_VALUE else it.key }
            .map { (season, list) ->
                // An anime's episodes have no season (season 0 here): "Episodes", not "Specials".
                val label = when {
                    season != 0 -> getString(R.string.season_n, season)
                    list.all { Downloads.seasonless(it.key) } -> getString(R.string.episodes)
                    else -> getString(R.string.specials)
                }
                DlGroup("season_$season", label, list.map { DlRow.Item(it, inShow = true) })
            }
        val groups = listOf(
            DlGroup("head", null, head),
            DlGroup("active", getString(R.string.downloads_active), active.map { DlRow.Item(it, inShow = true) }),
        ) + seasons
        return DownloadsPage(
            ready = true,
            show = show,
            groups = groups.filter { it.rows.isNotEmpty() },
            onPage = items,
            title = name,
            subtitle = showLine(done.size, done.sumOf { it.total.coerceAtLeast(0) }, watchedDone.size),
            empty = false,
            owners = emptyList(),
            openOwners = ui.openOwners,
        )
    }

    /**
     * What downloads take and what's left on the phone ("2.1 GB used · 20 GB free"); null: nothing
     * to say yet. Short on purpose: collapsed, the bar shows it in one line beside the labelled
     * "Pause all", and on the 384dp cover screen "used · free on this phone" was cut to "… free on …".
     */
    private fun storageLine(items: List<DownloadItem>): String? {
        val used = items.sumOf { if (it.state == DownloadItem.State.DONE) it.total.coerceAtLeast(0) else it.done.coerceAtLeast(0) }
        val free = ui.freeBytes
        return listOfNotNull(
            getString(R.string.downloads_used, Formatter.formatShortFileSize(this, used)).takeIf { items.isNotEmpty() },
            free?.let { getString(R.string.dlr1_storage_free, Formatter.formatShortFileSize(this, it)) },
        ).joinToString(" · ").ifEmpty { null }
    }

    /**
     * After the downloads (or the profiles) moved: a show whose last download went closes (deleted
     * here, or from its page), and an open show's saved meta is read once.
     */
    private fun afterItems() {
        val show = ui.openShow ?: return
        val items = ui.items ?: return
        if (!ui.profilesRead) return
        val activeId = app.settings.activePlaylistId
        val ofShow = items.filter { Downloads.isFor(it, activeId) && Downloads.episodeOf(it)?.first == show }
        if (ofShow.isEmpty()) {
            closeShow()
            return
        }
        if (ui.metaFor != show) loadShowMeta(show, ofShow)
    }

    /** A show row tapped: its episodes, in this page (the list keeps its place for Back). */
    internal fun openShowView(key: String) {
        if (ui.openShow == key) return
        ui.openShow = key
        afterItems()
    }

    /** Back (or the show's last download went): the list again, where it was. */
    internal fun closeShow() {
        if (ui.openShow == null && ui.shownShow == null) return
        ui.openShow = null
        ui.startedInShow = false
        ui.shownShow = null
        ui.metaFor = null
        metaLoading = null
        ui.showVideos = emptyMap()
    }

    /**
     * The open show's saved meta (a disk read, never the network): its episodes' pictures and
     * names. The show view waits for it (a few ms; [DownloadsUi.shownShow] switches then), so a
     * poster never swaps for the still under the user's eyes.
     */
    private fun loadShowMeta(show: String, items: List<DownloadItem>) {
        if (metaLoading == show) return
        val parsed = Stremio.parseKey(show)
        if (parsed == null || parsed.first != Stremio.TYPE_SERIES) {
            // An IPTV show: its pictures are on its downloads (or its poster).
            ui.showVideos = emptyMap()
            ui.metaFor = show
            ui.shownShow = show
            return
        }
        metaLoading = show
        val pid = items.firstNotNullOfOrNull { it.playlistId?.takeIf { p -> p > 0 } } ?: owner(items.first())
        lifecycleScope.launch {
            val videos = try {
                withContext(Dispatchers.IO) { app.stremioFor(pid).savedMeta(parsed.first, parsed.second) }?.videos.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "downloads: no saved episodes for $show", e)
                emptyList()
            }
            if (metaLoading != show) return@launch
            metaLoading = null
            if (ui.openShow != show) return@launch
            ui.showVideos = videos.associateBy { Stremio.key(Stremio.TYPE_SERIES, it.id) }
            ui.metaFor = show
            ui.shownShow = show
        }
    }

    // ── Rows' words ──

    /**
     * Running: "1.2 GB of 24 GB · 5%" over "1 h 15 min left · 5.2 MB/s" (the second line is the
     * row's accent, [StatusText.second]: how long and how fast together); with no total known, what
     * has arrived and the speed, no percent and no time left. Failed: why, in a few words (the row's
     * button says what to do). Others keep to one line. The rows' dots are [LumoraDownloadText.ROW_SEP]:
     * a wrap never ends a line on one. (The speed sat at the end of the first line: on the 384dp
     * cover screen it wrapped alone, under a dot left hanging, round 1.)
     */
    internal fun status(item: DownloadItem): StatusText {
        fun size(v: Long) = Formatter.formatShortFileSize(this, v)
        val sizeText = if (item.total > 0) getString(R.string.download_of, size(item.done), size(item.total)) else size(item.done)
        return when (item.state) {
            DownloadItem.State.DONE -> StatusText(doneLine(item, episode = false))
            DownloadItem.State.RUNNING -> {
                val speed = ui.speeds[item.id] ?: 0
                val text = com.fahadali.lumora.ui.m3e.components.LumoraDownloadText
                if (item.total > 0) {
                    val eta = if (speed > 0) ((item.total - item.done) / speed) else -1
                    StatusText(
                        text.progressLine(this, item, null, sizes = true, sep = text.ROW_SEP),
                        text.join(text.ROW_SEP, eta(eta), text.speed(this, speed)),
                    )
                } else {
                    StatusText(text.progressLine(this, item, speed, sizes = true, sep = text.ROW_SEP))
                }
            }
            // Why it hasn't started: Wi-Fi only on mobile data, or the account's one connection.
            DownloadItem.State.QUEUED -> StatusText(DownloadText.waiting(this, downloads, item) ?: getString(R.string.download_queued))
            DownloadItem.State.PAUSED -> StatusText(getString(R.string.download_paused, sizeText))
            DownloadItem.State.FAILED -> StatusText(com.fahadali.lumora.ui.m3e.components.LumoraDownloadText.shortReason(this, item))
        }
    }

    /**
     * "Watched · 2.1 GB · 1080p" (an episode) / "Watched · 2.1 GB · Name · 1080p" (a film's
     * subtitle). The size is the file's REAL one ([realSize]), never the addon's claim: a size in
     * the subtitle ("1080p · 2.1 GB", what the addon advertised) is left out.
     */
    internal fun doneLine(item: DownloadItem, episode: Boolean): String {
        val parts = ArrayList<String>()
        if (watched(item)) parts += getString(R.string.download_watched)
        val size = realSize(item).takeIf { it > 0 }?.let { Formatter.formatShortFileSize(this, it) }
        if (episode) {
            size?.let { parts += it }
            item.subtitle?.split(" · ")?.firstOrNull { QUALITY.matches(it.trim()) }?.let { parts += it.trim() }
        } else {
            size?.let { parts += it }
            item.subtitle?.split(" · ")?.map { it.trim() }?.filter { it.isNotEmpty() && !SIZE_ONLY.matches(it) }
                ?.takeIf { it.isNotEmpty() }?.let { parts += it.joinToString(" · ") }
        }
        return parts.joinToString(com.fahadali.lumora.ui.m3e.components.LumoraDownloadText.ROW_SEP)
    }

    /** Files' lengths read once (by path): a finished download with no total. */
    private val fileSizes = HashMap<String, Long>()

    /** A finished download's real size: what the server sent ([DownloadItem.total]), else the file's length on the phone. */
    internal fun realSize(item: DownloadItem): Long {
        if (item.total > 0) return item.total
        val path = item.path?.takeIf { !it.startsWith("content://") } ?: return 0L
        return fileSizes.getOrPut(path) { runCatching { File(path).length() }.getOrDefault(0L) }
    }

    /** "4 episodes · 6.2 GB · 2 watched". */
    internal fun showLine(episodes: Int, bytes: Long, watched: Int): String = listOfNotNull(
        resources.getQuantityString(R.plurals.r2dl_episodes, episodes, episodes),
        Formatter.formatShortFileSize(this, bytes),
        getString(R.string.r2dl_watched_n, watched).takeIf { watched > 0 },
    ).joinToString(" · ")

    /** [show]'s finished, watched episodes in this profile (what Delete watched deletes). */
    internal fun watchedDoneOf(show: String): List<DownloadItem> {
        val items = ui.items ?: return emptyList()
        val activeId = app.settings.activePlaylistId
        return items.filter {
            Downloads.isFor(it, activeId) && it.state == DownloadItem.State.DONE && Downloads.episodeOf(it)?.first == show && watched(it)
        }
    }

    internal fun deleteAll(items: List<DownloadItem>) = items.forEach { downloads.delete(it.id) }

    /** "Delete watched · 2 episodes · 2.9 GB"'s line. */
    internal fun deleteWatchedLine(row: DlRow.DeleteWatched): String = listOf(
        resources.getQuantityString(R.plurals.r2dl_episodes, row.ids.size, row.ids.size),
        Formatter.formatShortFileSize(this, row.bytes),
    ).joinToString(" · ")

    /** "3. Pilot" (the season is the heading); "Episode 3" without a name. */
    internal fun episodeTitle(item: DownloadItem): String {
        val ep = Downloads.episodeOf(item) ?: return item.title
        val name = episodeName(item)
        return if (name != null) getString(R.string.episode_n_title, ep.third, name) else getString(R.string.r2dl_episode_untitled, ep.third)
    }

    /** An episode download's show, as its rows say it: the name kept with it, else the title's first part. */
    internal fun episodeShow(item: DownloadItem): String? =
        item.showTitle?.trim()?.takeIf { it.isNotBlank() }
            ?: item.title.substringBefore(" · ", "").trim().takeIf { it.isNotBlank() }

    /**
     * An episode download's own name: ONE rule for both views (the list's "S1 · E1 · Pilot" outside
     * its show, the show view's "1. Pilot"; round 3 critics: each view dropped a name the other one
     * found). In order: the show's saved meta (read for the open show); the subtitle's first part
     * when it is a name (the title page stores "Pilot · 1080p · 2.1 GB", Xtream "3. Pilot"; never a
     * quality, a size or an episode token); the title after the show and its episode token (older
     * downloads: "Breaking Bad · S1 E1 · Pilot"). Null: no name anywhere.
     */
    internal fun episodeName(item: DownloadItem): String? {
        ui.showVideos[item.key]?.title?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        val show = episodeShow(item)
        fun named(s: String) = s.isNotBlank() && s != show && s != item.title.trim() &&
            !TECHNICAL.matches(s) && !EPISODE_PART.matches(s)
        // Only the subtitle's FIRST part: a name, when there is one, always leads ("Pilot · 1080p ·
        // 2.1 GB"); a source without it starts with its quality, and a later part ("WEB-DL") is no name.
        item.subtitle?.substringBefore(" · ")?.trim()
            ?.takeIf { !TECHNICAL.matches(it) }
            ?.replace(NUMBERED, "")?.trim()
            ?.takeIf(::named)
            ?.let { return it }
        // "Show · S1 · E1 · Name" / "Show · S1 E1 · Name": what follows the show and the token.
        val title = item.title.trim()
        val rest = when {
            show != null && title.startsWith(show) -> title.removePrefix(show)
            " · " in title -> title.substringAfter(" · ")
            else -> return null
        }.trim().removePrefix("·").trim()
        return rest.replace(EPISODE_TOKEN, "").trim().removePrefix("·").trim().takeIf(::named)
    }

    /** An owner's line: "3 downloads · 1 in progress", "Locked · …". */
    internal fun ownerLine(row: DlRow.Owner): String {
        val count = resources.getQuantityString(R.plurals.r1_lib_downloads_count, row.count, row.count)
        val line = if (row.active > 0) getString(R.string.r1_lib_downloads_with_active, count, row.active) else count
        return if (row.locked) getString(R.string.r1_lib_downloads_locked, line) else line
    }

    /** "1 h 15 min left", "12 min left"; just after (re)starting the speed is still settling. */
    private fun eta(s: Long): String = when {
        s !in 0 until MAX_ETA_S -> getString(R.string.download_eta_unknown)
        s >= 3600 -> getString(R.string.download_eta_hm, (s / 3600).toInt(), ((s % 3600) / 60).toInt())
        s >= 60 -> getString(R.string.download_eta_m, ((s + 30) / 60).toInt())
        else -> getString(R.string.download_eta_s)
    }

    // ── Pictures ──

    /** An episode's picture, in order: its own, the one in the show's saved meta, the show's poster. */
    internal fun stillsOf(item: DownloadItem): List<String> =
        listOfNotNull(item.still, ui.showVideos[item.key]?.thumbnail, item.poster).filter { it.isNotBlank() }.distinct()

    /** With spoilers hidden below Android 12 (no blur): the show's backdrop, else its poster. */
    internal fun spoilerFree(item: DownloadItem): List<String> {
        val show = Downloads.episodeOf(item)?.first
        return listOfNotNull(com.fahadali.lumora.data.stremio.TitleArt.backdrop(show), item.poster).filter { it.isNotBlank() }.distinct()
    }

    /** Hide spoilers on and the episode not watched (no tick, no resume point): its picture is kept to itself. */
    internal fun isSecret(item: DownloadItem) = ui.hideSpoilers && !watched(item) && ui.progress[item.key] == null

    /** Where a finished one was left (the same resume point as streaming it), 0..1; null: none. */
    internal fun resumeOf(item: DownloadItem): Float? {
        if (item.state != DownloadItem.State.DONE) return null
        val p = ui.progress[item.key]?.takeIf { it.durationMs > 0 } ?: return null
        return (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f)
    }

    /** A profile's picture: its photo or character (Stremio), else its initial on its colour (IPTV). */
    internal fun avatarOf(id: Long): android.graphics.drawable.Drawable = avatars.getOrPut(id) {
        val p = ui.profiles[id]
        val size = (40 * resources.displayMetrics.density).toInt()
        val palette = com.fahadali.lumora.data.stremio.StremioProfiles.PALETTE
        val look = if (p?.isStremio == true) app.stremioProfiles.look(id) else null
        val photo = look?.photo?.let { path ->
            runCatching { android.graphics.BitmapFactory.decodeFile(path) }.getOrNull()?.let { bmp ->
                androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
                    .create(resources, android.graphics.Bitmap.createScaledBitmap(bmp, size, size, true))
                    .apply { isCircular = true }
            }
        }
        when {
            photo != null -> photo
            look != null -> com.fahadali.lumora.ui.main.AvatarDrawable(look.avatar, look.gradient[0], look.gradient[1], circle = true)
            else -> {
                val color = palette[(id.mod(palette.size.toLong())).toInt()]
                val letter = p?.name?.trim()?.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "#"
                com.fahadali.lumora.ui.main.AvatarDrawable(0, color, com.fahadali.lumora.ui.main.AvatarDrawable.shade(color), circle = true, letter = letter)
            }
        }
    }

    // ── Other profiles (P44) ──

    internal fun isLocked(id: Long) = app.profileLock.isLocked(id) && id !in ui.unlocked

    private fun nameOf(id: Long) = ui.profiles[id]?.name?.takeIf { it.isNotBlank() } ?: getString(R.string.r1_lib_downloads_removed_profile)

    /** Opens / folds a profile's downloads; a locked one asks its PIN first. */
    internal fun toggleOwner(row: DlRow.Owner) {
        if (row.open) {
            ui.openOwners = ui.openOwners - row.id
            return
        }
        if (isLocked(row.id)) {
            ui.pin = com.fahadali.lumora.ui.main.ProfilePin.key(com.fahadali.lumora.ui.main.ProfilePin.MODE_UNLOCK, row.id, PIN_PURPOSE)
            return
        }
        ui.openOwners = ui.openOwners + row.id
    }

    /** A locked profile's PIN, given: its downloads open (and stay open over a fold). */
    internal fun unlockedOwner(id: Long) {
        ui.unlocked = ui.unlocked + id
        ui.openOwners = ui.openOwners + id
    }

    /** The open profiles that are still there and unlocked ([DownloadsPage.openOwners]), written back. */
    internal fun keepOwners(open: Set<Long>) {
        if (open != ui.openOwners) ui.openOwners = open
    }

    internal fun ownerName(id: Long): String = nameOf(id)

    /** Another profile's downloads in one run: still downloading first, then a show's episodes in order, then films. */
    private fun ordered(list: List<DownloadItem>): List<DownloadItem> {
        val (done, active) = list.partition { it.state == DownloadItem.State.DONE }
        val (episodes, films) = done.partition { Downloads.episodeOf(it) != null }
        return queueOrder(active) + episodes.sortedWith(compareBy(
            { it.showTitle ?: it.title.substringBefore(" · ") },
            { Downloads.episodeOf(it)!!.second },
            { Downloads.episodeOf(it)!!.third },
        )) + films
    }

    /** What is on its way, as the queue runs it: downloading, then waiting oldest first, paused, failed. */
    private fun queueOrder(list: List<DownloadItem>): List<DownloadItem> =
        list.sortedWith(compareBy({ ACTIVE_ORDER.indexOf(it.state) }, { it.createdAt }))

    // ── Picking several ──

    internal fun startSelecting(ids: Collection<String>) {
        if (ids.isEmpty()) return
        ui.selected = ids.toSet()
        ui.selecting = true
    }

    internal fun endSelection() {
        ui.selecting = false
        ui.selected = emptySet()
    }

    /** One download in or out of the picked ones; the last one out ends picking. */
    internal fun toggleSelected(id: String) {
        val next = if (id in ui.selected) ui.selected - id else ui.selected + id
        if (next.isEmpty()) endSelection() else ui.selected = next
    }

    /** A show row while picking: all its episodes in, or (all in already) all out. */
    internal fun toggleRun(ids: List<String>) {
        val next = if (ui.selected.containsAll(ids)) ui.selected - ids.toSet() else ui.selected + ids
        if (next.isEmpty()) endSelection() else ui.selected = next
    }

    /** The bar's Select all: everything on the page, or (all in already) nothing (picking goes on). */
    internal fun selectAll(ids: List<String>) {
        ui.selected = if (ids.isNotEmpty() && ui.selected.containsAll(ids)) emptySet() else ids.toSet()
    }

    /** Picked ones that left the page (deleted, or their profile folded) aren't picked any more. */
    internal fun pruneSelection(ids: List<String>) {
        if (!ui.selecting) return
        val kept = ui.selected.filter { it in ids }.toSet()
        if (kept.isEmpty()) endSelection() else if (kept != ui.selected) ui.selected = kept
    }

    private fun picked(): List<DownloadItem> = downloads.items.value.filter { it.id in ui.selected }

    internal fun pausePicked() {
        picked().filter { it.state.canPause }.ifEmpty { return }.forEach { downloads.pause(it.id) }
        endSelection()
    }

    internal fun resumePicked() {
        picked().filter { it.state.canResume }.ifEmpty { return }.forEach { downloads.resume(it.id) }
        endSelection()
    }

    /** The question's answer: they all go (no Undo: the files go). */
    internal fun deletePicked() {
        picked().forEach { downloads.delete(it.id) }
        endSelection()
    }

    internal fun pickedCount(): Int = picked().size

    // ── Taps ──

    /**
     * A download row's tap: picks while picking; plays a finished one; asks before mobile data; else
     * pause / resume / retry. On the download as it is NOW ([Downloads.get]): the row may show a
     * copy up to a second old (it finished, failed or went meanwhile).
     */
    internal fun onItem(row: DownloadItem) {
        if (ui.selecting) {
            toggleSelected(row.id)
            return
        }
        val item = downloads.get(row.id) ?: return
        when {
            item.state == DownloadItem.State.DONE -> play(item)
            downloads.waitsForWifi(item) -> ui.dialog = DIALOG_DOWNLOAD_NOW + item.id
            else -> toggle(item)
        }
    }

    /** The row's button: pause / resume / retry; Download now (the button says it: no question); a film's page. Now's copy too. */
    internal fun onItemButton(row: DownloadItem) {
        if (ui.selecting) {
            toggleSelected(row.id)
            return
        }
        val item = downloads.get(row.id) ?: return
        when {
            item.state == DownloadItem.State.DONE -> openFilm(item)
            downloads.waitsForWifi(item) -> downloadNow(item.id)
            else -> toggle(item)
        }
    }

    /** A failed row's clear button: Retry ([DownloadItem.canRetry]) or Choose another source ([DownloadItem.needsNewSource]). */
    internal fun onFailedAction(row: DownloadItem) {
        if (ui.selecting) return
        val item = downloads.get(row.id)?.takeIf { it.state == DownloadItem.State.FAILED } ?: return
        if (item.needsNewSource) chooseAnother(item) else downloads.resume(item.id)
    }

    private fun toggle(item: DownloadItem) = when (item.state) {
        DownloadItem.State.RUNNING, DownloadItem.State.QUEUED -> downloads.pause(item.id)
        // An expired link, an error clip or a file gone (W6-DLFIX: needsNewSource) won't come back:
        // choose another source for the same title. Anything else (and any IPTV failure): Retry.
        DownloadItem.State.FAILED -> if (item.needsNewSource) chooseAnother(item) else downloads.resume(item.id)
        DownloadItem.State.PAUSED -> downloads.resume(item.id)
        DownloadItem.State.DONE -> Unit
    }

    internal fun downloadNow(id: String) {
        downloads.downloadNow(id)
        SettingsNotices.post(getString(R.string.r2dl_downloading_mobile))
    }

    /** Pause all / resume all: what is on the page only (Kids' "Pause all" leaves Dad's downloads alone). */
    internal fun pauseAll(ids: List<String>) = downloads.pauseAll(ids)

    internal fun resumeAll(ids: List<String>) = downloads.resumeAll(ids)

    /** The sources of the same title, in download mode: the one picked replaces the dead link. */
    private fun chooseAnother(item: DownloadItem) {
        val (type, id) = Stremio.parseKey(item.key) ?: run {
            downloads.resume(item.id)
            return
        }
        val repo = item.playlistId?.takeIf { it > 0 }?.let { app.stremioFor(it) }
        com.fahadali.lumora.ui.stremio.SourcesSheet.show(
            this, getString(R.string.download_choose_source, item.title), type, id,
            repo = repo,
            downloadMode = true,
        ) { s -> downloads.replaceSource(item.id, s) }
    }

    /** A film's page (its info button): the row it came from, else found again by its key. */
    private fun openFilm(item: DownloadItem) {
        startActivity(DetailsActivity.intent(this, ChannelEntity(
            id = item.detailsChannelId ?: -1, playlistId = owner(item), position = 0,
            name = item.title, groupTitle = "", logo = item.poster, url = item.key, kind = Kind.MOVIE,
        )))
    }

    /** The show's page, from the show view: its row, else found again by the show's key. */
    internal fun openShowPage(row: DlRow.ShowPage) {
        val first = ui.items.orEmpty().firstOrNull { Downloads.episodeOf(it)?.first == row.key && Downloads.isFor(it, app.settings.activePlaylistId) }
        startActivity(DetailsActivity.intent(this, ChannelEntity(
            id = first?.detailsChannelId ?: -1, playlistId = first?.let { owner(it) } ?: app.settings.activePlaylistId, position = 0,
            name = row.name, groupTitle = "", logo = row.poster, url = row.key, kind = Kind.SERIES,
        )))
    }

    /** The resume point / tick of a download's title (its own profile's). */
    internal fun watched(item: DownloadItem) = app.watchedFor(owner(item)).isWatched(item.key)

    private fun owner(item: DownloadItem) = DownloadPlayback.owner(this, item)

    /** Plays a finished one as THE TITLE ([DownloadPlayback]); its file gone: says so. */
    private fun play(item: DownloadItem) {
        if (!DownloadPlayback.play(this, item)) SettingsNotices.post(getString(R.string.download_missing))
    }

    /** The empty page's one action: back to the app's pages (a new shell when opened from a notification). */
    internal fun findSomething() = leave()

    companion object {
        /** How often the numbers on screen move. */
        private const val PROGRESS_TICK_MS = 1_000L
        /** How often free space is read from disk. */
        private const val STORAGE_EVERY_MS = 5_000L
        private const val MAX_ETA_S = 100L * 3600

        private const val EXTRA_SHOW = "show_key"

        /**
         * Downloads; with [showKey] (a show's key, "stremio:series:tt…" / its series row's url)
         * straight into that show's episodes (Back then returns to where it was opened from).
         */
        fun intent(context: Context, showKey: String? = null): Intent =
            Intent(context, DownloadsActivity::class.java).apply { if (!showKey.isNullOrBlank()) putExtra(EXTRA_SHOW, showKey) }

        /** What this page asks a locked profile's PIN for (the PIN question's purpose). */
        internal const val PIN_PURPOSE = "downloads"
        /** The open question (saved): delete the picked ones, delete a show's watched ones, download now. */
        internal const val DIALOG_DELETE_PICKED = "delete_picked"
        internal const val DIALOG_DELETE_WATCHED = "delete_watched|"
        internal const val DIALOG_DOWNLOAD_NOW = "download_now|"

        private const val STATE_OPEN = "open_profiles"
        private const val STATE_UNLOCKED = "unlocked_profiles"
        private const val STATE_SHOW = "open_show"
        private const val STATE_STARTED_IN_SHOW = "started_in_show"
        private const val STATE_SELECTING = "selecting"
        private const val STATE_SELECTED = "selected"
        private const val STATE_DIALOG = "dialog"
        private const val STATE_PIN = "pin"

        /** The source a download plays from (the player doesn't remember it as the title's source). */
        const val LOCAL_ADDON = "Downloads"

        /** In-progress rows in the order the queue takes them. */
        private val ACTIVE_ORDER = listOf(
            DownloadItem.State.RUNNING, DownloadItem.State.QUEUED, DownloadItem.State.PAUSED, DownloadItem.State.FAILED,
        )
        /** A subtitle part that is a quality or a size, not a name ("1080p", "2.1 GB"). */
        private val TECHNICAL = Regex("""(?i)^(\d{3,4}p|4k|uhd|hdr|sd|hd|[\d.,]+\s*[kmgt]i?b)$""")
        /** An episode token at the start of a title's rest ("S1 · E1", "S1 E1", "S01E01", "E3"). */
        private val EPISODE_TOKEN = Regex("""^(?:S\d+\s*(?:·\s*)?)?E\d+""", RegexOption.IGNORE_CASE)
        /** A part that only numbers the episode ("S1", "E3", "S1 E3", "Episode 3"), not its name. */
        private val EPISODE_PART = Regex("""(?i)^(s\d+|(s\d+\s*)?e\d+|episode\s*\d+)$""")
        /** Xtream's "3. " in front of an episode's name. */
        private val NUMBERED = Regex("""^\d+\.\s*""")
        private val QUALITY = Regex("""(?i)^(\d{3,4}p|4k)$""")
        /** A subtitle part that is only a size ("2.1 GB": the addon's claim, never shown as the file's). */
        private val SIZE_ONLY = Regex("""(?i)^[\d.,]+\s*[kmgt]i?b$""")
    }
}

/**
 * Everything the Downloads page draws, as Compose reads it. The activity writes it (the data as
 * it moves, what is open); [DownloadsActivity.onSaveInstanceState] keeps what is open over a fold.
 */
@Stable
internal class DownloadsUi {
    /** The downloads as last read (null until the first read: no "No downloads" before it). */
    var items by mutableStateOf<List<DownloadItem>?>(null)
    var speeds by mutableStateOf<Map<String, Long>>(emptyMap())
    /** The playlists / Stremio profiles by id, in their own order (the owners' names and pictures). */
    var profiles by mutableStateOf<Map<Long, PlaylistEntity>>(emptyMap())
    /** The profiles have been read once (before that, every owner would read "Removed profile"). */
    var profilesRead by mutableStateOf(false)
    /** Moves when the owners' pictures are made again (a profile renamed). */
    var avatarsVersion by mutableIntStateOf(0)
    /** Resume points of the finished downloads' titles. */
    var progress by mutableStateOf<Map<String, WatchProgressEntity>>(emptyMap())
    /** Moves with every tick or resume point (watched counts and lines follow). */
    var ticksVersion by mutableIntStateOf(0)
    /** Moves when waiting for Wi-Fi starts or stops (the network, the setting). */
    var waitingVersion by mutableIntStateOf(0)
    /** Free space on the phone (null until read). */
    var freeBytes by mutableStateOf<Long?>(null)
    /** Settings › Playback › Hide spoilers, read when the page comes to the front. */
    var hideSpoilers by mutableStateOf(false)

    // ── The show view (P46) ──

    /** The show asked for (its key; saved), or null: the list. */
    var openShow by mutableStateOf<String?>(null)
    /** The show on screen: [openShow] once its saved meta is read (the page switches then). */
    var shownShow by mutableStateOf<String?>(null)
    /** Opened straight into a show ([DownloadsActivity.intent] with one): Back leaves the page. */
    var startedInShow by mutableStateOf(false)
    /** The open show's episodes from its saved meta (pictures, names), by key; [metaFor]: which show. */
    var showVideos by mutableStateOf<Map<String, Video>>(emptyMap())
    var metaFor by mutableStateOf<String?>(null)

    // ── Other profiles, picking, questions ──

    /** Other profiles opened on this page, and the locked ones whose PIN was given here. */
    var openOwners by mutableStateOf<Set<Long>>(emptySet())
    var unlocked by mutableStateOf<Set<Long>>(emptySet())
    /** Picking several (long-press): the ids picked. */
    var selecting by mutableStateOf(false)
    var selected by mutableStateOf<Set<String>>(emptySet())
    /** The question on screen (DownloadsActivity.DIALOG_*), or null. */
    var dialog by mutableStateOf<String?>(null)
    /** The PIN question on screen (ProfilePin.key), or null. */
    var pin by mutableStateOf<String?>(null)

    // ── Opened at a download (W6-DLVISIBLE: EXTRA_ITEM_ID) ──

    /** The download to scroll to once its row is on the page (then null). */
    var target by mutableStateOf<String?>(null)
    /** The download lit up for a moment. */
    var highlight by mutableStateOf<String?>(null)
}

/** A row's words: one line, or two with [second] in the accent (running: speed and time left). */
internal data class StatusText(val first: String, val second: String? = null)

/** A row of the page. */
internal sealed interface DlRow {
    val key: String

    /**
     * One download. [withShow]: no show heading above it (another profile's), so the title keeps
     * the show's name. [inShow]: an episode in the show view (its picture, "3. Pilot").
     */
    data class Item(val item: DownloadItem, val withShow: Boolean = false, val inShow: Boolean = false) : DlRow {
        override val key get() = item.id
    }

    /** Another profile's downloads: [count] of them, [active] still downloading. */
    data class Owner(val id: Long, val name: String, val count: Int, val active: Int, val locked: Boolean, val open: Boolean) : DlRow {
        override val key get() = "owner:$id"
    }

    /** This profile has none, other profiles have some: says so above them (words, no tap). */
    data object Note : DlRow {
        override val key get() = "note"
    }

    /** A show's finished episodes ([ids], in order) as one row: opens the show view. */
    data class Show(val showKey: String, val name: String, val poster: String?, val ids: List<String>, val bytes: Long, val watched: Int) : DlRow {
        override val key get() = "show:$showKey"
    }

    /** The show view's first row: its poster and name, to the show's page. */
    data class ShowPage(val showKey: String, val name: String, val poster: String?) : DlRow {
        override val key get() = "page:$showKey"
    }

    /** The show view's "Delete watched": [ids] are its finished, watched episodes. */
    data class DeleteWatched(val showKey: String, val ids: List<String>, val bytes: Long) : DlRow {
        override val key get() = "watched:$showKey"
    }
}

/** A card group of the page: its heading ([label], null: none) and rows. */
internal class DlGroup(val key: String, val label: String?, val rows: List<DlRow>)

/** The page now (see [DownloadsActivity.page]). */
internal class DownloadsPage(
    val ready: Boolean,
    /** The show whose view this is, or null: the list. */
    val show: String?,
    val groups: List<DlGroup>,
    /** Every download on the page (this profile's, and the other profiles' that are open). */
    val onPage: List<DownloadItem>,
    val title: String,
    val subtitle: String?,
    /** No downloads anywhere. */
    val empty: Boolean,
    val owners: List<Long>,
    /** The other profiles open now (still there and unlocked). */
    val openOwners: Set<Long>,
) {
    val ids: List<String> get() = onPage.map { it.id }

    companion object {
        val LOADING = DownloadsPage(false, null, emptyList(), emptyList(), "", null, false, emptyList(), emptySet())
    }
}

/**
 * Plays a finished download AS THE TITLE (W2-F; W6-DLVISIBLE: Xtream ones too, and from Library),
 * from a "Downloads" source: it resumes where streaming left it, ticks when finished, shows in
 * Continue watching and syncs, like streaming it. The player gets the title's own key as the url,
 * its own profile ([owner]) and the file on the phone as the picked stream; a show's other
 * downloaded episodes come after it in order, so the next one plays on its own, offline. Only a
 * plain link from before downloads knew their title plays as the file alone.
 */
internal object DownloadPlayback {
    /** False: the file is gone from the phone (the caller says so). */
    fun play(activity: android.app.Activity, item: DownloadItem): Boolean {
        val uri = localUri(item) ?: return false
        val stremio = Stremio.parseKey(item.key) != null
        if (!stremio && item.progressKey == null) {
            activity.startActivity(
                PlayerActivity.queueIntent(activity, -1, listOf(PlayerActivity.QueueItem(item.title, item.subtitle.orEmpty(), uri, item.poster, null)), 0),
            )
            return true
        }
        val run = episodesWith(activity.app.downloads.items.value, item)
        val streams = run.mapNotNull { d -> localUri(d)?.let { d.key to localStream(d, it) } }.toMap()
        val queue = run.filter { it.key in streams }.map { d ->
            PlayerActivity.QueueItem(d.title, d.subtitle.orEmpty(), d.key, d.poster, d.detailsChannelId)
        }
        if (queue.isEmpty()) return false
        activity.startActivity(
            PlayerActivity.queueIntent(activity, owner(activity, item), queue, queue.indexOfFirst { it.url == item.key }.coerceAtLeast(0), streams),
        )
        return true
    }

    /** The profile a download's resume point and ticks belong to (one from before profiles: the Stremio profile in use). */
    fun owner(context: Context, item: DownloadItem): Long =
        item.playlistId?.takeIf { it > 0 } ?: context.app.stremioProfiles.lastProfile.coerceAtLeast(0)

    /** The phone's copy of a finished download, or null (gone). */
    fun localUri(item: DownloadItem): String? {
        val path = item.path ?: return null
        if (path.startsWith("content://")) return path
        val file = File(path)
        return if (file.exists()) android.net.Uri.fromFile(file).toString() else null
    }

    private fun localStream(d: DownloadItem, uri: String) = com.fahadali.lumora.data.stremio.StreamItem(
        addonName = DownloadsActivity.LOCAL_ADDON, name = d.title, title = d.subtitle, url = uri, infoHash = null, ytId = null,
        externalUrl = null, headers = emptyMap(), bingeGroup = null, filename = null,
    )

    /**
     * [item], with the same show's other finished episodes around it, by season and episode (a
     * Stremio episode by its key, an Xtream one by its own fields: [Downloads.episodeOf]): the same
     * profile's (and everyone's older ones), not another profile's copies.
     */
    fun episodesWith(all: List<DownloadItem>, item: DownloadItem): List<DownloadItem> {
        val show = Downloads.episodeOf(item)?.first ?: return listOf(item)
        return all
            .filter { it.playlistId == item.playlistId || it.playlistId == null }
            .filter { it.state == DownloadItem.State.DONE && Downloads.episodeOf(it)?.first == show }
            .distinctBy { it.key }
            .sortedWith(compareBy({ Downloads.episodeOf(it)!!.second }, { Downloads.episodeOf(it)!!.third }))
            .ifEmpty { listOf(item) }
    }
}

internal val DownloadItem.State.canPause get() = this == DownloadItem.State.RUNNING || this == DownloadItem.State.QUEUED
internal val DownloadItem.State.canResume get() = this == DownloadItem.State.PAUSED || this == DownloadItem.State.FAILED
