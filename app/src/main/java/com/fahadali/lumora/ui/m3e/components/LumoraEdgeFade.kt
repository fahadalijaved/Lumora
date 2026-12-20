package com.fahadali.lumora.ui.m3e.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp

/**
 * A scrolling area's top edge melting away under what sits over it (Search's results under the
 * filter chips, the channel guide's day under its tabs): the [edge]-tall strip at the top is masked
 * by a ramp from `1 - amount` (its top) to whole (its foot), so a tile scrolled up there leaves
 * through a soft fade instead of a hard cut.
 *
 * W5 rule 2 (docs/M3E_MIGRATION.md "Performance (W5)"): no full-size Offscreen layer over scrolling
 * content. The content is drawn as it is, clipped below the strip, and once more inside a
 * `saveLayer` bounded to the strip alone, where the ramp masks it. The ramp (a brush) and the
 * layer's paint are built once per size ([drawWithCache]), never per frame. While [amount] is 0
 * (nothing is cut, the list is at its top) the content is drawn once as it is: no layer, no clip.
 *
 * [amount] (0..1) is read in DRAW (a scroll state, an animation): a change redraws, never recomposes.
 * The mask is the DstIn ramp `lerp(1 - amount, 1, y / edge)`, drawn as its inverse with DstOut at
 * [amount]'s alpha (the same pixels), so one brush serves every amount.
 */
fun Modifier.lumoraTopEdgeFade(edge: Dp, amount: () -> Float): Modifier = drawWithCache {
    val edgePx = edge.toPx()
    val strip = edgePx.coerceIn(0f, size.height)
    // Opaque at the top (cut most), clear at the strip's foot (kept whole).
    val ramp = Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = 0f, endY = edgePx)
    val paint = Paint()
    val bounds = Rect(0f, 0f, size.width, strip)
    val stripSize = Size(size.width, strip)
    onDrawWithContent {
        val a = amount().coerceIn(0f, 1f)
        if (a <= 0f || strip <= 0f) {
            drawContent()
            return@onDrawWithContent
        }
        // Below the strip: as it is.
        clipRect(top = strip) { this@onDrawWithContent.drawContent() }
        // The strip: its own small layer, masked by the ramp.
        val canvas = drawContext.canvas
        canvas.saveLayer(bounds, paint)
        clipRect(bottom = strip) { this@onDrawWithContent.drawContent() }
        drawRect(ramp, size = stripSize, alpha = a, blendMode = BlendMode.DstOut)
        canvas.restore()
    }
}
