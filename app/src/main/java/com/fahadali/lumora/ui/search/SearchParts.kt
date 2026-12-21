@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package com.fahadali.lumora.ui.search

import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.details.PersonRole
import com.fahadali.lumora.ui.details.PersonRows
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.LumoraChipDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraPosterGridSpec
import com.fahadali.lumora.ui.m3e.components.LumoraPosterThumb
import com.fahadali.lumora.ui.m3e.components.LumoraPosterTile
import com.fahadali.lumora.ui.m3e.components.rememberTileBounds
import com.fahadali.lumora.ui.m3e.components.tileBounds
import kotlinx.coroutines.delay

// ── Posters ──

/**
 * A result's (or a mood's) poster: the kit's LumoraPosterTile with its name and line ("2021 ·
 * Sci-Fi", "3 versions"), the rating, NEW EPISODE, My List and the watched tick (this title's own
 * playlist). Lumora's glow in the title's own colour: pressed and focused. Long-press: its menu at the tile ([key]), and a trailer moment from its bounds.
 * [grid]: the poster grid as laid out (fitted to the grid's real width, FittedPosterGridBox): its tile
 * width is the decode size, its picture height every column's (2:3 of the real cell, never cropped).
 */
@Composable
internal fun SearchPoster(row: ChannelRow, key: String, ui: SearchUi, host: SearchHost, grid: LumoraPosterGridSpec) {
    val ch = row.channel
    @Suppress("UNUSED_VARIABLE") val facts = ui.factsTick
    @Suppress("UNUSED_VARIABLE") val status = ui.statusTick
    @Suppress("UNUSED_VARIABLE") val ticks = ui.ticksTick
    val subtitle = host.subtitle(row, key.startsWith("m:"))
    val newEpisode = host.newEpisode(row)
    val seen = host.watched(row)
    val paletteKey = remember(ch.url) { PaletteStore.keyFor(ch.url) }
    val bounds = rememberTileBounds()
    LumoraPosterTile(
        name = Titles.clean(ch.name),
        poster = ch.logo,
        onClick = { host.onOpen(ch) },
        onLongClick = { host.onPosterLong(row, key, bounds.bounds()) },
        // The page's grid keeps 2dp under the line (as before the kit).
        modifier = Modifier.tileBounds(bounds).padding(bottom = 2.dp),
        glowKey = paletteKey,
        backdrop = remember(ch.url) { TitleArt.backdrop(ch.url) },
        rating = ch.rating,
        favorite = row.isFavorite,
        ticked = seen,
        newEpisode = newEpisode,
        showName = true,
        line = subtitle,
        reserveLine = true,
        shape = SearchPosterShape,
        // Decoded at the grid's tile width (about 112dp on the cover screen, not the kit's 160dp
        // default) and every column's picture one height (W5-LISTS), both from the grid's real
        // width (beside the rail it is narrower than the screen's).
        decodeWidth = grid.tileWidth,
        pictureHeight = grid.posterHeight,
        menu = { TileMenuHost(ui, host, key) },
    )
}

/** Search's posters keep their 16dp corners this wave (the kit's are 8dp; wave 2 moves them). */
internal val SearchPosterShape = RoundedCornerShape(16.dp)

// ── The person card (P18 follow-up) ──

/**
 * When the search is a person's name: their initials on a tonal circle, the name, "Director · 9
 * titles", a chevron (their sheet), and "Only their titles" as a filter chip.
 */
@Composable
internal fun PersonCardView(c: PersonCard, host: SearchHost) {
    val cs = MaterialTheme.colorScheme
    val roleLabel = when (c.role) {
        PersonRole.DIRECTOR -> stringResource(R.string.r2t_person_director)
        PersonRole.WRITER -> stringResource(R.string.r2t_person_writer)
        PersonRole.CAST -> null
    }
    val line = if (roleLabel != null) {
        stringResource(R.string.r2t_person_role_count, roleLabel, pluralStringResource(R.plurals.r2t_person_titles, c.count, c.count))
    } else pluralStringResource(R.plurals.r2t_person_in_titles, c.count, c.count)
    val openLabel = stringResource(R.string.r2s_person_open, c.name)
    // Once per query: a short fade in (it never moves; the grid under it settles with it).
    val shown = remember(c.q) { Animatable(0f) }
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    LaunchedEffect(c.q) { shown.animateTo(1f, effects) }
    Card(
        onClick = { host.onPerson(c) },
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerHigh),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .graphicsLayer { alpha = shown.value },
    ) {
        Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 12.dp, bottom = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "${c.name}, $line, $openLabel" },
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(PersonRows.initials(c.name), style = MaterialTheme.typography.titleMedium, color = cs.onPrimaryContainer)
                }
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(line, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp).size(24.dp),
                )
            }
            // The kit's chip (round 1 critics: a raw FilterChip here was one more chip look), round
            // as the page's other chips; unset a step under the card (surfaceContainer on its
            // surfaceContainerHigh), set in the kit's tonal fill with its tick.
            LumoraFilterChip(
                selected = c.only,
                onClick = { host.onPersonFilter(c) },
                label = stringResource(R.string.r2s_only_their_titles),
                pill = true,
                colors = LumoraChipDefaults.colors(containerColor = cs.surfaceContainer),
                modifier = Modifier.padding(start = 64.dp, top = 8.dp),
            )
        }
    }
}

