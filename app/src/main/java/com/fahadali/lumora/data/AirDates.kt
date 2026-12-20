package com.fahadali.lumora.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Release / air dates as addons and providers send them ("2019-04-14T01:00:00.000Z", "2019-04-14"). */
object AirDates {

    /** Epoch millis, or null when there's no date (or it can't be read). */
    fun parse(s: String?): Long? {
        val t = s?.trim()?.takeIf { it.length >= 10 } ?: return null
        runCatching { return Instant.parse(t).toEpochMilli() }
        // A plain day (Xtream, some addons): midnight UTC that day.
        return runCatching { LocalDate.parse(t.take(10)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
    }

    /** Not out yet at [now]: an episode / film with an air date still to come. */
    fun upcoming(date: Long?, now: Long = System.currentTimeMillis()): Boolean = date != null && date > now
}
