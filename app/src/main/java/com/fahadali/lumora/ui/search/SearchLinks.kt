package com.fahadali.lumora.ui.search

import com.fahadali.lumora.data.LinkParser
import com.fahadali.lumora.data.m3u.M3uEntry
import com.fahadali.lumora.data.stremio.Stremio

/**
 * A link pasted into Search (P36, R3-05): not something to search for. What it is decides the one
 * card the page shows instead of results ("Play this link", "Open title", "Install addon"), and a
 * link is never a query: SearchR2.isQuery says no, so no addon, guide or list is asked and nothing
 * lands in the recent searches (a debrid or Torrentio manifest carries its API key in its path,
 * and the recents live in the backed-up prefs). Pure, unit tested (SearchLinksTest).
 *
 * Checked in this order:
 *  1. an addon: a stremio:// link with a host, or any link whose path ends in manifest.json
 *     (Stremio.normalizeManifestUrl turns ANY http link into a manifest, so it can't tell);
 *  2. a title: an IMDb title link (any subdomain, a language segment, a trailing path or query), a
 *     bare IMDb id ("tt0111161"), or Stremio's own detail link (stremio:///detail/movie/tt...,
 *     web.stremio.com/#/detail/series/tt...), which would otherwise "play" a web page or fail
 *     to install;
 *  3. something to play: whatever [LinkParser] accepts (http, https, rtmp, rtsp, udp, rtp, with
 *     Kodi-style |User-Agent= suffixes, or a pasted M3U).
 * Magnets are none of these (LinkParser and the player don't take them): they search as text.
 */
internal object SearchLinks {

    sealed interface Link {
        /** An addon to install: the link as it was pasted (InstallAddonDialog normalises it). */
        data class Addon(val url: String) : Link
        /** A title by its IMDb id ("tt0111161", lower case); its type is asked of the addons. */
        data class Title(val imdbId: String) : Link
        /** Links to play, as the player's pasted-links list (PlayerActivity.linksIntent). */
        data class Play(val entries: List<M3uEntry>) : Link
    }

    /** The last question and its answer: Search asks about the same text many times per change. */
    @Volatile private var memo: Pair<String, Link?>? = null

    /** What [q] is when it is a link; null: plain text to search for. */
    fun of(q: String): Link? {
        memo?.let { (k, v) -> if (k == q) return v }
        val answer = parse(q)
        memo = q to answer
        return answer
    }

    private fun parse(q: String): Link? {
        val t = q.trim()
        if (t.length < MIN_LENGTH) return null
        addonOf(t)?.let { return it }
        titleOf(t)?.let { return it }
        // Nothing plays without a scheme, and plain words never reach the parser (this runs on
        // every change of the field).
        if (!t.contains("://")) return null
        val entries = try {
            LinkParser.parse(t)
        } catch (e: Exception) {
            // A malformed paste is just text.
            emptyList()
        }
        return entries.takeIf { it.isNotEmpty() }?.let { Link.Play(it) }
    }

    private fun addonOf(t: String): Link.Addon? {
        if (t.any { it.isWhitespace() }) return null
        if (t.startsWith(STREMIO_SCHEME, ignoreCase = true)) {
            // stremio:///detail/... is Stremio's own page link (no host): a title, not an addon.
            return if (host(t) != null) Link.Addon(t) else null
        }
        val scheme = t.substringBefore("://", "").lowercase()
        if (scheme.isNotEmpty() && scheme != "http" && scheme != "https") return null
        val path = t.substringBefore('#').substringBefore('?')
        if (!path.endsWith(MANIFEST, ignoreCase = true)) return null
        // Without a scheme it still has to start with a host ("torrentio.strem.fun/manifest.json").
        val rest = if (scheme.isEmpty()) path else path.substringAfter("://")
        if (rest.indexOf('/') <= 0) return null
        val hostPart = rest.substringBefore('/')
        val looksLikeHost = hostPart.contains('.') || hostPart.contains(':') || hostPart.equals("localhost", ignoreCase = true)
        return if (looksLikeHost) Link.Addon(t) else null
    }

