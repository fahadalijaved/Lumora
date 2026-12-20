package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.common.ResumeLabels
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * The hero's one callout line under its meta line (T16): the most useful thing about a title right
 * now. [accent]: drawn in the accent colour (news: a new episode, a Top 10 place). [progress]: how
 * far a started title is (0..1), drawn as a short bar after the text.
 */
data class TvCallout(val text: CharSequence, val accent: Boolean = false, val progress: Float? = null)

/**
 * Picks the callout line ([of]) for a title, in this order: where you are in it ("Resume S1 E3 ·
 * 23 min left" with its bar; "Up next · S1 E4"), a new episode ("New episode · Fri 31 Oct": one out
 * in the last [NEW_FOR_MS], or, for a show that has aired before, the next one within [SOON_MS]),
 * a premiere ("Premieres Fri 14 Nov": nothing out yet), its Top 10 place ("#3 in Movies"),
 * "Watched" (with a tick), "In My List", a show's end ("Ended"), and last the awards' first clause
 * when it names one ("Won 3 Oscars"). Null: nothing worth a line (the hero keeps the line's room
 * empty, so it never jumps).
 *
 * [pick] is the rule, pure (TvCalloutsTest); [of] puts it into words.
 */
object TvCallouts {
    const val DAY_MS = 24L * 60 * 60 * 1000

    /** An episode out this recently is "new". */
    const val NEW_FOR_MS = 7 * DAY_MS

    /** The next episode of a show that has aired before is announced this far ahead. */
    const val SOON_MS = 14 * DAY_MS

    /** Longer award clauses read as a sentence, not a callout. */
    private const val AWARD_MAX = 40

    /** What the line says, before it is put into words. */
    sealed interface Pick {
        /** A started title: [episode] (season, number; season 0: none) for an episode, null for a film. */
        data class Resume(val episode: Pair<Int, Int>?, val leftMs: Long, val progress: Float) : Pick

        /** The next episode, nothing of it played yet. */
        data class UpNext(val episode: Pair<Int, Int>) : Pick

        /** An episode out at [atMs] (in the last week), or the next one (within two weeks). */
        data class NewEpisode(val atMs: Long) : Pick

        /** Nothing of it is out yet: it comes out at [atMs]. */
        data class Premieres(val atMs: Long) : Pick

        /** Its place in the Top 10 row it sits in (1-based). */
        data class Rank(val rank: Int) : Pick

        object Watched : Pick

        object InMyList : Pick

        /** A show that has ended ([cancelled]: it was cancelled). */
        data class Ended(val cancelled: Boolean) : Pick

        /** The awards' first clause ("Won 3 Oscars"). */
        data class Award(val text: String) : Pick
    }

    /**
     * The line for [ch]: [info] its facts (null: none known, e.g. an Xtream title never opened),
     * [progress] its resume point (an episode's for a show; null: none), [watched] / [inMyList] its
     * marks, [rank] / [rankLabel] its place in the Top 10 row it sits in (TvRowsView.rankOf). Null
     * for a live channel and when nothing is worth saying.
     */
    fun of(
        context: Context,
        ch: ChannelEntity,
        info: TvMeta.Info?,
        progress: WatchProgressEntity?,
        watched: Boolean,
        inMyList: Boolean,
        rank: Int?,
        rankLabel: CharSequence? = null,
        now: Long = System.currentTimeMillis(),
    ): TvCallout? {
        if (ch.kind == Kind.LIVE) return null
        val p = pick(
            series = isSeries(ch), progress = progress, nextAirMs = info?.nextAirMs, lastAirMs = info?.lastAirMs,
            status = info?.status, awards = info?.awards, watched = watched, inMyList = inMyList, rank = rank, now = now,
        ) ?: return null
        return words(context, p, rankLabel, now)
    }

    /** A show (an Xtream series row, or a Stremio series key), not a film. */
    fun isSeries(ch: ChannelEntity): Boolean =
        ch.kind == Kind.SERIES || Stremio.parseKey(ch.url)?.first == Stremio.TYPE_SERIES

