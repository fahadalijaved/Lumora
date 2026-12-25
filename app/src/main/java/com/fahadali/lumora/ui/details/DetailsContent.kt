@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.fahadali.lumora.ui.details

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.data.xtream.Episode
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraPosterTile
import com.fahadali.lumora.ui.m3e.components.LumoraSoftArt
import com.fahadali.lumora.ui.m3e.components.LumoraTagChip
import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.rememberArt
import com.fahadali.lumora.ui.m3e.components.rememberSoftArt

// ── Episodes ──

/**
 * Every episode still's glow at rest (a share of the full halo): clearly lit in the title's colour,
 * still under Play's episode (full). At 0.3 with the tiles' half reach it was invisible and the
 * stills under the glowing "More like this" grid read as flat grey boxes (round 2 critics).
 */
private const val STILL_GLOW_REST = 0.6f

/** The trailer cards at rest: lit like the page's posters (a little above them: no title colour of their own). */
private const val TRAILER_GLOW_REST = 0.5f

/** One row of episode cards (one on a phone, two on a tablet). */
@Composable
internal fun EpisodeRow(eps: List<Episode>, ui: DetailsUi, host: DetailsHost, m: PageMetrics) {
    Row(
        Modifier.padding(horizontal = m.inset - 4.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        eps.forEach { ep -> Box(Modifier.weight(1f)) { EpisodeCard(ep, ui, host, m) } }
        repeat(m.episodeColumns - eps.size) { Spacer(Modifier.weight(1f)) }
    }
}

/**
 * An episode (P26): the still (16:9, 16dp corners: plain until the picture comes, blurred
 * with Hide spoilers, a tick when watched, the resume bar at its foot), "3. Title" (two lines),
 * "49m · 12 Oct" or what is left, the download button, and the synopsis (three lines, a tap reads
 * all of it): under the row on the cover screen, beside the still wider. The still glows in the
 * title's colour (lumoraGlow) while the card is pressed, and stays lit on Play's episode (selected).
 * A tap plays (or says "Not out yet"); a long-press is the episode's menu.
 */
@Composable
private fun EpisodeCard(ep: Episode, ui: DetailsUi, host: DetailsHost, m: PageMetrics) {
    val cs = MaterialTheme.colorScheme
    val url = host.episodeUrl(ep)
    val done = url in ui.watchedKeys
    val p = ui.progress[url]?.takeIf { !done }
    val upcoming = !host.aired(ep)
    val secret = EpisodeRows.spoilerHidden(ui.hideSpoilers, done, p, upcoming)
    val started = p != null && p.durationMs > 0
    val target = ui.playTarget
    val next = target != null && target.first == ep.season && target.second == ep.number
    val key = ep.season to ep.number
    val expanded = ui.expandedPlots[key] == true
    val haptics = LocalHapticFeedback.current
    val playingNext = stringResource(R.string.lumora_details_playing_next)
    val meta: String = if (upcoming) {
        ep.airDate?.let { stringResource(R.string.upcoming_on, host.dayText(it)) }.orEmpty()
    } else listOfNotNull(
        ep.durationSecs?.takeIf { it >= 60 }?.let { EpisodeRows.label((it / 60).toInt()) },
        ep.airDate?.let(host::shortDate),
        p?.takeIf { it.durationMs > 0 }?.let { stringResource(R.string.minutes_left, ((it.durationMs - it.positionMs) / 60_000).toInt()) },
        p?.takeIf { it.durationMs == 0L }?.let { stringResource(R.string.up_next) },
    ).joinToString(TitleFacts.DOT)
    @Suppress("UNUSED_VARIABLE") val reminders = ui.remindersVersion
    val bell = upcoming && host.reminderSet(ep)
    val plot = ep.plot?.trim().orEmpty().takeIf { it.isNotEmpty() && !secret }
    val press = remember { MutableInteractionSource() }

    Box {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                // Play's episode: the tonal secondaryContainer, M3's selected container and the
                // family of every other control on the page (the action group, the season chips,
                // cast, genres, trailers), so the selected card carries the title's colour with
                // its fully lit still. Never surfaceContainerHigh: that rendered as a neutral
                // graphite slab among the warm cards (round 4 critics). The same see-through share
                // as the other cards over the field.
                .background((if (next) cs.secondaryContainer else cs.surfaceContainerLow).copy(alpha = if (ui.livingArt) 0.82f else 1f))
                .combinedClickable(
                    interactionSource = press,
                    indication = ripple(),
                    onClick = { host.onEpisode(ep) },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        host.onEpisodeLong(ep)
                    },
                )
                .semantics { if (next) stateDescription = playingNext }
                // Before the padding: animateContentSize clips to its own bounds, and inside the
                // padding that cut the still's halo off at its top and left (an offset shadow, not
                // Lumora light). Out here it clips to the card, already clipped to its 24dp shape.
                .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
                .padding(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Still(ep, m, done, upcoming, secret, if (started) p!!.positionMs.toFloat() / p.durationMs else null, next, press)
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(
                        stringResource(R.string.episode_n_title, ep.number, ep.title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onSurface.copy(alpha = if (upcoming) 0.6f else 1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        // The whole column: measured by its words, "٦. Death" came out too narrow and broke after its number.
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (meta.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                            Text(
                                meta,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (upcoming) cs.primary else cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (bell) Icon(
                                Icons.Rounded.NotificationsActive, contentDescription = null, tint = cs.primary,
                                modifier = Modifier.padding(start = 4.dp).size(14.dp),
                            )
                        }
                    }
                    if (!m.plotBelow && plot != null) EpisodePlot(plot, expanded, ui, ep, host, Modifier.padding(top = 6.dp))
                }
                if (!upcoming) EpisodeDownload(ep, url, ui, host)
            }
            if (m.plotBelow && plot != null) EpisodePlot(plot, expanded, ui, ep, host, Modifier.padding(top = 10.dp, start = 2.dp, end = 2.dp))
        }
        AnchorMenu(ui, DetailsActivity.episodeMenuKey(ep))
    }
}

@Composable
private fun EpisodePlot(plot: String, expanded: Boolean, ui: DetailsUi, ep: Episode, host: DetailsHost, modifier: Modifier) {
    var cut by remember(plot) { mutableStateOf(false) }
    val key = ep.season to ep.number
    Text(
        plot,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded) Int.MAX_VALUE else EPISODE_PLOT_LINES,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!expanded) cut = it.hasVisualOverflow },
        modifier = modifier.combinedClickableCompat(
            onClick = {
                // One that isn't cut short has nothing more to show: the tap plays, like the card.
                if (!expanded && !cut) host.onEpisode(ep)
                else if (expanded) ui.expandedPlots.remove(key) else ui.expandedPlots[key] = true
            },
            onLongClick = { host.onEpisodeLong(ep) },
        ),
    )
}

