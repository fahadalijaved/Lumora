package com.fahadali.lumora.ui.m3e.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.common.POSTER_GUTTER_DP
import com.fahadali.lumora.ui.common.posterGridColumns
import com.fahadali.lumora.ui.common.posterTileDp
import com.fahadali.lumora.ui.lumen.DeskMetrics

/**
 * A poster grid's shape for the width a page has (PosterGridRules: the kit's columns, never fewer
 * than three; 8dp gutters; the page inset at the sides): [columns] tiles [tileWidth] wide. The Fold's
 * cover screen (384dp, 16dp inset): 3 of about 112dp; unfolded (802dp, 24dp): 5 of about 144dp.
 * Never fixed-dp rows of tiles (CLAUDE.md "Sizing").
 */
@Immutable
data class LumoraPosterGridSpec(
    val columns: Int,
    val tileWidth: Dp,
    val inset: Dp,
    val gutter: Dp,
) {
    /**
     * A poster's picture height in this grid (2:3 of [tileWidth]): pass it as LumoraPosterTile's
     * `pictureHeight`, so every column's pictures are one height (the grid hands its columns a pixel
     * more or less) and the captions of a row share a baseline.
     */
    val posterHeight: Dp get() = tileWidth * 1.5f

    /** Between tiles across (and, as the View grid, a gutter's worth of room between rows is the caller's). */
    val horizontalArrangement: Arrangement.Horizontal get() = Arrangement.spacedBy(gutter)

    /** The grid's content padding: the page inset at the sides, [top] and [bottom] as the page needs. */
    fun contentPadding(top: Dp = 8.dp, bottom: Dp = 16.dp): PaddingValues =
        PaddingValues(start = inset, end = inset, top = top, bottom = bottom)
}

/**
 * The grid for a page [pageWidthDp] wide with [insetDp] at its sides; [minColumnDp] > 0 asks for
 * tiles at least that wide instead of the kit's columns. Pure.
 */
fun posterGridSpec(pageWidthDp: Int, insetDp: Int = CineSizes.insetDp(pageWidthDp), minColumnDp: Int = 0): LumoraPosterGridSpec {
    val content = (pageWidthDp - 2 * insetDp).toFloat().coerceAtLeast(0f)
    val columns = posterGridColumns(content, pageWidthDp, minColumnDp)
    return LumoraPosterGridSpec(columns, posterTileDp(content, columns).dp, insetDp.dp, POSTER_GUTTER_DP.dp)
}

/**
 * The width this page lays itself out in (dp): DeskMetrics.widthDp (the screen's; the desk's left
 * pane while a desk was up), read again whenever the configuration changes (a fold under a page
 * that stays). Pages size from this, never from screenWidthDp directly.
 */
@Composable
fun rememberPageWidthDp(): Int {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    return remember(config.screenWidthDp, config.screenHeightDp, config.orientation) { DeskMetrics.widthDp(context) }
}

/** [posterGridSpec] for the page this composes in (its width from [rememberPageWidthDp] by default). */
@Composable
fun rememberPosterGrid(
    pageWidthDp: Int = rememberPageWidthDp(),
    insetDp: Int = CineSizes.insetDp(pageWidthDp),
    minColumnDp: Int = 0,
): LumoraPosterGridSpec = remember(pageWidthDp, insetDp, minColumnDp) { posterGridSpec(pageWidthDp, insetDp, minColumnDp) }

/** What every poster grid shares beyond its shape (docs/M3E_MIGRATION.md "Lumora light"). */
object LumoraGridDefaults {
    /**
     * A grid poster's glow at rest (LumoraPosterTile's `glowRest`): a share of the halo lit in the
     * title's colour (its cached palette, else the page's), as Channels' grid and Library's tiles, so
     * a catalog grid is never rows of bare rectangles. At rest the glow only reads PaletteStore's
     * memory (no extraction, nothing per frame); pressed / selected still light it in full.
     */
    const val PosterGlowRest = 0.35f
}

/**
 * [count] tiles in rows of [columns] that fill the width they are given edge to edge: every column
 * [gutter] apart and of one width (the width minus the gutters, shared out; never a fixed dp width,
 * CLAUDE.md "Sizing"), a short last row keeps the columns' width (empty slots at its end), [rowGap]
 * between rows. [tile] gets its index and a modifier that fills its column (a channel tile takes
 * `fillWidth = true` with it). For a few tiles inside a page (the channel tiles' gallery, a card
 * pair); a long list is a LazyVerticalGrid of [rememberPosterGrid].
 */
@Composable
fun LumoraTileRow(
    count: Int,
    columns: Int,
    modifier: Modifier = Modifier,
    gutter: Dp = POSTER_GUTTER_DP.dp,
    rowGap: Dp = gutter,
    tile: @Composable (index: Int, modifier: Modifier) -> Unit,
) {
    val cols = columns.coerceAtLeast(1)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(rowGap)) {
        (0 until count).chunked(cols).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gutter)) {
                row.forEach { i -> Box(Modifier.weight(1f)) { tile(i, Modifier.fillMaxWidth()) } }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
