@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.library

import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.stremio.EpisodeFeed
import com.fahadali.lumora.data.stremio.FeedState
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.rememberArt
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsNotices
import com.fahadali.lumora.ui.m3e.settings.rememberSettingsHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

// What the episode pages (Coming up, New episodes) and the watch history share in Compose: the
// page's host (its snackbar, its dialog, Back), a row's picture, the bar's Refresh, and how a page
// built on the episode feed decides what it shows.

/**
 * A page of these: the settings kit's host (the page's snackbar and open dialog, kept over a fold),
 * in Lumora light (round 1 critics: History, Coming up and New episodes sat on a flat graphite page
 * next to Library and Discover breathing in a title's colour).
 *
 * The page's ONE palette, decided before the page composes: the last title colour the app showed
 * (rememberLibraryPalette), else the lead row's title ([lead]: PaletteStore.keyFor of it, from
 * memory only), else none (the activity's palette). It is shown on the activity's LumenHost (these
 * pages have an activity of their own) before the content composes, so the activity's LumoraTheme,
 * the glow and the settings kit's page light (the title's deep base with a glow from the top, read
 * ONCE when the page composes) all wear the same one. No row re-seeds it later: a lead row handing
 * its palette over after that gave the scheme (cards, bells, subheaders) one title's colours over
 * the page light of another (two palettes on one page: History, round 3 critics; Coming up and New
 * episodes, round 2 critics). Each row's picture still glows in its own show's colour. Living art
 * off: the host keeps the system palette.
 */
@Composable
internal fun EpisodePageRoot(onBack: () -> Unit, lead: String? = null, content: @Composable () -> Unit) {
    val host = rememberSettingsHost(onBack)
    val context = LocalContext.current
    val library = rememberLibraryPalette(lead)
    val leadNow = remember(lead) { lead?.let { PaletteStore.cached(it) } }
    val palette = library ?: leadNow
    val lumen = remember(context) { com.fahadali.lumora.ui.lumen.Lumen.activityOf(context)?.let { com.fahadali.lumora.ui.lumen.LumenHost.of(it) } }
    val owner = remember { Any() }
    // Before the page composes (the page light reads the host once): what is known now, at once.
    remember(lumen) {
        palette?.let { lumen?.show(it, owner, animate = false) }
        Unit
    }
    LaunchedEffect(lumen, palette) { palette?.let { lumen?.show(it, owner, animate = true) } }
    DisposableEffect(lumen) { onDispose { lumen?.clear(owner) } }
    com.fahadali.lumora.ui.m3e.LumoraTitleTheme(palette) {
        CompositionLocalProvider(LocalSettingsHost provides host) { content() }
    }
}

/** The InteractionSource of the row a [ListPicture] sits in, for row kits that don't pass it by hand. */
internal val LocalRowInteraction = staticCompositionLocalOf<InteractionSource?> { null }

/** Mirrors presses on this element into [source] without consuming them (Initial pass). */
private fun Modifier.watchPresses(source: MutableInteractionSource): Modifier = pointerInput(source) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val press = PressInteraction.Press(down.position)
        source.tryEmit(press)
        val up = waitForUpOrCancellation(PointerEventPass.Initial)
        source.tryEmit(if (up != null) PressInteraction.Release(press) else PressInteraction.Cancel(press))
    }
}

/** The page's notices ([Notice]) on its own M3 snackbar. */
internal fun SettingsHost.notice(): Notice = { text, action, onAction -> snack(text, action, onAction = onAction) }

/**
 * A row's picture (Coming up, New episodes, History): a poster (40 x 60) or, [wide], a 16:9 still
 * (96 x 54), in the kit's tile shapes (LumoraTileDefaults: 8dp posters, 10dp wide pictures), on a
 * quiet tile with [fallback] while it loads and when there is none. The kit's tiles are touch
 * targets of their own and have no glyph for a missing picture, so a row's picture takes their
 * recipe instead: Lumora's glow before the clip, the small halo (it sits in a card), in its title's
 * colour ([glowKey]: PaletteStore.keyFor of the title; [glowPoster] / [glowBackdrop]: what the
 * palette may be read from in Coil's cache, the show's art, never an episode's picture) while the
 * row's [interaction] is pressed or focused. Without one it takes the row's from
 * [LocalRowInteraction] (a row kit that owns its InteractionSource provides it), and without that it
 * follows presses on the picture itself (watched on the Initial pass, never consumed: the row still
 * gets its tap, long-press and scroll).
 */
