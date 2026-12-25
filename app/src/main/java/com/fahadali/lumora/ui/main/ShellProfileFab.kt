@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import androidx.compose.ui.graphics.isSpecified
import com.fahadali.lumora.ui.m3e.components.litFromBehind
import com.fahadali.lumora.ui.m3e.components.haloLayer
import com.fahadali.lumora.ui.m3e.components.HaloLayer
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadIndicatorDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraDownloadProfileRing
import com.fahadali.lumora.ui.m3e.components.MorphShape
import com.fahadali.lumora.ui.m3e.components.ProfileFace
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.profileFaceFill
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * The profile button at the bottom (W4-PROFILE, Settings › Appearance › Profile button = Bottom):
 * an M3E FAB menu at the end side above the bottom bar, like X's "+" FAB. Its
 * face is the profile's avatar in its own colour on the 9-sided cookie; a tap opens the menu
 * (a [ToggleFloatingActionButton] and [FabMenu], the motion scheme's springs) whose items are exactly the top
 * strip's actions for the page (ShellTopBarRules, the user's ChipEditor order) plus the profile
 * entry nearest the button. A long press opens Top bar buttons, as the strip's avatar does.
 *
 * - One ComposeView in LumoraTheme inside activity_main's `shell_profile_fab` (over the bottom
 *   bar's host). No insets listener: the bar's height is [FloatingBarHider.heightState], gesture bar included.
 * - Items are ids ([ShellAction.id], [R.id.action_profile]) handed to [onAction]: MainActivity's
 *   onTopAction, the strip's own click path. No lambdas cross a recreate.
 * - The menu's open state is rememberSaveable (the ComposeView has a fixed id), so a fold reopens it
 *   on the recreated screen; nothing is added outside this host, so nothing is left behind.
 * - It goes with the bar, in every mode and on the bar's own animation ([FabFollow]): smaller and lower over the
 *   shrunk bar, beside the collapsed pill, away with a bar that hides; and it is gone where the bar is (settings
 *   pages) or where the page has no profile (Search). The profile flight lands on [profileBounds].
 */
