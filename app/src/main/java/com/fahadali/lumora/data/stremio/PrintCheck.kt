package com.fahadali.lumora.data.stremio

/**
 * What print a title can actually be watched in: a real one (BluRay / WEB-DL / HDTV, 4K or HD), or
 * only a cam-grade recording (CAM, TS / HDTS, TC, a screener) — the "crap" a fresh release has for
 * its first weeks. The hero cards wear it, so a title's print is known BEFORE it is tapped.
 *
 * The grade comes from what the sources say about themselves, read by [StreamInfo] (release and
 * resolution), or from an IPTV row's own name ([ofText]: Xtream names carry "CAM", "HDTS" too).
 * Nothing is downloaded or probed: a release that lies about itself is believed, as everywhere else.
 */
object PrintCheck {

    /** The label a card wears ("4K", "HD", "CAM", "HDTS"); [cam] marks a cam-grade print. */
    data class Print(val label: String, val cam: Boolean)

    /** Which cam-grade word a release used, so the card says the one the source says. */
    private val CAM_WORD = Regex("""\b(hdts|hdcam|camrip|telesync|telecine|dvdscr|screener|scr|cam|ts|tc)\b""")

    private val CAM_LABEL = mapOf(
        "hdts" to "HDTS", "hdcam" to "HDCAM", "camrip" to "CAM", "telesync" to "TS",
        "telecine" to "TC", "dvdscr" to "SCR", "screener" to "SCR", "scr" to "SCR",
        "cam" to "CAM", "ts" to "TS", "tc" to "TC",
    )

    /**
     * The best print a list of sources holds, or null when nothing says: the best release wins
     * (REMUX / BluRay / WEB-DL over a rip over a cam), its resolution names it. A list with a real
     * print NEVER reads as cam, however many cam copies it also holds — one good source is enough.
     */
    fun of(infos: List<StreamInfo>): Print? {
        if (infos.isEmpty()) return null
        val best = infos.maxWithOrNull(compareBy({ it.release }, { it.resolution })) ?: return null
        // Only cam-grade sources anywhere: the card warns, with the word the source used.
        if (best.release == 0) return Print(camLabel(best.title) ?: "CAM", cam = true)
        return Print(
            when {
                best.resolution >= 4 -> "4K"
                best.resolution >= 2 -> "HD"
                best.resolution == 1 -> "SD"
                // A real release that never says its size: "HD" would be a guess, so say nothing.
                else -> return null
            },
            cam = false,
        )
    }

    /**
     * A print read out of one piece of text (an IPTV row's name, a file name). Only a cam-grade
     * word is taken: "1080p" in an Xtream name says what the list calls it, not what it is.
     */
    fun ofText(text: String?): Print? {
        val low = text?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        return camLabel(low)?.let { Print(it, cam = true) }
    }

    private fun camLabel(text: String?): String? {
        val m = CAM_WORD.find(text?.lowercase().orEmpty()) ?: return null
        return CAM_LABEL[m.groupValues[1]]
    }
}
