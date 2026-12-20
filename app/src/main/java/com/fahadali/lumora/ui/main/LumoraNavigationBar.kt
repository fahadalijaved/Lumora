@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.util.lerp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationItemIconPosition
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarArrangement
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailItemDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.PageColor
import com.fahadali.lumora.ui.common.ShellPalette
import com.fahadali.lumora.ui.lumen.Lumen
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow
import kotlinx.coroutines.launch

/**
 * The main screen's bottom bar (W2-SHELL, docs/M3E_MIGRATION.md "Shell"): an M3E
 * [ShortNavigationBar] in [LumoraTheme], hosted in the shell's View [host] (activity_main's
 * `floating_tab_bar`: Hud finds it by id and sits above it, [FloatingBarHider] slides it by its
 * View translation, no relayout).
 *
 * - Full width, seated on the bottom edge: the page's deep colour (the activity's LumenHost frame
 *   while Living art is on, else the plain page) at 94% ([ShellPalette.barFill]), no hairline
 *   on top (round 3), padded by the gesture bar's inset ([setBottomInset]: handed over by the
 *   activity's insets listener; no insets listener on the ComposeView).
 * - The selected tab: white icon (its filled twin) and label over the soft Lumora glow oval in the
 *   page's glow colour (M3E_MIGRATION "Lumora light"), inside the M3E tonal indicator pill (the
 *   theme's primary, i.e. the page accent, at [INDICATOR_ALPHA] over the fill: round 3, the glow
 *   alone was too faint a cue; round 4, the same accent pill on every page). The
 *   others at 60% ink.
 *   A tap bounces the icon on the motion scheme's fast spatial spring.
 * - Medium width (600dp to 839dp): [ShortNavigationBarArrangement.Centered] with the icon before
 *   the label, the group in the middle (r4: five labels spread over 1900 px).
 * - Rail width (800dp and wider: the Fold's open inner screen, 802dp upright): M3E's adaptive pattern,
 *   the collapsed [WideNavigationRail] down the start edge instead of a bar (round 3 critics: a
 *   phone bar stretched onto a tablet). It is its own ComposeView in the shell's root, right under
 *   the bar's host; the host stays at the bottom holding only the gesture bar's room (so every
 *   page's bottom padding, Hud and [FloatingBarHider] keep working unchanged), the page container
 *   gets the rail's width as its start margin (EdgeToEdge owns its padding) and the top strip as its
 *   start padding. The rail follows the host's visibility and alpha (settings pages hide it) and
 *   never slides away on scroll. Same items, colours, glow and bounce as the bar.
 * - More than five tabs (IPTV's six): M3 bars hold 3 to 5 destinations, so the first two and the
 *   last two stay and a More destination in the middle holds the rest (IPTV: Home, Live TV, More
 *   [Movies, Series], Library, Search), every label at the normal size (round 2 critics: six
 *   labelSmall tabs were cramped). More opens an M3 menu at its slot (the bar is held still while
 *   it is open); while one of its tabs is the page, the slot shows that tab, lit. The rail keeps
 *   every tab (rails take up to seven).
 * - "Shrink to icons" ([setCompact]): the labels fade and the bar sinks into a 44dp icons-only
 *   strip by a layer translation (its layout height stays: no relayout per frame). Shrunk, the bar
 *   is ONE fill (the deep colour at 94% with a white-8% hairline) from the strip's top to the
 *   screen's edge: no band or fade above it (W4-NAVBAR), content runs to its top. Lists keep the
 *   full bar's room (the bar grows back on every scroll stop; a list at its end would not follow).
 * - "Collapse to one" (W4-NAVBAR): the full-width container morphs into a single pill at the start
 *   edge (width, height, corner on `motionScheme.defaultSpatialSpec`, the colour on the effects spec)
 *   holding the current tab's filled icon and its label, both white, on the full bar's selected
 *   tone (the page accent at [INDICATOR_ALPHA] over the bar's fill, no glow oval: the pill itself
 *   is the lit container, W5-NAVPILL), so collapsing reads as the lit tab growing into the pill.
 *   The lit icon is the element that persists (M3E container transform; round 1 critics, 2026-11-07:
 *   mid-spring the container was an empty slab): the pill's icon is on at full strength from the
 *   first frame, travelling from the exact spot the bar's lit icon sat (measured at rest), and the
 *   bar's own lit glyph steps aside while the bar is folded at all; only the labels hand over (the
 *   bar's are gone by [TAB_FADE_RATE], the pill's comes in from [PILL_IN_FROM]: never two at once);
 *   the page's melt over the bar follows the shrinking container and is gone early in the fold
 *   ([COLLAPSE_MELT_BY]; round 1 critics: no hard line across the content at the old bar's top);
 *   the other tabs fade and shrink away. Settled, the tabs stay composed (an expand rebuilds
 *   nothing) but hidden: layer alpha 0, an empty clip outline (no touch reaches them: content beside
 *   the pill takes its touches) and no semantics (TalkBack reads only the pill); a tap on the pill
 *   only expands. Unfolded (Centered) too; on the rail neither mode does anything.
 *
 * Perf (W5-NAVPILL): the page deep ([deep], written per LumenHost frame) is read only in draw
 * (a palette fade redraws the bar, never recomposes it); the selected indicator is the theme's
 * primary at [INDICATOR_ALPHA], see-through over that fill; the collapse clips with a layer outline
 * (no path per frame); power saver comes from its broadcast, not a binder call per scroll.
 */
