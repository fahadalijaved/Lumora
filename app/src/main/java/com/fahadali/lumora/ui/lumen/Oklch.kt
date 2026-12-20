package com.fahadali.lumora.ui.lumen

import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * OKLab / OKLCH (Björn Ottosson's perceptual colour space, docs/DESIGN_IDENTITY.md "As built" B.3),
 * the space every Lumora colour is derived, compared and cross-faded in: equal steps of L look like
 * equal steps of lightness, whatever the hue, so a role's lightness target means the same thing for a
 * red film and a blue one.
 *
 * Pure Kotlin (no android.graphics), so the palette engine is tested on the JVM.
 *
 * - Lab: L 0..1, a and b roughly -0.4..0.4.
 * - LCH: L, chroma C = sqrt(a² + b²), hue h in degrees 0..360.
 * - Colours are opaque ARGB Ints (sRGB, 8 bits a channel) on the way out.
 */
object Oklch {

    /** Inside the gamut with this much slack per linear channel (float noise at the edges). */
    private const val GAMUT_EPS = 1e-4f

    /** The binary search that lowers the chroma into the gamut: 12 steps (B.3). */
    private const val GAMUT_STEPS = 12

    // ---- sRGB transfer ----

    /** An sRGB channel 0..1 to linear light. */
    fun toLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()

    /** A linear channel 0..1 back to sRGB 0..1 (clamped). */
    fun toSrgb(c: Float): Float {
        val x = c.coerceIn(0f, 1f)
        return if (x <= 0.0031308f) x * 12.92f else (1.055 * x.toDouble().pow(1.0 / 2.4) - 0.055).toFloat()
    }

    // ---- OKLab ----

    /** sRGB 8-bit channel -> linear, precomputed (toLab runs per pixel in the quantiser and the field). */
    private val LINEAR = FloatArray(256) { toLinear(it / 255f) }

    /** [argb]'s OKLab: FloatArray(L, a, b). Alpha is ignored. */
    fun toLab(argb: Int): FloatArray {
        val r = LINEAR[argb shr 16 and 0xFF]
        val g = LINEAR[argb shr 8 and 0xFF]
        val b = LINEAR[argb and 0xFF]
        return linearToLab(r, g, b)
    }

    /** Linear sRGB to OKLab (Ottosson's M1, the cube root, M2). */
    fun linearToLab(r: Float, g: Float, b: Float): FloatArray {
        val l = 0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b
        val m = 0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b
        val s = 0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b
        val l_ = cbrt(l)
        val m_ = cbrt(m)
        val s_ = cbrt(s)
        return floatArrayOf(
            0.2104542553f * l_ + 0.7936177850f * m_ - 0.0040720468f * s_,
            1.9779984951f * l_ - 2.4285922050f * m_ + 0.4505937099f * s_,
            0.0259040371f * l_ + 0.7827717662f * m_ - 0.8086757660f * s_,
        )
    }

    /**
     * OKLab to linear sRGB, NOT clamped (a channel outside 0..1 means out of gamut), into [out]
     * (r, g, b) when given, so a search can run without allocating.
     */
    fun labToLinear(l: Float, a: Float, b: Float, out: FloatArray = FloatArray(3)): FloatArray {
        val l_ = l + 0.3963377774f * a + 0.2158037573f * b
        val m_ = l - 0.1055613458f * a - 0.0638541728f * b
        val s_ = l - 0.0894841775f * a - 1.2914855480f * b
        val lc = l_ * l_ * l_
        val mc = m_ * m_ * m_
        val sc = s_ * s_ * s_
        out[0] = 4.0767416621f * lc - 3.3077115913f * mc + 0.2309699292f * sc
        out[1] = -1.2684380046f * lc + 2.6097574011f * mc - 0.3413193965f * sc
        out[2] = -0.0041960863f * lc - 0.7034186147f * mc + 1.7076147010f * sc
        return out
    }

    /**
     * An OKLab colour to opaque ARGB, each linear channel clamped into 0..1 (no chroma search: for
     * colours known to be in or right at the gamut, such as a mix of two in-gamut colours).
     */
    fun labToArgb(l: Float, a: Float, b: Float): Int {
        val lin = labToLinear(l, a, b)
        return argbOfLinear(lin[0], lin[1], lin[2])
    }

    /** Opaque ARGB from linear channels (clamped). */
    fun argbOfLinear(r: Float, g: Float, b: Float): Int {
        fun ch(c: Float) = (toSrgb(c) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    // ---- OKLCH ----

    /** Chroma of a Lab triple. */
    fun chroma(lab: FloatArray): Float = sqrt(lab[1] * lab[1] + lab[2] * lab[2])

    /** Hue of a Lab triple in degrees, 0..360 (0 for a grey). */
    fun hue(lab: FloatArray): Float {
        if (lab[1] == 0f && lab[2] == 0f) return 0f
        val h = Math.toDegrees(atan2(lab[2].toDouble(), lab[1].toDouble())).toFloat()
        return if (h < 0f) h + 360f else h
    }

    /** [argb] as FloatArray(L, C, h). */
    fun toLch(argb: Int): FloatArray {
        val lab = toLab(argb)
        return floatArrayOf(lab[0], chroma(lab), hue(lab))
    }

    /** An LCH triple to Lab. */
    fun lchToLab(l: Float, c: Float, hDeg: Float): FloatArray {
        val r = Math.toRadians(hDeg.toDouble())
        return floatArrayOf(l, (c * cos(r)).toFloat(), (c * sin(r)).toFloat())
    }

    /** Whether linear channels are inside the sRGB cube (with float slack). */
    fun inGamut(lin: FloatArray): Boolean =
        lin[0] >= -GAMUT_EPS && lin[0] <= 1f + GAMUT_EPS &&
            lin[1] >= -GAMUT_EPS && lin[1] <= 1f + GAMUT_EPS &&
            lin[2] >= -GAMUT_EPS && lin[2] <= 1f + GAMUT_EPS

    /**
     * The chroma [fromLch] actually uses for (L, C, h): [c] itself when it fits sRGB, else the
     * largest that does, found by a 12-step binary search (B.3). L and h are never moved. L is held
     * to 0..1 first.
     */
    fun gamutChroma(l: Float, c: Float, hDeg: Float): Float {
        val lc = l.coerceIn(0f, 1f)
        val want = c.coerceAtLeast(0f)
        val r = Math.toRadians(hDeg.toDouble())
        val ca = cos(r).toFloat()
        val sa = sin(r).toFloat()
        val buf = FloatArray(3)
        if (inGamut(labToLinear(lc, want * ca, want * sa, buf))) return want
        var lo = 0f
        var hi = want
        repeat(GAMUT_STEPS) {
            val mid = (lo + hi) / 2f
            if (inGamut(labToLinear(lc, mid * ca, mid * sa, buf))) lo = mid else hi = mid
        }
        return lo
    }

    /**
     * An OKLCH colour as opaque ARGB, gamut-mapped by lowering the chroma ([gamutChroma]); lightness
     * and hue are kept.
     */
    fun fromLch(l: Float, c: Float, h: Float): Int {
        val lc = l.coerceIn(0f, 1f)
        val cc = gamutChroma(lc, c, h)
        val lab = lchToLab(lc, cc, h)
        return labToArgb(lab[0], lab[1], lab[2])
    }

    /** A Lab triple as opaque ARGB, gamut-mapped like [fromLch]. */
    fun fromLab(lab: FloatArray): Int = fromLch(lab[0], chroma(lab), hue(lab))

    /**
     * [a] to [b] at [t] (0..1), interpolated in OKLab (alpha linearly): the palette cross-fades
     * (LumenHost, the glow edge). A mix of two in-gamut colours stays in gamut up to float noise, so
     * the result is only clamped.
     */
    fun mixLab(a: Int, b: Int, t: Float): Int {
        if (a == b) return a
        val k = t.coerceIn(0f, 1f)
        if (k <= 0f) return a
        if (k >= 1f) return b
        val la = toLab(a)
        val lb = toLab(b)
        val rgb = labToArgb(
            la[0] + (lb[0] - la[0]) * k,
            la[1] + (lb[1] - la[1]) * k,
            la[2] + (lb[2] - la[2]) * k,
        ) and 0x00FFFFFF
        val aa = a ushr 24
        val ab = b ushr 24
        val alpha = (aa + (ab - aa) * k).roundToInt().coerceIn(0, 255)
        return (alpha shl 24) or rgb
    }

    /** Lab distance ΔE_ok. */
    fun deltaE(x: FloatArray, y: FloatArray): Float {
        val dl = x[0] - y[0]
        val da = x[1] - y[1]
        val db = x[2] - y[2]
        return sqrt(dl * dl + da * da + db * db)
    }
}
