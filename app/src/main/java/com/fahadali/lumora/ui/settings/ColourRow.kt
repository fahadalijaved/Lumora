@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.fahadali.lumora.ui.lumen.AppColour
import com.fahadali.lumora.ui.m3e.components.MorphShape
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.lumoraPressScale
import com.fahadali.lumora.ui.m3e.settings.settingsRowColors

/**
 * App colour as the colours themselves, on the page (it was a list in a sheet: three taps to see one): a tap wears it at once.
 * The one in use is lit and has grown M3E's nine sides; the others are plain discs.
 */
@Composable
internal fun ColourRow(
    title: String, value: String, all: List<Pair<AppColour.Choice, String>>, now: AppColour.Choice, living: Boolean,
    shapes: ListItemShapes, onPick: (AppColour.Choice) -> Unit,
) {
    SegmentedListItem(
        shapes = shapes,
        supportingContent = {
            Column {
                Text(value)
                Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    all.chunked(PER_LINE).forEach { line ->
                        Row(Modifier.fillMaxWidth()) {
                            line.forEach { (c, name) ->
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Swatch(c, name, c == now, living) { onPick(c) } }
                            }
                        }
                    }
                }
            }
        },
        colors = settingsRowColors(),
        content = { Text(title) },
    )
}

private const val PER_LINE = 4

@Composable
private fun Swatch(c: AppColour.Choice, name: String, on: Boolean, living: Boolean, onPick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val grown by animateFloatAsState(if (on) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "swatch")
    val own = c == AppColour.Choice.WATCHING
    val seed = if (own) cs.primary else Color(c.seed)
    // The titles' own: a walk through colours, the only disc of many.
    val fill = when {
        own && living -> Brush.sweepGradient(WALK)
        own -> Brush.linearGradient(listOf(cs.outline, cs.surfaceContainerHighest))
        else -> Brush.linearGradient(listOf(lerp(seed, Color.White, 0.25f), seed))
    }
    Box(
        Modifier
            .size(56.dp)
            .lumoraPressScale(press, 0.9f)
            .lumoraGlow(CircleShape, color = seed, rest = if (on) 0.9f else 0f, halo = 14.dp, rim = false)
            .clip(MorphShape(morph, grown.coerceIn(0f, 1f)))
            .background(fill)
            .selectable(selected = on, interactionSource = press, indication = null, role = Role.RadioButton, onClick = onPick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        val icon = if (on) Icons.Rounded.Check else if (own) (if (living) Icons.Rounded.AutoAwesome else Icons.Rounded.Contrast) else null
        if (icon != null) Icon(icon, contentDescription = null, tint = INK, modifier = Modifier.size(24.dp))
    }
}

/** Dark ink reads on every seed (they are all bright). */
private val INK = Color(0xFF1B1416)

private val WALK = (AppColour.Choice.entries.filter { it.seed != 0 }.map { Color(it.seed) }).let { it + it.first() }
