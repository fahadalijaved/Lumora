@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.details

import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.toBitmap
import com.fahadali.lumora.ui.m3e.components.LumoraSnackbarHost
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Meta
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.ratingLabel
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.rememberArt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.fahadali.lumora.data.stremio.TitleArt as StremioArt

/**
 * The quick look over the title page's More like this grid (P23; docs 5.7), Material 3: a related
 * title as a small cinematic card in a modal bottom sheet, so browsing similar titles doesn't stack
 * one title page on another. Only that grid opens it.
 *
 *  - On top, a 16:9 picture with 28dp corners, dark in both themes: the title's colours (the
 *    grid's poster blurred, API 31+; its gradient below) until the backdrop comes (the preview's,
 *    else MetaHub's; the meta's own only if that one failed: first good art wins).
 *  - On it, bottom-start: the logo (the text title until it comes, in the same box), "Movie · 2021"
 *    and the IMDb mark, then Play (filled; "Resume", "Resume S1 · E3", or "Episodes" for a show not
 *    started: it opens the page) with My List as a tonal toggle beside it.
 *  - Below: three lines of the story (a loading indicator holds their place while the meta comes),
 *    and "Details & more ›" / "Details & episodes ›", which opens the full page.
 *  - On show it warms the title page's meta (Navigator.warm), so "Details" opens warm.
 *
 * Play and Resume run once the sheet has gone; the page opens at once over it. One at a time.
 */
object QuickLookSheet {

    private var showing = false

    /** [preview]: the tapped title as the grid has it; [from] is unused (the page opens without a zoom). */
    @Suppress("UNUSED_PARAMETER")
    fun show(activity: AppCompatActivity, playlistId: Long, preview: MetaPreview, from: View?) {
        if (showing || activity.isFinishing || activity.isDestroyed) return
        showing = true
        // The title is the theme: the sheet takes the previewed title's palette (known already, or
        // read from its backdrop once that is in Coil's cache), never the page behind it.
        val key = PaletteStore.keyFor(preview.toTransientRow(playlistId, 0).url)
        val tint = mutableStateOf(if (LumoraPrefs.livingArt(activity)) PaletteStore.cached(key) else null)
        // Until it is known: the neutral graphite, never the opener's (ComposeSheet.ownTitle).
        ComposeSheet.show(activity, onClosed = { showing = false }, seed = { tint.value?.let { Color(it.art.accent) } }, ownTitle = true) { close ->
            CompositionLocalProvider(LocalLumoraGlow provides (tint.value?.let { Color(it.art.glow) } ?: Color.Unspecified)) {
                QuickLookContent(activity, playlistId, preview, tint, close)
            }
        }
    }
}

