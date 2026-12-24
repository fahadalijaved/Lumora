package com.fahadali.lumora.ui.main

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.moods.Mood
import com.fahadali.lumora.data.stremio.GenreCatalogs
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.browse.DiscoverActivity
import com.fahadali.lumora.ui.channels.ChannelsActivity
import com.fahadali.lumora.ui.downloads.DownloadsActivity
import com.fahadali.lumora.ui.library.HistoryActivity
import com.fahadali.lumora.ui.library.HubTab
import com.fahadali.lumora.ui.local.LocalVideosActivity
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraOverlay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Hold a tab: what lies deeper in it comes up right over the thumb (2026-12-24; the TV's hold-Back, for a phone: the
 * owner, "implement more ideas like this in the app"). Only a shortcut: everything here is on the pages too.
 */
internal object TabPlaces {

    class Place(val name: String, val icon: ImageVector?, val go: () -> Unit)

    /** What the shell does for it. */
    interface Shell {
        fun mood(m: Mood)
        fun pickForMe()
        fun speak()
        fun type()
        fun guide()
    }

    /** Genres or groups shown: the menu stays in reach of the thumb that holds the tab. */
    const val MAX = 7

    /** [up]: the bar is at the bottom (the rail's menu opens beside its tab, from the top). */
    fun show(activity: MainActivity, tab: Int, at: Rect, up: Boolean, p: PlaylistEntity?, shell: Shell) {
        activity.lifecycleScope.launch {
            val places = try {
                of(activity, tab, p, shell)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (places.isEmpty() || activity.isFinishing) return@launch
            val icons = places.associate { it.name to it.icon }
            // Over the bar the menu grows upwards: the first place is the one next to the thumb.
            val near = if (up) places.asReversed() else places
            LumoraOverlay.menuAt(activity, at, near.map { it.name to it.go }, iconOf = { icons[it.toString()] }, holeCorner = (at.height() / 2f / activity.resources.displayMetrics.density).dp)
        }
    }

    private suspend fun of(a: MainActivity, tab: Int, p: PlaylistEntity?, shell: Shell): List<Place> {
        fun s(@StringRes id: Int) = a.getString(id)
        fun open(i: Intent): () -> Unit = { a.startActivity(i) }
        return when (tab) {
            R.id.nav_home -> if (p == null) emptyList() else {
                listOf(Place(s(R.string.pick_for_me), Icons.Rounded.Casino, shell::pickForMe)) +
                    if (p.isStremio) Mood.entries.map { m -> Place(s(m.label), ImageVector.vectorResource(a.theme, a.resources, m.glyph)) { shell.mood(m) } } else emptyList()
            }
            R.id.nav_movies -> if (p == null) emptyList() else genres(a, p, Kind.MOVIE, s(R.string.all_movies))
            R.id.nav_series -> if (p == null) emptyList() else genres(a, p, Kind.SERIES, s(R.string.all_series))
            R.id.nav_live -> if (p == null) emptyList() else {
                listOf(
                    Place(s(R.string.tv_guide), LumoraIcons.guide, shell::guide),
                    Place(s(R.string.home_fav_channels), LumoraIcons.favouriteFilled, open(ChannelsActivity.intent(a, p.id, Kind.LIVE, s(R.string.home_fav_channels), favoritesOnly = true))),
                ) + groups(a, p, Kind.LIVE, MAX - 1)
            }
            R.id.nav_library -> if (p == null) emptyList() else {
                HubTab.entries.map { t -> Place(s(t.label), t.icon, open(HistoryActivity.intent(a, p.id, t))) } +
                    Place(s(R.string.downloads), LumoraIcons.download, open(Intent(a, DownloadsActivity::class.java))) +
                    Place(s(R.string.local_title), LumoraIcons.onThisPhone, open(LocalVideosActivity.intent(a)))
            }
            R.id.nav_search -> listOf(
                Place(s(R.string.place_speak), Icons.Rounded.Mic, shell::speak),
                Place(s(R.string.place_type), Icons.Rounded.Keyboard, shell::type),
            )
            else -> emptyList()
        }
    }

    private suspend fun genres(a: MainActivity, p: PlaylistEntity, kind: String, all: String): List<Place> {
        if (!p.isStremio) {
            return listOf(Place(all, null) { a.startActivity(ChannelsActivity.intent(a, p.id, kind, all)) }) + groups(a, p, kind, MAX)
        }
        val type = if (kind == Kind.SERIES) Stremio.TYPE_SERIES else Stremio.TYPE_MOVIE
        val from = withContext(Dispatchers.Default) { GenreCatalogs.sources(a.app.stremioFor(p.id).addons.value, type) }.firstOrNull()
        return listOf(Place(all, null) { a.startActivity(DiscoverActivity.intent(a, p.id, type)) }) +
            from?.let { src ->
                src.options.filter { it.isNotBlank() }.take(MAX).map { g ->
                    Place(g, null) { a.startActivity(DiscoverActivity.intent(a, p.id, type, src.addon.base, src.catalog.id, g)) }
                }
            }.orEmpty()
    }

    private suspend fun groups(a: MainActivity, p: PlaylistEntity, kind: String, n: Int): List<Place> =
        a.app.repository.observeGroups(p.id, kind, a.app.settings.hideAdult).first().filter { it.name.isNotBlank() }.take(n).map { g ->
            Place(g.name, null) { a.startActivity(ChannelsActivity.intent(a, p.id, kind, g.name, group = g.name)) }
        }
}

/** The app icon's own shortcuts (hold it on the home screen). They open behind "Who's watching?" and a PIN, never past them. */
internal object IconShortcuts {
    const val EXTRA = "shortcut"
    const val WATCHING = "watching"
    const val PICK = "pick"
    const val SEARCH = "search"

    fun publish(context: Context) {
        fun one(id: String, @StringRes name: Int, icon: Int, rank: Int) = ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(context.getString(name))
            .setIcon(IconCompat.createWithResource(context, icon))
            .setRank(rank)
            .setIntent(
                Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(EXTRA, id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            ).build()
        // The launcher refuses too many changes in a row: never worth a crash.
        runCatching {
            ShortcutManagerCompat.setDynamicShortcuts(
                context,
                listOf(
                    one(WATCHING, R.string.home_continue, R.drawable.ic_shortcut_watching, 0),
                    one(PICK, R.string.pick_for_me, R.drawable.ic_shortcut_pick, 1),
                    one(SEARCH, R.string.search, R.drawable.ic_shortcut_search, 2),
                ),
            )
        }
    }
}
