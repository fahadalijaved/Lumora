@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.guide

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.unit.DpSize
import com.fahadali.lumora.ui.m3e.components.LumoraLogoPlate
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.ripple
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import com.fahadali.lumora.ui.m3e.components.HaloTarget
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import com.fahadali.lumora.ui.browse.CategoryPagesTheme
import com.fahadali.lumora.ui.browse.LocalCategoryPagesPalette
import com.fahadali.lumora.ui.m3e.components.LumoraFieldTints
import com.fahadali.lumora.ui.m3e.components.LocalLumoraFieldTints
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import androidx.compose.ui.graphics.asImageBitmap
import coil3.imageLoader
import coil3.request.allowHardware
import coil3.toBitmap
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.data.xtream.EpgEntry
import com.fahadali.lumora.ui.m3e.components.LumoraEmptyState
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBar
import androidx.compose.foundation.layout.size
import java.time.LocalDate
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import com.fahadali.lumora.ui.m3e.components.lumoraTopEdgeFade
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.platform.LocalDensity
import com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/** What one channel's guide shows; written by GuideActivity, read by [ChannelGuideScreen]. */
internal class ChannelGuideUi {
    /** The channel's name (the bar's title). */
    var title by mutableStateOf("")
    var view by mutableStateOf<ChannelGuideView>(ChannelGuideView.Loading)

    /** Bumped when a reminder is set or cancelled (an Undo too): the rows read their state again. */
    var reminders by mutableIntStateOf(0)

    /** The channel's playlist (null until it has loaded): the categories pages' palette is restored from it. */
    var playlistId by mutableStateOf<Long?>(null)
}

internal sealed interface ChannelGuideView {
    data object Loading : ChannelGuideView

    /** Nothing to show: no guide ([failed] false), or it couldn't load ([retry]: Try again). */
    data class Message(val title: String, val body: String, val retry: Boolean, val failed: Boolean) : ChannelGuideView

    /**
     * The programmes by day. [jump]: this list jumps to what's on now (not when the same list is only
     * re-marked with its recordings). [version] tells one list from the next.
     */
    data class Days(
        val days: List<LocalDate>,
        val byDay: Map<LocalDate, List<EpgEntry>>,
        val jump: Boolean,
        val version: Int,
    ) : ChannelGuideView
}

/** What the page asks of GuideActivity (which keeps the rules: catch-up, reminders, playing). */
internal interface ChannelGuideHost {
    fun back()

    /**
     * A tap on a row: on now plays live, aired with an archive plays catch-up, aired without one says
     * so. False: an upcoming show, which the page answers with its sheet.
     */
    fun play(e: EpgEntry): Boolean

    fun canCatchUp(e: EpgEntry): Boolean

    fun watchLive()

    fun catchUp(e: EpgEntry)

    /** The entry as a programme (the sheet's, the reminders'). */
    fun programme(e: EpgEntry): ProgrammeEntity

    fun channelName(): String

    /** The channel's logo (the sheet's glowing tile); null: its initials. */
    fun channelLogo(): String? = null

    fun isReminderSet(e: EpgEntry): Boolean

    fun toggleReminder(e: EpgEntry, wasSet: Boolean)

    fun retry()

    /** "20:00 – 21:00". */
    fun timeRange(e: EpgEntry): String

    /** Today, Yesterday, Tomorrow, else "Fri, 31 Oct". */
    fun dayLabel(d: LocalDate): String
}

/**
 * One channel's guide (W1-GUIDE): the M3E top app bar (the channel, "TV Guide", Back), the days as a
 * tab row, and the day's programmes as segmented rows: the time over the title, the description
 * under it, and at the end what can be done now (Watch live on the show on now, Catch up on an aired
 * show with a recording, Remind me on an upcoming one). Aired shows without a recording are dimmed.
 * A tap does the row's thing (an upcoming show: its sheet); a long press opens the programme sheet.
 *
 * The day, each day's place in the list and the open sheet (the programme's start) are saved state:
 * a fold keeps them.
 */
