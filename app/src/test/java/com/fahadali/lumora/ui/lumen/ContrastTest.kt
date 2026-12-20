package com.fahadali.lumora.ui.lumen

import org.junit.Assert.assertEquals
import org.junit.Test

class ContrastTest {

    @Test
    fun luminance() {
        assertEquals(0.0, Contrast.luminance(0xFF000000.toInt()), 1e-9)
        assertEquals(1.0, Contrast.luminance(0xFFFFFFFF.toInt()), 1e-9)
        assertEquals(0.2126, Contrast.luminance(0xFFFF0000.toInt()), 1e-4)
    }

    @Test
    fun ratio() {
        assertEquals(21.0, Contrast.ratio(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 1e-9)
        assertEquals(21.0, Contrast.ratio(0xFFFFFFFF.toInt(), 0xFF000000.toInt()), 1e-9)
        assertEquals(4.48, Contrast.ratio(0xFF777777.toInt(), 0xFFFFFFFF.toInt()), 0.01)
        assertEquals(1.0, Contrast.ratio(0xFF336699.toInt(), 0xFF336699.toInt()), 1e-9)
    }

    @Test
    fun over() {
        // Black 50% over white: mid grey, opaque.
        val c = Contrast.over(0x80000000.toInt(), 0xFFFFFFFF.toInt())
        assertEquals(0xFF, c ushr 24)
        assertEquals(0x7F, c shr 16 and 0xFF)
        // Opaque over anything is itself.
        assertEquals(0xFF123456.toInt(), Contrast.over(0xFF123456.toInt(), 0xFFFFFFFF.toInt()))
        // Transparent over a colour is the colour.
        assertEquals(0xFF654321.toInt(), Contrast.over(0x00000000, 0xFF654321.toInt()))
    }
}
