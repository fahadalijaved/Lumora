package com.fahadali.lumora.ui.cine

import com.fahadali.lumora.ui.cine.CineSizes.Tier
import com.fahadali.lumora.ui.cine.CineSizes.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor

/**
 * Lumora Cinematic's sizes (docs/DESIGN_CINEMATIC.md 2 and 4.5) on the Fold's two screens: the cover
 * screen, 384 x 896dp (16dp inset), and unfolded, 802 x 890dp (24dp inset); plus the kit's other
 * pure parts (chip builders, the chip row's fit).
 */
class CineSizesTest {

    private val cover = 384
    private val unfolded = 802

    private fun assertDp(message: String, expected: Float, actual: Float) =
        assertEquals(message, expected, actual, 0.5f)

    // ── Tiers and the page inset ──

    @Test fun tiersChangeAt600And840() {
        assertEquals(Tier.COVER, CineSizes.tier(599))
        assertEquals(Tier.UNFOLDED, CineSizes.tier(600))
        assertEquals(Tier.UNFOLDED, CineSizes.tier(839))
        assertEquals(Tier.LARGE, CineSizes.tier(840))
        assertEquals(Tier.COVER, CineSizes.tier(cover))
        assertEquals(Tier.UNFOLDED, CineSizes.tier(unfolded))
    }

    @Test fun theInsetIs16_24_32() {
        assertEquals(16, CineSizes.insetDp(cover))
        assertEquals(24, CineSizes.insetDp(unfolded))
        assertEquals(32, CineSizes.insetDp(900))
        assertEquals("the last cover width", 16, CineSizes.insetDp(599))
        assertEquals(24, CineSizes.insetDp(600))
        assertEquals(24, CineSizes.insetDp(839))
        assertEquals(32, CineSizes.insetDp(840))
    }

    // ── Row tiles: w = (W - inset) / visible - 8 ──

    @Test fun coverScreenTiles() {
        val poster = CineSizes.tile(Tile.POSTER, cover)
        assertDp("poster w", 104f, poster.w)
        assertDp("poster h", 155f, poster.h)
        val featured = CineSizes.tile(Tile.FEATURED, cover)
        assertDp("featured w", 159f, featured.w)
        assertDp("featured h", 239f, featured.h)
        assertDp("ranked card", 208f, CineSizes.rankedCardWidth(cover))
        val ranked = CineSizes.tile(Tile.RANKED, cover)
        assertDp("ranked poster w", 139f, ranked.w)
        assertDp("ranked poster h (the card's width)", 208f, ranked.h)
        val wide = CineSizes.tile(Tile.WIDE, cover)
        assertDp("wide w", 246f, wide.w)
        assertDp("wide h", 138f, wide.h)
        val logo = CineSizes.tile(Tile.LOGO, cover)
        assertDp("logo w", 134f, logo.w)
        // 133.5 x 0.625 (the docs' 84 rounds the width first).
        assertDp("logo h", 83.5f, logo.h)
    }

    @Test fun unfoldedTiles() {
        val poster = CineSizes.tile(Tile.POSTER, unfolded)
        assertDp("poster w", 136f, poster.w)
        assertDp("poster h", 204f, poster.h)
        val featured = CineSizes.tile(Tile.FEATURED, unfolded)
        assertDp("featured w", 208f, featured.w)
        assertDp("featured h", 312f, featured.h)
        assertDp("ranked card", 270f, CineSizes.rankedCardWidth(unfolded))
        assertDp("ranked poster", 180f, CineSizes.tile(Tile.RANKED, unfolded).w)
        val wide = CineSizes.tile(Tile.WIDE, unfolded)
        assertDp("wide w", 291f, wide.w)
        assertDp("wide h", 164f, wide.h)
        val logo = CineSizes.tile(Tile.LOGO, unfolded)
        assertDp("logo w", 169f, logo.w)
        assertDp("logo h", 105.5f, logo.h)
    }

