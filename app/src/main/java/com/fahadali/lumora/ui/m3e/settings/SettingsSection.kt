@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.settings

import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow
import com.fahadali.lumora.ui.m3e.LumoraSchemes
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.lumoraPressScale
import com.materialkolor.hct.Hct

/**
 * A part of Settings: its symbol, its M3E shape and its colour, the same on its tile and on its own page (the owner,
 * 2026-12-25, of the grey list: "too much of compose is old style"; "ours looks so basic").
 */
enum class SettingsSection(val icon: ImageVector, private val hue: Double) {
    SOURCES(Icons.Rounded.SwapHoriz, 255.0),
    APPEARANCE(Icons.Rounded.Palette, 315.0),
    PLAYBACK(Icons.Rounded.PlayCircle, 30.0),
    SUBTITLES(Icons.Rounded.ClosedCaption, 195.0),
    DOWNLOADS(Icons.Rounded.Download, 150.0),
    PARENTAL(Icons.Rounded.FamilyRestroom, 350.0),
    ABOUT(Icons.Rounded.Info, 75.0);

    val shape: RoundedPolygon
        get() = when (this) {
            SOURCES -> MaterialShapes.Cookie9Sided
            APPEARANCE -> MaterialShapes.Flower
            PLAYBACK -> MaterialShapes.Sunny
            SUBTITLES -> MaterialShapes.Clover4Leaf
            DOWNLOADS -> MaterialShapes.Cookie7Sided
            PARENTAL -> MaterialShapes.Gem
            ABOUT -> MaterialShapes.Clover8Leaf
        }

    /** Its colours, a little towards the page's own [accent], so the seven belong to one page. */
    fun colours(accent: Color, dark: Boolean): SectionColours {
        val page = Hct.fromInt(accent.copy(alpha = 1f).toArgb())
        val h = if (page.chroma < 8) hue else {
            val away = ((page.hue - hue + 540) % 360) - 180
            (hue + away.coerceIn(-LEAN, LEAN) + 360) % 360
        }
        fun c(chroma: Double, tone: Double) = Color(Hct.from(h, chroma, tone).toInt())
        return if (dark) SectionColours(c(36.0, 19.0), c(26.0, 9.0), c(18.0, 93.0), c(24.0, 82.0), c(56.0, 80.0), c(40.0, 18.0), c(72.0, 62.0))
        else SectionColours(c(30.0, 89.0), c(20.0, 94.0), c(40.0, 14.0), c(36.0, 30.0), c(56.0, 42.0), c(6.0, 99.0), c(60.0, 60.0))
    }

    private companion object {
        const val LEAN = 14.0
    }
}

/** A tile from [top] to [bottom], its title in [ink], its line in [quiet]; the mark [mark] under [onMark]; its light [glow]. */
@Immutable
class SectionColours(val top: Color, val bottom: Color, val ink: Color, val quiet: Color, val mark: Color, val onMark: Color, val glow: Color)

/** The part of Settings the page being composed belongs to; null: the main page, or a page elsewhere. */
val LocalSettingsSection = staticCompositionLocalOf<SettingsSection?> { null }

@Composable
fun rememberSectionColours(section: SettingsSection): SectionColours {
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < 0.5f
    return remember(section, cs.primary, dark) { section.colours(cs.primary, dark) }
}

