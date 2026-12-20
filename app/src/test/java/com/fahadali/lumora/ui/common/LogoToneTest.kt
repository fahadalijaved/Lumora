package com.fahadali.lumora.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Channel logos on a plate that suits them (P71), their initials when there is no logo, and the
 * artwork's ambient colour (P68): the pure parts.
 */
class LogoToneTest {
    private val clear = 0x00000000
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    /** A 10 x 10 logo: [parts] (colour to share of the pixels), the rest transparent. */
    private fun logo(vararg parts: Pair<Int, Float>): IntArray {
        val px = IntArray(100) { clear }
        var i = 0
        for ((colour, share) in parts) repeat((share * 100).toInt()) { px[i++] = colour }
        return px
    }

    @Test fun aWhiteMarkOnTransparentIsLight() {
        assertEquals(LogoTone.Tone.LIGHT, LogoTone.classify(logo(white to 0.3f)))
        assertEquals("light grey and yellow read as light too", LogoTone.Tone.LIGHT,
            LogoTone.classify(logo(0xFFCCCCCC.toInt() to 0.2f, 0xFFFFD600.toInt() to 0.2f)))
    }

    @Test fun aBlackMarkOnTransparentIsDark() {
        assertEquals(LogoTone.Tone.DARK, LogoTone.classify(logo(black to 0.3f)))
        assertEquals("navy and charcoal", LogoTone.Tone.DARK,
            LogoTone.classify(logo(0xFF0A1F44.toInt() to 0.2f, 0xFF333333.toInt() to 0.2f)))
    }

    @Test fun aColourfulLogoIsMixed() {
        val rgb = logo(0xFFE53935.toInt() to 0.2f, 0xFF43A047.toInt() to 0.2f, 0xFF1E88E5.toInt() to 0.2f)
        assertEquals(LogoTone.Tone.MIXED, LogoTone.classify(rgb))
    }

    @Test fun lightAndDarkTogetherIsMixed() {
        // A white word with a heavy black outline: either plate would lose one of them.
        assertEquals(LogoTone.Tone.MIXED, LogoTone.classify(logo(white to 0.3f, black to 0.2f)))
        // A thin dark edge on a white mark is still a light logo.
        assertEquals(LogoTone.Tone.LIGHT, LogoTone.classify(logo(white to 0.45f, black to 0.05f)))
    }

    @Test fun softEdgesAndShadowsDoNotCount() {
        val faintShadow = 0x20000000
        assertEquals(LogoTone.Tone.LIGHT, LogoTone.classify(logo(white to 0.2f, faintShadow to 0.5f)))
    }

    @Test fun nothingSolidIsMixed() {
        assertEquals(LogoTone.Tone.MIXED, LogoTone.classify(IntArray(100) { clear }))
        assertEquals(LogoTone.Tone.MIXED, LogoTone.classify(IntArray(0)))
    }

    @Test fun luminanceIsWcags() {
        assertEquals(1.0, LogoTone.luminance(white), 1e-9)
        assertEquals(0.0, LogoTone.luminance(black), 1e-9)
        assertEquals(0.2126, LogoTone.luminance(0xFFFF0000.toInt()), 1e-4)
        // Alpha plays no part in the luminance itself.
        assertEquals(LogoTone.luminance(white), LogoTone.luminance(0x80FFFFFF.toInt()), 1e-9)
    }

    @Test fun initialsWithoutTheProviderNoise() {
        assertEquals("BO", ChannelLogo.initials("UK: BBC One HD"))
        assertEquals("M1", ChannelLogo.initials("|AR| MBC 1"))
        assertEquals("BS", ChannelLogo.initials("beIN SPORTS 1 FHD"))
        assertEquals("NE", ChannelLogo.initials("Netflix"))
        assertEquals("a short acronym stays whole", "CNN", ChannelLogo.initials("CNN"))
        assertEquals("only noise: the noise", "HD", ChannelLogo.initials("HD"))
        assertEquals("", ChannelLogo.initials(""))
        assertEquals("", ChannelLogo.initials("  --  "))
    }

    // ── Tile badges (TileBadges, P69): one status per tile, small badges on small tiles ──

    @Test fun oneStatusPerTileByPriority() {
        assertEquals(TileBadges.Status.LIVE, TileBadges.pick(live = true, newEpisode = true, top10 = true, isNew = true))
        assertEquals(TileBadges.Status.NEW_EPISODE, TileBadges.pick(newEpisode = true, top10 = true, isNew = true))
        assertEquals(TileBadges.Status.TOP10, TileBadges.pick(top10 = true, isNew = true))
        assertEquals(TileBadges.Status.NEW, TileBadges.pick(isNew = true))
        assertEquals(null, TileBadges.pick())
    }

    @Test fun smallTilesGetSmallBadges() {
        assertTrue("90dp at density 2.8125", TileBadges.compact((90 * 2.8125f).toInt(), 2.8125f))
        assertTrue("112dp is a normal tile", !TileBadges.compact((112 * 2.8125f).toInt(), 2.8125f))
        assertTrue("not measured yet: normal", !TileBadges.compact(0, 2.8125f))
    }
}
