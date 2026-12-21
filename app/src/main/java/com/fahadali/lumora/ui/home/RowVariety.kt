package com.fahadali.lumora.ui.home

import com.fahadali.lumora.data.stremio.Stremio

/**
 * Keeps a page from showing the same titles row after row (2026-12-21). Every addon has a "Popular"
 * and a "New", and this year's popular films ARE its new ones: on the owner's phone Popular, New and
 * "from around the world" all opened with the same three posters, and the Movies tab had two rows
 * called Popular. The page looked full and offered nothing.
 *
 * A row LEADS with what the page hasn't shown yet: titles at the head of another row, titles being
 * watched or in My List, and finished ones go to its end, in the row's own order. Nothing is taken
 * out of a row (See all is untouched), except that a catalog left with fewer than [MIN_FRESH] titles
 * of its own is a copy of what is already there, and takes no space ([Arranged.copy]).
 *
 * Pure: a title is a key (its Stremio id, so an episode counts as its show), a row a list of them.
 */
internal object RowVariety {

    /** How many of a row's first titles count as shown: what is on screen, plus a swipe or two. */
    const val HEAD = 10
    /** Fewer new titles than this and the row says nothing the page hasn't said. */
    const val MIN_FRESH = 4
    /** A catalog is read this deep, so a row still fills with its own titles once the seen ones step back. */
    const val POOL = 60
    /** How many cards a row shows. */
    const val ROW = 24

    class Arranged<T>(val cards: List<T>, val copy: Boolean)

    /**
     * [cards] as the row shows them. [seen]: the titles the page has already put in front of the
     * user; [done]: finished ones. [mayHide]: a row that may turn out a copy (an addon's catalog,
     * never a row the user built or one that explains itself).
     */
    fun <T> arrange(cards: List<T>, seen: Set<String>, mayHide: Boolean, key: (T) -> String, done: (T) -> Boolean): Arranged<T> {
        val unique = cards.distinctBy(key)
        val (fresh, shown) = unique.partition { key(it) !in seen && !done(it) }
        // A short catalog (a festival, a franchise) is small, not a copy: it hides only when the
        // page has all but a few of its titles already.
        val copy = mayHide && fresh.size < minOf(MIN_FRESH, unique.size) && shown.isNotEmpty()
        return Arranged((fresh + shown).take(ROW), copy)
    }

    /** The keys of [cards] that count as shown once the row is on the page. */
    fun <T> head(cards: List<T>, key: (T) -> String): List<String> = cards.take(HEAD).map(key)

    /**
     * A title's key from its url: "stremio:series:tt0903747:5:14" is the show, so one being watched
     * and the same one in Popular are one title. Anything else (IPTV) is its url.
     */
    fun titleKey(url: String): String {
        val (type, id) = Stremio.parseKey(url) ?: return url
        return "$type:${Stremio.showIdOf(id)}"
    }
}
