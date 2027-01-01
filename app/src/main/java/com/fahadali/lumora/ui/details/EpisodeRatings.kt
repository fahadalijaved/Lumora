@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.details

import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.stremio.Video
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** An episode and what it was rated, out of ten. */
data class RatedEpisode(val season: Int, val number: Int, val title: String, val rating: Float)

/**
 * A show's episodes by their ratings: as its addon sends them with the episodes, else (the chart was opened, and there are none)
 * from TVmaze, by the show's IMDb number. Opening a page asks nobody.
 */
object EpisodeRatings {
    /** Fewer say nothing about a show. */
    private const val ENOUGH = 4

    /** The rated episodes in order, specials left out; empty when there are too few to compare. */
    fun of(videos: List<Video>): List<RatedEpisode> = videos
        .mapNotNull { v -> v.rating?.replace(',', '.')?.toFloatOrNull()?.let { RatedEpisode(v.season, v.episode, v.title, it) } }.let(::told)

    private fun told(list: List<RatedEpisode>): List<RatedEpisode> = list
        .filter { it.season > 0 && it.number > 0 && it.rating > 0f && it.rating <= 10f }
        .distinctBy { it.season to it.number }
        .sortedWith(compareBy({ it.season }, { it.number }))
        .takeIf { it.size >= ENOUGH }.orEmpty()

