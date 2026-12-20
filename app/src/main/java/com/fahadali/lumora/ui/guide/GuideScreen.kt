@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.guide

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithCache
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.ui.m3e.components.ChoiceGroup
import com.fahadali.lumora.ui.m3e.components.GroupedChoiceSheet
import com.fahadali.lumora.ui.m3e.components.LocalLumoraFieldTints
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import com.fahadali.lumora.ui.m3e.components.LumoraEmptyState
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraChipDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.work.Reminders
import com.fahadali.lumora.ui.browse.CategoryPagesTheme
import com.fahadali.lumora.ui.browse.LocalCategoryPagesPalette
import com.fahadali.lumora.ui.m3e.components.LumoraFieldTints
import com.fahadali.lumora.ui.m3e.rowHeader
import androidx.compose.ui.text.style.TextAlign

/**
 * What the TV guide page shows; written by TvGuideFragment (which keeps the page's data and rules),
 * read by [GuideScreen].
 */
internal class GuideUi {
    var view by mutableStateOf<GuideView>(GuideView.Waiting)

    /** The guide download is running (or queued for its turn): the loading indicator over the page. */
    var busy by mutableStateOf(false)

    /** The guide download waits for a connection: a message says so instead of the one it replaces. */
    var offline by mutableStateOf(false)

    /** The category the grid shows (Favorites, All channels or a group). */
    var category by mutableStateOf("")

    /** The days the grid covers, as tab labels (a tab row only for more than one). */
    var days by mutableStateOf<List<String>>(emptyList())

    /** The day under the middle of the timeline (it follows the grid as it scrolls). */
    var dayIndex by mutableIntStateOf(0)

    /** Room under the grid for the floating tab bar and the gesture bar (px). */
    var bottomPadPx by mutableIntStateOf(0)

    /** The status bar's height (px): the page runs edge to edge under it. */
    var topInsetPx by mutableIntStateOf(0)

    /** The page is on screen (not a hidden section): only then does anything animate. */
    var shown by mutableStateOf(true)

    /**
     * The shell's playlist (null: none yet): with no palette shown on the categories pages yet (the
     * Guide opened first, after a restart), its last channel's colour, as Live TV's tab.
     */
    var playlistId by mutableStateOf<Long?>(null)

    /** Opens the programme sheet; set by the page while it is composed (its state is the page's). */
    var openProgramme: ((ProgrammeKey) -> Unit)? = null
}

/** Nothing yet (the first load), a message with at most one action, or the grid. */
internal sealed interface GuideView {
    data object Waiting : GuideView

    data object Grid : GuideView

    /** [what]: the message's meaning, and its action's ([GuideHost.messageAction]). */
    data class Message(val what: Int, val title: String, val body: String?, val action: String?) : GuideView

    companion object {
        const val NO_PLAYLIST = 1
        const val NO_EPG = 2
        const val OUT_OF_DATE = 3
        const val NO_CHANNELS = 4
    }
}

/** A programme on a channel, as the page keeps it open across a fold: the channel's id and the start. */
@Immutable
internal data class ProgrammeKey(val channelId: Long, val startMs: Long)

internal val ProgrammeKeySaver = Saver<ProgrammeKey?, LongArray>(
    save = { k -> k?.let { longArrayOf(it.channelId, it.startMs) } },
    restore = { a -> ProgrammeKey(a[0], a[1]) },
)

/** An open programme: its channel, the programme, and whether its archive can be played. */
internal class ProgrammeInfo(val ch: ChannelEntity, val p: ProgrammeEntity, val canCatchUp: Boolean)

/**
 * The category sheet: its groups (Channels' category sheet's, [com.fahadali.lumora.ui.channels.categoryChoices]),
 * what each row stands for in order (null: all channels) and the one shown.
 */
internal class GuideCategories(val groups: List<ChoiceGroup>, val values: List<String?>, val checked: Int)

/** What the page asks of TvGuideFragment. */
internal interface GuideHost {
    /** The hand-drawn grid (made once per page view; hosted here as an AndroidView). */
    val grid: EpgGridView

    /** Scrolls the grid to now. */
    fun now()

    /** A day tab: its time (today: now; another day: its evening). */
    fun pickDay(index: Int)

    suspend fun categories(): GuideCategories?

