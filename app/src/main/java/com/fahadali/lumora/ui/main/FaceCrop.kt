package com.fahadali.lumora.ui.main

import android.graphics.Bitmap
import android.graphics.PointF
import android.media.FaceDetector
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Which part of a poster or a photo makes a profile's picture (2026-12-23, the owner, of a Mandalorian without his head: "is there any way to
 * make them fit or understand the cutout place"): round the largest face when there is one, else from just over where the figure begins.
 * All of it here, on the device. A first guess: whoever picks it can move it.
 */
object FaceCrop {
    /** A square of the picture, in its pixels. */
    data class Square(val left: Float, val top: Float, val side: Float) {
        /** Kept inside [w] x [h], and not so close that nothing can be told any more. */
        fun fit(w: Int, h: Int): Square {
            val most = minOf(w, h).toFloat()
            val s = side.coerceIn(most * SMALLEST, most)
            return Square(left.coerceIn(0f, w - s), top.coerceIn(0f, h - s), s)
        }

        /** Moved over the picture by a part of its own side, and brought [zoom] times closer round its middle. */
        fun moved(dx: Float, dy: Float, zoom: Float, w: Int, h: Int): Square {
            val s = side.div(zoom).coerceIn(minOf(w, h) * SMALLEST, minOf(w, h).toFloat())
            return Square(left + dx * side + (side - s) / 2f, top + dy * side + (side - s) / 2f, s).fit(w, h)
        }

        /** [f] of the way to [to]. */
        fun towards(to: Square, f: Float) = Square(left + (to.left - left) * f, top + (to.top - top) * f, side + (to.side - side) * f)

        fun of(b: Bitmap): Bitmap {
            val q = fit(b.width, b.height)
            val s = q.side.toInt().coerceAtLeast(1)
            return Bitmap.createBitmap(b, q.left.toInt().coerceAtMost(b.width - s), q.top.toInt().coerceAtMost(b.height - s), s, s)
        }
    }

    /** Takes some tens of ms: off the main thread. */
    fun find(picture: Bitmap): Square {
        // One that lives on the GPU (a poster from the picture cache) can't be read as it is.
        val b = if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) else picture
        val w = b.width
        val h = b.height
        face(b)?.let { return it }
        val side = minOf(w, h) * if (h > w) 0.86f else 1f
        if (h <= w) return Square((w - side) / 2, 0f, side).fit(w, h)
        val sw = GRID
        val sh = max(1, h * GRID / w)
        val small = Bitmap.createScaledBitmap(b, sw, sh, true)
        val px = IntArray(sw * sh).also { small.getPixels(it, 0, sw, 0, 0, sw, sh) }
        val top = start(px, sw, sh) * h.toFloat() / sh
        // Never lower than a poster's people usually begin: a dark top says little about where they are.
        return Square((w - side) / 2, top.coerceAtMost((h - side) * 0.2f), side).fit(w, h)
    }

    /**
     * The row a little over where the middle of a picture stops being background: the first with real edges in it that is followed by more
     * (a star or a line in the sky isn't a head). 0: something is there from the top on. Pure, so it is tested.
     */
    fun start(px: IntArray, w: Int, h: Int): Int {
        fun lum(x: Int, y: Int) = px[y * w + x].let { ((it shr 16 and 0xFF) * 3 + (it shr 8 and 0xFF) * 6 + (it and 0xFF)) / 10 }
        val from = w * 3 / 10
        val to = w * 7 / 10
        val busy = BooleanArray(h) { y ->
            var edges = 0
            for (x in from until to) if (abs(lum(x, y) - lum(x - 1, y)) > EDGE || (y > 0 && abs(lum(x, y) - lum(x, y - 1)) > EDGE)) edges++
            edges * 100 / max(1, to - from) >= BUSY_PERCENT
        }
        for (y in 0 until h) {
            if (!busy[y]) continue
            val end = minOf(h, y + RUN)
            if ((y until end).count { busy[it] } * 10 >= (end - y) * 7) return max(0, y - h * 5 / 100)
        }
        return 0
    }

    private fun face(b: Bitmap): Square? = try {
        val k = FACE_W.toFloat() / b.width
        val h = (b.height * k).roundToInt()
        val small = Bitmap.createScaledBitmap(b, FACE_W, h, true).copy(Bitmap.Config.RGB_565, false)
        val found = arrayOfNulls<FaceDetector.Face>(6)
        val n = FaceDetector(small.width, small.height, found.size).findFaces(small, found)
        found.take(n).filterNotNull().filter { it.confidence() >= 0.45f }.maxByOrNull { it.eyesDistance() }?.let { f ->
            val mid = PointF().also(f::getMidPoint)
            // Head and shoulders: about six times the way from eye to eye, the eyes a little over the middle.
            val side = (f.eyesDistance() * 6.2f / k).coerceIn(minOf(b.width, b.height) * 0.42f, minOf(b.width, b.height) * 0.9f)
            Square(mid.x / k - side / 2f, mid.y / k - side * 0.43f, side).fit(b.width, b.height)
        }
    } catch (_: Throwable) {
        // A device without the detector: the figure's outline decides.
        null
    }

    private const val SMALLEST = 0.25f
    private const val GRID = 80
    private const val FACE_W = 320
    private const val EDGE = 14
    private const val BUSY_PERCENT = 14
    private const val RUN = 14
}
