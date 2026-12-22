@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.LifecycleCoroutineScope
import com.fahadali.lumora.R
import com.fahadali.lumora.data.download.DownloadEvent
import com.fahadali.lumora.data.download.DownloadSummary
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.m3e.LumoraLightTheme
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadIndicator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The pill's rules (W6-DLVISIBLE), pure so DownloadPillRulesTest holds them: what it says, when it
 * shows, where it sits and how far it follows the bar.
 */
object DownloadPillRules {
    /** What the pill says. */
    enum class Say { NOTHING, DOWNLOADING, WAITING, FAILED }

    /** A download that just failed ([itemId], its [title]): said for [FLASH_MS], then gone. */
    data class Flash(val itemId: String, val title: String = "")

    /**
     * The pill's content: [count] downloads, [percent] their whole percent (null: no total known),
     * [itemId] and [title] a flash's.
     */
    data class Content(
        val say: Say,
        val count: Int = 0,
        val percent: Int? = null,
        val fraction: Float? = null,
        val itemId: String? = null,
        val title: String = "",
    )

    /** How long "Couldn't download X" stays (ms). */
    const val FLASH_MS = 3_000L

    /**
     * The pill flashes a FAILED download only. A finished one is said once, by Downloads' own
     * "Downloaded: X · View" notice at the end of its batch (it shows on the main screen, lifted
     * above the pill): a "Downloaded" flash at the same moment said it twice. A failure is the
     * pill's alone while it can say it (MainActivity is W6-DLFIX's DownloadNoticeHost).
     */
    fun flashes(e: DownloadEvent): Boolean = e is DownloadEvent.Failed

    /** Who says that a download failed while the main screen is in front ([failureBy]). */
    enum class By { PILL, NOTICE }

    /**
     * The main screen says EVERY failure itself while it is started (it is W6-DLFIX's
     * DownloadNoticeHost, whose hook can't tell whose download failed): the pill's "Couldn't
     * download X · View" for one of THIS profile's ([mine]) while the pill can say it
     * ([canAnnounce]); else (another profile's, or the pill stepped aside) the same words as the
     * notice Downloads puts on every other screen. Never both, never neither.
     */
    fun failureBy(mine: Boolean, canAnnounce: Boolean): By = if (mine && canAnnounce) By.PILL else By.NOTICE

    /**
     * Where it may show: on the pages whose lists keep its room above the bar
     * ([FloatingBarHider.extraRoom]): every main tab. Home, Movies, Series, Library and the guide
     * through padForFloatingBar / rememberShellBarPadding; Search, Live TV and the categories through
     * SearchFragment / BrowseFragment.updateBarPad (which re-pad on FloatingBarHider's settled
     * listener: it hears the room change). A page whose last row would sit under the pill (one that
     * works out its bottom room from the bar alone) goes in [PAGES_WITHOUT_ROOM]: the pill steps
     * aside over it.
     */
    fun keepsRoom(section: Int): Boolean = section !in PAGES_WITHOUT_ROOM

    /** None now: every main tab keeps the pill's room (round 1 critics: it vanished on Search and Live TV). */
    private val PAGES_WITHOUT_ROOM = emptySet<Int>()

    /**
     * For [s] (this profile's downloads) and a [flash]: the flash first; then what is on its way
     * (running, or queued and able to start: "2 downloading · 41%"); then, when that is all there
     * is, what waits for Wi-Fi. Paused, failed and finished ones alone say nothing (no pill).
     */
    fun content(s: DownloadSummary, flash: Flash?): Content = when {
        flash != null -> Content(Say.FAILED, itemId = flash.itemId, title = flash.title)
        s.active > 0 -> Content(Say.DOWNLOADING, s.active, s.fraction?.let { (it * 100).roundToInt().coerceIn(0, 100) }, s.fraction)
        s.waitingForWifi > 0 -> Content(Say.WAITING, s.waitingForWifi)
        else -> Content(Say.NOTHING)
    }

    /** Something to say (else the pill is gone and nothing of it is composed). */
    fun visible(c: Content): Boolean = c.say != Say.NOTHING

    /**
     * On screen now: something to say, the page uncovered (no curtain, "Who's watching?" or the
     * IPTV / Stremio question), the bar there, the profile FAB's menu closed (it steps aside), a
     * page that keeps its room ([pageKeepsRoom], [keepsRoom]), no list of downloads on the page
     * already saying it ([pageSaysIt]: Library while its Downloads section is on screen; there the
     * pill sat on the Continue card's Play at rest on the cover screen), and not over a hero page's
     * first screen ([pageTop]: Home, Movies and Series at rest, where it sat on the Continue row's
     * cards and their (i); the profile's ring says it there, [profileRing]).
     */
    fun shows(
        c: Content,
        covered: Boolean,
        barShown: Boolean,
        fabMenuOpen: Boolean,
        pageKeepsRoom: Boolean = true,
        pageSaysIt: Boolean = false,
        pageTop: Boolean = false,
    ): Boolean = visible(c) && !covered && barShown && !fabMenuOpen && pageKeepsRoom && !pageSaysIt && !pageTop

