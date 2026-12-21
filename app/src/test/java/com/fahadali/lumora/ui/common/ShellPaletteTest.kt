package com.fahadali.lumora.ui.common

import com.fahadali.lumora.ui.lumen.ArtPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * The shell's monochrome colours (docs/DESIGN_ONE_SYSTEM.md 1 and 4, [ShellPalette]): one ink (white
 * in dark mode, #0E0E12 in light) at the spec's strengths, no palette colour on any control; the
 * floating bottom bar's surface is the page's deep colour raised a step, opaque, and both the
 * selected and the resting tab read on it, for real palettes (the Lumen engine's) and the plain
 * pages.
 */
class ShellPaletteTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    // Plain pages (docs 3.4): the bar with Living art off.
    private val pageLight = 0xFFF3F3F5.toInt()
    private val pageDark = 0xFF010102.toInt()

    private fun reads(ink: Int, bg: Int, what: String, min: Double = ShellInk.MIN_CONTRAST) {
        val c = ShellInk.contrast(ink, bg)
        assertTrue("$what: %.2f:1 is under %.1f:1".format(c, min), c >= min)
    }

    @Test fun theInkIsWhiteOrNearBlack() {
        assertEquals(0xFFFFFFFF.toInt(), ShellPalette.ink(night = true))
        assertEquals(0xFF0E0E12.toInt(), ShellPalette.ink(night = false))
        assertEquals(ShellPalette.ink(true), ShellPalette.tabSelected(true))
        assertEquals(ShellPalette.ink(false), ShellPalette.tabSelected(false))
    }

    @Test fun theStrengthsAreTheSpecs() {
        assertEquals(0.70f, ShellPalette.SECONDARY, 0f)
        assertEquals(0.50f, ShellPalette.TERTIARY, 0f)
        assertEquals(0.12f, ShellPalette.FILL, 0f)
        assertEquals(0.20f, ShellPalette.FILL_PRESSED, 0f)
        assertEquals(0.10f, ShellPalette.HAIRLINE, 0f)
        assertEquals(0.60f, ShellPalette.TAB_REST, 0f)
        assertEquals(0xB3FFFFFF.toInt(), ShellPalette.secondary(night = true))
        assertEquals(0x1AFFFFFF, ShellPalette.hairline(night = true))
        assertEquals(0x990E0E12.toInt(), ShellPalette.tabRest(night = false))
    }

    @Test fun theSearchFieldIsAPlainFill() {
        assertEquals("white 12% in dark mode", 0x1FFFFFFF, ShellPalette.fieldFill(night = true))
        assertEquals("black 6% in light mode", 0x0F000000, ShellPalette.fieldFill(night = false))
    }

    @Test fun everyShellColourIsTheInkAndNothingElse() {
        for (night in listOf(true, false)) {
            val rgb = ShellPalette.ink(night) and 0xFFFFFF
            for (c in listOf(
                ShellPalette.secondary(night), ShellPalette.tertiary(night), ShellPalette.fill(night),
                ShellPalette.fillPressed(night), ShellPalette.hairline(night), ShellPalette.tabRest(night),
                ShellPalette.floatOutline(night),
            )) assertEquals("night=$night ${Integer.toHexString(c)}", rgb, c and 0xFFFFFF)
        }
    }

    @Test fun theBarIsRaisedOffThePageAndOpaque() {
        for (night in listOf(true, false)) for (deep in listOf(if (night) pageDark else pageLight, if (night) black else 0xFFE6D8C8.toInt())) {
            val fill = ShellPalette.floatFill(deep, night)
            assertEquals("opaque: nothing of the page shows through the names", 0xFF, fill ushr 24)
            assertTrue("night=$night ${Integer.toHexString(deep)}: lighter than its page", ShellInk.luminance(fill) > ShellInk.luminance(deep))
        }
        assertEquals("a see-through deep is made opaque", ShellPalette.floatFill(0xFF123456.toInt(), true), ShellPalette.floatFill(0x00123456, true))
    }

    @Test fun theTabsReadOnThePlainBar() {
        // Pure black too (Settings > Appearance).
        for (deep in listOf(pageDark, black)) {
            reads(ShellPalette.tabSelected(true), ShellPalette.floatFill(deep, true), "dark selected")
            reads(ShellPalette.tabRest(true), ShellPalette.floatFill(deep, true), "dark rest")
        }
        for (deep in listOf(pageLight, white)) {
            reads(ShellPalette.tabSelected(false), ShellPalette.floatFill(deep, false), "light selected")
            reads(ShellPalette.tabRest(false), ShellPalette.floatFill(deep, false), "light rest")
        }
    }

    @Test fun theTabsReadOnEveryRealPagesDeep() {
        // Seeded palettes through the real engine: the page deep the bar takes, both themes.
        val rnd = Random(3)
        repeat(400) {
            val seed = -0x1000000 or rnd.nextInt(0x1000000)
            val p = ArtPalette.fromSeed("t:$seed", seed, ArtPalette.Source.BACKDROP)
            val dark = ShellPalette.floatFill(p.pageDark.deep, true)
            val light = ShellPalette.floatFill(p.pageLight.deep, false)
            val what = "%08x".format(seed)
            reads(ShellPalette.tabSelected(true), dark, "dark selected $what", 7.0)
            reads(ShellPalette.tabRest(true), dark, "dark rest $what")
            reads(ShellPalette.tabSelected(false), light, "light selected $what", 7.0)
            reads(ShellPalette.tabRest(false), light, "light rest $what")
        }
    }

    @Test fun theSelectedTabStandsOutFromTheRest() {
        // Only the ink's strength tells them apart: it must be a clear step on any bar.
        for (night in listOf(true, false)) {
            val fill = ShellPalette.floatFill(if (night) pageDark else pageLight, night)
            val sel = ShellInk.contrast(ShellPalette.tabSelected(night), fill)
            val rest = ShellInk.contrast(ShellPalette.tabRest(night), fill)
            assertTrue("night=$night: $sel vs $rest", sel >= rest * 1.5)
        }
    }
}
