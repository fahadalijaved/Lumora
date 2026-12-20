@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.tv.kit

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.m3e.components.LumoraChipDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraPressScale
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.lumoraPressScale

/** The TV chips' sizes. */
object TvChipDefaults {
    /** A chip's height on the TV: the TV labelLarge (18sp) with room around it. */
    val Height: Dp = 44.dp

    /** A chip's glyph (a pin, a tick, an error mark, a small loading indicator). */
    val IconSize: Dp = 20.dp
}

/**
 * The TV's filter chip (seasons, addon tabs, sorts, genres, the player's filters): the phone kit's
 * [LumoraFilterChip] (tonal, NEVER outlined; selected = the kit's one "in use" tonal accent with a
 * tick; the corners squish and the chip dips on press), [TvChipDefaults.Height] tall, round ([pill]),
 * with the TV focus: the chip's own [interactionSource] drives the lift ([TvLiftKind.BUTTON]) and a
 * [TvGlow.PILL] halo, both on focus only. No halo at rest, selected or not (a resting halo read as a
 * dark box around a selected mood-like chip).
 *
 * [leadingContent]: something other than a glyph before the label (a small loading indicator while
 * an addon answers, TvLoading); it wins over [leadingIcon]. Same look, same colours: the chip is
 * then M3's FilterChip in LumoraChipDefaults' colours with the kit's press dip, because the phone
 * chip only takes a glyph.
 *
 * [modifier] goes on the chip itself (a focusRequester, a testTag or a key handler reach it). No 48dp
 * touch box around it (a remote has no touch targets): the halo hugs the visible chip.
 */
@Composable
fun TvFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    dropDown: Boolean = false,
    enabled: Boolean = true,
    pill: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val shapes = if (pill) FilterChipDefaults.shapes().copy(shape = CircleShape, selectedShape = CircleShape) else FilterChipDefaults.shapes()
    val glowShape: Shape = if (pill) CircleShape else shapes.shape
    val focusLook = modifier
        .tvLift(TvLiftKind.BUTTON, src)
        .lumoraGlow(glowShape, src, halo = TvGlow.PILL, rim = false)
        .height(TvChipDefaults.Height)
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        if (leadingContent == null) {
            LumoraFilterChip(
                selected = selected,
                onClick = onClick,
                label = label,
                modifier = focusLook,
                leadingIcon = leadingIcon,
                dropDown = dropDown,
                enabled = enabled,
                interactionSource = src,
                pill = pill,
            )
        } else {
            FilterChip(
                selected = selected,
                onClick = onClick,
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                shapes = shapes,
                modifier = focusLook.lumoraPressScale(src, LumoraPressScale.CHIP),
                enabled = enabled,
                leadingIcon = leadingContent,
                trailingIcon = if (dropDown) {
                    { Icon(LumoraIcons.dropDown, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                } else {
                    null
                },
                colors = LumoraChipDefaults.colors(),
                border = null,
                interactionSource = src,
            )
        }
    }
}
