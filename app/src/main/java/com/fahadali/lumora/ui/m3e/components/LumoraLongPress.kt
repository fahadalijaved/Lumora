@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.fahadali.lumora.ui.m3e.findActivity
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.common.TileMoments
import kotlin.math.roundToInt

/*
 * A tile's long-press in Compose (CLAUDE.md "Popups": never anchor a menu to a view that can move):
 * the tile reports its key and its bounds in the window AT THE PRESS ([TileBounds]); the menu
 * ([StillMenu]) is drawn in a page-level box at those captured bounds, never inside the scrolling
 * lazy item, so it stays put when the grid or row scrolls under it; and a trailer moment
 * ([TileLongPress.moment], [TileMoments]) grows out of a still ghost View placed at the same spot,
 * as SearchFragment's long-press does. The ghost goes with the menu, and when the page goes.
 * Discover, Channels and Live use it; Home in wave 2.
 */

/** A tile's layout position, kept (never state) so a long-press can say where the tile is. */
class TileBounds {
    internal var coords: LayoutCoordinates? = null

    /** The tile's bounds in the window while it is placed; null otherwise. */
    fun bounds(): Rect? = coords?.takeIf { it.isAttached }?.boundsInWindow()
}

/** A [TileBounds] for one tile (remembered with the item). */
@Composable
fun rememberTileBounds(): TileBounds = remember { TileBounds() }

/** Keeps [holder] up to date with where this tile is (no recomposition: it is not state). */
fun Modifier.tileBounds(holder: TileBounds): Modifier = this.onPlaced { holder.coords = it }

/**
 * The page's long-press: which tile's menu is open ([key]) and where that tile was when it was
 * pressed ([bounds], window px). One per page ([rememberTileLongPress]). Main thread.
 */
@Stable
class TileLongPress internal constructor(private val view: View) {

    /** The open menu's tile; null: none. */
    var key: String? by mutableStateOf(null)
        private set

    /** Where that tile was at the press (window px); null: not known (the menu sits at the page's middle). */
    var bounds: Rect? by mutableStateOf(null)
        private set

    /**
     * The lit hole in the dim (window px) when it is not the menu's anchor [bounds]: a Live TV row
     * anchors its menu under its END but lights the WHOLE row, name and all. Null: [bounds].
     */
    var hole: Rect? by mutableStateOf(null)
        private set

    /** The lit hole's corners in the dim: the pressed tile's own (12dp by default; a 20dp plate passes 20dp). */
    var holeCorner: Dp by mutableStateOf(LumoraMenuScrimDefaults.HoleCorner)
        private set

    private var ghost: View? = null

    /**
     * Opens the menu of the tile [key], at [bounds] as they are now (read them at the press).
     * [holeCorner]: the corners of the tile's lit hole in the dim (its own shape's, so no lit
     * corners show outside a rounder plate). [hole]: the lit part of the dim when it is more
     * than the anchor (the whole row of a menu anchored at its end); null: [bounds].
     */
    fun open(key: String, bounds: Rect?, holeCorner: Dp = LumoraMenuScrimDefaults.HoleCorner, hole: Rect? = null) {
        removeGhost()
        this.bounds = bounds
        this.hole = hole
        this.holeCorner = holeCorner
        this.key = key
    }

    /** Whether the menu of [key] is open. */
    fun isOpen(key: String): Boolean = this.key == key

    /** Closes the menu; the ghost (and a moment growing out of it) goes with it. */
    fun dismiss() {
        key = null
        bounds = null
        hole = null
        removeGhost()
    }

    /**
     * A trailer moment for the open menu's title ([url] of [playlistId], the title's OWN playlist),
     * where the policy allows it (TileMoments: Wi-Fi, no power saver, animations on, the setting):
     * out of a still ghost View at the captured bounds, for as long as this menu stays open.
     */
    fun moment(playlistId: Long, url: String?) {
        val k = key ?: return
        val anchor = placeGhost(bounds) ?: return
        TileMoments.onLongPress(anchor, playlistId, url, still = { key == k })
    }

