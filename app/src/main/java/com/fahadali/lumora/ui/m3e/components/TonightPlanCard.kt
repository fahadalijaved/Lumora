@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ripple
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R

/** One pick of Tonight's plan as the card shows it. */
@Immutable
data class TonightRow(
    val title: String,
    val line: String,
    val art: String?,
    val tiny: Boolean,
    /** The pick's palette key (its show for episodes): the thumb's glow takes the title's colour. */
    val key: String? = null,
)

/** What the Tonight card shows. */
@Stable
class TonightCardState {
    var title by mutableStateOf("")
    var rows by mutableStateOf<List<TonightRow>>(emptyList())
    var playLabel by mutableStateOf("")
    var menuOpen by mutableStateOf(false)
}

/**
 * Tonight (docs/DESIGN_IDENTITY.md "As built" G.5) in Material 3 Expressive: a 28dp
 * card washed in the title's primary over surfaceContainerHigh (as Home's subscription notice),
 * stronger at the top, so it reads as Lumora's light rather than a flat box; "You have 4h 42m" in title-large with an overflow menu (an M3 dropdown:
 * "I go to bed at…", "Hide Tonight"); at most two M3 list items (a 16:9 thumb with 12dp corners,
 * the title, its end line); then a button group: Play (filled, takes the room) and the bedtime
 * button (tonal, squishes on press). Lumora light: each thumb carries lumoraGlow in its own title's
 * colour (lit while its row is pressed), Play the main action's halo at rest. Long-press anywhere
 * opens the menu. From [TonightWideMin] (the unfolded screen) the button group sits beside the
 * picks instead of under them, so the card's width is used rather than washed.
 */
