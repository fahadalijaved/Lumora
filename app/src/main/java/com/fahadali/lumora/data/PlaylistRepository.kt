package com.fahadali.lumora.data

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.room.withTransaction
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.db.FavoriteEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.data.db.RecentChannelEntity
import com.fahadali.lumora.data.db.LumoraDatabase
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.epg.EventClusters
import com.fahadali.lumora.data.m3u.M3uEntry
import com.fahadali.lumora.data.m3u.M3uParser
import com.fahadali.lumora.data.stremio.BrowsableCatalog
import com.fahadali.lumora.data.stremio.GenreCatalogs
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.PrintCheck
import com.fahadali.lumora.data.stremio.Related
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.StreamInfo
import com.fahadali.lumora.data.stremio.StremioRepository
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.data.stremio.TitleBackdrops
import com.fahadali.lumora.data.stremio.TitleLogos
import com.fahadali.lumora.data.xtream.Xtream
import com.fahadali.lumora.data.xtream.XtreamClient
import com.fahadali.lumora.data.xtream.XtreamClient.Companion.ACTION_LIVE_CATEGORIES
import com.fahadali.lumora.data.xtream.XtreamClient.Companion.ACTION_LIVE_STREAMS
import com.fahadali.lumora.data.xtream.XtreamClient.Companion.ACTION_SERIES
import com.fahadali.lumora.data.xtream.XtreamClient.Companion.ACTION_SERIES_CATEGORIES
import com.fahadali.lumora.data.xtream.XtreamClient.Companion.ACTION_VOD_CATEGORIES
import com.fahadali.lumora.data.xtream.XtreamClient.Companion.ACTION_VOD_STREAMS
import com.fahadali.lumora.data.xtream.XtreamParser
import com.fahadali.lumora.data.xtream.XtreamStream
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

