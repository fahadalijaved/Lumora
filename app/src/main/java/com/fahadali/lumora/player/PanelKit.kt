@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.player

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.isVisible
import kotlinx.coroutines.delay
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LumoraChipDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons

/*
 * The player's panels in Material 3 Expressive (M3E round 3): the shared pieces of [PlayerSheet] and
 * [ChannelDrawer]. Each panel is a ComposeView in the player's panel slot (activity_player.xml
 * `panel_slot`: a plain FrameLayout, the root's last child, match_parent). Being a child of the root
 * it sits inside the root's padding, so half-folded on a table a panel is measured from the
 * picture's half (the tabletop deck's split, CLAUDE.md "Player"); nothing pads the root for it.
 *
 * Remote and keyboard (CLAUDE.md "Shared player panels"): rows are Compose clickables (focusable
 * only with keys, never in touch mode), focus is trapped in the open panel (the panel's focus group
 * cancels every exit, and the rest of the player stops taking focus: [PanelFocus.trap]), and it goes
 * back to what opened the panel when it closes.
 */

/** Lumora's M3E scheme in its dark version (the player always is), seeded by the title on show. */
@Composable
internal fun PanelTheme(content: @Composable () -> Unit) = LumoraTheme(dark = true, content = content)

/**
 * A panel's container: the scheme's container colour, opaque (M3 sheets are; at 97% the controls'
 * labels and times showed through the sheet's lower part).
 */
@Composable
internal fun panelContainerColor(): Color = MaterialTheme.colorScheme.surfaceContainer

/**
 * THE fill of a panel's choice in use (the quality, audio track or speed picked, the source and the
 * episode playing, the channel on, the group shown) and the ink on it: the kit's ONE "in use" fill
 * ([LumoraChipDefaults.checkedTonal]: the page accent's tonal tint with its 4.5:1 ink), the fill the
 * panel's own selected chip ("Season 1", "All") already wears, and the kit's ChoiceSheet /
 * ChoiceDialog rows and checked menu rows. Round 4 critics: the panels' chosen rows in
 * secondaryContainer right under a checkedTonal chip read as a second system. Every text and glyph
 * on the fill takes the ink at full strength.
 */
@Composable
internal fun panelSelected(): Pair<Color, Color> = LumoraChipDefaults.checkedTonal()

/** The ink on [panelSelected]'s fill (the chosen row's words and glyphs). */
@Composable
internal fun panelSelectedInk(): Color = panelSelected().second

/** The dim over the picture while a panel is up. */
internal val PANEL_SCRIM = Color(0x66000000)

/**
 * A panel's ONE content inset at its sides: the title, the status line, the search field, the
 * filters (tabs and chips), the rows' cards and the notes all start on this edge (round 1 critics:
 * 24 / 20 / 16 / 12dp bands made Sources, Episodes and More look assembled from parts).
 */
internal val PANEL_INSET = 16.dp


/** Keys (a keyboard, a remote, DeX) are what's driving the screen now, not a finger. */
@Composable
internal fun keysInUse(): Boolean = LocalInputModeManager.current.inputMode == InputMode.Keyboard

/**
 * A panel's focus group: arrows move between its rows and never out of it (an exit is cancelled).
 * The View side of the trap (the rest of the player not taking focus) is [PanelHost.open]'s.
 */
internal fun Modifier.panelFocusTrap(): Modifier = this
    .focusProperties { onExit = { cancelFocusChange() } }
    .focusGroup()

/**
 * One panel's ComposeView in the player's panel slot ([slot]). Gone while the panel is down (no
 * touches, no focus, no layout); [open] brings it up over everything the player has added since,
 * keeps focus inside it and remembers what had focus (keys in use) to give it back on [closing].
 * [gone] once the exit animation has finished.
 */
internal class PanelHost(private val slot: FrameLayout, content: @Composable () -> Unit) {

    val view: ComposeView = ComposeView(slot.context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        isVisible = false
        setContent { PanelTheme(content) }
    }

    private var releaseTrap: (() -> Unit)? = null
    /** What had a key's focus when the panel opened (null: a finger opened it). */
    private var opener: View? = null
    /** Closed, focus going back to [opener] in a moment (a panel opening meanwhile takes it over). */
    private var restoreTo: View? = null
    private var up = false
    private val restore = Runnable {
        val v = restoreTo
        restoreTo = null
        if (!up) PanelFocus.focus(v)
    }

