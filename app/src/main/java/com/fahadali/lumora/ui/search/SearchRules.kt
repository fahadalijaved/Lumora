package com.fahadali.lumora.ui.search

import com.fahadali.lumora.data.SearchText
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.moods.Mood
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.People
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.details.PersonRole
import com.fahadali.lumora.ui.lumen.ArtPalette
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Round 2 search's pure parts (R2-16), unit tested: what counts as a query (B15), the guide's
 * lines (P34), a grouped title's version labels (P33), and the person a query names (P18).
 */
internal object SearchR2 {

    private val SPACES = Regex("\\s+")

    /** The idle title sits this far under the field's usual top (D-09). */
    const val IDLE_TITLE_OFFSET_DP = 4f

    /** From the idle title's bottom down to the lowered field (D-09). */
    const val IDLE_TITLE_GAP_DP = 24f

    /**
     * How far the field is lowered under "Find something." while the field is empty (D-09, docs
     * 5.4): the title's measured height [titlePx] plus its offset under the field's usual top and
     * the gap down to the field. One 40dp line: 68dp; two lines at a large font size: 108dp.
     */
    fun idleLiftPx(titlePx: Int, density: Float): Int =
        ((IDLE_TITLE_OFFSET_DP + IDLE_TITLE_GAP_DP) * density).roundToInt() + titlePx.coerceAtLeast(0)

    /**
     * Two characters at least, and something left once folded: "--" or "!!" is not a search. Nor
     * is a pasted link (P36, [SearchLinks]): this one check keeps the addons, the guide, the lists,
     * the counts and the recent searches out of it together; the page shows the link's card.
     */
    fun isQuery(q: String): Boolean = q.trim().length >= 2 && SearchText.fold(q).isNotEmpty() && SearchLinks.of(q) == null

    /** The guide is asked from 3 letters or digits on (PlaylistRepository.searchProgrammes' rule). */
    fun guideQuery(q: String): Boolean = isQuery(q) && SearchText.fold(q).count { it != ' ' } >= GUIDE_MIN

    private const val GUIDE_MIN = 3

    /**
     * How long from [now] to just past the next whole minute of the clock (R2-16): programmes
     * start and end on whole minutes, so that is when a "20 min left" line changes. A second's
     * margin so the line is read after the change, never just before it.
     */
    fun untilNextMinute(now: Long): Long = MINUTE_MS - Math.floorMod(now, MINUTE_MS) + MINUTE_MARGIN_MS

    private const val MINUTE_MS = 60_000L
    private const val MINUTE_MARGIN_MS = 1_000L

    /** Whole minutes a programme still runs at [now], one at least (the channel rows' rule). */
    fun minutesLeft(endMs: Long, now: Long): Int = ((endMs - now) / 60_000L).toInt().coerceAtLeast(1)

    /** [minutes] as hours and minutes: 80 -> (1, 20), 45 -> (0, 45), 120 -> (2, 0). */
    fun leftParts(minutes: Int): Pair<Int, Int> = (minutes / 60) to (minutes % 60)

    /** [startMs] falls on a later calendar day than [now] in [zone] ("tomorrow at 01:30"). */
    fun laterDay(startMs: Long, now: Long, zone: TimeZone): Boolean {
        val a = Calendar.getInstance(zone).apply { timeInMillis = now }
        val b = Calendar.getInstance(zone).apply { timeInMillis = startMs }
        return b.get(Calendar.YEAR) > a.get(Calendar.YEAR) ||
            (b.get(Calendar.YEAR) == a.get(Calendar.YEAR) && b.get(Calendar.DAY_OF_YEAR) > a.get(Calendar.DAY_OF_YEAR))
    }

    /**
     * What each version of a title is called in its Versions menu: its raw name as the provider
     * wrote it ("EN| Dune 4K", "FHD| Dune (2021)"), which carries its quality and language. Two
     * that read the same get their category after them ("Dune · 4K Movies"), and if that still
     * doesn't tell them apart, a number.
     */
    fun versionLabels(rows: List<ChannelEntity>): List<String> {
        val base = rows.map { it.name.trim().replace(SPACES, " ").ifEmpty { it.url } }
        val twice = base.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val withGroup = rows.mapIndexed { i, r ->
            val b = base[i]
            val group = r.groupTitle.trim().takeIf { it.isNotEmpty() }
            if (b in twice && group != null) "$b · $group" else b
        }
        val still = withGroup.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val seen = HashMap<String, Int>()
        return withGroup.map { l ->
            if (l !in still) l else {
                val n = (seen[l] ?: 0) + 1
                seen[l] = n
                "$l ($n)"
            }
        }
    }

    /** The people one result names. */
    data class Credits(val cast: List<String>, val director: List<String>, val writers: List<String>) {
        companion object {
            /** [m]'s people; null when its addon named none. */
            fun of(m: MetaPreview): Credits? =
                if (m.cast.isEmpty() && m.director.isEmpty() && m.writers.isEmpty()) null
                else Credits(m.cast, m.director, m.writers)
        }
    }

    /**
     * The person a search names: [name] as the results spell it most, the [role] they have in
     * most of them (a tie: director, then writer, then cast), and the results ([urls]) that list
     * them in any role.
     */
    data class Person(val name: String, val role: PersonRole, val urls: Set<String>)

    /** Results naming the person before the search counts as one for them. */
    const val MIN_TITLES = 2
    private const val MIN_NAME = 3