    @Test fun shapesKeepTheirRatios() {
        for (w in listOf(320, cover, 599, 600, unfolded, 840, 1280)) {
            val poster = CineSizes.tile(Tile.POSTER, w)
            assertEquals("poster 2:3 at $w", poster.w * 1.5f, poster.h, 0.01f)
            val wide = CineSizes.tile(Tile.WIDE, w)
            assertEquals("wide 16:9 at $w", wide.w * 9f / 16f, wide.h, 0.01f)
            val ranked = CineSizes.tile(Tile.RANKED, w)
            assertEquals("the ranked card is 1.5 posters at $w", CineSizes.rankedCardWidth(w), ranked.w * 1.5f, 0.01f)
        }
    }

    @Test fun theNextTileAlwaysPeeks() {
        // A 320dp phone and a 1280dp tablet: whole tiles, then a good part of the next one.
        for (w in listOf(320, cover, unfolded, 1280)) {
            for (t in listOf(Tile.POSTER, Tile.FEATURED, Tile.RANKED, Tile.WIDE, Tile.LOGO)) {
                val tileW = if (t == Tile.RANKED) CineSizes.rankedCardWidth(w) else CineSizes.tile(t, w).w
                val room = (w - CineSizes.insetDp(w)).toFloat()
                val pitch = tileW + CineSizes.GAP_DP
                val whole = floor(room / pitch)
                val peek = room - whole * pitch
                assertTrue("$t at $w: ${whole.toInt()} whole tiles", whole >= 1f)
                assertTrue("$t at $w peeks ${peek}dp", peek >= 16f)
            }
        }
        assertDp("a 320dp phone's poster", 84f, CineSizes.tile(Tile.POSTER, 320).w)
        assertDp("a 1280dp tablet's poster", 165f, CineSizes.tile(Tile.POSTER, 1280).w)
    }

    @Test fun aGivenInsetIsUsed() {
        // Library's 840dp column: its own width and inset.
        assertDp("poster with no inset", 384f / 3.3f - 8f, CineSizes.tile(Tile.POSTER, cover, insetDp = 0).w)
        assertDp("ranked card with no inset", 384f / 1.7f - 8f, CineSizes.rankedCardWidth(cover, insetDp = 0))
    }

    @Test fun nothingIsNegativeOnATinyScreen() {
        for (t in Tile.values()) {
            val s = CineSizes.tile(t, 0)
            assertTrue("$t w", s.w >= 0f)
            assertTrue("$t h", s.h >= 0f)
        }
    }

    // ── Column tiles ──

    @Test fun continueCards() {
        val c = CineSizes.tile(Tile.CONTINUE, cover)
        assertDp("cover w", 352f, c.w)
        assertDp("cover h", 198f, c.h)
        val u = CineSizes.tile(Tile.CONTINUE, unfolded)
        assertDp("unfolded w (at most 560)", 560f, u.w)
        assertDp("unfolded h", 315f, u.h)
        assertDp("in a given column", 300f, CineSizes.tile(Tile.CONTINUE, unfolded, columnDp = 300f).w)
    }

    @Test fun episodeStills() {
        val s = CineSizes.tile(Tile.STILL, cover)
        assertDp("cover w (352 x 0.38)", 134f, s.w)
        assertDp("cover h", 75f, s.h)
        assertDp("never under 128", 128f, CineSizes.tile(Tile.STILL, 320).w)
        assertDp("never over 220", 220f, CineSizes.tile(Tile.STILL, unfolded).w)
        assertDp("a column of 400", 152f, CineSizes.tile(Tile.STILL, unfolded, columnDp = 400f).w)
    }

    // ── Grids ──

    @Test fun gridColumns() {
        assertEquals("cover: 3 columns of about 112dp", 3, CineSizes.gridColumns(352f, cover))
        assertEquals("unfolded: 5 columns of about 144dp", 5, CineSizes.gridColumns(754f, unfolded))
        assertEquals("never under 2", 2, CineSizes.gridColumns(100f, 320))
        assertEquals("a 1280dp tablet", 9, CineSizes.gridColumns(1216f, 1280))
    }

    // ── The hero and the title header ──

