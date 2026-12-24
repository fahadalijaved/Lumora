@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.home

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.browse.EditCategoriesActivity
import com.fahadali.lumora.ui.m3e.settings.EmptyState
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.MessageDialog
import com.fahadali.lumora.ui.m3e.settings.SearchAction
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.m3e.settings.groupItemKey
import com.fahadali.lumora.ui.m3e.settings.rememberPageSearch
import com.fahadali.lumora.ui.m3e.settings.rememberReorderState
import com.fahadali.lumora.ui.m3e.settings.rememberSettingsHost
import com.fahadali.lumora.ui.m3e.settings.reorderRow

/** The Rows card's group key (its rows' list keys: [groupItemKey]). */
private const val ROWS = "rows"

/** More rows than this: a search action. */
private const val SEARCH_FROM = 20

private const val DIALOG_RESET = "reset"

/**
 * Edit rows in Material 3 Expressive (see [EditRowsActivity]). Every change is saved at once; the
 * page reads the saved order and hidden set again on every change (a SharedPreferences listener),
 * so a fold, Reset or another screen's change shows as it is. A drag only saves when the finger
 * lifts; meanwhile the Rows card follows the finger's order.
 */
@Composable
internal fun EditRowsScreen(playlistId: Long, page: String, sources: List<EditRowsModel.Source>, onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val settings = remember(context) { context.app.settings }
    val host = rememberSettingsHost(onBack)
    val search = rememberPageSearch()
    val listState = rememberLazyListState()
    /** The Rows card's order while a row is dragged (saved once, when the finger lifts). */
    var dragOrder by remember { mutableStateOf<List<String>?>(null) }
    val strings = remember(context) { context.resources }

    fun blockTitle(token: String, members: List<EditRowsModel.Source>): String = when (token) {
        HomeRowPrefs.BLOCK_CATEGORIES -> strings.getString(R.string.r2hp_block_categories)
        HomeRowPrefs.BLOCK_LIVE -> strings.getString(R.string.r2hp_block_live)
        else -> members.firstOrNull()?.title ?: token.removePrefix("@")
    }

    fun kindName(kind: String): String = strings.getString(
        when (kind) {
            Kind.SERIES -> R.string.tab_series
            Kind.LIVE -> R.string.tab_live
            else -> R.string.tab_movies
        }
    )

    fun build(live: List<String>?) = EditRowsModel.build(
        sources = sources,
        savedOrder = HomeRowPrefs.order(settings.prefs, playlistId, page),
        hidden = settings.hiddenRows(playlistId, page),
        query = search.query.trim(),
        page = page,
        live = live,
        blockTitle = ::blockTitle,
    )

    /** [ids] (the Rows card in its new order) saved, with what isn't listed now kept in its place. */
    fun save(ids: List<String>) {
        val merged = EditRowsModel.merged(HomeRowPrefs.order(settings.prefs, playlistId, page), ids)
        HomeRowPrefs.setOrder(settings.prefs, playlistId, page, merged)
    }

    val prefix = groupItemKey(ROWS, "")
    val reorder = rememberReorderState(
        listState = listState,
        group = ROWS,
        onMove = { from, to ->
            val order = dragOrder ?: build(null).slotOrder
            dragOrder = EditRowsModel.movedOnto(order, from.removePrefix(prefix), to.removePrefix(prefix))
        },
        onDrop = {
            // Saved first: the rebuild that follows reads the new order (no jump back for a frame).
            dragOrder?.let(::save)
            dragOrder = null
        },
    )

    val pageName = when (page) {
        EditRowsActivity.PAGE_HOME -> stringResource(R.string.nav_home)
        Kind.MOVIE -> stringResource(R.string.tab_movies)
        Kind.SERIES -> stringResource(R.string.tab_series)
        else -> null
    }

    CompositionLocalProvider(LocalSettingsHost provides host) {
        SettingsPage(
            title = stringResource(R.string.edit_rows),
            subtitle = pageName,
            listState = listState,
            search = search,
            reorder = reorder,
            actions = {
                // Search only where there is a lot to look through (an IPTV page with hundreds of categories).
                if (sources.size > SEARCH_FROM) SearchAction(search)
                IconButton(onClick = { host.open(DIALOG_RESET) }, enabled = sources.isNotEmpty(), shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = stringResource(R.string.r2hp_reset))
                }
            },
            empty = {
                if (sources.isEmpty()) {
                    EmptyState(Icons.Rounded.ViewAgenda, stringResource(R.string.r2hp_empty), stringResource(R.string.r2hp_empty_hint))
                } else {
                    EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.no_results), stringResource(R.string.r3_lists_no_match_hint))
                }
            },
        ) {
            dialog(DIALOG_RESET) {
                MessageDialog(
                    title = strings.getString(R.string.r2hp_reset_title),
                    text = strings.getString(R.string.r2hp_reset_message),
                    confirm = strings.getString(R.string.r2hp_reset) to {
                        HomeRowPrefs.reset(settings, playlistId, page)
                        host.snack(strings.getString(R.string.r2hp_reset_done))
                    },
                    dismissLabel = strings.getString(android.R.string.cancel),
                )
            }
            if (sources.isEmpty()) return@SettingsPage
            val v = build(dragOrder)
            if (v.nothing) return@SettingsPage

            if (v.slots.isNotEmpty()) header(strings.getString(R.string.r2hp_card_rows), key = ROWS)
            group(ROWS) {
                for (slot in v.slots) {
                    val rowsText = strings.getQuantityString(R.plurals.r2hp_block_rows, slot.count, slot.count)
                    val summary = when {
                        !slot.block -> null
                        slot.hidden -> strings.getString(R.string.r2hp_block_hidden, rowsText)
                        slot.shown < slot.count -> strings.getString(R.string.r2hp_block_some_shown, slot.shown, slot.count)
                        else -> rowsText
                    }
                    // Drag has no voice: screen readers get Move up / Move down / Move to top on the row.
                    val moves = if (!v.draggable) emptyList() else buildList<Pair<String, () -> Unit>> {
                        fun move(delta: Int) {
                            EditRowsModel.moved(v.slotOrder, slot.id, delta)?.let(::save)
                            view.announceForAccessibility(strings.getString(R.string.r2hp_moved, slot.title))
                        }
                        if (!slot.isFirst) {
                            add(strings.getString(R.string.r2hp_move_up) to { move(-1) })
                            add(strings.getString(R.string.r2hp_move_to_top) to { move(-v.slotOrder.size) })
                        }
                        if (!slot.isLast) add(strings.getString(R.string.r2hp_move_down) to { move(1) })
                    }
                    reorderRow(
                        key = slot.id,
                        title = slot.title,
                        subtitle = summary,
                        reorder = reorder,
                        draggable = v.draggable,
                        checked = !slot.hidden,
                        moves = moves,
                    ) {
                        val now = settings.hiddenRows(playlistId, page)
                        val next = EditRowsModel.slotHidden(now, slot, hide = !slot.hidden, sources)
                        if (next != now) settings.setHiddenRows(playlistId, page, next)
                    }
                }
            }
            // A card per block, in the Rows card's order: its rows, then where to order them.
            for (card in v.blocks) {
                if (card.members.isEmpty() && card.kinds.isEmpty()) continue
                header(card.title, key = "b:${card.token}")
                group("b:${card.token}") {
                    for (m in card.members) {
                        switch(
                            key = m.key,
                            title = m.title,
                            checked = !m.hidden,
                        ) { on ->
                            val now = settings.hiddenRows(playlistId, page)
                            val next = EditRowsModel.memberHidden(now, m, hide = !on)
                            if (next != now) settings.setHiddenRows(playlistId, page, next)
                        }
                    }
                    for (kind in card.kinds) {
                        val label = if (card.kinds.size == 1) strings.getString(R.string.r2hp_order_categories)
                        else strings.getString(R.string.r2hp_order_categories_of, kindName(kind))
                        link("order:$kind", label, kindName(kind), Icons.Rounded.SwapVert) {
                            context.startActivity(EditCategoriesActivity.intent(context, playlistId, kind))
                        }
                    }
                }
            }
        }
    }
}
