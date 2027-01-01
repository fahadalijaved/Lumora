@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleCoroutineScope
import com.fahadali.lumora.ui.library.label
import com.fahadali.lumora.data.ListState
import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.app
import com.fahadali.lumora.data.DismissSnapshot
import com.fahadali.lumora.data.NextEpisode
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.details.DetailsActivity
import com.fahadali.lumora.ui.guide.GuideActivity
import com.fahadali.lumora.ui.m3e.components.ActionItem
import com.fahadali.lumora.ui.m3e.components.LumoraActionSheet
import com.fahadali.lumora.ui.m3e.components.LumoraLitMenu
import com.fahadali.lumora.ui.m3e.components.LumoraSheetTitle
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraMenuEntry
import com.fahadali.lumora.ui.m3e.components.LumoraOverlay
import com.fahadali.lumora.ui.m3e.components.LumoraSheetBottom
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.rememberArt
import com.fahadali.lumora.ui.m3e.LumoraLightTheme
import com.fahadali.lumora.ui.m3e.LumoraTitleTheme
import com.fahadali.lumora.ui.lumen.PaletteStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Long-press menu for any poster / card / channel: the quick actions people reach for without
 * opening a page (play, details, favourite, start over, mark as watched, download, remove from
 * Continue watching, guide).
 *
 * Material 3 Expressive (M3E round W1): with an anchor, an M3E menu (expressive group and item
 * shapes, a Material Symbol per action) at the anchor's STILL spot, read once at the press, so a
 * carousel or a row that keeps moving never drags it along; without one, a modal bottom sheet of
 * the same actions, its last row clear of the gesture bar ([LumoraSheetBottom]). Both go through [LumoraOverlay] and hold lambdas, so, like the PopupMenu /
 * AlertDialog they replace, they close on a fold and are never restored.
 */
object ItemActions {

    /**
     * One action of a menu: its label, its Material Symbol (null: none of its own), what it does.
     * [newGroup]: it starts a group of its own (the host's extras end there, Remove is apart).
     */
    @Immutable
    class Entry(val label: CharSequence, val icon: ImageVector?, val newGroup: Boolean = false, val run: () -> Unit)

    /**
     * A poster's / channel's menu. [extra]: the host's own actions, listed first (Search's
     * "Versions (3)").
     */
    fun forChannel(
        context: Context,
        scope: LifecycleCoroutineScope,
        ch: ChannelEntity,
        anchor: View? = null,
        extra: List<Pair<CharSequence, () -> Unit>> = emptyList(),
    ) {
        scope.launch {
            val title = if (ch.kind == Kind.LIVE) ch.name else Titles.clean(ch.name)
            val own = extra.map { (label, run) -> Entry(label, iconFor(context, label), run = run) }
            val actions = channelEntries(context, ch)
            show(
                context, title, own + actions.mapIndexed { i, e -> if (i == 0 && own.isNotEmpty()) e.apart() else e }, anchor,
                SheetArt(PaletteStore.keyFor(ch.url), ch.logo, wide = ch.kind == Kind.LIVE),
            )
        }
    }

    /**
     * [forChannel]'s actions, for a page that shows its own menu (an M3 dropdown at the item in a
     * Compose page): Watch / TV guide / Backup channel (live), Play and Mark watched (films), Details,
     * My List / Favourites.
     */
    @Suppress("UNUSED_PARAMETER") // [scope]: kept for the pages that call it (the backup picker no longer needs it).
    suspend fun channelActions(context: Context, scope: LifecycleCoroutineScope, ch: ChannelEntity): List<Pair<String, () -> Unit>> =
        channelEntries(context, ch).map { it.label.toString() to it.run }

