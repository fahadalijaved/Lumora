package com.fahadali.lumora.data

import java.text.Normalizer

/**
 * Local search that ignores case, accents, hyphens and Arabic letter forms (B15), WITHOUT a folded
 * column in the database (no migration this round). The query is turned into SQLite GLOB patterns
 * that match the RAW `channels.name`: GLOB is case-sensitive, so every letter is written as a class
 * of the forms it can take ("e" -> `[eEèéêëēęěÈÉÊËĒĘĚ]`, "ا" -> `[اأإآٱ]`). [fold] is the same
 * folding as plain text: the test and the title keys ([TitleKey]) use it.
 *
 * What a query matches (`ChannelDao.pageChannelsFolded`, `countMatchingFolded`, `searchRowsFolded`):
 *  - [Patterns.any]: the folded query anywhere in the name, a space standing for one separator
 *    (" ", "-", ":", "|", "/" ...): "clasico" finds "El Clásico", "spider man" finds "Spider-Man".
 *  - [Patterns.literal]: the query as typed, letters still as classes, when it holds punctuation the
 *    fold drops ("tom & jerry", "9-1-1", "c++"): typing a name exactly always finds it, as LIKE did.
 *  - [Patterns.compact]: the folded query without spaces against the name without the separators
 *    in [COMPACT_DROPS] ("spiderman" finds "Spider-Man", "mission impossible" "Mission: Impossible").
 *  - [Patterns.skeleton]: a LIKE prefilter that every match passes (the letters that have one form
 *    only, in order), so the class patterns only run on the few rows that can match. Measured on
 *    100k rows (SQLite 3.45, the same GLOB code): it keeps most queries near the old LIKE's time.
 *
 * Not folded on the RAW side: names stored decomposed (e + U+0301) or with Arabic harakat inside a
 * word. Scripts other than Latin and Arabic keep their accents (Cyrillic й is not и: folding it
 * would lose names that LIKE found), but they gain case-insensitivity.
 */
object SearchText {

    /**
     * Plain text folded for matching: NFKD, combining marks dropped (also أ إ آ -> ا, ؤ -> و,
     * ئ -> ي), ٱ -> ا, ة -> ه, ى ی -> ي, ک -> ك, ø -> o, ı -> i, Arabic-Indic and Persian digits ->
     * 0-9, tatweel dropped, lowercase, hyphens and apostrophes removed with no gap ("Spider-Man" ->
     * "spiderman"), other punctuation and symbols a space, spaces collapsed, trimmed, NFC.
     */
    fun fold(s: String): String {
        if (s.isEmpty()) return ""
        // NFKD makes U+00B4 (an acute used as an apostrophe) a space + combining mark: say what it means.
        val d = Normalizer.normalize(s.replace('\u00B4', '\''), Normalizer.Form.NFKD)
        val out = StringBuilder(d.length)
        var gap = false
        var i = 0
        while (i < d.length) {
            val cp = d.codePointAt(i)
            i += Character.charCount(cp)
            when (classify(cp)) {
                DROP -> Unit
                GAP -> gap = out.isNotEmpty()
                else -> {
                    if (gap) {
                        out.append(' ')
                        gap = false
                    }
                    out.appendCodePoint(foldLetter(cp))
                }
            }
        }
        return Normalizer.normalize(out, Normalizer.Form.NFC)
    }

    /**
     * The GLOB / LIKE patterns of one query. [exact], [prefix] and [word] rank the matches (the
     * whole name, its start, a word's start); they follow the query as typed (from its first letter
     * to its last) when [literal] is set.
     * [compact]: null under 4 characters. [literal] and [skeleton]: null when not needed.
     */
    data class Patterns(
        val any: String,
        val prefix: String,
        val word: String,
        val exact: String,
        val compact: String?,
        val literal: String? = null,
        val skeleton: String? = null,
        /**
         * A second LIKE prefilter, for names in plain ASCII only (the DAO lets every other name
         * through): every letter of the query in its plain form, in order. Set only when
         * [skeleton] is weak (queries like "ocean" or "clasico", whose letters all have accented
         * forms): measured, it halves their time and costs the others a little.
         */
        val asciiSkeleton: String? = null,
    )