@Composable
private fun Still(ep: Episode, m: PageMetrics, done: Boolean, upcoming: Boolean, secret: Boolean, progress: Float?, next: Boolean, press: InteractionSource) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val w = m.still.w.dp
    val h = m.still.h.dp
    // Hide spoilers: the sharp picture is never decoded. A tiny copy (exactly 32 x 18, so a sharp one
    // in memory never shows) made soft once off the main thread (LumoraSoftArt) and drawn scaled up
    // with filtering: it reads as blurred on every API level, with no blur pass per frame (the
    // RenderEffect blur ran per frame, and before Android 12 the picture was hidden instead).
    val art = if (secret) {
        rememberSoftArt(ep.image, LumoraSoftArt.STILL_W, LumoraSoftArt.STILL_H)
    } else {
        val px = with(density) { w.roundToPx() } to with(density) { h.roundToPx() }
        rememberArt(ep.image, px.first, px.second)
    }
    // Seeded from what is there at the first composition: a still already in memory never fades
    // in again when its card scrolls back.
    val fade = remember(ep.image, secret) { Animatable(if (art != null) 1f else 0f) }
    val fadeSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    LaunchedEffect(art) { if (art != null) fade.animateTo(1f, fadeSpec) }
    val shape = RoundedCornerShape(16.dp)
    val ground = cs.surfaceContainerHighest
    // Not out yet / watched: dimmed toward the still's own ground (what the layer's 50% / 60%
    // alpha showed through), as a scrim over the picture: no layer, the same look.
    val dim = when {
        upcoming -> 0.5f
        done -> 0.4f
        else -> 0f
    }
    Box(
        Modifier
            .width(w)
            .height(h)
            // The page's colour (the title's), inside the card's 10dp padding: never cut by its corners.
            // Every still is lit at rest (one treatment down the list); Play's episode is fully lit
            // (selected), a pressed one in between. rim = false: the resting halo keeps its full
            // reach (8dp, inside the card's 10dp padding; each still sits in its own card, so no
            // neighbour's halo can merge with it), where the tiles' half reach made it vanish.
            .lumoraGlow(shape, press, selected = next, rest = STILL_GLOW_REST, halo = LumoraGlowDefaults.HaloSmall, rim = false)
            .clip(shape)
            .background(ground),
    ) {
        // No number on the still: the title beside it already reads "4. Title".
        if (art != null) {
            Image(
                art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Low,
                modifier = Modifier
                    .fillMaxSize()
                    // The scrim over the faded picture (outside its fade, so a still fading in
                    // shows exactly what the old layer alpha did).
                    .then(if (dim > 0f) Modifier.drawWithContent { drawContent(); drawRect(ground, alpha = dim) } else Modifier)
                    // A single image's fade: its alpha modulates the draw, no offscreen layer.
                    .graphicsLayer {
                        alpha = fade.value
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
            )
        }
        if (!upcoming) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
        if (done) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(cs.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.watched), tint = cs.onPrimary, modifier = Modifier.size(16.dp))
            }
        }
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp)
                    .height(4.dp),
                color = com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults.onArtColor(),
                trackColor = Color.White.copy(alpha = 0.32f),
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

