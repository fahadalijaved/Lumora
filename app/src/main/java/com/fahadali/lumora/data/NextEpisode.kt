package com.fahadali.lumora.data

import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Stremio
import kotlinx.coroutines.CancellationException

/**
 * The episode after one (P9): what "Mark as watched" on a Continue-watching episode puts in its
 * place as Up next, in the player's own shape (PlayerActivity.saveProgress / its episode queue:
 * "4. Title" over "Show · Season 1", the episode's still, the show's row), so Continue watching,
 * Details' fallback lookup and the Stremio push all read it the same way.
 *
 * Watching order is the player's ([EpisodeOrder.whole]): season by season, rolling into the next
 * one, specials only while you are in the specials. What hasn't aired yet is skipped
 * ([AirDates.upcoming]); an episode without a date counts as out.
 */
object NextEpisode {

    /**
     * The aired episode after [p]'s, as an Up next row (position 0, duration 0); null for a film,
     * the show's last aired episode, or when the show can't be read (offline with no saved copy).
     * Stremio: the addons' meta, NOT a copy saved earlier (it lacks last night's episode); the
     * repository falls back to that copy only when the addons don't answer. Xtream: the series info.
     * Never throws (cancellation aside); nothing is cached here. [skip]: episodes (by their play
     * key / link) to pass over, e.g. the ones already ticked: the next one NOT yet seen comes back.
     */
    suspend fun after(app: LumoraApp, p: WatchProgressEntity, skip: (String) -> Boolean = { false }): WatchProgressEntity? = try {
        val key = Stremio.parseKey(p.url)
        when {
            key != null -> if (key.first == Stremio.TYPE_SERIES) stremio(app, p, key.second, skip) else null
            "/series/" in p.url -> xtream(app, p, skip)
            else -> null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("Lumora", "next episode: not found for ${p.url}", e)
        null
    }

    /**
     * The pure part: the first episode after (season, episode) in watching order that has aired at
     * [now]. [seasons]: season number -> its episodes (any order). Specials (season 0) only count
     * when [season] is 0, and then come first. [skip]: passed over (already seen). Null: nothing
     * aired after it.
     */
    fun <E> pick(
        seasons: Map<Int, List<E>>,
        season: Int,
        episode: Int,
        number: (E) -> Int,
        airDate: (E) -> Long?,
        now: Long = System.currentTimeMillis(),
        skip: (E) -> Boolean = { false },
    ): E? {
        val seasonOf = java.util.IdentityHashMap<E, Int>()
        for ((s, list) in seasons) for (e in list) seasonOf[e] = s
        return EpisodeOrder.whole(seasons, season, number).firstOrNull { e ->
            val s = seasonOf[e] ?: return@firstOrNull false
            val later = s > season || (s == season && number(e) > episode)
            later && !AirDates.upcoming(airDate(e), now) && !skip(e)
        }
    }

    private suspend fun stremio(app: LumoraApp, p: WatchProgressEntity, videoId: String, skip: (String) -> Boolean): WatchProgressEntity? {
        val fromKey = Stremio.showIdOf(videoId)
        // A whole show's key (a series row's own resume point), not an episode's.
        if (fromKey == videoId) return null
        val repo = app.repository
        val owner = ownerOf(app, p)
        val showRow = p.detailsChannelId?.takeIf { it > 0 }?.let { repo.getChannel(it) }
        // The id the show's meta is under: its row's (what the episodes were built from), else the key's.
        val showId = showRow?.url?.let { Stremio.parseKey(it) }?.takeIf { it.first == Stremio.TYPE_SERIES }?.second ?: fromKey
        val meta = app.stremioFor(owner).meta(Stremio.TYPE_SERIES, showId) ?: return null
        val current = meta.videos.firstOrNull { it.id == videoId }
        val (season, number) = current?.let { it.season to it.episode } ?: episodeOf(videoId) ?: return null
        val next = pick(
            meta.videos.groupBy { it.season }, season, number, { it.episode }, { AirDates.parse(it.released) },
            skip = { skip(Stremio.key(Stremio.TYPE_SERIES, it.id)) },
        ) ?: return null
        val rowId = showRow?.id ?: repo.channelByUrl(owner, Stremio.key(Stremio.TYPE_SERIES, showId))?.id
        return WatchProgressEntity(
            url = Stremio.key(Stremio.TYPE_SERIES, next.id),
            positionMs = 0,
            durationMs = 0,
            playlistId = owner,
            title = app.getString(R.string.episode_n_title, next.episode, next.title),
            subtitle = "${meta.preview.name} · ${app.getString(R.string.season_n, next.season)}",
            poster = next.thumbnail ?: meta.preview.poster,
            detailsChannelId = rowId,
        )
    }

    private suspend fun xtream(app: LumoraApp, p: WatchProgressEntity, skip: (String) -> Boolean): WatchProgressEntity? {
        val repo = app.repository
        val series = p.detailsChannelId?.takeIf { it > 0 }?.let { repo.getChannel(it) }
            ?.takeIf { it.kind == Kind.SERIES && it.streamId != null } ?: return null
        val playlist = repo.getPlaylist(series.playlistId) ?: return null
        val client = repo.xtreamClient(playlist) ?: return null
        val info = client.seriesInfo(series.streamId ?: return null)
        val current = info.episodes.values.flatten().firstOrNull { client.episodeUrl(it.id, it.containerExt) == p.url } ?: return null
        val season = info.episodes.entries.firstOrNull { (_, list) -> list.any { it === current } }?.key ?: current.season
        val next = pick(info.episodes, season, current.number, { it.number }, { it.airDate }, skip = { skip(client.episodeUrl(it.id, it.containerExt)) })
            ?: return null
        return WatchProgressEntity(
            url = client.episodeUrl(next.id, next.containerExt),
            positionMs = 0,
            durationMs = 0,
            playlistId = p.playlistId.takeIf { it > 0 } ?: series.playlistId,
            title = app.getString(R.string.episode_n_title, next.number, next.title),
            subtitle = "${series.name} · ${app.getString(R.string.season_n, next.season)}",
            poster = next.image ?: series.logo,
            detailsChannelId = series.id,
        )
    }

    /** The row's profile, else the one in use (a resume point's playlistId is 0 when not known). */
    private fun ownerOf(app: LumoraApp, p: WatchProgressEntity): Long =
        p.playlistId.takeIf { it > 0 }
            ?: app.settings.activePlaylistId.takeIf { it > 0 }
            ?: app.stremioProfiles.lastProfile.coerceAtLeast(0)

    /** (season, episode) of an episode id: "tt1:1:3", "tmdb:1399:2:5"; "kitsu:7442:5" has no season (0). */
    internal fun episodeOf(id: String): Pair<Int, Int>? {
        val parts = id.split(':')
        val rest = parts.drop(if (parts[0].startsWith("tt")) 1 else 2).map { it.toIntOrNull() ?: return null }
        return when (rest.size) {
            2 -> rest[0] to rest[1]
            1 -> 0 to rest[0]
            else -> null
        }
    }
}
