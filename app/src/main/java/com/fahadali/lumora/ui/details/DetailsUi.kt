package com.fahadali.lumora.ui.details

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.stremio.CastMember
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.xtream.Episode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the title page shows (docs/M3E_MIGRATION.md 4), as Compose reads it. The activity keeps the
 * page's rules (what loads when, first good art wins, the Play target, the downloads, the desk
 * handoff) and writes here; [DetailsScreen] only draws it and calls back through [DetailsHost].
 * One per activity: the page lives through a fold (DetailsActivity handles it in place), so this
 * outlives every configuration change; process death is the activity's saved state.
 */
@Stable
class DetailsUi {
    /** The page's one scrolling list (hero, actions, the sections and their content). */
    val list = LazyListState()
    val snackbar = SnackbarHostState()

    /** Living art: the breathing field is behind the page (the page draws no background of its own). */
    var livingArt by mutableStateOf(false)

    // ── The hero ──
    var title by mutableStateOf("")
    var series by mutableStateOf(false)
    /** The real backdrop (first good art wins): sharp across the hero. */
    var backdrop by mutableStateOf<ImageBitmap?>(null)
    /**
     * The poster, decoded tiny and made soft once (LumoraSoftArt): only ever the blurred wash under
     * the hero until a backdrop comes.
     */
    var posterCover by mutableStateOf<ImageBitmap?>(null)
    var poster by mutableStateOf<ImageBitmap?>(null)
    var titleMode by mutableStateOf(TitleMode.HELD)
    var logo by mutableStateOf<ImageBitmap?>(null)
    /** A soft halo behind a logo that wouldn't read on the dark scrim (ARGB), or null. */
    var logoHalo by mutableStateOf<Int?>(null)
    var metaLine by mutableStateOf("")
    /** The IMDb mark's rating ("8.1"), or null. */
    var imdb by mutableStateOf<String?>(null)
    var callout by mutableStateOf<Callout?>(null)

    // ── Play and where you are ──
    var playLabel by mutableStateOf("")
    /** False: nothing is out yet (a premiere): the button's place is kept, empty. */
    var playShown by mutableStateOf(true)
    /** Play picks the source by itself here (or takes last time's): its other half opens the list. */
    var pickable by mutableStateOf(false)
    var where by mutableStateOf<Where?>(null)
    /** A started series' "where you are" place held before its episodes arrive (true: with its bar). */
    var whereHold by mutableStateOf<Boolean?>(null)

    // ── Quick actions ──
    var actionsShown by mutableStateOf(false)
    var favorite by mutableStateOf(false)
    var showWatched by mutableStateOf(false)
    var watchedOn by mutableStateOf(false)
    var trailer by mutableStateOf<String?>(null)
    /** A TV is paired: this can be played there. */
    var playsOn by mutableStateOf(false)
    var showDownload by mutableStateOf(false)
    var download by mutableStateOf(DownloadFace())
    var showShare by mutableStateOf(false)
    /** A show with enough episodes out to play any of them. */
    var showAny by mutableStateOf(false)

    // ── Notify me about new episodes ──
    var notifyShown by mutableStateOf(false)
    var notifyOn by mutableStateOf(false)

    // ── Synopsis, loading, errors ──
    var plot by mutableStateOf<String?>(null)
    var plotExpanded by mutableStateOf(false)
    var loading by mutableStateOf(true)
    var error by mutableStateOf<ErrorNote?>(null)

    // ── Sections ──
    var sections by mutableStateOf<List<DetailsSection>>(emptyList())
    var section by mutableStateOf<DetailsSection?>(null)
    var sectionLabels by mutableStateOf<Map<DetailsSection, String>>(emptyMap())

