package com.fahadali.lumora.data.epg

import android.content.Context
import android.util.Xml
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.data.db.LumoraDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Imports XMLTV guide data and serves it to the TV guide grid. */
class EpgRepository(
    private val context: Context,
    private val db: LumoraDatabase,
    private val http: OkHttpClient,
) {
    private val dao = db.programmes()

    /** The first XMLTV source (see [epgUrls]); null = this playlist has no guide. */
    fun epgUrl(p: PlaylistEntity): String? = epgUrls(p).firstOrNull()

    /**
     * Where the guide comes from: the user's own address(es) first (Edit playlist › TV guide), then
     * Xtream's xmltv.php for logins, else every url-tvg the M3U header names.
     */
    fun epgUrls(p: PlaylistEntity): List<String> {
        fun list(v: String?) = v.orEmpty().split(',').map { it.trim() }.filter { it.startsWith("http", ignoreCase = true) }
        list(p.epgOverride).takeIf { it.isNotEmpty() }?.let { return it }
        if (p.isXtream) return listOf(
            p.source.toHttpUrl().newBuilder()
                .addPathSegment("xmltv.php")
                .addQueryParameter("username", p.xtreamUser)
                .addQueryParameter("password", p.xtreamPass)
                .build().toString()
        )
        return list(p.epgUrl)
    }

    /**
     * Downloads and imports the guide. Keeps only programmes for this playlist's channels
     * between [KEEP_PAST_MS] ago and [KEEP_FUTURE_MS] ahead. Returns the number stored.
     */
    suspend fun refresh(playlist: PlaylistEntity): Int = withContext(Dispatchers.IO) {
        val urls = epgUrls(playlist)
        if (urls.isEmpty()) return@withContext 0
        val keys = dao.channelKeys(playlist.id).toHashSet()
        if (keys.isEmpty()) return@withContext 0

        // Every source the playlist names (only the first was used): one failing doesn't lose the rest.
        val files = ArrayList<File>()
        var failure: IOException? = null
        try {
            for (url in urls) {
                val tmp = File.createTempFile("epg_", ".xml", context.cacheDir)
                try {
                    val request = Request.Builder().url(url)
                        .header("User-Agent", playlist.userAgent ?: PlaylistRepository.DEFAULT_USER_AGENT)
                        .build()
                    http.newCall(request).execute().use { r ->
                        if (!r.isSuccessful) throw IOException(context.getString(com.fahadali.lumora.R.string.epg_download_failed, r.code))
                        val body = r.body ?: throw IOException(context.getString(com.fahadali.lumora.R.string.epg_empty))
                        tmp.outputStream().use { body.byteStream().copyTo(it) }
                    }
                    files += tmp
                } catch (e: IOException) {
                    tmp.delete()
                    failure = e
                }
            }
            if (files.isEmpty()) throw failure ?: IOException(context.getString(com.fahadali.lumora.R.string.no_epg))

            val now = System.currentTimeMillis()
            val from = now - KEEP_PAST_MS
            val to = now + KEEP_FUTURE_MS
            var count = 0
            // In small steps, as the lists are (ListSaver): the new guide beside the old one, which goes once it is whole.
            val last = dao.lastId() ?: 0L
            try {
                for (tmp in files) decode(tmp.inputStream()).use { input ->
                    val xml = Xml.newPullParser().apply { setInput(input, null) }
                    val parser = XmltvParser(xml)
                    val batch = ArrayList<ProgrammeEntity>(BATCH)
                    while (true) {
                        val p = parser.next() ?: break
                        if (p.channel !in keys || p.endMs < from || p.startMs > to) continue
                        batch += ProgrammeEntity(
                            playlistId = playlist.id, channelKey = p.channel,
                            startMs = p.startMs, endMs = p.endMs,
                            title = p.title, description = p.description,
                        )
                        count++
                        if (batch.size >= BATCH) {
                            dao.insertAll(batch.toList())
                            batch.clear()
                        }
                    }
                    if (batch.isNotEmpty()) dao.insertAll(batch)
                }
            } catch (e: Exception) {
                // Half a guide is none: the old one stays.
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { drop(playlist.id, last + 1, Long.MAX_VALUE) }
                throw e
            }
            drop(playlist.id, 0L, last)
            db.playlists().guideUpdated(playlist.id, System.currentTimeMillis())
            count
        } finally {
            files.forEach { it.delete() }
        }
    }

    private suspend fun drop(playlistId: Long, from: Long, to: Long) {
        while (dao.deleteSome(playlistId, from, to, BATCH) > 0) Unit
    }

    suspend fun programmesFor(playlistId: Long, keys: List<String>, from: Long, to: Long) =
        if (keys.isEmpty()) emptyList()
        else keys.chunked(800).flatMap { dao.forChannels(playlistId, it, from, to) }

    suspend fun range(playlistId: Long): Pair<Long, Long>? {
        val a = dao.earliest(playlistId) ?: return null
        val b = dao.latest(playlistId) ?: return null
        return a to b
    }

    private fun decode(raw: InputStream): InputStream {
        val buffered = BufferedInputStream(raw, 64 * 1024)
        buffered.mark(2)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        return if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(buffered, 64 * 1024) else buffered
    }

    companion object {
        const val KEEP_PAST_MS = 7 * 24 * 3_600_000L
        const val KEEP_FUTURE_MS = 3 * 24 * 3_600_000L
        private const val BATCH = 2000
    }
}
