package com.fahadali.lumora.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The status bar's protection ([TopScrim]), the shell's one top treatment (W5-TOPFADE, 2026-11-04:
 * the owner's "during scrolling sometimes the frost or glow is too much area"): where its solid part
 * ends and its fade runs out at rest, under a bare status bar and under a strip with buttons, and
 * that the drawn curve has no edge (it replaced a solid band whose hard bottom edge cut through
 * Home's Now card). Worked in dp (status bar 40, the cover screen's).
 */
class TopProtectionTest {
    private val eps = 0.001f
    private val status = 40f
    private val fade = TopScrim.FADE_DP
    private val bare = TopScrim.BARE_DP
    private val tail = TopScrim.TAIL_DP
    private val stripFade = TopScrim.STRIP_FADE_DP
    /** The strip (ShellTopStrip): 6dp under the status bar, a 52dp line, the band 8dp under it. */
    private val stripTop = status + 6f
    private val stripLine = 52f
    private val band = stripTop + stripLine + 8f
    /** The avatar's centre: the folded 52dp cookie fills the line. */
    private val avatarCentre = stripTop + stripLine / 2f

    private fun start(bandBottom: Float, p: Float, rowBelow: Boolean = false) =
        TopScrim.fadeStart(status, bandBottom, bare, tail, stripFade, p, rowBelow)

    private fun end(bandBottom: Float, p: Float, rowBelow: Boolean = false) =
        TopScrim.fadeEnd(status, fade, bandBottom, bare, tail, p, rowBelow)

    private fun alpha(y: Float, bandBottom: Float, p: Float, rowBelow: Boolean = false) =
        TopScrim.alphaAt(y, start(bandBottom, p, rowBelow), end(bandBottom, p, rowBelow))

    // ── At rest ──

    @Test fun atRestOneSoftFadeFromTheTopEdge() {
        assertEquals(status + fade, end(band, 0f), eps)
        assertEquals("no solid part at rest", 0f, start(band, 0f), eps)
        // The status icons still sit on it; half way through the status bar it is well over half.
        assertTrue(alpha(status / 2f, band, 0f) > 0.75f)
    }

    @Test fun pagesThatNeverReportContentUnderTheTopKeepTheirProtection() {
        // Library, Live TV, the guide, the categories and Search stay at progress 0 at every scroll
        // position: the resting fade is all their scrolled rows get (W5-TOPFADE review: 32dp left
        // ~0.51 at the status bar's edge and nothing behind the back button / avatar).
        val atStatusEdge = alpha(status, band, 0f)
        assertTrue("about 0.7 at the status bar's bottom edge ($atStatusEdge)", atStatusEdge >= 0.65f)
        val behindTheArrow = alpha(avatarCentre, band, 0f)
        assertTrue("still there behind the back button / the avatar's centre ($behindTheArrow)", behindTheArrow >= 0.2f)
    }

    @Test fun atRestItNeverReachesAReportingPagesFirstRow() {
        // Home / Movies / Series report progress 0 only while their first row (or the hero's card) is
        // at or under the band's bottom: the resting fade is clear by then.
        assertTrue("the resting fade ends above the band's bottom (${end(band, 0f)}, band $band)", end(band, 0f) < band)
        assertEquals(0f, alpha(band, band, 0f), eps)
    }

    // ── Content under the top, the strip empty or tucked away ──

    @Test fun anEmptyStripFillsOnlyTheStatusBarAndAShortFade() {
        // The strip has no buttons (the profile at the bottom, no actions): its bottom is the status bar's.
        val e = end(status, 1f)
        assertTrue("ends at or before status + 20dp ($e)", e <= status + 20f + eps)
        assertTrue("a fade, not a cut ($e)", e >= status + 12f)
        assertEquals("the status bar filled in", status, start(status, 1f), eps)
        assertEquals(1f, alpha(status - 1f, status, 1f), eps)
        assertEquals("clear at the first row header under it", 0f, alpha(status + 20f, status, 1f), eps)
    }

    @Test fun aBandReportedBeforeTheBarsAreMeasuredIsTheBareOne() {
        // Its bottom over the status bar (no insets yet): never above the bare fade.
        assertEquals(status + bare, end(10f, 1f), eps)
        assertEquals(status, start(10f, 1f), eps)
    }

    @Test fun theTuckSlidesOneGeometryIntoTheOther() {
        // The strip's band bottom rises to the status bar's as it tucks away: no jump anywhere.
        var lastEnd = end(status, 1f)
        var lastStart = start(status, 1f)
        var b = status
        while (b <= band) {
            val e = end(b, 1f)
            val s = start(b, 1f)
            assertTrue("the end never goes back up as the strip comes in", e >= lastEnd - eps)
            assertTrue("the solid part never shrinks as the strip comes in", s >= lastStart - eps)
            assertTrue("no jump in the end ($lastEnd → $e)", e - lastEnd <= 1.01f)
            assertTrue("no jump in the start ($lastStart → $s)", s - lastStart <= 1.01f)
            lastEnd = e
            lastStart = s
            b += 1f
        }
    }

    // ── Content under a strip with buttons ──

    @Test fun withButtonsTheFadeEndsJustUnderTheBand() {
        val e = end(band, 1f)
        assertTrue("ends at or before band + 8dp ($e, band $band)", e <= band + 8f + eps)
        assertTrue("past the band (the avatar's line is covered)", e > band)
        assertEquals("the next row header's text, past the band's tail, is at full ink", 0f, alpha(band + tail, band, 1f), eps)
    }

    @Test fun theAvatarSitsOnThePageColour() {
        val a = alpha(avatarCentre, band, 1f)
        assertTrue("about 0.85 or more at the avatar's centre ($a)", a >= 0.85f)
        assertEquals("solid above the avatar's line", 1f, alpha(stripTop, band, 1f), eps)
    }

    @Test fun aPageColouredRowUnderTheBandEndsItThere() {
        assertEquals(band, end(band, 1f, rowBelow = true), eps)
        assertTrue(alpha(avatarCentre, band, 1f, rowBelow = true) >= 0.85f)
    }

    @Test fun progressIsClamped() {
        assertEquals(end(band, 1f), end(band, 3f), eps)
        assertEquals(end(band, 0f), end(band, -1f), eps)
        assertEquals((status + fade + band + tail) / 2f, end(band, 0.5f), eps)
    }

    // ── The curve ──

    @Test fun theCurveHasNoEdge() {
        val a = TopScrim.ALPHAS
        assertEquals("full strength where it leaves the page colour", 1f, a.first(), eps)
        assertEquals("clear where it ends", 0f, a.last(), eps)
        for (i in 1 until a.size) assertTrue("never rises", a[i] <= a[i - 1])
        // Flat at both ends: the first step and the last step are the smallest drops.
        val drops = (1 until a.size).map { a[it - 1] - a[it] }
        assertTrue(drops.first() < drops[drops.size / 2])
        assertTrue(drops.last() < drops[drops.size / 2])
    }

    @Test fun theDrawnProtectionHasNoSeamAtAnyProgress() {
        // Solid part + fade, at every progress on the way in and every strip position: sampled every
        // quarter dp, never a step (the solid part ends where the curve is at full strength).
        for (bandBottom in listOf(status, (status + band) / 2f, band)) {
            for (step in 0..10) {
                val p = step / 10f
                var y = 0f
                var last = alpha(0f, bandBottom, p)
                var max = 0f
                while (y < band + 40f) {
                    y += 0.25f
                    val now = alpha(y, bandBottom, p)
                    assertTrue("never rises (p $p, band $bandBottom, y $y)", now <= last + eps)
                    max = maxOf(max, last - now)
                    last = now
                }
                assertTrue("no seam (p $p, band $bandBottom): largest quarter-dp drop $max", max < 0.05f)
            }
        }
    }

    @Test fun overArtTheScrimStaysLight() {
        assertTrue(TopScrim.ART_ALPHA in 0.3f..0.5f)
    }
}
