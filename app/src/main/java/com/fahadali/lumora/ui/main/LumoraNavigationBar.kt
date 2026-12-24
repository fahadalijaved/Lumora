@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.combinedClickable
import android.os.Build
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
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.util.lerp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.draw.drawBehind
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
import com.fahadali.lumora.ui.common.BarFrost
import com.fahadali.lumora.ui.common.BarHaptics
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.common.ShellRoot
import com.fahadali.lumora.ui.common.GlideRules
import com.fahadali.lumora.ui.common.NavMetrics
import com.fahadali.lumora.ui.common.PageColor
import com.fahadali.lumora.ui.common.ShellPalette
import com.fahadali.lumora.ui.lumen.Lumen
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow
import com.fahadali.lumora.ui.m3e.components.drawLumoraHalo
import kotlinx.coroutines.launch

/**
 * The main screen's navigation: a floating bar at the bottom, or the rail down the start edge on an
 * expanded screen. Hosted in the shell's View [host] (activity_main's `floating_tab_bar`: Hud finds
 * it by id and sits above it, [FloatingBarHider] slides it by its View translation, no relayout).
 *
 * The bar (2026-12-21, the owner: "rounded floating bottombar"; the M3E ShortNavigationBar seated on
 * the screen's edge read as an old design):
 * - M3E's floating toolbar: a 64dp pill with the hero card's side margins ([NavMetrics]), a little
 *   above the gesture bar. The page runs on around and under it, and a touch beside it is the page's.
 * - Its surface is the page's deep colour (the activity's LumenHost frame while Living art is on)
 *   raised a step ([ShellPalette.floatFill]), with a 1dp outline and a soft shadow. FROSTED
 *   (2026-12-22, the owner: "a bit of frostedness ... like samsung bottombars"): see-through over the
 *   page behind it, blurred ([BarFrost]), on Android 12 and newer; opaque before that, in power
 *   saver and on a low-memory phone ([updateFrost]).
 * - Every tab the same width, its name under its icon, up to IPTV's six (no More menu any more). The
 *   selection is ONE shape in the page's accent, concentric with the bar, that moves between the
 *   tabs: the icon it reaches fills in, grows a little and rises, and its name turns bold.
 * - Glide (XGram's): a finger along the bar carries the selection with it, one to one, and the pages
 *   too ([pager]), across as many tabs as it goes; let go, it settles on the nearest one, or the next
 *   one when thrown ([GlideRules]). Pulled past an end the selection gives way and springs back. A
 *   tap slides to the page from its side (MainActivity).
 * - Long names (another language, a large font) get smaller together, down to [NAME_MIN], before the
 *   longest is cut.
 * - "Shrink to icons" ([setCompact]): the names fade and the bar's top sinks to a 48dp strip, its
 *   foot where it was. Draw only (no relayout). Lists keep the full bar's room (the bar grows back on
 *   every scroll stop; a list at its end would not follow).
 * - "Collapse to one" (W4-NAVBAR): the container morphs into a single pill at the start edge (width,
 *   height on `motionScheme.defaultSpatialSpec`, the colour on the effects spec) holding the current
 *   tab's filled icon and its name on the selection's own tone (W5-NAVPILL). The lit icon persists
 *   through it (M3E container transform): the pill's icon is on at full strength from the first
 *   frame, travelling from the exact spot the bar's sat; only the names hand over (the bar's are gone
 *   by [TAB_FADE_RATE], the pill's comes in from [PILL_IN_FROM]: never two at once). Settled, the
 *   tabs stay composed (an expand rebuilds nothing) but hidden: layer alpha 0, an empty clip outline
 *   (no touch reaches them) and no semantics (TalkBack reads only the pill); a tap only expands.
 *
 * The rail (800dp and wider: the Fold's open inner screen, 802dp upright): M3E's collapsed
 * [WideNavigationRail], its own ComposeView in the shell's root right under the bar's host; the host
 * stays at the bottom holding only the gesture bar's room (so every page's bottom padding, Hud and
 * [FloatingBarHider] keep working unchanged), the page container gets the rail's width as its start
 * margin (EdgeToEdge owns its padding) and the top strip as its start padding. It follows the host's
 * visibility and alpha and never slides away, shrinks or glides.
 *
 * Perf: the page deep ([deep], written per LumenHost frame) and the selection's place are read only
 * in draw and in layers (a palette fade or a glide redraws, never recomposes); the shadow is one
 * cached nine-slice mask; the collapse clips with a layer outline (no path per frame); power saver
 * comes from its broadcast, not a binder call per scroll.
 */
