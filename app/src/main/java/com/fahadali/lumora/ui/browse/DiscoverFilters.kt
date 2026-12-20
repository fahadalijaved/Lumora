package com.fahadali.lumora.ui.browse

import androidx.paging.LoadState
import com.fahadali.lumora.data.stremio.DiscoverSource

/** What Discover shows under its filters: the grid, its loading tiles, or one of its messages. */
internal enum class DiscoverShown { GRID, LOADING, EMPTY, ERROR, NO_SOURCES }

/**
 * Discover's rules that don't draw anything (moved out of the View page, W1-DISCOVER): what the page
 * shows for a set of load states, the way out of an empty answer, the genre / year sheet's rows and
 * the catalog chip's keys. Pure.
 */
internal object DiscoverFilters {

    /**
     * What the page shows. [hasSource]: the profile has a catalog of this kind; [count]: the tiles
     * on the grid; [changing]: those tiles are an OLDER answer's (a filter was just changed and the
     * new answer isn't on screen yet), so they stay hidden under the loading tiles.
     *
     * Read on every page update (LazyPagingItems' item list and its load states, both snapshot
     * state): an answer that is empty from the start never changes the load states (NotLoading to
     * NotLoading is deduped, CLAUDE.md "Paging"), its pages do.
     */
    fun shown(hasSource: Boolean, refresh: LoadState, append: LoadState, count: Int, changing: Boolean): DiscoverShown = when {
        !hasSource -> DiscoverShown.NO_SOURCES
        refresh is LoadState.Error && (count == 0 || changing) -> DiscoverShown.ERROR
        changing -> DiscoverShown.LOADING
        count > 0 -> DiscoverShown.GRID
        // The first pages were all filtered out and the next one failed.
        append is LoadState.Error -> DiscoverShown.ERROR
        refresh is LoadState.NotLoading && append.endOfPaginationReached -> DiscoverShown.EMPTY
        else -> DiscoverShown.LOADING
    }

    /** An empty answer's button: back to all genres / years ([ALL]), pick a year a catalog needs ([PICK]), or none. */
    enum class EmptyAction { ALL, PICK, NONE }

    /** A genre picked: back to all of them. A year a catalog needs: another year. Else nothing to offer. */
    fun emptyAction(sel: DiscoverViewModel.Selection): EmptyAction = when {
        sel.value != null && sel.filter?.required == false -> EmptyAction.ALL
        sel.filter?.required == true -> EmptyAction.PICK
        else -> EmptyAction.NONE
    }

    /**
     * The genre / year sheet: [labels] in order ("All genres" first, unless the catalog needs a
     * value: a year for "New"), [checked] the row in use (-1: none), and [valueAt] the value a row
     * stands for (null: all of them).
     */
    class ValueChoices internal constructor(val labels: List<String>, val checked: Int, private val withAll: Boolean, private val options: List<String>) {
        fun valueAt(index: Int): String? = if (withAll && index == 0) null else options.getOrNull(index - if (withAll) 1 else 0)
    }

    /** [ValueChoices] for [sel]'s filter ([allLabel]: "All genres" / "All years"); null when it has none. */
    fun valueChoices(sel: DiscoverViewModel.Selection, allLabel: String): ValueChoices? {
        val f = sel.filter ?: return null
        val withAll = !f.required
        val offset = if (withAll) 1 else 0
        val labels = (if (withAll) listOf(allLabel) else emptyList()) + f.options
        val checked = sel.value?.let { v -> f.options.indexOf(v).takeIf { it >= 0 }?.plus(offset) } ?: if (withAll) 0 else -1
        return ValueChoices(labels, checked, withAll, f.options)
    }

    /** One catalog of one addon (the catalog menu's rows, and which one is checked). */
    fun sourceKey(s: DiscoverSource): String = s.addon.manifestUrl + "\u0000" + s.catalog.id

    /**
     * The end line under the grid ("That's everything in Sci-Fi": [name] is what the grid holds),
     * only under titles: an empty answer has the page's own empty state.
     */
    fun endName(sel: DiscoverViewModel.Selection, count: Int): String? = sel.shownName?.takeIf { count > 0 }

    /** The foot of the grid shows something for [append]: loading, a failed page, or the end (with [endName]). */
    fun hasFooter(append: LoadState, endName: String?): Boolean =
        append is LoadState.Loading || append is LoadState.Error ||
            (append is LoadState.NotLoading && append.endOfPaginationReached && endName != null)
}
