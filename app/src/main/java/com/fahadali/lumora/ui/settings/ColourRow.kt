@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.border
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
            // Under the scallops too: a circle's halo alone left dark nicks between them.
            .then(if (on) Modifier.background(seed.copy(alpha = 0.4f), CircleShape) else Modifier)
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

/** The theme as small screens, each wearing what it stands for; System is half and half. The one in use is framed and lit. */
@Composable
internal fun ThemeRow(title: String, all: List<Pair<String, String>>, now: String?, shapes: ListItemShapes, onPick: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    SegmentedListItem(
        shapes = shapes,
        supportingContent = {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                all.forEach { (name, value) ->
                    val on = value == now
                    val press = remember(value) { MutableInteractionSource() }
                    val frame = MaterialTheme.shapes.large
                    Column(
                        Modifier
                            .weight(1f)
                            .lumoraPressScale(press, 0.95f)
                            .selectable(selected = on, interactionSource = press, indication = null, role = Role.RadioButton) { if (!on) onPick(value) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .widthIn(max = 96.dp)
                                .fillMaxWidth()
                                .height(112.dp)
                                .lumoraGlow(frame, rest = if (on) 0.8f else 0f, halo = 12.dp, rim = false)
                                .border(if (on) 3.dp else 1.dp, if (on) cs.primary else cs.outlineVariant, frame)
                                .clip(frame),
                        ) {
                            Row(Modifier.fillMaxSize()) {
                                if (value != "DARK") MiniScreen(false, Modifier.weight(1f))
                                if (value != "LIGHT") MiniScreen(true, Modifier.weight(1f))
                            }
                            if (on) Icon(
                                Icons.Rounded.Check, contentDescription = null, tint = cs.onPrimary,
                                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(20.dp).clip(CircleShape).background(cs.primary).padding(3.dp),
                            )
                        }
                        Text(name, style = MaterialTheme.typography.labelLarge, color = if (on) cs.primary else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        colors = settingsRowColors(),
        content = { Text(title) },
    )
}

/** Lumora in little: the big card, a row of posters, the bar. */
@Composable
private fun MiniScreen(dark: Boolean, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val page = if (dark) Color(0xFF14100F) else Color(0xFFF7F1EC)
    val block = if (dark) Color(0xFF3B3431) else Color(0xFFDDD3CB)
    Column(modifier.fillMaxSize().background(page).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(8.dp)).background(Brush.verticalGradient(listOf(lerp(accent, page, 0.25f), block))))
        Row(Modifier.fillMaxWidth().height(20.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(2) { Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(4.dp)).background(block)) }
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(lerp(accent, page, 0.4f)))
    }
}