    fun pickCategory(value: String?)

    fun messageAction(what: Int)

    /** The programme behind [key] (null: no longer in the guide). */
    suspend fun programme(key: ProgrammeKey): ProgrammeInfo?

    fun watchLive(info: ProgrammeInfo)

    fun catchUp(info: ProgrammeInfo)

    fun toggleReminder(info: ProgrammeInfo, wasSet: Boolean)

    /**
     * Where the page's title starts at rest ([topPx], window px: the page runs edge to edge), for the
     * shell's top protection (MainActivity.onOwnTitle): its resting fade ends above it.
     */
    fun ownTitle(topPx: Int)
}

/**
 * The TV guide (W1-GUIDE): a sub page of the shell on a plain page (no breathing field) in the
 * shell's own deep colour, flat like the rail beside it unfolded (no wash of its own). Its own
 * title under the chip row unfolded, beside the chip row's back on a narrow window (the compact
 * header; the back chip is its back: no second arrow), the category (the kit's drop-down
 * filter chip that opens the category sheet) and Now, the days as a tab row, and the hand-drawn grid
 * ([EpgGridView], an AndroidView) in a card that runs under the floating tab bar. No guide, an old
 * guide, no channels, no playlist and offline are [LumoraEmptyState]s.
 *
 * The category sheet and the programme sheet are this page's own state (rememberSaveable): a fold
 * opens them again.
 */
@Composable
internal fun GuideScreen(ui: GuideUi, host: GuideHost) {
    // Lumora light, the same as the Live TV tab it opens from (round 2: Live was tinted, the Guide
    // grey): the categories pages' palette, put into LumenHost while the page is shown, so the shell's
    // band, tab bar and avatar keep the colour too.
    // The page's base is the shell's own deep colour (the palette's dark page deep, as the rail,
    // the status-bar protection and the tab bar take it from LumenHost), so the unfolded rail and
    // the page are ONE surface (round 1 critics: a maroon rail and edges beside a brown page).
    // The grid card, its cells, the category chip and the footer's All channels are that palette's
    // field tints (LumoraFieldTints, Live TV's cards), never the scheme's near-neutral containers and
    // brown secondaryContainer on the maroon page (round 2 critics: two colour families on one page,
    // and the cards changed family going Live TV -> Guide). The palette is read in the same frame as
    // the scheme (LocalCategoryPagesPalette; onPalette came a frame late: a plain first frame).
    val context = LocalContext.current
    val living = remember(context) { com.fahadali.lumora.ui.lumen.LumoraPrefs.livingArt(context) }
    // No palette known at all (a fresh process): the system palette's field, as Live TV's cards and
    // the shell's chrome (LumenHost starts on it), so the page and the rail stay one surface.
    val system = remember(context) { com.fahadali.lumora.ui.lumen.ArtPalette.system(context) }
    CategoryPagesTheme(record = ui.shown, shown = ui.shown, playlistId = ui.playlistId) {
        val roles = if (living) (LocalCategoryPagesPalette.current ?: system).page(com.fahadali.lumora.ui.m3e.isNight()) else null
        val base = roles?.let { Color(it.deep).copy(alpha = 1f) }
        val tints = remember(roles) { roles?.let { LumoraFieldTints.of(it) } }
        // The page's sheets (category, programme) wear the same field tints as its grid card and
        // buttons (round 3 critics: #211A16 sheets and a brown checked row over the maroon page).
        CompositionLocalProvider(LocalLumoraFieldTints provides tints) { GuideContent(ui, host, base, tints) }
    }
}

