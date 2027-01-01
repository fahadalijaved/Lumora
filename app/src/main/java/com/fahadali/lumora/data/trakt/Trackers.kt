package com.fahadali.lumora.data.trakt

import com.fahadali.lumora.BuildConfig
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** A tracking service (Trakt, Simkl): link this phone by a code, mark what's finished, read history. */
interface Tracker {
    /** "trakt" / "simkl": the keys its tokens and switches are kept under. */
    val id: String
    /** This build has the service's app key (local.properties); without it the account row says so. */
    val configured: Boolean

    /** A code to enter on the service's site (Trakt's device flow, Simkl's PIN). */
    suspend fun startLink(): LinkCode

    /** The code was entered: the tokens. Null: not yet (ask again after [LinkCode.intervalS]). */
    suspend fun pollLink(code: LinkCode): Tokens?

    /** New tokens from the refresh token (null: this service's don't expire, or it failed). */
    suspend fun refresh(tokens: Tokens): Tokens?

    suspend fun userName(tokens: Tokens): String?

    /** [items] watched, now. */
    suspend fun markWatched(tokens: Tokens, items: List<Watched>)

    /** A film or a show ([film] false), by its IMDb id, rated 1 to 10; null: the rating is taken back. */
    suspend fun rate(tokens: Tokens, imdb: String, film: Boolean, rating: Int?)

    /** Everything the account has watched (films, and shows' episodes). */
    suspend fun history(tokens: Tokens): List<Watched>
}

data class LinkCode(val userCode: String, val url: String, val deviceCode: String, val intervalS: Int, val expiresAtMs: Long)

data class Tokens(val access: String, val refresh: String?, val expiresAtMs: Long?)

/** A film ([season] null) or an episode, by IMDb id (what Stremio's Cinemeta titles carry). */
data class Watched(val imdb: String, val season: Int? = null, val episode: Int? = null)

/** The service said no (denied, expired, a used code): words for the dialog. */
class TrackerException(message: String) : IOException(message)

private val JSON = "application/json".toMediaType()

/**
 * Trakt (api.trakt.tv): the device flow (a code to enter at trakt.tv/activate), /sync/history to
 * mark finished titles, /sync/watched to import what was watched.
 */
class TraktClient(private val http: OkHttpClient) : Tracker {
    override val id = "trakt"
    private val clientId = BuildConfig.TRAKT_CLIENT_ID
    private val secret = BuildConfig.TRAKT_CLIENT_SECRET
    override val configured get() = clientId.isNotBlank() && secret.isNotBlank()

    private fun request(path: String, tokens: Tokens? = null) = Request.Builder().url("https://api.trakt.tv$path")
        .header("Content-Type", "application/json")
        .header("trakt-api-version", "2")
        .header("trakt-api-key", clientId)
        .apply { tokens?.let { header("Authorization", "Bearer ${it.access}") } }