/** An episode's download button: the arrow; a ring filled to how far while on its way; a tick once here. */
@Composable
private fun EpisodeDownload(ep: Episode, url: String, ui: DetailsUi, host: DetailsHost) {
    val cs = MaterialTheme.colorScheme
    val d = ui.downloads[url]
    val percent = ((d?.progress ?: 0f) * 100).toInt()
    val description = when (d?.state) {
        DownloadItem.State.DONE -> stringResource(R.string.downloaded)
        DownloadItem.State.QUEUED -> stringResource(R.string.r2d_download_waiting)
        DownloadItem.State.PAUSED -> stringResource(R.string.r2d_download_paused_percent, percent)
        DownloadItem.State.RUNNING -> stringResource(R.string.r2d_downloading_percent, percent)
        DownloadItem.State.FAILED -> stringResource(R.string.r2d_download_failed)
        null -> stringResource(R.string.r2d_download_episode, ep.number)
    }
    Box {
        IconButton(
            onClick = { host.onEpisodeDownload(ep) },
            modifier = Modifier
                .size(48.dp)
                .graphicsLayer { alpha = if (d?.state == DownloadItem.State.QUEUED) 0.55f else 1f }
                .semantics { contentDescription = description },
                shapes = IconButtonDefaults.shapes(),
        ) {
            when (d?.state) {
                DownloadItem.State.DONE -> Icon(Icons.Rounded.DownloadDone, contentDescription = null, tint = cs.primary)
                DownloadItem.State.RUNNING, DownloadItem.State.PAUSED, DownloadItem.State.QUEUED -> Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(progress = { d.progress }, modifier = Modifier.size(32.dp), strokeWidth = 2.5.dp)
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                DownloadItem.State.FAILED -> Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = cs.error)
                null -> Icon(Icons.Rounded.Download, contentDescription = null, tint = cs.onSurfaceVariant)
            }
        }
        AnchorMenu(ui, DetailsActivity.episodeDownloadMenuKey(ep))
    }
}

// ── Posters (More like this, More from) ──

