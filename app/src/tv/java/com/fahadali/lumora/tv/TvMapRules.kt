package com.fahadali.lumora.tv

import android.view.KeyEvent

/**
 * The map's rules ([TvMap]), free of views so they are tested: what lies which way, and what a press does.
 *
 * A direction is a place, not a move: pressing it goes there. Pressing the same one again before it has left goes deeper
 * into it (its genres, its groups, the microphone). OK is the middle: Home.
 */
internal object TvMapRules {
    enum class Spot { UP, LEFT, MIDDLE, RIGHT, DOWN }

    /** What a second press of the same key opens. */
    enum class Deeper { VOICE, GENRES, GROUPS, LIBRARY }

    data class Place(val nav: Int, val deeper: Deeper? = null)

    sealed interface Press {
        /** Lit, and on its way there after a moment ([DWELL_MS]). */
        data class Head(val to: Spot) : Press

        /** There now. */
        data class Go(val to: Spot) : Press

        data class Deep(val into: Spot) : Press

        /** Nothing lies that way. */
        data object Nothing : Press
    }

    /** How long a second press has to come. Short: one press should feel like going. */
    const val DWELL_MS = 420L

    /**
     * What lies where for a profile with these kinds. Movies and Series keep their sides whatever else there is, so the
     * thumb can learn them; below is Live TV where there are channels, else the Library. With Live TV below, the Library
     * takes a side that is empty, or is two OKs away when neither is.
     */
    fun places(movies: Boolean, series: Boolean, live: Boolean): Map<Spot, Place> = buildMap {
        put(Spot.UP, Place(TvMainActivity.NAV_SEARCH, Deeper.VOICE))
        if (movies) put(Spot.LEFT, Place(TvMainActivity.NAV_MOVIES, Deeper.GENRES))
        if (series) put(Spot.RIGHT, Place(TvMainActivity.NAV_SERIES, Deeper.GENRES))
        put(Spot.DOWN, if (live) Place(TvMainActivity.NAV_LIVE, Deeper.GROUPS) else Place(TvMainActivity.NAV_LIBRARY))
        val free = if (!live) null else if (!movies) Spot.LEFT else if (!series) Spot.RIGHT else null
        if (free != null) put(free, Place(TvMainActivity.NAV_LIBRARY))
        put(Spot.MIDDLE, Place(TvMainActivity.NAV_HOME, if (live && free == null) Deeper.LIBRARY else null))
    }

    /** The place a key is, or null. [rtl]: the sides are where they are drawn, so they stay with their arrows. */
    fun spot(keyCode: Int): Spot? = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> Spot.UP
        KeyEvent.KEYCODE_DPAD_LEFT -> Spot.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> Spot.RIGHT
        KeyEvent.KEYCODE_DPAD_DOWN -> Spot.DOWN
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> Spot.MIDDLE
        else -> null
    }

    /** [key] pressed with [lit] on its way (null: nothing yet). */
    fun press(places: Map<Spot, Place>, lit: Spot?, key: Spot): Press {
        val place = places[key] ?: return Press.Nothing
        return when {
            // OK with a place lit: don't wait.
            key == Spot.MIDDLE && lit != null && lit != Spot.MIDDLE -> Press.Go(lit)
            key == lit -> if (place.deeper != null) Press.Deep(key) else Press.Go(key)
            // Nothing deeper to wait for.
            place.deeper == null -> Press.Go(key)
            else -> Press.Head(key)
        }
    }
}

/**
 * Hold Back: [open] (false: not here, not now; the press stays a Back). A short press stays Back too: it acts when the
 * key is let go, as always. Give it every key first ([key]); true: it was used here.
 */
internal class TvBackHold(private val open: () -> Boolean) {
    private var held = false

    fun key(event: KeyEvent): Boolean = key(event.keyCode, event.action, event.repeatCount)

    fun key(code: Int, action: Int, repeats: Int): Boolean {
        if (code != KeyEvent.KEYCODE_BACK) return false
        when (action) {
            KeyEvent.ACTION_DOWN -> {
                if (repeats == 0) {
                    held = false
                    return false
                }
                if (!held && repeats == 1) held = open()
                return held
            }
            KeyEvent.ACTION_UP -> if (held) {
                held = false
                return true
            }
        }
        return false
    }
}