@Composable
internal fun ChannelGuideScreen(ui: ChannelGuideUi, host: ChannelGuideHost) {
    // Lumora light, the same as the TV guide and Live TV it opens from (round 4: this page and its
    // programme sheet were the neutral graphite next to the tinted Live tab): the categories pages'
    // palette, else the playlist's last channel's, put into this activity's LumenHost while shown.
    // The page stands on the same base as the main guide (round 2 critics: a flat grey-brown page
    // beside the Guide's title-coloured one): the palette's deep page colour while Living art is on.
    // Its programme rows and their round actions are that palette's field tints (LumoraFieldTints,
    // Live TV's cards and Events now, the main guide's cells), never the scheme's grey-brown
    // surfaceContainers and brown secondaryContainer on the red page (round 2 critics: grey slabs on
    // a red field). The palette is read in the same frame as the scheme (LocalCategoryPagesPalette,
    // as the main guide; onPalette came a frame late: a plain first frame).
    val context = androidx.compose.ui.platform.LocalContext.current
    val living = remember(context) { com.fahadali.lumora.ui.lumen.LumoraPrefs.livingArt(context) }
    // None known at all: the system palette's field, as Live TV and the main guide.
    val system = remember(context) { com.fahadali.lumora.ui.lumen.ArtPalette.system(context) }
    CategoryPagesTheme(record = false, playlistId = ui.playlistId) {
        val roles = if (living) (LocalCategoryPagesPalette.current ?: system).page(com.fahadali.lumora.ui.m3e.isNight()) else null
        val base = roles?.let { Color(it.deep).copy(alpha = 1f) }
        val tints = remember(roles) { roles?.let { LumoraFieldTints.of(it) } }
        // The kit's own local (round 4 critics: a private one here left the kit blind to the page's
        // light): the bar's back and logo discs, the programme sheet and its actions wear the same
        // field tints as the rows, never the scheme's grey-brown containers over the maroon page.
        CompositionLocalProvider(LocalLumoraFieldTints provides tints) { ChannelGuideContent(ui, host, base) }
    }
}

