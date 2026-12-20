package com.fahadali.lumora.ui.browse

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.CatalogPage
import com.fahadali.lumora.data.stremio.CatalogPagingSource
import com.fahadali.lumora.data.stremio.DiscoverSource
import com.fahadali.lumora.data.stremio.ExtraDef
import com.fahadali.lumora.data.stremio.GenreCatalogs
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleBackdrops
import com.fahadali.lumora.data.stremio.TitleLogos
import com.fahadali.lumora.data.stremio.toTransientRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Discover's choices and its endless grid: the type (films or series), the catalog (which addon's
 * which list) and the genre or year, all in the saved state, so a fold or a trip out of the app
 * comes back to the same page. The pages are cached here too: a fold doesn't load them again.
 *
 * The catalogs are this profile's own addons ([com.fahadali.lumora.data.stremio.StremioRepository.discoverSources]).
 * Titles come as rows that aren't in the database (negative ids, like addon search results), so
 * the cards, long-press menus and title pages open them as they open everything else.
 *
 * The screen's intent extras are the starting values (the default factory puts them in the handle).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DiscoverViewModel(application: Application, private val handle: SavedStateHandle) : AndroidViewModel(application) {

    private val lumora = application as LumoraApp
    private val repo = lumora.repository

    /** The Stremio profile browsed (the one in use when none was given). */
    val playlistId: Long = handle.get<Long>(EXTRA_PLAYLIST_ID)?.takeIf { it > 0 } ?: lumora.stremioProfiles.lastProfile
    private val stremio = lumora.stremioFor(playlistId)

    init {
        handle[EXTRA_TYPE] = normalType(handle.get<String>(EXTRA_TYPE))
    }

    private val typeFlow: StateFlow<String> = handle.getStateFlow(EXTRA_TYPE, Stremio.TYPE_MOVIE)
    private val addonBase: StateFlow<String?> = handle.getStateFlow<String?>(EXTRA_ADDON, null)
    private val catalogId: StateFlow<String?> = handle.getStateFlow<String?>(EXTRA_CATALOG, null)
    /** The genre (or year) asked for; null = all of them. */
    private val wanted: StateFlow<String?> = handle.getStateFlow<String?>(EXTRA_GENRE, null)

    /**
     * What is being browsed, with what can be picked. [filter] is the catalog's genre (or year)
     * extra; [value] the option in use (null: all). A required one ("New" needs a year) always has
     * a value.
     */
    data class Selection(
        val type: String,
        val sources: List<DiscoverSource>,
        val source: DiscoverSource?,
        val filter: ExtraDef?,
        val value: String?,
    ) {
        /** The filter lists years (Cinemeta's "New"), not genres. */
        val isYear: Boolean get() = filter != null && filter.options.isNotEmpty() && filter.options.all { YEAR.matches(it) }

        /** What the grid holds, for "Nothing in Sci-Fi here" / "That's everything in Sci-Fi". */
        val shownName: String? get() = value ?: source?.catalog?.name
    }

    val selection: StateFlow<Selection> =
        combine(typeFlow, addonBase, catalogId, wanted, stremio.addons) { t, base, catalog, genre, _ ->
            resolve(t, stremio.discoverSources(t), base, catalog, genre)
        }.stateIn(
            viewModelScope, SharingStarted.Eagerly,
            resolve(typeFlow.value, stremio.discoverSources(typeFlow.value), addonBase.value, catalogId.value, wanted.value),
        )

    /** One catalog asked one way. Equal when it's the same ask, whatever else changed around it. */
    private class Query(val source: DiscoverSource, val type: String, val extras: Map<String, String>, val recheck: String?) {
        private val key = listOf(type, source.addon.manifestUrl, source.catalog.id, extras, recheck)
        override fun equals(other: Any?) = other is Query && other.key == key
        override fun hashCode() = key.hashCode()
    }

    private fun Selection.query(): Query? {
        val src = source ?: return null
        val extras = LinkedHashMap(src.defaults)
        val f = filter
        if (f != null) {
            if (value != null) extras[f.name] = value else extras.remove(f.name)
        }
        // Re-checked on our side only for a real genre (a year isn't in a title's genres).
        val recheck = value?.takeIf { f?.name == GENRE && !isYear }
        return Query(src, type, extras, recheck)
    }

    /** The ask behind the pages handed out last (see [Answer]). */
    @Volatile private var lastQuery: Query? = null

    private val cached: Flow<PagingData<MetaPreview>> = selection
        .map { it.query() }
        .distinctUntilChanged()
        .flatMapLatest { q ->
            val answers: Flow<PagingData<MetaPreview>> = if (q == null) flowOf(PagingData.empty<MetaPreview>()) else pager(q)
            answers.onEach { lastQuery = q }
        }
        .cachedIn(viewModelScope)

    // ── Rows ──

    /** Each title's index, once per title for the life of the page: ids stay put across re-maps. */
    private val indexes = ConcurrentHashMap<String, Int>()
    private val nextIndex = AtomicInteger()
    /** In My List (read with each page, and again when My List changes). */
    private val favorites = ConcurrentHashMap<String, Boolean>()
    /** "2021 · Adventure", by title key. */
    private val lines = ConcurrentHashMap<String, String>()
    /** Bumped when [favorites] was read again: the rows are handed out once more. */
    private val favoritesRead = MutableStateFlow(0)

    /** The second line under a title's poster ("2021 · Adventure"), when it has one. */
    fun subtitle(url: String): String? = lines[url]

    /**
     * The grid's pages with the ask they belong to: the screen can tell an older answer still on
     * screen (a filter was just changed) from the new one.
     */
    class Answer(val key: Any?, val data: PagingData<ChannelRow>)

    val pages: Flow<Answer> = combine(cached, favoritesRead) { data, _ ->
        Answer(lastQuery, data.map { m -> row(m) })
    }

    private fun row(m: MetaPreview): ChannelRow {
        val key = Stremio.key(m.type, m.id)
        val index = indexes.getOrPut(key) { nextIndex.getAndIncrement() }
        return ChannelRow(m.toTransientRow(playlistId, index), favorites[key] == true)
    }

    init {
        // My List changed (a long-press here, or a title's page and Back): the stars follow.
        viewModelScope.launch {
            typeFlow.flatMapLatest { t -> repo.observeFavoriteCount(playlistId, kindOf(t)) }
                .distinctUntilChanged()
                .collect {
                    val keys = indexes.keys.toList()
                    if (keys.isEmpty()) return@collect
                    try {
                        withContext(Dispatchers.IO) {
                            for (k in keys) favorites[k] = repo.isFavorite(playlistId, k)
                        }
                        favoritesRead.value++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // The stars stay as they were; the next change reads them again.
                        android.util.Log.w("Lumora", "Discover: My List not read", e)
                    }
                }
        }
    }

    private fun pager(q: Query): Flow<PagingData<MetaPreview>> {
        val src = q.source
        val selected = q.recheck
        return Pager(
            PagingConfig(pageSize = PAGE_SIZE, prefetchDistance = PREFETCH, initialLoadSize = PAGE_SIZE, enablePlaceholders = false),
        ) {
            CatalogPagingSource(genre = q.recheck, pageable = SKIP in src.catalog.extras) { skip ->
                // Off the main thread: the page, its artwork addresses and its My List ticks.
                withContext(Dispatchers.IO) {
                    val extras = if (skip > 0) q.extras + (SKIP to skip.toString()) else q.extras
                    stremio.client.catalogPage(src.addon, src.catalog, extras).also { page ->
                        remember(page, selected)
                    }
                }
            }
        }.flow
    }

    /**
     * What a page tells us about its titles: logo and backdrop ADDRESSES (only the addresses; the
     * art itself is fetched when it's wanted, never in bulk), the line under each poster, and
     * whether each is in My List.
     */
    private suspend fun remember(page: CatalogPage, selectedGenre: String?) {
        val items = page.items
        TitleLogos.putAll(items.mapNotNull { m -> m.logo?.takeIf { it.isNotBlank() }?.let { Stremio.key(m.type, m.id) to it } }.toMap())
        TitleBackdrops.putAll(items.mapNotNull { m -> m.background?.takeIf { it.isNotBlank() }?.let { Stremio.key(m.type, m.id) to it } }.toMap())
        for (m in items) {
            val key = Stremio.key(m.type, m.id)
            val text = line(m, selectedGenre)
            if (text != null) lines[key] = text else lines.remove(key)
            favorites[key] = repo.isFavorite(playlistId, key)
        }
    }

    /** "2021 · Adventure": the year, and the first genre that isn't the one the grid is filtered by. */
    private fun line(m: MetaPreview, selectedGenre: String?): String? {
        val year = m.releaseInfo?.trim()?.let { r -> if (DATE.matches(r)) r.take(4) else r }?.takeIf { it.isNotEmpty() }
        val genre = m.genres.firstOrNull { g -> g.isNotBlank() && (selectedGenre == null || !GenreCatalogs.has(listOf(g), selectedGenre)) }
        return listOfNotNull(year, genre).joinToString(" · ").ifEmpty { null }
    }

    // ── Choices ──

    fun setType(t: String) {
        val now = selection.value
        val next = normalType(t)
        if (next == now.type) return
        // The same list of the same addon when this type has it (Cinemeta's Popular has both).
        val same = now.source?.let { s ->
            stremio.discoverSources(next).firstOrNull { it.addon.manifestUrl == s.addon.manifestUrl && it.catalog.id == s.catalog.id }
        }
        handle[EXTRA_TYPE] = next
        handle[EXTRA_ADDON] = same?.addon?.base
        handle[EXTRA_CATALOG] = same?.catalog?.id
        // A genre carries over (where the new catalog knows it); a year a catalog needed doesn't.
        handle[EXTRA_GENRE] = now.value.takeIf { now.filter?.required != true && !now.isYear }
    }

    fun setSource(s: DiscoverSource) {
        val now = selection.value
        handle[EXTRA_ADDON] = s.addon.base
        handle[EXTRA_CATALOG] = s.catalog.id
        handle[EXTRA_GENRE] = now.value.takeIf { now.filter?.required != true && !now.isYear }
    }

    /** A genre or year; null = all of them. */
    fun setValue(v: String?) {
        handle[EXTRA_GENRE] = v
    }

    private fun resolve(type: String, sources: List<DiscoverSource>, base: String?, catalog: String?, genre: String?): Selection {
        // By the addon's base (a manifest url works too) and the catalog's id.
        val source = sources.firstOrNull { base != null && (it.addon.base == base || it.addon.manifestUrl == base) && it.catalog.id == catalog }
            // Asked for a genre but no list (a genre chip elsewhere): the first list that has it.
            ?: genre?.let { g ->
                sources.firstOrNull { s -> s.catalog.required.isEmpty() && filterOf(s)?.let { GenreCatalogs.match(g, it.options) } != null }
            }
            // Else the first list that needs nothing (Popular), not "New" that needs a year.
            ?: sources.firstOrNull { it.catalog.required.isEmpty() }
            ?: sources.firstOrNull()
        val filter = source?.let(::filterOf)
        val asked = if (filter != null && genre != null) {
            filter.options.firstOrNull { it.equals(genre, ignoreCase = true) } ?: GenreCatalogs.match(genre, filter.options)
        } else null
        // A required extra always has a value: what the import asks it with (this year), else its first.
        val value = asked ?: if (filter != null && filter.required) (source?.defaults?.get(filter.name) ?: filter.options.firstOrNull()) else null
        return Selection(type, sources, source, filter, value)
    }

    /** The extra a catalog is filtered by: its genre list, else any other extra that offers options. */
    private fun filterOf(s: DiscoverSource): ExtraDef? =
        s.extraDefs.firstOrNull { it.name == GENRE && it.options.isNotEmpty() }
            ?: s.extraDefs.firstOrNull { it.options.isNotEmpty() && it.name !in NOT_FILTERS }

    companion object {
        // The same keys as DiscoverActivity's extras: they start out as the handle's values.
        const val EXTRA_PLAYLIST_ID = "playlist_id"
        const val EXTRA_TYPE = "type"
        const val EXTRA_ADDON = "addon_base"
        const val EXTRA_CATALOG = "catalog_id"
        const val EXTRA_GENRE = "genre"

        /** Cinemeta answers 50 a page. */
        private const val PAGE_SIZE = 50
        /** Modest: a series page is ~600 KB (Cinemeta inlines every episode). ~8 rows on the cover screen. */
        private const val PREFETCH = 24
        private const val SKIP = "skip"
        private const val GENRE = "genre"
        private val NOT_FILTERS = setOf(SKIP, "search", "lastVideosIds", "calendarVideosIds")
        internal val YEAR = Regex("^[0-9]{4}$")
        private val DATE = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}.*")

        fun normalType(t: String?): String = if (t == Stremio.TYPE_SERIES) Stremio.TYPE_SERIES else Stremio.TYPE_MOVIE

        private fun kindOf(type: String) = if (type == Stremio.TYPE_SERIES) Kind.SERIES else Kind.MOVIE
    }
}
