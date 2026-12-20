package com.fahadali.lumora.data.stremio

import kotlin.math.ln

/**
 * What a title is about, as words: the plot-text side of "More like this" when no addon has a
 * similar list of its own ([RelatedEngine]'s content fallback). Pure Kotlin, no Android.
 *
 * - [tokens]: a plot's telling words (lower case, no function words or plot boilerplate, stemmed).
 * - [Bm25]: how well one plot matches another's words, the classic search ranking (term frequency
 *   with saturation, rare words weigh more).
 * - [franchiseStem] / [sameFranchise]: "John Wick: Chapter 2" is the same series of films as
 *   "John Wick" and "John Wick: Chapter 3 - Parabellum".
 */
object ContentRank {

    /**
     * The telling words of [text]: lower case; split on anything that isn't a letter or a digit;
     * words under 3 letters, pure numbers and stop words left out; each one [stem]med.
     */
    fun tokens(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        val out = ArrayList<String>()
        val word = StringBuilder()
        fun flush() {
            if (word.isEmpty()) return
            val w = word.toString()
            word.setLength(0)
            if (w.length < 3 || w.all { it.isDigit() } || w in STOP) return
            val s = stem(w)
            if (s in BOILERPLATE_STEMS) return
            out += s
        }
        for (ch in text) {
            if (ch.isLetterOrDigit()) word.append(ch.lowercaseChar()) else flush()
        }
        flush()
        return out
    }

    /**
     * A small suffix stripper (not full Porter): ies -> y, ieves -> ief (thieves -> thief; not every
     * "ves", or "loves" would part from "love"), sses -> ss, ing and ed when 3+ letters with a vowel
     * stay (doubled letters undoubled: robbing -> rob), ment / ness / ly when 4+ stay, ers -> er, a
     * final s (not ss / us / is), ie -> y, a final e (love, loves, loved, loving: all "lov").
     * Applied until nothing changes, so it is idempotent: stem(stem(w)) == stem(w). Words are
     * expected in lower case.
     */
    fun stem(word: String): String {
        var w = word
        var next = step(w)
        // Every rule makes the word shorter, so this ends.
        while (next != w) {
            w = next
            next = step(w)
        }
        return w
    }

    /**
     * The name a series of films shares: plain lower case, a leading "the " dropped, cut at ':' or
     * " - " ("John Wick: Chapter 2" -> "john wick"), trailing sequel markers dropped (digits, roman
     * numerals ii..x, "part N", "chapter N": "Saw III" -> "saw", "It Chapter Two" -> "it"), spaces
     * collapsed. Empty for a blank name.
     */
    fun franchiseStem(name: String): String = stem(name, dropThe = true).first

    /** [franchiseStem] ([dropThe] false: a leading "the " kept), and whether a subtitle was cut off. */
    private fun stem(name: String, dropThe: Boolean): Pair<String, Boolean> {
        var s = name.trim().lowercase()
        if (dropThe && s.startsWith("the ")) s = s.removePrefix("the ")
        val cut = listOf(s.indexOf(':'), s.indexOf(" - "), s.indexOf(" – "), s.indexOf(" — ")).filter { it > 0 }.minOrNull()
        cut?.let { s = s.substring(0, it) }
        val words = s.replace("'", "").replace("’", "")
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .split(' ')
            .filter { it.isNotEmpty() }
            .toMutableList()
        while (words.size > 1) {
            val last = words.last()
            val before = words[words.size - 2]
            when {
                last.all { it.isDigit() } || last in ROMAN -> {
                    words.removeAt(words.lastIndex)
                    if (words.size > 1 && words.last() in SEQUEL_WORDS) words.removeAt(words.lastIndex)
                }
                last in NUMBER_WORDS && before in SEQUEL_WORDS -> {
                    words.removeAt(words.lastIndex)
                    if (words.size > 1) words.removeAt(words.lastIndex)
                }
                else -> break
            }
        }
        return words.joinToString(" ") to (cut != null)
    }

    /**
     * Two names of the same series of films: equal [franchiseStem]s, or the shorter one (4+
     * letters) is the longer's first whole words ("Rocky" ~ "Rocky Balboa"; "Up" is not "Upgrade",
     * and "Saw" is only ever "Saw" itself or its numbered sequels). Once a subtitle was cut off,
     * what is left can be a common word ("Mission: Impossible" -> "mission", which is not "The
     * Mission" or "Mission to Mars"; "Alien: Romulus" is not "Alien Nation"): then a leading "the"
     * counts, and a cut-down name is never another's first words, only equal to it.
     */
    fun sameFranchise(a: String, b: String): Boolean {
        val (sa, cutA) = stem(a, dropThe = true)
        val (sb, cutB) = stem(b, dropThe = true)
        if (sa.isEmpty() || sb.isEmpty()) return false
        if (!cutA && !cutB) {
            if (sa == sb) return true
            val (short, long) = if (sa.length <= sb.length) sa to sb else sb to sa
            return short.count { it.isLetterOrDigit() } >= MIN_PREFIX && long.startsWith("$short ")
        }
        val ka = stem(a, dropThe = false).first
        val kb = stem(b, dropThe = false).first
        if (ka == kb) return true
        val (short, long, shortCut) = if (ka.length <= kb.length) Triple(ka, kb, cutA) else Triple(kb, ka, cutB)
        return !shortCut && short.removePrefix("the ").count { it.isLetterOrDigit() } >= MIN_PREFIX &&
            long.startsWith("$short ")
    }

