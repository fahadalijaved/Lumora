@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.library

import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material.icons.Icons
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.EpisodeFeed
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.settings.EmptyState
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.MenuAction
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.m3e.settings.entry

/**
 * "New episodes" (R2-04, P3) in Material 3 Expressive: the episodes of followed shows that are
 * out and not watched yet, a card group per show ("The Bear · 3 new episodes"). A row is the
 * episode's still (the show's backdrop under Hide spoilers), "S2 E8 · title" (no title under Hide
 * spoilers) and when it came out. A tap opens the show on that season; a long-press is an M3 menu
 * at the row: Mark as seen, Go to show. The bar's Mark all as seen clears the page (Undo on the
 * page's snackbar), and Refresh asks the feed again.
 */
@Composable
internal fun NewEpisodesScreen(
    activity: AppCompatActivity,
    playlistId: Long,
    feed: EpisodeFeed,
    load: FeedLoad,
    hideSpoilers: Boolean,
    onBack: () -> Unit,
) {
    // Many shows: the Library's colours, like History and Coming up (EpisodePageRoot). Each still
    // glows in its own show's colour.
    // Before the app has shown any title colour: the first show with new episodes colours the page,
    // when its palette is already known (memory); else the activity's. Decided once, before composing.
    val lead = remember(feed) { feed.state.value?.newByShow?.keys?.firstOrNull()?.let { PaletteStore.keyFor(it) } }
    EpisodePageRoot(onBack, lead) { NewEpisodesPage(activity, playlistId, feed, load, hideSpoilers) }
}

@Composable
private fun NewEpisodesPage(activity: AppCompatActivity, playlistId: Long, feed: EpisodeFeed, load: FeedLoad, hideSpoilers: Boolean) {
    val context = LocalContext.current
    val host = LocalSettingsHost.current
    val s by feed.state.collectAsStateWithLifecycle()
    val view = feedView(s, { it.newByShow.isNotEmpty() }, load.loading, load.failed, System.currentTimeMillis())
    val anything = s?.newByShow?.isNotEmpty() == true

    SettingsPage(
        title = stringResource(R.string.r2e_new_title),
        actions = {
            // "Mark all as seen" only while there is something to mark.
            if (anything) {
                IconButton(onClick = { markAllSeen(activity, host, feed) }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.DoneAll, contentDescription = stringResource(R.string.r2e_mark_all_seen))
                }
            }
            RefreshAction(busy = load.loading && view == FeedView.LIST) { load.load(force = true) }
        },
        empty = when (view) {
            FeedView.ERROR -> {
                {
                    EmptyState(
                        Icons.Rounded.ErrorOutline,
                        stringResource(R.string.r2e_new_error),
                        stringResource(R.string.r2e_error_hint),
                        stringResource(R.string.r2e_try_again) to { load.load(force = true) },
                    )
                }
            }
            FeedView.UNAVAILABLE -> {
                { EmptyState(Icons.Rounded.Extension, stringResource(R.string.r2e_unavailable), stringResource(R.string.r2e_unavailable_hint)) }
            }
            FeedView.EMPTY -> {
                { EmptyState(Icons.Rounded.NewReleases, stringResource(R.string.r2e_new_empty), stringResource(R.string.r2e_new_empty_hint)) }
            }
            else -> null
        },
    ) {
        when (view) {
            FeedView.LOADING -> loading()
            FeedView.LIST -> {
                val now = System.currentTimeMillis()
                for ((showKey, eps) in s?.newByShow.orEmpty()) {
                    if (eps.isEmpty()) continue
                    val name = eps.first().showName
                    header("$name · ${context.resources.getQuantityString(R.plurals.r2e_new_count, eps.size, eps.size)}", key = showKey)
                    group(key = showKey) {
                        for (ep in eps) {
                            // Hide spoilers: the episode's own picture can give it away; the show's backdrop can't.
                            val still = ep.still?.takeIf { !hideSpoilers && it.isNotBlank() } ?: TitleArt.backdrop(ep.showKey)
                            entry(
                                key = ep.videoId,
                                title = EpisodePages.episodeLine(context, ep, hideSpoilers),
                                subtitle = AnnotatedString(EpisodePages.outText(context, ep.releasedMs, now)),
                                leading = {
                                    // The glow in the show's colour (read from the show's art, never
                                    // an episode's picture). Never the page's palette: that is
                                    // EpisodePageRoot's one, known before the page composes (round 2
                                    // critics: two palettes on one page).
                                    ListPicture(
                                        still, wide = true, fallback = Icons.Rounded.Movie,
                                        glowKey = PaletteStore.keyFor(ep.showKey),
                                        glowPoster = ep.poster,
                                        glowBackdrop = TitleArt.backdrop(ep.showKey),
                                    )
                                },
                                maxLines = 1,
                                // The text centred on the still (as History, Downloads and Coming up).
                                verticalAlignment = Alignment.CenterVertically,
                                menu = {
                                    listOf(
                                        MenuAction(context.getString(R.string.r2e_mark_seen), Icons.Rounded.Done) {
                                            markSeen(activity, host, feed, ep.showKey)
                                        },
                                        MenuAction(context.getString(R.string.r2e_go_to_show), LumoraIcons.info) {
                                            EpisodePages.openShow(activity, playlistId, ep, null)
                                        },
                                    )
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

/** The show's new episodes stop being new, with Undo. */
private fun markSeen(activity: AppCompatActivity, host: SettingsHost, feed: EpisodeFeed, showKey: String) {
    val keys = feed.newEpisodeKeys(showKey)
    if (keys.isEmpty()) return
    feed.markSeen(showKey)
    host.snack(activity.getString(R.string.r2e_marked_seen), activity.getString(R.string.undo)) { feed.unmarkSeen(keys) }
}

/** Every new episode stops being new, with Undo. */
private fun markAllSeen(activity: AppCompatActivity, host: SettingsHost, feed: EpisodeFeed) {
    val keys = feed.newEpisodeKeys()
    if (keys.isEmpty()) return
    feed.markAllSeen()
    host.snack(activity.getString(R.string.r2e_marked_seen), activity.getString(R.string.undo)) { feed.unmarkSeen(keys) }
}