@Composable
private fun QuickLookContent(
    activity: AppCompatActivity,
    playlistId: Long,
    preview: MetaPreview,
    tint: MutableState<ArtPalette?>,
    close: ((() -> Unit)?) -> Unit,
) {
    val app = activity.app
    val cs = MaterialTheme.colorScheme
    val row = remember(preview) { preview.toTransientRow(playlistId, 0) }
    val series = preview.type == Stremio.TYPE_SERIES
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var meta by remember { mutableStateOf<Meta?>(null) }
    var metaDone by remember { mutableStateOf(false) }
    var resumeKnown by remember { mutableStateOf(false) }
    var resume by remember { mutableStateOf<WatchProgressEntity?>(null) }
    var myList by remember { mutableStateOf(false) }
    var expected by remember { mutableStateOf<Boolean?>(null) }
    var expectedAt by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        Navigator.warm(activity, playlistId, row.url)
        launch {
            val p = try {
                withTimeoutOrNull(RESUME_WAIT_MS) {
                    val ids = setOfNotNull(preview.id, preview.imdbId).map(Stremio::showIdOf).toSet()
                    app.repository.observeContinueWatchingAll(playlistId).first().firstOrNull { p ->
                        QuickLookLine.resumes(p.url, p.durationMs, preview.type, ids)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "continue watching look-up failed", e)
                null
            }
            resume = p
            resumeKnown = true
        }
        launch {
            meta = try {
                app.stremioFor(playlistId).meta(preview.type, preview.id, saved = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "meta for ${preview.id} failed", e)
                null
            }
            metaDone = true
        }
        app.repository.observeIsFavorite(playlistId, row.url)
            .distinctUntilChanged()
            .catch { e -> Log.w(TAG, "My List follow failed", e) }
            .collect { on ->
                val e = expected
                if (e != null) {
                    if (on == e || SystemClock.uptimeMillis() - expectedAt > EXPECT_MS) expected = null else return@collect
                }
                myList = on
            }
    }

    val m = meta
    val backdrops = listOfNotNull(
        preview.background ?: StremioArt.backdrop(row.url),
        m?.let { it.preview.background ?: it.imdbId?.let(StremioArt::metahubBackdrop) },
    )
    val logos = listOfNotNull(
        StremioArt.logo(row.url, preview.logo),
        m?.let { StremioArt.logo(row.url, it.preview.logo) ?: it.imdbId?.let(StremioArt::metahubLogo) },
    )
    val poster = preview.poster?.takeIf { it.isNotBlank() } ?: m?.preview?.poster
    val story = QuickLookLine.story(preview.description) ?: QuickLookLine.story(m?.preview?.description)

    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp)) {
        BoxWithConstraints(Modifier.padding(horizontal = 16.dp)) {
            val density = LocalDensity.current
            val cardW = maxWidth
            val wPx = with(density) { cardW.roundToPx() }
            val paletteKey = remember(row.url) { PaletteStore.keyFor(row.url) }
            // The backdrop on show (first good art wins) and the sheet's colours ([tint]: the
            // glow and the sheet's scheme): this title's own palette (known already, or read from
            // that backdrop once it is in Coil's cache). Never on bind: only from the picture's success.
            var shownBackdrop by remember { mutableStateOf<String?>(null) }
            val backdrop = rememberFirstArt(activity, backdrops, wPx, wPx * 9 / 16) { url ->
                shownBackdrop = url
                // In Coil's cache now: the title's palette for its page (first good art wins there too).
                if (LumoraPrefs.livingArt(activity)) activity.lifecycleScope.launch {
                    val p = try {
                        PaletteStore.of(activity, paletteKey, url, poster)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (p != null && tint.value == null) tint.value = p
                }
            }
            val wash = rememberArt(poster, 240, 360)
            // The grid's poster is on show (in Coil's cache): its palette at once, so the sheet is
            // this title's before its backdrop arrives (the backdrop upgrades it on disk, for next time).
            LaunchedEffect(wash != null) {
                if (wash == null || tint.value != null || !LumoraPrefs.livingArt(activity)) return@LaunchedEffect
                val p = try {
                    PaletteStore.of(activity, paletteKey, null, poster)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (p != null && tint.value == null) tint.value = p
            }
            val logo = rememberFirstLogo(activity, logos)
            val card = RoundedCornerShape(28.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = maxWidth * 9f / 16f)
                    // Lumora light: the title's own glow around its picture (the backdrop, the
                    // blurred poster until it comes), lit softly at rest like the main actions. No
                    // rim: the card isn't pressed, and a rim read as an outlined box around it.
                    .lumoraGlow(
                        card, key = paletteKey, backdrop = shownBackdrop, poster = poster,
                        color = tint.value?.let { Color(it.art.glow) } ?: Color.Unspecified,
                        rest = LumoraGlowDefaults.ACTION_REST, rim = false,
                    )
                    .clip(card)
                    .background(Color(0xFF16161A)),
            ) {
                Box(Modifier.matchParentSize().background(quickGradient(preview.name)))
                if (wash != null && Build.VERSION.SDK_INT >= 31) {
                    Image(wash, null, contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low, modifier = Modifier.matchParentSize().blur(24.dp))
                }
                Crossfade(backdrop, animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(), label = "backdrop", modifier = Modifier.matchParentSize()) { b ->
                    if (b != null) Image(b, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Box(
                    Modifier.matchParentSize().background(
                        // The hero recipe: a light veil up top, then a dark foot under the logo, the meta
                        // line and the actions, so white text reads on any picture (The Matrix's faces).
                        Brush.verticalGradient(0f to Color(0x26000000), 0.28f to Color(0x33000000), 0.5f to Color(0x8C000000), 0.68f to Color(0xC0000000), 1f to Color(0xE6000000)),
                    ),
                )
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 28.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.height(64.dp).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
                        Crossfade(logo, animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "logo") { l ->
                            if (l != null) {
                                Image(
                                    l, contentDescription = preview.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                                    modifier = Modifier.width(minOf(cardW * 0.6f, 240.dp)).height(64.dp),
                                )
                            } else {
                                Text(
                                    preview.name, color = Color.White, style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val kind = stringResource(if (series) R.string.series_label else R.string.movie_label)
                        val year = QuickLookLine.year(preview.releaseInfo ?: m?.preview?.releaseInfo)
                        Text(
                            listOfNotNull(kind, year).joinToString(TitleFacts.DOT),
                            color = Color.White, style = MaterialTheme.typography.bodyMedium,
                        )
                        ratingLabel(preview.imdbRating ?: m?.preview?.imdbRating)?.removePrefix("★")?.trim()?.let { r ->
                            Spacer(Modifier.width(10.dp))
                            Box(Modifier.clip(RoundedCornerShape(5.dp)).background(Color(0xFFF5C518)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                Text("IMDb", color = Color.Black, fontWeight = FontWeight.Black, fontSize = 12.sp)
                            }
                            Text(r, color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val h = 56.dp
                        val p = resume
                        val label = when {
                            p != null && series -> episodeLabel(activity, p)
                            p != null -> stringResource(R.string.r2t_quick_resume)
                            series -> stringResource(R.string.cine_grids_quick_episodes)
                            else -> stringResource(R.string.play)
                        }
                        Button(
                            onClick = {
                                when {
                                    p != null -> close { Navigator.resume(activity, p) }
                                    !series -> close { Navigator.playTitle(activity, row) }
                                    else -> { Navigator.open(activity, row); close(null) }
                                }
                            },
                            enabled = resumeKnown,
                            shapes = ButtonDefaults.shapesFor(h),
                            contentPadding = ButtonDefaults.contentPaddingFor(h, hasStartIcon = true),
                            modifier = Modifier.weight(1f).height(h),
                        ) {
                            Icon(
                                if (p == null && series) Icons.AutoMirrored.Rounded.List else Icons.Rounded.PlayArrow,
                                contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(h)),
                            )
                            Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(h)))
                            Text(if (resumeKnown) label else "", style = ButtonDefaults.textStyleFor(h), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        val said = stringResource(if (myList) R.string.r1_home_remove_my_list else R.string.r1_home_add_my_list)
                        val added = stringResource(R.string.r1_lib_added_my_list)
                        val removed = stringResource(R.string.r1_lib_removed_my_list)
                        val undo = stringResource(R.string.undo)
                        FilledTonalIconToggleButton(
                            checked = myList,
                            onCheckedChange = { on ->
                                val was = myList
                                myList = on
                                expected = on
                                expectedAt = SystemClock.uptimeMillis()
                                val change = app.appScope.launch { runCatching { app.repository.setFavorite(playlistId, row.url, on, row) } }
                                scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    if (snackbar.showSnackbar(if (on) added else removed, undo) == SnackbarResult.ActionPerformed) {
                                        app.appScope.launch {
                                            change.join()
                                            runCatching { app.repository.setFavorite(playlistId, row.url, was, row) }
                                        }
                                    }
                                }
                            },
                            shapes = IconButtonDefaults.toggleableShapes(),
                            modifier = Modifier.size(h).semantics { contentDescription = said },
                        ) {
                            // The kit's My List pair, as the title page's action and the menus.
                            Icon(if (myList) LumoraIcons.inMyList else LumoraIcons.myList, contentDescription = null)
                        }
                    }
                }
            }
        }
        // The story: three lines, its place held while the meta comes.
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 14.dp).heightIn(min = if (story == null && !metaDone) 64.dp else 0.dp)) {
            when {
                story != null -> Text(
                    story, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant,
                    maxLines = STORY_LINES, overflow = TextOverflow.Ellipsis,
                )
                !metaDone -> LumoraLoading(Modifier.align(Alignment.Center), contained = false, size = 36.dp)
            }
        }
        ListItem(
            headlineContent = {
                Text(stringResource(if (series) R.string.cine_grids_details_series else R.string.cine_grids_details_film), fontWeight = FontWeight.SemiBold)
            },
            trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(20.dp))
                .combinedClickableCompat(onClick = { Navigator.open(activity, row); close(null) }, onLongClick = null),
        )
        LumoraSnackbarHost(snackbar, Modifier.padding(horizontal = 12.dp))
    }
}

/** "Resume S1 · E3"; an Up next row (nothing played yet): "Play S1 · E4". */
private fun episodeLabel(activity: AppCompatActivity, p: WatchProgressEntity): String {
    val ep = ResumeLabels.episode(p) ?: return activity.getString(R.string.r2t_quick_resume)
    val short = if (ep.first > 0) activity.getString(R.string.episode_short, ep.first, ep.second)
    else activity.getString(R.string.episode_only, ep.second)
    return activity.getString(if (p.durationMs <= 0L) R.string.r2t_quick_play_episode else R.string.r2t_quick_resume_episode, short)
}

private fun quickGradient(name: String): Brush {
    val hue = ((name.hashCode() and 0x7fffffff) % 360).toFloat()
    val top = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.42f)))
    val bottom = Color(android.graphics.Color.HSVToColor(floatArrayOf((hue + 28f) % 360f, 0.70f, 0.20f)))
    return Brush.linearGradient(listOf(top, bottom))
}