    /**
     * The ring round the profile (the strip's avatar, the profile FAB) while downloads run: only
     * where nothing else on the page says the same, so a percent is never on screen twice. It
     * steps back while the pill speaks for the page (something to say, the bar there, a page that
     * keeps its room, not a hero page's first screen [pageTop]) and while the page's own list says
     * it ([pageSaysIt]: Library's Downloads section). It does NOT come back for the pill's moments
     * aside (the FAB's menu, the curtain): those are brief (a ring there for a moment would only flicker).
     */
    fun profileRing(c: Content, barShown: Boolean, pageKeepsRoom: Boolean, pageSaysIt: Boolean, pageTop: Boolean): Boolean =
        !(visible(c) && barShown && pageKeepsRoom && (pageSaysIt || !pageTop))

    /** The words: a string or plural resource and its arguments. */
    data class Words(val res: Int, val plural: Boolean = false, val quantity: Int = 0, val args: List<Any> = emptyList())

    fun words(c: Content): Words = when (c.say) {
        Say.DOWNLOADING -> when {
            c.count > 1 && c.percent != null -> Words(R.plurals.dlv_pill_downloading_n, true, c.count, listOf(c.count, c.percent))
            c.count > 1 -> Words(R.plurals.dlv_pill_downloading_n_plain, true, c.count, listOf(c.count))
            c.percent != null -> Words(R.string.dlv_pill_downloading, args = listOf(c.percent))
            else -> Words(R.string.dlv_pill_downloading_plain)
        }
        Say.WAITING -> Words(R.plurals.dlv_pill_waiting_wifi, true, c.count, listOf(c.count))
        // The download's own name, as the notice Downloads puts on every other screen says it.
        Say.FAILED -> if (c.title.isNotBlank()) Words(R.string.dlfix_couldnt_download, args = listOf(c.title)) else Words(R.string.dlv_pill_failed)
        Say.NOTHING -> Words(0)
    }

    /**
     * A failure's words in parts, so a narrow pill cuts the show's name and never the episode
     * (round 1 critics: "Couldn't download Game of Thrones..." lost which episode failed):
     * [lead] the sentence around the name ("Couldn't download "), [name] the show or film,
     * [tail] what follows the name in the download's title (" · S1 · E1": kept whole), [after] the
     * sentence's end in a language that puts the name first. [format]: the sentence with
     * [NAME_MARK] where the title goes (dlfix_couldnt_download with the mark).
     */
    data class FailedWords(val lead: String, val name: String, val tail: String, val after: String) {
        val sentence: String get() = lead + name + tail + after

        /** The lead-in alone, for a first line over the title ("Couldn't download"). */
        val heading: String get() = (lead.trim() + " " + after.trim()).trim()
    }

    /** Where the title goes in [failedWords]' format. */
    const val NAME_MARK = "\u0001"

    fun failedWords(format: String, title: String): FailedWords {
        val lead = format.substringBefore(NAME_MARK)
        val after = if (NAME_MARK in format) format.substringAfter(NAME_MARK) else ""
        // An episode's title is "Show · S1 · E1" (Downloads): the show's name, then its tail.
        val sep = title.indexOf(TITLE_SEP)
        val name = if (sep > 0) title.substring(0, sep) else title
        val tail = if (sep > 0) title.substring(sep) else ""
        return FailedWords(lead, name, tail, after)
    }

    private const val TITLE_SEP = " · "

    /** Which side of the screen it sits on. */
    enum class Side { START, END }

    /**
     * Where it sits: a [side], and [onBarLine] (beside the collapsed pill, on its line) or above the
     * bar; [besideFab]: at the end, but left of the profile FAB that holds the corner (the rail).
     */
    data class Place(val side: Side, val onBarLine: Boolean, val besideFab: Boolean = false) {
        /**
         * It shares the bottom row with the profile FAB: at the start with the FAB holding the end
         * ([place] puts it at the start only then), or just before it on the rail. It sits on the
         * FAB's centre line ([bottomPx]), so the two read as one row.
         */
        val onFabLine: Boolean get() = besideFab || side == Side.START
    }

    /**
     * - The rail (expanded width): the bottom end, clear of the rail down the start edge; with the
     *   profile FAB there (the same corner), just before it on its line.
     * - Collapsed to one (settled): the end, on the collapsed pill's line (the opposite edge).
     * - The profile FAB at the bottom: the start, in every fold of the bar (the FAB holds the end: above the
     *   bar, or beside the collapsed pill).
     * - Else the end, a small gap above the bar.
     */
    fun place(rail: Boolean, collapsed: Boolean, fab: Boolean): Place = when {
        rail -> Place(Side.END, onBarLine = false, besideFab = fab)
        fab -> Place(Side.START, onBarLine = false)
        collapsed -> Place(Side.END, onBarLine = true)
        else -> Place(Side.END, onBarLine = false)
    }

