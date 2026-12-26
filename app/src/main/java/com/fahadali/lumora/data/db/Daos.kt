package com.fahadali.lumora.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * A name without the separators [com.fahadali.lumora.data.SearchText.COMPACT_DROPS] lists (space,
 * "-", ":", ".", "'", "’", tatweel), for the compact match: "Spider-Man: Homecoming" ->
 * "SpiderManHomecoming". Keep the two lists the same.
 */
private const val COMPACT_NAME =
    "replace(replace(replace(replace(replace(replace(replace(c.name, ' ', ''), '-', ''), ':', ''), '.', ''), '''', ''), char(8217), ''), char(1600), '')"

/** [COMPACT_NAME] for a programme's title (guide search). */
private const val COMPACT_TITLE =
    "replace(replace(replace(replace(replace(replace(replace(title, ' ', ''), '-', ''), ':', ''), '.', ''), '''', ''), char(8217), ''), char(1600), '')"

/**
 * B15: the search match of [com.fahadali.lumora.data.SearchText.Patterns] on the RAW name (no
 * folded column): the cheap LIKE prefilters first (the second only for names in plain ASCII: a
 * name's length in characters and in bytes differ once it holds anything else), then the folded,
 * the as-typed and the compact GLOB patterns.
 */
private const val NAME_MATCHES =
    "(:skeleton IS NULL OR c.name LIKE :skeleton)" +
        " AND (:asciiSkeleton IS NULL OR c.name LIKE :asciiSkeleton OR length(c.name) <> length(CAST(c.name AS BLOB)))" +
        " AND (c.name GLOB :any" +
        " OR (:literal IS NOT NULL AND c.name GLOB :literal)" +
        " OR (:compact IS NOT NULL AND $COMPACT_NAME GLOB :compact))"

/** Hide adult content (Settings): the same test every channel query uses. */
private const val NOT_ADULT_C =
    "(:hideAdult = 0 OR NOT (lower(c.groupTitle) LIKE '%adult%' OR lower(c.groupTitle) LIKE '%xxx%' OR c.groupTitle LIKE '%18+%' OR lower(c.groupTitle) LIKE '%porn%'))"

// ── R3-02: the grids' facts (title_facts, v6). Whole queries are constants so GridQueryTest runs the very same text. ──

/**
 * A channel row's facts ([TitleFactsEntity]): a Stremio key's are every profile's (owner 0), an
 * IPTV url's its playlist's. The table's primary key (owner, url) answers it.
 */
internal const val FACTS_JOIN =
    "LEFT JOIN title_facts tf ON tf.owner = (CASE WHEN c.url LIKE 'stremio:%' THEN 0 ELSE c.playlistId END) AND tf.url = c.url"

/*
 * Two ways of writing that a playlist of 200,000 titles needs (measured 2026-12-26; both read the whole list before):
 *  - "groupTitle BETWEEN COALESCE(:group, '') AND COALESCE(:group, X'')" is "this category, or all with null", as a range the
 *    index can look up (any text is between '' and an empty blob). With "(:group IS NULL OR ...)" it can't.
 *  - "favorites f CROSS JOIN channels c": SQLite's word for "in this order". It went through every title looking for a favourite.
 */

/** A channel row that isn't in a group its owner hid ([HiddenGroupEntity]). */
private const val NOT_HIDDEN_C =
    "NOT EXISTS (SELECT 1 FROM hidden_groups h WHERE h.playlistId = c.playlistId AND h.kind = c.kind AND h.name = c.groupTitle)"

/** ... and wasn't hidden itself ([com.fahadali.lumora.data.CategoryPrefs.ONE]): not in its own group either. */
private const val NOT_GONE_C =
    "NOT EXISTS (SELECT 1 FROM hidden_groups h WHERE h.playlistId = c.playlistId AND h.kind = 'url' AND h.name = c.url)"

/** A grid's rows and their My List flag (every grid query starts so). */
private const val GRID_ROWS = " FROM channels c LEFT JOIN favorites f ON f.playlistId = c.playlistId AND f.url = c.url"

/**
 * What a grid lists: [ChannelDao.pageChannels]' rows without a search (a group or all, My List
 * only or not, "Hide adult content").
 */
private const val GRID_WHERE =
    " WHERE c.playlistId = :playlistId" +
        " AND c.kind = :kind" +
        " AND c.groupTitle BETWEEN COALESCE(:group, '') AND COALESCE(:group, X'')" +
        " AND (:favoritesOnly = 0 OR f.url IS NOT NULL)" +
        " AND $NOT_ADULT_C" +
        " AND (:group IS NOT NULL OR :favoritesOnly = 1 OR $NOT_HIDDEN_C) AND (:favoritesOnly = 1 OR $NOT_GONE_C)"

/**
 * [GRID_WHERE]'s rows with their facts, narrowed by a genre (as the addon spells it, any case)
 * and a decade (1990 = 1990-1999) when given. Titles without facts pass only when neither is set.
 */
private const val GRID_FROM =
    GRID_ROWS +
        " $FACTS_JOIN" +
        GRID_WHERE +
        " AND (:genre IS NULL OR tf.genres LIKE '%|' || :genre || '|%')" +
        " AND (:decade IS NULL OR tf.year BETWEEN :decade AND :decade + 9)"

/** [ChannelDao.pageChannels]' order without a search: [sort] 1 newest added, 2 rating, 3 A-Z, else the list's own. */
private const val GRID_ORDER_PLAIN =
    "(CASE WHEN :sort = 1 THEN c.addedAt END) DESC," +
        " (CASE WHEN :sort = 2 THEN CAST(c.rating AS REAL) END) DESC," +
        " (CASE WHEN :sort = 3 THEN lower(c.name) END) ASC," +
        " CASE WHEN :favoritesOnly = 1 THEN f.addedAt ELSE c.position END"

/**
 * [GRID_ORDER_PLAIN] plus 4 (SORT_YEAR): newest release first (the facts' year, then its last
 * year), titles without a year last, each part then in the list's own order.
 */
private const val GRID_ORDER =
    "(CASE WHEN :sort = 4 THEN tf.year IS NULL END)," +
        " (CASE WHEN :sort = 4 THEN tf.year END) DESC," +
        " (CASE WHEN :sort = 4 THEN tf.yearEnd END) DESC, " +
        GRID_ORDER_PLAIN

/** A grid with facts, one tile per row ([ChannelDao.pageGridFlat]). */
internal const val GRID_FLAT_SQL =
    "SELECT c.*, (f.url IS NOT NULL) AS isFavorite, 1 AS versions, c.position AS primaryPosition" +
        GRID_FROM +
        " ORDER BY $GRID_ORDER"

