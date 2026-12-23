@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.pick

import android.os.SystemClock
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.Facts
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.Meta
import com.fahadali.lumora.data.stremio.Related
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.data.taste.Reason
import com.fahadali.lumora.data.taste.TasteStore
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.details.ComposeSheet
import com.fahadali.lumora.ui.details.QuickLookLine
import com.fahadali.lumora.ui.details.rememberFirstArt
import com.fahadali.lumora.ui.details.rememberFirstLogo
import com.fahadali.lumora.ui.home.TonightCopy
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow
import com.fahadali.lumora.ui.m3e.components.LumoraEmptyState
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.coilMemoryArt
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.rememberArt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Pick for me" (2026-12-22, the owner: "for lazy people like me who don't know what to watch"): one
 * title at a time, big, with why it was picked and Play under the thumb. No questions first; the
 * three chips narrow it if it matters tonight. "Something else" brings the next; "Not for me" does
 * too, and the taste remembers. The sheet wears each title's own colours.
 */
object PickSheet {
    private var showing = false

    /** A title ready to be shown: its picture in Coil's memory, its colours known and their scheme built. */
    internal class Ready(val playlistId: Long, val queue: PickQueue, val item: PickItem, val palette: ArtPalette?, val at: Long)

    private var ready: Ready? = null
    private var warming: Job? = null

    /**
     * The first title, found and dressed while Home is idle (2026-12-23, the owner: "it gets stuck for a sec before showing"): the sheet
     * then opens complete. It used to work out the picks, fetch the picture, grow by it and take its colours, all while it slid up.
     * One title and one picture, once per profile until it is used.
     */
    fun warm(activity: AppCompatActivity, playlistId: Long, stremio: Boolean) {
        if (showing || warming?.isActive == true || ready?.let { it.playlistId == playlistId && fresh(it) } == true) return
        warming = activity.lifecycleScope.launch {
            val queue = PickQueue(activity.app, playlistId, stremio)
            val item = withContext(Dispatchers.Default) { queue.next(PickFilter()) } ?: return@launch
            val palette = dress(activity, item)
            ready = Ready(playlistId, queue, item, palette, SystemClock.elapsedRealtime())
        }
    }

    private fun fresh(r: Ready) = SystemClock.elapsedRealtime() - r.at < READY_MS