@Composable
private fun GuideContent(ui: GuideUi, host: GuideHost, base: Color?, tints: LumoraFieldTints?) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val bottom = with(density) { ui.bottomPadPx.toDp() }
    var categoryOpen by rememberSaveable { mutableStateOf(false) }
    val programme = rememberSaveable(stateSaver = ProgrammeKeySaver) { mutableStateOf<ProgrammeKey?>(null) }
    DisposableEffect(ui) {
        ui.openProgramme = { programme.value = it }
        onDispose { ui.openProgramme = null }
    }
    // A page that goes into the background takes its sheets with it.
    LaunchedEffect(ui.shown) {
        if (!ui.shown) {
            categoryOpen = false
            programme.value = null
        }
    }

    val view = ui.view
    val withGrid = view == GuideView.Grid
    // The category matters while there is a grid, or none in this category ("Pick another category above").
    val controls = withGrid || (view as? GuideView.Message)?.what == GuideView.NO_CHANNELS

    // No "bring into view" leaves the page: a focused button (the message's action, focus coming
    // back after a sheet or the notice) reached the shell's CoordinatorLayout through
    // requestRectangleOnScreen, whose ScrollingViewBehavior collapsed the hidden SESL app bar: the
    // chip row and title slid under the status bar and the tab bar's labels off the bottom.
    // No wash of the glow at the top any more (round 1 critics, unfolded): drawn on the page alone it
    // stopped at the navigation rail, a hard seam that made the rail and the page two panes. The page
    // is the shell's deep colour (the rail's), so they are one surface; the light is in the grid (the
    // show on now, the selected programme) and the shell's chrome.
    Column(Modifier.fillMaxSize().then(KeepBringIntoViewInPage).background(base ?: cs.surface)) {
        // A guide download under way while the grid is up: small shapes by the title, never over the grid.
        val busy = ui.busy && ui.shown && withGrid
        val topInsetPx = remember(ui) { { ui.topInsetPx } }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow = maxWidth < WIDE_HEADER
            // The shell's top protection (MainActivity.onOwnTitle, as Live TV, Library and Search):
            // its resting fade ends above "TV Guide" (round 1 critics: on the strip's line the compact
            // title was veiled to a grey gradient, dimmer than its own "Live TV" subtitle).
            ReportOwnTitle(ui, host, compact = narrow)
            if (controls && !narrow) {
                // A wide window (unfolded): the title and the controls share one row, the category and
                // Now at its end, level with the title, so the header is balanced across the width
                // rather than a long field and an empty right half.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Header(topInsetPx, busy, Modifier.weight(1f))
                    Row(Modifier.padding(end = PAGE_INSET, bottom = WIDE_CONTROLS_BOTTOM), verticalAlignment = Alignment.CenterVertically) {
                        ControlButtons(ui.category, onCategory = { categoryOpen = true }, onNow = host::now, categoryWidth = CATEGORY_WIDE, tints = tints)
                    }
                }
            } else {
                // A narrow window (the cover screen, a phone): the compact header, so the grid (the
                // page's content) starts right under the controls and the day tabs. Wide with no
                // controls (a message): the large title, as with the grid there.
                Column {
                    Header(topInsetPx, busy, compact = narrow)
                    if (controls) Controls(ui.category, onCategory = { categoryOpen = true }, onNow = host::now, tints = tints, top = COMPACT_CONTROLS_TOP)
                }
            }
        }
        if (controls && ui.days.size > 1) DayTabs(ui.days, ui.dayIndex, host::pickDay)
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val area = maxHeight
            GridCard(host.grid, withGrid, ui.bottomPadPx, programme.value, tints)
            // A short list (three favourites): the room under the grid's last row says why, and
            // offers every channel, instead of ~40% of the page left as an empty black void.
            if (withGrid) ShortListFooter(host.grid, ui.category, area - bottom, tints, onAll = { host.pickCategory(null) })
            when (view) {
                GuideView.Waiting -> Box(Modifier.fillMaxSize().padding(bottom = bottom), contentAlignment = Alignment.Center) {
                    // Composed only on screen: a hidden section asks for no frames.
                    if (ui.shown) LumoraLoading()
                }
                is GuideView.Message -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Box(Modifier.fillMaxWidth().heightIn(min = (area - bottom).coerceAtLeast(0.dp)), contentAlignment = Alignment.Center) {
                        if (ui.busy) {
                            // Load guide tapped (or a refresh running): the guide is on its way.
                            if (ui.shown) LumoraLoading()
                        } else if (ui.offline) {
                            // Waiting for a connection is not "loading": it said so with a spinner for ever.
                            LumoraEmptyState(
                                icon = LumoraIcons.offline,
                                title = stringResource(R.string.curtain_waiting_network),
                                body = stringResource(R.string.guide_waiting_hint),
                                modifier = Modifier.padding(vertical = 24.dp),
                            )
                        } else {
                            LumoraEmptyState(
                                icon = messageIcon(view.what),
                                title = view.title,
                                body = view.body?.takeIf { it.isNotBlank() },
                                action = view.action?.let { it to { host.messageAction(view.what) } },
                                modifier = Modifier.padding(vertical = 24.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(bottom))
                }
                GuideView.Grid -> Unit
            }
        }
    }

    if (categoryOpen) {
        var cats by remember { mutableStateOf<GuideCategories?>(null) }
        LaunchedEffect(Unit) {
            cats = host.categories()
            if (cats == null) categoryOpen = false
        }
        cats?.let { c ->
            CategorySheet(
                c,
                onPick = { i -> if (i in c.values.indices) host.pickCategory(c.values[i]) },
                onDismiss = { categoryOpen = false },
            )
        }
    }

    val key = programme.value
    if (key != null) {
        var info by remember(key) { mutableStateOf<ProgrammeInfo?>(null) }
        LaunchedEffect(key) {
            val found = host.programme(key)
            // Gone from the guide (a refresh, after a fold): nothing to show.
            if (found == null) programme.value = null else info = found
        }
        info?.let { i ->
            val context = LocalContext.current
            val set = remember(i) { Reminders.isSet(context, i.ch, i.p) }
            ProgrammeSheet(
                channel = i.ch.name,
                logo = i.ch.logo,
                p = i.p,
                canCatchUp = i.canCatchUp,
                reminderSet = set,
                onWatchLive = { host.watchLive(i) },
                onCatchUp = { host.catchUp(i) },
                onReminder = { wasSet ->
                    host.toggleReminder(i, wasSet)
                    // Set: the grid goes to the programme, so its bell and reminder fill show beside
                    // the notice's Undo (round 3 critics: it was set off screen, with nothing to see).
                    if (!wasSet) host.grid.reveal(i.ch.id, i.p.startMs)
                },
                onDismiss = { programme.value = null },
            )
        }
    }
}