    private fun titleOf(t: String): Link.Title? {
        BARE_IMDB.matchEntire(t)?.let { return Link.Title(it.value.lowercase()) }
        IMDB_LINK.matchEntire(t)?.let { return Link.Title(it.groupValues[1].lowercase()) }
        STREMIO_DETAIL.matchEntire(t)?.let { return Link.Title(it.groupValues[1].lowercase()) }
        return null
    }

    /**
     * The host a link points at, for the card's second line: no scheme, credentials, port or
     * leading "www." ("https://user:pw@www.example.com:8080/x" -> "example.com"); null: none.
     */
    fun host(url: String): String? {
        val t = url.trim()
        val rest = if (t.contains("://")) t.substringAfter("://") else t
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore('|')
        val hostPort = authority.substringAfterLast('@')
        val h = if (hostPort.startsWith("[")) hostPort.substringBefore(']') + "]" else hostPort.substringBefore(':')
        return h.lowercase().removePrefix("www.").takeIf { it.isNotBlank() }
    }

    /**
     * What "Play this link" says under it: one link is its name and host ("channel9 · cdn.example.com",
     * the host alone when the name is the host); several are their hosts (at most two, then "…").
     */
    fun playDetail(entries: List<M3uEntry>): String? {
        if (entries.isEmpty()) return null
        if (entries.size == 1) {
            val e = entries[0]
            val h = host(e.url)
            val name = e.name.trim().takeIf { it.isNotEmpty() && !it.equals(h, ignoreCase = true) }
            return listOfNotNull(name, h).joinToString(" · ").ifEmpty { null }
        }
        val hosts = entries.mapNotNull { host(it.url) }.distinct()
        if (hosts.isEmpty()) return null
        return hosts.take(2).joinToString(", ") + if (hosts.size > 2) ", …" else ""
    }

    /**
     * Which type an IMDb id is, from what the addons answered when asked for it as a film and as a
     * series ([movieName] / [seriesName]: the metas' names, null or blank for no answer;
     * [seriesEpisodes]: the episodes the series answer lists). An id is one or the other; when an
     * addon answers both, the one with episodes is the series. Null: neither knows it.
     */
    fun titleType(movieName: String?, seriesName: String?, seriesEpisodes: Int): String? {
        val movie = !movieName.isNullOrBlank()
        val series = !seriesName.isNullOrBlank()
        return when {
            movie && series -> if (seriesEpisodes > 0) Stremio.TYPE_SERIES else Stremio.TYPE_MOVIE
            series -> Stremio.TYPE_SERIES
            movie -> Stremio.TYPE_MOVIE
            else -> null
        }
    }

    private const val MIN_LENGTH = 4
    private const val MANIFEST = "manifest.json"
    private const val STREMIO_SCHEME = "stremio://"

    /** "tt0111161" (IMDb ids have 7 digits or more). */
    private val BARE_IMDB = Regex("""tt\d{7,}""", RegexOption.IGNORE_CASE)

    /** imdb.com/title/tt0111161, m.imdb.com/de/title/tt0111161/?ref_=x, with or without https://. */
    private val IMDB_LINK = Regex(
        """(?:https?://)?(?:[a-z0-9-]+\.)*imdb\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?title/(tt\d{7,})(?:[/?#]\S*)?""",
        RegexOption.IGNORE_CASE,
    )

    /** Stremio's page for a title: stremio:///detail/movie/tt..., web.stremio.com/#/detail/series/tt.../.... */
    private val STREMIO_DETAIL = Regex(
        """(?:stremio:///|(?:https?://)?(?:[a-z0-9-]+\.)*stremio\.com/#/)detail/(?:movie|series)/(tt\d{7,})(?:[/?#]\S*)?""",
        RegexOption.IGNORE_CASE,
    )
}
