@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.pick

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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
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
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.rememberArt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * "Pick for me" (2026-12-22, the owner: "for lazy people like me who don't know what to watch"): one
 * title at a time, big, with why it was picked and Play under the thumb. No questions first; the
 * three chips narrow it if it matters tonight. "Something else" brings the next; "Not for me" does
 * too, and the taste remembers. The sheet wears each title's own colours.
 */
object PickSheet {
    private var showing = false

    fun show(activity: AppCompatActivity, playlistId: Long, stremio: Boolean, kind: String? = null) {
        if (showing || activity.isFinishing || activity.isDestroyed) return
        showing = true
        val tint = mutableStateOf<ArtPalette?>(null)
        val queue = PickQueue(activity.app, playlistId, stremio)
        ComposeSheet.show(activity, onClosed = { showing = false }, seed = { tint.value?.let { Color(it.art.accent) } }, ownTitle = true) { close ->
            CompositionLocalProvider(LocalLumoraGlow provides (tint.value?.let { Color(it.art.glow) } ?: Color.Unspecified)) {
                PickContent(activity, playlistId, queue, kind, tint, close)
            }
        }
    }
}

@Composable
private fun PickContent(
    activity: AppCompatActivity,
    playlistId: Long,
    queue: PickQueue,
    kind: String?,
    tint: MutableState<ArtPalette?>,
    close: ((() -> Unit)?) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    var filter by remember { mutableStateOf(PickFilter(kind)) }
    var turn by remember { mutableIntStateOf(0) }
    var item by remember { mutableStateOf<PickItem?>(null) }
    var looking by remember { mutableStateOf(true) }
    var served by remember { mutableIntStateOf(-1) }
    LaunchedEffect(turn, filter) {
        // The title on show stays when it still fits a chip just tapped (a length has to be looked up).
        val now = item
        if (now != null && served == turn && !filter.short && filter.allows(now.series, null)) return@LaunchedEffect
        looking = true
        served = turn
        item = queue.next(filter)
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
                (slideInHorizontally(motion.defaultSpatialSpec()) { it / 3 } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                    (slideOutHorizontally(motion.defaultSpatialSpec()) { -it / 3 } + fadeOut(motion.fastEffectsSpec()))
            },
            label = "pick",
        ) { shown ->
            if (shown != null) PickCard(activity, playlistId, shown, tint, current = shown === item, close)
            else Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) {
                if (looking) LumoraLoading() else LumoraEmptyState(
                    icon = if (queue.failed) LumoraIcons.offline else Icons.Rounded.Casino,
                    title = stringResource(if (queue.failed) R.string.pick_offline else R.string.pick_none),
                    body = stringResource(if (queue.failed) R.string.pick_offline_hint else R.string.pick_none_hint),
                )
            }
        }
        val now = item
        if (now != null) Row(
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
                    TasteStore.of(activity).dismiss(playlistId, Related.titleKey(now.ch.url) ?: now.ch.url)
                    turn++
                },
                enabled = !looking,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(h),
            ) { Icon(Icons.Outlined.ThumbDown, contentDescription = stringResource(R.string.not_for_me), tint = cs.onSecondaryContainer) }
        }
    }
}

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
        if (!LumoraPrefs.livingArt(activity)) return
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
                Crossfade(art ?: wash, animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(), label = "art", modifier = Modifier.matchParentSize()) { b ->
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
        if (story != null) Text(
            story, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis,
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
