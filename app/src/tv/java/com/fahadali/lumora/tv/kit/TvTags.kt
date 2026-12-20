@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.tv.kit

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R

/** A [TvTag]'s fill: one tonal role of the scheme each, never an outline, never white. */
enum class TvTagTone {
    /** Facts (an age rating, 4K, HDR, 5.1, P2P): surfaceContainerHighest with onSurface. */
    NEUTRAL,

    /** The stream's quality on a source row: primaryContainer. */
    PRIMARY,

    /** Last used: secondaryContainer. */
    SECONDARY,

    /** Playing, Best, Upcoming: tertiaryContainer (the scheme's third voice, apart from the accent). */
    TERTIARY,

    /** Over a picture (a card's corner): black 60% with white, the quiet dark pill. */
    ON_ART,
}

/** The tags' sizes. */
object TvTagDefaults {
    /** A tag's height: small beside the TV's 18sp labels, still readable from the sofa. */
    val Height: Dp = 28.dp

    /** Its corners: a small tonal chip (a rating reads as a box, not a pill). */
    val Corner: Dp = 6.dp
}

/**
 * A small tonal tag (the title's facts and a source's qualities): [text] in the TV labelMedium,
 * SemiBold, on [tone]'s container with its own ink (LumoraSchemes keeps container inks legible).
 * Not focusable: tags label something; the row or card around them takes the focus. [icon]: a glyph
 * before the text (a pin, a bolt).
 */
@Composable
fun TvTag(text: String, modifier: Modifier = Modifier, tone: TvTagTone = TvTagTone.NEUTRAL, icon: ImageVector? = null) {
    val cs = MaterialTheme.colorScheme
    val (fill, ink) = when (tone) {
        TvTagTone.NEUTRAL -> cs.surfaceContainerHighest to cs.onSurface
        TvTagTone.PRIMARY -> cs.primaryContainer to cs.onPrimaryContainer
        TvTagTone.SECONDARY -> cs.secondaryContainer to cs.onSecondaryContainer
        TvTagTone.TERTIARY -> cs.tertiaryContainer to cs.onTertiaryContainer
        TvTagTone.ON_ART -> Color.Black.copy(alpha = ON_ART_FILL) to Color.White
    }
    Row(
        modifier
            .height(TvTagDefaults.Height)
            .clip(RoundedCornerShape(TvTagDefaults.Corner))
            .background(fill)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The kit's worded tags, each with its one tone, so every screen says "Playing" or "Best" the same
 * way (TvTag(kind)).
 */
enum class TvTagKind(@StringRes val text: Int, val tone: TvTagTone) {
    /** The episode or channel playing now. */
    PLAYING(R.string.tv_kit_look_tag_playing, TvTagTone.TERTIARY),

    /** A source row: the best source for the title. */
    BEST(R.string.tv_kit_look_tag_best, TvTagTone.TERTIARY),

    /** A source row: the source used last time. */
    LAST_USED(R.string.tv_kit_look_tag_last_used, TvTagTone.SECONDARY),

    /** A source row: a peer-to-peer (torrent) source. */
    P2P(R.string.tv_kit_look_tag_p2p, TvTagTone.NEUTRAL),

    /** An episode not out yet. */
    UPCOMING(R.string.tv_kit_look_tag_upcoming, TvTagTone.TERTIARY),
}

/** One of the kit's worded tags ([TvTagKind]: its text and tone). */
@Composable
fun TvTag(kind: TvTagKind, modifier: Modifier = Modifier) {
    TvTag(stringResource(kind.text), modifier, kind.tone)
}

/**
 * The IMDb rating: the "IMDb" mark on IMDb's own gold (a brand colour, kept as the brand has it:
 * black on #F5C518) and [rating] beside it in the TV labelLarge, SemiBold ([onArt]: white over a
 * picture; else onSurface). Read as "IMDb rating 8.7".
 */
@Composable
fun ImdbTag(rating: String, modifier: Modifier = Modifier, onArt: Boolean = false) {
    val description = stringResource(R.string.tv_kit_look_imdb_rating, rating)
    Row(
        modifier
            .height(TvTagDefaults.Height)
            .clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .height(TvTagDefaults.Height)
                .clip(RoundedCornerShape(TvTagDefaults.Corner))
                .background(IMDB_GOLD)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(R.string.tv_kit_look_imdb),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Black,
                color = Color.Black,
                maxLines = 1,
            )
        }
        Text(
            rating,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (onArt) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/** IMDb's gold (the brand's colour). */
private val IMDB_GOLD = Color(0xFFF5C518)

/** The quiet dark pill over a picture. */
private const val ON_ART_FILL = 0.6f