@Composable
private fun ChannelGuideContent(ui: ChannelGuideUi, host: ChannelGuideHost, base: Color?) {
    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        snapAnimationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
    )
    var dayEpoch by rememberSaveable { mutableLongStateOf(NONE) }
    var openStart by rememberSaveable { mutableLongStateOf(NONE) }
    val view = ui.view
    val days = (view as? ChannelGuideView.Days)?.days.orEmpty()
    // The day kept (a fold, a re-marked list), else today, else the last one there is.
    val day: LocalDate? = remember(days, dayEpoch) {
        if (days.isEmpty()) null
        else days.firstOrNull { it.toEpochDay() == dayEpoch } ?: LocalDate.now().takeIf { it in days } ?: days.last()
    }
    LaunchedEffect(day) { if (day != null) dayEpoch = day.toEpochDay() }
    val horizontal = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    // Lumora light as the main guide (round 2: this page was a flat near-black next to it): the
    // TV Guide's page colour under the same still wash of the page's glow, drawn with the page and
    // cached per size and colour (no per-frame work). The bar and the tabs are clear over it.
    val wash = LocalLumoraGlow.current.takeIf { it.isSpecified } ?: cs.primary

    // The bar and the tabs over the list in one Column, not a Scaffold's topBar (round 3): after a
    // recreate the Scaffold's top padding was the collapsed bar's while the restored bar drew
    // expanded, and the first card sat under the tabs. The list never scrolls under the header
    // anyway, so the list simply starts where the header ends, whatever height it has.
    Column(
        Modifier
            .fillMaxSize()
            // The TV Guide's page colour: the aired cards (surfaceContainer) stand on it like the others
            // (on surfaceContainer the first, past row had no card at all).
            .background(base ?: cs.surface)
            .guideWash(wash)
            .nestedScroll(scrollBehavior.nestedScrollConnection),
    ) {
        // The header on the list's column (round 2: unfolded, the back, the title and the tabs
        // sat at the window's left edge while the list was centred at MAX_WIDTH).
        Box(Modifier.fillMaxWidth().windowInsetsPadding(horizontal), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = MAX_WIDTH).fillMaxWidth()) {
                LumoraTopAppBar(
                    title = ui.title,
                    subtitle = stringResource(R.string.tv_guide),
                    // The main guide's bold display title and its tonal round back (one guide, one look).
                    large = true,
                    scrollBehavior = scrollBehavior,
                    // The kit's tonal round back: the shell's back chip, the same on every page.
                    onBack = host::back,
                    // One band with the day tabs under it, collapsed or not: clear over the page's
                    // wash (the list never scrolls under the bar: it starts below the tabs).
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                    // The channel's logo where the main guide has the avatar: whose guide this is.
                    // Round on the bar's round action slot, filling it exactly (round 3 critics: a
                    // rounded-square plate with 12dp of end padding sat off centre on the slot's larger
                    // circle, "a square on a circle"; CLAUDE.md: a round avatar fills its circle).
                    actions = {
                        // Round 4 critics: the plate's own side padding (5%) let a wide wordmark
                        // ("THE DEVILS") run into the circle's curve. The logo sits in the circle's
                        // inscribed area instead ([HeaderLogo]).
                        HeaderLogo(
                            url = host.channelLogo(),
                            name = ui.title.ifEmpty { host.channelName() },
                        )
                    },
                )
                // The page's main action, whatever the list shows: the channel live, with Lumora's halo.
                WatchLive(host::watchLive, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp))
                if (days.size > 1 && day != null) {
                    DayRow(days.map(host::dayLabel), days.indexOf(day)) { i -> dayEpoch = days[i].toEpochDay() }
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .windowInsetsPadding(horizontal),
            contentAlignment = Alignment.TopCenter,
        ) {
            when (view) {
                ChannelGuideView.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LumoraLoading() }
                is ChannelGuideView.Message -> Message(
                    if (view.failed) LumoraIcons.error else LumoraIcons.calendar,
                    view.title,
                    view.body,
                    action = if (view.retry) stringResource(R.string.try_again_short) to host::retry else null,
                )
                is ChannelGuideView.Days -> if (day != null) {
                    key(day) { DayList(view, day, ui, host) { openStart = it.startMs } }
                }
            }
        }
    }

    // The open sheet: its programme once the list (made again after a fold) has it.
    val shown = view as? ChannelGuideView.Days
    val open = remember(shown, openStart) {
        if (openStart == NONE) null else shown?.byDay?.values?.firstNotNullOfOrNull { list -> list.firstOrNull { it.startMs == openStart } }
    }
    LaunchedEffect(shown, open) {
        // The list is there and the programme isn't any more: nothing to show.
        if (openStart != NONE && shown != null && open == null) openStart = NONE
    }
    if (open != null) {
        val set = remember(open.startMs, ui.reminders) { host.isReminderSet(open) }
        ProgrammeSheet(
            channel = host.channelName(),
            logo = host.channelLogo(),
            p = remember(open) { host.programme(open) },
            canCatchUp = host.canCatchUp(open),
            reminderSet = set,
            onWatchLive = host::watchLive,
            onCatchUp = { host.catchUp(open) },
            onReminder = { wasSet -> host.toggleReminder(open, wasSet) },
            onDismiss = { openStart = NONE },
        )
    }
}