    private suspend fun call(req: Request): Pair<Int, String> = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { r -> r.code to r.body?.string().orEmpty() }
    }

    override suspend fun startLink(): LinkCode {
        val body = JsonObject().apply { addProperty("client_id", clientId) }.toString().toRequestBody(JSON)
        val (code, text) = call(request("/oauth/device/code").post(body).build())
        if (code != 200) throw IOException("HTTP $code")
        val o = JsonParser.parseString(text).asJsonObject
        return LinkCode(
            userCode = o.get("user_code").asString,
            url = o.get("verification_url")?.asString ?: "https://trakt.tv/activate",
            deviceCode = o.get("device_code").asString,
            intervalS = o.get("interval")?.asInt ?: 5,
            expiresAtMs = System.currentTimeMillis() + (o.get("expires_in")?.asLong ?: 600L) * 1000,
        )
    }

    override suspend fun pollLink(code: LinkCode): Tokens? {
        val body = JsonObject().apply {
            addProperty("code", code.deviceCode)
            addProperty("client_id", clientId)
            addProperty("client_secret", secret)
        }.toString().toRequestBody(JSON)
        val (status, text) = call(request("/oauth/device/token").post(body).build())
        return when (status) {
            200 -> tokensOf(JsonParser.parseString(text).asJsonObject)
            // Not entered yet / asked too fast: again later.
            400, 429 -> null
            404 -> throw TrackerException("That code isn't valid")
            409 -> throw TrackerException("That code was already used")
            410 -> throw TrackerException("The code ran out of time")
            418 -> throw TrackerException("Trakt said no")
            else -> throw IOException("HTTP $status")
        }
    }

    private fun tokensOf(o: JsonObject): Tokens {
        val created = o.get("created_at")?.asLong ?: (System.currentTimeMillis() / 1000)
        val expires = o.get("expires_in")?.asLong
        return Tokens(o.get("access_token").asString, o.get("refresh_token")?.asString, expires?.let { (created + it) * 1000 })
    }

    override suspend fun refresh(tokens: Tokens): Tokens? {
        val r = tokens.refresh ?: return null
        val body = JsonObject().apply {
            addProperty("refresh_token", r)
            addProperty("client_id", clientId)
            addProperty("client_secret", secret)
            addProperty("redirect_uri", "urn:ietf:wg:oauth:2.0:oob")
            addProperty("grant_type", "refresh_token")
        }.toString().toRequestBody(JSON)
        val (status, text) = call(request("/oauth/token").post(body).build())
        return if (status == 200) tokensOf(JsonParser.parseString(text).asJsonObject) else null
    }

    override suspend fun userName(tokens: Tokens): String? {
        val (status, text) = call(request("/users/settings", tokens).get().build())
        if (status != 200) return null
        return runCatching { JsonParser.parseString(text).asJsonObject.getAsJsonObject("user").get("username").asString }.getOrNull()
    }

    override suspend fun markWatched(tokens: Tokens, items: List<Watched>) {
        if (items.isEmpty()) return
        val (status, _) = call(request("/sync/history", tokens).post(historyBody(items).toString().toRequestBody(JSON)).build())
        if (status !in 200..299) throw IOException("HTTP $status")
    }

    override suspend fun rate(tokens: Tokens, imdb: String, film: Boolean, rating: Int?) {
        val path = if (rating == null) "/sync/ratings/remove" else "/sync/ratings"
        val (status, _) = call(request(path, tokens).post(ratingBody(imdb, film, rating).toString().toRequestBody(JSON)).build())
        if (status !in 200..299) throw IOException("HTTP $status")
    }

    override suspend fun history(tokens: Tokens): List<Watched> {
        val out = ArrayList<Watched>()
        val (m, movies) = call(request("/sync/watched/movies", tokens).get().build())
        if (m == 200) JsonParser.parseString(movies).asJsonArray.forEach { e ->
            e.asJsonObject.getAsJsonObject("movie")?.imdb()?.let { out += Watched(it) }
        }
        val (s, shows) = call(request("/sync/watched/shows", tokens).get().build())
        if (s == 200) JsonParser.parseString(shows).asJsonArray.forEach { e ->
            val o = e.asJsonObject
            val imdb = o.getAsJsonObject("show")?.imdb() ?: return@forEach
            (o.get("seasons") as? JsonArray)?.forEach { season ->
                val n = season.asJsonObject.get("number").asInt
                (season.asJsonObject.get("episodes") as? JsonArray)?.forEach { ep -> out += Watched(imdb, n, ep.asJsonObject.get("number").asInt) }
            }
        }
        return out
    }
}

/**
 * Simkl (api.simkl.com): the PIN flow (a code to enter at simkl.com/pin), /sync/history to mark
 * finished titles, /sync/all-items to import what was watched.
 */
class SimklClient(private val http: OkHttpClient) : Tracker {
    override val id = "simkl"
    private val clientId = BuildConfig.SIMKL_CLIENT_ID
    override val configured get() = clientId.isNotBlank()

    private fun request(path: String, tokens: Tokens? = null) = Request.Builder().url("https://api.simkl.com$path")
        .header("Content-Type", "application/json")
        .header("simkl-api-key", clientId)
        .apply { tokens?.let { header("Authorization", "Bearer ${it.access}") } }

