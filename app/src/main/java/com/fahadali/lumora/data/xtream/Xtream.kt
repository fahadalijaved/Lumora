package com.fahadali.lumora.data.xtream

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException

object Xtream {

    /** Accepts "host:port", "http://host:port/", or a pasted full URL; returns the base URL. */
    fun normalizeHost(input: String): HttpUrl? {
        val trimmed = input.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.contains("://")) trimmed else "http://$trimmed"
        val url = withScheme.toHttpUrlOrNull() ?: return null
        return url.newBuilder().encodedPath("/").query(null).fragment(null).build()
    }

    /** `output=ts` gives MPEG-TS links, which play on more servers than `m3u8`. */
    fun m3uUrl(host: HttpUrl, username: String, password: String, output: String = "ts"): String =
        host.newBuilder()
            .addPathSegment("get.php")
            .addQueryParameter("username", username.trim())
            .addQueryParameter("password", password.trim())
            .addQueryParameter("type", "m3u_plus")
            .addQueryParameter("output", output)
            .build()
            .toString()

    /** Recognises an Xtream `get.php?username=…&password=…` link so it can be upgraded to the API. */
    fun credentialsFromGetPhp(url: String): Triple<HttpUrl, String, String>? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        if (parsed.pathSegments.lastOrNull() != "get.php") return null
        val user = parsed.queryParameter("username")?.takeIf { it.isNotBlank() } ?: return null
        val pass = parsed.queryParameter("password")?.takeIf { it.isNotBlank() } ?: return null
        return Triple(parsed.newBuilder().encodedPath("/").query(null).build(), user, pass)
    }
}

class XtreamException(message: String) : IOException(message)

/**
 * The login in a `get.php` link, looked at where the import will use it: the import never opens the link itself, and many
 * providers have it shut while the login works. False: [link] holds no login, it is a plain playlist to look at.
 */
suspend fun lookAtLogin(http: OkHttpClient, link: String, userAgent: String): Boolean {
    val (base, user, pass) = Xtream.credentialsFromGetPhp(link) ?: return false
    XtreamClient(http, base, user, pass, userAgent).account()
    return true
}

/** Thin client for `player_api.php`. One instance per playlist. */
class XtreamClient(
    private val http: OkHttpClient,
    val base: HttpUrl,
    private val username: String,
    private val password: String,
    private val userAgent: String,
) {
    private fun api(action: String? = null, vararg params: Pair<String, String>): HttpUrl =
        base.newBuilder()
            .addPathSegment("player_api.php")
            .addQueryParameter("username", username)
            .addQueryParameter("password", password)
            .apply {
                if (action != null) addQueryParameter("action", action)
                params.forEach { (k, v) -> addQueryParameter(k, v) }
            }
            .build()

    private fun call(url: HttpUrl): Response {
        val response = http.newCall(
            Request.Builder().url(url).header("User-Agent", userAgent).build()
        ).execute()
        if (!response.isSuccessful) {
            val body = response.body?.source()?.let { src ->
                src.request(2048)
                src.buffer.snapshot().utf8()
            }.orEmpty()
            response.close()
            val msg = XtreamParser.errorMessage(body)
            throw XtreamException(
                if (msg != null) "$msg (HTTP ${response.code})" else "HTTP ${response.code}"
            )
        }
        WebPageAnswer.check(response)
        return response
    }

    private suspend fun json(url: HttpUrl): JsonElement = withContext(Dispatchers.IO) {
        call(url).use { r ->
            val reader = r.body?.charStream() ?: throw XtreamException("Empty response")
            JsonParser.parseReader(reader)
        }
    }

    suspend fun account(): XtreamAccount {
        val account = XtreamParser.parseAccount(json(api()))
        if (!account.authenticated) {
            throw XtreamException(account.message ?: "Login failed. Check the username and password.")
        }
        return account
    }

    /** Big list endpoints go to a file first so parsing can happen inside one DB transaction. */
    suspend fun downloadTo(action: String, file: File, came: (Long) -> Unit = {}) = withContext(Dispatchers.IO) {
        call(api(action)).use { r ->
            val body = r.body ?: throw XtreamException("Empty response")
            file.outputStream().use { com.fahadali.lumora.data.ImportProgress.copy(body.byteStream(), it, came) }
        }
    }

    suspend fun vodInfo(vodId: Long) = XtreamParser.parseVodInfo(json(api("get_vod_info", "vod_id" to vodId.toString())))

    suspend fun seriesInfo(seriesId: Long) =
        XtreamParser.parseSeriesInfo(json(api("get_series_info", "series_id" to seriesId.toString())))

    suspend fun shortEpg(streamId: Long, limit: Int = 2) =
        XtreamParser.parseShortEpg(json(api("get_short_epg", "stream_id" to streamId.toString(), "limit" to limit.toString())))

    /** Full EPG for one channel (past + future), including `has_archive` flags for catch-up. */
    suspend fun fullEpg(streamId: Long) =
        XtreamParser.parseShortEpg(json(api("get_simple_data_table", "stream_id" to streamId.toString())))

    /**
     * Catch-up URL. Xtream expects the start time in the *server's* local time zone,
     * formatted `yyyy-MM-dd:HH-mm`, and the duration in minutes.
     */
    fun timeshiftUrl(streamId: Long, startMs: Long, endMs: Long, serverZone: String?): String {
        val zone = serverZone?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
            ?: java.time.ZoneId.systemDefault()
        val start = java.time.Instant.ofEpochMilli(startMs).atZone(zone)
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm"))
        val minutes = ((endMs - startMs) / 60_000).coerceAtLeast(1)
        return base.newBuilder()
            .addPathSegment("timeshift")
            .addPathSegment(username)
            .addPathSegment(password)
            .addPathSegment(minutes.toString())
            .addPathSegment(start)
            .addPathSegment("$streamId.ts")
            .build()
            .toString()
    }

    fun liveUrl(streamId: Long, ext: String) = streamUrl("live", streamId, ext)
    fun movieUrl(streamId: Long, ext: String?) = streamUrl("movie", streamId, ext ?: "mp4")
    fun episodeUrl(episodeId: Long, ext: String) = streamUrl("series", episodeId, ext)

    private fun streamUrl(type: String, id: Long, ext: String): String =
        base.newBuilder()
            .addPathSegment(type)
            .addPathSegment(username)
            .addPathSegment(password)
            .addPathSegment("$id.$ext")
            .build()
            .toString()

    companion object {
        const val ACTION_LIVE_CATEGORIES = "get_live_categories"
        const val ACTION_LIVE_STREAMS = "get_live_streams"
        const val ACTION_VOD_CATEGORIES = "get_vod_categories"
        const val ACTION_VOD_STREAMS = "get_vod_streams"
        const val ACTION_SERIES_CATEGORIES = "get_series_categories"
        const val ACTION_SERIES = "get_series"
    }
}