    /** [channelActions] with each action's symbol. */
    private suspend fun channelEntries(context: Context, ch: ChannelEntity): List<Entry> {
        val fav = context.app.repository.isFavorite(ch.playlistId, ch.url)
        val actions = buildList<Triple<Int, ImageVector?, () -> Unit>> {
            if (ch.kind == Kind.LIVE) {
                add(Triple(R.string.action_watch, LumoraIcons.Menu.play) { Navigator.open(context, ch) })
                if (ch.tvgId != null || ch.streamId != null) {
                    add(Triple(R.string.tv_guide, LumoraIcons.Menu.guide) { context.startActivity(GuideActivity.intent(context, ch.id)) })
                }
                // Where the player goes by itself when this one freezes (LiveRescue): a picker that
                // survives a fold, built from the channel's own fields.
                if (ch.id > 0) add(Triple(R.string.backup_channel, BACKUP_ICON) { BackupChannelDialog.show(context, ch) })
                if (ch.id > 0) {
                    add(Triple(R.string.channel_rename, LumoraIcons.Menu.rename) { ChannelNameDialog.show(context, ch) })
                    add(Triple(R.string.channel_hide, LumoraIcons.Menu.hide) {
                        val prefs = context.app.categoryPrefs
                        prefs.setHidden(ch.playlistId, com.fahadali.lumora.data.CategoryPrefs.ONE, ch.url, true)
                        Hud.show(context, context.getString(R.string.channel_hidden, ch.name), context.getString(R.string.undo)) {
                            prefs.setHidden(ch.playlistId, com.fahadali.lumora.data.CategoryPrefs.ONE, ch.url, false)
                        }
                    })
                }
            } else {
                if (ch.kind == Kind.MOVIE) add(Triple(R.string.play, LumoraIcons.Menu.play) { playMovie(context, ch) })
                // Watched / not, without opening the page (Nuvio has it on every poster).
                if (ch.kind == Kind.MOVIE) {
                    val ticks = context.app.watchedFor(ch.playlistId)
                    val seen = ticks.isWatched(ch.url)
                    add(Triple(if (seen) R.string.mark_unwatched else R.string.mark_watched, if (seen) UNWATCHED_ICON else LumoraIcons.Menu.check) {
                        ticks.set(ch.url, !seen)
                        Hud.show(context, if (seen) R.string.mark_unwatched_done else R.string.mark_watched_done)
                    })
                }
                // The title's page.
                if (ch.streamId != null) add(Triple(R.string.action_details, LumoraIcons.Menu.info) { Navigator.open(context, ch) })
            }
            // Films and series are in My List (the name Details and the hero use); live channels
            // keep Favorites and the star.
            val myList = ch.kind != Kind.LIVE
            val (label, icon) = when {
                myList && fav -> R.string.r1_lib_remove_my_list to LumoraIcons.Menu.inMyList
                myList -> R.string.r1_lib_add_my_list to LumoraIcons.Menu.myList
                fav -> R.string.remove_favorite to LumoraIcons.Menu.unfavourite
                else -> R.string.add_favorite to LumoraIcons.Menu.favourite
            }
            add(Triple(label, icon) { toggleMyList(context, ch, was = fav) })
        }
        val own = actions.map { (label, icon, run) -> Entry(context.getString(label), icon, run = run) }
        if (ch.kind == Kind.LIVE || !fav) return own
        return own + Entry(context.getString(R.string.list_state_move), LumoraIcons.Menu.reorder) { pickListState(context, ch) }
    }

