package com.fahadali.lumora.ui.common

import com.fahadali.lumora.ui.details.PersonRows
import com.fahadali.lumora.ui.m3e.components.posterGridSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The grid tile's badges and columns (PosterGridRules.kt, and the Compose kit's LumoraGrid on top of
 * them; Lumora Cinematic, D-05): three columns of about
 * 112dp on the Fold's 384dp cover screen (16dp inset, 8dp gutters), five of about 144dp unfolded
 * (802dp, 24dp inset).
 */
class PosterBadgesTest {

    /** The Fold's density (450 dpi). */
    private val fold = 450f / 160f

    private fun px(dp: Int) = (dp * fold).toInt()

    @Test
    fun coverScreenTilesTakeTheSmallBadges() {
        // Three columns on the 384dp cover screen: ~112dp tiles.
        assertTrue(compactBadges(px(112), fold))
        // A narrower phone (3 columns of ~91dp on a 320dp screen): under TileBadges' own line too.
        assertTrue(compactBadges(px(90), fold))
        assertTrue(compactBadges(px(119), fold))
    }

    @Test
    fun wideTilesKeepTheNormalBadges() {
        // Unfolded: five columns of ~144dp.
        assertFalse(compactBadges(px(144), fold))
        assertFalse(compactBadges(px(130), fold))
        // Just past the grid line (120dp).
        assertFalse(compactBadges(px(GRID_COMPACT_DP.toInt() + 1), fold))
    }

    @Test
    fun anUnknownWidthIsNotCompact() {
        assertFalse(compactBadges(0, fold))
        assertFalse(compactBadges(px(90), 0f))
    }

    @Test
    fun statusAndBookmarkShareATileOnlyWhenBothFit() {
        // A 112dp tile at 450 dpi: a small NEW EPISODE pill (~78dp from the edge) and the 18dp disc
        // 4dp from the end, 4dp apart.
        assertTrue(statusFitsBeside(pillPx = px(78), discPx = px(22), gapPx = px(4), tilePx = px(112)))
        assertFalse(statusFitsBeside(pillPx = px(89), discPx = px(28), gapPx = px(4), tilePx = px(112)))
        // Exactly full still fits.
        assertTrue(statusFitsBeside(pillPx = 60, discPx = 36, gapPx = 4, tilePx = 100))
        assertFalse(statusFitsBeside(pillPx = 61, discPx = 36, gapPx = 4, tilePx = 100))
    }

    @Test
    fun theCoverScreenHasThreeColumnsOfAbout112dp() {
        // 384dp less the 16dp inset on each side.
        val content = 384f - 2 * 16f
        val cols = posterGridColumns(content, 384)
        assertEquals(3, cols)
        assertEquals(112f, posterTileDp(content, cols), 0.01f)
        assertTrue("small badges there", compactBadges(px(112), fold))
    }

    @Test
    fun unfoldedHasFiveColumnsOfAbout144dp() {
        // 802dp less the 24dp inset on each side.
        val content = 802f - 2 * 24f
        val cols = posterGridColumns(content, 802)
        assertEquals(5, cols)
        assertEquals(144.4f, posterTileDp(content, cols), 0.01f)
        assertFalse("normal badges there", compactBadges(px(144), fold))
    }

    @Test
    fun neverFewerThanThreeColumns() {
        // A 320dp phone: the kit would give two columns of 140dp; the grid keeps its stricter three.
        assertEquals(MIN_GRID_COLUMNS, posterGridColumns(320f - 32f, 320))
        assertEquals(3, posterGridColumns(0f, 384))
        // A tablet (1280dp, 32dp inset): tiles of at least 128dp.
        val wide = 1280f - 64f
        val cols = posterGridColumns(wide, 1280)
        assertEquals(9, cols)
        assertTrue(posterTileDp(wide, cols) >= 128f)
    }

    @Test
    fun aGivenSmallestColumnWins() {
        // 116dp tiles (the old rule) on the unfolded content: six columns.
        assertEquals(6, posterGridColumns(754f, 802, minColumnDp = 116))
        // ...and still never fewer than three.
        assertEquals(3, posterGridColumns(200f, 384, minColumnDp = 116))
    }

    @Test
    fun thePersonSheetsGridIsThreeColumnsFoldedAndFourInTheUnfoldedSheet() {
        // PageSheet's width: the whole cover screen; 92% of a wider one, 640dp at most.
        assertEquals(384f, PersonRows.sheetWidthDp(384), 0.01f)
        assertEquals(552f, PersonRows.sheetWidthDp(600), 0.01f)
        assertEquals(640f, PersonRows.sheetWidthDp(802), 0.01f)
        // Less the page inset on each side (16dp folded, 24dp unfolded).
        assertEquals(3, posterGridColumns(PersonRows.sheetWidthDp(384) - 2 * 16f, 384))
        val unfolded = PersonRows.sheetWidthDp(802) - 2 * 24f
        assertEquals(4, posterGridColumns(unfolded, 802))
        assertEquals(142f, posterTileDp(unfolded, 4), 0.01f)
    }

    @Test
    fun tileWidthsNeverGoNegative() {
        assertEquals(0f, posterTileDp(10f, 3), 0.001f)
        assertEquals(0f, posterTileDp(352f, 0), 0.001f)
    }

    @Test
    fun theComposeGridSpecIsTheSameRules() {
        // The cover screen: 3 columns of 112dp on the 16dp inset, 8dp gutters.
        val cover = posterGridSpec(384)
        assertEquals(3, cover.columns)
        assertEquals(112f, cover.tileWidth.value, 0.01f)
        assertEquals(16f, cover.inset.value, 0.01f)
        assertEquals(POSTER_GUTTER_DP.toFloat(), cover.gutter.value, 0.01f)
        // Unfolded: 5 of about 144dp on the 24dp inset.
        val unfolded = posterGridSpec(802)
        assertEquals(5, unfolded.columns)
        assertEquals(144.4f, unfolded.tileWidth.value, 0.01f)
        assertEquals(24f, unfolded.inset.value, 0.01f)
        // A given inset and smallest column, as the rules take them.
        assertEquals(posterGridColumns(754f, 802, minColumnDp = 116), posterGridSpec(802, 24, minColumnDp = 116).columns)
        // Columns times tiles plus gutters fill the content exactly.
        val content = 802f - 48f
        assertEquals(content, unfolded.columns * unfolded.tileWidth.value + (unfolded.columns - 1) * unfolded.gutter.value, 0.01f)
    }
}
