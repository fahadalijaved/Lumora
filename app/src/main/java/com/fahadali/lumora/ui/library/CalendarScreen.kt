@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.library

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material.icons.Icons
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.EpisodeFeed
import com.fahadali.lumora.data.stremio.FeedEpisode
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.common.ensureNotificationPermission
import com.fahadali.lumora.ui.m3e.settings.EmptyState
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.MenuAction
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.m3e.settings.entry
import com.fahadali.lumora.work.EpisodeReminders
import kotlinx.coroutines.flow.runningFold

/**
 * A row of "Coming up": [ep] (the first of [count] episodes of one show out the same day, e.g. a
 * season dropped at once; [last] the last of them), [withDate] in the Later card, [out] already out
 * (no bell).
 */
private data class CalendarItem(val ep: FeedEpisode, val count: Int, val last: FeedEpisode, val withDate: Boolean, val out: Boolean)

/**
 * "Coming up" (R2-04, P4) in Material 3 Expressive: when the next episodes of the shows this
 * Stremio profile follows come out, as an agenda (Today, Tomorrow, a card per date for two weeks,
 * then Later). A row is the show's poster, its name and "S5 E1 · title" (no title under Hide
 * spoilers), with a bell (a reminder when it comes out, Undo on the page's snackbar). A tap opens
 * the show on that season; a long-press is the kit's menu at the row (RowMenu): Remind me / Cancel reminder,
 * Go to show. Refresh in the bar.
 */
@Composable
internal fun CalendarScreen(
    activity: AppCompatActivity,
    playlistId: Long,
    feed: EpisodeFeed,
    load: FeedLoad,
    hideSpoilers: Boolean,
    onBack: () -> Unit,
) {
    // Many shows: the Library's colours, like History and Downloads (EpisodePageRoot: the last title
    // palette the app showed, rememberLibraryPalette). Each poster still glows in its own show's colour.
    // Before the app has shown any title colour: the first show coming up colours the page, when its
    // palette is already known (memory); else the activity's. Decided once, before the page composes.
    val lead = remember(feed) { feed.state.value?.upcoming?.firstOrNull()?.showKey?.let { PaletteStore.keyFor(it) } }
    EpisodePageRoot(onBack, lead) { CalendarPage(activity, playlistId, feed, load, hideSpoilers) }
}

@Composable
private fun CalendarPage(activity: AppCompatActivity, playlistId: Long, feed: EpisodeFeed, load: FeedLoad, hideSpoilers: Boolean) {
    val context = LocalContext.current
    val host = LocalSettingsHost.current
    val haptics = LocalHapticFeedback.current
    val primary = MaterialTheme.colorScheme.primary
    val s by feed.state.collectAsStateWithLifecycle()
    // Bells changed elsewhere (the title page, a reminder that fired): the rows follow.
    val bellChanges = remember(context) { EpisodeReminders.changes(context).runningFold(0) { n, _ -> n + 1 } }
    val bells by bellChanges.collectAsStateWithLifecycle(0)
    LaunchedEffect(bells) { if (bells > 0) host.changed() }

    val view = feedView(s, { it.upcoming.isNotEmpty() }, load.loading, load.failed, System.currentTimeMillis())
    fun toggle(ep: FeedEpisode) {
        val on = EpisodeReminders.isSet(activity, playlistId, ep.videoId)
        haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
        toggleReminder(activity, host, playlistId, ep)
    }

    SettingsPage(
        title = stringResource(R.string.r2e_calendar_title),
        actions = { RefreshAction(busy = load.loading && view == FeedView.LIST) { load.load(force = true) } },
        empty = when (view) {
            FeedView.ERROR -> {
                {
                    EmptyState(
                        Icons.Rounded.ErrorOutline,
                        stringResource(R.string.r2e_calendar_error),
                        stringResource(R.string.r2e_error_hint),
                        stringResource(R.string.r2e_try_again) to { load.load(force = true) },
                    )
                }
            }
            FeedView.UNAVAILABLE -> {
                { EmptyState(Icons.Rounded.Extension, stringResource(R.string.r2e_unavailable), stringResource(R.string.r2e_unavailable_hint)) }
            }
            FeedView.EMPTY -> {
                {
                    EmptyState(
                        Icons.Rounded.CalendarMonth,
                        stringResource(R.string.r2e_calendar_empty),
                        stringResource(R.string.r2e_calendar_empty_hint),
                        stringResource(R.string.r2e_browse_series) to { activity.finish() },
                    )
                }
            }
            else -> null
        },
    ) {
        when (view) {
            FeedView.LOADING -> loading()
            FeedView.LIST -> {
                val upcoming = s?.upcoming.orEmpty()
                val groups = calendarGroups(context, upcoming)
                for ((label, items) in groups) {
                    header(label, key = label)
                    group(key = label) {
                        for (item in items) {
                            val ep = item.ep
                            val set = !item.out && EpisodeReminders.isSet(context, playlistId, ep.videoId)
                            entry(
                                key = ep.videoId,
                                title = ep.showName,
                                subtitle = summary(context, item, hideSpoilers, primary),
                                leading = {
                                    // The show's own glow (its palette). Never the page's palette: that
                                    // is EpisodePageRoot's one, known before the page composes (a lead
                                    // row re-seeding the scheme after the page light was read put
                                    // brown cards and bells on a red page, round 2 critics).
                                    ListPicture(
                                        ep.poster, wide = false, fallback = Icons.Rounded.Tv,
                                        glowKey = PaletteStore.keyFor(ep.showKey),
                                        glowBackdrop = TitleArt.backdrop(ep.showKey),
                                    )
                                },
                                trailing = if (item.out) null else {
                                    { ReminderBell(set) { toggle(ep) } }
                                },
                                // Later: the date on a line of its own, so the episode keeps its room.
                                maxLines = if (item.withDate) 2 else 1,
                                // The text and the bell centred on the poster (as History and Downloads).
                                verticalAlignment = Alignment.CenterVertically,
                                menu = {
                                    buildList {
                                        if (!item.out) {
                                            val now = EpisodeReminders.isSet(context, playlistId, ep.videoId)
                                            add(
                                                MenuAction(
                                                    context.getString(if (now) R.string.r2e_cancel_reminder else R.string.r2e_remind_me),
                                                    if (now) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive,
                                                ) { toggleReminder(activity, host, playlistId, ep) },
                                            )
                                        }
                                        add(MenuAction(context.getString(R.string.r2e_go_to_show), LumoraIcons.info) {
                                            EpisodePages.openShow(activity, playlistId, ep, null)
                                        })
                                    }
                                },
                            ) { EpisodePages.openShow(activity, playlistId, ep, ep.season) }
                        }
                    }
                }
            }
            else -> Unit
        }
    }
}

