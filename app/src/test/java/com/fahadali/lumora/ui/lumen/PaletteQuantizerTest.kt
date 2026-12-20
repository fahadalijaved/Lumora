package com.fahadali.lumora.ui.lumen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteQuantizerTest {

    private val red = 0xFFD02020.toInt()
    private val blue = 0xFF2040C0.toInt()

    private fun image(w: Int, h: Int, colour: (Int, Int) -> Int) = IntArray(w * h) { colour(it % w, it / w) }

    @Test
    fun twoColoursGiveTwoSwatchesWithTheirShares() {
        // Left half red, right half blue: the centre weight falls on both halves equally.
        val px = image(40, 20) { x, _ -> if (x < 20) red else blue }
        val s = PaletteQuantizer.quantize(px, 40, 20)
        assertEquals(2, s.size)
        assertEquals(0.5f, s[0].share, 1e-3f)
        assertEquals(0.5f, s[1].share, 1e-3f)
        val labs = s.map { it.lab }
        assertTrue(labs.any { Oklch.deltaE(it, Oklch.toLab(red)) < 0.01f })
        assertTrue(labs.any { Oklch.deltaE(it, Oklch.toLab(blue)) < 0.01f })
    }

    @Test
    fun centreCountsOneAndAHalf() {
        // A red centre (exactly the central 60% x 60%) on blue: 36% of the pixels at 1.5x.
        val px = image(10, 10) { x, y -> if (x in 2..7 && y in 2..7) red else blue }
        val s = PaletteQuantizer.quantize(px, 10, 10)
        val redShare = s.first { Oklch.deltaE(it.lab, Oklch.toLab(red)) < 0.01f }.share
        assertEquals(36f * 1.5f / (64f + 36f * 1.5f), redShare, 1e-3f)
    }

    @Test
    fun transparentPixelsAreSkipped() {
        val px = image(10, 10) { x, _ -> if (x < 5) red else 0x40FFFFFF }
        val s = PaletteQuantizer.quantize(px, 10, 10)
        assertEquals(1, s.size)
        assertEquals(1f, s[0].share, 1e-4f)
    }

    @Test
    fun greyscaleIsNeutral() {
        val px = image(48, 27) { x, y -> val v = (x * 5 + y * 3) % 256; 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v }
        val pick = PaletteQuantizer.pick(PaletteQuantizer.quantize(px, 48, 27))
        assertNotNull(pick)
        assertTrue(pick!!.neutral)
    }

    @Test
    fun smallVividPatchIsPickedFromThreePercentNotOne() {
        val dull = 0xFF5A5650.toInt()
        val vivid = 0xFFE01060.toInt()
        val w = 100
        val h = 100
        // 3% of the pixels (a 3-row band in the top corner rows, outside the centre).
        val three = image(w, h) { _, y -> if (y < 3) vivid else dull }
        val p3 = PaletteQuantizer.pick(PaletteQuantizer.quantize(three, w, h))!!
        assertTrue(Oklch.deltaE(p3.vivid.lab, Oklch.toLab(vivid)) < 0.02f)
        assertFalse(p3.neutral)
        assertTrue(Oklch.deltaE(p3.dominant.lab, Oklch.toLab(dull)) < 0.02f)

        val one = image(w, h) { _, y -> if (y < 1) vivid else dull }
        val p1 = PaletteQuantizer.pick(PaletteQuantizer.quantize(one, w, h))!!
        assertTrue(Oklch.deltaE(p1.vivid.lab, Oklch.toLab(dull)) < 0.02f)
        assertTrue(p1.neutral)
    }

    @Test
    fun posterSkipsItsBottomFifteenPercent() {
        // A poster whose bottom 15% (the printed title) is white on a red picture.
        val w = 24
        val h = 40
        val px = image(w, h) { _, y -> if (y >= 34) 0xFFFFFFFF.toInt() else red }
        val asPoster = PaletteQuantizer.quantize(px, w, h, poster = true)
        assertEquals(1, asPoster.size)
        assertTrue(Oklch.deltaE(asPoster[0].lab, Oklch.toLab(red)) < 0.01f)
        val asBackdrop = PaletteQuantizer.quantize(px, w, h, poster = false)
        assertEquals(2, asBackdrop.size)
    }

    @Test
    fun closeColoursMerge() {
        val a = 0xFF808080.toInt()
        val b = 0xFF848484.toInt()
        val px = image(10, 10) { x, _ -> if (x < 5) a else b }
        assertEquals(1, PaletteQuantizer.quantize(px, 10, 10).size)
    }

    @Test
    fun atMostTwelveSwatches() {
        val rnd = java.util.Random(3)
        val px = IntArray(48 * 27) { 0xFF000000.toInt() or rnd.nextInt(0x1000000) }
        val s = PaletteQuantizer.quantize(px, 48, 27)
        assertTrue(s.size in 1..PaletteQuantizer.MAX_BOXES)
        assertEquals(1f, s.sumOf { it.share.toDouble() }.toFloat(), 1e-3f)
    }

    @Test
    fun nothingCountsGivesNoPick() {
        assertTrue(PaletteQuantizer.quantize(IntArray(4), 2, 2).isEmpty())
        assertEquals(null, PaletteQuantizer.pick(emptyList()))
    }
}