@Composable
internal fun ListPicture(
    url: String?,
    wide: Boolean,
    fallback: ImageVector,
    interaction: InteractionSource? = null,
    glowKey: String? = null,
    glowPoster: String? = if (wide) null else url,
    glowBackdrop: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    val rowInteraction = interaction ?: LocalRowInteraction.current
    // No row source reachable (the settings kit's entry rows keep theirs inside): the picture's own presses.
    val own = if (rowInteraction == null) remember { MutableInteractionSource() } else null
    val glowSource = rowInteraction ?: own
    val density = LocalDensity.current
    val w = if (wide) STILL_W_DP.dp else POSTER_W_DP.dp
    val h = if (wide) STILL_H_DP.dp else POSTER_H_DP.dp
    val shape = if (wide) LumoraTileDefaults.WideShape else LumoraTileDefaults.PosterShape
    // Twice the size on screen at most: sharp enough, never a full poster decode per row.
    val art = rememberArt(url?.takeIf { it.isNotBlank() }, with(density) { (w * 2).roundToPx() }, with(density) { (h * 2).roundToPx() })
    Box(
        Modifier
            .size(w, h)
            .then(if (own != null) Modifier.watchPresses(own) else Modifier)
            .lumoraGlow(
                shape, glowSource, key = glowKey,
                backdrop = glowBackdrop?.takeIf { it.isNotBlank() }, poster = glowPoster?.takeIf { it.isNotBlank() },
                halo = LumoraGlowDefaults.HaloSmall,
            )
            .clip(shape)
            .background(cs.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) {
            Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(fallback, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(if (wide) 24.dp else 20.dp))
        }
    }
}

/** The bar's Refresh; while a refresh runs, M3E's loading indicator in its place. */
@Composable
internal fun RefreshAction(busy: Boolean, onClick: () -> Unit) {
    if (busy) {
        val said = stringResource(R.string.r3_nav_curtain_loading)
        Box(Modifier.size(48.dp).semantics { contentDescription = said }, contentAlignment = Alignment.Center) {
            LoadingIndicator(Modifier.size(32.dp))
        }
    } else {
        IconButton(onClick = onClick, shapes = IconButtonDefaults.shapes()) {
            Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.refresh))
        }
    }
}

/** What a page built on the episode feed shows. */
internal enum class FeedView { LOADING, ERROR, UNAVAILABLE, EMPTY, LIST }

/**
 * The feed page's view: the loading rows while nothing is known (or while an empty answer older
 * than the feed's 6 h is being asked again), the error when that failed, the feed's own message
 * when it isn't available (no calendar addon), the empty message, or the list. [has]: whether the
 * page has rows in [s].
 */
internal fun feedView(s: FeedState?, has: (FeedState) -> Boolean, loading: Boolean, failed: Boolean, now: Long): FeedView {
    val stale = s == null || now - s.fetchedAt > FEED_STALE_MS
    return when {
        s == null && !failed -> FeedView.LOADING
        s == null -> FeedView.ERROR
        !s.available -> FeedView.UNAVAILABLE
        !has(s) && loading && stale -> FeedView.LOADING
        !has(s) && failed && stale -> FeedView.ERROR
        !has(s) -> FeedView.EMPTY
        else -> FeedView.LIST
    }
}

/**
 * Asking the episode feed for a page ([has]: whether the page has rows): an old answer is shown
 * meanwhile; the work runs on the app's scope, so a fold doesn't start it again. [loading] and
 * [failed] are Compose state. A forced refresh that failed over rows already shown says so.
 */
internal class FeedLoad(
    private val activity: AppCompatActivity,
    private val feed: EpisodeFeed,
    private val has: (FeedState) -> Boolean,
) {
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun load(force: Boolean) {
        if (job?.isActive == true) return
        loading = true
        failed = false
        job = activity.lifecycleScope.launch {
            val result = try {
                activity.app.appScope.async { feed.refresh(force) }.await()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            loading = false
            failed = result == null
            if (result == null && force && feed.state.value?.let(has) == true) {
                SettingsNotices.post(activity.getString(R.string.r2e_refresh_failed))
            }
        }
    }
}

/** An answer older than this doesn't stand in for one being fetched (the feed's 6 h). */
private const val FEED_STALE_MS = 6L * 60 * 60 * 1000
private const val POSTER_W_DP = 40
private const val POSTER_H_DP = 60
private const val STILL_W_DP = 96
private const val STILL_H_DP = 54
