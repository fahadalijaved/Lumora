package com.fahadali.lumora.ui.common

import android.content.Context
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt

/**
 * How a Continue-watching entry reads, on Home's cards and Library's rows: an episode by its SHOW's
 * name (it used to lead with its own title, "3. Pilot", with the show nowhere), then where it is:
 * "S1 · E3 · 23 min left" or "Up next · S1 · E4" ("New episode · S2 · E8" when the episode feed
 * calls it new); a film by its name and the time left.
 */
object ResumeLabels {

    /**
     * MetaHub's poster path: an episode whose picture is this was saved with its show's portrait
     * poster (no still of its own), so it is drawn as a poster, never cropped to a wide strip.
     */
    const val METAHUB_POSTER = "images.metahub.space/poster/"

    data class Look(
        val title: String,
        val line: String?,
        /** The wide picture for a card: an episode's still, a film's backdrop. */
        val art: String?,
        /** [art] is a portrait poster (no backdrop known): fit it whole, never crop it to a strip. */
        val artIsPoster: Boolean,
        /** Out of 1000; null for Up next (nothing played yet). */
        val progress: Int?,
        /**
         * A portrait poster to draw whole, over a blurred copy of itself, when [art] is that poster
         * ([artIsPoster]) or when the wide [art] fails to load (MetaHub doesn't have every backdrop).
         * Null: none known (an episode: its picture may be the show's poster or its still).
         */
        val fallbackPoster: String? = null,
    )

    /** Which pictures a card shows: see [Look.art], [Look.artIsPoster] and [Look.fallbackPoster]. */
    data class Pictures(val art: String?, val artIsPoster: Boolean, val fallbackPoster: String?)

    /**
     * How [p] reads. [newEpisode]: the episode feed calls it a new episode of a show the user
     * follows (R2-04), so its line leads with "New episode" instead of "Up next". [hideSpoilers]
     * (pass Settings › Playback › Hide spoilers, `settings.hideSpoilers`): an Up next card shows its
     * show's picture, never the episode's still ([pictures]). Both default to off, so a caller that
     * doesn't pass them reads exactly as before (the TV app's pages). Home and Library pass
     * [hideSpoilers].
     *
     * [episodeCode] (R3-03): how the line writes an episode with a season. The phone passes its one
     * copy (`CineCopy.episode`, "S2 E8"); null (the TV) keeps the shared "S2 · E8" (episode_short).
     */
    fun of(
        context: Context,
        p: WatchProgressEntity,
        newEpisode: Boolean = false,
        hideSpoilers: Boolean = false,
        episodeCode: ((season: Int, episode: Int) -> String)? = null,
    ): Look = of(context, p, newEpisode, hideSpoilers, episodeCode, timeLeft = null)

    /**
     * [of] with the phone's own words for the line's time left too: [timeLeft] gets what is left in
     * ms (`CineCopy.timeLeft`, "23m left"); null keeps the shared "23 min left" (minutes_left). The
     * line then reads "S2 E8  ·  23m left" on the phone, as its cards do.
     */
    fun of(
        context: Context,
        p: WatchProgressEntity,
        newEpisode: Boolean,
        hideSpoilers: Boolean,
        episodeCode: ((season: Int, episode: Int) -> String)?,
        timeLeft: ((leftMs: Long) -> String)?,
    ): Look {
        val upNext = p.durationMs <= 0L
        val episode = episode(p)
        // The show's name leads the subtitle ("Breaking Bad · Season 2", what the player, the next
        // episode and the account sync save). A subtitle that is only where the episode is ("S2 E3")
        // names no show: the card then leads with the title, never with the code (round 1 critics:
        // the Now card read a faded "S2 E3" in the name's place).
        val show = p.subtitle?.substringBefore(" · ")?.trim()?.takeIf { it.isNotEmpty() && !EPISODE_CODE.matches(it) }
        val title = (if (episode != null) show else null) ?: p.title.orEmpty()
        // A film's portrait poster cropped to the wide card showed a strip from its middle.
        val pics = pictures(p, if (episode == null) filmBackdrop(context, p) else null, hideSpoilers)
        return Look(
            title = title,
            line = line(p, newEpisode, words(context, episodeCode, timeLeft)),
            art = pics.art,
            artIsPoster = pics.artIsPoster,
            progress = if (upNext) null else (p.positionMs * 1000 / p.durationMs.coerceAtLeast(1)).toInt(),
            fallbackPoster = pics.fallbackPoster,
        )
    }

    /** What leads a card's line: a new episode before Up next; null for a title being watched. */
    enum class Lead { NEW_EPISODE, UP_NEXT }

    /** [p]'s lead word ([Lead]); [newEpisode] as for [of]. Pure. */
    fun lead(p: WatchProgressEntity, newEpisode: Boolean): Lead? = when {
        newEpisode && episode(p) != null -> Lead.NEW_EPISODE
        p.durationMs <= 0L -> Lead.UP_NEXT
        else -> null
    }

    /**
     * The words a card's line is made of: the app's strings, or plain text in tests. [timeLeft]
     * (R3-03, the phone's): what is left in ms as words ("23m left"), used instead of
     * [minutesLeft] when given.
     */
    class Words(
        val upNext: String,
        val newEpisode: String,
        val episode: (season: Int, number: Int) -> String,
        val episodeOnly: (number: Int) -> String,
        val minutesLeft: (minutes: Int) -> String,
        val timeLeft: ((leftMs: Long) -> String)? = null,
    )

