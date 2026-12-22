package com.fahadali.lumora.ui.m3e.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.fahadali.lumora.ui.m3e.LumoraSchemes
import com.fahadali.lumora.ui.m3e.components.barBand
import com.materialkolor.hct.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The two rules light mode broke when it landed (2026-12-20, Josh's PR #36), each found on the
 * owner's Fold the next day and fixed on 2026-12-21.
 *
 * Both were invisible in dark mode, which is why neither showed before: M3's DARK scheme happens to
 * make the wrong answer look right, and the light one does not.
 */
class LightModeLookTest {

    private fun tone(c: Color) = Hct.fromInt(c.copy(alpha = 1f).toArgb()).tone

    /** Light and dark Lumora schemes, with a title colour and without. */
    private fun schemes(): List<Pair<String, androidx.compose.material3.ColorScheme>> = buildList {
        for (dark in listOf(true, false)) {
            add("lumora light seed, dark=$dark" to LumoraSchemes.scheme(LumoraSchemes.lightKey(dark)))
            add("graphite, dark=$dark" to LumoraSchemes.scheme(LumoraSchemes.neutralKey(dark)))
            for (hue in 0 until 360 step 60) {
                add("hue $hue, dark=$dark" to LumoraSchemes.scheme(Color(Hct.from(hue.toDouble(), 40.0, 60.0).toInt()), dark))
            }
        }
    }

    /**
     * A settings card reads as a card. M3's LIGHT scheme puts surfaceBright at the SAME tone as
     * surface (98), so the old `cs.surfaceBright` card was the page's own colour there: the rows,
     * the switches and the profile tile all vanished into one flat white sheet.
     */
    @Test fun aCardIsAStepOffThePageInBothThemes() {
        for ((what, cs) in schemes()) {
            val gap = abs(tone(settingsCardOf(cs)) - tone(cs.surface))
            assertTrue(
                "$what: card ${tone(settingsCardOf(cs))} vs page ${tone(cs.surface)} (gap $gap)",
                gap >= 1.5,
            )
        }
    }

    /** Whatever the theme, the card still carries the page's ink at reading contrast. */
    @Test fun inkReadsOnTheCard() {
        for ((what, cs) in schemes()) {
            val ratio = com.fahadali.lumora.ui.m3e.wcagContrast(
                cs.onSurface.copy(alpha = 1f).toArgb(),
                settingsCardOf(cs).copy(alpha = 1f).toArgb(),
            )
            assertTrue("$what: onSurface on the card is %.2f:1".format(ratio), ratio >= 4.5)
        }
    }

    /**
     * A clear band fades its OWN colour in. Compose's Color.Transparent is transparent BLACK, so
     * lerping from it carried the header's band through a dark mix on its way in: invisible on the
     * near-black page, a grey wash flashing across the header in light mode.
     */
    @Test fun aClearBandFadesOnlyItsAlpha() {
        val band = Color(0xFFF2EEEB)
        for (f in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val c = barBand(Color.Transparent, band, f)
            assertEquals("alpha at $f", f, c.alpha, 0.004f)
            assertEquals("red at $f", band.red, c.red, 0.004f)
            assertEquals("green at $f", band.green, c.green, 0.004f)
            assertEquals("blue at $f", band.blue, c.blue, 0.004f)
        }
    }

    /** Two opaque ends still cross-fade as they always did: the ends are the ends, the middle between them. */
    @Test fun twoOpaqueEndsStillLerp() {
        val a = Color(0xFF101010)
        val b = Color(0xFFF0F0F0)
        assertEquals("start", a.red, barBand(a, b, 0f).red, 0.004f)
        assertEquals("end", b.red, barBand(a, b, 1f).red, 0.004f)
        val mid = barBand(a, b, 0.5f)
        assertTrue("middle ${mid.red} between ${a.red} and ${b.red}", mid.red > a.red && mid.red < b.red)
        assertEquals("opaque throughout", 1f, mid.alpha, 0.004f)
    }

    /** A selected chip's tick shows on the chip: pale amber on pale amber was no tick (2026-12-22). */
    @Test fun aChipsTickShowsOnItsFill() {
        val chips = com.fahadali.lumora.ui.m3e.components.LumoraChipDefaults
        for (hue in 0 until 360 step 30) for (tone in 10..90 step 10) for (fill in 10..95 step 5) {
            val accent = Color(Hct.from(hue.toDouble(), 48.0, tone.toDouble()).toInt())
            val on = Color(Hct.from(hue.toDouble(), 24.0, fill.toDouble()).toInt())
            val label = if (fill > 55) Color(0xFF1B1714) else Color.White
            val tick = chips.tickInk(accent, on, label)
            assertTrue("hue $hue tone $tone on $fill", chips.contrast(tick, on) >= 3f)
            if (chips.contrast(accent, on) >= 3f) assertEquals("the accent while it shows", accent, tick)
        }
    }

    /** The hero's lit dash shows on the page, also for a black-and-white title. */
    @Test fun theLitDashShowsOnThePage() {
        for ((what, cs) in schemes()) {
            val dash = com.fahadali.lumora.ui.m3e.components.heroDashInk(cs.primary, cs.surface, cs.onSurface)
            val ratio = com.fahadali.lumora.ui.m3e.wcagContrast(dash.toArgb(), cs.surface.toArgb())
            assertTrue("$what: the lit dash is %.2f:1".format(ratio), ratio >= 3.0)
        }
        val silver = Color(0xFFC9C6C4)
        assertEquals("on a light page: the ink", Color.Black, com.fahadali.lumora.ui.m3e.components.heroDashInk(silver, Color(0xFFF3E6DB), Color.Black))
        assertEquals("on a dark one: white", Color.White, com.fahadali.lumora.ui.m3e.components.heroDashInk(silver, Color(0xFF14100D), Color(0xFFE8E0D8)))
    }

    /** A white logo sits on a dark plate and a dark one on a light plate, in both themes. */
    @Test fun aChannelsLogoShowsOnItsPlate() {
        for ((what, cs) in schemes()) {
            val p = com.fahadali.lumora.ui.m3e.components.plateColors(cs)
            assertTrue("$what: a light logo's plate is dark (${tone(p.dark)})", tone(p.dark) <= 35.0)
            assertTrue("$what: a dark logo's plate is light (${tone(p.light)})", tone(p.light) >= 80.0)
        }
    }

    /** What is left of a seek bar can be told from the page. */
    @Test fun theRestOfTheSeekBarShows() {
        for ((what, cs) in schemes()) {
            val rest = com.fahadali.lumora.ui.m3e.components.seekRest(cs.surface, cs.onSurface)
            fun over(c: Color) = androidx.compose.ui.graphics.lerp(cs.surface, c.copy(alpha = 1f), c.alpha)
            val track = com.fahadali.lumora.ui.m3e.wcagContrast(over(rest.track).toArgb(), cs.surface.toArgb())
            assertTrue("$what: the track is %.2f:1".format(track), track >= 1.4)
            val buffered = com.fahadali.lumora.ui.m3e.wcagContrast(over(rest.buffered).toArgb(), over(rest.track).toArgb())
            assertTrue("$what: buffered over it is %.2f:1".format(buffered), buffered >= 1.2)
        }
    }

    /** A light page never wears the graphite: its grey buttons read as switched off on the warm page. */
    @Test fun aLightPageIsNeverGraphite() {
        for (key in listOf(LumoraSchemes.neutralKey(), LumoraSchemes.keyFor(Color(0xFFC9C6C4)))) {
            val cs = LumoraSchemes.lightScheme(key)
            assertTrue("a colour of its own", !LumoraSchemes.isNeutralAccent(cs.primary))
            assertTrue("and light", tone(cs.surface) > 90.0)
        }
        val blue = LumoraSchemes.keyFor(Color(0xFF3F6FD8))
        assertEquals("a title's own colour stays", LumoraSchemes.scheme(blue.copy(dark = false)).primary, LumoraSchemes.lightScheme(blue).primary)
    }

    /** A chip that isn't picked is still a chip, on a page in a title's colour too. */
    @Test fun anUnpickedChipStandsOffThePage() {
        val chips = com.fahadali.lumora.ui.m3e.components.LumoraChipDefaults
        for ((what, cs) in schemes()) {
            if (tone(cs.surface) < 50) continue
            val fill = chips.restFill(cs)
            for (hue in 0 until 360 step 45) {
                val page = Color(Hct.from(hue.toDouble(), 14.0, 93.0).toInt())
                val ratio = com.fahadali.lumora.ui.m3e.wcagContrast(androidx.compose.ui.graphics.lerp(page, fill.copy(alpha = 1f), fill.alpha).toArgb(), page.toArgb())
                assertTrue("$what on hue $hue: %.2f:1".format(ratio), ratio >= 1.12)
            }
        }
    }
}
