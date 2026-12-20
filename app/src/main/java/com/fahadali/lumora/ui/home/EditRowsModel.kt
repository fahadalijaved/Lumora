package com.fahadali.lumora.ui.home

import com.fahadali.lumora.data.SearchText
import com.fahadali.lumora.data.db.Kind

/**
 * What Edit rows shows and how a change is saved, pure (EditRowsModelTest). The page (Home, Movies,
 * Series) hands over its rows; the saved order ([HomeRowPrefs]) and hidden set (Settings.hiddenRows)
 * are read as they are now.
 *
 *  - "Rows": the fixed rows (Continue watching, My List, Because you watched...) and the blocks
 *    (Categories, TV channels) as one slot each, in the page's order. Shown / hidden and dragged.
 *  - One card per block, in the Rows card's order: its rows (shown / hidden on this page only),
 *    then "Order and pin categories" per kind (the order INSIDE the block, so the orders never fight).
 */
internal object EditRowsModel {

    /** One of the page's rows as the page handed it over. */
    data class Source(val key: String, val title: String, val block: String?)

    /** A slot of the Rows card: a fixed row ([block] false: [id] is its key) or a whole block ([id]: its token). */
    data class Slot(
        val id: String,
        val block: Boolean,
        val title: String,
        val hidden: Boolean,
        /** A block's rows: how many, and how many are shown. */
        val count: Int,
        val shown: Int,
        val isFirst: Boolean,
        val isLast: Boolean,
    )

    /** A row inside a block (a category / catalog), shown or hidden on this page. */
    data class Member(val key: String, val block: String, val title: String, val hidden: Boolean)

    /** A block's card: its rows, then where to order them ([kinds]: one "Order and pin categories" each). */
    data class BlockCard(val token: String, val title: String, val members: List<Member>, val kinds: List<String>)

    data class View(
        /** Every slot id in its order (search or not): what a move rearranges. */
        val slotOrder: List<String>,
        /** The Rows card's slots that match the search. */
        val slots: List<Slot>,
        val blocks: List<BlockCard>,
        /** Rows can be dragged: no search, more than one slot. */
        val draggable: Boolean,
    ) {
        val nothing: Boolean get() = slots.isEmpty() && blocks.all { it.members.isEmpty() && it.kinds.isEmpty() }
    }

    /**
     * The page as it is now. [live]: the Rows card's order while a row is dragged (else the saved
     * one); [blockTitle]: a block's name; [page]: "home", "movie", "series".
     */
    fun build(
        sources: List<Source>,
        savedOrder: List<String>,
        hidden: Set<String>,
        query: String,
        page: String,
        live: List<String>? = null,
        blockTitle: (String, List<Source>) -> String = { token, members -> members.firstOrNull()?.title ?: token.removePrefix("@") },
    ): View {
        val arranged = HomeRowPrefs.apply(sources, savedOrder, { it.key }, { it.block })
        // Slots in the arranged order: a fixed row, or all of a block's rows (they sit together now).
        val groups = LinkedHashMap<String, MutableList<Source>>()
        for (s in arranged) groups.getOrPut(s.block ?: s.key) { ArrayList(1) }.add(s)
        val ids = live?.filter { it in groups }?.let { l -> l + groups.keys.filter { it !in l } } ?: groups.keys.toList()
        val q = query.takeIf { it.isNotBlank() }?.let(SearchText::fold)
        val match = { title: String -> q == null || SearchText.fold(title).contains(q) }
        val slots = ids.mapIndexedNotNull { i, id ->
            val members = groups[id] ?: return@mapIndexedNotNull null
            val block = members.first().block != null
            val title = if (block) blockTitle(id, members) else members.first().title
            if (!match(title)) return@mapIndexedNotNull null
            Slot(
                id = id,
                block = block,
                title = title,
                hidden = if (block) blockHidden(id, members, hidden) else id in hidden,
                count = members.size,
                shown = members.count { it.key !in hidden },
                isFirst = i == 0,
                isLast = i == ids.lastIndex,
            )
        }
        val blocks = ids.filter { groups[it]?.firstOrNull()?.block != null }.map { token ->
            val members = groups.getValue(token)
            BlockCard(
                token = token,
                title = blockTitle(token, members),
                members = members.map { Member(it.key, token, it.title, it.key in hidden || token in hidden) }.filter { match(it.title) },
                kinds = if (q != null) emptyList() else kindsOf(token, members, page),
            )
        }
        return View(ids, slots, blocks, draggable = q == null && ids.size > 1)
    }

