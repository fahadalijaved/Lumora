package com.fahadali.lumora.data.moods

import com.fahadali.lumora.data.stremio.GenreCatalogs
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Stremio
import kotlin.math.min

/**
 * What each mood is made of (docs/DESIGN_IDENTITY.md "As built" G.2), exactly the table, and the
 * score that ranks a catalog title for it. Pure (no Android): unit-tested in MoodRecipesTest.
 *
 * Genres are matched through [GenreCatalogs.has], so "Sci-Fi" also covers "Science Fiction" and
 * "Sci-Fi & Fantasy", "Action" / "Adventure" cover "Action & Adventure", "War" covers
 * "War & Politics", "Family" covers "Kids".
 */
object MoodRecipes {

    /** A runtime rule: [min]..[max] minutes (either open) earns [bonus]; [hard] drops a title outside it. */
    data class RuntimeRule(val min: Int?, val max: Int?, val bonus: Double, val hard: Boolean)

    /**
     * One mood's recipe.
     * - [include]: genres and their weights, in the recipe's order (the engine asks for them in it);
     * - [avoid]: genres that exclude a title (with Tense's and Epic's Comedy exceptions, see [score]);
     * - [required]: a genre a title must have (Laugh: Comedy);
     * - [filmsNeed]: how many [include] genres a FILM must match (Epic: two);
     * - [floor]: the lowest IMDb rating;
     * - [filmRuntime] / [episodeRuntime]: runtime fits (minutes; a series' are its episodes');
     * - [fromYear] + [yearBonus]: a release from that year on earns the bonus; [yearHard]: an older
     *   one is dropped (Epic, "from 1960");
     * - [plotWords] + [plotBonus]: words in the synopsis that earn a bonus (Mind-bending).
     */
    data class Recipe(
        val mood: Mood,
        val include: List<Pair<String, Double>>,
        val avoid: List<String>,
        val floor: Double,
        val required: String? = null,
        val filmsNeed: Int = 1,
        val filmRuntime: RuntimeRule? = null,
        val episodeRuntime: RuntimeRule? = null,
        val fromYear: Int? = null,
        val yearBonus: Double = 0.0,
        val yearHard: Boolean = false,
        val plotWords: List<String> = emptyList(),
        val plotBonus: Double = 0.0,
    ) {
        /** The include genres alone, in order. */
        val genres: List<String> get() = include.map { it.first }
    }

    /** The genre part of a score is capped here. */
    const val GENRE_CAP = 2.0

    /** Each rating point over the floor is worth this much... */
    const val RATING_WEIGHT = 0.6

    /** ...up to this bonus. */
    const val RATING_CAP = 1.8

    /** An unknown rating counts as this far under the floor: it can still pass on its genres. */
    const val UNKNOWN_RATING_UNDER = 0.3

    /** In one of the profile's Because-you-watched rows. */
    const val PERSONAL_BONUS = 1.2

    /** Totals under this are left out. */
    const val MIN_SCORE = 1.0

    /** Short & sweet: films up to this long, episodes up to [SHORT_EPISODE_MAX] (minutes). */
    const val SHORT_FILM_MAX = 100
    const val SHORT_EPISODE_MAX = 32

    private val TENSE = Recipe(
        mood = Mood.TENSE,
        include = listOf("Thriller" to 1.0, "Crime" to 0.8, "Mystery" to 0.7, "Horror" to 0.6),
        avoid = listOf("Animation", "Family", "Comedy"),
        floor = 6.6,
        filmRuntime = RuntimeRule(90, 140, 0.4, hard = false),
        fromYear = 1990,
        yearBonus = 0.2,
    )

    private val COSY = Recipe(
        mood = Mood.COSY,
        include = listOf("Comedy" to 0.8, "Romance" to 0.9, "Family" to 1.0, "Animation" to 0.7),
        avoid = listOf("Horror", "Thriller", "War", "Crime"),
        floor = 6.4,
    )

    private val MIND = Recipe(
        mood = Mood.MIND_BENDING,
        include = listOf("Sci-Fi" to 1.0, "Mystery" to 0.9, "Thriller" to 0.5),
        avoid = listOf("Family"),
        floor = 7.0,
        fromYear = 1980,
        yearBonus = 0.2,
        plotWords = listOf("time", "dream", "memory", "reality", "loop", "simulation", "parallel", "identity", "mind"),
        plotBonus = 0.6,
    )

    private val LAUGH = Recipe(
        mood = Mood.LAUGH,
        include = listOf("Comedy" to 1.0, "Animation" to 0.4),
        avoid = listOf("Horror", "War", "Documentary"),
        floor = 6.2,
        required = "Comedy",
    )

    private val EPIC = Recipe(
        mood = Mood.EPIC,
        include = listOf("Adventure" to 1.0, "Fantasy" to 0.9, "War" to 0.9, "History" to 0.8, "Action" to 0.6),
        avoid = listOf("Documentary"),
        floor = 7.0,
        filmsNeed = 2,
        filmRuntime = RuntimeRule(130, null, 0.8, hard = false),
        fromYear = 1960,
        yearHard = true,
    )

    private val SHORT = Recipe(
        mood = Mood.SHORT,
        include = listOf("Comedy" to 0.8, "Animation" to 0.8, "Family" to 0.6, "Documentary" to 0.5),
        avoid = listOf("Horror", "War"),
        floor = 6.5,
        filmRuntime = RuntimeRule(null, SHORT_FILM_MAX, 0.4, hard = true),
        episodeRuntime = RuntimeRule(null, SHORT_EPISODE_MAX, 0.4, hard = true),
    )