    /**
     * The person [query] is the whole name of ([People.norm]: accents, case, dots and spaces
     * don't matter; never part of a name, so "Pascal" is not Pedro Pascal), when at least
     * [MIN_TITLES] of the results ([urls], in order, each with its [credits]) list them; null
     * otherwise.
     */
    fun findPerson(query: String, urls: List<String>, credits: (String) -> Credits?): Person? {
        val q = People.norm(query)
        if (q.length < MIN_NAME || q.none { it.isLetter() }) return null
        val found = LinkedHashSet<String>()
        var directed = 0
        var written = 0
        var starring = 0
        val spellings = LinkedHashMap<String, Int>()
        fun hits(names: List<String>): Boolean {
            var hit = false
            for (n in names) {
                if (People.norm(n) != q) continue
                hit = true
                val shown = Stremio.decodeEntities(n).replace(SPACES, " ").trim()
                spellings[shown] = (spellings[shown] ?: 0) + 1
            }
            return hit
        }
        for (url in urls) {
            if (url in found) continue
            val c = credits(url) ?: continue
            val d = hits(c.director)
            val w = hits(c.writers)
            val s = hits(c.cast)
            if (!d && !w && !s) continue
            found += url
            if (d) directed++
            if (w) written++
            if (s) starring++
        }
        if (found.size < MIN_TITLES) return null
        val name = spellings.maxByOrNull { it.value }?.key ?: return null
        val role = when {
            directed >= written && directed >= starring -> PersonRole.DIRECTOR
            written >= starring -> PersonRole.WRITER
            else -> PersonRole.CAST
        }
        return Person(name, role, found)
    }
}

/**
 * Search's moods-first page, its pure rules (Lumora L-09, docs/DESIGN_IDENTITY.md "As built" G.1,
 * H): which look the page has, where the dial and the stack go, what a mood's grid shows. Unit tested.
 */
internal object SearchMoods {

    /** The page's looks: idle, a mood's titles, typing (results), a pasted link. */
    enum class Mode { IDLE, MOOD, TYPING, LINK }

    /** What a mood's titles area shows. */
    enum class Show { LOADING, GRID, EMPTY, ERROR }

    /** The dial over typed results while a mood is picked: still there, dimmed. */
    const val DIMMED = 0.48f

    /** The breathing field is 112% of the page (6% overscan on each side, D.4). */
    const val FIELD_SCALE = 1.12f

    /**
     * The look for the field's [query] ([restored]: a query about to come back after a fold, which
     * keeps the typing look), with a mood picked ([mood]) or a link in the field ([link]). Idle and
     * a mood's titles only with an empty field; one character is typing already (the field rises).
     */
    fun mode(query: String, restored: Boolean, mood: Boolean, link: Boolean): Mode = when {
        link -> Mode.LINK
        query.isEmpty() && !restored -> if (mood) Mode.MOOD else Mode.IDLE
        else -> Mode.TYPING
    }

    /**
     * Whether MOODS and the dial show ([available]: a Stremio profile): idle and on a mood's titles;
     * over typed results only while a mood is picked (dimmed); never with a link.
     */
    fun dialShown(mode: Mode, available: Boolean, mood: Boolean): Boolean = available && when (mode) {
        Mode.IDLE, Mode.MOOD -> true
        Mode.TYPING -> mood
        Mode.LINK -> false
    }

    /** The dial's alpha when shown: dimmed over typed results. */
    fun dialAlpha(mode: Mode): Float = if (mode == Mode.TYPING) DIMMED else 1f

    /**
     * The stack's translation (px): the field's lift ([liftPx], idle) plus the dial's block
     * ([dialPx]) when it shows, so the chips sit under the dial and the field's lift stays its own.
     */
    fun stackOffset(liftPx: Int, dialPx: Int, dialShown: Boolean): Int =
        liftPx.coerceAtLeast(0) + if (dialShown) dialPx.coerceAtLeast(0) else 0

    /** The Type chip's kind as the mood engine's type: films or series; Live TV (or anything else): both. */
    fun typeFor(kind: String): String? = when (kind) {
        Kind.MOVIE -> Stremio.TYPE_MOVIE
        Kind.SERIES -> Stremio.TYPE_SERIES
        else -> null
    }

    /** What a mood's area shows: its titles once the grid has some, else loading, else the error, else "nothing". */
    fun show(loading: Boolean, failed: Boolean, count: Int): Show = when {
        count > 0 -> Show.GRID
        loading -> Show.LOADING
        failed -> Show.ERROR
        else -> Show.EMPTY
    }

    /** A mood picked over typed results takes the page: the field empties. */
    fun pickClearsQuery(mode: Mode?, picked: Mood?): Boolean = mode == Mode.TYPING && picked != null

    /**
     * A load's end: the titles already [shown] stay (first good answer wins, never swapped under the
     * user); else the [answer]'s; [failed] with nothing to show is the error. (items, failed).
     */
    fun settle(shown: List<MetaPreview>, answer: List<MetaPreview>?, failed: Boolean): Pair<List<MetaPreview>, Boolean> = when {
        shown.isNotEmpty() -> shown to false
        failed || answer == null -> emptyList<MetaPreview>() to true
        else -> answer to false
    }

    /**
     * The Stremio key whose backdrop paints the field for a palette [key] ("movie:tt123" ->
     * "stremio:movie:tt123"); null for a mood, the system palette or anything that isn't a film or a
     * series (an IPTV title's key is its url: it has no backdrop to find).
     */
    fun backdropKeyUrl(key: String, source: ArtPalette.Source): String? {
        if (source == ArtPalette.Source.MOOD || source == ArtPalette.Source.SYSTEM) return null
        val type = key.substringBefore(':', "")
        val id = key.substringAfter(':', "")
        if (id.isEmpty() || (type != Stremio.TYPE_MOVIE && type != Stremio.TYPE_SERIES)) return null
        return Stremio.key(type, id)
    }
}
