package com.fahadali.lumora.ui.main

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.fahadali.lumora.ui.m3e.LumoraSchemes
import com.materialkolor.hct.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The first-launch source badges exactly as SourceChooser draws them ([SourceBadge.of] on the
 * chooser's scheme, on a [sourceCardColor] card), over the schemes the chooser can have (LumoraTheme
 * dark, Content: Lumora's own amber seed with no title, any title's accent otherwise), the very
 * schemes LumoraTheme wears (LumoraSchemes: its fixes applied once per scheme). W4-FIRSTRUN: the
 * two badges must read as two COLOURS (not only two shapes), be built alike (same tones), and each
 * keep its glyph and its edge legible on the card.
 */
class SourceBadgeContrastTest {

    private fun lum(argb: Int): Double {
        fun ch(c: Int): Double { val s = c / 255.0; return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(argb shr 16 and 0xFF) + 0.7152 * ch(argb shr 8 and 0xFF) + 0.0722 * ch(argb and 0xFF)
    }

    private fun contrast(a: Color, b: Color): Double {
        val x = lum(a.copy(alpha = 1f).toArgb()); val y = lum(b.copy(alpha = 1f).toArgb())
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    private fun hct(c: Color) = Hct.fromInt(c.copy(alpha = 1f).toArgb())

    /** The scheme as LumoraTheme (dark, a fixed seed) gives it to its content. */
    private fun scheme(seed: Color): ColorScheme = LumoraSchemes.scheme(seed, dark = true)

    private val schemes: List<ColorScheme> = buildList {
        add(scheme(LumoraBrand.Seed))
        for (hue in 0 until 360 step 10) for (chroma in listOf(4.0, 12.0, 40.0, 80.0)) {
            add(scheme(Color(Hct.from(hue.toDouble(), chroma, 60.0).toInt())))
        }
    }

    @Test fun badgesReadOnTheirCards() {
        for (cs in schemes) for (stremio in listOf(false, true)) {
            val b = SourceBadge.of(cs, stremio)
            val card = sourceCardColor(cs)
            val name = if (stremio) "Stremio" else "IPTV"
            assertTrue("$name glyph on badge ${contrast(b.onContainer, b.container)}:1", contrast(b.onContainer, b.container) >= 7.0)
            assertTrue("$name rim vs card ${contrast(b.rim, card)}:1", contrast(b.rim, card) >= 3.0)
            assertTrue("$name glyph vs card ${contrast(b.onContainer, card)}:1", contrast(b.onContainer, card) >= 4.5)
            assertTrue("$name badge is a dark container (tone ${hct(b.container).tone})", hct(b.container).tone <= 36.0)
        }
    }

    /** The owner's complaint: two badges that look alike. Different hues in every scheme. */
    @Test fun badgesAreTwoColoursInEveryScheme() {
        for (cs in schemes) {
            val iptv = hct(SourceBadge.of(cs, false).container)
            val stremio = hct(SourceBadge.of(cs, true).container)
            val gap = SourceBadge.hueGap(iptv.hue, stremio.hue)
            // A little slack: the tone-30 gamut can shift a hue by a few degrees.
            assertTrue("badge hues ${iptv.hue} / ${stremio.hue} only $gap apart", gap >= SourceBadge.MIN_HUE_GAP - 10.0)
            assertTrue("badges are coloured (chroma ${iptv.chroma} / ${stremio.chroma})", iptv.chroma >= 20.0 && stremio.chroma >= 20.0)
        }
    }

    /** Both badges are built the same way: the same tones, so only the hue (and shape) differs. */
    @Test fun badgesAreBuiltAlike() {
        for (cs in schemes) {
            val a = SourceBadge.of(cs, false); val b = SourceBadge.of(cs, true)
            assertEquals(hct(a.container).tone, hct(b.container).tone, 1.5)
            assertEquals(hct(a.onContainer).tone, hct(b.onContainer).tone, 1.5)
            assertEquals(hct(a.rim).tone, hct(b.rim).tone, 1.5)
        }
    }

    @Test fun stremioHueTurnsAwayOnlyWhenTooClose() {
        assertEquals(200.0, SourceBadge.stremioHue(60.0, 200.0), 0.0)
        val turned = SourceBadge.stremioHue(60.0, 80.0)
        assertTrue(SourceBadge.hueGap(60.0, turned) >= SourceBadge.MIN_HUE_GAP)
        assertTrue(abs(SourceBadge.hueGap(350.0, 10.0) - 20.0) < 1e-9)
    }

    /** With no title (Lumora's amber), neither badge is One UI's blue or purple. */
    @Test fun noBlueOrPurpleOnLumorasOwnSeed() {
        val cs = scheme(LumoraBrand.Seed)
        for (stremio in listOf(false, true)) {
            val b = SourceBadge.of(cs, stremio)
            for (c in listOf(b.container, b.rim)) {
                val h = hct(c)
                assertTrue("badge hue ${h.hue} (chroma ${h.chroma}) is not blue / purple", h.chroma < 16 || h.hue !in 230.0..330.0)
            }
        }
    }
}
