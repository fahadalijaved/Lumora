package com.fahadali.lumora.player

/**
 * Addons answer a dead link (an expired debrid link, "IP doesn't match", "not found") with a short
 * video saying so, not an error. Played as the film, its few seconds wiped the resume point (under
 * 30 s counts as barely started) and, at its end, ticked the title watched (an episode even rolled
 * on to the next one). The player skips such a source instead ([PlayerActivity.playingErrorClip]).
 */
object ErrorClip {
    /** A film / episode stream shorter than this is an error clip. */
    const val SHORT_MS = 60_000L

    /** A title that ran at least this long last time: a stream under half of that is an error clip. */
    const val LONG_RUN_MS = 10 * 60_000L

    /** [durationMs]: the stream's; [lastRunMs]: how long the title ran last time, when known. */
    fun looksLike(durationMs: Long, lastRunMs: Long?): Boolean =
        durationMs in 1 until SHORT_MS ||
            (lastRunMs != null && lastRunMs >= LONG_RUN_MS && durationMs in 1 until lastRunMs / 2)
}
