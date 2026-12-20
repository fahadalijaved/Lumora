package com.fahadali.lumora.ui.lumen

import kotlin.math.sqrt

/**
 * The palette's extraction (docs/DESIGN_IDENTITY.md "As built" B.2), pure on an array of ARGB
 * pixels so it is tested on the JVM:
 *
 * 1. pixels with alpha below 128 are skipped; the central 60% x 60% counts 1.5x (the subject);
 *    a poster's bottom 15% of rows is skipped (its printed title);
 * 2. a 5-bit-per-channel histogram (32,768 bins);
 * 3. a median cut into at most 12 boxes, each averaged in OKLab;
 * 4. swatches closer than ΔE_ok 0.06 are merged; each keeps its population share.
 *
 * [pick] then chooses the dominant and the vivid swatch, and whether the art is neutral.
 */
object PaletteQuantizer {

    /** One colour of the art: its mean OKLab and its share (0..1) of the counted pixels. */
    class Swatch(val lab: FloatArray, val share: Float) {
        val chroma: Float get() = Oklch.chroma(lab)
        override fun toString(): String = "Swatch(L=%.3f a=%.3f b=%.3f share=%.3f)".format(lab[0], lab[1], lab[2], share)
    }

    /** The two swatches a palette is derived from, and whether the art is black-and-white / grey. */
    class Pick(val dominant: Swatch, val vivid: Swatch, val neutral: Boolean)

    const val MAX_BOXES = 12
    const val MERGE_DE = 0.06f
    const val CENTRE_WEIGHT = 1.5f
    const val POSTER_SKIP = 0.15f
    const val VIVID_MIN_SHARE = 0.02f
    const val NEUTRAL_C = 0.035f

    private const val BINS = 32 * 32 * 32

    /**
     * The art's swatches, largest share first (empty when no pixel counts). [pixels] is row-major,
     * [width] x [height].
     */
    fun quantize(pixels: IntArray, width: Int, height: Int, poster: Boolean = false): List<Swatch> {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return emptyList()
        val rows = if (poster) height - (height * POSTER_SKIP).toInt() else height
        // Central 60% x 60%: from 20% to 80% of each side (of the full picture).
        val cx0 = width * 0.2f
        val cx1 = width * 0.8f
        val cy0 = height * 0.2f
        val cy1 = height * 0.8f

        // Sparse histogram: bin -> slot, with per-slot weight and weighted OKLab sums.
        // slot + 1 per bin (0: empty), so the table needs no fill.
        val slotOf = IntArray(BINS)
        val n = width * rows
        val binOf = IntArray(n)
        val weight = FloatArray(n)
        val sumL = FloatArray(n)
        val sumA = FloatArray(n)
        val sumB = FloatArray(n)
        var slots = 0
        var total = 0f
        for (y in 0 until rows) {
            val inY = y + 0.5f >= cy0 && y + 0.5f <= cy1
            for (x in 0 until width) {
                val c = pixels[y * width + x]
                if ((c ushr 24) < 128) continue
                val w = if (inY && x + 0.5f >= cx0 && x + 0.5f <= cx1) CENTRE_WEIGHT else 1f
                val r5 = (c shr 19) and 31
                val g5 = (c shr 11) and 31
                val b5 = (c shr 3) and 31
                val bin = (r5 shl 10) or (g5 shl 5) or b5
                var s = slotOf[bin] - 1
                if (s < 0) {
                    s = slots++
                    slotOf[bin] = s + 1
                    binOf[s] = bin
                }
                val lab = Oklch.toLab(c)
                weight[s] += w
                sumL[s] += lab[0] * w
                sumA[s] += lab[1] * w
                sumB[s] += lab[2] * w
                total += w
            }
        }
        if (slots == 0 || total <= 0f) return emptyList()

        // Median cut over the occupied bins.
        val boxes = ArrayList<IntArray>()
        boxes += IntArray(slots) { it }
        while (boxes.size < MAX_BOXES) {
            // The heaviest box that can still be split.
            var best = -1
            var bestW = -1f
            for (i in boxes.indices) {
                val box = boxes[i]
                if (box.size < 2) continue
                var w = 0f
                for (s in box) w += weight[s]
                if (w > bestW) {
                    bestW = w
                    best = i
                }
            }
            if (best < 0) break
            val parts = split(boxes[best], binOf, weight) ?: break
            boxes[best] = parts.first
            boxes += parts.second
        }

        // Each box averaged in OKLab.
        val swatches = ArrayList<MutableSwatch>(boxes.size)
        for (box in boxes) {
            var w = 0f
            var l = 0f
            var a = 0f
            var b = 0f
            for (s in box) {
                w += weight[s]
                l += sumL[s]
                a += sumA[s]
                b += sumB[s]
            }
            if (w <= 0f) continue
            swatches += MutableSwatch(floatArrayOf(l / w, a / w, b / w), w)
        }

        // Merge the closest pair while it is closer than ΔE 0.06.
        while (swatches.size > 1) {
            var bi = -1
            var bj = -1
            var bd = Float.MAX_VALUE
            for (i in 0 until swatches.size) for (j in i + 1 until swatches.size) {
                val d = Oklch.deltaE(swatches[i].lab, swatches[j].lab)
                if (d < bd) {
                    bd = d
                    bi = i
                    bj = j
                }
            }
            if (bd >= MERGE_DE) break
            val p = swatches[bi]
            val q = swatches[bj]
            val w = p.weight + q.weight
            val lab = FloatArray(3) { k -> (p.lab[k] * p.weight + q.lab[k] * q.weight) / w }
            swatches[bi] = MutableSwatch(lab, w)
            swatches.removeAt(bj)
        }

        return swatches
            .sortedByDescending { it.weight }
            .map { Swatch(it.lab, it.weight / total) }
    }

