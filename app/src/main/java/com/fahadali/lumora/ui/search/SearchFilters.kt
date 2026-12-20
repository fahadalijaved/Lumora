package com.fahadali.lumora.ui.search

import com.fahadali.lumora.data.stremio.GenreCatalogs

/**
 * Search's Genre and Year filters over a Stremio search's results (Lumora Cinematic D-09, docs
 * 5.4): pure, unit tested in SearchFiltersTest.
 *
 * Every result has its [Facts]: the genres and the release line its addon answer gave (search
 * answers rarely carry genres, so many have none; a title only on the phone has neither, or a year
 * taken from its name). A filter keeps only the titles it can vouch for: with a genre set, a title
 * whose genres are unknown is left out, and with a decade set, one whose year is unknown is. With no
 * filter, everything shows.
 *
 * Genres match the way [GenreCatalogs] spells them across addons: "Science Fiction" is "Sci-Fi",
 * "Sci-Fi & Fantasy" counts as both, "Kids" is "Family". The options list each genre once, under
 * the name the catalogs use ([canonical]).
 *
 * Decades: "2020s", "2010s", "2000s", "1990s" and [OLDER] (everything before 1990). A series that
 * ran "2019-2023" is a 2010s title (when it started).
 */
internal object SearchFilters {

    /** The decade key of everything released before [FIRST_DECADE]. */
    const val OLDER = "older"

    /** The first decade that has its own option; earlier titles are [OLDER]. */
    const val FIRST_DECADE = 1990

    /** What one result says about itself: its genres (any addon's spelling) and release line. */
    data class Facts(val genres: List<String>, val releaseInfo: String?)

    /** One filter choice: [key] (stable: what [apply] takes), [label] (a genre's name), [count]. */
    data class Option(val key: String, val label: String, val count: Int)

    /** A plausible release year: 4 digits not inside a longer number. */
    private val YEAR = Regex("""(?<!\d)(\d{4})(?!\d)""")

    /**
     * The first year of a release line, when it is a plausible one (1870..2199): "2021" -> 2021,
     * "2019-2023" -> 2019, "1999-" -> 1999, "2021-05-03" -> 2021; null for "", "TBA" or none.
     */
    fun yearOf(releaseInfo: String?): Int? {
        val r = releaseInfo?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val y = YEAR.find(r)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return y.takeIf { it in 1870..2199 }
    }

    /**
     * The decade key of a release line: "2021" -> "2020s", "2019-2023" -> "2010s", "1999-" ->
     * "1990s", "1985" -> [OLDER]; null when the line holds no year.
     */
    fun decadeOf(releaseInfo: String?): String? {
        val y = yearOf(releaseInfo) ?: return null
        return if (y < FIRST_DECADE) OLDER else "${y / 10 * 10}s"
    }

    /** A decade key's first year (2020 for "2020s"); null for [OLDER] or a key that isn't one. */
    fun decadeStart(key: String): Int? =
        if (key == OLDER) null else key.removeSuffix("s").toIntOrNull()?.takeIf { key.endsWith("s") }

    /**
     * The names [genre] is listed under: the catalogs' own spelling of it ("Science Fiction" ->
     * ["Sci-Fi"], "Sci-Fi & Fantasy" -> ["Sci-Fi", "Fantasy"]), or the name itself (trimmed) when it
     * has no other spelling. Empty for a blank name.
     */
    fun canonical(genre: String): List<String> {
        val all = GenreCatalogs.alias(genre)
        if (all.isEmpty()) return emptyList()
        return all.drop(1).ifEmpty { all }
    }

    /**
     * The genres present in [items], each once ([canonical] names, case ignored), with how many of
     * [items] list it, the most common first (then by name). A title counts once per genre, however
     * many of its spellings it lists. [selected] is always among them (count 0 if no item has it),
     * so a chip keeps showing the value it holds.
     */
    fun <T> genreOptions(items: List<T>, selected: String? = null, facts: (T) -> Facts?): List<Option> {
        val counts = LinkedHashMap<String, Int>()
        val labels = HashMap<String, String>()
        for (item in items) {
            val f = facts(item) ?: continue
            val mine = LinkedHashSet<String>()
            for (g in f.genres) for (name in canonical(g)) {
                val key = name.lowercase()
                if (mine.add(key)) labels.putIfAbsent(key, name)
            }
            for (key in mine) counts[key] = (counts[key] ?: 0) + 1
        }
        val out = counts.entries
            .map { (key, n) -> Option(labels[key] ?: key, labels[key] ?: key, n) }
            .sortedWith(compareByDescending<Option> { it.count }.thenBy { it.label.lowercase() })
            .toMutableList()
        val sel = selected?.trim()?.takeIf { it.isNotEmpty() }
        if (sel != null && out.none { matchesGenre(it.key, sel) }) out += Option(sel, sel, 0)
        return out
    }

    /**
     * The decades present in [items] with their counts, newest first, [OLDER] last; titles without
     * a year are in none. [selected] is always among them (count 0 if no item has it).
     */
    fun <T> decadeOptions(items: List<T>, selected: String? = null, facts: (T) -> Facts?): List<Option> {
        val counts = HashMap<String, Int>()
        for (item in items) {
            val d = decadeOf(facts(item)?.releaseInfo) ?: continue
            counts[d] = (counts[d] ?: 0) + 1
        }
        if (selected != null && selected !in counts) counts[selected] = 0
        return counts.entries
            .map { (key, n) -> Option(key, key, n) }
            .sortedByDescending { decadeStart(it.key) ?: Int.MIN_VALUE }
    }

    /**
     * [items] narrowed to [genre] (null: any; matched with [GenreCatalogs.has], so any addon's
     * spelling) and [decade] (null: any). Order is kept. A title whose genres or year are unknown
     * only shows while that filter is off.
     */
    fun <T> apply(items: List<T>, genre: String?, decade: String?, facts: (T) -> Facts?): List<T> {
        val g = genre?.trim()?.takeIf { it.isNotEmpty() }
        if (g == null && decade == null) return items
        return items.filter { item ->
            val f = facts(item) ?: return@filter false
            (g == null || GenreCatalogs.has(f.genres, g)) && (decade == null || decadeOf(f.releaseInfo) == decade)
        }
    }

    /** Whether two genre names are the same genre (any spelling). */
    fun matchesGenre(a: String, b: String): Boolean =
        GenreCatalogs.has(listOf(a), b) || GenreCatalogs.has(listOf(b), a)
}
