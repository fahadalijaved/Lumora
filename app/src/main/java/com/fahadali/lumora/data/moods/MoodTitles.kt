package com.fahadali.lumora.data.moods

import android.content.Context
import android.text.TextPaint
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.GenreCatalogs

/**
 * "Because you watched", titled by mood (docs/DESIGN_IDENTITY.md "As built" G.7): "More tense
 * thrillers like Sicario". The first rule of the table that matches the seed's genres gives the
 * phrase (films and series have their own wording); none matches: the caller keeps "Because you
 * watched <title>". On the cover screen the header is one line: only the seed's title is
 * ellipsized, never the phrase.
 *
 * [phraseKey] and [fit] are pure (MoodTitlesTest); [because] reads the strings.
 */
object MoodTitles {

    /** The table, in its order: the genres a rule needs (all of them), and its key. */
    private val RULES: List<Pair<List<String>, String>> = listOf(
        listOf("Thriller") to "thriller",
        listOf("Horror") to "horror",
        listOf("Sci-Fi", "Mystery") to "scifi_mystery",
        listOf("Crime") to "crime",
        listOf("Sci-Fi") to "scifi",
        listOf("Comedy", "Romance") to "romcom",
        listOf("Comedy") to "comedy",
        listOf("Romance") to "romance",
        listOf("Fantasy") to "fantasy",
        listOf("War") to "war",
        listOf("Adventure") to "adventure",
        listOf("Animation") to "animation",
        listOf("Family") to "family",
        listOf("Documentary") to "documentary",
        listOf("Mystery") to "mystery",
        listOf("Drama") to "drama",
        listOf("Action") to "action",
    )

    /** Every key [phraseKey] can give, in the table's order. */
    val KEYS: List<String> = RULES.map { it.second }

    /**
     * The phrase key of a seed with [genres] (alias spellings count: "Science Fiction" is Sci-Fi,
     * "Action & Adventure" is both): the first rule whose genres it all has. [series] doesn't change
     * the key (only the wording). Null: no rule matches.
     */
    @Suppress("UNUSED_PARAMETER")
    fun phraseKey(genres: List<String>, series: Boolean): String? {
        if (genres.isEmpty()) return null
        return RULES.firstOrNull { (needs, _) -> needs.all { GenreCatalogs.has(genres, it) } }?.second
    }

    /**
     * "More <phrase> like <title>" for a seed [title] with [genres] ([series]: the series wording).
     * When no rule matches it is today's "Because you watched <title>" (K's signature is a String;
     * [becauseOrNull] tells the two apart). When [maxWidthPx] and [paint] are given, the title alone
     * is ellipsized so the whole line fits in [maxWidthPx].
     */
    fun because(ctx: Context, title: String, genres: List<String>, series: Boolean, maxWidthPx: Int?, paint: TextPaint?): String =
        becauseOrNull(ctx, title, genres, series, maxWidthPx, paint)
            ?: line(ctx.getString(R.string.r1_home_because, MARK), title, maxWidthPx, paint)

    /** [because], or null when no rule matches (the caller keeps its own "Because you watched"). */
    fun becauseOrNull(ctx: Context, title: String, genres: List<String>, series: Boolean, maxWidthPx: Int?, paint: TextPaint?): String? {
        val key = phraseKey(genres, series) ?: return null
        val phrase = ctx.getString(phraseRes(key, series))
        return line(ctx.getString(R.string.lumora_because_template, phrase, MARK), title, maxWidthPx, paint)
    }

    /** The phrase alone ("tense thrillers") for a seed with [genres], or null when no rule matches. */
    fun phrase(ctx: Context, genres: List<String>, series: Boolean): String? =
        phraseKey(genres, series)?.let { ctx.getString(phraseRes(it, series)) }

    /** [template] (with [MARK] where the title goes) with [title] in it, fitted when a width and paint are given. */
    private fun line(template: String, title: String, maxWidthPx: Int?, paint: TextPaint?): String {
        val at = template.indexOf(MARK)
        if (at < 0) return template
        val before = template.substring(0, at)
        val after = template.substring(at + MARK.length)
        if (maxWidthPx == null || paint == null) return before + title + after
        return fit(before, title, after, maxWidthPx.toFloat()) { paint.measureText(it) }
    }

    /** Where the title goes in the template while it is measured. */
    private const val MARK = "\u0000"

    private const val ELLIPSIS = "…"

    /**
     * [before] + [title] + [after], with [title] cut (at a character boundary, trailing spaces
     * dropped, then "…") until the line measures at most [maxWidth] by [measure]. The phrase is
     * never cut: when even "…" doesn't fit, the title is just "…". Pure: [measure] is the paint's
     * measureText (a fake in the test).
     */
    internal fun fit(before: String, title: String, after: String, maxWidth: Float, measure: (String) -> Float): String {
        val whole = before + title + after
        if (measure(whole) <= maxWidth) return whole
        // The longest prefix of the title that fits with the ellipsis: a binary search on its length.
        var lo = 0
        var hi = title.length
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (measure(before + cut(title, mid) + after) <= maxWidth) lo = mid else hi = mid - 1
        }
        return before + cut(title, lo) + after
    }

    /** The first [n] characters of [title] (never half a surrogate pair), trimmed, then "…". */
    private fun cut(title: String, n: Int): String {
        var end = n.coerceIn(0, title.length)
        if (end in 1 until title.length && Character.isHighSurrogate(title[end - 1])) end--
        return title.substring(0, end).trimEnd() + ELLIPSIS
    }

    /** The phrase string of [key] for films or [series]. */
    fun phraseRes(key: String, series: Boolean): Int = when (key) {
        "thriller" -> if (series) R.string.lumora_phrase_thriller_series else R.string.lumora_phrase_thriller_movie
        "horror" -> if (series) R.string.lumora_phrase_horror_series else R.string.lumora_phrase_horror_movie
        "scifi_mystery" -> if (series) R.string.lumora_phrase_scifi_mystery_series else R.string.lumora_phrase_scifi_mystery_movie
        "crime" -> if (series) R.string.lumora_phrase_crime_series else R.string.lumora_phrase_crime_movie
        "scifi" -> if (series) R.string.lumora_phrase_scifi_series else R.string.lumora_phrase_scifi_movie
        "romcom" -> if (series) R.string.lumora_phrase_romcom_series else R.string.lumora_phrase_romcom_movie
        "comedy" -> if (series) R.string.lumora_phrase_comedy_series else R.string.lumora_phrase_comedy_movie
        "romance" -> if (series) R.string.lumora_phrase_romance_series else R.string.lumora_phrase_romance_movie
        "fantasy" -> if (series) R.string.lumora_phrase_fantasy_series else R.string.lumora_phrase_fantasy_movie
        "war" -> if (series) R.string.lumora_phrase_war_series else R.string.lumora_phrase_war_movie
        "adventure" -> if (series) R.string.lumora_phrase_adventure_series else R.string.lumora_phrase_adventure_movie
        "animation" -> if (series) R.string.lumora_phrase_animation_series else R.string.lumora_phrase_animation_movie
        "family" -> if (series) R.string.lumora_phrase_family_series else R.string.lumora_phrase_family_movie
        "documentary" -> if (series) R.string.lumora_phrase_documentary_series else R.string.lumora_phrase_documentary_movie
        "mystery" -> if (series) R.string.lumora_phrase_mystery_series else R.string.lumora_phrase_mystery_movie
        "drama" -> if (series) R.string.lumora_phrase_drama_series else R.string.lumora_phrase_drama_movie
        else -> if (series) R.string.lumora_phrase_action_series else R.string.lumora_phrase_action_movie
    }
}