    /** A still View at the pressed tile's spot in android.R.id.content: what a moment grows out of. */
    private fun placeGhost(b: Rect?): View? {
        removeGhost()
        if (b == null || !view.isAttachedToWindow) return null
        val content = view.rootView.findViewById<FrameLayout>(android.R.id.content) ?: return null
        val at = IntArray(2).also { content.getLocationInWindow(it) }
        val v = View(content.context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        content.addView(
            v,
            FrameLayout.LayoutParams(b.width.roundToInt().coerceAtLeast(1), b.height.roundToInt().coerceAtLeast(1)).apply {
                gravity = Gravity.TOP or Gravity.LEFT
                leftMargin = b.left.roundToInt() - at[0]
                topMargin = b.top.roundToInt() - at[1]
            },
        )
        ghost = v
        return v
    }

    private fun removeGhost() {
        ghost?.let { g -> (g.parent as? ViewGroup)?.removeView(g) }
        ghost = null
    }

    internal fun release() {
        key = null
        removeGhost()
    }
}

/** The page's [TileLongPress]; its ghost goes when the page leaves the composition. */
@Composable
fun rememberTileLongPress(): TileLongPress {
    val view = LocalView.current
    val state = remember(view) { TileLongPress(view) }
    DisposableEffect(state) { onDispose { state.release() } }
    return state
}

/**
 * The open long-press menu, the M3E dropdown (MenuDefaults' expressive group and item shapes, as
 * [LumoraOverlay.menuAt] and the filter menus) at the CAPTURED bounds of its tile. Put it in a box
 * that fills the page (over the list, not inside it): what scrolls under it never moves it. Draws
 * nothing and takes no touch while closed. [content] gets the open tile's key; a pick calls
 * [TileLongPress.dismiss] then runs its action ([StillMenuItem] does both). The pressed tile shows
 * it is the one the menu is for: give it `selected = state.isOpen(itsKey)` (its glow lights).
 */
@Composable
fun StillMenu(state: TileLongPress, modifier: Modifier = Modifier, content: @Composable ColumnScope.(key: String) -> Unit) {
    val density = LocalDensity.current
    var origin by remember { mutableStateOf<Offset?>(null) }
    var pageSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    Box(
        modifier
            .fillMaxSize()
            .onPlaced {
                val o = it.positionInWindow()
                if (o != origin) origin = o
                if (it.size != pageSize) pageSize = it.size
            },
    ) {
        val key = state.key
        val b = state.bounds
        val o = origin ?: Offset.Zero
        val at = if (b != null) {
            IntOffset((b.left - o.x).roundToInt(), (b.top - o.y).roundToInt())
        } else {
            IntOffset(pageSize.width / 2, pageSize.height / 2)
        }
        val w = with(density) { (b?.width ?: 1f).coerceAtLeast(1f).toDp() }
        val h = with(density) { (b?.height ?: 1f).coerceAtLeast(1f).toDp() }
        // The popup opens one frame AFTER the anchor box sits at the tile's captured bounds (as
        // LumoraAnchoredMenu does): opened in the same frame the key and the bounds arrive, the
        // popup was placed from the box's old spot and its enter transition could start from a
        // stale anchor, so the menu never showed (Home's long-press, round 2). A close is at once.
        var shown by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(key) { shown = key }
        // The window dims under the open menu, the pressed tile left lit: the menu reads as a layer
        // over the grid, not a dark card pasted on it (round 3 critics). The WHOLE window, the
        // shell's bar and avatar too, as ItemActions' menus dim it (round 1 critics: this dim stopped
        // at the page, so Live, Home, Discover and Channels dimmed differently from the rest).
        WindowMenuScrim(
            open = key != null,
            lit = key != null && shown == key,
            hole = state.hole ?: b,
            holeCorner = state.holeCorner,
            pageOrigin = o,
        )
        Box(Modifier.offset { at }.size(w, h)) {
            DropdownMenuPopup(
                expanded = key != null && shown == key,
                onDismissRequest = state::dismiss,
                popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(MenuAnchorPosition.Below, DpOffset(0.dp, LumoraMenuDefaults.Gap)),
            ) {
                KeepsTrailer(state::dismiss)
                // The kit's menu look (LumoraAnchoredMenu's): one tone above the cards, lifted by a
                // shadow; on the title's light the field's own tone (LumoraPageMenuDefaults).
                DropdownMenuGroup(
                    shapes = MenuDefaults.groupShape(0, 1),
                    containerColor = LumoraPageMenuDefaults.containerColor(),
                    shadowElevation = LumoraMenuDefaults.Shadow,
                ) {
                    if (key != null) content(key)
                }
            }
        }
    }
}

/**
 * In a long-press menu's popup: a finger on the trailer window beside the menu keeps the trailer and
 * closes only the menu. The popup is a focusable window and takes every touch on the screen, so the
 * tap on the trailer read as one outside the menu and both went.
 */
@Composable
internal fun KeepsTrailer(close: () -> Unit) {
    val root = LocalView.current.rootView
    val shut by androidx.compose.runtime.rememberUpdatedState(close)
    DisposableEffect(root) {
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        fun listen() = root.setOnTouchListener { _, e ->
            val on = e.actionMasked == android.view.MotionEvent.ACTION_DOWN && com.fahadali.lumora.ui.lumen.moments.Moments.keepAt(e.rawX, e.rawY)
            if (on) shut()
            on
        }
        listen()
        onDispose { root.setOnTouchListener(null) }
    }
}

/**
 * A row of a [StillMenu]: closes the menu, then runs [onClick]. [index] of [count]: its M3E item
 * shape; [icon]: its leading glyph (the kit's menu set, LumoraIcons.Menu, by
 * [ItemActions.iconLookup]), none when null. [iconColumn]: the menu has an icon column (some row has
 * a glyph), so a row without one keeps a blank of the glyph's size and the labels stay in line, as
 * [LumoraAnchoredMenu]'s rows do.
 */
@Composable
fun StillMenuItem(
    state: TileLongPress,
    label: String,
    onClick: () -> Unit,
    index: Int = 0,
    count: Int = 1,
    icon: ImageVector? = null,
    iconColumn: Boolean = icon != null,
) {
    DropdownMenuItem(
        text = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingIcon = if (iconColumn || icon != null) {
            { MenuIcon(icon) }
        } else {
            null
        },
        onClick = {
            state.dismiss()
            onClick()
        },
        shape = MenuDefaults.itemShape(index, count).shape,
    )
}

/**
 * [StillMenu] with plain rows: [items] gives the open tile's (label, action) pairs; [iconOf]: a
 * leading glyph for a label. By default the symbol ItemActions draws for that action
 * ([ItemActions.iconLookup]: Lumora's own labels, then the words of a host's own, "Mark as watched"),
 * so a tile's long-press menu has the same glyphs and icon column as every other long-press menu of
 * the app (a text-only menu on one screen next to ItemActions' iconed one was mixed UI, round 1
 * critics; a page's own lookup of filled glyphs, round 4). Pages pass none: there is one lookup.
 *
 * Like every long-press menu of the app ([LumoraAnchoredMenu], ItemActions'), it has no header:
 * the pressed tile stays lit in the dim and its glow lights, which says which item the menu is for
 * (a page's own title line over its menu made one menu look different from the others, round 4).
 */
@Composable
fun StillMenu(
    state: TileLongPress,
    items: (key: String) -> List<Pair<String, () -> Unit>>,
    modifier: Modifier = Modifier,
    iconOf: ((label: String) -> ImageVector?)? = null,
) {
    val context = LocalContext.current
    val icons = iconOf ?: remember(context) { ItemActions.iconLookup(context) }
    StillMenu(state, modifier) { key ->
        val rows = items(key)
        val glyphs = rows.map { icons(it.first) }
        val column = glyphs.any { it != null }
        rows.forEachIndexed { i, (label, run) -> StillMenuItem(state, label, run, i, rows.size, glyphs[i], column) }
    }
}

/**
 * [StillMenu]'s dim at WINDOW level: an overlay on android.R.id.content ([LumoraOverlay], as
 * ItemActions' menu draws its dim), right above the content view's child that holds this page (the
 * page, or MainActivity's whole shell with its bar and profile button), under what a long-press
 * puts over the page after it (the moment's ghost, a trailer window). [open]: a menu is open, the
 * overlay is up; [lit]: the dim shows (in and out on the motion scheme's effects spring); [hole]:
 * the lit part, in WINDOW pixels. The overlay goes once the menu has closed and the dim has faded,
 * and at once with the page; while no menu is open there is none (nothing drawn, no work). Not in
 * an activity (a preview): the dim in the page's own box, [pageOrigin] being its window offset.
 */
@Composable
private fun WindowMenuScrim(open: Boolean, lit: Boolean, hole: Rect?, holeCorner: Dp, pageOrigin: Offset) {
    val view = LocalView.current
    val activity = remember(view) { view.context.findActivity() as? ComponentActivity }
    if (activity == null) {
        LumoraMenuScrim(lit, hole?.translate(-pageOrigin.x, -pageOrigin.y), holeCorner = holeCorner)
        return
    }
    val scrim = remember { WindowScrimState() }
    SideEffect {
        scrim.open = open
        scrim.lit = lit
        scrim.hole = hole
        scrim.corner = holeCorner
        if (open && scrim.close == null) {
            // One overlay per page (a hidden section's menu never takes another page's dim down).
            val tag = "menu_scrim@" + System.identityHashCode(scrim)
            scrim.close = LumoraOverlay.show(activity, tag, above = view) { close ->
                WindowScrim(scrim) {
                    scrim.close = null
                    close()
                }
            }
        }
    }
    DisposableEffect(scrim) {
        onDispose {
            scrim.close?.invoke()
            scrim.close = null
        }
    }
}

/** What [WindowMenuScrim]'s overlay draws: written by the page, read by the overlay's own composition. */
@Stable
private class WindowScrimState {
    var open by mutableStateOf(false)
    var lit by mutableStateOf(false)
    var hole by mutableStateOf<Rect?>(null)
    var corner by mutableStateOf(LumoraMenuScrimDefaults.HoleCorner)

