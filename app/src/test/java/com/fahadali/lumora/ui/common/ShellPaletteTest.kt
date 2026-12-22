package com.fahadali.lumora.ui.common

import androidx.compose.ui.graphics.toArgb
import com.fahadali.lumora.ui.lumen.ArtPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * The shell's monochrome colours (docs/DESIGN_ONE_SYSTEM.md 1 and 4, [ShellPalette]): one ink (white
 * in dark mode, #0E0E12 in light) at the spec's strengths, no palette colour on any control; the
 * floating bottom bar's surface is the page's deep colour raised a step, and both the selected and
 * the resting tab read on it, for real palettes (the Lumen engine's) and the plain pages: opaque, and
 * frosted over any picture at all.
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
        assertEquals(0.66f, ShellPalette.TAB_REST, 0f)
        assertEquals(0xB3FFFFFF.toInt(), ShellPalette.secondary(night = true))
        assertEquals(0x1AFFFFFF, ShellPalette.hairline(night = true))
        assertEquals(0xA80E0E12.toInt(), ShellPalette.tabRest(night = false))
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

    // ── Frosted (BarFrost) ──

    /** [c] through the frost's colour matrix, as the graphics thread applies it. */
    private fun toned(c: Int, night: Boolean): Int {
        val m = ShellPalette.frostMatrix(night)
        val v = floatArrayOf((c shr 16 and 0xFF).toFloat(), (c shr 8 and 0xFF).toFloat(), (c and 0xFF).toFloat(), 255f)
        fun row(i: Int) = (m[i * 5] * v[0] + m[i * 5 + 1] * v[1] + m[i * 5 + 2] * v[2] + m[i * 5 + 3] * v[3] + m[i * 5 + 4])
            .toInt().coerceIn(0, 255)
        return black or (row(0) shl 16) or (row(1) shl 8) or row(2)
    }

    /** The bar over [behind]: the toned picture, then the see-through surface of a page with [deep]. */
    private fun frosted(deep: Int, behind: Int, night: Boolean): Int =
        ShellInk.over(ShellInk.withAlpha(ShellPalette.floatFill(deep, night), ShellPalette.FROST_FILL), toned(behind, night))

    @Test fun theFrostLetsThePageThrough() {
        for (night in listOf(true, false)) {
            val deep = if (night) 0xFF140F0C.toInt() else 0xFFF3E6DB.toInt()
            val overRed = frosted(deep, 0xFFB03020.toInt(), night)
            val overBlue = frosted(deep, 0xFF2040B0.toInt(), night)
            assertTrue("a red poster and a blue one look different through it", ShellInk.contrast(overRed, overBlue) > 1.0 && overRed != overBlue)
            val red = (overRed shr 16 and 0xFF) - (overBlue shr 16 and 0xFF)
            assertTrue("night=$night: clearly so ($red)", red >= 20)
            val grey = toned(0xFF808080.toInt(), night)
            assertTrue("the matrix keeps grey grey", kotlin.math.abs((grey shr 16 and 0xFF) - (grey and 0xFF)) <= 1)
        }
    }

    @Test fun theTabsReadOnTheFrostOverAnyPicture() {
        val pictures = intArrayOf(
            black, white, 0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(),
            0xFFFFFF00.toInt(), 0xFF00FFFF.toInt(), 0xFFFF00FF.toInt(), 0xFF808080.toInt(),
        )
        val rnd = Random(5)
        repeat(300) {
            val seed = -0x1000000 or rnd.nextInt(0x1000000)
            val p = ArtPalette.fromSeed("f:$seed", seed, ArtPalette.Source.BACKDROP)
            for (night in listOf(true, false)) {
                val deep = p.page(night).deep
                val accent = com.fahadali.lumora.ui.m3e.LumoraSchemes.scheme(androidx.compose.ui.graphics.Color(seed), night).primary
                val sel = ShellInk.withAlpha(accent.toArgb(), ShellPalette.TAB_INDICATOR)
                for (behind in pictures + intArrayOf(-0x1000000 or rnd.nextInt(0x1000000))) {
                    val bar = frosted(deep, behind, night)
                    val what = "night=$night page %08x over %08x".format(seed, behind)
                    reads(ShellPalette.tabRest(night), bar, "rest $what")
                    reads(ShellPalette.tabSelected(night), ShellInk.over(sel, bar), "selected $what")
                }
            }
        }
        // Pure black and the plain pages.
        for ((deep, night) in listOf(black to true, pageDark to true, pageLight to false, white to false)) for (behind in pictures) {
            reads(ShellPalette.tabRest(night), frosted(deep, behind, night), "plain rest night=$night over %08x".format(behind))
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
