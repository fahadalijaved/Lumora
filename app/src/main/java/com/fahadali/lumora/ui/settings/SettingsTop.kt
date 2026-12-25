package com.fahadali.lumora.ui.settings

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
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

/** What the profile card says beside the name: the wide picture of what is being watched, and how much there is. */
private class Shelf(val art: String?, val watching: Int, val saved: Int)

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
    val own = card.light ?: MaterialTheme.colorScheme.primary.toArgb()
    val (deep, mid) = remember(own) {
        val h = Hct.fromInt(own)
        val c = minOf(h.chroma, 36.0)
        Color(Hct.from(h.hue, c, 10.0).toInt()) to Color(Hct.from(h.hue, c, 28.0).toInt())
    }
    val shelf by remember(env, id) {
        if (id < 0) flowOf(null) else {
            val channels = env.app.database.channels()
            combine(
                env.app.repository.observeContinueWatching(id),
                channels.observeFavoriteCount(id, Kind.MOVIE), channels.observeFavoriteCount(id, Kind.SERIES),
            ) { on, films, series -> Shelf(on.firstNotNullOfOrNull { TitleArt.backdrop(it.url) }, on.size, films + series) }
        }
    }.collectAsStateWithLifecycle(null)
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

/** One quick button: [on] null for one that goes round its choices or somewhere else. */
private class Quick(val title: String, val state: String, val icon: ImageVector, val on: Boolean?, val lit: Boolean = on == true, val tap: () -> Unit)

/** What is changed most, one tap each, two to a line: IPTV or Stremio, the theme, and the switches people look for. */
@Composable
internal fun QuickButtons(env: SettingsEnv, host: SettingsHost, stremio: Boolean) {
    // Read here: nothing passed in changes with a setting, so without it a button saved and kept saying what it said.
    host.version
    val prefs = env.prefs
    fun state(on: Boolean) = env.s(if (on) R.string.on else R.string.off)
    fun flip(title: Int, icon: ImageVector, key: SettingsKeys.Bool, set: (Boolean) -> Unit = { key.set(prefs, it) }): Quick {
        val on = key.get(prefs)
        return Quick(env.s(title), state(on), icon, on) { set(!on); host.changed() }
    }
    val modes = env.array(SettingsKeys.THEME.values)
    val names = env.array(SettingsKeys.THEME.entries)
    val at = modes.indexOf(SettingsKeys.THEME.get(prefs)).coerceAtLeast(0)
    val all = buildList {
        add(Quick(env.s(if (stremio) R.string.chooser_stremio else R.string.chooser_iptv), env.s(if (stremio) R.string.switch_to_iptv else R.string.switch_to_stremio), if (stremio) Icons.Rounded.Movie else Icons.Rounded.LiveTv, null, lit = true) {
            env.activity.startActivity(MainActivity.useSourceIntent(env.activity, !stremio))
        })
        val icon = when (modes.getOrNull(at)) { "LIGHT" -> Icons.Rounded.LightMode; "DARK" -> Icons.Rounded.DarkMode; else -> Icons.Rounded.BrightnessAuto }
        add(Quick(env.s(R.string.appearance_theme), names.getOrElse(at) { "" }, icon, null, lit = true) {
            ThemePrefs.set(env.activity, ThemePrefs.Mode.valueOf(modes[(at + 1) % modes.size]))
            host.changed()
        })
        if (env.appIsDark()) add(flip(R.string.appearance_pure_black, Icons.Rounded.Contrast, SettingsKeys.PURE_BLACK) { ThemePrefs.setPureBlack(env.activity, it); env.activity.recreate() })
        else add(flip(R.string.lumora_pref_living_art, Icons.Rounded.AutoAwesome, SettingsKeys.LIVING_ART))
        add(flip(R.string.pref_subtitles, Icons.Rounded.ClosedCaption, SettingsKeys.SUBTITLES_ON))
        add(flip(R.string.pref_autoplay, Icons.Rounded.SkipNext, SettingsKeys.AUTOPLAY_NEXT))
        add(flip(R.string.pref_hide_spoilers, Icons.Rounded.VisibilityOff, SettingsKeys.HIDE_SPOILERS))
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        all.chunked(2).forEach { line ->
            // As tall as the taller of the two (a name on two lines).
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) { line.forEach { QuickButton(it, Modifier.weight(1f).fillMaxHeight()) } }
        }
    }
}

/** On, it is round and in the page's colour; off, a quiet card: M3E's toggle, large. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QuickButton(q: Quick, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val corner by animateDpAsState(if (q.lit) 36.dp else 20.dp, motion.fastSpatialSpec(), label = "quickCorner")
    val fill by animateColorAsState(if (q.lit) cs.primary else settingsCardColor(), motion.defaultEffectsSpec(), label = "quickFill")
    val ink by animateColorAsState(if (q.lit) cs.onPrimary else cs.onSurface, motion.defaultEffectsSpec(), label = "quickInk")
    Surface(
        onClick = q.tap,
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        color = fill,
        contentColor = ink,
        modifier = modifier.semantics {
            if (q.on != null) { role = Role.Switch; toggleableState = ToggleableState(q.on) } else { role = Role.Button; stateDescription = q.state }
        },
    ) {
        Row(Modifier.heightIn(min = 72.dp).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(q.icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Column {
                Text(q.title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(q.state, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
