package com.fahadali.lumora.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Ignore
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** M3U: http(s) URL or content:// URI. Xtream: server base URL (`http://host:port/`). */
    val source: String,
    val userAgent: String? = null,
    val epgUrl: String? = null,
    val channelCount: Int = 0,
    val updatedAt: Long = 0,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    // ── Xtream Codes (null for plain M3U playlists) ──
    val xtreamUser: String? = null,
    val xtreamPass: String? = null,
    /** Account expiry, epoch millis; null = unlimited / unknown. */
    val expiresAt: Long? = null,
    val maxConnections: Int? = null,
    val accountStatus: String? = null,
    /** Xtream server_info.timezone (e.g. "Europe/London"); catch-up URLs use server-local time. */
    val serverTimezone: String? = null,
    /** Last successful XMLTV import (epoch millis). */
    val epgUpdatedAt: Long? = null,
    /** v5: a guide address of the user's own, used instead of the provider's. */
    val epgOverride: String? = null,
) {
    val isLocalFile: Boolean get() = source.startsWith("content://") || source.startsWith("file://")
    val isXtream: Boolean get() = xtreamUser != null && xtreamPass != null
    /** A Stremio profile (one row per profile): titles come from that profile's addons. */
    val isStremio: Boolean get() = source.startsWith(STREMIO_SOURCE)

    companion object {
        const val STREMIO_SOURCE = "stremio://addons"
    }
}

/** What a channel row is. Plain strings so the DB stays readable. */
object Kind {
    const val LIVE = "live"
    const val MOVIE = "movie"
    const val SERIES = "series"
    val ALL = listOf(LIVE, MOVIE, SERIES)
}

@Entity(
    tableName = "channels",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["playlistId", "position"]),
        Index(value = ["playlistId", "groupTitle"]),
        // With the position: the categories in the provider's order are read from the index alone (v7).
        Index(value = ["playlistId", "kind", "groupTitle", "position"]),
        // v7: the newest and the best rated of a long playlist, without reading all of it for a row of 24.
        Index(value = ["playlistId", "kind", "addedAt", "position"], orders = [Index.Order.ASC, Index.Order.ASC, Index.Order.DESC, Index.Order.ASC]),
        Index(value = ["playlistId", "kind", "score", "position"], orders = [Index.Order.ASC, Index.Order.ASC, Index.Order.DESC, Index.Order.ASC]),
        // v7: a favourite's, a recent channel's or a resume point's row by its address.
        Index(value = ["playlistId", "url"]),
        // v6 (P33): an IPTV "All movies / All series" list grouped by title.
        Index(value = ["playlistId", "kind", "titleKey"]),
    ],
)
data class ChannelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val position: Int,
    val name: String,
    val groupTitle: String,
    val logo: String? = null,
    val tvgId: String? = null,
    /** Playable URL. For Xtream series rows this is empty; episodes are fetched on demand. */
    val url: String,
    val userAgent: String? = null,
    val referrer: String? = null,
    /** Extra headers, one "Name: value" per line. */
    val headers: String? = null,
    val drmType: String? = null,
    val drmKey: String? = null,
    val manifestType: String? = null,
    val catchup: String? = null,
    val catchupSource: String? = null,
    val catchupDays: Int? = null,
    @ColumnInfo(defaultValue = Kind.LIVE) val kind: String = Kind.LIVE,
    /** Xtream stream_id (live / movie) or series_id (series). */
    val streamId: Long? = null,
    /** Xtream container_extension for movies (mp4, mkv, …). */
    val containerExt: String? = null,
    val rating: String? = null,
    /** When the provider added it (epoch millis), for "Recently added". */
    val addedAt: Long? = null,
    /**
     * v6 (P33): the title an IPTV film or show row is a version of ([com.fahadali.lumora.data.TitleKey.of]
     * of its name, the key Search groups by): "EN| Dune (2021)" and "4K| Dune (2021)" share one.
     * Set by the refresh for MOVIE / SERIES rows of Xtream and M3U playlists; null for live channels,
     * Stremio titles (one row per title already) and rows imported before v6 (until the next refresh).
     */
    val titleKey: String? = null,
    /** v7: [rating] as a number, to sort by ([scoreOf]). */
    val score: Double? = scoreOf(rating),
)

/** What SQLite's CAST(rating AS REAL) makes of it, so rows from before v7 and after it sort alike; null without a rating. */
fun scoreOf(rating: String?): Double? {
    if (rating.isNullOrEmpty()) return null
    return LEADING_NUMBER.find(rating)?.value?.trim()?.toDoubleOrNull() ?: 0.0
}

private val LEADING_NUMBER = Regex("^\\s*[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?")

/**
 * v8: the groups a playlist's owner hid ([com.fahadali.lumora.data.CategoryPrefs] keeps them; this is its copy for the queries).
 * Hidden is gone from everywhere: all channels, search, zapping, Home (the owner, 2026-12-26). Asked for by name on purpose, a
 * group still opens, and a favourite in one stays a favourite.
 */
@Entity(tableName = "hidden_groups", primaryKeys = ["playlistId", "kind", "name"])
data class HiddenGroupEntity(val playlistId: Long, val kind: String, val name: String)

