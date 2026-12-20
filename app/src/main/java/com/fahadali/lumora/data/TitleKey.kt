package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.epg.EventClusters
import java.util.IdentityHashMap

/**
 * One film or show however many times a provider lists it (P33): "EN| Dune (2021)",
 * "4K| Dune (2021) HEVC" and "NETFLIX| Dune (2021) [MULTI]" are one title with three versions.
 *
 * The key is the display title ([com.fahadali.lumora.ui.common.Titles.clean]'s rules, re-done
 * here: data never imports ui) with the trailing quality and language tags off too, folded like
 * search ([SearchText.fold]), plus "|<year>" when the name carries one. A name without a year only
 * ever groups with names without one ("Dune" is not "Dune (1984)").
 */
object TitleKey {

    /** The title's key, or null when nothing is left of the name. */
    fun of(name: String): String? {
        var s = name.trim()
        if (s.isEmpty()) return null
        // Up to three stacked provider tags at the start ("4K | EN: Dune").
        repeat(3) {
            val m = PREFIX.find(s) ?: return@repeat
            val rest = s.substring(m.range.last + 1)
            if (rest.isBlank()) return@repeat
            s = rest
        }
        // Quality / language tags and the year at the end, in any order ("Dune 4K (2021) [MULTI]").
        var year: String? = null
        var guard = 0
        while (guard++ < MAX_TAILS) {
            val tag = TAIL.find(s)?.takeIf { it.range.first > 0 }
            if (tag != null) {
                val rest = s.substring(0, tag.range.first)
                if (rest.isNotBlank()) {
                    s = rest
                    continue
                }
            }
            val y = if (year == null) YEAR.find(s)?.takeIf { it.range.first > 0 } else null
            if (y != null) {
                val rest = s.substring(0, y.range.first)
                if (rest.isNotBlank()) {
                    year = y.groupValues[1]
                    s = rest
                    continue
                }
            }
            break
        }
        val key = SearchText.fold(s).ifEmpty { SearchText.fold(name) }
        if (key.isEmpty()) return null
        return if (year != null) "$key|$year" else key
    }

    /**
     * Search results as titles: rows of the same title together, in the order of each title's
     * best ranked row ([rows] come best first). The version that opens on a tap ([TitleGroup.primary]):
     * the one holding this profile's resume point (the newest, [resumedAt]: url -> when it was
     * saved), else the one in My List, else the best feed by [EventClusters.rankFeeds] (the audio
     * language wanted, then 4K / FHD / HD). The others follow in that order.
     */
    fun group(rows: List<ChannelRow>, resumedAt: Map<String, Long>, preferLanguage: String?): List<TitleGroup> {
        val byKey = LinkedHashMap<String, MutableList<ChannelRow>>()
        for (r in rows) byKey.getOrPut(groupKey(r)) { ArrayList(2) } += r
        return byKey.values.map { versions -> choose(versions, resumedAt, preferLanguage) }
    }

    /** What [group] groups by: the title key, or the row's own url when its name gives none. */
    internal fun groupKey(r: ChannelRow): String = of(r.channel.name) ?: "url:${r.channel.url}"

    private fun choose(versions: List<ChannelRow>, resumedAt: Map<String, Long>, preferLanguage: String?): TitleGroup {
        if (versions.size == 1) return TitleGroup(versions[0], emptyList())
        val rowOf = IdentityHashMap<ChannelEntity, ChannelRow>()
        for (v in versions) rowOf[v.channel] = v
        val ranked = EventClusters.rankFeeds(versions.map { it.channel }, preferLanguage).mapNotNull { rowOf[it] }
        val primary = ranked.filter { resumedAt[it.channel.url] != null }.maxByOrNull { resumedAt.getValue(it.channel.url) }
            ?: ranked.firstOrNull { it.isFavorite }
            ?: ranked.first()
        return TitleGroup(primary, ranked.filter { it !== primary })
    }

    // Titles.clean's leading tags: "EN:", "EN -", "EN|", "|EN|", "[EN]", "4K-EN:", "NETFLIX|".
    private val PREFIX = Regex(
        """^\s*(?:\|[^|]{1,8}\||\[[^\]]{1,8}]|[A-Z0-9][A-Z0-9+\-]{0,6}\s*(?::|\||\s-\s))\s*"""
    )

    // Titles.year's rule: "(2021)" / "[2021]" at the end.
    private val YEAR = Regex("""\s*[(\[](19\d{2}|20\d{2})[)\]]\s*$""")

    /** Quality and language words that end a provider's name on their own ("Dune 4K", "Dune MULTI"). */
    private const val BARE =
        "4K|UHD|FHD|QHD|HD|SD|HDR10\\+?|HDR|HEVC|H\\.?264|H\\.?265|X264|X265|10 ?BIT|2160P|1080P|720P|480P|" +
            "MULTI(?:[ -]?SUBS?)?|DUAL(?: AUDIO)?|DUBBED|SUBBED|VOSTFR|VOST|VFF|LATINO|CASTELLANO"

    /** Those, and the short ones that are only tags in brackets ("(Sub)", "[DUB]", "(VF)"). */
    private const val TAGS = "$BARE|DV|AVC|DUB|SUBS?|VF"

    /**
     * One trailing tag: a quality / language word after a separator ("Dune 4K", "Dune - HEVC"), a
     * tag in brackets ("(Dubbed)", "[MULTI]", "(4K / HDR)"), or a bracketed language code ("[EN]",
     * "[EN/AR]"). Parenthesised codes stay: "The Office (US)" and "(UK)" are two shows.
     */
    private val TAIL = Regex(
        """(?:[\s\-|:]+(?:$BARE)|\s*[(\[]\s*(?:$TAGS)(?:\s*[/+,|\- ]\s*(?:$TAGS))*\s*[)\]]|\s*\[\s*[A-Za-z]{2,3}(?:\s*[/+,|\-]\s*[A-Za-z]{2,3})*\s*])\s*$""",
        RegexOption.IGNORE_CASE,
    )

    private const val MAX_TAILS = 8
}

/** One title of a search (P33): the row a tap opens, and its other versions (never [primary]). */
data class TitleGroup(val primary: ChannelRow, val versions: List<ChannelRow>)