    /** A block is off when the user hid it as one, or every row of it one by one. */
    fun blockHidden(token: String, members: List<Source>, hidden: Set<String>) =
        token in hidden || (members.isNotEmpty() && members.all { it.key in hidden })

    /** The hidden set after a slot is hidden / shown: a block hides its token (a catalog that turns up later stays out) and its rows. */
    fun slotHidden(now: Set<String>, slot: Slot, hide: Boolean, sources: List<Source>): Set<String> {
        if (!slot.block) return if (hide) now + slot.id else now - slot.id
        val keys = sources.filter { it.block == slot.id }.map { it.key }.toSet()
        return if (hide) now + slot.id + keys else now - slot.id - keys
    }

    /** Showing one row of a hidden block takes the block's own "hidden" off; the others stay off. */
    fun memberHidden(now: Set<String>, member: Member, hide: Boolean): Set<String> =
        if (hide) now + member.key else now - member.key - member.block

    /** [order] with [id] moved by [delta] places (clamped); null when nothing moves. */
    fun moved(order: List<String>, id: String, delta: Int): List<String>? {
        val list = order.toMutableList()
        val i = list.indexOf(id)
        if (i < 0) return null
        val j = (i + delta).coerceIn(0, list.lastIndex)
        if (i == j) return null
        list.add(j, list.removeAt(i))
        return list
    }

    /** [order] with [from] put where [to] is (a drag step). */
    fun movedOnto(order: List<String>, from: String, to: String): List<String> {
        val i = order.indexOf(from)
        val j = order.indexOf(to)
        if (i < 0 || j < 0 || i == j) return order
        return order.toMutableList().apply { add(j, removeAt(i)) }
    }

    /** [ids] (the Rows card in its new order) merged into the saved order: what isn't listed now keeps its place. */
    fun merged(saved: List<String>, ids: List<String>): List<String> = HomeRowPrefs.mergeOrder(saved, ids)

    /** The page's rows from the extras (the three lists index by index; a key only once). */
    fun readSources(keys: List<String>, titles: List<String>, blocks: List<String>): List<Source> {
        val seen = HashSet<String>()
        return keys.indices.mapNotNull { i ->
            val key = keys.getOrNull(i)?.takeIf { it.isNotEmpty() && seen.add(it) } ?: return@mapNotNull null
            Source(
                key = key,
                title = titles.getOrNull(i)?.takeIf { it.isNotBlank() } ?: key,
                block = blocks.getOrNull(i)?.takeIf { it.isNotEmpty() },
            )
        }
    }

    /**
     * Which Edit categories a block's rows come from: TV channels are live; on the Movies / Series
     * tab, that kind; on Home, the kinds its rows say ("cat:movie:Popular"), Movies when they don't.
     */
    fun kindsOf(token: String, members: List<Source>, page: String): List<String> = when {
        token == HomeRowPrefs.BLOCK_LIVE -> listOf(Kind.LIVE)
        page == Kind.MOVIE || page == Kind.SERIES || page == Kind.LIVE -> listOf(page)
        else -> members.mapNotNull { kindOfKey(it.key) }.distinct().sortedBy { Kind.ALL.indexOf(it) }.ifEmpty { listOf(Kind.MOVIE) }
    }

    /** "cat:movie:Popular" -> "movie" (Stremio rows say their kind; IPTV's "cat:<name>" doesn't). */
    fun kindOfKey(key: String): String? {
        if (!key.startsWith("cat:")) return null
        val kind = key.removePrefix("cat:").substringBefore(':', "")
        return kind.takeIf { it in Kind.ALL }
    }
}
