package com.fahadali.lumora.ui.m3e.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite

/**
 * This grid at the width it is really laid out in ([width]: the grid's own width, its inset
 * included): the same columns, inset and gutter, its tiles shared out of that width. Pure.
 *
 * A spec comes from the page's width (DeskMetrics.widthDp, the screen's), but a grid can be narrower
 * than that: a section in MainActivity's container beside the navigation rail (840dp and wider: the
 * Fold's cover and inner screens in landscape), or a page inside the safe-drawing sides (a camera
 * cut-out, a side nav bar). There the spec's tile is wider than the real cell, so a picture
 * [LumoraPosterGridSpec.posterHeight] tall was cropped (W5-LISTS review): fitted, the picture is
 * 2:3 of the real cell and a poster is decoded at the size it is drawn.
 */
fun LumoraPosterGridSpec.fittedTo(width: Dp): LumoraPosterGridSpec {
    if (!width.isFinite || columns <= 0) return this
    val content = (width - inset * 2).coerceAtLeast(0.dp)
    val tile = ((content - gutter * (columns - 1)) / columns).coerceAtLeast(0.dp)
    return if (tile == tileWidth) this else copy(tileWidth = tile)
}

/**
 * A box as wide as it is given that hands [content] [spec] fitted to its width ([fittedTo]), from
 * the first frame (its constraints, not a measured size a frame late). Put the grid in it filling
 * it, with the spec's inset as its side padding.
 */
@Composable
fun FittedPosterGridBox(
    spec: LumoraPosterGridSpec,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(LumoraPosterGridSpec) -> Unit,
) {
    BoxWithConstraints(modifier) {
        val fitted = remember(spec, maxWidth) { spec.fittedTo(maxWidth) }
        content(fitted)
    }
}