/** One tile per title: rows of one title key together; a row without one (imported before v6) alone. */
private const val GRID_BY_TITLE = " GROUP BY COALESCE(c.titleKey, 'id:' || c.id)"

/**
 * An IPTV "All" list, one tile per title (P33, [ChannelDao.pageGridGrouped]): rows of one
 * [ChannelEntity.titleKey] together (a row without one, imported before v6, stays alone). The
 * tile is the title's first version in the list's order: SQLite gives the bare columns of the row
 * MIN() picked, so the sorts apply to that row. [versions]: how many the list has.
 */
internal const val GRID_GROUPED_SQL =
    "SELECT c.*, (f.url IS NOT NULL) AS isFavorite, COUNT(*) AS versions, MIN(c.position) AS primaryPosition" +
        GRID_FROM +
        GRID_BY_TITLE +
        " ORDER BY $GRID_ORDER"

/**
 * [GRID_GROUPED_SQL] with no genre, no decade and no year sort ([ChannelDao.pageGridGroupedPlain]):
 * the same tiles in the same order without the facts join, so an "All" list doesn't pay for it,
 * and isn't re-read every time facts are written (a paging source re-runs on any change to a
 * table its query reads; a 100k-row list costs about a second each time).
 */
internal const val GRID_GROUPED_PLAIN_SQL =
    "SELECT c.*, (f.url IS NOT NULL) AS isFavorite, COUNT(*) AS versions, MIN(c.position) AS primaryPosition" +
        GRID_ROWS +
        GRID_WHERE +
        GRID_BY_TITLE +
        " ORDER BY $GRID_ORDER_PLAIN"

/**
 * A grid's titles counted per genre list (titles without facts don't count): a title's versions
 * with the same list count once (PlaylistRepository.gridGenres adds the lists up per genre).
 */
internal const val GRID_GENRES_SQL =
    "SELECT tf.genres AS genres, COUNT(DISTINCT COALESCE(c.titleKey, c.url)) AS count" +
        GRID_ROWS +
        " $FACTS_JOIN" +
        GRID_WHERE +
        " AND tf.genres IS NOT NULL" +
        " GROUP BY tf.genres"

/** A grid's titles counted per decade, newest first (titles without a year don't count). */
internal const val GRID_DECADES_SQL =
    "SELECT (tf.year / 10) * 10 AS decade, COUNT(DISTINCT COALESCE(c.titleKey, c.url)) AS count" +
        GRID_ROWS +
        " $FACTS_JOIN" +
        GRID_WHERE +
        " AND tf.year IS NOT NULL" +
        " GROUP BY (tf.year / 10)" +
        " ORDER BY decade DESC"

/**
 * Every version of one title ([ChannelDao.versionsOf]). "position + 0": ordered by the bare
 * column, SQLite (no ANALYZE statistics on a phone) walked the (playlistId, position) index
 * through the whole playlist to skip sorting three rows (~150 ms on 100k rows) instead of
 * looking the title key up (~0.2 ms). GridQueryTest checks the plan.
 */
internal const val VERSIONS_SQL =
    "SELECT c.*, (f.url IS NOT NULL) AS isFavorite" +
        GRID_ROWS +
        " WHERE c.playlistId = :playlistId AND c.kind = :kind AND c.titleKey = :titleKey" +
        " AND $NOT_ADULT_C" +
        " ORDER BY c.position + 0"

/** My List by release (SORT_YEAR): newest first, titles without a year last, then newest added. */
private const val FAVORITES_BY_YEAR_ORDER =
    " GROUP BY c.url" +
        " ORDER BY (tf.year IS NULL), tf.year DESC, tf.yearEnd DESC, f.addedAt DESC, c.url"

/** [ChannelDao.pageFavorites] by release (R3-07's "Newest release" on My List). */
internal const val FAVORITES_BY_YEAR_SQL =
    "SELECT c.*, 1 AS isFavorite" +
        " FROM favorites f" +
        " CROSS JOIN channels c ON c.playlistId = f.playlistId AND c.url = f.url" +
        " $FACTS_JOIN" +
        " WHERE f.playlistId = :playlistId" +
        " AND c.kind IN (:kinds)" +
        " AND (:query = '' OR c.name LIKE '%' || :query || '%')" +
        " AND $NOT_ADULT_C" +
        FAVORITES_BY_YEAR_ORDER

/** [FAVORITES_BY_YEAR_SQL] with the folded search of [ChannelDao.pageFavoritesFolded] (B15). */
internal const val FAVORITES_BY_YEAR_FOLDED_SQL =
    "SELECT c.*, 1 AS isFavorite" +
        " FROM favorites f" +
        " CROSS JOIN channels c ON c.playlistId = f.playlistId AND c.url = f.url" +
        " $FACTS_JOIN" +
        " WHERE f.playlistId = :playlistId" +
        " AND c.kind IN (:kinds)" +
        " AND $NAME_MATCHES" +
        " AND $NOT_ADULT_C" +
        FAVORITES_BY_YEAR_ORDER

/**
 * Facts nobody needs any more: unchanged for [TitleFactsDao.prune]'s `before` and no row, resume
 * point or favourite has their url. Each NOT IN is one pass over its table (SQLite builds the
 * list once, and only when an old row is there to test): channels has no url index.
 */
internal const val PRUNE_FACTS_SQL =
    "DELETE FROM title_facts WHERE updatedAt < :before" +
        " AND url NOT IN (SELECT url FROM channels)" +
        " AND url NOT IN (SELECT url FROM watch_progress)" +
        " AND url NOT IN (SELECT url FROM favorites)"

@Dao
interface PlaylistDao {
    /** A guide (XMLTV) address of the user's own; refreshes never touch it. */
    @Query("UPDATE playlists SET epgOverride = :url WHERE id = :id")
    suspend fun setEpgOverride(id: Long, url: String?)