    /**
     * The pill's bottom edge above the window's bottom (px). Beside the profile FAB
     * ([Place.onFabLine]): centred on the FAB's line, [fabLinePx] (its middle) above the bar's full
     * room [barPx], exactly as the FAB sits over the full bar (round 2 critics: 8dp over the bar against
     * the FAB's 16dp, the pill's centre sat 12dp under the FAB's); over a compact bar, whose top sank by
     * [compactSunkPx] (null: the full bar), the plain gap: the FAB came down too ([FabFollow]). Above the bar: its full room ([barPx], gesture bar included) less how far its
     * settled top sank ([dropPx]: shrunk to icons) plus [gapPx]. On the collapsed pill's line:
     * centred on it ([linePx]: the line's middle above the gesture bar, [pillPx] this pill's
     * height). The rail: [railGapPx] above the gesture bar. [fabLinePx] by default: a plain [gapPx]
     * over the bar's full room.
     */
    fun bottomPx(
        place: Place,
        rail: Boolean,
        barPx: Int,
        dropPx: Int,
        insetPx: Int,
        gapPx: Int,
        railGapPx: Int,
        linePx: Int,
        pillPx: Int,
        fabLinePx: Int = gapPx + pillPx / 2,
        compactSunkPx: Int? = null,
    ): Int = when {
        place.onFabLine && !rail && compactSunkPx != null -> (barPx - compactSunkPx).coerceAtLeast(insetPx) + gapPx
        place.onFabLine -> barPx + fabRoomGapPx(fabLinePx, pillPx)
        rail -> insetPx + railGapPx
        place.onBarLine -> insetPx + (linePx - pillPx / 2).coerceAtLeast(0)
        else -> (barPx - dropPx).coerceAtLeast(insetPx) + gapPx
    }

    /** Its bottom's gap over the bar's full room on the FAB's line ([fabLinePx]: the FAB's middle over it). */
    fun fabRoomGapPx(fabLinePx: Int, pillPx: Int): Int = (fabLinePx - pillPx / 2).coerceAtLeast(0)

    /**
     * The gap the lists' room keeps under it ([roomPx]): on the FAB's line while the FAB belongs on
     * the page ([fabPresent]; the bar's moments away and the collapsed line don't change it, so the
     * room never comes and goes with them), else [gapPx].
     */
    fun roomGapPx(fabPresent: Boolean, gapPx: Int, fabLinePx: Int, pillPx: Int): Int =
        if (fabPresent) maxOf(gapPx, fabRoomGapPx(fabLinePx, pillPx)) else gapPx

    /**
     * How far the pill follows the bar down while it slides away ("Hide"): the bar's translation,
     * clamped so the pill stays just above the gesture bar ([barPx] - [insetPx]: the bar's room
     * above it). Never up, never further.
     */
    fun followPx(barTranslationY: Float, barPx: Int, insetPx: Int): Float =
        barTranslationY.coerceIn(0f, (barPx - insetPx).coerceAtLeast(0).toFloat())

    /**
     * Its widest (px) in a [windowPx] wide window, [edgePx] from the edges: on the collapsed line it
     * keeps [gapPx] from the collapsed pill's end ([pillEndPx]); beside the FAB (at the start, or
     * before it at the end on the rail) it keeps clear of the FAB's [fabPx] (its width and edge) and
     * a gap. Never above [maxPx].
     */
    fun maxWidthPx(windowPx: Int, edgePx: Int, gapPx: Int, place: Place, fab: Boolean, fabPx: Int, pillEndPx: Int, maxPx: Int): Int {
        val room = when {
            place.onBarLine -> windowPx - edgePx - gapPx - pillEndPx
            place.besideFab || (place.side == Side.START && fab) -> windowPx - edgePx - gapPx - fabPx
            else -> windowPx - 2 * edgePx
        }
        return room.coerceIn(0, maxPx)
    }

    /** How far its end edge sits from the window's end (px): the edge, or past the FAB beside it ([fabPx] and a gap). */
    fun endInsetPx(place: Place, edgePx: Int, gapPx: Int, fabPx: Int): Int = if (place.besideFab) fabPx + gapPx else edgePx

    /**
     * The room lists keep for it above the bar (its height and gap: [roomGapPx], the FAB's line
     * beside the profile FAB) while it has something to say ([visible]), else 0. Tied to what it says, NEVER to its stepping aside for a moment (the FAB's
     * menu, the curtain or the questions, a page that says it itself): a list parked at its end
     * shrinks with a room that goes but doesn't scroll to follow one that comes back, so the last
     * row ended up under the pill. The pages that keep no room ([keepsRoom]) don't read it.
     */
    fun roomPx(visible: Boolean, pillPx: Int, gapPx: Int): Int = if (visible) pillPx + gapPx else 0

