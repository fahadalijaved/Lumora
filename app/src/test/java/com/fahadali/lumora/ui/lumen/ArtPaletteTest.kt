package com.fahadali.lumora.ui.lumen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class ArtPaletteTest {

    private val white = ArtPalette.WHITE

    private fun check(name: String, fg: Int, bg: Int, min: Double) {
        val r = Contrast.ratio(fg, bg)
        assertTrue("$name: %.2f < $min (%08x on %08x)".format(r, fg, bg), r >= min - 1e-9)
    }

    private fun checkRoles(tag: String, r: Roles) {
        check("$tag ink/deep", r.ink, r.deep, 7.0)
        check("$tag ink/mid", r.ink, r.mid, 4.5)
        check("$tag onAccent/accent", r.onAccent, r.accent, 4.5)
        assertTrue(r.onAccent == white || r.onAccent == ArtPalette.NEAR_BLACK)
    }

    private fun checkAll(p: ArtPalette) {
        checkRoles("art", p.art)
        checkRoles("pageDark", p.pageDark)
        checkRoles("pageLight", p.pageLight)
        check("art.glow/art.deep", p.art.glow, p.art.deep, 3.0)
        check("art.glow/scrim", p.art.glow, ArtPalette.SCRIM_WORST, 3.0)
        check("pageLight.glow/wash", p.pageLight.glow, p.pageLight.deep, 3.0)
        check("pageDark.accent/track", p.pageDark.accent, Contrast.over(ArtPalette.TRACK_DARK, p.pageDark.deep), 3.0)
        check("pageDark.accent/field", p.pageDark.accent, ArtPalette.FIELD_DARK_WORST, 4.5)
        check("pageLight.accent/track", p.pageLight.accent, Contrast.over(ArtPalette.TRACK_LIGHT, p.pageLight.deep), 3.0)
        check("play label", p.playLabel(), white, 7.0)
        // Every role is opaque.
        for (r in listOf(p.art, p.pageDark, p.pageLight)) {
            for (c in intArrayOf(r.deep, r.mid, r.glow, r.ink, r.accent, r.onAccent)) assertEquals(0xFF, c ushr 24)
        }
    }

    @Test
    fun everyContrastPairPassesForRandomSwatches() {
        val rnd = Random(20261027)
        repeat(5_000) {
            val d = Oklch.toLab(0xFF000000.toInt() or rnd.nextInt(0x1000000))
            val v = Oklch.toLab(0xFF000000.toInt() or rnd.nextInt(0x1000000))
            val neutral = Oklch.chroma(v) < PaletteQuantizer.NEUTRAL_C
            val source = if (rnd.nextBoolean()) ArtPalette.Source.BACKDROP else ArtPalette.Source.POSTER
            checkAll(ArtPalette.fromSwatches("t$it", d, rnd.nextFloat(), v, rnd.nextFloat(), neutral, source))
        }
    }

    @Test
    fun fieldWorstIsAtLeastTheFieldsBrightest() {
        assertTrue(Contrast.luminance(ArtPalette.FIELD_DARK_WORST) >= FieldBitmap.MAX_DARK_Y)
    }

    @Test
    fun extremesPass() {
        val extremes = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt(),
            0xFF0000FF.toInt(), 0xFFFFFF00.toInt(), 0xFF00FFFF.toInt(), 0xFFFF00FF.toInt())
        for (a in extremes) for (b in extremes) {
            val v = Oklch.toLab(b)
            checkAll(ArtPalette.fromSwatches("x", Oklch.toLab(a), 0.6f, v, 0.4f, Oklch.chroma(v) < 0.035f, ArtPalette.Source.BACKDROP))
        }
    }

    @Test
    fun neutralArtIsSilver() {
        val grey = Oklch.toLab(0xFF6E6E6E.toInt())
        val p = ArtPalette.fromSwatches("bw", grey, 0.7f, grey, 0.7f, true, ArtPalette.Source.BACKDROP)
        for (r in listOf(p.art, p.pageDark, p.pageLight)) {
            assertEquals(0f, Oklch.chroma(Oklch.toLab(r.glow)), 0.005f)
            assertEquals(0f, Oklch.chroma(Oklch.toLab(r.accent)), 0.005f)
        }
        assertTrue(p.neutral)
    }

    /** A light page of black-and-white art: warm, and the same colour as the field behind it. */
    @Test
    fun aGreyTitlesLightPageIsOneColour() {
        val grey = Oklch.toLab(0xFF6E6E6E.toInt())
        val p = ArtPalette.fromSwatches("bw", grey, 0.7f, grey, 0.7f, true, ArtPalette.Source.BACKDROP)
        val deep = Oklch.toLab(p.pageLight.deep)
        assertEquals(FieldBitmap.NEUTRAL_C, Oklch.chroma(deep), 0.004f)
        val warm = Oklch.hue(Oklch.toLab(ArtPalette.NEUTRAL_SEED))
        assertEquals("the warm neutral's hue", warm, Oklch.hue(deep), 12f)
        val greys = IntArray(16) { val v = it * 17; 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v }
        for (c in FieldBitmap.toneLight(greys, neutral = true, accentHue = Oklch.hue(deep), neutralC = Oklch.chroma(deep))) {
            val f = Oklch.toLab(c)
            assertEquals("the field's hue", Oklch.hue(deep), Oklch.hue(f), 15f)
            assertEquals("the field's strength", Oklch.chroma(deep), Oklch.chroma(f), 0.006f)
        }
        assertEquals("dark stays plain", 0f, Oklch.chroma(Oklch.toLab(p.pageDark.deep)), 0.005f)
    }

    @Test
    fun rolesSitAtTheirLightness() {
        val p = ArtPalette.fromSeed("k", 0xFF2E7D8C.toInt(), ArtPalette.Source.BACKDROP)
        assertEquals(0.20f, Oklch.toLab(p.art.deep)[0], 0.01f)
        assertEquals(0.30f, Oklch.toLab(p.art.mid)[0], 0.01f)
        assertEquals(0.945f, Oklch.toLab(p.pageLight.deep)[0], 0.01f)
        assertEquals(0.97f, Oklch.toLab(p.art.ink)[0], 0.01f)
        // The bold pass: chroma is at most the source's x CHROMA_GAIN (and the role's max).
        val src = Oklch.chroma(Oklch.toLab(0xFF2E7D8C.toInt()))
        assertTrue(Oklch.chroma(Oklch.toLab(p.art.glow)) <= src * ArtPalette.CHROMA_GAIN + 0.01f)
    }

    @Test
    fun aColouredTitleIsUnmistakablyItsHue() {
        // A red poster makes a red-tinted page: deep and mid carry real chroma in the red hue.
        val red = Oklch.toLab(0xFFB0202A.toInt())
        val p = ArtPalette.fromSwatches("red", red, 0.6f, red, 0.6f, false, ArtPalette.Source.BACKDROP)
        for (c in intArrayOf(p.pageDark.deep, p.pageDark.mid, p.art.deep, p.art.mid)) {
            val lab = Oklch.toLab(c)
            assertTrue("%08x C=%.3f".format(c, Oklch.chroma(lab)), Oklch.chroma(lab) >= 0.05f)
            val h = Oklch.hue(lab)
            val d = kotlin.math.abs(h - Oklch.hue(red)) % 360f
            assertTrue("hue $h", minOf(d, 360f - d) < 15f)
        }
        // A muted one still shows its hue (the chroma floor), never grey.
        val muted = Oklch.toLab(0xFF5A6470.toInt())
        val m = ArtPalette.fromSwatches("muted", muted, 0.8f, muted, 0.8f, false, ArtPalette.Source.BACKDROP)
        assertTrue(Oklch.chroma(Oklch.toLab(m.pageDark.deep)) >= 0.04f)
        // The light wash is tinted, not grey.
        assertTrue(Oklch.chroma(Oklch.toLab(p.pageLight.deep)) >= 0.02f)
    }

    @Test
    fun moodSeedsCarryWhiteLabels() {
        val seeds = intArrayOf(0xFF8E2430.toInt(), 0xFFC27C3A.toInt(), 0xFF6A4BC4.toInt(), 0xFFD9A520.toInt(), 0xFF2E7D8C.toInt(), 0xFFE0707A.toInt())
        for (s in seeds) {
            val p = ArtPalette.fromSeed("mood:%08x".format(s), s)
            assertEquals(ArtPalette.Source.MOOD, p.source)
            check("white on accent %08x".format(s), white, p.art.accent, 4.5)
            check("white on deep %08x".format(s), white, p.art.deep, 4.5)
            checkAll(p)
        }
    }

    @Test
    fun playLabelFallsBackToNearBlack() {
        val dark = Roles(0xFF102030.toInt(), 0, 0, 0, 0, 0)
        assertEquals(0xFF102030.toInt(), ArtPalette.playLabelOf(dark))
        val light = Roles(0xFF909090.toInt(), 0, 0, 0, 0, 0)
        assertEquals(ArtPalette.NEAR_BLACK, ArtPalette.playLabelOf(light))
    }

    @Test
    fun greyDominantTakesTheVividHue() {
        val grey = Oklch.toLab(0xFF808080.toInt())
        val vivid = Oklch.toLab(0xFF2050E0.toInt())
        val p = ArtPalette.fromSwatches("g", grey, 0.8f, vivid, 0.1f, false, ArtPalette.Source.BACKDROP)
        val deep = Oklch.toLab(p.art.mid)
        val hueDeep = Oklch.hue(deep)
        val hueVivid = Oklch.hue(vivid)
        val d = kotlin.math.abs(hueDeep - hueVivid) % 360f
        assertTrue("hue $hueDeep vs $hueVivid", minOf(d, 360f - d) < 12f)
    }
}
