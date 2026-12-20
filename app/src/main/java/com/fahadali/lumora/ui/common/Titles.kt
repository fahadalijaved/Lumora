package com.fahadali.lumora.ui.common

/**
 * Display titles without IPTV provider noise: "EN: Last Reckoning (2026)" -> "Last Reckoning",
 * "|PL| CUDAK" -> "CUDAK", "[4K] Dune (2021)" -> "Dune". The year comes back via [year] so it
 * can go in the meta line instead. Raw names are kept everywhere else (search, sorting).
 */
object Titles {
    // Language / provider tags at the start: "EN:", "EN -", "EN|", "|EN|", "[EN]", "4K-EN:", "NF:".
    private val PREFIX = Regex(
        """^\s*(?:\|[^|]{1,8}\||\[[^\]]{1,8}]|[A-Z0-9][A-Z0-9+\-]{0,6}\s*(?::|\||\s-\s))\s*"""
    )
    private val YEAR = Regex("""\s*[(\[](19\d{2}|20\d{2})[)\]]\s*$""")

    fun clean(name: String): String {
        var s = name.trim()
        // Strip up to two stacked tags ("4K | EN: Title").
        repeat(2) {
            val m = PREFIX.find(s) ?: return@repeat
            val rest = s.substring(m.range.last + 1)
            if (rest.isNotBlank()) s = rest
        }
        val withoutYear = YEAR.replace(s, "")
        return withoutYear.ifBlank { s }.trim()
    }

    /** "Dune (2021)" -> "2021". */
    fun year(name: String): String? = YEAR.find(name.trim())?.groupValues?.get(1)
}
