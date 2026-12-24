package com.fahadali.lumora.data.taste

import com.fahadali.lumora.data.moods.MoodRank
import com.fahadali.lumora.data.stremio.GenreCatalogs
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.People
import com.fahadali.lumora.data.stremio.Stremio
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * What a profile likes, worked out on the phone from what it does with titles (2026-12-22, the
 * owner: "whatever I watched similar to that, I should be suggested... I'm very lazy"). Nothing
 * leaves the phone: these are the watch history, the resume points, My List and the "Not for me"s.
 *
 * Pure (TasteTest): [Taste.of] weighs [Signal]s into a taste, [Taste.score] a candidate against it,
 * [ForYouRank.order] makes a row of the best that isn't ten of the same thing.
 */

/** One title and how the user took to it: [weight] above 0 liked, below 0 didn't. */
data class Signal(
    val key: String,
    val name: String,
    val series: Boolean,
    val weight: Double,
    val genres: List<String> = emptyList(),
    val people: List<String> = emptyList(),
)

/** How much each thing a user does with a title says about it. */
object SignalRules {
    private const val DAY = 24 * 60 * 60_000L

    /** Finished [at]: the strongest sign there is, fading over months but never to nothing. */
    fun finished(at: Long, now: Long): Double = fade(at, now)

    /** Ticked with no date (by hand, or brought in from Stremio / Trakt): seen, maybe years ago. */
    const val TICKED = 0.4

    /** Saved for later: a wish, not a verdict. */
    const val SAVED = 0.35

    /** "Loved it", said as it ended: more than finishing it, and it doesn't fade. */
    const val LOVED = 1.5

    /** "Fine": watched to the end, and no more of it needed. */
    const val FINE = 0.3

    /** "Not for me". */
    const val DISMISSED = -0.9

    /**
     * Started and not finished. Kept up with ([durationMs] 0: the next episode is lined up) or well
     * into it: liked. A little way in and left for weeks: given up on. In between it says nothing
     * yet (0): a film begun last night isn't a verdict.
     */
    fun watching(positionMs: Long, durationMs: Long, at: Long, now: Long, series: Boolean, firstEpisode: Boolean): Double {
        val days = (now - at).coerceAtLeast(0) / DAY
        if (durationMs <= 0L) return 0.7 * fade(at, now)
        val share = positionMs.toDouble() / durationMs
        return when {
            // Past the first episode of a show, whatever this one's position: they came back.
            series && !firstEpisode -> 0.7 * fade(at, now)
            share >= 0.5 -> 0.7 * fade(at, now)
            share < 0.35 && days > GAVE_UP_DAYS -> GAVE_UP
            days <= GAVE_UP_DAYS -> 0.25
            else -> 0.0
        }
    }

    private const val GAVE_UP_DAYS = 14
    private const val GAVE_UP = -0.5

    /** 1 today, half in four months, never under 0.3: an old favourite is still a favourite. */
    private fun fade(at: Long, now: Long): Double {
        val days = (now - at).coerceAtLeast(0).toDouble() / DAY
        return 0.5.pow(days / HALF_LIFE_DAYS).coerceAtLeast(0.3)
    }

    private const val HALF_LIFE_DAYS = 120.0
}

/** Why a title was picked, for the line under it. */
sealed interface Reason {
    /** "Because you watched Dark". */
    data class Seed(val name: String) : Reason
    /** "More with Denis Villeneuve", someone behind or in several things they liked. */
    data class Person(val name: String) : Reason
    /** "You watch a lot of crime". */
    data class Genre(val genre: String) : Reason
}