    /** Short & sweet's half-hour genres: all it asks for on mobile data (no runtime checks there). */
    val HALF_HOUR_GENRES = listOf("Comedy", "Animation")

    fun of(m: Mood): Recipe = when (m) {
        Mood.TENSE -> TENSE
        Mood.COSY -> COSY
        Mood.MIND_BENDING -> MIND
        Mood.LAUGH -> LAUGH
        Mood.EPIC -> EPIC
        Mood.SHORT -> SHORT
    }

    /**
     * [p]'s score for [r], or null when it is left out. [runtimeMin]: the film's runtime or the
     * series' episode runtime when known (only Short & sweet's engine looks it up); [thisYear]: the
     * current year; [personal]: in one of the profile's Because-you-watched rows.
     *
     * Left out (null):
     * - no poster;
     * - an avoided genre. Tense avoids Comedy unless the title is also Crime (a crime caper stays).
     *   Epic avoids Comedy "alone": a comedy stays only when it matches at least two of Epic's
     *   genres (Guardians of the Galaxy: Action, Adventure; not a comedy that merely says
     *   Adventure);
     * - without the [Recipe.required] genre, or a film matching fewer than [Recipe.filmsNeed] genres;
     * - a known rating under the floor (an unknown one counts as floor - 0.3 in the score, so it
     *   can still pass on its genres);
     * - a genre score of 0;
     * - a hard runtime or year rule broken (Short & sweet over 100 / 32 min, Epic before 1960), or
     *   a release after [thisYear] (not out yet);
     * - a total under 1.0.
     *
     * Otherwise: genre (the matched weights, capped at 2) + 0.6 x (rating - floor) (capped at +1.8)
     * + the plot words' bonus + runtime fit + year fit + 1.2 when [personal].
     */
    fun score(r: Recipe, p: MetaPreview, runtimeMin: Int?, thisYear: Int, personal: Boolean): Double? {
        if (p.poster.isNullOrBlank()) return null
        val genres = p.genres
        fun has(g: String) = GenreCatalogs.has(genres, g)

        val matched = r.include.filter { has(it.first) }
        // Avoided genres, with the two Comedy exceptions.
        for (a in r.avoid) {
            if (!has(a)) continue
            val excused = a.equals("Comedy", ignoreCase = true) && when (r.mood) {
                Mood.TENSE -> has("Crime")
                else -> false
            }
            if (!excused) return null
        }
        if (r.mood == Mood.EPIC && has("Comedy") && matched.size < 2) return null
        r.required?.let { if (!has(it)) return null }
        val film = p.type == Stremio.TYPE_MOVIE
        if (film && matched.size < r.filmsNeed) return null

        val genreScore = min(matched.sumOf { it.second }, GENRE_CAP)
        if (genreScore <= 0.0) return null

        val rating = rating(p.imdbRating)
        if (rating != null && rating < r.floor) return null
        val ratingScore = min(RATING_WEIGHT * ((rating ?: (r.floor - UNKNOWN_RATING_UNDER)) - r.floor), RATING_CAP)

        val year = year(p.releaseInfo)
        if (year != null && year > thisYear) return null
        var yearScore = 0.0
        if (r.fromYear != null && year != null) {
            if (year >= r.fromYear) yearScore = r.yearBonus
            else if (r.yearHard) return null
        }

        var runtimeScore = 0.0
        val rule = if (film) r.filmRuntime else r.episodeRuntime
        if (rule != null && runtimeMin != null && runtimeMin > 0) {
            val fits = (rule.min == null || runtimeMin >= rule.min) && (rule.max == null || runtimeMin <= rule.max)
            if (fits) runtimeScore = rule.bonus else if (rule.hard) return null
        }

        val plotScore = if (r.plotWords.isNotEmpty() && mentions(p.description, r.plotWords)) r.plotBonus else 0.0
        val total = genreScore + ratingScore + plotScore + runtimeScore + yearScore + if (personal) PERSONAL_BONUS else 0.0
        return if (total < MIN_SCORE) null else total
    }

    /** "7.6" -> 7.6; blank, "0", "N/A" or out of 0..10: null. */
    internal fun rating(raw: String?): Double? =
        raw?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0.0 && it <= 10.0 }

    private val YEAR = Regex("""(1[89]\d\d|20\d\d|21\d\d)""")

    /** The first year in a release line ("2015", "2008–2013", "2019-", "2021-05-12"); null: none. */
    internal fun year(releaseInfo: String?): Int? = releaseInfo?.let { YEAR.find(it)?.value?.toIntOrNull() }

    /** One pattern per word list (the recipes' lists are constants). */
    private val wordPatterns = HashMap<List<String>, Regex>()

    /**
     * Whether [text] has one of [words] as a whole word, any case, plain or plural ("dreams",
     * "loops"; "timeless" and "minded" don't count).
     */
    internal fun mentions(text: String?, words: List<String>): Boolean {
        if (text.isNullOrBlank() || words.isEmpty()) return false
        val pattern = synchronized(wordPatterns) {
            wordPatterns.getOrPut(words) {
                Regex("""\b(?:${words.joinToString("|") { Regex.escape(it.lowercase()) }})s?\b""")
            }
        }
        return pattern.containsMatchIn(text.lowercase())
    }
}
