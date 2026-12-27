package com.fahadali.lumora.data.update

import android.content.Context
import android.util.Log
import com.fahadali.lumora.BuildConfig

/**
 * What changed, version by version, in the app itself (`assets/changes.md`, one per app: the phone's and the TV's), so it can be
 * read any time and offline (the owner, 2026-12-27: "once you miss it there is no way to know the current builds changelog").
 * The nightly's notes on GitHub are made from the same file (tools/changes/changes.py).
 *
 * `# next` is what no numbered release has yet, `# 0.1.6 · 2026-12-27` a release; under it `## New`, `## Better`, `## Fixed`, a
 * line each: `- **In short.** And a little more.`
 */
object Changes {
    enum class Kind { NEW, BETTER, FIXED }

    /** [lead]: its first words, set apart ("" when it has none). */
    data class Line(val lead: String, val text: String)
    data class Part(val kind: Kind, val lines: List<Line>)

    /** [name] null: not in a numbered release yet. [date] as written, `2026-12-27`. */
    data class Version(val name: String?, val date: String?, val parts: List<Part>)

    @Volatile private var read: List<Version>? = null

    /** Newest first. Reads a small file the first time. */
    fun all(context: Context): List<Version> = read ?: try {
        parse(context.assets.open("changes.md").bufferedReader().use { it.readText() }).also { read = it }
    } catch (e: Exception) {
        Log.w("Lumora", "changes: not readable", e)
        emptyList()
    }

    fun parse(text: String): List<Version> {
        val out = ArrayList<Version>()
        var name: String? = null
        var date: String? = null
        var body: StringBuilder? = null
        fun flush() {
            body?.let { b -> partsOf(b.toString()).takeIf { it.isNotEmpty() }?.let { out += Version(name, date, it) } }
        }
        for (line in text.lineSequence()) {
            if (line.startsWith("# ")) {
                flush()
                val head = line.removePrefix("# ").split('·').map { it.trim() }
                name = head[0].takeIf { it != NEXT }
                date = head.getOrNull(1)
                body = StringBuilder()
            } else body?.append(line)?.append('\n')
        }
        flush()
        return out
    }

    /**
     * The groups in a release's notes on GitHub ("What's new", "Better", "Fixed", or the three inside the first); the rest of them
     * (downloads, what the channel is) isn't for the app. Empty: not written this way.
     */
    fun partsOf(markdown: String): List<Part> {
        val found = LinkedHashMap<Kind, ArrayList<Line>>()
        var kind: Kind? = null
        var open: StringBuilder? = null
        fun flush() {
            val said = open?.toString()?.trim()
            open = null
            if (!said.isNullOrEmpty()) kind?.let { k -> found.getOrPut(k) { ArrayList() } += line(said) }
        }
        for (raw in markdown.replace("\r\n", "\n").lineSequence()) {
            val t = raw.trim()
            when {
                t.startsWith("#") -> {
                    flush()
                    kind = kindOf(t.trimStart('#').trim())
                }
                t == "---" -> {
                    flush()
                    kind = null
                }
                t.startsWith("- ") || t.startsWith("* ") -> {
                    flush()
                    open = StringBuilder(t.drop(2))
                }
                t.isEmpty() -> flush()
                // A line wrapped by hand goes on.
                else -> open?.append(' ')?.append(t)
            }
        }
        flush()
        return Kind.entries.mapNotNull { k -> found[k]?.let { Part(k, it) } }
    }

    private fun kindOf(heading: String): Kind? = when (heading.lowercase().replace('’', '\'')) {
        "what's new", "new" -> Kind.NEW
        "better" -> Kind.BETTER
        "fixed" -> Kind.FIXED
        else -> null
    }

    private val LEAD = Regex("^\\*\\*(.+?)\\*\\*\\s*(.*)$")

    private fun line(said: String): Line {
        val m = LEAD.matchEntire(said) ?: return Line("", Updates.plain(said))
        return Line(Updates.plain(m.groupValues[1]), Updates.plain(m.groupValues[2]))
    }

    /** The version that is installed: its own, else what no release has yet (a nightly, a TV beta), else the newest there is. */
    fun installed(all: List<Version>, running: String = BuildConfig.VERSION_NAME): Version? {
        val number = running.takeWhile { it.isDigit() || it == '.' }
        return all.firstOrNull { it.name == number } ?: all.firstOrNull { it.name == null } ?: all.firstOrNull()
    }

    // ── Shown once after an update ──

    /** A line's own mark: what it says, not where it stands (a release takes over the lines of `# next`). */
    private fun mark(l: Line) = Integer.toHexString((l.lead + "|" + l.text).hashCode())

    internal fun marks(all: List<Version>): Set<String> = all.flatMapTo(LinkedHashSet()) { v -> v.parts.flatMap { p -> p.lines.map(::mark) } }

    /** Only what isn't in [seen]. */
    internal fun unseen(all: List<Version>, seen: Set<String>): List<Version> = all.mapNotNull { v ->
        val parts = v.parts.mapNotNull { p -> p.lines.filter { mark(it) !in seen }.takeIf { it.isNotEmpty() }?.let { Part(p.kind, it) } }
        if (parts.isEmpty()) null else v.copy(parts = parts)
    }

    /**
     * What this update brought, to be shown once; empty: nothing to say (the same version as last time, a first install, or an
     * update without a word about it). Until it was shown ([markSeen]) it is asked for again.
     */
    fun sinceLastTime(context: Context): List<Version> {
        val prefs = Updates.prefs(context)
        if (prefs.getString(KEY_VERSION, null) == BuildConfig.VERSION_NAME) return emptyList()
        val all = all(context)
        val seen = prefs.getString(KEY_LINES, null)
        val new = when {
            seen != null -> unseen(all, seen.split(' ').toSet())
            // Never kept before: a new install has nothing to catch up on, an update says what this version is.
            justInstalled(context) -> emptyList()
            else -> listOfNotNull(installed(all))
        }
        if (new.isEmpty()) markSeen(context)
        return new
    }

    fun markSeen(context: Context) {
        Updates.prefs(context).edit()
            .putString(KEY_VERSION, BuildConfig.VERSION_NAME)
            .putString(KEY_LINES, marks(all(context)).joinToString(" "))
            .apply()
    }

    private fun justInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).let { it.firstInstallTime == it.lastUpdateTime }
    }.getOrDefault(true)

    private const val NEXT = "next"
    internal const val KEY_VERSION = "changes_seen_version"
    internal const val KEY_LINES = "changes_seen_lines"
}
