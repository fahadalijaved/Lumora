package com.fahadali.lumora.ui.home

import android.content.Context
import android.util.Log
import android.util.TypedValue
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateMapOf
import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.SORT_DEFAULT
import com.fahadali.lumora.data.SORT_NEWEST
import com.fahadali.lumora.data.SORT_TOP
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.moods.Mood
import com.fahadali.lumora.data.moods.MoodEngine
import com.fahadali.lumora.data.moods.MoodTitles
import com.fahadali.lumora.data.stremio.EpisodeFeeds
import com.fahadali.lumora.data.stremio.Related
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.cine.CineType
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections

/**
 * How a Home row's tiles look: POSTER 2:3; FEATURED the page's one row of bigger posters (docs 5.2,
 * picked in [HomeRowsModel.withFeatured]); RANKED a Top 10 poster with its rank numeral beside it
 * (P2); WIDE the 16:9 Continue-watching card; LOGO a live channel tile.
 */
internal enum class RowStyle {
    POSTER, FEATURED, WIDE, LOGO, RANKED;

    /** Poster artwork (titles under posters, ratings, status pills apply). */
    val poster: Boolean get() = this == POSTER || this == FEATURED || this == RANKED
}

/**
 * One tile of a Home row. Immutable (its rows' items skip on an equal card, W5-HOME): the entities
 * in it are data classes of vals.
 */
@Immutable
internal sealed interface HomeCard {
    val key: String

    /**
     * Keyed by the title (playlist + url), not the database id: a refresh re-inserts every row under
     * a new id, and keyed by id every card of every row was "new". [dup]: the same url's 2nd, 3rd...
     * card in one row. Equality still includes the id: taps act on the row as it is now.
     */
    data class Channel(val ch: ChannelEntity, val dup: Int = 0) : HomeCard {
        /** Made once (the lazy rows ask for it on every measure: W5-HOME), not part of equality. */
        override val key: String = "${ch.playlistId}|${ch.url}" + if (dup > 0) "#$dup" else ""
    }

    /** A Continue-watching entry: its OWN playlist's resume point (per profile, W2-A). */
    data class Resume(val p: WatchProgressEntity) : HomeCard {
        override val key: String get() = p.url
    }
}

/** Where a row's See all goes: data, so the model never holds a page's lambdas. */
internal sealed interface SeeAll {
    /** The playlist's own grid (ChannelsActivity) of [kind], a [group] or all of it. */
    data class All(val playlistId: Long, val kind: String, val group: String?, val sort: Int = SORT_DEFAULT, val title: String? = null) : SeeAll

    /** A Stremio catalog in Discover (or its titles, when Discover doesn't know it). */
    data class Catalog(val playlistId: Long, val kind: String, val group: String) : SeeAll

    /** My List's grid: one kind, or films and series together (null). */
    data class MyList(val playlistId: Long, val kind: String?) : SeeAll

    /** The Live TV tab. */
    data object LiveTab : SeeAll
}

/**
 * One Home row: [title] is the raw title (what its key, Edit rows and "<row> hidden" go by); the header
 * shows [heading]. Lazy rows ([loader]) load when they come on screen (never [deferred] ones behind
 * the curtain); [block] is what the row moves with in the user's order (P11); [kind] a Top 10 row's.
 * Immutable: a rows emission that brings an equal row back doesn't recompose its item (W5-HOME).
 */
@Immutable
internal class HomeRow(
    val key: String,
    val title: String,
    val style: RowStyle,
    val cards: List<HomeCard>,
    val loader: (suspend () -> List<HomeCard>?)? = null,
    val loadKey: String? = null,
    val deferred: Boolean = false,
    val block: String? = null,
    val kind: String? = null,
    val heading: RowTitles.Heading? = null,
    val seeAll: SeeAll? = null,
) {
    /** Where its lazily loaded cards are kept. */
    val cacheKey: String get() = loadKey ?: key

    /** A deferred row is another row once it is about another title (a newer film's "Because you watched"). */
    val stateKey: String get() = if (deferred) "$key|$title" else key

    fun copy(style: RowStyle = this.style, cards: List<HomeCard> = this.cards): HomeRow =
        HomeRow(key, title, style, cards, loader, loadKey, deferred, block, kind, heading, seeAll)

    // Lambdas never compare equal: identity is the key + cards + what they load from.
    override fun equals(other: Any?) = other is HomeRow && other.key == key && other.title == title && other.style == style &&
        other.cards == cards && other.loadKey == loadKey && other.heading == heading && other.seeAll == seeAll
    override fun hashCode() = key.hashCode()
}

/**
 * The lazily loaded rows' cards, as snapshot state. A SnapshotStateMap is read WHOLE (a write to any
 * key invalidates every reader), so the page reads it per row through a derivedStateOf
 * ([HomeRowsModel.shownCards], [HomeRowsModel.moodFailed], [HomeRowsModel.collapsed] in HomeScreen):
 * a row that arrives recomposes its own item only (W5-HOME). The loadRow rule (CLAUDE.md "Coroutines"): a cancelled load rethrows and caches nothing, a failed
 * one (null or a throw) caches nothing and is asked again; only real results are kept.
 */
internal class RowCache<T>(private val onError: (Exception) -> Unit = { e -> Log.w(TAG, "row failed to load", e) }) {
    /** Real results, by cache key. */
    val loaded = mutableStateMapOf<String, List<T>>()

    /** Deferred rows that failed (no addon answered): hidden for the session, never cached. */
    val failed = mutableStateMapOf<String, Boolean>()

    /** The mood row's failures: its error line with Try again, never cached. */
    val moodFailed = mutableStateMapOf<String, Boolean>()

    private val loading: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /** The cards each row showed last (by its state key): kept on screen while a refresh reloads. */
    val lastShown = HashMap<String, List<T>>()

    operator fun get(key: String): List<T>? = loaded[key]

    fun isLoading(key: String): Boolean = key in loading

    /**
     * [loader]'s answer for [key], cached when it is real. Null: it failed (not cached). A
     * cancellation propagates (and caches nothing). One load per key at a time: a second asks gets
     * null at once while the first runs.
     */
    suspend fun load(key: String, loader: suspend () -> List<T>?): List<T>? {
        if (!loading.add(key)) return null
        try {
            val cards = loadRow(loader, onError) ?: return null
            loaded[key] = cards
            return cards
        } finally {
            loading.remove(key)
        }
    }

    /** Forgets every load key but [keep]'s (a refresh added a full set under new keys). */
    fun retain(keep: Set<String>) {
        loaded.keys.retainAll(keep)
    }

    /** Another profile's rows: nothing about the old ones means anything. */
    fun forget(keepPrefix: String?) {
        loaded.keys.removeAll { k -> keepPrefix == null || !k.startsWith(keepPrefix) }
        lastShown.clear()
    }

