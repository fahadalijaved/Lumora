package com.fahadali.lumora.data.moods

import android.content.Context
import com.fahadali.lumora.R
import com.fahadali.lumora.data.AirDates
import com.fahadali.lumora.data.NextEpisode
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.StremioRepository
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.home.TimeLeft
import com.fahadali.lumora.ui.lumen.PaletteStore

/**
 * Tonight's candidates from what is saved on the device (the saved metas, never the network), for
 * the phone's Home (HomeFragment.planTonight) and the TV's Tonight row (TvTonight). Moved out of
 * HomeFragment unchanged (2026-11-07), so both apps plan the same evening.
 */
object TonightCandidates {

    /** Tonight's show from a Continue-watching episode [e]: what's left of it, then the next aired ones (saved meta). */
    suspend fun showCandidate(
        ctx: Context,
        e: WatchProgressEntity,
        stremio: StremioRepository?,
        now: Long,
    ): TonightPlanner.ShowCandidate? {
        val (type, raw) = Stremio.parseKey(e.url) ?: return null
        if (type != Stremio.TYPE_SERIES || stremio == null) return null
        val showId = Stremio.showIdOf(raw)
        val meta = stremio.savedMeta(Stremio.TYPE_SERIES, showId) ?: return null
        val (season, number) = ResumeLabels.episode(e) ?: return null
        val current = meta.videos.firstOrNull { it.id == raw } ?: meta.videos.firstOrNull { it.season == season && it.episode == number }
        val eps = ArrayList<TonightPlanner.Episode>()
        eps += TonightPlanner.Episode(
            label = ctx.getString(R.string.lumora_tonight_episode_one, season, number),
            runtimeMin = TimeLeft.minutes(e.durationMs, e.positionMs) ?: TonightPlanner.runtimeMinutes(current?.runtime),
            season = season, episode = number, url = e.url,
        )
        val seasons = meta.videos.groupBy { it.season }
        var s = season
        var n = number
        while (eps.size < TonightPlanner.MAX_EPISODES) {
            val next = NextEpisode.pick(
                seasons, s, n, { it.episode }, { AirDates.parse(it.released) }, now,
            ) ?: break
            eps += TonightPlanner.Episode(
                label = ctx.getString(R.string.lumora_tonight_episode_one, next.season, next.episode),
                runtimeMin = TonightPlanner.runtimeMinutes(next.runtime),
                season = next.season, episode = next.episode, url = Stremio.key(Stremio.TYPE_SERIES, next.id),
            )
            s = next.season
            n = next.episode
        }
        return TonightPlanner.ShowCandidate(
            url = Stremio.key(Stremio.TYPE_SERIES, showId),
            title = Titles.clean(meta.preview.name).ifBlank { ResumeLabels.of(ctx, e).title },
            nextEpisodes = eps,
            seriesRuntimeMin = TonightPlanner.runtimeMinutes(meta.runtime),
            backdrop = TitleArt.backdrop(e.url, meta.preview.background),
            poster = meta.preview.poster,
            paletteKey = PaletteStore.keyFor(e.url),
        )
    }

    /** A film of a row as Tonight's candidate, when its saved meta knows its runtime. */
    suspend fun filmOf(
        stremio: StremioRepository,
        ch: ChannelEntity,
        inMyList: Boolean,
        addedAt: Long,
    ): TonightPlanner.FilmCandidate? {
        val (type, id) = Stremio.parseKey(ch.url) ?: return null
        if (type != Stremio.TYPE_MOVIE) return null
        val meta = stremio.savedMeta(type, id) ?: return null
        val minutes = TonightPlanner.runtimeMinutes(meta.runtime) ?: return null
        return TonightPlanner.FilmCandidate(
            url = ch.url, title = Titles.clean(ch.name), minutes = minutes, started = false, inMyList = inMyList, addedAt = addedAt,
            backdrop = TitleArt.backdrop(ch.url, meta.preview.background),
            poster = ch.logo ?: meta.preview.poster, paletteKey = PaletteStore.keyFor(ch.url),
        )
    }
}