/**
 * The page's header: the kit's top app bar ([LumoraTopAppBar], large), "TV Guide" with "Live TV" as
 * its subtitle under it, as Edit categories (the other page of Live TV) and the category pages say
 * where they belong: one parent-to-child pattern, in ink, never the accent on chrome text (round 3
 * critics: an orange "Live TV" overline over the title was a private header of its own,
 * DESIGN_ONE_SYSTEM 1). No navigation icon of its own: the shell's chip row sits in the bar's
 * collapsed row, and its back chip is the page's back. Pinned: the grid is a hand-drawn View that
 * scrolls itself (no nested scroll to drive a collapse).
 *
 * [compact] (a narrow window: the cover screen, a phone): the bar in its collapsed row, the kit's
 * collapsed title and subtitle beside the shell's back chip (the navigation slot holds the chip's
 * room, [SHELL_BACK_ROOM], so the title starts where it does after any page's Back) and clear of the
 * profile at the row's end. Round 4 critics: the display-size title pinned over the grid ate about a
 * third of the 384dp cover screen's height (the grid started ~33% down, ~7 channel rows), the
 * timeline, the page's real content, got what was left; the channel guide's header collapses to
 * the same row. Wide (unfolded), the large title shares its row with the controls, as before.
 * [busy]: the bare loading shapes at the bar's end while a guide download runs behind the grid
 * (compact: in the collapsed row, before the profile). [topInsetPx]: the status bar's height, read
 * while the bar is measured.
 */
@Composable
private fun Header(topInsetPx: () -> Int, busy: Boolean, modifier: Modifier = Modifier, compact: Boolean = false) {
    // Not saved (a fold changes the window and so the header): the collapsed row from the first
    // frame when compact (the bar holds the offset inside its limit once measured), else expanded.
    val barState = remember(compact) {
        TopAppBarState(
            initialHeightOffsetLimit = -Float.MAX_VALUE,
            initialHeightOffset = if (compact) -Float.MAX_VALUE else 0f,
            initialContentOffset = 0f,
        )
    }
    val pinned = TopAppBarDefaults.pinnedScrollBehavior(barState)
    Box(modifier.fillMaxWidth()) {
        LumoraTopAppBar(
            title = stringResource(R.string.tv_guide),
            subtitle = stringResource(R.string.tab_live),
            scrollBehavior = pinned,
            topInset = topInsetPx,
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            navigationIcon = if (compact) {
                { Spacer(Modifier.width(SHELL_BACK_ROOM)) }
            } else {
                null
            },
            modifier = if (compact) Modifier.padding(end = SHELL_PROFILE_ROOM) else Modifier,
        )
        if (busy) {
            LumoraLoading(
                contained = false,
                size = BUSY_SIZE,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = if (compact) SHELL_PROFILE_ROOM else PAGE_INSET,
                        bottom = if (compact) (COLLAPSED_ROW - BUSY_SIZE) / 2 else BUSY_BOTTOM,
                    ),
            )
        }
    }
}

