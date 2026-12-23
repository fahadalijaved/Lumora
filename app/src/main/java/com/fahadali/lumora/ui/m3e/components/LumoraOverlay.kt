@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.Alignment
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.m3e.LumoraLightTheme
import com.fahadali.lumora.ui.m3e.LumoraTheme
import java.util.WeakHashMap

/**
 * Compose things a View screen opens with lambdas (a long-press menu, the programme dialog): a
 * full-size, transparent ComposeView in [LumoraTheme] on the activity's `android.R.id.content`, one
 * per tag (in [LumoraLightTheme] inside it: Lumora's amber where no title colour is on show).
 * Its content is meant to be windows of their own (an M3 Dialog, ModalBottomSheet, a
 * DropdownMenuPopup): the overlay itself draws nothing, takes no touches where it has nothing, never
 * takes focus, and is skipped by TalkBack.
 *
 * THE FOLD RULE (see LumoraChoice.kt). The overlay holds the caller's lambdas, like the PopupMenu /
 * AlertDialog it replaces, so it dies with the activity: it is removed when closed and on the
 * activity's ON_DESTROY, and it is NEVER restored after a recreate (a fold). Its saved state lives in
 * a registry of its own that is never restored, so a rememberSaveable inside it is not either.
 * Anything that must survive a fold is a fragment built from arguments (ChoiceDialogFragment,
 * ConfirmDialogFragment, an M3eDialogFragment) or in-page Compose state.
 *
 * Insets: Compose WindowInsets inside the content only; the overlay has no insets listener and
 * does not consume the window's insets.
 */
object LumoraOverlay {