    /** My List's states to put [ch] into; the one it is in is ticked. */
    private fun pickListState(context: Context, ch: ChannelEntity) {
        val app = context.app
        app.appScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            val now = app.repository.observeListStates(ch.playlistId).first()[ch.url]
            val states = ListState.entries.map { state ->
                val name = context.getString(state.label)
                Entry(name, if (state == now) LumoraIcons.Menu.check else null) {
                    if (state != now) app.appScope.launch {
                        quietly("list state") { app.repository.setListState(ch, state) }
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { Hud.show(context, context.getString(R.string.list_state_moved, name)) }
                    }
                }
            }
            show(context, Titles.clean(ch.name), states, null, SheetArt(PaletteStore.keyFor(ch.url), ch.logo, wide = false))
        }
    }

    /**
     * In or out of My List (films, series) / favourites (live channels) at once, with Undo both
     * ways. [was]: whether it is in now. The change runs on the app's scope (it pushes to the
     * Stremio Library), so leaving the page right after doesn't cancel it. Undo waits for it, then
     * looks again: the title's page or another tap may already have put it back as it [was] (the
     * hero's pattern), and then there is nothing to undo.
     */
    fun toggleMyList(context: Context, ch: ChannelEntity, was: Boolean) {
        val app = context.app
        val repo = app.repository
        val myList = ch.kind != Kind.LIVE
        val change = app.appScope.launch { quietly("favourite") { repo.setFavorite(ch.playlistId, ch.url, !was, ch) } }
        val text = when {
            myList && was -> R.string.r1_lib_removed_my_list
            myList -> R.string.r1_lib_added_my_list
            was -> R.string.removed_favorite
            else -> R.string.added_favorite
        }
        Hud.show(context, context.getString(text), context.getString(R.string.undo)) {
            app.appScope.launch {
                change.join()
                quietly("favourite undo") {
                    if (repo.isFavorite(ch.playlistId, ch.url) != was) repo.setFavorite(ch.playlistId, ch.url, was, ch)
                }
            }
        }
    }

    /** [p] into the Dropped list, with Undo (its menu, and the swipe in Your titles). */
    fun drop(context: Context, p: WatchProgressEntity) {
        val app = context.app
        val repo = app.repository
        val name = ResumeLabels.of(context, p).title
        val dropping = app.appScope.async { quietly("drop") { repo.drop(p, name) } }
        Hud.show(context, context.getString(R.string.hub_drop_done, name), context.getString(R.string.undo)) {
            app.appScope.launch { dropping.await()?.let { s -> quietly("undo drop") { repo.undoDrop(s) } } }
        }
    }

    /** Fire-and-forget work on the app's scope: a failure is logged, never a crash (cancellation still cancels). */
    private suspend fun <T> quietly(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w(TAG, "$what failed", e)
        null
    }

    private const val TAG = "Lumora-ItemActions"

    /** MetaHub's show poster (what Cinemeta's catalogs link, so usually cached from a Home row). */
    private const val METAHUB_POSTER = "https://images.metahub.space/poster/small/"

    /**
     * A Continue-watching card's / row's menu (Home, Library), in this order: Resume ("Play" for an
     * Up next entry, nothing played yet), Mark as watched, Start over (not for Up next), Download
     * (Stremio films and episodes), Details / Go to show (a Stremio title always; an IPTV one when
     * its page can be found), Remove.
     */
    fun forResume(context: Context, scope: LifecycleCoroutineScope, p: WatchProgressEntity, anchor: android.view.View? = null) {
        scope.launch {
            show(context, ResumeLabels.of(context, p).title, resumeEntries(context, scope, p), anchor, SheetArt(PaletteStore.keyFor(p.url), p.poster))
        }
    }

    /**
     * [forResume]'s actions, for a page that shows its own menu (an M3 dropdown at the card in a
     * Compose page), in the same order.
     */
    suspend fun resumeActions(context: Context, scope: LifecycleCoroutineScope, p: WatchProgressEntity): List<Pair<String, () -> Unit>> =
        resumeEntries(context, scope, p).map { it.label.toString() to it.run }

    /** [resumeActions] with each action's symbol; Remove is a group of its own. */
    private suspend fun resumeEntries(context: Context, scope: LifecycleCoroutineScope, p: WatchProgressEntity): List<Entry> {
        val repo = context.app.repository
        val upNext = p.durationMs <= 0L
        val key = Stremio.parseKey(p.url)
        val episode = isEpisode(p)
        val activity = activityOf(context)
        // A Stremio title always has a page (openDetails builds one); an IPTV entry only when its
        // row is found again (a plain M3U film has none: the page would only say so and close).
        val hasPage = p.detailsChannelId != null || key != null || quietly("details row") {
            repo.findChannel(-1, p.playlistId.takeIf { it > 0 }, p.url, p.subtitle?.substringBefore(" · ")?.trim())
        }?.streamId != null
        return buildList<Entry> {
            add(Entry(context.getString(if (upNext) R.string.play else R.string.action_resume), LumoraIcons.Menu.play) { Navigator.resume(context, p) })
            add(Entry(context.getString(R.string.mark_watched), LumoraIcons.Menu.check) { markWatched(context, p) })
            if (!upNext) add(Entry(context.getString(R.string.start_over), START_OVER_ICON) {
                scope.launch {
                    repo.saveProgress(p.playlistId, p.url, 0, 0) // clears it
                    Navigator.resume(context, p.copy(positionMs = 0))
                }
            })
            // Stremio only: an IPTV download needs the provider's own link and agent (Details has it).
            val downloadable = key != null && (key.first == Stremio.TYPE_MOVIE || (key.first == Stremio.TYPE_SERIES && episode))
            if (downloadable && activity != null) add(Entry(context.getString(R.string.download), LumoraIcons.Menu.download) {
                download(activity, scope, p, key!!.first, key.second)
            })
            if (hasPage) add(Entry(context.getString(if (episode) R.string.r2k_go_to_show else R.string.action_details), LumoraIcons.Menu.info) { openDetails(context, p) })
            add(Entry(context.getString(R.string.hub_drop), DROP_ICON, newGroup = true) { drop(context, p) })
            add(Entry(context.getString(R.string.action_remove_continue), LumoraIcons.Menu.remove) {
                // B12: a removal that sticks. Every resume point of the show goes (not only the newest
                // episode's, or an older one took its place), the title is remembered as removed so a
                // refresh or the Library pull doesn't bring it back, and the account rewinds it too.
                // On the app's scope: the page may close right after, the Undo may come later.
                val app = context.app
                val removal = app.appScope.async { quietly("dismiss") { repo.dismissContinueWatching(p) } }
                Hud.show(context, context.getString(R.string.removed_continue), context.getString(R.string.undo)) {
                    app.appScope.launch {
                        val snapshot = removal.await() ?: return@launch
                        quietly("undo dismiss") { repo.undoDismiss(snapshot) }
                    }
                }
            })
        }
    }

    /**
     * The title page for a resume point. With its row known: that row's page. A Stremio episode
     * without one: its SHOW (the episode's key cut to the show's, the show's name and poster), a
     * page that fills in from the meta; passing the episode's own key built a nameless "series"
     * keyed by the episode. A Stremio film: its own key. IPTV: found again by link / series name.
     */
    fun openDetails(context: Context, p: WatchProgressEntity) {
        val key = Stremio.parseKey(p.url)
        if (p.detailsChannelId != null || key == null) {
            openRowDetails(context, p)
            return
        }
        val (type, id) = key
        val series = type == Stremio.TYPE_SERIES
        val showId = if (series) Stremio.showIdOf(id) else id
        val showKey = Stremio.key(type, showId)
        val episode = series && showId != id
        val name = if (episode) ResumeLabels.of(context, p).title else Titles.clean(p.title.orEmpty())
        // An episode's picture is its still: the show's own poster where MetaHub has it.
        val poster = if (episode) com.fahadali.lumora.data.stremio.TitleArt.imdbId(showKey)?.let { "$METAHUB_POSTER$it/img" } ?: p.poster
        else p.poster
        val ch = ChannelEntity(
            id = -1, playlistId = ownerOf(context.app, p), position = 0,
            name = name, groupTitle = "", logo = poster, url = showKey,
            kind = if (series) Kind.SERIES else Kind.MOVIE,
        )
        Navigator.open(context, ch)
    }

    /** An IPTV resume point's page (the page finds its row again by id, link or series name). */
    private fun openRowDetails(context: Context, p: WatchProgressEntity) {
        context.startActivity(DetailsActivity.intent(context, p))
    }

    /**
     * Mark as watched from Continue watching, on the app's scope (the page may go, the Undo may come
     * later). A played entry is saved as played to its end: ticked, its resume point gone, the
     * Stremio account told it is finished (so the next Library pull can't bring it back) and
     * Trakt / Simkl too. An Up next entry is ticked and cleared. An episode's next aired one takes
     * its place as Up next (unless it is already started or seen); a show with nothing after it
     * just leaves the row. Undo puts everything back. Offline it still ticks and clears, quietly.
     */
    private fun markWatched(context: Context, p: WatchProgressEntity) {
        val app = context.app
        val repo = app.repository
        val owner = ownerOf(app, p)
        val row = p.copy(playlistId = owner)
        val ticks = app.watchedFor(owner)
        val wasTicked = ticks.isWatched(p.url)
        val upNext = p.durationMs <= 0L
        val episode = isEpisode(p)
        val work = app.appScope.async {
            if (upNext) {
                ticks.set(p.url, true)
                quietly("mark watched") { repo.saveProgress(owner, p.url, 0, 0) }
            } else {
                // A tick by hand: no watch-history entry (Undo couldn't take it back).
                quietly("mark watched") { repo.saveProgress(owner, p.url, p.durationMs, p.durationMs, row, recordFinish = false) }
                // saveProgress ticks it on the way; again in case it stopped half way.
                ticks.set(p.url, true)
            }
            if (!episode) return@async null
            // The next one not seen yet (E5 already ticked: E6).
            val next = NextEpisode.after(app, row, skip = { ticks.isWatched(it) }) ?: return@async null
            // Already started (a resume point of its own): it stays as it is.
            if (quietly("next progress") { repo.progressFor(owner, next.url) } != null) return@async null
            quietly("up next") { repo.saveUpNext(next) } ?: return@async null
            next
        }
        Hud.show(context, context.getString(R.string.mark_watched_done), context.getString(R.string.undo)) {
            app.appScope.launch {
                val added = try {
                    work.await()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                quietly("undo mark watched") {
                    if (!wasTicked) ticks.set(p.url, false)
                    added?.let { repo.saveProgress(owner, it.url, 0, 0) } // the Up next row it added
                    if (upNext) repo.restoreProgress(row)
                    // The resume point back as it was, and (Stremio, sync on) its place sent to the
                    // account again: dismissal's Undo does exactly that.
                    else repo.undoDismiss(DismissSnapshot(owner, listOf(row), emptyMap()))
                }
            }
        }
    }

    /**
     * Download from Continue watching (Stremio): the sources list in download mode, and the pick
     * queued under the same names Details gives it ("Show · S1 · E3" over "3. Title"), so the
     * Downloads page groups it with the show.
     */
    private fun download(activity: AppCompatActivity, scope: LifecycleCoroutineScope, p: WatchProgressEntity, type: String, id: String) {
        val app = activity.app
        val owner = ownerOf(app, p)
        val look = ResumeLabels.of(activity, p)
        val ep = ResumeLabels.episode(p)
        scope.launch {
            val showPoster = if (ep == null) null else quietly("show row") { p.detailsChannelId?.let { app.repository.getChannel(it) } }?.logo
                ?: com.fahadali.lumora.data.stremio.TitleArt.imdbId(p.url)?.let { "$METAHUB_POSTER$it/img" }
            val short = ep?.let { (s, e) ->
                if (s > 0) activity.getString(R.string.episode_short, s, e) else activity.getString(R.string.episode_only, e)
            }
            val name = Titles.clean(look.title)
            val title = if (short != null) "$name · $short" else name
            val subtitle = if (short != null) p.title?.takeIf { it.isNotBlank() && it != short } else null
            val poster = showPoster ?: p.poster
            com.fahadali.lumora.ui.stremio.SourcesSheet.show(
                activity, activity.getString(R.string.download_title, title), type, id,
                repo = app.stremioFor(owner),
                downloadMode = true,
            ) { s ->
                // Progress + "Downloaded" notifications need it.
                activity.ensureNotificationPermission()
                val result = app.downloads.enqueueResult(
                    com.fahadali.lumora.data.download.DownloadItem.of(s, title, subtitle, poster, p.url, owner, p.detailsChannelId),
                )
                // Honest words (W6-POLISH): added, downloading again, already downloading / downloaded.
                val n = com.fahadali.lumora.ui.details.DownloadFaceRules.notice(result)
                if (!n.view) Hud.show(activity, n.text)
                else Hud.show(activity, activity.getString(n.text), activity.getString(R.string.view)) {
                    activity.startActivity(com.fahadali.lumora.ui.downloads.DownloadsActivity.intent(activity))
                }
            }
        }
    }

    /** An episode's resume point (Stremio or Xtream), not a film's or a whole show's. */
    private fun isEpisode(p: WatchProgressEntity): Boolean {
        Stremio.parseKey(p.url)?.let { (type, id) -> return type == Stremio.TYPE_SERIES && Stremio.showIdOf(id) != id }
        return ResumeLabels.episode(p) != null || "/series/" in p.url
    }

    /** The entry's profile, else the one in use (a resume point's playlistId is 0 when not known). */
    private fun ownerOf(app: LumoraApp, p: WatchProgressEntity): Long =
        p.playlistId.takeIf { it > 0 }
            ?: app.settings.activePlaylistId.takeIf { it > 0 }
            ?: app.stremioProfiles.lastProfile.coerceAtLeast(0)

    private fun activityOf(context: Context): AppCompatActivity? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is AppCompatActivity) return c
            c = c.baseContext
        }
        return null
    }

    private fun playMovie(context: Context, ch: ChannelEntity) {
        context.startActivity(
            PlayerActivity.queueIntent(
                context, ch.playlistId,
                listOf(PlayerActivity.QueueItem(ch.name, ch.groupTitle, ch.url, ch.logo, ch.id)), 0,
            )
        )
    }

    /**
     * A menu at [anchor]'s still spot (for menus of one or two actions, e.g. Play's long-press, a
     * category's Pin / Hide). Actions Lumora has a symbol for get it.
     */
    fun menuAt(context: Context, anchor: View, actions: List<Pair<Int, () -> Unit>>) =
        show(context, "", actions.map { (label, run) -> Entry(context.getString(label), iconOf(label), run = run) }, anchor)

    /** [menuAt] with labels of the host's own ("Versions (3)", a person's name). */
    fun menuAtLabels(context: Context, anchor: View, actions: List<Pair<CharSequence, () -> Unit>>) =
        show(context, "", actions.map { (label, run) -> Entry(label, iconFor(context, label), run = run) }, anchor)

    /**
     * The symbol Lumora draws for an action label ("Play", "Mark watched", "Pin to top"...), null for
     * labels of a host's own. For Compose pages that show [channelActions] / [resumeActions] in a
     * menu of their own and want the same symbols. A label that is not one of Lumora's own but says
     * one of its actions ("Mark as watched", "Hide this title") gets that action's symbol
     * ([byMeaning]), so a menu mixing both has no ragged gap in its icon column.
     */
    fun iconFor(context: Context, label: CharSequence): ImageVector? {
        val text = label.toString()
        return ICONS.firstOrNull { (res, _) -> context.getString(res) == text }?.second?.invoke() ?: byMeaning(text)
    }

    /**
     * [iconFor] as a lookup built once (each label read from the resources one time), for a menu
     * that asks for every row's symbol while it is composed (StillMenu's `iconOf`).
     */
    fun iconLookup(context: Context): (String) -> ImageVector? {
        val byLabel = HashMap<String, () -> ImageVector>(ICONS.size * 2)
        for ((res, icon) in ICONS) byLabel.putIfAbsent(context.getString(res), icon)
        return { label -> byLabel[label]?.invoke() ?: byMeaning(label) }
    }

    /**
     * The symbol for a label of a host's own that names one of Lumora's actions by its words (whole
     * words, case-blind): "Mark as watched", "Hide this title", "Remove from My List". Null for
     * anything else (a person's name): those rows keep the blank of the icon's size. A host's
     * "Versions (3)" / "Sources" row gets the stack symbol, so it reads as a menu action, not a
     * stray pill with an empty icon gap (round 3 critics).
     */
    @VisibleForTesting
    internal fun byMeaning(label: String): ImageVector? {
        val words = label.lowercase().split(NON_LETTERS).filter { it.isNotEmpty() }.toSet()
        if (words.isEmpty()) return null
        fun has(vararg w: String) = w.any { it in words }
        return when {
            has("unwatched", "unseen") -> UNWATCHED_ICON
            has("watched", "seen") -> LumoraIcons.Menu.check
            has("unhide") -> SHOW_ICON
            has("hide") -> HIDE_ICON
            has("unpin", "pin") -> LumoraIcons.Menu.pin
            has("list") && has("remove") -> LumoraIcons.Menu.inMyList
            has("list") && has("add") -> LumoraIcons.Menu.myList
            has("unfavourite", "unfavorite") -> LumoraIcons.Menu.unfavourite
            has("favourite", "favorite", "favourites", "favorites") ->
                if (has("remove")) LumoraIcons.Menu.unfavourite else LumoraIcons.Menu.favourite
            has("version", "versions", "sources") -> VERSIONS_ICON
            has("download") -> LumoraIcons.Menu.download
            has("details", "info") -> LumoraIcons.Menu.info
            has("guide") -> LumoraIcons.Menu.guide
            has("restart") || (has("start") && has("over")) -> START_OVER_ICON
            has("play", "resume", "watch") -> LumoraIcons.Menu.play
            has("remove", "delete") -> LumoraIcons.Menu.remove
            else -> null
        }
    }

    private val NON_LETTERS = Regex("[^\\p{L}]+")

    private fun iconOf(@StringRes label: Int): ImageVector? = ICONS.firstOrNull { it.first == label }?.second?.invoke()

    /** Every action label Lumora's menus use, with its symbol (LumoraIcons where the kit has the meaning). */
    private val ICONS: List<Pair<Int, () -> ImageVector>> = listOf(
        R.string.action_watch to { LumoraIcons.Menu.play },
        R.string.play to { LumoraIcons.Menu.play },
        R.string.action_resume to { LumoraIcons.Menu.play },
        R.string.tv_guide to { LumoraIcons.Menu.guide },
        R.string.backup_channel to { BACKUP_ICON },
        R.string.channel_rename to { LumoraIcons.Menu.rename },
        R.string.channel_hide to { LumoraIcons.Menu.hide },
        R.string.hub_drop to { DROP_ICON },
        R.string.mark_watched to { LumoraIcons.Menu.check },
        R.string.mark_unwatched to { UNWATCHED_ICON },
        R.string.start_over to { START_OVER_ICON },
        R.string.download to { LumoraIcons.Menu.download },
        R.string.action_details to { LumoraIcons.Menu.info },
        R.string.r2k_go_to_show to { LumoraIcons.Menu.info },
        R.string.r1_lib_add_my_list to { LumoraIcons.Menu.myList },
        R.string.r1_lib_remove_my_list to { LumoraIcons.Menu.inMyList },
        R.string.add_favorite to { LumoraIcons.Menu.favourite },
        R.string.remove_favorite to { LumoraIcons.Menu.unfavourite },
        R.string.action_remove_continue to { LumoraIcons.Menu.remove },
        R.string.category_pin to { LumoraIcons.Menu.pin },
        R.string.category_unpin to { LumoraIcons.Menu.pin },
        R.string.category_hide to { HIDE_ICON },
        R.string.category_show to { SHOW_ICON },
        R.string.r2h_row_hide to { HIDE_ICON },
        R.string.not_for_me to { androidx.compose.material.icons.Icons.Outlined.ThumbDown },
        R.string.edit_rows to { LumoraIcons.Menu.reorder },
        R.string.event_watch_feeds to { FEEDS_ICON },
        // Coming up's episode cards (Library, the calendar): the same bells as the calendar's menu.
        R.string.r2e_remind_me to { REMIND_ICON },
        R.string.r2e_cancel_reminder to { REMIND_OFF_ICON },
        R.string.r2e_go_to_show to { LumoraIcons.Menu.info },
        R.string.r2e_mark_seen to { LumoraIcons.Menu.check },
    )

    // Every menu glyph is the kit's menu set (LumoraIcons.Menu): ONE line style, 24dp (W3-POLISH-A).
    private val BACKUP_ICON: ImageVector get() = LumoraIcons.Menu.backup
    private val UNWATCHED_ICON: ImageVector get() = LumoraIcons.Menu.unwatched
    private val START_OVER_ICON: ImageVector get() = LumoraIcons.Menu.startOver
    private val DROP_ICON get() = androidx.compose.material.icons.Icons.Rounded.VisibilityOff
    private val HIDE_ICON: ImageVector get() = LumoraIcons.Menu.hide
    private val SHOW_ICON: ImageVector get() = LumoraIcons.Menu.show
    private val FEEDS_ICON: ImageVector get() = LumoraIcons.Menu.feeds
    private val REMIND_ICON: ImageVector get() = LumoraIcons.Menu.remind
    private val REMIND_OFF_ICON: ImageVector get() = LumoraIcons.Menu.remindOff
    private val VERSIONS_ICON: ImageVector get() = androidx.compose.material.icons.Icons.Outlined.Layers

    /**
     * The title a sheet is for: its palette [key] (PaletteStore.keyFor: an episode is its show) and
     * its [poster] (a channel's logo when [wide]), for the sheet's header.
     */
    @Immutable
    internal class SheetArt(val key: String, val poster: String?, val wide: Boolean = false)

    /** [this] starting a group of its own. */
    private fun Entry.apart() = Entry(label, icon, newGroup = true, run = run)

    /** The menu up now (its labels and actions, in order), for the screen tests. */
    @VisibleForTesting
    internal var lastShown: List<Entry> = emptyList()
        private set

    /**
     * The menu: at a still copy of [anchor]'s spot (an M3E menu), or, without an anchor on screen,
     * a sheet of the actions under [title]. One at a time (a new one replaces the one up).
     */
    private fun show(context: Context, title: CharSequence, actions: List<Entry>, anchor: View?, art: SheetArt? = null) {
        if (actions.isEmpty()) return
        anchor?.let { Motion.longPress(it) }
        val activity = anchor?.context?.let(::activityOf) ?: activityOf(context) ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        val groups = groupsOf(actions)
        lastShown = actions
        // Anchor to a still copy of the item's spot, not the item itself: posters live in rows and
        // carousels that keep moving (hero auto-advance, parallax, scroll), and a menu attached to a
        // moving view slides around with it.
        val spot = anchor?.takeIf { it.isAttachedToWindow && it.width > 0 && it.height > 0 }?.let { spotOf(activity, it) }
        // Watched (weakly) only to learn when the item leaves the pressed spot; the menu never follows it.
        val watched = if (spot != null) java.lang.ref.WeakReference(anchor) else null
        LumoraOverlay.show(activity, LumoraOverlay.MENU_TAG) { close ->
            // The actions hold the page: let go of them with the menu.
            DisposableEffect(Unit) { onDispose { if (lastShown === actions) lastShown = emptyList() } }
            if (spot != null) {
                ActionMenu(spot, LumoraOverlay.visiblePart(activity, spot), groups, close) { onMoved ->
                    val v = watched?.get() ?: run { onMoved(); return@ActionMenu {} }
                    LumoraOverlay.watchSpot(v, spot, { if (v.isAttachedToWindow && v.isShown) spotOf(activity, v) else null }, onMoved)
                }
            } else {
                ActionSheet(title.toString(), groups, close, art)
            }
        }
    }

    /** [actions] cut where an entry starts a group of its own. */
    private fun groupsOf(actions: List<Entry>): List<List<Entry>> {
        val out = ArrayList<MutableList<Entry>>()
        for (e in actions) {
            if (out.isEmpty() || e.newGroup) out += ArrayList<Entry>()
            out.last() += e
        }
        return out.filter { it.isNotEmpty() }
    }

    /**
     * [anchor]'s box in the overlay's pixels (the activity's content view), read now. From the
     * screen, so an anchor in a window of its own still lands where it is seen.
     */
    private fun spotOf(activity: Activity, anchor: View): Rect? {
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return null
        val a = IntArray(2).also { anchor.getLocationOnScreen(it) }
        val r = IntArray(2).also { root.getLocationOnScreen(it) }
        val left = a[0] - r[0]
        val top = a[1] - r[1]
        return Rect(left, top, left + anchor.width, top + anchor.height)
    }
}

