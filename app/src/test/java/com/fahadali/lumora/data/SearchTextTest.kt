package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTextTest {

    // ── fold ──

    @Test fun foldsAccentsAndCase() {
        assertEquals("el clasico", SearchText.fold("El Clásico"))
        assertEquals("elite", SearchText.fold("ÉLITE"))
        assertEquals("elite", SearchText.fold("élite"))
        assertEquals("bjorn", SearchText.fold("Bjørn"))
        assertEquals("istanbul", SearchText.fold("İstanbul"))
    }

    @Test fun hyphensAndApostrophesGoWithNoGap() {
        assertEquals("spiderman", SearchText.fold("Spider-Man"))
        assertEquals("spider man", SearchText.fold("spider man"))
        assertEquals("oceans eleven", SearchText.fold("Ocean's Eleven"))
        assertEquals("oceans eleven", SearchText.fold("Ocean’s Eleven"))
    }

    @Test fun punctuationIsOneSpace() {
        assertEquals("tom jerry", SearchText.fold("  Tom  &  Jerry "))
        assertEquals("mission impossible", SearchText.fold("Mission: Impossible"))
        assertEquals("", SearchText.fold("--"))
        assertEquals("", SearchText.fold(" *?[ "))
    }

    @Test fun foldsArabicForms() {
        assertEquals(SearchText.fold("الاولى"), SearchText.fold("الأولى"))
        assertEquals("الاولي", SearchText.fold("الأولى"))
        assertEquals(SearchText.fold("قناه"), SearchText.fold("قناة"))
        assertEquals(SearchText.fold("مستشفي"), SearchText.fold("مستشفى"))
        assertEquals("قناه", SearchText.fold("قنـــاة"))
        assertEquals("123", SearchText.fold("١٢٣"))
        assertEquals("45", SearchText.fold("۴۵"))
        assertEquals("كتاب", SearchText.fold("کتاب"))
    }

    @Test fun everyLatinFormFoldsToItsLetter() {
        for ((letter, forms) in SearchText.latinVariants) {
            for (f in forms) {
                assertEquals("$f", letter.toString(), SearchText.fold(f.toString()))
                assertEquals("${f.uppercaseChar()}", letter.toString(), SearchText.fold(f.uppercaseChar().toString()))
            }
        }
    }

    // ── patterns: what each query finds in the RAW names ──

    @Test fun accentsAndCase() {
        assertFinds("clasico", "El Clásico", "EL CLASICO", "el clásico 2024")
        assertMisses("clasico", "Classico", "Clasic")
        assertFinds("elite", "ÉLITE", "Élite", "elite")
        assertFinds("élite", "ELITE", "Élite")
    }

    @Test fun hyphensAndSpaces() {
        assertFinds("spiderman", "Spider-Man", "SPIDER MAN", "Spiderman: Far From Home", "The Amazing Spider-Man 2")
        assertFinds("spider man", "Spider-Man", "Spiderman", "Spider Man: No Way Home")
        assertFinds("spider-man", "Spider-Man", "Spiderman", "Spider Man")
        assertMisses("spiderman", "Spider", "Superman")
        assertFinds("mission impossible", "Mission: Impossible", "Mission Impossible - Fallout")
        assertFinds("oceans", "Ocean's Eleven", "Ocean’s Twelve")
    }

    @Test fun typedPunctuationStillFindsTheName() {
        assertFinds("tom & jerry", "Tom & Jerry", "Tom & Jerry Kids")
        assertFinds("9-1-1", "9-1-1: Lone Star", "911")
        assertFinds("s.w.a.t", "S.W.A.T.", "SWAT")
        assertFinds("ac/dc", "AC/DC Live", "AC DC")
    }

    @Test fun arabic() {
        assertFinds("الاولى", "الأولى", "القناة الأولى HD")
        assertFinds("الأولى", "الاولى")
        assertFinds("قناه", "قناة", "قناه")
        assertFinds("مستشفي", "مستشفى")
        assertFinds("قناة", "قنـاة")
        assertMisses("قناه", "قناع")
    }

    @Test fun otherScriptsKeepTheirLettersButIgnoreCase() {
        assertFinds("мой", "МОЙ", "Мой друг")
        // й is not и: what LIKE found is still found, nothing more.
        assertMisses("мой", "мои")
    }

    @Test fun onlyPunctuationFindsNothing() {
        assertNull(SearchText.patterns("--"))
        assertNull(SearchText.patterns("  "))
        assertNull(SearchText.patterns(""))
        assertNull(SearchText.patterns("*"))
        assertNull(SearchText.patterns("ـــ"))
    }

    @Test fun globMetacharactersAreLiteral() {
        assertMisses("a*b", "axxb", "ab")
        assertFinds("a*b", "A*B", "a b")
        assertMisses("a?c", "abc")
        assertFinds("a?c", "A?C")
        assertMisses("x[y", "xay", "xy")
        assertFinds("x[y", "X[Y")
        assertMisses("x]y", "xay")
        assertFinds("x]y", "x]y")
        val p = SearchText.patterns("x[y]*?")!!
        val literal = p.literal!!
        assertTrue(literal.contains("[[]") && literal.contains("[]]") && literal.contains("[*]") && literal.contains("[?]"))
    }

    @Test fun ranking() {
        val p = SearchText.patterns("dune")!!
        assertTrue(glob(p.exact, "DUNE"))
        assertFalse(glob(p.exact, "Dune 2"))
        assertTrue(glob(p.prefix, "Dune: Part Two"))
        assertTrue(glob("*[:|] " + p.prefix, "EN| Dune"))
        assertTrue(glob(p.word, "The Dune Saga"))
        assertFalse(glob(p.word, "Dunes"))
        // Typed with its hyphen: the name as written comes first.
        val h = SearchText.patterns("spider-man")!!
        assertTrue(glob(h.exact, "Spider-Man"))
        assertTrue(glob(h.prefix, "Spider-Man: No Way Home"))
        // Punctuation around the words doesn't rank.
        assertTrue(glob(SearchText.patterns("dune!")!!.exact, "Dune"))
        assertTrue(glob(SearchText.patterns("- dune")!!.exact, "Dune"))
    }

    @Test fun compactOnlyFromFourCharacters() {
        assertNull(SearchText.patterns("x m")!!.compact)
        assertNotNull(SearchText.patterns("x-men")!!.compact)
        assertFinds("xmen", "X-Men", "X Men: Apocalypse")
    }

    @Test fun skeletonIsTheLettersWithOneForm() {
        assertEquals("%p%d%r%", SearchText.patterns("spider")!!.skeleton)
        assertEquals("%l%", SearchText.patterns("clasico")!!.skeleton)
        assertNull(SearchText.patterns("ocean")!!.skeleton)
        assertEquals("%ق%ن%", SearchText.patterns("قناه")!!.skeleton)
        assertEquals("%b%1%", SearchText.patterns("bein 1")!!.skeleton)
    }

    @Test fun asciiSkeletonOnlyWhenTheSkeletonIsWeak() {
        assertNull(SearchText.patterns("spider")!!.asciiSkeleton)
        assertEquals("%c%l%a%s%i%c%o%", SearchText.patterns("Clásico")!!.asciiSkeleton)
        assertEquals("%o%c%e%a%n%", SearchText.patterns("ocean")!!.asciiSkeleton)
        // Arabic: nothing more to say than the skeleton.
        assertNull(SearchText.patterns("قناه")!!.asciiSkeleton)
        // A plain name must hold every letter; an accented one goes through to the patterns.
        assertFinds("ocean", "OCEAN", "Océan", "Ocean's Eleven")
        assertMisses("ocean", "Once Upon", "Cane")
        assertFinds("ice", "Ice Age", "ÏCE")
    }

    @Test fun plainQueriesNeedNoLiteral() {
        assertNull(SearchText.patterns("spider man")!!.literal)
        assertNull(SearchText.patterns("El Clásico")!!.literal)
        assertNotNull(SearchText.patterns("tom & jerry")!!.literal)
    }

    // ── guide search grouping (PlaylistRepository.groupProgrammes) ──

    @Test fun guideMatchesGroupAiringsOnNowFirst() {
        val now = 1_000_000_000L
        val min = 60_000L
        val en = ChannelEntity(id = 1, playlistId = 1, position = 2, name = "EN: Sky Sports FHD", groupTitle = "Sports", url = "u1", tvgId = "sky")
        val ar = ChannelEntity(id = 2, playlistId = 1, position = 1, name = "AR: beIN Sports", groupTitle = "Sports", url = "u2", tvgId = "bein")
        val news = ChannelEntity(id = 3, playlistId = 1, position = 3, name = "News 24", groupTitle = "News", url = "u3", tvgId = "news")
        val byKey = mapOf("sky" to listOf(en), "bein" to listOf(ar), "news" to listOf(news))
        val programmes = listOf(
            ProgrammeEntity(playlistId = 1, channelKey = "sky", startMs = now - 30 * min, endMs = now + 60 * min, title = "LIVE: Arsenal v Chelsea"),
            ProgrammeEntity(playlistId = 1, channelKey = "bein", startMs = now - 25 * min, endMs = now + 65 * min, title = "Arsenal vs Chelsea"),
            // The same title tonight is another airing.
            ProgrammeEntity(playlistId = 1, channelKey = "bein", startMs = now + 300 * min, endMs = now + 400 * min, title = "Arsenal vs Chelsea"),
            ProgrammeEntity(playlistId = 1, channelKey = "news", startMs = now + 10 * min, endMs = now + 40 * min, title = "Arsenal Weekly"),
            // Over already.
            ProgrammeEntity(playlistId = 1, channelKey = "news", startMs = now - 90 * min, endMs = now - 30 * min, title = "Arsenal Weekly"),
        )
        val m = PlaylistRepository.groupProgrammes(programmes, byKey, now, "en", 8)
        assertEquals(3, m.size)
        assertTrue(m[0].onNow)
        assertEquals(listOf(en, ar), m[0].channels)
        assertEquals(now - 30 * min, m[0].startMs)
        assertEquals("Arsenal Weekly", m[1].title)
        assertFalse(m[1].onNow)
        assertEquals(now + 300 * min, m[2].startMs)
        assertEquals(1, PlaylistRepository.groupProgrammes(programmes, byKey, now, "en", 1).size)
    }

    // ── helpers: the DAO's WHERE, as SQLite runs it ──

    private fun assertFinds(query: String, vararg names: String) {
        val p = SearchText.patterns(query)
        assertNotNull("patterns for '$query'", p)
        for (n in names) assertTrue("'$query' should find '$n' ($p)", matches(p!!, n))
    }

    private fun assertMisses(query: String, vararg names: String) {
        val p = SearchText.patterns(query) ?: return
        for (n in names) assertFalse("'$query' should not find '$n' ($p)", matches(p, n))
    }

    /** ChannelDao's NAME_MATCHES: the LIKE prefilters, then any / literal / compact. */
    private fun matches(p: SearchText.Patterns, name: String): Boolean {
        p.skeleton?.let { if (!like(it, name)) return false }
        // length(name) <> length(CAST(name AS BLOB)): the second prefilter is for plain ASCII names.
        p.asciiSkeleton?.let { if (name.all { c -> c.code < 0x80 } && !like(it, name)) return false }
        if (glob(p.any, name)) return true
        p.literal?.let { if (glob(it, name)) return true }
        return p.compact?.let { glob(it, compactName(name)) } == true
    }

    private fun compactName(name: String) = name.filterNot { it in SearchText.COMPACT_DROPS }

    /** SQLite's GLOB: case-sensitive, * ? and [...] with ^ and ranges, by code point. */
    private fun glob(pattern: String, s: String): Boolean {
        val p = pattern.codePoints().toArray()
        val t = s.codePoints().toArray()
        fun m(pi: Int, ti: Int): Boolean {
            if (pi == p.size) return ti == t.size
            when (p[pi]) {
                '*'.code -> {
                    for (k in ti..t.size) if (m(pi + 1, k)) return true
                    return false
                }
                '?'.code -> return ti < t.size && m(pi + 1, ti + 1)
                '['.code -> {
                    if (ti >= t.size) return false
                    val c = t[ti]
                    var j = pi + 1
                    var invert = false
                    var seen = false
                    if (j < p.size && p[j] == '^'.code) {
                        invert = true
                        j++
                    }
                    if (j < p.size && p[j] == ']'.code) {
                        if (c == ']'.code) seen = true
                        j++
                    }
                    var prior = -1
                    while (j < p.size && p[j] != ']'.code) {
                        if (p[j] == '-'.code && j + 1 < p.size && p[j + 1] != ']'.code && prior >= 0) {
                            if (c in prior..p[j + 1]) seen = true
                            prior = -1
                            j += 2
                        } else {
                            if (p[j] == c) seen = true
                            prior = p[j]
                            j++
                        }
                    }
                    if (j >= p.size || seen == invert) return false
                    return m(j + 1, ti + 1)
                }
                else -> return ti < t.size && p[pi] == t[ti] && m(pi + 1, ti + 1)
            }
        }
        return m(0, 0)
    }

    /** SQLite's LIKE: % and _, case ignored for ASCII letters only. */
    private fun like(pattern: String, s: String): Boolean {
        val p = pattern.codePoints().toArray()
        val t = s.codePoints().toArray()
        fun eq(a: Int, b: Int) = a == b || (a < 0x80 && b < 0x80 && Character.toLowerCase(a) == Character.toLowerCase(b))
        fun m(pi: Int, ti: Int): Boolean {
            if (pi == p.size) return ti == t.size
            return when (p[pi]) {
                '%'.code -> (ti..t.size).any { m(pi + 1, it) }
                '_'.code -> ti < t.size && m(pi + 1, ti + 1)
                else -> ti < t.size && eq(p[pi], t[ti]) && m(pi + 1, ti + 1)
            }
        }
        return m(0, 0)
    }
}