@Composable
internal fun PosterGridRow(tiles: List<PosterTile>, ui: DetailsUi, host: DetailsHost, m: PageMetrics) {
    Row(
        Modifier.padding(start = m.inset, end = m.inset, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(POSTER_GAP_DP.dp),
    ) {
        // Decoded at the grid's tile width (the kit's spec), every picture one height (2:3 of a
        // tile at the page's gap): the posters no longer decode at the kit's 160dp default.
        tiles.forEach { t ->
            Box(Modifier.weight(1f)) {
                RelatedPoster(
                    t, ui, host, quickLook = true, anchor = "rel:${t.row.url}",
                    decodeWidth = m.gridSpec.tileWidth, pictureHeight = m.gridPicture,
                )
            }
        }
        repeat(m.gridColumns - tiles.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** A title in More like this / More from: [TitlePoster] with the page's anchored menu. */
@Composable
private fun RelatedPoster(
    t: PosterTile,
    ui: DetailsUi,
    host: DetailsHost,
    quickLook: Boolean,
    anchor: String,
    decodeWidth: Dp = LumoraTileDefaults.PosterDecode,
    pictureHeight: Dp = Dp.Unspecified,
) {
    @Suppress("UNUSED_VARIABLE") val ticks = ui.ticksVersion
    TitlePoster(
        t, host.posterWatched(t),
        onClick = { host.onPoster(t, quickLook) },
        onLongClick = { host.onPosterLong(t, anchor) },
        decodeWidth = decodeWidth,
        pictureHeight = pictureHeight,
    ) { AnchorMenu(ui, anchor) }
}

/**
 * A [PosterTile] (the title page's grids, the person sheet) on the kit's LumoraPosterTile: the
 * name and its line, the rating, My List and the watched tick ([seen]: the title's own playlist),
 * the glow in the title's own colour (its poster, its MetaHub backdrop). [menu]: its anchored menu.
 */
@Composable
internal fun TitlePoster(
    t: PosterTile,
    seen: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    decodeWidth: Dp = LumoraTileDefaults.PosterDecode,
    pictureHeight: Dp = Dp.Unspecified,
    menu: @Composable () -> Unit = {},
) {
    val glowKey = remember(t.row.url) { PaletteStore.keyFor(t.row.url) }
    val backdrop = remember(t.row.url) { TitleArt.backdrop(t.row.url) }
    LumoraPosterTile(
        name = Titles.clean(t.row.name),
        poster = t.row.logo,
        onClick = onClick,
        onLongClick = onLongClick,
        // The page keeps 2dp under the line (as before the kit).
        modifier = Modifier.padding(bottom = 2.dp),
        glowKey = glowKey,
        backdrop = backdrop,
        rating = t.row.rating,
        favorite = t.favorite,
        ticked = seen,
        showName = true,
        line = t.subtitle,
        titleLines = 2,
        reserveLine = true,
        // The kit's poster corners (8dp, DESIGN_ONE_SYSTEM 2), as Discover's grid and every other
        // poster: the same tile one tap away no longer has rounder corners here.
        // While a poster loads it shows the title's own plate (the no-art card), not a grey slab.
        plateWhileLoading = true,
        decodeWidth = decodeWidth,
        pictureHeight = pictureHeight,
        menu = menu,
    )
}

/** More like this while it loads, when it failed, or found nothing. */
@Composable
internal fun RelatedNote(view: RelatedView, ui: DetailsUi, host: DetailsHost, m: PageMetrics) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().heightIn(min = 200.dp).padding(horizontal = m.inset), contentAlignment = Alignment.Center) {
        when (view) {
            RelatedView.Loading -> LumoraLoading()
            is RelatedView.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(if (view.retry) R.string.r2_related_failed else R.string.r1_details_related_failed),
                    style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (view.retry) {
                    FilledTonalButton(onClick = host::onRelatedRetry, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(top = 12.dp)) {
                        Text(stringResource(R.string.r2_related_try_again))
                    }
                }
            }
            RelatedView.Empty -> Text(
                stringResource(R.string.r1_details_related_none),
                style = MaterialTheme.typography.bodyLarge,
                color = cs.onSurfaceVariant,
            )
            is RelatedView.Shown -> Unit
        }
    }
}

// ── Details & cast ──

/**
 * The cast: round photos (or initials), the name and the character, one row that scrolls. The
 * columns line up without reserving empty lines (round 2 critics: ~71dp of blank under short names
 * before Genres): the names keep two lines only when one of them wraps at the column's width, and
 * the character line is there only when someone has a character (Cinemeta sends names only).
 */
@Composable
internal fun CastRow(ui: DetailsUi, host: DetailsHost, m: PageMetrics) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val photoPx = with(density) { CAST_PHOTO_DP.dp.roundToPx() }
    val nameStyle = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val cast = ui.cast
    // Measured once per cast, style and density (font scale included), off any frame path.
    val nameLines = remember(cast, nameStyle, density, measurer) {
        val widthPx = with(density) { CAST_COLUMN_DP.dp.roundToPx() }
        val wraps = cast.any { p ->
            measurer.measure(p.name, nameStyle, maxLines = 2, constraints = Constraints(maxWidth = widthPx)).lineCount > 1
        }
        if (wraps) 2 else 1
    }
    val characters = remember(cast) { cast.any { !it.character.isNullOrBlank() } }
    LazyRow(
        contentPadding = PaddingValues(horizontal = m.inset),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(ui.cast, key = { it.name }) { p ->
            val label = p.character?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.r2d_cast_member, p.name, it) } ?: p.name
            val press = remember { MutableInteractionSource() }
            Column(
                Modifier
                    .width(CAST_COLUMN_DP.dp)
                    .then(
                        if (ui.peopleTappable) Modifier.combinedClickable(
                            interactionSource = press,
                            indication = null,
                            onClickLabel = label,
                            onClick = { host.onPerson(p.name, PersonRole.CAST, p.photo) },
                        ) else Modifier,
                    )
                    .semantics(mergeDescendants = true) { contentDescription = label }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(CAST_PHOTO_DP.dp)
                        .lumoraGlow(CircleShape, press, halo = LumoraGlowDefaults.HaloSmall)
                        .clip(CircleShape)
                        .background(cs.secondaryContainer)
                        .indication(press, ripple()),
                    contentAlignment = Alignment.Center,
                ) {
                    val art = rememberArt(p.photo, photoPx, photoPx)
                    if (art != null) Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else Text(
                        PersonRows.initials(p.name),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        // The page's near-white, not the tonal on-colour: accent on accent read
                        // too faintly on warm palettes (South Park's rust).
                        color = cs.onSurface,
                    )
                }
                Text(
                    p.name,
                    style = nameStyle,
                    color = cs.onSurface,
                    maxLines = 2,
                    minLines = nameLines,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
                // A blank keeps the columns in line only when some member has a character.
                if (characters) Text(
                    p.character?.trim().orEmpty().ifEmpty { " " },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** A facts row: the label over the value; people open their sheet (a chevron says so). */
@Composable
internal fun FactItem(row: FactRow, anchor: String, ui: DetailsUi, host: DetailsHost, m: PageMetrics) {
    val cs = MaterialTheme.colorScheme
    val tappable = row.people.isNotEmpty() && row.role != null
    Box(Modifier.padding(horizontal = (m.inset - 16.dp).coerceAtLeast(0.dp))) {
        ListItem(
            overlineContent = { Text(row.label) },
            headlineContent = { Text(row.value, maxLines = 4, overflow = TextOverflow.Ellipsis) },
            trailingContent = if (tappable) {
                { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant) }
            } else null,
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier
                .then(if (m.wide) Modifier.width(m.body + 24.dp) else Modifier.fillMaxWidth())
                .clip(RoundedCornerShape(20.dp))
                .then(
                    if (tappable) Modifier.combinedClickableCompat(onClick = { host.onFact(row, anchor) }, onLongClick = null)
                        .semantics { this.role = Role.Button }
                    else Modifier,
                ),
        )
        AnchorMenu(ui, anchor)
    }
}

/** Trailers (two or more): 16:9 cards with YouTube's thumbnail; a tap opens the trailer. */
@Composable
internal fun TrailerRowView(ui: DetailsUi, host: DetailsHost, m: PageMetrics) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val w = CineSizes.tile(CineSizes.Tile.WIDE, m.widthDp).w.dp
    val wPx = with(density) { w.roundToPx() }
    val first = stringResource(R.string.r2t_trailer_first)
    LazyRow(
        // Vertical room for the cards' halo: a lazy row clips to its bounds, which cut the glow flat.
        contentPadding = PaddingValues(horizontal = m.inset, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(ui.trailers.size, key = { ui.trailers[it] }) { i ->
            val id = ui.trailers[i]
            val label = TrailerLabels.clean(ui.trailerTitles[id], ui.filmTitle)
                ?: if (i == 0) first else stringResource(R.string.r2t_trailer_n, i + 1)
            val play = stringResource(R.string.r2t_trailer_play, label)
            val press = remember { MutableInteractionSource() }
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier
                    .width(w)
                    .combinedClickable(interactionSource = press, indication = null, onClickLabel = play, onClick = { host.onTrailerCard(id) }),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        // The page's glow (the title's colour) like the posters below: lit at
                        // rest, full while pressed; the card's own tone is the page's tonal colour,
                        // never a flat neutral grey. The card's halo (12dp, like a poster's) has
                        // room inside the row's vertical padding.
                        .lumoraGlow(shape, press, rest = TRAILER_GLOW_REST, halo = LumoraGlowDefaults.Halo)
                        .clip(shape)
                        .background(cs.secondaryContainer)
                        .indication(press, ripple()),
                    contentAlignment = Alignment.Center,
                ) {
                    val art = rememberArt(thumbUrl(id), wPx, wPx * 9 / 16)
                    // YouTube answers a removed video with a 120 x 90 grey frame, not an error.
                    if (art != null && (art.width > DEAD_W || art.height > DEAD_H)) {
                        Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
                    }
                    // The play disc in the title's colour (primary), as the page's Play.
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(cs.primary.copy(alpha = 0.92f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = cs.onPrimary, modifier = Modifier.size(28.dp))
                    }
                }
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp, bottom = 2.dp),
                )
            }
        }
    }
}