    init {
        slot.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** True from [open] until [gone] (the exit animation included). */
    val isUp: Boolean get() = view.isVisible

    fun open() {
        if (!up) {
            slot.removeCallbacks(restore)
            // A panel that replaces one closing a moment ago (a submenu) keeps the first one's opener.
            opener = restoreTo ?: slot.rootView?.findFocus()?.takeIf { !it.isInTouchMode && !isInside(it) }
            restoreTo = null
        }
        up = true
        view.isVisible = true
        // No elevation: over whatever the player added since it last opened (the skip pill, the Up
        // next card, the unlock button), as the old card was brought to the front.
        (slot.parent as? ViewGroup)?.bringChildToFront(slot)
        slot.bringChildToFront(view)
        if (releaseTrap == null) {
            val root = slot.parent as? ViewGroup
            releaseTrap = if (root != null) PanelFocus.trap(root, slot) else null
        }
        if (!view.isInTouchMode) view.post { if (up && view.isShown && !view.hasFocus()) view.requestFocus() }
    }

    /**
     * Closing: the rest of the player takes focus again. [restore]: focus goes back to what opened
     * the panel once the controls are back ([RESTORE_MS]: the player brings them back 230 ms after
     * a panel closes, unless another panel opened straight away, which then keeps the opener).
     */
    fun closing(restore: Boolean) {
        if (!up) return
        up = false
        releaseTrap?.invoke()
        releaseTrap = null
        if (restore && opener != null) {
            restoreTo = opener
            slot.removeCallbacks(this.restore)
            slot.postDelayed(this.restore, RESTORE_MS)
        }
        opener = null
        if (view.hasFocus()) view.clearFocus()
    }

    /** The exit animation is over: nothing left on screen. */
    fun gone() {
        view.isVisible = false
    }

    private fun isInside(v: View): Boolean {
        var p: View? = v
        while (p != null) {
            if (p === slot) return true
            p = p.parent as? View
        }
        return false
    }

    companion object {
        /** After the player's controls are back (it waits 230 ms after a panel closes). */
        const val RESTORE_MS = 280L
    }
}

/**
 * Search inside a panel's list ("bluray 2160", a channel's name or number): an M3 filled text
 * field (the scheme's highest container, fully rounded, no outline and no indicator line), the
 * search glyph at its start and a clear button once something is typed. Compose's text fields never
 * take the landscape full-screen editor, so the list stays in view.
 */
@Composable
internal fun PanelSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    onSearch: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val interaction = remember { MutableInteractionSource() }
    val colors = TextFieldDefaults.colors(
        focusedContainerColor = cs.surfaceContainerHighest,
        unfocusedContainerColor = cs.surfaceContainerHighest,
        disabledContainerColor = cs.surfaceContainerHighest,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
        cursorColor = cs.primary,
        focusedTextColor = cs.onSurface,
        unfocusedTextColor = cs.onSurface,
        focusedLeadingIconColor = cs.onSurfaceVariant,
        unfocusedLeadingIconColor = cs.onSurfaceVariant,
        focusedTrailingIconColor = cs.onSurfaceVariant,
        unfocusedTrailingIconColor = cs.onSurfaceVariant,
        focusedPlaceholderColor = cs.onSurfaceVariant,
        unfocusedPlaceholderColor = cs.onSurfaceVariant,
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.heightIn(min = 48.dp),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
        cursorBrush = SolidColor(cs.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            keyboard?.hide()
            onSearch()
        }),
        interactionSource = interaction,
        decorationBox = { inner ->
            TextFieldDefaults.DecorationBox(
                value = value,
                innerTextField = inner,
                enabled = true,
                singleLine = true,
                visualTransformation = VisualTransformation.None,
                interactionSource = interaction,
                placeholder = {
                    Text(placeholder, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                leadingIcon = { Icon(LumoraIcons.search, contentDescription = description, modifier = Modifier.size(22.dp)) },
                trailingIcon = if (value.isNotEmpty()) {
                    {
                        IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(40.dp), shapes = IconButtonDefaults.shapes()) {
                            Icon(LumoraIcons.close, contentDescription = null)
                        }
                    }
                } else null,
                shape = CircleShape,
                colors = colors,
                contentPadding = TextFieldDefaults.contentPaddingWithoutLabel(top = 12.dp, bottom = 12.dp),
                container = {
                    TextFieldDefaults.Container(
                        enabled = true,
                        isError = false,
                        interactionSource = interaction,
                        colors = colors,
                        shape = CircleShape,
                        focusedIndicatorLineThickness = 0.dp,
                        unfocusedIndicatorLineThickness = 0.dp,
                    )
                },
            )
        },
    )
}

/**
 * A skeleton block (a row still on its way): the scheme's highest container, breathing gently on
 * the motion scheme's slow effects spring (only while it's on screen: the rows replace it).
 */
@Composable
internal fun PanelSkeleton(modifier: Modifier, shape: Shape = MaterialTheme.shapes.small) {
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    val pulse = remember { Animatable(SKELETON_LOW) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse.animateTo(1f, spec)
            delay(SKELETON_REST_MS)
            pulse.animateTo(SKELETON_LOW, spec)
            delay(SKELETON_REST_MS)
        }
    }
    Box(
        modifier
            .graphicsLayer { alpha = pulse.value }
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
}

/** How dim the skeleton breathes down to, and how long it rests at either end (a calm breath, not a flicker). */
private const val SKELETON_LOW = 0.55f
private const val SKELETON_REST_MS = 260L

/**
 * A full-width row of [PanelSkeleton] lines in a source row's shape (badges, name, details), inside a
 * row's card: its lines start where a real row's words do (the list item's 16dp).
 */
@Composable
internal fun PanelSkeletonRow(modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
        PanelSkeleton(Modifier.fillMaxWidth(0.34f).heightIn(min = 12.dp))
        PanelSkeleton(Modifier.padding(top = 8.dp).fillMaxWidth(0.82f).heightIn(min = 14.dp))
        PanelSkeleton(Modifier.padding(top = 8.dp).fillMaxWidth(0.5f).heightIn(min = 12.dp))
    }
}
