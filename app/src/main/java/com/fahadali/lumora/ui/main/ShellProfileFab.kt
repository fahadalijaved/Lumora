@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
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
import com.fahadali.lumora.ui.m3e.components.profileFaceFill

/**
 * The profile button at the bottom (W4-PROFILE, Settings › Appearance › Profile button = Bottom):
 * an M3E [FloatingActionButtonMenu] at the end side above the bottom bar, like X's "+" FAB. Its
 * face is the profile's avatar in its own colour on the 9-sided cookie; a tap opens the menu
 * (a [ToggleFloatingActionButton], the motion scheme's springs) whose items are exactly the top
 * strip's actions for the page (ShellTopBarRules, the user's ChipEditor order) plus the profile
 * entry nearest the button. A long press opens Top bar buttons, as the strip's avatar does.
 *
 * - One ComposeView in LumoraTheme inside activity_main's `shell_profile_fab` (over the bottom
 *   bar's host). No insets listener: the bar's height is [FloatingBarHider.heightState], the gesture
 *   inset comes from the activity's listener ([setBottomInset]).
 * - Items are ids ([ShellAction.id], [R.id.action_profile]) handed to [onAction]: MainActivity's
 *   onTopAction, the strip's own click path. No lambdas cross a recreate.
 * - The menu's open state is rememberSaveable (the ComposeView has a fixed id), so a fold reopens it
 *   on the recreated screen; nothing is added outside this host, so nothing is left behind.
 * - It follows the bar: drops with it in "Hide" mode (down to just above the gesture bar), stays
 *   above it when it shrinks / collapses, and is gone where the bar is (settings pages) or where the
 *   page has no profile (Search). The profile flight lands on [profileBounds].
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
        setContent { LumoraTheme { FabHost(ui, hider.heightState.intValue, ::clicked, ::longPressed) } }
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

    /** The bar slid away ("Hide" mode only): the FAB drops to just above the gesture bar. */
    fun setBarHidden(hidden: Boolean) {
        if (hidden) close()
        ui.dropped = hidden
    }

    /** The gesture bar's height (px), from the activity's insets listener. */
    fun setBottomInset(px: Int) {
        ui.inset = px.coerceAtLeast(0)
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

    /** The button in window coordinates (the profile flight's landing), null when it isn't there. */
    fun profileBounds(): Rect? = ui.bounds.takeIf { isShown && !it.isEmpty && view.isAttachedToWindow }?.let(::Rect)

    /** The download ring's room round the face (px): it reaches past the face's bounds. */
    private val ringRoomPx = (LumoraDownloadIndicatorDefaults.RingRoom.value * context.resources.displayMetrics.density).toInt() + 1

    /**
     * How far above the bar's top a notice must sit to clear the FAB (Hud's extra lift), px; 0
     * when there is no FAB. [barTopInWindow]: the bar's top now. With the download ring round the
     * face, the ring's top (it reaches [LumoraDownloadIndicatorDefaults.RingRoom] past the face).
     */
    fun liftOver(barTopInWindow: Int): Int {
        if (!isShown || ui.bounds.isEmpty) return 0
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
    var dropped by mutableStateOf(false)
    var inset by mutableIntStateOf(0)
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
private val BarGap = 16.dp

/**
 * The face (M3E FAB, 56dp) and the download ring round it: the pill lead's ring (its stroke, wave
 * and depth) with its room on every side (LumoraDownloadIndicatorDefaults.RingRoom), so no trough
 * touches the face (round 1 critics: the default ring in 64dp ran 7dp into it).
 */
private val FaceSize = 56.dp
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
private fun FabHost(ui: FabUi, barPx: Int, onAction: (Int) -> Unit, onLongPress: () -> Unit) {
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
    SideEffect {
        ui.open = expanded && visible
        if (ui.menuOpen != ui.open) ui.menuOpen = ui.open
    }
    BackHandler(enabled = expanded && visible) { expanded = false }

    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val scrim by animateFloatAsState(if (expanded && visible) 1f else 0f, effects, label = "fabScrim")
    Box(Modifier.fillMaxSize()) {
        if (scrim > 0f) {
            // Over the page while the menu is open: a tap anywhere else closes it.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = scrim }
                    // Dense enough that nothing behind reads between the items (round 1 critics:
                    // a mood chip's label showed through the gap at 45% black).
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA))
                    .pointerInput(Unit) { detectTapGestures { expanded = false } },
            )
        }
        // Above the bar ("Hide" mode: dropped to just above the gesture bar while the bar is away).
        val barDp = with(density) { barPx.toDp() }
        val insetDp = with(density) { ui.inset.toDp() }
        val dropTo = if (ui.dropped) (barDp - insetDp).coerceAtLeast(0.dp) else 0.dp
        val drop by animateDpAsState(dropTo, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "fabDrop")
        val spatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = barDp + BarGap - FabMenuBottomPad, end = EndGap - FabMenuEndPad)
                .offset { IntOffset(0, drop.roundToPx()) },
            enter = scaleIn(spatial) + fadeIn(effects),
            exit = scaleOut(spatial) + fadeOut(effects),
        ) {
            FloatingActionButtonMenu(
                expanded = expanded,
                horizontalAlignment = Alignment.End,
                button = {
                    FabButton(ui, expanded, onToggle = { expanded = it }, onLongPress = onLongPress)
                },
            ) {
                // One width for every item (round 1 critics: the longest label's pill stuck out
                // left of the others, so the right-aligned stack looked ragged): the longest
                // label's width plus the item's icon and padding, as a minimum only.
                val measurer = rememberTextMeasurer()
                val labelStyle = MaterialTheme.typography.titleMedium
                val itemMin = remember(ui.items, labelStyle, density) {
                    val widest = ui.items.maxOfOrNull { measurer.measure(it.title, labelStyle, maxLines = 1).size.width } ?: 0
                    with(density) { widest.toDp() } + ItemChrome
                }
                ui.items.forEach { item ->
                    FloatingActionButtonMenuItem(
                        modifier = Modifier
                            // M3E's 4dp between items let the page show through: 12dp, all alike.
                            .padding(vertical = ItemGapHalf)
                            .widthIn(min = itemMin),
                        onClick = {
                            expanded = false
                            onAction(item.id)
                        },
                        text = { Text(item.title) },
                        icon = {
                            val v = item.icon
                            if (v != null) Icon(v, contentDescription = null)
                            else MiniFace(ui)
                        },
                    )
                }
            }
        }
    }
}

