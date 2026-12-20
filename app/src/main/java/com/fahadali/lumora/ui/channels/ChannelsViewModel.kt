package com.fahadali.lumora.ui.channels

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.map
import androidx.core.content.edit
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.GridFilter
import com.fahadali.lumora.data.SORT_AZ
import com.fahadali.lumora.data.SORT_DEFAULT
import com.fahadali.lumora.data.SORT_NEWEST
import com.fahadali.lumora.data.SORT_TOP
import com.fahadali.lumora.data.SORT_YEAR
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.db.Kind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * A channel / poster list's choices: the category, the sort, the search (open, and what's typed),
 * and for poster grids the filter row (Genre, Decade, Unwatched; R3-07). In the saved state, so
 * folding (which recreates the screen) keeps them; they were lost and the list came back
 * unfiltered, unsorted, without the search. The pages are cached here too, so the list doesn't
 * load again from the start.
 *
 * The screen's intent extras are the starting values (the default factory puts them in the handle).
 * A grid opened without a sort of its own starts with the one last picked for its profile and kind
 * ([GridSort], P32), and remembers a new pick; Home's "New" and "Top rated" See all keep theirs.
 * Hide watched is remembered like the sort (per profile and kind, [GridFilters.unwatchedKey]); the
 * genre and decade per profile, kind and category ([GridFilters.filterKey]).
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class ChannelsViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val lumora = app as LumoraApp
    private val repo = lumora.repository
    private val prefs get() = lumora.settings.prefs

    val playlistId: Long = handle[EXTRA_PLAYLIST_ID] ?: -1L
    val kind: String = handle[EXTRA_KIND] ?: Kind.LIVE
    val favoritesOnly: Boolean = handle[EXTRA_FAVORITES] ?: false

    /**
     * The kinds shown: [kind] alone, or films and series together (the mixed My List grid, from
     * the [EXTRA_KINDS] extra). [kind] stays the page's main kind (live lists, the empty state's
     * Browse button); it never means "mixed".
     */
    val kinds: List<String> = (handle.get<Any>(EXTRA_KINDS) as? List<*>)
        ?.filterIsInstance<String>()?.distinct()?.takeIf { it.isNotEmpty() }
        ?: listOf(kind)

    /**
     * My List (P8): favourite films / series, newest addition first, one card per title (a title
     * in two catalogs has two rows). Live favourites keep their own order: zapping and the guide
     * follow it, so they stay on [com.fahadali.lumora.data.PlaylistRepository.pageChannels].
     */
    val myList: Boolean = favoritesOnly && Kind.LIVE !in kinds

    /** A poster grid (films / series), not a live channel list. */
    val posterGrid: Boolean = Kind.LIVE !in kinds

    /**
     * "Hide watched" applies: any grid with films in it (films only; a show is never "watched"):
     * My List (R1-15) and every film category / All movies (R2-11).
     */
    val canHideWatched: Boolean = Kind.MOVIE in kinds

    /**
     * Genre and Decade apply (P32 step B): a poster grid other than My List (its pages come from
     * the favourites, which take no filter).
     */
    val canFilter: Boolean = posterGrid && !myList

    /** Where this grid's sort is remembered (null: live lists, which keep the provider's order). */
    private val sortKey: String? = if (Kind.LIVE in kinds) null else GridSort.prefKey(playlistId, kinds, myList)

    /** Where Hide watched is remembered: next to the sort, per profile and kind (R2-11's leftover). */
    private val unwatchedKey: String? = if (canHideWatched) GridFilters.unwatchedKey(playlistId, kinds, myList) else null

    /**
     * Opened with a sort of its own (Home's "New" / "Top rated" See all): that order is the page's
     * point, so the remembered one is neither applied nor overwritten. Decided once, on the first
     * creation (kept in the handle: after a fold the handle's sort is already the user's).
     */
    val explicitSort: Boolean = handle.get<Boolean>(KEY_SORT_EXPLICIT) ?: run {
        val explicit = (handle.get<Int>(EXTRA_SORT) ?: SORT_DEFAULT) != SORT_DEFAULT
        handle[KEY_SORT_EXPLICIT] = explicit
        if (!explicit && sortKey != null) {
            val saved = GridSort.valid(lumora.settings.prefs.getInt(sortKey, SORT_DEFAULT))
            if (saved != null && saved != SORT_DEFAULT) handle[EXTRA_SORT] = saved
        }
        explicit
    }

    /**
     * Where this grid's genre and decade are remembered (null: no filters here). Per profile, kind
     * and category; a page opened with its own sort ("New" See all) keeps its own, so a filter
     * picked in All movies doesn't narrow it. Worked out on the first creation and kept in the
     * handle (the sort it may name can change afterwards).
     */
    private val filterKey: String? = if (!canFilter) null else handle.get<String>(KEY_FILTER_PREF) ?: GridFilters.filterKey(
        playlistId, kind, handle.get<String>(EXTRA_GROUP),
        explicitSort = (handle.get<Int>(EXTRA_SORT) ?: SORT_DEFAULT).takeIf { explicitSort },
    ).also { handle[KEY_FILTER_PREF] = it }

    init {
        // The remembered choices, once (after a fold the handle already holds the user's).
        if (handle.get<Boolean>(KEY_PREFS_READ) != true) {
            handle[KEY_PREFS_READ] = true
            unwatchedKey?.let { handle[KEY_HIDE_WATCHED] = prefs.getBoolean(it, false) }
            filterKey?.let { k ->
                handle[KEY_GENRE] = prefs.getString(k + GridFilters.GENRE_SUFFIX, null)?.takeIf { it.isNotBlank() }
                handle[KEY_DECADE] = GridFilters.validDecade(prefs.getInt(k + GridFilters.DECADE_SUFFIX, 0))
            }
        }
    }

    val group: StateFlow<String?> = handle.getStateFlow(EXTRA_GROUP, handle.get<String>(EXTRA_GROUP))
    val sortBy: StateFlow<Int> = handle.getStateFlow(EXTRA_SORT, handle[EXTRA_SORT] ?: 0)
    val query: StateFlow<String> = handle.getStateFlow(KEY_QUERY, "")
    val searching: StateFlow<Boolean> = handle.getStateFlow(KEY_SEARCHING, false)
    /** Watched films left out (remembered per profile and kind, kept across a fold). */
    val hideWatched: StateFlow<Boolean> = handle.getStateFlow(KEY_HIDE_WATCHED, false)
    /** The Genre filter, in the addon's spelling (null: any). */
    val genre: StateFlow<String?> = handle.getStateFlow(KEY_GENRE, handle.get<String>(KEY_GENRE))
    /** The Decade filter (1990 = the 1990s; null: any). */
    val decade: StateFlow<Int?> = handle.getStateFlow(KEY_DECADE, handle.get<Int>(KEY_DECADE))

    fun setGroup(g: String?) { handle[EXTRA_GROUP] = g }
    fun setSort(s: Int) {
        handle[EXTRA_SORT] = s
        val key = sortKey ?: return
        if (explicitSort) return
        // The default is stored as nothing: a grid never picked again starts in its own order.
        lumora.settings.prefs.edit { if (s == SORT_DEFAULT) remove(key) else putInt(key, s) }
    }
    fun setQuery(q: String) { handle[KEY_QUERY] = q }
    fun setSearching(on: Boolean) { handle[KEY_SEARCHING] = on }
    fun setHideWatched(on: Boolean) {
        handle[KEY_HIDE_WATCHED] = on
        val key = unwatchedKey ?: return
        prefs.edit { if (on) putBoolean(key, true) else remove(key) }
    }

    fun setGenre(g: String?) {
        val v = g?.takeIf { it.isNotBlank() }
        handle[KEY_GENRE] = v
        val key = filterKey ?: return
        prefs.edit { if (v == null) remove(key + GridFilters.GENRE_SUFFIX) else putString(key + GridFilters.GENRE_SUFFIX, v) }
    }

    fun setDecade(d: Int?) {
        val v = GridFilters.validDecade(d ?: 0)
        handle[KEY_DECADE] = v
        val key = filterKey ?: return
        prefs.edit { if (v == null) remove(key + GridFilters.DECADE_SUFFIX) else putInt(key + GridFilters.DECADE_SUFFIX, v) }
    }

    /** Clear filters (the empty state's button): the genre and decade, and Unwatched with [unwatched]. */
    fun clearFilters(unwatched: Boolean) {
        setGenre(null)
        setDecade(null)
        if (unwatched) setHideWatched(false)
    }

    // ── The filter row's options (P32 step B) ──

    private val _genres = MutableStateFlow<List<Pair<String, Int>>?>(null)
    private val _decades = MutableStateFlow<List<Pair<Int, Int>>?>(null)

    /** The grid's genres, most titles first, with their counts (null: not read yet). */
    val genres: StateFlow<List<Pair<String, Int>>?> = _genres.asStateFlow()

    /** The grid's decades, newest first, with their counts (null: not read yet). */
    val decades: StateFlow<List<Pair<Int, Int>>?> = _decades.asStateFlow()

    /**
     * The last visit to this grid found options (this run of the app; true when not known): the
     * row keeps its room while they are read, so nothing moves when they arrive.
     */
    val expectFilters: Boolean = filterKey?.let { rowMemo[it] } ?: true

    private fun loadOptions() = viewModelScope.launch {
        val g = group.value
        try {
            coroutineScope {
                val genres = async { repo.gridGenres(playlistId, kind, g, favoritesOnly) }
                val decades = async { repo.gridDecades(playlistId, kind, g, favoritesOnly) }
                val gs = genres.await()
                val ds = decades.await()
                _genres.value = gs
                _decades.value = ds
                filterKey?.let { rowMemo[it] = gs.isNotEmpty() || ds.isNotEmpty() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not remembered: only this visit goes without the two chips.
            android.util.Log.w(TAG, "grid filters not read", e)
            _genres.value = emptyList()
            _decades.value = emptyList()
        }
    }

    init {
        if (canFilter) loadOptions()
    }

    // ── The pages ──

    /** The profile is a Stremio one (null: not read yet). */
    @Volatile private var stremio: Boolean? = null

    suspend fun isStremio(): Boolean = stremio ?: (repo.getPlaylist(playlistId)?.isStremio == true).also { stremio = it }

    /**
     * One ask: what is typed, the sort, the category and the filters. Every tile carries the ask its
     * pages answer, so the screen can tell an older answer still on screen (a filter was just
     * picked, its pages are on their way) from the new one.
     */
    data class Ask(val query: String, val sort: Int, val group: String?, val genre: String?, val decade: Int?)

    /**
     * One tile of the page: its [row], the [ask] its pages answer, its list [key] and, in an IPTV
     * "All" list, how many [versions] of the title it stands for (P33; 1: just itself).
     *
     * The key is the url (a refresh re-inserts rows with new ids, so an id is no key); a url listed
     * twice in one answer (a title in two catalogs of All movies, a stream in two groups of All
     * channels) gets "#2" on its second tile: a lazy list's keys must be unique.
     */
    class Tile(val ask: Ask, val row: ChannelRow, val key: String, val versions: Int)

    private val _asked = MutableStateFlow<Ask?>(null)

    /** The ask the newest pages answer (set when they are asked for, before they arrive). */
    val asked: StateFlow<Ask?> = _asked.asStateFlow()

    /** The pages as the database gives them (cached: a fold or a filter change doesn't reload them). */
    private val stored = combine(
        // Typing waits a moment; the empty query (the page opening, the search closed) doesn't.
        query.debounce { if (it.isEmpty()) 0L else SEARCH_DEBOUNCE_MS }.distinctUntilChanged(),
        sortBy, group, genre, decade,
    ) { q, s, g, ge, de ->
        Ask(q, s, g, ge, de)
    }
        .distinctUntilChanged()
        .flatMapLatest { a ->
            _asked.value = a
            tilesFor(a)
        }
        .cachedIn(viewModelScope)

    /**
     * One ask's pages: My List from the favourites; a search and live lists from the channel lists
     * (a search looks through the whole category: the filter row is put away while it is open);
     * else the grid with its filters, one tile per title in an IPTV "All" list ([GridFilters.grouped]).
     */
    private suspend fun tilesFor(a: Ask): Flow<PagingData<Tile>> = when {
        myList -> repo.pageFavorites(playlistId, kinds, a.query, a.sort).map { keyed(a, it, { r -> r }, { 1 }) }
        !posterGrid || a.query.isNotEmpty() ->
            repo.pageChannels(playlistId, kind, a.group, favoritesOnly, a.query, a.sort).map { keyed(a, it, { r -> r }, { 1 }) }
        else -> {
            val grouped = GridFilters.grouped(kind, a.group, favoritesOnly, isStremio())
            val filter = GridFilter(genre = a.genre, decade = a.decade, grouped = grouped)
            repo.pageGrid(playlistId, kind, a.group, favoritesOnly, a.sort, filter)
                .map { data -> keyed(a, data, { gr -> gr.row }, { gr -> gr.versions }) }
        }
    }

    /** [data]'s rows as tiles of [a], keyed by url ([Tile.key]: one list of pages, one count of each url). */
    private fun <T : Any> keyed(a: Ask, data: PagingData<T>, row: (T) -> ChannelRow, versions: (T) -> Int): PagingData<Tile> {
        val seen = HashMap<String, Int>()
        return data.map { t ->
            val r = row(t)
            val url = r.channel.url
            val n = synchronized(seen) { ((seen[url] ?: 0) + 1).also { seen[url] = it } }
            Tile(a, r, if (n == 1) url else "$url#$n", versions(t).coerceAtLeast(1))
        }
    }

    /**
     * How many watched films the filter left out of the pages on screen so far (null: not
     * filtering). Every list of pages gets its own count; an empty grid with some left out means
     * "everything here is watched", not "empty".
     */
    @Volatile private var hiddenCounter: AtomicInteger? = null
    val hiddenCount: Int get() = hiddenCounter?.get() ?: 0

    /**
     * What the page shows: [stored], minus watched films while [hideWatched] is on. Done in memory
     * (the ticks aren't in the database), filtered again whenever the profile's ticks change: a
     * film ticked from its long-press leaves the grid at once. Short pages are fine: Paging loads
     * on until the screen is full or the list ends. Cached again after the filter, so a recreated
     * page is handed the pages at once (LazyPagingItems presents a cached flow's last pages on its
     * first frame) and keeps its scroll position.
     */
    val pages: Flow<PagingData<Tile>> =
        if (!canHideWatched) stored
        else combine(
            stored,
            hideWatched.flatMapLatest<Boolean, Set<String>?> { hide -> if (hide) lumora.watchedFor(playlistId).keys else flowOf(null) }
                .distinctUntilChanged(),
        ) { data, watched ->
            if (watched == null) {
                hiddenCounter = null
                data
            } else {
                val hidden = AtomicInteger()
                hiddenCounter = hidden
                data.filter { t ->
                    val keep = t.row.channel.kind != Kind.MOVIE || t.row.channel.url !in watched
                    if (!keep) hidden.incrementAndGet()
                    keep
                }
            }
        }.cachedIn(viewModelScope)

    companion object {
        private const val TAG = "Lumora-Channels"
        private const val SEARCH_DEBOUNCE_MS = 200L
        // The same keys as ChannelsActivity's extras: they start out as the handle's values.
        const val EXTRA_PLAYLIST_ID = "playlist_id"
        const val EXTRA_KIND = "kind"
        const val EXTRA_KINDS = "kinds"
        const val EXTRA_GROUP = "group"
        const val EXTRA_FAVORITES = "favorites"
        const val EXTRA_SORT = "sort"
        private const val KEY_QUERY = "query"
        private const val KEY_SEARCHING = "searching"
        private const val KEY_HIDE_WATCHED = "hide_watched"
        private const val KEY_SORT_EXPLICIT = "sort_explicit"
        private const val KEY_GENRE = "filter_genre"
        private const val KEY_DECADE = "filter_decade"
        private const val KEY_FILTER_PREF = "filter_pref"
        private const val KEY_PREFS_READ = "prefs_read"

        /** Whether a grid had filter options the last time it was opened ([filterKey] to it; this run only). */
        private val rowMemo = ConcurrentHashMap<String, Boolean>()
    }
}

/**
 * A poster grid's sort choices and where the last one is remembered (P32 step A). Pure.
 *
 * - My List: date added (newest first), newest release, A-Z, rating (IMDb's on a Stremio profile).
 * - Stremio grids: the catalog's own order, newest release, top rated, A-Z. No "Recently added":
 *   Stremio rows have no date added (it silently fell back to the catalog order).
 * - IPTV grids: the provider's order, recently added, newest release, top rated, A-Z.
 *
 * "Newest release" ([SORT_YEAR], R3-07 / R1-15) orders by the titles' facts (their year), titles
 * without one last. My List's "Last watched" (R1-15) is not offered: a show's resume points are
 * kept per episode, so it needs a history join the pages don't have.
 */
internal object GridSort {

    enum class Label { DATE_ADDED, CATALOG_ORDER, PROVIDER_ORDER, RECENTLY_ADDED, NEWEST_RELEASE, TOP_RATED, IMDB_RATING, RATING, AZ }

    data class Option(val sort: Int, val label: Label)

    fun options(myList: Boolean, stremio: Boolean): List<Option> = when {
        myList -> listOf(
            Option(SORT_DEFAULT, Label.DATE_ADDED),
            Option(SORT_YEAR, Label.NEWEST_RELEASE),
            Option(SORT_AZ, Label.AZ),
            Option(SORT_TOP, if (stremio) Label.IMDB_RATING else Label.RATING),
        )
        stremio -> listOf(
            Option(SORT_DEFAULT, Label.CATALOG_ORDER),
            Option(SORT_YEAR, Label.NEWEST_RELEASE),
            Option(SORT_TOP, Label.TOP_RATED),
            Option(SORT_AZ, Label.AZ),
        )
        else -> listOf(
            Option(SORT_DEFAULT, Label.PROVIDER_ORDER),
            Option(SORT_NEWEST, Label.RECENTLY_ADDED),
            Option(SORT_YEAR, Label.NEWEST_RELEASE),
            Option(SORT_TOP, Label.TOP_RATED),
            Option(SORT_AZ, Label.AZ),
        )
    }

    /**
     * The option [sort] is shown (checked) as: itself when offered, else the default it falls back
     * to (a Stremio grid opened "recently added" lists the catalog's order; My List's SORT_NEWEST
     * is its date added).
     */
    fun shownAs(sort: Int, options: List<Option>): Int =
        if (options.any { it.sort == sort }) sort else SORT_DEFAULT

    /** [sort] if it is one of the five sorts (a remembered value from an older build may not be). */
    fun valid(sort: Int): Int? =
        sort.takeIf { it == SORT_DEFAULT || it == SORT_NEWEST || it == SORT_TOP || it == SORT_AZ || it == SORT_YEAR }

    /**
     * "grid_sort_<pid>_<kind>" (every category and All movies of a profile share one), and for My
     * List "grid_sort_<pid>_mylist_<kinds>" (its sorts mean other things).
     */
    fun prefKey(playlistId: Long, kinds: List<String>, myList: Boolean): String =
        if (myList) "grid_sort_${playlistId}_mylist_" + kinds.distinct().sorted().joinToString("_")
        else "grid_sort_${playlistId}_" + (kinds.firstOrNull() ?: Kind.MOVIE)
}

/**
 * A poster grid's filter row (P32 step B, R3-07): Genre and Decade (the kit's filter chips with a
 * drop-down) and Unwatched (R2-11's Hide watched, a toggle chip of the row), what they remember, the empty state's
 * words, the IPTV "All" lists' grouping (P33) and the tiles' progress. Pure.
 */
internal object GridFilters {

    /** More choices than this open the kit's ChoiceSheet instead of a dropdown menu at the chip (D-05's rule). */
    const val LONG_LIST = 8

    /** The decades a remembered value may name (anything else is an older build's or a typo's). */
    private const val FIRST_DECADE = 1870
    private const val LAST_DECADE = 2100

    /** Under [filterKey]: the genre (a string) and the decade (an int). */
    const val GENRE_SUFFIX = ".genre"
    const val DECADE_SUFFIX = ".decade"

    /** A bar for a title only just started still shows (a sliver reads as nothing). */
    const val MIN_PROGRESS = 0.03f

    /**
     * What the row shows: each chip, and [reserved]: its room is kept with nothing in it yet (the
     * options are being read; they fade in together, so no chip moves when they arrive).
     */
    data class Row(val genre: Boolean, val decade: Boolean, val unwatched: Boolean, val reserved: Boolean) {
        /** Whether the row takes room at all. */
        val visible: Boolean get() = genre || decade || unwatched || reserved

        companion object {
            val NONE = Row(genre = false, decade = false, unwatched = false, reserved = false)
        }
    }

    /**
     * The row of a grid. [canFilter]: Genre and Decade can apply (a poster grid that isn't My
     * List); [canHideWatched]: it has films. [genres] / [decades]: how many options there are
     * (null: not read yet). [genre] / [decade]: what is picked (a pick keeps its chip, so it can
     * be cleared, even when no title has it any more). [expected]: the last visit found options
     * (the row keeps its room while they are read). [searching]: the toolbar search is open (it
     * looks through the whole category: no row). A grid with no facts yet has Unwatched only, and a
     * series grid with none no row at all.
     */
    fun row(
        canFilter: Boolean,
        canHideWatched: Boolean,
        genres: Int?,
        decades: Int?,
        genre: String?,
        decade: Int?,
        expected: Boolean,
        searching: Boolean,
    ): Row {
        if (searching) return Row.NONE
        if (!canFilter) return Row(genre = false, decade = false, unwatched = canHideWatched, reserved = false)
        if (genres == null || decades == null) {
            val hold = canHideWatched || expected || genre != null || decade != null
            return Row(genre = false, decade = false, unwatched = false, reserved = hold)
        }
        return Row(
            genre = genres > 0 || genre != null,
            decade = decades > 0 || decade != null,
            unwatched = canHideWatched,
            reserved = false,
        )
    }

    /** [count] choices open the kit's ChoiceSheet rather than a dropdown menu at the chip. */
    fun longList(count: Int): Boolean = count > LONG_LIST

    /**
     * The Genre options with [selected] among them: as given (most titles first) when one of them
     * is it (any case), else [selected] first with no titles (a remembered pick none has now).
     */
    fun genreOptions(options: List<Pair<String, Int>>, selected: String?): List<Pair<String, Int>> {
        if (selected == null || options.any { it.first.equals(selected, ignoreCase = true) }) return options
        return listOf(selected to 0) + options
    }

    /** [selected] as the options spell it (a remembered "sci-fi" is the list's "Sci-Fi"). */
    fun genreKey(options: List<Pair<String, Int>>, selected: String?): String? =
        selected?.let { s -> options.firstOrNull { it.first.equals(s, ignoreCase = true) }?.first ?: s }

    /** The Decade options with [selected] among them, newest first. */
    fun decadeOptions(options: List<Pair<Int, Int>>, selected: Int?): List<Pair<Int, Int>> {
        if (selected == null || options.any { it.first == selected }) return options
        return (options + (selected to 0)).sortedByDescending { it.first }
    }

    /** A remembered decade if it is one (1990, not 1994 or 0); null otherwise. */
    fun validDecade(d: Int): Int? = d.takeIf { it in FIRST_DECADE..LAST_DECADE && it % 10 == 0 }

    /** The empty state's shape: what the filters name. */
    enum class Empty { GENRE_AND_DECADE, GENRE, DECADE }

    /**
     * "No Comedy titles from the 1990s here": the [shape], the [genre] and [decade] it names, and
     * [unwatched] ("No unwatched Comedy titles...") when Hide watched left titles out too.
     */
    data class EmptyText(val shape: Empty, val genre: String?, val decade: Int?, val unwatched: Boolean)

    /** The filter row's empty state, or null when neither Genre nor Decade is set (the other states apply). */
    fun emptyText(genre: String?, decade: Int?, unwatchedHid: Boolean): EmptyText? = when {
        genre != null && decade != null -> EmptyText(Empty.GENRE_AND_DECADE, genre, decade, unwatchedHid)
        genre != null -> EmptyText(Empty.GENRE, genre, null, unwatchedHid)
        decade != null -> EmptyText(Empty.DECADE, null, decade, unwatchedHid)
        else -> null
    }

    /**
     * Where a grid's genre and decade are remembered: per profile, kind and category ("all" for
     * All movies); a page opened with its own sort ([explicitSort]: Home's "New" See all) has its
     * own. "grid_filter_7_movie_g_Action", "grid_filter_7_movie_all", "grid_filter_7_movie_all_s1".
     */
    fun filterKey(playlistId: Long, kind: String, group: String?, explicitSort: Int? = null): String =
        "grid_filter_${playlistId}_${kind}_" + (group?.let { "g_$it" } ?: "all") + (explicitSort?.let { "_s$it" } ?: "")

    /** Where Hide watched is remembered: like the sort ([GridSort.prefKey]), per profile and kind. */
    fun unwatchedKey(playlistId: Long, kinds: List<String>, myList: Boolean): String =
        if (myList) "grid_unwatched_${playlistId}_mylist_" + kinds.distinct().sorted().joinToString("_")
        else "grid_unwatched_${playlistId}_" + (kinds.firstOrNull() ?: Kind.MOVIE)

    /**
     * One tile per title (P33): IPTV "All movies" / "All series" (no category, not My List). Inside
     * a category, and on a Stremio profile (one row per title already), every row is its own tile.
     */
    fun grouped(kind: String, group: String?, favoritesOnly: Boolean, stremio: Boolean): Boolean =
        !stremio && group == null && !favoritesOnly && (kind == Kind.MOVIE || kind == Kind.SERIES)

    /**
     * How far a title is through ([positionMs] of [durationMs]) for its tile's bar: null when it
     * isn't started, has no length, or is at its end; at least [MIN_PROGRESS], so it shows.
     */
    fun progress(positionMs: Long, durationMs: Long): Float? {
        if (durationMs <= 0 || positionMs <= 0 || positionMs >= durationMs) return null
        return (positionMs.toFloat() / durationMs).coerceIn(MIN_PROGRESS, 1f)
    }
}