/**
 * The first of [urls] that loads, kept for good (first good art wins: a later url changes
 * nothing; one that fails lets the next try). [onShown]: it is in Coil's cache now.
 */
@Composable
internal fun rememberFirstArt(activity: AppCompatActivity, urls: List<String>, w: Int, h: Int, onShown: (String) -> Unit = {}): ImageBitmap? {
    var art by remember { mutableStateOf<ImageBitmap?>(null) }
    val tried = remember { HashSet<String>() }
    LaunchedEffect(urls) {
        if (art != null) return@LaunchedEffect
        for (u in urls) {
            if (!tried.add(u)) continue
            val b = try {
                val req = ImageRequest.Builder(activity).data(u).size(w.coerceAtLeast(1), h.coerceAtLeast(1)).precision(Precision.INEXACT).build()
                (activity.imageLoader.execute(req) as? SuccessResult)?.image?.toBitmap()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (b != null) {
                art = b.asImageBitmap()
                onShown(u)
                break
            }
        }
    }
    return art
}

/** The first of [urls] that is a logo (ArtPrefetch's bounded decode, one fetch per logo), kept for good. */
@Composable
internal fun rememberFirstLogo(activity: AppCompatActivity, urls: List<String>): ImageBitmap? {
    var logo by remember { mutableStateOf<ImageBitmap?>(urls.firstNotNullOfOrNull { ArtPrefetch.memoryBitmap(activity, it) }?.asImageBitmap()) }
    val tried = remember { HashSet<String>() }
    LaunchedEffect(urls) {
        if (logo != null) return@LaunchedEffect
        for (u in urls) {
            if (!tried.add(u)) continue
            val b = try {
                ArtPrefetch.awaitLogo(activity, u)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (b != null) {
                logo = b.asImageBitmap()
                break
            }
        }
    }
    return logo
}

private const val TAG = "Lumora-QuickLook"
private const val STORY_LINES = 3
/** Continue watching is a local query; past this the button says the plain thing. */
private const val RESUME_WAIT_MS = 600L
/** How long a tap's own My List answer is waited for before the database is believed again. */
private const val EXPECT_MS = 2_000L

/** The quick look's words, without Android (unit-tested). */
internal object QuickLookLine {

    private val ISO_DATE = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}.*")
    private val SPACES = Regex("\\s+")
    private const val MAX_GENRES = 3

    /** "2021" or "2008–2013" as the addon wrote it; an ISO date: its year; blank: null. */
    fun year(releaseInfo: String?): String? {
        val r = releaseInfo?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (ISO_DATE.matches(r)) r.take(4) else r
    }

    /** A show's seasons in its meta (specials, season 0, not counted); null: unknown or none. */
    fun seasons(meta: Meta?): Int? =
        meta?.videos?.asSequence()?.map { it.season }?.filter { it > 0 }?.distinct()?.count()?.takeIf { it > 0 }

    /** The parts that are there, " · " between them. */
    fun join(vararg parts: String?): String =
        parts.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.joinToString(" · ")

    /** Up to three genres, decoded, without blanks or repeats. */
    fun genres(genres: List<String>): List<String> =
        genres.asSequence().map { Stremio.decodeEntities(it).trim() }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }.take(MAX_GENRES).toList()

    /** A story worth showing (spaces collapsed); blank: null. */
    fun story(description: String?): String? =
        description?.replace(SPACES, " ")?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * A Continue-watching entry ([url], [durationMs]) is this title's ([type], [ids]: its id and its
     * IMDb id, shows' ids): a film's own resume point (a started one: a film is never "Up next"), or
     * any episode of the show.
     */
    fun resumes(url: String, durationMs: Long, type: String, ids: Set<String>): Boolean {
        val (t, id) = Stremio.parseKey(url) ?: return false
        if (t != type) return false
        return if (type == Stremio.TYPE_SERIES) Stremio.showIdOf(id) in ids else durationMs > 0 && id in ids
    }
}