class ShellProfileFab(
    private val host: FrameLayout,
    /** The bottom bar's host (`floating_tab_bar`): its hider's height is the FAB's floor. */
    bar: android.view.View,
    private val onAction: (Int) -> Unit,
    private val onLongPress: () -> Unit,
) {
    private val context = host.context
    private val hider = FloatingBarHider.of(bar)

    /** What the composable reads. */
    internal val ui = FabUi()

    private val view = ComposeView(context).apply {
        // A fixed id: the menu's rememberSaveable state is kept with the window's (a fold).
        id = R.id.shell_profile_fab_compose
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent { LumoraTheme { FabHost(ui, hider, ::clicked, ::longPressed) } }
    }

    init {
        host.clipChildren = false
        host.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /**
     * Renders [bar] (MainActivity's ShellTopBarModel) for [section]: the FAB is there only with the
     * button at the bottom ([bottom]) on a page that has the profile. [profileLabel]: the profile
     * entry's name (Switch profile / Playlists / Add playlist).
     */
    fun render(bar: ShellTopBar, bottom: Boolean, section: Int, profileLabel: String) {
        val ids = ShellProfilePlacement.fabItems(bar, bottom, section)
        val face = bar.profile
        ui.items = ids.map { id ->
            if (id == R.id.action_profile) FabItem(id, profileLabel, null)
            else bar.actions.first { it.id == id }.let { FabItem(it.id, it.title, it.icon) }
        }
        ui.face = face?.takeIf(::isProfilePicture)
        ui.tint = bar.profileTint
        ui.title = bar.profileTitle
        ui.download = bar.download?.coerceIn(0f, 1f)
        ui.present = ShellProfilePlacement.showsFab(bottom, section)
    }

    /** The bottom bar is on screen (false on settings pages: the FAB goes with it). */
    fun setBarShown(shown: Boolean) {
        ui.barShown = shown
    }

    /** The bar slides away ("Hide" mode only) or comes back: the FAB with it. */
    fun setBarHidden(hidden: Boolean) {
        if (hidden) close()
        ui.away = hidden
    }

    /** Hides the face while the profile flight is in the air (true); shown again it settles in. */
    fun setFaceHidden(hidden: Boolean) {
        ui.faceAlpha = if (hidden) 0f else 1f
    }

    /** The FAB is on screen. */
    val isShown: Boolean get() = ui.present && ui.barShown

    /** The menu's items, top to bottom (ProfileFabScreenTest compares them with the strip's). */
    val itemIds: List<Int> get() = ui.items.map { it.id }

    /** The menu is open (ProfileFabScreenTest). */
    val isOpen: Boolean get() = ui.open

    /**
     * For what shares the bottom with the FAB (W6-DLVISIBLE: the download pill), read in its
     * composition: the FAB is on screen ([isShown] as state), its menu is open.
     */
    val shownNow: Boolean get() = ui.present && ui.barShown
    val menuOpenNow: Boolean get() = ui.menuOpen

    /**
     * The FAB belongs on this page (the setting and the section), whether or not the bar is up now
     * (as state): the download pill's room follows it, never the bar's moments away.
     */
    val presentNow: Boolean get() = ui.present

    /** Opens the menu (tests; a tap does it on the device). */
    fun open() {
        if (isShown) ui.openToken++
    }

    /** Closes the menu (a tab change, a scroll, a page on top). */
    fun close() {
        if (ui.open) ui.closeToken++
    }

    /** The button in window coordinates (the profile flight's landing), null when it isn't there or is away with the bar. */
    fun profileBounds(): Rect? = ui.bounds.takeIf { isShown && !ui.away && !it.isEmpty && view.isAttachedToWindow }?.let(::Rect)

    /** The download ring's room round the face (px): it reaches past the face's bounds. */
    private val ringRoomPx = (LumoraDownloadIndicatorDefaults.RingRoom.value * context.resources.displayMetrics.density).toInt() + 1

    /**
     * How far above the bar's top a notice must sit to clear the FAB (Hud's extra lift), px; 0
     * when there is no FAB. [barTopInWindow]: the bar's top now. With the download ring round the
     * face, the ring's top (it reaches [LumoraDownloadIndicatorDefaults.RingRoom] past the face).
     */
    fun liftOver(barTopInWindow: Int): Int {
        if (!isShown || ui.away || ui.bounds.isEmpty) return 0
        val ring = if (ui.download != null && !ui.open) ringRoomPx else 0
        return (barTopInWindow - (ui.bounds.top - ring)).coerceAtLeast(0)
    }

    private fun clicked(id: Int) {
        onAction(id)
    }

    private fun longPressed() {
        Motion.tick(host)
        onLongPress()
    }
}

/** One item of the FAB menu: the strip's action id, its name and its Material Symbol (null: the profile). */
@Stable
internal class FabItem(val id: Int, val title: String, val icon: ImageVector?)

/** The FAB's state, written from the View side (MainActivity), read by [FabHost]. */
@Stable
internal class FabUi {
    var items by mutableStateOf<List<FabItem>>(emptyList())
    var face by mutableStateOf<Drawable?>(null)
    var tint by mutableStateOf<Pair<Int, Int>?>(null)
    var title by mutableStateOf("")
    var download by mutableStateOf<Float?>(null)
    var present by mutableStateOf(false)
    var barShown by mutableStateOf(true)
    var away by mutableStateOf(false)
    var faceAlpha by mutableFloatStateOf(1f)
    var openToken by mutableIntStateOf(0)
    var closeToken by mutableIntStateOf(0)

    /** Written by the composable: the menu is open now. */
    var open = false

    /** [open] as Compose state (W6-DLVISIBLE: the download pill steps aside while the menu is open). */
    var menuOpen by mutableStateOf(false)

    /** Written by the composable: the button's bounds in the window. */
    val bounds = Rect()
}

/** The FAB's gap from the screen's end edge and from the bar's top. */
private val EndGap = 16.dp
private val BarGap = FabFollow.GAP.dp

/**
 * The face (M3E FAB, 56dp) and the download ring round it: the pill lead's ring (its stroke, wave
 * and depth) with its room on every side (LumoraDownloadIndicatorDefaults.RingRoom), so no trough
 * touches the face (round 1 critics: the default ring in 64dp ran 7dp into it).
 */
private val FaceSize = FabFollow.FACE.dp
private val RingSize = FaceSize + LumoraDownloadIndicatorDefaults.RingRoom * 2

/**
 * How far the FAB reaches in from its end edge, ring included (the face and the ring's room past
 * it): what shares the bottom with it keeps clear of this (the download pill, ShellDownloadPill).
 */
internal val ProfileFabReach: Dp = FaceSize + LumoraDownloadIndicatorDefaults.RingRoom

/**
 * The FAB's centre line above the bar's full top (its face's bottom [BarGap] over the bar, the face
 * [FaceSize] tall; the same bar room FabHost reads): what shares the bottom row with it sits on this
 * line (W6-DLVISIBLE: the download pill beside it, ShellDownloadPill), so the two read as one row
 * instead of two heights (round 2 critics: the pill's centre sat 12dp under the FAB's).
 */
internal val ProfileFabLineMid: Dp = BarGap + FaceSize / 2

@Composable
private fun FabHost(ui: FabUi, hider: FloatingBarHider, onAction: (Int) -> Unit, onLongPress: () -> Unit) {
    val density = LocalDensity.current
    val visible = ui.present && ui.barShown
    var expanded by rememberSaveable { mutableStateOf(false) }
    // The View side's open / close requests (tokens: a repeat is a new request).
    val seenOpen = remember { intArrayOf(ui.openToken) }
    val seenClose = remember { intArrayOf(ui.closeToken) }
    LaunchedEffect(ui.openToken) {
        if (ui.openToken != seenOpen[0]) { seenOpen[0] = ui.openToken; expanded = true }
    }
    LaunchedEffect(ui.closeToken) {
        if (ui.closeToken != seenClose[0]) { seenClose[0] = ui.closeToken; expanded = false }
    }
    // Gone (Search, a settings page, Top chosen): never left open behind.
    LaunchedEffect(visible) { if (!visible) expanded = false }
    val open = expanded && visible
    SideEffect {
        ui.open = open
        if (ui.menuOpen != ui.open) ui.menuOpen = ui.open
    }
    BackHandler(enabled = open) { expanded = false }
    // The menu stands on the full bar: opened over a compact one it brings the bar back, and holds it.
    if (open) DisposableEffect(hider) {
        hider.show()
        hider.hold()
        onDispose { hider.release() }
    }

    val motion = MaterialTheme.motionScheme
    val effects = motion.fastEffectsSpec<Float>()
    // Two values for the whole menu. [shown]: the dark page and the rows, coming and going TOGETHER (M3E's own menu
    // let the rows go one by one after the scrim had gone, see-through over the page: the owner's recording,
    // 2026-12-22). [rows]: the rows coming out of the button, only ever forwards.
    val shown = remember { Animatable(0f) }
    val rows = remember { Animatable(0f) }
    val pop = motion.defaultSpatialSpec<Float>()
    LaunchedEffect(open) {
        if (open) {
            launch { shown.animateTo(1f, effects) }
            rows.animateTo(1f, pop)
        } else {
            shown.animateTo(0f, effects)
            rows.snapTo(0f)
        }
    }
    val menuThere by remember { derivedStateOf { shown.value > 0f || rows.value > 0f } }

    // Away with a bar that hides, in its time and on its curves (FloatingBarHider.hide / show).
    val away = remember { Animatable(if (ui.away) 1f else 0f) }
    LaunchedEffect(ui.away) {
        if (ui.away) away.animateTo(1f, tween(FloatingBarHider.HIDE_MS.toInt(), easing = BarLeaves))
        else away.animateTo(0f, tween(FloatingBarHider.SHOW_MS.toInt(), easing = BarReturns))
    }

    Box(Modifier.fillMaxSize()) {
        if (open || menuThere) {
            // Over the page while the menu is open: a tap anywhere else closes it.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = shown.value }
                    // Dense enough that nothing behind reads between the items (round 1 critics:
                    // a mood chip's label showed through the gap at 45% black).
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA))
                    .then(if (open) Modifier.pointerInput(Unit) { detectTapGestures { expanded = false } } else Modifier),
            )
        }
        val barPx = hider.heightState.intValue
        val barDp = with(density) { barPx.toDp() }
        val spatial = motion.fastSpatialSpec<Float>()
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(top = MenuTop, bottom = barDp + BarGap, end = EndGap)
                // Read while placing: with the bar on every frame, nothing recomposes.
                .offset {
                    val fold = hider.fold
                    val down = FabFollow.down(fold.progress(), fold.collapses()).dp.toPx()
                    val out = away.value * (barPx + (BarGap + RingSize + AwayPast).toPx())
                    IntOffset(0, (down + out).roundToInt())
                },
            enter = scaleIn(spatial) + fadeIn(motion.defaultEffectsSpec()),
            exit = scaleOut(spatial) + fadeOut(motion.defaultEffectsSpec()),
        ) {
            Column(horizontalAlignment = Alignment.End) {
                if (open || menuThere) {
                    FabMenu(
                        ui, open,
                        shown = { shown.value },
                        rows = { rows.value },
                        onPick = { id ->
                            expanded = false
                            onAction(id)
                        },
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                FabButton(
                    ui, expanded,
                    scale = { hider.fold.let { FabFollow.scale(it.progress(), it.collapses()) } },
                    onToggle = { expanded = it },
                    onLongPress = onLongPress,
                )
            }
        }
    }
}

