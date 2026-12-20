package com.fahadali.lumora.multiview

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup

/**
 * Lays visible children out in a grid of picture-shaped cells. One visible child (a maximised
 * tile) takes the whole area. More: the columns are picked so each 16:9 picture is as big as it
 * can be (two or four side by side / 2x2 on a wide window, one column on a portrait one, the cover
 * screen), and a cell is a 16:9 picture: never taller (its name sits right under the video, not at
 * the bottom of a tall black void) and never wider (two tiles stacked full width on the unfolded,
 * nearly square screen were 2.5:1, the picture between big black side bars, round 4). The block of
 * cells is centred across and anchored at the top, right under the toolbar's band (centred
 * vertically, the unfolded 2x2 left an empty band above the first row and another under the
 * grid, round 1 critics: an unfinished page, not a wall of screens); [onBlockInset] hands the block's extra side inset to the host
 * so the floating toolbar still lines up with the tiles' outer edges. GONE children are skipped,
 * which is how "maximize" works.
 * When the block leaves more than a quarter of the height empty (a tall portrait window: two
 * tiles stacked on the cover screen), it moves to the optical centre of the room under the band.
 * The top [TOOLBAR_BAND_DP] (under the padding) is the floating toolbar's own band: no tile is laid
 * under it, so the toolbar never covers a picture or sits inside the marked tile's ring. The band
 * stays when the toolbar hides (the SurfaceViews never relayout on a fade).
 */
class TileGridLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    private val gap = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8f, resources.displayMetrics).toInt()
    private val band = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, TOOLBAR_BAND_DP.toFloat(), resources.displayMetrics).toInt()

    private val visibleChildren get() = (0 until childCount).map(::getChildAt).filter { it.visibility != View.GONE }

    /** Columns, rows, a cell's width and height, and the block's top offset in [h]. */
    private data class Cells(val cols: Int, val rows: Int, val cw: Int, val ch: Int, val top: Int, val left: Int = 0)

    /** The block's side inset inside the padding (px), each time it changes; the host lines the toolbar up with it. */
    var onBlockInset: ((Int) -> Unit)? = null
    private var lastInset = -1

    private fun cells(n: Int, w: Int, h: Int): Cells {
        if (n <= 1) return Cells(1, 1, w.coerceAtLeast(0), h.coerceAtLeast(0), 0)
        // The column count that gives each 16:9 picture the largest area (ties: fewer columns, 2x2 over 3 + 1).
        var best: Cells? = null
        var bestArea = -1L
        for (cols in 1..n) {
            val rows = (n + cols - 1) / cols
            // A row with nothing in it (2 cols for 2 tiles laid 2x2) is never better.
            if (cols > 1 && (rows - 1) * cols >= n) continue
            val cw = ((w - gap * (cols - 1)) / cols).coerceAtLeast(0)
            val room = ((h - gap * (rows - 1)) / rows).coerceAtLeast(0)
            // Never taller than the picture (a portrait cell was a thin band of video in a black void).
            val ch = minOf(room, cw * 9 / 16)
            val picW = minOf(cw, ch * 16 / 9)
            val area = picW.toLong() * ch
            if (area > bestArea) {
                bestArea = area
                // Never wider than the picture either: the cell hugs it, and the block is centred
                // across, anchored under the toolbar's band (what is left lies under the grid).
                val usedW = cols * picW + gap * (cols - 1)
                best = Cells(cols, rows, picW, ch, 0, ((w - usedW) / 2).coerceAtLeast(0))
            }
        }
        val b = best!!
        // A tall window (the portrait cover screen, two tiles stacked) leaves far more room under
        // the block than a gap: anchored at the top, the bottom ~45% was empty page (round 3
        // critics). Then the block sits at the optical centre of what is left (40% above, 60%
        // under). A small remainder (the unfolded 2x2) stays under the grid, the block right
        // under the toolbar's band (round 1).
        val usedH = b.rows * b.ch + gap * (b.rows - 1)
        val spare = h - usedH
        return if (spare > h * TALL_SPARE) b.copy(top = (spare * OPTICAL_TOP).toInt()) else b
    }

    private companion object {
        /** Above this share of the height left over, the block moves off the top. */
        const val TALL_SPARE = 0.25f
        /** The share of the left-over height above the block (the rest lies under it). */
        const val OPTICAL_TOP = 0.4f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fullW = MeasureSpec.getSize(widthMeasureSpec)
        val fullH = MeasureSpec.getSize(heightMeasureSpec)
        val w = fullW - paddingLeft - paddingRight
        val h = fullH - paddingTop - band - paddingBottom
        val kids = visibleChildren
        val c = cells(kids.size, w, h)
        kids.forEach {
            it.measure(MeasureSpec.makeMeasureSpec(c.cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(c.ch, MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(fullW, fullH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l - paddingLeft - paddingRight
        val h = b - t - paddingTop - band - paddingBottom
        val kids = visibleChildren
        val c = cells(kids.size, w, h)
        kids.forEachIndexed { i, v ->
            val col = i % c.cols
            val row = i / c.cols
            val x = paddingLeft + c.left + col * (c.cw + gap)
            val y = paddingTop + band + c.top + row * (c.ch + gap)
            v.layout(x, y, x + c.cw, y + c.ch)
        }
        if (c.left != lastInset) {
            lastInset = c.left
            val inset = c.left
            // Not from inside layout: the toolbar relays out with it.
            post { onBlockInset?.invoke(inset) }
        }
    }
}