    /**
     * Okapi BM25 over [docs] (each a list of [tokens]). IDF is ln(1 + (N - df + 0.5) / (df + 0.5))
     * over every document given: the caller passes the pool plus the seed, so a word the seed
     * shares with half the pool weighs little.
     */
    class Bm25(docs: List<List<String>>, private val k1: Double = 1.2, private val b: Double = 0.75) {
        private val frequencies: List<Map<String, Int>> = docs.map { d -> d.groupingBy { it }.eachCount() }
        private val lengths: IntArray = IntArray(docs.size) { docs[it].size }
        private val average: Double = if (docs.isEmpty()) 0.0 else lengths.sum().toDouble() / docs.size
        private val idf: Map<String, Double>

        init {
            val df = HashMap<String, Int>()
            for (f in frequencies) for (t in f.keys) df[t] = (df[t] ?: 0) + 1
            val n = docs.size.toDouble()
            idf = df.mapValues { (_, d) -> ln(1.0 + (n - d + 0.5) / (d + 0.5)) }
        }

        /** How well document [doc] matches [query]'s words (each counted once); 0 for no shared word. */
        fun score(query: List<String>, doc: Int): Double {
            if (doc !in frequencies.indices || average <= 0.0) return 0.0
            val f = frequencies[doc]
            if (f.isEmpty()) return 0.0
            val norm = k1 * (1.0 - b + b * lengths[doc] / average)
            var sum = 0.0
            for (q in query.toSet()) {
                val tf = f[q] ?: continue
                sum += (idf[q] ?: 0.0) * tf * (k1 + 1.0) / (tf + norm)
            }
            return sum
        }
    }

    // ── The stemmer's rules ──

    private const val MIN_PREFIX = 4

    private fun step(w: String): String {
        val n = w.length
        return when {
            w.endsWith("ies") && n - 3 >= 3 -> w.dropLast(3) + "y"
            w.endsWith("ieves") && n - 5 >= 2 -> w.dropLast(5) + "ief"
            w.endsWith("sses") -> w.dropLast(2)
            w.endsWith("ing") && stays(w, 3) -> undouble(w.dropLast(3))
            w.endsWith("ed") && !w.endsWith("eed") && stays(w, 2) -> undouble(w.dropLast(2))
            w.endsWith("ment") && n - 4 >= 4 -> w.dropLast(4)
            w.endsWith("ness") && n - 4 >= 4 -> w.dropLast(4)
            w.endsWith("ly") && n - 2 >= 4 -> w.dropLast(2)
            w.endsWith("ers") && n - 3 >= 2 -> w.dropLast(1)
            w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is") && n - 1 >= 3 -> w.dropLast(1)
            w.endsWith("ie") && n - 2 >= 3 -> w.dropLast(2) + "y"
            w.endsWith("e") && !w.endsWith("ee") && n - 1 >= 3 -> w.dropLast(1)
            else -> w
        }
    }

    /** Cutting [suffix] letters leaves 3+ letters with a vowel in them ("string" keeps its "ing"). */
    private fun stays(w: String, suffix: Int): Boolean {
        val rest = w.length - suffix
        return rest >= 3 && (0 until rest).any { w[it] in VOWELS }
    }

    /** "robb" -> "rob", "plann" -> "plan"; l, s and z stay doubled ("kill", "pass", "buzz"). */
    private fun undouble(w: String): String {
        val n = w.length
        if (n < 4) return w
        val c = w[n - 1]
        return if (c == w[n - 2] && c !in VOWELS && c !in "lsz") w.dropLast(1) else w
    }

    private const val VOWELS = "aeiouy"

    private val ROMAN = setOf("ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x")
    private val SEQUEL_WORDS = setOf("part", "chapter", "vol", "volume")
    private val NUMBER_WORDS = setOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")

    /** English function words: never what a plot is about. Matched before stemming. */
    private val STOP: Set<String> = """
        about above across after again against all almost alone along already also although always
        among amid and another any anyone anything are around because been before behind being below
        beside besides between beyond both but can cannot could did does doing done down during each
        either else enough even ever every everyone everything far few for from further had has have
        having her here hers herself him himself his how however into its itself just least less like
        many may might more most much near neither never next nobody none nor not nothing now off often
        once only onto other others otherwise our ours ourselves out over per perhaps quite rather same
        she should since some someone something sometimes soon still such than that the their theirs
        them themselves then there these they this those though through throughout thus together too
        toward towards under until upon very was way well were what whatever where whether which who
        whoever whole whom whose why will with within without would yet you your yours yourself
        yourselves get got let use via any its don doesn didn isn wasn aren weren hasn haven hadn won
        wouldn couldn shouldn ain come comes came going goes went gone make makes made making take took
        taken taking know knows knew try tries tried seem seems first later back help helps based
        follows follow following tells named called known begin begins began start starts join joins
        into upon three
    """.trim().split(Regex("\\s+")).toSet()

    /**
     * Plot boilerplate: words nearly every synopsis has ("a young man must find..."). Matched after
     * stemming, so "lives", "finds" and "becomes" go with "life", "find" and "become".
     */
    private val BOILERPLATE = listOf(
        "film", "movie", "story", "tale", "life", "lives", "world", "new", "must", "find", "finds", "one",
        "two", "man", "men", "woman", "women", "young", "old", "year", "years", "when", "after", "while",
        "becomes", "become", "between", "takes", "gets", "own", "also", "set", "series", "season",
        "episode",
    )

    private val BOILERPLATE_STEMS: Set<String> = BOILERPLATE.mapTo(HashSet()) { stem(it) }
}