/** The bar's own curves as it slides away and back (FloatingBarHider). */
private val BarLeaves = Easing { Motion.ACCELERATE.getInterpolation(it) }
private val BarReturns = CubicBezierEasing(0f, 0f, 0.2f, 1f)

/** Away: this far past the screen's edge, so nothing of the face or its ring is left on it. */
private val AwayPast = 8.dp

/** The open menu keeps this much of the window's top free (the status bar and a little air). */
private val MenuTop = 48.dp

/**
 * The menu's rows, M3E's FAB menu items in look (56dp pills, primaryContainer, icon and name), one width for all with
 * the icons in one column. Not FloatingActionButtonMenuItem: that one shows a row by growing its width, and rows held
 * to one width were there at once with their words sliding in cut off ("witch profile"). Here a row is whole from
 * its first frame: it grows out of the button's corner, the nearest first, and they all leave as one.
 */
@Composable
private fun FabMenu(ui: FabUi, open: Boolean, shown: () -> Float, rows: () -> Float, onPick: (Int) -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val corner = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TransformOrigin(0f, 1f) else TransformOrigin(1f, 1f)
    val n = ui.items.size
    val layer = remember { HaloLayer() }
    val light = com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow.current.takeIf { it.isSpecified } ?: cs.primary
    Column(
        modifier
            .semantics {
                isTraversalGroup = true
                traversalIndex = -0.9f
            }
            .width(IntrinsicSize.Max)
            // Behind the rows, all of it before any of them; outside the scroll, which cut it off in a line above and below.
            .haloLayer(layer, shown = { shown() * rows().coerceIn(0f, 1f) })
            .verticalScroll(rememberScrollState(), enabled = open),
        verticalArrangement = Arrangement.spacedBy(ItemGap),
    ) {
        ui.items.forEachIndexed { i, item ->
            Surface(
                // A row on its way out takes no more taps.
                onClick = { if (open) onPick(item.id) },
                shape = CircleShape,
                color = Color.Transparent,
                contentColor = cs.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .litFromBehind(layer, item.id, light, ItemHeight / 2, ITEM_LIGHT)
                    .graphicsLayer {
                        val t = FabFollow.row(rows(), n - 1 - i, n)
                        alpha = (t * 2f).coerceIn(0f, 1f) * shown()
                        val k = 1f - (1f - t) * ROW_GROW
                        scaleX = k
                        scaleY = k
                        translationY = (1f - t) * ROW_RISE.toPx()
                        transformOrigin = corner
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .background(com.fahadali.lumora.ui.m3e.settings.settingsCardOf(cs), CircleShape)
                    .semantics { role = Role.Button },
            ) {
                Row(
                    Modifier.heightIn(min = ItemHeight).padding(start = 8.dp, end = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val v = item.icon
                    // Each action in an M3E shape of its own, lit (flat pills read as old: the owner, 2026-12-25).
                    if (v != null) Box(
                        Modifier.size(40.dp).clip(ITEM_SHAPES[i % ITEM_SHAPES.size].toShape()).background(cs.primary),
                        contentAlignment = Alignment.Center,
                    ) { Icon(v, contentDescription = null, tint = cs.onPrimary, modifier = Modifier.size(22.dp)) }
                    else Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { MiniFace(ui) }
                    Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // The last row's gap to the button: inside the scroll, so a row on its way in is never cut there.
        Spacer(Modifier.height(ItemGap - ItemGap / 3))
    }
}

/** The rows' light: over a dimmed page a full one is a white cloud. */
private const val ITEM_LIGHT = 0.45f

private val ITEM_SHAPES by lazy {
    listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Flower, MaterialShapes.Sunny, MaterialShapes.Clover4Leaf, MaterialShapes.Gem, MaterialShapes.Cookie7Sided)
}

/** A row starts at this much less than its size, and this far under its place. */
private const val ROW_GROW = 0.3f
private val ROW_RISE = 12.dp

/** The open menu's scrim over the page. */
private const val SCRIM_ALPHA = 0.62f

/** The share of the toggle the face takes to go, and Close to come. */
private const val SWAP = 0.7f

/** Between the menu's rows (M3E's 4dp let the page show through), and a row's height. */
private val ItemGap = 12.dp
private val ItemHeight = 56.dp

/**
 * The menu's button: closed, the profile's face on the 9-sided cookie (no ripple: the press
 * squishes it toward a circle); open, M3E's toggle shrinks it to the 40dp circle with Close in
 * onPrimary on the page's primary, as ToggleFloatingActionButtonDefaults turns a checked toggle
 * (round 1 critics: on primaryContainer it was the items' own brown and read as a fourth item, not
 * the control that closes them). The shadow is clipped to the face's shape (no square under the cookie).
 */
@Composable
private fun FabButton(ui: FabUi, expanded: Boolean, scale: () -> Float, onToggle: (Boolean) -> Unit, onLongPress: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // From the face's shape to Close's circle: the profile's own, the cookie under an IPTV initial.
    val own = remember(ui.face) { com.fahadali.lumora.ui.m3e.components.ownPicture(ui.face) }
    val morph = remember(own?.shape) { Morph(own?.let { ProfileShapes.ALL[it.shape] } ?: MaterialShapes.Cookie9Sided, MaterialShapes.Circle) }
    // The profile's own, untoned colour, exactly the face's over it (ProfileFace) and everywhere else.
    // A profile's own picture: its tone under it, never clear: on the way back from Close the button was see-through for a moment, the
    // cross and the picture one over the other (2026-12-23, "it flickers").
    val closedFill = own?.let { Color(it.tone) } ?: profileFaceFill(ui.tint)?.first ?: if (ui.face != null) Color.Transparent else cs.surfaceContainerHighest
    // Checked (open): M3E's toggle goes from primaryContainer to primary, its icon to onPrimary, so
    // Close stands apart from the menu's primaryContainer items.
    val openFill = cs.primary
    val landing = remember { Animatable(1f) }
    val settle = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val a = ui.faceAlpha
    val was = remember { floatArrayOf(a) }
    LaunchedEffect(a) {
        if (was[0] < 0.5f && a >= 1f) {
            landing.snapTo(0.9f)
            landing.animateTo(1f, settle)
        }
        was[0] = a
    }
    val ring = ui.download
    val label = if (expanded) stringResource(R.string.w4p_fab_close) else stringResource(R.string.w4p_fab_open)
    // The button keeps the face's size whether the ring shows or not (the face never moves when a
    // download starts or the pill takes over); the ring is drawn round it, past its bounds.
    val corner = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TransformOrigin(0f, 1f) else TransformOrigin(1f, 1f)
    Box(
        Modifier
            .size(FaceSize)
            // Smaller with the shrunk bar, in its corner (the ring round it with it).
            .graphicsLayer {
                val k = scale()
                scaleX = k
                scaleY = k
                transformOrigin = corner
            }
            .graphicsLayer {
                alpha = a
                scaleX = landing.value
                scaleY = landing.value
            }
            .onGloballyPositioned { c ->
                val b = c.boundsInWindow()
                ui.bounds.set(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
            }
            .longPressFirst(enabled = { !expanded }, onLong = onLongPress),
        contentAlignment = Alignment.Center,
    ) {
        // The profile's download ring: the kit's, the pill lead's wave held still (no frame runs
        // between two updates), fading in and out; gone while the menu is open.
        LumoraDownloadProfileRing(
            fraction = if (expanded) null else ring,
            box = RingSize,
            modifier = Modifier.requiredSize(RingSize),
        )
        var shapeAt by remember { mutableFloatStateOf(0f) }
        // The page's light behind the face, gone with it when the menu opens.
        if (own != null) Box(
            Modifier.matchParentSize().padding(6.dp).graphicsLayer { alpha = 1f - shapeAt }
                .lumoraGlow(CircleShape, color = Color(own.light), rest = 0.8f, halo = 14.dp, rim = false),
        )
        ToggleFloatingActionButton(
            checked = expanded,
            onCheckedChange = onToggle,
            containerColor = { p -> lerp(closedFill, openFill, p) },
            modifier = Modifier
                .semantics { contentDescription = label }
                .clip(MorphShape(morph, shapeAt)),
        ) {
            val p = checkedProgress
            SideEffect { shapeAt = p.coerceIn(0f, 1f) }
            val face = ui.face
            if (p < 1f) {
                // The face is mostly gone before Close is there (the two through each other were a smudge), and they
                // meet in the middle, so the disc is never empty.
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - p / SWAP).coerceIn(0f, 1f) }) {
                    if (face != null) ProfileFace(face, ui.tint, MorphShape(morph, p.coerceIn(0f, 1f)), Modifier.fillMaxSize())
                    else Icon(Icons.Rounded.Person, contentDescription = null, tint = cs.onSurface, modifier = Modifier.align(Alignment.Center).size(24.dp))
                }
            }
            if (p > 0f) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = null,
                    tint = cs.onPrimary,
                    modifier = Modifier.align(Alignment.Center).graphicsLayer {
                        alpha = ((p - 1f + SWAP) / SWAP).coerceIn(0f, 1f)
                        rotationZ = (p - 1f) * 90f
                    },
                )
            }
        }
    }
}

