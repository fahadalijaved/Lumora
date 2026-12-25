package com.fahadali.lumora.player

/** One chapter of a film: where it starts, and its name (null: the file gives none worth showing). */
data class Chapter(val startMs: Long, val name: String?)

/**
 * The chapters a film's file carries. Media3 1.9 doesn't read them, so this does, from as little of the file as it can: its first
 * [HEAD] bytes, then the one place those point to. Matroska (Chapters, found through the SeekHead) and MP4 (the `chpl` list in
 * moov/udta). Anything else, or anything odd in the file, is no chapters. Pure but for [Bytes]: unit-tested on real files.
 */
object Chapters {
    /** Up to [count] bytes of the file from [at]; fewer at its end, none where it can't or shouldn't be read. */
    fun interface Bytes {
        fun read(at: Long, count: Int): ByteArray
    }

    const val HEAD = 64 * 1024
    /** A chapter list is a few KB; one that says it is bigger than this isn't read. */
    private const val MOST = 512 * 1024
    private const val MAX_CHAPTERS = 400

    fun read(file: Bytes): List<Chapter> {
        val head = file.read(0, HEAD)
        val found = when {
            head.size < 16 -> emptyList()
            u32(head, 0) == EBML -> matroska(file, head)
            u32(head, 4) == FTYP -> mp4(file)
            else -> emptyList()
        }
        return tidy(found)
    }

    /** In order, one per moment, and only if there are at least two: a single one says nothing. */
    internal fun tidy(all: List<Chapter>): List<Chapter> {
        val out = all.filter { it.startMs >= 0 }.sortedBy { it.startMs }.distinctBy { it.startMs / 1000 }.map { it.copy(name = nameOf(it.name)) }
        return if (out.size < 2) emptyList() else out
    }

    /** A name that only counts ("Chapter 07") or repeats the time ("00:12:31.500") is none: the app says "Chapter 7" in its own language. */
    internal fun nameOf(raw: String?): String? {
        val s = raw?.trim { it <= ' ' }.orEmpty()
        return s.takeIf { it.isNotEmpty() && !COUNTS.matches(it) }
    }

    private val COUNTS = Regex("(?i)(chapter|kapitel|chapitre|cap[ií]tulo|capitolo)?[\\s_.-]*\\d{1,3}|\\d{1,2}:\\d{2}(:\\d{2})?([.,]\\d+)?")

    /** Which chapter [positionMs] is in: its place in [chapters], or -1 before the first. */
    fun at(chapters: List<Chapter>, positionMs: Long): Int {
        var i = chapters.size - 1
        while (i >= 0 && chapters[i].startMs > positionMs) i--
        return i
    }

    /** Where the timeline is cut: every start inside the film, as fractions of it. */
    fun cuts(chapters: List<Chapter>, durationMs: Long): List<Float> =
        if (durationMs <= 0) emptyList() else chapters.filter { it.startMs in 1 until durationMs }.map { it.startMs.toFloat() / durationMs }

    // ── Matroska ──

    private const val EBML = 0x1A45DFA3L
    private const val SEGMENT = 0x18538067L
    private const val SEEK_HEAD = 0x114D9B74L
    private const val SEEK = 0x4DBBL
    private const val SEEK_ID = 0x53ABL
    private const val SEEK_POSITION = 0x53ACL
    private const val CLUSTER = 0x1F43B675L
    private const val CHAPTERS = 0x1043A770L
    private const val EDITION = 0x45B9L
    private const val EDITION_DEFAULT = 0x45DBL
    private const val ATOM = 0xB6L
    private const val ATOM_START = 0x91L
    private const val ATOM_HIDDEN = 0x98L
    private const val ATOM_ENABLED = 0x4598L
    private const val DISPLAY = 0x80L
    private const val DISPLAY_TEXT = 0x85L

    /** An element: its data is [from] until [from] + [size]; [size] -1: not said (a live recording's segment). */
    private class El(val id: Long, val from: Int, val size: Long)

