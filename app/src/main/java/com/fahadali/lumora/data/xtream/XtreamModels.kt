package com.fahadali.lumora.data.xtream

import com.fahadali.lumora.data.db.Kind
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.Reader
import java.util.Base64

data class XtreamAccount(
    val authenticated: Boolean,
    val message: String?,
    val status: String?,
    /** epoch millis, null = never expires */
    val expiresAt: Long?,
    val maxConnections: Int?,
    val activeConnections: Int?,
    val allowedOutputs: List<String>,
    val serverTimezone: String? = null,
)

data class XtreamStream(
    val kind: String,
    val id: Long,
    val name: String,
    val icon: String?,
    val categoryId: String?,
    val epgChannelId: String?,
    val containerExt: String?,
    val rating: String?,
    val tvArchiveDays: Int?,
    /** epoch millis */
    val addedAt: Long? = null,
    // R3-02 (B5): what some panels' lists already say about a title (get_series items nearly
    // always, get_vod_streams items on newer panels). Kept as facts after a refresh.
    val plot: String? = null,
    val genre: String? = null,
    val releaseDate: String? = null,
    val cast: String? = null,
    val director: String? = null,
    /** "01:52:00", or a series' episode_run_time in minutes ("45"). */
    val duration: String? = null,
    val year: String? = null,
) {
    /** The item says something worth keeping beyond its row (its rating alone is on the row already). */
    val hasFacts: Boolean
        get() = plot != null || genre != null || releaseDate != null || cast != null ||
            director != null || duration != null || year != null
}

data class VodInfo(
    val name: String?,
    val poster: String?,
    val backdrop: String?,
    val plot: String?,
    val cast: String?,
    val director: String?,
    val genre: String?,
    val releaseDate: String?,
    val duration: String?,
    val rating: String?,
    val containerExt: String?,
    /** About card: where it's from, its age rating, and the file's picture ("1080p · H.264"). */
    val country: String? = null,
    val ageRating: String? = null,
    val video: String? = null,
    /** The provider's trailer, as an 11-character YouTube id (info.youtube_trailer); null: none. */
    val trailer: String? = null,
)

data class Episode(
    val id: Long,
    val season: Int,
    val number: Int,
    val title: String,
    val containerExt: String,
    val image: String?,
    val plot: String?,
    val durationSecs: Long?,
    /** When it aired / airs (epoch ms); null: not known. */
    val airDate: Long? = null,
)

data class SeriesInfo(
    val name: String?,
    val poster: String?,
    val backdrop: String?,
    val plot: String?,
    val cast: String?,
    val director: String?,
    val genre: String?,
    val releaseDate: String?,
    val rating: String?,
    /** Season number -> episodes, seasons sorted ascending. */
    val episodes: Map<Int, List<Episode>>,
    val country: String? = null,
    val ageRating: String? = null,
    /** The provider's trailer, as an 11-character YouTube id (info.youtube_trailer); null: none. */
    val trailer: String? = null,
)

data class EpgEntry(
    val title: String,
    val description: String?,
    val startMs: Long,
    val endMs: Long,
    /** Catch-up recording exists on the server. */
    val hasArchive: Boolean = false,
)

/**
 * Pure parsing for Xtream `player_api.php` responses. Panels disagree on types
 * (numbers as strings, `[]` instead of `{}`, nulls everywhere), so every accessor is lenient.
 */
object XtreamParser {

    fun parseAccount(root: JsonElement): XtreamAccount {
        val user = root.obj()?.obj("user_info")
        return XtreamAccount(
            authenticated = user?.str("auth") == "1",
            message = user?.str("message") ?: root.obj()?.str("message"),
            status = user?.str("status"),
            expiresAt = user?.long("exp_date")?.takeIf { it > 0 }?.times(1000),
            maxConnections = user?.long("max_connections")?.toInt(),
            activeConnections = user?.long("active_cons")?.toInt(),
            allowedOutputs = user?.get("allowed_output_formats")?.arr()
                ?.mapNotNull { it.prim() } ?: emptyList(),
            serverTimezone = root.obj()?.obj("server_info")?.str("timezone"),
        )
    }

