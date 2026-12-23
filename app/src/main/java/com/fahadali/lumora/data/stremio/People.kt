package com.fahadali.lumora.data.stremio

import java.text.Normalizer
import java.util.Locale

/**
 * Names of people (cast, directors, writers) compared the way a person would: "Timothée Chalamet"
 * is "Timothee Chalamet", "Benicio Del Toro" is "Benicio del Toro", "Deirdre O&apos;Connell" is
 * "Deirdre O'Connell". Always the WHOLE name: a substring match on "Pascal" kept Pascal Laugier's
 * and Pascal Plante's films for Pedro Pascal.
 */
object People {

    private val MARKS = Regex("\\p{M}+")
    private val SPACES = Regex("\\s+")
    private val YEAR = Regex("(?<!\\d)(\\d{4})(?!\\d)")

    /**
     * The form two names are compared in: entities decoded, accents dropped (NFKD without its
     * combining marks), lower case, no dots ("J.J. Abrams" = "JJ Abrams"), curly apostrophes
     * straightened, spaces collapsed.
     */
    fun norm(name: String): String {
        val decoded = Stremio.decodeEntities(name)
        val plain = MARKS.replace(Normalizer.normalize(decoded, Normalizer.Form.NFKD), "")
        return plain.lowercase(Locale.ROOT)
            .replace(".", "")
            .replace('’', '\'').replace('‘', '\'').replace('ʼ', '\'')
            .replace(SPACES, " ")
            .trim()
    }

    /** The same person: equal normalised names, never a part of one. Two blanks are nobody. */
    fun same(a: String, b: String): Boolean {
        val na = norm(a)
        return na.isNotEmpty() && na == norm(b)
    }

    /** The first 4-digit year of a release line: "2019–2023" -> 2019, "2026–" -> 2026; null: none. */
    fun yearOf(releaseInfo: String?): Int? =
        releaseInfo?.let { YEAR.find(it)?.groupValues?.get(1)?.toIntOrNull() }
}

/**
 * The titles found with one person in them, by role (one title can be in two lists: a director
 * who also wrote it), newest first. [asked] search catalogs were asked, [failed] of them didn't
 * answer even when asked twice. See StremioRepository.titlesWith for what it can and can't find.
 */
data class PersonTitles(
    val directed: List<MetaPreview>,
    val written: List<MetaPreview>,
    val starring: List<MetaPreview>,
    val asked: Int,
    val failed: Int,
    /** From [Filmography], the best known first; else from the addons' own searches. */
    val wiki: Boolean = false,
) {
    val isEmpty: Boolean get() = directed.isEmpty() && written.isEmpty() && starring.isEmpty()
}
