package com.fahadali.lumora.data.stremio

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/** The file being played, as far as it is known: what the subtitle addons are told, and what a subtitle is held against. */
data class VideoFile(val name: String?, val size: Long? = null, val hash: String? = null)

/**
 * Which subtitles were made for THIS file (asked for on X, 2026-12-22). A film exists in many cuts: lines timed to the
 * Blu-ray run early or late on the web version. The addon can say "exactly this file" (its fingerprint, [VideoHash]);
 * without that, the release name says a lot. Pure, tested.
 */
object SubtitleMatch {

    /** Best first. */
    enum class Fit { EXACT, RELEASE, CUT, UNKNOWN, OTHER_CUT }

    private enum class Disc(val label: String) { DISC("BluRay"), WEB("WEB"), TV("HDTV"), DVD("DVD"), CAM("CAM") }

    fun fit(s: SubtitleItem, file: VideoFile?): Fit {
        if (s.exact) return Fit.EXACT
        val mine = file?.name?.takeIf { it.isNotBlank() } ?: return Fit.UNKNOWN
        val theirs = s.release?.takeIf { it.isNotBlank() } ?: return Fit.UNKNOWN
        if (plain(mine) == plain(theirs)) return Fit.RELEASE
        if (edition(mine) != edition(theirs)) return Fit.OTHER_CUT
        val a = disc(mine)
        val b = disc(theirs + " " + s.format.orEmpty())
        val group = group(mine)
        if (group != null && group == (s.group?.lowercase(Locale.ROOT) ?: group(theirs)) && (a == null || b == null || a == b)) return Fit.RELEASE
        if (a == null || b == null) return Fit.UNKNOWN
        return if (a == b) Fit.CUT else Fit.OTHER_CUT
    }

    /** [list], the ones made for [file] first; what fits equally well keeps the addons' order (25 fps after the rest). */
    fun rank(list: List<SubtitleItem>, file: VideoFile?): List<SubtitleItem> =
        judged(list, file).map { it.first }

    /** [rank] with what each was found to be. Each is judged ONCE: inside the comparison, a few hundred files froze the player (2026-12-25). */
    fun judged(list: List<SubtitleItem>, file: VideoFile?): List<Pair<SubtitleItem, Fit>> {
        val all = list.map { it to fit(it, file) }
        return if (list.none { it.exact || it.release != null }) all
        else all.sortedWith(compareBy({ it.second.ordinal }, { if (it.first.fpsMilli == PAL) 1 else 0 }))
    }

    /** What tells one from another in few words: "BluRay · WiKi"; its release's name when that says neither. */
    fun short(s: SubtitleItem): String? {
        val release = s.release ?: return null
        val kind = s.format ?: disc(release)?.label
        return listOfNotNull(kind, s.group ?: GROUP.find(base(release))?.groupValues?.get(1)?.takeIf { it.lowercase(Locale.ROOT) !in NO_GROUP })
            .joinToString(" · ").ifEmpty { release }
    }

    private fun plain(name: String) = base(name).lowercase(Locale.ROOT).replace(NOT_WORD, "")

    /** Without folders, the file's ending and a subtitle's language mark (".ENG"). */
    private fun base(name: String) = name.trim().lineSequence().first().substringAfterLast('/').replace(ENDING, "")

    /** "The.Matrix.1999.1080p.BluRay.x264-CtrlHD.mkv" → "ctrlhd". */
    internal fun group(name: String): String? =
        GROUP.find(base(name))?.groupValues?.get(1)?.lowercase(Locale.ROOT)?.takeIf { it !in NO_GROUP }

    private fun disc(name: String): Disc? {
        val n = name.lowercase(Locale.ROOT)
        return when {
            CAM.containsMatchIn(n) -> Disc.CAM
            BLURAY.containsMatchIn(n) -> Disc.DISC
            WEB.containsMatchIn(n) -> Disc.WEB
            TV.containsMatchIn(n) -> Disc.TV
            DVD.containsMatchIn(n) -> Disc.DVD
            else -> null
        }
    }

