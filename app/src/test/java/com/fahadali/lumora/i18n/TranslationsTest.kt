package com.fahadali.lumora.i18n

import com.fahadali.lumora.data.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * What a translation must hold to (tools/i18n/strings.py writes the files and checks the same): the list in
 * Settings names exactly the languages there are, and no text loses or gains a %1$s, which would crash the
 * screen it is on in that language only. A text that isn't translated yet is fine: it shows in English.
 */
class TranslationsTest {
    private val res = File("src/main/res")
    private val mark = Regex("""%(?:\d+\$)?[,\d.]*[sdf]|%%""")

    private fun marks(text: String) = mark.findAll(text).map { it.value }.sorted().toList()

    /** name -> its texts by form ("" for a plain text, "one" / "other", or a list's line number). */
    private fun load(folder: String): Map<String, Map<String, String>> {
        val out = LinkedHashMap<String, Map<String, String>>()
        File(res, folder).listFiles { f -> f.extension == "xml" }.orEmpty().sorted().forEach { f ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement.childNodes
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as? Element ?: continue
                if (e.getAttribute("translatable") == "false") continue
                val items = e.getElementsByTagName("item").let { l -> (0 until l.length).map { l.item(it) as Element } }
                out[e.getAttribute("name")] = when (e.tagName) {
                    "string" -> mapOf("" to e.textContent)
                    "plurals" -> items.associate { it.getAttribute("quantity") to it.textContent }
                    "string-array" -> items.withIndex().associate { (n, it) -> "$n" to it.textContent }
                    else -> continue
                }
            }
        }
        return out
    }

    private val folders = res.listFiles { f -> f.isDirectory && File(f, "strings.xml").exists() && f.name != "values" }
        .orEmpty().map { it.name }.sorted()

    /** values-pt-rBR -> pt-BR, values-in -> id (Android's old code for Indonesian). */
    private fun tag(folder: String) = Locale.forLanguageTag(folder.removePrefix("values-").replace("-r", "-")).toLanguageTag()

    @Test fun settingsOffersExactlyTheLanguagesThereAre() {
        assertEquals(AppLanguage.ALL.map { it.tag }.filter { it != "en" }.sorted(), folders.map(::tag).sorted())
        AppLanguage.ALL.forEach { assertEquals(it, AppLanguage.of(Locale.forLanguageTag(it.tag))) }
        assertEquals("zh-CN", AppLanguage.of(Locale.forLanguageTag("zh-Hans-CN"))?.tag)
        assertEquals(null, AppLanguage.of(Locale.JAPANESE))
        // Picked with 0-9 digits, Arabic is still Arabic in the list.
        assertEquals("ar", AppLanguage.of(Locale.forLanguageTag(AppLanguage.withDigits("ar")))?.tag)
        assertEquals("12 5", String.format(Locale.forLanguageTag(AppLanguage.withDigits("ar")), "%d %d", 12, 5))
    }

    @Test fun noTranslationLosesAPlaceholder() {
        val english = load("values")
        val wrong = ArrayList<String>()
        for (folder in folders) for ((name, forms) in load(folder)) {
            val source = english[name] ?: run { wrong += "$folder/$name: no such text"; null } ?: continue
            if ("other" in source && "other" !in forms) wrong += "$folder/$name: needs the form \"other\""
            if ("0" in source && forms.keys != source.keys) wrong += "$folder/$name: ${forms.size} lines, the English has ${source.size}"
            for ((form, text) in forms) {
                val want = marks(source[form] ?: source["other"] ?: continue)
                val has = marks(text)
                // "one title": a form for one exact number may leave the number out.
                // In Russian "one" is also 21 and 31, so there it can't say a number in words.
                val exact = setOf("zero", "one", "two") - if (folder == "values-ru") setOf("one") else emptySet()
                val fine = has == want || form in exact && want.containsAll(has) || name == "r3s_link_play"
                if (!fine) wrong += "$folder/$name $form: has $has, the English has $want"
                if (text.isBlank()) wrong += "$folder/$name $form: empty"
                if (Regex("""(?<!\\)'""").containsMatchIn(text)) wrong += "$folder/$name $form: a ' needs a \\ before it"
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