    /**
     * The rule (see the class): the first that applies, or null. [series]: air dates count as
     * episodes and the status as the show's; for a film only a release still to come counts
     * ([nextAirMs]: "Premieres"). A next air date already past at [now] (a copy kept from before it
     * aired) counts as aired.
     */
    fun pick(
        series: Boolean,
        progress: WatchProgressEntity?,
        nextAirMs: Long?,
        lastAirMs: Long?,
        status: String?,
        awards: String?,
        watched: Boolean,
        inMyList: Boolean,
        rank: Int?,
        now: Long,
    ): Pick? {
        if (progress != null) {
            val episode = ResumeLabels.episode(progress)
            if (progress.durationMs > 0L) {
                val left = (progress.durationMs - progress.positionMs).coerceAtLeast(0L)
                val done = (progress.positionMs.toFloat() / progress.durationMs).coerceIn(0f, 1f)
                return Pick.Resume(episode, left, done)
            }
            // Up next: an episode nothing of which was played (a film never is one).
            if (episode != null) return Pick.UpNext(episode)
        }
        val aired = listOfNotNull(lastAirMs?.takeIf { it <= now }, nextAirMs?.takeIf { it <= now }).maxOrNull()
        val next = nextAirMs?.takeIf { it > now }
        if (series) {
            if (aired != null && now - aired <= NEW_FOR_MS) return Pick.NewEpisode(aired)
            if (aired != null && next != null && next - now <= SOON_MS) return Pick.NewEpisode(next)
            if (aired == null && next != null) return Pick.Premieres(next)
        } else if (next != null) {
            return Pick.Premieres(next)
        }
        if (rank != null && rank > 0) return Pick.Rank(rank)
        if (watched) return Pick.Watched
        if (inMyList) return Pick.InMyList
        if (series) ended(status)?.let { return it }
        awardClause(awards)?.let { return Pick.Award(it) }
        return null
    }

    /** "Ended" / "Canceled" / "Cancelled" (any case); anything else (Continuing, Returning Series): null. */
    fun ended(status: String?): Pick.Ended? = when (status?.trim()?.lowercase(Locale.ROOT)) {
        "ended" -> Pick.Ended(cancelled = false)
        "canceled", "cancelled" -> Pick.Ended(cancelled = true)
        else -> null
    }

    private val CLAUSE_END = Regex("""\.\s+|;\s*|\.$""")
    private val NAMED_AWARD = Regex("""^(won|nominated for)\s""", RegexOption.IGNORE_CASE)

    /**
     * The awards line's first clause when it names an award: "Won 3 Oscars. 159 wins & 220
     * nominations total" -> "Won 3 Oscars"; "Nominated for 1 Golden Globe. ..." -> that. A count
     * alone ("4 wins & 12 nominations"), "N/A" or nothing: null.
     */
    fun awardClause(awards: String?): String? {
        val t = awards?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", ignoreCase = true) } ?: return null
        val first = t.split(CLAUSE_END).first().trim().trimEnd('.', ' ')
        if (first.isEmpty() || first.length > AWARD_MAX) return null
        return first.takeIf { NAMED_AWARD.containsMatchIn(it) }
    }

    /** Days from [now]'s day to [atMs]'s in [zone]: 0 today, 1 tomorrow, -1 yesterday. */
    fun dayOffset(atMs: Long, now: Long, zone: ZoneId): Long =
        ChronoUnit.DAYS.between(
            Instant.ofEpochMilli(now).atZone(zone).toLocalDate(),
            Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate(),
        )

