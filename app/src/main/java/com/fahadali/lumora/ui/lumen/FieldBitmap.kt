package com.fahadali.lumora.ui.lumen

import com.fahadali.lumora.ui.m3e.awayFromBaselineArgb
import com.fahadali.lumora.ui.m3e.baselineExitTowardBlue
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The breathing field's picture (docs/DESIGN_IDENTITY.md "As built" D.3), pure on IntArrays so it is
 * tested on the JVM:
 *
 * 1. the art, decoded small from Coil's cache (24 x 14 backdrop / 16 x 24 poster);
 * 2. tone-mapped per pixel in OKLab ([toneDark] / [toneLight]), with the palette's own hue mixed in
 *    ([tint]), so the field is unmistakably the title's colour (the bold pass, "As built" O) while
 *    text on it keeps its contrast: dark Y <= 0.042 (white text above 11:1, One UI's secondary
 *    grey above 4.5:1), light Y >= 0.80 (black text above 15:1, the secondary grey about 3:1, as
 *    on One UI's own light page), never grey (chroma floors);
 * 3. upscaled with a bilinear filter so the short side is 48 px and the long side follows the
 *    host's aspect ([outSize], [upscale]);
 * 4. stack-blurred once, radius 6 ([stackBlur]).
 *
 * The view draws it scaled up with bitmap filtering: no per-frame blur, no shader, no RenderEffect.
 */
object FieldBitmap {

    const val SHORT_SIDE = 48
    const val MAX_LONG_SIDE = SHORT_SIDE * 4
    const val BLUR_RADIUS = 6
    const val NOISE_SIZE = 64

    /** Dark: the brightest field pixel (D.3, bold pass: was 0.012). */
    const val MAX_DARK_Y = 0.042

    /** Light: the darkest field pixel (D.3, bold pass: was 0.857). */
    const val MIN_LIGHT_Y = 0.80

    /** Dark: L' = DARK_L0 + DARK_L1 x L; the chroma floor and ceiling; the art's own chroma gain. */
    const val DARK_L0 = 0.12f
    const val DARK_L1 = 0.26f
    const val DARK_MIN_C = 0.045f
    const val DARK_MAX_C = 0.14f
    const val DARK_GAIN = 1.5f

    /** Light: the chroma floor and ceiling, and neutral art's chroma in the accent's hue. */
    const val LIGHT_MIN_C = 0.03f
    const val LIGHT_MAX_C = 0.075f
    const val LIGHT_GAIN = 0.9f
    const val NEUTRAL_C = 0.02f

    /**
     * How much of the palette's hue ([tint], at [TINT_C]) is mixed into every pixel's a / b. The
     * field is ONE title's colour, lit by the art's light and shade: at 0.45 a many-coloured
     * backdrop (The Matrix: green, magenta, red) kept its own hues and the field read as a muddy
     * rainbow with a violet patch (round 2 critics, 2026-11-02). At 0.85 a fully saturated art
     * pixel turns the hue by at most ~20 degrees from the title's.
     */
    const val TINT_SHARE = 0.85f
    const val TINT_C = 0.11f

    // A little margin: averaging (upscale, blur) in sRGB can drift a pixel's Y slightly.
    private const val LIGHT_GUARD_Y = 0.805
    private const val DARK_GUARD_Y = 0.040

    /** A built field: [argb] row-major, [width] x [height]. */
    class Field(val argb: IntArray, val width: Int, val height: Int)

    /**
     * The whole recipe: tone, upscale to the host's aspect, blur. [tint]: the palette colour whose
     * hue steers the field (its page mid); null: the art's own colours alone.
     */
    fun build(
        pixels: IntArray, srcW: Int, srcH: Int, hostW: Int, hostH: Int,
        dark: Boolean, neutral: Boolean, accentHue: Float, tint: Int? = null,
        /** Pure black: the colour stays at the top and fades to #000 ([fadeToBlack]). */
        pureBlack: Boolean = false,
    ): Field? {
        if (srcW <= 0 || srcH <= 0 || pixels.size < srcW * srcH) return null
        val t = if (neutral) null else tint
        val toned = if (dark) toneDark(pixels, t) else toneLight(pixels, neutral, accentHue, t)
        val size = outSize(hostW, hostH)
        val up = upscale(toned, srcW, srcH, size[0], size[1])
        val field = stackBlur(up, size[0], size[1], BLUR_RADIUS)
        if (dark && pureBlack) fadeToBlack(field, size[0], size[1])
        return Field(field, size[0], size[1])
    }

    /** Where Pure black's fade starts and where the page is #000, as fractions of the height. */
    internal const val PURE_FADE_FROM = 0f
    internal const val PURE_FADE_TO = 0.45f
    /** Pure black's field at its strongest (the top): a glow, not a coloured page. */
    internal const val PURE_STRENGTH = 0.75f

    /**
     * Pure black (2026-12-21): the field keeps the title's colour behind the hero and the bars and
     * fades to true black below [PURE_FADE_TO], so the rows sit on #000 (the owner: "Pure amoled
     * only shows in settings and in bottombar": a whole-page field defeated it). Baked into the
     * ~48 px bitmap once, so drawing it costs nothing more.
     */
    internal fun fadeToBlack(argb: IntArray, w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        for (y in 0 until h) {
            val p = ((y + 0.5f) / h - PURE_FADE_FROM) / (PURE_FADE_TO - PURE_FADE_FROM)
            val x = p.coerceIn(0f, 1f)
            // 2026-12-21, second pass (the owner: "still feels kinda tall and too opaque"): the fade
            // starts at the top and ends at 45%, at three quarters' strength.
            val k = PURE_STRENGTH * (1f - x * x * (3f - 2f * x)) // smoothstep down
            for (i in y * w until (y + 1) * w) {
                val c = argb[i]
                val r = ((c shr 16 and 0xFF) * k + 0.5f).toInt()
                val g = ((c shr 8 and 0xFF) * k + 0.5f).toInt()
                val b = ((c and 0xFF) * k + 0.5f).toInt()
                argb[i] = (c and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    /** [tint]'s a / b scaled to chroma [TINT_C] (null: no tint, or a grey tint). */
    private fun tintAb(tint: Int?): FloatArray? {
        tint ?: return null
        val lab = Oklch.toLab(tint)
        val c = Oklch.chroma(lab)
        if (c < 0.01f) return null
        return floatArrayOf(lab[1] / c * TINT_C, lab[2] / c * TINT_C)
    }

    /** The pixel's a / b times [gain], mixed [TINT_SHARE] toward [t]; out: [a, b]. */
    private fun steer(lab: FloatArray, gain: Float, t: FloatArray?): FloatArray {
        var a = lab[1] * gain
        var b = lab[2] * gain
        if (t != null) {
            a += (t[0] - a) * TINT_SHARE
            b += (t[1] - b) * TINT_SHARE
        }
        return floatArrayOf(a, b)
    }

    private fun hueOf(ab: FloatArray): Float {
        if (ab[0] == 0f && ab[1] == 0f) return 0f
        val h = Math.toDegrees(kotlin.math.atan2(ab[1].toDouble(), ab[0].toDouble())).toFloat()
        return if (h < 0f) h + 360f else h
    }

    /**
     * Dark tone: L' = 0.12 + 0.26 L; the art's a / b x 1.5 mixed 85% toward the palette's hue
     * ([tint]); C' clamped to 0.045..0.14 (the floor only with a tint or colour of its own); Y held
     * <= 0.042 by lowering L (the hue and chroma kept); a hue in the baseline purple band leaves it
     * at the same tone, as the theme's seed does.
     */
    fun toneDark(pixels: IntArray, tint: Int? = null): IntArray {
        val t = tintAb(tint)
        val exit = baselineExitTowardBlue(tint)
        return IntArray(pixels.size) { i ->
            val lab = Oklch.toLab(pixels[i])
            val ab = steer(lab, DARK_GAIN, t)
            val raw = kotlin.math.sqrt(ab[0] * ab[0] + ab[1] * ab[1])
            val c = if (t != null || raw >= 0.02f) raw.coerceIn(DARK_MIN_C, DARK_MAX_C) else min(raw, DARK_MAX_C)
            val h = hueOf(ab)
            var l = DARK_L0 + DARK_L1 * lab[0].coerceIn(0f, 1f)
            var out = Oklch.fromLch(l, c, h)
            while (Contrast.luminance(out) > DARK_GUARD_Y && l > 0f) {
                l = (l - 0.004f).coerceAtLeast(0f)
                out = Oklch.fromLch(l, c, h)
            }
            // Out of M3's baseline lavender / One UI periwinkle band, the way the theme's seed
            // leaves it (LumoraTheme.lumoraSeed), at the same tone: the field and the buttons on it
            // share a hue (round 4 critics: an indigo field under a light-blue Play).
            awayFromBaselineArgb(out, exit)
        }
    }

    /**
     * Light tone: L' = 0.93 + 0.05 L; the art's a / b x 0.9 mixed 85% toward the palette's hue
     * ([tint]); C' clamped to 0.03..0.075; neutral art takes [accentHue] at C 0.02. Y held >= 0.80,
     * and where the gamut is too narrow for the chroma near white the lightness steps down (never
     * below that Y) so it stays a wash, not grey.
     */
    fun toneLight(pixels: IntArray, neutral: Boolean, accentHue: Float, tint: Int? = null): IntArray {
        val t = if (neutral) null else tintAb(tint)
        return IntArray(pixels.size) { i ->
            val lab = Oklch.toLab(pixels[i])
            val c: Float
            val h: Float
            if (neutral) {
                c = NEUTRAL_C
                h = accentHue
            } else {
                val ab = steer(lab, LIGHT_GAIN, t)
                c = kotlin.math.sqrt(ab[0] * ab[0] + ab[1] * ab[1]).coerceIn(LIGHT_MIN_C, LIGHT_MAX_C)
                h = if (ab[0] == 0f && ab[1] == 0f) accentHue else hueOf(ab)
            }
            var l = 0.93f + 0.05f * lab[0].coerceIn(0f, 1f)
            // Near white the gamut narrows: step down while the chroma doesn't fit (the Y floor holds).
            while (Oklch.gamutChroma(l, c, h) < c * 0.98f && l > 0.88f) {
                val next = l - 0.005f
                if (Contrast.luminance(Oklch.fromLch(next, c, h)) < LIGHT_GUARD_Y) break
                l = next
            }
            var out = Oklch.fromLch(l, c, h)
            while (Contrast.luminance(out) < LIGHT_GUARD_Y && l < 1f) {
                l = (l + 0.003f).coerceAtMost(1f)
                out = Oklch.fromLch(l, c, h)
            }
            out
        }
    }

    /**
     * The field's size for a host [hostW] x [hostH] (px): the short side 48, the long side by the
     * aspect (48 x 112 on the cover screen), at most 192. An unknown host gives 48 x 48.
     */
    fun outSize(hostW: Int, hostH: Int): IntArray {
        if (hostW <= 0 || hostH <= 0) return intArrayOf(SHORT_SIDE, SHORT_SIDE)
        val long = (SHORT_SIDE.toFloat() * max(hostW, hostH) / min(hostW, hostH)).roundToInt().coerceIn(SHORT_SIDE, MAX_LONG_SIDE)
        return if (hostW <= hostH) intArrayOf(SHORT_SIDE, long) else intArrayOf(long, SHORT_SIDE)
    }

    /** Bilinear resample of [src] ([sw] x [sh]) to [dw] x [dh] (pixel centres aligned); opaque. */
    fun upscale(src: IntArray, sw: Int, sh: Int, dw: Int, dh: Int): IntArray {
        val out = IntArray(dw * dh)
        val fx = sw.toFloat() / dw
        val fy = sh.toFloat() / dh
        for (y in 0 until dh) {
            val syf = ((y + 0.5f) * fy - 0.5f).coerceIn(0f, (sh - 1).toFloat())
            val y0 = syf.toInt()
            val y1 = min(y0 + 1, sh - 1)
            val ty = syf - y0
            for (x in 0 until dw) {
                val sxf = ((x + 0.5f) * fx - 0.5f).coerceIn(0f, (sw - 1).toFloat())
                val x0 = sxf.toInt()
                val x1 = min(x0 + 1, sw - 1)
                val tx = sxf - x0
                val c00 = src[y0 * sw + x0]
                val c10 = src[y0 * sw + x1]
                val c01 = src[y1 * sw + x0]
                val c11 = src[y1 * sw + x1]
                fun ch(shift: Int): Int {
                    val a = (c00 shr shift and 0xFF) + ((c10 shr shift and 0xFF) - (c00 shr shift and 0xFF)) * tx
                    val b = (c01 shr shift and 0xFF) + ((c11 shr shift and 0xFF) - (c01 shr shift and 0xFF)) * tx
                    return (a + (b - a) * ty).roundToInt().coerceIn(0, 255)
                }
                out[y * dw + x] = (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            }
        }
        return out
    }

    /**
     * A stack blur (a triangle kernel, weights r + 1 - |i|), horizontal then vertical, edges
     * clamped; opaque. Done once per field.
     */
    fun stackBlur(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
        if (radius <= 0 || w <= 0 || h <= 0) return src.copyOf()
        val div = ((radius + 1) * (radius + 1)).toFloat()
        val r = FloatArray(w * h)
        val g = FloatArray(w * h)
        val b = FloatArray(w * h)
        for (i in 0 until w * h) {
            val c = src[i]
            r[i] = (c shr 16 and 0xFF).toFloat()
            g[i] = (c shr 8 and 0xFF).toFloat()
            b[i] = (c and 0xFF).toFloat()
        }
        val tr = FloatArray(w * h)
        val tg = FloatArray(w * h)
        val tb = FloatArray(w * h)
        // Horizontal.
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var sr = 0f; var sg = 0f; var sb = 0f
                for (k in -radius..radius) {
                    val wt = (radius + 1 - kotlin.math.abs(k)).toFloat()
                    val j = row + (x + k).coerceIn(0, w - 1)
                    sr += r[j] * wt; sg += g[j] * wt; sb += b[j] * wt
                }
                tr[row + x] = sr / div; tg[row + x] = sg / div; tb[row + x] = sb / div
            }
        }
        // Vertical.
        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sr = 0f; var sg = 0f; var sb = 0f
                for (k in -radius..radius) {
                    val wt = (radius + 1 - kotlin.math.abs(k)).toFloat()
                    val j = (y + k).coerceIn(0, h - 1) * w + x
                    sr += tr[j] * wt; sg += tg[j] * wt; sb += tb[j] * wt
                }
                fun q(v: Float) = (v / div).roundToInt().coerceIn(0, 255)
                out[y * w + x] = (0xFF shl 24) or (q(sr) shl 16) or (q(sg) shl 8) or q(sb)
            }
        }
        return out
    }

    /**
     * The anti-banding noise tile (D.3), fixed seed: opaque greys around mid-grey. Drawn REPEAT at
     * 2.5% alpha in dark mode, each pixel moves the field by about ±3/255.
     */
    fun noiseTile(size: Int = NOISE_SIZE): IntArray {
        val rnd = java.util.Random(NOISE_SEED)
        return IntArray(size * size) {
            val v = (128 + rnd.nextInt(241) - 120).coerceIn(0, 255)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
    }

    private const val NOISE_SEED = 0x4C554DL

    /** The mean colour of [argb] (opaque): what a dropped layer leaves behind for a moment. */
    /**
     * The field's colour where the top bar sits: the mean of the rows the screen's top shows. The
     * field is drawn at 112% of its host, centred, so the screen's top is ~5% down the bitmap; the
     * band behind the status bar and the strip covers about the next tenth.
     */
    fun topMean(argb: IntArray, w: Int, h: Int): Int {
        if (w <= 0 || h <= 0 || argb.size < w * h) return mean(argb)
        val from = (h * TOP_FROM).toInt().coerceIn(0, h - 1)
        val to = (h * TOP_TO).toInt().coerceIn(from + 1, h)
        return mean(argb.copyOfRange(from * w, to * w))
    }

    internal const val TOP_FROM = 0.05f
    internal const val TOP_TO = 0.15f

    fun mean(argb: IntArray): Int {
        if (argb.isEmpty()) return 0xFF000000.toInt()
        var r = 0L; var g = 0L; var b = 0L
        for (c in argb) {
            r += c shr 16 and 0xFF; g += c shr 8 and 0xFF; b += c and 0xFF
        }
        val n = argb.size
        return (0xFF shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
    }
}