    private fun words(
        context: Context,
        episodeCode: ((season: Int, episode: Int) -> String)?,
        timeLeft: ((leftMs: Long) -> String)?,
    ) = Words(
        upNext = context.getString(R.string.up_next),
        newEpisode = context.getString(R.string.r2h_new_episode),
        episode = episodeCode ?: { s: Int, e: Int -> context.getString(R.string.episode_short, s, e) },
        episodeOnly = { e -> context.getString(R.string.episode_only, e) },
        minutesLeft = { m -> context.getString(R.string.minutes_left, m) },
        timeLeft = timeLeft,
    )

    /**
     * The line under / on a card: the lead ("New episode", "Up next"), where it is ("S2 · E8") and
     * the time left ("23 min left", only once something was played). Null when there is nothing to
     * say. Pure.
     */
    fun line(p: WatchProgressEntity, newEpisode: Boolean, words: Words): String? {
        val episode = episode(p)
        val where = episode?.let { (s, e) -> if (s > 0) words.episode(s, e) else words.episodeOnly(e) }
        val custom = words.timeLeft
        val left = when {
            p.durationMs <= 0L -> null
            custom != null -> custom(p.durationMs - p.positionMs)
            else -> words.minutesLeft(((p.durationMs - p.positionMs + 59_999) / 60_000).toInt().coerceAtLeast(1))
        }
        val lead = when (lead(p, newEpisode)) {
            Lead.NEW_EPISODE -> words.newEpisode
            Lead.UP_NEXT -> words.upNext
            null -> null
        }
        return listOfNotNull(lead, where, left).joinToString("  ·  ").ifEmpty { null }
    }

    /**
     * The pictures of [p]'s card. An episode: its still (else the show's backdrop), no poster to
     * fall back on; with [hideSpoilers] an Up next episode never shows its still (the show's
     * backdrop instead). A film: its backdrop ([filmBackdrop]), else its poster whole; the poster is
     * also what a backdrop that fails falls back to.
     */
    fun pictures(p: WatchProgressEntity, filmBackdrop: String?, hideSpoilers: Boolean = false): Pictures {
        val poster = p.poster?.takeIf { it.isNotBlank() }
        if (episode(p) != null) {
            if (hideSpoilers && p.durationMs <= 0L) {
                // Up next, nothing of it seen yet: its still would give it away. The show's backdrop
                // (MetaHub for IMDb shows, else the one its meta told us about); else the show's own
                // poster when that is what was saved; else nothing (the card shows its title card).
                val safe = TitleArt.backdrop(p.url) ?: poster?.takeIf { METAHUB_POSTER in it }
                return Pictures(safe, artIsPoster = false, fallbackPoster = null)
            }
            return Pictures(poster ?: TitleArt.backdrop(p.url), artIsPoster = false, fallbackPoster = null)
        }
        val backdrop = filmBackdrop?.takeIf { it.isNotBlank() }
        val art = backdrop ?: poster
        return Pictures(art, artIsPoster = backdrop == null && art != null, fallbackPoster = poster)
    }

    private fun filmBackdrop(context: Context, p: WatchProgressEntity): String? =
        if (Stremio.parseKey(p.url) != null) TitleArt.backdrop(p.url)
        else context.app.repository.cachedHeroBackdrop(p.url)

    /**
     * [p] is a series' (an episode, an Up next, a whole show), else a film (R3-03, P13: the Series
     * and Movies tabs each get their own Continue watching). A resume point has no kind of its own,
     * so it is read off the key: a Stremio key's type; else an Xtream episode's /series/ link, or an
     * episode its labels name ("S1 · E3"). Everything else is a film (live channels never get resume
     * points). Pure.
     */
    fun isSeries(p: WatchProgressEntity): Boolean {
        Stremio.parseKey(p.url)?.let { (type, _) -> return type == Stremio.TYPE_SERIES }
        return "/series/" in p.url || episode(p) != null
    }

    /** Season and episode of an episode's resume point (season 0: none, e.g. anime); null for a film. */
    fun episode(p: WatchProgressEntity): Pair<Int, Int>? {
        Stremio.parseKey(p.url)?.let { (type, id) ->
            if (type != Stremio.TYPE_SERIES) return null
            // tt0944947:1:3 (IMDb ids are one part), tmdb:1399:1:3, kitsu:7442:5 (no season)
            val parts = id.split(':')
            val rest = parts.drop(if (parts[0].startsWith("tt")) 1 else 2).map { it.toIntOrNull() ?: return null }
            return when (rest.size) {
                2 -> rest[0] to rest[1]
                1 -> 0 to rest[0]
                else -> null
            }
        }
        // Xtream: an episode's link is under /series/; its season and number are only in the labels
        // the player saved ("Show · Season 1", "3. Title"; Stremio's account sync: "S1 · E3").
        if ("/series/" !in p.url) return null
        SHORT.find(p.title.orEmpty())?.let { m -> return m.groupValues[1].toInt() to m.groupValues[2].toInt() }
        val season = p.subtitle?.substringAfterLast(" · ", "")?.filter(Char::isDigit)?.toIntOrNull() ?: return null
        val number = NUMBERED.find(p.title.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return season to number
    }

    private val SHORT = Regex("""S(\d+) · E(\d+)""")

    /** Only an episode's place, no show: "S2 E3", "S2 · E3", "E3", "Season 2". */
    private val EPISODE_CODE = Regex("""(?i)(S\d+\s*(·\s*)?E\d+|E\d+|Season \d+)""")
    private val NUMBERED = Regex("""^(\d+)\. """)
}
