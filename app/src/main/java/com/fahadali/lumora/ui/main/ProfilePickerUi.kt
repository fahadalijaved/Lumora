@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package com.fahadali.lumora.ui.main

import com.fahadali.lumora.ui.m3e.wordmark

import android.graphics.BitmapFactory
import android.graphics.Rect
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.graphics.shapes.Morph
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.StremioProfiles
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.ConfirmDialogContent
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.MorphShape
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Who's watching?" ([ProfilePicker]) in Material 3 Expressive: the question, the avatars in
 * centred rows (a lone profile sits in the middle), Manage profiles, and the line under it; the
 * editor, the PIN and the delete question over it.
 */
@Composable
internal fun PickerPage(picker: ProfilePicker, state: PickerState) {
    // Lumora's own light (round 4: the picker was a flat grey system screen next to the cinematic
    // Home), as the chooser before it and the curtain after it: always Lumora's amber, never the
    // title left in the LumenHost behind it (round 2 critics, 2026-11-02: a navy title's indigo page,
    // blue Add cookie and light-blue Manage profiles).
    LumoraStartTheme { start -> PickerPageThemed(picker, state, start) }
}

@Composable
private fun PickerPageThemed(picker: ProfilePicker, state: PickerState, start: StartLight) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val top = with(density) { state.insetTop.toDp() }
    val bottom = with(density) { state.insetBottom.toDp() }
    // The same light as the chooser before it and the curtain after it (StartLight).
    val base = start.base
    val light = start.glow
    val low = start.low
    Box(
        Modifier
            .fillMaxSize()
            .lumoraStartLight(base, light, low),
    ) {
        // What isn't somebody's picture glows in the page's light (warm white with no title).
        androidx.compose.runtime.CompositionLocalProvider(com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow provides light) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(top = top, bottom = bottom)) {
            // A full row always fits the screen (the Fold's cover screen is narrow): from the real
            // width, at most 140dp a profile.
            val perRow = if (maxWidth >= 600.dp) 4 else 3
            val cell = minOf(140.dp, (maxWidth - 56.dp) / perRow)
            val avatar = cell - 24.dp
            val minHeight = maxHeight
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = minHeight)
                    .padding(horizontal = 24.dp, vertical = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                // The wordmark, as Home's header has it: the picker is Lumora's door, not a system screen.
                Text(
                    stringResource(R.string.lumora_home_wordmark),
                    style = MaterialTheme.typography.wordmark,
                    color = cs.onSurface,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 20.dp).clearAndSetSemantics { },
                )
                Text(
                    stringResource(R.string.profile_who),
                    style = MaterialTheme.typography.displaySmall,
                    color = cs.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 32.dp).semantics { heading() },
                )
                if (state.loaded) {
                    // While a profile opens, the others fade out and it slides to the middle.
                    val solo = state.opening?.let { o -> state.tiles.indexOfFirst { it.p.id == o.id } }?.takeIf { it >= 0 }
                    CenteredRows(perRow, cell, solo) {
                        state.tiles.forEachIndexed { i, t ->
                            androidx.compose.runtime.key(t.p.id) { ProfileTile(picker, state, t, i, avatar) }
                        }
                        if (state.canAdd) {
                            androidx.compose.runtime.key(ProfilePicker.ADD_TILE) { AddTile(picker, state, state.tiles.size, avatar) }
                        }
                    }
                } else {
                    // The profiles are on their way (round 4 critics: an empty hole between the
                    // question and the hint read as broken): the curtain's loader where the tiles
                    // will be, in a row as tall as theirs, so nothing moves when they arrive.
                    Box(
                        Modifier.fillMaxWidth().height(avatar + RING_ROOM * 2 + TILE_NAME_ROOM),
                        contentAlignment = Alignment.Center,
                    ) { LumoraLoading(contained = true, size = 56.dp) }
                }
                ManageSlot(picker, state)
                HintLine(state)
            }
        }
        // Opened from the chip, this is just another screen: a way back.
        AnimatedVisibility(
            visible = state.origin == ProfilePicker.Origin.CHIP && state.opening == null,
            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            modifier = Modifier.padding(top = top + 8.dp, start = 8.dp),
        ) {
            FilledTonalIconButton(onClick = picker::onBackButton) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
            }
        }
        }
    }
    state.editor?.let { ProfileEditorDialog(picker, state, it) }
    state.confirmDelete?.let { id -> DeleteQuestion(picker, state, id) }
    ProfilePin.parse(state.pin)?.let { (mode, profile, _) ->
        ProfilePinDialog(
            mode = mode,
            profile = profile,
            title = picker.pinTitle(profile),
            onDismiss = picker::onPinDismiss,
            onDone = picker::onPinDone,
        )
    }
}

