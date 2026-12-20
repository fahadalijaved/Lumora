@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.tv.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.components.LumoraLoading

/** The progress line's sizes and tracks. */
object TvProgressDefaults {
    /** A card's or a row's line. */
    val Height: Dp = 4.dp

    /** The track on the page: onSurface at this share. */
    const val TRACK_ON_PAGE = 0.16f

    /** The track over a picture: white at this share (the phone tiles' track). */
    const val TRACK_ON_ART = 0.32f

    /** A loading indicator's size inside a row, a chip or a button. */
    val LoadingSize: Dp = 32.dp
}

/**
 * How far through something is (Continue watching, an episode, a programme): a FLAT line, rounded,
 * [color] (the scheme's primary on the page; a title's art.glow on its art) over a quiet track
 * ([onArt]: white 32% over a picture; else onSurface 16%). Static at rest: [progress] is read in
 * DRAW only, so a moving value redraws the line and never recomposes anything (a State read inside
 * it is enough to keep it current). Right-to-left fills from the right. Width: the caller's.
 */
@Composable
fun TvProgressLine(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    onArt: Boolean = false,
    trackColor: Color = if (onArt) Color.White.copy(alpha = TvProgressDefaults.TRACK_ON_ART) else MaterialTheme.colorScheme.onSurface.copy(alpha = TvProgressDefaults.TRACK_ON_PAGE),
    height: Dp = TvProgressDefaults.Height,
) {
    Spacer(
        modifier
            .height(height)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress().coerceIn(0f, 1f), 0f..1f) }
            .drawBehind {
                val r = CornerRadius(size.height / 2f)
                drawRoundRect(trackColor, cornerRadius = r)
                val w = size.width * progress().coerceIn(0f, 1f)
                if (w > 0f) {
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f
                    drawRoundRect(color, topLeft = Offset(x, 0f), size = Size(w, size.height), cornerRadius = r)
                }
            },
    )
}

/**
 * Lumora's loading shapes, small (M3E's LoadingIndicator through the kit's LumoraLoading; [contained]
 * for a wait that owns a block), composed ONLY while [loading]: nothing animates, and no frame is
 * asked for, when it is not. The [size] box is kept either way, so nothing beside it jumps.
 */
@Composable
fun TvLoading(
    loading: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = TvProgressDefaults.LoadingSize,
    contained: Boolean = false,
) {
    val description = stringResource(R.string.tv_kit_look_loading)
    Box(
        modifier
            .size(size)
            .then(if (loading) Modifier.semantics { contentDescription = description } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) LumoraLoading(contained = contained, size = size)
    }
}
