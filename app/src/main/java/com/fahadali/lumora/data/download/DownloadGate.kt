package com.fahadali.lumora.data.download

import com.fahadali.lumora.player.ErrorClip

/**
 * Whether a finished direct download is really the title (W6-DLFIX, root cause 1). Every byte
 * that was asked for arriving proves nothing: a ~5 MB answer (an addon's error clip, a
 * placeholder, the first 5 MB of the film over a connection that closed cleanly) used to become
 * "Downloaded" and then blocked any new download of the title. Pure: the caller measures the file
 * on disk and reads its duration.
 */
object DownloadGate {
    enum class Verdict {
        /** The whole title: it may become DONE. */
        OK,
        /** The addon's short "link is dead" video (or Xtream's equivalent): not the title. */
        ERROR_CLIP,
        /** Fewer (or more) bytes on disk than the source said it has: fetch it again. */
        TRUNCATED,
        /** Not a video of the title at all (a page, a few MB of something, a placeholder). */
        BAD_FILE,
    }

    /** Below this, a file whose duration can't be read isn't a film or an episode. */
    const val UNREADABLE_MIN_BYTES = 20L * 1024 * 1024

    /** Below this many bits per second over its duration, it isn't the title (the head of an MKV that names the full runtime). */
    const val MIN_BITRATE_BPS = 150_000L

    /**
     * [bytesOnDisk]: File.length() of what was written (never total / done). [total]: the size the
     * server gave (0 or less: unknown). [expectedBytes]: the size the addon advertised.
     * [durationMs]: what MediaMetadataRetriever read (null: unreadable). [lastRunMs]: how long the
     * title ran last time in its own profile. [stremio]: an addon source (it has other sources to
     * choose; an Xtream link doesn't).
     */
    fun judge(
        bytesOnDisk: Long,
        total: Long,
        expectedBytes: Long?,
        durationMs: Long?,
        lastRunMs: Long?,
        stremio: Boolean,
    ): Verdict {
        if (total > 0 && bytesOnDisk != total) return Verdict.TRUNCATED
        val notTheTitle = if (stremio) Verdict.ERROR_CLIP else Verdict.BAD_FILE
        if (tooSmallFor(bytesOnDisk, expectedBytes)) return notTheTitle
        val ms = durationMs?.takeIf { it > 0 }
        if (ms == null) return if (bytesOnDisk < UNREADABLE_MIN_BYTES) notTheTitle else Verdict.OK
        // A clip by its length: the same rule as the player's (an Xtream clip too).
        if (ErrorClip.looksLike(ms, lastRunMs?.takeIf { it > 0 })) return Verdict.ERROR_CLIP
        if (bytesOnDisk * 8 * 1000 / ms < MIN_BITRATE_BPS) return notTheTitle
        return Verdict.OK
    }

    /**
     * A file (or a probed length) of [bytes] is not a source the addon advertised at
     * [expectedBytes]: under a quarter of it. Wide on purpose: sizes in addon titles are rounded,
     * and GiB is read as 1e9.
     */
    fun tooSmallFor(bytes: Long, expectedBytes: Long?): Boolean {
        val expected = expectedBytes?.takeIf { it > 0 } ?: return false
        return bytes in 0 until expected / 4
    }
}
