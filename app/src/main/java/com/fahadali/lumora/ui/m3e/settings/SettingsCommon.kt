@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.m3e.settings

import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

// Small parts shared by every settings page (Material 3 Expressive, Android 16 Settings look).

/**
 * Leading icon look: a plain 24dp Material Symbol, or (the main page's sections) one in a 40dp
 * tonal container. Every tonal icon on a page takes the SAME tone (the default, [Tone.PRIMARY]: the
 * page's own colour, the title's palette or graphite): one tile that alone took tertiary read as a
 * warning. [Tone] stays for a row that really is different (Playlists: the one in use is primary).
 */
enum class IconStyle { PLAIN, TONAL }

enum class Tone { PRIMARY, SECONDARY, TERTIARY }

/** The shapes of a list's section marks, one after the other: M3E's own, no two alike beside each other. */
private val MARK_SHAPES by lazy {
    listOf(
        MaterialShapes.Cookie9Sided, MaterialShapes.Flower, MaterialShapes.Sunny, MaterialShapes.Cookie4Sided,
        MaterialShapes.Gem, MaterialShapes.Clover8Leaf, MaterialShapes.Cookie7Sided,
    )
}

/**
 * The mark of section [index] of [count] (Settings' main list; the owner, 2026-12-25: "too much of compose is old style", of
 * seven equal brown discs). Each has an M3E shape of its own, lit in the page's colour, which walks from the scheme's primary to
 * its tertiary down the list: one light on the page, not a rainbow.
 */
@Composable
fun SectionMark(icon: ImageVector, index: Int, count: Int) {
    val cs = MaterialTheme.colorScheme
    val t = if (count > 1) index / (count - 1f) else 0f
    val fill = lerp(cs.primary, cs.tertiary, t)
    val shape = MARK_SHAPES[index % MARK_SHAPES.size].toShape()
    Box(
        Modifier
            .size(44.dp)
            .lumoraGlow(CircleShape, color = fill, rest = 0.45f, halo = 10.dp, rim = false)
            .clip(shape)
            .background(Brush.linearGradient(listOf(lerp(fill, Color.White, 0.18f), fill))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = lerp(cs.onPrimary, cs.onTertiary, t))
    }
}

@Composable
fun RowIcon(icon: ImageVector, style: IconStyle = IconStyle.PLAIN, tone: Tone = Tone.PRIMARY, tint: Color = Color.Unspecified) {
    if (style == IconStyle.TONAL) {
        val cs = MaterialTheme.colorScheme
        val (container, content) = when (tone) {
            Tone.PRIMARY -> cs.primaryContainer to cs.onPrimaryContainer
            Tone.SECONDARY -> cs.secondaryContainer to cs.onSecondaryContainer
            Tone.TERTIARY -> cs.tertiaryContainer to cs.onTertiaryContainer
        }
        Box(Modifier.size(40.dp).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = content)
        }
    } else {
        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = if (tint.isSpecified) tint else LocalContentColor.current)
    }
}

/**
 * A lit switch's track and thumb on [under]: the scheme's primary and onPrimary, but on a coloured card that primary
 * doesn't stand out from (a light scheme's primaryContainer can be nearly primary itself: M3E audit, 2026-12-24) that
 * card's own ink and the card.
 */
internal fun litSwitch(cs: androidx.compose.material3.ColorScheme, under: Color): Pair<Color, Color> {
    val lost = under == cs.primaryContainer &&
        com.fahadali.lumora.ui.m3e.wcagContrast(cs.primary.toArgb(), under.toArgb()) < 3.0
    return if (lost) cs.onPrimaryContainer to cs.primaryContainer else cs.primary to cs.onPrimary
}

/**
 * The trailing switch of a row (M3E: a check / close in the thumb). The row is the toggle target.
 * Disabled, it is the same switch faded: M3's own disabled checked thumb is the page's surface
 * colour, which on Lumora's near-black reads as a lone black dot on an invisible track. Here the
 * colours are opaque mixes of the row's card and the ink, so a disabled switch still shows its
 * track, its thumb and which way it is set. [under]: what it lies on when that isn't a row's card ([litSwitch]).
 */