// ── The pasted link's card (P36) ──

/**
 * One M3 card: the lead (a glyph on a tonal circle, or the poster thumb; the loading indicator
 * while the title is looked up), the title over its line (a quiet bar holds the line's place while
 * loading, so nothing moves when it arrives) and the end glyph. The line that arrives fades in;
 * another link in its place, the whole row.
 */
@Composable
internal fun LinkCardView(card: LinkCard, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val rowIn = remember(card.family) { Animatable(0f) }
    LaunchedEffect(card.family) { rowIn.animateTo(1f, effects) }
    val lineIn = remember(card.sig) { Animatable(0f) }
    LaunchedEffect(card.sig) { lineIn.animateTo(1f, effects) }
    val description = card.description ?: listOfNotNull(card.title, card.line).joinToString(", ")
    val content: @Composable () -> Unit = {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
                .graphicsLayer { alpha = rowIn.value }
                .clearAndSetSemantics {
                    contentDescription = description
                    if (card.action != null) role = Role.Button
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(LINK_LEAD), contentAlignment = Alignment.Center) { LinkLead(card) }
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(card.title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.padding(top = 2.dp)) {
                    if (card.loading) {
                        Box(
                            Modifier
                                .padding(vertical = 5.dp)
                                .width(148.dp)
                                .height(10.dp)
                                .clip(CircleShape)
                                .background(cs.surfaceContainerHighest),
                        )
                    } else if (card.line != null) {
                        Text(
                            card.line,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer { alpha = lineIn.value },
                        )
                    }
                }
            }
            if (card.action != null && !card.loading) {
                Icon(
                    if (card.trailing == LinkTrailing.REFRESH) Icons.Rounded.Refresh else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp).size(24.dp),
                )
            }
        }
    }
    val shape = RoundedCornerShape(28.dp)
    val colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerHigh)
    val action = card.action
    if (action != null) {
        Card(onClick = action, shape = shape, colors = colors, modifier = modifier.fillMaxWidth()) { content() }
    } else {
        Card(shape = shape, colors = colors, modifier = modifier.fillMaxWidth()) { content() }
    }
}

@Composable
private fun LinkLead(card: LinkCard) {
    val cs = MaterialTheme.colorScheme
    val icon = card.icon
    when {
        icon != null -> Box(
            Modifier.size(LINK_LEAD).clip(CircleShape).background(cs.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                when (icon) {
                    LinkIcon.PLAY -> Icons.Rounded.PlayArrow
                    LinkIcon.INFO -> Icons.Rounded.Info
                    LinkIcon.ADDON -> Icons.Rounded.Extension
                },
                contentDescription = null,
                tint = cs.onSecondaryContainer,
            )
        }
        card.loading -> LoadingIndicator(Modifier.size(36.dp))
        card.poster == null || card.poster == LinkCard.NO_POSTER -> Box(
            Modifier.size(LINK_THUMB_W, LINK_THUMB_H).clip(RoundedCornerShape(8.dp)).background(cs.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Movie, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        else -> LumoraPosterThumb(card.poster, size = DpSize(LINK_THUMB_W, LINK_THUMB_H))
    }
}

// ── Helpers ──

/**
 * The floating tab bar tucks away while a list scrolls down and comes straight back up, at the top,
 * and shortly after the scroll stops (the View lists' FloatingBarHider rules, as a nested scroll).
 */
@Composable
internal fun rememberBarHider(ui: SearchUi, atTop: () -> Boolean): NestedScrollConnection {
    val view = LocalView.current
    val slop = with(LocalDensity.current) { BAR_SLOP.toPx() }
    return remember(ui, view) {
        object : NestedScrollConnection {
            private var travelled = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) ui.onDrag?.invoke()
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val hider = ui.barHider ?: return Offset.Zero
                val dy = -consumed.y
                if (dy == 0f) return Offset.Zero
                if (atTop()) {
                    travelled = 0f
                    hider.show()
                    return Offset.Zero
                }
                if ((dy > 0) != (travelled > 0)) travelled = 0f
                travelled += dy
                if (travelled > slop) hider.hide() else if (travelled < -slop) {
                    travelled = 0f
                    hider.show()
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val hider = ui.barHider ?: return Velocity.Zero
                if (hider.hidden) {
                    delay(SHOW_AGAIN_MS)
                    if (view.isAttachedToWindow) hider.show()
                }
                return Velocity.Zero
            }
        }
    }
}

/** Runs [action] each time [signal] moves on (never for the value it had when this was first composed). */
@Composable
internal fun OnSignal(signal: Int, action: suspend () -> Unit) {
    val seen = remember { intArrayOf(signal) }
    LaunchedEffect(signal) {
        if (signal != seen[0]) {
            seen[0] = signal
            action()
        }
    }
}

private val LINK_LEAD = 40.dp
private val LINK_THUMB_W = 32.dp
private val LINK_THUMB_H = 48.dp
private val BAR_SLOP = 18.dp
private const val SHOW_AGAIN_MS = 300L
