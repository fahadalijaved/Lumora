package com.fahadali.lumora.ui.common

// The grouping behind card lists, with no View code: used by the old View lists (CardList.kt) and
// by the M3E pages (Live TV's categories, as segmented groups under subheaders). Moved here
// verbatim from CardList.kt (2026-10-29), so CardList.kt can go once no View list uses it.

/**
 * A row of a grouped list: a header, or a value with its place in its card (the corners it gets).
 */
sealed interface CardItem<out T> {
    data class Header(val title: String) : CardItem<Nothing>
    data class Row<T>(val value: T, val position: Position) : CardItem<T>

    enum class Position { SINGLE, TOP, MIDDLE, BOTTOM }
}

/** Flattens (header, rows) groups into card items with the right corner positions. */
fun <T> buildCards(groups: List<Pair<String?, List<T>>>): List<CardItem<T>> = buildList {
    groups.filter { it.second.isNotEmpty() }.forEach { (title, rows) ->
        if (!title.isNullOrBlank()) add(CardItem.Header(title))
        rows.forEachIndexed { i, v ->
            val pos = when {
                rows.size == 1 -> CardItem.Position.SINGLE
                i == 0 -> CardItem.Position.TOP
                i == rows.lastIndex -> CardItem.Position.BOTTOM
                else -> CardItem.Position.MIDDLE
            }
            add(CardItem.Row(v, pos))
        }
    }
}

/**
 * Groups provider categories by their prefix ("UK - Sports - Live" -> "UK"), keeping the
 * provider's order; consecutive categories with the same prefix share a card. Returns
 * (prefix or null, list of (fullName, displayName-without-prefix)).
 */
fun groupByPrefix(names: List<String>): List<Pair<String?, List<Pair<String, String>>>> {
    val out = mutableListOf<Pair<String?, MutableList<Pair<String, String>>>>()
    for (name in names) {
        val (prefix, rest) = splitPrefix(name)
        val last = out.lastOrNull()
        if (last != null && last.first == prefix) last.second += name to rest
        else out += prefix to mutableListOf(name to rest)
    }
    return out
}

/**
 * A provider category as it reads where categories of several prefixes share one list (Pinned on
 * Live TV and in the category sheet, Edit categories, a channel's line on All channels):
 * "UK | Sports" -> "Sports · UK". No prefix: the name as it is. The raw name stays the filter key
 * everywhere (ChannelsViewModel.group, CategoryPrefs); this is only what is shown, so a category
 * never has two names (one with the provider's pipe) on two screens. A page of one category shows
 * [splitPrefix]'s parts instead: the name as its title, the prefix as its subtitle.
 */
fun categoryLabel(name: String): String {
    val (prefix, rest) = splitPrefix(name)
    return if (prefix == null) name else "$rest$CATEGORY_JOIN$prefix"
}

/** Between a category's name and its provider prefix ([categoryLabel]): DESIGN_ONE_SYSTEM's meta join. */
private const val CATEGORY_JOIN = " · "

private val PREFIX = Regex("""^\s*([A-Za-z]{2,4}\+?)\s*[-|:]\s+(.+)$""")

/** "UK | Sports" -> ("UK", "Sports"); no provider prefix: (null, the name). */
internal fun splitPrefix(name: String): Pair<String?, String> {
    val m = PREFIX.find(name) ?: return null to name
    return m.groupValues[1].trim().uppercase() to m.groupValues[2].trim()
}
