package com.fahadali.lumora.data.epg

import org.xmlpull.v1.XmlPullParser
import java.time.LocalDateTime
import java.time.ZoneOffset

data class XmltvProgramme(
    val channel: String,
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val description: String?,
)

/**
 * Streaming XMLTV reader (`<tv><programme start stop channel><title/><desc/></programme>`).
 * Pull-style so the caller can insert into Room between items; files are often 100 MB+.
 * The [XmlPullParser] is injected: android.util.Xml on device, kxml2 in unit tests.
 */
class XmltvParser(private val parser: XmlPullParser) {

    /** Next programme, or null at end of document. Malformed programmes are skipped. */
    fun next(): XmltvProgramme? {
        while (true) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) return null
            if (event == XmlPullParser.START_TAG && parser.name == "programme") {
                readProgramme()?.let { return it }
            }
        }
    }

    private fun readProgramme(): XmltvProgramme? {
        val channel = parser.getAttributeValue(null, "channel")
        val start = parseTime(parser.getAttributeValue(null, "start"))
        val stop = parseTime(parser.getAttributeValue(null, "stop"))
        var title: String? = null
        var desc: String? = null
        val depth = parser.depth
        while (true) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            if (event == XmlPullParser.END_TAG && parser.depth == depth) break
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    // Keep the first title/desc (usually the main language).
                    "title" -> if (title == null) title = readText()
                    "desc" -> if (desc == null) desc = readText()
                }
            }
        }
        if (channel.isNullOrBlank() || start == null || title.isNullOrBlank()) return null
        val end = stop ?: (start + DEFAULT_LENGTH_MS)
        if (end <= start) return null
        return XmltvProgramme(channel.trim(), start, end, title.trim(), desc?.trim()?.ifEmpty { null })
    }

    private fun readText(): String {
        val sb = StringBuilder()
        val depth = parser.depth
        while (true) {
            val event = parser.next()
            if (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT) sb.append(parser.text)
            if (event == XmlPullParser.END_DOCUMENT) break
            if (event == XmlPullParser.END_TAG && parser.depth == depth) break
        }
        return sb.toString()
    }

    companion object {
        private const val DEFAULT_LENGTH_MS = 30 * 60_000L

        /** "20261008183000 +0300", "20261008183000+0300", "20261008183000" (UTC), "202610081830". */
        fun parseTime(raw: String?): Long? {
            val s = raw?.trim() ?: return null
            val digits = s.takeWhile { it.isDigit() }
            if (digits.length < 12) return null
            return try {
                val dt = LocalDateTime.of(
                    digits.substring(0, 4).toInt(),
                    digits.substring(4, 6).toInt(),
                    digits.substring(6, 8).toInt(),
                    digits.substring(8, 10).toInt(),
                    digits.substring(10, 12).toInt(),
                    if (digits.length >= 14) digits.substring(12, 14).toInt() else 0,
                )
                val rest = s.substring(digits.length).trim()
                val offset = Regex("^([+-])(\\d{2}):?(\\d{2})").find(rest)?.let { m ->
                    val sign = if (m.groupValues[1] == "-") -1 else 1
                    ZoneOffset.ofHoursMinutes(sign * m.groupValues[2].toInt(), sign * m.groupValues[3].toInt())
                } ?: ZoneOffset.UTC
                dt.toInstant(offset).toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
    }
}