    /** [imdb]'s ratings at TVmaze: empty when it has none (or too few), null when it couldn't be asked. */
    suspend fun fromTvMaze(http: OkHttpClient, imdb: String): List<RatedEpisode>? = withContext(Dispatchers.IO) {
        fun ask(url: String): String? = http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (r.code == 404) "" else if (r.isSuccessful) r.body?.string() else null
        }
        try {
            val show = ask("https://api.tvmaze.com/lookup/shows?imdb=$imdb") ?: return@withContext null
            if (show.isEmpty()) return@withContext emptyList()
            val id = JsonParser.parseString(show).asJsonObject.get("id").asLong
            parse(ask("https://api.tvmaze.com/shows/$id/episodes") ?: return@withContext null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    internal fun parse(episodes: String): List<RatedEpisode> = if (episodes.isEmpty()) emptyList() else told(
        JsonParser.parseString(episodes).asJsonArray.mapNotNull { e ->
            val o = e.asJsonObject
            fun number(k: String) = o.get(k)?.takeIf { it.isJsonPrimitive }?.asInt
            val rating = (o.get("rating") as? JsonObject)?.get("average")?.takeIf { it.isJsonPrimitive }?.asFloat ?: return@mapNotNull null
            RatedEpisode(number("season") ?: return@mapNotNull null, number("number") ?: return@mapNotNull null, o.get("name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(), rating)
        },
    )

    /** The best rated first, the earlier one first of two alike. */
    fun best(list: List<RatedEpisode>, count: Int = 3): List<RatedEpisode> = list.sortedByDescending { it.rating }.take(count)

    /** 0 (weak) to 3 (outstanding). */
    fun level(rating: Float): Int = when {
        rating < 6.5f -> 0
        rating < 7.5f -> 1
        rating < 8.5f -> 2
        else -> 3
    }

    fun said(rating: Float): String = "%.1f".format(java.util.Locale.ROOT, rating)

    /** The chart in a window of its own over [activity] (the TV: a season a line, for the remote). */
    fun show(activity: ComponentActivity, list: List<RatedEpisode>, imdb: String?, seed: Color?, onPick: (RatedEpisode) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed || (list.isEmpty() && imdb == null)) return
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val view = ComposeView(activity)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        view.setContent {
            LumoraTheme(seed = seed) {
                var open by remember { mutableStateOf(true) }
                fun close() {
                    open = false
                    root.post { root.removeView(view) }
                }
                if (open) Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                    Surface(
                        Modifier.padding(32.dp).widthIn(max = 860.dp),
                        shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Ratings(list, imdb, seasonsDown = true, Modifier.padding(vertical = 24.dp)) { close(); onPick(it) }
                    }
                }
            }
        }
        root.addView(view, ViewGroup.LayoutParams(0, 0))
    }
}

/** The chart of [sent], or of what TVmaze has for [imdb] when the addon sent none. */
@Composable
internal fun Ratings(sent: List<RatedEpisode>, imdb: String?, seasonsDown: Boolean, modifier: Modifier = Modifier, onPick: (RatedEpisode) -> Unit) {
    if (sent.isNotEmpty()) return RatingsChart(sent, seasonsDown, modifier, onPick = onPick)
    val http = LocalContext.current.app.http
    var asking by remember { mutableStateOf(true) }
    var found by remember { mutableStateOf<List<RatedEpisode>?>(null) }
    LaunchedEffect(imdb) {
        found = imdb?.let { EpisodeRatings.fromTvMaze(http, it) }
        asking = false
    }
    val list = found
    if (!list.isNullOrEmpty()) return RatingsChart(list, seasonsDown, modifier, from = stringResource(R.string.episode_ratings_tvmaze), onPick = onPick)
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.episode_ratings), style = MaterialTheme.typography.headlineSmall)
        if (asking) LoadingIndicator(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 24.dp))
        else Text(
            stringResource(if (list == null) R.string.episode_ratings_failed else R.string.episode_ratings_none),
            Modifier.padding(bottom = 24.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Every episode as a small tile with its rating, in the title's own colours: the better, the stronger. A season a column
 * (the phone), or a line ([seasonsDown]: a TV is wide). The best ones are named above it. A tap goes to the episode.
 */
@Composable
internal fun RatingsChart(list: List<RatedEpisode>, seasonsDown: Boolean, modifier: Modifier = Modifier, from: String? = null, onPick: (RatedEpisode) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val seasons = remember(list) { list.groupBy { it.season }.toSortedMap() }
    val numbers = remember(list) { (1..list.maxOf { it.number }).toList() }
    val byPlace = remember(list) { list.associateBy { it.season to it.number } }
    val best = remember(list) { EpisodeRatings.best(list) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (seasonsDown) runCatching { first.requestFocus() } }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(stringResource(R.string.episode_ratings), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        best.forEachIndexed { i, e -> BestLine(e, if (i == 0) Modifier.focusRequester(first) else Modifier) { onPick(e) } }
        Spacer(Modifier.height(16.dp))
        Column(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(GAP)) {
            val across = if (seasonsDown) numbers else seasons.keys.toList()
            val down = if (seasonsDown) seasons.keys.toList() else numbers
            Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                Spacer(Modifier.size(HEAD_W, HEAD_H))
                for (n in across) Head(if (seasonsDown) "$n" else stringResource(R.string.rating_season_short, n), Modifier.size(CELL_W, HEAD_H))
            }
            for (d in down) Row(horizontalArrangement = Arrangement.spacedBy(GAP), verticalAlignment = Alignment.CenterVertically) {
                Head(if (seasonsDown) stringResource(R.string.rating_season_short, d) else "$d", Modifier.size(HEAD_W, CELL_H))
                for (a in across) {
                    val e = byPlace[if (seasonsDown) d to a else a to d]
                    if (e == null) Spacer(Modifier.size(CELL_W, CELL_H)) else Cell(e, top = e == best.first(), cs) { onPick(e) }
                }
            }
        }
        if (from != null) Text(from, Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 16.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    }
}

private val GAP = 4.dp
private val CELL_W = 48.dp
private val CELL_H = 36.dp
private val HEAD_W = 36.dp
private val HEAD_H = 24.dp

@Composable
private fun Head(text: String, modifier: Modifier) = Box(modifier, contentAlignment = Alignment.Center) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}

/** A level's fill and the ink that reads on it: the scheme's own pairs. */
private fun ColorScheme.ofLevel(level: Int): Pair<Color, Color> = when (level) {
    0 -> surfaceContainerHighest to onSurfaceVariant
    1 -> secondaryContainer to onSecondaryContainer
    2 -> primaryContainer to onPrimaryContainer
    else -> primary to onPrimary
}

@Composable
private fun Cell(e: RatedEpisode, top: Boolean, cs: ColorScheme, onClick: () -> Unit) {
    val (fill, ink) = cs.ofLevel(EpisodeRatings.level(e.rating))
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val said = said(e)
    val shape = RoundedCornerShape(if (top) 18.dp else 8.dp)
    Surface(
        onClick = onClick, interactionSource = src, shape = shape, color = fill, contentColor = ink,
        modifier = Modifier.size(CELL_W, CELL_H).then(if (focused) Modifier.border(3.dp, cs.onSurface, shape) else Modifier).semantics { contentDescription = said },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(EpisodeRatings.said(e.rating), style = MaterialTheme.typography.labelLarge, fontWeight = if (top) FontWeight.Bold else null, maxLines = 1)
        }
    }
}

@Composable
private fun BestLine(e: RatedEpisode, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(16.dp)
    val context = LocalContext.current
    val code = remember(e, LocalResources.current) { com.fahadali.lumora.ui.cine.CineCopy.episode(context, e.season, e.number) }
    Surface(
        onClick = onClick, interactionSource = src, shape = shape, color = if (focused) cs.secondaryContainer else Color.Transparent,
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp).then(if (focused) Modifier.border(2.dp, cs.onSurface, shape) else Modifier),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(EpisodeRatings.said(e.rating), Modifier.widthIn(min = 32.dp), style = MaterialTheme.typography.titleMedium, color = cs.primary, textAlign = TextAlign.Center)
            Text(code, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Text(e.title, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun said(e: RatedEpisode): String {
    val context = LocalContext.current
    return com.fahadali.lumora.ui.cine.CineCopy.episode(context, e.season, e.number) + ", " + e.title + ", " + EpisodeRatings.said(e.rating)
}