    /** Whole minutes left, rounded up (never 0 while something is left). */
    fun minutesLeft(leftMs: Long): Int = ((leftMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)

    // ── Words ──

    private fun words(context: Context, p: Pick, rankLabel: CharSequence?, now: Long): TvCallout = when (p) {
        is Pick.Resume -> TvCallout(
            text = p.episode?.let { context.getString(R.string.tv_r3_rows_resume_episode, episode(context, it), left(context, p.leftMs)) }
                ?: context.getString(R.string.tv_r3_rows_resume, left(context, p.leftMs)),
            progress = p.progress,
        )
        is Pick.UpNext -> TvCallout(context.getString(R.string.tv_r3_rows_up_next, episode(context, p.episode)))
        is Pick.NewEpisode -> TvCallout(context.getString(R.string.tv_r3_rows_new_episode, day(context, p.atMs, now)), accent = true)
        is Pick.Premieres -> TvCallout(context.getString(R.string.tv_r3_rows_premieres, day(context, p.atMs, now)))
        is Pick.Rank -> TvCallout(
            text = rankLabel?.takeIf { it.isNotBlank() }?.let { context.getString(R.string.tv_r3_rows_rank, p.rank, it) }
                ?: context.getString(R.string.tv_r3_rows_rank_alone, p.rank),
            accent = true,
        )
        Pick.Watched -> TvCallout(
            SpannableStringBuilder(" ").apply {
                setSpan(TickSpan(), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append(context.getString(R.string.tv_r3_rows_watched))
            },
        )
        Pick.InMyList -> TvCallout(context.getString(R.string.tv_r3_rows_in_my_list))
        is Pick.Ended -> TvCallout(context.getString(if (p.cancelled) R.string.tv_r3_rows_cancelled else R.string.tv_r3_rows_ended))
        is Pick.Award -> TvCallout(p.text)
    }

    private fun episode(context: Context, e: Pair<Int, Int>): String =
        if (e.first > 0) context.getString(R.string.tv_r3_rows_episode, e.first, e.second)
        else context.getString(R.string.tv_r3_rows_episode_only, e.second)

    private fun left(context: Context, leftMs: Long): String {
        val m = minutesLeft(leftMs)
        return if (m < 60) context.getString(R.string.tv_r3_rows_minutes_left, m)
        else context.getString(R.string.tv_r3_rows_hours_left, m / 60, m % 60)
    }

    /** "Today", "Tomorrow", "Yesterday", else the date the TV's way ("Fri 31 Oct"; another year's with its year). */
    private fun day(context: Context, atMs: Long, now: Long): String {
        val zone = ZoneId.systemDefault()
        when (dayOffset(atMs, now, zone)) {
            0L -> return context.getString(R.string.tv_r3_rows_today)
            1L -> return context.getString(R.string.tv_r3_rows_tomorrow)
            -1L -> return context.getString(R.string.tv_r3_rows_yesterday)
        }
        val locale = context.resources.configuration.locales[0] ?: Locale.getDefault()
        val sameYear = Instant.ofEpochMilli(atMs).atZone(zone).year == Instant.ofEpochMilli(now).atZone(zone).year
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, if (sameYear) "EEEdMMM" else "EEEdMMMy")
        return android.text.format.DateFormat.format(pattern, atMs).toString()
    }

    /**
     * A tick before "Watched", drawn in the line's own colour (no drawable: it can't change the
     * line's height, and it follows the accent / text colour by itself). The paint is the line's:
     * what is changed is put back.
     */
    private class TickSpan : ReplacementSpan() {
        private val path = Path()

        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            // The text's own metrics: the tick never makes the line taller.
            if (fm != null) paint.getFontMetricsInt(fm)
            return (paint.textSize * 1.2f).toInt()
        }

        override fun draw(
            canvas: Canvas, text: CharSequence?, start: Int, end: Int,
            x: Float, top: Int, y: Int, bottom: Int, paint: Paint,
        ) {
            val style = paint.style
            val width = paint.strokeWidth
            val cap = paint.strokeCap
            val join = paint.strokeJoin
            val aa = paint.isAntiAlias
            val s = paint.textSize * 0.78f
            // Centred on the lower-case letters' middle.
            val cy = y - paint.textSize * 0.36f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = s * 0.17f
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.isAntiAlias = true
            path.reset()
            path.moveTo(x + s * 0.06f, cy + s * 0.02f)
            path.lineTo(x + s * 0.38f, cy + s * 0.32f)
            path.lineTo(x + s * 0.94f, cy - s * 0.34f)
            canvas.drawPath(path, paint)
            paint.style = style
            paint.strokeWidth = width
            paint.strokeCap = cap
            paint.strokeJoin = join
            paint.isAntiAlias = aa
        }
    }
}