/** One section on the main page: its mark in its shape, the same shape large and faint in the corner, what it holds. */
@Composable
fun SettingsTile(
    section: SettingsSection,
    title: String,
    line: String,
    modifier: Modifier = Modifier,
    minHeight: Dp = 132.dp,
    /** As tall as its line of tiles (never in a column of them: the first would take it all). */
    fill: Boolean = false,
    /** Two tiles tall: its shape is as large as the room it has. */
    tall: Boolean = false,
    /** Half a line wide: its shape sits in the top corner, beside the mark, so its edge never runs through the words. */
    half: Boolean = false,
    /** Its page is open beside the list. */
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val c = rememberSectionColours(section)
    val card = MaterialTheme.shapes.extraLarge
    val shape = section.shape.toShape()
    val press = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = press,
        shape = card,
        color = Color.Transparent,
        contentColor = c.ink,
        modifier = modifier
            .lumoraPressScale(press, 0.97f)
            // Light, not paint (the owner, 2026-12-25: "ours should have glowiness to these things"): dark glass lit from its
            // mark, a lit edge and a halo at rest, full when pressed or open.
            .lumoraGlow(card, interaction = press, selected = selected, color = c.glow, rest = TILE_REST)
            .background(Brush.linearGradient(listOf(c.top, c.bottom)), card)
            .clip(card)
            .drawBehind {
                val at = Offset(38.dp.toPx(), 38.dp.toPx())
                drawRect(Brush.radialGradient(0f to c.glow.copy(alpha = 0.55f), 0.45f to c.glow.copy(alpha = 0.18f), 1f to c.glow.copy(alpha = 0f), center = at, radius = 220.dp.toPx()))
            }
            .border(1.dp, Brush.linearGradient(listOf(c.mark.copy(alpha = 0.7f), c.mark.copy(alpha = 0.12f))), card)
            .semantics { this.selected = selected },
    ) {
        Box {
            // In a box of the tile's own size: it never makes the tile taller.
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .align(if (half) Alignment.TopEnd else Alignment.BottomEnd)
                        .offset(x = if (tall) 72.dp else if (half) 42.dp else 34.dp, y = if (tall) (-64).dp else if (half) (-46).dp else 38.dp)
                        .requiredSize(if (tall) 196.dp else if (half) 116.dp else 132.dp)
                        .litShape(shape, c),
                )
            }
            Column(Modifier.fillMaxWidth().then(if (fill) Modifier.fillMaxHeight() else Modifier).heightIn(min = minHeight).padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Box(
                    Modifier.size(44.dp).lumoraGlow(CircleShape, color = c.glow, rest = 0.9f, halo = 16.dp, rim = false).clip(shape).background(c.mark),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(section.icon, contentDescription = null, tint = c.onMark, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.padding(top = 12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(line, style = MaterialTheme.typography.bodySmall, color = c.quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * A section's page wears the section's colour whole: cards, switches, glow (a purple header over brown cards was two pages in
 * one). Outside Settings' sections: the page's own scheme.
 */
@Composable
internal fun SectionTheme(content: @Composable () -> Unit) {
    val section = LocalSettingsSection.current
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < 0.5f
    val seed = section?.let { remember(it, dark) { it.colours(Color.Gray, dark).glow } }
    val scheme = if (seed == null) cs else remember(seed, dark) { LumoraSchemes.scheme(LumoraSchemes.keyFor(seed, dark)) }
    CompositionLocalProvider(LocalLumoraGlow provides (seed ?: LocalLumoraGlow.current)) {
        MaterialExpressiveTheme(colorScheme = scheme, content = content)
    }
}

/** Behind a section page's title: its shape, large, off the top corner, going as the title folds ([fold] 0 to 1). */
@Composable
internal fun BoxScope.SectionBackdrop(section: SettingsSection, fold: () -> Float) {
    val c = rememberSectionColours(section)
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = 1f - fold() }
            .drawBehind {
                val at = Offset(size.width - 60.dp.toPx(), 100.dp.toPx())
                drawRect(Brush.verticalGradient(0f to c.top, 0.4f to c.top.copy(alpha = 0f)))
                drawCircle(Brush.radialGradient(0f to c.glow.copy(alpha = 0.5f), 0.5f to c.glow.copy(alpha = 0.16f), 1f to c.glow.copy(alpha = 0f), center = at, radius = 380.dp.toPx()), 380.dp.toPx(), at)
            },
    )
    Box(
        Modifier
            .align(Alignment.TopEnd)
            .offset(x = 84.dp, y = (-56).dp)
            .size(248.dp)
            .graphicsLayer {
                val f = fold()
                alpha = 1f - f
                rotationZ = f * 40f
            }
            .litShape(section.shape.toShape(), c, edge = 0.4f),
    )
}

/** A large faint shape as a light: brighter inside, a thin lit edge. */
private fun Modifier.litShape(shape: Shape, c: SectionColours, edge: Float = 0.75f): Modifier = this
    .clip(shape)
    .background(Brush.linearGradient(listOf(c.mark.copy(alpha = 0.3f), c.mark.copy(alpha = 0.05f))))
    .border(1.5.dp, Brush.linearGradient(listOf(c.mark.copy(alpha = edge), c.mark.copy(alpha = edge / 5))), shape)

/** A tile's halo at rest. */
private const val TILE_REST = 0.5f
