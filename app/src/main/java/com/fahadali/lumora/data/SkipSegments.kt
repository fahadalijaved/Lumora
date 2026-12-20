package com.fahadali.lumora.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Where a title's intro, recap and credits are, from two community databases (public, no key):
 *  - AniSkip (api.aniskip.com) for anime ids ("kitsu:1234:5", "mal:5114:3", "anilist:21:1"), by
 *    MyAnimeList id and episode; Kitsu / AniList ids are mapped to MyAnimeList's through
 *    arm.haglund.dev. Anime ids ask AniSkip first (and only: they have no IMDb id to go by).
 *  - IntroDB (api.introdb.app, R1-03) for IMDb ids: an episode "tt0944947:1:1" (season 1 and up)
 *    by season and episode, a film "tt0372784" with is_movie. A film keeps only its credits and
 *    the scene after them: film intro / recap times come back junk.
 * Fetched in the background once something plays, never in the way of starting it, and kept per
 * title as JSON for a day (no database change). Only real answers are kept ("nothing known"
 * included); a failure (offline, a timeout, an error status) is asked again next time, and an
 * older copy stands in meanwhile. The TV's player can use the same (Round 2).
 */
class SkipSegments(http: OkHttpClient, private val dir: File) {

    /** [POST_CREDITS]: a scene after (or in) the credits, so they're worth sitting through. */
    enum class Type { INTRO, RECAP, CREDITS, POST_CREDITS }

    data class Segment(val type: Type, val startMs: Long, val endMs: Long)

    private val http = http.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()

    /**
     * The segments of the episode with Stremio id [id] ("kitsu:1234:5", "tt0944947:1:1");
     * [lengthMs] lets AniSkip pick the times made for this cut. Empty: none known.
     */
    suspend fun forEpisode(id: String, lengthMs: Long): List<Segment> = forTitle(id, lengthMs, movie = false)

    /**
     * The segments of [id], a Stremio video id: an episode ("tt0944947:1:1", "kitsu:1234:5"), or
     * with [movie] a film ("tt0372784"). [lengthMs] (0: not known) lets AniSkip pick the times made
     * for this cut, and drops times past the end ([fit]). Empty: none known (or not an id either
     * database knows).
     */
    suspend fun forTitle(id: String, lengthMs: Long, movie: Boolean = false): List<Segment> = withContext(Dispatchers.IO) {
        val parts = id.split(':')
        val anime = !movie && parts.size == 3 && parts[0] in ANIME_SOURCES
        val introDbAt = if (anime) null else introDbUrl(id, movie)
        if (!anime && introDbAt == null) return@withContext emptyList()
        val cache = File(dir, "${safe(id)}${if (movie) ".film" else ""}.json")
        val kept = if (cache.isFile) read(cache) else null
        if (kept != null && System.currentTimeMillis() - cache.lastModified() < KEEP_MS) return@withContext fit(kept, lengthMs)
        val found: List<Segment>? = if (anime) {
            val episode = parts[2].toIntOrNull() ?: return@withContext emptyList()
            malId(parts[0], parts[1])?.let { mal -> attempt { aniSkip(mal, episode, lengthMs) } }
        } else {
            introDb(introDbAt!!, movie)
        }
        // Not known right now (offline, an error): nothing is kept; yesterday's copy stands in.
        if (found == null) return@withContext fit(kept.orEmpty(), lengthMs)
        dir.mkdirs()
        try {
            cache.writeText(write(found))
        } catch (e: IOException) {
            // Kept next time, then.
        }
        fit(found, lengthMs)
    }

