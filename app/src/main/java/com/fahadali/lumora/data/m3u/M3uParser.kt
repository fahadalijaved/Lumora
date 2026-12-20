package com.fahadali.lumora.data.m3u

import java.io.BufferedReader
import java.io.Reader
import java.net.URLDecoder

/** `#EXTM3U` header data. `epgUrls` comes from `url-tvg` / `x-tvg-url` (comma separated). */
data class M3uHeader(
    val attributes: Map<String, String>,
) {
    val epgUrls: List<String>
        get() = listOfNotNull(attributes["url-tvg"], attributes["x-tvg-url"])
            .flatMap { it.split(',') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
}

data class M3uEntry(
    val name: String,
    val url: String,
    val duration: Long = -1,
    val tvgId: String? = null,
    val tvgName: String? = null,
    val logo: String? = null,
    val group: String? = null,
    val userAgent: String? = null,
    val referrer: String? = null,
    /** Extra HTTP headers (Origin, Cookie, …), excluding User-Agent and Referer. */
    val headers: Map<String, String> = emptyMap(),
    val catchup: String? = null,
    val catchupSource: String? = null,
    val catchupDays: Int? = null,
    /** e.g. "clearkey", "com.widevine.alpha" (from #KODIPROP inputstream.adaptive.license_type). */
    val drmType: String? = null,
    /** License URL, or "kid:key[,kid:key]" hex pairs for ClearKey. */
    val drmKey: String? = null,
    /** "hls", "mpd", … from #KODIPROP inputstream.adaptive.manifest_type. */
    val manifestType: String? = null,
    val attributes: Map<String, String> = emptyMap(),
)

/**
 * Streaming M3U / M3U8 (extended) parser. Calls [onEntry] once per stream so
 * 100k-entry playlists never sit in memory as a list.
 *
 * Supports: #EXTM3U header attrs, #EXTINF attrs (quoted, single-quoted or bare,
 * commas inside quotes), #EXTGRP, #EXTVLCOPT http-user-agent / http-referrer /
 * http-origin, #KODIPROP license + stream headers, and Kodi-style
 * `url|User-Agent=x&Referer=y` header suffixes.
 */
class M3uParser {

    fun parse(
        reader: Reader,
        onHeader: (M3uHeader) -> Unit = {},
        onEntry: (M3uEntry) -> Unit,
    ) {
        val cursor = open(reader, onHeader)
        while (true) onEntry(cursor.next() ?: break)
    }

    /** Pull-style API, so callers can do suspending work (DB inserts) between entries. */
    fun open(reader: Reader, onHeader: (M3uHeader) -> Unit = {}): Cursor =
        Cursor(reader as? BufferedReader ?: BufferedReader(reader, 64 * 1024), onHeader)

    inner class Cursor internal constructor(
        private val br: BufferedReader,
        private val onHeader: (M3uHeader) -> Unit,
    ) {
        private val pending = Pending()
        private var first = true

        /** Next entry, or null at end of input. */
        fun next(): M3uEntry? {
            while (true) {
                var line = br.readLine() ?: return null
                if (first) {
                    line = line.removePrefix("﻿")
                    first = false
                }
                line = line.trim()
                if (line.isEmpty()) continue
                handleLine(line)?.let { return it }
            }
        }

        private fun handleLine(line: String): M3uEntry? {
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    onHeader(M3uHeader(parseAttributes(line, "#EXTM3U".length).attrs))
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    // No reset here: #KODIPROP / #EXTVLCOPT lines are often placed
                    // *before* #EXTINF. State is cleared after each URL instead.
                    parseExtInf(line, pending)
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    pending.extGrp = line.substringAfter(':').trim().ifEmpty { null }
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    parseVlcOpt(line.substringAfter(':'), pending)
                }
                line.startsWith("#KODIPROP:", ignoreCase = true) -> {
                    parseKodiProp(line.substringAfter(':'), pending)
                }
                line.startsWith("#") -> Unit // other directives / comments
                else -> {
                    val entry = pending.toEntry(line)
                    pending.reset()
                    return entry
                }
            }
            return null
        }
    }

    private class Pending {
        var duration = -1L
        var title: String? = null
        var attrs: Map<String, String> = emptyMap()
        var extGrp: String? = null
        var userAgent: String? = null
        var referrer: String? = null
        val headers = LinkedHashMap<String, String>()
        var drmType: String? = null
        var drmKey: String? = null
        var manifestType: String? = null

        fun reset() {
            duration = -1; title = null; attrs = emptyMap(); extGrp = null
            userAgent = null; referrer = null; headers.clear()
            drmType = null; drmKey = null; manifestType = null
        }

        fun toEntry(rawUrl: String): M3uEntry {
            // Kodi style: http://host/stream.m3u8|User-Agent=foo&Referer=bar
            var url = rawUrl
            val pipe = rawUrl.indexOf('|')
            if (pipe > 0) {
                url = rawUrl.substring(0, pipe)
                parseHeaderPairs(rawUrl.substring(pipe + 1)).forEach { (k, v) -> addHeader(k, v) }
            }
            attrs["user-agent"]?.let { if (userAgent == null) userAgent = it }
            attrs["http-user-agent"]?.let { if (userAgent == null) userAgent = it }
            attrs["referrer"]?.let { if (referrer == null) referrer = it }
            attrs["http-referrer"]?.let { if (referrer == null) referrer = it }

            val name = title?.takeIf { it.isNotBlank() }
                ?: attrs["tvg-name"]?.takeIf { it.isNotBlank() }
                ?: url.substringAfterLast('/').substringBefore('?').ifBlank { url }

            return M3uEntry(
                name = name,
                url = url,
                duration = duration,
                tvgId = attrs["tvg-id"]?.ifBlank { null },
                tvgName = attrs["tvg-name"]?.ifBlank { null },
                logo = (attrs["tvg-logo"] ?: attrs["logo"])?.ifBlank { null },
                group = (attrs["group-title"]?.ifBlank { null } ?: extGrp)?.trim(),
                userAgent = userAgent,
                referrer = referrer,
                headers = LinkedHashMap(headers),
                catchup = attrs["catchup"] ?: attrs["catchup-type"],
                catchupSource = attrs["catchup-source"],
                catchupDays = (attrs["catchup-days"] ?: attrs["timeshift"])?.toIntOrNull(),
                drmType = drmType,
                drmKey = drmKey,
                manifestType = manifestType,
                attributes = attrs,
            )
        }

        fun addHeader(key: String, value: String) {
            when (key.lowercase()) {
                "user-agent", "http-user-agent" -> userAgent = value
                "referer", "referrer", "http-referrer" -> referrer = value
                // Player-style suffixes: url|drmScheme=clearkey&drmLicense=kid:key
                "drmscheme", "drm_scheme", "drmtype", "license_type" -> drmType = value.lowercase()
                "drmlicense", "drm_license", "drmkey", "license_key" -> drmKey = value
                else -> headers[normalizeHeaderName(key)] = value
            }
        }
    }

    private fun parseExtInf(line: String, p: Pending) {
        var i = "#EXTINF:".length
        // Duration: up to first whitespace or comma.
        val start = i
        while (i < line.length && line[i] != ',' && !line[i].isWhitespace()) i++
        p.duration = line.substring(start, i).trim().toDoubleOrNull()?.toLong() ?: -1
        val parsed = parseAttributes(line, i)
        p.attrs = parsed.attrs
        p.title = parsed.titleStart?.let { line.substring(it).trim() }
    }

    private class AttrResult(val attrs: Map<String, String>, val titleStart: Int?)

    /**
     * Parses `key="value" key2=value2 ...` starting at [from]. Stops at the first
     * comma outside a quoted value; everything after it is the title.
     */
    private fun parseAttributes(line: String, from: Int): AttrResult {
        val attrs = LinkedHashMap<String, String>()
        var i = from
        val n = line.length
        while (i < n) {
            while (i < n && line[i].isWhitespace()) i++
            if (i >= n) break
            if (line[i] == ',') return AttrResult(attrs, i + 1)

            val keyStart = i
            while (i < n && line[i] != '=' && line[i] != ',' && !line[i].isWhitespace()) i++
            val key = line.substring(keyStart, i).lowercase()
            if (i >= n || line[i] != '=') {
                // Bare token with no value; skip it.
                continue
            }
            i++ // '='
            val value: String
            if (i < n && (line[i] == '"' || line[i] == '\'')) {
                val quote = line[i++]
                val vStart = i
                while (i < n && line[i] != quote) i++
                value = line.substring(vStart, i)
                if (i < n) i++ // closing quote
            } else {
                val vStart = i
                while (i < n && line[i] != ',' && !line[i].isWhitespace()) i++
                value = line.substring(vStart, i)
            }
            if (key.isNotEmpty()) attrs[key] = value.trim()
        }
        return AttrResult(attrs, null)
    }

    private fun parseVlcOpt(opt: String, p: Pending) {
        val key = opt.substringBefore('=').trim().lowercase()
        val value = opt.substringAfter('=', "").trim()
        if (value.isEmpty()) return
        when (key) {
            "http-user-agent" -> p.userAgent = value
            "http-referrer", "http-referer" -> p.referrer = value
            "http-origin" -> p.headers["Origin"] = value
            "http-cookie" -> p.headers["Cookie"] = value
        }
    }

    private fun parseKodiProp(prop: String, p: Pending) {
        val key = prop.substringBefore('=').trim().lowercase()
        val value = prop.substringAfter('=', "").trim()
        if (value.isEmpty()) return
        when (key) {
            "inputstream.adaptive.license_type" -> p.drmType = value.lowercase()
            "inputstream.adaptive.license_key" -> p.drmKey = value
            "inputstream.adaptive.manifest_type" -> p.manifestType = value.lowercase()
            "inputstream.adaptive.stream_headers", "inputstream.adaptive.common_headers" ->
                parseHeaderPairs(value).forEach { (k, v) -> p.addHeader(k, v) }
        }
    }

    companion object {
        internal fun parseHeaderPairs(s: String): List<Pair<String, String>> =
            s.split('&').mapNotNull { pair ->
                val eq = pair.indexOf('=')
                if (eq <= 0) return@mapNotNull null
                val k = decode(pair.substring(0, eq)).trim()
                val v = decode(pair.substring(eq + 1)).trim()
                if (k.isEmpty() || v.isEmpty()) null else k to v
            }

        private fun decode(s: String): String =
            try { URLDecoder.decode(s, "UTF-8") } catch (_: IllegalArgumentException) { s }

        private fun normalizeHeaderName(k: String): String =
            k.split('-').joinToString("-") { part -> part.lowercase().replaceFirstChar { it.uppercase() } }
    }
}
