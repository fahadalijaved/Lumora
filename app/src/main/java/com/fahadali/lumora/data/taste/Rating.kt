package com.fahadali.lumora.data.taste

/** What the user said of a title when it ended. "Not for me" is the same one as everywhere else ([TasteStore.dismiss]). */
enum class Rating(internal val mark: Char) { LOVED('L'), FINE('F'), NOT_FOR_ME('N') }

/** The kept list, a line a title ("L stremio:movie:tt1"), newest first. Pure (TasteTest). */
internal object RatingLines {
    fun read(text: String?): Map<String, Rating> = text.orEmpty().lineSequence().mapNotNull { l ->
        val r = Rating.entries.firstOrNull { it.mark == l.firstOrNull() } ?: return@mapNotNull null
        l.drop(2).takeIf { it.isNotBlank() }?.let { it to r }
    }.toMap(LinkedHashMap())

    /** [text] with [key] rated [rating] (null: no longer), at most [cap] titles. */
    fun with(text: String?, key: String, rating: Rating?, cap: Int): String {
        val rest = read(text).filterKeys { it != key }.toList()
        return (listOfNotNull(rating?.let { key to it }) + rest).take(cap).joinToString("\n") { (k, r) -> "${r.mark} $k" }
    }
}
