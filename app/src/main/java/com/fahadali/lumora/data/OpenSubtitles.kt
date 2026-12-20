package com.fahadali.lumora.data

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException

/**
 * OpenSubtitles.com REST API (v1). Needs the user's own free API key (Settings); nothing is
 * bundled. Search by title (+ year, or season/episode for series), then download one file to
 * the cache so the player can side-load it.
 */
class OpenSubtitles(private val http: OkHttpClient, private val apiKey: String) {

    data class Result(
        val fileId: Long,
        val release: String,
        val language: String,
        val downloads: Int,
        val hearingImpaired: Boolean,
        val machineTranslated: Boolean,
    )

    suspend fun search(
        query: String,
        languages: String,
        year: String? = null,
        season: Int? = null,
        episode: Int? = null,
    ): List<Result> = withContext(Dispatchers.IO) {
        val url = "$BASE/subtitles".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("languages", languages)
            .apply {
                if (season != null) addQueryParameter("season_number", season.toString())
                if (episode != null) addQueryParameter("episode_number", episode.toString())
                if (season == null && year != null) addQueryParameter("year", year)
            }
            .build()
        val body = execute(request(url.toString()).get().build())
        val data = JsonParser.parseString(body).asJsonObject.getAsJsonArray("data") ?: return@withContext emptyList()
        data.mapNotNull { el ->
            val a = el.asJsonObject.getAsJsonObject("attributes") ?: return@mapNotNull null
            val file = a.getAsJsonArray("files")?.firstOrNull()?.asJsonObject ?: return@mapNotNull null
            Result(
                fileId = file.get("file_id")?.asLong ?: return@mapNotNull null,
                release = a.get("release")?.takeIf { !it.isJsonNull }?.asString
                    ?: file.get("file_name")?.takeIf { !it.isJsonNull }?.asString ?: "",
                language = a.get("language")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                downloads = a.get("download_count")?.takeIf { !it.isJsonNull }?.asInt ?: 0,
                hearingImpaired = a.get("hearing_impaired")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                machineTranslated = a.get("machine_translated")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
            )
        }.sortedByDescending { it.downloads }
    }

    /** Downloads [fileId] into [dir]; returns the saved .srt file. */
    suspend fun download(fileId: Long, dir: File): File = withContext(Dispatchers.IO) {
        val json = """{"file_id":$fileId}""".toRequestBody("application/json".toMediaType())
        val body = execute(request("$BASE/download").post(json).build())
        val link = JsonParser.parseString(body).asJsonObject.get("link")?.asString
            ?: throw IOException("No download link")
        val out = File(dir, "os_$fileId.srt")
        http.newCall(Request.Builder().url(link).header("User-Agent", USER_AGENT).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            out.outputStream().use { r.body!!.byteStream().copyTo(it) }
        }
        out
    }

    private fun request(url: String) = Request.Builder()
        .url(url)
        .header("Api-Key", apiKey)
        .header("User-Agent", USER_AGENT)
        .header("Accept", "application/json")

    private fun execute(req: Request): String = http.newCall(req).execute().use { r ->
        val text = r.body?.string().orEmpty()
        if (!r.isSuccessful) {
            val msg = runCatching { JsonParser.parseString(text).asJsonObject.get("message")?.asString }.getOrNull()
            throw IOException(msg ?: "HTTP ${r.code}")
        }
        text
    }

    private companion object {
        const val BASE = "https://api.opensubtitles.com/api/v1"
        const val USER_AGENT = "Lumora v1.0"
    }
}
