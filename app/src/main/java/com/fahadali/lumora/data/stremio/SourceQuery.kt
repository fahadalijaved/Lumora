package com.fahadali.lumora.data.stremio

/**
 * Searching a sources list ("bluray 2160"): every word must appear in the release text.
 * Punctuation and spaces don't matter, so "blu-ray", "bluray" and "blu ray" all match "BluRay".
 */
object SourceQuery {
    private val nonAlnum = Regex("[^a-z0-9]")

    fun matches(query: String, vararg fields: String?): Boolean {
        val words = query.lowercase().split(' ', '\t').filter { it.isNotBlank() }
        if (words.isEmpty()) return true
        val hay = fields.filterNotNull().joinToString(" ").lowercase()
        val flat = hay.replace(nonAlnum, "")
        return words.all { w -> w in hay || w.replace(nonAlnum, "").let { it.isNotEmpty() && it in flat } }
    }
}