/** The days: an M3 secondary scrolling tab row on the bar's band, the selected one over the accent line. */
@Composable
private fun DayRow(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val at = selected.coerceIn(0, labels.lastIndex)
    SecondaryScrollableTabRow(
        selectedTabIndex = at,
        containerColor = Color.Transparent,
        contentColor = cs.onSurface,
        edgePadding = 12.dp,
        indicator = {
            TabRowDefaults.SecondaryIndicator(
                Modifier.tabIndicatorOffset(at, matchContentSize = true).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
                height = 3.dp,
                color = cs.primary,
            )
        },
        // As the main guide's day tabs: no full-width rule under them.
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

/** A day's programmes; a new list (or another day) starts at what's on now. */
@Composable
private fun DayList(
    view: ChannelGuideView.Days,
    day: LocalDate,
    ui: ChannelGuideUi,
    host: ChannelGuideHost,
    onOpen: (EpgEntry) -> Unit,
) {
    val entries = view.byDay[day].orEmpty()
    // The row before what's on now (or the top: a day that is over, or still to come).
    val nowIndex = { (entries.indexOfFirst { System.currentTimeMillis() < it.endMs } - 1).coerceAtLeast(0) }
    // A day opens at now from its first layout; after a fold its saved place wins.
    val list = rememberLazyListState(initialFirstVisibleItemIndex = remember { nowIndex() })
    // Saved with the list: true once this day's list has been laid out, so a composition that finds
    // it true is a restore (a fold, a recreate).
    var placed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!placed) {
            placed = true
            return@LaunchedEffect
        }
        // Restored (round 2): the saved offset, laid out at the new width, left a card cut to a thin
        // sliver under the tabs, the show on now among them. Settle on a card's edge, and when the
        // card cut is the one on now (or one after it), on now, as a new list opens.
        val first = snapshotFlow { list.layoutInfo.visibleItemsInfo.firstOrNull() }.filterNotNull().first()
        if (list.firstVisibleItemScrollOffset == 0) return@LaunchedEffect
        val now = nowIndex()
        val target = when {
            first.index in (now + 1)..(now + 2) -> now
            list.firstVisibleItemScrollOffset > first.size / 2 -> first.index + 1
            else -> first.index
        }
        list.scrollToItem(target.coerceIn(0, (entries.size - 1).coerceAtLeast(0)))
    }
    var seen by remember { mutableIntStateOf(view.version) }
    LaunchedEffect(view.version) {
        if (view.version == seen) return@LaunchedEffect
        seen = view.version
        // A new list jumps to now again; the same list re-marked with its recordings stays put.
        if (view.jump) list.scrollToItem(nowIndex())
    }
    if (entries.isEmpty()) {
        Message(LumoraIcons.calendar, stringResource(R.string.no_epg), stringResource(R.string.r3_lists_guide_day_empty_hint), null)
        return
    }
    val nav = WindowInsets.navigationBars.asPaddingValues()
    LazyColumn(
        state = list,
        modifier = Modifier
            .widthIn(max = MAX_WIDTH)
            .fillMaxSize()
            // Edge protection under the tabs: a card scrolled up melts away over 16dp instead of ending
            // in a hard cut sliver (round 2). Only over a card actually cut by the tabs (round 3
            // critics: a list opened at now, whole first card at the top, had a dark fade over that
            // card's top edge), read in the draw phase. W5: the ramp is a layer bounded to the 16dp
            // strip (lumoraTopEdgeFade), never the whole list offscreen; uncut, nothing extra is drawn.
            .lumoraTopEdgeFade(TOP_FADE) { if (list.canScrollBackward && list.firstVisibleItemScrollOffset > 0) 1f else 0f },
        // No top padding: a card scrolled up ends at the tab row's edge (with 8dp of padding its
        // last sliver showed in a gap under the tabs, like a rendering glitch). The first card's
        // own top margin keeps the room at rest.
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = nav.calculateBottomPadding() + 16.dp),
    ) {
        itemsIndexed(entries, key = { _, e -> e.startMs }, contentType = { _, _ -> "programme" }) { i, e ->
            ProgrammeRow(e, i, entries.size, ui, host, onOpen)
        }
    }
}

