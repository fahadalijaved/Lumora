@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.rowHeader

/**
 * THE header of a main tab's sections: Home's, Movies' and Series' rows, Library's sections (its
 * rows, My List, Downloads, Tools), Search's blocks and Live TV's rows (round 2 critics: four page
 * copies had drifted apart; Library's See all was a beige onSurfaceVariant glyph 8dp further out
 * than the other tabs' white chevron, and its line onSurfaceVariant where Home's is white 70%).
 * DESIGN_ONE_SYSTEM 3: the title in the row-header type (20sp SemiBold) in white, at least 48dp
 * tall, a heading for TalkBack; [subtitle] (rows that explain themselves: Because you watched, a
 * mood, "3 new this week", Downloads' counts) under it in white 70%. [loading]: the title's and the
 * line's placeholder shapes (the page's one pulse).
 *
 * [onSeeAll]: the whole header opens the list (read out "<title>, see all", or [seeAllLabel]) and
 * ends in the M3E IconButton chevron ([LumoraRowHeaderAction]: white keyboard_arrow_right, no disc,
 * no "See all" text link), its glyph ending on the page's [inset] like the tiles under it. A row
 * with nowhere to go has no affordance. [onLongClick]: the header's long press (Home: Hide row /
 * Edit rows). [trailing]: the header's own actions, before the chevron ([LumoraRowHeaderAction]:
 * Library's sort; [LumoraRowHeaderTextAction]: Search's Clear); their own padding pulls them into
 * the inset by [LumoraRowHeaderDefaults.ActionPull], as the chevron's. [titleModifier]: on the
 * title block (Home keeps its bounds for the row's menu, opened at a still spot). [titleAutoSize]:
 * a title fitted to its line (Home's Because rows step down a little rather than cut the phrase).
 * [modifier] is outermost: room above or below (`padding(top = …)`) stays outside the press.
 *
 * The kit's small subheader ([LumoraSubheader]) is for the groups INSIDE a list page (History's This
 * week, Coming up's Today, Downloads' groups, Live TV's category groups), never a tab's sections.
 */
@Composable
fun LumoraRowHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    inset: Dp = LumoraRowHeaderDefaults.Inset,
    loading: Boolean = false,
    onSeeAll: (() -> Unit)? = null,
    seeAllLabel: String = stringResource(R.string.cine_see_all_of, title),
    onLongClick: (() -> Unit)? = null,
    titleModifier: Modifier = Modifier,
    titleAutoSize: TextAutoSize? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    /** A small mark before the title (a streaming service's). */
    lead: (@Composable () -> Unit)? = null,
) {
    // A chevron or an action at the end: its own 12dp of padding is pulled into the inset, so the
    // glyph (or a TextButton's label) ends where the tiles end.
    val actions = onSeeAll != null || trailing != null || onLongClick != null
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = LumoraRowHeaderDefaults.MinHeight)
            .then(
                if (onSeeAll != null) {
                    Modifier
                        .clip(LumoraRowHeaderDefaults.PressShape)
                        .combinedClickable(
                            onClickLabel = seeAllLabel,
                            role = Role.Button,
                            onLongClick = onLongClick,
                            onClick = onSeeAll,
                        )
                } else {
                    Modifier
                },
            )
            .padding(
                start = inset,
                end = if (actions) (inset - LumoraRowHeaderDefaults.ActionPull).coerceAtLeast(0.dp) else inset,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (lead != null && !loading) {
            lead()
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f).then(titleModifier)) {
            if (loading) {
                LumoraPlaceholder(Modifier.width(160.dp).height(18.dp), RoundedCornerShape(9.dp))
                Spacer(Modifier.height(6.dp))
                LumoraPlaceholder(Modifier.width(96.dp).height(12.dp), RoundedCornerShape(6.dp))
            } else {
                Text(
                    title,
                    style = MaterialTheme.typography.rowHeader,
                    color = LumoraRowHeaderDefaults.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = titleAutoSize,
                    modifier = Modifier.semantics { heading() },
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LumoraRowHeaderDefaults.SecondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        trailing?.invoke(this)
        if (onLongClick != null && onSeeAll == null) {
            LumoraRowHeaderAction(Icons.Rounded.MoreVert, stringResource(R.string.more_options), onLongClick)
        }
        if (onSeeAll != null) {
            LumoraRowHeaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight, seeAllLabel, onSeeAll)
        }
    }
}

/**
 * An icon action in a row header (the See-all chevron, Library's sort): the M3E IconButton (its
 * corners squish on press), the glyph in the header's ink. Chrome is monochrome (DESIGN_ONE_SYSTEM
 * 1): never onSurfaceVariant, which carries the title's tint.
 */
@Composable
fun LumoraRowHeaderAction(icon: ImageVector, contentDescription: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        modifier = modifier,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.iconButtonColors(contentColor = LumoraRowHeaderDefaults.Ink),
    ) {
        Icon(icon, contentDescription = contentDescription)
    }
}

/**
 * A worded action in a row header (Search's Clear of the recent searches): an M3E TextButton in the
 * header's secondary ink (white 70%, the subtitle's), monochrome like the chevron. [contentDescription]
 * when the word alone says too little ("Clear recent searches").
 */
@Composable
fun LumoraRowHeaderTextAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, contentDescription: String? = null) {
    TextButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.textButtonColors(contentColor = LumoraRowHeaderDefaults.SecondaryInk),
        modifier = if (contentDescription != null) modifier.semantics { this.contentDescription = contentDescription } else modifier,
    ) {
        Text(label, maxLines = 1)
    }
}

/** [LumoraRowHeader]'s measures and inks. */
object LumoraRowHeaderDefaults {
    /** The header's least height (its touch target, and the room a two-line header fills). */
    val MinHeight: Dp = 48.dp

    /** The page's side inset when the caller has none of its own (Live TV's list). */
    val Inset: Dp = 16.dp

    /**
     * An end action's own padding (an IconButton's 48dp box round a 24dp glyph, a TextButton's
     * content padding), pulled into the inset so its glyph or label ends on it.
     */
    val ActionPull: Dp = 12.dp

    /** The pressed header's ripple shape (the M3E shape scale's large). */
    val PressShape = RoundedCornerShape(16.dp)

    /** Ink white (DESIGN_ONE_SYSTEM 1): the title and the chevron. */
    val Ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface

    /** Secondary ink, white 70%: the line under the title and worded actions. */
    val SecondaryInk: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
}
