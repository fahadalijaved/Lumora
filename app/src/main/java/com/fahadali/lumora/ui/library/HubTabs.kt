@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.library

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.MenuAction
import com.fahadali.lumora.ui.m3e.settings.RowMenu
import com.fahadali.lumora.ui.m3e.settings.settingsRowColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Where a title stands (asked for on X, 2026-12): the four lists of one page, and their chips in Library. */
enum class HubTab(@StringRes val label: Int, val icon: ImageVector) {
    WATCHING(R.string.hub_watching, Icons.Rounded.PlayCircleOutline),
    SAVED(R.string.hub_saved, Icons.Rounded.BookmarkBorder),
    FINISHED(R.string.hub_finished, Icons.Rounded.CheckCircleOutline),
    DROPPED(R.string.hub_dropped, Icons.Rounded.VisibilityOff);

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: FINISHED

        /** Films and shows: what My List holds beside channels. */
        val KINDS = listOf(Kind.MOVIE, Kind.SERIES)
        const val SAVED_MAX = 5_000

        /** How many titles each list has now. */
        fun counts(repo: PlaylistRepository, playlistId: Long): Flow<Map<HubTab, Int>> = combine(
            repo.observeContinueWatchingAll(playlistId), repo.observeFavoriteTitles(playlistId, KINDS, SAVED_MAX),
            repo.history(playlistId).entries, repo.dropped(playlistId).entries,
        ) { watching, saved, finished, dropped ->
            mapOf(WATCHING to watching.size, SAVED to saved.size, FINISHED to finished.size, DROPPED to dropped.size)
        }.distinctUntilChanged()
    }
}

/** Over the page's own margin ([by] on each side): a row that scrolls runs to the screen's edge, it isn't cut before it. */
internal fun Modifier.overMargin(by: Dp): Modifier = layout { measurable, constraints ->
    val side = by.roundToPx()
    val wide = constraints.maxWidth + 2 * side
    val placed = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
    layout(constraints.maxWidth, placed.height) { placed.place(-side, 0) }
}

/** The four lists as chips ("Watching 4"); [selected] null: none is open (Library's own row, a tap opens the page). */
@Composable
internal fun HubChips(counts: Map<HubTab, Int>, selected: HubTab?, inset: Dp, modifier: Modifier = Modifier, onPick: (HubTab) -> Unit) {
    val scroll = rememberScrollState()
    // The open one is in sight, also when it is the last.
    LaunchedEffect(selected) { if (selected != null) scroll.animateScrollTo(if (selected.ordinal * 2 >= HubTab.entries.size) scroll.maxValue else 0) }
    Row(
        modifier.horizontalScroll(scroll).padding(horizontal = inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (t in HubTab.entries) {
            val n = counts[t] ?: 0
            val name = stringResource(t.label)
            LumoraFilterChip(
                selected = t == selected, onClick = { onPick(t) }, label = if (n > 0) "$name  $n" else name,
                leadingIcon = t.icon.takeIf { selected == null },
            )
        }
    }
}

/** A title in one of the lists: its poster, its name and one line; a tap opens it, a long-press has its menu. */
@Composable
internal fun HubRow(
    name: String, line: String?, poster: String?, kind: String, key: String, shapes: ListItemShapes,
    menu: suspend () -> List<MenuAction>, modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val host = LocalSettingsHost.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val press = remember { MutableInteractionSource() }
    var actions by remember { mutableStateOf<List<MenuAction>?>(null) }
    Box {
        SegmentedListItem(
            onClick = {
                onClick()
                host.changed()
            },
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch { actions = menu() }
            },
            modifier = modifier,
            shapes = shapes,
            verticalAlignment = Alignment.CenterVertically,
            interactionSource = press,
            leadingContent = {
                ListPicture(
                    poster, wide = false, fallback = if (kind == Kind.SERIES) Icons.Rounded.Tv else Icons.Rounded.Movie,
                    interaction = press, glowKey = remember(key) { PaletteStore.keyFor(key) },
                )
            },
            supportingContent = line?.let { { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            colors = settingsRowColors(),
            content = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        )
        RowMenu(actions != null, { actions = null }) { actions.orEmpty() }
    }
}