    /** How far above the bar's top a notice must sit to clear the pill (Hud's extra lift); 0 when it isn't there. */
    fun liftOver(barTopInWindow: Int, pillTopInWindow: Int?): Int =
        pillTopInWindow?.let { (barTopInWindow - it).coerceAtLeast(0) } ?: 0
}

/**
 * The shell's download pill (W6-DLVISIBLE, docs/M3E_MIGRATION.md "Shell": the download pill): on
 * every main tab (Home, Movies, Series, Library, Search, Live TV, the categories, the guide:
 * [DownloadPillRules.keepsRoom]), while this profile has something running, queued or waiting for
 * Wi-Fi, a small M3E tonal pill rides just above the bottom bar: the download glyph in a wavy
 * progress ring at the percent (LumoraDownloadIndicator: the same ring as Library's and the
 * strip's) and "2 downloading · 41%" ("Downloading · 41%", "1 waiting for Wi-Fi"); a tap opens
 * Downloads. When a download fails it says "Couldn't download X · View" (the error glyph on the same
 * tonal pill) for [DownloadPillRules.FLASH_MS], then goes if nothing else runs; a finished one is
 * Downloads' own notice ([DownloadPillRules.flashes]).
 *
 * - One ComposeView in LumoraTheme in activity_main's `shell_download_pill` (between the bar's host
 *   and the FAB's). Insets are state from the activity's one listener ([setBottomInset]).
 * - Idle (nothing to say) the host is GONE and its composition disposed: nothing composes, draws or
 *   ticks. It is composed again when something starts.
 * - It rides with the bar: follows FloatingBarHider's slide as a View translation of its host
 *   (clamped above the gesture bar), sinks with the settled shrunk bar, sits on the collapsed
 *   pill's line at the other edge, at the start beside the profile FAB on the FAB's centre line
 *   (one row; both come down over a compact bar), at the bottom end on the
 *   rail (just before the FAB there, on its line too); it steps aside while the FAB's menu is open, while the page is covered, on a page that
 *   doesn't keep its room ([DownloadPillRules.keepsRoom]), on Library while its own Downloads
 *   section is on screen ([setPageShowsDownloads]) and over a hero page's first screen
 *   ([setPageTop]: Home, Movies, Series at rest, where it sat on the Continue row).
 * - The profile's ring (the strip's avatar, the FAB) steps back while the pill speaks for the page
 *   ([profileRing], [DownloadPillRules.profileRing]): one percent on screen, never two.
 * - While it has something to say, its height joins the room lists keep
 *   ([FloatingBarHider.extraRoom]), also while it steps aside for a moment (the room never comes
 *   and goes with the FAB's menu or the curtain: [DownloadPillRules.roomPx]); notices (Hud) sit
 *   above it ([liftOver]).
 */
