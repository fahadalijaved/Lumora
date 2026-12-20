package com.fahadali.lumora.ui.lumen

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * WCAG 2.x contrast (docs/DESIGN_IDENTITY.md "As built" B.4): every palette colour that carries text
 * or a graphic is checked with it, and falls back when it doesn't pass. Pure (no android.graphics).
 */
object Contrast {

    /** WCAG relative luminance of [argb]'s colour (alpha ignored): 0 (black) .. 1 (white). */
    fun luminance(argb: Int): Double {
        fun ch(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(argb shr 16 and 0xFF) + 0.7152 * ch(argb shr 8 and 0xFF) + 0.0722 * ch(argb and 0xFF)
    }

    /** The contrast ratio of [a] and [b], 1..21 (order doesn't matter; alpha ignored). */
    fun ratio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /**
     * [fg] composited over [bg] ("source over", in sRGB as Android draws it). Over an opaque [bg] the
     * result is opaque.
     */
    fun over(fg: Int, bg: Int): Int {
        val fa = (fg ushr 24) / 255f
        val ba = (bg ushr 24) / 255f
        val outA = fa + ba * (1f - fa)
        if (outA <= 0f) return 0
        fun ch(shift: Int): Int {
            val f = (fg shr shift and 0xFF).toFloat()
            val b = (bg shr shift and 0xFF).toFloat()
            return ((f * fa + b * ba * (1f - fa)) / outA).roundToInt().coerceIn(0, 255)
        }
        val a = (outA * 255f).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
