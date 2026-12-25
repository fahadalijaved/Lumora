@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.settings

import androidx.compose.material.icons.rounded.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.foundation.layout.heightIn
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
import com.fahadali.lumora.ui.m3e.components.lumoraPressScale
import com.materialkolor.hct.Hct

/**
 * A part of Settings: its symbol, its M3E shape and its colour, the same on its tile and on its own page (the owner,
 * 2026-12-25, of the grey list: "too much of compose is old style"; "ours looks so basic").
 */
enum class SettingsSection(val icon: ImageVector, private val step: Double) {
    SOURCES(Icons.Rounded.SwapHoriz, -20.0),
    APPEARANCE(Icons.Rounded.Palette, 20.0),
    PLAYBACK(Icons.Rounded.PlayCircle, 0.0),
    SUBTITLES(Icons.Rounded.ClosedCaption, -40.0),
    DOWNLOADS(Icons.Rounded.Download, -60.0),
    PARENTAL(Icons.Rounded.FamilyRestroom, 40.0),
    ABOUT(Icons.Rounded.Info, 60.0);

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

    /**
     * Its colours: the page's own [accent] (the film being watched), a [step] further round the wheel for each section, so the
     * seven are one family in that film's light and another film makes another page. Never a fixed set of colours.
     */
    fun colours(accent: Color, dark: Boolean): SectionColours {
        val page = Hct.fromInt(accent.copy(alpha = 1f).toArgb())
        val h = (page.hue + step + 360) % 360
        // A black-and-white film's page stays quiet.
        val k = (page.chroma / 32.0).coerceIn(0.25, 1.0)
        fun c(chroma: Double, tone: Double) = Color(Hct.from(h, chroma * k, tone).toInt())
        return if (dark) SectionColours(c(30.0, 22.0), c(18.0, 93.0), c(24.0, 82.0), c(52.0, 80.0), c(72.0, 62.0))
        else SectionColours(c(26.0, 90.0), c(40.0, 14.0), c(36.0, 30.0), c(56.0, 36.0), c(60.0, 60.0))
    }
}

/** A tile's plain [card], its title in [ink], its line in [quiet]; the mark in [mark]; [glow] seeds its page's scheme. */
@Immutable
class SectionColours(val card: Color, val ink: Color, val quiet: Color, val mark: Color, val glow: Color)

/** The part of Settings the page being composed belongs to; null: the main page, or a page elsewhere. */
val LocalSettingsSection = staticCompositionLocalOf<SettingsSection?> { null }

/** The colour all of Settings is built on; null outside it: the page's primary. */
val LocalSettingsAccent = androidx.compose.runtime.compositionLocalOf<Color?> { null }

@Composable
fun rememberSectionColours(section: SettingsSection): SectionColours {
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < 0.5f
    val accent = LocalSettingsAccent.current ?: cs.primary
    return remember(section, accent, dark) { section.colours(accent, dark) }
}

