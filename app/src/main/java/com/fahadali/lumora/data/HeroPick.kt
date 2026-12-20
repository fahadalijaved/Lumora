package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.ChannelEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ln

/**
 * The hero's order of the day (R1-10, P5): a weighted shuffle that is the same all day and
 * different tomorrow, so the hero shows fresh picks every morning but never reshuffles under the
 * user (HeroCarousel compares urls; a new order would restart it).
 *
 * Each title gets its own key from the date, the profile and its url alone ("Efraimidis-Spirakis"
 * sampling: key = -ln(u) / w, the smallest keys win). Because no key depends on the other titles,
 * a title arriving or leaving only ever moves itself: the rest of the day's picks stay put.
 * Better rated titles weigh more, so they are picked more often, without the hero always being
 * the same top ten.
 */
object HeroPick {
    /** How many titles the hero shows. */
    const val TAKE = 10

    /** The rating an unrated title counts as (a decent, ordinary one). */
    private const val UNRATED = 6.5

    private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val LEADING_NUMBER = Regex("""^\s*(\d+(?:[.,]\d+)?)""")

    /** Today as the shuffle knows it ("2026-10-25"), in the phone's own time zone. */
    fun day(nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String =
        DAY.format(Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate())

    /** A provider's rating as a number ("7.4", "7,4", "7.4/10"); null when there is none (0 counts as none). */
    fun rating(text: String?): Double? =
        text?.let { LEADING_NUMBER.find(it)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull() }?.takeIf { it > 0 }

    /** How much a title weighs: ((rating - 5) kept to 0.5..4) squared, an unrated one as 6.5. */
    fun weight(rating: String?): Double {
        val r = rating(rating) ?: UNRATED
        val w = (r - 5.0).coerceIn(0.5, 4.0)
        return w * w
    }

    /** A number in (0, 1) that only [day], [playlistId] and [url] decide. */
    fun unit(day: String, playlistId: Long, url: String): Double {
        val h = mix(fnv1a("$day|$playlistId|$url"))
        // The top 53 bits as a double, nudged off 0 (ln(0) is -infinity) and off 1.
        return ((h ushr 11).toDouble() + 0.5) / (1L shl 53).toDouble()
    }

    /** The title's key for [day]: the smaller, the earlier it is picked. */
    fun key(day: String, playlistId: Long, url: String, rating: String?): Double =
        -ln(unit(day, playlistId, url)) / weight(rating)

    /**
     * The day's picks from [items], at most [limit], one per url. [interleave]: alternate the kinds
     * (film, series, film...), starting with the kind of the day's best pick, so Home's hero isn't
     * all films before all series; a kind that runs out leaves the rest to the other.
     */
    fun <T> pick(
        items: List<T>,
        day: String,
        playlistId: Long,
        interleave: Boolean,
        limit: Int = TAKE,
        url: (T) -> String,
        rating: (T) -> String?,
        kind: (T) -> String,
    ): List<T> {
        if (limit <= 0 || items.isEmpty()) return emptyList()
        val ranked = items.distinctBy(url)
            .map { it to key(day, playlistId, url(it), rating(it)) }
            // Equal keys can't really happen; the url keeps the order total anyway.
            .sortedWith(compareBy<Pair<T, Double>> { it.second }.thenBy { url(it.first) })
            .map { it.first }
        if (!interleave) return ranked.take(limit)
        // Each kind's own queue, the kinds in the order of their best pick.
        val queues = LinkedHashMap<String, ArrayDeque<T>>()
        for (t in ranked) queues.getOrPut(kind(t)) { ArrayDeque() }.addLast(t)
        val out = ArrayList<T>(limit)
        while (out.size < limit && queues.values.any { it.isNotEmpty() }) {
            for (q in queues.values) {
                if (out.size >= limit) break
                q.removeFirstOrNull()?.let(out::add)
            }
        }
        return out
    }

    /** [pick] for catalog rows. */
    fun pick(
        items: List<ChannelEntity>,
        day: String,
        playlistId: Long,
        interleave: Boolean,
        limit: Int = TAKE,
    ): List<ChannelEntity> = pick(items, day, playlistId, interleave, limit, { it.url }, { it.rating }, { it.kind })

    /** 64-bit FNV-1a over the text's UTF-8 bytes: the same on every phone and every run. */
    private fun fnv1a(s: String): Long {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (b in s.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xff)
            h *= 0x100000001b3L
        }
        return h
    }

    /** SplitMix64's finaliser: FNV's low bits barely change between similar urls; this spreads them. */
    private fun mix(x: Long): Long {
        var z = x
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L // 0xbf58476d1ce4e5b9
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L // 0x94d049bb133111eb
        return z xor (z ushr 31)
    }
}