    /** [item]'s picture and logo into memory, and its colours (null: none, or Living art is off). Bounded: a slow picture is not waited for. */
    internal suspend fun dress(activity: AppCompatActivity, item: PickItem): ArtPalette? {
        val ch = item.ch
        val backdrop = item.preview?.background ?: TitleArt.backdrop(ch.url)
        val poster = ch.logo?.takeIf { it.isNotBlank() } ?: item.preview?.poster
        val w = artWidth(activity)
        withTimeoutOrNull(DRESS_MS) {
            coroutineScope {
                TitleArt.logo(ch.url, item.preview?.logo)?.let { u -> launch { quietly { ArtPrefetch.awaitLogo(activity, u) } } }
                quietly {
                    val got = backdrop?.let { activity.imageLoader.execute(ImageRequest.Builder(activity).data(it).size(w, w * 10 / 16).precision(Precision.INEXACT).build()) as? SuccessResult }
                    if (got == null && poster != null) activity.imageLoader.execute(ImageRequest.Builder(activity).data(poster).size(360, 540).build())
                }
            }
        }
        if (!LumoraPrefs.livingArt(activity)) return null
        val palette = quietly { PaletteStore.of(activity, PaletteStore.keyFor(ch.url), backdrop, poster) } ?: return null
        // The sheet's theme, built here and not in its first frame.
        val dark = (activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        withContext(Dispatchers.Default) { com.fahadali.lumora.ui.m3e.LumoraSchemes.scheme(Color(palette.art.accent), dark) }
        return palette
    }

    /** The card's picture is as wide as the sheet (640 dp at most), less its sides. */
    internal fun artWidth(activity: AppCompatActivity): Int {
        val m = activity.resources.displayMetrics
        return minOf(m.widthPixels, (640 * m.density).toInt()) - (40 * m.density).toInt()
    }

    private suspend fun <T> quietly(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private const val READY_MS = 45 * 60_000L
    private const val DRESS_MS = 2_500L
    private const val AGAIN_MS = 1_500L

    /** False: it can't be shown now (it is up already, the page is going). [onClosed]: however it went. */
    fun show(activity: AppCompatActivity, playlistId: Long, stremio: Boolean, kind: String? = null, onClosed: () -> Unit = {}): Boolean {
        if (showing || activity.isFinishing || activity.isDestroyed) return false
        showing = true
        com.fahadali.lumora.data.StallLog.watch("pick")
        warming?.cancel()
        val first = ready?.takeIf { it.playlistId == playlistId && fresh(it) && PickFilter(kind).allows(it.item.series, null) }
        ready = null
        val tint = mutableStateOf(first?.palette)
        val queue = first?.queue ?: PickQueue(activity.app, playlistId, stremio)
        ComposeSheet.show(activity, onClosed = { showing = false; onClosed(); if (!activity.isDestroyed) activity.window.decorView.postDelayed({ if (!activity.isDestroyed) warm(activity, playlistId, stremio) }, AGAIN_MS) }, seed = { tint.value?.let { Color(it.art.accent) } }, ownTitle = true) { close ->
            CompositionLocalProvider(LocalLumoraGlow provides (tint.value?.let { Color(it.art.glow) } ?: Color.Unspecified)) {
                PickContent(activity, playlistId, queue, kind, first?.item, tint, close)
            }
        }
        return true
    }
}

@Composable
private fun PickContent(
    activity: AppCompatActivity,
    playlistId: Long,
    queue: PickQueue,
    kind: String?,
    first: PickItem?,
    tint: MutableState<ArtPalette?>,
    close: ((() -> Unit)?) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    var filter by remember { mutableStateOf(PickFilter(kind)) }
    var turn by remember { mutableIntStateOf(0) }
    var item by remember { mutableStateOf(first) }
    var looking by remember { mutableStateOf(first == null) }
    var served by remember { mutableIntStateOf(if (first == null) -1 else 0) }
    val opened = remember { SystemClock.uptimeMillis() }
    LaunchedEffect(turn, filter) {
        // The title on show stays when it still fits a chip just tapped (a length has to be looked up).
        val now = item
        if (now != null && served == turn && !filter.short && filter.allows(now.series, null)) return@LaunchedEffect
        looking = true
        served = turn
        // The next one comes dressed: the one on show stays until then, and picture and colours change together, once.
        val next = withContext(Dispatchers.Default) { queue.next(filter) }
        val palette = next?.let { PickSheet.dress(activity, it) }
        // Not into the sheet's own way up: it is still, then its title comes in.
        if (now == null) delay((SETTLE_MS - (SystemClock.uptimeMillis() - opened)).coerceAtLeast(0))
        if (palette != null) tint.value = palette
        item = next
        looking = false
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp),
    ) {
        Text(
            stringResource(R.string.pick_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = cs.onSurface,
            modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
        )
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fun toggle(k: String) { filter = filter.copy(kind = if (filter.kind == k) null else k) }
            LumoraFilterChip(selected = filter.kind == Kind.MOVIE, onClick = { toggle(Kind.MOVIE) }, label = stringResource(R.string.tab_movies))
            LumoraFilterChip(selected = filter.kind == Kind.SERIES, onClick = { toggle(Kind.SERIES) }, label = stringResource(R.string.tab_series))
            LumoraFilterChip(selected = filter.short, onClick = { filter = filter.copy(short = !filter.short) }, label = stringResource(R.string.pick_short))
        }
        AnimatedContent(
            item,
            transitionSpec = {
                // The first one comes in where the waiting card is.
                if (initialState == null) fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
                else (slideInHorizontally(motion.defaultSpatialSpec()) { it / 3 } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                    (slideOutHorizontally(motion.defaultSpatialSpec()) { -it / 3 } + fadeOut(motion.fastEffectsSpec()))
            },
            label = "pick",
        ) { shown ->
            if (shown != null) PickCard(activity, playlistId, shown, tint, current = shown === item, close)
            else if (looking) PickWaiting()
            else Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) {
                LumoraEmptyState(
                    icon = if (queue.failed) LumoraIcons.offline else Icons.Rounded.Casino,
                    title = stringResource(if (queue.failed) R.string.pick_offline else R.string.pick_none),
                    body = stringResource(if (queue.failed) R.string.pick_offline_hint else R.string.pick_none_hint),
                )
            }
        }
        val now = item
        // There from the start: the sheet has its height before it moves.
        if (now != null || looking) Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val h = 56.dp
            FilledTonalButton(
                onClick = { turn++ },
                enabled = !looking,
                shapes = ButtonDefaults.shapesFor(h),
                contentPadding = ButtonDefaults.contentPaddingFor(h, hasStartIcon = true),
                modifier = Modifier.weight(1f).height(h),
            ) {
                Icon(Icons.Rounded.Casino, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(h)))
                Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(h)))
                Text(stringResource(R.string.pick_another), style = ButtonDefaults.textStyleFor(h), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalIconButton(
                onClick = {
                    if (now != null) {
                        TasteStore.of(activity).dismiss(playlistId, Related.titleKey(now.ch.url) ?: now.ch.url)
                        turn++
                    }
                },
                enabled = !looking,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(h),
            ) { Icon(Icons.Outlined.ThumbDown, contentDescription = stringResource(R.string.not_for_me), tint = cs.onSecondaryContainer) }
        }
    }
}

