package com.fahadali.lumora.ui.search

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.paging.AsyncPagingDataDiffer
import androidx.paging.CombinedLoadStates
import androidx.paging.PagingData
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListUpdateCallback
import com.fahadali.lumora.data.ProgrammeMatch
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.moods.Mood
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.details.PersonRole
import com.fahadali.lumora.ui.m3e.components.MoodChipsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * What Search shows (docs/M3E_MIGRATION.md 5), as Compose reads it. [SearchFragment] keeps every
 * rule of the page (what is asked when, the debounce, the addon sessions, the counts, the moods,
 * the links, the fold) and writes here; [SearchScreen] only draws it and calls back through
 * [SearchHost]. One per fragment: a fold recreates both (the saved state brings the page back).
 */
@Stable
internal class SearchUi(
    /** Live TV's channels (paged). */
    val rows: PagedRows,
    /** Films and series: a Stremio search's titles, or the playlist's (paged or one per title). */
    val posters: PagedRows,
    /** A mood's titles. */
    val moodPosters: PagedRows,
) {
    val list = LazyListState()
    val grid = LazyGridState()
    val moodGrid = LazyGridState()
    val idleList = LazyListState()
    val snackbar = SnackbarHostState()
    /** The floating tab bar's hide-on-scroll (the lists tuck it away); null: no bar. */
    var barHider: FloatingBarHider? = null

    /** A finger moves the page: whoever was typing is reading now (the keyboard goes). */
    var onDrag: (() -> Unit)? = null

    // ── Where the field is: the page is laid out under it ──

    /** The field's top in its usual place, and its bottom edge there (px, in the window). */
    var fieldTopPx by mutableIntStateOf(0)
    var fieldBottomPx by mutableIntStateOf(0)
    /** Room the floating tab bar takes at the bottom (px): lists end clear of it. */
    var barPadPx by mutableIntStateOf(0)
    /** Living art: the breathing field is behind the page (no background of its own). */
    var livingArt by mutableStateOf(false)
    /** Changes snap instead of moving (just after a fold or restore, a page not on screen). */
    var instant by mutableStateOf(true)

    // ── The look (SearchMoods) ──

    var mode by mutableStateOf(SearchMoods.Mode.IDLE)
    /** How far the field is lowered under the title (px; 0 but idle). */
    var liftPx by mutableIntStateOf(0)
    /** MOODS and the dial under the field, at [dialAlpha] (dimmed over typed results). */
    var dialShown by mutableStateOf(false)
    var dialAlpha by mutableFloatStateOf(1f)
    val moods = MoodChipsState()

    // ── The filter row (Type / Genre / Year) and the thin progress line under it ──

    var filtersShown by mutableStateOf(true)
    var typeChip by mutableStateOf(ChipModel.EMPTY)
    var genreChip by mutableStateOf(ChipModel.EMPTY)
    /** Null: no Year chip (IPTV, Live TV). */
    var yearChip by mutableStateOf<ChipModel?>(null)
    var progress by mutableStateOf(false)

    // ── What the results area shows (one at a time, as the old views' visibilities) ──

    var listShown by mutableStateOf(false)
    var gridShown by mutableStateOf(false)
    /** The previous query's titles kept while a new search has nothing yet: dimmed. */
    var gridDim by mutableStateOf(false)
    /** Poster-shaped loading tiles while the addons are asked. */
    var skeleton by mutableStateOf(false)
    var empty by mutableStateOf<EmptyModel?>(null)
    var idleShown by mutableStateOf(false)
    var idle by mutableStateOf(IdleModel())
    var moodShown by mutableStateOf(false)
    var moodBody by mutableStateOf(MoodBody())
    var link by mutableStateOf<LinkCard?>(null)

    /** The person card over the grid; "On now & next" over the channels. */
    var person by mutableStateOf<PersonCard?>(null)
    var onNow by mutableStateOf<OnNow?>(null)

    // ── Ticks: what the tiles read moves, they draw again (no list is rebuilt) ──

    /** A tile's second line learnt something. */
    var factsTick by mutableIntStateOf(0)
    /** NEW EPISODE pills changed. */
    var statusTick by mutableIntStateOf(0)
    /** A watched tick changed (any profile). */
    var ticksTick by mutableIntStateOf(0)
    /** "Now on" lines of the channels arrived. */
    var nowTick by mutableIntStateOf(0)
    /** The clock moved a minute: "20 min left" again. */
    var minuteTick by mutableIntStateOf(0)

    /** The tab tapped again: what is on screen goes back to its top (a new query asks its list itself). */
    var allTop by mutableIntStateOf(0)

    // ── Menus and dialogs ──

    var menu by mutableStateOf<TileMenu?>(null)
    var backup by mutableStateOf<BackupPick?>(null)

    /** A notice at the foot of the page; [action] runs [onAction]. */
    fun snack(scope: CoroutineScope, text: String, action: String? = null, long: Boolean = false, onAction: (() -> Unit)? = null) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(
                message = text,
                actionLabel = action,
                withDismissAction = false,
                duration = if (action != null || long) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (r == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }
}

/**
 * A paged list for Compose without paging-compose: an [AsyncPagingDataDiffer] (the same presenter a
 * PagingDataAdapter has) whose every change moves a snapshot state, so what reads [itemCount] /
 * [get] draws again. [get] tells Paging which item is on screen (it loads the next pages);
 * [peek] doesn't. [count] is for the page's own rules: it reads no state.
 */
@Stable
internal class PagedRows {
    private val tick = mutableIntStateOf(0)

    private val differ = AsyncPagingDataDiffer(
        diffCallback = object : DiffUtil.ItemCallback<ChannelRow>() {
            override fun areItemsTheSame(oldItem: ChannelRow, newItem: ChannelRow) = oldItem.channel.id == newItem.channel.id
            override fun areContentsTheSame(oldItem: ChannelRow, newItem: ChannelRow) = oldItem == newItem
        },
        updateCallback = object : ListUpdateCallback {
            override fun onInserted(position: Int, count: Int) = bump()
            override fun onRemoved(position: Int, count: Int) = bump()
            override fun onMoved(fromPosition: Int, toPosition: Int) = bump()
            override fun onChanged(position: Int, count: Int, payload: Any?) = bump()
        },
        mainDispatcher = Dispatchers.Main,
        workerDispatcher = Dispatchers.Default,
    )

    private fun bump() {
        tick.intValue++
    }

    /** How many rows (read in composition: the list follows). */
    val itemCount: Int
        get() {
            tick.intValue
            return differ.itemCount
        }

    /** How many rows, without reading any state (the fragment's rules). */
    val count: Int get() = differ.itemCount

    fun get(index: Int): ChannelRow? {
        tick.intValue
        return if (index in 0 until differ.itemCount) differ.getItem(index) else null
    }

    fun peek(index: Int): ChannelRow? {
        tick.intValue
        return if (index in 0 until differ.itemCount) differ.peek(index) else null
    }

    suspend fun submitData(data: PagingData<ChannelRow>) = differ.submitData(data)

    val loadStateFlow: Flow<CombinedLoadStates> get() = differ.loadStateFlow

    fun addOnPagesUpdatedListener(listener: () -> Unit) = differ.addOnPagesUpdatedListener(listener)

    /** A row drew again with the same id (a bookmark, a subtitle): the readers follow. */
    fun refresh() = bump()
}

/** One choice of a filter chip's menu: [key] (stable), [label], its [count] ([capped]: "999+"). */
@Immutable
internal data class ChipOption(val key: String, val label: String, val count: Int? = null, val capped: Boolean = false)

/**
 * A dropdown filter chip: what it says without a value ([placeholder]), its [options], the one
 * chosen ([selected]), whether it can go back to none ([clearable]: "Any" in the menu, × on the
 * chip) and whether there is anything to pick ([enabled]).
 */
@Immutable
internal data class ChipModel(
    val placeholder: String,
    val options: List<ChipOption>,
    val selected: String?,
    val clearable: Boolean,
    val enabled: Boolean,
) {
    val value: ChipOption? get() = selected?.let { k -> options.firstOrNull { it.key == k } }

    companion object {
        val EMPTY = ChipModel("", emptyList(), null, clearable = false, enabled = false)
    }
}

/** The one empty / error language: an icon, a title, a line, and at most one action. */
@Immutable
internal data class EmptyModel(
    val icon: EmptyIcon,
    val title: String,
    val subtitle: String?,
    /** Try again (asks the addons, or the mood, again), as [retryLabel] says (null: "Try again"). */
    val retry: Boolean = false,
    val retryLabel: String? = null,
    /** Clear filters (the Genre / Year filters leave nothing). */
    val clear: Boolean = false,
    /** Still being asked: the loading indicator instead of the icon. */
    val loading: Boolean = false,
)

internal enum class EmptyIcon { SEARCH, INFO }

/** The idle column: recent searches, then something to browse (each block only with something in it). */
@Immutable
internal data class IdleModel(
    val recents: List<String> = emptyList(),
    val popularTitle: String? = null,
    val popular: List<PopularItem> = emptyList(),
    val genresTitle: String? = null,
    val genres: List<BrowseChip> = emptyList(),
    val recentChannels: List<ChannelEntity> = emptyList(),
) {
    val any: Boolean get() = recents.isNotEmpty() || popular.isNotEmpty() || genres.isNotEmpty() || recentChannels.isNotEmpty()
}

/** One ranked row of Popular right now: the title and "Series · 2021 · ★ 7.7". */
@Immutable
internal data class PopularItem(val ch: ChannelEntity, val line: String)

/** A genre (Stremio: [addonBase] + [catalogId] in Discover) or an IPTV category ([group]). */
@Immutable
data class BrowseChip(
    val label: String,
    val kind: String,
    val genre: String? = null,
    val addonBase: String? = null,
    val catalogId: String? = null,
    val group: String? = null,
)

/** A mood's titles: its header, and what its area shows (loading, the grid, nothing, failed). */
@Immutable
internal data class MoodBody(
    val title: String = "",
    val subtitle: String = "",
    val show: SearchMoods.Show = SearchMoods.Show.LOADING,
    val empty: EmptyModel? = null,
)

/** What the person card shows. */
@Immutable
data class PersonCard(
    val pid: Long,
    val q: String,
    val kind: String,
    val name: String,
    val role: PersonRole,
    val count: Int,
    val only: Boolean,
)

/** What "On now & next" shows: [q]'s programmes, and whether channel matches follow. */
@Immutable
internal data class OnNow(val q: String, val matches: List<ProgrammeMatch>, val channels: Boolean)

/**
 * The pasted link's card (P36): its lead ([icon], or the poster thumb: [poster], [NO_POSTER] a
 * quiet glyph, a shimmer while [loading]), [title], [line], and the tap ([action]; none: not
 * tappable) with its end glyph ([trailing]). [sig] changes with what it says; [family] with the link.
 */
@Immutable
internal data class LinkCard(
    val sig: String,
    val family: String,
    val icon: LinkIcon?,
    val title: String,
    val line: String?,
    val loading: Boolean = false,
    val poster: String? = null,
    val trailing: LinkTrailing = LinkTrailing.CHEVRON,
    val description: String? = null,
    val action: (() -> Unit)? = null,
) {
    companion object {
        const val NO_POSTER = "-"
    }
}

internal enum class LinkIcon { PLAY, INFO, ADDON }

internal enum class LinkTrailing { CHEVRON, REFRESH }

/** A long-press menu open at the tile [key]. */
@Immutable
internal data class TileMenu(val key: String, val items: List<Pair<String, () -> Unit>>)

/** Live TV's backup feed for a channel: [labels] ("None" first), the one [checked], and the pick. */
@Immutable
internal data class BackupPick(val title: String, val labels: List<String>, val checked: Int, val onPick: (Int) -> Unit)

/** What the page's composables call: the fragment. */
interface SearchHost {
    /** "Find something." measured (px): the field's lift follows it. */
    fun onTitleHeight(px: Int)
    fun onMoodPick(m: Mood?)
    fun onPickType(key: String)
    /** Null: cleared. */
    fun onPickGenre(key: String?)
    fun onPickYear(key: String?)
    fun onRecent(q: String)
    fun onRemoveRecent(q: String)
    fun onClearRecents()
    fun onRetry()
    fun onClearFilters()
    fun onOpen(ch: ChannelEntity)
    /** A poster's long-press (the results' or a mood's grid): its menu at [key], a trailer moment from [bounds]. */
    fun onPosterLong(row: ChannelRow, key: String, bounds: Rect?)
    /** A live channel's long-press (a result row, a recently watched tile). */
    fun onChannelLong(ch: ChannelEntity, key: String)
    fun onPopularLong(ch: ChannelEntity, key: String, bounds: Rect?)
    fun onMenuDismiss()
    fun onProgramme(m: ProgrammeMatch)
    fun onPerson(c: PersonCard)
    fun onPersonFilter(c: PersonCard)
    fun onBrowseChip(chip: BrowseChip)
    /** The line under a poster ("2021 · Sci-Fi", "2021 · 3 versions"); [mood]: a mood's tile. */
    fun subtitle(row: ChannelRow, mood: Boolean): String?
    fun newEpisode(row: ChannelRow): Boolean
    fun watched(row: ChannelRow): Boolean
    /** A channel's line ("Now: News · 20 min left", else its group) and how far its programme is (0..1). */
    fun liveLine(ch: ChannelEntity): Pair<String?, Float?>
    /** "20 min left · on 3 channels". */
    fun programmeLine(m: ProgrammeMatch): String
}