    /**
     * A show's MyAnimeList id (kept: it never changes). Null: no mapping, not an anime source, or
     * not known right now. Only a real answer is kept: a network error used to be saved as "no
     * mapping", which turned skips off for that anime for good.
     */
    private fun malId(source: String, show: String): Long? {
        if (source == "mal") return show.toLongOrNull()
        if (source != "kitsu" && source != "anilist") return null
        val file = File(dir, "map_${source}_${safe(show)}.txt")
        if (file.isFile) {
            val kept = try { file.readText().trim() } catch (e: IOException) { "" }
            kept.toLongOrNull()?.let { return it }
            // Known to have none: asked again after a while (and the old bug's files heal).
            if (System.currentTimeMillis() - file.lastModified() < NO_MAPPING_KEEP_MS) return null
        }
        val url = "https://arm.haglund.dev/api/v2/ids?source=$source&id=$show"
        val answer = attempt {
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return null
                JsonParser.parseString(r.body?.string().orEmpty()) as? JsonObject
            }
        } ?: return null
        val mal = answer.get("myanimelist")?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive
            ?.let { p -> if (p.isNumber) p.asLong else p.asString.toLongOrNull() }
        dir.mkdirs()
        // A real answer, "none" included (an empty file), so it isn't asked every episode.
        try {
            file.writeText(mal?.toString().orEmpty())
        } catch (e: IOException) {
            // Asked again next time.
        }
        return mal
    }

    private fun aniSkip(mal: Long, episode: Int, lengthMs: Long): List<Segment> {
        val types = listOf("op", "mixed-op", "recap", "ed", "mixed-ed").joinToString("&") { "types[]=$it" }
        val url = "https://api.aniskip.com/v2/skip-times/$mal/$episode?$types&episodeLength=${lengthMs / 1000}"
        return http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            // 404: nothing submitted for this episode (a real answer: kept as empty).
            if (r.code == 404) return emptyList()
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            parse(r.body?.string().orEmpty())
        }
    }

    /**
     * IntroDB's answer for [url], or null when there's no real one (offline, a timeout, an error
     * status): then nothing is kept. A server error gets one more try.
     */
    private suspend fun introDb(url: String, movie: Boolean): List<Segment>? {
        for (round in 0 until 2) {
            if (round > 0) delay(RETRY_AFTER_MS)
            val answer = try {
                http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
                    r.code to (if (r.isSuccessful) r.body?.string() else null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                return null
            }
            val (code, body) = answer
            if (code in 200..299) return body?.let { parseIntroDb(it, movie) }
            if (code < 500) return null
        }
        return null
    }

    companion object {
        /** A day: fresh submissions arrive for new episodes. */
        private const val KEEP_MS = 24 * 60 * 60 * 1000L
        /** "This anime has no MyAnimeList id" is believed for a week. */
        private const val NO_MAPPING_KEEP_MS = 7 * 24 * 60 * 60 * 1000L
        private const val RETRY_AFTER_MS = 600L
        /** A segment may run this far past the video's end (rounding, a slightly shorter cut). */
        private const val END_SLACK_MS = 3_000L
        private const val INTRODB = "https://api.introdb.app"
        private val ANIME_SOURCES = setOf("kitsu", "mal", "anilist")
        private val IMDB = Regex("^tt\\d{5,10}$")
        /** IntroDB's fields: a show's four, a film's two (its intro / recap times are junk). */
        private val SHOW_FIELDS = listOf("intro" to Type.INTRO, "recap" to Type.RECAP, "outro" to Type.CREDITS, "post_credits" to Type.POST_CREDITS)
        private val FILM_FIELDS = listOf("outro" to Type.CREDITS, "post_credits" to Type.POST_CREDITS)

        private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9._-]"), "_")

        /**
         * IntroDB's address for an IMDb episode ("tt…:S:E"; its seasons start at 1, so specials
         * aren't asked) or, with [movie], a film ("tt…"). Null for any other id.
         */
        internal fun introDbUrl(id: String, movie: Boolean): String? {
            val parts = id.split(':')
            val imdb = parts[0].takeIf { IMDB.matches(it) } ?: return null
            if (movie) return if (parts.size == 1) "$INTRODB/segments?imdb_id=$imdb&is_movie=true" else null
            if (parts.size != 3) return null
            val season = parts[1].toIntOrNull()?.takeIf { it >= 1 } ?: return null
            val episode = parts[2].toIntOrNull()?.takeIf { it >= 1 } ?: return null
            return "$INTRODB/segments?imdb_id=$imdb&season=$season&episode=$episode"
        }

        /**
         * IntroDB's answer: {"intro":{"start_ms":437000,"end_ms":531000,...},"recap":null,
         * "outro":{...},"post_credits":null,...}; a field is null when nothing is known. A film
         * ([movie]) keeps only its credits and the scene after them. Null: not an answer at all
         * (then it isn't kept); empty: nothing known (kept, like any answer).
         */
        internal fun parseIntroDb(body: String, movie: Boolean): List<Segment>? {
            val root = try {
                JsonParser.parseString(body) as? JsonObject
            } catch (e: RuntimeException) {
                null
            } ?: return null
            return (if (movie) FILM_FIELDS else SHOW_FIELDS).mapNotNull { (field, type) ->
                val o = root.get(field) as? JsonObject ?: return@mapNotNull null
                val start = millis(o, "start_ms", "start_sec") ?: return@mapNotNull null
                val end = millis(o, "end_ms", "end_sec") ?: return@mapNotNull null
                if (start < 0 || end <= start) null else Segment(type, start, end)
            }.sortedBy { it.startMs }
        }

        private fun millis(o: JsonObject, ms: String, seconds: String): Long? {
            fun number(name: String) = o.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
            number(ms)?.let { return it.toLong() }
            return number(seconds)?.let { (it * 1000).toLong() }
        }

        /**
         * The segments that fit a video [lengthMs] long (0: not known, all of them). Times are for
         * one cut: a segment starting past this one's end, or running well over it, is for another
         * and goes; one running a moment over ends with the video.
         */
        fun fit(segments: List<Segment>, lengthMs: Long): List<Segment> {
            if (lengthMs <= 0) return segments
            return segments.mapNotNull { s ->
                when {
                    s.startMs >= lengthMs || s.endMs > lengthMs + END_SLACK_MS -> null
                    s.endMs > lengthMs -> s.copy(endMs = lengthMs)
                    else -> s
                }
            }
        }

        /** AniSkip's answer: {"found":true,"results":[{"interval":{"startTime":..,"endTime":..},"skipType":"op"}]}. */
        internal fun parse(body: String): List<Segment> {
            val root = runCatching { JsonParser.parseString(body) as? JsonObject }.getOrNull() ?: return emptyList()
            if (root.get("found")?.takeIf { it.isJsonPrimitive }?.asBoolean != true) return emptyList()
            val results = root.get("results") as? JsonArray ?: return emptyList()
            return results.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val interval = o.get("interval") as? JsonObject ?: return@mapNotNull null
                val type = when (o.get("skipType")?.asString) {
                    "op", "mixed-op" -> Type.INTRO
                    "recap" -> Type.RECAP
                    "ed", "mixed-ed" -> Type.CREDITS
                    else -> return@mapNotNull null
                }
                val start = (interval.get("startTime")?.asDouble ?: return@mapNotNull null) * 1000
                val end = (interval.get("endTime")?.asDouble ?: return@mapNotNull null) * 1000
                if (end <= start) null else Segment(type, start.toLong(), end.toLong())
            }.sortedBy { it.startMs }
        }

        /** A kept answer, or null when the file can't be read back (then it's asked again). */
        private fun read(file: File): List<Segment>? = try {
            read(file.readText())
        } catch (e: Exception) {
            null
        }

        private fun read(text: String): List<Segment> = (JsonParser.parseString(text) as JsonArray).map { e ->
            val o = e.asJsonObject
            Segment(Type.valueOf(o.get("type").asString), o.get("start").asLong, o.get("end").asLong)
        }

        private fun write(segments: List<Segment>): String = JsonArray().apply {
            segments.forEach { s -> add(JsonObject().apply { addProperty("type", s.type.name); addProperty("start", s.startMs); addProperty("end", s.endMs) }) }
        }.toString()
    }
}

/** A blocking call's result, or null when it failed (a cancellation still cancels). */
private inline fun <T> attempt(block: () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}