/**
 * The rest shape of an avatar and its two morphs: a circle, as the light on it is round (2026-12-23; it was a cookie, and its
 * scallops cut into the picture), squished to the 12-sided cookie under the finger, a circle when picked (it flies to the chip).
 */
private val pressMorph by lazy { Morph(MaterialShapes.Circle, MaterialShapes.Cookie12Sided) }
private val pickMorph by lazy { Morph(MaterialShapes.Circle, MaterialShapes.Circle) }

/** An avatar's shape now: the pick (a circle) wins over the press. */
private fun avatarShape(press: Float, pick: Float): Shape =
    if (pick > 0.001f) MorphShape(pickMorph, pick.coerceIn(0f, 1f)) else MorphShape(pressMorph, press.coerceIn(0f, 1f))

/**
 * The outline Lumora light draws its rim and halo for (lumoraGlow reads a corner radius: a morph's
 * path came back as a fixed quarter-size corner, so a picked avatar was a circle inside a squircle
 * rim, its dark corners showing). At rest and pressed: the cookie's circle; picked: the corner
 * grows with the pick until it is the circle the avatar has become (and flies to the chip as).
 */
private fun glowShape(pick: Float): Shape =
    // CornerSize(Int) is a PERCENT; CornerSize(Float) is pixels: the old 25f made a ~9dp corner, a
    // near-square rim and halo around the rounded avatar with dark corners between them (round 3).
    RoundedCornerShape(CornerSize((GLOW_REST_PERCENT + (50f - GLOW_REST_PERCENT) * pick.coerceIn(0f, 1f)).roundToInt()))

/** Under an avatar's ring: the tile's name and its padding (the loading row is a tile row's height). */
private val TILE_NAME_ROOM = 48.dp

/** The cookie's glow outline: a circle (the cookie's scallops sit on it). */
private const val GLOW_REST_PERCENT = 50f

/** The cookie at rest (the editor's preview, "Set up <name>"). */
internal val avatarRestShape: Shape by lazy { MorphShape(pressMorph, 0f) }

