package com.fahadali.lumora.player

import java.util.Locale

/** The bubble's words (R2-08, P60). Pure: unit-tested. */
object ScrubText {
    /** "1:12:40", "05:09" (the player's own labels' style); "--:--" for no time. */
    fun clock(ms: Long): String {
        if (ms < 0) return "--:--"
        val s = ms / 1000
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }

    /** How far a drag goes: "+2:15", "−0:40", "+1:02:03"; "0:00" for none. */
    fun jump(deltaMs: Long): String {
        val s = kotlin.math.abs(deltaMs) / 1000
        val body = if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
        return when {
            s == 0L -> body
            deltaMs > 0 -> "+$body"
            else -> "−$body"
        }
    }

    /** Time left as the right-hand label shows it: "−38:12". */
    fun left(ms: Long): String = "−" + clock(ms.coerceAtLeast(0))

    /**
     * When it ends at this pace: [nowMs] plus what's left ([durationMs] − [positionMs]) at [speed].
     * Null when there's nothing to say (no length, or it's over).
     */
    fun endsAt(nowMs: Long, positionMs: Long, durationMs: Long, speed: Float): Long? =
        endsAtMs(nowMs, positionMs, durationMs, speed).takeIf { it >= 0 }

    /** [endsAt] without boxing (the player asks on every progress tick): -1 for nothing to say. */
    fun endsAtMs(nowMs: Long, positionMs: Long, durationMs: Long, speed: Float): Long {
        if (durationMs <= 0 || positionMs >= durationMs) return -1L
        val pace = if (speed > 0f) speed else 1f
        return nowMs + ((durationMs - positionMs.coerceAtLeast(0)) / pace).toLong()
    }

    /**
     * Whether the film at [url] may follow the finger ([LiveScrub]) as a link: a film's own file on the web. Not a playlist
     * of pieces (HLS, DASH), and not our own torrent server, where a look ahead would pull the download away from the player.
     */
    fun framesFrom(url: String): Boolean {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return false
        val host = url.substringAfter("://").substringBefore('/').substringAfterLast('@').substringBefore(':').lowercase()
        if (host == "localhost" || host.startsWith("127.") || host.startsWith("[")) return false
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return listOf(".m3u8", ".m3u", ".mpd", ".ism", "/manifest").none { path.endsWith(it) }
    }
}