/**
 * Tells the shell where the title starts (window px: the page runs edge to edge under the status
 * bar), so MainActivity.onOwnTitle ends its resting fade above it instead of running its 56dp over
 * the title. [compact]: the title and its subtitle are centred in the bar's collapsed row, on the
 * strip's line ([compactTitleTop]); wide, the large title sits under that row, below the full fade
 * (it keeps it). Nothing on this page goes under the strip (the grid scrolls inside its card under
 * the header), so the band stays out (0 scrolled). Sent on a change only, while the page is shown;
 * the shell keeps the report for the section and applies it whenever the guide is shown again.
 */
@Composable
private fun ReportOwnTitle(ui: GuideUi, host: GuideHost, compact: Boolean) {
    val offset = if (compact) compactTitleTop() else COLLAPSED_ROW
    val offsetPx = with(LocalDensity.current) { offset.roundToPx() }
    val inset = ui.topInsetPx
    val shown = ui.shown
    LaunchedEffect(host, shown, inset, offsetPx) {
        if (shown) host.ownTitle(inset + offsetPx)
    }
}

/**
 * The compact title's top under the status bar: LumoraTopAppBar centres the collapsed title
 * (rowHeader) and its subtitle (labelMedium) in its [COLLAPSED_ROW], so a larger font size moves it
 * up. At least 1dp (a title as tall as the row: no fade over it at all).
 */
@Composable
private fun compactTitleTop(): Dp {
    val type = MaterialTheme.typography
    val title = type.rowHeader.lineHeight
    val subtitle = type.labelMedium.lineHeight
    if (!title.isSp || !subtitle.isSp) return COMPACT_TITLE_TOP
    val block = with(LocalDensity.current) { title.toDp() + subtitle.toDp() }
    return ((COLLAPSED_ROW - block) / 2).coerceAtLeast(1.dp)
}

/**
 * The category (the kit's drop-down filter chip: the category sheet) and Now, under the title on a
 * narrow page: the chip at the start (as long as its label, at most the room Now leaves), Now at the
 * end. [top]: room over them (under the compact header's row).
 */
@Composable
private fun Controls(category: String, onCategory: () -> Unit, onNow: () -> Unit, tints: LumoraFieldTints?, top: Dp = 0.dp) {
    Row(Modifier.fillMaxWidth().padding(horizontal = PAGE_INSET).padding(top = top, bottom = 4.dp)) {
        ControlButtons(category, onCategory, onNow, categoryWidth = null, tints = tints)
    }
}

/**
 * The category chip and Now. The category is the kit's filter chip with its drop-down arrow
 * ([LumoraFilterChip], pill, the kit's chip height: Search's and Discover's chips that open a
 * sheet; round 2 critics: a full-width tonal button read as a text field, a third filter look in
 * the app), its label the category in use; narrowed to Favourites or one category it is "in use"
 * (the kit's tonal fill and tick), All channels is the plain chip. [categoryWidth] null: the chip
 * may take the row's free room (Now stays at the row's end); else at most that wide. On the title's
 * light ([tints]) the plain chip wears the field's tonal action (Live TV's Edit categories), not the
 * scheme's surface.
 */
@Composable
private fun RowScope.ControlButtons(category: String, onCategory: () -> Unit, onNow: () -> Unit, categoryWidth: Dp?, tints: LumoraFieldTints?) {
    val nowDescribed = stringResource(R.string.m3e_guide_now_cd)
    if (categoryWidth != null) {
        CategoryChip(category, onCategory, tints, Modifier.align(Alignment.CenterVertically).widthIn(max = categoryWidth))
    } else {
        // The free room, the chip at its start (a short label leaves the rest empty, Now at the end).
        Box(Modifier.weight(1f).align(Alignment.CenterVertically), contentAlignment = Alignment.CenterStart) {
            CategoryChip(category, onCategory, tints)
        }
    }
    Spacer(Modifier.width(8.dp))
    Button(
        onClick = onNow,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.align(Alignment.CenterVertically).semantics { contentDescription = nowDescribed },
    ) {
        Text(stringResource(R.string.now), maxLines = 1)
    }
}

