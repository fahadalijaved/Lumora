package com.fahadali.lumora.data

import java.util.Locale

/** Language codes as they come in streams and addons ("en", "eng", "en-US", "fre" / "fra"…). */
object Lang {
    /** Bibliographic ISO 639-2 codes some files use, mapped to the terminology ones Java knows. */
    private val B_TO_T = mapOf(
        "fre" to "fra", "ger" to "deu", "chi" to "zho", "dut" to "nld", "per" to "fas", "cze" to "ces",
        "gre" to "ell", "rum" to "ron", "slo" to "slk", "alb" to "sqi", "arm" to "hye", "baq" to "eus",
        "bur" to "mya", "geo" to "kat", "ice" to "isl", "mac" to "mkd", "mao" to "mri", "may" to "msa",
        "wel" to "cym", "tib" to "bod",
    )

    /** Same language, whatever the code style; null / "und" never match. */
    fun same(a: String?, b: String?): Boolean {
        val x = iso3(a) ?: return false
        val y = iso3(b) ?: return false
        return x == y
    }

    private fun iso3(code: String?): String? {
        val c = code?.lowercase()?.substringBefore('-')?.substringBefore('_')?.trim()
        if (c.isNullOrEmpty() || c == "und" || c == "mul" || c == "zxx") return null
        B_TO_T[c]?.let { return it }
        return runCatching { Locale(c).isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() } ?: c
    }

    /**
     * [code] as Settings keeps languages (ISO 639-1, the [CHOICES] style: "eng", "fre", "en-US"
     * become "en", "fr"); null for none / "und"; a code Java doesn't know stays as it is.
     */
    fun settingsCode(code: String?): String? {
        val c = code?.lowercase()?.substringBefore('-')?.substringBefore('_')?.trim()
        if (c.isNullOrEmpty() || c == "und" || c == "mul" || c == "zxx") return null
        if (c.length == 2) return c
        val three = B_TO_T[c] ?: c
        return runCatching { Locale.getAvailableLocales().firstOrNull { it.isO3Language == three }?.language }.getOrNull() ?: c
    }

    /** The languages offered in Settings (ISO 639-1), most asked-for first. */
    val CHOICES = listOf(
        "en", "ar", "ur", "hi", "fr", "es", "de", "it", "pt", "ru", "tr", "fa", "bn", "pa", "ta", "te", "ml",
        "ja", "ko", "zh", "nl", "pl", "sv", "id", "ms", "th", "vi", "he", "el", "ro", "uk",
    )

    /** "English", in the language of the phone. */
    fun name(code: String): String =
        runCatching { Locale.forLanguageTag(code).displayLanguage }.getOrNull()?.takeIf { it.isNotBlank() } ?: code
}