/** Keyed by stream URL so favorites survive a playlist refresh. */
@Entity(
    tableName = "favorites",
    primaryKeys = ["playlistId", "url"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class FavoriteEntity(
    val playlistId: Long,
    val url: String,
    val addedAt: Long = System.currentTimeMillis(),
)

/**
 * Resume points for movies and episodes, keyed by playlist / profile and stream URL (v5). A Stremio
 * title has the same key in every profile: keyed by URL alone, one person's progress showed in all.
 */
@Entity(tableName = "watch_progress", primaryKeys = ["playlistId", "url"])
data class WatchProgressEntity(
    val url: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long = System.currentTimeMillis(),
    /** Whose resume point this is: the playlist or Stremio profile (0: not known). */
    val playlistId: Long = 0,
    // v3: enough to draw a "Continue watching" card and reopen it.
    val title: String? = null,
    val subtitle: String? = null,
    val poster: String? = null,
    /** Movie / series row to reopen on tap; null = play [url] directly. */
    val detailsChannelId: Long? = null,
) {
    /** src/tv still passes a playlist id that may be missing (stored as 0). */
    @Ignore
    constructor(
        url: String, positionMs: Long, durationMs: Long, playlistId: Long?,
        title: String?, subtitle: String?, poster: String?, detailsChannelId: Long?,
    ) : this(url, positionMs, durationMs, System.currentTimeMillis(), playlistId ?: 0, title, subtitle, poster, detailsChannelId)
}

/** Recently watched live channels, for Home and the "last channel" jump. */
@Entity(
    tableName = "recent_channels",
    primaryKeys = ["playlistId", "url"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class RecentChannelEntity(
    val playlistId: Long,
    val url: String,
    val watchedAt: Long = System.currentTimeMillis(),
)

data class ChannelRow(
    @Embedded val channel: ChannelEntity,
    @ColumnInfo(name = "isFavorite") val isFavorite: Boolean,
)

data class GroupCount(
    val name: String,
    val count: Int,
)

data class KindCount(
    val kind: String,
    val count: Int,
)

/** One XMLTV programme, matched to channels by [channelKey] == ChannelEntity.tvgId. */
@Entity(
    tableName = "programmes",
    indices = [Index(value = ["playlistId", "channelKey", "startMs"])],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ProgrammeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val channelKey: String,
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val description: String? = null,
)

/** A resume point's link to its movie / series row, by URL (row ids change on every refresh). */
data class DetailsRef(val progressPlaylistId: Long, val progressUrl: String, val channelUrl: String)

/**
 * v6 (B5): what is known about a title beyond its row, so pages can say it without the network:
 * the year, the genres, the synopsis, the people, the age rating, when it airs next. Written by the
 * refresh (catalog items, Xtream list items), by every meta fetched and by the Xtream info calls,
 * merged by [com.fahadali.lumora.data.Facts.merge] (a deeper source wins, a value is never lost).
 * Read through [com.fahadali.lumora.data.FactsStore] and the grids' facts join.
 *
 * Keyed by ([owner], [url]): a Stremio key ("stremio:movie:tt0111161") is the same title in every
 * profile, so its facts are everyone's (owner 0); an IPTV url belongs to its playlist (owner =
 * the playlist's id: two providers can both have "xtream-series:123"). No foreign key (owner 0 is
 * no playlist): a deleted playlist's rows go with FactsStore.forget. Facts only, never episodes.
 */
@Entity(tableName = "title_facts", primaryKeys = ["owner", "url"], indices = [Index(value = ["imdbId"])])
data class TitleFactsEntity(
    val owner: Long,
    val url: String,
    val imdbId: String? = null,
    val year: Int? = null,
    /** A series' last year ("2016–2021"); null for a film or a show still running. */
    val yearEnd: Int? = null,
    /** "|Action|Sci-Fi|": the addon's own words and order (Facts.encodeList). */
    val genres: String? = null,
    val description: String? = null,
    val runtimeMin: Int? = null,
    val imdbRating: String? = null,
    val certification: String? = null,
    /** "Continuing", "Ended", "Returning Series"... as the addon says it. */
    val status: String? = null,
    val awards: String? = null,
    val country: String? = null,
    val releasedMs: Long? = null,
    /** The next episode not out yet (epoch millis), and the newest one out. */
    val nextAirMs: Long? = null,
    val lastAirMs: Long? = null,
    /** "|name|name|": directors, writers, the top-billed cast, People.norm'd. */
    val people: String? = null,
    /** Facts.DEPTH_*: what wrote it (a catalog item < a provider's list < a full meta). */
    val depth: Int = 0,
    /** When these facts last changed (epoch millis). */
    val updatedAt: Long = 0,
)

/**
 * One tile of a grid paged from the facts queries ([ChannelDao.pageGridFlat] /
 * [ChannelDao.pageGridGrouped]): the row (in a grouped list, the title's first version in the
 * list's order), whether that row is in My List, and how many versions of the title the list has.
 */
data class GridRowDb(
    @Embedded val channel: ChannelEntity,
    @ColumnInfo(name = "isFavorite") val isFavorite: Boolean,
    @ColumnInfo(name = "versions") val versions: Int,
    /** The position the grouped row is listed at (its first version's). */
    @ColumnInfo(name = "primaryPosition") val primaryPosition: Int,
)

/** A genre list ("|Action|Drama|") and how many titles of a grid have it ([ChannelDao.gridGenreLists]). */
data class GenreListCount(
    val genres: String,
    val count: Int,
)

/** A decade (1990) and how many titles of a grid are from it ([ChannelDao.gridDecades]). */
data class DecadeCount(
    val decade: Int,
    val count: Int,
)
