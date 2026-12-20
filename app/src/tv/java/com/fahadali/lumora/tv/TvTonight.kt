package com.fahadali.lumora.tv

import android.content.Context
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.moods.TonightCandidates
import com.fahadali.lumora.data.moods.TonightPlanner
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.home.TimeLeft
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.TimeZone

/**
 * Tonight on the TV (Lumora TV's own concierge, 2026-11-07): from 17:00 until 20 minutes before the
 * profile's bedtime, Home opens on a "Tonight · until 23:30" row of what fits before bed: the show
 * being watched (its next episodes that fit) and a film. Planned by the phone's TonightPlanner from
 * saved metas only (TonightCandidates, never the network); each card's callout says what fits and
 * when it ends ("2 episodes fit · ends 22:40").
 */
object TvTonight {
    /** The show is looked for in this many Continue-watching entries. */
    private const val SCAN = 6

    /** My List films considered for the film pick. */
    private const val FILMS = 12

    /** Each Tonight card's callout, by card key (the last plan's). */
    @Volatile private var callouts: Map<String, TvCallout> = emptyMap()

    fun callout(key: String): TvCallout? = callouts[key]

    /** The Tonight row for profile [p] now, or null outside the evening window or when nothing fits. */
    suspend fun row(
        ctx: Context,
        p: PlaylistEntity,
        cw: List<WatchProgressEntity>,
        favs: List<ChannelEntity>,
        now: Long = System.currentTimeMillis(),
    ): TvRow? = withContext(Dispatchers.IO) {
        val w = TonightPlanner.window(now, TimeZone.getDefault(), LumoraPrefs.bedtime(ctx, p.id))
        if (w == null || !p.isStremio) {
            callouts = emptyMap()
            return@withContext null
        }
        val stremio = ctx.app.stremioFor(p.id)
        val plays = HashMap<String, WatchProgressEntity>()
        val titles = HashMap<String, ChannelEntity>()
        var show: TonightPlanner.ShowCandidate? = null
        for (e in cw.take(SCAN)) {
            if (!ResumeLabels.isSeries(e)) continue
            val c = TonightCandidates.showCandidate(ctx, e, stremio, now) ?: continue
            show = c
            plays[c.url] = e
            break
        }
        val films = ArrayList<TonightPlanner.FilmCandidate>()
        for (e in cw) {
            if (ResumeLabels.isSeries(e) || e.positionMs <= 0L) continue
            val left = TimeLeft.minutes(e.durationMs, e.positionMs) ?: continue
            films += TonightPlanner.FilmCandidate(
                url = e.url, title = ResumeLabels.of(ctx, e).title, minutes = left, started = true, inMyList = false, addedAt = 0L,
            )
            plays[e.url] = e
        }
        val listed = favs.filter { it.kind == Kind.MOVIE }.take(FILMS)
        listed.forEachIndexed { i, ch ->
            TonightCandidates.filmOf(stremio, ch, inMyList = true, addedAt = (listed.size - i).toLong())?.let {
                films += it
                titles[ch.url] = ch
            }
        }
        val plan = TonightPlanner.plan(w, show, films.distinctBy { it.url }, null)
        val cards = ArrayList<TvCard>()
        val said = HashMap<String, TvCallout>()
        for (pick in plan?.picks.orEmpty()) {
            val card = plays[pick.url]?.let { TvCard.Resume(it) } ?: titles[pick.url]?.let { TvCard.Title(it) } ?: continue
            cards += card
            said[card.key] = TvCallout(line(ctx, pick, now), accent = true)
        }
        callouts = said
        if (cards.isEmpty()) return@withContext null
        TvRow("tonight", ctx.getString(R.string.tv_tonight_row, clock(ctx, w.bedtimeMs)), TvStyle.WIDE, cards, owner = p.id)
    }

    /** "2 episodes fit · ends 22:40" / "Fits before bed · ends 23:05". */
    private fun line(ctx: Context, pick: TonightPlanner.Pick, now: Long): String {
        val what = when (pick) {
            is TonightPlanner.ShowPick -> ctx.resources.getQuantityString(R.plurals.tv_tonight_episodes, pick.episodes.size, pick.episodes.size)
            is TonightPlanner.FilmPick -> ctx.getString(R.string.tv_tonight_film)
        }
        return ctx.getString(R.string.tv_tonight_line, what, clock(ctx, now + pick.minutes * 60_000L))
    }

    private fun clock(ctx: Context, at: Long): String = android.text.format.DateFormat.getTimeFormat(ctx).format(Date(at))
}