/**
 * The profile entry's icon: the face, small, on the 9-sided cookie like the top bar's and the picker's.
 *
 * An IPTV playlist's initial is painted on the page scheme's primaryContainer (ShellProfileTint),
 * which is also the menu item's own container: on the item the face vanished and only a faint ring
 * round a "G" was left, an empty, broken-looking placeholder (round 1 critics). On the item it is
 * inverted: a disc in the item's ink (onPrimaryContainer) with the letter in the item's container
 * colour, the item's own pair, so it reads like the filled glyph beside the other items' symbols.
 * A Stremio character keeps its own colour; a photo covers the shape whole.
 */
@Composable
private fun MiniFace(ui: FabUi) {
    val face = ui.face
    val shape = MaterialShapes.Cookie9Sided.toShape()
    when {
        face == null -> Icon(Icons.Rounded.Person, contentDescription = null)
        ShellProfileTint.isLetter(face) -> {
            // FloatingActionButtonMenuItem's defaults: primaryContainer under onPrimaryContainer.
            val disc = LocalContentColor.current.toArgb()
            val ink = MaterialTheme.colorScheme.primaryContainer.toArgb()
            val letter = remember(face, ink) { letterInInk(face, ink) }
            ProfileFace(letter, disc to disc, shape, Modifier.size(36.dp))
        }
        else -> ProfileFace(face, ui.tint, shape, Modifier.size(36.dp))
    }
}

