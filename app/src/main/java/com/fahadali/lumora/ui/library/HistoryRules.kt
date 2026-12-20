package com.fahadali.lumora.ui.library

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.HistoryEntry
import com.fahadali.lumora.data.SearchText
import com.fahadali.lumora.data.WatchHistory
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.common.Navigator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * The history page's rules that need no Android (P41): its groups, how a date reads, and search.
 * Pure, so the unit tests can hold them to it.
 */
internal object HistoryRules {

    /**
     * This week (the last seven days: every row that reads Today, Yesterday or a weekday, so a header
     * never contradicts its rows' labels, even on a Sunday the 1st), this month (since the 1st), earlier.
     */
    enum class Group { THIS_WEEK, THIS_MONTH, EARLIER }

    /** How a finish reads: Today, Yesterday, a weekday within the week, a date, a date with its year. */
    enum class Day { TODAY, YESTERDAY, WEEKDAY, DATE, DATE_WITH_YEAR }

    private fun local(t: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()

    /** A clock set back (a finish "in the future") counts as this week, never as earlier. */
    fun group(t: Long, now: Long, zone: ZoneId, firstDay: DayOfWeek): Group {
        val day = local(t, zone)
        val today = local(now, zone)
        val weekStart = today.with(TemporalAdjusters.previousOrSame(firstDay))
        val monthStart = today.withDayOfMonth(1)
        val ago = today.toEpochDay() - day.toEpochDay()
        return when {
            // The same seven days [day] labels by weekday: "Yesterday" under "Earlier" (Sunday 1
            // November, a Sunday week) read wrong. weekStart is always within them.
            ago < 7 || !day.isBefore(weekStart) -> Group.THIS_WEEK
            !day.isBefore(monthStart) -> Group.THIS_MONTH
            else -> Group.EARLIER
        }
    }

    fun day(t: Long, now: Long, zone: ZoneId): Day {
        val day = local(t, zone)
        val today = local(now, zone)
        val ago = today.toEpochDay() - day.toEpochDay()
        return when {
            ago <= 0 -> Day.TODAY
            ago == 1L -> Day.YESTERDAY
            ago < 7 -> Day.WEEKDAY
            day.year == today.year -> Day.DATE
            else -> Day.DATE_WITH_YEAR
        }
    }

    /**
     * [name] holds [query], both folded (SearchText: case, accents, hyphens and Arabic letter forms
     * ignored), also with the spaces left out ("spider man" finds "Spider-Man"). Blank: everything.
     */
    fun matches(name: String, query: String): Boolean {
        val q = SearchText.fold(query)
        if (q.isEmpty()) return query.isBlank()
        val n = SearchText.fold(name)
        return n.contains(q) || n.replace(" ", "").contains(q.replace(" ", ""))
    }

    /** The groups in page order, each newest first; empty groups left out; [query] applied. */
    fun groups(
        entries: List<HistoryEntry>,
        now: Long,
        zone: ZoneId,
        firstDay: DayOfWeek,
        query: String,
    ): List<Pair<Group, List<HistoryEntry>>> {
        val shown = entries.filter { query.isBlank() || matches(it.name, query) }.sortedByDescending { it.finishedAt }
        val by = shown.groupBy { group(it.finishedAt, now, zone, firstDay) }
        return Group.values().mapNotNull { g -> by[g]?.takeIf { it.isNotEmpty() }?.let { g to it } }
    }
}

/**
 * Opening a finished title, from the history page and Library's Watched row: its row in this profile
 * (found by url: a refresh gives rows new ids), else a Stremio title page built from the entry (the
 * page fills in from the meta). An IPTV title the playlist no longer has says so ([notice]: the
 * page's own M3 snackbar).
 */
internal object HistoryActions {

    fun transientRow(playlistId: Long, e: HistoryEntry): ChannelEntity? {
        if (Stremio.parseKey(e.key) == null) return null
        return ChannelEntity(
            id = -1, playlistId = playlistId, position = 0, name = e.name, groupTitle = "",
            logo = e.poster, url = e.key, kind = if (e.kind == Kind.SERIES) Kind.SERIES else Kind.MOVIE,
        )
    }

    private suspend fun rowFor(context: Context, playlistId: Long, e: HistoryEntry): ChannelEntity? {
        val row = try {
            context.app.repository.channelByUrl(playlistId, e.key)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            null
        }
        return row ?: transientRow(playlistId, e)
    }

    /** The title's page (a film without one plays, as everywhere: Navigator.open). */
    fun open(activity: AppCompatActivity, scope: CoroutineScope, playlistId: Long, e: HistoryEntry, notice: Notice) {
        scope.launch {
            val ch = rowFor(activity, playlistId, e)
            if (ch == null) {
                notice(activity.getString(R.string.r2l_not_in_playlist), null, null)
                return@launch
            }
            Navigator.open(activity, ch)
        }
    }

    /** A film plays again (its source picked as on its page); a show opens its page to pick the episode. */
    fun watchAgain(activity: AppCompatActivity, scope: CoroutineScope, playlistId: Long, e: HistoryEntry, notice: Notice) {
        scope.launch {
            val ch = rowFor(activity, playlistId, e)
            if (ch == null) {
                notice(activity.getString(R.string.r2l_not_in_playlist), null, null)
                return@launch
            }
            if (ch.kind == Kind.MOVIE) Navigator.playTitle(activity, ch) else Navigator.open(activity, ch)
        }
    }

    /** Out of the history at once; Undo puts it back (the pages sort by when it was finished). */
    fun remove(context: Context, history: WatchHistory, e: HistoryEntry, notice: Notice) {
        history.remove(e.key)
        notice(context.getString(R.string.r2l_removed_history), context.getString(R.string.undo)) { history.record(e) }
    }

    /** The long-press menu (an M3 dropdown at the item): Watch again, Remove from history. */
    fun actions(
        activity: AppCompatActivity,
        scope: CoroutineScope,
        playlistId: Long,
        history: WatchHistory,
        e: HistoryEntry,
        notice: Notice,
    ): List<Pair<String, () -> Unit>> = listOf(
        activity.getString(R.string.watch_again) to { watchAgain(activity, scope, playlistId, e, notice) },
        activity.getString(R.string.r2l_remove_history) to { remove(activity, history, e, notice) },
    )
}
