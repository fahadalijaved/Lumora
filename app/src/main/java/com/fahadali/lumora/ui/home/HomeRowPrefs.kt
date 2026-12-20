package com.fahadali.lumora.ui.home

import android.content.SharedPreferences
import androidx.core.content.edit
import com.fahadali.lumora.data.Settings
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * How the user arranged a hero page's rows (Home, Movies, Series: P11), and Home's poster look
 * (P67). Kept per profile / playlist and page, next to [Settings.hiddenRows] (which stays as it is:
 * the hidden set and the order are two separate keys, so the TV app's reading of the hidden set is
 * untouched).
 *
 * The order holds two kinds of names:
 *  - a fixed row's key ("resume", "fav", "myList", "because:movie", "new", "top"...);
 *  - a block token: [BLOCK_CATEGORIES] stands for every category / catalog row of the page, and
 *    [BLOCK_LIVE] for Stremio Home's TV catalogs. A block moves as one. Inside it the rows keep the
 *    order they already have (Edit categories' pins, then the addon / provider order), so this
 *    order and that one never fight.
 *
 * The page string is the one Home already uses for the hidden rows ("home", "movie", "series").
 */
object HomeRowPrefs {

    /** Settings › Appearance › Titles under posters (P67). On = today's look (titles and ratings). */
    const val KEY_POSTER_TITLES = "home_poster_titles"

    /** Every category / catalog row of the page, as one entry. */
    const val BLOCK_CATEGORIES = "@cats"

    /** Stremio Home's TV channel catalogs, as one entry. */
    const val BLOCK_LIVE = "@live"

    /** Between names (CategoryPrefs' separator: a character no key or category name has). */
    private const val SEP = "\u001F"

    private fun orderKey(playlistId: Long, page: String) = "row_order_${playlistId}_$page"

    /** Titles and ratings under Home's posters. TODAY's look stays the default until the owner decides. */
    fun posterTitles(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_POSTER_TITLES, false)

    /** The saved order (fixed-row keys and block tokens); empty = the page's own order. */
    fun order(prefs: SharedPreferences, playlistId: Long, page: String): List<String> =
        prefs.getString(orderKey(playlistId, page), null)
            ?.split(SEP)?.filter { it.isNotEmpty() }?.distinct().orEmpty()

    /**
     * Saves [keys] as the page's order. Keep names that aren't on the page right now (an empty
     * Continue watching keeps its place for tomorrow): merge with [mergeOrder] first.
     */
    fun setOrder(prefs: SharedPreferences, playlistId: Long, page: String, keys: List<String>) {
        val clean = keys.filter { it.isNotEmpty() && SEP !in it }.distinct()
        prefs.edit {
            if (clean.isEmpty()) remove(orderKey(playlistId, page))
            else putString(orderKey(playlistId, page), clean.joinToString(SEP))
        }
    }

    /** Back to the page's own order with every row shown (Edit rows › Reset). */
    fun reset(settings: Settings, playlistId: Long, page: String) {
        clearOrder(settings.prefs, playlistId, page)
        settings.setHiddenRows(playlistId, page, emptySet())
    }

    /** The order half of [reset] (the hidden set needs a [Settings]). */
    internal fun clearOrder(prefs: SharedPreferences, playlistId: Long, page: String) =
        prefs.edit { remove(orderKey(playlistId, page)) }

    /** The saved order now and after every change (also after [reset]). */
    fun orderFlow(prefs: SharedPreferences, playlistId: Long, page: String): Flow<List<String>> = callbackFlow {
        val key = orderKey(playlistId, page)
        trySend(order(prefs, playlistId, page))
        // A null key: the whole file was cleared (API 30+ says so).
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
            if (k == key || k == null) trySend(order(prefs, playlistId, page))
        }
        prefs.registerOnSharedPreferenceChangeListener(l)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }.distinctUntilChanged()

    /**
     * [rows] (in the page's own order) as the user arranged them. Pure, so it is unit-tested.
     *  - Rows named in [order] come in that order. A block's rows ([blockOf] returns its token)
     *    move as one, at the place of the block's token; inside, they keep their own order.
     *  - A row the order doesn't name (a new catalog row is inside its block anyway; a new fixed
     *    row; Continue watching that was empty when the order was saved) keeps its default place:
     *    right after the row it followed by default, or first when it was first.
     *  - Names in the order that aren't on the page are ignored here (and kept in the order).
     *  - No order (or none of its names on the page): [rows] exactly as they are.
     *
     * A block's rows should sit together in [rows]; a row that should move on its own (a Top 10
     * row moved up out of the catalogs) returns null from [blockOf] and is then a fixed row with its
     * own key. Run it BEFORE the hidden filter, so a hidden row still holds its place.
     */
    fun <T> apply(rows: List<T>, order: List<String>, keyOf: (T) -> String, blockOf: (T) -> String?): List<T> {
        if (rows.size < 2 || order.isEmpty()) return rows
        // Slots in the page's own order: a fixed row, or a whole block at its first row's place.
        val slots = LinkedHashMap<String, MutableList<T>>()
        for (r in rows) slots.getOrPut(blockOf(r) ?: keyOf(r)) { ArrayList(1) }.add(r)
        val defaults = slots.keys.toList()
        val arranged = arrange(defaults, order)
        if (arranged === defaults) return rows
        return arranged.flatMap { slots.getValue(it) }
    }

    /**
     * Shown, but not hidden: a row is out when its key is in [hidden] or its block's token is (a
     * whole block hidden in Edit rows, so a catalog that turns up later stays out too).
     */
    fun <T> visible(rows: List<T>, hidden: Set<String>, keyOf: (T) -> String, blockOf: (T) -> String?): List<T> {
        if (hidden.isEmpty()) return rows
        return rows.filter { r -> keyOf(r) !in hidden && blockOf(r)?.let { it !in hidden } != false }
    }

    /**
     * The order to save after the user arranged [shown] (what Edit rows lists now): [shown] in its
     * new order, and every name of [saved] that isn't listed now (an empty Continue watching, a
     * row of a catalog that is down today) kept right after the name it followed.
     */
    fun mergeOrder(saved: List<String>, shown: List<String>): List<String> {
        if (saved.isEmpty()) return shown.distinct()
        val base = LinkedHashSet<String>(saved).apply { addAll(shown) }.toList()
        return arrange(base, shown)
    }

    /**
     * [defaults] with the names in [order] in that order, the others after the name before them
     * in [defaults] (or first when they were first). Returns [defaults] itself (same instance) when
     * nothing in [order] is in it.
     */
    internal fun arrange(defaults: List<String>, order: List<String>): List<String> {
        if (defaults.size < 2 || order.isEmpty()) return defaults
        val present = defaults.toHashSet()
        val named = LinkedHashSet<String>()
        for (k in order) if (k in present) named += k
        if (named.isEmpty()) return defaults
        val out = ArrayList<String>(defaults.size)
        out.addAll(named)
        for (i in defaults.indices) {
            val id = defaults[i]
            if (id in named) continue
            // Processed in the page's order, so the one before it is already placed.
            if (i == 0) out.add(0, id) else out.add(out.indexOf(defaults[i - 1]) + 1, id)
        }
        return out
    }
}
