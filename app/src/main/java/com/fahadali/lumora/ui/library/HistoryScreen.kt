@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.library

import android.content.Context
import android.text.format.DateFormat
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.HistoryEntry
import com.fahadali.lumora.data.WatchHistory
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.browse.DiscoverActivity
import com.fahadali.lumora.ui.cine.CineCopy
import com.fahadali.lumora.ui.channels.ChannelsActivity
import com.fahadali.lumora.ui.m3e.components.LumoraSwipeAway
import com.fahadali.lumora.ui.m3e.settings.EmptyState
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.MenuAction
import com.fahadali.lumora.ui.m3e.settings.MessageDialog
import com.fahadali.lumora.ui.m3e.settings.SearchAction
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.m3e.settings.PageBlock
import com.fahadali.lumora.ui.m3e.settings.RowMenu
import com.fahadali.lumora.ui.m3e.settings.settingsRowColors
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.settings.rememberPageSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Watch history (R2-10, P41) in Material 3 Expressive: what this profile watched to the end
 * (WatchHistory), newest first, in card groups: This week, This month, Earlier. A row is the
 * poster, the name and "S2 E8 · Tue" (a show, its last episode) or "Film · 12 Oct". A tap opens
 * the title; a long-press is the kit's menu at the row (RowMenu: the look of every
 * long-press menu): Watch again (a film plays, a show opens its
 * page) and Remove from history (Undo). The bar has Search (accents and Arabic letter forms
 * ignored, as everywhere: HistoryRules.matches) and Clear history behind one confirm (Undo too),
 * both only while there is something. A fold keeps the search, what was typed and an open confirm.
 */
@Composable
internal fun HistoryScreen(activity: AppCompatActivity, playlistId: Long, history: WatchHistory, start: HubTab = HubTab.FINISHED, onBack: () -> Unit) {
    // The lead row's title colours the page when the app has shown none yet (EpisodePageRoot), only
    // from PaletteStore's memory before the page composes, so the page light and the cards share it.
    val lead = remember(history) { history.entries.value.firstOrNull()?.key?.let { PaletteStore.keyFor(it) } }
    EpisodePageRoot(onBack, lead) { HistoryPage(activity, playlistId, history, start) }
}

