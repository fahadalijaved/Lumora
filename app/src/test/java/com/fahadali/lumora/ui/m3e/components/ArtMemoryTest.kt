package com.fahadali.lumora.ui.m3e.components

import coil3.size.Scale
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W5-TILES: a tile shows a picture from Coil's memory in its first composition only when Coil itself
 * would answer the request with it (MemoryCacheService.isCacheValueValidForSize in Coil 3.3, inexact,
 * no transformations): [fitsRequest].
 */
class ArtMemoryTest {

    @Test fun aWholePictureAnswersAnySize() {
        // Decoded at its own size (not sampled): good for any inexact request, bigger or smaller.
        assertTrue(fitsRequest(300, 450, sampled = false, dstW = 480, dstH = 720, scale = Scale.FILL))
        assertTrue(fitsRequest(300, 450, sampled = false, dstW = 32, dstH = 48, scale = Scale.FILL))
    }

    @Test fun aSampledPictureMustBeBigEnough() {
        // A poster decoded for a 160dp tile (480 x 720) answers the same tile and a smaller one...
        assertTrue(fitsRequest(480, 720, sampled = true, dstW = 480, dstH = 720, scale = Scale.FILL))
        assertTrue(fitsRequest(480, 720, sampled = true, dstW = 96, dstH = 144, scale = Scale.FILL))
        // ...but never a bigger one (it would be drawn soft): that one loads.
        assertFalse(fitsRequest(96, 144, sampled = true, dstW = 480, dstH = 720, scale = Scale.FILL))
    }

    @Test fun fillDecidesOnTheTighterSide() {
        // A 2:3 poster in memory for a wide card's poster stand-in request (FILL): the height decides.
        assertTrue(fitsRequest(400, 600, sampled = true, dstW = 360, dstH = 540, scale = Scale.FILL))
        assertFalse(fitsRequest(400, 600, sampled = true, dstW = 360, dstH = 700, scale = Scale.FILL))
    }

    @Test fun fitDecidesOnTheLooserSide() {
        // A wide logo fitted into a 600 x 180 box: 600 x 150 answers the same box again.
        assertTrue(fitsRequest(600, 150, sampled = true, dstW = 600, dstH = 180, scale = Scale.FIT))
        assertFalse(fitsRequest(300, 75, sampled = true, dstW = 600, dstH = 180, scale = Scale.FIT))
    }

    @Test fun aPixelShortIsRounding() {
        assertTrue(fitsRequest(479, 719, sampled = true, dstW = 480, dstH = 720, scale = Scale.FILL))
    }
}