/**
 * The genres as tags (DESIGN_ONE_SYSTEM 2: pills filled like an unset chip, no arrow, no outline:
 * the kit's [LumoraTagChip]). The ones a catalog lists open Discover; the others are plain. Filled
 * in the title's tonal secondaryContainer, the fill of every other unselected control on this page
 * (the action group, the season chips, the cast circles, the trailer cards): in the kit's graphite
 * they read as a second, duller look left out of the title's colour (round 2 critics).
 */
@Composable
internal fun GenreChips(ui: DetailsUi, m: PageMetrics, modifier: Modifier = Modifier.padding(horizontal = m.inset)) {
    val cs = MaterialTheme.colorScheme
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        // The chips keep M3's 48dp touch target around their 32dp pill: the rows' gap is in it.
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        ui.genres.forEach { g ->
            val browse = g.browse
            val browseLabel = stringResource(R.string.r2d_genre_browse, g.name)
            LumoraTagChip(
                label = g.name,
                onClick = browse,
                modifier = if (browse != null) Modifier.semantics { contentDescription = browseLabel } else Modifier,
                containerColor = cs.secondaryContainer,
                labelColor = cs.onSecondaryContainer,
            )
        }
    }
}

/** A sideways row of posters: "More from <director>" at the end of Details & cast, the series' films over More like this. */
@Composable
internal fun MoreFromRowView(mf: MoreFrom, tag: String, ui: DetailsUi, host: DetailsHost, m: PageMetrics) {
    LazyRow(
        state = androidx.compose.foundation.lazy.rememberLazyListState(mf.at),
        contentPadding = PaddingValues(horizontal = m.inset),
        horizontalArrangement = Arrangement.spacedBy(POSTER_GAP_DP.dp),
    ) {
        items(mf.tiles, key = { it.row.url }) { t ->
            Box(Modifier.width(MORE_FROM_TILE_DP.dp)) { RelatedPoster(t, ui, host, quickLook = false, anchor = "$tag:${t.row.url}") }
        }
    }
}

private const val EPISODE_PLOT_LINES = 3
internal const val POSTER_GAP_DP = 10
private const val CAST_PHOTO_DP = 72
private const val CAST_COLUMN_DP = 92
private const val MORE_FROM_TILE_DP = 116
private const val DEAD_W = 120
private const val DEAD_H = 90