/** The open menu's scrim over the page. */
private const val SCRIM_ALPHA = 0.62f

/** Half the extra gap around each menu item (12dp between items with M3E's own 4dp). */
private val ItemGapHalf = 4.dp

/** A menu item's room besides its label: start padding, icon, icon gap, end padding (generous). */
private val ItemChrome = 84.dp

/** FloatingActionButtonMenu's own padding around its button (M3E: 16dp bottom, 16dp end). */
private val FabMenuBottomPad = 16.dp
private val FabMenuEndPad = 16.dp

/**
 * The menu's button: closed, the profile's face on the 9-sided cookie (no ripple: the press
 * squishes it toward a circle); open, M3E's toggle shrinks it to the 40dp circle with Close in
 * onPrimary on the page's primary, as ToggleFloatingActionButtonDefaults turns a checked toggle
 * (round 1 critics: on primaryContainer it was the items' own brown and read as a fourth item, not
 * the control that closes them). The shadow is clipped to the face's shape (no square under the cookie).
 */
@Composable
private fun FabButton(ui: FabUi, expanded: Boolean, onToggle: (Boolean) -> Unit, onLongPress: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val morph = remember { Morph(MaterialShapes.Cookie9Sided, MaterialShapes.Circle) }
    // The profile's own, untoned colour, exactly the face's over it (ProfileFace) and everywhere else.
    val closedFill = profileFaceFill(ui.tint)?.first ?: if (ui.face != null) Color.Transparent else cs.surfaceContainerHighest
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
    Box(
        Modifier
            .size(FaceSize)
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
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - p }) {
                    if (face != null) ProfileFace(face, ui.tint, MorphShape(morph, p.coerceIn(0f, 1f)), Modifier.fillMaxSize())
                    else Icon(Icons.Rounded.Person, contentDescription = null, tint = cs.onSurface, modifier = Modifier.align(Alignment.Center).size(24.dp))
                }
            }
            if (p > 0f) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = null,
                    tint = cs.onPrimary,
                    modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = p },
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
            ProfileFace(letter, disc to disc, shape, Modifier.size(24.dp))
        }
        else -> ProfileFace(face, ui.tint, shape, Modifier.size(24.dp))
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