    /** category_id -> category_name, in server order. */
    fun parseCategories(reader: Reader): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        val root = JsonParser.parseReader(reader)
        root.arr()?.forEach { el ->
            val o = el.obj() ?: return@forEach
            val id = o.str("category_id") ?: return@forEach
            out[id] = o.str("category_name") ?: id
        }
        return out
    }

    /** Streams one array element at a time; get_vod_streams can be 100k+ items. */
    class StreamCursor(reader: Reader, private val kind: String) {
        private val json = JsonReader(reader).apply { isLenient = true }
        private var started = false

        fun next(): XtreamStream? {
            if (!started) {
                started = true
                if (json.peek() != JsonToken.BEGIN_ARRAY) return null // e.g. {} or error object
                json.beginArray()
            }
            while (json.hasNext()) {
                val o = JsonParser.parseReader(json).obj() ?: continue
                parseStream(o, kind)?.let { return it }
            }
            return null
        }
    }

    fun parseStream(o: JsonObject, kind: String): XtreamStream? {
        val id = (if (kind == Kind.SERIES) o.long("series_id") else o.long("stream_id")) ?: return null
        return XtreamStream(
            kind = kind,
            id = id,
            name = o.str("name") ?: o.str("title") ?: id.toString(),
            icon = o.str("stream_icon") ?: o.str("cover"),
            categoryId = o.str("category_id"),
            epgChannelId = o.str("epg_channel_id"),
            containerExt = o.str("container_extension"),
            rating = o.str("rating")?.takeUnless { it == "0" || it == "0.0" },
            tvArchiveDays = if (o.str("tv_archive") == "1") o.long("tv_archive_duration")?.toInt() else null,
            addedAt = (o.long("added") ?: o.long("last_modified"))?.takeIf { it > 0 }?.times(1000),
            plot = o.fact("plot") ?: o.fact("description"),
            genre = o.fact("genre"),
            releaseDate = o.fact("releaseDate") ?: o.fact("release_date") ?: o.fact("releasedate"),
            cast = o.fact("cast") ?: o.fact("actors"),
            director = o.fact("director"),
            duration = o.fact("episode_run_time") ?: o.fact("duration"),
            year = o.fact("year"),
        )
    }

    /** A list item's text field; panels fill missing ones with "", "0", "N/A" or "null". */
    private fun JsonObject.fact(key: String): String? =
        str(key)?.takeUnless { it == "0" || it.equals("N/A", ignoreCase = true) || it.equals("null", ignoreCase = true) }

    fun parseVodInfo(root: JsonElement): VodInfo {
        val info = root.obj()?.obj("info")
        val data = root.obj()?.obj("movie_data")
        return VodInfo(
            name = info?.str("name") ?: data?.str("name"),
            poster = info?.str("movie_image") ?: info?.str("cover_big"),
            backdrop = info?.firstString("backdrop_path"),
            plot = info?.str("plot") ?: info?.str("description"),
            cast = info?.str("cast") ?: info?.str("actors"),
            director = info?.str("director"),
            genre = info?.str("genre"),
            releaseDate = info?.str("releasedate") ?: info?.str("release_date"),
            duration = info?.str("duration"),
            rating = info?.str("rating"),
            containerExt = data?.str("container_extension"),
            country = info?.str("country"),
            ageRating = info?.ageRating(),
            video = videoLabel(info?.obj("video")),
            trailer = info?.trailer(),
        )
    }

    /** Xtream-UI's info.youtube_trailer (some panels: info.trailer) as a YouTube id. */
    private fun JsonObject.trailer(): String? = youtubeId(str("youtube_trailer")) ?: youtubeId(str("trailer"))

    private val YOUTUBE_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val YOUTUBE_IN_URL = Regex(
        """(?:[?&]v=|youtu\.be/|/embed/|/shorts/|/live/|/v/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])""",
    )

    /**
     * A provider's trailer field as an 11-character YouTube id: a bare id, a watch URL's v=,
     * youtu.be/<id>, /embed/<id> (and /shorts/, /live/, /v/). Blank, "0", or anything else
     * (a search link, a broken id, a word like "unavailable"): null, so no Trailer action that
     * opens nothing.
     */
    fun youtubeId(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty() || s == "0") return null
        // Eleven lower-case letters is a word a panel put there, not an id.
        if (YOUTUBE_ID.matches(s)) return s.takeUnless { id -> id.all { it in 'a'..'z' } }
        if (!s.contains("youtu", ignoreCase = true)) return null
        return YOUTUBE_IN_URL.find(s)?.groupValues?.get(1)
    }

    /** Providers name it differently ("age", "mpaa_rating", "rating_mpaa", "certification"). */
    private fun JsonObject.ageRating(): String? =
        (str("age") ?: str("mpaa_rating") ?: str("rating_mpaa") ?: str("certification"))?.takeIf { it != "0" && it.isNotBlank() }

    /** "1080p · H.264" from the file's own video stream info. */
    private fun videoLabel(v: JsonObject?): String? {
        v ?: return null
        val h = v.long("height")?.toInt() ?: 0
        val res = when {
            h >= 2000 -> "4K"
            h >= 1000 -> "1080p"
            h >= 700 -> "720p"
            h > 0 -> "${h}p"
            else -> null
        }
        val codec = when (val c = v.str("codec_name")?.lowercase()) {
            null -> null
            "h264", "avc" -> "H.264"
            "hevc", "h265" -> "HEVC"
            else -> c.uppercase()
        }
        return listOfNotNull(res, codec).joinToString(" · ").ifEmpty { null }
    }

    fun parseSeriesInfo(root: JsonElement): SeriesInfo {
        val o = root.obj()
        val info = o?.obj("info")
        val episodes = sortedMapOf<Int, MutableList<Episode>>()
        // Usually {"1":[...], "2":[...]}, sometimes [[...],[...]].
        val raw = o?.get("episodes")
        val seasonArrays: List<JsonElement> = when {
            raw?.isJsonObject == true -> raw.asJsonObject.entrySet().map { it.value }
            raw?.isJsonArray == true -> raw.asJsonArray.toList()
            else -> emptyList()
        }
        seasonArrays.forEach { season ->
            season.arr()?.forEach { el ->
                val e = el.obj() ?: return@forEach
                val epInfo = e.obj("info")
                val id = e.long("id") ?: return@forEach
                val seasonNo = e.long("season")?.toInt() ?: 1
                episodes.getOrPut(seasonNo) { mutableListOf() } += Episode(
                    id = id,
                    season = seasonNo,
                    number = e.long("episode_num")?.toInt() ?: 0,
                    title = e.str("title") ?: "Episode ${e.str("episode_num").orEmpty()}",
                    containerExt = e.str("container_extension") ?: "mp4",
                    image = epInfo?.str("movie_image"),
                    plot = epInfo?.str("plot"),
                    durationSecs = epInfo?.long("duration_secs"),
                    airDate = com.fahadali.lumora.data.AirDates.parse(
                        epInfo?.str("air_date") ?: epInfo?.str("releasedate") ?: epInfo?.str("release_date"),
                    ),
                )
            }
        }
        return SeriesInfo(
            name = info?.str("name"),
            poster = info?.str("cover"),
            backdrop = info?.firstString("backdrop_path"),
            plot = info?.str("plot"),
            cast = info?.str("cast"),
            director = info?.str("director"),
            genre = info?.str("genre"),
            releaseDate = info?.str("releaseDate") ?: info?.str("release_date"),
            rating = info?.str("rating"),
            episodes = episodes.mapValues { (_, list) -> list.sortedBy { it.number } },
            country = info?.str("country"),
            ageRating = info?.ageRating(),
            trailer = info?.trailer(),
        )
    }

    fun parseShortEpg(root: JsonElement): List<EpgEntry> =
        root.obj()?.get("epg_listings")?.arr()?.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val start = o.long("start_timestamp") ?: return@mapNotNull null
            val end = o.long("stop_timestamp") ?: o.long("end_timestamp") ?: return@mapNotNull null
            EpgEntry(
                title = decodeB64(o.str("title")) ?: return@mapNotNull null,
                description = decodeB64(o.str("description")),
                startMs = start * 1000,
                endMs = end * 1000,
                hasArchive = o.str("has_archive") == "1",
            )
        }.orEmpty()

    /** Server error bodies look like {"message":"user not found"} or {"error":"…","message":"…"}. */
    fun errorMessage(body: String): String? = runCatching {
        val o = JsonParser.parseString(body).obj()
        o?.str("message") ?: o?.obj("user_info")?.str("message") ?: o?.str("error")
    }.getOrNull()

    private fun decodeB64(s: String?): String? {
        if (s.isNullOrBlank()) return null
        return runCatching { String(Base64.getMimeDecoder().decode(s), Charsets.UTF_8) }
            .getOrDefault(s).trim().ifEmpty { null }
    }

    // ── lenient JSON accessors ──
    private fun JsonElement.obj(): JsonObject? = if (isJsonObject) asJsonObject else null
    private fun JsonElement.arr(): JsonArray? = if (isJsonArray) asJsonArray else null
    private fun JsonElement.prim(): String? =
        if (isJsonPrimitive) asString.trim().ifEmpty { null } else null

    private fun JsonObject.obj(key: String): JsonObject? = get(key)?.obj()
    private fun JsonObject.str(key: String): String? = get(key)?.prim()
    private fun JsonObject.long(key: String): Long? =
        str(key)?.let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() }

    private fun JsonObject.firstString(key: String): String? {
        val v = get(key) ?: return null
        return v.prim() ?: v.arr()?.firstNotNullOfOrNull { it.prim() }
    }
}
