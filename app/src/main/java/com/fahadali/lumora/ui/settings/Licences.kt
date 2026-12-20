package com.fahadali.lumora.ui.settings

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What Lumora is built with, read from res/raw/third_party_notices.txt: a line
 * "### id | Name | version | licence" starts a library (or a bundled font), "### =id" a licence
 * text, and a line "@=id" inside a library puts that licence text there. The TV app reads the same
 * file (its About panel lists every entry in file order).
 */
object Notices {

    data class Library(val id: String, val name: String, val version: String, val licence: String) {
        /** A bundled typeface (res/font): every one is under the SIL Open Font License. */
        val isFont: Boolean get() = licence.startsWith("OFL")
    }

    /** The app's own licence (About › Open source licence). */
    const val APP_LICENCE = "=gpl-3.0"

    private fun sections(context: Context): Map<String, Pair<String, String>> =
        parse(context.resources.openRawResource(R.raw.third_party_notices).bufferedReader().use { it.readText() })

    /** id → (header line, text). Internal for the test that checks the file. */
    internal fun parse(raw: String): Map<String, Pair<String, String>> {
        val out = LinkedHashMap<String, Pair<String, String>>()
        var header: String? = null
        val body = StringBuilder()
        fun flush() {
            val h = header ?: return
            out[h.substringBefore(" | ").trim()] = h to body.toString().trim('\n')
        }
        for (line in raw.lineSequence()) {
            if (line.startsWith("### ")) {
                flush()
                header = line.removePrefix("### ")
                body.setLength(0)
            } else if (header != null) body.append(line).append('\n')
        }
        flush()
        return out
    }

    fun libraries(context: Context): List<Library> = sections(context).values
        .map { it.first.split(" | ") }
        .filter { it.size == 4 && !it[0].startsWith("=") }
        .map { (id, name, version, licence) -> Library(id.trim(), name.trim(), version.trim(), licence.trim()) }

    /** One library's notice with the licence texts it names, laid out for a phone screen. */
    fun text(context: Context, id: String): String {
        val all = sections(context)
        val body = all[id]?.second ?: return ""
        return body.lines().joinToString("\n") { line ->
            if (line.startsWith("@=")) "\n" + (all[line.removePrefix("@")]?.second.orEmpty()) else line
        }.let(::reflow)
    }

    /**
     * Licence files are wrapped at ~75 characters, which on a 384dp screen breaks every other line
     * in the middle: lines of one paragraph join up again (blank lines still part paragraphs).
     * Internal for the test.
     */
    internal fun reflow(text: String): String = text.split(Regex("\n[ \t]*\n+")).joinToString("\n\n") { block ->
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        buildString {
            lines.forEachIndexed { i, line ->
                if (i > 0) {
                    val prev = lines[i - 1]
                    // Wrapped text runs on; a short line, a line ending in an address, a whole
                    // copyright line ("Copyright 2022 The … Authors (https://…)") or a list item
                    // was meant to end there.
                    val own = prev.length < WRAPPED || prev.startsWith("http") ||
                        prev.substringAfterLast(' ').startsWith("http") ||
                        (prev.startsWith("Copyright ") && (prev.endsWith(")") || prev.endsWith("."))) ||
                        line.startsWith("http") || line.startsWith("* ") || line.startsWith("- ")
                    append(if (own) "\n" else " ")
                }
                append(line)
            }
        }
    }

    /** Shorter than this, a line of a licence file ends where its author ended it. */
    private const val WRAPPED = 60
}

/**
 * Settings › About › Open-source licences: the libraries, then the bundled fonts, each under its
 * subheader as one segmented group; a tap opens the entry's notice (its licence text in full, reflowed).
 */
@Composable
fun LicencesPage() {
    val host = LocalSettingsHost.current
    val context = LocalContext.current
    val libraries by produceState<List<Notices.Library>?>(null) {
        value = withContext(Dispatchers.IO) { Notices.libraries(context) }
    }
    val librariesTitle = stringResource(R.string.licences_libraries)
    val fontsTitle = stringResource(R.string.licences_fonts)
    SettingsPage(title = stringResource(R.string.licences)) {
        val list = libraries
        if (list == null) {
            loading()
            return@SettingsPage
        }
        val (fonts, code) = list.partition { it.isFont }
        for ((key, title, entries) in listOf(Triple("libraries", librariesTitle, code), Triple("fonts", fontsTitle, fonts))) {
            if (entries.isEmpty()) continue
            header(title, key)
            group(key) {
                for (lib in entries) {
                    val line = if (lib.version.isEmpty()) lib.licence else context.getString(R.string.licence_row, lib.version, lib.licence)
                    link(lib.id, lib.name, line) { host.open(noticeKey(lib.id, lib.name)) }
                }
            }
        }
        host.dialog?.takeIf { it.startsWith("notice|") }?.let { key ->
            val (_, id, title) = key.split('|', limit = 3)
            dialog(key) { NoticePrompt(id, title) }
        }
    }
}