    // ── Episodes ──
    var seasons by mutableStateOf<List<SeasonTab>>(emptyList())
    var seasonIndex by mutableIntStateOf(0)
    /** The show's episodes with their ratings, as the addon sent them (empty: too few have one). */
    var ratings by mutableStateOf<List<RatedEpisode>>(emptyList())
    /** There are some, or somewhere to ask for them. */
    var ratingsShown by mutableStateOf(false)
    /** An episode picked in the ratings: the page goes to it (season, number), once. */
    var jumpTo by mutableStateOf<Pair<Int, Int>?>(null)
    /** The selected season's episodes on show (all of them, or what Find an episode matched). */
    var episodes by mutableStateOf<List<Episode>>(emptyList())
    var findShown by mutableStateOf(false)
    var query by mutableStateOf("")
    var noMatch by mutableStateOf(false)
    var progress by mutableStateOf<Map<String, WatchProgressEntity>>(emptyMap())
    var watchedKeys by mutableStateOf<Set<String>>(emptySet())
    var downloads by mutableStateOf<Map<String, DownloadItem>>(emptyMap())
    /** Moves when a reminder is set or cancelled (the bells on upcoming rows). */
    var remindersVersion by mutableIntStateOf(0)
    var hideSpoilers by mutableStateOf(false)
    /** Play's episode (season, number): its card is marked. */
    var playTarget by mutableStateOf<Pair<Int, Int>?>(null)
    /** Episode synopses read in full, by (season, number). */
    val expandedPlots = mutableStateMapOf<Pair<Int, Int>, Boolean>()

    // ── Details & cast ──
    var cast by mutableStateOf<List<CastMember>>(emptyList())
    var peopleTappable by mutableStateOf(false)
    var crew by mutableStateOf<FactRow?>(null)
    var facts by mutableStateOf<List<FactRow>>(emptyList())
    var genres by mutableStateOf<List<GenreChip>>(emptyList())
    var trailers by mutableStateOf<List<String>>(emptyList())
    /** YouTube's own trailer titles, as they come. */
    val trailerTitles = mutableStateMapOf<String, String>()
    var filmTitle by mutableStateOf<String?>(null)
    var moreFrom by mutableStateOf<MoreFrom?>(null)

    /** The films of this film's series, in order; null: it stands alone. */
    var filmSeries by mutableStateOf<MoreFrom?>(null)

    /** The others of them, plain posters: More like this begins with its own parts. */
    var seriesParts by mutableStateOf<List<PosterTile>>(emptyList())

    // ── More like this ──
    var related by mutableStateOf<RelatedView>(RelatedView.Loading)
    /** "More like this", or an IPTV title's "More in <category>" (the page's lone section). */
    var relatedTitle by mutableStateOf("")
    /** Moves with every watched tick anywhere (the grids' ticks follow). */
    var ticksVersion by mutableIntStateOf(0)

    // ── Menus, dialogs ──
    var menu by mutableStateOf<AnchoredMenu?>(null)
    var dialog by mutableStateOf<DetailsDialog?>(null)

    /** The entrance has played (once per visit: a fold or a section change never replays it). */
    var entered by mutableStateOf(false)
    /** Whether the header was pinned at the last composition (test renders read it). */
    var debugPinned = false
    /** The pinned header's height (px): a section opened while pinned starts just under it. */
    var pinnedPx by mutableFloatStateOf(0f)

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

    fun showMenu(anchor: String, items: List<Pair<String, () -> Unit>>) {
        if (items.isNotEmpty()) menu = AnchoredMenu(anchor, items)
    }
}

enum class TitleMode { HELD, TEXT, LOGO }

enum class DetailsSection { EPISODES, MORE, DETAILS }

@Immutable
data class Callout(val text: String, val news: Boolean)

/** Under Play: the bar (null: none), the line, and Start over. */
@Immutable
data class Where(
    val fraction: Float?,
    val line: String?,
    val startOver: (() -> Unit)?,
    val startOverLabel: String?,
)

