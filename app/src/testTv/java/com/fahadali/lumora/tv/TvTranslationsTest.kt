package com.fahadali.lumora.tv

import com.fahadali.lumora.data.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** The TV's own text in every language Settings offers (tools/i18n/strings.py --tv), and no placeholder lost on the way. */
class TvTranslationsTest {
    private val mark = Regex("""%(?:\d+\$)?[,\d.]*[sdf]|%%""")

    private fun marks(text: String) = mark.findAll(text).map { it.value }.sorted().toList()

    private fun load(folder: String): Map<String, Map<String, String>> {
        val out = LinkedHashMap<String, Map<String, String>>()
        File(folder).listFiles { f -> f.extension == "xml" }.orEmpty().sorted().forEach { f ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement.childNodes
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as? Element ?: continue
                val items = e.getElementsByTagName("item").let { l -> (0 until l.length).map { l.item(it) as Element } }
                out[e.getAttribute("name")] = when (e.tagName) {
                    "string" -> mapOf("" to e.textContent)
                    "plurals" -> items.associate { it.getAttribute("quantity") to it.textContent }
                    else -> continue
                }
            }
        }
        return out
    }

    private val folders = File("src/tv/res").listFiles { f -> f.isDirectory && f.name.startsWith("values-") && File(f, "strings.xml").exists() }.orEmpty().map { it.name }.sorted()

    private fun tag(folder: String) = Locale.forLanguageTag(folder.removePrefix("values-").replace("-r", "-")).toLanguageTag()

    @Test
    fun theTvSpeaksEveryLanguageItOffers() =
        assertEquals(AppLanguage.ALL.map { it.tag }.filter { it != "en" }.sorted(), folders.map(::tag).sorted())

    @Test
    fun noTranslationLosesAPlaceholder() {
        val english = load("src/main/res/values") + load("src/tv/res/values")
        val wrong = ArrayList<String>()
        for (folder in folders) for ((name, forms) in load("src/tv/res/$folder")) {
            val source = english[name] ?: run { wrong += "$folder/$name: no such text"; null } ?: continue
            if ("other" in source && "other" !in forms) wrong += "$folder/$name: needs the form \"other\""
            for ((form, text) in forms) {
                val want = marks(source[form] ?: source["other"] ?: continue)
                val has = marks(text)
                // A form for one exact number may say it in words; in Russian "one" is also 21 and 31.
                val exact = setOf("zero", "one", "two") - if (folder == "values-ru") setOf("one") else emptySet()
                if (has != want && !(form in exact && want.containsAll(has))) wrong += "$folder/$name $form: has $has, the English has $want"
                if (text.isBlank()) wrong += "$folder/$name $form: empty"
                if (Regex("""(?<!\\)'""").containsMatchIn(text)) wrong += "$folder/$name $form: a ' needs a \\ before it"
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