class Taste private constructor(
    /** How much more (above 0) or less than most people they watch each genre; canonical names. */
    val genres: Map<String, Double>,
    /** People (People.norm'd) in what they liked, by how much. */
    val people: Map<String, Double>,
    /** The share of what they liked that is series, 0..1. */
    val seriesShare: Double,
    /** How many titles they liked: under [ENOUGH] there is no taste to speak of yet. */
    val liked: Int,
) {
    val known: Boolean get() = liked >= ENOUGH

    /** The genres they lean towards most, best first. */
    fun topGenres(n: Int): List<String> = genres.entries.filter { it.value > 0.1 }.sortedByDescending { it.value }.take(n).map { it.key }

    /** How well a title fits: [votes] is what the titles they liked say for it ([Candidate.votes]). */
    fun score(c: Candidate): Double {
        val lifts = canon(c.genres).mapNotNull { genres[it] }
        // The mean, so a title listed under five genres doesn't win on breadth.
        val g = if (lifts.isEmpty()) 0.0 else lifts.average()
        val p = c.people.sumOf { (people[People.norm(it)] ?: 0.0).coerceIn(-0.4, 0.6) }.coerceIn(-0.8, 1.2)
        val r = c.rating?.let { ((it - 6.8) / 1.5).coerceIn(-1.0, 1.0) } ?: -0.15
        return g + 0.8 * p + 0.5 * r + 0.9 * c.votes.coerceAtMost(1.5)
    }

    /** The one thing to say about [c]: a title it is like, else someone in it, else its genre. */
    fun reason(c: Candidate): Reason? {
        c.seed?.let { return Reason.Seed(it) }
        c.people.maxByOrNull { people[People.norm(it)] ?: 0.0 }
            ?.takeIf { (people[People.norm(it)] ?: 0.0) >= PERSON_SAID }
            ?.let { return Reason.Person(it) }
        return canon(c.genres).filter { (genres[it] ?: 0.0) > 0.1 }.maxByOrNull { genres.getValue(it) }?.let { Reason.Genre(it) }
    }

    companion object {
        /** Titles liked before a taste is worth acting on. */
        const val ENOUGH = 3
        private const val PERSON_SAID = 1.2

        /**
         * How much of what people watch has each genre, roughly (Cinemeta's popular lists): "Drama"
         * is on half of everything, so watching drama says little; a third of westerns says a lot.
         */
        private val USUAL = mapOf(
            "Drama" to 0.52, "Comedy" to 0.33, "Action" to 0.32, "Thriller" to 0.28, "Adventure" to 0.26,
            "Crime" to 0.22, "Fantasy" to 0.16, "Sci-Fi" to 0.16, "Mystery" to 0.15, "Romance" to 0.14,
            "Horror" to 0.12, "Animation" to 0.14, "Family" to 0.10, "Biography" to 0.05, "History" to 0.05,
            "War" to 0.03, "Documentary" to 0.05, "Sport" to 0.02, "Western" to 0.02,
        )
        private const val USUAL_OTHER = 0.03
        private const val SOFTEN = 0.06

        fun of(signals: List<Signal>): Taste {
            val said = signals.filter { it.weight != 0.0 }
            val liked = said.filter { it.weight > 0 }
            val total = said.filter { it.genres.isNotEmpty() }.sumOf { kotlin.math.abs(it.weight) }
            val sums = HashMap<String, Double>()
            for (s in said) for (g in canon(s.genres)) sums.merge(g, s.weight, Double::plus)
            // Few titles, a small lean: three thrillers in a row isn't yet "only thrillers".
            val sure = liked.size / (liked.size + 5.0)
            val genres = if (total <= 0) emptyMap() else sums.mapValues { (g, w) ->
                val usual = USUAL[g] ?: USUAL_OTHER
                val share = (w / total).coerceAtLeast(0.0)
                (ln((share + SOFTEN) / (usual + SOFTEN)) * sure).coerceIn(-1.2, 1.5)
            }
            val people = HashMap<String, Double>()
            for (s in said) for (p in s.people.distinct()) people.merge(People.norm(p), s.weight, Double::plus)
            val love = liked.sumOf { it.weight }
            return Taste(
                genres = genres,
                // One film with someone in it isn't a favourite actor.
                people = people.filterValues { it > 0.9 || it < -0.8 }.mapValues { (_, w) -> if (w > 0) sqrt(w) else w },
                seriesShare = if (love <= 0) 0.5 else liked.filter { it.series }.sumOf { it.weight } / love,
                liked = liked.size,
            )
        }

        /** Genres by one name each ("Science Fiction" is Sci-Fi, "Action & Adventure" is both). */
        fun canon(genres: List<String>): Set<String> = genres.flatMapTo(LinkedHashSet()) { g ->
            val names = GenreCatalogs.alias(g)
            KNOWN.filter { k -> names.any { it.equals(k, ignoreCase = true) } }.ifEmpty { listOf(g.trim()) }
        }

        private val KNOWN = MoodRank.cinemetaGenres(Stremio.TYPE_SERIES)
    }
}