    @Query("SELECT * FROM playlists ORDER BY createdAt")
    fun observeAll(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :id")
    fun observe(id: Long): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun get(id: Long): PlaylistEntity?

    @Query("SELECT * FROM playlists ORDER BY createdAt")
    suspend fun getAll(): List<PlaylistEntity>

    @Insert
    suspend fun insert(playlist: PlaylistEntity): Long

    @Update
    suspend fun update(playlist: PlaylistEntity)

    @Query("UPDATE playlists SET lastError = :error WHERE id = :id")
    suspend fun setError(id: Long, error: String?)

    /**
     * What a refresh actually learned — and NOTHING else. A refresh used to write the whole row
     * back from the copy it started with, so renaming a playlist (or changing its password or user
     * agent) while it was updating was silently undone a minute later.
     */
    @Query(
        """
        UPDATE playlists SET channelCount = :channelCount, updatedAt = :updatedAt, lastError = NULL,
            epgUrl = COALESCE(:epgUrl, epgUrl)
        WHERE id = :id
        """
    )
    suspend fun updateAfterRefresh(id: Long, channelCount: Int, updatedAt: Long, epgUrl: String? = null)

    /** Xtream account facts, which only the server can tell us. */
    @Query(
        """
        UPDATE playlists SET expiresAt = :expiresAt, maxConnections = :maxConnections,
            accountStatus = :accountStatus, serverTimezone = :serverTimezone
        WHERE id = :id
        """
    )
    suspend fun updateXtreamAccount(
        id: Long,
        expiresAt: Long?,
        maxConnections: Int?,
        accountStatus: String?,
        serverTimezone: String?,
    )

    /**
     * A playlist added as an Xtream get.php link moves over to the Xtream API: those three columns
     * and nothing else (a refresh never writes the whole row back: a rename made meanwhile stayed
     * lost, CLAUDE.md 2026-10-19).
     */
    @Query("UPDATE playlists SET source = :source, xtreamUser = :user, xtreamPass = :pass WHERE id = :id")
    suspend fun upgradeToXtream(id: Long, source: String, user: String, pass: String)

    /** The address that answered (PlainHttp), alone: see [upgradeToXtream]. */
    @Query("UPDATE playlists SET source = :source WHERE id = :id")
    suspend fun setSource(id: Long, source: String)

    /** That column only: a rename made meanwhile stays. */
    @Query("UPDATE playlists SET epgUpdatedAt = :at WHERE id = :id")
    suspend fun guideUpdated(id: Long, at: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface ChannelDao {
    @Insert
    suspend fun insertAll(channels: List<ChannelEntity>)

    /** Addon "error / no content" stand-in items that slipped into catalogs. */
    @Query("""DELETE FROM channels WHERE url LIKE 'stremio:%' AND (lower(name) LIKE '%error loading%' OR lower(name) IN ('no content', 'no results', 'error', 'nothing found'))""")
    suspend fun deletePlaceholders(): Int

    @Query("DELETE FROM channels WHERE playlistId = :playlistId")
    suspend fun deleteForPlaylist(playlistId: Long)

    @androidx.room.Update
    suspend fun updateAll(channels: List<ChannelEntity>)

    @Query("SELECT id FROM channels WHERE playlistId = :playlistId")
    suspend fun idsOf(playlistId: Long): List<Long>

    /** At most 900 at a time. */
    @Query("SELECT * FROM channels WHERE playlistId = :playlistId AND url IN (:urls)")
    suspend fun byUrls(playlistId: Long, urls: List<String>): List<ChannelEntity>

    @Query("DELETE FROM channels WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT kind, COUNT(*) AS count FROM channels WHERE playlistId = :playlistId GROUP BY kind")
    fun observeKinds(playlistId: Long): Flow<List<KindCount>>

    /** How many channels of each group their owner hid one by one: they don't count. From the hidden ones, so it costs nothing. */
    @Query(
        """
        SELECT c.groupTitle AS name, COUNT(*) AS count FROM hidden_groups h
        CROSS JOIN channels c ON c.playlistId = h.playlistId AND c.url = h.name
        WHERE h.playlistId = :playlistId AND h.kind = 'url' AND c.kind = :kind
        GROUP BY c.groupTitle
        """
    )
    fun observeHiddenOnes(playlistId: Long, kind: String): Flow<List<GroupCount>>

    // The LIMIT keeps the adult words outside: asked once per category, not once per title (140,000 films: 199 ms -> 43).
    @Query(
        """
        SELECT name, count FROM (
            SELECT groupTitle AS name, COUNT(*) AS count, MIN(position) AS firstAt FROM channels
            WHERE playlistId = :playlistId AND kind = :kind
            GROUP BY groupTitle LIMIT -1
        )
        WHERE (:hideAdult = 0 OR NOT (lower(name) LIKE '%adult%' OR lower(name) LIKE '%xxx%' OR name LIKE '%18+%' OR lower(name) LIKE '%porn%'))
        ORDER BY firstAt
        """
    )
    fun observeGroups(playlistId: Long, kind: String, hideAdult: Boolean): Flow<List<GroupCount>>

    /**
     * One per title: a favourite whose title sits in two catalogs (Popular and Featured) has two
     * rows, and the count said 2 for it.
     */
    @Query(
        """
        SELECT COUNT(DISTINCT c.url) FROM favorites f
        CROSS JOIN channels c ON c.playlistId = f.playlistId AND c.url = f.url
        WHERE f.playlistId = :playlistId AND c.kind = :kind
        """
    )
    fun observeFavoriteCount(playlistId: Long, kind: String): Flow<Int>

    /**
     * My List as a grid (R1-10, P8): one card per title, films and series together when [kinds]
     * holds both. [sort] 2 = rating, 3 = A-Z, anything else = date added, newest first. The url
     * tie-break keeps the order stable, which a paged GROUP BY needs (pages would repeat or skip).
     */
    @Query(
        """
        SELECT c.*, 1 AS isFavorite
        FROM favorites f
        CROSS JOIN channels c ON c.playlistId = f.playlistId AND c.url = f.url
        WHERE f.playlistId = :playlistId
          AND c.kind IN (:kinds)
          AND (:query = '' OR c.name LIKE '%' || :query || '%')
          AND (:hideAdult = 0 OR NOT (lower(c.groupTitle) LIKE '%adult%' OR lower(c.groupTitle) LIKE '%xxx%' OR c.groupTitle LIKE '%18+%' OR lower(c.groupTitle) LIKE '%porn%'))
        GROUP BY c.url
        ORDER BY
          (CASE WHEN :sort = 2 THEN CAST(c.rating AS REAL) END) DESC,
          (CASE WHEN :sort = 3 THEN lower(c.name) END) ASC,
          f.addedAt DESC,
          c.url
        """
    )
    fun pageFavorites(
        playlistId: Long,
        kinds: List<String>,
        query: String,
        hideAdult: Boolean,
        sort: Int,
    ): PagingSource<Int, ChannelRow>

    /** [pageFavorites] with a search that ignores case, accents and Arabic letter forms (B15). */
    @Query(
        """
        SELECT c.*, 1 AS isFavorite
        FROM favorites f
        CROSS JOIN channels c ON c.playlistId = f.playlistId AND c.url = f.url
        WHERE f.playlistId = :playlistId
          AND c.kind IN (:kinds)
          AND $NAME_MATCHES
          AND $NOT_ADULT_C
        GROUP BY c.url
        ORDER BY
          (CASE WHEN :sort = 2 THEN CAST(c.rating AS REAL) END) DESC,
          (CASE WHEN :sort = 3 THEN lower(c.name) END) ASC,
          f.addedAt DESC,
          c.url
        """
    )
    fun pageFavoritesFolded(
        playlistId: Long,
        kinds: List<String>,
        any: String,
        literal: String?,
        compact: String?,
        skeleton: String?,
        asciiSkeleton: String?,
        hideAdult: Boolean,
        sort: Int,
    ): PagingSource<Int, ChannelRow>

    /** [pageFavorites] by release, newest first (SORT_YEAR, R3-02): the titles' facts decide. */
    @Query(FAVORITES_BY_YEAR_SQL)
    fun pageFavoritesByYear(
        playlistId: Long,
        kinds: List<String>,
        query: String,
        hideAdult: Boolean,
    ): PagingSource<Int, ChannelRow>

    /** [pageFavoritesFolded] by release, newest first (SORT_YEAR). */
    @Query(FAVORITES_BY_YEAR_FOLDED_SQL)
    fun pageFavoritesFoldedByYear(
        playlistId: Long,
        kinds: List<String>,
        any: String,
        literal: String?,
        compact: String?,
        skeleton: String?,
        asciiSkeleton: String?,
        hideAdult: Boolean,
    ): PagingSource<Int, ChannelRow>

    /** My List newest first, films and series together (Home's row), one card per title. */
    @Query(
        """
        SELECT c.* FROM favorites f
        CROSS JOIN channels c ON c.playlistId = f.playlistId AND c.url = f.url
        WHERE f.playlistId = :playlistId AND c.kind IN (:kinds)
        GROUP BY c.url ORDER BY f.addedAt DESC, c.url LIMIT :limit
        """
    )
    fun observeFavoriteTitles(playlistId: Long, kinds: List<String>, limit: Int): Flow<List<ChannelEntity>>

    /** Every favourite of a playlist as stored (the Stremio Library sync compares their dates). */
    @Query("SELECT * FROM favorites WHERE playlistId = :playlistId")
    suspend fun favoritesFor(playlistId: Long): List<FavoriteEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE playlistId = :playlistId AND url = :url)")
    fun observeIsFavorite(playlistId: Long, url: String): Flow<Boolean>

    /**
     * One query for every channel list in the app: a group, all channels,
     * favorites only, and/or a search. `group = null` means all groups.
     */
    @Query(
        """
        SELECT c.*, (f.url IS NOT NULL) AS isFavorite
        FROM channels c
        LEFT JOIN favorites f ON f.playlistId = c.playlistId AND f.url = c.url
        WHERE c.playlistId = :playlistId
          AND c.kind = :kind
          AND c.groupTitle BETWEEN COALESCE(:group, '') AND COALESCE(:group, X'')
          AND (:favoritesOnly = 0 OR f.url IS NOT NULL)
          AND (:query = '' OR c.name LIKE '%' || :query || '%')
          AND (:hideAdult = 0 OR NOT (lower(c.groupTitle) LIKE '%adult%' OR lower(c.groupTitle) LIKE '%xxx%' OR c.groupTitle LIKE '%18+%' OR lower(c.groupTitle) LIKE '%porn%'))
          AND (:group IS NOT NULL OR :favoritesOnly = 1 OR $NOT_HIDDEN_C) AND (:favoritesOnly = 1 OR $NOT_GONE_C)
        ORDER BY
          CASE WHEN :query = '' THEN 0
               WHEN c.name LIKE :query THEN 0
               WHEN c.name LIKE :query || '%' OR c.name LIKE '%: ' || :query || '%' OR c.name LIKE '%| ' || :query || '%' THEN 1
               WHEN c.name LIKE '% ' || :query || '%' THEN 2
               ELSE 3 END,
          (CASE WHEN :sort = 1 THEN c.addedAt END) DESC,
          (CASE WHEN :sort = 2 THEN CAST(c.rating AS REAL) END) DESC,
          (CASE WHEN :sort = 3 THEN lower(c.name) END) ASC,
          CASE WHEN :favoritesOnly = 1 THEN f.addedAt ELSE c.position END
        """
    )
    fun pageChannels(
        playlistId: Long,
        kind: String,
        group: String?,
        favoritesOnly: Boolean,
        query: String,
        hideAdult: Boolean,
        sort: Int,
    ): PagingSource<Int, ChannelRow>

    /**
     * [pageChannels] searching with [com.fahadali.lumora.data.SearchText.Patterns] (B15): case,
     * accents, hyphens and Arabic letter forms don't matter. Best matches first (the whole name,
     * its start or a tag's end ("EN| Dune"), a word's start), then the list's own order.
     */
    @Query(
        """
        SELECT c.*, (f.url IS NOT NULL) AS isFavorite
        FROM channels c
        LEFT JOIN favorites f ON f.playlistId = c.playlistId AND f.url = c.url
        WHERE c.playlistId = :playlistId
          AND c.kind = :kind
          AND c.groupTitle BETWEEN COALESCE(:group, '') AND COALESCE(:group, X'')
          AND (:favoritesOnly = 0 OR f.url IS NOT NULL)
          AND $NAME_MATCHES
          AND $NOT_ADULT_C
          AND (:group IS NOT NULL OR :favoritesOnly = 1 OR $NOT_HIDDEN_C) AND (:favoritesOnly = 1 OR $NOT_GONE_C)
        ORDER BY
          CASE WHEN c.name GLOB :exact THEN 0
               WHEN c.name GLOB :prefix OR c.name GLOB ('*[:|] ' || :prefix) THEN 1
               WHEN c.name GLOB :word THEN 2
               ELSE 3 END,
          (CASE WHEN :sort = 1 THEN c.addedAt END) DESC,
          (CASE WHEN :sort = 2 THEN CAST(c.rating AS REAL) END) DESC,
          (CASE WHEN :sort = 3 THEN lower(c.name) END) ASC,
          CASE WHEN :favoritesOnly = 1 THEN f.addedAt ELSE c.position END
        """
    )
    fun pageChannelsFolded(
        playlistId: Long,
        kind: String,
        group: String?,
        favoritesOnly: Boolean,
        any: String,
        literal: String?,
        compact: String?,
        skeleton: String?,
        asciiSkeleton: String?,
        exact: String,
        prefix: String,
        word: String,
        hideAdult: Boolean,
        sort: Int,
    ): PagingSource<Int, ChannelRow>

    // ── Grids with facts (R3-02: P31 / P32 / P33) ──

    /**
     * A poster grid filtered by the titles' facts or sorted by release ([GRID_FLAT_SQL]):
     * [genre] / [decade] null = any. With neither and [sort] not 4 it lists what [pageChannels]
     * lists without a search (PlaylistRepository.pageGrid pages that one then: no join).
     */
    @Query(GRID_FLAT_SQL)
    fun pageGridFlat(
        playlistId: Long,
        kind: String,
        group: String?,
        favoritesOnly: Boolean,
        hideAdult: Boolean,
        sort: Int,
        genre: String?,
        decade: Int?,
    ): PagingSource<Int, GridRowDb>

    /** [pageGridFlat] with one tile per title ([GRID_GROUPED_SQL], P33: IPTV All movies / All series). */
    @Query(GRID_GROUPED_SQL)
    fun pageGridGrouped(
        playlistId: Long,
        kind: String,
        group: String?,
        favoritesOnly: Boolean,
        hideAdult: Boolean,
        sort: Int,
        genre: String?,
        decade: Int?,
    ): PagingSource<Int, GridRowDb>

    /**
     * [pageGridGrouped] with no genre, decade or year sort ([GRID_GROUPED_PLAIN_SQL]): the same
     * tiles without the facts join, so facts being written don't re-run it.
     */
    @Query(GRID_GROUPED_PLAIN_SQL)
    fun pageGridGroupedPlain(
        playlistId: Long,
        kind: String,
        group: String?,
        favoritesOnly: Boolean,
        hideAdult: Boolean,
        sort: Int,
    ): PagingSource<Int, GridRowDb>

    /** A grid's genre lists with their title counts ([GRID_GENRES_SQL]); PlaylistRepository.gridGenres splits them. */
    @Query(GRID_GENRES_SQL)
    suspend fun gridGenreLists(playlistId: Long, kind: String, group: String?, favoritesOnly: Boolean, hideAdult: Boolean): List<GenreListCount>

    /** A grid's decades with their title counts, newest first ([GRID_DECADES_SQL]). */
    @Query(GRID_DECADES_SQL)
    suspend fun gridDecades(playlistId: Long, kind: String, group: String?, favoritesOnly: Boolean, hideAdult: Boolean): List<DecadeCount>

    /** Every version of one title in a playlist (P33), in the list's order, with its My List flag ([VERSIONS_SQL]). */
    @Query(VERSIONS_SQL)
    suspend fun versionsOf(playlistId: Long, kind: String, titleKey: String, hideAdult: Boolean): List<ChannelRow>

    /** Search's tab counts: how many of each kind match [query] (the same rules as [pageChannels]), in one pass. */
    @Query(
        """
        SELECT c.kind AS kind, COUNT(*) AS count
        FROM channels c
        WHERE c.playlistId = :playlistId
          AND c.name LIKE '%' || :query || '%'
          AND (:hideAdult = 0 OR NOT (lower(c.groupTitle) LIKE '%adult%' OR lower(c.groupTitle) LIKE '%xxx%' OR c.groupTitle LIKE '%18+%' OR lower(c.groupTitle) LIKE '%porn%'))
          AND $NOT_HIDDEN_C AND $NOT_GONE_C
        GROUP BY c.kind
        """
    )
    suspend fun countMatching(playlistId: Long, query: String, hideAdult: Boolean): List<KindCount>

    /** [countMatching] with the rules of [pageChannelsFolded] (the tabs count what the lists show). */
    @Query(
        """
        SELECT c.kind AS kind, COUNT(*) AS count
        FROM channels c
        WHERE c.playlistId = :playlistId
          AND $NAME_MATCHES
          AND $NOT_ADULT_C
          AND $NOT_HIDDEN_C AND $NOT_GONE_C
        GROUP BY c.kind
        """
    )
    suspend fun countMatchingFolded(
        playlistId: Long,
        any: String,
        literal: String?,
        compact: String?,
        skeleton: String?,
        asciiSkeleton: String?,
        hideAdult: Boolean,
    ): List<KindCount>

    @Query(
        """
        SELECT c.* FROM channels c
        LEFT JOIN favorites f ON f.playlistId = c.playlistId AND f.url = c.url
        WHERE c.playlistId = :playlistId
          AND c.kind = :kind
          AND c.groupTitle BETWEEN COALESCE(:group, '') AND COALESCE(:group, X'')
          AND (:favoritesOnly = 0 OR f.url IS NOT NULL)
          AND (:hideAdult = 0 OR NOT (lower(c.groupTitle) LIKE '%adult%' OR lower(c.groupTitle) LIKE '%xxx%' OR c.groupTitle LIKE '%18+%' OR lower(c.groupTitle) LIKE '%porn%'))
          AND (:group IS NOT NULL OR :favoritesOnly = 1 OR $NOT_HIDDEN_C) AND (:favoritesOnly = 1 OR $NOT_GONE_C)
        ORDER BY CASE WHEN :favoritesOnly = 1 THEN f.addedAt ELSE c.position END
        """
    )
    suspend fun channelsForZapping(
        playlistId: Long,
        kind: String,
        group: String?,
        favoritesOnly: Boolean,
        hideAdult: Boolean,
    ): List<ChannelEntity>

    /**
     * Search without paging (the TV app shows results as short rows): best matches first. With
     * "Hide adult content" on, adult categories stay out of it too (they showed in the TV's search).
     */
    @Query(
        """
        SELECT * FROM channels WHERE playlistId = :playlistId AND kind = :kind AND name LIKE '%' || :query || '%'
          AND (:hideAdult = 0 OR NOT (lower(groupTitle) LIKE '%adult%' OR lower(groupTitle) LIKE '%xxx%' OR groupTitle LIKE '%18+%' OR lower(groupTitle) LIKE '%porn%'))
          AND NOT EXISTS (SELECT 1 FROM hidden_groups h WHERE h.playlistId = channels.playlistId AND (h.kind = channels.kind AND h.name = channels.groupTitle OR h.kind = 'url' AND h.name = channels.url))
        ORDER BY CASE WHEN name LIKE :query || '%' THEN 0 WHEN name LIKE '% ' || :query || '%' OR name LIKE '%: ' || :query || '%' THEN 1 ELSE 2 END,
          position
        LIMIT :limit
        """
    )
    suspend fun search(playlistId: Long, kind: String, query: String, limit: Int, hideAdult: Boolean): List<ChannelEntity>

    /**
     * The local half of search (R1-10, P30): the same ranking as [search], one row per title (a
     * film in two catalogs is one result), with its My List flag.
     */
    @Query(
        """
        SELECT c.*, (f.url IS NOT NULL) AS isFavorite
        FROM channels c
        LEFT JOIN favorites f ON f.playlistId = c.playlistId AND f.url = c.url
        WHERE c.playlistId = :playlistId AND c.kind = :kind AND c.name LIKE '%' || :query || '%'
          AND (:hideAdult = 0 OR NOT (lower(c.groupTitle) LIKE '%adult%' OR lower(c.groupTitle) LIKE '%xxx%' OR c.groupTitle LIKE '%18+%' OR lower(c.groupTitle) LIKE '%porn%'))
          AND $NOT_HIDDEN_C AND $NOT_GONE_C
        GROUP BY c.url
        ORDER BY CASE WHEN c.name LIKE :query || '%' THEN 0 WHEN c.name LIKE '% ' || :query || '%' OR c.name LIKE '%: ' || :query || '%' THEN 1 ELSE 2 END,
          c.position, c.url
        LIMIT :limit
        """
    )
    suspend fun searchRows(playlistId: Long, kind: String, query: String, limit: Int, hideAdult: Boolean): List<ChannelRow>

    /** [searchRows] with the rules of [pageChannelsFolded] (B15); also what grouped search reads (P33). */
    @Query(
        """
        SELECT c.*, (f.url IS NOT NULL) AS isFavorite
        FROM channels c
        LEFT JOIN favorites f ON f.playlistId = c.playlistId AND f.url = c.url
        WHERE c.playlistId = :playlistId AND c.kind = :kind
          AND $NAME_MATCHES
          AND $NOT_ADULT_C
          AND $NOT_HIDDEN_C AND $NOT_GONE_C
        GROUP BY c.url
        ORDER BY CASE WHEN c.name GLOB :exact OR c.name GLOB :prefix THEN 0
                      WHEN c.name GLOB :word OR c.name GLOB ('*[:|] ' || :prefix) THEN 1
                      ELSE 2 END,
          c.position, c.url
        LIMIT :limit
        """
    )
    suspend fun searchRowsFolded(
        playlistId: Long,
        kind: String,
        any: String,
        literal: String?,
        compact: String?,
        skeleton: String?,
        asciiSkeleton: String?,
        exact: String,
        prefix: String,
        word: String,
        limit: Int,
        hideAdult: Boolean,
    ): List<ChannelRow>

    /**
     * "More in <category>" (R1-10, P16): the best rated others of one category, one row per title.
     * Unrated ones go last (a NULL sorts below every number in DESC).
     */
    @Query(
        """
        SELECT * FROM channels
        WHERE playlistId = :playlistId AND kind = :kind AND groupTitle = :group AND url != :excludeUrl
          AND (:hideAdult = 0 OR NOT (lower(groupTitle) LIKE '%adult%' OR lower(groupTitle) LIKE '%xxx%' OR groupTitle LIKE '%18+%' OR lower(groupTitle) LIKE '%porn%'))
        GROUP BY +url
        ORDER BY CAST(rating AS REAL) DESC, position, url
        LIMIT :limit
        """
    )
    suspend fun relatedInGroup(
        playlistId: Long,
        kind: String,
        group: String,
        excludeUrl: String,
        limit: Int,
        hideAdult: Boolean,
    ): List<ChannelEntity>

    /**
     * The hero's pool for a Stremio profile (R1-10, P5): the first [perGroup] titles with artwork
     * of every catalog row of [kind] (positions are catalog * [stride] + place), the rows that only
     * back My List left out. No window functions: the platform SQLite of API 26 predates them.
     */
    @Query(
        """
        SELECT * FROM channels
        WHERE playlistId = :playlistId AND kind = :kind
          AND logo IS NOT NULL AND logo != ''
          AND groupTitle != :excludeGroup
          AND (position % :stride) < :perGroup
          AND (:hideAdult = 0 OR NOT (lower(groupTitle) LIKE '%adult%' OR lower(groupTitle) LIKE '%xxx%' OR groupTitle LIKE '%18+%' OR lower(groupTitle) LIKE '%porn%'))
        ORDER BY position
        """
    )
    fun heroCandidates(
        playlistId: Long,
        kind: String,
        excludeGroup: String,
        stride: Int,
        perGroup: Int,
        hideAdult: Boolean,
    ): Flow<List<ChannelEntity>>

    /** Several rows by id (Continue watching's shows, for the hero), in no particular order. */
    @Query("SELECT * FROM channels WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<ChannelEntity>

    @Query("SELECT * FROM channels WHERE id = :id")
    suspend fun get(id: Long): ChannelEntity?

    @Query("SELECT * FROM channels WHERE playlistId = :playlistId AND url = :url LIMIT 1")
    suspend fun byUrl(playlistId: Long, url: String): ChannelEntity?

    @Query("SELECT * FROM channels WHERE playlistId = :playlistId AND kind = :kind AND name = :name LIMIT 1")
    suspend fun byName(playlistId: Long, kind: String, name: String): ChannelEntity?

    // ── Home rows ──

    @Query(
        """
        SELECT * FROM channels WHERE playlistId = :playlistId AND kind = :kind AND logo IS NOT NULL AND logo != ''
          AND (:hideAdult = 0 OR NOT (lower(groupTitle) LIKE '%adult%' OR lower(groupTitle) LIKE '%xxx%' OR groupTitle LIKE '%18+%' OR lower(groupTitle) LIKE '%porn%'))
          AND NOT EXISTS (SELECT 1 FROM hidden_groups h WHERE h.playlistId = channels.playlistId AND (h.kind = channels.kind AND h.name = channels.groupTitle OR h.kind = 'url' AND h.name = channels.url))
        ORDER BY addedAt DESC, position LIMIT :limit
        """
    )
    fun observeRecentlyAdded(playlistId: Long, kind: String, limit: Int, hideAdult: Boolean): Flow<List<ChannelEntity>>

    @Query(
        """
        SELECT c.* FROM favorites f
        CROSS JOIN channels c ON c.playlistId = f.playlistId AND c.url = f.url
        WHERE f.playlistId = :playlistId AND c.kind = :kind
        GROUP BY c.url ORDER BY f.addedAt DESC LIMIT :limit
        """
    )
    fun observeFavorites(playlistId: Long, kind: String, limit: Int): Flow<List<ChannelEntity>>

    /** Every favourited row of a playlist (kept across a catalog refresh). */
    @Query(
        """
        SELECT c.* FROM favorites f
        CROSS JOIN channels c ON c.playlistId = f.playlistId AND c.url = f.url
        WHERE f.playlistId = :playlistId GROUP BY c.url
        """
    )
    suspend fun favoriteRows(playlistId: Long): List<ChannelEntity>

    @Query(
        """
        SELECT c.* FROM recent_channels r
        CROSS JOIN channels c ON c.playlistId = r.playlistId AND c.url = r.url
        WHERE r.playlistId = :playlistId
        GROUP BY c.url ORDER BY r.watchedAt DESC LIMIT :limit
        """
    )
    fun observeRecentChannels(playlistId: Long, limit: Int): Flow<List<ChannelEntity>>

    @Upsert
    suspend fun markWatched(recent: RecentChannelEntity)

    /** Best rated titles with artwork (provider ratings are strings; cast for sorting). */
    @Query(
        """
        SELECT * FROM channels WHERE playlistId = :playlistId AND kind = :kind
          AND score IS NOT NULL AND logo IS NOT NULL AND logo != ''
          AND (:hideAdult = 0 OR NOT (lower(groupTitle) LIKE '%adult%' OR lower(groupTitle) LIKE '%xxx%' OR groupTitle LIKE '%18+%' OR lower(groupTitle) LIKE '%porn%'))
          AND NOT EXISTS (SELECT 1 FROM hidden_groups h WHERE h.playlistId = channels.playlistId AND (h.kind = channels.kind AND h.name = channels.groupTitle OR h.kind = 'url' AND h.name = channels.url))
        ORDER BY score DESC, position LIMIT :limit
        """
    )
    fun observeTopRated(playlistId: Long, kind: String, limit: Int, hideAdult: Boolean): Flow<List<ChannelEntity>>

    /** First items of one category, for a Home poster row. */
    @Query(
        """
        SELECT * FROM channels WHERE playlistId = :playlistId AND kind = :kind AND groupTitle = :group
        ORDER BY position LIMIT :limit
        """
    )
    fun observeGroupPreview(playlistId: Long, kind: String, group: String, limit: Int): Flow<List<ChannelEntity>>

    /** "Surprise me": a random, decently rated title (or any, if the provider has no ratings). */
    @Query(
        """
        SELECT * FROM channels WHERE playlistId = :playlistId AND kind IN (:kinds)
          AND (rating IS NULL OR CAST(rating AS REAL) = 0 OR CAST(rating AS REAL) >= 6.5)
          AND (:hideAdult = 0 OR NOT (lower(groupTitle) LIKE '%adult%' OR lower(groupTitle) LIKE '%xxx%' OR groupTitle LIKE '%18+%' OR lower(groupTitle) LIKE '%porn%'))
          AND NOT EXISTS (SELECT 1 FROM hidden_groups h WHERE h.playlistId = channels.playlistId AND (h.kind = channels.kind AND h.name = channels.groupTitle OR h.kind = 'url' AND h.name = channels.url))
        ORDER BY RANDOM() LIMIT 1
        """
    )
    suspend fun randomPick(playlistId: Long, kinds: List<String>, hideAdult: Boolean): ChannelEntity?

    /** One-shot version for lazily loaded category rows. */
    @Query(
        """
        SELECT * FROM channels WHERE playlistId = :playlistId AND kind = :kind AND groupTitle = :group
        ORDER BY position LIMIT :limit
        """
    )
    suspend fun groupPreview(playlistId: Long, kind: String, group: String, limit: Int): List<ChannelEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addFavorite(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE playlistId = :playlistId AND url = :url")
    suspend fun removeFavorite(playlistId: Long, url: String)

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE playlistId = :playlistId AND url = :url)")
    suspend fun isFavorite(playlistId: Long, url: String): Boolean
}

@Dao
interface ProgressDao {
    @Upsert
    suspend fun save(progress: WatchProgressEntity)

    /** Resume points that link to a movie / series row, with that row's (stable) stream URL. */
    @Query(
        """
        SELECT p.playlistId AS progressPlaylistId, p.url AS progressUrl, c.url AS channelUrl FROM watch_progress p
        JOIN channels c ON c.id = p.detailsChannelId
        WHERE c.playlistId = :playlistId
        """
    )
    suspend fun detailsRefs(playlistId: Long): List<DetailsRef>

    /** That one row: another profile's resume point for the same title points at ITS own row. */
    @Query("UPDATE watch_progress SET detailsChannelId = :channelId WHERE playlistId = :playlistId AND url = :progressUrl")
    suspend fun setDetails(playlistId: Long, progressUrl: String, channelId: Long?)

    @Query("SELECT * FROM watch_progress WHERE playlistId = :playlistId AND url = :url")
    suspend fun get(playlistId: Long, url: String): WatchProgressEntity?

    @Query("SELECT * FROM watch_progress WHERE playlistId = :playlistId AND url IN (:urls)")
    suspend fun getAll(playlistId: Long, urls: List<String>): List<WatchProgressEntity>

    /** The episode of a show watched last (its Continue watching entry), by the show's row. */
    @Query("SELECT * FROM watch_progress WHERE playlistId = :playlistId AND detailsChannelId = :showId ORDER BY updatedAt DESC LIMIT 1")
    suspend fun latestFor(playlistId: Long, showId: Long): WatchProgressEntity?

    /** Every profile's resume point for these urls (the older url-only calls, see PlaylistRepository). */
    @Query("SELECT * FROM watch_progress WHERE url IN (:urls)")
    suspend fun getAllProfiles(urls: List<String>): List<WatchProgressEntity>

    /** Ticks whenever a resume point is saved or cleared (Room re-runs it on every table change). */
    @Query("SELECT MAX(updatedAt) FROM watch_progress")
    fun observeVersion(): Flow<Long?>

    @Query("DELETE FROM watch_progress WHERE playlistId = :playlistId AND url = :url")
    suspend fun clear(playlistId: Long, url: String)

    /**
     * Every resume point of one show in a profile (R1-10, B12): those linked to its row
     * ([showId]), and the Stremio episodes keyed under it ([seriesPrefix], "stremio:series:tt1:"),
     * linked or not (a row dropped from the catalogs leaves its episodes unlinked). Either may be
     * null. Removing only the newest episode let an older half-watched one take its place.
     */
    @Query(
        """
        SELECT * FROM watch_progress WHERE playlistId = :playlistId
          AND ((:showId IS NOT NULL AND detailsChannelId = :showId)
            OR (:seriesPrefix IS NOT NULL AND url LIKE :seriesPrefix || '%'))
        """
    )
    suspend fun forShow(playlistId: Long, showId: Long?, seriesPrefix: String?): List<WatchProgressEntity>

    /** Deletes what [forShow] finds. */
    @Query(
        """
        DELETE FROM watch_progress WHERE playlistId = :playlistId
          AND ((:showId IS NOT NULL AND detailsChannelId = :showId)
            OR (:seriesPrefix IS NOT NULL AND url LIKE :seriesPrefix || '%'))
        """
    )
    suspend fun deleteShow(playlistId: Long, showId: Long?, seriesPrefix: String?)

    /** Every resume point of one profile (the Library pull looks through them once, B12). */
    @Query("SELECT * FROM watch_progress WHERE playlistId = :playlistId")
    suspend fun allFor(playlistId: Long): List<WatchProgressEntity>

    /**
     * B12, the remote half: [urls]' PLAYED resume points (positionMs > 0; an Up next row has none)
     * saved before [before]: the title was taken out of Continue watching, or finished, on another
     * device since. One watched here after that is newer, and stays. Keep [urls] under ~900.
     */
    @Query(
        """
        DELETE FROM watch_progress WHERE playlistId = :playlistId AND url IN (:urls)
          AND positionMs > 0 AND updatedAt < :before
        """
    )
    suspend fun deletePlayedBefore(playlistId: Long, urls: List<String>, before: Long): Int

    @Query(
        """
        SELECT * FROM watch_progress WHERE playlistId = :playlistId AND title IS NOT NULL
        ORDER BY updatedAt DESC LIMIT :limit
        """
    )
    fun observeContinueWatching(playlistId: Long, limit: Int): Flow<List<WatchProgressEntity>>
}

/** What is known about titles beyond their rows (v6, B5); read and written through FactsStore. */
@Dao
interface TitleFactsDao {
    @Query("SELECT * FROM title_facts WHERE owner = :owner AND url = :url")
    suspend fun get(owner: Long, url: String): TitleFactsEntity?

    /** One owner's facts for [urls] (FactsStore asks in 500s: SQLite before Android 11 takes 999 parameters). */
    @Query("SELECT * FROM title_facts WHERE owner = :owner AND url IN (:urls)")
    suspend fun getAll(owner: Long, urls: List<String>): List<TitleFactsEntity>

    /** Inserted, or replacing the row of the same (owner, url): one transaction per call. */
    @Upsert
    suspend fun upsertAll(rows: List<TitleFactsEntity>)

    /** [PRUNE_FACTS_SQL]: rows unchanged since [before] that nothing references any more. */
    @Query(PRUNE_FACTS_SQL)
    suspend fun prune(before: Long): Int

    /** A deleted playlist's own rows (owner 0, the Stremio titles' facts, are everyone's). */
    @Query("DELETE FROM title_facts WHERE owner = :owner")
    suspend fun deleteOwner(owner: Long): Int
}

/** [HiddenGroupEntity]: written by CategoryPrefs only. */
@Dao
interface HiddenGroupDao {
    @Query("SELECT * FROM hidden_groups")
    suspend fun all(): List<HiddenGroupEntity>

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun add(groups: List<HiddenGroupEntity>)

    @androidx.room.Delete
    suspend fun remove(groups: List<HiddenGroupEntity>)
}

@Dao
interface ProgrammeDao {
    @Insert
    suspend fun insertAll(programmes: List<ProgrammeEntity>)

    @Query("DELETE FROM programmes WHERE playlistId = :playlistId")
    suspend fun deleteForPlaylist(playlistId: Long)

    @Query("SELECT MAX(id) FROM programmes")
    suspend fun lastId(): Long?

    /** Some of [playlistId]'s programmes from [from] to [to] (row ids), at most [limit]: how many went. */
    @Query("DELETE FROM programmes WHERE id IN (SELECT id FROM programmes WHERE playlistId = :playlistId AND id BETWEEN :from AND :to LIMIT :limit)")
    suspend fun deleteSome(playlistId: Long, from: Long, to: Long, limit: Int): Int

    /** Programmes overlapping [from, to) for a batch of channels (keep keys under ~900). */
    @Query(
        """
        SELECT * FROM programmes
        WHERE playlistId = :playlistId AND channelKey IN (:keys)
          AND endMs > :from AND startMs < :to
        ORDER BY channelKey, startMs
        """
    )
    suspend fun forChannels(playlistId: Long, keys: List<String>, from: Long, to: Long): List<ProgrammeEntity>

    /**
     * Guide search (P34) over the whole guide of a playlist: programmes starting between [from]
     * and [to] that haven't ended by [now], whose title matches the GLOB pattern [any]
     * ([com.fahadali.lumora.data.SearchText.Patterns.any]), earliest first. Only the
     * (playlistId, channelKey, startMs) index exists, so this reads every programme of the
     * playlist: search itself uses [searchTitlesIn], which the index serves.
     */
    @Query(
        """
        SELECT * FROM programmes
        WHERE playlistId = :playlistId AND startMs BETWEEN :from AND :to AND endMs > :now
          AND title GLOB :any
        ORDER BY startMs
        LIMIT :limit
        """
    )
    suspend fun searchTitles(playlistId: Long, any: String, from: Long, to: Long, now: Long, limit: Int): List<ProgrammeEntity>

    /**
     * [searchTitles] for a batch of channels ([keys]: their guide keys, keep under ~900): the index
     * goes straight to each channel's window instead of reading the whole guide. Titles match as
     * the channel lists match names: the as-typed and compact patterns and the LIKE prefilters of
     * [com.fahadali.lumora.data.SearchText.Patterns] too.
     */
    @Query(
        """
        SELECT * FROM programmes
        WHERE playlistId = :playlistId AND channelKey IN (:keys)
          AND startMs BETWEEN :from AND :to AND endMs > :now
          AND (:skeleton IS NULL OR title LIKE :skeleton)
          AND (:asciiSkeleton IS NULL OR title LIKE :asciiSkeleton OR length(title) <> length(CAST(title AS BLOB)))
          AND (title GLOB :any OR (:literal IS NOT NULL AND title GLOB :literal)
            OR (:compact IS NOT NULL AND $COMPACT_TITLE GLOB :compact))
        ORDER BY startMs
        LIMIT :limit
        """
    )
    suspend fun searchTitlesIn(
        playlistId: Long,
        keys: List<String>,
        any: String,
        literal: String?,
        compact: String?,
        skeleton: String?,
        asciiSkeleton: String?,
        from: Long,
        to: Long,
        now: Long,
        limit: Int,
    ): List<ProgrammeEntity>

    @Query("SELECT MIN(startMs) FROM programmes WHERE playlistId = :playlistId")
    suspend fun earliest(playlistId: Long): Long?

    @Query("SELECT MAX(endMs) FROM programmes WHERE playlistId = :playlistId")
    suspend fun latest(playlistId: Long): Long?

    @Query(
        """
        SELECT DISTINCT tvgId FROM channels
        WHERE playlistId = :playlistId AND kind = 'live' AND tvgId IS NOT NULL AND tvgId != ''
        """
    )
    suspend fun channelKeys(playlistId: Long): List<String>
}