class ShellDownloadPill(
    private val host: FrameLayout,
    private val bar: View,
    private val nav: LumoraNavigationBar,
    private val fab: ShellProfileFab,
    private val scope: LifecycleCoroutineScope,
    /** A tap: Downloads, at [itemId] when the pill is saying one ended. */
    private val onOpen: (itemId: String?) -> Unit,
    /** [profileRing] changed: the strip's / FAB's ring comes or goes. */
    private val onRingChanged: () -> Unit = {},
) {
    private val context = host.context
    private val hider = FloatingBarHider.of(bar)
    internal val ui = PillUi()

    private var view: ComposeView? = null
    private var flashJob: Job? = null
    private var following = false

    /** The pill follows the bar's slide: one compare per frame while it is on screen, nothing while gone. */
    private val follow = ViewTreeObserver.OnPreDrawListener {
        val t = DownloadPillRules.followPx(bar.translationY, hider.fullHeight, ui.inset)
        if (host.translationY != t) host.translationY = t
        true
    }

    init {
        host.clipChildren = false
        host.visibility = View.GONE
    }

    /** This profile's downloads now (sampled: at most ~2 a second, state changes at once). */
    fun setSummary(s: DownloadSummary) {
        if (ui.summary == s) return
        ui.summary = s
        sync()
    }

    /**
     * A download of this profile finished or failed: a failure is said for a moment, when the pill
     * can say it ([canAnnounce]; else Downloads' own notice says it). A finished one isn't
     * ([DownloadPillRules.flashes]): Downloads' "Downloaded" notice says it.
     */
    fun flash(e: DownloadEvent) {
        if (!DownloadPillRules.flashes(e) || !canAnnounce) return
        ui.flash = DownloadPillRules.Flash(e.item.id, e.item.title)
        flashJob?.cancel()
        flashJob = scope.launch {
            delay(DownloadPillRules.FLASH_MS)
            ui.flash = null
            sync()
        }
        sync()
    }

    /** The page is under the curtain, "Who's watching?" or the IPTV / Stremio question. */
    fun setCovered(covered: Boolean) {
        if (ui.covered != covered) ui.covered = covered
    }

    /** The bottom bar is there (the tabs; not a page without it). */
    fun setBarShown(shown: Boolean) {
        if (ui.barShown != shown) ui.barShown = shown
        syncRing()
    }

    /** The section on screen now (its R.id.nav_* id). */
    private var page = 0

    /** The sections whose own list of downloads is on screen now ([setPageShowsDownloads]). */
    private val pagesSayingIt = HashSet<Int>()

    /** The hero pages showing their first screen now ([setPageTop]). */
    private val pagesAtTop = HashSet<Int>()

    /** The section on screen ([DownloadPillRules.keepsRoom]: the pill steps aside where its room isn't kept). */
    fun setPage(section: Int) {
        page = section
        syncPage()
    }

    /**
     * [section]'s own list of downloads is on screen ([shows]) or not (Library's Downloads section,
     * W6-DLVISIBLE): the pill steps aside while it is and that section is the one on screen (it
     * says the same, live, right there). The room lists keep stays ([DownloadPillRules.roomPx]).
     */
    fun setPageShowsDownloads(section: Int, shows: Boolean) {
        if (shows) pagesSayingIt += section else pagesSayingIt -= section
        syncPage()
    }

    /**
     * [section] (Home, Movies, Series: HomeFragment) shows its first screen ([top]: the hero and the
     * row under it, at rest) or has scrolled on. The pill steps aside over that first screen while
     * it is the section on screen: at rest it sat on the Continue row's cards and their (i), the
     * first thing the user sees (round 1 critics); the profile's ring says it there instead
     * ([profileRing]). It comes back once the page scrolls on. The room lists keep stays.
     */
    fun setPageTop(section: Int, top: Boolean) {
        if (top) pagesAtTop += section else pagesAtTop -= section
        syncPage()
    }

    private fun syncPage() {
        val keeps = DownloadPillRules.keepsRoom(page)
        if (ui.pageKeepsRoom != keeps) ui.pageKeepsRoom = keeps
        val says = page in pagesSayingIt
        if (ui.pageSaysIt != says) ui.pageSaysIt = says
        val top = page in pagesAtTop
        if (ui.pageTop != top) ui.pageTop = top
        syncRing()
    }

    /**
     * The ring round the profile shows now ([DownloadPillRules.profileRing]): nothing else on the
     * page says what runs (MainActivity's downloadRing reads it).
     */
    var profileRing = true
        private set

    private fun syncRing() {
        val r = DownloadPillRules.profileRing(
            DownloadPillRules.content(ui.summary, ui.flash), ui.barShown, ui.pageKeepsRoom, ui.pageSaysIt, ui.pageTop,
        )
        if (r == profileRing) return
        profileRing = r
        onRingChanged()
    }

    /** The gesture bar's height (px), from the activity's insets listener. */
    fun setBottomInset(px: Int) {
        val v = px.coerceAtLeast(0)
        if (ui.inset != v) ui.inset = v
    }

    /** On screen now (screen tests; the notices' host). */
    val isShown: Boolean
        get() = view != null && host.visibility == View.VISIBLE && DownloadPillRules.shows(
            DownloadPillRules.content(ui.summary, ui.flash), ui.covered, ui.barShown, fab.isOpen, ui.pageKeepsRoom, ui.pageSaysIt, ui.pageTop,
        )

    /**
     * It may say a download failed now (MainActivity then says it here: [DownloadPillRules.failureBy];
     * else the "Couldn't download X · View" notice).
     */
    val canAnnounce: Boolean
        get() = !ui.covered && ui.barShown && !fab.isOpen && ui.pageKeepsRoom && !ui.pageSaysIt && !ui.pageTop && host.isAttachedToWindow

    /** The room lists keep for it now (px; [DownloadPillRules.roomPx]): screen tests. */
    val roomPx: Int get() = hider.extraRoom

    /** What it says now (screen tests). */
    val content: DownloadPillRules.Content get() = DownloadPillRules.content(ui.summary, ui.flash)

    /** The pill in window coordinates (screen tests: never over the bar, the nav pill or the FAB); null when gone. */
    fun bounds(): Rect? {
        val v = view ?: return null
        if (!isShown || ui.box.isEmpty) return null
        val loc = IntArray(2)
        v.getLocationInWindow(loc)
        return Rect(ui.box).apply { offset(loc[0], loc[1]) }
    }

    /** How far above the bar's top a notice must sit to clear the pill (Hud's extra lift), px. */
    fun liftOver(barTopInWindow: Int): Int = DownloadPillRules.liftOver(barTopInWindow, bounds()?.top)

    /**
     * The column a notice lines up with while the pill is up (Hud's [Hud.ExtraLift.column]): its
     * end edge at the end, its start edge at the start beside the profile FAB, so the notice and
     * the pill stack in one column (round 1 critics: centred at up to 560dp, the notice sat
     * staggered above the end-aligned pill). Null while it is not on screen.
     */
    fun noticeColumn(): Hud.NoticeColumn? {
        val b = bounds() ?: return null
        return Hud.NoticeColumn(right = ui.atEnd, edgeInWindow = if (ui.atEnd) b.right else b.left)
    }

    /**
     * Its height, its gap above the bar and the FAB's line over the bar (px): the room lists keep
     * while it has something to say.
     */
    private val pillPx = (PillHeight.value * context.resources.displayMetrics.density).roundToInt()
    private val gapPx = (BarGap.value * context.resources.displayMetrics.density).roundToInt()
    private val fabLinePx = (ProfileFabLineMid.value * context.resources.displayMetrics.density).roundToInt()

    /**
     * The room follows what it says, never its stepping aside (DownloadPillRules.roomPx); beside the
     * profile FAB its gap is the FAB's line (DownloadPillRules.roomGapPx), so the lists' room still
     * clears the pill there. Also from the composition when the FAB comes or goes with the page.
     */
    private fun syncRoom() {
        val wants = DownloadPillRules.visible(DownloadPillRules.content(ui.summary, ui.flash))
        val gap = DownloadPillRules.roomGapPx(fab.presentNow, gapPx, fabLinePx, pillPx)
        hider.extraRoom = DownloadPillRules.roomPx(wants, pillPx, gap)
    }

    /** Composed and shown when there is something to say; the exit's end ([gone]) lets it go. */
    private fun sync() {
        val wants = DownloadPillRules.visible(DownloadPillRules.content(ui.summary, ui.flash))
        syncRoom()
        syncRing()
        // Animations off / power saver: the pill comes and goes (and moves) without motion.
        ui.snap = !android.animation.ValueAnimator.areAnimatorsEnabled() ||
            context.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
        if (!wants) return
        if (host.visibility != View.VISIBLE) host.visibility = View.VISIBLE
        if (view == null) {
            view = ComposeView(context).apply {
                id = R.id.shell_download_pill_compose
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                // Lumora light where no title colour is on show (as the bar): never the graphite's grey.
                setContent { LumoraTheme { LumoraLightTheme { PillHost(ui, nav, fab, hider.heightState.intValue, onOpen, ::syncRoom) { host.post(::gone) } } } }
            }
            host.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        if (!following) {
            following = true
            host.viewTreeObserver.addOnPreDrawListener(follow)
        }
    }

    /**
     * The exit has finished with nothing left to say: gone, and nothing of it composed. Posted from
     * the composition's own effect (a composition is never disposed from inside itself).
     */
    private fun gone() {
        if (DownloadPillRules.visible(DownloadPillRules.content(ui.summary, ui.flash))) return
        hider.extraRoom = 0
        if (following) {
            following = false
            if (host.viewTreeObserver.isAlive) host.viewTreeObserver.removeOnPreDrawListener(follow)
        }
        host.translationY = 0f
        view?.let {
            it.disposeComposition()
            host.removeView(it)
        }
        view = null
        ui.box.setEmpty()
        host.visibility = View.GONE
    }
}

/** The pill's state, written from the View side (MainActivity), read by [PillHost]. */
@Stable
internal class PillUi {
    var summary by mutableStateOf(DownloadSummary.EMPTY)
    var flash by mutableStateOf<DownloadPillRules.Flash?>(null)
    var covered by mutableStateOf(false)
    var barShown by mutableStateOf(true)
    /** The page on screen keeps the pill's room ([DownloadPillRules.keepsRoom]). */
    var pageKeepsRoom by mutableStateOf(true)
    /** The page on screen shows its own list of downloads now (Library's section: the pill steps aside). */
    var pageSaysIt by mutableStateOf(false)
    /** The page on screen is a hero page at its first screen (Home, Movies, Series at rest: the pill steps aside). */
    var pageTop by mutableStateOf(false)
    var inset by mutableIntStateOf(0)
    var snap by mutableStateOf(false)

    /** Written by the composable: the pill's box in its ComposeView (px). */
    val box = Rect()

    /** Written by the composable: it sits at the end (the right; its place's side), else the start. */
    var atEnd = true
}

/** The pill's sizes (dp). */
private val PillHeight = 48.dp
private val EdgeGap = 16.dp
private val BarGap = 8.dp
private val RailGap = 16.dp
private val PillMax = 360.dp

/**
 * A failure's flash may grow to the notice's width (Hud's 560dp) where the window has the room, so
 * "Couldn't download Game of Thrones · S1 · E1" is said whole on a wide window (round 1 critics:
 * cut at 360dp on an 890dp window, with most of the bottom edge empty).
 */
private val FailedMax = 560.dp

/** The profile FAB's room at the end: its face, its download ring's room past it, and its 16dp edge. */
private val FabRoom = ProfileFabReach + 16.dp

@Composable
private fun PillHost(
    ui: PillUi,
    nav: LumoraNavigationBar,
    fab: ShellProfileFab,
    /** The bar's full room (its host's height, gesture bar included: FloatingBarHider.heightState). */
    barPx: Int,
    onOpen: (String?) -> Unit,
    /** The FAB came or went with the page: the lists' room follows its line ([ShellDownloadPill.syncRoom]). */
    onRoom: () -> Unit,
    onGone: () -> Unit,
) {
    val density = LocalDensity.current
    val content = DownloadPillRules.content(ui.summary, ui.flash)
    val fabPresent = fab.presentNow
    LaunchedEffect(fabPresent) { onRoom() }
    val shows = DownloadPillRules.shows(content, ui.covered, ui.barShown, fab.menuOpenNow, ui.pageKeepsRoom, ui.pageSaysIt, ui.pageTop)
    // The words it leaves with stay while it fades (the exit never blanks them).
    val said = remember { mutableStateOf(content) }
    if (DownloadPillRules.visible(content)) said.value = content
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = shows
    // Gone and nothing left to say: the host lets its composition go (it checks again itself).
    LaunchedEffect(visible.isIdle, visible.currentState) {
        if (visible.isIdle && !visible.currentState) onGone()
    }
    val pillPx = with(density) { PillHeight.roundToPx() }
    val gapPx = with(density) { BarGap.roundToPx() }

    val rail = nav.isRail
    val settled = nav.settled
    val fabShown = fab.shownNow
    val place = DownloadPillRules.place(rail, settled.collapsed, fabShown)
    SideEffect { ui.atEnd = place.side == DownloadPillRules.Side.END }
    // Beside the FAB: on its line (the FAB's own bar room, barPx, and its middle over it).
    val bottom = DownloadPillRules.bottomPx(
        place, rail, barPx, settled.dropPx, ui.inset,
        gapPx, with(density) { RailGap.roundToPx() }, nav.pillLinePx(ui.inset), pillPx,
        fabLinePx = with(density) { ProfileFabLineMid.roundToPx() },
        compactSunkPx = if (settled == LumoraNavigationBar.Settled.FULL) null
        else with(density) { FabFollow.barSunk(settled.collapsed).dp.roundToPx() },
    )
    val snap = ui.snap
    val motion = MaterialTheme.motionScheme
    // Where it sits moves on the spatial spring (read in layout: a move relays out, never recomposes).
    val side by animateFloatAsState(if (place.side == DownloadPillRules.Side.END) 1f else 0f, if (snap) snap() else motion.defaultSpatialSpec(), label = "pillSide")
    val lift by animateFloatAsState(bottom.toFloat(), if (snap) snap() else motion.defaultSpatialSpec(), label = "pillLift")
    val edgePx = with(density) { EdgeGap.roundToPx() }
    val maxPx = with(density) { (if (said.value.say == DownloadPillRules.Say.FAILED) FailedMax else PillMax).roundToPx() }
    val fabPx = with(density) { FabRoom.roundToPx() }
    val pillEnd = if (place.onBarLine) nav.collapsedPillEndPx else 0

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visibleState = visible,
            modifier = Modifier.layout { measurable, constraints ->
                val w = constraints.maxWidth
                val maxW = DownloadPillRules.maxWidthPx(w, edgePx, gapPx, place, fabShown, fabPx, pillEnd, maxPx)
                val p = measurable.measure(Constraints(maxWidth = maxW.coerceAtLeast(0), maxHeight = constraints.maxHeight))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val startX = edgePx
                    val endX = w - DownloadPillRules.endInsetPx(place, edgePx, gapPx, fabPx) - p.width
                    val x = lerp(startX.toFloat(), endX.toFloat(), side).roundToInt()
                    val y = constraints.maxHeight - lift.roundToInt() - p.height
                    p.place(x, y)
                }
            },
            enter = if (snap) EnterTransition.None else scaleIn(motion.fastSpatialSpec(), initialScale = 0.8f, transformOrigin = TransformOrigin(0.5f, 1f)) + fadeIn(motion.fastEffectsSpec()),
            exit = if (snap) ExitTransition.None else scaleOut(motion.fastSpatialSpec(), targetScale = 0.8f, transformOrigin = TransformOrigin(0.5f, 1f)) + fadeOut(motion.fastEffectsSpec()),
        ) {
            Pill(said.value, onOpen, Modifier.onGloballyPositioned { c ->
                val p = c.positionInRoot()
                ui.box.set(p.x.roundToInt(), p.y.roundToInt(), (p.x + c.size.width).roundToInt(), (p.y + c.size.height).roundToInt())
            })
        }
    }
}

