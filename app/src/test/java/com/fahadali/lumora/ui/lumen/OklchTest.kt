package com.fahadali.lumora.ui.lumen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class OklchTest {

    private fun assertLab(expected: FloatArray, argb: Int) {
        val lab = Oklch.toLab(argb)
        for (i in 0..2) assertEquals("channel $i of %08x".format(argb), expected[i], lab[i], 1e-3f)
    }

    @Test
    fun knownPairs() {
        assertLab(floatArrayOf(1f, 0f, 0f), 0xFFFFFFFF.toInt())
        assertLab(floatArrayOf(0f, 0f, 0f), 0xFF000000.toInt())
        assertLab(floatArrayOf(0.62796f, 0.22486f, 0.12585f), 0xFFFF0000.toInt())
        assertLab(floatArrayOf(0.59987f, 0f, 0f), 0xFF808080.toInt())
    }

    @Test
    fun roundTripsSrgb() {
        val rnd = Random(7)
        repeat(500) {
            val c = 0xFF000000.toInt() or rnd.nextInt(0x1000000)
            val back = Oklch.fromLab(Oklch.toLab(c))
            for (shift in intArrayOf(16, 8, 0)) {
                assertTrue("%08x -> %08x".format(c, back), abs((c shr shift and 0xFF) - (back shr shift and 0xFF)) <= 1)
            }
        }
    }

    @Test
    fun gamutMappingKeepsLightnessAndHue() {
        val rnd = Random(11)
        val buf = FloatArray(3)
        repeat(1_000) {
            val l = rnd.nextFloat()
            val c = rnd.nextFloat() * 0.4f
            val h = rnd.nextFloat() * 360f
            val mapped = Oklch.gamutChroma(l, c, h)
            assertTrue(mapped <= c + 1e-6f)
            val lab = Oklch.lchToLab(l, mapped, h)
            // L and h are what was asked for, and the colour is inside sRGB.
            assertEquals(l, lab[0], 0f)
            if (mapped > 1e-3f) assertEquals(0f, angle(h, Oklch.hue(lab)), 0.01f)
            assertTrue("L=$l C=$c h=$h", Oklch.inGamut(Oklch.labToLinear(lab[0], lab[1], lab[2], buf)))
            // The 8-bit colour lands close to the asked lightness (8-bit steps are coarse near black).
            val out = Oklch.toLab(Oklch.fromLch(l, c, h))
            assertEquals(l, out[0], if (l < 0.15f) 0.045f else 0.01f)
        }
    }

    @Test
    fun inGamutChromaIsKept() {
        assertEquals(0.1f, Oklch.gamutChroma(0.6f, 0.1f, 30f), 0f)
    }

    @Test
    fun mixLabEnds() {
        val a = 0xFF102030.toInt()
        val b = 0xFFE0C0A0.toInt()
        assertEquals(a, Oklch.mixLab(a, b, 0f))
        assertEquals(b, Oklch.mixLab(a, b, 1f))
        val mid = Oklch.toLab(Oklch.mixLab(a, b, 0.5f))
        val la = Oklch.toLab(a)
        val lb = Oklch.toLab(b)
        assertEquals((la[0] + lb[0]) / 2f, mid[0], 0.01f)
    }

    private fun angle(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }
}