@Composable
private fun ProfileTile(picker: ProfilePicker, state: PickerState, t: PickerTile, index: Int, avatar: Dp) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val haptics = LocalHapticFeedback.current
    val id = t.p.id
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val opening = state.opening
    val picked = opening?.id == id
    val others = opening != null && !picked
    val removing = id in state.removing
    val press by animateFloatAsState(if (pressed && opening == null) 1f else 0f, motion.fastSpatialSpec(), label = "press")
    val fade by animateFloatAsState(if (others || removing) 0f else 1f, motion.defaultEffectsSpec(), label = "fade")
    val shrink by animateFloatAsState(if (removing) 0.5f else if (others) 0.9f else 1f, motion.defaultSpatialSpec(), label = "shrink")
    val pick by animateFloatAsState(if (picked) 1f else 0f, motion.defaultSpatialSpec(), label = "pick")
    val squeeze by animateFloatAsState(if (pressed && opening == null) 0.94f else 1f, motion.fastSpatialSpec(), label = "squeeze")
    val veil by animateFloatAsState(if (state.managing && opening == null) 1f else 0f, motion.defaultEffectsSpec(), label = "veil")
    // The name makes way for the circle that flies to the chip.
    val decor by animateFloatAsState(if (picked) 0f else 1f, motion.fastEffectsSpec(), label = "decor")
    val enter = rememberEntrance(state, id, index)
    val nod = remember { Animatable(1f) }
    LaunchedEffect(state.nod) {
        val n = state.nod
        if (n != null && n.first == id) {
            nod.animateTo(1.08f, motion.fastSpatialSpec())
            nod.animateTo(1f, motion.defaultSpatialSpec())
        }
    }
    val shape = avatarShape(press, pick)
    val name = t.p.name
    val description = when {
        t.locked && t.lastUsed -> stringResource(R.string.shell_profile_last_used_locked, name)
        t.locked -> stringResource(R.string.profile_locked_desc, name)
        t.lastUsed -> stringResource(R.string.shell_profile_last_used, name)
        else -> name
    }
    val editLabel = stringResource(R.string.r3_lists_profile_edit_action)
    Column(
        Modifier
            .animatePlacement()
            .graphicsLayer {
                val e = enter.value
                alpha = (e.coerceIn(0f, 1f) * fade).coerceIn(0f, 1f)
                val s = (0.7f + 0.3f * e) * shrink * squeeze * nod.value
                scaleX = s
                scaleY = s
                translationY = (1f - e.coerceIn(0f, 1f)) * 24.dp.toPx()
            }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = opening == null && !removing,
                // In manage mode a double-tap says "edit".
                onClickLabel = if (state.managing) editLabel else null,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    picker.onTileLong(t)
                },
                onClick = { picker.onTile(t) },
            )
            .semantics { contentDescription = description }
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Lumora light in the page's glow (the title's colour, warm white with none), not the
        // profile's own: a purple avatar threw a violet halo onto a title-red page (round 1). The
        // last-used profile and the one opening glow at full strength, a press lights it.
        //
        // The halo is drawn by a circle BEHIND the avatar, as big as the cookie's valleys: the
        // scallops cover its inner edge, so the art reaches the light everywhere. A halo around the
        // cookie's outer circle left a dark ring of page in the valleys between the scallops and the
        // light (the "square on a circle" pitfall). As the avatar becomes the circle it flies as,
        // the glow's circle grows to it (and the rim comes in once it is that circle).
        Box(Modifier.size(avatar + RING_ROOM * 2), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(avatar)
                    .graphicsLayer { alpha = if (picked && state.lifted) 0f else 1f }
                    .padding(avatar * (COOKIE_VALLEY_INSET * (1f - pick.coerceIn(0f, 1f))))
                    .fillMaxSize()
                    .lumoraGlow(
                        glowShape(pick),
                        interaction,
                        // In its own light, as its ring is.
                        color = Color(remember(t.look, t.photoStamp) { ProfileLight.halo(t.look) }),
                        selected = picked || (t.lastUsed && opening == null),
                        rim = pick > 0.99f,
                    ),
            )
            ProfileAvatar(
                t.look,
                t.photoStamp,
                shape,
                modifier = Modifier
                    .size(avatar)
                    .graphicsLayer { alpha = if (picked && state.lifted) 0f else 1f }
                    .onGloballyPositioned { c ->
                        val b = c.boundsInWindow()
                        state.bounds[id] = Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
                    }
                    .clearAndSetSemantics {},
            ) {
                // Manage mode's pencil: a dark veil with a white pencil, inside the avatar's shape.
                if (veil > 0f) {
                    Box(
                        Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f * veil)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = veil),
                            modifier = Modifier.size(avatar * 0.36f),
                        )
                    }
                }
            }
        }
        Row(
            Modifier
                .width(avatar + RING_ROOM * 2)
                .padding(top = 6.dp)
                .graphicsLayer { alpha = decor }
                .clearAndSetSemantics {},
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (t.locked) {
                Icon(
                    Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.padding(end = 4.dp).size(16.dp),
                )
            }
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/** "Add profile": a tonal cookie with a plus (up to eight profiles). */
@Composable
private fun AddTile(picker: ProfilePicker, state: PickerState, index: Int, avatar: Dp) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val opening = state.opening
    val press by animateFloatAsState(if (pressed && opening == null) 1f else 0f, motion.fastSpatialSpec(), label = "press")
    val squeeze by animateFloatAsState(if (pressed && opening == null) 0.94f else 1f, motion.fastSpatialSpec(), label = "squeeze")
    val fade by animateFloatAsState(if (opening != null) 0f else 1f, motion.defaultEffectsSpec(), label = "fade")
    val enter = rememberEntrance(state, ProfilePicker.ADD_TILE, index)
    val label = stringResource(R.string.profile_add)
    Column(
        Modifier
            .animatePlacement()
            .graphicsLayer {
                val e = enter.value
                alpha = (e.coerceIn(0f, 1f) * fade).coerceIn(0f, 1f)
                val s = (0.7f + 0.3f * e) * squeeze
                scaleX = s
                scaleY = s
                translationY = (1f - e.coerceIn(0f, 1f)) * 24.dp.toPx()
            }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = opening == null,
                onClick = picker::onAdd,
            )
            .semantics { contentDescription = label }
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(avatar + RING_ROOM * 2), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(avatar)
                    .clip(avatarShape(press, 0f))
                    .background(cs.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = cs.onSecondaryContainer, modifier = Modifier.size(avatar * 0.4f))
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(avatar + RING_ROOM * 2).padding(top = 6.dp).clearAndSetSemantics {},
        )
    }
}

