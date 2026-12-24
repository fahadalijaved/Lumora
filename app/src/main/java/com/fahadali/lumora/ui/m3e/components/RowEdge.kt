package com.fahadali.lumora.ui.m3e.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.min

/** The row's edges for the tile being composed ([RowEdge]); null: the row runs off the screen as it always did. */
val LocalRowEdge = staticCompositionLocalOf<RowEdge?> { null }

/**
 * Item [index] of a row at the screen's edges, as M3 Expressive's carousel has it (2026-12-24): a picture that leaves narrows into a
 * strip with round corners instead of being cut by the screen, and the next one grows the same way. Only its outline changes, read
 * in the layer phase from where the list says the item is: nothing is composed or measured while the row scrolls.
 */
@Stable
class RowEdge(private val state: LazyListState, private val index: Int, private val marginPx: Float) {

    /** How much of what is written on the picture shows: gone before the edge cuts through it ("★ 8" of 8.3). */
    internal fun words(): Float {
        val info = state.layoutInfo
        val items = info.visibleItemsInfo
        for (i in items.indices) {
            val item = items[i]
            if (item.index != index) continue
            val at = item.offset - info.viewportStartOffset
            val room = info.viewportEndOffset - info.viewportStartOffset
            return RowEdgeRules.words(item.size.toFloat(), marginPx - at, at + item.size - (room - marginPx))
        }
        return 1f
    }

    /** [base] as it is while the item stands clear of both edges, else with what lies past them cut off. */
    internal fun shape(base: Shape): Shape {
        val info = state.layoutInfo
        val items = info.visibleItemsInfo
        for (i in items.indices) {
            val item = items[i]
            if (item.index != index) continue
            val room = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
            val at = (item.offset - info.viewportStartOffset).toFloat()
            val start = marginPx - at
            val end = at + item.size - (room - marginPx)
            return if (start <= 0f && end <= 0f) base else EdgeShape(base, item.size.toFloat(), start.coerceAtLeast(0f), end.coerceAtLeast(0f))
        }
        return base
    }
}

/** What is left of a picture between the edges, pure (RowEdgeTest): from and to, in its own pixels from its start. */
internal object RowEdgeRules {
    /** 1 while the item is whole, 0 from a fifth of it past an edge. */
    fun words(item: Float, start: Float, end: Float): Float = if (item <= 0f) 1f else (1f - maxOf(start, end, 0f) / (item * 0.2f)).coerceIn(0f, 1f)

    /**
     * A picture [width] wide at the end of an item [item] wide (a ranked card's numeral stands before it), with [start] and
     * [end] pixels of the item past the edges.
     */
    fun left(width: Float, item: Float, start: Float, end: Float): Pair<Float, Float> {
        val before = (item - width).coerceAtLeast(0f)
        val from = (start - before).coerceIn(0f, width)
        return from to (width - end).coerceIn(from, width)
    }
}

private data class EdgeShape(val base: Shape, val item: Float, val start: Float, val end: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val whole = base.createOutline(size, layoutDirection, density)
        val (from, to) = RowEdgeRules.left(size.width, item, start, end)
        if (from <= 0f && to >= size.width) return whole
        val rtl = layoutDirection == LayoutDirection.Rtl
        val x0 = if (rtl) size.width - to else from
        val x1 = if (rtl) size.width - from else to
        val most = min(x1 - x0, size.height) / 2f
        fun round(r: CornerRadius) = min(r.x, most).let { CornerRadius(it, it) }
        val r = when (whole) {
            is Outline.Rounded -> whole.roundRect
            else -> RoundRect(0f, 0f, size.width, size.height)
        }
        return Outline.Rounded(
            RoundRect(
                x0, 0f, x1, size.height,
                round(r.topLeftCornerRadius), round(r.topRightCornerRadius), round(r.bottomRightCornerRadius), round(r.bottomLeftCornerRadius),
            ),
        )
    }
}