/**
 * One programme as a row of the day's M3E segmented group (round 1 critics: separate 16dp cards
 * 8dp apart were a second list style beside Live TV's Events now, the Channels list and Edit
 * categories): large corners only at the group's ends, the segmented gap between rows. The time
 * over its title, its description, and the action it has now as one tonal round button (Watch live / Catch up / Remind
 * me). The show on now is the main guide's tonal on-now cell with Lumora light (the halo); an
 * aired show without a recording is dimmed.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProgrammeRow(e: EpgEntry, index: Int, count: Int, ui: ChannelGuideUi, host: ChannelGuideHost, onOpen: (EpgEntry) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val now = remember(e.startMs, e.endMs, e.hasArchive) { System.currentTimeMillis() }
    val onNow = now in e.startMs until e.endMs
    val aired = e.endMs <= now
    val catchUp = aired && host.canCatchUp(e)
    val upcoming = e.startMs > now
    // On now: the main guide's on-now cell (a touch of the accent over the highest container, its
    // ink), with the soft halo: the same state looks the same on both guides (round 2: here it was
    // a loud primaryContainer with dark ink, there a muted tonal cell).
    // On the title's light ([LocalLumoraFieldTints]) the rows are Live TV's cards: an upcoming show
    // the field's card (Live TV's rows, Events now), an aired one a step under it (the field's base
    // tint: darker and less saturated than the card, so the past recedes, round 4 critics; still a
    // card on the deep page), the show on now the main guide's on-now cell (the accent's touch over
    // its cell tone). Living art off: the scheme's containers, the same ladder.
    val tints = LocalLumoraFieldTints.current
    val container = when {
        onNow -> cs.primary.copy(alpha = NOW_TINT).compositeOver(tints?.raised ?: cs.surfaceContainerHighest)
        aired -> tints?.base ?: cs.surfaceContainer
        else -> tints?.card ?: cs.surfaceContainerHighest
    }
    val ink = cs.onSurface
    val inkSecondary = cs.onSurfaceVariant
    val press = remember { MutableInteractionSource() }
    val describe = e.description?.takeIf { it.isNotBlank() }
    // An upcoming show's reminder, read again when one is set or cancelled (an Undo too).
    val reminded = remember(e.startMs, upcoming, ui.reminders) { upcoming && host.isReminderSet(e) }
    // The segmented group's shape for this row (round 2 critics: the default segmented corners read
    // as near-square cards on these tall rows): the grid card's large corners at the group's two
    // ends, small ones inside it.
    val shape = remember(index, count, onNow) {
        val first = index == 0
        val last = index == count - 1
        // The show on now stands out of the group as the M3E selected segment does: rounded all
        // round, so its halo follows a card's outline (on 4dp inner corners it read as a boxed rim).
        if (onNow) return@remember RoundedCornerShape(NOW_CORNER)
        RoundedCornerShape(
            topStart = if (first) OUTER_CORNER else INNER_CORNER,
            topEnd = if (first) OUTER_CORNER else INNER_CORNER,
            bottomStart = if (last) OUTER_CORNER else INNER_CORNER,
            bottomEnd = if (last) OUTER_CORNER else INNER_CORNER,
        )
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = if (index > 0) ListItemDefaults.SegmentedGap else FIRST_TOP)
            // Aired with nothing to play: dimmed (a tap still says why).
            .then(if (aired && !catchUp) Modifier.alpha(PAST_ALPHA) else Modifier)
            // On now: tonal fill + the soft halo, no rim (round 5: the 1.5dp rim read as an outlined box).
            // In the page's accent (round 3 critics: the page glow's own hue came out a muddy red
            // outline beside the peach accent), the small reach: a soft light, not a second outline.
            .lumoraGlow(shape, press, selected = onNow, color = if (onNow) cs.primary else androidx.compose.ui.graphics.Color.Unspecified, halo = LumoraGlowDefaults.HaloSmall, rim = false)
            .clip(shape)
            .background(container)
            .indication(press, ripple())
            .combinedClickable(
                interactionSource = press,
                indication = null,
                onClick = { if (!host.play(e)) onOpen(e) },
                onLongClick = { onOpen(e) },
            )
            .heightIn(min = 72.dp)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(host.timeRange(e), style = type.labelLarge, color = inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                e.title,
                style = type.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (describe != null) {
                Text(describe, style = type.bodyMedium, color = inkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            // The reminder shows on the card itself (the grid's bell too), not only in the button.
            if (reminded) {
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(GuideIcons.reminderSet, contentDescription = null, tint = cs.primary, modifier = Modifier.size(16.dp))
                    Text(
                        stringResource(R.string.m3e_guide_reminder_on),
                        style = type.labelMedium,
                        color = cs.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
        // One treatment for every action: a tonal round button. On the field, the field's tonal
        // action (Live TV's Edit categories, the main guide's buttons) with the page's ink, never the
        // scheme's brown secondaryContainer on a red row.
        val actionColors = if (tints != null) {
            IconButtonDefaults.filledTonalIconButtonColors(containerColor = tints.action, contentColor = cs.onSurface)
        } else {
            IconButtonDefaults.filledTonalIconButtonColors()
        }
        when {
            onNow -> FilledTonalIconButton(onClick = host::watchLive, shapes = IconButtonDefaults.shapes(), colors = actionColors) {
                Icon(LumoraIcons.live, contentDescription = stringResource(R.string.watch_live))
            }
            catchUp -> FilledTonalIconButton(onClick = { host.catchUp(e) }, shapes = IconButtonDefaults.shapes(), colors = actionColors) {
                Icon(LumoraIcons.catchUp, contentDescription = stringResource(R.string.catch_up))
            }
            upcoming -> {
                val set = reminded
                FilledTonalIconToggleButton(
                    checked = set,
                    onCheckedChange = { host.toggleReminder(e, set) },
                    shapes = IconButtonDefaults.toggleableShapes(),
                    // Unset: the same tonal fill and light glyph as Watch live / Catch up beside it
                    // (round 3: the toggle's own unchecked colours drew a black bell). Set: the
                    // accent fill (the tonal default barely differed from "Remind me"). On the field,
                    // unset is the field's tonal action, as its neighbours.
                    colors = IconButtonDefaults.filledTonalIconToggleButtonColors(
                        containerColor = tints?.action ?: cs.secondaryContainer,
                        contentColor = if (tints != null) cs.onSurface else cs.onSecondaryContainer,
                        checkedContainerColor = cs.primary,
                        checkedContentColor = cs.onPrimary,
                    ),
                ) {
                    Icon(
                        if (set) GuideIcons.reminderSet else GuideIcons.remind,
                        contentDescription = stringResource(if (set) R.string.cancel_reminder else R.string.remind_me),
                    )
                }
            }
        }
    }
}

/** Watch live: a filled M3E button with Lumora's halo (lit at rest, brighter pressed). */
@Composable
private fun WatchLive(onClick: () -> Unit, modifier: Modifier) {
    val shapes = ButtonDefaults.shapes()
    val press = remember { MutableInteractionSource() }
    // In a HaloTarget (round 3 critics: on the button's own modifier the halo hugged the 48dp touch
    // box, not the 40dp pill, and left hard dark bands of page above and below the pill).
    HaloTarget(modifier) {
        Button(
            onClick = onClick,
            shapes = shapes,
            interactionSource = press,
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            modifier = Modifier
                .lumoraGlow(shapes.shape, press, rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false),
        ) {
            Icon(LumoraIcons.live, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.watch_live), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The page's empty, error and day-empty state, centred; it scrolls on a short screen. */
@Composable
private fun Message(icon: ImageVector, title: String, body: String?, action: Pair<String, () -> Unit>?) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().heightIn(min = h), contentAlignment = Alignment.Center) {
                LumoraEmptyState(icon = icon, title = title, body = body, action = action, modifier = Modifier.padding(vertical = 32.dp))
            }
        }
    }
}

