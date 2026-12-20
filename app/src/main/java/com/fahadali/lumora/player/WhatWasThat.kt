package com.fahadali.lumora.player

/**
 * "What was that?" (Lumora, docs/DESIGN_IDENTITY.md "As built" F.7): the tabletop deck's catch-up
 * button. A tap goes back [BACK_MS] from where the user was (P) with the subtitles forced on; once
 * playback passes P + [RESTORE_AFTER_MS] the subtitles go back to how they were.
 *
 * - A second tap while catching up goes back another [BACK_MS] from where it is then; the way home
 *   (P + 2 s) stays, so the user always ends up past the line they missed.
 * - A seek outside the window (below the furthest point it went back to, or past the way home), an
 *   item change or a cancel ends it at once and the subtitles come back as they were.
 * - Subtitles already on: nothing to force or give back, it only rewinds (still "catching up").
 * - No subtitles at all: it only rewinds ([Start.noSubtitles]: the player says so).
 *
 * Pure: no clock of its own and no Android. PlayerActivity drives it (positions from its ticker,
 * seeks from onPositionDiscontinuity) and does what the [Action]s say. Not "CatchUp": that name is
 * taken (SmartResume's tests, and IPTV archives in the guide).
 */
class WhatWasThat {

    enum class Action { RESTORE_SUBS, NONE }

    /** What a tap asks for: seek to [seekToMs]; [forceSubs]: turn the subtitles on now; [noSubtitles]: none to turn on. */
    data class Start(val seekToMs: Long, val forceSubs: Boolean, val noSubtitles: Boolean)

    /** Catching up: between a tap and the way home. */
    var active: Boolean = false
        private set

    /** Where the user was when they asked (P; a later tap past it moves it on). */
    var returnMs: Long = 0L
        private set

    /** The furthest back it went: a seek below it is the user's own. */
    var fromMs: Long = 0L
        private set

    /** The subtitles were forced on by a tap (they go off again at the end). */
    var forced: Boolean = false
        private set

    /** When the last tap came (the caller's clock). */
    var startedAt: Long = 0L
        private set

    /** Past this, the subtitles go back to how they were. */
    val restoreAtMs: Long get() = returnMs + RESTORE_AFTER_MS

    /**
     * A tap at [position]. [subsOn]: subtitles show now; [subsAvailable]: the video has a subtitle
     * track to force on; [now]: the caller's clock. A tap while [active] goes back another 10 s from
     * [position] and keeps the way home.
     */
    fun start(position: Long, subsOn: Boolean, now: Long, subsAvailable: Boolean = true): Start {
        val p = position.coerceAtLeast(0L)
        val target = (p - BACK_MS).coerceAtLeast(0L)
        startedAt = now
        if (active) {
            if (p > returnMs) returnMs = p
            if (target < fromMs) fromMs = target
            return Start(target, forceSubs = false, noSubtitles = false)
        }
        active = true
        returnMs = p
        fromMs = target
        forced = !subsOn && subsAvailable
        return Start(target, forceSubs = forced, noSubtitles = !subsOn && !subsAvailable)
    }

    /** Playback is at [ms]: past the way home, it ends (RESTORE_SUBS when a tap turned them on). */
    fun onPosition(ms: Long): Action {
        if (!active) return Action.NONE
        return if (ms >= restoreAtMs) finish() else Action.NONE
    }

    /** A seek to [ms] (ours lands inside the window; anything outside it is the user's: it ends). */
    fun onSeek(ms: Long): Action {
        if (!active) return Action.NONE
        return if (ms < fromMs || ms > restoreAtMs) finish() else Action.NONE
    }

    /** Another item, the player going, or the user's own subtitle choice: it ends now. */
    fun cancel(): Action = if (active) finish() else Action.NONE

    /**
     * The user picked subtitles themselves meanwhile: it ends without giving anything back (their
     * choice stays).
     */
    fun forget() {
        active = false
        forced = false
    }

    private fun finish(): Action {
        val restore = forced
        active = false
        forced = false
        return if (restore) Action.RESTORE_SUBS else Action.NONE
    }

    companion object {
        /** How far a tap goes back. */
        const val BACK_MS = 10_000L

        /** How far past where the user was the subtitles stay on. */
        const val RESTORE_AFTER_MS = 2_000L
    }
}