    private fun element(b: ByteArray, at: Int): El? {
        if (at < 0 || at >= b.size) return null
        val idLen = Integer.numberOfLeadingZeros(b[at].toInt() and 0xFF) - 23
        if (idLen > 4 || at + idLen >= b.size) return null
        val id = number(b, at, idLen)
        val s = at + idLen
        val first = b[s].toInt() and 0xFF
        val len = Integer.numberOfLeadingZeros(first) - 23
        if (len > 8 || s + len > b.size) return null
        val mask = (1L shl (7 * len)) - 1
        val size = number(b, s, len) and mask
        return El(id, s + len, if (size == mask) -1 else size)
    }

    /** The elements of [from] until [to] that are whole in [b]. */
    private inline fun each(b: ByteArray, from: Int, to: Int, on: (El) -> Unit) {
        var at = from
        while (at < to) {
            val e = element(b, at) ?: return
            if (e.size < 0 || e.from + e.size > to) return
            on(e)
            at = e.from + e.size.toInt()
        }
    }

    private fun matroska(file: Bytes, head: ByteArray): List<Chapter> {
        val top = element(head, 0) ?: return emptyList()
        if (top.size !in 0 until head.size) return emptyList()
        val segment = element(head, top.from + top.size.toInt())?.takeIf { it.id == SEGMENT } ?: return emptyList()
        var pointed = -1L
        var second = -1L
        var at = segment.from
        while (true) {
            val e = element(head, at) ?: break
            if (e.id == CLUSTER || e.size < 0) break
            val whole = e.from + e.size <= head.size
            if (e.id == CHAPTERS) return if (whole) editions(head, e) else chaptersAt(file, at.toLong())
            if (e.id == SEEK_HEAD && whole) seeks(head, e) { id, pos ->
                if (id == CHAPTERS) pointed = segment.from + pos
                if (id == SEEK_HEAD) second = segment.from + pos
            }
            if (!whole) break
            at = e.from + e.size.toInt()
        }
        if (pointed < 0 && second > 0) {
            val b = file.read(second, 4096)
            element(b, 0)?.takeIf { it.id == SEEK_HEAD && it.size >= 0 && it.from + it.size <= b.size }?.let { e ->
                seeks(b, e) { id, pos -> if (id == CHAPTERS) pointed = segment.from + pos }
            }
        }
        return if (pointed > 0) chaptersAt(file, pointed) else emptyList()
    }

    private inline fun seeks(b: ByteArray, head: El, on: (Long, Long) -> Unit) = each(b, head.from, head.from + head.size.toInt()) { s ->
        if (s.id == SEEK) {
            var id = -1L
            var pos = -1L
            each(b, s.from, s.from + s.size.toInt()) {
                if (it.id == SEEK_ID) id = uint(b, it)
                if (it.id == SEEK_POSITION) pos = uint(b, it)
            }
            if (pos >= 0) on(id, pos)
        }
    }

    private fun chaptersAt(file: Bytes, at: Long): List<Chapter> {
        var b = file.read(at, 16 * 1024)
        val e = element(b, 0)?.takeIf { it.id == CHAPTERS && it.size in 1..MOST } ?: return emptyList()
        val need = e.from + e.size.toInt()
        if (need > b.size) b = file.read(at, need)
        return if (need > b.size) emptyList() else editions(b, e)
    }

    /** The default edition's chapters, else the first one's. */
    private fun editions(b: ByteArray, chapters: El): List<Chapter> {
        var best: List<Chapter>? = null
        each(b, chapters.from, chapters.from + chapters.size.toInt()) { ed ->
            if (ed.id != EDITION) return@each
            var default = false
            val atoms = ArrayList<Chapter>()
            each(b, ed.from, ed.from + ed.size.toInt()) {
                if (it.id == EDITION_DEFAULT) default = uint(b, it) == 1L
                if (it.id == ATOM && atoms.size < MAX_CHAPTERS) atom(b, it)?.let(atoms::add)
            }
            if (atoms.isNotEmpty() && (best == null || default)) best = atoms
            if (default && atoms.isNotEmpty()) return atoms
        }
        return best.orEmpty()
    }