@Composable
fun TonightPlanCard(
    state: TonightCardState,
    onPlay: () -> Unit,
    onOpen: (Int) -> Unit,
    onBedtime: () -> Unit,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    // The title's colour, as Home's subscription notice (round 4 critics: Tonight was a neutral grey
    // box beside the tinted notice): the container is the page's primary over surfaceContainerHigh,
    // a little stronger at the top (one brush, no layer). Text stays onSurface on it.
    val wash = remember(scheme.primary, scheme.surfaceContainerHigh) {
        val base = scheme.primary.copy(alpha = TONIGHT_TINT).compositeOver(scheme.surfaceContainerHigh)
        Brush.verticalGradient(
            0f to scheme.primary.copy(alpha = TONIGHT_TINT_TOP).compositeOver(scheme.surfaceContainerHigh),
            0.75f to base,
        )
    }
    // Wide (the unfolded screen, ~730dp): the picks and the button group side by side under the
    // heading (round 1 critics: one ~730dp slab with everything in its left 40% and an empty wash on
    // the right read as a stretched phone card). Narrow (the cover screen): stacked, as before.
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val wide = maxWidth >= TonightWideMin
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(wash)
                .padding(bottom = 20.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 20.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    state.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Spacer(Modifier.width(8.dp))
                Box {
                    IconButton(onClick = { state.menuOpen = true }, shapes = IconButtonDefaults.shapes()) {
                        // Tinted explicitly (round 4: LocalContentColor drew it near-black on the wash).
                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.lumora_tonight_more), tint = scheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = state.menuOpen, onDismissRequest = { state.menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.lumora_tonight_bedtime)) },
                            leadingIcon = { Icon(Icons.Rounded.Bedtime, contentDescription = null) },
                            onClick = { state.menuOpen = false; onBedtime() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.lumora_tonight_hide)) },
                            leadingIcon = { Icon(Icons.Rounded.VisibilityOff, contentDescription = null) },
                            onClick = { state.menuOpen = false; onHide() },
                        )
                    }
                }
            }
            if (wide && state.rows.isNotEmpty()) {
                // The picks take what the group leaves; the group (the hero's cap) sits at the card's
                // end, centred on the picks, its end on the overflow icon's.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { TonightPicks(state, onOpen) }
                    TonightButtons(
                        state,
                        onPlay,
                        onBedtime,
                        Modifier.padding(start = 12.dp, end = 20.dp).width(TonightButtonsMaxWidth),
                    )
                }
            } else {
                TonightPicks(state, onOpen)
                if (state.rows.isNotEmpty()) {
                    TonightButtons(
                        state,
                        onPlay,
                        onBedtime,
                        // A button, not a banner: the group keeps the hero's cap (round 1 critics:
                        // unfolded, Resume ran ~630dp across the card). The cap comes BEFORE
                        // fillMaxWidth (after it, the fixed width fillMaxWidth sets wins), the padding
                        // first so the cap is the group's.
                        Modifier
                            .padding(start = 20.dp, end = 20.dp, top = 8.dp)
                            .widthIn(max = TonightButtonsMaxWidth)
                            .fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** At most two picks (M3 list items): a tap opens the pick, a long press the card's menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TonightPicks(state: TonightCardState, onOpen: (Int) -> Unit) {
    state.rows.forEachIndexed { i, row ->
        // The row's press lights its thumb's glow (one source for both).
        val press = remember { MutableInteractionSource() }
        ListItem(
            headlineContent = { Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium) },
            supportingContent = { Text(row.line, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingContent = { Thumb(row, press) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.padding(horizontal = 4.dp).combinedClickable(
                interactionSource = press,
                indication = ripple(),
                onClick = { onOpen(i) },
                onLongClick = { state.menuOpen = true },
            ),
        )
    }
}

/** Play (filled, takes the room, the main action's halo) and the bedtime button (tonal), squishing on press. */
@Composable
private fun TonightButtons(state: TonightCardState, onPlay: () -> Unit, onBedtime: () -> Unit, modifier: Modifier) {
    val h = 48.dp
    ButtonGroup(
        overflowIndicator = { menu -> ButtonGroupDefaults.OverflowIndicator(menu) },
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        customItem(
            buttonGroupContent = {
                val src = remember { MutableInteractionSource() }
                Button(
                    onClick = onPlay,
                    shapes = ButtonDefaults.shapesFor(h),
                    contentPadding = ButtonDefaults.contentPaddingFor(h, hasStartIcon = true),
                    interactionSource = src,
                    modifier = Modifier
                        .weight(1f)
                        .lumoraGlow(
                            CircleShape,
                            src,
                            rest = LumoraGlowDefaults.ACTION_REST,
                            halo = LumoraGlowDefaults.HaloAction,
                            rim = false,
                        )
                        .height(h)
                        .animateWidth(src),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(h)))
                    Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(h)))
                    Text(state.playLabel, style = ButtonDefaults.textStyleFor(h), maxLines = 1)
                }
            },
            menuContent = { m -> DropdownMenuItem(text = { Text(state.playLabel) }, onClick = { m.dismiss(); onPlay() }) },
        )
        customItem(
            buttonGroupContent = {
                val src = remember { MutableInteractionSource() }
                FilledTonalIconButton(
                    onClick = onBedtime,
                    shapes = IconButtonDefaults.shapes(),
                    interactionSource = src,
                    modifier = Modifier.size(h).animateWidth(src),
                ) {
                    Icon(Icons.Rounded.Bedtime, contentDescription = stringResource(R.string.lumora_tonight_bedtime))
                }
            },
            menuContent = { m ->
                DropdownMenuItem(text = { Text(stringResource(R.string.lumora_tonight_bedtime)) }, onClick = { m.dismiss(); onBedtime() })
            },
        )
    }
}

/** The card's wash of the title's primary: the subscription notice's share (HomeScreen NOTICE_TINT). */
private const val TONIGHT_TINT = 0.14f

/** The wash at the card's top edge: the title's colour, settling into [TONIGHT_TINT]. */
private const val TONIGHT_TINT_TOP = 0.26f

/** Tonight's button group at most this wide (the hero's HeroButtonsMaxWidth): Play takes what the icon leaves. */
private val TonightButtonsMaxWidth = 360.dp

/**
 * From this card width the picks and the button group sit side by side (the unfolded screen's
 * ~730dp; the cover screen's ~350dp stays stacked). At it, the picks keep ~260dp beside the group.
 */
private val TonightWideMin = 640.dp

@Composable
private fun Thumb(row: TonightRow, press: MutableInteractionSource) {
    val art = rememberArt(row.art, 320, 180, tiny = row.tiny)
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .width(72.dp)
            .height(40.dp)
            .lumoraGlow(
                shape,
                press,
                key = row.key,
                backdrop = row.art.takeIf { !row.tiny },
                poster = row.art.takeIf { row.tiny },
                // Lit at rest in its title's colour (round 4: the thumb showed no ring), as Home's row tiles.
                rest = LumoraGlowDefaults.ROW_REST,
                halo = LumoraGlowDefaults.HaloSmall,
            )
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        if (art != null) {
            Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}