/**
 * The Download action ([DownloadFaceRules]): [state] 0 nothing, 1 on its way ([progress]), 2 on
 * the phone, 3 failed (the error role, "Download failed"; [description] says why). [short]: what
 * the face says when [label] can't fit its button even shrunk (on its way: the percentage).
 */
@Immutable
data class DownloadFace(
    val state: Int = 0,
    val progress: Float = 0f,
    val queued: Boolean = false,
    val label: String = "",
    val description: String = "",
    val short: String = "",
)

@Immutable
data class ErrorNote(val message: String, val retry: Boolean, val episodesOnly: Boolean)

@Immutable
data class SeasonTab(val number: Int, val label: String, val done: Boolean)

/** A facts row; [people] (with [role]) make it open the person sheet. */
@Immutable
data class FactRow(val label: String, val value: String, val people: List<String> = emptyList(), val role: PersonRole? = null)

@Immutable
data class GenreChip(val name: String, val browse: (() -> Unit)?)

/** A poster tile of More like this / More from. */
@Immutable
data class PosterTile(val row: ChannelEntity, val subtitle: String?, val preview: MetaPreview?, val favorite: Boolean)

@Immutable
data class MoreFrom(val title: String, val tiles: List<PosterTile>, /** The tile it opens on. */ val at: Int = 0)

/** More like this: what its place shows. */
sealed interface RelatedView {
    data object Loading : RelatedView
    data class Shown(val tiles: List<PosterTile>) : RelatedView
    /** Nothing worth a row. */
    data object Empty : RelatedView
    /** Every source failed; [retry]: Try again can ask them again (else the page's own load failed). */
    data class Failed(val retry: Boolean) : RelatedView
}

/**
 * More like this as it stands on the page: the film's own other parts first ("Scary Movie" 2, 3, 4 ...; the owner, 2026-12-27),
 * then what is like it. With [parts] nothing else has to be found. Null: there are no posters, [view] says why.
 */
internal fun moreTiles(parts: List<PosterTile>, view: RelatedView): List<PosterTile>? = when {
    view is RelatedView.Shown -> parts + view.tiles.filter { t -> parts.none { it.row.url == t.row.url } }
    view == RelatedView.Loading || parts.isEmpty() -> null
    else -> parts
}

@Immutable
data class AnchoredMenu(val anchor: String, val items: List<Pair<String, () -> Unit>>)

@Immutable
data class DetailsDialog(
    val title: String,
    val message: String,
    val confirm: String,
    val onConfirm: () -> Unit,
    val dismiss: String,
    val onDismiss: (() -> Unit)? = null,
)

/** What the page's composables call: the activity. */
interface DetailsHost {
    fun onBack()
    fun onPlay()
    fun onPlayLong()
    /** The other half of Play: the sources, to choose from. */
    fun onPickSource()
    fun onToggleList()
    fun onToggleWatched()
    fun onTrailer()
    /** On a paired TV (data/sync). */
    fun onPlayOn()
    fun onDownload()
    fun onShare()
    fun onAnyEpisode()
    fun onRatings() {}
    fun onNotify(on: Boolean)
    fun onRetry()
    fun onSection(s: DetailsSection)
    fun onSeason(index: Int)
    fun onSeasonLong(index: Int)
    fun onQuery(q: String)
    fun onEpisode(ep: Episode)
    fun onEpisodeLong(ep: Episode)
    fun onEpisodeDownload(ep: Episode)
    fun episodeUrl(ep: Episode): String
    fun aired(ep: Episode): Boolean
    fun reminderSet(ep: Episode): Boolean
    fun dayText(ms: Long): String
    fun shortDate(ms: Long): String
    fun onPoster(t: PosterTile, quickLook: Boolean)
    fun onPosterLong(t: PosterTile, anchor: String)
    fun posterWatched(t: PosterTile): Boolean
    fun onRelatedRetry()
    fun onPerson(name: String, role: PersonRole, photo: String?)
    fun onFact(row: FactRow, anchor: String)
    fun onTrailerCard(id: String)
}