/** The card's place while the first title is looked for: as tall as the card, line for line. */
@Composable
private fun PickWaiting() {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.45f).clip(RoundedCornerShape(28.dp)).background(cs.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { LumoraLoading() }
        Text("", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 14.dp))
        Text("", style = MaterialTheme.typography.bodyMedium, minLines = STORY_LINES, modifier = Modifier.padding(top = 6.dp))
        Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(56.dp).clip(RoundedCornerShape(28.dp)).background(cs.surfaceContainerHigh))
    }
}

private const val STORY_LINES = 3
/** The sheet's way up. */
private const val SETTLE_MS = 420L

/** The title: its picture with the logo on it, why it was picked, the story, and Play. A tap on the picture opens its page. */
@Composable
private fun PickCard(
    activity: AppCompatActivity,
    playlistId: Long,
    item: PickItem,
    tint: MutableState<ArtPalette?>,
    current: Boolean,
    close: ((() -> Unit)?) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val ch = item.ch
    val name = remember(ch.url) { Titles.clean(ch.name) }
    var meta by remember { mutableStateOf<Meta?>(null) }
    LaunchedEffect(ch.url) {
        Navigator.warm(activity, playlistId, ch.url)
        val (type, id) = Stremio.parseKey(ch.url) ?: return@LaunchedEffect
        meta = try {
            activity.app.stremioFor(playlistId).meta(type, id, saved = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    val m = meta
    val p = item.preview ?: m?.preview
    val backdrops = listOfNotNull(p?.background ?: TitleArt.backdrop(ch.url), m?.let { it.preview.background ?: it.imdbId?.let(TitleArt::metahubBackdrop) })
    val logos = listOfNotNull(TitleArt.logo(ch.url, p?.logo), m?.let { TitleArt.logo(ch.url, it.preview.logo) })
    val poster = ch.logo?.takeIf { it.isNotBlank() } ?: p?.poster
    val paletteKey = remember(ch.url) { PaletteStore.keyFor(ch.url) }
    /** The sheet's colours are this title's, once its picture is in Coil's cache. */
    fun colour(backdrop: String?) {
        // It came dressed ([PickSheet.dress]): the sheet doesn't change colour a second time.
        if (!LumoraPrefs.livingArt(activity) || tint.value?.key == paletteKey) return
        activity.lifecycleScope.launch {
            val found = try {
                PaletteStore.of(activity, paletteKey, backdrop, poster)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (found != null && current) tint.value = found
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        BoxWithConstraints {
            val w = with(LocalDensity.current) { maxWidth.roundToPx() }
            val art = rememberFirstArt(activity, backdrops, w, w * 10 / 16) { colour(it) }
            // In memory already ([PickSheet.dress]): there in the first frame.
            val hit = remember(ch.url) { backdrops.firstOrNull()?.let { coilMemoryArt(activity, it, w, w * 10 / 16)?.asImageBitmap() } }
            val wash = rememberArt(poster, 360, 540)
            LaunchedEffect(wash != null) { if (wash != null) colour(null) }
            val logo = rememberFirstLogo(activity, logos)
            val shape = RoundedCornerShape(28.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.45f)
                    .lumoraGlow(shape, key = paletteKey, poster = poster, rest = LumoraGlowDefaults.ACTION_REST, rim = false)
                    .clip(shape)
                    .background(Color(0xFF16161A))
                    .clickable(onClickLabel = stringResource(R.string.action_details)) { Navigator.open(activity, ch); close(null) },
            ) {
                Crossfade(hit ?: art ?: wash, animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(), label = "art", modifier = Modifier.matchParentSize()) { b ->
                    if (b != null) Image(b, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Box(
                    Modifier.matchParentSize().background(
                        Brush.verticalGradient(0f to Color(0x1A000000), 0.45f to Color(0x33000000), 0.75f to Color(0xA6000000), 1f to Color(0xE0000000)),
                    ),
                )
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.height(72.dp).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
                        if (logo != null) Image(
                            logo, contentDescription = name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                            modifier = Modifier.width(minOf(this@BoxWithConstraints.maxWidth * 0.6f, 260.dp)).height(72.dp),
                        ) else Text(
                            name, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val minutes = m?.let { Facts.runtimeMin(it.runtime) }
                    Text(
                        QuickLookLine.join(
                            stringResource(if (item.series) R.string.series_label else R.string.movie_label),
                            QuickLookLine.year(p?.releaseInfo),
                            minutes?.let { TonightCopy.duration(activity, it) },
                            (p?.imdbRating ?: ch.rating)?.takeIf { r -> (r.replace(',', '.').toDoubleOrNull() ?: 0.0) > 0 }?.let { "★ $it" },
                        ),
                        color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Text(
            reasonLine(item.reason, playlist = item.preview == null),
            style = MaterialTheme.typography.titleSmall, color = cs.primary, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 14.dp),
        )
        val story = QuickLookLine.story(p?.description) ?: QuickLookLine.story(m?.preview?.description)
        // Always as many lines: the sheet keeps its height from title to title.
        Text(
            story.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            minLines = STORY_LINES, maxLines = STORY_LINES, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp),
        )
        val h = 56.dp
        Button(
            onClick = {
                if (item.series) { Navigator.open(activity, ch); close(null) } else close { Navigator.playTitle(activity, ch) }
            },
            shapes = ButtonDefaults.shapesFor(h),
            contentPadding = ButtonDefaults.contentPaddingFor(h, hasStartIcon = true),
            modifier = Modifier.padding(top = 14.dp).fillMaxWidth().height(h),
        ) {
            Icon(if (item.series) Icons.AutoMirrored.Rounded.List else Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(h)))
            Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(h)))
            Text(stringResource(if (item.series) R.string.cine_grids_quick_episodes else R.string.play), style = ButtonDefaults.textStyleFor(h))
        }
    }
}

/** "Because you watched Dark", "More with Denis Villeneuve", "You watch a lot of crime"; on a playlist, its shelf. */
@Composable
private fun reasonLine(r: Reason?, playlist: Boolean): String = when (r) {
    is Reason.Seed -> stringResource(R.string.r1_home_because, r.name)
    is Reason.Person -> stringResource(R.string.pick_why_person, r.name)
    is Reason.Genre -> if (playlist) stringResource(R.string.pick_why_shelf, r.genre) else stringResource(R.string.pick_why_genre, com.fahadali.lumora.ui.home.RowTitles.midLine(r.genre, androidx.compose.ui.platform.LocalConfiguration.current.locales[0]))
    null -> stringResource(R.string.pick_why_popular)
}
