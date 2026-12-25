package com.fahadali.lumora.player

import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.data.stremio.StremioRepository
import com.fahadali.lumora.data.stremio.SubtitleItem
import com.fahadali.lumora.data.stremio.SubtitleMatch
import com.fahadali.lumora.data.stremio.SubtitleMatch.Fit
import com.fahadali.lumora.data.stremio.VideoFile
import com.fahadali.lumora.data.stremio.VideoHash
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

/**
 * The addons' subtitles held against the file that plays (phone and TV). The addons are asked by title as soon as Play
 * is pressed; once the source is known they are asked again with the file's fingerprint, size and name, and what was made for
 * exactly this file comes first. Main thread.
 */
class FileSubtitles(private val scope: CoroutineScope, private val http: OkHttpClient, private val repo: () -> StremioRepository) {
    /** The address playing, and what is known about its file. */
    private var playing: String? = null
    private var file: VideoFile? = null
    private var exact: Deferred<List<SubtitleItem>>? = null
    private var made: List<SubtitleItem> = emptyList()

    /** The answer for exactly this file came in: an open list is drawn again with it on top. */
    var onMade: (() -> Unit)? = null

    /** [target] (its real address) plays from [stream] for the title [type] / [id]. True: another file than before. */
    fun playing(target: ChannelEntity, stream: StreamItem?, type: String, id: String, ask: Boolean): Boolean {
        val another = playing != target.url
        if (another) {
            exact?.cancel()
            exact = null
            made = emptyList()
            playing = target.url
            file = VideoFile(nameOf(target.url, stream), stream?.videoSize, stream?.videoHash)
        }
        if (ask && exact == null) exact = scope.async { lookUp(target, type, id).also { if (playing == target.url && it.isNotEmpty()) { made = it; onMade?.invoke() } } }
        return another
    }

    /** Nothing of the last title is left (the next one has no source yet). */
    fun clear() {
        exact?.cancel()
        exact = null
        made = emptyList()
        playing = null
        file = null
    }

    fun fit(s: SubtitleItem): Fit = order?.takeIf { it.file == file }?.fits?.get(s) ?: SubtitleMatch.fit(s, file)

    /** [list] with this file's own first. */
    fun ranked(list: List<SubtitleItem>): List<SubtitleItem> {
        val own = made
        val f = file
        order?.takeIf { it.from === list && it.made === own && it.file == f }?.let { return it.list }
        val judged = SubtitleMatch.judged((own + list).distinctBy { it.url }, f)
        return Order(list, own, f, judged.map { it.first }, judged.toMap()).also { order = it }.list
    }

    /** The last order worked out, and what for: an open panel asks for it at every tap. */
    private class Order(val from: List<SubtitleItem>, val made: List<SubtitleItem>, val file: VideoFile?, val list: List<SubtitleItem>, val fits: Map<SubtitleItem, Fit>)

    @Volatile private var order: Order? = null

    /**
     * The best of [asked] that [wanted] takes, within [waitMs]. A same-release one is as good as made for it and isn't
     * kept waiting; anything less waits for the exact answer as long as there is time.
     */
    suspend fun best(asked: Deferred<List<SubtitleItem>>, waitMs: Long, wanted: (SubtitleItem) -> Boolean): SubtitleItem? {
        val until = now() + waitMs
        val list = withTimeoutOrNull(waitMs) { quietly(asked) }.orEmpty()
        fun pick() = ranked(list).firstOrNull(wanted)
        pick()?.takeIf { fit(it) <= Fit.RELEASE }?.let { return it }
        val left = until - now()
        if (left > 0) exact?.let { withTimeoutOrNull(left) { quietly(it) } }
        return pick().also { s -> PerfLog.log("subtitles: ${s?.let { fit(it) } ?: "none"} (${list.size} asked, ${made.count { it.exact }} exact)") }
    }

    private fun now() = System.nanoTime() / 1_000_000

    private suspend fun quietly(d: Deferred<List<SubtitleItem>>): List<SubtitleItem> = try {
        d.await()
    } catch (e: CancellationException) {
        if (!d.isCancelled) throw e
        emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    private suspend fun lookUp(target: ChannelEntity, type: String, id: String): List<SubtitleItem> = try {
        val before = file
        val known = if (before?.hash != null) before else withContext(Dispatchers.IO) { fingerprint(target) }
            ?.let { (size, hash) -> VideoFile(before?.name, size, hash) } ?: before
        if (playing == target.url) file = known
        if (known == null || known.hash == null && known.size == null) emptyList() else repo().subtitles(type, id, known)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    private fun fingerprint(target: ChannelEntity): Pair<Long, String>? {
        val url = target.url
        return when {
            url.startsWith("file:") -> runCatching { VideoHash.ofFile(File(java.net.URI(url))) }.getOrNull()
            url.startsWith("/") -> runCatching { VideoHash.ofFile(File(url)) }.getOrNull()
            // A torrent through the app's own server: reading its end now would hold up its start.
            LOCAL.containsMatchIn(url) || !url.startsWith("http") || ".m3u8" in url || ".mpd" in url -> null
            else -> VideoHash.ofUrl(http, url, buildMap {
                target.headers?.lineSequence()?.forEach { line ->
                    val k = line.substringBefore(':', "").trim()
                    if (k.isNotEmpty()) put(k, line.substringAfter(':').trim())
                }
                target.referrer?.let { put("Referer", it) }
                put("User-Agent", target.userAgent ?: PlaylistRepository.DEFAULT_USER_AGENT)
            })
        }
    }

    companion object {
        private val LOCAL = Regex("""^http://(127\.0\.0\.1|localhost)[:/]""")
        private val VIDEO = Regex("""(?i)\.(mkv|mp4|avi|m4v|mov|ts|webm)$""")

        /** The file's name: the addon's own word, else the address's when it is one, else the release line. */
        internal fun nameOf(url: String, stream: StreamItem?): String? {
            stream?.filename?.takeIf { it.isNotBlank() }?.let { return it }
            val last = url.substringBefore('?').substringAfterLast('/')
            val decoded = runCatching { java.net.URLDecoder.decode(last.replace("+", "%2B"), "UTF-8") }.getOrDefault(last)
            if (VIDEO.containsMatchIn(decoded)) return decoded
            return stream?.title?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
        }
    }
}