/**
 * The bell: an M3E tonal icon toggle (as the guide's reminder): off, the tonal circle with the
 * outlined bell; on, the accent fill with the ringing bell, its shape morphing on the toggle.
 */
@Composable
private fun ReminderBell(on: Boolean, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    FilledTonalIconToggleButton(
        checked = on,
        onCheckedChange = { onToggle() },
        shapes = IconButtonDefaults.toggleableShapes(),
        colors = IconButtonDefaults.filledTonalIconToggleButtonColors(
            checkedContainerColor = cs.primary,
            checkedContentColor = cs.onPrimary,
        ),
    ) {
        Icon(
            if (on) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
            contentDescription = stringResource(if (on) R.string.r2e_reminder_on_desc else R.string.r2e_remind_me),
        )
    }
}

/** A reminder when [ep] comes out ("We'll remind you on Fri 31 Oct"), or none; Undo either way. */
private fun toggleReminder(activity: AppCompatActivity, host: SettingsHost, playlistId: Long, ep: FeedEpisode) {
    val undo = activity.getString(R.string.undo)
    if (EpisodeReminders.isSet(activity, playlistId, ep.videoId)) {
        EpisodeReminders.cancel(activity, playlistId, ep.videoId)
        host.snack(activity.getString(R.string.reminder_cancelled), undo) {
            EpisodeReminders.set(activity, playlistId, ep)
            host.changed()
        }
    } else {
        activity.ensureNotificationPermission()
        EpisodeReminders.set(activity, playlistId, ep)
        host.snack(activity.getString(R.string.r2e_reminder_set_on, EpisodePages.dayText(activity, ep.releasedMs)), undo) {
            EpisodeReminders.cancel(activity, playlistId, ep.videoId)
            host.changed()
        }
    }
    host.changed()
}

/** Today / Tomorrow / one card per date for two weeks / Later; a show's same-day episodes in one row. */
private fun calendarGroups(context: Context, upcoming: List<FeedEpisode>): List<Pair<String, List<CalendarItem>>> {
    val now = System.currentTimeMillis()
    val today = EpisodePages.localDay(now)
    val out = LinkedHashMap<String, MutableList<CalendarItem>>()
    upcoming.groupBy { EpisodePages.localDay(it.releasedMs) to it.showKey }.forEach { (key, eps) ->
        val day = key.first
        val label = when {
            day < today -> context.getString(R.string.r2e_yesterday)
            day == today -> context.getString(R.string.r2e_today)
            day == today + 1 -> context.getString(R.string.r2e_tomorrow)
            day <= today + DATED_DAYS -> EpisodePages.dayText(context, eps.first().releasedMs)
            else -> context.getString(R.string.r2e_later)
        }
        val sorted = eps.sortedWith(compareBy({ it.season }, { it.episode }))
        out.getOrPut(label) { mutableListOf() } += CalendarItem(
            ep = sorted.first(), count = sorted.size, last = sorted.last(),
            withDate = day > today + DATED_DAYS, out = sorted.first().releasedMs <= now,
        )
    }
    return out.map { (label, items) -> label to items }
}

/**
 * "S5 E1 · Title" (the phone's one copy, CineCopy.episode, as the Library's Coming up card); in
 * Later the date on its own line above it; "Out now · …" (primary) once it is out.
 */
private fun summary(context: Context, item: CalendarItem, hideSpoilers: Boolean, primary: Color): AnnotatedString {
    val ep = item.ep
    val what = when {
        item.count <= 1 -> EpisodePages.episodeLine(context, ep, hideSpoilers)
        item.last.season == ep.season -> EpisodePages.episodeRange(context, ep.season, ep.episode, item.last.episode)
        else -> EpisodePages.episodeCode(context, ep.season, ep.episode) + " · " +
            context.resources.getQuantityString(R.plurals.r2e_episodes_n, item.count, item.count)
    }
    return buildAnnotatedString {
        when {
            item.out -> {
                withStyle(SpanStyle(color = primary)) { append(context.getString(R.string.r2e_out_now)) }
                append(" · ")
            }
            item.withDate -> {
                append(EpisodePages.dayText(context, ep.releasedMs))
                append("\n")
            }
        }
        append(what)
    }
}

/** Dates get their own card this many days ahead; after that, Later. */
private const val DATED_DAYS = 13
