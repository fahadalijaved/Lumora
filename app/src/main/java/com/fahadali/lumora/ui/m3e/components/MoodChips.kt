@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.moods.Mood

/** The dial's state: the selected mood, and the start inset of the row. */
@Stable
class MoodChipsState {
    var selected by mutableStateOf<Mood?>(null)
    var inset by mutableStateOf(16.dp)
    /** Bumped when the host restores a selection that should be scrolled into view. */
    var reveal by mutableStateOf(0)
}

/**
 * The chips' height: the kit's one chip height ([LumoraChipDefaults.Height]), so the filter and
 * tag chips that sit under the moods (Search) are the same height and the same fill.
 */
val MoodChipHeight: Dp get() = LumoraChipDefaults.Height

/**
 * How far a chip's glow would reach past it (the chips have no halo since 2026-10-29; kept for
 * hosts that leave room around the row).
 */
val MoodGlowReach: Dp = 10.dp

/**
 * The mood dial (docs/DESIGN_IDENTITY.md "As built" G.1) as M3E toggle buttons in one sideways row:
 * each mood's glyph in the mood's own colour (its art.glow on a dark container, art.deep on a light
 * one); the selected one fills with the mood's accent (its label in onAccent, B.4-checked in
 * ArtPalette) and its corners morph from the pill toward a rounded square (ToggleButton's shapes,
 * on the expressive spring), and a pressed chip dips a little ([lumoraPressScale]). No glow halo (it
 * read as a dark box). A tap on the selected mood
 * clears it ([onPick] null).
 *
 * [onPickForMe]: "Pick for me" stands first, in the page's main colour: the one chip that decides
 * instead of asking (ui/pick).
 */
@Composable
fun MoodChips(state: MoodChipsState, onPick: (Mood?) -> Unit, modifier: Modifier = Modifier, onPickForMe: (() -> Unit)? = null) {
    val list = rememberLazyListState()
    val moods = Mood.entries
    LaunchedEffect(state.reveal) {
        val s = state.selected ?: return@LaunchedEffect
        val visible = list.layoutInfo.visibleItemsInfo
        val at = s.ordinal + if (onPickForMe != null) 1 else 0
        val fully = visible.any { it.index == at && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset }
        if (!fully) list.scrollToItem(at)
    }
    val ctx = LocalContext.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    LazyRow(
        state = list,
        modifier = modifier.height(MoodChipHeight),
        contentPadding = PaddingValues(horizontal = state.inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onPickForMe != null) item(key = "pick") {
            val press = remember { MutableInteractionSource() }
            Button(
                onClick = onPickForMe,
                shapes = ButtonDefaults.shapesFor(MoodChipHeight),
                interactionSource = press,
                contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
                modifier = Modifier.height(MoodChipHeight).lumoraPressScale(press, LumoraPressScale.CHIP),
            ) {
                Icon(Icons.Rounded.Casino, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.pick_for_me), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        itemsIndexed(moods, key = { _, m -> m.key }) { i, m ->
            val on = state.selected == m
            val art = m.palette().art
            val name = stringResource(m.label)
            val a11y = ctx.getString(R.string.lumora_mood_a11y, name, i + 1, moods.size)
            val scheme = MaterialTheme.colorScheme
            val shapes = ToggleButtonDefaults.shapesFor(MoodChipHeight)
            val press = remember { MutableInteractionSource() }
            ToggleButton(
                checked = on,
                onCheckedChange = { checked -> onPick(if (checked) m else null) },
                shapes = shapes,
                interactionSource = press,
                colors = ToggleButtonDefaults.colors(
                    containerColor = scheme.surfaceContainerHigh,
                    contentColor = scheme.onSurface,
                    checkedContainerColor = Color(art.accent),
                    checkedContentColor = Color(art.onAccent),
                ),
                contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
                modifier = Modifier
                    .height(MoodChipHeight)
                    // A small dip on press (W4-MOTION); still no halo.
                    .lumoraPressScale(press, LumoraPressScale.CHIP)
                    // No halo on the chips (2026-10-29): the mood colour at a glow's strength over
                    // the dark page read as a dark brown box around the selected chip. Its own
                    // filled colour says "selected".
                    .semantics { contentDescription = a11y },
            ) {
                Icon(
                    painterResource(m.glyph),
                    contentDescription = null,
                    tint = if (on) Color(art.onAccent) else Color(if (dark) art.glow else art.deep),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(name, style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}
