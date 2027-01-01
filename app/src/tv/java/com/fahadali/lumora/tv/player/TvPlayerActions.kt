package com.fahadali.lumora.tv.player

import android.view.KeyEvent
import com.fahadali.lumora.data.stremio.Stremio
import java.util.Locale

/**
 * The TV player's controls (R3-11, T50; Netflix TV's labelled buttons), as pure rules so they are
 * unit tested (TvPlayerActionsTest): which labelled pills sit under the seek bar and in what order,
 * what More holds, where focus goes after the row is rebuilt, the remote's channel numbers (T53),
 * the next card's countdown (T41), when the next episode is saved as Up next (T30) and the
 * header's line (T50 / T55). No views in here; TvPlayerActivity builds what these decide.
 *
 * THE ROW (start to end): the play / pause circle, then the pills [order] gives, More always last.
 * Films and episodes: Episodes (a show), Next episode (when there is one), Audio & subtitles,
 * Sources (Stremio), More. Live TV: Back to live (paused before and played on: LiveHold), Channels, Back to <last channel> (when there is one),
 * Favourite / Unfavourite, Audio & subtitles, More. At most [MAX_STOPS] focus stops with play /
 * pause; the rarely used things (quality, speed, picture shape, sleep timer, stream info, cast) are
 * in More ([more]).
 */
object TvPlayerActions {

    /** A labelled pill under the seek bar. */
    enum class Action { EPISODES, NEXT_EPISODE, AUDIO_SUBS, SOURCES, BACK_TO_LIVE, CHANNELS, LAST_CHANNEL, FAVOURITE, MORE }

    /** Focus stops in the row, the play / pause circle included. */
    const val MAX_STOPS = 7

    /**
     * The pills for what is playing, in order. [live]: a live channel (not a film or an episode,
     * not a catch-up replay); [series]: an episode with the rest of its show queued; [hasNext]:
     * something is queued after it; [stremio]: a Stremio title (it has Sources); [hasLast]: live, a
     * channel was watched before this one. [favourite]: the channel can be a favourite (pasted
     * links can't); [channels]: there is a channel list to open (a single pasted link has none).
     */
    fun order(
        live: Boolean,
        series: Boolean,
        hasNext: Boolean,
        stremio: Boolean,
        hasLast: Boolean,
        favourite: Boolean = true,
        channels: Boolean = true,
        behind: Boolean = false,
    ): List<Action> {
        val out = ArrayList<Action>(MAX_STOPS - 1)
        if (live) {
            if (behind) out += Action.BACK_TO_LIVE
            if (channels) out += Action.CHANNELS
            if (hasLast) out += Action.LAST_CHANNEL
            if (favourite) out += Action.FAVOURITE
            out += Action.AUDIO_SUBS
        } else {
            if (series) out += Action.EPISODES
            if (hasNext) out += Action.NEXT_EPISODE
            out += Action.AUDIO_SUBS
            if (stremio) out += Action.SOURCES
        }
        out += Action.MORE
        return out
    }

    /** What More's panel offers, in order. */
    enum class MoreItem { CHAPTERS, QUALITY, SOUND, SPEED, PICTURE_SHAPE, SLEEP_TIMER, DETAILS, STREAM_INFO, WRONG_VIDEO, CAST }

    /** More's rows: no speed for live TV (it can't play faster than it airs); Cast when the TV can cast ([cast]); the title's page when it has
     * one ([page]: a film gone on with from Home never passed it); first of all the film's [chapters], when it has them. */
    fun more(live: Boolean, cast: Boolean, page: Boolean = false, chapters: Boolean = false, source: Boolean = false): List<MoreItem> = buildList {
        if (chapters) add(MoreItem.CHAPTERS)
        add(MoreItem.QUALITY)
        add(MoreItem.SOUND)
        if (!live) add(MoreItem.SPEED)
        add(MoreItem.PICTURE_SHAPE)
        add(MoreItem.SLEEP_TIMER)
        if (page) add(MoreItem.DETAILS)
        add(MoreItem.STREAM_INFO)
        // Picked among others ([source]): it can turn out to be another film.
        if (source) add(MoreItem.WRONG_VIDEO)
        if (cast) add(MoreItem.CAST)
    }

    /**
     * After the row is rebuilt (the queue grew, the favourite flipped, the last channel changed):
     * the pill that had focus [before] keeps it when it is still in the row [after] (its label may
     * have changed: it is the same action). Gone, or nothing in the row had focus: null (the player
     * puts focus on play / pause when the row had it).
     */
    fun refocus(before: Action?, after: List<Action>): Action? = before?.takeIf { it in after }

    // ── Channel numbers (T53): "12_" then the 12th channel of the list shown ──

    /** The number zaps this long after the last digit (OK zaps at once, Back drops it). */
    const val NUMBER_WAIT_MS = 1_500L
    /** No list is longer than 9999 channels; a fifth digit starts a new number. */
    const val NUMBER_MAX_DIGITS = 4

