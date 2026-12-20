@file:OptIn(ExperimentalFoundationApi::class)

package com.fahadali.lumora.tv.kit

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/*
 * How a TV list brings its focused item into view (TV wave 1, W1-FOCUS). REQUIRED on every TV list
 * (TvComposeRulesTest): on a leanback device foundation 1.13's default is PivotBringIntoViewSpec(0.3),
 * which parks the focused item at 30% of the list and breaks the fixed left anchor and the top snap
 * (TvFocusKitScreenTest renders the difference). Provide one with [TvScroll] (or
 * CompositionLocalProvider(LocalBringIntoViewSpec provides ...)) around the list: a nested list reads
 * the nearest one, so a rows column under [NoScrollSpec] holds rows under an [AnchorSpec].
 *
 * - [AnchorSpec]: rows. The focused card's leading edge at the content start (112dp, the old
 *   TvAlignedLayoutManager's padding edge), every move, both ways; the list's own ends clamp it.
 * - [TopSnapSpec]: UNIFORM grids (every row the same height): the focused grid row at a fixed top.
 *   Not for a column of rows: it sees the focused CARD's rect, so rows with different header heights
 *   would snap unevenly; the rows column uses [NoScrollSpec] and scrolls the ROW itself.
 * - [KeylineSpec]: Sources (the focused source a third of the way down).
 * - [ContextRowsSpec]: panels (a row of context above and below the focused row, as TvPanelKit's
 *   ContextRows did).
 * - [NoScrollSpec]: lists that scroll explicitly (the rows column, the title page's sections).
 *
 * The scroll's own motion: Compose's bring-into-view animation (BringIntoViewSpec's default spring,
 * stiffness 1500, no bounce), kept as it is. scrollAnimationSpec is deprecated in 1.13 and none of
 * these specs overrides it. Measured against NoScrollSpec + animateScrollBy(tween 200 ms DECELERATE,
 * the View rows' smoothScrollBy) in TvFocusKitScreenTest (tv_focus_kit_scroll.txt): one press
 * settles in about the same time (the spring ~0.2-0.3 s to within a pixel, the tween 0.2 s), and on
 * a held D-pad (a step every 85 ms) the spring re-targets from where it is with its speed kept, so
 * the row glides; the tween restarts from rest on every step and stutters. Compose's own wins, and
 * a list needs no per-list scrolling code. The View rows' 260 ms vertical variant belongs to the
 * rows column's explicit scroll (W2-ROWS).
 *
 * The rect each spec sees is the focused node's bounds after the layer transforms between it and the
 * list: put a tile's focus target (tvClickable) BEFORE its lift (tvCardFocus / tvLift) in the chain,
 * so the anchored rect is the card's layout box, not its scaled, lifting copy.
 */

/** The TV kit's list geometry. */
object TvScrollSpecs {
    /** The content start of the browse pages (TvMainActivity.CONTENT_START): rows anchor here. */
    val CONTENT_START: Dp = 112.dp

    /** Where Sources keeps its focused row: a third of the way down. */
    const val SOURCES_KEYLINE: Float = 0.33f

    /**
     * The smallest scroll that shows [offset, offset + size] whole in [containerSize]: 0 when it is
     * already in view or when it is larger than the viewport and covers it. What [ContextRowsSpec]
     * falls back to when the rows of context don't fit.
     */
    fun minimal(offset: Float, size: Float, containerSize: Float): Float {
        val trailing = offset + size
        return when {
            offset >= 0f && trailing <= containerSize -> 0f
            offset < 0f && trailing > containerSize -> 0f
            abs(offset) < abs(trailing - containerSize) -> offset
            else -> trailing - containerSize
        }
    }
}

/**
 * Rows: the focused card's leading edge goes to [startPx] from the list's leading edge (the content
 * start), on every move, both ways (the old TvAlignedLayoutManager: always aligned to the padding).
 * A card larger than the list is aligned the same way. At the list's ends the list clamps the
 * scroll, so the first cards sit at the content padding and the last ones where the end allows.
 */