/** The category chip ([ControlButtons]): the category in use as its label, the category sheet on a tap. */
@Composable
private fun CategoryChip(category: String, onCategory: () -> Unit, tints: LumoraFieldTints?, modifier: Modifier = Modifier) {
    val described = stringResource(R.string.m3e_guide_category_cd, category)
    val narrowed = category.isNotBlank() && category != stringResource(R.string.all_channels)
    LumoraFilterChip(
        selected = narrowed,
        onClick = onCategory,
        label = category,
        dropDown = true,
        pill = true,
        colors = if (tints != null) {
            LumoraChipDefaults.colors(containerColor = tints.action, labelColor = MaterialTheme.colorScheme.onSurface)
        } else {
            LumoraChipDefaults.colors()
        },
        modifier = modifier
            .height(LumoraChipDefaults.Height)
            .semantics {
                contentDescription = described
                role = Role.DropdownList
            },
    )
}

/**
 * The days as an M3 secondary scrolling tab row: the selected label in ink (onSurface), the others
 * onSurfaceVariant, over a 3dp accent line. The title page's section tabs (DetailsScreen
 * SectionHeader) wear the same: one tab look in the app (DESIGN_ONE_SYSTEM 2).
 */
@Composable
private fun DayTabs(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val at = selected.coerceIn(0, labels.lastIndex)
    SecondaryScrollableTabRow(
        selectedTabIndex = at,
        containerColor = Color.Transparent,
        contentColor = cs.onSurface,
        edgePadding = PAGE_INSET - 4.dp,
        indicator = {
            TabRowDefaults.SecondaryIndicator(
                Modifier.tabIndicatorOffset(at, matchContentSize = true).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
                height = 3.dp,
                color = cs.primary,
            )
        },
        divider = {},
    ) {
        labels.forEachIndexed { i, label ->
            Tab(
                selected = i == at,
                onClick = { onPick(i) },
                text = { Text(label, maxLines = 1) },
                selectedContentColor = cs.onSurface,
                unselectedContentColor = cs.onSurfaceVariant,
            )
        }
    }
}

/**
 * The grid in its card: on the page's side inset (the title, the category and Now line up with it), running down under the floating tab bar (the grid's
 * bottom padding lets its last rows scroll clear of it). Always composed (the one EpgGridView of the
 * page view stays attached); with a message up it draws nothing and the card has no fill.
 */