    /**
     * Patterns for [query], or null when it folds to "" (only punctuation, "--"): such a query
     * must find NOTHING, while an empty query lists everything (pageChannels' `''`).
     */
    fun patterns(query: String): Patterns? {
        if (fold(query).isEmpty()) return null
        val q = Normalizer.normalize(query.replace('\u00B4', '\''), Normalizer.Form.NFC)
        // The folded shape (letters and digits, a gap for every run of anything else) and the
        // typed shape (everything as typed, spaces as gaps), both with letters as classes.
        val folded = StringBuilder()
        val typed = StringBuilder()
        val letters = ArrayList<Set<Int>>()
        var foldedGap = false
        var typedGap = false
        // The typed shape from its first letter to its last: what ranks ("dune!" ranks as "dune").
        var typedStart = -1
        var typedEnd = 0
        var i = 0
        while (i < q.length) {
            val cp = q.codePointAt(i)
            i += Character.charCount(cp)
            val kind = classify(cp)
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
                foldedGap = folded.isNotEmpty()
                typedGap = typed.isNotEmpty()
                continue
            }
            if (kind == KEEP) {
                val v = variants(cp)
                val glob = classOf(v)
                if (foldedGap) folded.append(SEPARATOR)
                if (typedGap) typed.append(SEPARATOR)
                foldedGap = false
                typedGap = false
                folded.append(glob)
                if (typedStart < 0) typedStart = typed.length
                typed.append(glob)
                typedEnd = typed.length
                letters += v
            } else {
                if (kind == GAP) foldedGap = folded.isNotEmpty()
                // Marks, tatweel and format characters are dropped as typed too; hyphens and
                // apostrophes stay ("9-1-1", "ocean's" as written).
                if (kind == DROP && cp !in HYPHENS && cp !in APOSTROPHES) continue
                if (typedGap) typed.append(SEPARATOR)
                typedGap = false
                typed.append(literalOf(cp))
            }
        }
        if (letters.isEmpty()) return null
        val f = folded.toString()
        val t = typed.toString()
        val literal = t.takeIf { it != f }
        val rank = if (literal == null) f else t.substring(typedStart, typedEnd)
        val compact = if (letters.size >= COMPACT_MIN) letters.joinToString("", "*", "*") { classOf(it) } else null
        val safe = letters.mapNotNull(::likeChar)
        val skeleton = safe.take(SKELETON_MAX).takeIf { it.isNotEmpty() }?.joinToString("%", "%", "%")
        val plain = if (safe.size >= STRONG_SKELETON) null else {
            letters.mapNotNull(::plainChar).take(PLAIN_MAX).takeIf { it.isNotEmpty() }?.joinToString("%", "%", "%")
                ?.takeIf { it != skeleton }
        }
        return Patterns(
            any = "*$f*",
            prefix = "$rank*",
            word = "* $rank*",
            exact = rank,
            compact = compact,
            literal = literal?.let { "*$it*" },
            skeleton = skeleton,
            asciiSkeleton = plain,
        )
    }

    /**
     * The separators a name loses before [Patterns.compact] is tried against it, in the order the
     * DAO's nested replace() removes them (space, "-", ":", ".", "'", "’", tatweel). Daos.kt spells
     * the same list in SQL: change both together.
     */
    const val COMPACT_DROPS = " -:.'\u2019\u0640"

    // ── Folding ──

    private const val DROP = 0
    private const val GAP = 1
    private const val KEEP = 2

    private const val TATWEEL = 0x0640
    private const val COMPACT_MIN = 4
    private const val SKELETON_MAX = 8
    /** A skeleton of this many letters filters well enough on its own (no [Patterns.asciiSkeleton]). */
    private const val STRONG_SKELETON = 3
    private const val PLAIN_MAX = 12

    /** One gap in the folded query: one separator in the name. "-" last (else it is a range). */
    private const val SEPARATOR = "[ \u00A0_.,:;/|&+\u00B7\u2022\u2013\u2014-]"

    private val HYPHENS = setOf(0x2D, 0x2010, 0x2011, 0xAD)
    private val APOSTROPHES = setOf(0x27, 0x60, 0x2018, 0x2019, 0x201B, 0x2032, 0x02BB, 0x02BC, 0x02B9)

    private fun classify(cp: Int): Int {
        if (cp == TATWEEL || cp in HYPHENS || cp in APOSTROPHES) return DROP
        return when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt(), Character.FORMAT.toInt() -> DROP
            Character.COMBINING_SPACING_MARK.toInt(), Character.LETTER_NUMBER.toInt(), Character.OTHER_NUMBER.toInt() -> KEEP
            else -> if (Character.isLetterOrDigit(cp)) KEEP else GAP
        }
    }

    /** Lowercase, then the letters NFKD leaves alone mapped to the base form. */
    private fun foldLetter(cp: Int): Int {
        val lower = Character.toLowerCase(cp)
        LETTER_MAP[lower]?.let { return it }
        if (lower in 0x0660..0x0669) return '0'.code + (lower - 0x0660)
        if (lower in 0x06F0..0x06F9) return '0'.code + (lower - 0x06F0)
        return lower
    }

    private val LETTER_MAP: Map<Int, Int> = mapOf(
        0x0671 to 0x0627, // ٱ -> ا
        0x0629 to 0x0647, // ة -> ه
        0x0649 to 0x064A, // ى -> ي
        0x06CC to 0x064A, // ی -> ي
        0x06A9 to 0x0643, // ک -> ك
        0x00F8 to 'o'.code, // ø
        0x0131 to 'i'.code, // ı
    )

    // ── Patterns ──

    /** Lowercase accented forms of each Latin letter (their capitals are added): all fold to it. */
    private val LATIN: Map<Char, String> = mapOf(
        'a' to "àáâãäåāăą",
        'c' to "çćč",
        'e' to "èéêëēęě",
        'i' to "ìíîïīı",
        'n' to "ñńň",
        'o' to "òóôõöøōő",
        's' to "šśşș",
        'u' to "ùúûüūůű",
        'y' to "ýÿ",
        'z' to "žźż",
    )

    /** Every lowercase form above with its letter (for the test: each must fold to it). */
    internal val latinVariants: Map<Char, String> get() = LATIN

    /** The Arabic letters a fold merges: every raw form a folded letter can come from. */
    private val ARABIC: Map<Char, String> = mapOf(
        'ا' to "اأإآٱ",
        'ه' to "هة",
        'ي' to "يىیئ",
        'ك' to "كک",
        'و' to "وؤ",
    )

    /**
     * Every raw form [cp] (a letter or digit of the query) can match: a Latin letter all its
     * accented forms in both cases, an Arabic letter its merged forms, a digit itself; the
     * character as typed and its other cases always.
     */
    private fun variants(cp: Int): Set<Int> {
        val out = LinkedHashSet<Int>()
        val base = fold(String(Character.toChars(cp)))
        if (base.length == 1) {
            val b = base[0]
            when {
                b in 'a'..'z' -> {
                    out += b.code
                    out += b.uppercaseChar().code
                    LATIN[b]?.forEach { v ->
                        out += v.code
                        out += Character.toUpperCase(v.code)
                    }
                    if (b == 'i') out += 0x0130 // İ (its lowercase is i, so no form above makes it)
                }
                b in '0'..'9' -> out += b.code
                else -> ARABIC[b]?.forEach { out += it.code } ?: run { if (b.code in 0x0620..0x06FF) out += b.code }
            }
        }
        out += cp
        out += Character.toLowerCase(cp)
        out += Character.toUpperCase(cp)
        out += Character.toTitleCase(cp)
        return out
    }

    /** One GLOB element for [set]: the character alone, or a class. */
    private fun classOf(set: Set<Int>): String {
        if (set.size == 1) return literalOf(set.first())
        // Defensive: in a class "]" only works first, "-" last and "^" anywhere but first.
        val sorted = set.sortedBy { cp -> when (cp) { ']'.code -> 0; '^'.code -> 2; '-'.code -> 3; else -> 1 } }
        val sb = StringBuilder("[")
        for (cp in sorted) sb.appendCodePoint(cp)
        return sb.append(']').toString()
    }

    /** A character matched as itself: the GLOB metacharacters as one-character classes. */
    private fun literalOf(cp: Int): String = when (cp) {
        '*'.code -> "[*]"
        '?'.code -> "[?]"
        '['.code -> "[[]"
        ']'.code -> "[]]"
        else -> String(Character.toChars(cp))
    }

    /**
     * The LIKE character for a letter with only one form (LIKE ignores case for ASCII only), else
     * null: those letters, in order, are in every name the patterns match.
     */
    private fun likeChar(set: Set<Int>): String? {
        if (set.size == 1) {
            val cp = set.first()
            if (cp == '%'.code || cp == '_'.code || cp == '\\'.code) return null
            return String(Character.toChars(cp))
        }
        if (set.size == 2) {
            val (a, b) = set.toList()
            if (a < 0x80 && b < 0x80 && Character.isLetter(a) && Character.toLowerCase(a) == Character.toLowerCase(b)) {
                return Character.toLowerCase(a).toChar().toString()
            }
        }
        return null
    }

    /**
     * The LIKE character a name in plain ASCII must hold for a letter of the query: the plain
     * letter or digit of its class; for a letter with one form only, that form (no plain name holds
     * it, so none passes); else null (nothing to require).
     */
    private fun plainChar(set: Set<Int>): String? {
        val ascii = set.filter { it < 0x80 && Character.isLetterOrDigit(it) }.map { Character.toLowerCase(it) }.distinct()
        if (ascii.size == 1) return ascii[0].toChar().toString()
        return if (ascii.isEmpty()) likeChar(set) else null
    }
}