class LumoraNavigationBar(
    private val host: FrameLayout,
    items: List<Item>,
) {
    /** [filledIcon]: the solid version the tab shows while selected. */
    data class Item(val id: Int, val icon: Int, val label: Int, val filledIcon: Int = icon)

    private val ctx: Context = host.context
    private val items: List<Item> = items.toList()

    var onSelect: ((Int) -> Unit)? = null
    var onReselect: ((Int) -> Unit)? = null

    // ── Compose state (written from the View side, read by the bar) ──

    private var selectedId by mutableIntStateOf(-1)
    private var hidden by mutableStateOf(emptySet<Int>())
    private var labelsFolded by mutableStateOf(false)

    /** "Collapse to one" (W4-NAVBAR): the compact bar is one pill, not an icon strip. Read on fold. */
    private var collapseStyle by mutableStateOf(false)

    /** The next fold / unfold snaps (animations off, power saver): read when it starts, not per frame. */
    private var snapNext = false

    /** The full bar's measured height (px), and the collapsed pill's width (px): draw-phase reads. */
    private var barPx by mutableIntStateOf(0)
    private var pillWidthPx by mutableIntStateOf(0)

    /**
     * The page's deep colour (opaque), written on every LumenHost frame of a palette fade. Read ONLY
     * in draw (the bar's drawWithCache, the rail's drawBehind): a fade redraws, never recomposes.
     */
    private var deep by mutableIntStateOf(PageColor.of(ctx) or OPAQUE)
    private var insetPx by mutableIntStateOf(0)

    /** Expanded width: the rail down the start edge instead of the bottom bar. */
    private var rail by mutableStateOf(false)

    /** The rail's own host (expanded width only), added to the shell's root next to the bar's host. */
    private var railView: ComposeView? = null

    /** Where the top strip's row ends (px from the top): the rail's tabs start under it. */
    private var railTopPx by mutableIntStateOf(0)

    /**
     * Pages that draw their own breathing field on under the rail (Home, Movies, Series: their field
     * bleeds left by the page's start margin). While one claims it, the rail draws no fill of its own,
     * so the field runs on under it as one surface (round 2 critics: a lighter strip with a hard
     * edge where the field began read as the retired desk's second pane).
     */
    private var underlays by mutableStateOf(emptySet<Any>())

    /** [owner]'s page draws its field under the rail ([on]), or no longer. */
    fun setRailUnderlay(owner: Any, on: Boolean) {
        val now = if (on) underlays + owner else underlays - owner
        if (now != underlays) underlays = now
    }

    /** The start room given to the page and the top strip now (-1: not set yet). */
    private var railRoom = -1

    /**
     * Search's field (MainActivity's, on the activity's content: outside the shell, so the page's
     * rail room never reached it). Found once, then kept; it gets the same room ([syncRail]).
     */
    private var searchPill: com.fahadali.lumora.ui.common.SearchPill? = null

    /** Copies the host's visibility / alpha onto the rail (cheap: two compares while nothing changes). */
    private val railSync = android.view.ViewTreeObserver.OnPreDrawListener {
        syncRail()
        true
    }

    /** Tabs shown now, in order (ShellScreenTest: Stremio 4-5, IPTV 6). */
    val visibleIds: List<Int> get() = items.map { it.id }.filter { it !in hidden }

    /** The tab lit now (-1: none). */
    val selected: Int get() = selectedId

    /** Shrunk to icons (or collapsed to one) now. */
    val compact: Boolean get() = labelsFolded

    /** The fold's progress now (0 full, 1 compact; past 1 in the collapse spring's overshoot): screen tests. */
    private var progressRef: Animatable<Float, *>? = null
    val foldProgress: Float get() = progressRef?.value ?: if (labelsFolded) 1f else 0f

    /** The last fold / unfold snapped (animations off, power saver): screen tests. */
    val snapped: Boolean get() = snapNext

    /** Collapsed to one pill now ("Collapse to one"). */
    val collapsed: Boolean get() = labelsFolded && collapseStyle

    /**
     * The bar as it SETTLED, for what rides on it (W6-DLVISIBLE: the download pill): [dropPx] how
     * far the visible bar's top sits under its host's top ("Shrink to icons" phone-wide: the bar
     * sank by its label room), [collapsed] it is the one pill at the start edge. Back to [FULL] the
     * moment an unfold STARTS (the bar grows back under whatever sat on its line), the compact
     * values only once a fold has landed. Compose state, written once per fold / unfold.
     */
    data class Settled(val dropPx: Int, val collapsed: Boolean) {
        companion object {
            val FULL = Settled(0, false)
        }
    }

    /** See [Settled]: read in composition by the download pill. */
    var settled by mutableStateOf(Settled.FULL)
        private set

    /** The rail (expanded width) is the navigation now, not the bottom bar: Compose state. */
    val isRail: Boolean get() = rail

    /** Where the collapsed pill ends (px from the bar's start edge): what rides beside it keeps clear. */
    val collapsedPillEndPx: Int
        get() {
            val d = ctx.resources.displayMetrics.density
            return ((PILL_START + if (pillWidthPx > 0) pillWidthPx / d else PILL_MIN_W.toFloat()) * d).toInt()
        }

    private val compose = ComposeView(ctx).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        // The bar's fade and the compact band draw past its top (no clip, no extra layer).
        clipChildren = false
        clipToPadding = false
        // Lumora light where no title colour is on show (as Home's empty states, Discover and the list
        // pages): the indicator pill is Lumora's amber, never the graphite's neutral grey pill next to
        // the page's amber action (round 3 critics); a title's colour still wins.
        setContent { LumoraTheme { com.fahadali.lumora.ui.m3e.LumoraLightTheme { Bar() } } }
    }

    @Composable
    private fun Bar() {
        if (rail) {
            // The rail has the tabs: the bottom host keeps only the gesture bar's room (transparent:
            // EdgeToEdge's bottom protection covers it), which is what the pages pad for.
            val inset = with(LocalDensity.current) { insetPx.toDp() }
            Spacer(Modifier.fillMaxWidth().height(inset))
            return
        }
        val motion = MaterialTheme.motionScheme
        // The bar's fill (the page deep, see barFillOf) is NOT read here: it changes on every
        // LumenHost frame of a palette fade, and only the draw below reads it (W5-NAVPILL).
        val rest = Color(ShellPalette.tabRest(com.fahadali.lumora.ui.m3e.isNight()))
        val ink = Color(ShellPalette.tabSelected(com.fahadali.lumora.ui.m3e.isNight()))
        val glowColor = if (com.fahadali.lumora.ui.lumen.LumoraPrefs.glow(androidx.compose.ui.platform.LocalContext.current))
            LocalLumoraGlow.current.takeIf { it.isSpecified } ?: MaterialTheme.colorScheme.primary else Color.Unspecified
        // The M3E active indicator: a tonal pill in the page's accent (the theme's primary, seeded
        // from the title palette, the neutral seed's warm tone without one) over the bar's own fill
        // (round 3 critics: the faint glow alone was the only cue; round 4: the glow fell back to a
        // grey-mauve pill on pages with a system palette, so the selected tab changed look per page).
        // See-through: the container is transparent and the fill is painted right under the items,
        // so primary at INDICATOR_ALPHA lands exactly where "primary over the fill" did, without
        // the fill in composition. The collapsed pill wears the same tone, made opaque in draw.
        val indicator = MaterialTheme.colorScheme.primary.copy(alpha = INDICATOR_ALPHA)
        val density = LocalDensity.current
        val inset = with(density) { insetPx.toDp() }
        val navLabel = stringResource(R.string.shell_nav_label)
        val collapse = collapseStyle
        val folded = labelsFolded
        BoxWithConstraints(Modifier.fillMaxWidth().semantics { contentDescription = navLabel }) {
            val wide = maxWidth >= EXPANDED_DP.dp
            // The bar's width (px): the pill's estimate of a slot's middle before it is measured.
            val barW = constraints.maxWidth.toFloat()
            // 0 = the full bar, 1 = shrunk to icons / collapsed to one pill. Shrink: the fast effects
            // spec (a fade and a sink). Collapse: the expressive default spatial spring, overshoot and
            // all (it runs a little past 1 and settles back). Animations off / power saver: a snap.
            val progress = remember { Animatable(if (folded) 1f else 0f) }.also { progressRef = it }
            // The container's colour on the effects spec (no overshoot on a colour).
            val tint = animateFloatAsState(
                if (folded && collapse) 1f else 0f,
                if (snapNext) androidx.compose.animation.core.snap() else motion.defaultEffectsSpec(),
                label = "barTint",
            )
            // The fold state the bar has actually reached (null while it is on its way). Set by the
            // effect below once snapTo / animateTo returns: `!progress.isRunning` alone was true in the
            // first composition after setCompact(true), before animateTo had started, so "Collapse to
            // one" swapped the tabs for the empty Spacer for one frame and then brought them back to
            // fade out (an empty-bar blink at the start of every collapse, review fix).
            var settledFold by remember { mutableStateOf<Boolean?>(folded) }
            val shrinkDropPx = with(density) { COMPACT_DROP.dp.roundToPx() }
            LaunchedEffect(folded, collapse, wide) {
                val target = if (folded) 1f else 0f
                settledFold = null
                // What rides on the bar leaves its line as soon as it grows back (W6-DLVISIBLE).
                if (!folded) settled = Settled.FULL
                if (snapNext || progress.value == target) {
                    progress.snapTo(target)
                } else {
                    progress.animateTo(target, if (collapse) motion.defaultSpatialSpec() else motion.fastEffectsSpec())
                }
                settledFold = folded
                settled = if (!folded) Settled.FULL else Settled(if (collapse || wide) 0 else shrinkDropPx, collapse)
                // Settled (never per frame). The lists keep the FULL bar's room in every mode (drop 0):
                // the hider brings the labelled bar back 300 ms after every scroll stop, and a list
                // parked at its end does not scroll to follow a growing bottom padding, so a room that
                // shrank with the strip left the last row ~20dp under the labelled bar (review fix).
                FloatingBarHider.of(host).settle(folded, 0)
            }
            // M3 bars hold 3 to 5 destinations (round 2 critics: IPTV's six on the 384dp cover screen
            // were cramped, labels touching, the pill narrower than on the five-tab bar). With more,
            // the first and last [KEEP_EDGE] tabs stay (IPTV: Home, Live TV, Library, Search) and a
            // More destination in the middle holds the rest (Movies, Series): the bar's tabs
            // ([barIds]) are never more than five, all at the normal label size.
            val shown = visibleIds
            val overflow = overflowOf(shown)
            val barIds = barIdsOf(shown)
            val labelStyle = MaterialTheme.typography.labelMedium
            var moreOpen by remember { mutableStateOf(false) }
            // The menu never outlives the bar's own state change (a fold, the rail, its tabs gone).
            LaunchedEffect(folded, collapse, overflow.isEmpty()) { moreOpen = false }
            // While the menu is open the bar stays put (a menu never rides a moving view).
            DisposableEffect(moreOpen) {
                val hider = FloatingBarHider.of(host)
                if (moreOpen) hider.hold()
                onDispose { if (moreOpen) hider.release() }
            }
            // Collapsed and settled: only the pill shows and takes touches. The tabs stay composed
            // (an expand rebuilds nothing in one frame) but hidden: layer alpha 0, an empty clip
            // outline (no touch reaches them, so content beside the pill takes its touches) and no
            // semantics (TalkBack reads only the pill). Never a Spacer swap: that blinked an empty
            // bar at the start of every collapse (review fix).
            val collapsedNow = collapse && folded && settledFold == true && !progress.isRunning
            val pillShown = collapse && (folded || progress.isRunning)
            // The morph's box, one for the draw and one for the clip layer (no array per frame).
            val drawBox = remember { FloatArray(MORPH_FIELDS) }
            val layerBox = remember { FloatArray(MORPH_FIELDS) }
            // "Collapse to one" keeps the lit tab's icon on screen through the whole morph (round 1
            // critics: mid-spring the container was an empty slab, the tabs gone by k = 0.3 and the
            // pill's content in only from 0.35): the pill's icon IS that icon, travelling from where
            // it sat in the full bar. So that it starts exactly there, each slot's icon centre is
            // measured (x, y px in the bar's box below, slot i at [2i, 2i + 1]; NaN: not yet), only at
            // rest (k = 0: no layer moves or scales the tabs then), and forgotten when the slots or the
            // arrangement change. No boxing, nothing per frame at rest.
            val slotIcons = remember(barIds, wide) { FloatArray(2 * barIds.size) { Float.NaN } }
            val boxCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
            fun iconAt(slot: Int): Modifier = Modifier.onGloballyPositioned { c ->
                if (slot < 0 || 2 * slot + 1 >= slotIcons.size) return@onGloballyPositioned
                if (progress.value != 0f || progress.isRunning) return@onGloballyPositioned
                val box = boxCoords[0]?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                if (!c.isAttached) return@onGloballyPositioned
                val at = box.localPositionOf(c, Offset(c.size.width / 2f, c.size.height / 2f))
                slotIcons[2 * slot] = at.x
                slotIcons[2 * slot + 1] = at.y
            }
            // While the bar is folded at all (k > 0) the lit tab's own glyph steps aside for the
            // pill's, which sits on the very same spot at k = 0: only the labels hand over
            // (TAB_FADE_RATE / PILL_IN_FROM), so two "Home" labels still never show at once. Read in
            // the icon's layer (draw phase), so the spring recomposes nothing.
            val litGlyph: () -> Float = { if (progress.value > 0f) 0f else 1f }
            Box(Modifier.fillMaxWidth().onPlaced { boxCoords[0] = it }) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            // Shrunk to icons (phone-wide only: unfolded the labels stay): the bar
                            // sinks by COMPACT_DROP so it is a compact strip with its icons in the
                            // middle. Draw-only (a layer translation, no relayout); the part that
                            // sinks under the screen's edge is the label room and the gesture strip.
                            translationY = if (collapse || wide) 0f else progress.value.coerceIn(0f, 1f) * COMPACT_DROP.dp.toPx()
                        }
                        .drawWithCache {
                            // Built again only when the page deep (a state read here: a palette
                            // fade redraws, never recomposes), the accent or the size changes.
                            val fill = barFillOf(deep)
                            // The collapsed pill: the full bar's selected tone, opaque (W5-NAVPILL).
                            val pillTone = indicator.compositeOver(fill)
                            val fadeH = BAR_FADE.dp.toPx()
                            // The page melts into the full bar over BAR_FADE above it; its strength
                            // (1 - the fold) goes on as the draw's alpha, so the brush is built once.
                            val fade = Brush.verticalGradient(
                                0f to fill.copy(alpha = 0f),
                                0.35f to fill.copy(alpha = 0.18f),
                                0.7f to fill.copy(alpha = 0.6f),
                                1f to fill,
                                startY = -fadeH,
                                endY = 0f,
                            )
                            val hair = 1.dp.toPx()
                            onDrawWithContent {
                                val k = progress.value
                                // Drawn by the bar itself, past its bounds (no extra layer). Shrunk or
                                // collapsed it is gone: content runs right to the bar's top (W4-NAVBAR).
                                val rest = (1f - k).coerceIn(0f, 1f)
                                if (!collapse) {
                                    // Shrink: the full-width fill runs under the whole fade, so it
                                    // fades with the labels.
                                    if (rest > 0f) drawRect(fade, Offset(0f, -fadeH), Size(size.width, fadeH), alpha = rest)
                                    // ONE fill from the (compact) bar's top to the screen's bottom edge,
                                    // seated by a white-8% hairline once shrunk.
                                    drawRect(fill)
                                    val line = (1f - rest)
                                    if (line > 0f) drawRect(Color.White.copy(alpha = HAIRLINE_ALPHA * line), size = Size(size.width, hair))
                                    drawContent()
                                    return@onDrawWithContent
                                }
                                // Collapse: the full-width container morphs into the pill at the start
                                // edge, its colour from the bar's fill to the lit tone.
                                morphBox(size.width, size.height, k, drawBox)
                                val left = drawBox[0]
                                val top = drawBox[1]
                                val w = drawBox[2] - left
                                val h = drawBox[3] - top
                                val r = drawBox[4]
                                // The page's melt follows the container (round 1 critics: the full-width
                                // fade outlived the full-width fill and ended in a hard line across the
                                // posters at the old bar's top): only over the box's straight top edge,
                                // at its top, and gone early in the fold (a floating pill has no melt);
                                // back over the last part of an unfold, when the box is nearly full width.
                                val melt = (1f - k / COLLAPSE_MELT_BY).coerceIn(0f, 1f)
                                if (melt > 0f) {
                                    val x0 = left + r
                                    val x1 = left + w - r
                                    if (x1 > x0) translate(x0, top) { drawRect(fade, Offset(0f, -fadeH), Size(x1 - x0, fadeH), alpha = melt) }
                                }
                                val c = androidx.compose.ui.graphics.lerp(fill, pillTone, tint.value.coerceIn(0f, 1f))
                                drawRoundRect(c, Offset(left, top), Size(w, h), CornerRadius(r, r))
                                val edge = k.coerceIn(0f, 1f)
                                if (edge > 0f) {
                                    drawRoundRect(
                                        Color.White.copy(alpha = HAIRLINE_ALPHA * edge),
                                        Offset(left, top),
                                        Size(w, h),
                                        CornerRadius(r, r),
                                        style = Stroke(hair),
                                    )
                                }
                                // The tabs: clipped by their own layer's outline (below).
                                drawContent()
                            }
                        }
                        .graphicsLayer {
                            // The tabs live INSIDE the morphing container (round 2 critics: mid-collapse
                            // the labels ran past its shrinking end, "Search" cut to "rch", one clock
                            // for the shape and another for its content): this layer clips them to the
                            // same rounded rect every frame of the spring (an outline: no path per
                            // frame), and touches outside it miss them. Settled full (k = 0): no clip.
                            // Settled collapsed: invisible, and an empty outline, so nothing hits them.
                            val k = progress.value
                            if (!collapse || k <= 0f) {
                                clip = false
                                shape = RectangleShape
                                alpha = 1f
                            } else if (collapsedNow) {
                                clip = true
                                shape = MorphShape.NONE
                                alpha = 0f
                            } else {
                                morphBox(size.width, size.height, k, layerBox)
                                clip = true
                                // A new value per frame: the layer only rebuilds its outline when the
                                // shape changes (one small object per frame, only while it morphs).
                                shape = MorphShape(layerBox[0], layerBox[1], layerBox[2], layerBox[3], layerBox[4])
                                alpha = 1f
                            }
                        },
                ) {
                    ShortNavigationBar(
                        // Unfolded: the tabs grouped in the middle (r4: labels spread over 1900 px).
                        // Phone-wide: in from the screen's sides, so the end tabs' pills never sit on
                        // the edge (round 4: six equal slots put Home's pill ~4dp from it).
                        modifier = (if (wide) Modifier.align(Alignment.CenterHorizontally).widthIn(max = (WIDE_TAB_DP * barIds.size).dp) else Modifier.padding(horizontal = SIDE_PAD.dp))
                            .onSizeChanged { if (it.height > 0 && it.height != barPx) barPx = it.height }
                            // Collapsed and settled: the hidden tabs are out of TalkBack (the pill speaks).
                            .then(if (collapsedNow) Modifier.clearAndSetSemantics { } else Modifier),
                        containerColor = Color.Transparent,
                        contentColor = ink,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        arrangement = if (wide) ShortNavigationBarArrangement.Centered else ShortNavigationBarArrangement.EqualWeight,
                    ) {
                        for (id in barIds) {
                            // Collapsing: every tab fades and shrinks away (the current one
                            // reappears in the pill).
                            val fadeAway = if (!collapse) Modifier else Modifier.graphicsLayer {
                                val k = progress.value
                                alpha = (1f - k * TAB_FADE_RATE).coerceIn(0f, 1f)
                                val s = 1f - TAB_SCALE_BY * k.coerceIn(0f, 1f)
                                scaleX = s
                                scaleY = s
                            }
                            val labelAlpha = Modifier.graphicsLayer {
                                alpha = if (wide || collapse) 1f else (1f - progress.value).coerceIn(0f, 1f)
                            }
                            val itemColors = ShortNavigationBarItemDefaults.colors(
                                selectedIconColor = ink,
                                selectedTextColorTopIconPosition = ink,
                                selectedTextColorStartIconPosition = ink,
                                selectedIndicatorColor = indicator,
                                unselectedIconColor = rest,
                                unselectedTextColor = rest,
                            )
                            if (id == MORE_ID) {
                                MoreItem(
                                    overflow, moreOpen, { moreOpen = it }, glowColor, ink, labelStyle,
                                    labelAlpha, fadeAway, wide, itemColors,
                                    iconAt = iconAt(barIds.indexOf(MORE_ID)),
                                    litGlyph = if (collapse) litGlyph else null,
                                )
                                continue
                            }
                            val item = items.first { it.id == id }
                            val on = item.id == selectedId
                            val bounce = remember(item.id) { Animatable(1f) }
                            val scope = rememberCoroutineScope()
                            val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
                            ShortNavigationBarItem(
                                selected = on,
                                onClick = {
                                    scope.launch {
                                        bounce.snapTo(BOUNCE_FROM)
                                        bounce.animateTo(1f, spring)
                                    }
                                    tap(item)
                                },
                                icon = {
                                    TabIcon(
                                        item, on, { bounce.value }, glowColor,
                                        modifier = iconAt(barIds.indexOf(item.id)),
                                        // Collapsing: the pill carries this glyph on (litGlyph).
                                        glyphAlpha = if (collapse && on) litGlyph else null,
                                    )
                                },
                                label = {
                                    Text(
                                        stringResource(item.label),
                                        style = labelStyle,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        // Folded to icons the label is gone visually; TalkBack still reads it.
                                        modifier = labelAlpha,
                                    )
                                },
                                modifier = fadeAway,
                                iconPosition = if (wide) NavigationItemIconPosition.Start else NavigationItemIconPosition.Top,
                                colors = itemColors,
                            )
                        }
                    }
                    // The gesture bar's strip, in the bar's colour.
                    Spacer(Modifier.fillMaxWidth().height(inset))
                }
                if (pillShown) {
                    val current = items.firstOrNull { it.id == selectedId && it.id !in hidden }
                    if (current != null) {
                        // Its slot in the bar: a tab under More travels from the More slot.
                        val index = barIds.indexOf(if (current.id in overflow) MORE_ID else current.id).coerceAtLeast(0)
                        Pill(
                            current, ink, inset, interactive = folded,
                            progress = { progress.value },
                            // Where the lit tab's icon sat in the full bar (its centre, px in the bar's
                            // box): the pill's icon travels from exactly there to the start edge.
                            // Measured at rest (slotIcons); until then the slot's middle on the icon's line.
                            iconFrom = {
                                val known = 2 * index + 1 < slotIcons.size
                                val mx = if (known) slotIcons[2 * index] else Float.NaN
                                val my = if (known) slotIcons[2 * index + 1] else Float.NaN
                                if (!mx.isNaN() && !my.isNaN()) {
                                    Offset(mx, my)
                                } else {
                                    val n = barIds.size.coerceAtLeast(1)
                                    val x = if (wide) {
                                        val group = minOf(barW, WIDE_TAB_DP.dp.toPx() * n)
                                        (barW - group) / 2f + group / n * (index + 0.5f)
                                    } else {
                                        val side = SIDE_PAD.dp.toPx()
                                        side + (barW - 2f * side) / n * (index + 0.5f)
                                    }
                                    val barH = barPx.toFloat().takeIf { it > 0f } ?: BAR_MIN_H.dp.toPx()
                                    Offset(x, if (wide) barH / 2f else TOP_ICON_Y.dp.toPx())
                                }
                            },
                            modifier = Modifier.align(Alignment.BottomStart),
                        )
                    }
                }
            }
        }
    }

    /**
     * The bar's fill from the page deep [deepArgb]: the deep at 94% over black (opaque, so nothing of
     * the page ghosts behind the labels), lifted by a white veil ([BAR_LIFT_INK]: on a page whose
     * field IS the deep colour, Library or a plain page, the bar still reads as its own container).
     * Draw-time only (the deep changes per LumenHost frame).
     */
    private fun barFillOf(deepArgb: Int): Color =
        Color(BAR_LIFT_INK).compositeOver(Color(com.fahadali.lumora.ui.common.ShellInk.over(ShellPalette.barFill(deepArgb), OPAQUE)))

    /**
     * "Collapse to one": the morphing container at fold [k] in a [w] x [h] bar (px), into [out]:
     * left, top, right, bottom, corner radius. Full width at k = 0, the pill at the start edge
     * (above the gesture bar) at k = 1. Read by the draw (the container) and the tabs' clip layer.
     */
    private fun Density.morphBox(w: Float, h: Float, k: Float, out: FloatArray) {
        val pillH = PILL_H.dp.toPx()
        val pillW = if (pillWidthPx > 0) pillWidthPx.toFloat() else PILL_MIN_W.dp.toPx()
        val bw = lerp(w, pillW, k).coerceAtLeast(pillH * 0.5f)
        val bh = lerp(h, pillH, k).coerceAtLeast(1f)
        val left = lerp(0f, PILL_START.dp.toPx(), k)
        val bottom = lerp(h, h - insetPx - PILL_BOTTOM.dp.toPx(), k)
        out[0] = left
        out[1] = bottom - bh
        out[2] = left + bw
        out[3] = bottom
        out[4] = lerp(0f, pillH / 2f, k).coerceIn(0f, minOf(bw, bh) / 2f)
    }

    /**
     * The tabs' clip while the bar collapses (a layer outline, not a path per frame): a rounded rect
     * in the layer's own px. A value class of a shape: a new box is a new shape, so the layer
     * rebuilds its outline (and its touch area) each frame of the morph. [NONE]: nothing at all.
     */
    private data class MorphShape(val left: Float, val top: Float, val right: Float, val bottom: Float, val radius: Float) : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
            Outline.Rounded(RoundRect(left, top, right, bottom, CornerRadius(radius, radius)))

        companion object {
            val NONE = MorphShape(0f, 0f, 0f, 0f, 0f)
        }
    }

    /** The tabs More holds now (empty: every visible tab fits the bar). */
    private fun overflowOf(shown: List<Int>): List<Int> =
        if (shown.size <= MAX_LABELLED) emptyList() else shown.subList(KEEP_EDGE, shown.size - KEEP_EDGE)

    /** The bar's own slots in order: [MORE_ID] stands in the middle for [overflowOf]'s tabs. */
    private fun barIdsOf(shown: List<Int>): List<Int> =
        if (shown.size <= MAX_LABELLED) shown else shown.take(KEEP_EDGE) + MORE_ID + shown.takeLast(KEEP_EDGE)

    /** The bar's slots now (MORE_ID = -1 for More): screen tests. Never more than five. */
    val barIds: List<Int> get() = barIdsOf(visibleIds)

    /** The tabs under More now (empty: none): screen tests. */
    val moreIds: List<Int> get() = overflowOf(visibleIds)

    /**
     * More (M3: a bar holds 3 to 5 destinations): Material's "more" glyph and label, or, while the
     * page shown is one of its tabs, that tab's filled icon over its glow and its label, lit like any
     * selected tab. A tap opens an M3 menu of its tabs (the current one ticked) at the slot, which
     * stays still while it is open (the bar is held); a pick is the tab's own tap.
     */
    @Composable
    private fun MoreItem(
        overflow: List<Int>,
        open: Boolean,
        setOpen: (Boolean) -> Unit,
        glowColor: Color,
        ink: Color,
        labelStyle: androidx.compose.ui.text.TextStyle,
        labelAlpha: Modifier,
        fadeAway: Modifier,
        wide: Boolean,
        colors: androidx.compose.material3.NavigationItemColors,
        /** Measures the slot's icon (the collapse's pill starts from it). */
        iconAt: Modifier,
        /** "Collapse to one": the lit glyph's alpha while the pill carries it on (null: always shown). */
        litGlyph: (() -> Float)?,
    ) {
        val current = items.firstOrNull { it.id == selectedId && it.id in overflow }
        val bounce = remember { Animatable(1f) }
        val scope = rememberCoroutineScope()
        val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
        val moreLabel = stringResource(R.string.nav_more)
        val label = current?.let { stringResource(it.label) } ?: moreLabel
        val desc = current?.let { stringResource(R.string.nav_more_current, label) } ?: moreLabel
        ShortNavigationBarItem(
            selected = current != null,
            onClick = {
                scope.launch {
                    bounce.snapTo(BOUNCE_FROM)
                    bounce.animateTo(1f, spring)
                }
                setOpen(!open)
            },
            icon = {
                Box(iconAt) {
                    if (current != null) {
                        TabIcon(current, true, { bounce.value }, glowColor, glyphAlpha = litGlyph)
                    } else {
                        Icon(
                            Icons.Rounded.MoreHoriz,
                            contentDescription = null,
                            modifier = Modifier.graphicsLayer {
                                val k = bounce.value
                                scaleX = k
                                scaleY = k
                            },
                        )
                    }
                    DropdownMenu(
                        expanded = open,
                        onDismissRequest = { setOpen(false) },
                        shape = MaterialTheme.shapes.large,
                    ) {
                        for (id in overflow) {
                            val item = items.firstOrNull { it.id == id } ?: continue
                            val on = id == selectedId
                            DropdownMenuItem(
                                text = { Text(stringResource(item.label)) },
                                onClick = {
                                    setOpen(false)
                                    tap(item)
                                },
                                leadingIcon = {
                                    Icon(painterResource(if (on) item.filledIcon else item.icon), contentDescription = null)
                                },
                                trailingIcon = if (on) {
                                    { Icon(com.fahadali.lumora.ui.m3e.components.LumoraIcons.check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                                } else null,
                            )
                        }
                    }
                }
            },
            label = {
                Text(
                    label,
                    style = labelStyle,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = labelAlpha,
                )
            },
            modifier = fadeAway.semantics { contentDescription = desc },
            iconPosition = if (wide) NavigationItemIconPosition.Start else NavigationItemIconPosition.Top,
            colors = colors,
        )
    }

    /**
     * "Collapse to one": the current tab's filled icon and its label, both white ([ink]), in the
     * collapsed container at the start edge (the container itself is drawn by the bar, morphing into
     * the full bar's selected tone). No glow oval behind the icon: the pill itself is the lit
     * container (W5-NAVPILL: the owner, "the tint on it is weird": a dark glyph in a brown blotch).
     * The icon is the lit tab's, carried on: at full strength from the first frame of a fold to the
     * last of an unfold, travelling between [iconFrom] (where the bar's lit icon sits) and the
     * pill's start; the label fades in from [PILL_IN_FROM], after the bar's labels have gone.
     * A tap only expands the bar (no scroll to the top, no reselect). TalkBack: "<Tab>, expand
     * navigation".
     */
    @Composable
    private fun Pill(
        item: Item,
        ink: Color,
        inset: androidx.compose.ui.unit.Dp,
        interactive: Boolean,
        progress: () -> Float,
        iconFrom: androidx.compose.ui.unit.Density.() -> Offset,
        modifier: Modifier,
    ) {
        val label = stringResource(item.label)
        val desc = stringResource(R.string.nav_collapsed_pill, label)
        val expand = stringResource(R.string.nav_collapsed_expand)
        val bounce = remember { Animatable(1f) }
        val scope = rememberCoroutineScope()
        val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
        val onTap = {
            scope.launch {
                bounce.snapTo(BOUNCE_FROM)
                bounce.animateTo(1f, spring)
            }
            FloatingBarHider.of(host).show()
        }
        Box(modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .padding(start = PILL_START.dp, bottom = inset + PILL_BOTTOM.dp)
                    .height(PILL_H.dp)
                    .widthIn(min = PILL_MIN_W.dp)
                    .onSizeChanged { if (it.width != pillWidthPx) pillWidthPx = it.width }
                    .graphicsLayer {
                        // No alpha here: the icon is on from the first frame (the label has its own).
                        val k = progress()
                        val back = (1f - k).coerceIn(0f, 1f)
                        // The pill's icon at rest (its centre, in the bar's box): the Row's start
                        // room, its start padding, half the icon; vertically the pill's middle.
                        val restX = (PILL_START + PILL_PAD_START + ICON_DP / 2f).dp.toPx()
                        val barH = barPx.toFloat().takeIf { it > 0f } ?: BAR_MIN_H.dp.toPx()
                        val restY = barH - PILL_BOTTOM.dp.toPx() - size.height / 2f
                        // From the bar's lit icon, exactly (k = 0), to the pill's start (k = 1).
                        val from = iconFrom()
                        translationX = (from.x - restX) * back
                        translationY = (from.y - restY) * back
                    }
                    .clip(CircleShape)
                    .then(
                        if (interactive) {
                            Modifier
                                .clearAndSetSemantics {
                                    contentDescription = desc
                                    role = Role.Button
                                    onClick(label = expand) { onTap(); true }
                                }
                                .clickable(onClickLabel = expand) { onTap() }
                        } else {
                            Modifier.clearAndSetSemantics { }
                        },
                    )
                    .padding(start = PILL_PAD_START.dp, end = PILL_PAD_END.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Outside the bar the Icon has no item colours: its tint is given (white), never
                // LocalContentColor's default (black), and no glow (the pill is lit).
                TabIcon(item, true, { bounce.value }, Color.Unspecified, tint = ink)
                Spacer(Modifier.width(PILL_GAP.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = ink,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    // In only once the bar's labels have gone (never two "Home"s at once).
                    modifier = Modifier.graphicsLayer {
                        alpha = ((progress() - PILL_IN_FROM) / (1f - PILL_IN_FROM)).coerceIn(0f, 1f)
                    },
                )
            }
        }
    }

    /**
     * A tab's icon: the filled twin while selected, over the soft Lumora glow oval in the page's
     * [glowColor] (drawn past the icon's 24dp box: no layout change, nothing on the others; none
     * when unspecified), and the tap's bounce ([scale]) as a layer scale. [tint]: in the bar and the
     * rail, the item's colours (LocalContentColor, selected / rest as M3 animates them); the
     * collapsed pill, outside any item, passes its ink. [modifier]: outside the glow and the bounce
     * (the bar measures its icons with it). [glyphAlpha]: the glyph alone (not its glow), read in
     * its layer; null, always 1.
     */
    @Composable
    private fun TabIcon(
        item: Item,
        on: Boolean,
        scale: () -> Float,
        glowColor: Color,
        tint: Color = LocalContentColor.current,
        modifier: Modifier = Modifier,
        glyphAlpha: (() -> Float)? = null,
    ) {
        val density = LocalDensity.current
        // The oval's brush, once per colour: centred on the icon's box when drawn (its shader is
        // made for that size and kept), the radius fixed in px.
        val glow = remember(glowColor, density) {
            if (!glowColor.isSpecified) {
                null
            } else {
                Brush.radialGradient(
                    0f to glowColor.copy(alpha = GLOW_ALPHA),
                    0.55f to glowColor.copy(alpha = GLOW_ALPHA * 0.45f),
                    1f to glowColor.copy(alpha = 0f),
                    radius = with(density) { GLOW_W.dp.toPx() } / 2f,
                )
            }
        }
        Icon(
            painterResource(if (on) item.filledIcon else item.icon),
            contentDescription = null,
            tint = tint,
            modifier = modifier
                .drawBehind {
                    if (!on || glow == null) return@drawBehind
                    val w = GLOW_W.dp.toPx()
                    val h = GLOW_H.dp.toPx()
                    // A circle squashed into the oval: the fade runs out to clear on every side (no edge).
                    scale(1f, h / w, pivot = center) {
                        drawCircle(glow, radius = w / 2f, center = center)
                    }
                }
                .graphicsLayer {
                    val k = scale()
                    scaleX = k
                    scaleY = k
                    alpha = glyphAlpha?.invoke() ?: 1f
                },
        )
    }

    /**
     * Expanded width: the M3E collapsed [WideNavigationRail] at [RAIL_W], full height, in the bar's own
     * fill; the tabs in the middle of it, icon over label, the selected one in the same tonal pill
     * with the glow under its icon. The gesture bar's inset keeps the last tab off the gesture strip.
     */
    @Composable
    private fun Rail() {
        // The rail is FLAT on the surface, as M3E's (round 1 critics, 2026-11-01: the glow wash from
        // the top and the soft fade past its trailing edge read as a frosted side panel, iOS glass /
        // the old drawer). Under a page that draws its field beneath it (Home, Movies, Series, Live
        // TV and the categories) it draws nothing: one surface. Elsewhere one flat fill in the page's
        // deep colour (the breathing field's base), no wash, no gradient edge.
        // The fill (the page deep, per LumenHost frame) is read only in the drawBehind below.
        val rest = Color(ShellPalette.tabRest(com.fahadali.lumora.ui.m3e.isNight()))
        val ink = Color(ShellPalette.tabSelected(com.fahadali.lumora.ui.m3e.isNight()))
        val glowColor = if (com.fahadali.lumora.ui.lumen.LumoraPrefs.glow(androidx.compose.ui.platform.LocalContext.current))
            LocalLumoraGlow.current.takeIf { it.isSpecified } ?: MaterialTheme.colorScheme.primary else Color.Unspecified
        // See-through, as the bar's: over the rail's own fill (or the page's field under it).
        val indicator = MaterialTheme.colorScheme.primary.copy(alpha = INDICATOR_ALPHA)
        val density = LocalDensity.current
        val inset = with(density) { insetPx.toDp() }
        // The tabs start under the top strip's row (the LUMORA wordmark's line), not mid-height.
        val top = with(density) { railTopPx.toDp() } + RAIL_TOP_GAP.dp
        val navLabel = stringResource(R.string.shell_nav_label)
        val clear = underlays.isNotEmpty()
        WideNavigationRail(
            modifier = Modifier
                .width(RAIL_W.dp)
                .fillMaxHeight()
                .drawBehind {
                    // The page's field is under the rail: nothing of the rail's own (no fill, wash or edge).
                    if (clear) return@drawBehind
                    drawRect(Color(deep))
                }
                .semantics { contentDescription = navLabel },
            colors = WideNavigationRailDefaults.colors(containerColor = Color.Transparent, contentColor = ink),
            windowInsets = WindowInsets(0, 0, 0, 0),
            arrangement = Arrangement.Top,
            contentPadding = PaddingValues(top = top, bottom = inset),
        ) {
            for (item in items) {
                if (item.id in hidden) continue
                val on = item.id == selectedId
                val bounce = remember(item.id) { Animatable(1f) }
                val scope = rememberCoroutineScope()
                val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
                WideNavigationRailItem(
                    selected = on,
                    onClick = {
                        scope.launch {
                            bounce.snapTo(BOUNCE_FROM)
                            bounce.animateTo(1f, spring)
                        }
                        tap(item)
                    },
                    icon = { TabIcon(item, on, { bounce.value }, glowColor) },
                    label = {
                        Text(
                            stringResource(item.label),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    railExpanded = false,
                    colors = WideNavigationRailItemDefaults.colors(
                        selectedIconColor = ink,
                        selectedTextColorTopIconPosition = ink,
                        selectedTextColorStartIconPosition = ink,
                        selectedIndicatorColor = indicator,
                        unselectedIconColor = rest,
                        unselectedTextColor = rest,
                    ),
                )
            }
        }
    }

    private fun tap(item: Item) {
        if (item.id == selectedId) {
            // No tick on a reselect.
            onReselect?.invoke(item.id)
        } else {
            Motion.tick(compose)
            setSelected(item.id)
            onSelect?.invoke(item.id)
        }
    }

    // ── Lumora: the fill follows the page's deep colour ──

    private var lumen: LumenHost? = null
    private val lumenListener: (LumenHost.Frame) -> Unit = { f -> paintFill(f) }
    private val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(ctx)
    /** Living art, read on attach and when the setting changes (never per frame). */
    private var livingArt = true
    private val prefListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == LumoraPrefs.KEY_LIVING_ART) {
            livingArt = LumoraPrefs.livingArt(ctx)
            paintFill(lumen?.frame())
        }
    }

    private fun activityOf(c: Context): androidx.fragment.app.FragmentActivity? {
        var x: Context? = c
        while (x is ContextWrapper) {
            if (x is androidx.fragment.app.FragmentActivity) return x
            x = x.baseContext
        }
        return null
    }

    /**
     * Power saver (the fold snaps then), kept from its broadcast while the bar is attached: read
     * once on attach and on each change, never a binder call per scroll start / stop (setCompact).
     */
    private var powerSave = false
    private var powerRegistered = false
    private val powerReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, intent: android.content.Intent) {
            powerSave = readPowerSave()
        }
    }

    private fun readPowerSave(): Boolean =
        ctx.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true

    private fun attachLumen() {
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        if (!powerRegistered) {
            powerSave = readPowerSave()
            androidx.core.content.ContextCompat.registerReceiver(
                ctx, powerReceiver, android.content.IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            powerRegistered = true
        }
        livingArt = LumoraPrefs.livingArt(ctx)
        if (lumen == null) {
            val act = activityOf(ctx)
            if (act != null && !act.isFinishing && !act.isDestroyed) {
                lumen = LumenHost.of(act).also { it.addListener(lumenListener) }
            }
        }
        paintFill(lumen?.frame())
    }

    private fun detachLumen() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        if (powerRegistered) {
            powerRegistered = false
            try {
                ctx.unregisterReceiver(powerReceiver)
            } catch (_: IllegalArgumentException) {
                // Already gone with its context.
            }
        }
        lumen?.removeListener(lumenListener)
        lumen = null
    }

    /** The page deep from frame [f] (Living art on), else the plain page colour; one state write. */
    private fun paintFill(f: LumenHost.Frame?) {
        val page = if (f != null && livingArt) Lumen.pageOf(ctx, f) else null
        val c = (page?.deep ?: PageColor.of(ctx)) or OPAQUE
        if (c != deep) deep = c
    }

    init {
        host.background = null
        host.foreground = null
        host.elevation = 0f
        host.setPadding(0, 0, 0, 0)
        host.clipChildren = false
        host.removeAllViews()
        host.addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        host.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = attachLumen()
            override fun onViewDetachedFromWindow(v: View) = detachLumen()
        })
        if (host.isAttachedToWindow) attachLumen()
        // The full height pages keep clear of (rememberShellBarPadding, padForFloatingBar).
        host.addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ ->
            val hider = FloatingBarHider.of(v)
            val h = bottom - top
            // Rail: the host is only the gesture bar's room, possibly 0 tall: that is the room to keep.
            if (rail) {
                if (h != hider.fullHeight) hider.fullHeight = h
            } else if (!hider.compacted && h > 0 && h != hider.fullHeight) hider.fullHeight = h
        }
        // Expanded width or not: decided from the shell's own width (a fold recreates the activity,
        // a rotation or a resized window may not), and the rail follows the host's visibility.
        updateRail(ctx.resources.configuration.screenWidthDp)
        (host.parent as? ViewGroup)?.let { root ->
            root.addOnLayoutChangeListener { v, l, _, r, _, ol, _, or, _ ->
                if (r - l != or - ol && r > l) updateRail(((r - l) / v.resources.displayMetrics.density).toInt())
                syncRail()
            }
        }
        host.viewTreeObserver.addOnPreDrawListener(railSync)
    }

    private fun updateRail(widthDp: Int) {
        val want = widthDp >= RAIL_DP
        FloatingBarHider.of(host).railed = want
        // The rail never shrinks or collapses: nothing rides on a compact bar there.
        if (want && settled != Settled.FULL) settled = Settled.FULL
        if (want == rail && (railView != null) == want) return
        rail = want
        // The rail has no bottom bar: no gesture-bar protection either (it darkened the last row).
        (generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.firstOrNull { it is MainActivity } as? MainActivity)
            ?.takeIf { it.isEdgeReady }?.edge?.bottomBarShown = !want
        val root = host.parent as? ViewGroup
        if (want && root != null) {
            val v = ComposeView(ctx).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                // The rail's trailing fade draws past its end edge.
                clipChildren = false
                setContent { LumoraTheme { com.fahadali.lumora.ui.m3e.LumoraLightTheme { Rail() } } }
            }
            // Right under the bar's host: over the page and its protections, under nothing else.
            root.addView(
                v,
                root.indexOfChild(host).coerceAtLeast(0),
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, android.view.Gravity.START),
            )
            v.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncRail(force = true) }
            railView = v
        } else {
            railView?.let { (it.parent as? ViewGroup)?.removeView(it) }
            railView = null
            FloatingBarHider.of(host).fullHeight = 0
        }
        syncRail(force = true)
        host.requestLayout()
    }

    /** The rail shown like the host (settings pages hide both), and the room the page and the strip leave it. */
    private fun syncRail(force: Boolean = false) {
        val v = railView
        val shown = v != null && host.visibility == View.VISIBLE
        if (v != null) {
            val vis = if (shown) View.VISIBLE else View.GONE
            if (v.visibility != vis) v.visibility = vis
            if (v.alpha != host.alpha) v.alpha = host.alpha
        }
        if (shown) {
            val strip = (host.parent as? ViewGroup)?.findViewById<View>(R.id.shell_top_strip)
            val stripBottom = strip?.bottom ?: 0
            if (stripBottom != railTopPx) railTopPx = stripBottom
        }
        val room = if (shown) v!!.width else 0
        // Search's field floats over the page from the activity's content: it starts after the rail
        // too (round 2 critics: it covered the rail's Live TV tab). Two int compares once found.
        val pill = searchPill ?: activityOf(ctx)?.let { com.fahadali.lumora.ui.common.SearchPill.of(it) }?.also { searchPill = it }
        if (pill != null && pill.startRoom != room) pill.startRoom = room
        if (room == railRoom && !force) return
        railRoom = room
        val root = host.parent as? ViewGroup ?: return
        root.findViewById<View>(R.id.fragment_container)?.let { page ->
            val lp = page.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null && lp.marginStart != room) {
                lp.marginStart = room
                page.layoutParams = lp
            }
        }
        root.findViewById<View>(R.id.shell_top_strip)?.let { strip ->
            if (strip.paddingStart != room) strip.setPaddingRelative(room, strip.paddingTop, strip.paddingEnd, strip.paddingBottom)
        }
    }

    /** The gesture bar's height: the bar grows by it, in its own colour. */
    fun setBottomInset(px: Int) {
        val v = px.coerceAtLeast(0)
        if (v != insetPx) insetPx = v
    }

    /** Shows / hides one tab (Movies / Series / Live follow the playlist's kinds). */
    fun setTabVisible(id: Int, visible: Boolean) {
        if (items.none { it.id == id }) return
        val now = if (visible) hidden - id else hidden + id
        if (now != hidden) hidden = now
    }

    /** Lights [id]; ids not in the bar (settings pages) light nothing. M3E animates the change. */
    @Suppress("UNUSED_PARAMETER")
    fun setSelected(id: Int, animate: Boolean = true) {
        if (id != selectedId) selectedId = id
    }

    /**
     * The compact bar while scrolling (true) or the full bar again. The mode is read here, from the
     * setting ([FloatingBarHider.collapseMode]): "Shrink to icons" fades the labels and sinks the bar
     * into an icon strip; "Collapse to one" morphs it into a single pill (the current tab) at the
     * start edge. Expanding runs the same way back. On the rail nothing changes.
     */
    fun setCompact(on: Boolean) {
        val hider = FloatingBarHider.of(host)
        if (on) {
            val c = hider.collapseMode
            if (c != collapseStyle) collapseStyle = c
        }
        // Power saver from its broadcast (attachLumen): no binder call per scroll start / stop.
        snapNext = !android.animation.ValueAnimator.areAnimatorsEnabled() || powerSave
        if (labelsFolded != on) labelsFolded = on
        // The rail never shrinks: settled at full size at once.
        if (rail) hider.settle(false)
    }

    private companion object {
        /** From this width (dp) the items group in the middle, icon before label. */
        const val EXPANDED_DP = 600

        /** From this width (dp) the shell has the rail instead of the bottom bar ([DeskMetrics.RAIL_DP]). */
        const val RAIL_DP = com.fahadali.lumora.ui.lumen.DeskMetrics.RAIL_DP

        /** The most destinations a bar holds (M3: 3 to 5); with more, the middle ones go under More. */
        const val MAX_LABELLED = 5

        /** With More: how many tabs stay at each end of the bar (IPTV: Home, Live TV ... Library, Search). */
        const val KEEP_EDGE = 2

        /** The More slot's id among the bar's slots (no real tab id is negative). */
        const val MORE_ID = -1

        /** Unfolded: each tab's share of the grouped bar (dp). */
        const val WIDE_TAB_DP = 120

        /** The glow oval under the selected icon (dp) and its strength at the middle. */
        const val GLOW_W = 56
        const val GLOW_H = 36
        const val GLOW_ALPHA = 0.42f

        /** The soft fade from the bar's fill up into the page (dp), drawn by the bar's own draw. */
        const val BAR_FADE = 24

        /** The white veil over the page deep that makes the bar's container (white 5%). */
        const val BAR_LIFT_INK = 0x0DFFFFFF

        /** The selected tab's tonal pill: the page's glow at this strength over the bar's fill. */
        const val INDICATOR_ALPHA = 0.30f

        /**
         * How far the bar sinks when shrunk to icons (dp): the M3E short bar is 64dp with its icon
         * centred 22dp from the top, so 20dp leaves a 44dp strip with the icon in its middle.
         */
        const val COMPACT_DROP = 20

        /** Shrunk to icons / the collapsed pill: the white hairline on its top edge (white 8%). */
        const val HAIRLINE_ALPHA = 0.08f

        /** The collapsed pill (dp): height, room to the start edge and above the gesture bar, padding. */
        const val PILL_H = 56
        const val PILL_START = 16
        const val PILL_BOTTOM = 8
        const val PILL_MIN_W = 112
        const val PILL_PAD_START = 16
        const val PILL_PAD_END = 20
        const val PILL_GAP = 8

        /** The morph's box: left, top, right, bottom, corner radius (morphBox). */
        const val MORPH_FIELDS = 5

        /**
         * Collapsing: the tabs are gone by 1 / this of the spring (0.3), shrinking by this much:
         * before the pill's own label comes in at [PILL_IN_FROM], so the current tab's label and the
         * pill's never show together (round 2 critics: two "Home" labels overlapped mid-collapse).
         * The lit tab's ICON does not fade: the pill's carries it on from k = 0 (round 1 critics,
         * 2026-11-07: with every glyph gone by 0.3 the container was empty mid-spring).
         */
        const val TAB_FADE_RATE = 3.4f
        const val TAB_SCALE_BY = 0.25f

        /** The pill's LABEL shows from this point of the spring on (its icon is on throughout). */
        const val PILL_IN_FROM = 0.35f

        /** A tab's icon (dp, M3's 24dp), and its centre's line in the phone-wide short bar before it is measured. */
        const val ICON_DP = 24
        const val TOP_ICON_Y = 22

        /**
         * "Collapse to one": the page's melt over the morphing container is gone by this much of the
         * fold (with the other tabs, TAB_FADE_RATE), and back over the last of an unfold.
         */
        const val COLLAPSE_MELT_BY = 0.3f

        /** The short bar's height before it has been measured (dp). */
        const val BAR_MIN_H = 64

        /** The phone-wide bar's room at the screen's sides (dp). */
        const val SIDE_PAD = 8

        /**
         * The rail's width (dp). M3E's collapsed [WideNavigationRail] measures itself at 96dp, which
         * next to a phone-sized icon and a one-word label is 16dp of empty air down both sides: the
         * owner read it as "too wide" against the icon-only rails other apps use (2026-12-20). 80dp
         * is M3's own navigation-rail width, so the tabs keep their labels (the bottom bar has them
         * too) and the page gets the 16dp back: the page's start margin is the rail's MEASURED width
         * (syncRail), so nothing else needs telling.
         */
        const val RAIL_W = 80

        /** The rail: the room between the top strip's row and the first tab (dp); RAIL_FADE is retired (the rail is flat), kept for reference. */
        const val RAIL_TOP_GAP = 12
        const val RAIL_FADE = 16

        /** Where a tap's bounce starts (the icon squashes, then springs back). */
        const val BOUNCE_FROM = 0.82f

        const val OPAQUE = -0x1000000 // 0xFF000000
    }
}
