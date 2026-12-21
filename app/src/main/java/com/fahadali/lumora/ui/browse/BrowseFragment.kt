package com.fahadali.lumora.ui.browse

import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.GroupCount
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.epg.EventClusters
import com.fahadali.lumora.multiview.MultiViewActivity
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.channels.ChannelsActivity
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.categoryLabel
import com.fahadali.lumora.ui.common.groupByPrefix
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.BreathingField
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.OwnHeaderPage
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

/**
 * Live TV / Movies / Series categories (IPTV): Events now, Recently watched and Favourites, the
 * Favourites / All card, the pinned categories, then the provider's categories grouped by prefix, and
 * Edit categories. Material 3 Expressive in Compose ([LiveScreen], W1-LIVE); this fragment keeps the
 * page's rules and data and opens every screen a row leads to:
 *
 *  - a category, Favourites / My List or All: the channel list (ChannelsActivity), "See all" on the
 *    Favourites strip too; a channel tile plays it; an event plays its feeds as one channel list;
 *  - long-press: a channel's actions (ItemActions.channelActions), a category's Pin / Hide (with
 *    Undo), an event's "Watch feeds side by side" (Multi-view);
 *  - Edit categories (EditCategoriesActivity); the Guide and Multi-view stay on the shell's chip row.
 *
 * The page draws its own title ([OwnHeaderPage]: the shell hides the SESL header for it). Behind it
 * a STILL breathing field (as Library's: no drift, the title's light without motion) in the palette
 * the page is drawn in; on an expanded screen the field runs on under the navigation rail, which
 * then draws nothing of its own (one surface, no seam). Living art off: the theme's plain surface.
 * The category pages draw no back arrow: the shell strip's back button is theirs.
 */
class BrowseFragment : Fragment(), MainActivity.Section, OwnHeaderPage {

    /** One emission of everything the page is built from. */
    private data class Data(
        val playlist: PlaylistEntity,
        val groups: List<GroupCount>,
        val allGroups: List<GroupCount>,
        val favorites: Int,
        val recent: List<ChannelEntity>,
        val favoriteRow: List<ChannelEntity>,
        val events: List<EventClusters.Event>,
    )

    private val shell get() = requireActivity() as MainActivity
    private val kind by lazy { requireArguments().getString(ARG_KIND) ?: Kind.LIVE }
    private val ui by lazy { LiveUi(kind) }

    /** On screen (a shown section): Events now is only looked up then. */
    private val onScreen = MutableStateFlow(true)

    /** The last Events now and when they were looked up: a page shown again shows them at once. */
    private var events: List<EventClusters.Event> = emptyList()
    private var eventsAt = 0L
    /** Whose they are: the playlist and its guide's age (a new guide looks them up again at once). */
    private var eventsFor: Pair<Long, Long?>? = null

    /** Lumora: the last title palette the activity's LumenHost showed (not the system one, not ours). */
    private var lastArt: ArtPalette? = null

    /** Live TV: the palette of the channel watched last (its logo, from Coil's cache only), and whose. */
    private var channelArt: ArtPalette? = null
    private var channelArtFor: String? = null

    /** The still field behind the page (Living art on); null without a view. */
    private var field: BreathingField? = null

    /** The palette the page is drawn in (CategoryPagesTheme's), the field's colour. */
    private var fieldPalette: ArtPalette? = null

    private val host = object : LiveHost {
        override fun open(row: LiveRow) = openRow(row)

        override fun openChannel(ch: ChannelEntity, favorites: Boolean) {
            Navigator.open(requireContext(), ch, favoritesOnly = favorites)
        }

        override fun seeAllFavorites() {
            val pid = shell.activePlaylist.value?.id ?: return
            startActivity(ChannelsActivity.intent(requireContext(), pid, kind, favoritesLabel(), favoritesOnly = true))
        }

        override suspend fun channelMenu(ch: ChannelEntity): List<Pair<String, () -> Unit>> {
            if (view == null) return emptyList()
            return try {
                ItemActions.channelActions(requireActivity(), viewLifecycleOwner.lifecycleScope, ch)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "menu of ${ch.name} not built", e)
                emptyList()
            }
        }

        override fun rowMenu(row: LiveRow): List<Pair<String, () -> Unit>> = menuOf(row)

