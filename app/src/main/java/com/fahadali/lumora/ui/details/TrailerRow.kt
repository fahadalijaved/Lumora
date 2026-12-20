package com.fahadali.lumora.ui.details

import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.fetchText
import com.fahadali.lumora.ui.common.UrlLru
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import java.net.URLEncoder

// Trailers on the title page (P21): the row itself is Compose ([TrailerRowView]); these are its
// rules: YouTube's thumbnails and titles, and what a card says.

/**
 * Trailer titles from YouTube's keyless oEmbed ("Official Teaser"), for the session: only real
 * answers are kept (a removed video, a 404 or no network is simply asked again next time). Two at
 * a time. Only the public video id goes to YouTube, as with its thumbnails.
 */
/**
 * YouTube's own thumbnail of [id] (480 x 360, the 16:9 picture between letterbox bars that the
 * card's centre crop cuts off). Only the public id goes to YouTube; the video never plays here.
 */
internal fun thumbUrl(id: String): String = "https://i.ytimg.com/vi/${id.trim()}/hqdefault.jpg"

internal object TrailerTitles {
    private const val TIMEOUT_S = 6L
    private val known = UrlLru<String>(256)
    private val gate = Semaphore(2)

    fun known(id: String): String? = known[id]

    suspend fun fetch(http: OkHttpClient, id: String): String? {
        known[id]?.let { return it }
        return gate.withPermit {
            known[id]?.let { return@withPermit it }
            val answer = try {
                http.fetchText(oembedUrl(id), TIMEOUT_S)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withPermit null
            }
            if (answer.code != 200) return@withPermit null
            val title = TrailerLabels.parseOembed(answer.body) ?: return@withPermit null
            known[id] = title
            title
        }
    }

    fun oembedUrl(id: String): String =
        "https://www.youtube.com/oembed?url=" + URLEncoder.encode("https://www.youtube.com/watch?v=" + id.trim(), "UTF-8") + "&format=json"
}

/** What a trailer card says. Pure (unit-tested). */
internal object TrailerLabels {

    private val SPACES = Regex("\\s+")
    private const val SEPARATORS = "-|:–—·/"

    /** oEmbed's "title", or null when the answer has none. */
    fun parseOembed(body: String?): String? {
        if (body.isNullOrBlank()) return null
        return try {
            (JsonParser.parseString(body) as? JsonObject)?.get("title")
                ?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * A YouTube title made a card label: the film's own name (and a "(2010)" after it) taken off its
     * front or its end, with the separator ("Dune: Part Two | Official Trailer 3" -> "Official
     * Trailer 3"). Only when the rest starts with a letter: "Dune 2 Official Trailer" stays whole.
     * Null: nothing left ("Inception" on Inception's page), or nothing given.
     */
    fun clean(ytTitle: String?, filmTitle: String?): String? {
        var t = ytTitle?.let(Stremio::decodeEntities)?.replace(SPACES, " ")?.trim() ?: return null
        val film = filmTitle?.replace(SPACES, " ")?.trim()?.takeIf { it.isNotEmpty() }
        if (film != null) {
            val f = Regex.escape(film)
            val year = """(?:\s*\((?:19|20)\d{2}\))?"""
            val front = Regex("""^\s*$f$year(?:\s*[$SEPARATORS]+\s*|\s+(?=\p{L}))""", RegexOption.IGNORE_CASE)
            val back = Regex("""\s*[$SEPARATORS]+\s*$f$year\s*$""", RegexOption.IGNORE_CASE)
            t = back.replace(front.replace(t, ""), "")
            if (t.equals(film, ignoreCase = true)) t = ""
        }
        t = t.trim().trim(*SEPARATORS.toCharArray()).trim()
        return t.ifEmpty { null }
    }
}

/** The page side the person rows' poster width counts (One UI's own 24dp; PersonRows.tileWidthDp). */
internal object RowEdges {
    const val PAGE_SIDE_DP = 24
}
