package com.fahadali.lumora.ui.lumen

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class FieldBitmapTest {

    private fun randomPixels(n: Int, seed: Long): IntArray {
        val rnd = Random(seed)
        val px = IntArray(n) { 0xFF000000.toInt() or rnd.nextInt(0x1000000) }
        // The corners of the cube too: white, black and the primaries.
        val extremes = intArrayOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt(),
            0xFF0000FF.toInt(), 0xFFFFFF00.toInt(), 0xFF00FFFF.toInt(), 0xFFFF00FF.toInt())
        for (i in extremes.indices) px[i] = extremes[i]
        return px
    }

    /** Pure black: the top keeps the title's colour, everything from PURE_FADE_TO down is #000. */
    @Test
    fun pureBlackFadesTheFieldToBlackBelowTheHero() {
        val px = randomPixels(24 * 14, 7)
        val plain = FieldBitmap.build(px, 24, 14, 1080, 2520, dark = true, neutral = false, accentHue = 30f, tint = 0xFF8E2442.toInt())!!
        val pure = FieldBitmap.build(px, 24, 14, 1080, 2520, dark = true, neutral = false, accentHue = 30f, tint = 0xFF8E2442.toInt(), pureBlack = true)!!
        val w = pure.width
        val h = pure.height
        // The top keeps the colour, quieter: never brighter than the plain field, never black.
        for (x in 0 until w) {
            val a = plain.argb[x]
            val b = pure.argb[x]
            assertTrue(Contrast.luminance(b) <= Contrast.luminance(a) + 1e-4)
            assertTrue("still a glow at the top", (b and 0xFFFFFF) != 0 || (a and 0xFFFFFF) == 0)
        }
        val blackFrom = kotlin.math.ceil(FieldBitmap.PURE_FADE_TO * h).toInt()
        for (y in blackFrom until h) for (x in 0 until w) assertEquals(0xFF000000.toInt(), pure.argb[y * w + x])
        // A light field is never faded: Pure black is a dark-mode switch.
        val light = FieldBitmap.build(px, 24, 14, 1080, 2520, dark = false, neutral = false, accentHue = 30f, pureBlack = true)!!
        assertTrue(Contrast.luminance(light.argb.last()) >= FieldBitmap.MIN_LIGHT_Y)
    }

    @Test
    fun darkToneStaysDark() {
        for (c in FieldBitmap.toneDark(randomPixels(2_000, 1))) {
            assertTrue("%08x".format(c), Contrast.luminance(c) <= FieldBitmap.MAX_DARK_Y + 1e-3)
        }
    }

    @Test
    fun lightToneStaysLightAndTinted() {
        val px = randomPixels(2_000, 2)
        for (c in FieldBitmap.toneLight(px, neutral = false, accentHue = 250f)) {
            assertTrue("%08x".format(c), Contrast.luminance(c) >= FieldBitmap.MIN_LIGHT_Y)
            // Never grey: the chroma floor, less 8-bit rounding near white.
            assertTrue("%08x C=%.4f".format(c, Oklch.chroma(Oklch.toLab(c))), Oklch.chroma(Oklch.toLab(c)) >= FieldBitmap.LIGHT_MIN_C - 0.004f)
        }
    }

    @Test
    fun neutralLightTakesTheAccentHue() {
        val greys = IntArray(16) { val v = it * 17; 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v }
        for (c in FieldBitmap.toneLight(greys, neutral = true, accentHue = 250f)) {
            val lab = Oklch.toLab(c)
            assertTrue(Contrast.luminance(c) >= FieldBitmap.MIN_LIGHT_Y)
            val d = abs(Oklch.hue(lab) - 250f)
            assertTrue("hue ${Oklch.hue(lab)}", minOf(d, 360f - d) < 25f)
        }
    }

    @Test
    fun blurKeepsTheMeanColour() {
        val w = 48
        val h = 112
        val px = randomPixels(w * h, 3)
        val blurred = FieldBitmap.stackBlur(px, w, h, FieldBitmap.BLUR_RADIUS)
        val before = FieldBitmap.mean(px)
        val after = FieldBitmap.mean(blurred)
        for (shift in intArrayOf(16, 8, 0)) {
            assertTrue(abs((before shr shift and 0xFF) - (after shr shift and 0xFF)) <= 1)
        }
        // A flat picture stays flat.
        val flat = IntArray(w * h) { 0xFF336699.toInt() }
        assertArrayEquals(flat, FieldBitmap.stackBlur(flat, w, h, 6))
    }

    @Test
    fun sizeFollowsTheHostsAspect() {
        assertArrayEquals(intArrayOf(48, 112), FieldBitmap.outSize(1080, 2520))
        assertArrayEquals(intArrayOf(112, 48), FieldBitmap.outSize(2520, 1080))
        assertArrayEquals(intArrayOf(48, 48), FieldBitmap.outSize(0, 0))
        assertArrayEquals(intArrayOf(48, 192), FieldBitmap.outSize(100, 10_000))
        // The stage (418 x ~470dp): almost square.
        assertArrayEquals(intArrayOf(48, 54), FieldBitmap.outSize(1176, 1322))
    }

    @Test
    fun upscaleKeepsCornersAndSize() {
        val src = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt())
        val up = FieldBitmap.upscale(src, 2, 2, 8, 8)
        assertEquals(64, up.size)
        assertEquals(0xFF000000.toInt(), up[0])
        assertEquals(0xFFFFFFFF.toInt(), up[7])
    }

    @Test
    fun buildMakesTheWholeField() {
        val f = FieldBitmap.build(randomPixels(24 * 14, 4), 24, 14, 1080, 2520, dark = true, neutral = false, accentHue = 0f)!!
        assertEquals(48, f.width)
        assertEquals(112, f.height)
        for (c in f.argb) assertTrue(Contrast.luminance(c) <= FieldBitmap.MAX_DARK_Y + 1e-3)
        val l = FieldBitmap.build(randomPixels(16 * 24, 5), 16, 24, 1080, 2520, dark = false, neutral = false, accentHue = 0f)!!
        for (c in l.argb) assertTrue(Contrast.luminance(c) >= FieldBitmap.MIN_LIGHT_Y)
    }

    @Test
    fun noiseTileIsFixedAndSmall() {
        val a = FieldBitmap.noiseTile(64)
        val b = FieldBitmap.noiseTile(64)
        assertEquals(64 * 64, a.size)
        assertArrayEquals(a, b)
        for (c in a) {
            assertEquals(0xFF, c ushr 24)
            assertTrue((c and 0xFF) in 8..248)
        }
    }

    @Test
    fun theTintMakesTheFieldTheTitlesColour() {
        // Grey art under a red title palette: every dark and light pixel takes the red hue, and the
        // dark field has real colour (the bold pass), within its luminance bounds.
        val greys = IntArray(64) { val v = (it * 4) and 0xFF; 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v }
        val red = 0xFF8E2430.toInt()
        val redHue = Oklch.hue(Oklch.toLab(red))
        for (c in FieldBitmap.toneDark(greys, red)) {
            val lab = Oklch.toLab(c)
            assertTrue("%08x".format(c), Contrast.luminance(c) <= FieldBitmap.MAX_DARK_Y + 1e-3)
            if (lab[0] > 0.16f) {
                val d = abs(Oklch.hue(lab) - redHue)
                assertTrue("hue ${Oklch.hue(lab)}", minOf(d, 360f - d) < 30f)
                assertTrue("C ${Oklch.chroma(lab)}", Oklch.chroma(lab) >= 0.03f)
            }
        }
        for (c in FieldBitmap.toneLight(greys, neutral = false, accentHue = 250f, tint = red)) {
            assertTrue(Contrast.luminance(c) >= FieldBitmap.MIN_LIGHT_Y)
            val d = abs(Oklch.hue(Oklch.toLab(c)) - redHue)
            assertTrue("hue ${Oklch.hue(Oklch.toLab(c))}", minOf(d, 360f - d) < 30f)
        }
    }
    @Test
    fun anIndigoFieldLeavesTheBaselinePurple() {
        // An indigo title (One UI periwinkle territory): the dark field leaves M3's baseline band the
        // way the theme's seed does, at the same luminance bounds.
        val greys = IntArray(64) { val v = (it * 4) and 0xFF; 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v }
        val indigo = 0xFF3F3A8C.toInt()
        for (c in FieldBitmap.toneDark(greys, indigo)) {
            assertTrue("%08x".format(c), Contrast.luminance(c) <= FieldBitmap.MAX_DARK_Y + 1e-3)
            val hct = com.materialkolor.hct.Hct.fromInt(c)
            if (hct.chroma >= 12.0) assertTrue("hue ${hct.hue}", hct.hue < 262.0 || hct.hue >= 298.0)
        }
    }
}