/**
 * [face]'s initial alone in [argb] (unwrapped first, CLAUDE.md "Drawables / icons"): a copy, so the
 * FAB's own face (the same drawable) keeps its ink. [face] itself if it is not an initial.
 */
private fun letterInInk(face: Drawable, argb: Int): Drawable {
    var raw: Drawable = face
    while (raw is android.graphics.drawable.DrawableWrapper) raw = raw.drawable ?: break
    val copy = (raw as? AvatarDrawable)?.takeIf { it.isLetter }?.copy() ?: return face
    copy.colorFilter = android.graphics.PorterDuffColorFilter(argb, android.graphics.PorterDuff.Mode.SRC_IN)
    return copy
}

/**
 * A long press that wins over the button under it: it watches the gesture first
 * ([PointerEventPass.Initial]) and, once it has fired, consumes the rest, so the toggle never
 * sees a click.
 */
private fun Modifier.longPressFirst(enabled: () -> Boolean, onLong: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!enabled()) return@awaitEachGesture
        // Lifted (or cancelled) before the timeout: a tap, the toggle's.
        var ended = false
        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            waitForUpOrCancellation(PointerEventPass.Initial)
            ended = true
        }
        if (ended) return@awaitEachGesture
        onLong()
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            e.changes.forEach { it.consume() }
            if (e.changes.none { it.pressed }) break
        }
    }
}
