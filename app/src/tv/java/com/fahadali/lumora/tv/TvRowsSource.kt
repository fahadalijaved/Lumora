package com.fahadali.lumora.tv

import com.fahadali.lumora.data.taste.TasteStore
import com.fahadali.lumora.data.taste.PlaylistForYou
import com.fahadali.lumora.data.taste.ForYouEngine
import com.fahadali.lumora.data.stremio.StreamingServices
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.view.View
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.ListState
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.SORT_DEFAULT
import com.fahadali.lumora.data.SORT_NEWEST
import com.fahadali.lumora.data.SORT_TOP
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.GroupCount
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.GenreCatalogs
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Related
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.StremioRepository
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import java.text.NumberFormat

/**
 * The TV pages' rows, from the same queries as the phone's Home: Continue watching, then what it
 * leads to ("Because you watched", "Popular in <genre>"; IPTV: "More in <category>"), My List, then
 * every catalogue / category as a lazily loaded row. Rows the user switched off on the phone
 * ("Edit rows") stay off here too.
 *
 * A row that has more titles than it shows ends with a "See all" tile (the full grid), and IPTV
 * Movies / Series start with a "Categories" tile (the category browser): no dead end at 24 titles.
 *
 * Each page has ONE Top 10 row (T17, docs 5.2's rule): Home ranks films when the profile has a
 * film chart, else series; Movies and Series their own kind. Stremio: the first ten unwatched of
 * the ranked catalog (Cinemeta's Popular, StremioRepository.rankedGroup), in that catalog row's
 * place and under its key (Edit rows' choice holds); IPTV: the first ten of Top rated. Stremio
 * Movies / Series start with a row of genre pills (T8): "All genres" and the first catalog's
 * genres, each opening its genre grid.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TvRowsSource(private val context: Context) {
    private val app = context.app
    private val repo = app.repository
    private val settings = app.settings

    private val names = TvRowTitles(context)
    private fun s(id: Int) = context.getString(id)
    private fun titles(list: List<ChannelEntity>) = list.map { TvCard.Title(it) }

    /** null kind = Home. */
    fun page(p: PlaylistEntity, kind: String?): Flow<List<TvRow>> = settings.hideAdultFlow().flatMapLatest { hide ->
        combine(everything(p, kind, hide), settings.hiddenRowsFlow(p.id, kind ?: "home")) { rows, hidden ->
            val shown = rows.filter { it.key !in hidden && (it.cards.isNotEmpty() || it.loader != null || it.before.isNotEmpty()) }
            if (!p.isStremio && kind != null && kind != Kind.LIVE) withCategories(p, kind, rows, shown) else shown
        }
    }

    private fun everything(p: PlaylistEntity, kind: String?, hide: Boolean): Flow<List<TvRow>> = when {
        p.isStremio -> stremio(p, kind, hide)
        kind == null -> iptvHome(p, hide)
        else -> iptvKind(p, kind, hide)
    }

    /** Every row a page can have, shown or hidden, for choosing among them ([TvHomeRows]). */
    fun allRows(p: PlaylistEntity, kind: String?): Flow<List<TvRow>> = settings.hideAdultFlow().flatMapLatest { hide -> everything(p, kind, hide) }

    fun library(p: PlaylistEntity): Flow<List<TvRow>> = combine(
        repo.observeContinueWatching(p.id),
        favorites(p, Kind.MOVIE),
        favorites(p, Kind.SERIES),
        favorites(p, Kind.LIVE),
        repo.observeRecentChannels(p.id),
    ) { resume, movies, series, live, recent ->
        listOf(
            TvRow("resume", s(R.string.home_continue), TvStyle.WIDE, resume.map { TvCard.Resume(it) }),
            TvRow("favM", s(R.string.tv_my_list_movies), TvStyle.POSTER, titles(movies.list),
                after = listOfNotNull(seeAllFavorites(p, Kind.MOVIE, movies.count, mixed = false))),
            TvRow("favS", s(R.string.tv_my_list_series), TvStyle.POSTER, titles(series.list),
                after = listOfNotNull(seeAllFavorites(p, Kind.SERIES, series.count, mixed = false))),
            TvRow("favLive", s(R.string.home_fav_channels), TvStyle.LOGO, live.list.map { TvCard.Live(it) },
                after = listOfNotNull(seeAllFavorites(p, Kind.LIVE, live.count, mixed = false))),
            TvRow("recent", s(R.string.home_recent_channels), TvStyle.LOGO, recent.map { TvCard.Live(it) }),
        ).filter { it.cards.isNotEmpty() }
    }.let { own -> combine(own, listStateRows(p)) { rows, states ->
        // In more than one state: a row for each, instead of films and series.
        val at = rows.indexOfFirst { it.key == "favM" || it.key == "favS" }
        if (at < 0 || states.size < 2) rows else rows.take(at) + states + rows.drop(at).filterNot { it.key == "favM" || it.key == "favS" }
    } }.let { own -> if (!p.isStremio) own else combine(own, newEpisodes(p), comingUp(p)) { rows, fresh, next ->
        val at = rows.indexOfFirst { it.key == "resume" } + 1
        rows.take(at) + listOfNotNull(fresh, next) + rows.drop(at)
    } }.let { own -> combine(own, watched(p), dropped(p)) { rows, seen, gone -> rows + listOfNotNull(seen, gone) } }

    /** What was watched to its end, newest first (the phone's own history: ticks set by hand aren't in it). */
    private fun watched(p: PlaylistEntity): Flow<TvRow?> = listed(p, repo.history(p.id), "watched", R.string.hub_finished)

    /** Started and given up on ("Drop it" in a card's menu); its menu there takes it up again. */
    private fun dropped(p: PlaylistEntity): Flow<TvRow?> = listed(p, repo.dropped(p.id), "dropped", R.string.hub_dropped)

    private fun listed(p: PlaylistEntity, of: com.fahadali.lumora.data.WatchHistory, key: String, title: Int): Flow<TvRow?> = of.entries.mapLatest { list ->
        val cards = list.take(WATCHED).mapNotNull { e ->
            val row = repo.channelByUrl(p.id, e.key) ?: if (!p.isStremio) null else ChannelEntity(
                id = -1, playlistId = p.id, position = 0, name = e.name, groupTitle = "", logo = e.poster, url = e.key,
                kind = if (e.kind == Kind.SERIES) Kind.SERIES else Kind.MOVIE,
            )
            row?.let { TvCard.Title(it) }
        }
        if (cards.isEmpty()) null else TvRow(key, s(title), TvStyle.POSTER, cards, owner = p.id)
    }

    // ── IPTV ──

    private fun iptvHome(p: PlaylistEntity, hide: Boolean): Flow<List<TvRow>> {
        val resume = repo.observeContinueWatching(p.id)
        val fresh = combine(
            repo.observeRecentlyAdded(p.id, Kind.MOVIE, hide).inTurn(),
            repo.observeRecentlyAdded(p.id, Kind.SERIES, hide).inTurn(),
            repo.observeTopRated(p.id, Kind.MOVIE, hide).inTurn(),
            repo.observeTopRated(p.id, Kind.SERIES, hide).inTurn(),
        ) { newM, newS, topM, topS -> listOf(newM, newS, topM, topS) }
        val totals = combine(kindTotal(p, Kind.MOVIE, hide), kindTotal(p, Kind.SERIES, hide)) { m, sr -> m to sr }
        val mine = combine(
            favorites(p, Kind.MOVIE),
            favorites(p, Kind.SERIES),
            favorites(p, Kind.LIVE),
            repo.observeRecentChannels(p.id),
        ) { m, sr, live, recent -> Mine(m, sr, live, recent) }
        val own = combine(resume, fresh, totals, mine, moreInPick(p, resume)) { cw, lists, total, my, more ->
            val (newM, newS, topM, topS) = lists
            val newMovies = s(R.string.home_new_movies)
            val newSeries = s(R.string.home_new_series)
            val topMovies = s(R.string.home_top_movies)
            val topSeries = s(R.string.home_top_series)
            val favChannels = s(R.string.home_fav_channels)
            // The page's one Top 10: films when there are enough rated ones, else series. It sits
            // after your own rows (docs 5.2: Continue watching, More in, My List, your channels),
            // under the Top rated row's key; the other kind's Top rated stays a plain row in its place.
            val ranked = when {
                topM.size >= TOP_MIN -> Kind.MOVIE
                topS.size >= TOP_MIN -> Kind.SERIES
                else -> null
            }
            listOfNotNull(
                TvRow("resume", s(R.string.home_continue), TvStyle.WIDE, cw.map { TvCard.Resume(it) }),
                if (total.first + total.second > 0) forYouRow(p, null) else null,
                more?.let { moreInRow(p, it) },
                myListRow(p, my.movies, my.series),
                TvRow("recent", s(R.string.home_recent_channels), TvStyle.LOGO, my.recent.map { TvCard.Live(it) }),
                when (ranked) {
                    Kind.MOVIE -> iptvTop10(p, "topM", Kind.MOVIE, topM, total.first, topMovies)
                    Kind.SERIES -> iptvTop10(p, "topS", Kind.SERIES, topS, total.second, topSeries)
                    else -> null
                },
                TvRow("newM", newMovies, TvStyle.POSTER, titles(newM),
                    after = listOfNotNull(seeAll(p, Kind.MOVIE, total.first, newMovies, sort = SORT_NEWEST))),
                TvRow("newS", newSeries, TvStyle.POSTER, titles(newS),
                    after = listOfNotNull(seeAll(p, Kind.SERIES, total.second, newSeries, sort = SORT_NEWEST))),
                if (ranked == Kind.MOVIE) null else TvRow("topM", topMovies, TvStyle.POSTER, titles(topM),
                    after = listOfNotNull(seeAll(p, Kind.MOVIE, total.first, topMovies, sort = SORT_TOP))),
                if (ranked == Kind.SERIES) null else TvRow("topS", topSeries, TvStyle.POSTER, titles(topS),
                    after = listOfNotNull(seeAll(p, Kind.SERIES, total.second, topSeries, sort = SORT_TOP))),
                // Live channels keep "Favorite channels": My List is for films and series.
                TvRow("favLive", favChannels, TvStyle.LOGO, my.live.list.map { TvCard.Live(it) },
                    after = listOfNotNull(seeAllFavorites(p, Kind.LIVE, my.live.count, mixed = false))),
            )
        }
        // A playlist with channels and nothing else: its groups are the page (it said "Nothing here yet").
        val groups = combine(repo.observeGroups(p.id, Kind.LIVE, hide).inTurn(), totals) { gs, (m, sr) -> if (m + sr > 0) emptyList() else gs }
        return combine(own, groups) { rows, gs ->
            rows + gs.take(LIVE_GROUPS).map { g ->
                TvRow("group:live:${g.name}", g.name, TvStyle.LOGO, emptyList(), owner = p.id, loadKey = "live:${g.name}:${g.count}:${p.updatedAt}",
                    loader = { repo.groupPreview(p.id, Kind.LIVE, g.name).map { TvCard.Live(it) } })
            }
        }
    }

    private fun iptvKind(p: PlaylistEntity, k: String, hide: Boolean): Flow<List<TvRow>> {
        val series = k == Kind.SERIES
        val fixed = combine(
            repo.observeRecentlyAdded(p.id, k, hide).inTurn(),
            repo.observeTopRated(p.id, k, hide).inTurn(),
            favorites(p, k),
            kindTotal(p, k, hide),
        ) { fresh, top, fav, total ->
            val newTitle = s(if (series) R.string.home_new_series else R.string.home_new_movies)
            val topTitle = s(if (series) R.string.home_top_series else R.string.home_top_movies)
            listOf(
                TvRow("new", newTitle, TvStyle.POSTER, titles(fresh),
                    after = listOfNotNull(seeAll(p, k, total, newTitle, sort = SORT_NEWEST))),
                // The page's Top 10 (T17), when enough of its titles are rated; else Top rated.
                if (top.size >= TOP_MIN) iptvTop10(p, "top", k, top, total, topTitle)
                else TvRow("top", s(R.string.home_top_rated), TvStyle.POSTER, titles(top),
                    after = listOfNotNull(seeAll(p, k, total, topTitle, sort = SORT_TOP))),
                forYouRow(p, k),
                TvRow("fav", s(R.string.my_list), TvStyle.POSTER, titles(fav.list),
                    after = listOfNotNull(seeAllFavorites(p, k, fav.count, mixed = false))),
            )
        }
        val categories = repo.observeGroups(p.id, k, hide).inTurn().map { groups ->
            groups.map { g ->
                TvRow(
                    key = "cat:${g.name}", title = g.name, style = TvStyle.POSTER, cards = emptyList(),
                    loader = { titles(repo.groupPreview(p.id, k, g.name)) },
                    loadKey = "${p.id}:${p.updatedAt}:$k:${g.name}",
                    after = listOfNotNull(seeAll(p, k, g.count, g.name, group = g.name)),
                    owner = p.id,
                )
            }
        }
        return combine(fixed, categories) { a, b -> a + b }
    }

    /**
     * IPTV Movies / Series: a Categories tile at the start of the first row, the category browser
     * (one row per category is hundreds of rows on a big provider).
     */
    private fun withCategories(p: PlaylistEntity, kind: String, all: List<TvRow>, shown: List<TvRow>): List<TvRow> {
        val count = all.count { it.key.startsWith("cat:") }
        val first = shown.firstOrNull() ?: return shown
        if (count < MIN_CATEGORIES) return shown
        val tile = TvTile(
            key = "cats:${p.id}:$kind",
            title = s(R.string.tv_r1_rows_categories),
            subtitle = plural(R.plurals.tv_r1_rows_category_count, count),
            icon = R.drawable.tv_ic_grid,
            open = { c -> TvGridActivity.categoriesIntent(c, p.id, kind) },
        )
        return listOf(first.copy(before = listOf(tile))) + shown.drop(1)
    }

    /**
     * IPTV's Top 10 (T17): the first ten of [kind]'s Top rated ([top], best rated first), big
     * numerals behind the posters; See all opens the whole kind by rating. [key] is the Top rated
     * row's own (a row hidden on the phone stays hidden).
     */
    private fun iptvTop10(p: PlaylistEntity, key: String, kind: String, top: List<ChannelEntity>, total: Int, gridTitle: String) = TvRow(
        key = key,
        title = top10Title(kind),
        style = TvStyle.TOP10,
        cards = titles(top.distinctBy { identity(it) }.take(TOP_COUNT)),
        after = listOfNotNull(seeAll(p, kind, total, gridTitle, sort = SORT_TOP, limit = TOP_COUNT)),
        rankLabel = rankLabel(kind),
    )

    private fun top10Title(kind: String) = s(if (kind == Kind.SERIES) R.string.r2h_top10_series else R.string.r2h_top10_movies)

    /** "in Movies" / "in Series": the hero's "#3 in Movies". */
    private fun rankLabel(kind: String) = s(if (kind == Kind.SERIES) R.string.tv_r3_rows_in_series else R.string.tv_r3_rows_in_movies)

    /** "More in <category>": the rest of the category the last thing watched is in. */
    private fun moreInPick(p: PlaylistEntity, resume: Flow<List<WatchProgressEntity>>): Flow<MoreIn?> =
        resume.map { it.firstOrNull() }
            .distinctUntilChanged { a, b -> a?.url == b?.url }
            .mapLatest { e -> e?.let { findMoreIn(p, it) } }
            // The page never waits for it: the row comes in after Continue watching when it's known.
            .onStart { emit(null) }
            .distinctUntilChanged()

    private suspend fun findMoreIn(p: PlaylistEntity, entry: WatchProgressEntity): MoreIn? = try {
        val show = ResumeLabels.of(context, entry).title
        val ch = repo.findChannel(entry.detailsChannelId ?: -1L, p.id, entry.url, show)
        val group = ch?.groupTitle?.takeIf { it.isNotBlank() && it != PlaylistRepository.UNCATEGORIZED }
        if (ch == null || group == null || (ch.kind != Kind.MOVIE && ch.kind != Kind.SERIES)) null
        else MoreIn(ch.kind, group, identity(ch))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(SOURCE_TAG, "more in: no category for ${entry.url}", e)
        null
    }

    private fun moreInRow(p: PlaylistEntity, m: MoreIn) = TvRow(
        key = "moreIn",
        title = context.getString(R.string.tv_r1_rows_more_in, m.group),
        style = TvStyle.POSTER,
        cards = emptyList(),
        loader = {
            val watched = app.watchedFor(p.id)
            val list = repo.groupPreview(p.id, m.kind, m.group)
                .filter { identity(it) != m.seed && !watched.isWatched(it.url) }
                .distinctBy { identity(it) }
            if (list.size < MIN_RELATED) emptyList() else titles(list)
        },
        loadKey = "moreIn:${p.id}:${p.updatedAt}:${m.kind}:${m.group}:${m.seed}",
        quiet = true,
        owner = p.id,
    )

    /** My List by where its titles stand: "My List · Watching", "My List · Plan to watch" ... */
    private fun listStateRows(p: PlaylistEntity): Flow<List<TvRow>> = combine(
        repo.observeMyList(p.id, Kind.MOVIE), repo.observeMyList(p.id, Kind.SERIES), repo.observeListStates(p.id).onStart { emit(emptyMap()) },
    ) { films, shows, states ->
        val by = (films + shows).groupBy { states[it.url] }
        ListState.entries.mapNotNull { state ->
            by[state]?.let { TvRow("fav:${state.name}", context.getString(R.string.cine_player_label_state, s(R.string.my_list), s(listStateName(state))), TvStyle.POSTER, titles(it.take(STATE_ROW_MAX))) }
        }
    }

    /** Films and series favourites together (newest of each first). */
    private fun myListRow(p: PlaylistEntity, movies: Favs, series: Favs) = TvRow(
        "fav", s(R.string.my_list), TvStyle.POSTER, titles(movies.list + series.list),
        after = listOfNotNull(
            seeAllFavorites(p, Kind.MOVIE, movies.count, mixed = true),
            seeAllFavorites(p, Kind.SERIES, series.count, mixed = true),
        ),
    )

    // ── Stremio ──

    /**
     * Stremio: Continue watching, "Because you watched", My List, "Popular in <genre>" (Home), then
     * one row per addon catalogue.
     */
    private fun stremio(p: PlaylistEntity, k: String?, hide: Boolean): Flow<List<TvRow>> {
        val home = k == null
        val kinds = if (k == null) listOf(Kind.MOVIE, Kind.SERIES) else listOf(k)
        val favs: Flow<List<Favs>> = combine(kinds.map { favorites(p, it) }) { it.toList() }
        val groups: Flow<List<Pair<String, GroupCount>>> = combine(kinds.map { kk -> repo.observeGroups(p.id, kk, hide) }) { arr ->
            // Alternate movie / series catalogues on Home so neither buries the other.
            val lists = arr.mapIndexed { i, gs -> gs.filter { it.name != PlaylistRepository.STREMIO_LIBRARY_GROUP }.map { kinds[i] to it } }
            val out = ArrayList<Pair<String, GroupCount>>()
            for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) lists.forEach { l -> l.getOrNull(i)?.let(out::add) }
            out
        }
        val resume: Flow<List<WatchProgressEntity>> = if (home) repo.observeContinueWatching(p.id) else flowOf(emptyList())
        val popular: Flow<Popular?> = if (home) popularPick(p, resume, favs) else flowOf(null)
        // What the addons say: each kind's ranked catalog (Top 10) and, on Movies / Series, the
        // genres for the pills. Followed: the addons can change (installed on the phone, synced).
        val stremio = app.stremioFor(p.id)
        val addonInfo: Flow<AddonInfo> = stremio.addons
            .map {
                AddonInfo(
                    ranked = kinds.mapNotNull { kk -> stremio.rankedGroup(kk)?.let { kk to it } }.toMap(),
                    genres = if (k == null) emptyList() else genreOptions(stremio, k),
                )
            }
            .distinctUntilChanged()
        // Tonight (Lumora TV's concierge): Home's first row in the evening, re-planned when Continue
        // watching or My List changes (saved metas only, never the network).
        val tonight: Flow<TvRow?> = if (home && com.fahadali.lumora.ui.lumen.LumoraPrefs.tonight(context)) {
            combine(resume, favs) { cw, fav -> cw to fav.flatMap { it.list } }
                .mapLatest { (cw, favList) -> try { TvTonight.row(context, p, cw, favList) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null } }
                .distinctUntilChanged()
        } else flowOf(null)
        val pageRows = combine(resume, favs, groups, popular, addonInfo) { cw, fav, gs, pop, info ->
            val favList = fav.flatMap { it.list }
            val rows = ArrayList<TvRow>()
            if (k != null) genreRow(p, k, info.genres)?.let { rows += it }
            if (home) {
                rows += TvRow("resume", s(R.string.home_continue), TvStyle.WIDE, cw.map { TvCard.Resume(it) })
                rows += forYouRow(p, null)
                becauseRow(p, cw, favList)?.let { rows += it }
            } else rows += forYouRow(p, k)
            rows += TvRow(
                "fav", s(R.string.my_list), TvStyle.POSTER, titles(favList),
                after = kinds.mapIndexedNotNull { i, kk -> seeAllFavorites(p, kk, fav[i].count, mixed = home) },
            )
            // The page's one Top 10, out of the catalogs and right after your own rows (docs 5.2).
            val charts = gs.filter { (kk, g) -> info.ranked[kk] == g.name }.mapTo(HashSet()) { it.first }
            val chartKind = top10Kind(k, charts)
            val chart = gs.firstOrNull { (kk, g) -> kk == chartKind && info.ranked[kk] == g.name }
            chart?.let { (kk, g) -> rows += stremioTop10(p, kk, g, home) }
            if (home && pop != null) rows += popularRow(p, pop)
            gs.filter { it !== chart }.mapTo(rows) { (kk, g) ->
                val title = names.catalog(g.name, if (home) kk == Kind.SERIES else null)
                TvRow(
                    key = "cat:$kk:${g.name}", title = title, style = TvStyle.POSTER,
                    cards = emptyList(),
                    loader = { titles(repo.groupPreview(p.id, kk, g.name)) },
                    loadKey = "${p.id}:${p.updatedAt}:$kk:${g.name}",
                    after = listOfNotNull(seeAll(p, kk, g.count, title, group = g.name)),
                    owner = p.id,
                    service = StreamingServices.codeOf(g.name),
                )
            }
            rows
        }
        // Episodes that came out for the shows followed: right after what is being watched.
        val fresh = if (k == null || k == Kind.SERIES) newEpisodes(p) else flowOf(null)
        // Something was turned down (Not for me): For you is made again without it.
        return combine(pageRows, tonight, turnedDown, fresh) { rows, t, _, eps ->
            val at = rows.indexOfFirst { it.key == "resume" } + 1
            val all = if (eps == null) rows else rows.take(at) + eps + rows.drop(at)
            if (t == null) all else listOf(t) + all
        }
    }

    /** The shows followed (My List, Continue watching) that have episodes out and not watched yet: the phone's New episodes. */
    private fun newEpisodes(p: PlaylistEntity): Flow<TvRow?> = feed(p).map { state ->
        val shows = state?.newByShow.orEmpty().filter { it.value.isNotEmpty() }
        if (shows.isEmpty()) return@map null
        TvRow("newEpisodes", s(R.string.r2e_new_title), TvStyle.WIDE, shows.map { (key, eps) ->
            showCard(p, key, eps.first(), context.resources.getQuantityString(R.plurals.r2e_new_count, eps.size, eps.size))
        }, owner = p.id)
    }.distinctUntilChanged()

    /** What comes next of them, by day: the phone's Coming up, a card per show. */
    private fun comingUp(p: PlaylistEntity): Flow<TvRow?> = feed(p).map { state ->
        val now = System.currentTimeMillis()
        val next = state?.upcoming.orEmpty().filter { it.releasedMs > now }.distinctBy { it.showKey }
        if (next.isEmpty()) return@map null
        TvRow("comingUp", s(R.string.r2e_calendar_title), TvStyle.WIDE, next.map { ep ->
            val day = android.text.format.DateUtils.formatDateTime(context, ep.releasedMs, android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_ALL)
            showCard(p, ep.showKey, ep, context.getString(R.string.tv_r3pp_dot_join, context.getString(R.string.tv_r3pp_episode_code, ep.season, ep.episode), day))
        }, owner = p.id)
    }.distinctUntilChanged()

    private fun feed(p: PlaylistEntity): Flow<com.fahadali.lumora.data.stremio.FeedState?> {
        val feed = com.fahadali.lumora.data.stremio.EpisodeFeeds.of(context.app, p.id)
        return kotlinx.coroutines.flow.channelFlow {
            launch { runCatchingQuiet { feed.refresh() } }
            feed.state.collect { send(it) }
        }
    }

    private suspend fun runCatchingQuiet(ask: suspend () -> Unit) = try {
        ask()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("TvRowsSource", "new episodes", e)
    }

    /** A show's card with [said] under its name ([TvRowsSource.SAID]). */
    private fun showCard(p: PlaylistEntity, key: String, ep: com.fahadali.lumora.data.stremio.FeedEpisode, said: String): TvCard {
        return TvCard.Title(ChannelEntity(id = -1, playlistId = p.id, position = 0, name = ep.showName, groupTitle = SAID + said, logo = ep.poster, url = key, kind = Kind.SERIES))
    }

    /**
     * For you (data/taste, the phone's own row): what this profile would like, worked out on the TV from what it watched.
     * Too little watched yet: no row, and no grey stand-ins while it is looked for ([TvRow.quiet]). A new one each day.
     */
    private fun forYouRow(p: PlaylistEntity, k: String?): TvRow = TvRow(
        key = "forYou", title = s(R.string.for_you), style = TvStyle.POSTER, cards = emptyList(), quiet = true, owner = p.id,
        loader = {
            val list = if (p.isStremio) {
                val r = ForYouEngine(app, p.id).picks(app.isMetered())
                if (r.failed) null else r.picks.mapIndexed { i, pick -> pick.preview.toTransientRow(p.id, i) }
            } else PlaylistForYou.picks(app, p.id)
            list?.filter { k == null || it.kind == k }?.let { if (it.size < MIN_RELATED) emptyList() else titles(it.take(ROW_LIMIT)) }
        },
        loadKey = "${p.id}:${p.updatedAt}:foryou:${java.time.LocalDate.now().toEpochDay()}:$k:${TasteStore.of(context).dismissed(p.id).size}",
    )

    /**
     * A Stremio kind's Top 10 (T17): the first ten titles of its ranked catalog ([g], Cinemeta's
     * Popular, in the catalog's own order) not watched yet; fewer than [TOP_MIN]: no row. Its key is
     * the catalog row's, so what the user chose for that row still holds; See all opens the whole
     * catalog.
     */
    private fun stremioTop10(p: PlaylistEntity, kk: String, g: GroupCount, home: Boolean): TvRow {
        val label = s(if (kk == Kind.SERIES) R.string.tv_series else R.string.tv_movies)
        val gridTitle = if (home) "${g.name}  ·  $label" else g.name
        return TvRow(
            key = "cat:$kk:${g.name}",
            title = top10Title(kk),
            style = TvStyle.TOP10,
            cards = emptyList(),
            loader = {
                val watched = app.watchedFor(p.id)
                val list = repo.groupPreview(p.id, kk, g.name).asSequence()
                    .filter { !watched.isWatched(it.url) }
                    .distinctBy { it.url }
                    .take(TOP_COUNT)
                    .toList()
                if (list.size < TOP_MIN) emptyList() else titles(list)
            },
            loadKey = "${p.id}:${p.updatedAt}:$kk:${g.name}:top10",
            after = listOfNotNull(seeAll(p, kk, g.count, gridTitle, group = g.name, limit = TOP_COUNT)),
            owner = p.id,
            rankLabel = rankLabel(kk),
        )
    }

    /** Which kind the page ranks: its own on Movies / Series, Home films first; null: no chart. */
    private fun top10Kind(pageKind: String?, charts: Set<String>): String? = when {
        pageKind != null -> pageKind.takeIf { it in charts }
        Kind.MOVIE in charts -> Kind.MOVIE
        Kind.SERIES in charts -> Kind.SERIES
        else -> null
    }

    /** The genres of [kind] (films or series) for a Stremio profile, as the page's pills offer them. */
    internal fun genres(p: PlaylistEntity, kind: String): List<String> =
        genreOptions(context.app.stremioFor(p.id), if (kind == Kind.SERIES) Stremio.TYPE_SERIES else Stremio.TYPE_MOVIE)

    /**
     * The genres the pills offer for [type] (T8): the genre extra's options of the first catalog
     * that lists them (Cinemeta's Popular when it is installed), in the addon's own words and
     * order. A year list (Cinemeta's "New") isn't genres.
     */
    private fun genreOptions(stremio: StremioRepository, type: String): List<String> =
        stremio.discoverSources(type).firstNotNullOfOrNull { src ->
            src.extraDefs.firstOrNull { d ->
                d.name == GENRE_EXTRA && d.options.isNotEmpty() && !d.options.all { YEAR.matches(it.trim()) }
            }?.options
        }.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    /**
     * The genre pills on Stremio Movies / Series (T8): "All genres ›" (a panel of every genre),
     * then the first [GENRE_PILLS] genres; OK on one opens its grid (Popular / Top rated / New).
     * No genres known: no row.
     */
    private fun genreRow(p: PlaylistEntity, kind: String, genres: List<String>): TvRow? {
        if (genres.isEmpty()) return null
        val kindLabel = s(if (kind == Kind.SERIES) R.string.tv_series else R.string.tv_movies)
        val all = TvTile(
            key = "genres:${p.id}:$kind",
            title = s(R.string.tv_r3_rows_all_genres),
            subtitle = null,
            icon = 0,
            open = { c -> TvGridActivity.genreIntent(c, p.id, kind, null, allTitle(kind)) },
            action = { v -> showGenres(v, p.id, kind, genres, kindLabel) },
        )
        val pills = genres.take(GENRE_PILLS).map { g ->
            TvTile(
                key = "genre:${p.id}:$kind:$g",
                title = g,
                subtitle = null,
                icon = 0,
                open = { c -> TvGridActivity.genreIntent(c, p.id, kind, g, c.getString(R.string.tv_r3_rows_genre_title, g, kindLabel)) },
            )
        }
        return TvRow(key = GENRES_ROW, title = "", style = TvStyle.PILL, cards = emptyList(), before = listOf(all) + pills, owner = p.id)
    }

    private fun allTitle(kind: String) = s(if (kind == Kind.SERIES) R.string.tv_r1_grid_all_series else R.string.tv_r1_grid_all_movies)

    /** "All genres": a panel with every genre (all of this kind first); OK opens that grid. */
    private fun showGenres(v: View, playlistId: Long, kind: String, genres: List<String>, kindLabel: String) {
        val activity = v.context.activity() ?: return
        val items = listOf(
            TvMenu.Item(allTitle(kind)) {
                activity.startActivity(TvGridActivity.genreIntent(activity, playlistId, kind, null, allTitle(kind)))
            },
        ) + genres.map { g ->
            TvMenu.Item(g) {
                val title = activity.getString(R.string.tv_r3_rows_genre_title, g, kindLabel)
                activity.startActivity(TvGridActivity.genreIntent(activity, playlistId, kind, g, title))
            }
        }
        TvMenu.show(
            activity,
            s(if (kind == Kind.SERIES) R.string.tv_r3_rows_series_genres else R.string.tv_r3_rows_movie_genres),
            s(R.string.tv_r3_rows_genres_hint),
            items,
        )
    }

    private tailrec fun Context.activity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> null
    }

    /**
     * "Because you watched <the newest title in Continue watching>"; with nothing watched yet, "More
     * like <the first title in My List>". Its cards come from the related-titles engine (R1-02),
     * yesterday's row for the same title first (kept on disk), and only titles not watched or in
     * Continue watching. Fewer than [MIN_RELATED]: no row.
     */
    private fun becauseRow(p: PlaylistEntity, cw: List<WatchProgressEntity>, favs: List<ChannelEntity>): TvRow? {
        val seed = cw.firstNotNullOfOrNull { e ->
            titleOf(e.url)?.let { (type, id) -> Seed(type, id, Titles.clean(ResumeLabels.of(context, e).title), watched = true) }
                ?.takeIf { it.name.isNotBlank() }
        } ?: favs.firstNotNullOfOrNull { ch ->
            titleOf(ch.url)?.let { (type, id) -> Seed(type, id, Titles.clean(ch.name), watched = false) }
                ?.takeIf { it.name.isNotBlank() }
        } ?: return null
        val title = context.getString(if (seed.watched) R.string.tv_r1_rows_because else R.string.tv_r1_rows_more_like, seed.name)
        return TvRow(
            key = "because", title = title, style = TvStyle.POSTER, cards = emptyList(),
            loader = { related(p.id, seed) },
            loadKey = "because:${p.id}:${seed.key}",
            quiet = true,
            owner = p.id,
        )
    }

    /** Null: no addon answered (the row hides and is asked again later). */
    private suspend fun related(playlistId: Long, seed: Seed): List<TvCard>? {
        val t = PerfLog.now()
        val engine = Related.engine(app, playlistId)
        val exclude = Related.defaultExclude(app, playlistId)
        // The row made for this title in the last day, at once (minus what was watched since).
        val saved = withContext(Dispatchers.IO) { engine.cached(seed.key) }?.filter { keyOf(it) !in exclude }
        val list = saved?.takeIf { it.size >= MIN_RELATED } ?: run {
            // From the addons: a beat after the page is up, so the hero's own meta and backdrop go first.
            delay(RELATED_AFTER_MS)
            val meta = app.stremioFor(playlistId).meta(seed.type, seed.id, saved = true) ?: return null
            engine.forTitle(meta, exclude) ?: return null
        }
        PerfLog.log("tv row because ${seed.key}: ${list.size} titles, +${PerfLog.now() - t}ms")
        return cards(playlistId, list)
    }

    /**
     * The genre the profile watches most: counted over the newest titles in Continue watching
     * (weighted up) and My List, from their metas kept on disk; only the newest title watched may be
     * fetched (it is Because-you-watched's seed, fetched there anyway). Drama, Comedy and Action
     * count for less, so a more telling genre wins a near tie. Only a genre an installed catalog
     * knows is picked (Cinemeta answers an unknown genre with its plain Popular list).
     */
    private fun popularPick(p: PlaylistEntity, resume: Flow<List<WatchProgressEntity>>, favs: Flow<List<Favs>>): Flow<Popular?> =
        combine(resume, favs, app.stremioFor(p.id).addons) { cw, fav, addons ->
            Taste(
                watching = cw.mapNotNull { titleOf(it.url) }.distinct().take(TASTE_TITLES),
                listed = fav.flatMap { it.list }.mapNotNull { titleOf(it.url) }.distinct().take(TASTE_TITLES),
                addons = addons.map { it.base },
            )
        }
            .distinctUntilChanged()
            .mapLatest {
                // After the first rows and the hero are up (reading metas off disk is real work on a
                // TV), and once for a burst of changes at start-up (addons, Continue watching, My List).
                delay(TASTE_AFTER_MS)
                topGenre(p.id, it)
            }
            // The page never waits for the metas: the row comes in when the genre is known.
            .onStart { emit(null) }
            .distinctUntilChanged()

    private suspend fun topGenre(playlistId: Long, taste: Taste): Popular? = withContext(Dispatchers.IO) {
        val stremio = app.stremioFor(playlistId)
        val scores = LinkedHashMap<Pair<String, String>, Double>()
        suspend fun count(type: String, id: String, weight: Double, fetch: Boolean) {
            val meta = try {
                stremio.savedMeta(type, id) ?: if (fetch) stremio.meta(type, id, saved = true) else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: return
            for (g in meta.preview.genres.take(GENRES_PER_TITLE)) {
                val name = g.trim().takeIf { it.isNotEmpty() } ?: continue
                val w = if (BROAD.any { it.equals(name, ignoreCase = true) }) weight * BROAD_WEIGHT else weight
                val key = type to name
                scores[key] = (scores[key] ?: 0.0) + w
            }
        }
        taste.watching.forEachIndexed { i, (type, id) -> count(type, id, WATCHING_WEIGHT, fetch = i == 0) }
        taste.listed.forEachIndexed { i, (type, id) -> count(type, id, 1.0, fetch = i == 0 && taste.watching.isEmpty()) }
        val addons = stremio.addons.value
        // Highest first; a tie keeps the order seen (the newest title's genre first).
        scores.entries.sortedByDescending { it.value }.firstNotNullOfOrNull { (k, _) ->
            val (type, genre) = k
            GenreCatalogs.sources(addons, type).firstNotNullOfOrNull { GenreCatalogs.match(genre, it.options) }
                ?.let { Popular(type, it) }
        }
    }

    private fun popularRow(p: PlaylistEntity, pop: Popular): TvRow {
        val label = s(if (pop.type == Stremio.TYPE_SERIES) R.string.tv_series else R.string.tv_movies)
        return TvRow(
            key = "popular",
            title = context.getString(R.string.tv_r1_rows_popular_in, pop.genre) + "  ·  " + label,
            style = TvStyle.POSTER,
            cards = emptyList(),
            loader = { popularIn(p.id, pop) },
            loadKey = "popular:${p.id}:${pop.type}:${pop.genre}",
            quiet = true,
            owner = p.id,
        )
    }

    private suspend fun popularIn(playlistId: Long, pop: Popular): List<TvCard>? {
        val exclude = Related.defaultExclude(app, playlistId)
        val list = Related.engine(app, playlistId).popularIn(pop.type, pop.genre, exclude) ?: return null
        return cards(playlistId, list)
    }

    /** Related titles as cards (rows that aren't in the database, like search results). */
    internal fun cards(playlistId: Long, list: List<MetaPreview>): List<TvCard> =
        if (list.size < MIN_RELATED) emptyList() else list.mapIndexed { i, m -> TvCard.Title(m.toTransientRow(playlistId, i)) }

    private fun keyOf(m: MetaPreview) = Stremio.key(m.type, m.id)

    // ── Shared ──

    private fun favorites(p: PlaylistEntity, kind: String): Flow<Favs> =
        combine(repo.observeFavoriteRow(p.id, kind), repo.observeFavoriteCount(p.id, kind)) { list, n -> Favs(list, n) }

    /** Every title of [kind], every category counted (what the grid's "all" shows). */
    private fun kindTotal(p: PlaylistEntity, kind: String, hide: Boolean): Flow<Int> =
        repo.observeGroups(p.id, kind, hide).inTurn().map { gs -> gs.sumOf { it.count } }.distinctUntilChanged()

    /** "See all" when the row shows fewer than there are ([count] > [limit]); opens the grid. */
    private fun seeAll(
        p: PlaylistEntity,
        kind: String,
        count: Int,
        gridTitle: String,
        group: String? = null,
        favorites: Boolean = false,
        sort: Int = SORT_DEFAULT,
        subtitle: String? = null,
        /** How many the row shows (a Top 10 shows ten). */
        limit: Int = ROW_LIMIT,
    ): TvTile? {
        if (count <= limit) return null
        return TvTile(
            key = "all:${p.id}:$kind:${group.orEmpty()}:$favorites:$sort",
            title = s(R.string.tv_r1_rows_see_all),
            subtitle = subtitle ?: plural(if (kind == Kind.LIVE) R.plurals.tv_r1_rows_channels else R.plurals.tv_r1_rows_titles, count),
            icon = R.drawable.tv_ic_open,
            open = { c -> TvGridActivity.intent(c, p.id, kind, group, gridTitle, favorites, sort) },
        )
    }

    /** My List's "See all" for one kind; in a row of films and series together it says which. */
    private fun seeAllFavorites(p: PlaylistEntity, kind: String, count: Int, mixed: Boolean): TvTile? {
        val gridTitle = s(
            when (kind) {
                Kind.SERIES -> R.string.tv_my_list_series
                Kind.LIVE -> R.string.home_fav_channels
                else -> R.string.tv_my_list_movies
            },
        )
        val subtitle = if (mixed) plural(if (kind == Kind.SERIES) R.plurals.tv_r1_rows_series else R.plurals.tv_r1_rows_movies, count) else null
        return seeAll(p, kind, count, gridTitle, favorites = true, subtitle = subtitle)
    }

    private fun plural(id: Int, n: Int): String =
        context.resources.getQuantityString(id, n, NumberFormat.getIntegerInstance().format(n))

    /** A title's identity in a row: its url, an Xtream series its series id (no url of its own). */
    private fun identity(ch: ChannelEntity) = ch.url.ifEmpty { "#${ch.streamId ?: ch.id}" }

    /** The title (type, id) behind a Stremio title or episode key; null for IPTV and channels. */
    private fun titleOf(url: String): Pair<String, String>? {
        val (type, id) = Stremio.parseKey(url) ?: return null
        if (type != Stremio.TYPE_MOVIE && type != Stremio.TYPE_SERIES) return null
        // "tt0944947:1:3" -> "tt0944947"; "tmdb:1399:1:3" -> "tmdb:1399"; "kitsu:7442:5" -> "kitsu:7442".
        val base = if (id.startsWith("tt")) id.substringBefore(':') else Stremio.splitForImdb(id)?.first ?: id
        return type to base
    }

    private class Favs(val list: List<ChannelEntity>, val count: Int)

    private class Mine(val movies: Favs, val series: Favs, val live: Favs, val recent: List<ChannelEntity>)

    private data class Seed(val type: String, val id: String, val name: String, val watched: Boolean) {
        val key: String get() = Stremio.key(type, id)
    }

    private data class Popular(val type: String, val genre: String)

    private data class MoreIn(val kind: String, val group: String, val seed: String)

    private data class Taste(val watching: List<Pair<String, String>>, val listed: List<Pair<String, String>>, val addons: List<String>)

    /** Each kind's ranked catalog group (Top 10), and the page's genres (Movies / Series). */
    private data class AddonInfo(val ranked: Map<String, String>, val genres: List<String>)

    companion object {
        /** Counts what was turned down in this run ("Not for me"), so the rows that suggest are made again. */
        private val turnedDown = kotlinx.coroutines.flow.MutableStateFlow(0)

        fun turnDown(context: Context, ch: ChannelEntity) {
            TasteStore.of(context).dismiss(ch.playlistId, Related.titleKey(ch.url) ?: ch.url)
            turnedDown.value++
        }

        /** Before a line a wide card says under its title, carried where a playlist's title has its group. */
        const val SAID = '\u0001'
        private const val WATCHED = 40
        private const val SOURCE_TAG = "TvRowsSource"
        /** PlaylistRepository's HOME_ROW_LIMIT: a row shows at most this many titles. */
        private const val ROW_LIMIT = 24
        private const val STATE_ROW_MAX = 120
        /** A channels-only playlist's Home: this many of its groups. */
        private const val LIVE_GROUPS = 12
        /** A related row with fewer titles than this isn't worth a row. */
        private const val MIN_RELATED = 6
        private const val MIN_CATEGORIES = 2
        private const val TASTE_TITLES = 6
        private const val TASTE_AFTER_MS = 1_500L
        private const val RELATED_AFTER_MS = 800L
        private const val GENRES_PER_TITLE = 3
        private const val WATCHING_WEIGHT = 1.5
        private const val BROAD_WEIGHT = 0.6
        private val BROAD = listOf("Drama", "Comedy", "Action")

        /** A Top 10 row: ten titles; fewer than five isn't a chart (no row). */
        private const val TOP_COUNT = 10
        private const val TOP_MIN = 5
        /** Genre pills after "All genres". */
        private const val GENRE_PILLS = 10
        private const val GENRES_ROW = "genres"
        private const val GENRE_EXTRA = "genre"
        private val YEAR = Regex("""^\d{4}$""")
    }
}

/** What a state of My List is called. */
internal fun listStateName(state: ListState): Int = when (state) {
    ListState.WATCHING -> R.string.hub_watching
    ListState.PLAN -> R.string.list_state_plan
    ListState.HOLD -> R.string.list_state_hold
    ListState.DONE -> R.string.list_state_done
    ListState.DROPPED -> R.string.hub_dropped
}