private const val NONE = Long.MIN_VALUE

/** The on-now card's tint: the main guide's cellNow (GuideScreen's GridCard). */
private const val NOW_TINT = 0.16f

/** The list's soft top edge under the tabs. */
private val TOP_FADE = 16.dp

/** An aired show without a recording. */
private const val PAST_ALPHA = 0.55f

/** The room above the group's first row. */
private val FIRST_TOP = 8.dp

/** The segmented group's corners: large at its ends (as the grid card), small inside. */
private val OUTER_CORNER = 24.dp
private val INNER_CORNER = 4.dp

/** The show on now's card: rounded all round (its halo follows it). */
private val NOW_CORNER = 20.dp

/** The channel's logo in the bar. */
private val HEADER_LOGO = 48.dp

/**
 * The bar's round logo: a [HEADER_LOGO] circle on the plate tone the logo needs (LogoTone, as
 * LumoraLogoPlate: a light logo on the dark plate, a dark one on the light plate), the logo fitted
 * inside the circle's inscribed area (any shape of logo stays clear of the curve), the channel's
 * initials on its title colours when there is no logo. Never lit at rest (glow is state only).
 * Coil's app loader (LumoraApp.imageHttp's pool); one small software decode per channel.
 */
@Composable
private fun HeaderLogo(url: String?, name: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val density = LocalDensity.current
    val u = url?.trim()?.takeIf { it.isNotEmpty() }
    val boxW = with(density) { HEADER_LOGO_INNER_W.roundToPx() }
    val boxH = with(density) { HEADER_LOGO_INNER_H.roundToPx() }
    // null: loading; after the load a null bitmap means no logo (the initials).
    var loaded by remember(u) { mutableStateOf<Pair<androidx.compose.ui.graphics.ImageBitmap?, com.fahadali.lumora.ui.common.LogoTone.Tone?>?>(null) }
    LaunchedEffect(u) {
        if (u == null) {
            loaded = null to null
            return@LaunchedEffect
        }
        loaded = try {
            val req = coil3.request.ImageRequest.Builder(ctx).data(u)
                .allowHardware(false)
                .size(boxW.coerceAtLeast(1), boxH.coerceAtLeast(1))
                .scale(coil3.size.Scale.FIT)
                .precision(coil3.size.Precision.INEXACT)
                .build()
            val r = ctx.imageLoader.execute(req)
            if (r is coil3.request.SuccessResult) {
                val bmp = r.image.toBitmap()
                bmp.asImageBitmap() to com.fahadali.lumora.ui.common.LogoTone.of(u, bmp)
            } else {
                null to null
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            null to null
        }
    }
    val cs = MaterialTheme.colorScheme
    val state = loaded
    val bitmap = state?.first
    val failed = state != null && bitmap == null
    // On the title's light the dark plates are the field's tints, as the Back disc beside it (round 4
    // critics: a #4F4540 grey-brown circle over the maroon page); a dark logo keeps its light plate.
    val tints = LocalLumoraFieldTints.current
    val night = com.fahadali.lumora.ui.m3e.isNight()
    val plates = com.fahadali.lumora.ui.m3e.components.plateColors(cs)
    val plate = when (state?.second ?: com.fahadali.lumora.ui.common.LogoTone.cached(u)) {
        com.fahadali.lumora.ui.common.LogoTone.Tone.LIGHT -> plates.dark.takeIf { !night } ?: tints?.card ?: plates.dark
        com.fahadali.lumora.ui.common.LogoTone.Tone.DARK -> plates.light
        else -> androidx.compose.ui.graphics.lerp(tints?.action ?: cs.surfaceContainerHighest, cs.onSurfaceVariant, 0.14f)
    }
    Box(
        Modifier
            .size(HEADER_LOGO)
            .clip(CircleShape)
            .then(if (failed) Modifier.background(com.fahadali.lumora.ui.m3e.components.lumoraTitleBrush(name)) else Modifier.background(plate)),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> androidx.compose.foundation.Image(
                bitmap,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier.size(HEADER_LOGO_INNER_W, HEADER_LOGO_INNER_H),
            )
            failed -> Text(
                com.fahadali.lumora.ui.common.ChannelLogo.initials(name).ifEmpty { "#" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
            )
        }
    }
}

/**
 * The logo's box inside the 48dp circle: 34 x 26dp. A square logo fills 26 x 26 (corners 18.4dp
 * from the centre), a 3:1 wordmark 34 x 11 (19dp): both well inside the 24dp radius, with air.
 */
private val HEADER_LOGO_INNER_W = 34.dp
private val HEADER_LOGO_INNER_H = 26.dp

/** Unfolded, the list stops growing here, centred. */
private val MAX_WIDTH = 720.dp