    companion object {
        private const val TAG = "HomeRowsModel"

        /** A lazy row's cards; null if it failed (not cached, so it retries). Cancellation propagates. */
        suspend fun <T> loadRow(loader: suspend () -> List<T>?, onError: (Exception) -> Unit = {}): List<T>? = try {
            loader()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
            null
        }
    }
}

/**
 * Home's data (Home, Movies, Series; [kind] null = Home), out of the fragment (W2-HOME): every row the
 * page can show and how it is built (mixed IPTV Home, the Stremio board, the Movies / Series tabs),
 * Continue watching, the Top 10, "Because you watched" and its seeds, "More from <category>", the
 * mood row's titles, the user's Edit rows order and hidden rows, and the lazy loading of rows
 * ([cache]). No View, no Compose UI: the page draws what [rows] gives and asks [ensureLoaded].
 *
 * Per profile (CLAUDE.md "Data"): Continue watching comes from the playlist's own progress rows, and
 * a card's tick from its OWN playlist ([ticked]: app.watchedFor(ch.playlistId)).
 */
internal class HomeRowsModel(
    private val app: LumoraApp,
    private val context: Context,
    val kind: String?,
    /** The shell's running refreshes (a catalog that didn't answer is read again when one ends). */
    private val refreshing: StateFlow<Set<Long>>,
) {
    private val repo get() = app.repository
    private val settings get() = app.settings

    val cache = RowCache<HomeCard>()

    /** Each lazy row's cards as the page shows them ([RowVariety]), by cache key: settled once, then kept. */
    private val varied = mutableStateMapOf<String, List<HomeCard>>()

    /** Rows that turned out to be copies of rows above them (by row key): not on the page. */
    private val copies = MutableStateFlow<Set<String>>(emptySet())

    /** The page's rows in order, copies included (what [settle] walks). */
    @Volatile private var onPage: List<HomeRow> = emptyList()

    /** Which page's row choices these are ("home", "movie", "series"). */
    val pageKey: String get() = kind ?: "home"

    /** Every row this page can show, in the user's order (before what is hidden), for Edit rows. */
    @Volatile var allRows: List<HomeRow> = emptyList()
        private set

    /** Which playlist the rows on screen belong to (set once the page has them). */
    @Volatile var rowsFor: Long? = null

    /** Because-you-watched seeds' title keys (the mood row's personal bonus). */
    @Volatile var seedKeys: List<String> = emptyList()
        private set

    /** Seeds' genres from their saved metas, by title key (read from disk once). */
    private val seedGenres = HashMap<String, List<String>>()

    /** The page's own width (dp), for fitting the mood-titled Because rows on one line. */
    var pageDp: Int = 384

    private fun s(id: Int): String = context.getString(id)
    private fun s(id: Int, vararg args: Any): String = context.getString(id, *args)

    /** The header copy (strings_cine_home), read once. */
    private val words: RowTitles.Words by lazy {
        RowTitles.Words(
            kinds = listOf(s(R.string.tab_movies), s(R.string.tab_series), s(R.string.tab_live)),
            liveTv = s(R.string.tab_live),
            continueWatching = s(R.string.cine_home_sub_continue),
            because = s(R.string.cine_home_sub_because),
            top10 = s(R.string.cine_home_sub_top10),
            newThisWeek = s(R.string.cine_home_sub_new_week),
            newRecently = s(R.string.cine_home_sub_new_recent),
            titles = { n -> context.resources.getQuantityString(R.plurals.cine_home_sub_titles, n, n) },
            becauseYouWatched = { t -> s(R.string.r1_home_because, t) },
            pair = { a, b -> s(R.string.cine_home_sub_pair, a, b) },
            editorial = ::editorialName,
            service = { name, kind ->
                kind?.let { s(R.string.row_service_kind, name, RowTitles.midLine(it, context.resources.configuration.locales[0])) } ?: name
            },
        )
    }

    /** "Popular movies": the kind joins the name in lower case, the app language's own (row_* strings). */
    private fun editorialName(which: RowTitles.Editorial, kind: String?): String {
        val lower = kind?.let { RowTitles.midLine(it, context.resources.configuration.locales[0]) }
        return when (which) {
            RowTitles.Editorial.POPULAR -> lower?.let { s(R.string.row_popular_kind, it) } ?: s(R.string.row_popular)
            RowTitles.Editorial.TOP_RATED -> lower?.let { s(R.string.row_top_rated_kind, it) } ?: s(R.string.home_top_rated)
            RowTitles.Editorial.TRENDING -> lower?.let { s(R.string.row_trending_kind, it) } ?: s(R.string.row_trending)
            RowTitles.Editorial.NEW -> lower?.let { s(R.string.row_new_kind, it) } ?: s(R.string.row_new)
            RowTitles.Editorial.WORLD -> kind?.let { s(R.string.row_world_kind, it) } ?: s(R.string.row_world)
            RowTitles.Editorial.ON_TV_TODAY -> s(R.string.row_on_tv_today)
        }
    }

    /** The row header's title paint (titleLarge 20sp / 700), for fitting a mood title on one line. */
    private val headerPaint: android.text.TextPaint by lazy {
        android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, HEADER_TITLE_SP, context.resources.displayMetrics)
            typeface = CineType.typeface(700)
        }
    }

    // ── The rows ──

    /** Every row [p] shows on this page, in the user's order, without the hidden ones; the one FEATURED row picked. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun rows(p: PlaylistEntity): Flow<List<HomeRow>> = settings.hideAdultFlow().flatMapLatest { hide ->
        val k = kind
        val all = when {
            p.isStremio -> stremioRows(p, k, hide)
            k == null -> mixedRows(p, hide)
            else -> kindRows(p, k, hide)
        }
        // P11: the user's order (Edit rows) first, so a hidden row keeps its place; then what is
        // hidden (a row, or a whole block by its token).
        combine(all, settings.hiddenRowsFlow(p.id, pageKey), HomeRowPrefs.orderFlow(settings.prefs, p.id, pageKey), copies) { rows, hidden, order, same ->
            val arranged = HomeRowPrefs.apply(rows, order, { it.key }, { it.block })
            allRows = arranged
            val visible = HomeRowPrefs.visible(arranged, hidden, { it.key }, { it.block })
                .filter { it.cards.isNotEmpty() || it.loader != null }
            // Edit rows moved, hid or brought back a row: which one shows a title first changed.
            val moved = onPage.filter { varies(it) }.map { it.key } != visible.filter { varies(it) }.map { it.key }
            onPage = visible
            if (moved) {
                varied.clear()
                copies.value = emptySet()
                settle()
            }
            withFeatured(visible.filter { it.key !in same })
        }
    }

    /** Hides [row] on this page (Edit rows can bring it back; the caller offers Undo). */
    fun hideRow(playlistId: Long, row: HomeRow) {
        settings.setHiddenRows(playlistId, pageKey, settings.hiddenRows(playlistId, pageKey) + row.key)
    }

    /** Undo of [hideRow]. */
    fun unhideRow(playlistId: Long, rowKey: String) {
        val now = settings.hiddenRows(playlistId, pageKey)
        if (rowKey in now) settings.setHiddenRows(playlistId, pageKey, now - rowKey)
    }

    /** The rows Edit rows lists (hidden ones too). */
    fun editableRows(): List<HomeRow> = allRows.filter { it.cards.isNotEmpty() || it.loader != null }

    /**
     * What Edit rows (and "<row> hidden") calls each of [rows]: a catalog goes by the name the page
     * shows it under ("New movies", "Movies from around the world"), not by the addon's ("Year ·
     * Movies", "Language · Movies"), so a switch there can be matched to a row here. Two that the
     * page names alike keep the addon's own name behind it.
     */
    fun editTitles(rows: List<HomeRow>): List<String> {
        fun shown(r: HomeRow) = r.heading?.title?.takeIf { r.block == HomeRowPrefs.BLOCK_CATEGORIES && it.isNotBlank() } ?: r.title
        val times = rows.groupingBy { shown(it) }.eachCount()
        return rows.map { r ->
            val name = shown(r)
            if (name != r.title && (times[name] ?: 0) > 1) "$name (${r.title})" else name
        }
    }

    /**
     * The page's ONE featured row (docs 5.2): the first catalog row after the Top 10, or the first
     * catalog row on a page without one ([HomeRowLayout.featuredIndex]).
     */
    fun withFeatured(rows: List<HomeRow>): List<HomeRow> {
        val i = HomeRowLayout.featuredIndex(rows.map { it.style == RowStyle.RANKED }, rows.map { isCatalogRow(it) })
        if (i < 0) return rows
        return rows.mapIndexed { j, r -> if (j == i) r.copy(style = RowStyle.FEATURED) else r }
    }

    // ── Variety: no title leads two rows ──

    /** A row whose order [RowVariety] may change: an addon's catalog or a playlist's category, never one with ranks. */
    private fun varies(r: HomeRow): Boolean =
        r.loader != null && !r.deferred && r.style != RowStyle.RANKED && r.style.poster && r.block == HomeRowPrefs.BLOCK_CATEGORIES &&
            // An addon's own Top 10 is an order; moving a title would make it wrong.
            !r.title.contains("Top 10", ignoreCase = true)

    /**
     * Settles the loaded rows that aren't yet, in the page's order: what leads each one, and which
     * are copies. A settled row stays as it is (a row never reshuffles under the finger); a refresh
     * brings new cache keys, so new rows. Only a Stremio catalog can be a copy: a playlist's
     * categories are the provider's own shelves, and each stays where the user expects it.
     */
    private fun settle() {
        val rows = onPage
        varied.keys.retainAll { cache[it] != null }
        val heads = HashMap<String, List<String>>()
        fun keyOf(c: HomeCard) = RowVariety.titleKey(if (c is HomeCard.Channel) c.ch.url else (c as HomeCard.Resume).p.url)
        for (r in rows) {
            val shown = r.cards.ifEmpty { if (varies(r)) varied[r.cacheKey].orEmpty() else cache[r.cacheKey].orEmpty() }
            if (shown.isNotEmpty() && r.style != RowStyle.LOGO) heads[r.key] = RowVariety.head(shown, ::keyOf)
        }
        val same = copies.value.toMutableSet()
        for (r in rows) {
            if (!varies(r) || r.cacheKey in varied) continue
            val cards = cache[r.cacheKey] ?: continue
            val seen = HashSet<String>()
            for ((key, head) in heads) if (key != r.key && key !in same) seen += head
            val a = RowVariety.arrange(
                cards, seen, mayHide = (r.seeAll as? SeeAll.Catalog) != null, key = ::keyOf,
                done = { it is HomeCard.Channel && ticked(it.ch) },
            )
            varied[r.cacheKey] = a.cards
            if (a.copy) same += r.key else {
                same -= r.key
                heads[r.key] = RowVariety.head(a.cards, ::keyOf)
            }
        }
        copies.value = same
    }

    private fun isCatalogRow(r: HomeRow): Boolean =
        r.style == RowStyle.POSTER && (r.block == HomeRowPrefs.BLOCK_CATEGORIES || r.key in CATALOG_LIKE_ROWS)

    /** Home: a bit of everything (IPTV). */
    private fun mixedRows(p: PlaylistEntity, hide: Boolean): Flow<List<HomeRow>> {
        val movieAndSeries = combine(
            repo.observeRecentlyAdded(p.id, Kind.MOVIE, hide),
            repo.observeRecentlyAdded(p.id, Kind.SERIES, hide),
            repo.observeTopRated(p.id, Kind.MOVIE, hide),
            repo.observeTopRated(p.id, Kind.SERIES, hide),
        ) { newM, newS, topM, topS -> listOf(newM, newS, topM, topS) }
        val mine = combine(
            repo.observeContinueWatching(p.id),
            repo.observeFavoriteTitles(p.id, listOf(Kind.MOVIE, Kind.SERIES)),
            myListCount(p, null),
        ) { resume, list, count -> Triple(resume, list, count) }
        val w = words
        return combine(
            mine,
            repo.observeRecentChannels(p.id),
            repo.observeFavoriteRow(p.id, Kind.LIVE),
            movieAndSeries,
        ) { (resume, myList, listCount), recent, favLive, ms ->
            val (newM, newS, topM, topS) = ms
            val continueTitle = s(R.string.home_continue)
            val listTitle = s(R.string.r1_home_my_list)
            val recentTitle = s(R.string.home_recent_channels)
            val newMTitle = s(R.string.home_new_movies)
            val newSTitle = s(R.string.home_new_series)
            val topMTitle = s(R.string.home_top_movies)
            val topSTitle = s(R.string.home_top_series)
            val favLiveTitle = s(R.string.home_fav_channels)
            listOfNotNull(
                HomeRow(ROW_RESUME, continueTitle, RowStyle.WIDE, resume.map { HomeCard.Resume(it) }, heading = RowTitles.continueWatching(continueTitle, w)),
                forYouRow(p, null),
                HomeRow("myList", listTitle, RowStyle.POSTER, myList.toCards(), heading = RowTitles.myList(listTitle, listCount, w), seeAll = SeeAll.MyList(p.id, null)),
                moreFrom(p, resume),
                HomeRow("recent", recentTitle, RowStyle.LOGO, recent.toCards(), heading = RowTitles.channels(recentTitle, w), seeAll = SeeAll.LiveTab),
                HomeRow("newM", newMTitle, RowStyle.POSTER, newM.toCards(), heading = RowTitles.newTitles(newMTitle, addedThisWeek(newM), w),
                    seeAll = SeeAll.All(p.id, Kind.MOVIE, null, SORT_NEWEST, newMTitle)),
                HomeRow("newS", newSTitle, RowStyle.POSTER, newS.toCards(), heading = RowTitles.newTitles(newSTitle, addedThisWeek(newS), w),
                    seeAll = SeeAll.All(p.id, Kind.SERIES, null, SORT_NEWEST, newSTitle)),
                HomeRow("topM", topMTitle, RowStyle.POSTER, topM.toCards(), heading = RowTitles.topRated(topMTitle, p.name),
                    seeAll = SeeAll.All(p.id, Kind.MOVIE, null, SORT_TOP, topMTitle)),
                HomeRow("topS", topSTitle, RowStyle.POSTER, topS.toCards(), heading = RowTitles.topRated(topSTitle, p.name),
                    seeAll = SeeAll.All(p.id, Kind.SERIES, null, SORT_TOP, topSTitle)),
                HomeRow("favLive", favLiveTitle, RowStyle.LOGO, favLive.toCards(), heading = RowTitles.channels(favLiveTitle, w)),
            )
        }
    }

    /** How many titles My List holds: one kind ([k]), or films and series together (null). */
    private fun myListCount(p: PlaylistEntity, k: String?): Flow<Int> =
        if (k != null) repo.observeFavoriteCount(p.id, k)
        else combine(repo.observeFavoriteCount(p.id, Kind.MOVIE), repo.observeFavoriteCount(p.id, Kind.SERIES)) { a, b -> a + b }

    /**
     * IPTV Home (P1): "More from <category>", the best rated others of the category the newest film
     * or series in Continue watching comes from, minus what was watched (in [p]'s own ticks).
     */
    private suspend fun moreFrom(p: PlaylistEntity, resume: List<WatchProgressEntity>): HomeRow? {
        val seed = iptvSeed(p, resume) ?: return null
        val group = seed.groupTitle.takeIf { it.isNotBlank() && it != com.fahadali.lumora.data.PlaylistRepository.UNCATEGORIZED } ?: return null
        val ticks = app.watchedFor(p.id)
        val resuming = resume.mapTo(HashSet()) { it.url }
        val list = repo.relatedInGroup(p.id, seed.kind, group, seed.url, MORE_FROM_ASK)
            .filter { it.url !in resuming && !ticks.isWatched(it.url) }
            .take(MORE_FROM_SHOWN)
        if (list.size < MIN_RELATED) return null
        val title = s(R.string.r1_home_more_from, group)
        val seedName = if (seed.kind == Kind.LIVE) seed.name else Titles.clean(seed.name)
        return HomeRow("moreFrom", title, RowStyle.POSTER, list.toCards(), heading = RowTitles.moreFrom(title, seedName, words),
            seeAll = SeeAll.All(p.id, seed.kind, group))
    }

    private suspend fun iptvSeed(p: PlaylistEntity, resume: List<WatchProgressEntity>): ChannelEntity? {
        for (e in resume.take(SEED_SCAN)) {
            val row = e.detailsChannelId?.takeIf { it > 0 }?.let { repo.getChannel(it) } ?: repo.channelByUrl(p.id, e.url)
            if (row != null && row.playlistId == p.id && (row.kind == Kind.MOVIE || row.kind == Kind.SERIES)) return row
        }
        return null
    }

    /**
     * Stremio source: Continue watching and My List, "Because you watched" (Home), the Top 10 rows
     * (P2), then one row per addon catalog. Home interleaves movie and series catalogs.
     */
    private fun stremioRows(p: PlaylistEntity, k: String?, hide: Boolean): Flow<List<HomeRow>> {
        val kinds = if (k == null) listOf(Kind.MOVIE, Kind.SERIES) else listOf(k)
        val favRow: Flow<List<ChannelEntity>> = if (k == null) repo.observeFavoriteTitles(p.id, kinds) else repo.observeFavoriteRow(p.id, k)
        val favs: Flow<Pair<List<ChannelEntity>, Int>> = combine(favRow, myListCount(p, k)) { list, n -> list to n }
        val groups: Flow<List<Pair<String, String>>> = combine(kinds.map { kk -> repo.observeGroups(p.id, kk, hide) }) { arr ->
            val lists = arr.mapIndexed { i, gs ->
                var genres = 0
                val out = ArrayList<Pair<String, String>>()
                for (g in gs) {
                    if (g.name == com.fahadali.lumora.data.PlaylistRepository.STREMIO_LIBRARY_GROUP) continue
                    if (k == null && repo.isGenreGroup(g.name) && ++genres > HOME_GENRE_ROWS) continue
                    out += kinds[i] to g.name
                }
                out
            }
            val out = ArrayList<Pair<String, String>>()
            for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) lists.forEach { l -> l.getOrNull(i)?.let(out::add) }
            out
        }
        val liveGroups: Flow<List<String>> = if (k == null) repo.observeGroups(p.id, Kind.LIVE, hide).map { gs -> gs.map { it.name } } else flowOf(emptyList())
        val liveFavs: Flow<List<ChannelEntity>> = if (k == null) repo.observeFavoriteRow(p.id, Kind.LIVE) else flowOf(emptyList())
        val live = combine(liveGroups, liveFavs) { g, f -> g to f }
        val stremio = app.stremioFor(p.id)
        val failed: Flow<Set<String>> = refreshing.map { repo.failedCatalogs(p.id).toSet() }.distinctUntilChanged()
        val catalogInfo: Flow<CatalogInfo> = stremio.addons
            .map {
                CatalogInfo(
                    ranked = kinds.mapNotNull { kk -> stremio.rankedGroup(kk)?.let { kk to it } }.toMap(),
                    addonOf = kinds.flatMap { kk ->
                        stremio.discoverSources(if (kk == Kind.SERIES) Stremio.TYPE_SERIES else Stremio.TYPE_MOVIE)
                            .map { (kk to it.label) to it.addon.manifest.name }
                    }.toMap(),
                )
            }
            .distinctUntilChanged()
        val addonInfo = combine(catalogInfo, failed) { i, f -> i to f }
        val w = words
        return combine(continueWatching(p, k), favs, groups, live, addonInfo) { resume, (fav, favCount), gs, (liveNames, favLive), (info, _) ->
            val top = info.ranked
            val continueTitle = s(R.string.home_continue)
            val listTitle = s(R.string.r1_home_my_list)
            val favLiveTitle = s(R.string.home_fav_channels)
            val fixed = listOfNotNull(
                HomeRow(ROW_RESUME, continueTitle, RowStyle.WIDE, resume.map { HomeCard.Resume(it) }, heading = RowTitles.continueWatching(continueTitle, w)),
                HomeRow("fav", listTitle, RowStyle.POSTER, fav.toCards(), heading = RowTitles.myList(listTitle, favCount, w), seeAll = SeeAll.MyList(p.id, k)),
                HomeRow("favLive", favLiveTitle, RowStyle.LOGO, favLive.toCards(), heading = RowTitles.channels(favLiveTitle, w)),
            )
            val because = if (k == null) becauseRows(p, becauseSeeds(p, resume)) else emptyList()
            val mine = listOf(forYouRow(p, k))
            val channels = liveNames.map { name ->
                val title = "$name · ${s(R.string.tab_live)}"
                HomeRow(
                    key = "cat:${Kind.LIVE}:$name", title = title, style = RowStyle.LOGO,
                    cards = emptyList(),
                    seeAll = SeeAll.LiveTab,
                    loader = { repo.groupPreview(p.id, Kind.LIVE, name).toCards() },
                    loadKey = "${p.id}:${p.updatedAt}:${Kind.LIVE}:$name",
                    block = HomeRowPrefs.BLOCK_LIVE,
                    // Lumora: a catalog that couldn't refresh keeps its titles quietly (no error copy).
                    heading = RowTitles.plain(RowTitles.catalog(title, w)),
                )
            }
            // The page's ONE Top 10 (HomeRowLayout.top10Kind), moved up after your own rows.
            val chartKinds = gs.filter { (kk, name) -> top[kk] == name }.mapTo(HashSet()) { it.first }
            val chartKind = HomeRowLayout.top10Kind(k, chartKinds)
            val (charts, catalogs) = gs.partition { (kk, name) -> kk == chartKind && top[kk] == name }
            // For you right under what is being watched: the first thing that is about this profile.
            fixed.take(1) + mine + fixed.drop(1) + because + charts.map { (kk, name) -> topRow(p, kk, name) } + channels + catalogs.map { (kk, name) ->
                val kindLabel = s(if (kk == Kind.SERIES) R.string.tab_series else R.string.tab_movies)
                val title = if (k == null) "$name · $kindLabel" else name
                HomeRow(
                    key = "cat:$kk:$name", title = title, style = RowStyle.POSTER,
                    cards = emptyList(),
                    seeAll = SeeAll.Catalog(p.id, kk, name),
                    loader = { repo.groupPreview(p.id, kk, name, RowVariety.POOL).toCards() },
                    loadKey = "${p.id}:${p.updatedAt}:$kk:$name",
                    block = HomeRowPrefs.BLOCK_CATEGORIES,
                    heading = RowTitles.editorial(RowTitles.catalog(title, w, addon = info.addonOf[kk to name]), w),
                )
            }
        }
    }

    /**
     * P13: the page's Continue watching, from [p]'s OWN progress rows (per profile). Home: films and
     * series together (the newest 24). The Movies tab: films only; the Series tab: episodes and Up
     * next only, cut to [TAB_RESUME_MAX] AFTER the kind is picked.
     */
    fun continueWatching(p: PlaylistEntity, k: String?): Flow<List<WatchProgressEntity>> {
        if (k == null) return repo.observeContinueWatching(p.id)
        val series = k == Kind.SERIES
        return repo.observeContinueWatchingAll(p.id)
            .map { all -> forTab(all, series) }
            .distinctUntilChanged()
    }

    private data class CatalogInfo(val ranked: Map<String, String>, val addonOf: Map<Pair<String, String>, String>)

    /** A kind's Top 10 (P2): the first ten of the chart, in its order. Fewer than [TOP_MIN]: no row. */
    private fun topRow(p: PlaylistEntity, kk: String, name: String): HomeRow {
        val title = s(if (kk == Kind.SERIES) R.string.r2h_top10_series else R.string.r2h_top10_movies)
        return HomeRow(
            key = "cat:$kk:$name",
            title = title,
            style = RowStyle.RANKED,
            cards = emptyList(),
            loader = {
                val top = repo.groupPreview(p.id, kk, name).distinctBy { it.url }.take(TOP_COUNT)
                if (top.size < TOP_MIN) emptyList() else top.toCards()
            },
            loadKey = "${p.id}:${p.updatedAt}:$kk:$name:top10",
            kind = kk,
            heading = RowTitles.top10(title, words),
            seeAll = SeeAll.Catalog(p.id, kk, name),
        )
    }

    // ── For you (data/taste) ──

    /**
     * What this profile would like, from what it watched ([ForYouEngine]; an IPTV playlist's comes
     * off its own shelves, [PlaylistForYou]). Deferred: never behind the curtain. Too little watched
     * yet, or nothing to say: the row takes no space. A new one each day.
     */
    private fun forYouRow(p: PlaylistEntity, k: String?): HomeRow {
        val title = s(R.string.for_you)
        val today = java.time.LocalDate.now().toEpochDay()
        return HomeRow(
            key = ROW_FOR_YOU,
            title = title,
            style = RowStyle.POSTER,
            cards = emptyList(),
            loader = { forYouCards(p, k) },
            loadKey = "${p.id}:${p.updatedAt}:foryou:$today",
            deferred = true,
            heading = RowTitles.Heading(title, s(R.string.for_you_line)),
        )
    }

    private suspend fun forYouCards(p: PlaylistEntity, k: String?): List<HomeCard>? {
        if (!p.isStremio) {
            val list = com.fahadali.lumora.data.taste.PlaylistForYou.picks(app, p.id).filter { k == null || it.kind == k }
            return if (list.size < MIN_RELATED) emptyList() else list.toCards()
        }
        delay(RELATED_AFTER_MS)
        val r = com.fahadali.lumora.data.taste.ForYouEngine(app, p.id).picks(app.isMetered())
        if (r.failed) return null
        val list = r.picks.mapIndexed { i, pick -> pick.preview.toTransientRow(p.id, i) }.filter { k == null || it.kind == k }
        return if (list.size < MIN_RELATED) emptyList() else list.take(RowVariety.ROW).toCards()
    }

    /** "Not for me" on a card: gone from the row at once (the engine leaves it out from now on). */
    fun dropFromForYou(url: String) {
        val key = cache.loaded.keys.firstOrNull { ":foryou:" in it } ?: return
        cache.loaded[key] = cache.loaded[key].orEmpty().filterNot { it is HomeCard.Channel && it.ch.url == url }
    }

    // ── Because you watched (P1) ──

    private data class Seed(val type: String, val id: String, val name: String, val at: Long) {
        val key: String get() = Stremio.key(type, id)
    }

    /** The newest film and the newest show in Continue watching; with none of a kind there, the one finished last. */
    private suspend fun becauseSeeds(p: PlaylistEntity, resume: List<WatchProgressEntity>): List<Seed> {
        var movie: Seed? = null
        var show: Seed? = null
        for (e in resume) {
            if (movie != null && show != null) break
            val (type, id) = Stremio.parseKey(e.url) ?: continue
            if (type == Stremio.TYPE_MOVIE && movie == null) {
                movie = Titles.clean(e.title.orEmpty()).takeIf { it.isNotBlank() }?.let { Seed(type, id, it, e.updatedAt) }
            } else if (type == Stremio.TYPE_SERIES && show == null) {
                show = showSeed(e, id)
            }
        }
        if (movie == null || show == null) {
            val done = repo.lastFinished(p.id)
            if (movie == null) movie = done.movie?.let { seedOf(it, Stremio.TYPE_MOVIE) }
            if (show == null) show = done.series?.let { seedOf(it, Stremio.TYPE_SERIES) }
        }
        return listOfNotNull(movie, show).sortedByDescending { it.at }
    }

    private suspend fun showSeed(e: WatchProgressEntity, episodeId: String): Seed? {
        val row = e.detailsChannelId?.takeIf { it > 0 }?.let { repo.getChannel(it) }
        val rowId = row?.url?.let(Stremio::parseKey)?.takeIf { it.first == Stremio.TYPE_SERIES }?.second
        val id = rowId ?: showIdOf(episodeId)
        val name = Titles.clean(row?.name?.takeIf { rowId != null } ?: ResumeLabels.of(context, e).title)
        if (name.isBlank()) return null
        return Seed(Stremio.TYPE_SERIES, id, name, e.updatedAt)
    }

    private fun seedOf(f: com.fahadali.lumora.data.FinishedTitle, type: String): Seed? {
        val (t, id) = Stremio.parseKey(f.key) ?: return null
        if (t != type) return null
        val name = Titles.clean(f.title).takeIf { it.isNotBlank() } ?: return null
        return Seed(t, if (t == Stremio.TYPE_SERIES) showIdOf(id) else id, name, f.at)
    }

    private fun showIdOf(id: String): String =
        if (id.startsWith("tt")) id.substringBefore(':') else Stremio.splitForImdb(id)?.first ?: id

    /** The rows for [seeds]: deferred (never behind the curtain); a failure hides the row for the session. */
    private suspend fun becauseRows(p: PlaylistEntity, seeds: List<Seed>): List<HomeRow> = seeds.map { seed ->
        val title = s(R.string.r1_home_because, seed.name)
        HomeRow(
            key = "because:${if (seed.type == Stremio.TYPE_SERIES) "series" else "movie"}",
            title = title,
            style = RowStyle.POSTER,
            cards = emptyList(),
            loader = { relatedCards(p.id, seed) },
            loadKey = "${p.id}:${p.updatedAt}:because:${seed.key}",
            deferred = true,
            heading = moodBecause(p, seed) ?: RowTitles.because(title, words),
        )
    }.also { seedKeys = seeds.map { s -> s.key } }

    /**
     * The Because row's mood title (G.7, MoodTitles): "More tense thrillers like Sicario" when all
     * of it fits the header's one line. When it doesn't, the line keeps the phrase and the title it
     * is about goes under it, whole: "More gripping crime stories", "Because you watched How I Met
     * Your Mother" (2026-12-21: the cover screen read "More gripping crime stories like …", which
     * cut the only word that said why).
     */
    private suspend fun moodBecause(p: PlaylistEntity, seed: Seed): RowTitles.Heading? {
        val genres = seedGenres[seed.key] ?: run {
            val meta = quietlyOrNull("seed meta") { app.stremioFor(p.id).savedMeta(seed.type, seed.id) } ?: return null
            meta.preview.genres.also { seedGenres[seed.key] = it }
        }
        val d = context.resources.displayMetrics.density
        val inset = CineSizes.insetDp(pageDp)
        val maxPx = ((pageDp - 2 * inset - HEADER_CHEVRON_DP) * d).toInt()
        val series = seed.type == Stremio.TYPE_SERIES
        val whole = MoodTitles.becauseOrNull(context, seed.name, genres, series, null, null) ?: return null
        val w = words
        return if (maxPx <= 0 || headerPaint.measureText(whole) <= maxPx) RowTitles.because(whole, w)
        else RowTitles.Heading(s(R.string.lumora_because_short, MoodTitles.phrase(context, genres, series).orEmpty()), w.becauseYouWatched(seed.name))
    }

    /** Titles like [seed]: the row made in the last day first (on disk), else from the addons. Null: no addon answered. */
    private suspend fun relatedCards(playlistId: Long, seed: Seed): List<HomeCard>? {
        val engine = Related.engine(app, playlistId)
        val exclude = Related.defaultExclude(app, playlistId)
        fun wanted(m: com.fahadali.lumora.data.stremio.MetaPreview): Boolean =
            Stremio.key(m.type, m.id) !in exclude && m.imdbId.let { imdb -> imdb == null || Stremio.key(m.type, imdb) !in exclude }
        val saved = withContext(Dispatchers.IO) { engine.cached(seed.key) }?.filter { wanted(it) }
        val list = if (saved != null && saved.size >= MIN_RELATED) saved else {
            delay(RELATED_AFTER_MS)
            val meta = app.stremioFor(playlistId).meta(seed.type, seed.id, saved = true) ?: return null
            engine.forTitle(meta, exclude, RELATED_LIMIT, app.isMetered()) ?: return null
        }
        if (list.size < MIN_RELATED) return emptyList()
        return list.take(RELATED_LIMIT).mapIndexed { i, m -> m.toTransientRow(playlistId, i) }.toCards()
    }

    /** Movies / Series tab: that kind only (its own Continue watching first, P13), then its categories. */
    private fun kindRows(p: PlaylistEntity, k: String, hide: Boolean): Flow<List<HomeRow>> {
        val series = k == Kind.SERIES
        val w = words
        val fixed = combine(
            continueWatching(p, k),
            repo.observeRecentlyAdded(p.id, k, hide),
            repo.observeTopRated(p.id, k, hide),
            repo.observeFavoriteRow(p.id, k),
            myListCount(p, k),
        ) { resume, fresh, top, fav, favCount ->
            val continueTitle = s(R.string.home_continue)
            val newTitle = s(if (series) R.string.home_new_series else R.string.home_new_movies)
            val topTitle = s(R.string.home_top_rated)
            val listTitle = s(R.string.r1_home_my_list)
            listOf(
                HomeRow(ROW_RESUME, continueTitle, RowStyle.WIDE, resume.map { HomeCard.Resume(it) }, heading = RowTitles.continueWatching(continueTitle, w)),
                forYouRow(p, k),
                HomeRow("new", newTitle, RowStyle.POSTER, fresh.toCards(), heading = RowTitles.newTitles(newTitle, addedThisWeek(fresh), w),
                    seeAll = SeeAll.All(p.id, k, null, SORT_NEWEST, newTitle)),
                HomeRow("top", topTitle, RowStyle.POSTER, top.toCards(), heading = RowTitles.topRated(topTitle, p.name),
                    seeAll = SeeAll.All(p.id, k, null, SORT_TOP, topTitle)),
                HomeRow("fav", listTitle, RowStyle.POSTER, fav.toCards(), heading = RowTitles.myList(listTitle, favCount, w), seeAll = SeeAll.MyList(p.id, k)),
            )
        }
        val categories = repo.observeGroups(p.id, k, hide).map { groups ->
            groups.map { g ->
                HomeRow(
                    key = "cat:${g.name}", title = g.name, style = RowStyle.POSTER, cards = emptyList(),
                    seeAll = SeeAll.All(p.id, k, g.name),
                    loader = { repo.groupPreview(p.id, k, g.name, RowVariety.POOL).toCards() },
                    loadKey = "${p.id}:${p.updatedAt}:${g.name}",
                    block = HomeRowPrefs.BLOCK_CATEGORIES,
                    heading = RowTitles.plain(RowTitles.catalog(g.name, w)),
                )
            }
        }
        return combine(fixed, categories) { a, b -> a + b }
    }

    // ── The mood row (G.3) ──

    /**
     * The mood row for [p] and [mood]: POSTER tiles from MoodEngine over the profile's own catalogs,
     * deferred (never behind the curtain); a failure shows its error with Try again (never cached).
     */
    fun moodRow(p: PlaylistEntity, mood: Mood, title: String, subtitle: String): HomeRow {
        val profile = p.id
        return HomeRow(
            key = ROW_MOOD,
            title = title,
            style = RowStyle.POSTER,
            cards = emptyList(),
            loader = { moodCards(profile, mood) },
            loadKey = "${p.id}:${p.updatedAt}:mood:${mood.key}",
            deferred = true,
            heading = RowTitles.Heading(title, subtitle),
        )
    }

    private suspend fun moodCards(profileId: Long, mood: Mood): List<HomeCard>? {
        val r = MoodEngine(app, profileId).titles(mood, null, app.isMetered(), seedKeys)
        if (r.failed) return null
        return r.items.mapIndexed { i, m -> m.toTransientRow(profileId, i) }.toCards()
    }

    // ── Lazy rows ──

    /**
     * [row] came on screen: its cards are loaded when it has none yet (not cached, not failed for the
     * session, not already on their way). [done] hears the answer (null: failed) on the main thread.
     */
    fun ensureLoaded(row: HomeRow, scope: kotlinx.coroutines.CoroutineScope, done: (HomeRow, List<HomeCard>?) -> Unit) {
        val lazy = row.loader ?: return
        if (row.cards.isNotEmpty()) return
        val key = row.cacheKey
        if (cache[key] != null) {
            // Loaded behind a curtain that lifted before every row was in: settled now.
            if (varies(row) && key !in varied) settle()
            return
        }
        if (cache.isLoading(key)) return
        if (row.deferred && cache.failed[key] == true) return
        if (row.key == ROW_MOOD && cache.moodFailed[key] == true) return
        scope.launch {
            val cards = cache.load(key, lazy)
            if (cards == null) {
                if (row.key == ROW_MOOD) cache.moodFailed[key] = true
                else if (row.deferred) cache.failed[key] = true
            }
            if (cards != null && varies(row)) settle()
            done(row, if (cards == null) null else shownCards(row) ?: cards)
        }
    }

    /** The cards a lazy row shows now: its cache, else what it showed last (a refresh), else none yet. */
    fun shownCards(row: HomeRow): List<HomeCard>? {
        if (row.loader == null || row.cards.isNotEmpty()) return row.cards
        val cached = varied[row.cacheKey] ?: cache[row.cacheKey]?.let { if (varies(row)) it.take(RowVariety.ROW) else it }
        if (cached != null) {
            cache.lastShown[row.stateKey] = cached
            return cached
        }
        return cache.lastShown[row.stateKey]
    }

    /** A lazy row that turned out empty (or a deferred one that failed) takes no space. */
    fun collapsed(row: HomeRow): Boolean {
        if (row.loader == null || row.cards.isNotEmpty()) return row.cards.isEmpty() && row.loader == null
        val key = row.cacheKey
        return cache[key]?.isEmpty() == true || (row.deferred && cache.failed[key] == true)
    }

    /** The mood row failed: its error in its tiles' place. */
    fun moodFailed(row: HomeRow): Boolean = row.key == ROW_MOOD && cache[row.cacheKey] == null && cache.moodFailed[row.cacheKey] == true

    /** How often a failed mood row was asked again by itself, by its key. */
    private val moodAsks = HashMap<String, Int>()

    /** How long to wait before a failed mood row asks again by itself; null: enough, Try again is there. */
    fun moodWait(key: String): Long? = MOOD_WAITS.getOrNull(moodAsks[key] ?: 0)?.also { moodAsks[key] = (moodAsks[key] ?: 0) + 1 }

    /** Try again on the mood row (or a pull): asked again. */
    fun retry(key: String) {
        cache.moodFailed.remove(key)
    }

    /** A pull: the deferred rows that failed (offline) are asked again. */
    fun retryFailed(): Boolean {
        if (cache.failed.isEmpty() && cache.moodFailed.isEmpty()) return false
        cache.failed.clear()
        cache.moodFailed.clear()
        return true
    }

    /**
     * Behind the loading curtain: fills every non-deferred lazy row of [rows] (8 at a time), then the
     * hero's logos into memory (at most [HERO_LOGO_WAIT_MS]) and the rows' first posters to the disk
     * cache in the background (speculative: never awaited). Backdrops are never warmed in bulk.
     */
    suspend fun prepare(rows: List<HomeRow>, heroLogos: List<String>, spoilerSafe: Boolean) {
        val shown = rows.filter { !it.deferred }
        val todo = shown.filter { it.loader != null && it.cards.isEmpty() && cache[it.cacheKey] == null }
        val gate = Semaphore(PREPARE_PARALLEL)
        coroutineScope {
            todo.map { row -> async { gate.withPermit { if (cache[row.cacheKey] == null) cache.load(row.cacheKey, row.loader!!) } } }
                .forEach { it.await() }
        }
        settle()
        val urls = shown.filter { it.key !in copies.value }.flatMap { r -> shownCards(r).orEmpty().take(POSTER_PREFETCH) }
            .mapNotNull { c ->
                when (c) {
                    is HomeCard.Channel -> c.ch.logo
                    // An episode's still; never an Up next showing its show's backdrop (Hide spoilers).
                    is HomeCard.Resume -> c.p.poster.takeIf { ResumeLabels.episode(c.p) != null && !(spoilerSafe && c.p.durationMs <= 0L) }
                }
            }
            .filter { it.isNotBlank() }.distinct().take(POSTER_PREFETCH_MAX)
        withTimeoutOrNull(HERO_LOGO_WAIT_MS) { ArtPrefetch.awaitLogos(context, heroLogos) }
        urls.forEach { ArtPrefetch.poster(context, it) }
    }

    /** The Top 10 rows' ranks on the page (P2): a title's first place, by url. */
    fun ranks(rows: List<HomeRow>): Map<String, Rank> {
        val map = HashMap<String, Rank>()
        for (row in rows) {
            if (row.style != RowStyle.RANKED) continue
            val k = row.kind ?: continue
            val cards = cache[row.cacheKey] ?: continue
            cards.forEachIndexed { i, c -> if (c is HomeCard.Channel) map.putIfAbsent(c.ch.url, Rank(k, i + 1)) }
        }
        return map
    }

    /** A title's place in a Top 10 row: "#3 in Movies". */
    data class Rank(val kind: String, val place: Int)

    /** What the episode feed calls new (P3): episodes (Continue watching) and shows (their posters). */
    data class NewEpisodes(val episodes: Set<String> = emptySet(), val shows: Set<String> = emptySet())

    /** P3: [profileId]'s new episodes, asked once its rows are up and a beat after the hero's art. */
    fun newEpisodes(profileId: Long): Flow<NewEpisodes> {
        val feed = EpisodeFeeds.of(app, profileId)
        return channelFlow {
            launch {
                while (rowsFor != profileId) delay(100)
                delay(FEED_AFTER_MS)
                quietlyOrNull("episode feed refresh") { feed.refresh() }
            }
            feed.state.collect { s ->
                val byShow = s?.takeIf { it.available }?.newByShow.orEmpty()
                send(
                    NewEpisodes(
                        episodes = byShow.values.flatten().mapTo(HashSet()) { it.episodeKey },
                        shows = byShow.filterValues { it.isNotEmpty() }.keys.toHashSet(),
                    )
                )
            }
        }.distinctUntilChanged()
    }

    /** A card's watched tick, from its OWN playlist's ticks (per profile). */
    fun ticked(ch: ChannelEntity): Boolean = ticked(ch) { pid -> { url -> app.watchedFor(pid).isWatched(url) } }

    private suspend fun <T> quietlyOrNull(what: String, block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("HomeRowsModel", "$what failed", e)
        null
    }

    companion object {
        /** Continue watching's row key (also in the user's row order and hidden set). */
        const val ROW_RESUME = "resume"
        /** What this profile would like (data/taste). */
        const val ROW_FOR_YOU = "forYou"
        /** The mood row (F.8 item 7): not in Edit rows, placed by the remote's order. */
        /** A failed mood row asks again by itself after these (the connection was only just back). */
        val MOOD_WAITS = listOf(4_000L, 15_000L, 60_000L)

        const val ROW_MOOD = "lumora_mood"
        /** A tab's Continue watching (P13): at most this many, as Home's. */
        const val TAB_RESUME_MAX = 24
        /** The "New movies / series" rows: no NEW pill on their own cards. */
        val NEW_ROWS = setOf("newM", "newS", "new")
        private val CATALOG_LIKE_ROWS = setOf("newM", "newS", "topM", "topS", "new", "top")
        const val NEW_WINDOW_MS = 7 * 24 * 60 * 60 * 1000L

        private const val TOP_COUNT = 10
        private const val TOP_MIN = 5
        private const val MIN_RELATED = 4
        private const val RELATED_LIMIT = 20
        private const val RELATED_AFTER_MS = 800L
        private const val MORE_FROM_ASK = 24
        private const val MORE_FROM_SHOWN = 12
        private const val SEED_SCAN = 3
        private const val HOME_GENRE_ROWS = 3
        private const val PREPARE_PARALLEL = 8
        private const val POSTER_PREFETCH = 8
        private const val POSTER_PREFETCH_MAX = 60
        private const val HERO_LOGO_WAIT_MS = 2_000L
        private const val FEED_AFTER_MS = 1_500L
        /** The row header's title size and the chevron's room beside it. */
        private const val HEADER_TITLE_SP = 20f
        private const val HEADER_CHEVRON_DP = 48

        /**
         * The hero leads with "Continue watching: X" (its Now card, [heroResumeUrl]; null: no such
         * card): Continue watching's row drops X, so the page never shows the same resume point twice
         * (the cover screen's Stremio Home without the remote, W3-POLISH-A). The other entries keep
         * their order; a row left empty goes. Nothing about progress changes: only what is shown.
         */
        fun withoutHeroResume(rows: List<HomeRow>, heroResumeUrl: String?): List<HomeRow> {
            if (heroResumeUrl == null) return rows
            val at = rows.indexOfFirst { it.key == ROW_RESUME }
            if (at < 0) return rows
            val cw = rows[at]
            val kept = cw.cards.filterNot { it is HomeCard.Resume && it.p.url == heroResumeUrl }
            if (kept.size == cw.cards.size) return rows
            val out = rows.toMutableList()
            if (kept.isEmpty()) out.removeAt(at) else out[at] = cw.copy(cards = kept)
            return out
        }

        /** A tab's Continue watching from every entry: its kind only, then the first [TAB_RESUME_MAX]. */
        fun forTab(all: List<WatchProgressEntity>, series: Boolean): List<WatchProgressEntity> =
            all.filter { ResumeLabels.isSeries(it) == series }.take(TAB_RESUME_MAX)

        /** Every title of a New row came in during the last 7 days. */
        fun addedThisWeek(list: List<ChannelEntity>, now: Long = System.currentTimeMillis()): Boolean {
            if (list.isEmpty()) return false
            val since = now - NEW_WINDOW_MS
            return list.all { (it.addedAt ?: 0L) > since }
        }

        /** A card's tick, read from [ticksOf] its OWN playlist (never the profile on show). Live channels have none. */
        fun ticked(ch: ChannelEntity, ticksOf: (playlistId: Long) -> (url: String) -> Boolean): Boolean =
            ch.kind != Kind.LIVE && ticksOf(ch.playlistId)(ch.url)

        /**
         * The playlist a Continue-watching entry belongs to: its own (resume points are per profile),
         * else the one on show (0: not known, older rows).
         */
        fun ownerOf(e: WatchProgressEntity, activeId: Long): Long = e.playlistId.takeIf { it > 0 } ?: activeId

        /** A row's titles as cards, keyed by url; the same url again in the row gets its own key (P7). */
        fun List<ChannelEntity>.toCards(): List<HomeCard> {
            val seen = HashMap<String, Int>()
            return map { ch ->
                val k = "${ch.playlistId}|${ch.url}"
                val n = seen[k] ?: 0
                seen[k] = n + 1
                HomeCard.Channel(ch, n)
            }
        }
    }
}