        override fun messageAction(what: Int) = onMessageAction(what)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val root = FieldFrame(ctx)
        field = BreathingField(ctx).also { f ->
            f.still = true
            f.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            f.isVisible = LumoraPrefs.livingArt(ctx)
            root.addView(f, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        ui.livingArt = field?.isVisible == true
        ui.onPalette = { p ->
            fieldPalette = p
            showField(animate = true)
        }
        root.addView(ComposeView(ctx).apply {
            // An id of its own: the list's scroll comes back after a fold.
            id = R.id.m3e_live_compose
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { LumoraTheme { LiveScreen(ui, host) } }
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The tab bar's room under the list, worked out here on every layout (padForFloatingBar's
        // rule, read straight into the page; a 0x0 probe view left the list unpadded until a later
        // layout, and the last rows sat under the bar). Never less than the bar's own height.
        // The list is Compose now: the page's nested scroll drives the bar's hider (hide / shrink).
        ui.barHider = shell.floatingBar?.let { FloatingBarHider.of(it) }
        root.viewTreeObserver.addOnGlobalLayoutListener { updateBarPad(root) }
        root.post { updateBarPad(root) }
        // The bar settling, and the room above it changing (the download pill coming or going:
        // FloatingBarHider.extraRoom), lay nothing out by themselves: hear them while attached.
        val barSettled: () -> Unit = { updateBarPad(root) }
        val barHider = ui.barHider
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                barHider?.addSettledListener(barSettled)
            }

            override fun onViewDetachedFromWindow(v: View) {
                barHider?.removeSettledListener(barSettled)
            }
        })
        // Edge to edge: the title sits under the status bar (the insets go on to the page untouched;
        // the listener is the plain root's, never the ComposeView's).
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            ui.topInsetPx = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            insets
        }
        // A section added after the window's insets went out (a category page opened from its tab)
        // gets none until someone asks: ask on attach, so its title never sits under the status bar.
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = ViewCompat.requestApplyInsets(v)
            override fun onViewDetachedFromWindow(v: View) = Unit
        })
        return root
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // isHidden, not isVisible: a section restored after the app was killed has no view yet and
        // isn't "visible" while it may well be the one on screen.
        setOnScreen(!isHidden)
        val repo = requireContext().app.repository
        val settings = requireContext().app.settings
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // The title's line: the playlist in use.
                launch { shell.activePlaylist.collect { p -> ui.subtitle = p?.name } }
                launch {
                    // The last title palette shown anywhere in the activity (Library's rule): the page
                    // keeps the title's colours (its scheme, subheaders, glow) instead of plain grey.
                    LumenHost.of(requireActivity()).palette.collect { p ->
                        if (p.source != ArtPalette.Source.SYSTEM && p !== lastArt && p !== channelArt) {
                            lastArt = p
                            if (!isHidden) showArt(animate = true)
                        }
                    }
                }
                combine(shell.activePlaylist, settings.hideAdultFlow()) { p, hide -> p to hide }
                    .flatMapLatest { (p, hide) ->
                        if (p == null) flowOf<Data?>(null)
                        else combine(
                            repo.observeGroups(p.id, kind, hide),
                            repo.observeAllGroups(p.id, kind, hide),
                            repo.observeFavoriteCount(p.id, kind),
                            strips(p.id),
                            eventsFlow(p),
                        ) { groups, all, fav, (recent, favRow), events ->
                            Data(p, groups, all, fav, recent, favRow, events)
                        }
                    }
                    .combine(shell.refreshing) { d, busy -> d to busy }
                    .collect { (d, busy) ->
                        ui.view = viewOf(d, d != null && d.playlist.id in busy)
                        d?.recent?.firstOrNull()?.let { loadChannelArt(it) }
                    }
            }
        }
    }

    /**
     * Room for the tab bar at the bottom of the list: from the screen's bottom to the bar's top at
     * full size (also while it shrinks to icons or slides away), plus a gap; the gesture bar only,
     * when the bar is off (settings pages). Before the bar is laid out: its least height. Plus what
     * rides above the bar (the download pill while it has something to say,
     * FloatingBarHider.extraRoom, W6-DLVISIBLE), as padForFloatingBar keeps it: the last row stays
     * clear of the pill.
     */
    private fun updateBarPad(root: View) {
        if (!root.isAttachedToWindow) return
        // No inset dispatched to the page yet: the window's own (the title stays under the status bar).
        if (ui.topInsetPx == 0) {
            val status = ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
            if (status > 0) ui.topInsetPx = status
        }
        val d = resources.displayMetrics.density
        val gap = (BAR_GAP_DP * d).toInt()
        val nav = ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val bar = shell.floatingBar
        val extra = bar?.let { FloatingBarHider.of(it).extraRoom } ?: 0
        val want = extra + if (bar == null || bar.visibility != View.VISIBLE) nav + gap else {
            val hider = FloatingBarHider.of(bar)
            val full = maxOf(bar.height, hider.fullHeight)
            if (full == 0) nav + (BAR_MIN_DP * d).toInt() + gap else {
                val loc = IntArray(2)
                val top = root.rootView
                top.getLocationOnScreen(loc)
                val screenBottom = loc[1] + top.height
                bar.getLocationOnScreen(loc)
                val barTop = loc[1] - bar.translationY.toInt() + bar.height - full
                maxOf(screenBottom - barTop, full) + gap
            }
        }
        if (ui.bottomPadPx != want) ui.bottomPadPx = want
    }

    /** Live TV: the channels watched last and the favourites, each a strip of tiles. */
    private fun strips(playlistId: Long): Flow<Pair<List<ChannelEntity>, List<ChannelEntity>>> {
        if (kind != Kind.LIVE) return flowOf(emptyList<ChannelEntity>() to emptyList())
        val repo = requireContext().app.repository
        return combine(repo.observeRecentChannels(playlistId), repo.observeFavoriteRow(playlistId, kind)) { recent, fav ->
            recent.distinctBy { it.url }.take(RECENT_SHOWN) to fav.distinctBy { it.url }
        }
    }

    /**
     * Live TV: Events now, looked up when the page is on screen and every few minutes while it stays
     * there (a hidden section doesn't ask); the last ones at once when it comes back.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun eventsFlow(p: PlaylistEntity): Flow<List<EventClusters.Event>> {
        if (kind != Kind.LIVE) return flowOf(emptyList())
        val playlistId = p.id
        val whose = p.id to p.epgUpdatedAt
        if (eventsFor != whose) {
            if (eventsFor?.first != p.id) events = emptyList()
            eventsFor = whose
            eventsAt = 0L
        }
        return onScreen.flatMapLatest { on ->
            if (!on) emptyFlow()
            else flow {
                while (true) {
                    val wait = eventsAt + EVENTS_EVERY_MS - System.currentTimeMillis()
                    if (wait > 0) delay(wait)
                    val found = try {
                        requireContext().app.repository.eventsNow(playlistId, requireContext().app.settings.audioLanguage)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList()
                    }
                    events = found
                    eventsAt = System.currentTimeMillis()
                    emit(found)
                }
            }
        }.onStart { emit(events) }
    }

    /** What the page shows for [d] ([busy]: its playlist is refreshing now). */
    private fun viewOf(d: Data?, busy: Boolean): LiveView {
        if (d == null) {
            return LiveView.Message(LiveView.NO_PLAYLIST, getString(R.string.no_playlists), getString(R.string.no_playlists_hint), getString(R.string.add_playlist))
        }
        val p = d.playlist
        if (d.allGroups.isEmpty()) {
            return when {
                // Refreshing (Try again tapped, a refresh under way): it's on its way.
                busy -> LiveView.Waiting
                // The last refresh failed: that is why there is nothing, so offer to try again.
                p.lastError != null -> LiveView.Message(
                    LiveView.UPDATE_FAILED, getString(R.string.live_update_failed, p.name), p.lastError, getString(R.string.live_try_again),
                )
                else -> LiveView.Message(LiveView.NO_CHANNELS, getString(R.string.no_channels), getString(R.string.live_empty_hint), getString(R.string.refresh))
            }
        }
        return LiveView.Sections(sectionsOf(d))
    }

    private fun sectionsOf(d: Data): List<LiveSection> {
        val p = d.playlist
        // The internal "Stremio Library" group (favourites the catalogs no longer list) is not a
        // category: Home and the TV app leave it out too. Its titles are still in All and in My List.
        val groups = d.groups.filter { it.name != PlaylistRepository.STREMIO_LIBRARY_GROUP }
        val all = d.allGroups.filter { it.name != PlaylistRepository.STREMIO_LIBRARY_GROUP }
        val counts = groups.associate { it.name to it.count }
        val pinned = requireContext().app.categoryPrefs.pinned(p.id, kind).toSet()
        val out = ArrayList<LiveSection>()
        if (kind == Kind.LIVE && d.events.isNotEmpty()) {
            // One row per event (its title and start are the row's key in the list).
            out += LiveSection.Rows("events", getString(R.string.events_now), d.events.distinctBy { it.title + "@" + it.startMs }.map { e ->
                LiveRow.Event(e, eventLine(e), resources.getQuantityString(R.plurals.event_feeds, e.feeds.size, e.feeds.size))
            })
        }
        if (d.recent.isNotEmpty()) out += LiveSection.Strip("recent", getString(R.string.home_recent_channels), d.recent, favorites = false)
        if (d.favoriteRow.isNotEmpty()) out += LiveSection.Strip("favorites", favoritesLabel(), d.favoriteRow, favorites = true)
        // Favourites (when there is no strip of them) + All (all of it: hidden categories are still in All).
        out += LiveSection.Rows("top", null, listOfNotNull(
            LiveRow.Favorites(favoritesLabel(), d.favorites).takeIf { d.favoriteRow.isEmpty() },
            LiveRow.All(allLabel(), d.allGroups.sumOf { it.count }),
        ))
        // Pinned ones: their own group first, in the user's order. The group mixes prefixes, so each
        // says its own: "Sports · UK" (categoryLabel), never the provider's raw "UK | Sports" (round 1
        // critics: one category, two names). The raw name stays the row's key and filter.
        groups.filter { it.name in pinned }
            .map { LiveRow.Category(it.name, categoryLabel(it.name), it.count, pinned = true) }
            .takeIf { it.isNotEmpty() }
            ?.let { out += LiveSection.Rows("pinned", getString(R.string.categories_pinned), it) }
        // Then one group per provider prefix (UK, EN, FR…). The categories with no prefix (Kids,
        // "4K | Movies") are one group of their own at the end, under "Other" when there are prefixed
        // groups (with no header they read as part of the group above them); alone, no header.
        val prefixed = groupByPrefix(groups.map { it.name }.filter { it !in pinned })
        prefixed.forEachIndexed { i, (prefix, items) ->
            if (prefix == null) return@forEachIndexed
            out += LiveSection.Rows("prefix$i:$prefix", prefix, items.map { (full, shown) ->
                LiveRow.Category(full, shown, counts[full] ?: 0, pinned = false)
            })
        }
        val loose = prefixed.filter { it.first == null }.flatMap { it.second }
        if (loose.isNotEmpty()) {
            val titled = prefixed.any { it.first != null } || out.any { it.key == "pinned" }
            out += LiveSection.Rows("other", if (titled) getString(R.string.live_group_other) else null, loose.map { (full, shown) ->
                LiveRow.Category(full, shown, counts[full] ?: 0, pinned = false)
            })
        }
        out += LiveSection.Rows("edit", null, listOf(LiveRow.Edit(getString(R.string.categories_edit), all.size - groups.size)))
        return out
    }

    private fun openRow(row: LiveRow) {
        val pid = shell.activePlaylist.value?.id ?: return
        val ctx = requireContext()
        startActivity(
            when (row) {
                is LiveRow.Favorites -> ChannelsActivity.intent(ctx, pid, kind, row.label, favoritesOnly = true)
                is LiveRow.All -> ChannelsActivity.intent(ctx, pid, kind, row.label)
                is LiveRow.Category -> ChannelsActivity.intent(ctx, pid, kind, row.name, group = row.name)
                is LiveRow.Edit -> EditCategoriesActivity.intent(ctx, pid, kind)
                // Its feeds as the channel list: zapping and the failover move between them.
                is LiveRow.Event -> PlayerActivity.feedsIntent(
                    ctx, pid, row.event.feeds.map { it.id }.toLongArray(), row.event.feeds.first().id,
                )
            }
        )
    }

    /** A category: pin it to the top (or unpin), or hide it (with Undo). An event: its feeds side by side. */
    private fun menuOf(row: LiveRow): List<Pair<String, () -> Unit>> {
        if (view == null) return emptyList()
        val pid = shell.activePlaylist.value?.id ?: return emptyList()
        val ctx = requireActivity()
        return when (row) {
            // A few feeds side by side (as many as an account usually allows).
            is LiveRow.Event -> listOf(
                getString(R.string.event_watch_feeds) to {
                    startActivity(MultiViewActivity.intent(ctx, pid, row.event.feeds.take(MULTI_FEEDS).map { it.id }.toLongArray()))
                },
            )
            is LiveRow.Category -> {
                val cats = ctx.app.categoryPrefs
                // The user's own moves: the rows slide to their new places ([LiveUi.animateMoves]).
                listOf(
                    getString(if (row.pinned) R.string.category_unpin else R.string.category_pin) to {
                        ui.animateMoves = true
                        cats.setPinned(pid, kind, row.name, !row.pinned)
                    },
                    getString(R.string.category_hide) to {
                        ui.animateMoves = true
                        cats.setHidden(pid, kind, row.name, true)
                        // Named in full ("Sports · UK hidden"): out of its group, "Sports" alone could be any prefix's.
                        Hud.show(ctx, ctx.getString(R.string.category_hidden, categoryLabel(row.name)), ctx.getString(R.string.undo)) {
                            ui.animateMoves = true
                            cats.setHidden(pid, kind, row.name, false)
                        }
                    },
                )
            }
            else -> emptyList()
        }
    }

    private fun onMessageAction(what: Int) {
        when (what) {
            LiveView.NO_PLAYLIST -> shell.dialogs.showAddChooser()
            else -> {
                val p = shell.activePlaylist.value ?: return
                RefreshScheduler.refreshNow(requireContext(), p.id, replace = true, requiresNetwork = !RefreshScheduler.isLocal(p.source))
            }
        }
    }

    /** "63′ in" while it's on, else "at 20:00". */
    private fun eventLine(e: EventClusters.Event): String {
        val now = System.currentTimeMillis()
        return if (e.startMs <= now) getString(R.string.event_minutes_in, ((now - e.startMs) / 60_000L).toInt())
        else getString(R.string.event_at, android.text.format.DateFormat.getTimeFormat(requireContext()).format(java.util.Date(e.startMs)))
    }

    /** Films and series: My List (the name Details and the hero use). Live channels: Favorites. */
    private fun favoritesLabel() = getString(if (kind == Kind.LIVE) R.string.favorites else R.string.browse_my_list)

    private fun allLabel() = getString(
        when (kind) {
            Kind.MOVIE -> R.string.all_movies
            Kind.SERIES -> R.string.all_series
            else -> R.string.all_channels
        }
    )

    /** Glide: seen beside another page, with its own colour behind it (it is only given once shown). */
    override fun onPeek() = showField(animate = false)

    private fun setOnScreen(on: Boolean) {
        ui.shown = on
        onScreen.value = on
        // A hidden page clears its LumenHost owner (CLAUDE.md); shown, it shows its palette again.
        if (on) showArt(animate = true) else lumenHost()?.clear(this)
        if (on) showField(animate = false)
        claimRail()
    }

    /**
     * The field in the palette the page is drawn in (a film's or a show's backdrop when the palette
     * is a title's and its backdrop is in Coil's cache; else its colour). Living art read again here
     * (the setting may have changed while the page was hidden).
     */
    private fun showField(animate: Boolean) {
        val f = field ?: return
        val living = LumoraPrefs.livingArt(f.context)
        if (f.isVisible != living) f.isVisible = living
        if (ui.livingArt != living) ui.livingArt = living
        claimRail()
        if (!living) return
        val p = fieldPalette
        val backdrop = p?.let { backdropKeyUrl(it.key, it.source) }?.let { TitleArt.backdrop(it) }
        f.show(p, backdrop, null, animate)
    }

    /** The Stremio key of a palette's title (a film's or a show's), to find its backdrop; null otherwise. */
    private fun backdropKeyUrl(key: String, source: ArtPalette.Source): String? {
        if (source == ArtPalette.Source.MOOD || source == ArtPalette.Source.SYSTEM) return null
        val type = key.substringBefore(':', "")
        val id = key.substringAfter(':', "")
        if (id.isEmpty() || (type != Stremio.TYPE_MOVIE && type != Stremio.TYPE_SERIES)) return null
        return Stremio.key(type, id)
    }

    /** The rail draws no fill while this page is shown with its field under it (Home's rule). */
    private fun claimRail() {
        val a = activity as? MainActivity ?: return
        val on = view != null && !isHidden && field?.isVisible == true
        runCatching { a.navigationBar }.getOrNull()?.setRailUnderlay(this, on)
    }

    /** The activity's LumenHost while the activity lives (never made again for one going away). */
    private fun lumenHost(): LumenHost? {
        val act = activity ?: return null
        if (!act.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) return null
        return LumenHost.of(act)
    }

    /** Live TV: the channel watched last's colour; else the last title's; nothing known: cleared. */
    private fun showArt(animate: Boolean) {
        if (view == null) return
        val lumen = lumenHost() ?: return
        val p = (if (kind == Kind.LIVE) channelArt else null) ?: lastArt
        if (p == null) lumen.clear(this) else lumen.show(p, owner = this, animate = animate)
    }

    /**
     * The palette of [ch] (the channel watched last), once per channel: from its logo already in
     * Coil's cache (PaletteStore: never the network), after the page's data, never on a bind.
     */
    private fun loadChannelArt(ch: ChannelEntity) {
        if (kind != Kind.LIVE || channelArtFor == ch.url) return
        val logo = ch.logo?.takeIf { it.isNotBlank() } ?: return
        channelArtFor = ch.url
        val app = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val p = try {
                PaletteStore.of(app, PaletteStore.keyFor(ch.url), null, logo)
            } catch (e: CancellationException) {
                channelArtFor = null
                throw e
            } catch (e: Exception) {
                null
            }
            if (channelArtFor != ch.url) return@launch
            channelArt = p
            if (!isHidden) showArt(animate = true)
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        setOnScreen(!hidden)
    }

    override fun scrollToTop() {
        ui.scrollTop++
    }

    override fun onDestroyView() {
        ui.view = LiveView.Waiting
        ui.barHider = null
        ui.onPalette = null
        field = null
        (activity as? MainActivity)?.let { a -> runCatching { a.navigationBar }.getOrNull()?.setRailUnderlay(this, false) }
        lumenHost()?.clear(this)
        super.onDestroyView()
    }

    /**
     * The page's root: lays the still field out past its start edge by the start margin the shell
     * gives the page's container on an expanded screen (the rail's room), so the field runs on under
     * the rail and the rail and the page read as one surface (HomeFieldFrame's rule, no overscan:
     * the field is still).
     */
    private class FieldFrame(context: android.content.Context) : FrameLayout(context) {
        private fun bleed(): Int {
            val lp = (parent as? View)?.layoutParams as? ViewGroup.MarginLayoutParams ?: return 0
            return lp.marginStart.coerceAtLeast(0)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            val f = (0 until childCount).map { getChildAt(it) }.firstOrNull { it is BreathingField } ?: return
            if (f.visibility == View.GONE) return
            val b = bleed()
            if (b == 0) return
            f.measure(
                MeasureSpec.makeMeasureSpec(measuredWidth + b, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY),
            )
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            val f = (0 until childCount).map { getChildAt(it) }.firstOrNull { it is BreathingField } ?: return
            if (f.visibility == View.GONE) return
            val b = bleed()
            if (b == 0) return
            // Drawn past this frame's start edge, under the rail: the page's container must not clip it.
            clipChildren = false
            (parent as? ViewGroup)?.clipChildren = false
            f.layout(-b, 0, f.measuredWidth - b, f.measuredHeight)
        }
    }

    companion object {
        private const val TAG = "BrowseFragment"
        private const val ARG_KIND = "kind"
        /** Events now is looked up again this often while the page is on screen. */
        private const val EVENTS_EVERY_MS = 5 * 60_000L
        /** "Watch feeds": this many side by side. */
        private const val MULTI_FEEDS = 4
        /** Between the list's last row and the tab bar. */
        private const val BAR_GAP_DP = 12
        /** The tab bar's least height (its minHeight) before it is laid out. */
        private const val BAR_MIN_DP = 56
        /** Recently watched: this many tiles. */
        private const val RECENT_SHOWN = 12

        fun newInstance(kind: String) = BrowseFragment().apply {
            arguments = Bundle().apply { putString(ARG_KIND, kind) }
        }
    }
}
