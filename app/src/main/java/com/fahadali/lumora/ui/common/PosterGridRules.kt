package com.fahadali.lumora.ui.common

import com.fahadali.lumora.data.Facts
import com.fahadali.lumora.data.TitleFacts
import com.fahadali.lumora.ui.cine.CineSizes
import kotlin.math.floor
import kotlin.math.max

/*
 * The poster grid's rules (columns, gutters, badge sizes, a tile's second line), moved out of
 * PosterGrid.kt unchanged (W1-KIT-TILES) so the Compose grids (LumoraGrid's rememberPosterGrid,
 * Search, the title page, the person sheet, Library, Discover, Channels) and the View grid share
 * one copy, and PosterGrid.kt can go once no View grid uses it. Pure.
 */

/** The gutter between poster tiles: 8dp (CineSizes.GAP_DP). */
internal const val POSTER_GUTTER_DP = 8

/** A poster grid never has fewer columns than this (stricter than the kit's two). */
internal const val MIN_GRID_COLUMNS = 3

/**
 * Grid tiles narrower than this (dp) take [TileBadges]' small badges. Wider than TileBadges' own
 * 100dp line: a grid's tiles are about 112dp on the Fold's 384dp cover screen (three columns), where
 * the normal NEW EPISODE pill and the bookmark don't fit side by side; unfolded (five columns of
 * about 144dp) they keep the normal ones.
 */
internal const val GRID_COMPACT_DP = 120f

/** A tile [widthPx] wide takes the small badges. Pure. */
internal fun compactBadges(widthPx: Int, density: Float): Boolean =
    TileBadges.compact(widthPx, density) || (widthPx > 0 && density > 0f && widthPx / density < GRID_COMPACT_DP)

/**
 * The status pill ([pillPx]: from the tile's start edge to the pill's end) and the bookmark
 * ([discPx]: its width and its margin from the end edge) fit on one tile [tilePx] wide with at least
 * [gapPx] between them. Pure.
 */
internal fun statusFitsBeside(pillPx: Int, discPx: Int, gapPx: Int, tilePx: Int): Boolean =
    pillPx + gapPx + discPx <= tilePx

/**
 * A poster grid's columns over [contentDp] (from the first tile's start edge to the last one's end):
 * the kit's ([CineSizes.gridColumns], for the tier of [screenWidthDp]), or, with [minColumnDp] > 0,
 * as many columns as fit tiles at least that wide; never fewer than [MIN_GRID_COLUMNS]. The Fold's
 * cover screen (352dp of content): 3; unfolded (754dp): 5. Pure.
 */
internal fun posterGridColumns(contentDp: Float, screenWidthDp: Int, minColumnDp: Int = 0): Int {
    val fit = if (minColumnDp > 0) {
        floor((contentDp + POSTER_GUTTER_DP) / (minColumnDp + POSTER_GUTTER_DP)).toInt()
    } else {
        CineSizes.gridColumns(contentDp, screenWidthDp)
    }
    return max(MIN_GRID_COLUMNS, fit)
}

/** A grid tile's width (dp) in [columns] columns over [contentDp] with 8dp gutters. Pure. */
internal fun posterTileDp(contentDp: Float, columns: Int): Float =
    if (columns <= 0) 0f else max(0f, (contentDp - (columns - 1) * POSTER_GUTTER_DP) / columns)

/**
 * A grid tile's second line (P31 phase 2): the title's facts ([Facts.line]: "2021 · Sci-Fi", a
 * series "2016–2021 · Drama"); without a year there, the year in an IPTV name ("Dune (2021)",
 * [Titles.year]) with the facts' first genre; null when there is neither. Pure.
 */
internal fun posterLine(facts: TitleFacts?, name: String): String? {
    if (facts?.year != null) return Facts.line(facts)
    val parts = listOfNotNull(Titles.year(name), facts?.genres?.firstOrNull()?.takeIf { it.isNotBlank() })
    return parts.joinToString(" · ").ifEmpty { null }
}
