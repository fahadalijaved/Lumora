package com.fahadali.lumora.ui.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceCropTest {
    private val w = 80
    private val h = 120

    /** A smooth sky, and a figure (a checked block) in the middle from [top] down. */
    private fun figure(top: Int, speck: Int? = null) = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val sky = 40 + y / 4
        val v = if (y >= top && x in 28..52 && (x + y) % 2 == 0) 230 else if (y == speck && x == 40) 255 else sky
        (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }

    @Test
    fun startsALittleOverTheHead() {
        val y = FaceCrop.start(figure(top = 30), w, h)
        assertTrue("over the head, not in it: $y", y in 20..29)
    }

    @Test
    fun aStarInTheSkyIsNoHead() = assertTrue(FaceCrop.start(figure(top = 40, speck = 8), w, h) >= 30)

    @Test
    fun somethingFromTheTopOn() = assertEquals(0, FaceCrop.start(figure(top = 0), w, h))

    @Test
    fun nothingThereStartsAtTheTop() = assertEquals(0, FaceCrop.start(IntArray(w * h) { 0xFF202020.toInt() }, w, h))

    @Test
    fun aSquareStaysInsideThePicture() {
        assertEquals(FaceCrop.Square(0f, 0f, 100f), FaceCrop.Square(-40f, -9f, 400f).fit(100, 150))
        assertEquals(FaceCrop.Square(50f, 100f, 50f), FaceCrop.Square(90f, 190f, 50f).fit(100, 150))
        assertEquals("not smaller than can be told what it is", 25f, FaceCrop.Square(0f, 0f, 3f).fit(100, 150).side, 0f)
    }

    @Test
    fun closerStaysOnWhatIsInTheMiddle() {
        assertEquals(FaceCrop.Square(35f, 45f, 40f), FaceCrop.Square(15f, 25f, 80f).moved(0f, 0f, 2f, 100, 150))
        // As close as it gets: pressing on moves nothing.
        val close = FaceCrop.Square(40f, 50f, 25f)
        assertEquals(close, close.moved(0f, 0f, 2f, 100, 150))
    }

    @Test
    fun movesByPartsOfItselfAndStopsAtTheEdge() {
        assertEquals(FaceCrop.Square(20f, 30f, 50f), FaceCrop.Square(10f, 10f, 50f).moved(0.2f, 0.4f, 1f, 100, 150))
        assertEquals(FaceCrop.Square(50f, 0f, 50f), FaceCrop.Square(40f, 10f, 50f).moved(1f, -1f, 1f, 100, 150))
    }
}
