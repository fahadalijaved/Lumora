package com.fahadali.lumora.data

import com.fahadali.lumora.data.m3u.M3uEntry
import com.fahadali.lumora.data.m3u.M3uParser
import java.io.StringReader

/**
 * Turns pasted text into playable entries. Accepts:
 *  - a single link, or several, one per line;
 *  - "Name" on one line and its link on the next (blank lines and headings are fine);
 *  - Kodi / player suffixes: `url|User-Agent=..&Referer=..&drmScheme=clearkey&drmLicense=kid:key`;
 *  - a whole pasted M3U (#EXTINF / #KODIPROP lines).
 * Anything that isn't a link is used as the name of the next link.
 */
object LinkParser {
    private val LINK = Regex("^(https?|rtmp|rtsp|udp|rtp)://\\S+", RegexOption.IGNORE_CASE)

    fun parse(text: String): List<M3uEntry> {
        val lines = text.lines().map { it.trim() }
        if (lines.any { it.startsWith("#EXTINF", ignoreCase = true) }) return parseM3u(text)
        val m3u = StringBuilder("#EXTM3U\n")
        var pendingName: String? = null
        var count = 0
        for (line in lines) {
            if (line.isEmpty()) continue
            if (LINK.containsMatchIn(line)) {
                val start = LINK.find(line)!!.range.first
                val before = line.substring(0, start).trim().trimEnd(':', '-', '–').trim()
                val name = before.ifEmpty { pendingName } ?: nameFromUrl(line.substring(start))
                m3u.append("#EXTINF:-1,").append(name.replace(",", " ")).append('\n')
                m3u.append(line.substring(start)).append('\n')
                pendingName = null
                count++
            } else {
                pendingName = line
            }
        }
        return if (count == 0) emptyList() else parseM3u(m3u.toString())
    }

    private fun parseM3u(text: String): List<M3uEntry> {
        val out = ArrayList<M3uEntry>()
        val cursor = M3uParser().open(StringReader(text).buffered()) {}
        while (true) out += cursor.next() ?: break
        return out
    }

    private fun nameFromUrl(url: String): String {
        val path = url.substringBefore('|').substringBefore('?').trimEnd('/')
        val host = url.substringAfter("://").substringBefore('/').substringBefore('|')
        // Last meaningful path segment, skipping generic manifest names ("index.m3u8", "manifest.mpd").
        return path.substringAfter("://").split('/').drop(1)
            .map { it.substringBeforeLast('.') }
            .lastOrNull { it.length > 1 && it.lowercase() !in GENERIC }
            ?: host
    }

    private val GENERIC = setOf("index", "master", "manifest", "playlist", "chunklist", "stream", "live", "mono", "video")
}
