package com.fahadali.lumora.data.epg

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import kotlin.math.abs

/**
 * Events now (Live TV): the same match or show on several channels at once (a sports evening on a
 * big line: the same game on 7 feeds in 4 languages), from the guide. Titles are normalised (LIVE /
 * Live: / (R) / league prefixes off, "vs" / "v" / "-" made one) and clustered by title and a start
 * within 15 minutes; only real titles on two or more channels count.
 */
object EventClusters {

    data class Event(
        val title: String,
        val startMs: Long,
        val endMs: Long,
        /** Its channels, best first (the audio language wanted, then picture quality). */
        val feeds: List<ChannelEntity>,
    )

    private val PREFIX = Regex("""^\s*(\(r\)|\[r]|live\s*[:\-|]|live\b|\[live]|\(live\))\s*""", RegexOption.IGNORE_CASE)
    private val SUFFIX = Regex("""\s*(\(r\)|\[r]|\(live\)|\[live]|\(hd\)|\(new\))\s*$""", RegexOption.IGNORE_CASE)
    private val VERSUS = Regex("""\s+(vs\.?|v\.?|-|–|x)\s+""", RegexOption.IGNORE_CASE)
    private val PLACEHOLDER = Regex("""^(live event|live|no information|no info|tba|tbc|to be announced|n/?a|programme|program|event)\b""", RegexOption.IGNORE_CASE)

    /** "LIVE: Premier League: Arsenal vs Chelsea (R)" → "arsenal v chelsea". */
    fun normalise(title: String): String {
        var t = title.trim()
        repeat(3) { t = PREFIX.replace(t, "") }
        t = SUFFIX.replace(t, "")
        // A league / competition before the teams ("Premier League: Arsenal v Chelsea").
        if (':' in t && VERSUS.containsMatchIn(t.substringAfter(':'))) t = t.substringAfter(':')
        t = VERSUS.replace(t, " v ")
        return t.lowercase().replace(Regex("""\s+"""), " ").trim()
    }

    /**
     * The events in [programmes] (of the channels in [byKey], by guide key) around [now]; at most
     * [max], those on most channels first. [preferLanguage]: feeds in it first.
     */
    fun cluster(
        programmes: List<ProgrammeEntity>,
        byKey: Map<String, List<ChannelEntity>>,
        now: Long,
        preferLanguage: String?,
        max: Int = 6,
    ): List<Event> {
        // (Placeholders judged after the LIVE: prefix is off: "LIVE: Arsenal v Chelsea" is real, "Live Event" isn't.)
        val groups = programmes.filter { p -> p.endMs > now }
            .groupBy { normalise(it.title) }
            .filterKeys { it.length >= 4 && !PLACEHOLDER.containsMatchIn(it) }
        val events = ArrayList<Event>()
        for ((_, list) in groups) {
            // Within one title, starts more than 15 minutes apart are different airings.
            val sorted = list.sortedBy { it.startMs }
            var bucket = ArrayList<ProgrammeEntity>()
            fun flush() {
                val feeds = bucket.flatMap { byKey[it.channelKey].orEmpty() }.distinctBy { it.id }
                if (feeds.size >= 2) {
                    events += Event(
                        title = bucket.groupingBy { it.title.trim() }.eachCount().maxByOrNull { it.value }?.key ?: bucket.first().title,
                        startMs = bucket.minOf { it.startMs },
                        endMs = bucket.maxOf { it.endMs },
                        feeds = rankFeeds(feeds, preferLanguage),
                    )
                }
                bucket = ArrayList()
            }
            for (p in sorted) {
                if (bucket.isNotEmpty() && abs(p.startMs - bucket.first().startMs) > WINDOW_MS) flush()
                bucket += p
            }
            if (bucket.isNotEmpty()) flush()
        }
        // On now before later; then the most feeds.
        return events.sortedWith(compareBy<Event>({ if (it.startMs <= now) 0 else 1 }, { -it.feeds.size }, { it.startMs })).take(max)
    }

    /** The language wanted first (a "EN:" / "|EN|" / "UK " prefix), then 4K / FHD / HD before the rest. */
    fun rankFeeds(feeds: List<ChannelEntity>, preferLanguage: String?): List<ChannelEntity> {
        val tokens = languageTokens(preferLanguage)
        fun lang(c: ChannelEntity): Int {
            val head = c.name.trim().uppercase().split(Regex("""[\s:|\-\[\]()]+""")).filter { it.isNotEmpty() }.take(2)
            return if (tokens.isNotEmpty() && head.any { it in tokens }) 0 else 1
        }
        fun quality(c: ChannelEntity): Int {
            val n = c.name.uppercase()
            return when {
                "4K" in n || "UHD" in n -> 0
                "FHD" in n || "1080" in n -> 1
                Regex("""\bHD\b""").containsMatchIn(n) -> 2
                else -> 3
            }
        }
        return feeds.sortedWith(compareBy({ lang(it) }, { quality(it) }, { it.position }))
    }

    private fun languageTokens(lang: String?): Set<String> = when (lang?.lowercase()?.take(2)) {
        null, "" -> emptySet()
        "en" -> setOf("EN", "ENG", "UK", "US", "GB")
        "ar" -> setOf("AR", "ARA", "ARAB", "ARABIC")
        "es" -> setOf("ES", "ESP", "SPA", "SPAIN")
        "fr" -> setOf("FR", "FRA", "FRE", "FRANCE")
        "de" -> setOf("DE", "GER", "DEU", "GERMANY")
        "it" -> setOf("IT", "ITA", "ITALY")
        "pt" -> setOf("PT", "POR", "BR")
        "tr" -> setOf("TR", "TUR", "TURKEY")
        "ur" -> setOf("UR", "URDU", "PK")
        "hi" -> setOf("HI", "HIN", "IN", "INDIA")
        else -> setOf(lang.uppercase().take(2))
    }

    private const val WINDOW_MS = 15 * 60 * 1000L
}
