package com.fahadali.lumora.ui.common

import com.fahadali.lumora.ui.lumen.ArtPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * The shell's monochrome colours (docs/DESIGN_ONE_SYSTEM.md 1 and 4, [ShellPalette]): one ink (white
 * in dark mode, #0E0E12 in light) at the spec's strengths, no palette colour on any control; the
 * bottom bar's fill is the page deep at 94%, and both the selected and the resting tab read on it
 * over a white and a black page under the bar, for real palettes (the Lumen engine's) and the plain
 * SESL pages.
 */
class ShellPaletteTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    // SESL's page colours (docs 3.4): the bar's fill with Living art off.
    private val pageLight = 0xFFF3F3F5.toInt()
    private val pageDark = 0xFF010102.toInt()

    private fun reads(ink: Int, bg: Int, what: String, min: Double = ShellInk.MIN_CONTRAST) {
        val c = ShellInk.contrast(ink, bg)
        assertTrue("$what: %.2f:1 is under %.1f:1".format(c, min), c >= min)
    }

    /** The bar ([fill]) as seen over [under] (6% of what is behind shows through). */
    private fun bar(fill: Int, under: Int) = ShellInk.over(fill, under)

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
        assertEquals(0.94f, ShellPalette.BAR_FILL, 0f)
        assertEquals(0.08f, ShellPalette.BAR_HAIRLINE, 0f)
        assertEquals(0xB3FFFFFF.toInt(), ShellPalette.secondary(night = true))
        assertEquals(0x1AFFFFFF, ShellPalette.hairline(night = true))
        assertEquals(0x990E0E12.toInt(), ShellPalette.tabRest(night = false))
        assertEquals(0x140E0E12, ShellPalette.barHairline(night = false))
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
                ShellPalette.barHairline(night),
            )) assertEquals("night=$night ${Integer.toHexString(c)}", rgb, c and 0xFFFFFF)
        }
    }

    @Test fun theBarFillIsThePageDeepAt94Percent() {
        val deep = 0xFF2A1E3C.toInt()
        assertEquals(0xF02A1E3C.toInt(), ShellPalette.barFill(deep))
        assertEquals("a see-through deep is made 94% too", 0xF0123456.toInt(), ShellPalette.barFill(0x00123456))
    }

    @Test fun theTabsReadOnThePlainBar() {
        for (under in listOf(white, black)) {
            reads(ShellPalette.tabSelected(true), bar(ShellPalette.barFill(pageDark), under), "dark selected over ${Integer.toHexString(under)}")
            reads(ShellPalette.tabRest(true), bar(ShellPalette.barFill(pageDark), under), "dark rest over ${Integer.toHexString(under)}")
            reads(ShellPalette.tabSelected(false), bar(ShellPalette.barFill(pageLight), under), "light selected over ${Integer.toHexString(under)}")
            reads(ShellPalette.tabRest(false), bar(ShellPalette.barFill(pageLight), under), "light rest over ${Integer.toHexString(under)}")
        }
    }

    @Test fun theTabsReadOnEveryRealPagesDeep() {
        // Seeded palettes through the real engine: the page deep the bar takes, both themes.
        val rnd = Random(3)
        repeat(400) {
            val seed = -0x1000000 or rnd.nextInt(0x1000000)
            val p = ArtPalette.fromSeed("t:$seed", seed, ArtPalette.Source.BACKDROP)
            for (under in listOf(white, black)) {
                val dark = bar(ShellPalette.barFill(p.pageDark.deep), under)
                val light = bar(ShellPalette.barFill(p.pageLight.deep), under)
                val what = "%08x over %s".format(seed, Integer.toHexString(under))
                reads(ShellPalette.tabSelected(true), dark, "dark selected $what", 7.0)
                reads(ShellPalette.tabRest(true), dark, "dark rest $what")
                reads(ShellPalette.tabSelected(false), light, "light selected $what", 7.0)
                reads(ShellPalette.tabRest(false), light, "light rest $what")
            }
        }
    }

    @Test fun theSelectedTabStandsOutFromTheRest() {
        // Only the ink's strength tells them apart: it must be a clear step on any bar.
        for (night in listOf(true, false)) {
            val fill = ShellPalette.barFill(if (night) pageDark else pageLight)
            val sel = ShellInk.contrast(ShellPalette.tabSelected(night), fill)
            val rest = ShellInk.contrast(ShellPalette.tabRest(night), fill)
            assertTrue("night=$night: $sel vs $rest", sel >= rest * 1.5)
        }
    }
}
