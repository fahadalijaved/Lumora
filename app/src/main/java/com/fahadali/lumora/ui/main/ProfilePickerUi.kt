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
import androidx.compose.material3.IconButtonDefaults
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
    // In the light of who is opening, else of who was here last (2026-12-23); never the title left in the LumenHost behind it (round 2
    // critics, 2026-11-02: a navy title's indigo page, blue Add cookie and light-blue Manage profiles). Nobody yet: Lumora's own.
    val lit = state.tiles.let { all -> all.firstOrNull { it.lastUsed } ?: all.firstOrNull() }
    val own = remember(lit?.look, lit?.photoStamp) { lit?.let { ProfileLight.palette(it.look) } }
    LumoraStartTheme(own) { start -> PickerPageThemed(picker, state, start) }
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
                PairedSlot(state)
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
            FilledTonalIconButton(onClick = picker::onBackButton, shapes = IconButtonDefaults.shapes()) {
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
            finger = picker.pinFinger(profile),
            onDismiss = picker::onPinDismiss,
            onDone = picker::onPinDone,
        )
    }
}

/** Under an avatar's ring: the tile's name and its padding (the loading row is a tile row's height). */
private val TILE_NAME_ROOM = 48.dp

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
        // Its own light behind it, always there and full for who was here last, who is opening and under a finger. A circle a little
        // inside the shape: its scallops cover the light's inner edge, so no dark ring shows between them.
        Box(Modifier.size(avatar + RING_ROOM * 2), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(avatar)
                    .graphicsLayer { alpha = if (picked && state.lifted) 0f else 1f }
                    .padding(avatar * SHAPE_INSET)
                    .fillMaxSize()
                    .lumoraGlow(
                        androidx.compose.foundation.shape.CircleShape,
                        interaction,
                        color = Color(remember(t.look, t.photoStamp) { ProfileLight.halo(t.look) }),
                        selected = picked || (t.lastUsed && opening == null),
                        rest = 0.6f,
                        halo = 26.dp,
                        rim = false,
                    ),
            )
            ProfileAvatar(
                t.look,
                t.photoStamp,
                press = press,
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
                    .clip(ProfileShapes.shape(0, press))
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

/** The paired TVs, here too: which there are, and the way to them. Nothing without one. */
@Composable
private fun PairedSlot(state: PickerState) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val hub = remember(context) { (context.applicationContext as com.fahadali.lumora.LumoraApp).sync }
    val moved by hub.version.collectAsStateWithLifecycle()
    val names = remember(moved) { hub.peers.all().filter { it.tv }.joinToString("  \u00b7  ") { it.name } }
    // Only from inside the app: at the start this page is the lock before profiles with a PIN, and a paired TV gets the accounts.
    if (names.isEmpty() || state.opening != null || state.origin != ProfilePicker.Origin.CHIP) return
    TextButton(
        onClick = { context.startActivity(com.fahadali.lumora.ui.settings.SettingsActivity.intent(context, com.fahadali.lumora.ui.settings.SettingsActivity.Page.DEVICES)) },
        shapes = ButtonDefaults.shapes(),
    ) {
        androidx.compose.material3.Icon(com.fahadali.lumora.ui.m3e.components.LumoraIcons.cast, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(18.dp))
        Text(names, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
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
 * A profile's picture, drawn whole by [AvatarDrawable] (its shape, tones, rim, sign or photo). [stamp] moves when the photo file changed
 * (it keeps its name). [press]: a finger on it, its shape on the way to a circle. [overlay] goes on top, cut to the shape.
 */
@Composable
internal fun ProfileAvatar(
    look: StremioProfiles.Look,
    stamp: Long,
    modifier: Modifier = Modifier,
    press: Float = 0f,
    overlay: (@Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)? = null,
) {
    val path = look.photo
    val photo by produceState<android.graphics.Bitmap?>(null, path, stamp) {
        value = if (path == null) null else withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
    }
    val drawable = remember(look, photo) { AvatarDrawable.of(ProfileLight.worn(look), photo = photo) }
    Box(
        modifier.drawBehind {
            drawIntoCanvas { c ->
                drawable.press = press
                drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                drawable.draw(c.nativeCanvas)
            }
        },
    ) {
        if (overlay != null) Box(Modifier.matchParentSize().clip(ProfileShapes.shape(look.shape, press)), content = overlay)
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

/** How far inside a shape's box its light's circle is, per side (the deepest valleys are about there). */
private const val SHAPE_INSET = 0.1f
private const val ENTER_DELAY_MS = 90L
private const val STAGGER_MS = 55L
private const val FRESH_DELAY_MS = 60L
