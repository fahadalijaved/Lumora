package com.fahadali.lumora.player

/**
 * A film's source that stopped sending without ever failing (2026-12-24): the spinner turned for good, because only an
 * error moved the player on. Asked once a second while the player waits; [tick] says when nothing at all has come for
 * long enough that another source is the better bet. A slow one that still sends is left alone. Pure (StallWatchTest).
 */
internal class StallWatch(private val beforeStartMs: Long = 25_000, private val whilePlayingMs: Long = 15_000) {
    private var since = NONE
    private var buffered = 0L
    private var received = 0L

    /** A new source, or it plays: what was counted is over. */
    fun reset() {
        since = NONE
    }

    /**
     * [bufferedMs]: how far the film is loaded. [receivedBytes]: all the app has received so far (negative: not known).
     * [waiting]: it is the source being waited for (not paused, not in the background, not offline). [started]: it has
     * shown a picture. True: nothing came for too long.
     */
    fun tick(now: Long, bufferedMs: Long, receivedBytes: Long, waiting: Boolean, started: Boolean): Boolean {
        val came = bufferedMs > buffered || receivedBytes - received >= STEP_BYTES
        if (since == NONE || !waiting || came) {
            since = now
            buffered = bufferedMs
            received = receivedBytes
            return false
        }
        return now - since >= if (started) whilePlayingMs else beforeStartMs
    }

    private companion object {
        const val NONE = -1L
        /** Less than this is the rest of the app talking (a poster, a sign-in), not a film arriving. */
        const val STEP_BYTES = 64 * 1024L
    }
}