@Composable
private fun GridCard(grid: EpgGridView, shown: Boolean, bottomPx: Int, selected: ProgrammeKey?, tints: LumoraFieldTints?) {
    val cs = MaterialTheme.colorScheme
    // The show on now's progress and live dot: the page's accent, as the now line, the tabs, Now
    // and the channel list's bars (round 4: the art glow read as a second, salmon accent in the grid).
    val glow = cs.primary
    // Live TV's tonal logo plate (LumoraLogoPlate's MIXED plate).
    val plate = colorResource(R.color.button_tonal)
    val colors = remember(cs, glow, plate, tints) {
        // On the title's light the card and its cells are the field's own tints, one family with
        // Live TV's cards (round 2 critics: a #211A16 card of grey-brown cells on a maroon page): the
        // card the field's base tint (lifted, under the rows' chroma: the raw mid tone was a
        // saturated #500000 slab, round 4 critics), ended cells Live TV's card, upcoming ones a tone
        // up, a reminder the tonal action; Living art off, the scheme's containers as before. Same
        // ladder either way.
        val card = tints?.base ?: cs.surfaceContainerLow
        val cell = tints?.raised ?: cs.surfaceContainerHighest
        val past = tints?.card ?: cs.surfaceContainerHigh
        EpgGridView.Colors(
            ink = cs.onSurface.toArgb(),
            inkSecondary = cs.onSurfaceVariant.toArgb(),
            background = card.toArgb(),
            cell = cell.toArgb(),
            // Ended: a step under the upcoming cells, never near-black (round 4: unreadable).
            cellPast = past.toArgb(),
            // On now: tonal (a touch of the accent over the upcoming cell), its progress in the
            // glow. The strong accent container and the halo are the selected cell's alone (round 1:
            // every show on now in the accent container made All channels a wall of colour).
            cellNow = cs.primary.copy(alpha = 0.16f).compositeOver(cell).toArgb(),
            inkNow = cs.onSurface.toArgb(),
            // The ruler's half-hour ticks (the grid has no hairlines any more, round 4).
            divider = cs.onSurfaceVariant.copy(alpha = 0.45f).toArgb(),
            nowLine = cs.primary.toArgb(),
            glow = glow.toArgb(),
            plate = plate.toArgb(),
            track = cs.onSurface.copy(alpha = 0.16f).toArgb(),
            // Selected: a stronger touch of the accent over the same dark container, with light ink
            // and the halo (round 3: primaryContainer came out a mid-tone orange-red with black
            // ink and a black progress bar, like a warning tile).
            cellSelected = cs.primary.copy(alpha = 0.30f).compositeOver(cell).toArgb(),
            inkSelected = cs.onSurface.toArgb(),
            // A reminder: a tonal state (the secondary container, as a selected filter chip; on the
            // field its tonal action) with its bell, never a stroke (round 1 critics: the accent rim
            // was the app's only outlined box).
            cellReminder = (tints?.action ?: cs.secondaryContainer).toArgb(),
            inkReminder = (if (tints != null) cs.onSurface else cs.onSecondaryContainer).toArgb(),
        )
    }
    AndroidView(
        factory = {
            // Re-hosted (a new composition of the same page view): out of the old holder first.
            (grid.parent as? ViewGroup)?.removeView(grid)
            grid
        },
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = GRID_INSET)
            // The grid paints its own card (it ends under the last row) and clips itself to its
            // rounded outline; this clip rounds all four corners too (round 4: the right ones were square).
            .clip(RoundedCornerShape(GRID_CORNER)),
        update = { g ->
            g.setColors(colors)
            // The programme whose sheet is open is the one lit cell.
            g.setSelected(selected?.channelId, selected?.startMs)
            if (g.paddingBottom != bottomPx) g.setPadding(0, 0, 0, bottomPx)
        },
    )
}

/**
 * Under the grid's last row when the rows end well above the floating tab bar: what the grid is
 * limited to (Favourites, or one category) and an "All channels" button (the category sheet's
 * second row). All channels needs no footer: the empty room is then just the end of the list.
 * The grid reports where its rows end ([EpgGridView.onRowsEnd]) when the list or its size changes,
 * never per frame.
 */
