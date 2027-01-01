package com.fahadali.lumora.player

import androidx.media3.common.MimeTypes
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Subtitle files as text: read in whatever encoding they came in (Media3 reads them as UTF-8, so a
 * CP-1256 Arabic or Latin-1 file showed as gibberish), and every cue moved by an offset (Sync).
 */
object SubtitleShift {

    /** SRT "00:01:02,345" / VTT "00:01:02.345" or "01:02.345", on a cue's timing line. */
    private val CUE_TIME = Regex("""(?:(\d{1,3}):)?(\d{1,2}):(\d{2})([,.])(\d{3})""")
    /** SSA / ASS "0:01:02.34" (centiseconds), the Start and End of a Dialogue line. */
    private val SSA_TIME = Regex("""(\d+):(\d{2}):(\d{2})\.(\d{2})""")

    /** [text] with every cue [ms] later (negative: earlier); times before 0 stop at 0. */
    fun shift(text: String, mime: String?, ms: Long): String = if (ms == 0L) text else retimed(text, mime) { it + ms }

    /** [text], made for another frame rate, with every time divided by [scale]. */
    fun stretch(text: String, mime: String?, scale: Double): String = if (scale == 1.0) text else retimed(text, mime) { (it / scale).toLong() }

    private fun retimed(text: String, mime: String?, at: (Long) -> Long): String =
        if (mime == MimeTypes.TEXT_SSA) retimedSsa(text, at) else retimedCues(text, at)

    private fun retimedCues(text: String, at: (Long) -> Long): String = text.lineSequence().joinToString("\n") { line ->
        if ("-->" !in line) line
        else CUE_TIME.replace(line) { m ->
            val (h, mi, s, sep, milli) = m.destructured
            val t = at(((h.ifEmpty { "0" }.toLong() * 60 + mi.toLong()) * 60 + s.toLong()) * 1000 + milli.toLong())
            formatCue(t.coerceAtLeast(0), sep)
        }
    }

    private fun formatCue(t: Long, sep: String): String {
        val h = t / 3_600_000
        val m = t / 60_000 % 60
        val s = t / 1000 % 60
        val milli = t % 1000
        return "%02d:%02d:%02d%s%03d".format(java.util.Locale.ROOT, h, m, s, sep, milli)
    }

    private fun retimedSsa(text: String, at: (Long) -> Long): String = text.lineSequence().joinToString("\n") { line ->
        if (!line.trimStart().startsWith("Dialogue:", ignoreCase = true)) line
        else {
            var n = 0
            // Only the first two times (Start, End): the text itself may contain something like one.
            SSA_TIME.replace(line) { m ->
                if (n++ >= 2) return@replace m.value
                val (h, mi, s, cs) = m.destructured
                val t = at((((h.toLong() * 60 + mi.toLong()) * 60 + s.toLong()) * 100 + cs.toLong()) * 10)
                val c = t.coerceAtLeast(0) / 10
                "%d:%02d:%02d.%02d".format(java.util.Locale.ROOT, c / 360_000, c / 6000 % 60, c / 100 % 60, c % 100)
            }
        }
    }

    /**
     * The file's text: a byte-order mark says the encoding outright; valid UTF-8 stays UTF-8;
     * anything else is [guess]ed (see [legacyCharset]), Latin-1 as the last resort.
     */
    fun decode(bytes: ByteArray, guess: (ByteArray) -> String? = { null }): String {
        fun startsWith(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
        return when {
            startsWith(0xEF, 0xBB, 0xBF) -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            startsWith(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            startsWith(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            // Decodes cleanly as UTF-8: it is UTF-8 (a guess by language would mangle it).
            isUtf8(bytes) -> String(bytes, Charsets.UTF_8)
            else -> String(bytes, guess(bytes)?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.ISO_8859_1)
        }
    }

    /** The old encodings subtitles in these languages were (and still are) saved in. */
    private val LEGACY = listOf(
        listOf("ar", "fa", "ur") to "windows-1256",
        listOf("ru", "uk", "bg", "sr", "mk", "be") to "windows-1251",
        listOf("el") to "windows-1253",
        listOf("he") to "windows-1255",
        listOf("tr", "az") to "windows-1254",
        listOf("pl", "cs", "sk", "hu", "ro", "hr", "sl", "bs", "sq") to "windows-1250",
        listOf("et", "lv", "lt") to "windows-1257",
        listOf("vi") to "windows-1258",
        listOf("th") to "TIS-620",
        listOf("zh") to "GBK",
        listOf("ja") to "Shift_JIS",
        listOf("ko") to "EUC-KR",
    )

    /**
     * The encoding a subtitle file in [language] that isn't UTF-8 most likely uses (Android has no
     * public charset detector; the language tells it far better than guessing from bytes).
     */
    fun legacyCharset(language: String?): String =
        LEGACY.firstOrNull { (codes, _) -> codes.any { com.fahadali.lumora.data.Lang.same(language, it) } }?.second ?: "windows-1252"

    private fun isUtf8(bytes: ByteArray): Boolean = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
        true
    } catch (e: CharacterCodingException) {
        false
    }
}