/** One section on the main page: its mark in its shape and what it holds, on a solid card with its shape faded into it. */
@Composable
fun SettingsTile(
    section: SettingsSection,
    title: String,
    line: String,
    modifier: Modifier = Modifier,
    minHeight: Dp = 132.dp,
    /** As tall as its line of tiles (never in a column of them: the first would take it all). */
    fill: Boolean = false,
    /** Two tiles tall: its faded shape is larger. */
    tall: Boolean = false,
    /** Half a line wide: its faded shape is in the top corner, beside the mark, where there are no words. */
    half: Boolean = false,
    /** Its page is open beside the list. */
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val c = rememberSectionColours(section)
    val card = MaterialTheme.shapes.extraLarge
    val shape = section.shape.toShape()
    val press = remember { MutableInteractionSource() }
    val turn = LocalSlowTurn.current
    Surface(
        onClick = onClick,
        interactionSource = press,
        shape = card,
        color = Color.Transparent,
        contentColor = c.ink,
        modifier = modifier
            .growsWith(section)
            .lumoraPressScale(press, 0.97f)
            // Solid colour and nothing else (the owner, 2026-12-25, of a halo behind each: "too much glow. Simple would be nice").
            .background(c.card, card)
            .then(if (selected) Modifier.border(2.dp, c.mark, card) else Modifier)
            .semantics { this.selected = selected },
    ) {
        Box {
            // Its shape again, large and faded into the card: flat, no outline, no shine. In a box of the tile's own size, so it
            // never makes the tile taller.
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .align(if (half) Alignment.TopEnd else Alignment.BottomEnd)
                        .offset(x = if (tall) 64.dp else if (half) 34.dp else 36.dp, y = if (tall) (-56).dp else if (half) (-34).dp else 40.dp)
                        .requiredSize(if (tall) 200.dp else if (half) 124.dp else 140.dp)
                        .graphicsLayer { rotationZ = turn() }
                        .clip(shape)
                        .background(c.mark.copy(alpha = FADED)),
                )
                // Its symbol, upright in the turning shape, as if cut out of it.
                Box(
                    Modifier
                        .align(if (half) Alignment.TopEnd else Alignment.BottomEnd)
                        .offset(x = if (tall) 64.dp else if (half) 34.dp else 36.dp, y = if (tall) (-56).dp else if (half) (-34).dp else 40.dp)
                        .requiredSize(if (tall) 200.dp else if (half) 124.dp else 140.dp),
                    contentAlignment = Alignment.Center,
                ) { Icon(section.icon, contentDescription = null, tint = c.card.copy(alpha = 0.75f), modifier = Modifier.size(if (tall) 92.dp else if (half) 48.dp else 60.dp)) }
            }
            Column(Modifier.fillMaxWidth().then(if (fill) Modifier.fillMaxHeight() else Modifier).heightIn(min = minHeight).padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Box(
                    Modifier.size(44.dp).clip(shape).background(c.mark.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(section.icon, contentDescription = null, tint = c.mark, modifier = Modifier.size(24.dp))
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
    // Taken from outside this theme: inside it, primary is the section's own.
    val accent = LocalSettingsAccent.current ?: cs.primary
    val seed = section?.let { remember(it, accent, dark) { it.colours(accent, dark).glow } }
    val scheme = if (seed == null) cs else remember(seed, dark) { LumoraSchemes.scheme(LumoraSchemes.keyFor(seed, dark)) }
    CompositionLocalProvider(LocalLumoraGlow provides (seed ?: LocalLumoraGlow.current), LocalSettingsAccent provides if (seed == null) LocalSettingsAccent.current else accent) {
        MaterialExpressiveTheme(colorScheme = scheme, content = content)
    }
}

/** Behind a section page's title: its card's colour and its faded shape, going as the title folds ([fold] 0 to 1). */
@Composable
internal fun BoxScope.SectionBackdrop(section: SettingsSection?, fold: () -> Float) {
    val turn = LocalSlowTurn.current
    // The main page (null): a gear, in the film's own colour (Playback's, no step from it).
    val c = rememberSectionColours(section ?: SettingsSection.PLAYBACK)
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = 1f - fold() }
            .drawBehind {
                drawRect(Brush.verticalGradient(listOf(c.card, c.card.copy(alpha = 0f)), endY = 260.dp.toPx()), size = size.copy(height = 260.dp.toPx()))
            },
    )
    Box(
        Modifier
            .align(Alignment.TopEnd)
            .offset(x = 72.dp, y = (-64).dp)
            .size(248.dp)
            .graphicsLayer {
                val f = fold()
                alpha = 1f - f
                rotationZ = f * 40f + turn()
            }
            .clip((section?.shape ?: MaterialShapes.Cookie12Sided).toShape())
            .background(c.mark.copy(alpha = FADED)),
    )
    Box(
        Modifier.align(Alignment.TopEnd).offset(x = 72.dp, y = (-64).dp).size(248.dp).graphicsLayer { alpha = 1f - fold() },
        contentAlignment = Alignment.Center,
    ) { Icon(section?.icon ?: Icons.Rounded.Settings, contentDescription = null, tint = c.card.copy(alpha = 0.75f), modifier = Modifier.size(84.dp)) }
}

/** How much of the large shape shows. */
private const val FADED = 0.13f