    private suspend fun call(req: Request): Pair<Int, String> = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { r -> r.code to r.body?.string().orEmpty() }
    }

    override suspend fun startLink(): LinkCode {
        val (status, text) = call(request("/oauth/pin?client_id=$clientId").get().build())
        if (status != 200) throw IOException("HTTP $status")
        val o = JsonParser.parseString(text).asJsonObject
        val user = o.get("user_code").asString
        return LinkCode(
            userCode = user,
            url = o.get("verification_url")?.asString ?: "https://simkl.com/pin",
            deviceCode = o.get("device_code")?.asString ?: user,
            intervalS = o.get("interval")?.asInt ?: 5,
            expiresAtMs = System.currentTimeMillis() + (o.get("expires_in")?.asLong ?: 900L) * 1000,
        )
    }

    override suspend fun pollLink(code: LinkCode): Tokens? {
        val (status, text) = call(request("/oauth/pin/${code.userCode}?client_id=$clientId").get().build())
        if (status != 200) throw IOException("HTTP $status")
        val o = JsonParser.parseString(text).asJsonObject
        return if (o.get("result")?.asString == "OK" && o.has("access_token")) Tokens(o.get("access_token").asString, null, null) else null
    }

    /** Simkl's tokens don't expire. */
    override suspend fun refresh(tokens: Tokens): Tokens? = null

    override suspend fun userName(tokens: Tokens): String? {
        val (status, text) = call(request("/users/settings", tokens).post("{}".toRequestBody(JSON)).build())
        if (status != 200) return null
        return runCatching { JsonParser.parseString(text).asJsonObject.getAsJsonObject("user").get("name").asString }.getOrNull()
    }

    override suspend fun markWatched(tokens: Tokens, items: List<Watched>) {
        if (items.isEmpty()) return
        val (status, _) = call(request("/sync/history", tokens).post(historyBody(items).toString().toRequestBody(JSON)).build())
        if (status !in 200..299) throw IOException("HTTP $status")
    }

    override suspend fun rate(tokens: Tokens, imdb: String, film: Boolean, rating: Int?) {
        val path = if (rating == null) "/sync/ratings/remove" else "/sync/ratings"
        val (status, _) = call(request(path, tokens).post(ratingBody(imdb, film, rating).toString().toRequestBody(JSON)).build())
        if (status !in 200..299) throw IOException("HTTP $status")
    }

    override suspend fun history(tokens: Tokens): List<Watched> {
        val out = ArrayList<Watched>()
        val (m, movies) = call(request("/sync/all-items/movies/completed", tokens).get().build())
        if (m == 200) (runCatching { JsonParser.parseString(movies).asJsonObject.get("movies") }.getOrNull() as? JsonArray)?.forEach { e ->
            e.asJsonObject.getAsJsonObject("movie")?.imdb()?.let { out += Watched(it) }
        }
        val (s, shows) = call(request("/sync/all-items/shows?extended=full", tokens).get().build())
        if (s == 200) (runCatching { JsonParser.parseString(shows).asJsonObject.get("shows") }.getOrNull() as? JsonArray)?.forEach { e ->
            val o = e.asJsonObject
            val imdb = o.getAsJsonObject("show")?.imdb() ?: return@forEach
            (o.get("seasons") as? JsonArray)?.forEach { season ->
                val n = season.asJsonObject.get("number")?.asInt ?: return@forEach
                (season.asJsonObject.get("episodes") as? JsonArray)?.forEach { ep ->
                    ep.asJsonObject.get("number")?.asInt?.let { out += Watched(imdb, n, it) }
                }
            }
        }
        return out
    }
}

/** The /sync/ratings body both services take ([rating] null: for /sync/ratings/remove). */
internal fun ratingBody(imdb: String, film: Boolean, rating: Int?): JsonObject = JsonObject().apply {
    add(if (film) "movies" else "shows", JsonArray().apply {
        add(JsonObject().apply {
            if (rating != null) addProperty("rating", rating)
            add("ids", JsonObject().apply { addProperty("imdb", imdb) })
        })
    })
}

private fun JsonObject.imdb(): String? = getAsJsonObject("ids")?.get("imdb")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.startsWith("tt") }

/** The /sync/history body both services take: films by id, episodes under their show and season. */
internal fun historyBody(items: List<Watched>): JsonObject = JsonObject().apply {
    val movies = items.filter { it.season == null }
    if (movies.isNotEmpty()) add("movies", JsonArray().apply {
        movies.forEach { m -> add(JsonObject().apply { add("ids", JsonObject().apply { addProperty("imdb", m.imdb) }) }) }
    })
    val episodes = items.filter { it.season != null && it.episode != null }.groupBy { it.imdb }
    if (episodes.isNotEmpty()) add("shows", JsonArray().apply {
        episodes.forEach { (imdb, eps) ->
            add(JsonObject().apply {
                add("ids", JsonObject().apply { addProperty("imdb", imdb) })
                add("seasons", JsonArray().apply {
                    eps.groupBy { it.season!! }.forEach { (season, list) ->
                        add(JsonObject().apply {
                            addProperty("number", season)
                            add("episodes", JsonArray().apply { list.forEach { e -> add(JsonObject().apply { addProperty("number", e.episode) }) } })
                        })
                    }
                })
            })
        }
    })
}