/**
 * The M3E menu at a still [anchor] box (overlay pixels): the kit's [LumoraLitMenu], the one
 * long-press menu of the app (the kit's menuAt shows the same): the page dims under it, the pressed
 * item left lit until it leaves its spot ([watch]), the menu placed from the item's visible part
 * ([menuAnchor]: below it, or above when there's no room), so it never covers its item.
 */
@Composable
private fun ActionMenu(
    anchor: Rect,
    menuAnchor: Rect,
    groups: List<List<ItemActions.Entry>>,
    close: () -> Unit,
    watch: (onMoved: () -> Unit) -> () -> Unit,
) {
    val entries = remember(groups) { groups.map { g -> g.map { e -> LumoraMenuEntry(e.label, e.icon, e.run) } } }
    LumoraLitMenu(anchor, entries, close, menuAnchor = menuAnchor, watch = watch)
}

/**
 * The actions without an anchor on screen (a key press, a row that has gone): the kit's action
 * sheet ([LumoraActionSheet]: its raised sheet, scrim, segmented rows one tone up and foot, as
 * ChoiceSheet) of the actions in groups, under the item's header (its poster with Lumora's glow,
 * its [title] as the kit's sheet title). The sheet wears the title's palette (LumoraTitleTheme:
 * PaletteStore's memory at once, else Coil's cache, never a fetch), so its surface and its rows are
 * the title's colour, as the title page is. While that palette is not known (or the title has
 * none), it keeps Lumora light ([LumoraLightTheme]: the overlay's amber, as the long-press menu
 * wears), never the host's hue-free graphite (menus_sheet, round 2 critics). One structure either
 * way, so the sheet keeps its state when the colours arrive. A tap slides it away, then runs the action.
 */