    @Test fun heroHeight() {
        assertDp("cover: 62% of 896 (the docs: about 555)", 555.5f, CineSizes.heroHeightDp(cover, 896f))
        assertDp("unfolded: 56% of 890", 498f, CineSizes.heroHeightDp(unfolded, 890f))
        assertDp("a short phone: at least 420", 420f, CineSizes.heroHeightDp(320, 568f))
        assertDp("a narrow tall phone: W x 1.45", 522f, CineSizes.heroHeightDp(360, 1000f))
        assertDp("a tablet: 55% of 800", 440f, CineSizes.heroHeightDp(1280, 800f))
        assertDp("a tall tablet: at most 600", 600f, CineSizes.heroHeightDp(1280, 1600f))
        assertDp("unfolded and tall: W x 0.64 (the 560 cap is never reached under 840)", 537f, CineSizes.heroHeightDp(839, 1400f))
        assertDp("unfolded: at least 400", 400f, CineSizes.heroHeightDp(700, 600f))
        // The cover screen sideways (896 x 384): under the tab bar, never taller than the window.
        assertDp("a short window: H less the bar and air", 296f, CineSizes.heroHeightDp(896, 384f))
        assertDp("a short window: the nav inset too", 280f, CineSizes.heroHeightDp(896, 384f, CineSizes.SHORT_BOTTOM_DP + 16f))
        assertDp("a short window's logo: 25% of it", 96f, CineSizes.heroLogoBox(400f, 896, 384f).h)
    }

    @Test fun titleHeaderHeight() {
        assertDp("cover: 64% of 896", 573f, CineSizes.titleHeaderHeightDp(cover, 896f))
        assertDp("unfolded: 56% of 890", 498f, CineSizes.titleHeaderHeightDp(unfolded, 890f))
        assertDp("cover: at least 480", 480f, CineSizes.titleHeaderHeightDp(320, 568f))
        assertDp("cover: at most 600", 600f, CineSizes.titleHeaderHeightDp(cover, 1200f))
        assertDp("unfolded: at least 400", 400f, CineSizes.titleHeaderHeightDp(700, 600f))
        assertDp("unfolded: at most 540", 540f, CineSizes.titleHeaderHeightDp(unfolded, 1200f))
        assertDp("large: at most 560", 560f, CineSizes.titleHeaderHeightDp(1280, 1600f))
    }

    /** The cover screen's header ends a title block under its picture, not 100dp of black later. */
    @Test fun titleCoverHeaderFollowsItsPicture() {
        val art = CineSizes.titleArtHeightDp(cover.toFloat(), 555f)
        assertDp("384 x 896", 457.2f, CineSizes.titleCoverHeaderDp(555f, art))
        assertDp("a short window is left as it was", 352f, CineSizes.titleCoverHeaderDp(352f, CineSizes.titleArtHeightDp(320f, 352f)))
        assertDp("a picture as tall as the header", 400f, CineSizes.titleCoverHeaderDp(400f, 400f))
    }

    @Test fun textColumnAndLogoBox() {
        assertDp("cover column", 352f, CineSizes.columnDp(cover))
        assertDp("unfolded column (W x 0.5)", 401f, CineSizes.columnDp(unfolded))
        assertDp("the widest unfolded column", 419.5f, CineSizes.columnDp(839))
        assertDp("large column (W x 0.45, at most 560)", 560f, CineSizes.columnDp(1280))
        val hero = CineSizes.logoBox(352f, cover, title = false)
        assertDp("hero logo w", 218f, hero.w)
        assertDp("hero logo h (cover)", 96f, hero.h)
        val heroWide = CineSizes.logoBox(CineSizes.columnDp(unfolded), unfolded, title = false)
        assertDp("hero logo w unfolded (at most 300)", 249f, heroWide.w)
        assertDp("hero logo h wider", 120f, heroWide.h)
        assertDp("hero logo never over 300", 300f, CineSizes.logoBox(560f, 1280, title = false).w)
        val title = CineSizes.logoBox(352f, cover, title = true)
        assertDp("title logo w", 246f, title.w)
        assertDp("title logo h", 100f, title.h)
        assertDp("title logo never over 320", 320f, CineSizes.logoBox(560f, 1280, title = true).w)
    }
}