    /**
     * Shows [content] over [activity] under [tag], replacing one already up under that tag. The
     * content calls `close()` when it is done (after its exit animation); the overlay is then
     * removed. Returns that close, for a caller that must take it down itself.
     *
     * [above]: a view of the page the overlay is for. The overlay then goes right above the content
     * view's child that holds it (the page, or the whole shell with its bar), under what was added
     * over the page since (a long-press's ghost, a trailer moment growing out of it). Null: on top.
     */
    fun show(
        activity: ComponentActivity,
        tag: String,
        above: View? = null,
        content: @Composable (close: () -> Unit) -> Unit,
    ): () -> Unit {
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        if (activity.lifecycle.currentState == Lifecycle.State.DESTROYED || root == null) return {}
        dismiss(activity, tag)

        val owner = OverlayOwner(activity)
        val view = ComposeView(activity)
        var closed = false
        lateinit var observer: LifecycleEventObserver
        val takeDown = {
            if (!closed) {
                closed = true
                activity.lifecycle.removeObserver(observer)
                closers.remove(view)
                view.disposeComposition()
                root.removeView(view)
                owner.destroy()
            }
        }
        observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_DESTROY) takeDown() }
        // Posted: close() is often called from inside the composition (an onDispose), which must
        // not dispose that composition under itself.
        val close: () -> Unit = { if (!closed) main.post(takeDown) }
        closers[view] = takeDown
        view.apply {
            this.tag = tagOf(tag)
            // Not restored after a recreate: no id, no saved state of its own in the activity's.
            id = View.NO_ID
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            isFocusable = false
            isFocusableInTouchMode = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            consumeWindowInsets = false
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            // Lumora light: the title's scheme when the activity shows one, else Lumora's own amber
            // (as the list pages), never the hue-free graphite: menus, choices and the kit's windows
            // read as Lumora, not as a neutral grey card (round 2 critics).
            setContent { LumoraTheme { LumoraLightTheme { content(close) } } }
        }
        root.addView(view, indexAbove(root, above), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        activity.lifecycle.addObserver(observer)
        return close
    }

    /** Where in [root] an overlay for [page] goes: right above [root]'s child holding it; -1 (the end) otherwise. */
    private fun indexAbove(root: ViewGroup, page: View?): Int {
        var child: View = page ?: return -1
        var parent = child.parent
        while (parent is View && parent !== root) {
            child = parent
            parent = parent.parent
        }
        return if (parent === root) root.indexOfChild(child) + 1 else -1
    }

    /**
     * Takes down the overlay under [tag], if one is up (no exit animation). It stops counting as up
     * at once ([isShowing], a new [show] under the tag); the view goes on the next main-thread turn,
     * so this is safe from inside the overlay itself (a menu item, a dialog button).
     */
    fun dismiss(activity: ComponentActivity, tag: String) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val view = root.findViewWithTag<View>(tagOf(tag)) ?: return
        view.tag = null
        val takeDown = closers[view]
        if (takeDown != null) main.post(takeDown) else root.removeView(view)
    }

    /** Whether an overlay is up under [tag]. */
    fun isShowing(activity: ComponentActivity, tag: String): Boolean =
        activity.findViewById<ViewGroup>(android.R.id.content)?.findViewWithTag<View>(tagOf(tag)) != null

    /**
     * The long-press menu ([LumoraLitMenu], the same component as ItemActions') at a STILL spot:
     * [boundsInWindow] is the pressed item's box in window pixels, read once at the press. The
     * menu is never attached to a view that can move (a carousel, a scrolling row): it stays where
     * the item was, as ItemActions' ghost anchor did. As every long-press menu, the page dims under
     * it and the pressed item stays lit (a hole with [holeCorner] corners, the tile's own), so the
     * menu reads as a layer over the page, not a dark card pasted on it (kit_menu, round 2 critics).
     * A pick closes the menu, then runs its action. [iconOf]: each label's symbol (by default the
     * one Lumora's menus use for that action, none for labels of the caller's own).
     *
     * [boundsNow]: the item's box in window pixels NOW (null: it is gone), read while the page draws
     * (never while it is idle). Once it differs from [boundsInWindow] (the page moved under the
     * menu), the lit hole closes and the page dims evenly. Null: the hole stays while the menu is up.
     */
    fun menuAt(
        activity: ComponentActivity,
        boundsInWindow: Rect,
        items: List<Pair<CharSequence, () -> Unit>>,
        iconOf: ((CharSequence) -> ImageVector?)? = null,
        holeCorner: Dp = LumoraMenuScrimDefaults.HoleCorner,
        boundsNow: (() -> Rect?)? = null,
    ) {
        if (items.isEmpty()) return
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        // The overlay fills the content view: window pixels -> its own.
        val at = IntArray(2).also { root.getLocationInWindow(it) }
        val anchor = Rect(boundsInWindow).apply { offset(-at[0], -at[1]) }
        val menuAnchor = visiblePart(activity, anchor)
        val lookup = iconOf ?: ItemActions.iconLookup(activity).let { byLabel -> { label: CharSequence -> byLabel(label.toString()) } }
        val entries = items.map { (label, run) -> LumoraMenuEntry(label, lookup(label), run) }
        val start = Rect(boundsInWindow)
        val watch: ((() -> Unit) -> () -> Unit)? = boundsNow?.let { now ->
            { onMoved: () -> Unit -> watchSpot(root, start, now, onMoved) }
        }
        show(activity, MENU_TAG) { close ->
            LumoraLitMenu(anchor, listOf(entries), close, menuAnchor = menuAnchor, holeCorner = holeCorner, watch = watch)
        }
    }

    /**
     * The part of [spot] (overlay pixels: the content view's) that is on screen, clear of the status
     * and navigation bars: a long-press menu's anchor. A poster half scrolled under the top edge
     * gave the dropdown an anchor whose box ran off the screen, so it could not sit below the
     * poster and was pushed up over it (menus_menu_extras, round 3). Measured once at the press.
     * The whole [spot] when nothing of it is visible.
     */
    fun visiblePart(activity: android.app.Activity, spot: Rect): Rect {
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return spot
        val bars = androidx.core.view.ViewCompat.getRootWindowInsets(root)
            ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val r = IntArray(2).also { root.getLocationOnScreen(it) }
        // Insets are the screen's; the overlay starts at the content view.
        val top = ((bars?.top ?: 0) - r[1]).coerceAtLeast(0)
        val bottom = root.height - (bars?.bottom ?: 0).coerceAtLeast(0)
        val seen = Rect(spot)
        return if (bottom > top && seen.intersect(0, top, root.width, bottom)) seen else spot
    }

    /**
     * Calls [onMoved] once the pressed item leaves [spot]: [now] is its box at this moment (in
     * [spot]'s pixels; null: gone), read from [observed]'s window's scroll, pre-draw and layout
     * callbacks. They only run while something draws, so an idle page does no work. Returns the
     * unregister. Main thread.
     */
    fun watchSpot(observed: View, spot: Rect, now: () -> Rect?, onMoved: () -> Unit): () -> Unit {
        val vto = observed.viewTreeObserver
        var done = false
        val check = {
            if (!done && now() != spot) {
                done = true
                onMoved()
            }
        }
        val scroll = android.view.ViewTreeObserver.OnScrollChangedListener { check() }
        val pre = android.view.ViewTreeObserver.OnPreDrawListener {
            check()
            true
        }
        val layout = android.view.ViewTreeObserver.OnGlobalLayoutListener { check() }
        vto.addOnScrollChangedListener(scroll)
        vto.addOnPreDrawListener(pre)
        vto.addOnGlobalLayoutListener(layout)
        return {
            val o = if (vto.isAlive) vto else observed.viewTreeObserver
            if (o.isAlive) {
                o.removeOnScrollChangedListener(scroll)
                o.removeOnPreDrawListener(pre)
                o.removeOnGlobalLayoutListener(layout)
            }
        }
    }

    /** The tag of [menuAt]'s overlay (one menu at a time). */
    const val MENU_TAG = "lumora_menu"

    private val main = Handler(Looper.getMainLooper())

    /** Each overlay's take-down, by its view (weak: a view that is gone takes its entry with it). */
    private val closers = WeakHashMap<View, () -> Unit>()

    private fun tagOf(tag: String) = "lumora_overlay:$tag"
}

