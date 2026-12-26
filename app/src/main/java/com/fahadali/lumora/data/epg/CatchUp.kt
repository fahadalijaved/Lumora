package com.fahadali.lumora.data.epg

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.xtream.XtreamClient
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * A programme that has begun or is over, played from the provider's own recording. An Xtream channel says how many days it keeps;
 * an M3U channel says so too (catchup-days) and how its address is made (catchup, catchup-source: the attributes IPTV lists have
 * for it). Free of Android: CatchUpTest.
 */
internal object CatchUp {
    /** [ch] keeps what it sent at [startMs]. */
    fun possible(ch: ChannelEntity, startMs: Long, now: Long): Boolean {
        val days = ch.catchupDays ?: 0
        return days > 0 && startMs < now && now - startMs < days * DAY_MS && (ch.streamId != null || kindOf(ch) != null)
    }

    /** How far back [ch] goes from [now]; [now] itself when it keeps nothing. */
    fun since(ch: ChannelEntity, now: Long): Long =
        if (possible(ch, now - 1, now)) now - (ch.catchupDays ?: 0) * DAY_MS else now

    /** The recording's address, or null when [ch] has none. [client]: an Xtream playlist's. */
    fun url(ch: ChannelEntity, playlist: PlaylistEntity, client: XtreamClient?, startMs: Long, endMs: Long, now: Long): String? {
        if (!possible(ch, startMs, now)) return null
        val id = ch.streamId
        if (client != null && id != null) return client.timeshiftUrl(id, startMs, endMs, playlist.serverTimezone)
        val source = ch.catchupSource?.takeIf { it.isNotBlank() }
        return when (kindOf(ch)) {
            Kind.DEFAULT -> fill(source!!, startMs, endMs, now)
            Kind.APPEND -> ch.url + fill(source!!, startMs, endMs, now)
            Kind.SHIFT -> ch.url + (if ('?' in ch.url) "&" else "?") + "utc=${startMs / 1000}&lutc=${now / 1000}"
            Kind.FLUSSONIC -> flussonic(ch.url, startMs, endMs)
            null -> null
        }
    }

    private enum class Kind { DEFAULT, APPEND, SHIFT, FLUSSONIC }

    private fun kindOf(ch: ChannelEntity): Kind? {
        val source = !ch.catchupSource.isNullOrBlank()
        return when (ch.catchup?.trim()?.lowercase(Locale.ROOT)) {
            "append" -> Kind.APPEND.takeIf { source }
            "shift", "timeshift" -> Kind.SHIFT
            "flussonic", "flussonic-hls", "flussonic-ts", "fs" -> Kind.FLUSSONIC.takeIf { flussonic(ch.url, 0, 0) != null }
            // Only a number of days: the oldest way, the time asked for behind the channel's own address.
            null, "" -> if (source) Kind.DEFAULT else Kind.SHIFT
            else -> Kind.DEFAULT.takeIf { source }
        }
    }

    /** ".../mpegts?token" and ".../index.m3u8?token", as a Flussonic server names its recordings. */
    private fun flussonic(url: String, startMs: Long, endMs: Long): String? {
        val m = FLUSSONIC.matchEntire(url) ?: return null
        val (head, name, query) = m.destructured
        val from = startMs / 1000
        val length = (endMs - startMs) / 1000
        return when {
            name == "mpegts" -> "$head/timeshift_abs-$from.ts$query"
            name.endsWith(".m3u8") -> "$head/${name.removeSuffix(".m3u8")}-$from-$length.m3u8$query"
            else -> null
        }
    }

    /** The words between braces, with and without a dollar: {utc}, ${start}, {duration:60}, {Y}-{m}-{d}, ${start:YmdHMS}. */
    internal fun fill(template: String, startMs: Long, endMs: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val start = Instant.ofEpochMilli(startMs).atZone(zone)
        return WORD.replace(template) { m ->
            val name = m.groupValues[1]
            val how = m.groupValues[2]
            fun number(v: Long): String = (how.toLongOrNull()?.takeIf { it > 0 }?.let { v / it } ?: v).toString()
            fun moment(ms: Long): String = if (how.any(Char::isLetter)) letters(how, Instant.ofEpochMilli(ms).atZone(zone)) else number(ms / 1000)
            when (name) {
                "utc", "start" -> moment(startMs)
                "utcend", "end" -> moment(endMs)
                "lutc", "now", "timestamp" -> moment(now)
                "duration" -> number((endMs - startMs) / 1000)
                "offset" -> number((now - startMs) / 1000)
                "Y", "m", "d", "H", "M", "S" -> letters(name, start)
                // Somebody else's word: left as it is.
                else -> m.value
            }
        }
    }

    private fun letters(how: String, t: ZonedDateTime): String = buildString {
        for (c in how) when (c) {
            'Y' -> append(t.year)
            'm' -> two(t.monthValue)
            'd' -> two(t.dayOfMonth)
            'H' -> two(t.hour)
            'M' -> two(t.minute)
            'S' -> two(t.second)
            else -> append(c)
        }
    }

    private fun StringBuilder.two(n: Int) {
        if (n < 10) append('0')
        append(n)
    }

    const val DAY_MS = 24 * 3_600_000L
    private val WORD = Regex("""\$?\{(\w+)(?::([^}]*))?\}""")
    private val FLUSSONIC = Regex("""(https?://.+)/([^/?]+)(\?.*)?""")
}
