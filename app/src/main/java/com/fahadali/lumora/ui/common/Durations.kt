package com.fahadali.lumora.ui.common

/** Provider runtimes ("01:52:00", "1:52", "112 min", "112") as "1h 52m". */
object Durations {
    private val HMS = Regex("^(\\d{1,2}):(\\d{2}):(\\d{2})$")
    private val HM = Regex("^(\\d{1,2}):(\\d{2})$")
    private val MIN = Regex("^(\\d+)\\s*(min|mins|m)?\\.?$", RegexOption.IGNORE_CASE)

    fun pretty(raw: String?): String? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val minutes = HMS.matchEntire(s)?.groupValues?.let { it[1].toInt() * 60 + it[2].toInt() }
            ?: HM.matchEntire(s)?.groupValues?.let { it[1].toInt() * 60 + it[2].toInt() }
            ?: MIN.matchEntire(s)?.groupValues?.get(1)?.toInt()
            ?: return s
        if (minutes <= 0) return null
        return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
    }
}