/** One row of a [LumoraAnchoredMenu]: its label, its Material Symbol (null: none of its own), what it does. */
@Immutable
class LumoraMenuEntry(val label: CharSequence, val icon: ImageVector?, val run: () -> Unit)

/** The kit's menu look, shared by every long-press menu ([LumoraAnchoredMenu], StillMenu). */
object LumoraMenuDefaults {
    /** Between the pressed item and its menu: it never covers the item's edge or a line next to it. */
    val Gap: Dp = 4.dp

    /** The menu's lift over the page (M3 menu level). */
    val Shadow: Dp = 3.dp

    /**
     * The PAGE's scheme (a popup inherits its caller's LumoraTheme): its surfaceContainerHigh with
     * the page's primary laid over it as M3's tonal lift ([TINT]), so a menu over a navy title reads
     * navy, never a neutral grey card pasted on the page (home_cover_menu, W3-POLISH-A).
     */
    @Composable
    @ReadOnlyComposable
    fun containerColor(): Color {
        val cs = MaterialTheme.colorScheme
        return cs.primary.copy(alpha = TINT).compositeOver(cs.surfaceContainerHigh)
    }

    /** How much of the page's primary tints a menu's container. */
    const val TINT = 0.14f

    /** A menu row's glyph: 24dp, the kit's line set (LumoraIcons.Menu). */
    val IconSize: Dp = 24.dp
}

/**
 * THE long-press menu's dropdown (inside [LumoraLitMenu], ItemActions' and [LumoraOverlay.menuAt]'s): an M3E dropdown at a
 * still [anchor] box (overlay pixels), [LumoraMenuDefaults.Gap] under it, MenuDefaults' expressive
 * group and item shapes, a gap between [groups], each action's symbol (a blank of the same size
 * keeps the labels in line when only some have one; none at all when no row has one). A pick
 * closes it, then runs the action; going away (a pick, a tap outside, Back) calls [close].
 *
 * One structure for every long-press menu of the app (this, [StillMenu], ItemActions'): the
 * symbols of [ItemActions.iconLookup] (the kit's line set, LumoraIcons.Menu) and no header row: the
 * pressed item stays lit in the dim ([LumoraLitMenu], StillMenu's dim), which says what it is for.
 */