    /** Longer cuts have their own timing from the first added scene on. */
    private fun edition(name: String): Boolean = LONGER.containsMatchIn(name.lowercase(Locale.ROOT))

    private const val PAL = 25_000
    private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")
    private val ENDING = Regex("""(?i)(\.[a-z]{2,3})?\.(mkv|mp4|avi|m4v|mov|ts|webm|srt|vtt|ass|ssa|sub)$""")
    private val GROUP = Regex("""-\s?([A-Za-z0-9]{2,})(?:[\[(][^\])]*[\])])?$""")
    private val NO_GROUP = setOf("dl", "ray", "rip", "hd", "ma", "x264", "x265", "dvd")
    private val CAM = Regex("""(?<![a-z0-9])(cam|camrip|hdcam|telesync|hdts|ts)(?![a-z0-9])""")
    private val BLURAY = Regex("""blu-?ray|bdrip|brrip|bdremux|hd-?dvd|(?<![a-z])(uhd|bd)(?![a-z])""")
    private val WEB = Regex("""(?<![a-z])web(?![a-z])|web-?dl|web-?rip|hdrip""")
    private val TV = Regex("""hdtv|pdtv|dsr""")
    private val DVD = Regex("""dvd""")
    private val LONGER = Regex("""(?<![a-z])(extended|uncut|unrated|director'?s?[ ._-]?cut|dc|final[ ._-]?cut|redux)(?![a-z])""")
}

/**
 * A film file's fingerprint as the subtitle databases keep it: its size plus the first and last 64 KB, summed as
 * little-endian 64-bit numbers. Two small reads, never the film.
 */
object VideoHash {
    const val BLOCK = 65_536

    fun of(size: Long, head: ByteArray, tail: ByteArray): String {
        require(head.size == BLOCK && tail.size == BLOCK)
        var sum = size
        for (part in listOf(head, tail)) {
            val b = ByteBuffer.wrap(part).order(ByteOrder.LITTLE_ENDIAN).asLongBuffer()
            while (b.hasRemaining()) sum += b.get()
        }
        return String.format(Locale.ROOT, "%016x", sum)
    }

    fun ofFile(f: File): Pair<Long, String>? = RandomAccessFile(f, "r").use { r ->
        val n = r.length()
        if (n < 2L * BLOCK) return null
        val head = ByteArray(BLOCK).also(r::readFully)
        r.seek(n - BLOCK)
        n to of(n, head, ByteArray(BLOCK).also(r::readFully))
    }

    /** The size and fingerprint of what [url] serves; null when it can't be read in parts. Blocking. */
    fun ofUrl(http: OkHttpClient, url: String, headers: Map<String, String>): Pair<Long, String>? {
        val quick = http.newBuilder().callTimeout(4, TimeUnit.SECONDS).build()
        fun part(from: Long): Pair<Long, ByteArray>? {
            val q = Request.Builder().url(url)
            headers.forEach { (k, v) -> q.header(k, v) }
            q.header("Range", "bytes=$from-${from + BLOCK - 1}").header("Accept-Encoding", "identity")
            return quick.newCall(q.build()).execute().use { r ->
                if (r.code != 206) return null
                val said = RANGE.find(r.header("Content-Range").orEmpty()) ?: return null
                if (said.groupValues[1].toLongOrNull() != from) return null
                val total = said.groupValues[2].toLongOrNull() ?: return null
                val src = r.body?.source() ?: return null
                // Too short a file has no fingerprint: fewer bytes than asked end in an EOF here.
                try { total to src.readByteArray(BLOCK.toLong()) } catch (_: java.io.EOFException) { null }
            }
        }
        return try {
            val (total, head) = part(0) ?: return null
            if (total < 2L * BLOCK) return null
            val (again, tail) = part(total - BLOCK) ?: return null
            if (again != total) null else total to of(total, head, tail)
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private val RANGE = Regex("""bytes (\d+)-\d+/(\d+)""")
}
