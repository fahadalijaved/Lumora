package com.fahadali.lumora.tv

import kotlin.math.abs
import kotlin.math.min

/**
 * Where the hero's cards stand while they slide ([TvHeroCards]), the way Material's carousel does it: a card is full size in
 * the middle and a sliver at the sides, and on the way it is both, with the same gap to the next one all along. [d]: how many
 * titles a card is from the middle (0: in it, 1: the one after, -0.4: on its way out to the start).
 */
internal object TvHeroSlide {
    fun width(d: Float, card: Float, sliver: Float): Float = card + (sliver - card) * min(abs(d), 1f)

    /** A card's left edge. [side]: the middle one's. Beyond the slivers the others queue up at a sliver's width. */
    fun left(d: Float, side: Float, card: Float, gap: Float, sliver: Float): Float {
        val near = min(abs(d), 1f)
        val far = abs(d) - near
        val out = near * (card + gap) + far * (sliver + gap)
        return if (d >= 0f) side + out else side + card - out - width(d, card, sliver)
    }
}

/** A spring to [to] ([stiffness] per s²; [damping] 1: it never passes it). [step] moves it on; false: it has come to rest. */
internal class TvSpring(private val stiffness: Float, private val damping: Float) {
    var at = 0f
        private set
    var to = 0f
    private var speed = 0f

    fun rest(where: Float) {
        at = where
        to = where
        speed = 0f
    }

    fun step(ms: Long): Boolean {
        // In small steps, whatever the frame took; a frame that hung (a page being built) doesn't throw it.
        val drag = 2f * damping * kotlin.math.sqrt(stiffness)
        repeat(ms.coerceIn(1L, 48L).toInt()) {
            speed += (stiffness * (to - at) - drag * speed) * STEP_S
            at += speed * STEP_S
        }
        if (abs(to - at) < NEAR && abs(speed) < NEAR * 10f) {
            rest(to)
            return false
        }
        return true
    }

    private companion object {
        const val STEP_S = 0.001f
        const val NEAR = 0.0008f
    }
}