    /** Takes the overlay down; null: none is up. Main thread. */
    var close: (() -> Unit)? = null
}

/**
 * The overlay's dim: [LumoraMenuScrim]'s look over the whole window, its fade read in draw only
 * (no recomposition per frame). Once the menu is closed and the dim is out, [gone] takes it down;
 * a menu opened again meanwhile keeps it.
 */
@Composable
private fun WindowScrim(state: WindowScrimState, gone: () -> Unit) {
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fade = remember { Animatable(0f) }
    LaunchedEffect(state) {
        snapshotFlow { state.lit to state.open }.collectLatest { (lit, open) ->
            fade.animateTo(if (lit) 1f else 0f, effects)
            if (!lit && !open && !state.open) gone()
        }
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val corner = with(LocalDensity.current) { state.corner.toPx() }
    val path = remember { Path() }
    Box(
        Modifier
            .fillMaxSize()
            .onPlaced {
                val o = it.positionInWindow()
                if (o != origin) origin = o
            }
            .drawBehind {
                val h = state.hole
                drawMenuScrim(fade.value, h?.translate(-origin.x, -origin.y), corner, path)
            },
    )
}

/** The dim at [alpha] (0..1 of [MenuScrimAlpha]) with [hole] (this box's pixels) left lit, its corners [corner] px. */
private fun DrawScope.drawMenuScrim(alpha: Float, hole: Rect?, corner: Float, path: Path) {
    if (alpha <= 0f) return
    val scrim = Color.Black.copy(alpha = MenuScrimAlpha * alpha)
    if (hole == null || hole.isEmpty) {
        drawRect(scrim)
    } else {
        path.reset()
        path.addRoundRect(RoundRect(hole, CornerRadius(corner, corner)))
        clipPath(path, ClipOp.Difference) { drawRect(scrim) }
    }
}

/**
 * The dim under a long-press menu (StillMenu's and ItemActions'): the page goes [MenuScrimAlpha]
 * black, except [hole] (the pressed item, in this box's pixels; null: none), which stays lit with a
 * rounded edge, so the menu reads as a layer over the page and says which item it is for. It fills
 * its box and takes no touch (the menu's popup handles a tap outside). Fades with the theme's
 * effects spring; draws nothing while hidden (no work while idle).
 */
@Composable
fun LumoraMenuScrim(
    visible: Boolean,
    hole: Rect?,
    modifier: Modifier = Modifier,
    holeCorner: Dp = LumoraMenuScrimDefaults.HoleCorner,
) {
    val alpha by animateFloatAsState(
        if (visible) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "menuScrim",
    )
    if (alpha <= 0f) return
    val corner = with(LocalDensity.current) { holeCorner.toPx() }
    val path = remember { Path() }
    Box(modifier.fillMaxSize().drawBehind { drawMenuScrim(alpha, hole, corner, path) })
}

/**
 * A page's own menus (its tiles' [StillMenu], its sort / filter menus): the kit's menu surface
 * ([LumoraMenuDefaults]: surfaceContainerHigh with the page's tonal lift), except over a page on the
 * title's light ([LocalLumoraFieldTints]: Live TV, its category lists, the guides), where the menu is
 * the field's colour a tone over the page's cards (their tonal action, over the row its open menu
 * lifts), so it never comes up a khaki-brown card on a maroon page (round 3 critics).
 */
object LumoraPageMenuDefaults {
    @Composable
    fun containerColor(): Color = LocalLumoraFieldTints.current?.action ?: LumoraMenuDefaults.containerColor()
}

/** How dark the page goes under an open long-press menu. */
private const val MenuScrimAlpha = 0.5f

/** [LumoraMenuScrim]'s defaults. */
object LumoraMenuScrimDefaults {
    /** The lit hole's corners (a tile's own: posters and cards are 12 to 16dp). */
    val HoleCorner: Dp = 12.dp
}