/**
 * The pill: an M3E tonal surface in the bottom notices' one look ([Hud.Look]: the tonal
 * secondaryContainer, 24dp corners, a full pill at 48dp, the snackbar's shadow, the words in
 * bodyMedium and the action in labelLarge, as Hud's notice above it wears: round 1 critics, two
 * systems in one corner), the lead and its words. The lead: the download glyph in a wavy progress
 * ring at the percent ([LumoraDownloadIndicator], the same wave as the profile's ring; with no total
 * known only its track); Wi-Fi while waiting; for a failure's flash the error glyph in the error
 * colour (no full error fill: the only hard red on an art-coloured page read as an alarm, the
 * notice's glyph too) and the download's name ([FailedText]) with "View" after it (never cut off by
 * a long name): the notice's words, and a cue that a tap opens it. 48dp tall: the touch target;
 * read out as "Downloads: 2 downloading · 41%", "Open Downloads".
 */
@Composable
private fun Pill(c: DownloadPillRules.Content, onOpen: (String?) -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val failed = c.say == DownloadPillRules.Say.FAILED
    val ink = cs.onSecondaryContainer
    val w = DownloadPillRules.words(c)
    val text = when {
        w.res == 0 -> ""
        w.plural -> ctx.resources.getQuantityString(w.res, w.quantity, *w.args.toTypedArray())
        else -> ctx.getString(w.res, *w.args.toTypedArray())
    }
    val desc = ctx.getString(R.string.dlv_pill_desc, text)
    val open = ctx.getString(R.string.dlv_pill_open)
    Surface(
        onClick = { onOpen(c.itemId) },
        shape = Hud.Look.Shape,
        color = cs.secondaryContainer,
        contentColor = ink,
        shadowElevation = Hud.Look.Elevation,
        modifier = modifier
            .heightIn(min = PillHeight)
            .clearAndSetSemantics {
                contentDescription = desc
                role = Role.Button
                liveRegion = LiveRegionMode.Polite
                onClick(label = open) { onOpen(c.itemId); true }
            },
    ) {
        Row(
            Modifier.heightIn(min = PillHeight).padding(start = 10.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                when (c.say) {
                    DownloadPillRules.Say.DOWNLOADING -> LumoraDownloadIndicator(c.fraction, color = cs.primary, glyph = ink)
                    DownloadPillRules.Say.WAITING -> Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(22.dp))
                    DownloadPillRules.Say.FAILED -> Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = cs.error, modifier = Modifier.size(Hud.Look.ErrorGlyph))
                    DownloadPillRules.Say.NOTHING -> Unit
                }
            }
            Spacer(Modifier.width(8.dp))
            if (failed && c.title.isNotBlank() && w.res == R.string.dlfix_couldnt_download) {
                val words = remember(c.title) {
                    DownloadPillRules.failedWords(ctx.getString(R.string.dlfix_couldnt_download, DownloadPillRules.NAME_MARK), c.title)
                }
                FailedText(words, Modifier.weight(1f, fill = false))
            } else {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            if (failed) {
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.download_view), style = MaterialTheme.typography.labelLarge, color = cs.primary, maxLines = 1)
            }
        }
    }
}

