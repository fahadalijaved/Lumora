package com.fahadali.lumora.ui.search

import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W5-LISTS: Search's poster grid decodes its posters at the grid's own tile width (the kit's poster
 * grid over the page inset), never at the kit's 160dp default.
 */
class SearchGridDecodeTest {

    @Test fun coverScreenTilesDecodeAtTheirWidth() {
        // The Fold's cover screen: 384dp, 16dp inset, three columns 8dp apart: (384 - 32 - 16) / 3.
        val grid = SearchMetrics(384).grid
        assertEquals(3, grid.columns)
        assertEquals(112f, grid.tileWidth.value, 0.01f)
        assertTrue("decoded smaller than the kit's default", grid.tileWidth < LumoraTileDefaults.PosterDecode)
        // One picture height for every column: 2:3 of the tile.
        assertEquals(168f, grid.posterHeight.value, 0.01f)
    }

    @Test fun unfoldedTilesDecodeAtTheirWidth() {
        val m = SearchMetrics(802)
        assertEquals(5, m.grid.columns)
        assertEquals(m.columns, m.grid.columns)
        // (802 - 48 - 32) / 5
        assertEquals(144.4f, m.grid.tileWidth.value, 0.01f)
    }
}