@Composable
private fun ShortListFooter(grid: EpgGridView, category: String, room: Dp, tints: LumoraFieldTints?, onAll: () -> Unit) {
    var rowsEndPx by remember(grid) { mutableIntStateOf(-1) }
    DisposableEffect(grid) {
        grid.onRowsEnd = { rowsEndPx = it }
        onDispose { grid.onRowsEnd = null }
    }
    val all = stringResource(R.string.all_channels)
    if (rowsEndPx < 0 || category.isBlank() || category == all) return
    val density = LocalDensity.current
    val end = with(density) { rowsEndPx.toDp() }
    if (room - end < FOOTER_MIN_ROOM) return
    val cs = MaterialTheme.colorScheme
    val favourites = category == stringResource(R.string.favorites)
    val line = if (favourites) stringResource(R.string.guide_footer_favorites) else stringResource(R.string.guide_footer_category, category)
    Column(
        Modifier.fillMaxWidth().padding(top = end + 28.dp, start = 32.dp, end = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            line,
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onAll, shapes = ButtonDefaults.shapes(), colors = fieldTonalButtonColors(tints)) {
            Icon(LumoraIcons.live, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(all, maxLines = 1)
        }
    }
}

/**
 * A tonal button on the title's light: the field's tonal action with the page's ink (Live TV's Edit
 * categories), never the scheme's brown secondaryContainer beside field-tinted cards; Living art off
 * ([tints] null), M3's own tonal colours.
 */
@Composable
private fun fieldTonalButtonColors(tints: LumoraFieldTints?): androidx.compose.material3.ButtonColors =
    if (tints != null) {
        ButtonDefaults.filledTonalButtonColors(containerColor = tints.action, contentColor = MaterialTheme.colorScheme.onSurface)
    } else {
        ButtonDefaults.filledTonalButtonColors()
    }

/** The footer shows only when this much room is left under the grid's rows. */
private val FOOTER_MIN_ROOM = 140.dp

/**
 * The category sheet: THE category sheet of Live TV's lists ([GroupedChoiceSheet] over
 * [com.fahadali.lumora.ui.channels.categoryChoices]): Favourites and All channels, Pinned, then the
 * line's categories grouped under their provider prefix with the prefix stripped, counts at the
 * rows' ends, the checked row in the kit's selected state. A tap slides the sheet away, then
 * [onDismiss] and [onPick].
 */
@Composable
private fun CategorySheet(cats: GuideCategories, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    GroupedChoiceSheet(
        title = stringResource(R.string.all_categories),
        groups = cats.groups,
        checked = cats.checked,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/**
 * Ends every "bring into view" at the page: the page scrolls itself (the grid, the message's scroll
 * column), and a request passed on to the View hierarchy collapsed the shell's hidden app bar.
 */
private object KeepBringIntoViewInPage : ModifierNodeElement<KeepBringIntoViewNode>() {
    override fun create() = KeepBringIntoViewNode()

    override fun update(node: KeepBringIntoViewNode) = Unit

    override fun hashCode(): Int = "KeepBringIntoViewInPage".hashCode()

    override fun equals(other: Any?): Boolean = other === this
}

private class KeepBringIntoViewNode : Modifier.Node(), BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) = Unit
}

private fun messageIcon(what: Int): ImageVector = when (what) {
    GuideView.NO_PLAYLIST -> Icons.AutoMirrored.Rounded.PlaylistPlay
    GuideView.NO_CHANNELS -> LumoraIcons.live
    else -> LumoraIcons.calendar
}

/** The channel guide's still top wash (ChannelGuideScreen): the glow at 10%, gone by 45% of the height. */
internal fun Modifier.guideWash(glow: Color): Modifier = drawWithCache {
    val brush = Brush.verticalGradient(
        0f to glow.copy(alpha = 0.10f),
        0.2f to glow.copy(alpha = 0.06f),
        0.45f to Color.Transparent,
    )
    onDrawBehind { drawRect(brush) }
}

/** The page's side inset: the title, the controls and the tabs line up on it. */
private val PAGE_INSET = 16.dp

/** The loading shapes' room under them at the header's end (level with the title's line). */
private val BUSY_BOTTOM = 20.dp

/** The loading shapes by the title. */
private val BUSY_SIZE = 36.dp

/**
 * The compact header's navigation slot: the room of the shell's back chip in the same row (the
 * chip's 52dp box 16dp in, as the kit's own Back, LumoraNavButton: 12dp + 52dp), so the collapsed
 * title starts where it does after any page's Back.
 */
private val SHELL_BACK_ROOM = 64.dp

/** The compact header keeps clear of the shell's profile at the row's end (its 52dp box 16dp in, and 4dp of air). */
private val SHELL_PROFILE_ROOM = 72.dp

/** The bar's collapsed row (TopAppBarDefaults.LargeAppBarCollapsedHeight): the compact header's height under the status bar. */
private val COLLAPSED_ROW = TopAppBarDefaults.LargeAppBarCollapsedHeight

/** The compact title's top under the status bar when the type has no line heights to centre it by (M3's: ~10dp). */
private val COMPACT_TITLE_TOP = 10.dp

/** Room between the compact header's row and the category / Now row. */
private val COMPACT_CONTROLS_TOP = 4.dp

/** Unfolded, the category and Now sit this far above the header's bottom: level with the title and its subtitle. */
private val WIDE_CONTROLS_BOTTOM = 24.dp

/** From this width (unfolded) the controls sit at the end of the title's row, the category this wide. */
private val WIDE_HEADER = 600.dp
private val CATEGORY_WIDE = 280.dp

/** The grid's card: on the page inset like the title and the controls (round 4: it sat 6dp further out). */
private val GRID_INSET = PAGE_INSET
private val GRID_CORNER = 24.dp