class LumoraNavigationBar(
    private val host: FrameLayout,
    items: List<Item>,
) {
    /**
     * [filledIcon]: the solid version the tab shows while selected. [materialIcon] / [materialFilled]:
     * the same two in the Material set (Settings > Appearance > Tab icons).
     */
    data class Item(
        val id: Int, val icon: Int, val label: Int, val filledIcon: Int = icon,
        val materialIcon: Int = icon, val materialFilled: Int = materialIcon,
    )

    /** The tabs wear the Material icons: Compose state, follows the setting while attached. */
    private var materialIcons by mutableStateOf(LumoraPrefs.materialTabIcons(host.context))

    private fun iconOf(item: Item, on: Boolean): Int = when {
        materialIcons -> if (on) item.materialFilled else item.materialIcon
        else -> if (on) item.filledIcon else item.icon
    }

    private val ctx: Context = host.context
    private val items: List<Item> = items.toList()

    var onSelect: ((Int) -> Unit)? = null
    var onReselect: ((Int) -> Unit)? = null

    /** A tab held: its id and its box in window pixels ([TabPlaces]). */
    var onHold: ((Int, android.graphics.Rect) -> Unit)? = null

    /** The pages a glide carries (MainActivity). None: the bar only takes taps. */
    interface Pager {
        /** A finger starts along the bar over [ids] (its tabs, in order) from the tab [at]: false, not now. */
        fun begin(ids: List<Int>, at: Int): Boolean

        /** The selection is at [place] (in tabs, from the first): the two pages around it follow. Per frame. */
        fun moveTo(place: Float)

        /** It settled on the tab [id] (perhaps the one it started from): that is the page now. */
        fun land(id: Int)
    }

    var pager: Pager? = null

    // ── Compose state (written from the View side, read by the bar) ──

    private var selectedId by mutableIntStateOf(-1)
    private var hidden by mutableStateOf(emptySet<Int>())
    private var labelsFolded by mutableStateOf(false)

    /** "Collapse to one" (W4-NAVBAR): the compact bar is one pill, not an icon strip. Read on fold. */
    private var collapseStyle by mutableStateOf(false)

    /** The next fold / unfold snaps (animations off, power saver): read when it starts, not per frame. */
    private var snapNext = false

    /** The collapsed pill's width (px): draw-phase reads. */
    private var pillWidthPx by mutableIntStateOf(0)

    // ── The selection and the glide ──

    /** Where the selection is, in tabs from the first. Read in draw and layers only. */
    private val place = Animatable(0f)

    /** How far the selection gives way past an end (in tabs, [GlideRules.give]). */
    private val pull = Animatable(0f)

    /** A finger carries the selection, or it is still settling after one. */
    private var gliding = false

    /** The selection is under a finger, or settling from one: the icons fill as it passes. Read in layers. */
    private var byFinger by mutableStateOf(false)
    private var glideTabs: List<Int> = emptyList()

    /** Where the finger has brought it (past the ends too), and the tab it is settling on. */
    private var glideRaw = 0f
    private var glideTo = 0
    private var glideNear = 0

    /** A glide ended: the selection goes to the lit tab, whatever became of the page. */
    private var landings by mutableIntStateOf(0)

    /** Under a finger, or settling after one (screen tests). */
    val isGliding: Boolean get() = gliding

    /** Where the selection is now, in tabs (screen tests). */
    val glidePlace: Float get() = place.value

    private fun animates(): Boolean = android.animation.ValueAnimator.areAnimatorsEnabled() && !powerSave

    private suspend fun beginGlide(tabs: List<Int>) {
        // Caught while it was still settling: that settle ends here, unlanded.
        place.stop()
        pull.stop()
        if (!gliding) {
            val at = tabs.indexOf(selectedId)
            if (at < 0 || pager?.begin(tabs, at) != true) return
            gliding = true
            byFinger = true
            glideTabs = tabs
            // The bar stays while a finger is on it.
            FloatingBarHider.of(host).hold()
        }
        // From where the selection is now, not from the tab it was going to.
        glideRaw = place.value
        glideNear = Math.round(glideRaw)
    }

    /** The finger moved [tabs] of a tab's width along the bar. */
    private fun glideBy(tabs: Float, scope: kotlinx.coroutines.CoroutineScope) {
        if (!gliding) return
        glideRaw += tabs
        val at = GlideRules.clamp(glideRaw, glideTabs.size)
        val give = GlideRules.give(glideRaw - at)
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { place.snapTo(at) }
        if (give != 0f || pull.value != 0f) {
            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { pull.snapTo(give) }
        }
        pager?.moveTo(at)
        // One tick as it comes over each tab.
        val near = Math.round(at)
        if (near != glideNear) {
            glideNear = near
            BarHaptics.over(compose)
        }
    }

    /** Let go, moving at [velocity] tabs per second: it settles on a tab, and that page is the page. */
    private suspend fun endGlide(velocity: Float, scope: kotlinx.coroutines.CoroutineScope) {
        if (!gliding) return
        val from = GlideRules.clamp(glideRaw, glideTabs.size)
        val to = GlideRules.target(from, velocity, glideTabs.size)
        glideTo = to
        // A flick carries it on to a tab the finger never came over.
        if (to != glideNear) BarHaptics.opened(compose)
        val moves = animates()
        if (pull.value != 0f) scope.launch { if (moves) pull.animateTo(0f, PULL_BACK) else pull.snapTo(0f) }
        if (moves && from != to.toFloat()) {
            val lo = minOf(from, to.toFloat())
            val hi = maxOf(from, to.toFloat())
            // No bounce: the pages move by the same value, and one that overshot would show the
            // window's edge behind it.
            place.animateTo(to.toFloat(), SETTLE, initialVelocity = velocity) {
                if (gliding) pager?.moveTo(value.coerceIn(lo, hi))
            }
        } else {
            place.snapTo(to.toFloat())
        }
        landGlide()
    }

    private fun landGlide() {
        if (!gliding) return
        gliding = false
        FloatingBarHider.of(host).release()
        glideTabs.getOrNull(glideTo)?.let { pager?.land(it) }
        byFinger = false
        landings++
    }

    /** Ends a glide at once, on the tab it is nearest to (a tap, the screen going away, a tab gone). */
    fun finishGlide() {
        if (!gliding) return
        glideTo = GlideRules.target(place.value, 0f, glideTabs.size)
        landGlide()
    }

    /**
     * The page's deep colour (opaque), written on every LumenHost frame of a palette fade. Read ONLY
     * in draw (the bar's drawWithCache, the rail's drawBehind): a fade redraws, never recomposes.
     */
    private var deep by mutableIntStateOf(PageColor.of(ctx) or OPAQUE)

    // ── The frost: the page behind the bar, blurred (BarFrost) ──

    /** The bar may be see-through now. Read in draw. */
    private var frostOn by mutableStateOf(false)

    /** Moved when the bar was drawn opaque because the page had not been recorded yet: draw it again. */
    private var frostRedraw by mutableIntStateOf(0)
    private var frostMissed = false
    private var frost: BarFrost? = null

    /** The last draw of the bar was frosted (screen tests). */
    var isFrosted = false
        private set

    private val shellRoot: ShellRoot? get() = host.parent as? ShellRoot

    /** Android 12's blur, a window to draw in, and not in power saver, on a low-memory phone or with the rail. */
    private fun updateFrost() {
        val root = shellRoot
        val on = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && root != null &&
            host.isAttachedToWindow && !rail && !powerSave && !lowMemory
        root?.keepsPage = on
        if (on != frostOn) frostOn = on
    }

    private val lowMemory: Boolean by lazy {
        ctx.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
    }

    private fun drawFrost(canvas: android.graphics.Canvas, l: Float, t: Float, w: Float, h: Float, r: Float, deep: Int, night: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val root = shellRoot ?: return false
        if (!canvas.isHardwareAccelerated) return false
        val f = frost ?: BarFrost(compose, night).also { frost = it }
        return f.draw(canvas, root, l, t, w, h, r, deep).also { frostMissed = !it }
    }

    /** Before every frame of the window: what is behind the bar may have moved, or the bar itself. */
    private fun followFrost() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (!frostOn) return
        val root = shellRoot ?: return
        if (frostMissed) {
            if (root.page != null) {
                frostMissed = false
                frostRedraw++
            }
            return
        }
        // The pages' recording is gone (destroyed with the hidden window) and nobody drew them again yet.
        if (root.page == null) {
            frostMissed = true
            root.invalidate()
            return
        }
        // Slid away or hidden: nothing to follow.
        if (host.visibility != View.VISIBLE || host.translationY >= host.height) return
        frost?.record(root)
    }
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
        followFrost()
        true
    }

    /** Tabs shown now, in order (ShellScreenTest: Stremio 4-5, IPTV 6). */
    val visibleIds: List<Int> get() = items.map { it.id }.filter { it !in hidden }

    /** The tab lit now (-1: none). */
    val selected: Int get() = selectedId

    /** Shrunk to icons (or collapsed to one) now. */
    val compact: Boolean get() = labelsFolded

    /** The fold's progress now (0 full, 1 compact; past 1 in the collapse spring's overshoot): screen tests. */
    val foldProgress: Float get() = fold.value

    /** The fold itself, the bar's own: what rides on the bar follows it ([FloatingBarHider.fold]). */
    private val fold = Animatable(0f)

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

    /** The collapsed pill's middle above the gesture bar (px): what rides on its line centres on it. */
    fun pillLinePx(insetPx: Int): Int {
        val d = ctx.resources.displayMetrics.density
        return ((NavMetrics.gapDp(insetPx / d) + NavMetrics.PILL_DP / 2f) * d).toInt() - insetPx
    }

    private val compose = ComposeView(ctx).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        // The bar's shadow draws past its top (no clip, no extra layer).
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
        val night = com.fahadali.lumora.ui.m3e.isNight()
        // The bar's surface (the page deep, ShellPalette.floatFill) is NOT read here: it changes on
        // every LumenHost frame of a palette fade, and only the draw below reads it (W5-NAVPILL).
        val ink = Color(ShellPalette.tabSelected(night))
        // The page's accent (the theme's primary, seeded from the title), see-through over the bar's
        // surface; the collapsed pill wears the same tone, made opaque in draw.
        val accent = MaterialTheme.colorScheme.primary
        val indicator = accent.copy(alpha = INDICATOR_ALPHA)
        val density = LocalDensity.current
        val gap = NavMetrics.gapDp(with(density) { insetPx.toDp().value }).dp
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val navLabel = stringResource(R.string.shell_nav_label)
        val collapse = collapseStyle
        val folded = labelsFolded
        val scope = rememberCoroutineScope()
        BoxWithConstraints(Modifier.fillMaxWidth().semantics { contentDescription = navLabel }) {
            val hostPx = constraints.maxWidth.toFloat()
            val tabs = visibleIds
            val count = tabs.size
            val lit = tabs.indexOf(selectedId)
            val barDp = NavMetrics.barWidthDp(maxWidth.value, count).dp
            val tabDp = NavMetrics.tabWidthDp(maxWidth.value, count).dp
            val tabPx = with(density) { tabDp.toPx() }
            // 0 = the full bar, 1 = shrunk to icons / collapsed to one pill. Shrink: the fast effects
            // spec (a fade and a sink). Collapse: the expressive default spatial spring, overshoot and
            // all (it runs a little past 1 and settles back). Animations off / power saver: a snap.
            val progress = fold
            // The container's colour on the effects spec (no overshoot on a colour).
            val tint = animateFloatAsState(
                if (folded && collapse) 1f else 0f,
                if (snapNext) androidx.compose.animation.core.snap() else motion.defaultEffectsSpec(),
                label = "barTint",
            )
            // The fold state the bar has actually reached (null while it is on its way). Set by the
            // effect below once snapTo / animateTo returns: `!progress.isRunning` alone was true in the
            // first composition after setCompact(true), before animateTo had started (an empty-bar
            // blink at the start of every collapse, review fix).
            var settledFold by remember { mutableStateOf<Boolean?>(folded) }
            val shrinkDropPx = with(density) { COMPACT_DROP.dp.roundToPx() }
            LaunchedEffect(folded, collapse) {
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
                settled = if (!folded) Settled.FULL else Settled(if (collapse) 0 else shrinkDropPx, collapse)
                // Settled (never per frame). The lists keep the FULL bar's room in every mode (drop 0):
                // the hider brings the full bar back 300 ms after every scroll stop, and a list parked
                // at its end does not scroll to follow a growing bottom padding (review fix).
                FloatingBarHider.of(host).settle(folded, 0)
            }
            // The selection goes to the lit tab: a tap, Back, the app's own switch. Never under a
            // finger (a glide moves it itself), and at once the first time or when the tabs change.
            val seenTabs = remember { intArrayOf(-1) }
            LaunchedEffect(lit, count, landings) {
                val known = seenTabs[0] == count
                seenTabs[0] = count
                if (gliding || lit < 0 || place.value == lit.toFloat()) return@LaunchedEffect
                if (known && animates()) place.animateTo(lit.toFloat(), motion.defaultSpatialSpec()) else place.snapTo(lit.toFloat())
            }
            // One size for every name: the longest one fits its tab, down to NAME_MIN.
            val names = tabs.map { id -> stringResource(items.first { it.id == id }.label) }
            val nameDensity = Density(density.density, density.fontScale.coerceAtMost(NAME_FONT_SCALE))
            val measurer = rememberTextMeasurer()
            val baseStyle = MaterialTheme.typography.labelMedium
            val nameStyle = remember(names, baseStyle, tabDp, nameDensity) {
                val room = with(nameDensity) { NavMetrics.nameRoomDp(tabDp.value, NAME_FOOT).dp.toPx() }
                val bold = baseStyle.copy(fontWeight = FontWeight.Bold)
                val widest = names.maxOfOrNull {
                    measurer.measure(it, bold, softWrap = false, maxLines = 1, density = nameDensity).size.width
                } ?: 0
                if (widest <= room || room <= 0f) baseStyle
                else baseStyle.copy(fontSize = baseStyle.fontSize * (room / widest).coerceAtLeast(NAME_MIN))
            }
            // Collapsed and settled: only the pill shows and takes touches. The tabs stay composed
            // (an expand rebuilds nothing in one frame) but hidden: layer alpha 0, an empty clip
            // outline (no touch reaches them, so content beside the pill takes its touches) and no
            // semantics (TalkBack reads only the pill).
            val collapsedNow = collapse && folded && settledFold == true && !progress.isRunning
            val pillShown = collapse && (folded || progress.isRunning)
            // The bar's box, one for the draw and one for the clip layer (no array per frame).
            val drawBox = remember { FloatArray(MORPH_FIELDS) }
            val layerBox = remember { FloatArray(MORPH_FIELDS) }
            val shadowPaint = remember { android.graphics.Paint() }
            val shadowRect = remember { android.graphics.RectF() }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(NavMetrics.BAR_DP.dp + gap)
                    .drawWithCache {
                        // Built again only when the page deep (a state read here: a palette fade
                        // redraws, never recomposes), the accent or the size changes.
                        val fill = Color(ShellPalette.floatFill(deep, night))
                        val pillTone = indicator.compositeOver(fill)
                        val frostFill = fill.copy(alpha = ShellPalette.FROST_FILL)
                        val frostPillTone = indicator.compositeOver(frostFill)
                        val base = deep
                        // Read here: the frost coming or going draws the bar again.
                        val mayFrost = frostOn && frostRedraw >= 0
                        val outline = Color(ShellPalette.floatOutline(night))
                        val hair = 1.dp.toPx()
                        val line = Stroke(hair)
                        val barW = barDp.toPx()
                        val reach = SHADOW_REACH.dp.toPx()
                        // Two masks at most, the full pill's and one through the whole fold (never one per frame).
                        val shadowFull = NavMetrics.RADIUS_DP.dp.toPx()
                        val shadowFold = ((if (collapse) NavMetrics.PILL_DP else NavMetrics.COMPACT_DP) / 2f).dp.toPx()
                        val shadow = if (night) SHADOW else SHADOW_LIGHT
                        onDrawBehind {
                            morphBox(size.width, barW, progress.value, collapse, rtl, drawBox)
                            val left = drawBox[0]
                            val top = drawBox[1]
                            val w = drawBox[2] - left
                            val h = drawBox[3] - top
                            val r = drawBox[4]
                            drawIntoCanvas { c ->
                                val canvas = c.nativeCanvas
                                val save = canvas.save()
                                canvas.translate(left, top)
                                drawLumoraHalo(canvas, w, h, if (progress.value <= 0f) shadowFull else shadowFold, reach, OPAQUE, shadow, shadowPaint, shadowRect)
                                canvas.restoreToCount(save)
                            }
                            // The blurred page first (it covers the shadow's own middle), then the surface.
                            var frosted = false
                            if (mayFrost) drawIntoCanvas { c -> frosted = drawFrost(c.nativeCanvas, left, top, w, h, r, base, night) }
                            isFrosted = frosted
                            val c = androidx.compose.ui.graphics.lerp(
                                if (frosted) frostFill else fill, if (frosted) frostPillTone else pillTone, tint.value.coerceIn(0f, 1f),
                            )
                            drawRoundRect(c, Offset(left, top), Size(w, h), CornerRadius(r, r))
                            val half = hair / 2f
                            drawRoundRect(outline, Offset(left + half, top + half), Size(w - hair, h - hair), CornerRadius(r - half, r - half), style = line)
                        }
                    },
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // The tabs live INSIDE the morphing container (round 2 critics: mid-collapse
                            // the labels ran past its shrinking end): this layer clips them to the same
                            // rounded rect every frame of the spring (an outline: no path per frame), and
                            // touches outside it miss them. Not collapsing: no clip.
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
                                morphBox(size.width, barDp.toPx(), k, true, rtl, layerBox)
                                clip = true
                                // A new value per frame: the layer only rebuilds its outline when the
                                // shape changes (one small object per frame, only while it morphs).
                                shape = MorphShape(layerBox[0], layerBox[1], layerBox[2], layerBox[3], layerBox[4])
                                alpha = 1f
                            }
                        }
                        .drawBehind {
                            // The selection, wherever the finger or the spring has it.
                            if (lit < 0) return@drawBehind
                            val k = progress.value
                            val seen = if (collapse) (1f - k * TAB_FADE_RATE).coerceIn(0f, 1f) else 1f
                            if (seen <= 0f) return@drawBehind
                            val pad = NavMetrics.PAD_DP.dp.toPx()
                            val barW = barDp.toPx()
                            val first = (size.width - barW) / 2f + pad
                            val last = first + barW - 2f * pad
                            val at = place.value + pull.value
                            val x = first + (if (rtl) count - 1 - at else at) * tabPx
                            // Pulled past an end (or a spring past the last tab): it is squeezed there.
                            val l = x.coerceAtLeast(first)
                            val e = (x + tabPx).coerceAtMost(last)
                            if (e <= l) return@drawBehind
                            val sunk = if (collapse) 0f else k.coerceIn(0f, 1f)
                            val t = sunk * COMPACT_DROP.dp.toPx() + pad
                            val h = NavMetrics.BAR_DP.dp.toPx() - pad - t
                            // Concentric with the bar's own corners.
                            val r = (lerp(NavMetrics.RADIUS_DP, NavMetrics.COMPACT_DP / 2f, sunk).dp.toPx() - pad).coerceAtMost(minOf(e - l, h) / 2f)
                            drawRoundRect(indicator, Offset(l, t), Size(e - l, h), CornerRadius(r, r), alpha = seen)
                            val hair = 1.dp.toPx()
                            drawRoundRect(
                                accent, Offset(l + hair / 2f, t + hair / 2f), Size(e - l - hair, h - hair),
                                CornerRadius(r - hair / 2f, r - hair / 2f), style = Stroke(hair), alpha = SELECTION_LINE * seen,
                            )
                        },
                ) {
                    Row(
                        Modifier
                            .align(Alignment.TopCenter)
                            .width(barDp)
                            .height(NavMetrics.BAR_DP.dp)
                            // The whole bar takes the finger, also between its tabs.
                            .draggable(
                                rememberDraggableState { dx -> if (tabPx > 0f) glideBy((if (rtl) -dx else dx) / tabPx, scope) },
                                Orientation.Horizontal,
                                enabled = !folded && count > 1,
                                onDragStarted = { beginGlide(tabs) },
                                onDragStopped = { v -> endGlide(if (tabPx > 0f) (if (rtl) -v else v) / tabPx else 0f, scope) },
                            )
                            // Collapsed and settled: the hidden tabs are out of TalkBack (the pill speaks).
                            .then(if (collapsedNow) Modifier.clearAndSetSemantics { } else Modifier.selectableGroup())
                            .padding(horizontal = NavMetrics.PAD_DP.dp),
                    ) {
                        tabs.forEachIndexed { i, id ->
                            key(id) {
                                Tab(
                                    items.first { it.id == id }, i, names[i], nameStyle, nameDensity, ink,
                                    any = lit >= 0, collapse = collapse, tabPx = if (rtl) -tabPx else tabPx,
                                    fold = { progress.value },
                                )
                            }
                        }
                    }
                }
                if (pillShown && lit >= 0) {
                    Pill(
                        items.first { it.id == selectedId }, ink, gap, interactive = folded,
                        progress = { progress.value },
                        // From the pill's icon at rest to where the bar's lit icon sits.
                        iconFrom = {
                            val barX = (hostPx - barDp.toPx()) / 2f + NavMetrics.PAD_DP.dp.toPx() + tabPx * ((if (rtl) count - 1 - lit else lit) + 0.5f)
                            val restX = (PILL_START + PILL_PAD_START + ICON_DP / 2f).dp.toPx()
                            Offset(
                                barX - (if (rtl) hostPx - restX else restX),
                                ((NavMetrics.PILL_DP - NavMetrics.BAR_DP) / 2f - ICON_UP - RISE).dp.toPx(),
                            )
                        },
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
            }
        }
    }

    /**
     * One tab: its icon over its name. How near the selection is ([place]) is read in layers only, so
     * a glide redraws and never recomposes; the name's weight alone changes with a composition, once,
     * as the tab lights up (a tap) or the selection passes half way (a finger).
     */
    @Composable
    private fun RowScope.Tab(
        item: Item,
        index: Int,
        name: String,
        nameStyle: androidx.compose.ui.text.TextStyle,
        nameDensity: Density,
        ink: Color,
        /** A tab of the bar is lit at all. */
        any: Boolean,
        collapse: Boolean,
        /** A tab's width (px), negative right-to-left: the way the selection moves. */
        tabPx: Float,
        fold: () -> Float,
    ) {
        val near: () -> Float = { if (any) GlideRules.nearness(place.value, index) else 0f }
        // How lit the icon and the name are. A tap lights its tab at once and the selection slides over
        // to it (2026-12-22: filling as it arrived read as a slow tap); under a finger they fill with it.
        val fill: () -> Float = { GlideRules.lit(byFinger, near(), any && item.id == selectedId) }
        val under by remember(index, any, item.id) { derivedStateOf { GlideRules.lit(byFinger, near(), any && item.id == selectedId) > 0.5f } }
        val bounce = remember { Animatable(1f) }
        val scope = rememberCoroutineScope()
        val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
        val selected = item.id == selectedId
        var box by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null, androidx.compose.runtime.neverEqualPolicy()) }
        val holdLabel = stringResource(R.string.place_hold)
        // An icon with no solid twin (Material's Search) goes to full strength itself.
        val rest = iconOf(item, false)
        val solid = iconOf(item, true)
        val twin = solid != rest
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                // Collapsing: every tab fades and shrinks away (the current one reappears in the pill).
                .then(
                    if (!collapse) Modifier else Modifier.graphicsLayer {
                        val k = fold()
                        alpha = (1f - k * TAB_FADE_RATE).coerceIn(0f, 1f)
                        val s = 1f - TAB_SCALE_BY * k.coerceIn(0f, 1f)
                        scaleX = s
                        scaleY = s
                    },
                )
                .padding(vertical = NavMetrics.PAD_DP.dp)
                .clip(TAB_SHAPE)
                .onGloballyPositioned { box = it }
                .semantics { this.selected = selected }
                .combinedClickable(role = Role.Tab, onLongClickLabel = holdLabel, onLongClick = { held(item, box) }) {
                    scope.launch {
                        bounce.snapTo(BOUNCE_FROM)
                        bounce.animateTo(1f, spring)
                    }
                    tap(item)
                },
        ) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .graphicsLayer {
                        val t = near()
                        val sunk = if (collapse) 0f else fold().coerceIn(0f, 1f)
                        val s = (1f + GROW * t) * bounce.value
                        scaleX = s
                        scaleY = s
                        // Squeezed into the bar's end with its selection: it stays in the middle of it.
                        translationX = t * pull.value * tabPx / 2f
                        translationY = lerp(-(ICON_UP + RISE * t), COMPACT_DROP / 2f, sunk).dp.toPx()
                        // While the bar is folded at all the pill carries the lit icon on.
                        alpha = if (collapse && selected && fold() > 0f) 0f else 1f
                    },
            ) {
                Icon(
                    painterResource(rest), contentDescription = null, tint = ink,
                    modifier = Modifier.graphicsLayer {
                        val t = fill()
                        alpha = if (twin && t >= 1f) 0f else lerp(ShellPalette.TAB_REST, 1f, t)
                    },
                )
                if (twin) Icon(
                    painterResource(solid), contentDescription = null, tint = ink,
                    modifier = Modifier.graphicsLayer { alpha = fill() },
                )
            }
            CompositionLocalProvider(LocalDensity provides nameDensity) {
                Text(
                    name,
                    style = nameStyle,
                    fontWeight = if (under) FontWeight.Bold else FontWeight.Medium,
                    color = ink,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    // Shrunk to icons the name is gone visually; TalkBack still reads it.
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = NAME_DOWN.dp)
                        .padding(horizontal = NAME_SIDE.dp)
                        .graphicsLayer {
                            val shown = if (collapse) 1f else (1f - fold()).coerceIn(0f, 1f)
                            alpha = lerp(ShellPalette.TAB_REST, 1f, fill()) * shown
                        },
                )
            }
        }
    }

    /**
     * The bar's box at fold [k] in a host [w] wide with a [barW] bar (px), into [out]: left, top,
     * right, bottom, corner radius. Shrunk to icons its top sinks and its foot stays; "Collapse to
     * one" takes it to the pill at the start edge. Read by the draw and the tabs' clip layer.
     */
    private fun Density.morphBox(w: Float, barW: Float, k: Float, collapse: Boolean, rtl: Boolean, out: FloatArray) {
        val barH = NavMetrics.BAR_DP.dp.toPx()
        val from = (w - barW) / 2f
        val radius = NavMetrics.RADIUS_DP.dp.toPx()
        if (!collapse) {
            val sunk = k.coerceIn(0f, 1f)
            out[0] = from
            out[1] = sunk * COMPACT_DROP.dp.toPx()
            out[2] = from + barW
            out[3] = barH
            out[4] = lerp(radius, NavMetrics.COMPACT_DP.dp.toPx() / 2f, sunk)
            return
        }
        val pillH = NavMetrics.PILL_DP.dp.toPx()
        val pillW = if (pillWidthPx > 0) pillWidthPx.toFloat() else PILL_MIN_W.dp.toPx()
        val bw = lerp(barW, pillW, k).coerceAtLeast(pillH * 0.5f)
        val bh = lerp(barH, pillH, k).coerceAtLeast(1f)
        val start = PILL_START.dp.toPx()
        val left = if (rtl) lerp(from + barW, w - start, k) - bw else lerp(from, start, k)
        out[0] = left
        out[1] = barH - bh
        out[2] = left + bw
        out[3] = barH
        out[4] = lerp(radius, pillH / 2f, k).coerceIn(0f, minOf(bw, bh) / 2f)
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
        /** From the bar's foot (and this pill's) to the screen's edge. */
        gap: androidx.compose.ui.unit.Dp,
        interactive: Boolean,
        progress: () -> Float,
        /** How far the bar's lit icon sits from this pill's own, at rest (px). */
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
                    .padding(start = PILL_START.dp, bottom = gap)
                    .height(NavMetrics.PILL_DP.dp)
                    .widthIn(min = PILL_MIN_W.dp)
                    .onSizeChanged { if (it.width != pillWidthPx) pillWidthPx = it.width }
                    .graphicsLayer {
                        // No alpha here: the icon is on from the first frame (the label has its own).
                        val k = progress()
                        val back = (1f - k).coerceIn(0f, 1f)
                        // From the bar's lit icon, exactly (k = 0), to the pill's start (k = 1).
                        val from = iconFrom()
                        translationX = from.x * back
                        translationY = from.y * back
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
            painterResource(iconOf(item, on)),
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
                var box by remember(item.id) { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null, androidx.compose.runtime.neverEqualPolicy()) }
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
                    // The rail's item knows only a tap: the hold is watched before it, and the tap it would end in is taken away.
                    modifier = Modifier.onGloballyPositioned { box = it }.pointerInput(item.id) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            var gone = false
                            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                while (!gone) gone = awaitPointerEvent(PointerEventPass.Initial).changes.none { it.pressed }
                            }
                            if (gone) return@awaitEachGesture
                            held(item, box)
                            do {
                                val e = awaitPointerEvent(PointerEventPass.Initial)
                                e.changes.forEach { it.consume() }
                            } while (e.changes.any { it.pressed })
                        }
                    },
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

    private fun held(item: Item, at: androidx.compose.ui.layout.LayoutCoordinates?) {
        val b = at?.takeIf { it.isAttached }?.boundsInWindow() ?: return
        val hold = onHold ?: return
        BarHaptics.opened(compose)
        hold(item.id, android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()))
    }

    private fun tap(item: Item) {
        finishGlide()
        if (item.id == selectedId) {
            BarHaptics.over(compose)
            onReselect?.invoke(item.id)
        } else {
            BarHaptics.opened(compose)
            setSelected(item.id)
            // The lit tab is on screen first, the page's own work comes right after that frame (a page
            // opened for the first time held the bar's answer back until it was built).
            compose.postOnAnimation {
                compose.post { if (selectedId == item.id && compose.isAttachedToWindow) onSelect?.invoke(item.id) }
            }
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
        if (key == LumoraPrefs.KEY_TAB_ICONS) materialIcons = LumoraPrefs.materialTabIcons(ctx)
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
            updateFrost()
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
        LumoraPrefs.materialTabIcons(ctx).let { if (it != materialIcons) materialIcons = it }
        if (lumen == null) {
            val act = activityOf(ctx)
            if (act != null && !act.isFinishing && !act.isDestroyed) {
                lumen = LumenHost.of(act).also { it.addListener(lumenListener) }
            }
        }
        paintFill(lumen?.frame())
        updateFrost()
    }

    private fun detachLumen() {
        shellRoot?.keepsPage = false
        if (frostOn) frostOn = false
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
        // The rail never folds, whatever the setting says.
        FloatingBarHider.of(host).fold = FloatingBarHider.Fold({ if (rail) 0f else fold.value }, { collapseStyle })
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
        updateFrost()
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

    /** The gesture bar's height: the bar floats a little above it ([NavMetrics.gapDp]). */
    fun setBottomInset(px: Int) {
        val v = px.coerceAtLeast(0)
        if (v != insetPx) insetPx = v
    }

    /** Shows / hides one tab (Movies / Series / Live follow the playlist's kinds). */
    fun setTabVisible(id: Int, visible: Boolean) {
        if (items.none { it.id == id }) return
        val now = if (visible) hidden - id else hidden + id
        if (now == hidden) return
        // Its tabs are about to change under a finger: what it reached is the page.
        finishGlide()
        hidden = now
    }

    /** Lights [id]; ids not in the bar (settings pages) light nothing. The selection moves there. */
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
        /** From this width (dp) the shell has the rail instead of the bottom bar ([DeskMetrics.RAIL_DP]). */
        const val RAIL_DP = com.fahadali.lumora.ui.lumen.DeskMetrics.RAIL_DP

        /** A tab: its icon's centre above the tab's and its name's under it (dp), as in XGram's bar. */
        const val ICON_UP = 9
        const val NAME_DOWN = 13

        /** Where a name's letters stand, under the tab's middle (dp): the round selection is narrower there. */
        const val NAME_FOOT = 17f

        /** The icon the selection is on: this much larger, and higher (dp). */
        const val GROW = 0.08f
        const val RISE = 1.5f

        /** Names get smaller, to this much, before the longest is cut; the room (dp) at its sides. */
        const val NAME_MIN = 0.8f
        const val NAME_SIDE = 2

        /** A name never grows past this font scale (the bar's height is fixed; TalkBack reads it whole). */
        const val NAME_FONT_SCALE = 1.3f

        /** The selection's outline, in the accent. */
        const val SELECTION_LINE = 0.5f

        /** The bar's shadow: its reach (dp) and strength, dark and light. */
        const val SHADOW_REACH = 14
        const val SHADOW = 0.9f
        const val SHADOW_LIGHT = 0.32f

        /** How far the bar's top sinks when shrunk to icons (dp). */
        const val COMPACT_DROP = NavMetrics.BAR_DP - NavMetrics.COMPACT_DP

        /** A tab's touch and ripple: the selection's own shape. */
        val TAB_SHAPE = RoundedCornerShape((NavMetrics.RADIUS_DP - NavMetrics.PAD_DP).dp)

        /** A glide's settle (the pages move by it: critically damped), and the pull's spring back. */
        val SETTLE = androidx.compose.animation.core.spring<Float>(dampingRatio = 1f, stiffness = 520f, visibilityThreshold = 0.001f)
        val PULL_BACK = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.6f, stiffness = 500f, visibilityThreshold = 0.001f)

        /** The glow oval under the selected icon (dp) and its strength at the middle. */
        const val GLOW_W = 56
        const val GLOW_H = 36
        const val GLOW_ALPHA = 0.10f

        /** The selected tab's tonal pill: the page's glow at this strength over the bar's fill. */
        const val INDICATOR_ALPHA = ShellPalette.TAB_INDICATOR

        /** The collapsed pill (dp): room to the start edge, its least width, padding ([NavMetrics.PILL_DP] tall). */
        const val PILL_START = 16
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

        /** A tab's icon (dp, M3's 24dp). */
        const val ICON_DP = 24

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
