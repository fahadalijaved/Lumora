package com.fahadali.lumora.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hero's cards on the move ([TvHeroSlide]). */
class TvHeroSlideTest {
    private val side = 120f
    private val card = 720f
    private val gap = 18f
    private val sliver = 130f

    private fun left(d: Float) = TvHeroSlide.left(d, side, card, gap, sliver)
    private fun right(d: Float) = left(d) + TvHeroSlide.width(d, card, sliver)

    @Test
    fun atRestTheMiddleIsFullAndTheOthersAreSlivers() {
        assertEquals(side, left(0f), 0.01f)
        assertEquals(side + card, right(0f), 0.01f)
        assertEquals("the one after starts a gap on", 858f, left(1f), 0.01f)
        assertEquals("the one before ends a gap short", 102f, right(-1f), 0.01f)
        assertEquals(sliver, right(1f) - left(1f), 0.01f)
    }

    @Test
    fun theSpringComesToRestAndGoesOnFromWhereItIs() {
        val s = TvSpring(170f, 0.88f)
        s.to = 1f
        var ms = 0
        while (s.step(16) && ms < 3000) ms += 16
        assertEquals(1f, s.at, 0f)
        assertTrue("about half a second ($ms ms)", ms in 300..900)
        s.to = 2f
        repeat(8) { s.step(16) }
        val before = s.at
        s.to = 3f
        s.step(16)
        assertTrue("another arrow on the way: no jump, no stop", s.at > before && s.at - before < 0.2f)
    }

    @Test
    fun theGapIsTheSameAllTheWay() {
        // Every hundredth of a slide, and a hair past its end (the spring): four cards in a row never touch or part.
        for (i in -110..110) {
            val place = i / 100f
            for (k in -2..1) assertEquals("at $place after $k", gap, left(k + 1 - place) - right(k - place), 0.02f)
        }
    }
}