/**
 * A failure's words in the room the pill has: on one line when the whole sentence fits ("Couldn't
 * download Game of Thrones · S1 · E1": a wide window, the pill up to [FailedMax]); else on two
 * lines within the same 48dp, the lead-in ("Couldn't download", labelMedium) over the title, whose
 * show name is cut before the episode is ("Game of Thr… · S1 · E1"): which episode failed is never
 * lost (round 1 critics). Composed only for the 3 s of a flash.
 */
@Composable
private fun FailedText(words: DownloadPillRules.FailedWords, modifier: Modifier) {
    val body = MaterialTheme.typography.bodyMedium
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val whole = remember(words, body) { measurer.measure(words.sentence, body, maxLines = 1, softWrap = false).size.width }
        if (whole <= constraints.maxWidth || words.heading.isEmpty()) {
            TitleLine(words.lead, words, body)
        } else {
            Column {
                Text(
                    words.heading,
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalContentColor.current.copy(alpha = HEADING_ALPHA),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TitleLine("", words, body)
            }
        }
    }
}

/** [lead] and the title on one line: the show's name gives way (ellipsized), its episode tail and the sentence's end don't. */
@Composable
private fun TitleLine(lead: String, words: DownloadPillRules.FailedWords, style: androidx.compose.ui.text.TextStyle) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(lead + words.name, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        val rest = if (lead.isEmpty()) words.tail else words.tail + words.after
        if (rest.isNotEmpty()) Text(rest, style = style, maxLines = 1, softWrap = false)
    }
}

/** The two-line flash's lead-in, a step quieter than the title under it. */
private const val HEADING_ALPHA = 0.8f