@Composable
private fun ActionSheet(title: String, groups: List<List<ItemActions.Entry>>, close: () -> Unit, art: ItemActions.SheetArt?) {
    val context = LocalContext.current
    var palette by remember(art?.key) { mutableStateOf(art?.key?.let { PaletteStore.cached(it) }) }
    if (art != null) {
        LaunchedEffect(art.key) {
            if (palette == null) PaletteStore.of(context, art.key, null, art.poster)?.let { palette = it }
        }
    }
    val actions = remember(groups) {
        groups.map { g -> g.map { e -> ActionItem(e.icon, e.label.toString(), run = e.run) } }
    }
    val header: (@Composable () -> Unit)? = if (title.isNotBlank() || art?.poster != null) {
        { SheetHeader(title, art) }
    } else {
        null
    }
    LumoraTitleTheme(palette) {
        LumoraLightTheme { LumoraActionSheet(groups = actions, onDismiss = close, header = header) }
    }
}

/**
 * The sheet's header: the title's poster (2:3; a channel's logo in a square, fitted) lit with
 * Lumora's glow in the title's colour, and its name ([LumoraSheetTitle]). No poster known: the name alone.
 */
@Composable
private fun SheetHeader(title: String, art: ItemActions.SheetArt?) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val wide = art?.wide == true
    val w = if (wide) 64.dp else 56.dp
    val h = if (wide) 64.dp else 84.dp
    val shape = RoundedCornerShape(12.dp)
    val bmp = art?.poster?.let { rememberArt(it, with(density) { w.roundToPx() }, with(density) { h.roundToPx() }) }
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (art?.poster != null) {
            Box(
                Modifier
                    .size(w, h)
                    .lumoraGlow(shape, selected = true, key = art.key, poster = art.poster)
                    .clip(shape)
                    .background(cs.surfaceContainerHighest),
            ) {
                if (bmp != null) {
                    Image(
                        bmp,
                        contentDescription = null,
                        contentScale = if (wide) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().then(if (wide) Modifier.padding(8.dp) else Modifier),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
        }
        // The kit's sheet title (the header face, as every sheet's and dialog's title).
        if (title.isNotBlank()) LumoraSheetTitle(title, Modifier.weight(1f))
    }
}
