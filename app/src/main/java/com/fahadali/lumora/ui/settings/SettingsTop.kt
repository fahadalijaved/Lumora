@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.fahadali.lumora.ui.settings

import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import com.fahadali.lumora.ui.m3e.components.lumoraPressScale
import com.fahadali.lumora.ui.m3e.components.MorphShape
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.app
import androidx.graphics.shapes.Morph
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.ThemePrefs
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.m3e.components.rememberArt
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.settingsCardColor
import com.fahadali.lumora.ui.main.MainActivity
import com.materialkolor.hct.Hct
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

/** What the profile card says beside the name: the film being watched and its wide picture, and how much there is. */
private class Shelf(val film: String?, val art: String?, val watching: Int, val saved: Int)

/** The profile in use, also before the table has answered. */
private fun profileOf(shell: com.fahadali.lumora.ui.main.PlaylistHost) = shell.activePlaylist.map { it?.id ?: -1L }.distinctUntilChanged()

/**
 * Settings in the light of the film being watched, as its card at the top: the scheme is that film's, and every section's colour
 * comes from it. Its palette is read once its picture is there (never fetched for this); until then, the last film's shown.
 */
@Composable
internal fun FilmColours(shell: com.fahadali.lumora.ui.main.PlaylistHost, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val film by remember(shell) {
        profileOf(shell).flatMapLatest { id ->
            if (id < 0) flowOf(null) else context.app.repository.observeContinueWatching(id).map { l -> l.firstOrNull { TitleArt.backdrop(it.url) != null }?.url }
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(null)
    var palette by remember { mutableStateOf(com.fahadali.lumora.ui.library.LibraryPalette.last) }
    LaunchedEffect(film) {
        val url = film ?: return@LaunchedEffect
        val key = PaletteStore.keyFor(url)
        repeat(8) {
            (PaletteStore.cached(key) ?: PaletteStore.of(context, key, TitleArt.backdrop(url), null))?.let { palette = it; return@LaunchedEffect }
            delay(700)
        }
    }
    com.fahadali.lumora.ui.m3e.LumoraTitleTheme(palette) {
        com.fahadali.lumora.ui.m3e.LumoraLightTheme {
            CompositionLocalProvider(com.fahadali.lumora.ui.m3e.settings.LocalSettingsAccent provides MaterialTheme.colorScheme.primary, content = content)
        }
    }
}

/**
 * Whose settings these are, the first and largest thing on the page (the owner, 2026-12-25: "it should be awesome, overshadowing
 * the rest. Yet it's the most dull"): the film being watched fills it, the profile's picture stands large in front with its
 * name and account, and what it has. With nothing watched yet it is the profile's own colour. Always dark, as the hero card
 * is: it carries a film's picture. A tap switches the profile.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProfileHero(card: SettingsEnv.Card, env: SettingsEnv, id: Long, onTap: () -> Unit) {
    val shape = MaterialTheme.shapes.extraLarge
    val shelf by remember(env, id) {
        if (id < 0) flowOf(null) else {
            val channels = env.app.database.channels()
            combine(
                env.app.repository.observeContinueWatching(id),
                channels.observeFavoriteCount(id, Kind.MOVIE), channels.observeFavoriteCount(id, Kind.SERIES),
            ) { on, films, series ->
                val film = on.firstOrNull { TitleArt.backdrop(it.url) != null }?.url
                Shelf(film, TitleArt.backdrop(film), on.size, films + series)
            }
        }
    }.collectAsStateWithLifecycle(null)
    // With a film's picture the card is in that film's colour, as the page is; else in the profile's.
    val primary = MaterialTheme.colorScheme.primary
    val own = card.light?.takeIf { shelf?.art == null } ?: primary.toArgb()
    val (deep, mid) = remember(own) {
        val h = Hct.fromInt(own)
        val c = minOf(h.chroma, 36.0)
        Color(Hct.from(h.hue, c, 10.0).toInt()) to Color(Hct.from(h.hue, c, 28.0).toInt())
    }
    val density = LocalDensity.current
    val turn = com.fahadali.lumora.ui.m3e.settings.LocalSlowTurn.current
    val art = rememberArt(shelf?.art, with(density) { 400.dp.roundToPx() }, with(density) { 225.dp.roundToPx() })
    Surface(
        onClick = onTap,
        modifier = Modifier.fillMaxWidth().semantics { onClick(label = card.tapLabel) { onTap(); true } },
        shape = shape,
        color = deep,
        contentColor = Color.White,
    ) {
        Box {
            Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(mid, deep))))
            // Nothing watched yet: a large faded shape in the profile's colour, turning as the sections' do.
            if (art == null) Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 72.dp, y = 56.dp)
                        .requiredSize(248.dp)
                        .graphicsLayer { rotationZ = turn() }
                        .clip(MaterialShapes.Cookie12Sided.toShape())
                        .background(Color.White.copy(alpha = 0.08f)),
                )
            }
            Crossfade(art, Modifier.matchParentSize(), label = "profileArt") { b ->
                if (b != null) Image(b, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            }
            // The words' ground: the profile's own deep colour coming up over the picture.
            if (art != null) Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to deep.copy(alpha = 0f), 0.35f to deep.copy(alpha = 0.2f), 0.62f to deep.copy(alpha = 0.82f), 1f to deep)))
            Icon(
                Icons.Rounded.SwapHoriz, contentDescription = null, tint = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp).size(40.dp).background(deep.copy(alpha = 0.6f), CircleShape).padding(8.dp),
            )
            Column(Modifier.fillMaxWidth().heightIn(min = 256.dp).padding(20.dp), verticalArrangement = Arrangement.Bottom) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(88.dp)) {
                        card.avatar?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(card.title ?: " ", style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            card.summary ?: " ", style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (card.expired) Color(0xFFFFB4AB) else Color.White.copy(alpha = 0.8f),
                        )
                    }
                }
                val s = shelf
                if (s != null && s.watching + s.saved > 0) Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Figure(s.watching, env.s(R.string.home_continue))
                    Figure(s.saved, env.s(R.string.my_list))
                }
            }
        }
    }
}

@Composable
private fun Figure(n: Int, name: String) {
    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(n.toString(), style = MaterialTheme.typography.titleLarge)
        Text(name, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One quick button: [on] null for one that goes round its choices or somewhere else. [name] stands under it. */
private class Quick(val name: String, val state: String, val icon: ImageVector, val on: Boolean?, val tap: () -> Unit)

/**
 * What is changed most, one tap each, as a remote's buttons on one card: IPTV or Stremio, the theme, and the switches people look
 * for. A button that is on takes the film's colour and grows M3E's nine sides; off, it is a plain disc.
 */
@Composable
internal fun QuickButtons(env: SettingsEnv, host: SettingsHost, stremio: Boolean) {
    // Read here: nothing passed in changes with a setting, so without it a button saved and kept saying what it said.
    host.version
    val prefs = env.prefs
    fun flip(title: Int, icon: ImageVector, key: SettingsKeys.Bool, set: (Boolean) -> Unit = { key.set(prefs, it) }): Quick {
        val on = key.get(prefs)
        return Quick(env.s(title), env.s(if (on) R.string.on else R.string.off), icon, on) { set(!on); host.changed() }
    }
    val modes = env.array(SettingsKeys.THEME.values)
    val names = env.array(SettingsKeys.THEME.entries)
    val at = modes.indexOf(SettingsKeys.THEME.get(prefs)).coerceAtLeast(0)
    val all = buildList {
        add(Quick(env.s(if (stremio) R.string.switch_to_iptv else R.string.switch_to_stremio), env.s(if (stremio) R.string.chooser_stremio else R.string.chooser_iptv), if (stremio) Icons.Rounded.LiveTv else Icons.Rounded.Movie, null) {
            env.activity.startActivity(MainActivity.useSourceIntent(env.activity, !stremio))
        })
        val icon = when (modes.getOrNull(at)) { "LIGHT" -> Icons.Rounded.LightMode; "DARK" -> Icons.Rounded.DarkMode; else -> Icons.Rounded.BrightnessAuto }
        add(Quick(env.s(R.string.appearance_theme) + "\n" + names.getOrElse(at) { "" }, names.getOrElse(at) { "" }, icon, null) {
            ThemePrefs.set(env.activity, ThemePrefs.Mode.valueOf(modes[(at + 1) % modes.size]))
            host.changed()
        })
        if (env.appIsDark()) add(flip(R.string.appearance_pure_black, Icons.Rounded.Contrast, SettingsKeys.PURE_BLACK) { ThemePrefs.setPureBlack(env.activity, it); env.activity.recreate() })
        else add(flip(R.string.lumora_pref_living_art, Icons.Rounded.AutoAwesome, SettingsKeys.LIVING_ART))
        add(flip(R.string.pref_subtitles, Icons.Rounded.ClosedCaption, SettingsKeys.SUBTITLES_ON))
        add(flip(R.string.pref_autoplay, Icons.Rounded.SkipNext, SettingsKeys.AUTOPLAY_NEXT))
        add(flip(R.string.pref_hide_spoilers, Icons.Rounded.VisibilityOff, SettingsKeys.HIDE_SPOILERS))
    }
    Column(
        Modifier.fillMaxWidth().background(settingsCardColor(), MaterialTheme.shapes.extraLarge).padding(horizontal = 8.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        all.chunked(3).forEach { line -> Row { line.forEach { QuickButton(it, Modifier.weight(1f)) } } }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QuickButton(q: Quick, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val on = q.on == true
    val press = remember { MutableInteractionSource() }
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val grown by animateFloatAsState(if (on) 1f else 0f, motion.defaultSpatialSpec(), label = "quickShape")
    // A choice (the source, the theme) is neither on nor off: a quiet tone between the two.
    val fill by animateColorAsState(if (on) cs.primary else if (q.on == null) cs.secondaryContainer else cs.surfaceContainerHighest, motion.defaultEffectsSpec(), label = "quickFill")
    val ink by animateColorAsState(if (on) cs.onPrimary else if (q.on == null) cs.onSecondaryContainer else cs.onSurfaceVariant, motion.defaultEffectsSpec(), label = "quickInk")
    Column(
        modifier
            .clickable(press, indication = null, onClick = q.tap)
            .semantics(mergeDescendants = true) {
                if (q.on != null) { role = Role.Switch; toggleableState = ToggleableState(q.on) } else { role = Role.Button; stateDescription = q.state }
            }
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(64.dp).lumoraPressScale(press, 0.88f).clip(MorphShape(morph, grown.coerceIn(0f, 1f))).background(fill), contentAlignment = Alignment.Center) {
            Icon(q.icon, contentDescription = null, tint = ink, modifier = Modifier.size(26.dp))
        }
        Text(q.name, style = MaterialTheme.typography.labelMedium, color = cs.onSurface, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