@Composable
fun LumoraAnchoredMenu(anchor: Rect, groups: List<List<LumoraMenuEntry>>, close: () -> Unit) {
    val density = LocalDensity.current
    var expanded by remember { mutableStateOf(false) }
    // In on the first frame (so the popup animates in), out on a pick or a dismiss.
    DisposableEffect(Unit) {
        expanded = true
        onDispose { }
    }
    val icons = groups.any { g -> g.any { it.icon != null } }
    val width = with(density) { anchor.width().coerceAtLeast(1).toDp() }
    val height = with(density) { anchor.height().coerceAtLeast(1).toDp() }
    // The overlay's root hands its content EXACT constraints (the whole content view): a bare
    // .size() was coerced up to them, so the popup's anchor was the whole screen shifted by the
    // item's offset and the menu landed at the window's bottom, far from the pressed poster
    // (menus_menu_extras, round 4). wrapContentSize drops the minimum first, so the anchor is
    // exactly the item's box.
    Box(
        Modifier
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .offset { IntOffset(anchor.left, anchor.top) }
            .requiredSize(width, height),
    ) {
        DropdownMenuPopup(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(
                MenuAnchorPosition.Below,
                DpOffset(0.dp, LumoraMenuDefaults.Gap),
            ),
        ) {
            // Composed while the popup shows (also during its exit): gone = the overlay goes.
            DisposableEffect(Unit) { onDispose { close() } }
            KeepsTrailer { expanded = false }
            groups.forEachIndexed { g, group ->
                if (g > 0) Spacer(Modifier.height(MenuDefaults.GroupSpacing))
                DropdownMenuGroup(
                    shapes = MenuDefaults.groupShape(g, groups.size),
                    containerColor = LumoraMenuDefaults.containerColor(),
                    shadowElevation = LumoraMenuDefaults.Shadow,
                ) {
                    group.forEachIndexed { i, e ->
                        DropdownMenuItem(
                            onClick = {
                                if (!expanded) return@DropdownMenuItem
                                expanded = false
                                e.run()
                            },
                            text = {
                                Text(
                                    e.label as? AnnotatedString ?: AnnotatedString(e.label.toString()),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            shape = MenuDefaults.itemShape(i, group.size).shape,
                            leadingIcon = if (icons) {
                                { MenuIcon(e.icon) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * THE long-press menu with its light (ItemActions' menus and [LumoraOverlay.menuAt]): the page dims
 * under it ([LumoraMenuScrim]) and the pressed item, [anchor] (overlay pixels: the scrim's own, the
 * overlay is the content view's size), stays lit, so the menu reads as a layer over the page and says
 * which item it is for, never a dark card pasted on the page (round 3 critics). The menu itself is
 * [LumoraAnchoredMenu] at [menuAnchor] (the item's visible part: [LumoraOverlay.visiblePart]), below
 * the item, or above it when there's no room, so it never covers it.
 *
 * The menu stays where the item was pressed (it never follows a moving view), so once the item
 * leaves that spot (the page scrolls under the menu, a carousel advances, a refresh) the lit hole
 * would cut whatever slid into it in two, half dim and half bright (menus_menu_scrolled, round 2).
 * [watch] (registers an "it moved" callback, returns its unregister; null: nothing can tell) closes
 * the hole then: the page dims evenly, cross-faded on the same effects spring.
 */
@Composable
fun LumoraLitMenu(
    anchor: Rect,
    groups: List<List<LumoraMenuEntry>>,
    close: () -> Unit,
    menuAnchor: Rect = anchor,
    holeCorner: Dp = LumoraMenuScrimDefaults.HoleCorner,
    watch: ((onMoved: () -> Unit) -> () -> Unit)? = null,
) {
    val hole = remember(anchor) {
        androidx.compose.ui.geometry.Rect(anchor.left.toFloat(), anchor.top.toFloat(), anchor.right.toFloat(), anchor.bottom.toFloat())
    }
    // In on the first frame (the scrim fades in with the menu); it goes with the overlay.
    var lit by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { lit = true }
    var moved by remember { mutableStateOf(false) }
    if (watch != null) {
        DisposableEffect(Unit) {
            val stop = watch { moved = true }
            onDispose { stop() }
        }
    }
    LumoraMenuScrim(visible = lit && !moved, hole = hole, holeCorner = holeCorner)
    LumoraMenuScrim(visible = lit && moved, hole = null)
    LumoraAnchoredMenu(menuAnchor, groups, close)
}

/** An action's symbol (24dp, the kit's menu set), or a blank of the same size: every long-press menu's row glyph. */
@Composable
internal fun MenuIcon(icon: ImageVector?) {
    if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(LumoraMenuDefaults.IconSize)) else Spacer(Modifier.size(LumoraMenuDefaults.IconSize))
}

/**
 * The overlay's lifecycle and saved state: follows the activity's lifecycle up to RESUMED and down
 * to DESTROYED, with a saved-state registry restored from nothing (so nothing in the overlay is ever
 * restored after a recreate) and never saved into the activity's.
 */
private class OverlayOwner(private val activity: LifecycleOwner) : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    private val follow = LifecycleEventObserver { _, event ->
        if (registry.currentState != Lifecycle.State.DESTROYED) registry.handleLifecycleEvent(event)
    }

    init {
        controller.performAttach()
        controller.performRestore(null)
        // Brings it up to the activity's state at once (the observer gets ON_CREATE ... in order).
        activity.lifecycle.addObserver(follow)
    }

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry

    fun destroy() {
        activity.lifecycle.removeObserver(follow)
        if (registry.currentState.isAtLeast(Lifecycle.State.CREATED)) registry.currentState = Lifecycle.State.DESTROYED
    }
}