    /** The digit a key types (the remote's 0-9 and the number pad's), else null. */
    fun digitOf(keyCode: Int): Int? = when (keyCode) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0
        else -> null
    }

    /** [typed] with [digit] after it ("1" + 2 = "12"); past [NUMBER_MAX_DIGITS] digits a new number starts. */
    fun typeDigit(typed: String, digit: Int): String {
        val d = digit.coerceIn(0, 9).toString()
        return if (typed.length >= NUMBER_MAX_DIGITS) d else typed + d
    }

    /** The list position [typed] names in a list of [count] channels (channel 1 is position 0); null: no such channel. */
    fun channelIndex(typed: String, count: Int): Int? {
        val n = typed.toIntOrNull() ?: return null
        return if (n in 1..count) n - 1 else null
    }

    /**
     * [typed] can't grow into another channel of a list of [count]: zap now instead of waiting
     * ("13" in a list of 120: 130 and up don't exist). Four digits are always complete.
     */
    fun numberComplete(typed: String, count: Int): Boolean {
        val n = typed.toLongOrNull() ?: return false
        return typed.length >= NUMBER_MAX_DIGITS || n * 10 > count
    }

    // ── The next-episode card's countdown (T41) ──

    /** Known credits: the next episode starts this long after they begin (the phone's Up next). */
    const val NEXT_COUNTDOWN_MS = 10_000L
    /** Never a countdown shorter than this (the card would be gone before it is read). */
    const val NEXT_COUNTDOWN_MIN_MS = 3_000L

    /**
     * How long the card counts down before the next episode starts. Autoplay off: 0 (no countdown:
     * only OK plays it). Known credits ([creditsKnown]): [NEXT_COUNTDOWN_MS], or what is left of the
     * file when that is less. Only guessed: the rest of the file at the playing [speed], so on a guess
     * the next one starts at the end, never early.
     */
    fun nextCountdownMs(autoplay: Boolean, creditsKnown: Boolean, leftMs: Long, speed: Float): Long {
        if (!autoplay) return 0L
        val s = if (speed > 0f) speed else 1f
        val rest = (leftMs.coerceAtLeast(0L) / s).toLong()
        val ms = if (creditsKnown) minOf(NEXT_COUNTDOWN_MS, rest) else rest
        return ms.coerceAtLeast(NEXT_COUNTDOWN_MIN_MS)
    }

    /** "Next season" on the card instead of "Next episode": the next item opens a later season. */
    fun opensNextSeason(seasonNow: Int?, seasonNext: Int?): Boolean =
        seasonNow != null && seasonNext != null && seasonNext > seasonNow

    // ── Saves (T41, T52) ──

    /**
     * A save at [positionMs] of [durationMs] goes in as played to its end (ticked, no resume point,
     * the next one Up next): before the last 5% (which the repository counts by itself), at or past
     * the known credits ([creditsStartMs]), or when the player rolled on from it ([finished]: the next
     * card's Play now or countdown, autoplay). Never while [dozing]: a doze keeps the place as left.
     */
    fun savesAsFinished(positionMs: Long, durationMs: Long, creditsStartMs: Long?, finished: Boolean, dozing: Boolean): Boolean =
        !dozing && durationMs > 0 && positionMs <= durationMs * 0.95 &&
            (finished || (creditsStartMs != null && positionMs >= creditsStartMs))

    // ── Up next (T30's player half) ──

    /**
     * The episode queued after a finished one becomes "Up next" in Continue watching when it can be
     * reopened: it has its show's row ([detailsChannelId]), or it is a Stremio episode (TvDetailsActivity
     * finds the show from its key). A film, or an IPTV item with no row: no Up next.
     */
    fun savesUpNext(nextUrl: String, detailsChannelId: Long?): Boolean =
        detailsChannelId != null || Stremio.parseKey(nextUrl)?.first == Stremio.TYPE_SERIES

    /**
     * A Stremio episode's key ("stremio:series:tt123:1:2", "stremio:series:kitsu:7442:5"); a show's
     * own key ("stremio:series:tt123", "stremio:series:kitsu:7442") is not one.
     */
    fun isStremioEpisode(url: String): Boolean {
        val (type, id) = Stremio.parseKey(url) ?: return false
        return type == Stremio.TYPE_SERIES && Stremio.showIdOf(id) != id
    }

    // ── The header's line (T50, T55) ──

    /**
     * The line under the header's logo or title. Live: what's on now ([onNow]), else the channel's
     * group ([subtitle]). An episode: "S1 E3 · Pilot" ([episodeLine]). A Stremio film: the source
     * playing ([sourceLabel]: the label of the stream picked, refreshed on every switch), else its
     * queue line. Anything else: its queue line. Blank: no line.
     */
    fun headerLine(
        live: Boolean,
        episodeLine: String?,
        stremioFilm: Boolean,
        sourceLabel: String?,
        subtitle: String?,
        onNow: String?,
    ): String? {
        val line = when {
            live -> onNow?.takeIf { it.isNotBlank() } ?: subtitle
            episodeLine != null -> episodeLine
            stremioFilm -> sourceLabel?.takeIf { it.isNotBlank() } ?: subtitle
            else -> subtitle
        }
        return line?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** A speed as More and its list say it: "1", "1.25", "0.5" (followed by "x"). */
    fun speedText(speed: Float): String {
        val s = String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
        return s.ifEmpty { "0" }
    }
}
