package com.fahadali.lumora.tv

import com.fahadali.lumora.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The name a title or a person goes by in the catalogues, from the way it was said: "जॉन विक", "جان وک" and "جون ويك" are all
 * John Wick, but a recogniser writes what it hears in the speaker's script, and no film list knows it like that. Wikidata has
 * the names of films and people in every language: asked for the words, it answers with their English name.
 *
 * Asked only for words that aren't in Latin letters, once per search, with nothing but those words (TvAbout's privacy text
 * says so). No answer: [latin], the same sounds in Latin letters, which finds many a name too.
 */
internal object SpokenNames {
    /** [person]: Wikidata knows them as someone, not as a title. */
    data class Name(val text: String, val person: Boolean)

    fun needed(text: String): Boolean = text.any { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }

    /** The languages to ask in, for the script [text] is in; [spoken] ("ur-PK") first when it is written in it. */
    fun languages(text: String, spoken: String?): List<String> {
        val script = text.firstOrNull { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }?.let { Character.UnicodeScript.of(it.code) } ?: return emptyList()
        val all = when (script) {
            Character.UnicodeScript.DEVANAGARI -> listOf("hi", "mr", "ne")
            // Letters only Urdu has.
            Character.UnicodeScript.ARABIC -> if (text.any { it in "ٹڈڑںےہھ" }) listOf("ur") else listOf("ar", "ur", "fa")
            Character.UnicodeScript.BENGALI -> listOf("bn")
            Character.UnicodeScript.TAMIL -> listOf("ta")
            Character.UnicodeScript.TELUGU -> listOf("te")
            Character.UnicodeScript.MALAYALAM -> listOf("ml")
            Character.UnicodeScript.KANNADA -> listOf("kn")
            Character.UnicodeScript.GUJARATI -> listOf("gu")
            Character.UnicodeScript.GURMUKHI -> listOf("pa")
            Character.UnicodeScript.CYRILLIC -> listOf("ru", "uk")
            Character.UnicodeScript.GREEK -> listOf("el")
            Character.UnicodeScript.HEBREW -> listOf("he")
            Character.UnicodeScript.THAI -> listOf("th")
            Character.UnicodeScript.HANGUL -> listOf("ko")
            Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> listOf("ja")
            Character.UnicodeScript.HAN -> listOf("zh", "ja")
            else -> emptyList()
        }
        val first = spoken?.substringBefore('-')?.lowercase()?.takeIf { it in all }
        return if (first == null) all else listOf(first) + (all - first)
    }

    /** What [text] is called in English, the likeliest first; empty: nobody knows it. */
    suspend fun english(http: OkHttpClient, text: String, spoken: String?): List<Name> {
        val languages = languages(text, spoken).take(2)
        if (languages.isEmpty()) return emptyList()
        val answers = withTimeoutOrNull(WAIT_MS) {
            coroutineScope { languages.map { l -> async { ask(http, text, l) } }.map { it.await() } }
        } ?: return emptyList()
        return answers.flatten().distinctBy { it.text.lowercase() }
    }

    private suspend fun ask(http: OkHttpClient, text: String, language: String): List<Name> = withContext(Dispatchers.IO) {
        try {
            val url = "https://www.wikidata.org/w/api.php".toHttpUrl().newBuilder()
                .addQueryParameter("action", "wbsearchentities").addQueryParameter("search", text)
                .addQueryParameter("language", language).addQueryParameter("uselang", "en")
                .addQueryParameter("type", "item").addQueryParameter("limit", "8").addQueryParameter("format", "json").build()
            val request = Request.Builder().url(url).header("User-Agent", "Lumora/${BuildConfig.VERSION_NAME} (Android TV)").build()
            http.newCall(request).execute().use { r -> if (r.isSuccessful) read(r.body?.string().orEmpty()) else emptyList() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Films, series and film people out of Wikidata's answer, in its order, titles before the villages and gods of the same
     * name (Sholay the film, not Cholet the commune). Nothing of the kind: what there is.
     */
    internal fun read(json: String): List<Name> {
        val found = com.google.gson.JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject?.get("search")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        fun com.google.gson.JsonObject.text(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
        val all = found.mapNotNull { e -> e.takeIf { it.isJsonObject }?.asJsonObject }.mapNotNull { o ->
            val label = o.text("label")
            if (label.isEmpty() || needed(label)) null else label to o.text("description").lowercase()
        }
        val titles = all.filter { (_, d) -> TITLES.any { it in d } && NOT_TITLES.none { it in d } }
        val people = all.filter { (_, d) -> PEOPLE.any { it in d } }
        // Whoever comes first in the answer is who is best known by these words.
        val ranked = all.filter { it in titles || it in people }.map { Name(it.first, it in people && it !in titles) }
        return ranked.ifEmpty { all.take(1).map { Name(it.first, false) } }
    }

    /** The same sounds in Latin letters ("شعلے" -> "shle"): a last try. Android 10 and newer. */
    fun latin(text: String): String? = if (android.os.Build.VERSION.SDK_INT < 29) null else runCatching {
        android.icu.text.Transliterator.getInstance("Any-Latin; Latin-ASCII").transliterate(text).trim().takeIf { it.isNotEmpty() && !needed(it) }
    }.getOrNull()

    private const val WAIT_MS = 4_000L
    private val TITLES = listOf("film", "movie", "television", "tv series", "series", "sitcom", "anime", "miniseries", "drama", "franchise", "documentary")
    private val NOT_TITLES = listOf("soundtrack", "album", "song", "video game", "filmography", "actor", "actress", "director", "novel", "character", "book series", "comic")
    private val PEOPLE = listOf("actor", "actress", "director", "comedian", "filmmaker", "film producer", "screenwriter", "singer")
}
