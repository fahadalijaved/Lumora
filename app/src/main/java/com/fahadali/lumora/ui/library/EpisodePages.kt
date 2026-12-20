package com.fahadali.lumora.ui.library

import android.content.Context
import android.text.format.DateUtils
import androidx.appcompat.app.AppCompatActivity
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.FeedEpisode
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.cine.CineCopy
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.details.DetailsActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * What the episode pages (Coming up, New episodes) and the Library's episode rows share: opening a
 * show on a season, an episode's line, a day's words and local calendar days. No views.
 */
internal object EpisodePages {

    /**
     * The show's title page, on [season] when given. The row is found by its url (DetailsActivity
     * looks it up), so a show that only lives in the ticks opens too. Its logo and backdrop, and
     * its meta, start on the tap (what Navigator.open does for a card).
     */
    fun openShow(activity: AppCompatActivity, playlistId: Long, ep: FeedEpisode, season: Int?) {
        val app = activity.app
        ArtPrefetch.forItem(activity, ep.showKey, urgent = true)
        Stremio.parseKey(ep.showKey)?.let { (type, id) ->
            app.appScope.launch {
                try {
                    app.stremioFor(playlistId).meta(type, id, saved = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Only a head start: the page shows its own error.
                }
            }
        }
        val row = ChannelEntity(
            id = -1, playlistId = playlistId, position = 0, name = ep.showName, groupTitle = "",
            logo = ep.poster, url = ep.showKey, kind = Kind.SERIES,
        )
        val intent = DetailsActivity.intent(activity, row)
        if (season != null) intent.putExtra(CalendarActivity.EXTRA_DETAILS_SEASON, season)
        Navigator.start(activity, intent)
    }

    /**
     * "S5 E1 · Title"; "S5 E1" under Hide spoilers or without a title. The code is the phone's one
     * copy (CineCopy.episode), as the Library tab's Coming up and New episodes cards write it: the
     * shared "S5 · E1" strings (episode_short, r2e_episode_line) are the TV's (round 4 critics).
     */
    fun episodeLine(context: Context, ep: FeedEpisode, hideSpoilers: Boolean): String {
        val code = episodeCode(context, ep.season, ep.episode)
        return if (!hideSpoilers && ep.title.isNotBlank()) context.getString(R.string.r3_home_episode_line, code, ep.title) else code
    }

    /** "S5 E1" (CineCopy.episode; "E1" without a season). */
    fun episodeCode(context: Context, season: Int, episode: Int): String = CineCopy.episode(context, season, episode)

    /** "S5 E1–E3": a run of episodes in one season, in the same copy ("E1–E3" without a season). */
    fun episodeRange(context: Context, season: Int, first: Int, last: Int): String =
        episodeCode(context, season, first) + "\u2013" + context.getString(R.string.r3_copy_episode_only, last)

    /** "Fri 31 Oct", in local time (the title page's own format). */
    fun dayText(context: Context, t: Long): String = DateUtils.formatDateTime(
        context, t,
        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH,
    )

    /** The local calendar day of [t] (days since 1970), for Today / Tomorrow and "2 days ago". */
    fun localDay(t: Long): Long = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

    /** "Out today", "Out yesterday", "Out 3 days ago", then "Out Sun 12 Oct" (local calendar days). */
    fun outText(context: Context, t: Long, now: Long = System.currentTimeMillis()): String {
        val days = (localDay(now) - localDay(t)).toInt()
        return when {
            days <= 0 -> context.getString(R.string.r2e_out_today)
            days == 1 -> context.getString(R.string.r2e_out_yesterday)
            days < LibraryRules.WEEK_DAYS -> context.resources.getQuantityString(R.plurals.r2e_out_days_ago, days, days)
            else -> context.getString(R.string.r2e_out_on, dayText(context, t))
        }
    }
}

/**
 * How a page shows a short notice: [text], with [action] (Undo) running [onAction]. Compose pages
 * pass their own snackbar (M3), so nothing of One UI shows.
 */
internal typealias Notice = (text: String, action: String?, onAction: (() -> Unit)?) -> Unit