/**
 * A title that could be suggested. [votes]: how strongly the titles they liked point to it (each one
 * whose similar titles include it, by how much they liked it and how near the top it stands);
 * [seed]: the loudest of those, by name.
 */
class Candidate(
    val preview: MetaPreview,
    val votes: Double = 0.0,
    val seed: String? = null,
    people: List<String>? = null,
) {
    val genres: List<String> get() = preview.genres
    val people: List<String> = people ?: (preview.cast + preview.director).distinct()
    val rating: Double? get() = preview.imdbRating?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 }
    val series: Boolean get() = preview.type == Stremio.TYPE_SERIES
    val key: String get() = MoodRank.titleKey(preview)
}

/** A suggestion and why. */
data class Pick(val preview: MetaPreview, val reason: Reason?)

object ForYouRank {

    /** Every list of [bySeed] (a liked title's similar ones, best first) and [popular] merged into one of each title. */
    fun candidates(bySeed: List<Pair<Signal, List<MetaPreview>>>, popular: List<List<MetaPreview>>): List<Candidate> {
        class Sum(val p: MetaPreview) {
            var votes = 0.0
            var best = 0.0
            var seed: String? = null
        }
        val all = LinkedHashMap<String, Sum>()
        for ((s, list) in bySeed) list.forEachIndexed { i, p ->
            val sum = all.getOrPut(MoodRank.titleKey(p)) { Sum(p) }
            val vote = s.weight * (1.0 - i.coerceAtMost(30) / 40.0)
            sum.votes += vote
            if (vote > sum.best) { sum.best = vote; sum.seed = s.name }
        }
        for (list in popular) for (p in list) all.getOrPut(MoodRank.titleKey(p)) { Sum(p) }
        return all.values.map { Candidate(it.p, it.votes, it.seed) }
    }

    /**
     * The best [limit] of [candidates], one at a time: what was just shown weighs against more of the
     * same (its first genre, the title it came from, films after films for someone who watches both),
     * and [day] moves close calls around, so tomorrow's row isn't today's.
     */
    fun order(taste: Taste, candidates: List<Candidate>, day: Long, limit: Int): List<Pick> {
        val left = candidates.map { it to taste.score(it) + jitter(it.key, day) }.toMutableList()
        val out = ArrayList<Candidate>()
        while (left.isNotEmpty() && out.size < limit) {
            val last = out.takeLast(5)
            val best = left.maxByOrNull { (c, s) -> s - sameness(c, last, taste.seriesShare) }!!
            left.remove(best)
            out += best.first
        }
        return out.map { Pick(it.preview, taste.reason(it)) }
    }

    private fun sameness(c: Candidate, last: List<Candidate>, seriesShare: Double): Double {
        var cost = 0.0
        val g = c.genres.firstOrNull()
        for (l in last) {
            if (g != null && l.genres.firstOrNull() == g) cost += 0.12
            if (c.seed != null && l.seed == c.seed) cost += 0.22
        }
        val run = last.takeLast(3)
        val other = if (c.series) 1 - seriesShare else seriesShare
        if (run.size == 3 && run.all { it.series == c.series } && other > 0.15) cost += 0.6
        return cost
    }

    /** -0.12..0.12, the same all day for a title. */
    private fun jitter(key: String, day: Long): Double {
        val h = (key.hashCode() * 31L + day * 7919L).let { it xor (it ushr 17) }
        return ((h % 1000 + 1000) % 1000) / 1000.0 * 0.24 - 0.12
    }
}