@Composable
private fun HistoryPage(activity: AppCompatActivity, playlistId: Long, history: WatchHistory, start: HubTab) {
    val context = LocalContext.current
    val host = LocalSettingsHost.current
    val entries by history.entries.collectAsStateWithLifecycle()
    val ready by history.ready.collectAsStateWithLifecycle()
    val search = rememberPageSearch()
    val dates = remember(context) { HistoryDates(context, Locale.getDefault(), ZoneId.systemDefault()) }
    val notice = remember(host) { host.notice() }
    val nothing = ready && entries.isEmpty()
    // Cleared (here or elsewhere): an open confirm and the search have nothing left to work on.
    LaunchedEffect(nothing) {
        if (!nothing) return@LaunchedEffect
        if (host.dialog == CLEAR_KEY) host.dismiss()
    }
    val query = search.query.trim()
    val browseLabel = stringResource(R.string.r1_lib_browse_movies)
    var tab by rememberSaveable { mutableStateOf(start) }
    val repo = remember(context) { context.app.repository }
    val counts by remember(playlistId) { HubTab.counts(repo, playlistId) }.collectAsStateWithLifecycle(emptyMap())
    val watching by remember(playlistId) { repo.observeContinueWatchingAll(playlistId) }.collectAsStateWithLifecycle(null)
    val saved by remember(playlistId) { repo.observeFavoriteTitles(playlistId, HubTab.KINDS, HubTab.SAVED_MAX) }.collectAsStateWithLifecycle(null)
    val dropped by remember(playlistId) { repo.dropped(playlistId).entries }.collectAsStateWithLifecycle()
    val groups = if (ready && entries.isNotEmpty()) {
        HistoryRules.groups(entries, System.currentTimeMillis(), dates.zone, dates.firstDay, query)
    } else emptyList()

    SettingsPage(
        title = stringResource(R.string.hub_title),
        actions = {
            if (counts.values.sum() > 0) SearchAction(search)
            if (tab == HubTab.FINISHED && entries.isNotEmpty()) {
                IconButton(onClick = { host.open(CLEAR_KEY) }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = stringResource(R.string.r2l_clear_history))
                }
            }
        },
        search = search,
    ) {
        // Declared every time (a fold finds it again under its key); one question, Undo after.
        dialog(CLEAR_KEY) {
            MessageDialog(
                title = context.getString(R.string.r2l_clear_title),
                text = context.getString(R.string.r2l_clear_message),
                confirm = context.getString(R.string.r2l_clear) to { clearAll(context, host, history) },
                dismissLabel = context.getString(android.R.string.cancel),
            )
        }
        item("tabs") { HubChips(counts, tab, inset = PAGE_MARGIN, Modifier.overMargin(PAGE_MARGIN)) { tab = it } }
        fun nothingHere(icon: ImageVector, title: Int, hint: Int, action: Pair<String, () -> Unit>? = null) = item("empty") {
            Box(Modifier.padding(top = 48.dp)) {
                if (query.isNotEmpty()) {
                    EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.r2l_history_no_match, query), stringResource(R.string.r3_lists_no_match_hint))
                } else EmptyState(icon, stringResource(title), stringResource(hint), action)
            }
        }
        fun menuOf(list: List<Pair<String, () -> Unit>>): List<MenuAction> {
            val icon = ItemActions.iconLookup(context)
            return list.map { (label, run) -> MenuAction(label, icon(label)) { run() } }
        }
        val browse = browseLabel to { browse(activity, playlistId) }
        when (tab) {
            HubTab.WATCHING -> {
                val all = watching ?: return@SettingsPage loading()
                val code = { season: Int, episode: Int -> CineCopy.episode(context, season, episode) }
                val left = { ms: Long -> CineCopy.timeLeft(context, ms) }
                val list = all.map { it to ResumeLabels.of(context, it, false, false, code, left) }.filter { HistoryRules.matches(it.second.title, query) }
                if (list.isEmpty()) return@SettingsPage nothingHere(tab.icon, R.string.hub_nothing_yet, R.string.hub_watching_hint, browse)
                group(key = "watching") {
                    for ((p, look) in list) custom(p.url, PageBlock.TYPE_LINK) { shapes ->
                        val show = Stremio.parseKey(p.url)?.first == Stremio.TYPE_SERIES
                        val poster = TitleArt.imdbId(p.url)?.let { "https://${ResumeLabels.METAHUB_POSTER}small/$it/img" } ?: p.poster
                        LumoraSwipeAway(stringResource(R.string.hub_drop), Icons.Rounded.VisibilityOff, shapes, { ItemActions.drop(activity, p) }) { mod, look2 ->
                            HubRow(
                                look.title, look.line, poster, if (show) Kind.SERIES else Kind.MOVIE, p.url, look2,
                                menu = { menuOf(ItemActions.resumeActions(activity, activity.lifecycleScope, p)) }, modifier = mod,
                            ) { ItemActions.openDetails(activity, p) }
                        }
                    }
                }
                return@SettingsPage
            }
            HubTab.SAVED -> {
                val all = saved ?: return@SettingsPage loading()
                val list = all.filter { HistoryRules.matches(it.name, query) }
                if (list.isEmpty()) return@SettingsPage nothingHere(tab.icon, R.string.hub_nothing_yet, R.string.hub_saved_hint, browse)
                group(key = "saved") {
                    for (ch in list) custom(ch.url, PageBlock.TYPE_LINK) { shapes ->
                        LumoraSwipeAway(
                            stringResource(R.string.r1_lib_remove_my_list), Icons.Rounded.BookmarkRemove, shapes,
                            { ItemActions.toggleMyList(activity, ch, was = true) },
                        ) { mod, look ->
                            HubRow(
                                Titles.clean(ch.name), stringResource(if (ch.kind == Kind.SERIES) R.string.r2l_series else R.string.r2l_film),
                                ch.logo, ch.kind, ch.url, look,
                                menu = { menuOf(ItemActions.channelActions(activity, activity.lifecycleScope, ch)) }, modifier = mod,
                            ) { Navigator.open(activity, ch) }
                        }
                    }
                }
                return@SettingsPage
            }
            HubTab.DROPPED -> {
                val list = dropped.filter { HistoryRules.matches(it.name, query) }
                if (list.isEmpty()) return@SettingsPage nothingHere(tab.icon, R.string.hub_nothing_dropped, R.string.hub_dropped_hint)
                group(key = "dropped") {
                    for (e in list) custom(e.key, PageBlock.TYPE_LINK) { shapes ->
                        val chance = stringResource(R.string.hub_take_up)
                        val taken = stringResource(R.string.hub_taken_up, e.name)
                        val undo = stringResource(R.string.undo)
                        val takeUp = {
                            repo.takeUp(playlistId, e.key)
                            notice(taken, undo) { repo.dropAgain(playlistId, e) }
                        }
                        LumoraSwipeAway(chance, Icons.Rounded.Replay, shapes, takeUp) { mod, look ->
                            HubRow(
                                e.name, dates.line(e), e.poster, e.kind, e.key, look,
                                menu = { listOf(MenuAction(chance, Icons.Rounded.Replay) { takeUp() }) }, modifier = mod,
                            ) { HistoryActions.open(activity, activity.lifecycleScope, playlistId, e, notice) }
                        }
                    }
                }
                return@SettingsPage
            }
            HubTab.FINISHED -> Unit
        }
        if (!ready) {
            loading()
            return@SettingsPage
        }
        if (groups.isEmpty()) return@SettingsPage nothingHere(Icons.Rounded.History, R.string.r2l_history_empty, R.string.r2l_history_empty_hint, browse)
        val watchAgain = context.getString(R.string.watch_again)
        for ((g, list) in groups) {
            header(label(context, g), key = g.name)
            group(key = g.name) {
                for (e in list) {
                    custom(e.key, PageBlock.TYPE_LINK) { shapes ->
                        LumoraSwipeAway(
                            stringResource(R.string.r2l_remove_history), Icons.Rounded.RemoveCircleOutline, shapes,
                            { HistoryActions.remove(activity, history, e, notice) },
                        ) { mod, look ->
                            HistoryRow(
                                e, dates, look,
                                menu = {
                                    HistoryActions.actions(activity, activity.lifecycleScope, playlistId, history, e, notice).map { (label, run) ->
                                        MenuAction(label, if (label == watchAgain) Icons.Rounded.Replay else Icons.Rounded.RemoveCircleOutline) { run() }
                                    }
                                },
                                modifier = mod,
                            ) { HistoryActions.open(activity, activity.lifecycleScope, playlistId, e, notice) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One finish: the poster (it glows in its title's colour while the row is pressed), the name, and
 * "S2 E8 · Tue" with the episode / kind in the page's accent. The text and the poster are centred
 * on each other (top-aligned, the two lines left an empty band under them). A tap opens the title,
 * a long-press the row's menu at the row.
 */
@Composable
private fun HistoryRow(
    e: HistoryEntry,
    dates: HistoryDates,
    shapes: ListItemShapes,
    menu: () -> List<MenuAction>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val host = LocalSettingsHost.current
    val haptics = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val glowKey = remember(e.key) { PaletteStore.keyFor(e.key) }
    var open by remember { mutableStateOf(false) }
    val (what, whenText) = dates.parts(e)
    Box {
        SegmentedListItem(
            onClick = {
                onClick()
                host.changed()
            },
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                open = true
            },
            modifier = modifier,
            shapes = shapes,
            verticalAlignment = Alignment.CenterVertically,
            interactionSource = press,
            leadingContent = {
                ListPicture(
                    e.poster, wide = false,
                    fallback = if (e.kind == Kind.SERIES) Icons.Rounded.Tv else Icons.Rounded.Movie,
                    // Never seedsPage: the page light (SettingsPage) is read once, from the palette on
                    // screen when the page composes; a lead row seeding the scheme AFTER that put
                    // Breaking Bad's olive cards and yellow accents on the graphite page (two palettes
                    // on one page, round 3 critics). The page's one palette is EpisodePageRoot's
                    // (the Library's last title, else the lead row's cached one), known before it composes.
                    interaction = press, glowKey = glowKey,
                )
            },
            supportingContent = {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = cs.primary)) { append(what) }
                        append(" · ")
                        append(whenText)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            colors = settingsRowColors(),
            content = { Text(e.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        )
        RowMenu(open, { open = false }, menu)
    }
}

private fun label(context: Context, g: HistoryRules.Group): String = context.getString(
    when (g) {
        HistoryRules.Group.THIS_WEEK -> R.string.r2l_this_week
        HistoryRules.Group.THIS_MONTH -> R.string.r2l_this_month
        HistoryRules.Group.EARLIER -> R.string.r2l_earlier
    }
)

/** Everything out of the history, after the confirm; Undo puts it all back. */
private fun clearAll(context: Context, host: SettingsHost, history: WatchHistory) {
    val before = history.entries.value
    if (before.isEmpty()) return
    history.clear()
    host.snack(context.getString(R.string.r2l_history_cleared), context.getString(R.string.undo)) {
        // Oldest first: each goes to the front, so the newest ends up first again.
        before.asReversed().forEach { history.record(it) }
    }
}

/** Something to watch: Discover on a Stremio profile, all films on IPTV (My List's empty state does the same). */
private fun browse(activity: AppCompatActivity, playlistId: Long) {
    activity.lifecycleScope.launch {
        val stremio = try {
            activity.app.repository.getPlaylist(playlistId)?.isStremio == true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (activity.isFinishing || activity.isDestroyed) return@launch
        activity.startActivity(
            if (stremio) DiscoverActivity.intent(activity, playlistId, Kind.MOVIE)
            else ChannelsActivity.intent(activity, playlistId, Kind.MOVIE, activity.getString(R.string.all_movies))
        )
    }
}

/** How a finish reads ("S2 E8 · Tue", "Film · 12 Oct", "Series · 3 Mar 2025"), in the locale's own order. */
private class HistoryDates(private val context: Context, private val locale: Locale, val zone: ZoneId) {
    val firstDay: DayOfWeek = WeekFields.of(locale).firstDayOfWeek
    private val weekday = formatter("EEE")
    private val date = formatter("dMMM")
    private val dateWithYear = formatter("dMMMy")

    fun line(e: HistoryEntry): String {
        val (what, at) = parts(e)
        return "$what · $at"
    }

    /**
     * The two halves of [line]: what (the last episode, or Film / Series) and when. The last episode
     * is saved in the shared form the TV shows ("S2 · E8"); the phone writes it in its one copy
     * (CineCopy.episode: "S2 E8"), as the Library tab's Watched row does (round 4 critics).
     */
    fun parts(e: HistoryEntry): Pair<String, String> {
        val what = e.lastEpisode?.takeIf { it.isNotBlank() }
            ?.let { label -> LibraryRules.episodeLabel(label) { s, ep -> CineCopy.episode(context, s, ep) } }
            ?: context.getString(if (e.kind == Kind.SERIES) R.string.r2l_series else R.string.r2l_film)
        return what to whenText(e.finishedAt)
    }

    private fun whenText(t: Long): String {
        val at = Instant.ofEpochMilli(t).atZone(zone)
        return when (HistoryRules.day(t, System.currentTimeMillis(), zone)) {
            HistoryRules.Day.TODAY -> context.getString(R.string.r2e_today)
            HistoryRules.Day.YESTERDAY -> context.getString(R.string.r2e_yesterday)
            HistoryRules.Day.WEEKDAY -> weekday.format(at)
            HistoryRules.Day.DATE -> date.format(at)
            HistoryRules.Day.DATE_WITH_YEAR -> dateWithYear.format(at)
        }
    }

    /** The locale's own order for a skeleton ("12 Oct" in the UK, "Oct 12" in the US). */
    private fun formatter(skeleton: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
}

/** The settings kit's margin beside its rows. */
private val PAGE_MARGIN = 16.dp

/** The Clear history confirm's dialog key (the page's saved state keeps it over a fold). */
private const val CLEAR_KEY = "history_clear"