    /**
     * The dominant (largest share) and vivid (argmax of C x sqrt(0.4 + share) over swatches with a
     * share of at least 2%) swatches; neutral when the vivid one's chroma is below 0.035. Null for
     * no swatches.
     */
    fun pick(swatches: List<Swatch>): Pick? {
        if (swatches.isEmpty()) return null
        val dominant = swatches.maxBy { it.share }
        var vivid: Swatch? = null
        var best = -1f
        for (s in swatches) {
            if (s.share < VIVID_MIN_SHARE) continue
            val score = s.chroma * sqrt(0.4f + s.share)
            if (score > best) {
                best = score
                vivid = s
            }
        }
        val v = vivid ?: dominant
        return Pick(dominant, v, v.chroma < NEUTRAL_C)
    }

    private class MutableSwatch(val lab: FloatArray, val weight: Float)

    /**
     * Splits [box] (slots) along its widest channel (5-bit r, g or b) at the weighted median; null
     * when it can't be split (all its bins share one value on every channel).
     */
    private fun split(box: IntArray, binOf: IntArray, weight: FloatArray): Pair<IntArray, IntArray>? {
        var minR = 31; var maxR = 0; var minG = 31; var maxG = 0; var minB = 31; var maxB = 0
        for (s in box) {
            val bin = binOf[s]
            val r = bin shr 10 and 31
            val g = bin shr 5 and 31
            val b = bin and 31
            if (r < minR) minR = r; if (r > maxR) maxR = r
            if (g < minG) minG = g; if (g > maxG) maxG = g
            if (b < minB) minB = b; if (b > maxB) maxB = b
        }
        val rr = maxR - minR
        val gr = maxG - minG
        val br = maxB - minB
        if (rr == 0 && gr == 0 && br == 0) return null
        val shift = when {
            rr >= gr && rr >= br -> 10
            gr >= br -> 5
            else -> 0
        }
        // Sort by the channel without boxing: (value << 20) | slot (slots stay below 2^20).
        val packed = IntArray(box.size) { i -> ((binOf[box[i]] shr shift and 31) shl 20) or box[i] }
        packed.sort()
        val sorted = IntArray(box.size) { i -> packed[i] and 0xFFFFF }
        var total = 0f
        for (s in sorted) total += weight[s]
        // The weighted median, but never an empty side.
        var acc = 0f
        var cut = 1
        for (i in sorted.indices) {
            acc += weight[sorted[i]]
            if (acc >= total / 2f) {
                cut = i + 1
                break
            }
        }
        cut = cut.coerceIn(1, sorted.size - 1)
        // Keep equal channel values on one side where possible (a clean cut between values).
        val v = binOf[sorted[cut - 1]] shr shift and 31
        var c2 = cut
        while (c2 < sorted.size && (binOf[sorted[c2]] shr shift and 31) == v) c2++
        if (c2 < sorted.size) cut = c2
        else {
            var c3 = cut - 1
            while (c3 > 0 && (binOf[sorted[c3 - 1]] shr shift and 31) == v) c3--
            if (c3 > 0) cut = c3
        }
        return sorted.copyOfRange(0, cut) to sorted.copyOfRange(cut, sorted.size)
    }
}
