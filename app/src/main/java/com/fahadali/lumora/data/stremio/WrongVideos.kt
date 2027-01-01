package com.fahadali.lumora.data.stremio

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * "Wrong video": sources that turned out to be another film or episode. Kept per title (the same file can be right for
 * another one), by what stays the same about a file: a debrid link is a new one every time. Kept the same on paired
 * devices (PluginsArea).
 */
class WrongVideos(private val prefs: SharedPreferences) {

    /** Every mark: the title's key and the file's id. Newest last. */
    fun all(): List<Pair<String, String>> = prefs.getString(KEY, null).orEmpty().split('\n').mapNotNull { l ->
        l.split(SEP).takeIf { it.size == 2 && it.none(String::isEmpty) }?.let { it[0] to it[1] }
    }

    fun put(title: String, file: String, wrong: Boolean) = putAll(title, listOf(file), wrong)

    fun mark(title: String, s: StreamItem, wrong: Boolean) = putAll(title, ids(s), wrong)

    private fun putAll(title: String, files: List<String>, wrong: Boolean) = synchronized(LOCK) {
        val changed = files.map { title to it }
        val now = all() - changed.toSet() + if (wrong) changed else emptyList()
        prefs.edit { putString(KEY, now.takeLast(MOST).joinToString("\n") { (t, f) -> t + SEP + f }) }
    }

    /** [list] with the ones marked for [title] saying so ([StreamItem.wrong]). */
    fun flag(title: String, list: List<StreamItem>): List<StreamItem> {
        val files = all().mapNotNullTo(HashSet()) { (t, f) -> f.takeIf { t == title } }
        return if (files.isEmpty()) list else list.map { s -> if (ids(s).any { it in files }) s.copy(wrong = true) else s }
    }

    companion object {
        private const val KEY = "wrong_videos"
        private const val SEP = '\u001F'
        private const val MOST = 1_000
        private val LOCK = Any()
        /** Said anew with every answer: how many share it, and the addon's own pictures. */
        private val MOVING = Regex("""👤\s*\d+""")
        private val SIGNS = Regex("""[^\p{L}\p{N}.]+""")

        /** What [s] is known by, any of them is enough: the torrent's file, its file name; without either, all it says of itself. */
        fun ids(s: StreamItem): List<String> {
            val out = ArrayList<String>(2)
            s.infoHash?.takeIf { it.isNotBlank() }?.let { out += "t:${it.lowercase()}:${s.fileIdx ?: 0}" }
            s.filename?.trim()?.lowercase()?.takeIf { it.length >= NAME_MIN }?.let { out += "f:" + it.clean() }
            if (out.isEmpty()) {
                val says = listOfNotNull(s.name, s.title).joinToString(" ").replace(MOVING, " ").replace(SIGNS, " ").trim().lowercase()
                out += if (says.length >= NAME_MIN) "n:${s.addonName.clean()}:$says" else "u:${s.url.orEmpty().clean()}"
            }
            return out
        }

        /** "video.mkv" is anybody's name. */
        private const val NAME_MIN = 12
        private fun String.clean() = replace('\n', ' ').replace(SEP, ' ')
    }
}