class PlaylistRepository(
    private val context: Context,
    private val db: LumoraDatabase,
    private val http: OkHttpClient,
    private val settings: Settings,
) {
    private val playlists = db.playlists()
    private val channels = db.channels()
    private val progress = db.progress()

    fun observePlaylists() = playlists.observeAll()

    suspend fun getPlaylists() = playlists.getAll()
    fun observePlaylist(id: Long) = playlists.observe(id)
    suspend fun getPlaylist(id: Long) = playlists.get(id)
    suspend fun getChannel(id: Long) = channels.get(id)

    /**
     * A movie / series row for a details page: by id, else (stale id after a refresh) by its stream URL,
     * else by series name.
     */
    suspend fun findChannel(id: Long, playlistId: Long?, url: String?, seriesName: String?): ChannelEntity? =
        channels.get(id)
            ?: playlistId?.let { pid -> url?.let { channels.byUrl(pid, it) } }
            ?: playlistId?.let { pid -> seriesName?.let { channels.byName(pid, Kind.SERIES, it) } }
    fun observeKinds(playlistId: Long) = channels.observeKinds(playlistId)
    /**
     * The categories as the user wants them: hidden ones left out, pinned ones first (CategoryPrefs).
     * Browse, the guide's and the channel list's pickers, Home and the TV app all read this.
     */
    fun observeGroups(playlistId: Long, kind: String, hideAdult: Boolean): Flow<List<com.fahadali.lumora.data.db.GroupCount>> =
        kotlinx.coroutines.flow.combine(
            channels.observeGroups(playlistId, kind, hideAdult), channels.observeHiddenOnes(playlistId, kind), app.categoryPrefs.version,
        ) { all, gone, _ ->
            val less = gone.associate { it.name to it.count }
            val groups = if (less.isEmpty()) all else all.mapNotNull { g -> g.copy(count = g.count - (less[g.name] ?: 0)).takeIf { it.count > 0 } }
            app.categoryPrefs.apply(playlistId, kind, groups)
        }

    /** Every category, hidden ones too, in the provider's order (Edit categories, All's count). */
    fun observeAllGroups(playlistId: Long, kind: String, hideAdult: Boolean) = channels.observeGroups(playlistId, kind, hideAdult)
    fun observeFavoriteCount(playlistId: Long, kind: String) = channels.observeFavoriteCount(playlistId, kind)

    /**
     * Every channel list in the app, and its search. A search ([query] not blank) ignores case,
     * accents, hyphens and Arabic letter forms ([SearchText], B15): "clasico" finds "El Clásico",
     * "spiderman" "Spider-Man", "الاولى" "الأولى". A query of only punctuation ("--") finds nothing.
     * [searchCounts] and [searchRows] follow the same rules, so the tabs count what is listed.
     */
    fun pageChannels(
        playlistId: Long,
        kind: String,
        group: String?,
        favoritesOnly: Boolean,
        query: String,
        /** [SORT_DEFAULT] playlist order, [SORT_NEWEST] recently added, [SORT_TOP] rating. */
        sort: Int = SORT_DEFAULT,
    ): Flow<PagingData<ChannelRow>> {
        if (query.isBlank()) {
            return Pager(PagingConfig(pageSize = 60, prefetchDistance = 60, enablePlaceholders = false)) {
                channels.pageChannels(playlistId, kind, group, favoritesOnly, "", settings.hideAdult, sort)
            }.flow
        }
        val p = SearchText.patterns(query) ?: return flowOf(PagingData.empty())
        return Pager(PagingConfig(pageSize = 60, prefetchDistance = 60, enablePlaceholders = false)) {
            channels.pageChannelsFolded(
                playlistId, kind, group, favoritesOnly,
                p.any, p.literal, p.compact, p.skeleton, p.asciiSkeleton, p.exact, p.prefix, p.word,
                settings.hideAdult, sort,
            )
        }.flow
    }

    /**
     * How many live channels, films and series match [query] (search's tabs), with
     * [pageChannels]' rules. Debug builds log how long it took (Lumora-Perf): the page queries
     * scan the same rows.
     */
    suspend fun searchCounts(playlistId: Long, query: String): Map<String, Int> {
        if (query.isBlank()) return channels.countMatching(playlistId, "", settings.hideAdult).associate { it.kind to it.count }
        val p = SearchText.patterns(query) ?: return emptyMap()
        val started = PerfLog.now()
        val counts = channels.countMatchingFolded(playlistId, p.any, p.literal, p.compact, p.skeleton, p.asciiSkeleton, settings.hideAdult)
        PerfLog.log("search counts: ${PerfLog.now() - started} ms, ${counts.sumOf { it.count }} matches (${query.trim().length} chars)")
        return counts.associate { it.kind to it.count }
    }

    // ── Poster grids with facts (R3-02: P31 / P32 / P33) ──

    /**
     * A poster grid: [pageChannels]' rows without a search, in its order ([sort]: [SORT_DEFAULT],
     * [SORT_NEWEST], [SORT_TOP], [SORT_AZ]), plus [SORT_YEAR] (newest release first, from the
     * titles' facts) and [filter]: a genre (as [gridGenres] spells it) and a decade
     * ([gridDecades]), and [GridFilter.grouped] for an IPTV "All movies / All series" list (one
     * tile per title, [GridRow.versions] of them; rows imported before v6 stay one each until the
     * next refresh gives them a title key). With no filter, no grouping and no year sort it pages
     * [pageChannels] itself, so it lists exactly the same rows in the same order. Only a genre, a
     * decade or the year sort read the facts: without one of them no query joins title_facts, so
     * facts being written (a refresh, every meta fetched) don't make the grid read itself again.
     * "Hide adult content" is respected.
     */
    fun pageGrid(
        playlistId: Long,
        kind: String,
        group: String?,
        favoritesOnly: Boolean,
        sort: Int,
        filter: GridFilter = GridFilter(),
    ): Flow<PagingData<GridRow>> {
        val config = PagingConfig(pageSize = 60, prefetchDistance = 60, enablePlaceholders = false)
        val genre = filter.genre?.trim()?.ifEmpty { null }
        val decade = filter.decade
        val needsFacts = genre != null || decade != null || sort == SORT_YEAR
        if (!filter.grouped && !needsFacts) {
            return Pager(config) {
                channels.pageChannels(playlistId, kind, group, favoritesOnly, "", settings.hideAdult, sort)
            }.flow.map { page -> page.map { GridRow(it) } }
        }
        return Pager(config) {
            when {
                filter.grouped && !needsFacts -> channels.pageGridGroupedPlain(playlistId, kind, group, favoritesOnly, settings.hideAdult, sort)
                filter.grouped -> channels.pageGridGrouped(playlistId, kind, group, favoritesOnly, settings.hideAdult, sort, genre, decade)
                else -> channels.pageGridFlat(playlistId, kind, group, favoritesOnly, settings.hideAdult, sort, genre, decade)
            }
        }.flow.map { page -> page.map { GridRow(ChannelRow(it.channel, it.isFavorite), it.versions) } }
    }

    /**
     * The genres of a grid's titles (P32), most titles first, then A-Z, in the addon's own words
     * (two spellings that differ only in case are one, under the more common). Titles without
     * facts don't count; a title's versions count once when they have the same genre list (they
     * nearly always do: a panel's facts come from one source).
     */
    suspend fun gridGenres(playlistId: Long, kind: String, group: String?, favoritesOnly: Boolean): List<Pair<String, Int>> {
        val lists = channels.gridGenreLists(playlistId, kind, group, favoritesOnly, settings.hideAdult)
        return withContext(Dispatchers.Default) { Facts.genreCounts(lists.map { it.genres to it.count }) }
    }

    /** The decades of a grid's titles (1990 = the 1990s) with how many titles each, newest first. */
    suspend fun gridDecades(playlistId: Long, kind: String, group: String?, favoritesOnly: Boolean): List<Pair<Int, Int>> =
        channels.gridDecades(playlistId, kind, group, favoritesOnly, settings.hideAdult).map { it.decade to it.count }

    /**
     * Every version of one title (P33: a grouped tile's [ChannelEntity.titleKey]), best first by
     * [TitleKey]'s rule for the version a tap opens: the one this profile is watching, else the one
     * in My List, else the best feed for the audio language (then 4K / FHD / HD).
     */
    suspend fun versionsOf(playlistId: Long, kind: String, titleKey: String): List<ChannelEntity> {
        val rows = channels.versionsOf(playlistId, kind, titleKey, settings.hideAdult)
        if (rows.size <= 1) return rows.map { it.channel }
        val owner = ownerOf(playlistId)
        val resumedAt = HashMap<String, Long>()
        if (kind == Kind.SERIES) {
            // A show's resume point is its last episode's (an Up next one too), linked to its row.
            for (r in rows) progress.latestFor(owner, r.channel.id)?.let { resumedAt[r.channel.url] = it.updatedAt }
        } else {
            rows.map { it.channel.url }.chunked(PROGRESS_CHUNK).forEach { urls ->
                for (p in progress.getAll(owner, urls)) if (p.durationMs > 0 && p.positionMs > 0) resumedAt[p.url] = p.updatedAt
            }
        }
        val groups = withContext(Dispatchers.Default) { TitleKey.group(rows, resumedAt, settings.audioLanguage) }
        return groups.flatMap { g -> listOf(g.primary) + g.versions }.map { it.channel }
    }

    /** [name] blank: the provider's again, once the list is refreshed. */
    suspend fun renameChannel(ch: ChannelEntity, name: String) {
        app.channelNames.set(ch.playlistId, ch.url, name)
        if (name.isNotBlank()) channels.byUrl(ch.playlistId, ch.url)?.let { channels.updateAll(listOf(it.copy(name = name.trim()))) }
    }

    suspend fun channelByUrl(playlistId: Long, url: String) = channels.byUrl(playlistId, url)

    /**
     * Events now (Live TV): the same programme on two or more channels over the next 3 hours, from
     * the guide (EventClusters), their feeds in [preferLanguage] first.
     */
    suspend fun eventsNow(playlistId: Long, preferLanguage: String?): List<com.fahadali.lumora.data.epg.EventClusters.Event> {
        val live = channels.channelsForZapping(playlistId, Kind.LIVE, null, false, settings.hideAdult)
        val byKey = live.filter { !it.tvgId.isNullOrBlank() }.groupBy { it.tvgId!! }
        if (byKey.size < 2) return emptyList()
        val now = System.currentTimeMillis()
        val programmes = byKey.keys.toList().chunked(900).flatMap { db.programmes().forChannels(playlistId, it, now, now + EVENTS_AHEAD_MS) }
        return com.fahadali.lumora.data.epg.EventClusters.cluster(programmes, byKey, now, preferLanguage)
    }

    /** Several channels by id, in that order (an event's feeds). */
    suspend fun channelsByIds(ids: List<Long>): List<ChannelEntity> = ids.mapNotNull { channels.get(it) }

    suspend fun channelsForZapping(playlistId: Long, kind: String, group: String?, favoritesOnly: Boolean) =
        channels.channelsForZapping(playlistId, kind, group, favoritesOnly, settings.hideAdult)

    // ── Home ──

    fun observeRecentlyAdded(playlistId: Long, kind: String, hideAdult: Boolean) =
        channels.observeRecentlyAdded(playlistId, kind, HOME_ROW_LIMIT, hideAdult)
    /** My List, the whole of it (a row of Home shows its newest: [observeFavoriteRow]). */
    fun observeMyList(playlistId: Long, kind: String) = channels.observeFavorites(playlistId, kind, MY_LIST_LIMIT)
    fun observeFavoriteRow(playlistId: Long, kind: String) = channels.observeFavorites(playlistId, kind, HOME_ROW_LIMIT)
    fun observeTopRated(playlistId: Long, kind: String, hideAdult: Boolean) =
        channels.observeTopRated(playlistId, kind, HOME_ROW_LIMIT, hideAdult)
    fun observeGroupPreview(playlistId: Long, kind: String, group: String) =
        channels.observeGroupPreview(playlistId, kind, group, HOME_ROW_LIMIT)

    suspend fun randomPick(playlistId: Long, kinds: List<String>) =
        channels.randomPick(playlistId, kinds, settings.hideAdult)

    /** "Hide adult content" applies here too (T10: the TV's search listed adult channels). */
    suspend fun searchTitles(playlistId: Long, kind: String, query: String, limit: Int = 40) =
        channels.search(playlistId, kind, query.trim(), limit, settings.hideAdult)

    /**
     * The local half of search (R1-10, P30 / B7): titles of [kind] in the imported catalogs and My
     * List whose name holds [query], best matches first, one per title, each with its My List flag.
     * Instant (no network), so search can show these before any addon answers.
     */
    suspend fun searchRows(playlistId: Long, kind: String, query: String, limit: Int = 60): List<ChannelRow> {
        if (query.isBlank()) return emptyList()
        val p = SearchText.patterns(query) ?: return emptyList()
        return channels.searchRowsFolded(
            playlistId, kind, p.any, p.literal, p.compact, p.skeleton, p.asciiSkeleton, p.exact, p.prefix, p.word, limit, settings.hideAdult,
        )
    }

    /**
     * IPTV search as titles (P33): one entry per film or show however many versions the provider
     * lists ("EN| Dune", "4K| Dune", "NETFLIX| Dune (2021) [MULTI]"), grouped by [TitleKey], in the
     * order of each title's best match. A tap opens [TitleGroup.primary]: the version this profile
     * is watching, else the one in My List, else the best feed for the audio language (then 4K /
     * FHD / HD). Null for a Stremio profile or live channels, and when more than [limit] rows match
     * (the caller keeps paging [pageChannels] then). Empty for a query that finds nothing.
     */
    suspend fun searchGrouped(playlistId: Long, kind: String, query: String, limit: Int = 600): List<TitleGroup>? {
        if (kind != Kind.MOVIE && kind != Kind.SERIES) return null
        val playlist = playlists.get(playlistId) ?: return null
        if (playlist.isStremio) return null
        if (query.isBlank()) return emptyList()
        val p = SearchText.patterns(query) ?: return emptyList()
        val started = PerfLog.now()
        val rows = channels.searchRowsFolded(
            playlistId, kind, p.any, p.literal, p.compact, p.skeleton, p.asciiSkeleton, p.exact, p.prefix, p.word, limit + 1, settings.hideAdult,
        )
        if (rows.size > limit) return null
        val owner = ownerOf(playlistId)
        // Resume points decide only between versions: looked up for titles listed more than once.
        val several = withContext(Dispatchers.Default) {
            rows.groupBy { TitleKey.groupKey(it) }.values.filter { it.size > 1 }.flatten()
        }
        val resumedAt = HashMap<String, Long>()
        if (several.isNotEmpty()) {
            if (kind == Kind.MOVIE) {
                several.map { it.channel.url }.chunked(PROGRESS_CHUNK).forEach { urls ->
                    for (r in progress.getAll(owner, urls)) if (r.durationMs > 0 && r.positionMs > 0) resumedAt[r.url] = r.updatedAt
                }
            } else {
                // A show's resume point is its last episode's (an Up next one too), linked to its row.
                for (r in several) progress.latestFor(owner, r.channel.id)?.let { resumedAt[r.channel.url] = it.updatedAt }
            }
        }
        val groups = withContext(Dispatchers.Default) { TitleKey.group(rows, resumedAt, settings.audioLanguage) }
        PerfLog.log("search grouped: ${PerfLog.now() - started} ms, ${rows.size} rows in ${groups.size} titles")
        return groups
    }

    /**
     * Guide search (P34): programmes on now or starting in the next [SEARCH_GUIDE_AHEAD_MS] whose
     * title matches [query] ([SearchText]'s rules; 3 characters at least), on the playlist's live
     * channels ("Hide adult content" respected, as Events now). The same programme on several
     * channels (by [EventClusters.normalise]d title, starting within 15 minutes) is one match with
     * its channels best first ([EventClusters.rankFeeds]). At most [limit]: on now first, then by
     * start. Empty without a guide.
     */
    suspend fun searchProgrammes(playlistId: Long, query: String, limit: Int = 8): List<ProgrammeMatch> {
        if (limit <= 0 || SearchText.fold(query).count { it != ' ' } < 3) return emptyList()
        val p = SearchText.patterns(query) ?: return emptyList()
        val started = PerfLog.now()
        val live = channels.channelsForZapping(playlistId, Kind.LIVE, null, false, settings.hideAdult)
        val byKey = live.filter { !it.tvgId.isNullOrBlank() }.groupBy { it.tvgId!! }
        if (byKey.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val found = byKey.keys.toList().chunked(GUIDE_KEY_CHUNK).flatMap { keys ->
            db.programmes().searchTitlesIn(
                playlistId, keys, p.any, p.literal, p.compact, p.skeleton, p.asciiSkeleton,
                now - SEARCH_GUIDE_BEHIND_MS, now + SEARCH_GUIDE_AHEAD_MS, now, GUIDE_ROWS_PER_CHUNK,
            )
        }
        val matches = withContext(Dispatchers.Default) { groupProgrammes(found, byKey, now, settings.audioLanguage, limit) }
        PerfLog.log("search guide: ${PerfLog.now() - started} ms, ${found.size} programmes in ${matches.size} matches")
        return matches
    }

    suspend fun groupPreview(playlistId: Long, kind: String, group: String, limit: Int = HOME_ROW_LIMIT) =
        channels.groupPreview(playlistId, kind, group, limit)

    /**
     * "More in <category>" (R1-10, P16): the best rated other titles of [group], [excludeUrl] (the
     * title on screen) left out, one per title. For IPTV, where there is no genre to go on.
     */
    suspend fun relatedInGroup(playlistId: Long, kind: String, group: String, excludeUrl: String, limit: Int = 12): List<ChannelEntity> =
        channels.relatedInGroup(playlistId, kind, group, excludeUrl, limit, settings.hideAdult)

    // ── My List (R1-10, P6 / P8) ──

    /** Whether [url] is in My List / favourites, following every change (the hero's button, P6). */
    fun observeIsFavorite(playlistId: Long, url: String): Flow<Boolean> =
        channels.observeIsFavorite(playlistId, url).distinctUntilChanged()

    /** My List newest first, one card per title; films and series in one row when [kinds] holds both. */
    fun observeFavoriteTitles(playlistId: Long, kinds: List<String>, limit: Int = HOME_ROW_LIMIT): Flow<List<ChannelEntity>> =
        channels.observeFavoriteTitles(playlistId, kinds, limit)

    /**
     * My List as a paged grid, one card per title. [sort]: [SORT_TOP] rating, [SORT_AZ] A-Z,
     * [SORT_YEAR] newest release first (the titles' facts; ones without a year last), anything
     * else (SORT_DEFAULT, SORT_NEWEST) date added, newest first. Live favourites keep their own
     * order through [pageChannels] (zapping and the guide follow it).
     */
    fun pageFavorites(playlistId: Long, kinds: List<String>, query: String, sort: Int): Flow<PagingData<ChannelRow>> {
        if (query.isBlank()) {
            return Pager(PagingConfig(pageSize = 60, prefetchDistance = 60, enablePlaceholders = false)) {
                if (sort == SORT_YEAR) channels.pageFavoritesByYear(playlistId, kinds, "", settings.hideAdult)
                else channels.pageFavorites(playlistId, kinds, "", settings.hideAdult, sort)
            }.flow
        }
        // Its search follows the channel lists' rules (B15).
        val p = SearchText.patterns(query) ?: return flowOf(PagingData.empty())
        return Pager(PagingConfig(pageSize = 60, prefetchDistance = 60, enablePlaceholders = false)) {
            if (sort == SORT_YEAR) {
                channels.pageFavoritesFoldedByYear(playlistId, kinds, p.any, p.literal, p.compact, p.skeleton, p.asciiSkeleton, settings.hideAdult)
            } else {
                channels.pageFavoritesFolded(playlistId, kinds, p.any, p.literal, p.compact, p.skeleton, p.asciiSkeleton, settings.hideAdult, sort)
            }
        }.flow
    }

    // ── The hero (R1-10, P5) ──

    /**
     * The hero's titles for a page ([kind] null: Home, films and series alternating): fresh picks
     * of the day instead of a copy of the row below it. From the first [HERO_PER_GROUP] titles of
     * every catalog row (Stremio) or the newest and best rated (IPTV), minus what was watched, what
     * is in Continue watching (an episode counts for its show) and the first cards of the page's
     * first poster row; Stremio titles only with a known backdrop. Ordered by [HeroPick]: the same
     * all day (the carousel never restarts on its own), different tomorrow, better rated titles
     * more often. Fewer than 3 such titles: what the hero showed before (newest first).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun heroPicks(playlistId: Long, kind: String?): Flow<List<ChannelEntity>> {
        val kinds = if (kind == null) listOf(Kind.MOVIE, Kind.SERIES) else listOf(kind)
        val isStremio = playlists.observe(playlistId).map { it?.isStremio == true }.distinctUntilChanged()
        return combine(isStremio, settings.hideAdultFlow()) { stremio, hide -> stremio to hide }
            .distinctUntilChanged()
            .flatMapLatest { (stremio, hide) ->
                val pools = kinds.map { k -> heroPool(playlistId, k, stremio, hide) }
                combine(
                    combine(pools) { it.toList() },
                    app.watchedFor(playlistId).keys,
                    observeContinueWatching(playlistId),
                ) { ps, watched, resume -> chooseHero(playlistId, kind, stremio, ps, watched, resume) }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
    }

    /**
     * One kind's hero candidates, the urls of the page's first poster row's first cards (shown
     * right under the hero already), and the old hero list to fall back on.
     */
    private class HeroPool(val candidates: List<ChannelEntity>, val firstRow: Set<String>, val fallback: List<ChannelEntity>)

    private fun heroPool(playlistId: Long, kind: String, stremio: Boolean, hide: Boolean): Flow<HeroPool> =
        if (stremio) {
            combine(
                channels.heroCandidates(playlistId, kind, STREMIO_LIBRARY_GROUP, CATEGORY_STRIDE, HERO_PER_GROUP, hide),
                observeGroups(playlistId, kind, hide),
                channels.observeRecentlyAdded(playlistId, kind, HOME_ROW_LIMIT, hide),
            ) { pool, groups, recent ->
                // The page's first catalog row, as Home orders them (pinned categories first).
                val first = groups.firstOrNull { it.name != STREMIO_LIBRARY_GROUP }?.name
                val firstRow = pool.filter { it.groupTitle == first && it.position % CATEGORY_STRIDE < HERO_SKIP_FIRST }
                    .mapTo(HashSet()) { it.url }
                HeroPool(pool, firstRow, recent)
            }
        } else {
            combine(
                channels.observeRecentlyAdded(playlistId, kind, HERO_PER_GROUP, hide),
                channels.observeTopRated(playlistId, kind, HERO_PER_GROUP, hide),
            ) { newest, top ->
                val rated = top.filter { (HeroPick.rating(it.rating) ?: 0.0) >= HERO_MIN_RATING }
                // IPTV Home's first poster row is the newest titles.
                HeroPool(newest + rated, newest.take(HERO_SKIP_FIRST).mapTo(HashSet()) { it.url }, newest.take(HOME_ROW_LIMIT))
            }
        }

    private suspend fun chooseHero(
        playlistId: Long,
        kind: String?,
        stremio: Boolean,
        pools: List<HeroPool>,
        watched: Set<String>,
        resume: List<WatchProgressEntity>,
    ): List<ChannelEntity> {
        val exclude = HashSet<String>(watched)
        // A show with an episode ticked is no discovery either.
        exclude += Related.titleKeys(watched)
        for (p in resume) {
            exclude += p.url
            Related.titleKey(p.url)?.let(exclude::add)
        }
        // Continue watching keeps episodes: their show by the row they open (IPTV shows too).
        val shows = resume.mapNotNull { it.detailsChannelId?.takeIf { id -> id > 0 } }.distinct()
        if (shows.isNotEmpty()) shows.chunked(PROGRESS_CHUNK).forEach { ids -> channels.byIds(ids).forEach { exclude += it.url } }
        val firstRows = pools.flatMapTo(HashSet<String>()) { it.firstRow }
        val eligible = pools.flatMap { it.candidates }.filter { ch ->
            ch.url !in exclude && ch.url !in firstRows && (!stremio || TitleArt.backdrop(ch.url) != null)
        }
        val picked = HeroPick.pick(eligible, HeroPick.day(), playlistId, interleave = kind == null)
        if (picked.size >= HERO_MIN_PICKS) return picked
        // Too few fresh ones (a small catalog, nearly everything watched): the hero as it was.
        if (pools.size == 1) return pools[0].fallback
        return (pools[0].fallback.take(5) + pools[1].fallback.take(5)).sortedByDescending { it.addedAt ?: 0 }
    }

    /**
     * Extra hero info fetched on demand from the provider (backdrop, seasons, year, genre, logo).
     * Null for M3U playlists or when the provider has nothing. Cached per stream id.
     */
    suspend fun heroExtra(ch: ChannelEntity): HeroExtra? {
        heroCache[ch.url]?.let { return it }
        com.fahadali.lumora.data.stremio.Stremio.parseKey(ch.url)?.let { (type, id) ->
            // A copy kept from an earlier run will do (backdrop, year, genre): the hero's details at once.
            val m = stremioFor(ch.playlistId).meta(type, id, saved = true) ?: return null
            val seasons = m.videos.map { it.season }.filter { it > 0 }.distinct().size
            return HeroExtra(
                backdrop = m.preview.background,
                seasons = seasons.takeIf { it > 0 && ch.kind == Kind.SERIES },
                year = m.preview.releaseInfo?.take(4)?.takeIf { y -> y.all(Char::isDigit) },
                genre = m.preview.genres.take(3).joinToString(", ").ifBlank { null },
                logo = m.preview.logo?.takeIf { it.isNotBlank() }
                    ?: m.imdbId?.let(com.fahadali.lumora.data.stremio.TitleArt::metahubLogo),
            ).also { heroCache[ch.url] = it }
        }
        val id = ch.streamId ?: return null
        val playlist = getPlaylist(ch.playlistId) ?: return null
        val client = xtreamClient(playlist) ?: return null
        // A cancelled ask is asked again next time (CLAUDE.md "Coroutines"); only real answers are cached.
        val extra = try {
            val now = System.currentTimeMillis()
            if (ch.kind == Kind.SERIES) {
                val info = client.seriesInfo(id)
                // Its info is the show's facts too (B5): the synopsis, genres, people, air dates.
                val aired = info.episodes.values.flatten().mapNotNull { it.airDate }
                val minutes = info.episodes.values.flatten().mapNotNull { e -> e.durationSecs?.takeIf { it > 0 }?.let { (it + 30) / 60 } }.sorted()
                app.facts.putLater(listOf(
                    Facts.fromXtream(
                        ch.playlistId, ch.url, info.plot, info.genre, info.releaseDate, info.rating, info.cast, info.director,
                        minutes.getOrNull(minutes.size / 2)?.toString(), Facts.DEPTH_META, now,
                    ).copy(
                        country = info.country?.trim()?.ifEmpty { null },
                        certification = info.ageRating?.trim()?.ifEmpty { null },
                        nextAirMs = aired.filter { AirDates.upcoming(it, now) }.minOrNull(),
                        lastAirMs = aired.filter { !AirDates.upcoming(it, now) }.maxOrNull(),
                    )
                ))
                HeroExtra(
                    backdrop = info.backdrop,
                    seasons = info.episodes.keys.size.takeIf { it > 0 },
                    year = info.releaseDate?.take(4)?.takeIf { y -> y.all(Char::isDigit) },
                    genre = info.genre,
                )
            } else {
                val info = client.vodInfo(id)
                app.facts.putLater(listOf(
                    Facts.fromXtream(
                        ch.playlistId, ch.url, info.plot, info.genre, info.releaseDate, info.rating, info.cast, info.director,
                        info.duration, Facts.DEPTH_META, now,
                    ).copy(
                        country = info.country?.trim()?.ifEmpty { null },
                        certification = info.ageRating?.trim()?.ifEmpty { null },
                    )
                ))
                HeroExtra(
                    backdrop = info.backdrop,
                    seasons = null,
                    year = info.releaseDate?.take(4)?.takeIf { y -> y.all(Char::isDigit) },
                    genre = info.genre,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Lumora", "hero extra: ${ch.url} not answered", e)
            null
        } ?: return null
        heroCache[ch.url] = extra
        return extra
    }

    /** By url: a refresh gives every row a new id, and the hero fetched every extra again. */
    private val heroCache = java.util.concurrent.ConcurrentHashMap<String, HeroExtra>()

    /** By url, this run only: what print a title has ([heroPrint]); a miss is remembered too. */
    private val printCache = java.util.concurrent.ConcurrentHashMap<String, Optional<PrintCheck.Print>>()

    /**
     * What print the hero's title can be watched in ("4K", "HD", or a cam-grade "CAM" / "HDTS"),
     * or null when nothing says. An IPTV row is read out of its own name (free, no call); a Stremio
     * title asks its stream addons ONCE per run and keeps the answer, hit or miss, so the carousel
     * coming back to a card never asks again. Only the card in the middle is ever asked
     * ([HeroShowcaseHost]): this is a sources search, not a poster.
     *
     * A cancelled search is NOT remembered (CLAUDE.md "Coroutines"): it is asked again next time.
     */
    suspend fun heroPrint(ch: ChannelEntity): PrintCheck.Print? {
        printProbe("ask | " + ch.name + " | " + ch.url)
        printCache[ch.url]?.let { return it.value }
        val key = Stremio.parseKey(ch.url)
            ?: return PrintCheck.ofText(ch.name).also { printCache[ch.url] = Optional(it) }
        val (type, id) = key
        // Series episodes each have their own print: a show's card says nothing.
        if (type != Stremio.TYPE_MOVIE) {
            printCache[ch.url] = Optional(null)
            return null
        }
        // The addons only: with plugins too, every film resting in the hero ran every scraper for its little label.
        val infos = ArrayList<StreamInfo>()
        var answers = 0
        val began = PerfLog.now()
        try {
            withTimeoutOrNull(PRINT_SEARCH_MS) {
                stremioFor(ch.playlistId).streams(type, id, plugins = false).collect { (_, items) ->
                    answers++
                    items.forEach { infos += StreamInfo.of(it) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Lumora", "print: no sources for " + id, e)
        }
        val print = PrintCheck.of(infos, showsDolbyVision)
        printProbe(
            ch.name + " | " + id + " | " + (PerfLog.now() - began) + "ms | " + answers + " answers | " +
                infos.size + " sources | " + (print?.label ?: "none"),
        )
        PerfLog.log(
            "print " + id + " " + (PerfLog.now() - began) + "ms " + answers + " answers " +
                infos.size + " sources -> " + (print?.let { it.label + (if (it.cam) " (cam)" else "") } ?: "none"),
        )
        // Nothing arrived at all: not remembered as "no print" (the addons may have been down, or
        // the search ran out of time), so the card asks again when it comes round.
        if (infos.isEmpty()) return null
        return print.also { printCache[ch.url] = Optional(it) }
    }

    /**
     * Whether this SCREEN can show Dolby Vision (its HDR types hold HDR_TYPE_DOLBY_VISION), read
     * once. Never the codec list: the Fold ships a Qualcomm DV decoder while its panel does
     * HDR10 / HLG / HDR10+ only, so MediaCodecList says yes where nothing DV is ever seen.
     */
    private val showsDolbyVision: Boolean by lazy {
        runCatching {
            val dm = context.getSystemService(android.hardware.display.DisplayManager::class.java)
            val display = dm?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
            @Suppress("DEPRECATION")
            display?.hdrCapabilities?.supportedHdrTypes
                ?.contains(android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) == true
        }.getOrDefault(false)
    }

    /** A remembered answer, "nothing" included (a plain null would mean "not asked yet"). */
    private class Optional<T>(val value: T?)

    /**
     * Debug builds only: every print search, one line, in `cache/print-probe.txt` (newest last,
     * the file kept small). This phone's One UI hides an app's own logcat, so a build being tested
     * on it can still be read with `run-as <pkg> cat cache/print-probe.txt`. Never in a release.
     */
    private fun printProbe(line: String) {
        if (!com.fahadali.lumora.BuildConfig.DEBUG) return
        try {
            val f = java.io.File(context.cacheDir, "print-probe.txt")
            if (f.length() > 64_000) f.delete()
            f.appendText(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " " + line + "\n")
        } catch (_: Exception) {
        }
    }

    /** The backdrop the hero already found for a title this session (an Xtream film's resume card). */
    fun cachedHeroBackdrop(url: String): String? = heroCache[url]?.backdrop
    fun observeRecentChannels(playlistId: Long) = channels.observeRecentChannels(playlistId, HOME_ROW_LIMIT)
    /**
     * Newest first; one card per title (the same film in two provider categories has two URLs and
     * used to show twice), and nothing that's practically finished ("0 min left").
     */
    fun observeContinueWatching(playlistId: Long): Flow<List<WatchProgressEntity>> =
        observeContinueWatchingAll(playlistId).map { it.take(HOME_ROW_LIMIT) }

    /**
     * All of Continue watching (P39: Library shows every entry, Home its first 24): the same
     * entries as [observeContinueWatching], out of the [limit] newest resume points.
     */
    fun observeContinueWatchingAll(playlistId: Long, limit: Int = CONTINUE_SCAN): Flow<List<WatchProgressEntity>> =
        progress.observeContinueWatching(playlistId, limit).map { list ->
            list.filter { it.durationMs <= 0 || it.durationMs - it.positionMs >= ALMOST_DONE_MS }
                // One card per show: its newest episode (an Up next one included), not one per episode.
                .distinctBy { it.detailsChannelId?.takeIf { id -> id > 0 }?.toString() ?: it.url }
                .distinctBy { (it.title.orEmpty() + "|" + it.subtitle.orEmpty()).trim().lowercase() }
        }

    suspend fun markWatched(playlistId: Long, url: String) =
        channels.markWatched(RecentChannelEntity(playlistId, url))

    /**
     * [title]: the item as the screen knows it. Titles found by addon search (or opened from a link)
     * aren't stored anywhere yet; favouriting one stores it (like Stremio Library imports), or My List
     * would join against nothing and never show it.
     */
    suspend fun setFavorite(playlistId: Long, url: String, favorite: Boolean, title: ChannelEntity? = null) {
        val S = com.fahadali.lumora.data.stremio.Stremio
        if (favorite && title != null && channels.byUrl(playlistId, url) == null && S.parseKey(url) != null) {
            channels.insertAll(listOf(
                title.copy(id = 0, playlistId = playlistId, position = Int.MAX_VALUE, groupTitle = STREMIO_LIBRARY_GROUP)
            ))
        }
        if (favorite) channels.addFavorite(FavoriteEntity(playlistId, url))
        else channels.removeFavorite(playlistId, url)
        // Live favourites are the On now widget's rows.
        if (S.parseKey(url) == null) com.fahadali.lumora.ui.widget.OnNowWidget.refreshAll(context)
        // Stremio titles: favourites are the account's Library.
        S.parseKey(url)?.let { (type, id) ->
            val ch = channels.byUrl(playlistId, url) ?: title
            val stremio = stremioFor(playlistId)
            stremio.pushLibrary(type, id, ch?.name.orEmpty(), ch?.logo, favorite)
            // Signed in, this one goes to the account (or waits to): a removal made there later
            // may take it out here. One added while signed out is pushed at the next sync instead.
            val signedIn = stremio.accountEmail != null
            val stored = libraryConfirmed(playlistId)
            // Signed in and never kept yet: the first sync seeds it from the account (this one is
            // in its Library by then, or still pending). Signed out: none are the account's yet.
            if (stored != null || !signedIn) {
                val known = stored.orEmpty()
                val next = if (favorite && signedIn) known + url else known - url
                if (stored == null || next != known) writeLibraryConfirmed(playlistId, next)
            }
        }
    }

    suspend fun isFavorite(playlistId: Long, url: String) = channels.isFavorite(playlistId, url)

    // ── Watch progress ──

    /**
     * Where to pick [ch] up again: a film's own resume point, or a show's last episode in Continue
     * watching (null: nothing started, or an Up-next entry that was never played).
     */
    suspend fun resumeFor(ch: ChannelEntity): WatchProgressEntity? {
        val owner = ownerOf(ch.playlistId)
        val p = if (ch.kind == Kind.SERIES) progress.latestFor(owner, ch.id) else progress.get(owner, ch.url)
        return p?.takeIf { it.durationMs > 0 && it.positionMs > 0 }
    }

    /** A title's resume point in [playlistId] (its playlist or Stremio profile: each keeps its own). */
    suspend fun progressFor(playlistId: Long, url: String) = progress.get(ownerOf(playlistId), url)

    /**
     * In chunks: SQLite before Android 11 refuses more than 999 parameters in one statement, so a
     * long-running show (an anime with 1000+ episodes) crashed its details page.
     */
    suspend fun progressFor(playlistId: Long, urls: List<String>) =
        ownerOf(playlistId).let { owner -> urls.chunked(PROGRESS_CHUNK).flatMap { progress.getAll(owner, it) }.associateBy { it.url } }

    /** The playlist / profile in use: what the older url-only calls below mean. */
    private fun activeOwner(): Long = settings.activePlaylistId.takeIf { it > 0 } ?: app.stremioProfiles.lastProfile.coerceAtLeast(0)

    /** A playlist id as given, or the one in use when it isn't known (0 / -1). */
    private fun ownerOf(playlistId: Long): Long = playlistId.takeIf { it > 0 } ?: activeOwner()

    /** The profile in use's row, else the newest of any (an IPTV url lives in one playlist). */
    private fun List<WatchProgressEntity>.forActive(active: Long) =
        firstOrNull { it.playlistId == active } ?: maxByOrNull { it.updatedAt }

    @Deprecated("Resume points are kept per profile: pass the title's playlistId.")
    suspend fun progressFor(url: String): WatchProgressEntity? = progress.getAllProfiles(listOf(url)).forActive(activeOwner())

    @Deprecated("Resume points are kept per profile: pass the title's playlistId.")
    suspend fun progressFor(urls: List<String>): Map<String, WatchProgressEntity> {
        val active = activeOwner()
        return urls.chunked(PROGRESS_CHUNK).flatMap { progress.getAllProfiles(it) }
            .groupBy { it.url }.mapNotNull { (url, rows) -> rows.forActive(active)?.let { url to it } }.toMap()
    }

    fun observeProgressChanges() = progress.observeVersion()

    @Deprecated("Resume points are kept per profile: pass the title's playlistId.")
    suspend fun saveProgress(url: String, positionMs: Long, durationMs: Long, meta: WatchProgressEntity? = null) =
        saveProgress(meta?.playlistId ?: 0, url, positionMs, durationMs, meta)

    /**
     * [playlistId]: the title's playlist or Stremio profile (each keeps its own resume points and
     * ticks). [push] false: here only, not to the Stremio account yet (the TV's place every 10 s).
     * [recordFinish] false (Mark as watched, a tick set by hand): saved to its end without a
     * watch-history entry or a new "last finished" seed, as WatchHistory promises.
     */
    suspend fun saveProgress(
        playlistId: Long,
        url: String,
        positionMs: Long,
        durationMs: Long,
        meta: WatchProgressEntity? = null,
        push: Boolean = true,
        recordFinish: Boolean = true,
    ) {
        val playlistId = ownerOf(playlistId)
        if (push && url.startsWith("stremio:") && durationMs > 0 && settings.prefs.getBoolean(KEY_STREMIO_SYNC, true)) {
            pushStremioProgress(playlistId, url, positionMs, durationMs, meta)
        }
        // Watched to the end (credits): remember it as watched before its resume point goes, and
        // as the profile's last finished film / show (Home's "Because you watched" seed, P1).
        if (durationMs > 0 && positionMs > durationMs * 0.95) {
            app.watchedFor(playlistId).set(url, true)
            if (recordFinish) recordFinished(playlistId, url, meta)
        }
        // 90% in: finished for Trakt / Simkl (once per title per run; only when linked and switched on).
        if (durationMs > 0 && positionMs >= durationMs * 0.9 && url.startsWith("stremio:")) app.trackers.finished(playlistId, url)
        // Finished (or barely started) -> forget it so it doesn't show "Resume".
        if (durationMs <= 0 || positionMs < 30_000 || positionMs > durationMs * 0.95) {
            progress.clear(playlistId, url)
        } else {
            val base = meta ?: progress.get(playlistId, url) ?: WatchProgressEntity(url, 0, 0)
            // A dropped title that plays again is being watched.
            val show = WatchHistory.showKey(url, base.detailsChannelId?.takeIf { it > 0 }?.let { channels.get(it) }?.url)
            takeUp(playlistId, show ?: url)
            progress.save(
                base.copy(
                    url = url,
                    playlistId = playlistId,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    /** Put a removed Continue-watching entry back exactly as it was (Undo). */
    suspend fun restoreProgress(p: WatchProgressEntity) = progress.save(p)

    /**
     * "Remove from Continue watching" that sticks (R1-10, B12). Deletes [p]'s resume point and, for
     * an episode, every other resume point of its show in this profile (removing only the newest
     * let an older half-watched episode take its place). A Stremio title is also remembered as
     * removed now, so the Library pull doesn't bring the account's copy back unless it is watched
     * again; signed in with sync on, the account's item goes back to 0:00 too (Stremio's own
     * removal). Hand the snapshot to [undoDismiss] for Undo.
     * Start over and the end of a film keep using [saveProgress]: they never touch the account's state.
     */
    suspend fun dismissContinueWatching(p: WatchProgressEntity): DismissSnapshot {
        val owner = ownerOf(p.playlistId)
        val parsed = Stremio.parseKey(p.url)
        val showId = p.detailsChannelId?.takeIf { it > 0 }
        // The id the episodes are keyed under, and the one the account's item has (the show row's,
        // as pushStremioProgress sends it); the same for nearly every title. Anime episodes have no
        // season ("kitsu:7442:5"): cutting two parts off gave "kitsu", and every anime went.
        val episode = parsed != null && parsed.first == Stremio.TYPE_SERIES && Stremio.showIdOf(parsed.second) != parsed.second
        val ownId = parsed?.second?.let { if (episode) Stremio.showIdOf(it) else it }
        val accountId = if (episode) {
            showId?.let { channels.get(it) }?.url?.let { Stremio.parseKey(it)?.second } ?: ownId
        } else ownId
        val prefix = if (episode && ownId != null) Stremio.key(Stremio.TYPE_SERIES, "$ownId:") else null
        val rows = db.withTransaction {
            val mine = progress.get(owner, p.url) ?: p.copy(playlistId = owner)
            val others = if (showId != null || prefix != null) progress.forShow(owner, showId, prefix) else emptyList()
            progress.clear(owner, p.url)
            if (showId != null || prefix != null) progress.deleteShow(owner, showId, prefix)
            (listOf(mine) + others).distinctBy { it.url }
        }
        val titleKeys = if (parsed == null) emptyList()
        else listOfNotNull(ownId, accountId).distinct().map { Stremio.key(parsed.first, it) }
        val before = LinkedHashMap<String, Long?>()
        if (titleKeys.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val log = readLongMap(KEY_DISMISSED + owner).toMutableMap()
            for (k in titleKeys) {
                before[k] = log[k]
                log[k] = now
            }
            writeLongMap(KEY_DISMISSED + owner, DismissLog.prune(log, now))
            // Stremio's own removal (does nothing when not signed in, sync is off, or the account has no such item).
            val stremio = stremioFor(owner)
            val type = parsed!!.first
            listOfNotNull(accountId, ownId).distinct().forEach { stremio.rewind(type, it) }
        }
        return DismissSnapshot(owner, rows, before)
    }

    /** When [titleKey] was last removed from [playlistId]'s Continue watching ([dismissContinueWatching]); null: not. */
    fun dismissedAt(playlistId: Long, titleKey: String): Long? = readLongMap(KEY_DISMISSED + ownerOf(playlistId))[titleKey]

    /**
     * Undo of [dismissContinueWatching]: every resume point back as it was, the title no longer
     * marked as removed, and (Stremio, sync on) the newest one's place sent to the account again.
     */
    suspend fun undoDismiss(snapshot: DismissSnapshot) {
        db.withTransaction { snapshot.rows.forEach { progress.save(it) } }
        if (snapshot.dismissed.isNotEmpty()) {
            val log = readLongMap(KEY_DISMISSED + snapshot.playlistId).toMutableMap()
            for ((k, was) in snapshot.dismissed) if (was == null) log.remove(k) else log[k] = was
            writeLongMap(KEY_DISMISSED + snapshot.playlistId, log)
        }
        val newest = snapshot.rows.filter { it.durationMs > 0 && it.positionMs > 0 }.maxByOrNull { it.updatedAt } ?: return
        if (newest.url.startsWith("stremio:") && settings.prefs.getBoolean(KEY_STREMIO_SYNC, true)) {
            pushStremioProgress(snapshot.playlistId, newest.url, newest.positionMs, newest.durationMs, newest)
        }
    }

    /**
     * The film and the show this profile finished last (R1-10, P1: Home's "Because you watched"
     * when nothing is in Continue watching). An episode counts as its show. Kept per profile.
     */
    fun lastFinished(playlistId: Long): LastFinished {
        val o = readJson(KEY_LAST_FINISHED + ownerOf(playlistId)) as? JsonObject ?: return LastFinished(null, null)
        return LastFinished(finishedOf(o.get("movie")), finishedOf(o.get("series")))
    }

    private fun finishedOf(e: JsonElement?): FinishedTitle? {
        val o = e as? JsonObject ?: return null
        val key = o.text("key") ?: return null
        val title = o.text("title") ?: return null
        val at = (try { o.get("at")?.asLong } catch (_: Exception) { null }) ?: return null
        return FinishedTitle(key, title, o.text("poster"), at)
    }

    /**
     * Called when [url] was watched to the end (before its resume point goes, so [meta] ?: the
     * stored one still says what it was): remembers it (or its show) as the last finished, and
     * puts it at the front of the profile's watch history (P41).
     */
    private suspend fun recordFinished(owner: Long, url: String, meta: WatchProgressEntity?) {
        try {
            val base = meta ?: progress.get(owner, url)
            val linked = base?.detailsChannelId?.takeIf { it > 0 }?.let { channels.get(it) }
            val parsed = Stremio.parseKey(url)
            val now = System.currentTimeMillis()
            // The show's own poster for the history (an episode's picture is its wide still).
            var showPoster: String? = null
            val (slot, entry) = when {
                parsed != null && parsed.first == Stremio.TYPE_SERIES -> {
                    val showKey = WatchHistory.showKey(url, linked?.url) ?: return
                    val row = linked ?: channels.byUrl(owner, showKey)
                    showPoster = row?.logo?.takeIf { it.isNotBlank() }
                        ?: com.fahadali.lumora.data.stremio.TitleArt.imdbId(showKey)?.let { "$METAHUB_POSTER$it/img" }
                    "series" to FinishedTitle(showKey, row?.name ?: base?.subtitle?.substringBefore(" · ")?.trim().orEmpty(), row?.logo ?: base?.poster, now)
                }
                parsed != null && parsed.first == Stremio.TYPE_MOVIE -> {
                    val row = channels.byUrl(owner, url)
                    "movie" to FinishedTitle(url, base?.title ?: row?.name.orEmpty(), base?.poster ?: row?.logo, now)
                }
                parsed != null -> return
                linked != null && linked.kind == Kind.SERIES -> "series" to FinishedTitle(linked.url, linked.name, linked.logo ?: base?.poster, now)
                else -> {
                    val row = channels.byUrl(owner, url)?.takeIf { it.kind == Kind.MOVIE } ?: return
                    "movie" to FinishedTitle(url, row.name, row.logo ?: base?.poster, now)
                }
            }
            if (entry.title.isBlank()) return
            // The watch history: once per title and episode (the credits save every few seconds).
            val series = slot == "series"
            app.tally.finished(owner, url, series)
            history(owner).record(
                HistoryEntry(
                    key = entry.key,
                    name = entry.title,
                    poster = if (series) showPoster ?: entry.poster else entry.poster,
                    kind = if (series) Kind.SERIES else Kind.MOVIE,
                    lastEpisode = if (series) WatchHistory.episodeLabel(url, base?.title, base?.subtitle) else null,
                    finishedAt = now,
                )
            )
            val key = KEY_LAST_FINISHED + owner
            val o = readJson(key) as? JsonObject ?: JsonObject()
            // The credits save every few seconds: once is enough.
            finishedOf(o.get(slot))?.let { if (it.key == entry.key && now - it.at < FINISHED_RESAVE_MS) return }
            o.add(slot, JsonObject().apply {
                addProperty("key", entry.key)
                addProperty("title", entry.title)
                addProperty("poster", entry.poster)
                addProperty("at", entry.at)
            })
            settings.prefs.edit { putString(key, o.toString()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Only Home's fallback seed is missed; the resume point is still saved / cleared.
            android.util.Log.w("Lumora", "last finished: not recorded", e)
        }
    }

    /** Counts what runs in a player for the profile it belongs to ([WatchTally]); add it as a listener, [WatchTally.Clock.stop] at the end. */
    fun tallyClock(who: () -> Pair<Long, Boolean>?) = WatchTally.Clock(app.tally, android.os.SystemClock::elapsedRealtime) {
        who()?.takeIf { it.first > 0 }?.let { (id, live) -> ownerOf(id) to live }
    }

    // ── Watch history (P41) ──

    /** One per profile for the process (each reads and writes its own file). */
    private val histories = java.util.concurrent.ConcurrentHashMap<Long, WatchHistory>()

    /**
     * What [playlistId]'s profile watched to the end, newest first ([WatchHistory]); its first
     * time, it starts from [lastFinished]'s film and show.
     */
    fun history(playlistId: Long): WatchHistory {
        val owner = ownerOf(playlistId)
        return histories.computeIfAbsent(owner) { id ->
            WatchHistory(historyFile(id), app.appScope, Dispatchers.IO) { WatchHistory.seedFrom(lastFinished(id)) }
        }
    }

    // ── Dropped (2026-12-24): started, and not to be finished ──

    private val droppedLists = java.util.concurrent.ConcurrentHashMap<Long, WatchHistory>()

    /** What [playlistId]'s profile gave up on, newest first (kept as the history is, in a file of its own). */
    fun dropped(playlistId: Long): WatchHistory =
        droppedLists.computeIfAbsent(ownerOf(playlistId)) { id -> WatchHistory(droppedFile(id), app.appScope, Dispatchers.IO) { emptyList() } }

    private fun droppedFile(profileId: Long) = File(File(context.filesDir, "dropped"), "$profileId.json")

    /** What [drop] did, for its Undo. */
    class DropSnapshot internal constructor(internal val dismissed: DismissSnapshot, internal val entry: HistoryEntry, internal val tasteKnew: Boolean)

    /**
     * [p] (called [name]) is dropped: out of Continue watching for good, into the Dropped list, and nothing For you or Pick for me
     * offers again. Playing it again takes it back out ([takeUp]).
     */
    suspend fun drop(p: WatchProgressEntity, name: String): DropSnapshot {
        val owner = ownerOf(p.playlistId)
        val linked = p.detailsChannelId?.takeIf { it > 0 }?.let { channels.get(it) }
        val series = Stremio.parseKey(p.url)?.first == Stremio.TYPE_SERIES || linked?.kind == Kind.SERIES
        val key = (if (series) WatchHistory.showKey(p.url, linked?.url) else null) ?: p.url
        val poster = if (series) {
            linked?.logo?.takeIf { it.isNotBlank() } ?: com.fahadali.lumora.data.stremio.TitleArt.imdbId(key)?.let { "$METAHUB_POSTER$it/img" } ?: p.poster
        } else p.poster
        val entry = HistoryEntry(
            key = key, name = name, poster = poster, kind = if (series) Kind.SERIES else Kind.MOVIE,
            lastEpisode = if (series) WatchHistory.episodeLabel(p.url, p.title, p.subtitle) else null,
            finishedAt = System.currentTimeMillis(),
        )
        val taste = com.fahadali.lumora.data.taste.TasteStore.of(context)
        val tasteKey = tasteKey(key)
        val knew = tasteKey in taste.dismissed(owner)
        val gone = dismissContinueWatching(p)
        dropped(owner).record(entry)
        if (!knew) taste.dismiss(owner, tasteKey)
        return DropSnapshot(gone, entry, knew)
    }

    suspend fun undoDrop(s: DropSnapshot) {
        dropped(s.dismissed.playlistId).remove(s.entry.key)
        if (!s.tasteKnew) com.fahadali.lumora.data.taste.TasteStore.of(context).undo(s.dismissed.playlistId, tasteKey(s.entry.key))
        undoDismiss(s.dismissed)
    }

    /** [key] is watched after all (it plays again, or the list was told so). */
    fun takeUp(playlistId: Long, key: String) {
        val owner = ownerOf(playlistId)
        val list = dropped(owner)
        if (list.ready.value && list.entries.value.none { it.key == key }) return
        if (list.entries.value.any { it.key == key }) com.fahadali.lumora.data.taste.TasteStore.of(context).undo(owner, tasteKey(key))
        list.remove(key)
    }

    /** [takeUp]'s Undo: [e] is dropped again. */
    fun dropAgain(playlistId: Long, e: HistoryEntry) {
        val owner = ownerOf(playlistId)
        dropped(owner).record(e)
        com.fahadali.lumora.data.taste.TasteStore.of(context).dismiss(owner, tasteKey(e.key))
    }

    /** Where every film and series of [playlistId]'s My List stands ([ListStates]), by its url. */
    fun observeListStates(playlistId: Long): Flow<Map<String, ListState>> = combine(
        combine(observeMyList(playlistId, Kind.MOVIE), observeMyList(playlistId, Kind.SERIES)) { films, shows -> films + shows },
        progress.observeContinueWatching(playlistId, CONTINUE_SCAN),
        app.watchedFor(playlistId).keys,
        dropped(playlistId).entries,
        app.listStates.version,
    ) { titles, resume, watched, gone, _ ->
        val marks = app.listStates.of(ownerOf(playlistId))
        val ticks = ListStates.ticks(watched)
        val played = ListStates.Companion.Played(resume)
        val out = gone.mapTo(HashSet()) { it.key }
        titles.associate { ch ->
            val n = ticks[ch.url] ?: 0
            val at = played.at(ch.url, ch.id)
            // (An episode list is only read for a show that could be seen to its end.)
            val whole = n > 0 && at == null && (ch.kind != Kind.SERIES || seenWhole(playlistId, ch.url, watched))
            ch.url to ListStates.state(marks[ch.url], ch.url in out, at, n, whole)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /** Every episode of [show] that is out is ticked, by the episode list kept here (none kept: no). */
    private suspend fun seenWhole(playlistId: Long, show: String, watched: Set<String>): Boolean {
        val (type, id) = Stremio.parseKey(show) ?: return false
        val now = System.currentTimeMillis()
        val out = app.stremioFor(playlistId).savedMeta(type, id)?.videos.orEmpty()
            .filter { v -> v.season > 0 && !com.fahadali.lumora.data.AirDates.upcoming(com.fahadali.lumora.data.AirDates.parse(v.released), now) }
        return out.isNotEmpty() && out.all { Stremio.key(Stremio.TYPE_SERIES, it.id) in watched }
    }

    /** [ch] of My List put into [state] by hand; it stays there until it is watched on. */
    suspend fun setListState(ch: ChannelEntity, state: ListState) = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val owner = ownerOf(ch.playlistId)
        val gone = dropped(owner).loaded().any { it.key == ch.url }
        if (state == ListState.DROPPED) {
            app.listStates.set(owner, ch.url, null)
            if (gone) return@withContext
            val name = com.fahadali.lumora.ui.common.Titles.clean(ch.name)
            val started = progress.allFor(owner).filter { (com.fahadali.lumora.data.stremio.EpisodeFeed.showKeyOf(it.url) ?: it.url) == ch.url }.maxByOrNull { it.updatedAt }
            if (started != null) drop(started, name)
            else dropAgain(owner, HistoryEntry(key = ch.url, name = name, poster = ch.logo, kind = ch.kind, lastEpisode = null, finishedAt = System.currentTimeMillis()))
            return@withContext
        }
        if (gone) takeUp(owner, ch.url)
        val ticks = ListStates.ticks(app.watchedFor(ch.playlistId).keys.value)[ch.url] ?: 0
        app.listStates.set(owner, ch.url, ListStates.Marked(state, System.currentTimeMillis(), ticks))
    }

    private fun tasteKey(key: String) = com.fahadali.lumora.data.stremio.Related.titleKey(key) ?: key

    private fun historyFile(profileId: Long) = File(File(context.filesDir, "history"), "$profileId.json")

    /**
     * "Up next": after finishing an episode, put the next one in Continue watching at 0:00
     * (durationMs = 0 marks it as not started yet).
     */
    suspend fun saveUpNext(meta: WatchProgressEntity) =
        progress.save(meta.copy(positionMs = 0, durationMs = 0, updatedAt = System.currentTimeMillis()))

    /** Mirrors a Stremio resume point to the account (episodes are stored on their series). */
    private suspend fun pushStremioProgress(playlistId: Long, url: String, positionMs: Long, durationMs: Long, meta: WatchProgressEntity?) {
        val (type, id) = com.fahadali.lumora.data.stremio.Stremio.parseKey(url) ?: return
        val stremio = stremioFor(playlistId)
        val finished = positionMs > durationMs * 0.95
        val offset = if (finished) 0 else positionMs
        val series = meta?.detailsChannelId?.let { channels.get(it) }
        if (type == com.fahadali.lumora.data.stremio.Stremio.TYPE_SERIES && id.count { it == ':' } >= 2) {
            val seriesId = series?.url?.let { com.fahadali.lumora.data.stremio.Stremio.parseKey(it)?.second }
                ?: com.fahadali.lumora.data.stremio.Stremio.showIdOf(id).takeIf { it != id }
                ?: id.substringBeforeLast(':').substringBeforeLast(':')
            val name = series?.name ?: meta?.subtitle?.substringBefore(" · ").orEmpty()
            stremio.pushProgress(type, seriesId, name, series?.logo ?: meta?.poster, id, offset, durationMs)
        } else {
            stremio.pushProgress(type, id, meta?.title.orEmpty(), meta?.poster, null, offset, durationMs)
        }
    }

    /**
     * Signed in to Stremio: the account's Library and My List here are merged both ways (R1-10,
     * B13, [LibraryMerge]), and its continue-watching state becomes resume points here (newer side
     * wins), so a reinstall picks up where you were. A title removed from Continue watching here
     * stays out unless it was watched again since ([DismissLog]).
     */
    private suspend fun pullStremioLibrary(playlist: PlaylistEntity, unlessWithinMs: Long = 0) = pullLock.withLock {
        // Asked a moment ago (the swipe that started this refresh did): the same answer again helps nobody.
        accountIn.value[playlist.id]?.let { if (android.os.SystemClock.elapsedRealtime() - it < unlessWithinMs) return@withLock }
        caughtUpAt[playlist.id] = android.os.SystemClock.elapsedRealtime()
        pullStremioLibraryNow(playlist)
    }

    private val pullLock = Mutex()
    private val caughtUpAt = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    /**
     * When each profile's Stremio account last answered and Continue watching / My List took it in (elapsed realtime). A pull's
     * indicator goes by it: the catalogs behind it may take many seconds more.
     */
    val accountIn = kotlinx.coroutines.flow.MutableStateFlow<Map<Long, Long>>(emptyMap())

    /**
     * What was watched on another device, as the app comes to the front (the owner, 2026-12-25: films watched on the TV weren't in
     * Continue watching): it used to arrive only with a whole refresh of the catalogs, hours apart. The profile in use, signed in
     * and filled once already; at most once in [CATCH_UP_MS].
     */
    suspend fun catchUp() {
        val p = playlists.get(activeOwner())?.takeIf { it.isStremio && it.updatedAt > 0 } ?: return
        val last = caughtUpAt[p.id]
        if (last != null && android.os.SystemClock.elapsedRealtime() - last < CATCH_UP_MS) return
        pullStremioLibrary(p)
    }

    /**
     * A swipe down asks the account itself, beside the refresh: a second swipe's refresh runs AFTER the first one's, with all its
     * catalogs. True when the account answered; false signed out, offline or not filled yet (the refresh does it all then).
     */
    suspend fun askAccount(playlistId: Long): Boolean {
        val p = playlists.get(playlistId)?.takeIf { it.isStremio && it.updatedAt > 0 } ?: return false
        val asked = android.os.SystemClock.elapsedRealtime()
        withContext(Dispatchers.IO) { pullStremioLibrary(p) }
        return (accountIn.value[p.id] ?: -1L) >= asked
    }

    private suspend fun pullStremioLibraryNow(playlist: PlaylistEntity) {
        val stremio = stremioFor(playlist.id)
        if (stremio.accountEmail == null) return
        val entries = try {
            // Changes made here that never reached the account go first: the pull would undo them.
            stremio.replayPendingLibrary()
            stremio.pullLibrary()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Lumora", "Stremio library pull failed", e)
            return
        }
        val syncProgress = settings.prefs.getBoolean(KEY_STREMIO_SYNC, true)
        val S = Stremio

        // ── My List <-> the account's Library ──
        val local = channels.favoritesFor(playlist.id).filter { S.parseKey(it.url) != null }.associate { it.url to it.addedAt }
        val pending = stremio.pendingLibrary()
        // Never kept yet (the first sync since it was): the favourites the account has in its
        // Library, or really removed there. Not one only WATCHED there (removed + temp looks like a
        // removal) or missing: added while signed out, or a push that failed back when failures
        // weren't kept, it never got there. Counted as the account's, it was quietly taken out of
        // My List; unconfirmed, it is pushed.
        val confirmed = libraryConfirmed(playlist.id) ?: run {
            val known = entries.filter { it.inLibrary || (it.removed && !it.temp) }.mapTo(HashSet()) { S.key(it.type, it.id) }
            local.keys.filterTo(HashSet<String>()) { it in known }
        }
        val plan = LibraryMerge.plan(
            local = local,
            account = entries.map { AccountTitle(S.key(it.type, it.id), it.inLibrary, it.removed, it.mtimeMs, it.ctimeMs) },
            pending = pending,
            now = System.currentTimeMillis(),
            confirmed = confirmed,
        )
        // Library titles that aren't in any catalog still need a row so favourites can show them.
        val missing = entries.filter { e ->
            val key = S.key(e.type, e.id)
            e.inLibrary && pending[key] != false && channels.byUrl(playlist.id, key) == null
        }.distinctBy { S.key(it.type, it.id) }
        if (missing.isNotEmpty()) channels.insertAll(missing.mapIndexed { i, e ->
            ChannelEntity(
                playlistId = playlist.id, position = Int.MAX_VALUE - missing.size + i, name = e.name,
                groupTitle = STREMIO_LIBRARY_GROUP, logo = e.poster, url = S.key(e.type, e.id),
                kind = if (e.type == S.TYPE_SERIES) Kind.SERIES else Kind.MOVIE,
            )
        })
        // Dated as in the account, so My List's newest-first order matches Stremio's. A favourite
        // already here keeps its own date (the insert ignores it).
        for ((key, at) in plan.add) channels.addFavorite(FavoriteEntity(playlist.id, key, at))
        for (key in plan.remove) channels.removeFavorite(playlist.id, key)
        settings.prefs.edit { putInt(KEY_LIBRARY_REMOVALS + playlist.id, plan.remove.size) }
        for (key in plan.push) {
            val (type, id) = S.parseKey(key) ?: continue
            val ch = channels.byUrl(playlist.id, key)
            stremio.pushLibrary(type, id, ch?.name.orEmpty(), ch?.logo, true)
        }
        // What the account now has of My List: in its Library, sent to it, or taken from it.
        val inLibrary = entries.filter { it.inLibrary }.mapTo(HashSet()) { S.key(it.type, it.id) }
        val localAfter = (local.keys - plan.remove.toSet()) + plan.add.keys
        writeLibraryConfirmed(playlist.id, localAfter.filterTo(HashSet<String>()) { it in confirmed || it in inLibrary || it in plan.push || it in plan.add })

        // ── Removed from Continue watching (or finished) on another device (B12) ──
        if (syncProgress) dropRemoteDismissed(playlist.id, entries)

        // ── Continue watching ──
        val dismissed = readLongMap(KEY_DISMISSED + playlist.id)
        for (e in entries) {
            if (!syncProgress || e.offsetMs < 30_000 || e.durationMs <= 0) continue
            val titleKey = S.key(e.type, e.id)
            // Removed here, and not watched again since (anywhere).
            if (DismissLog.skips(e.lastWatched, dismissed[titleKey])) continue
            val episode = e.type == S.TYPE_SERIES && e.videoId != null && e.videoId != e.id
            val key = if (episode) S.key(S.TYPE_SERIES, e.videoId!!) else titleKey
            val mine = progress.get(playlist.id, key)
            if (mine != null && mine.updatedAt >= e.lastWatched) continue
            val parts = e.videoId?.split(':').orEmpty()
            val season = parts.getOrNull(parts.size - 2)?.toIntOrNull()
            val number = parts.lastOrNull()?.toIntOrNull()
            progress.save(
                WatchProgressEntity(
                    url = key, positionMs = e.offsetMs, durationMs = e.durationMs,
                    updatedAt = e.lastWatched.takeIf { it > 0 } ?: System.currentTimeMillis(),
                    playlistId = playlist.id,
                    title = if (episode && season != null && number != null) context.getString(com.fahadali.lumora.R.string.episode_short, season, number) else e.name,
                    subtitle = if (episode && season != null) "${e.name} · ${context.getString(com.fahadali.lumora.R.string.season_n, season)}" else null,
                    poster = e.poster,
                    detailsChannelId = channels.byUrl(playlist.id, titleKey)?.id,
                )
            )
        }
        val now = android.os.SystemClock.elapsedRealtime()
        while (true) { val was = accountIn.value; if (accountIn.compareAndSet(was, was + (playlist.id to now))) break }
    }

    /**
     * B12, the other way round: a title taken out of Continue watching on another device is
     * rewound to 0:00 in the account (Stremio's own removal; finishing it there does the same), and
     * the pull below skips entries under 30 s, so the resume point here stayed. Here this profile's
     * PLAYED resume points of such a title go ([DismissLog.remoteDismissedRows]: the film's, or
     * every episode of the show; an Up next row stays) when the account changed after all of them
     * were saved and had heard of the newest (its lastWatched: progress that never reached it,
     * watched signed out or offline, is newer than anything it knows). A title removed from the
     * Library there (a tombstone) is My List's business, not this. Never fails the pull.
     */
    private suspend fun dropRemoteDismissed(playlistId: Long, entries: List<StremioRepository.LibraryEntry>) {
        val candidates = entries.filter { e ->
            e.mtimeMs != null && e.offsetMs < DismissLog.BARELY_STARTED_MS && !(e.removed && !e.temp) &&
                (e.type == Stremio.TYPE_MOVIE || e.type == Stremio.TYPE_SERIES)
        }
        if (candidates.isEmpty()) return
        try {
            val local = progress.allFor(playlistId).filter { it.url.startsWith("stremio:") }
            if (local.none { it.positionMs > 0 }) return
            // The show rows episodes are linked to: their url is the show's key, whatever the episodes' ids.
            val showUrl = HashMap<Long, String>()
            local.mapNotNull { it.detailsChannelId?.takeIf { id -> id > 0 } }.distinct().chunked(PROGRESS_CHUNK).forEach { ids ->
                for (c in channels.byIds(ids)) showUrl[c.id] = c.url
            }
            var dropped = 0
            for (e in candidates) {
                val mtime = e.mtimeMs ?: continue
                val titleKey = Stremio.key(e.type, e.id)
                val rows = if (e.type == Stremio.TYPE_SERIES) {
                    val prefixes = listOfNotNull(e.id, e.videoId?.let { Stremio.showIdOf(it) })
                        .distinct().map { Stremio.key(Stremio.TYPE_SERIES, "$it:") }
                    local.filter { r ->
                        r.url == titleKey || prefixes.any { r.url.startsWith(it) } || r.detailsChannelId?.let { showUrl[it] } == titleKey
                    }
                } else {
                    local.filter { it.url == titleKey }
                }
                val urls = DismissLog.remoteDismissedRows(rows, e.offsetMs, mtime, e.lastWatched)
                if (urls.isEmpty()) continue
                for (part in urls.chunked(PROGRESS_CHUNK)) dropped += progress.deletePlayedBefore(playlistId, part, mtime - DismissLog.SLACK_MS)
            }
            if (dropped > 0) android.util.Log.i("Lumora", "Stremio library: $dropped resume points removed on another device")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Lumora", "Stremio library: remote removals not checked", e)
        }
    }

    /**
     * My List titles known to be the account's too ([LibraryMerge.plan]'s `confirmed`); null: never
     * kept yet. Then: signed out, none (they go up at the first sync after signing in, see
     * [setFavorite]); signed in, the first sync seeds it from what the account has
     * ([pullStremioLibrary]). Every favourite counted as the account's let a title only watched
     * there take one made here before signing in out of My List.
     */
    private fun libraryConfirmed(playlistId: Long): Set<String>? =
        settings.prefs.getStringSet(KEY_LIBRARY_CONFIRMED + playlistId, null)?.toSet()

    private fun writeLibraryConfirmed(playlistId: Long, keys: Set<String>) =
        settings.prefs.edit { putStringSet(KEY_LIBRARY_CONFIRMED + playlistId, HashSet(keys)) }

    // ── Playlists ──

    /**
     * A guide (XMLTV) address of the user's own, or several separated by commas; blank clears it.
     * True: it changed (the guide wants downloading again).
     */
    suspend fun setEpgOverride(id: Long, url: String?): Boolean {
        val value = url?.trim()?.ifBlank { null }
        if (playlists.get(id)?.epgOverride == value) return false
        playlists.setEpgOverride(id, value)
        return true
    }

    suspend fun addPlaylist(name: String, source: String, userAgent: String?): Long =
        playlists.insert(PlaylistEntity(name = name, source = source, userAgent = userAgent?.ifBlank { null }))

    suspend fun addXtream(name: String, baseUrl: String, user: String, pass: String, userAgent: String?): Long =
        playlists.insert(
            PlaylistEntity(
                name = name,
                source = baseUrl,
                userAgent = userAgent?.ifBlank { null },
                xtreamUser = user,
                xtreamPass = pass,
            )
        )

    suspend fun deletePlaylist(id: Long) {
        playlists.delete(id)
        // Its own titles' facts go with it (the Stremio titles' are every profile's, owner 0).
        try {
            app.facts.forget(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Lumora", "facts of playlist $id not removed (the next prune takes them)", e)
        }
        // Its watch history goes with it (P41).
        withContext(Dispatchers.IO) {
            val history = histories.remove(id)
            if (history != null) history.delete() else historyFile(id).delete()
            val gaveUp = droppedLists.remove(id)
            if (gaveUp != null) gaveUp.delete() else droppedFile(id).delete()
            app.tally.forget(id)
        }
    }

    suspend fun purgePlaceholders() = channels.deletePlaceholders()

    private val app get() = context.applicationContext as com.fahadali.lumora.LumoraApp
    private fun stremioFor(playlistId: Long) = app.stremioFor(playlistId)

    /** Stremio profiles (playlist rows of the Stremio source), oldest first. */
    suspend fun stremioProfiles(): List<PlaylistEntity> = playlists.getAll().filter { it.isStremio }

    /** At least one Stremio profile exists (created the first time Stremio is picked). */
    suspend fun ensureStremioPlaylist(): PlaylistEntity =
        stremioProfiles().firstOrNull() ?: createStremioProfile(context.getString(com.fahadali.lumora.R.string.profile_default_name))

    suspend fun createStremioProfile(name: String): PlaylistEntity {
        val existing = stremioProfiles()
        // The first profile keeps the plain source key; later ones get a unique suffix.
        val source = if (existing.isEmpty()) PlaylistEntity.STREMIO_SOURCE else "${PlaylistEntity.STREMIO_SOURCE}/${System.currentTimeMillis()}"
        val id = playlists.insert(PlaylistEntity(name = name, source = source))
        return playlists.get(id)!!
    }

    suspend fun renamePlaylist(id: Long, name: String) {
        playlists.get(id)?.let { playlists.update(it.copy(name = name)) }
    }

    /** Saves edited fields. Returns true when the source/login changed and a refresh is needed. */
    suspend fun editPlaylist(
        id: Long,
        name: String,
        source: String,
        userAgent: String?,
        xtreamUser: String?,
        xtreamPass: String?,
    ): Boolean {
        val old = playlists.get(id) ?: return false
        val updated = old.copy(
            name = name,
            source = source,
            userAgent = userAgent?.ifBlank { null },
            xtreamUser = xtreamUser ?: old.xtreamUser,
            xtreamPass = xtreamPass ?: old.xtreamPass,
        )
        playlists.update(updated)
        return updated.source != old.source || updated.xtreamUser != old.xtreamUser ||
            updated.xtreamPass != old.xtreamPass || updated.userAgent != old.userAgent
    }

    fun xtreamClient(playlist: PlaylistEntity): XtreamClient? {
        if (!playlist.isXtream) return null
        return XtreamClient(
            http,
            playlist.source.toHttpUrl(),
            playlist.xtreamUser!!,
            playlist.xtreamPass!!,
            playlist.userAgent ?: DEFAULT_USER_AGENT,
        )
    }

    /** Re-imports the playlist, replacing its channels. Returns the number of items imported. */
    suspend fun refresh(playlistId: Long): Int = withContext(Dispatchers.IO) {
        var playlist = playlists.get(playlistId) ?: error("Playlist $playlistId not found")
        // Playlists added as an Xtream get.php link move over to the full API. Those three
        // columns only: a refresh never writes the whole row back (a rename made meanwhile was lost).
        if (!playlist.isXtream) {
            Xtream.credentialsFromGetPhp(playlist.source)?.let { (base, user, pass) ->
                playlist = playlist.copy(source = base.toString(), xtreamUser = user, xtreamPass = pass)
                playlists.upgradeToXtream(playlist.id, playlist.source, user, pass)
            }
        }
        val started = PerfLog.now()
        suspend fun load(): Int = when {
            playlist.isStremio -> refreshStremio(playlist)
            playlist.isXtream -> refreshXtream(playlist)
            else -> refreshM3u(playlist)
        }
        val count = try {
            try {
                load()
            } catch (e: IOException) {
                // "https://" on a port that only speaks http: once, for a playlist that never loaded.
                val plain = if (playlist.isStremio) null
                else com.fahadali.lumora.data.xtream.PlainHttp.instead(playlist.source, e, everLoaded = playlist.updatedAt > 0L)
                playlist = playlist.copy(source = plain?.toString() ?: throw e)
                load().also { playlists.setSource(playlist.id, playlist.source) }
            }
        } catch (e: Exception) {
            val said = if (e is com.fahadali.lumora.data.xtream.WebPageAnswer) {
                IOException(context.getString(com.fahadali.lumora.R.string.playlist_error_web_page), e)
            } else e
            playlists.setError(playlistId, said.message ?: said.javaClass.simpleName)
            throw said
        }
        val type = if (playlist.isStremio) "stremio" else if (playlist.isXtream) "xtream" else "m3u"
        PerfLog.log("refresh $playlistId ($type): $count rows in ${PerfLog.now() - started} ms")
        pruneFactsLater()
        count
    }

    /** After a refresh: facts nothing lists any more go (at most once a day, behind; FactsStore.prune). */
    private fun pruneFactsLater() {
        app.appScope.launch(Dispatchers.IO) {
            try {
                app.facts.prune(System.currentTimeMillis())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "facts: prune failed (the next refresh tries again)", e)
            }
        }
    }

    /**
     * [rows] with their [ChannelEntity.titleKey] (P33): an IPTV playlist's films and series get
     * [TitleKey.of] their name, the key Search groups by; live channels none. Worked out on every
     * core: the rules cost ~10-40 µs a name and a provider's list can hold 100k titles, inside the
     * import's transaction.
     */
    private suspend fun withTitleKeys(provider: List<ChannelEntity>): List<ChannelEntity> {
        val named = provider.firstOrNull()?.let { app.channelNames.of(it.playlistId) }.orEmpty()
        val rows = if (named.isEmpty()) provider else provider.map { r -> named[r.url]?.let { r.copy(name = it) } ?: r }
        if (rows.none { it.kind == Kind.MOVIE || it.kind == Kind.SERIES }) return rows.toList()
        return kotlinx.coroutines.coroutineScope {
            rows.chunked(TITLE_KEY_CHUNK).map { part ->
                async(Dispatchers.Default) {
                    part.map { r -> if (r.kind == Kind.MOVIE || r.kind == Kind.SERIES) r.copy(titleKey = TitleKey.of(r.name)) else r }
                }
            }.awaitAll().flatten()
        }
    }

    // ── M3U ──

    private suspend fun refreshM3u(playlist: PlaylistEntity): Int {
        val tmp = File.createTempFile("playlist_", ".m3u", context.cacheDir)
        try {
            ImportProgress.at(playlist.id, ImportProgress.Step(null))
            openSource(playlist).use { input ->
                tmp.outputStream().use { ImportProgress.copy(input, it) { n -> ImportProgress.at(playlist.id, ImportProgress.Step(null, bytes = n)) } }
            }
            val size = tmp.length().coerceAtLeast(1L).toFloat()

            var count = 0
            var epgUrl: String? = null
            val saver = ListSaver.of(db, playlist.id)
            val leftOut = app.listParts.leftOut(playlist.id)
            val batch = ArrayList<ChannelEntity>(BATCH)
            val read = ImportProgress.Counted(tmp.inputStream())
            decode(read).bufferedReader().use { reader ->
                // Every url-tvg the header names (only the first was kept).
                val cursor = M3uParser().open(reader) { epgUrl = it.epgUrls.joinToString(",").ifEmpty { null } }
                while (true) {
                    val entry = cursor.next() ?: break
                    val row = entry.toEntity(playlist.id, count)
                    if (row.kind in leftOut) continue
                    count++
                    batch += row
                    if (batch.size >= BATCH) {
                        saver.save(withTitleKeys(batch))
                        batch.clear()
                        ImportProgress.at(playlist.id, ImportProgress.Step(null, saved = count, fraction = read.bytes / size))
                    }
                }
            }
            if (count == 0) throw IOException(context.getString(com.fahadali.lumora.R.string.playlist_no_channels))
            saver.save(withTitleKeys(batch))
            // Resume points whose title's row goes point at the one that stands for it now.
            val refs = progress.detailsRefs(playlist.id)
            saver.dropGone()
            db.withTransaction {
                for (ref in refs) progress.setDetails(ref.progressPlaylistId, ref.progressUrl, channels.byUrl(playlist.id, ref.channelUrl)?.id)
                // Only what this refresh learned: a rename or a user-agent change made while it
                // ran has to survive it.
                playlists.updateAfterRefresh(playlist.id, count, System.currentTimeMillis(), epgUrl)
            }
            return count
        } finally {
            ImportProgress.over(playlist.id)
            tmp.delete()
        }
    }

    private fun openSource(playlist: PlaylistEntity): InputStream {
        if (playlist.isLocalFile) {
            return context.contentResolver.openInputStream(Uri.parse(playlist.source))
                ?: throw IOException("Can't open ${playlist.source}")
        }
        val request = Request.Builder()
            .url(playlist.source)
            .header("User-Agent", playlist.userAgent ?: DEFAULT_USER_AGENT)
            .build()
        val response = http.newCall(request).execute()
        if (!response.isSuccessful) {
            val body = runCatching { response.peekBody(2048).string() }.getOrDefault("")
            response.close()
            val msg = XtreamParser.errorMessage(body)
            throw IOException(if (msg != null) "$msg (HTTP ${response.code})" else "HTTP ${response.code}")
        }
        com.fahadali.lumora.data.xtream.WebPageAnswer.check(response)
        return response.body?.byteStream() ?: throw IOException("Empty response")
    }

    /** Handles .m3u.gz files and servers that send gzip without Content-Encoding. */
    private fun decode(raw: InputStream): InputStream {
        val buffered = BufferedInputStream(raw)
        buffered.mark(2)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        return if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(buffered) else buffered
    }

    private fun M3uEntry.toEntity(playlistId: Long, position: Int) = ChannelEntity(
        playlistId = playlistId,
        position = position,
        name = name,
        groupTitle = group?.ifBlank { null } ?: UNCATEGORIZED,
        logo = logo,
        tvgId = tvgId,
        url = url,
        userAgent = userAgent,
        referrer = referrer,
        headers = headers.takeIf { it.isNotEmpty() }
            ?.entries?.joinToString("\n") { "${it.key}: ${it.value}" },
        drmType = drmType,
        drmKey = drmKey,
        manifestType = manifestType,
        catchup = catchup,
        catchupSource = catchupSource,
        catchupDays = catchupDays,
        kind = kindFromUrl(url),
    )

    // ── Xtream ──

    private suspend fun refreshXtream(playlist: PlaylistEntity): Int {
        val client = xtreamClient(playlist)!!
        val account = client.account()
        // Prefer MPEG-TS for live; fall back to HLS if the line doesn't allow ts.
        val allowed = account.allowedOutputs
        val liveExt = when {
            settings.liveFormat != "auto" && (allowed.isEmpty() || settings.liveFormat in allowed) -> settings.liveFormat
            allowed.isEmpty() || "ts" in allowed -> "ts"
            "m3u8" in allowed -> "m3u8"
            else -> allowed.first()
        }

        val dir = File(context.cacheDir, "xtream_${playlist.id}").apply { mkdirs() }
        val sections = listOf(
            Triple(Kind.LIVE, ACTION_LIVE_CATEGORIES, ACTION_LIVE_STREAMS),
            Triple(Kind.MOVIE, ACTION_VOD_CATEGORIES, ACTION_VOD_STREAMS),
            Triple(Kind.SERIES, ACTION_SERIES_CATEGORIES, ACTION_SERIES),
        ).filter { (kind, _, _) -> app.listParts.loads(playlist.id, kind) }
        try {
            // Download everything first; a slow server must not hold the DB transaction open.
            for ((kind, catAction, listAction) in sections) {
                client.downloadTo(catAction, File(dir, "$kind.cat.json"))
                ImportProgress.at(playlist.id, ImportProgress.Step(kind))
                client.downloadTo(listAction, File(dir, "$kind.json")) { n -> ImportProgress.at(playlist.id, ImportProgress.Step(kind, bytes = n)) }
            }

            var total = 0
            // How far the saving is: what was read of the three lists together.
            val size = sections.sumOf { (kind, _, _) -> File(dir, "$kind.json").length() }.coerceAtLeast(1L).toFloat()
            var before = 0L
            // The lists (films, series) whose items say more than a name: their facts are kept after.
            val factsKinds = HashSet<String>()
            val saver = ListSaver.of(db, playlist.id)
            for ((kind, _, _) in sections) {
                val categories = File(dir, "$kind.cat.json").reader().use { XtreamParser.parseCategories(it) }
                val rank = categories.keys.withIndex().associate { (i, id) -> id to i }
                val perCategory = HashMap<String?, Int>()
                val batch = ArrayList<ChannelEntity>(BATCH)
                val read = ImportProgress.Counted(File(dir, "$kind.json").inputStream())
                read.bufferedReader().use { reader ->
                    val cursor = XtreamParser.StreamCursor(reader, kind)
                    while (true) {
                        val s = cursor.next() ?: break
                        val r = rank[s.categoryId] ?: categories.size
                        val local = perCategory.merge(s.categoryId, 1, Int::plus)!!
                        batch += s.toEntity(
                            playlistId = playlist.id,
                            // Keep the server's category order, then item order inside each.
                            position = r * CATEGORY_STRIDE + local,
                            group = categories[s.categoryId] ?: UNCATEGORIZED,
                            client = client,
                            liveExt = liveExt,
                        )
                        total++
                        if (kind != Kind.LIVE && s.hasFacts) factsKinds += kind
                        if (batch.size >= BATCH) {
                            saver.save(withTitleKeys(batch))
                            batch.clear()
                            ImportProgress.at(playlist.id, ImportProgress.Step(kind, saved = total, fraction = (before + read.bytes) / size))
                        }
                    }
                }
                saver.save(withTitleKeys(batch))
                before += read.bytes
            }
            if (total == 0) throw IOException(context.getString(com.fahadali.lumora.R.string.xtream_no_channels))
            // Resume points whose title's row goes point at the one that stands for it now.
            val refs = progress.detailsRefs(playlist.id)
            saver.dropGone()
            db.withTransaction {
                for (ref in refs) progress.setDetails(ref.progressPlaylistId, ref.progressUrl, channels.byUrl(playlist.id, ref.channelUrl)?.id)
                // Only what this refresh learned (see updateAfterRefresh): a password changed
                // mid-refresh used to be reverted to the one the refresh started with.
                playlists.updateAfterRefresh(playlist.id, total, System.currentTimeMillis())
                playlists.updateXtreamAccount(
                    playlist.id, account.expiresAt, account.maxConnections, account.status, account.serverTimezone,
                )
            }
            // Committed: what the lists said about the titles is kept as facts, behind (B5).
            if (factsKinds.isNotEmpty()) keepXtreamFacts(playlist.id, client, dir, factsKinds)
            return total
        } finally {
            ImportProgress.over(playlist.id)
            dir.deleteRecursively()
        }
    }

    /**
     * The facts of an Xtream refresh's films and series (plot, genres, year, cast, directors,
     * runtime, DEPTH_LIST), written behind on the app's scope so the refresh doesn't wait for them,
     * and never a reason for it to fail. Read again from the lists just downloaded (moved out of
     * the refresh's folder first): holding every item's plot until the import committed would
     * weigh tens of MB for a big provider. Written [FACTS_BATCH] at a time; only what changed is
     * written (FactsStore.put), so the next refresh writes next to nothing.
     */
    private fun keepXtreamFacts(playlistId: Long, client: XtreamClient, dir: File, kinds: Set<String>) {
        val cache = context.cacheDir
        val prefix = "xtream_facts_${playlistId}_"
        // A folder left by a run that was killed half way.
        cache.listFiles()?.filter { it.name.startsWith(prefix) && System.currentTimeMillis() - it.lastModified() > STALE_FACTS_MS }
            ?.forEach { it.deleteRecursively() }
        val keep = File(cache, prefix + System.nanoTime())
        val files = try {
            if (!keep.mkdirs()) throw IOException("can't make $keep")
            kinds.mapNotNull { kind ->
                val from = File(dir, "$kind.json").takeIf { it.exists() } ?: return@mapNotNull null
                val to = File(keep, "$kind.json")
                java.nio.file.Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                kind to to
            }
        } catch (e: Exception) {
            keep.deleteRecursively()
            android.util.Log.w("Lumora", "xtream facts: not kept this refresh", e)
            return
        }
        app.appScope.launch(Dispatchers.IO) {
            val started = PerfLog.now()
            var count = 0
            try {
                for ((kind, file) in files) {
                    file.bufferedReader().use { reader ->
                        val cursor = XtreamParser.StreamCursor(reader, kind)
                        val now = System.currentTimeMillis()
                        val batch = ArrayList<TitleFacts>(FACTS_BATCH)
                        while (true) {
                            val s = cursor.next() ?: break
                            if (!s.hasFacts) continue
                            // The row's own url, as the import made it (XtreamStream.toEntity).
                            val url = if (kind == Kind.MOVIE) client.movieUrl(s.id, s.containerExt) else seriesKey(s.id)
                            batch += Facts.fromXtream(
                                playlistId, url, s.plot, s.genre, s.releaseDate ?: s.year, s.rating, s.cast, s.director,
                                s.duration, Facts.DEPTH_LIST, now,
                            )
                            if (batch.size >= FACTS_BATCH) {
                                app.facts.put(batch.toList())
                                count += batch.size
                                batch.clear()
                            }
                        }
                        if (batch.isNotEmpty()) {
                            app.facts.put(batch.toList())
                            count += batch.size
                        }
                    }
                }
                PerfLog.log("xtream facts $playlistId: $count titles in ${PerfLog.now() - started} ms")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "xtream facts: stopped after $count titles", e)
            } finally {
                keep.deleteRecursively()
            }
        }
    }

    // ── Stremio ──

    /**
     * Pulls every browsable catalog of the installed addons (first [STREMIO_PAGES] pages each) into
     * rows: one group per catalog, in addon order, then up to 6 "Popular in <genre>" groups per kind
     * picked from the profile's taste (B14). Titles are keyed "stremio:type:id"; streams are looked
     * up only when something is played.
     *
     * Every page is asked of the addon itself (fresh), never answered from the HTTP cache: the user
     * asked for new rows (B6). A catalog that doesn't answer keeps the rows it had (B8,
     * [CatalogMerge.mergeCatalogRows]); when none answers (offline), nothing changes at all.
     * Catalogs that need a value, like Cinemeta's "New" (a year), are imported too (B2).
     */
    private suspend fun refreshStremio(playlist: PlaylistEntity): Int = kotlinx.coroutines.coroutineScope {
        val stremio = stremioFor(playlist.id)
        // What was watched and saved elsewhere is what a pull is mostly for: at once, not after every catalog, nor after the
        // addon list (Stremio's server looks at every addon again before it answers that one).
        val account = async { if (playlist.updatedAt > 0) { pullStremioLibrary(playlist, JUST_ASKED_MS); true } else false }
        val defaultsIn = stremio.ensureDefaults()
        val catalogs = stremio.browsableCatalogsWithDefaults()
        // Cinemeta didn't answer: that is the network's fault, not the addon list's.
        if (catalogs.isEmpty() && !defaultsIn) throw CatalogsFailedException(context.getString(com.fahadali.lumora.R.string.r1_data_catalogs_unreachable), emptyList())
        if (catalogs.isEmpty()) throw IOException(context.getString(com.fahadali.lumora.R.string.stremio_no_catalogs))
        // Same catalog name from two addons (e.g. "Popular"): say which is which, as Discover does.
        val pairs = catalogs.map { it.addon to it.catalog }
        val groups = catalogs.map { Stremio.catalogGroupName(it.addon, it.catalog, pairs) }
        val kinds = catalogs.map { KIND_OF[it.catalog.type] ?: Kind.LIVE }
        val gate = Semaphore(CATALOG_PARALLEL)
        // An addon that hangs keeps its old rows; the first import, with none to keep, waits longer for it.
        val patience = if (playlist.updatedAt > 0) CATALOG_WAIT_MS else CATALOG_FIRST_WAIT_MS
        val silent: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        val fetches = catalogs.map { b ->
            async {
                gate.withPermit {
                    // It hung on one catalog already: its others keep their old rows too, instead of the same wait again.
                    if (b.addon.manifestUrl in silent) CatalogFetch.Failed("its addon doesn't answer")
                    else withTimeoutOrNull(patience) { fetchCatalog(stremio, b) } ?: CatalogFetch.Failed("no answer in ${patience / 1000} s")
                        .also { if (playlist.updatedAt > 0) silent += b.addon.manifestUrl }
                }
            }
        }

        // Genre rows, fetched alongside the catalogs (their own small gate), never waited on for long.
        val genres = planGenreRows(playlist.id, stremio, groups, kinds)
        val genreGate = Semaphore(GENRE_PARALLEL)
        val genreDone = java.util.concurrent.ConcurrentHashMap<Int, List<MetaPreview>>()
        val genreJobs = genres.rows.mapIndexed { gi, g ->
            launch { genreGate.withPermit { fetchGenre(stremio, g)?.let { genreDone[gi] = it } } }
        }

        val fetched = fetches.awaitAll()
        val accountDone = account.await()
        // Once the catalogs are in, the genre pages get a moment more (the first import's curtain
        // waits for this); one that isn't in by then keeps its old rows until the next refresh.
        withTimeoutOrNull(GENRE_GRACE_MS) { genreJobs.joinAll() }
        genreJobs.forEach { it.cancel() }

        val failures = fetched.mapNotNull { (it as? CatalogFetch.Failed)?.message }
        if (fetched.none { it is CatalogFetch.Ok }) {
            android.util.Log.w("Lumora", "Stremio refresh: no catalog answered (${failures.distinct().joinToString()})")
            throw CatalogsFailedException(context.getString(com.fahadali.lumora.R.string.r1_data_catalogs_unreachable), failures)
        }
        val failedNames = catalogs.indices.filter { fetched[it] is CatalogFetch.Failed }.map { groups[it] }
        if (failedNames.isNotEmpty()) android.util.Log.w("Lumora", "Stremio refresh: kept the old rows of ${failedNames.joinToString()}")

        var total = 0
        db.withTransaction {
            val refs = progress.detailsRefs(playlist.id)
            // My List titles that no catalog lists any more (added from search) must survive the wipe.
            val favRows = channels.favoriteRows(playlist.id)
            // What a catalog that didn't answer showed until now, put back below at its new place.
            val slots = catalogs.mapIndexed { ci, b ->
                val f = fetched[ci]
                CatalogSlot(groups[ci], f, if (f is CatalogFetch.Failed) previousRows(playlist.id, kinds[ci], groups[ci], b.catalog.name) else emptyList())
            }
            val genrePrevious = genres.rows.mapIndexed { gi, g ->
                if (genreDone[gi] == null) channels.groupPreview(playlist.id, g.kind, g.group, CATEGORY_STRIDE) else emptyList()
            }
            channels.deleteForPlaylist(playlist.id)
            val rows = CatalogMerge.mergeCatalogRows(
                slots, CATEGORY_STRIDE, context.getString(com.fahadali.lumora.R.string.r1_data_catalogs_unreachable),
            ) { m, group, position -> stremioRow(playlist.id, m, group, position, Kind.LIVE) }
            rows.forEachIndexed { ci, list ->
                if (list.isNotEmpty()) channels.insertAll(list)
                total += list.size
                (fetched[ci] as? CatalogFetch.Ok)?.let { rememberArt(it.items) }
            }
            if (total == 0) throw IOException(context.getString(com.fahadali.lumora.R.string.stremio_no_catalogs))
            // "Popular in <genre>": after the addons' catalogs, before the My List leftovers.
            genres.rows.forEachIndexed { gi, g ->
                val base = (catalogs.size + gi) * CATEGORY_STRIDE
                val got = genreDone[gi]
                val list = if (got != null) {
                    CatalogMerge.usable(got).take(CATEGORY_STRIDE).mapIndexed { i, m -> stremioRow(playlist.id, m, g.group, base + i, g.kind) }
                } else {
                    genrePrevious[gi].take(CATEGORY_STRIDE).mapIndexed { i, r -> r.copy(id = 0, position = base + i, groupTitle = g.group) }
                }
                if (list.isNotEmpty()) channels.insertAll(list)
                total += list.size
                got?.let { rememberArt(it) }
            }
            val gone = favRows.filter { channels.byUrl(playlist.id, it.url) == null }
            if (gone.isNotEmpty()) channels.insertAll(gone.mapIndexed { i, r ->
                r.copy(id = 0, position = Int.MAX_VALUE - gone.size + i, groupTitle = STREMIO_LIBRARY_GROUP)
            })
            for (ref in refs) progress.setDetails(ref.progressPlaylistId, ref.progressUrl, channels.byUrl(playlist.id, ref.channelUrl)?.id)
            playlists.updateAfterRefresh(playlist.id, total, System.currentTimeMillis())
        }
        // Committed: what this refresh learned.
        keepCatalogFacts(fetched, genreDone.values.toList())
        writeStrings(KEY_FAILED_CATALOGS + playlist.id, failedNames)
        saveGenreRows(playlist.id, genres)
        learnTaste(playlist.id, genres.untasted, fetched, genreDone.values)
        if (!accountDone) pullStremioLibrary(playlist)
        total
    }

    /**
     * What a refresh's catalog and genre pages said about their titles (year, genres, synopsis,
     * rating, people: Cinemeta's items are nearly full metas) kept as facts (B5, DEPTH_CATALOG),
     * written behind: the refresh doesn't wait for it and never fails because of it.
     */
    private fun keepCatalogFacts(fetched: List<CatalogFetch>, genrePages: List<List<MetaPreview>>) {
        try {
            val now = System.currentTimeMillis()
            val pages = fetched.mapNotNull { (it as? CatalogFetch.Ok)?.items } + genrePages
            val facts = pages.flatMap { CatalogMerge.usable(it) }
                .filter { it.id.isNotBlank() }
                .map { Facts.fromPreview(it, now) }
            app.facts.putLater(facts)
        } catch (e: Exception) {
            android.util.Log.w("Lumora", "catalog facts: not kept this refresh", e)
        }
    }

    private fun stremioRow(playlistId: Long, m: MetaPreview, group: String, position: Int, fallbackKind: String) = ChannelEntity(
        playlistId = playlistId,
        position = position,
        name = m.name,
        groupTitle = group,
        logo = m.poster,
        url = Stremio.key(m.type, m.id),
        kind = KIND_OF[m.type] ?: fallbackKind,
        rating = m.imdbRating,
        // No addedAt: an addon's catalog doesn't say when a title was added.
    )

    /**
     * Each item's own logo and backdrop addresses (nothing is fetched). They were thrown away here,
     * so a TMDB-keyed title's logo and wall were only learned from its meta, ~0.4 s after its page
     * had opened.
     */
    private fun rememberArt(items: List<MetaPreview>) {
        TitleLogos.putAll(items.mapNotNull { m -> m.logo?.takeIf { it.isNotBlank() }?.let { Stremio.key(m.type, m.id) to it } }.toMap())
        TitleBackdrops.putAll(items.mapNotNull { m -> m.background?.takeIf { it.isNotBlank() }?.let { Stremio.key(m.type, m.id) to it } }.toMap())
    }

    /**
     * The rows a catalog that didn't answer had: under its current group name, else its plain name
     * (the name it had before another addon's catalog of the same name came along), of its kind
     * only (a film and a series catalog can share a name).
     */
    private suspend fun previousRows(playlistId: Long, kind: String, group: String, plainName: String): List<ChannelEntity> {
        val rows = channels.groupPreview(playlistId, kind, group, CATEGORY_STRIDE)
        if (rows.isNotEmpty() || plainName == group) return rows
        return channels.groupPreview(playlistId, kind, plainName, CATEGORY_STRIDE)
    }

    /**
     * One catalog for the refresh: [STREMIO_PAGES] pages when it pages, asked with its defaults
     * (in order, then `skip`). [CatalogFetch.Failed] only when its FIRST page fails (a timeout is no
     * longer an empty catalog); a later page failing keeps what came back. A year catalog ("New")
     * keeps the last two years only, and borrows last year's first page when this year is still thin.
     */
    private suspend fun fetchCatalog(stremio: StremioRepository, b: BrowsableCatalog): CatalogFetch {
        val c = b.catalog
        val out = ArrayList<MetaPreview>()
        var skip = 0
        for (page in 0 until (if ("skip" in c.extras) STREMIO_PAGES else 1)) {
            val extra = LinkedHashMap(b.defaults)
            if (page > 0) extra["skip"] = skip.toString()
            val got = try {
                stremio.client.catalogPage(b.addon, c, extra, fresh = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (page == 0) return CatalogFetch.Failed(e.message ?: e.javaClass.simpleName)
                break
            }
            out += got.items
            // The addon's own count, unusable items included: that is what its skip counts.
            skip += got.rawCount
            if (got.rawCount == 0 || got.hasMore == false) break
        }
        val (yearExtra, year) = yearAsked(b) ?: return CatalogFetch.Ok(out)
        var recent = CatalogMerge.recentOnly(out, year)
        if (recent.size < NEW_MIN_ITEMS) {
            val lastYear = (year - 1).toString()
            val offered = c.extraDefs?.firstOrNull { it.name == yearExtra }?.options.orEmpty()
            if (lastYear in offered) {
                val extra = LinkedHashMap(b.defaults).apply { put(yearExtra, lastYear) }
                try {
                    recent = recent + CatalogMerge.recentOnly(stremio.client.catalog(b.addon, c, extra, fresh = true), year)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // This year's titles alone, then.
                }
            }
        }
        return CatalogFetch.Ok(recent)
    }

    /** (extra, year) when [b] is browsed with a year, like Cinemeta's "New" (genre = 2026); else null. */
    private fun yearAsked(b: BrowsableCatalog): Pair<String, Int>? {
        for ((name, value) in b.defaults) {
            val options = b.catalog.extraDefs?.firstOrNull { it.name == name }?.options.orEmpty()
            if (options.isEmpty() || !options.all { YEAR.matches(it) }) continue
            return name to (value.toIntOrNull() ?: continue)
        }
        return null
    }

    // ── Genre rows (B14) ──

    /** One "Popular in <genre>" row of the refresh: [genre] as the [source] catalog spells it. */
    private class GenreRow(val kind: String, val type: String, val genre: String, val group: String, val source: GenreCatalogs.Source)

    /**
     * The refresh's genre rows, the genres picked per type (kept for the next refresh), and the
     * taste titles whose genres weren't known here ([learnTaste] looks them up in this refresh).
     */
    private class GenrePlan(val rows: List<GenreRow>, val picks: Map<String, List<String>>, val untasted: Set<String>)

    /**
     * Up to [CatalogMerge.GENRES_PER_KIND] genres per kind, from this profile's taste (My List,
     * Continue watching, watched titles; their saved metas), padded with fixed defaults, in the
     * spelling of the first genre catalog ([GenreCatalogs.sources]: Cinemeta's Popular). Nothing
     * when no installed addon has a genre catalog (Cinemeta removed): then there are no genre rows.
     */
    private suspend fun planGenreRows(playlistId: Long, stremio: StremioRepository, groups: List<String>, kinds: List<String>): GenrePlan {
        val none = GenrePlan(emptyList(), emptyMap(), emptySet())
        return try {
            val addons = stremio.addons.value
            val sources = GENRE_TYPES.mapNotNull { (type, _) -> GenreCatalogs.sources(addons, type).firstOrNull()?.let { type to it } }.toMap()
            if (sources.isEmpty()) return none
            val untasted = HashSet<String>()
            val taste = readTaste(playlistId, stremio, untasted)
            // A genre row never takes the name of an addon's own catalog row (the two would merge).
            val taken = groups.indices.mapTo(HashSet()) { kinds[it] + "|" + groups[it].lowercase() }
            val rows = ArrayList<GenreRow>()
            val picks = HashMap<String, List<String>>()
            for ((type, kind) in GENRE_TYPES) {
                val src = sources[type] ?: continue
                val chosen = CatalogMerge.pickGenres(
                    taste = taste[type].orEmpty(),
                    options = src.options,
                    defaults = if (type == Stremio.TYPE_MOVIE) CatalogMerge.MOVIE_GENRES else CatalogMerge.SERIES_GENRES,
                    previous = readStrings(KEY_GENRE_PICKS + "${playlistId}_$type"),
                )
                picks[type] = chosen
                for (g in chosen) {
                    val name = if (src.catalog.name.equals(POPULAR, ignoreCase = true)) {
                        context.getString(com.fahadali.lumora.R.string.r1_data_popular_in, g)
                    } else {
                        context.getString(com.fahadali.lumora.R.string.r1_data_catalog_in, src.catalog.name, g)
                    }
                    if (taken.add("$kind|${name.lowercase()}")) rows += GenreRow(kind, type, g, name, src)
                }
            }
            GenrePlan(rows, picks, untasted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Lumora", "genre rows: not planned this refresh", e)
            none
        }
    }

    /**
     * Genre -> weight per type, from the titles this profile chose: Continue watching and My List
     * count double, watched titles once. Their genres come from the metas already on the phone
     * (never the network), else from what an earlier refresh's catalogs said about them; titles
     * known by neither go into [untasted]. Bounded in titles and time: it runs beside the catalog
     * fetches of a refresh.
     */
    private suspend fun readTaste(playlistId: Long, stremio: StremioRepository, untasted: MutableSet<String>): Map<String, Map<String, Double>> {
        val weights = LinkedHashMap<String, Double>()
        fun add(url: String, w: Double) {
            val key = Related.titleKey(url) ?: return
            weights[key] = maxOf(weights[key] ?: 0.0, w)
        }
        observeContinueWatching(playlistId).first().take(TASTE_RESUME).forEach { add(it.url, 2.0) }
        channels.favoritesFor(playlistId).sortedByDescending { it.addedAt }.take(TASTE_LIST).forEach { add(it.url, 2.0) }
        app.watchedFor(playlistId).keys.value.asSequence().mapNotNull { Related.titleKey(it) }.distinct().take(TASTE_WATCHED).forEach { add(it, 1.0) }
        val learned = readLearnedTaste(playlistId)
        val out = HashMap<String, HashMap<String, Double>>()
        withTimeoutOrNull(TASTE_BUDGET_MS) {
            for ((key, w) in weights) {
                val (type, id) = Stremio.parseKey(key) ?: continue
                if (type != Stremio.TYPE_MOVIE && type != Stremio.TYPE_SERIES) continue
                val saved = try {
                    stremio.savedMeta(type, id)?.preview?.genres?.takeIf { it.isNotEmpty() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                val genres = saved ?: learned[key]
                if (genres == null) {
                    untasted += key
                    continue
                }
                val m = out.getOrPut(type) { HashMap() }
                for (g in genres.take(TASTE_GENRES_PER_TITLE)) m[g] = (m[g] ?: 0.0) + w
            }
        }
        return out
    }

    private suspend fun fetchGenre(stremio: StremioRepository, g: GenreRow): List<MetaPreview>? = try {
        stremio.client.catalog(g.source.addon, g.source.catalog, mapOf("genre" to g.genre), fresh = true)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** After a refresh committed: the genres picked (the next refresh starts from them) and the rows' names. */
    private fun saveGenreRows(playlistId: Long, plan: GenrePlan) {
        for ((type, picked) in plan.picks) writeStrings(KEY_GENRE_PICKS + "${playlistId}_$type", picked)
        val all = genreGroups().toMutableMap()
        // With the catalog it came from: See all opens that one (Discover's own pick, the first
        // catalog with the genre in addon order, could be another addon's list).
        all[playlistId] = plan.rows.associate { it.group to GenreRowSource(it.genre, it.source.addon.base, it.source.catalog.id) }
        genreGroupCache = all
        val o = JsonObject()
        for ((pid, names) in all) {
            val one = JsonObject()
            for ((name, row) in names) {
                one.add(name, JsonObject().apply {
                    addProperty("genre", row.genre)
                    row.addonBase?.let { addProperty("addon", it) }
                    row.catalogId?.let { addProperty("catalog", it) }
                })
            }
            o.add(pid.toString(), one)
        }
        settings.prefs.edit { putString(KEY_GENRE_GROUPS, o.toString()) }
    }

    /**
     * Taste titles this phone has no meta of (Library imports never opened here) that turned up in
     * this refresh's catalogs: their genres, kept for the next refresh's pick.
     */
    private fun learnTaste(playlistId: Long, untasted: Set<String>, fetched: List<CatalogFetch>, genrePages: Collection<List<MetaPreview>>) {
        if (untasted.isEmpty()) return
        val found = LinkedHashMap<String, List<String>>()
        val pages = fetched.mapNotNull { (it as? CatalogFetch.Ok)?.items } + genrePages
        for (page in pages) for (m in page) {
            val key = Stremio.key(m.type, m.id)
            if (key in untasted && m.genres.isNotEmpty() && key !in found) found[key] = m.genres
        }
        if (found.isEmpty()) return
        val all = LinkedHashMap(readLearnedTaste(playlistId))
        for ((k, v) in found) {
            all.remove(k)
            all[k] = v
        }
        while (all.size > LEARNED_TASTE_MAX) all.remove(all.keys.first())
        val o = JsonObject()
        for ((k, v) in all) o.add(k, JsonArray().also { a -> v.forEach { a.add(it) } })
        settings.prefs.edit { putString(KEY_LEARNED_TASTE + playlistId, o.toString()) }
    }

    private fun readLearnedTaste(playlistId: Long): Map<String, List<String>> {
        val o = readJson(KEY_LEARNED_TASTE + playlistId) as? JsonObject ?: return emptyMap()
        val out = LinkedHashMap<String, List<String>>()
        for ((k, v) in o.entrySet()) {
            val list = (v as? JsonArray)?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString } ?: continue
            if (list.isNotEmpty()) out[k] = list
        }
        return out
    }

    /** A genre row's genre and the catalog it came from (null: saved before that was kept). */
    data class GenreRowSource(val genre: String, val addonBase: String?, val catalogId: String?)

    /** Every profile's genre rows: profile -> (row name -> genre and catalog). */
    @Volatile private var genreGroupCache: Map<Long, Map<String, GenreRowSource>>? = null

    private fun genreGroups(): Map<Long, Map<String, GenreRowSource>> {
        genreGroupCache?.let { return it }
        val out = HashMap<Long, Map<String, GenreRowSource>>()
        (readJson(KEY_GENRE_GROUPS) as? JsonObject)?.entrySet()?.forEach { (pid, v) ->
            val id = pid.toLongOrNull() ?: return@forEach
            val map = (v as? JsonObject)?.entrySet()?.mapNotNull { (k, g) ->
                when {
                    // Saved before the catalog was kept: the genre alone.
                    g.isJsonPrimitive -> k to GenreRowSource(g.asString, null, null)
                    g is JsonObject -> {
                        fun text(name: String) = g.get(name)?.takeIf { it.isJsonPrimitive }?.asString
                        text("genre")?.let { k to GenreRowSource(it, text("addon"), text("catalog")) }
                    }
                    else -> null
                }
            }?.toMap()
            if (map != null) out[id] = map
        }
        return out.also { genreGroupCache = it }
    }

    /**
     * Whether [groupTitle] is one of the import's genre rows ("Popular in Crime", B14) rather than an
     * addon's own catalog: its See all opens Discover on that genre ([genreOfGroup]).
     */
    fun isGenreGroup(groupTitle: String): Boolean = genreGroups().values.any { groupTitle in it }

    /** The genre behind a genre row ("Popular in Crime" -> "Crime", as the genre catalog spells it), else null. */
    fun genreOfGroup(groupTitle: String): String? = genreRowOf(groupTitle)?.genre

    /** A genre row's genre and the catalog its titles came from (for its See all), else null. */
    fun genreRowOf(groupTitle: String): GenreRowSource? = genreGroups().values.firstNotNullOfOrNull { it[groupTitle] }

    /**
     * The catalog rows (as named on Home) that didn't answer the last refresh of [playlistId] and
     * show what they had before (B8). Empty after a refresh where every catalog answered.
     */
    fun failedCatalogs(playlistId: Long): List<String> = readStrings(KEY_FAILED_CATALOGS + playlistId)

    /** How many My List titles the last Library sync took out because they were removed elsewhere (B13). */
    fun lastLibraryRemovals(playlistId: Long): Int = settings.prefs.getInt(KEY_LIBRARY_REMOVALS + playlistId, 0)

    // ── Small JSON values in the settings ──

    private fun readJson(key: String): JsonElement? = try {
        settings.prefs.getString(key, null)?.let { JsonParser.parseString(it) }
    } catch (_: Exception) {
        null
    }

    private fun readStrings(key: String): List<String> =
        (readJson(key) as? JsonArray)?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString }.orEmpty()

    private fun writeStrings(key: String, list: List<String>) = settings.prefs.edit {
        if (list.isEmpty()) remove(key) else putString(key, JsonArray().also { a -> list.forEach { a.add(it) } }.toString())
    }

    private fun readLongMap(key: String): Map<String, Long> {
        val o = readJson(key) as? JsonObject ?: return emptyMap()
        val out = HashMap<String, Long>()
        for ((k, v) in o.entrySet()) {
            val n = (try { if (v.isJsonPrimitive) v.asLong else null } catch (_: Exception) { null }) ?: continue
            out[k] = n
        }
        return out
    }

    private fun writeLongMap(key: String, map: Map<String, Long>) = settings.prefs.edit {
        if (map.isEmpty()) remove(key) else putString(key, JsonObject().also { o -> map.forEach { (k, v) -> o.addProperty(k, v) } }.toString())
    }

    private fun JsonObject.text(k: String): String? =
        get(k)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }

    private fun XtreamStream.toEntity(
        playlistId: Long,
        position: Int,
        group: String,
        client: XtreamClient,
        liveExt: String,
    ) = ChannelEntity(
        playlistId = playlistId,
        position = position,
        name = name,
        groupTitle = group,
        logo = icon,
        tvgId = epgChannelId,
        url = when (kind) {
            Kind.LIVE -> client.liveUrl(id, liveExt)
            Kind.MOVIE -> client.movieUrl(id, containerExt)
            else -> seriesKey(id) // not playable itself; episodes load on the details screen
        },
        catchupDays = tvArchiveDays,
        kind = kind,
        streamId = id,
        containerExt = containerExt,
        rating = rating,
        addedAt = addedAt,
    )

    companion object {
        /** Under SQLite's 999-parameter limit (API 26-30), with room to spare. */
        private const val PROGRESS_CHUNK = 500
        const val UNCATEGORIZED = "Uncategorized"
        const val DEFAULT_USER_AGENT = "Lumora/0.1 (Linux; Android)"
        /** How far ahead Events now looks (a match starting soon counts too). */
        private const val EVENTS_AHEAD_MS = 3 * 60 * 60 * 1000L
        private const val BATCH = 1000
        private const val CATEGORY_STRIDE = 100_000
        /** Names given their title key per core at a time (withTitleKeys). */
        private const val TITLE_KEY_CHUNK = 250
        /** Xtream list facts handed to FactsStore at a time (it writes them in chunks of 500). */
        private const val FACTS_BATCH = 2000
        /** A facts folder this old was left by a run that was killed (keepXtreamFacts). */
        private const val STALE_FACTS_MS = 60 * 60 * 1000L
        private const val HOME_ROW_LIMIT = 24
        private const val MY_LIST_LIMIT = 2_000
        /** Resume rows looked at for Continue watching: one show can have many (one per episode). */
        const val CONTINUE_SCAN = 200
        /** Guide search (P34): programmes from this long ago (still on) to this far ahead. */
        private const val SEARCH_GUIDE_BEHIND_MS = 12 * 60 * 60 * 1000L
        private const val SEARCH_GUIDE_AHEAD_MS = 6 * 60 * 60 * 1000L
        /** Guide keys per query (under SQLite's 999 parameters), and programmes read per batch. */
        private const val GUIDE_KEY_CHUNK = 900
        private const val GUIDE_ROWS_PER_CHUNK = 200
        /** Programmes of one title starting this close together are one airing (as Events now). */
        private const val GUIDE_SAME_AIRING_MS = 15 * 60 * 1000L
        /** MetaHub's poster for an IMDb id (the size Cinemeta's catalogs use): "<this><id>/img". */
        private const val METAHUB_POSTER = "https://images.metahub.space/poster/small/"

        private const val STREMIO_PAGES = 2
        private val KIND_OF = mapOf(Stremio.TYPE_MOVIE to Kind.MOVIE, Stremio.TYPE_SERIES to Kind.SERIES)
        /** Catalog pages asked at once by a refresh, and genre pages beside them (B14). */
        private const val CATALOG_PARALLEL = 6
        /** How long one catalog may take in a refresh, and in the first import. */
        private const val CATALOG_WAIT_MS = 12_000L
        private const val JUST_ASKED_MS = 10_000L
        private const val CATALOG_FIRST_WAIT_MS = 40_000L
        private const val GENRE_PARALLEL = 3
        /** How long genre pages may still take once the catalogs are in (the first import's curtain waits). */
        private const val GENRE_GRACE_MS = 700L
        /** Genre rows come from these types. */
        private val GENRE_TYPES = listOf(Stremio.TYPE_MOVIE to Kind.MOVIE, Stremio.TYPE_SERIES to Kind.SERIES)
        /** A genre row is "Popular in X" when its catalog is called this; else "<catalog> in X". */
        private const val POPULAR = "Popular"
        /** Taste: at most this many titles of each source, read within this long. */
        private const val TASTE_RESUME = 15
        private const val TASTE_LIST = 30
        private const val TASTE_WATCHED = 30
        private const val TASTE_BUDGET_MS = 1_500L
        private const val TASTE_GENRES_PER_TITLE = 3
        private const val LEARNED_TASTE_MAX = 300
        /** A "New" (year) catalog with fewer than this many of this year also gets last year's first page. */
        private const val NEW_MIN_ITEMS = 20
        private val YEAR = Regex("^[0-9]{4}$")
        // The hero (P5).
        private const val HERO_PER_GROUP = 40
        private const val HERO_SKIP_FIRST = 6
        private const val HERO_MIN_RATING = 6.5
        private const val HERO_MIN_PICKS = 3

        /** How long a hero card's print search waits for its addons before it takes what came. */
        private const val PRINT_SEARCH_MS = 12_000L
        /** The credits save every few seconds; the last finished title is written once in this long. */
        private const val FINISHED_RESAVE_MS = 10 * 60_000L
        // Settings keys (R1-10), each followed by the playlist / profile id where it is per profile.
        private const val KEY_FAILED_CATALOGS = "r1_failed_catalogs_"
        private const val KEY_GENRE_PICKS = "r1_genre_picks_"
        private const val KEY_GENRE_GROUPS = "r1_genre_groups"
        private const val KEY_LEARNED_TASTE = "r1_taste_genres_"
        private const val KEY_DISMISSED = "r1_dismissed_"
        private const val KEY_LAST_FINISHED = "r1_last_finished_"
        private const val KEY_LIBRARY_REMOVALS = "r1_library_removals_"
        private const val KEY_LIBRARY_CONFIRMED = "r1_library_confirmed_"
        /** Settings › Stremio: mirror Continue watching to / from the Stremio account. */
        const val KEY_STREMIO_SYNC = "stremio_sync_progress"
        /** Rows that only back favourites from the Stremio Library (not shown as a Home row). */
        const val STREMIO_LIBRARY_GROUP = "Stremio Library"
        /** Less than this left = watched (credits): it drops out of Continue watching. */
        private const val ALMOST_DONE_MS = 2 * 60_000L
        /** [catchUp] asks the account this often at most. */
        private const val CATCH_UP_MS = 60_000L

        /**
         * Guide search's matches (P34) from the programmes found: one per title and airing (by
         * [EventClusters.normalise]d, folded title, starts within 15 minutes) with its channels
         * ([byKey]: guide key -> channels) best first; on now first, then by start; at most [limit].
         */
        internal fun groupProgrammes(
            programmes: List<ProgrammeEntity>,
            byKey: Map<String, List<ChannelEntity>>,
            now: Long,
            preferLanguage: String?,
            limit: Int,
        ): List<ProgrammeMatch> {
            val byTitle = programmes.filter { it.endMs > now }.groupBy { p ->
                SearchText.fold(EventClusters.normalise(p.title)).ifEmpty { p.title.trim() }
            }
            val out = ArrayList<ProgrammeMatch>()
            for ((_, list) in byTitle) {
                var bucket = ArrayList<ProgrammeEntity>()
                fun flush() {
                    val feeds = bucket.flatMap { byKey[it.channelKey].orEmpty() }.distinctBy { it.id }
                    if (feeds.isNotEmpty()) {
                        val start = bucket.minOf { it.startMs }
                        out += ProgrammeMatch(
                            title = bucket.groupingBy { it.title.trim() }.eachCount().maxByOrNull { it.value }?.key ?: bucket.first().title,
                            startMs = start,
                            endMs = bucket.maxOf { it.endMs },
                            onNow = start <= now,
                            channels = EventClusters.rankFeeds(feeds, preferLanguage),
                        )
                    }
                    bucket = ArrayList()
                }
                for (p in list.sortedBy { it.startMs }) {
                    if (bucket.isNotEmpty() && p.startMs - bucket.first().startMs > GUIDE_SAME_AIRING_MS) flush()
                    bucket += p
                }
                if (bucket.isNotEmpty()) flush()
            }
            return out.sortedWith(compareBy<ProgrammeMatch>({ if (it.onNow) 0 else 1 }, { it.startMs }, { -it.channels.size }))
                .take(limit)
        }

        /** Stable unique "url" for an Xtream series row so favorites work for shows too. */
        fun seriesKey(seriesId: Long) = "xtream-series:$seriesId"

        /** Xtream-style M3U links reveal their type in the path. */
        internal fun kindFromUrl(url: String): String = when {
            url.contains("/movie/", ignoreCase = true) -> Kind.MOVIE
            url.contains("/series/", ignoreCase = true) -> Kind.SERIES
            else -> Kind.LIVE
        }
    }
}

/**
 * What [PlaylistRepository.dismissContinueWatching] took away, for its Undo: the resume points
 * removed (as they were) and the title keys marked as removed, each with what it held before.
 */
data class DismissSnapshot(
    val playlistId: Long,
    val rows: List<WatchProgressEntity>,
    val dismissed: Map<String, Long?>,
)

/**
 * A programme found by guide search (P34): its title (as most of its channels spell it), when it
 * runs (the earliest start and the latest end of its channels), whether it is on now, and the
 * channels showing it, best first (the audio language wanted, then 4K / FHD / HD).
 */
data class ProgrammeMatch(
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val onNow: Boolean,
    val channels: List<ChannelEntity>,
)

/** A title watched to the end: [key] is the film's, or the show's for an episode. [at]: when. */
data class FinishedTitle(val key: String, val title: String, val poster: String?, val at: Long)

/** The film and the show a profile finished last (either may be null). */
data class LastFinished(val movie: FinishedTitle?, val series: FinishedTitle?)

/** Hero card details that aren't in the provider's big lists. */
data class HeroExtra(
    val backdrop: String?,
    val seasons: Int?,
    val year: String?,
    val genre: String?,
    /** The addon's title logo (Stremio meta). Null for Xtream: the hero falls back to TitleArt / text. */
    val logo: String? = null,
)


const val SORT_DEFAULT = 0
const val SORT_NEWEST = 1
const val SORT_TOP = 2
const val SORT_AZ = 3

/** Newest release first: the titles' facts' year, then their last year; titles without a year last (R3-02). */
const val SORT_YEAR = 4

/**
 * A grid's filters ([PlaylistRepository.pageGrid]): a genre as [PlaylistRepository.gridGenres]
 * spells it, a decade (1990 = 1990-1999), and [grouped]: one tile per title (IPTV All lists, P33).
 */
data class GridFilter(val genre: String? = null, val decade: Int? = null, val grouped: Boolean = false)

/** One grid tile: its row (a grouped title's first version) and how many versions the list has. */
data class GridRow(val row: ChannelRow, val versions: Int = 1)