    private fun atom(b: ByteArray, a: El): Chapter? {
        var start = -1L
        var name: String? = null
        var shown = true
        each(b, a.from, a.from + a.size.toInt()) { e ->
            when (e.id) {
                ATOM_START -> start = uint(b, e) / 1_000_000
                ATOM_HIDDEN -> if (uint(b, e) == 1L) shown = false
                ATOM_ENABLED -> if (uint(b, e) == 0L) shown = false
                DISPLAY -> if (name == null) each(b, e.from, e.from + e.size.toInt()) {
                    if (it.id == DISPLAY_TEXT) name = String(b, it.from, it.size.toInt(), Charsets.UTF_8).trimEnd('\u0000')
                }
            }
        }
        return if (shown && start >= 0) Chapter(start, name) else null
    }

    private fun uint(b: ByteArray, e: El): Long = if (e.size in 1..8) number(b, e.from, e.size.toInt()) else 0L

    // ── MP4 ──

    private const val FTYP = 0x66747970L
    private const val MOOV = 0x6D6F6F76L
    private const val UDTA = 0x75647461L
    private const val CHPL = 0x6368706CL
    /** Boxes stepped over in search of one: each is a small read of its own. */
    private const val MAX_STEPS = 24

    private fun mp4(file: Bytes): List<Chapter> {
        val moov = box(file, 0, Long.MAX_VALUE, MOOV) ?: return emptyList()
        val udta = box(file, moov.first, moov.second, UDTA) ?: return emptyList()
        val size = udta.second - udta.first
        if (size !in 9..MOST) return emptyList()
        val b = file.read(udta.first, size.toInt())
        var at = 0
        while (at + 8 <= b.size) {
            val s = u32(b, at)
            if (s < 8 || at + s > b.size) return emptyList()
            if (u32(b, at + 4) == CHPL) return chpl(b, at + 8, at + s.toInt())
            at += s.toInt()
        }
        return emptyList()
    }

    /** Where the inside of the box [type] lies (from, to), looking from [from] at the boxes side by side there. */
    private fun box(file: Bytes, from: Long, to: Long, type: Long): Pair<Long, Long>? {
        var at = from
        repeat(MAX_STEPS) {
            if (at + 8 > to) return null
            val h = file.read(at, 16)
            if (h.size < 8) return null
            var size = u32(h, 0)
            var inside = 8
            if (size == 1L) {
                if (h.size < 16) return null
                size = number(h, 8, 8)
                inside = 16
            }
            if (u32(h, 4) == type) return if (size == 0L) null else (at + inside) to (at + size)
            if (size < inside) return null
            at += size
        }
        return null
    }

    /** version, flags, (version 1: four more), how many, then each: its start in 100 ns, its name's length, its name. */
    private fun chpl(b: ByteArray, from: Int, to: Int): List<Chapter> {
        var at = from + if (b[from].toInt() == 0) 4 else 8
        if (at >= to) return emptyList()
        val n = b[at++].toInt() and 0xFF
        val out = ArrayList<Chapter>(n)
        repeat(n) {
            if (at + 9 > to) return out
            val start = number(b, at, 8) / 10_000
            val len = b[at + 8].toInt() and 0xFF
            at += 9
            if (at + len > to) return out
            out += Chapter(start, String(b, at, len, Charsets.UTF_8))
            at += len
        }
        return out
    }

    private fun u32(b: ByteArray, at: Int): Long = if (at + 4 <= b.size) number(b, at, 4) else -1L

    private fun number(b: ByteArray, at: Int, len: Int): Long {
        var v = 0L
        for (i in 0 until len) v = (v shl 8) or (b[at + i].toLong() and 0xFF)
        return v
    }
}
