package com.fahadali.lumora.data

/**
 * What's said in the title playing, with times (Catch-up kit): the cues the player showed lately
 * (subtitles on), or a whole subtitle file for it (the addons' one, while subtitles are off). It
 * feeds "Missed that?", the pause card's last lines, the recap's last lines and Bedtime's quiet
 * moments. Main thread only; no Android in here (unit tested).
 */
class Transcript {
    data class Line(val startMs: Long, val endMs: Long, val text: String)

    /** A whole file's lines (by start), and the title they belong to. */
    private var file: List<Line> = emptyList()
    var fileFor: String? = null
        private set
    /** The player's own cues lately (the last [RECENT_MS]). */
    private val recent = ArrayDeque<Line>()
    /** The cue on screen now: its start and text. */
    private var open: Pair<Long, String>? = null

    val isEmpty get() = file.isEmpty() && recent.isEmpty() && open == null
    val hasFile get() = file.isNotEmpty()

    fun setFile(key: String, lines: List<Line>) {
        fileFor = key
        file = lines.sortedBy { it.startMs }
    }

    /** A new item: the player's lines go; the file stays only if it's [key]'s. */
    fun reset(key: String?) {
        recent.clear()
        open = null
        if (fileFor != key) {
            file = emptyList()
            fileFor = null
        }
    }

    /** The player now shows [text] (null / blank: nothing), at [positionMs]. */
    fun onCues(positionMs: Long, text: String?) {
        open?.let { (start, t) -> if (positionMs > start) push(Line(start, positionMs, t)) }
        open = text?.trim()?.takeIf { it.isNotEmpty() }?.let { positionMs to it }
        // A jump back: lines from "later" don't belong any more.
        while (recent.isNotEmpty() && recent.last().startMs > positionMs) recent.removeLast()
        while (recent.isNotEmpty() && positionMs - recent.first().endMs > RECENT_MS) recent.removeFirst()
    }

    private fun push(l: Line) {
        val last = recent.lastOrNull()
        if (last != null && last.startMs == l.startMs && last.text == l.text) return
        recent.addLast(l)
    }

    /** What the player showed itself wins (timed to this very file); else the file. */
    private fun lines(): List<Line> =
        if (recent.isNotEmpty() || open != null) recent + listOfNotNull(open?.let { (start, t) -> Line(start, Long.MAX_VALUE, t) })
        else file

    /** The last [n] lines that began before [positionMs], oldest first. */
    fun last(n: Int, positionMs: Long): List<Line> {
        val all = lines()
        val end = firstStartingAfter(all, positionMs - 1)
        return all.subList((end - n).coerceAtLeast(0), end)
    }

    /** What's being said at [positionMs]. */
    fun at(positionMs: Long): List<Line> {
        val all = lines()
        val end = firstStartingAfter(all, positionMs)
        // Lines overlap only a little: a few back is enough.
        return (maxOf(0, end - 4) until end).map { all[it] }.filter { positionMs < it.endMs }
    }

    /** Nothing said within [marginMs] either side of [positionMs]; null when there's nothing to go by. */
    fun quietAt(positionMs: Long, marginMs: Long): Boolean? {
        if (isEmpty) return null
        val all = lines()
        val end = firstStartingAfter(all, positionMs + marginMs)
        return (maxOf(0, end - 6) until end).none { all[it].endMs > positionMs - marginMs }
    }

    /** Index of the first line starting after [ms] (lines are by start). */
    private fun firstStartingAfter(all: List<Line>, ms: Long): Int {
        var lo = 0
        var hi = all.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (all[mid].startMs <= ms) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        const val RECENT_MS = 2 * 60_000L

        private val CUE_TIME = Regex("""(?:(\d{1,3}):)?(\d{1,2}):(\d{2})[,.](\d{1,3})""")
        private val SSA_TIME = Regex("""(\d+):(\d{2}):(\d{2})[.,](\d{1,3})""")
        private val TAGS = Regex("""<[^>]*>|\{\\[^}]*\}""")

        /** An SRT / WebVTT / SSA-ASS file's text as lines (styling tags out). */
        fun parse(text: String): List<Line> {
            val rows = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            return if (rows.any { it.trimStart().startsWith("Dialogue:", ignoreCase = true) }) parseSsa(rows) else parseCues(rows)
        }

        private fun parseCues(rows: List<String>): List<Line> {
            val out = ArrayList<Line>()
            var i = 0
            while (i < rows.size) {
                val row = rows[i++]
                if ("-->" !in row) continue
                val times = CUE_TIME.findAll(row).take(2).map { cueMs(it) }.toList()
                if (times.size < 2) continue
                val body = StringBuilder()
                while (i < rows.size && rows[i].isNotBlank()) {
                    if (body.isNotEmpty()) body.append('\n')
                    body.append(rows[i++].trim())
                }
                clean(body.toString())?.let { out += Line(times[0], times[1], it) }
            }
            return out.sortedBy { it.startMs }
        }

        private fun cueMs(m: MatchResult): Long {
            val (h, mi, s, frac) = m.destructured
            val ms = frac.padEnd(3, '0').take(3).toLong()
            return ((h.ifEmpty { "0" }.toLong() * 60 + mi.toLong()) * 60 + s.toLong()) * 1000 + ms
        }

        private fun parseSsa(rows: List<String>): List<Line> {
            val out = ArrayList<Line>()
            for (row in rows) {
                val t = row.trimStart()
                if (!t.startsWith("Dialogue:", ignoreCase = true)) continue
                // Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text (which may hold commas).
                val f = t.substringAfter(':').split(',', limit = 10)
                if (f.size < 10) continue
                val start = ssaMs(f[1].trim()) ?: continue
                val end = ssaMs(f[2].trim()) ?: continue
                val text = f[9].replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
                clean(text)?.let { out += Line(start, end, it) }
            }
            return out.sortedBy { it.startMs }
        }

        private fun ssaMs(s: String): Long? {
            val m = SSA_TIME.matchEntire(s) ?: return null
            val (h, mi, sec, frac) = m.destructured
            val ms = frac.padEnd(3, '0').take(3).toLong()
            return ((h.toLong() * 60 + mi.toLong()) * 60 + sec.toLong()) * 1000 + ms
        }

        private fun clean(s: String): String? = s.replace(TAGS, "")
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
            .takeIf { it.isNotBlank() }
    }
}
