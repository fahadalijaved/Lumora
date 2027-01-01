package com.fahadali.lumora.player

import androidx.media3.common.MimeTypes
import com.fahadali.lumora.data.Lang
import com.fahadali.lumora.data.stremio.Stremio
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * Subtitles that come packed (.zip, .gz): the right file out of them. A season's pack has one file per episode, so the
 * episode playing (its key, "stremio:series:tt0903747:1:2") decides, then the language, then the plain kinds first.
 */
object SubtitleZip {

    /** A file out of a pack; [mime] null: it wasn't packed, and its own name says what it is. */
    class Found(val bytes: ByteArray, val mime: String?)

    data class Episode(val season: Int?, val number: Int)

    private const val MAX_FILE = 6 * 1024 * 1024
    private const val MAX_ALL = 40 * 1024 * 1024
    private const val MAX_ENTRIES = 2_000
    private val KINDS = mapOf(
        "srt" to MimeTypes.APPLICATION_SUBRIP, "vtt" to MimeTypes.TEXT_VTT, "ass" to MimeTypes.TEXT_SSA,
        "ssa" to MimeTypes.TEXT_SSA, "ttml" to MimeTypes.APPLICATION_TTML, "dfxp" to MimeTypes.APPLICATION_TTML,
    )

    fun zipped(head: ByteArray): Boolean = head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2] == 3.toByte() && head[3] == 4.toByte()

    private fun gzipped(head: ByteArray): Boolean = head.size >= 2 && head[0] == 0x1F.toByte() && head[1] == 0x8B.toByte()

    fun packed(head: ByteArray): Boolean = zipped(head) || gzipped(head)

    /** [bytes] as they are when they aren't packed, else the file in them for [key] in [language]. Throws when it holds none. */
    fun open(bytes: ByteArray, key: String?, language: String?): Found = when {
        zipped(bytes) -> pick(bytes, episodeOf(key), language) ?: throw IOException("No subtitles for this in the archive")
        gzipped(bytes) -> Found(GZIPInputStream(ByteArrayInputStream(bytes)).use { take(it, MAX_FILE) ?: throw IOException("Too large") }, null)
        else -> Found(bytes, null)
    }

    /** The season and episode a title's key names; null for a film or anything else. */
    fun episodeOf(key: String?): Episode? {
        val (type, id) = key?.let(Stremio::parseKey) ?: return null
        if (type == Stremio.TYPE_MOVIE) return null
        val parts = id.split(':')
        val number = parts.last().toIntOrNull() ?: return null
        // "kitsu:7442:5" has no season; "tt0903747:1:2" and "tmdb:1396:1:2" do.
        val own = if (parts.first().startsWith("tt")) 1 else 2
        return when {
            parts.size >= own + 2 -> Episode(parts[parts.size - 2].toIntOrNull(), number)
            parts.size == own + 1 -> Episode(null, number)
            else -> null
        }
    }

    /** What a copy of [url] is kept under: a pack's is another file for each episode. */
    fun copyName(url: String, key: String?): String =
        "${url.hashCode().toUInt()}_${url.length}" + (episodeOf(key)?.let { "_${it.season ?: 0}x${it.number}" } ?: "")

    /** What is behind [url] when it is packed; null: a plain file (only its first bytes were read), or no answer. Blocking. */
    fun fromWeb(http: OkHttpClient, url: String, key: String?, language: String?, waitMs: Long): Found? {
        if (KINDS.keys.any { url.substringBefore('?').substringBefore('#').endsWith(".$it", ignoreCase = true) }) return null
        val call = http.newBuilder().callTimeout(waitMs, TimeUnit.MILLISECONDS).build().newCall(Request.Builder().url(url).build())
        return call.execute().use { r ->
            if (!r.isSuccessful) return null
            val source = r.body?.source() ?: return null
            if (!source.request(4) || !packed(source.peek().readByteArray(4))) return null
            val bytes = take(source.inputStream(), MAX_ALL) ?: return null
            open(bytes, key, language)
        }
    }

    private class Entry(val name: String, val kind: String, val bytes: ByteArray)

    private fun pick(bytes: ByteArray, episode: Episode?, language: String?): Found? {
        val files = ArrayList<Entry>()
        var all = 0
        var seen = 0
        // The names of old archives aren't UTF-8: read as such they stopped the whole archive.
        ZipInputStream(ByteArrayInputStream(bytes), Charsets.ISO_8859_1).use { zip ->
            while (seen++ < MAX_ENTRIES) {
                val e = zip.nextEntry ?: break
                val path = e.name.replace('\\', '/')
                val name = path.substringAfterLast('/')
                val kind = name.substringAfterLast('.', "").lowercase()
                if (e.isDirectory || kind !in KINDS || name.startsWith(".") || "__MACOSX" in path) continue
                // Another episode's file needn't be unpacked at all.
                if (episode != null && namesEpisode(path)?.let { fits(it, episode) } == false) continue
                val b = take(zip, minOf(MAX_FILE, MAX_ALL - all)) ?: continue
                all += b.size
                files += Entry(path, kind, b)
            }
        }
        val named = files.filter { episode != null && namesEpisode(it.name) != null }
        // A pack where nothing says which episode it is, and more than one file: none rather than a wrong one.
        val from = named.ifEmpty { if (episode != null && files.size > 1 && files.map { bare(it.name, language) }.distinct().size > 1) emptyList() else files }
        val best = from.maxWithOrNull(
            compareBy<Entry> { speaks(it.name, language) }
                .thenBy { !FORCED.containsMatchIn(it.name) }
                .thenBy { if (it.kind == "srt" || it.kind == "vtt") 1 else 0 }
                .thenBy { it.bytes.size },
        ) ?: return null
        return Found(best.bytes, KINDS[best.kind])
    }

    private val FORCED = Regex("""\bforced\b""", RegexOption.IGNORE_CASE)
    private val MARKS = listOf(
        Regex("""s(\d{1,2})[ ._-]*e(\d{1,4})""", RegexOption.IGNORE_CASE),
        Regex("""(?<!\d)(\d{1,2})x(\d{1,3})(?!\d)""", RegexOption.IGNORE_CASE),
        Regex("""season[ ._-]*(\d{1,2}).*?episode[ ._-]*(\d{1,4})""", RegexOption.IGNORE_CASE),
    )
    private val ALONE = Regex("""(?:^|[ ._\-\[(])(?:e|ep|episode)[ ._-]*(\d{1,4})(?!\d)""", RegexOption.IGNORE_CASE)
    private val DASHED = Regex(""" - (\d{1,4})(?:v\d)?(?= |\.|\[|\(|$)""")

    /** The episode a file's name says it is for (the name first, then its folders). */
    internal fun namesEpisode(path: String): Episode? {
        val name = path.substringAfterLast('/')
        for (text in listOf(name, path)) for (m in MARKS) m.find(text)?.let { return Episode(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        return (ALONE.find(name) ?: DASHED.find(name))?.let { Episode(null, it.groupValues[1].toInt()) }
    }

    private fun fits(named: Episode, want: Episode): Boolean =
        named.number == want.number && (named.season == null || want.season == null || named.season == want.season)

    private val WORDS = Regex("""[^\p{L}]+""")

    /** 2: the name says [language]; 1: it says none; 0: it says another. */
    private fun speaks(path: String, language: String?): Int {
        val words = path.substringBeforeLast('.').split(WORDS).filter { it.length in 2..12 }.takeLast(4)
        if (language != null && words.any { w -> Lang.same(w, language) || w.equals(nameOf(language), ignoreCase = true) }) return 2
        return if (words.any { w -> KNOWN.any { w.equals(it, ignoreCase = true) } }) 0 else 1
    }

    private fun nameOf(language: String): String = java.util.Locale.forLanguageTag(language).getDisplayLanguage(java.util.Locale.ENGLISH)

    private val KNOWN = listOf(
        "eng", "english", "spa", "spanish", "fre", "fra", "french", "ger", "deu", "german", "ita", "italian", "por", "portuguese", "ara", "arabic",
        "rus", "russian", "tur", "turkish", "dut", "nld", "dutch", "pol", "polish", "hin", "hindi", "chi", "zho", "chinese", "jpn", "japanese", "kor", "korean",
    )

    /** A name without its language, so "Film.eng.srt" and "Film.spa.srt" count as one title. */
    private fun bare(path: String, language: String?): String =
        path.substringAfterLast('/').substringBeforeLast('.').split(WORDS)
            .filterNot { w -> KNOWN.any { it.equals(w, true) } || w.length == 2 || (language != null && Lang.same(w, language)) }
            .joinToString(" ").lowercase() + path.filter(Char::isDigit)

    /** At most [max] bytes of [from]; null: there are more (a small archive can unpack to gigabytes). */
    private fun take(from: InputStream, max: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = from.read(buf)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) return null
            out.write(buf, 0, n)
        }
    }
}