@Composable
fun SettingsSwitch(checked: Boolean, enabled: Boolean = true, under: Color = Color.Unspecified, onCheckedChange: ((Boolean) -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val (track, thumb) = litSwitch(cs, under)
    val card = settingsCardColor()
    fun mix(c: Color, amount: Float) = lerp(card, c, amount)
    // The thumb's check / close is tinted here: left to the switch, the check came out near-black on
    // the dark checked thumb (round 3 critics). Checked: the track's own colour on the thumb.
    val checkedIcon = track
    val uncheckedIcon = cs.surfaceContainerHighest
    val disabledCheckedIcon = mix(cs.primary, 0.32f)
    val disabledUncheckedIcon = mix(cs.onSurface, 0.06f)
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = thumb,
            checkedTrackColor = track,
            checkedIconColor = checkedIcon,
            uncheckedIconColor = uncheckedIcon,
            disabledCheckedThumbColor = mix(cs.onSurface, 0.55f),
            disabledCheckedTrackColor = mix(cs.primary, 0.32f),
            disabledCheckedBorderColor = Color.Transparent,
            disabledCheckedIconColor = disabledCheckedIcon,
            disabledUncheckedThumbColor = mix(cs.onSurface, 0.38f),
            disabledUncheckedTrackColor = mix(cs.onSurface, 0.06f),
            disabledUncheckedBorderColor = mix(cs.onSurface, 0.24f),
            disabledUncheckedIconColor = disabledUncheckedIcon,
        ),
        thumbContent = {
            Icon(
                if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize),
                tint = when {
                    enabled && checked -> checkedIcon
                    enabled -> uncheckedIcon
                    checked -> disabledCheckedIcon
                    else -> disabledUncheckedIcon
                },
            )
        },
    )
}

/**
 * A card raised off the page, the ONE colour every settings card, row, switch and profile tile
 * takes ([settingsCardColor]).
 *
 * Dark: `surfaceBright` (tone 24 over the page's tone 6), the card lighter than the page.
 * Light (2026-12-21): `surfaceContainerLow`. M3's LIGHT scheme puts `surfaceBright` and `surface`
 * at the SAME tone (98), so "a card lighter than the page" is a no-op there: every row, the switch
 * behind its track and the profile tile came out the page's own white, and the page read as one
 * flat sheet with no cards on it at all (the owner, 2026-12-21: "the cards main is all white in
 * light mode"). M3's light rule is the other way round: a raised container is a step DOWN the
 * container ladder, not up. On a page wearing the title's light (deep ~tone 93) the same tone 96
 * card still reads above it, so one rule covers both pages.
 *
 * Not composable, so the contrast tests judge the colour a card really has (PlaylistWarningToneTest).
 */
fun settingsCardOf(cs: androidx.compose.material3.ColorScheme): Color =
    lerp(if (cs.surface.luminance() < 0.5f) cs.surfaceBright else cs.surfaceContainerLow, cs.primaryContainer, CARD_TINT)

/** How much of the page's own colour a card wears: bare surfaceBright read as a grey box on a lit page (2026-12-25). */
private const val CARD_TINT = 0.3f

/** [settingsCardOf] for the scheme in use. */
@Composable
fun settingsCardColor(): Color = settingsCardOf(MaterialTheme.colorScheme)

/** A settings row's colours: a card raised off the page ([settingsCardOf]). */
@Composable
fun settingsRowColors(container: Color = Color.Unspecified): ListItemColors {
    val color = if (container.isSpecified) container else settingsCardColor()
    return ListItemDefaults.segmentedColors(containerColor = color, disabledContainerColor = color)
}

/**
 * A leading picture (an addon's logo) in the same 40dp circle as a [RowIcon]'s tonal container, so
 * a list of pictures and icons lines up as one; [fallback] in the circle while there is none.
 */
@Composable
fun RowLogo(bitmap: ImageBitmap?, fallback: ImageVector) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(40.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, modifier = Modifier.size(40.dp), contentScale = ContentScale.Crop)
        } else {
            Icon(fallback, contentDescription = null, modifier = Modifier.size(24.dp), tint = cs.onPrimaryContainer)
        }
    }
}