/**
 * A tile's rise (0 hidden, 1 in place): one after another on an animated open, a pop for a new
 * profile (or "Add profile" coming back after a delete); at once otherwise (a fold, a refresh).
 */
@Composable
private fun rememberEntrance(state: PickerState, id: Long, index: Int): Animatable<Float, AnimationVector1D> {
    val fresh = remember { state.fresh.remove(id) }
    val animate = state.animateIn || fresh
    val enter = remember { Animatable(if (animate) 0f else 1f) }
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        if (enter.value < 1f) {
            delay(if (fresh) FRESH_DELAY_MS else ENTER_DELAY_MS + index * STAGGER_MS)
            enter.animateTo(1f, spec)
        }
    }
    return enter
}

/** "Manage profiles" / "Done", and in its place while a profile opens, M3E's contained loading indicator (one fixed slot: nothing shifts). */
@Composable
private fun ManageSlot(picker: ProfilePicker, state: PickerState) {
    val motion = MaterialTheme.motionScheme
    Box(Modifier.padding(top = 12.dp).height(64.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = state.opening == null && state.loaded,
            enter = fadeIn(motion.defaultEffectsSpec()),
            exit = fadeOut(motion.fastEffectsSpec()),
        ) {
            TextButton(onClick = picker::onManage, shapes = ButtonDefaults.shapes()) {
                AnimatedContent(
                    targetState = state.managing,
                    transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                    label = "manage",
                ) { on ->
                    Text(stringResource(if (on) R.string.done else R.string.r3_lists_manage_profiles), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        AnimatedVisibility(
            visible = state.opening != null,
            enter = fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.fastSpatialSpec(), initialScale = 0.6f),
            exit = fadeOut(motion.fastEffectsSpec()) + scaleOut(motion.fastSpatialSpec()),
        ) {
            // The same loader (and size) as the curtain that takes over from the picker.
            LumoraLoading(contained = true, size = 56.dp)
        }
    }
}

/**
 * The line under the profiles: its hint, or what a setup did (for a few seconds). While a profile
 * opens it is the loading curtain's words: "Loading your profile" in titleMedium over "Getting your
 * shows ready" (the same moment, the same look, with no "<name>'s").
 */
@Composable
private fun HintLine(state: PickerState) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val opening = state.opening
    val message = state.message
    // (title or null, the line, whether the line is strong)
    val line: Triple<String?, String, Boolean> = when {
        opening != null -> Triple(
            stringResource(R.string.start_profile_loading_title),
            stringResource(R.string.start_profile_loading_hint),
            false,
        )
        message != null -> Triple(null, message, true)
        else -> Triple(null, stringResource(state.hintRes), false)
    }
    AnimatedContent(
        targetState = line,
        transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        label = "hint",
    ) { (title, text, strong) ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (title != null) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                )
            }
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (strong) cs.onSurface else cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** "Delete <name>?" (the database work runs behind once it is answered). */
@Composable
private fun DeleteQuestion(picker: ProfilePicker, state: PickerState, id: Long) {
    val name = state.tiles.firstOrNull { it.p.id == id }?.p?.name ?: return
    // The kit's confirm dialog (the same window, scrim, title face and destructive pill as Settings'
    // "Delete <playlist>?"), not a stock AlertDialog with a coral text button. Confirm goes straight
    // to onConfirmDelete (it reads and clears the pending id itself); Cancel / Back / outside dismiss.
    ConfirmDialogContent(
        title = stringResource(R.string.profile_delete_q, name),
        message = stringResource(R.string.profile_delete_msg),
        confirmLabel = stringResource(R.string.profile_delete),
        destructive = true,
        onConfirmClick = picker::onConfirmDelete,
        onCancel = picker::onConfirmDismiss,
    )
}

/**
 * A profile's picture in [shape]: its own photo (cropped to fill), else its character on its
 * colour (AvatarDrawable, drawn over the same gradient so the shape's corners are filled too).
 * [stamp] moves when the photo file changed (it keeps its name). [overlay] goes on top, clipped.
 */
@Composable
internal fun ProfileAvatar(
    look: StremioProfiles.Look,
    stamp: Long,
    shape: Shape,
    modifier: Modifier = Modifier,
    overlay: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {},
) {
    val path = look.photo
    val photo by produceState<ImageBitmap?>(null, path, stamp) {
        value = if (path == null) null else withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }
    // Always the profile's own colour (W4-PROFILE): every profile looks like itself, here, in the
    // strip / FAB, in Settings and in the flight. The character is drawn without its tile over the
    // same gradient, so the shape's corners are filled too.
    val drawable = remember(look.avatar, look.color, look.initial) { AvatarDrawable.of(look, tile = false) }
    // Under a photo on its way: its colour alone.
    val brush = remember(look.color) {
        Brush.linearGradient(listOf(Color(look.gradient[0]), Color(look.gradient[1])))
    }
    val shown = photo
    Box(
        modifier
            .clip(shape)
            .background(brush)
            .then(
                // A photo on its way: only the colour (never the character first, then the photo).
                if (path == null) Modifier.drawBehind {
                    drawIntoCanvas { c ->
                        drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                        drawable.draw(c.nativeCanvas)
                    }
                } else Modifier,
            ),
    ) {
        if (shown != null) {
            Image(shown, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            val ring = remember(look, stamp) { AvatarDrawable.ring(ProfileLight.halo(look)) }
            Box(Modifier.matchParentSize().drawBehind {
                drawIntoCanvas { c ->
                    ring.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                    ring.draw(c.nativeCanvas)
                }
            })
        }
        overlay()
    }
}

/**
 * Children (all the same [cell] wide) in rows of [perRow], each row centred: one or two profiles
 * sit in the middle. One layout, so a tile that moves to another row slides there ([animatePlacement]).
 * [solo]: the child that is opening goes to the middle of its row (the others are fading out).
 */
@Composable
private fun CenteredRows(perRow: Int, cell: Dp, solo: Int? = null, content: @Composable () -> Unit) {
    Layout(content, Modifier.fillMaxWidth()) { measurables, constraints ->
        val cellPx = cell.roundToPx()
        val placeables = measurables.map { it.measure(Constraints.fixedWidth(cellPx)) }
        val rows = placeables.chunked(perRow.coerceAtLeast(1))
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else cellPx * perRow
        val heights = rows.map { r -> r.maxOf { it.height } }
        layout(width, heights.sum()) {
            var y = 0
            var n = 0
            rows.forEachIndexed { i, r ->
                var x = (width - r.size * cellPx) / 2
                r.forEach { p ->
                    p.placeRelative(if (n == solo) (width - cellPx) / 2 else x, y)
                    x += cellPx
                    n++
                }
                y += heights[i]
            }
        }
    }
}

/** A child that is placed somewhere else (the grid closed up, opened out) slides there on a spring. */
private fun Modifier.animatePlacement(): Modifier = composed {
    val scope = rememberCoroutineScope()
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    var target by remember { mutableStateOf(IntOffset.Zero) }
    var anim by remember { mutableStateOf<Animatable<IntOffset, AnimationVector2D>?>(null) }
    this
        .onPlaced { target = it.positionInParent().round() }
        .offset {
            val a = anim ?: Animatable(target, IntOffset.VectorConverter).also { anim = it }
            if (a.targetValue != target) scope.launch { a.animateTo(target, spec) }
            a.value - target
        }
}

private val RING_ROOM = 7.dp

/**
 * How far in (per side, as a share of the avatar) the 9-sided cookie's valleys lie from its outer
 * circle, a little deeper so the glow's circle always sits under the scallops.
 */
private const val COOKIE_VALLEY_INSET = 0.07f
private const val ENTER_DELAY_MS = 90L
private const val STAGGER_MS = 55L
private const val FRESH_DELAY_MS = 60L