@Immutable
class AnchorSpec(val startPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - startPx

    override fun equals(other: Any?) = other is AnchorSpec && other.startPx == startPx

    override fun hashCode() = startPx.hashCode()

    override fun toString() = "AnchorSpec($startPx)"
}

/**
 * Uniform grids: the focused grid row's top goes to [topPx] from the grid's top, on every move. The
 * rect is the focused CARD's: only for grids whose rows are all the same height (see the file's
 * notes). A row taller than the grid is aligned the same way (its top shows).
 */
@Immutable
class TopSnapSpec(val topPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - topPx

    override fun equals(other: Any?) = other is TopSnapSpec && other.topPx == topPx

    override fun hashCode() = topPx.hashCode()

    override fun toString() = "TopSnapSpec($topPx)"
}

/**
 * Sources: the focused item's leading edge at [fraction] of the list (0.33: a third of the way down),
 * unless the item would then run past the list's end, when its trailing edge goes to the end. An
 * item larger than the list shows its leading edge at the start.
 */
@Immutable
class KeylineSpec(val fraction: Float = TvScrollSpecs.SOURCES_KEYLINE) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (size >= containerSize) return offset
        val keyline = fraction * containerSize
        val target = if (containerSize - keyline < size) containerSize - size else keyline
        return offset - target
    }

    override fun equals(other: Any?) = other is KeylineSpec && other.fraction == fraction

    override fun hashCode() = fraction.hashCode()

    override fun toString() = "KeylineSpec($fraction)"
}

/**
 * Panels: [rows] rows of context (each the focused row's own size plus [gapPx]) stay in view above
 * and below the focused row; inside that band nothing scrolls. Where the band doesn't fit (a short
 * panel, a row taller than a third of it), the smallest scroll that shows the row whole
 * ([TvScrollSpecs.minimal]).
 */
@Immutable
class ContextRowsSpec(val rows: Int = 1, val gapPx: Float = 0f) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val context = rows * (size + gapPx)
        val minLeading = context
        val maxTrailing = containerSize - context
        if (maxTrailing - minLeading < size) return TvScrollSpecs.minimal(offset, size, containerSize)
        val trailing = offset + size
        return when {
            offset < minLeading -> offset - minLeading
            trailing > maxTrailing -> trailing - maxTrailing
            else -> 0f
        }
    }

    override fun equals(other: Any?) = other is ContextRowsSpec && other.rows == rows && other.gapPx == gapPx

    override fun hashCode() = 31 * rows + gapPx.hashCode()

    override fun toString() = "ContextRowsSpec($rows, $gapPx)"
}

/**
 * Lists that scroll explicitly (the rows column: animateScrollToItem so the ROW's top lands at the
 * top whatever its header; the title page's sections): focus never scrolls them. A focused item's
 * request still goes on to the lists around this one.
 */
@Immutable
object NoScrollSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f

    override fun toString() = "NoScrollSpec"
}

/** [content] (a TV list) with [spec] as its bring-into-view spec. */
@Composable
fun TvScroll(spec: BringIntoViewSpec, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** An [AnchorSpec] at [start] (the content start by default), remembered per density. */
@Composable
fun rememberAnchorSpec(start: Dp = TvScrollSpecs.CONTENT_START): AnchorSpec {
    val px = with(LocalDensity.current) { start.toPx() }
    return remember(px) { AnchorSpec(px) }
}

/** A [TopSnapSpec] at [top], remembered per density. */
@Composable
fun rememberTopSnapSpec(top: Dp): TopSnapSpec {
    val px = with(LocalDensity.current) { top.toPx() }
    return remember(px) { TopSnapSpec(px) }
}

/** A [ContextRowsSpec] of [rows] rows, rows [gap] apart, remembered per density. */
@Composable
fun rememberContextRowsSpec(rows: Int = 1, gap: Dp = 0.dp): ContextRowsSpec {
    val px = with(LocalDensity.current) { gap.toPx() }
    return remember(rows, px) { ContextRowsSpec(rows, px) }
}
