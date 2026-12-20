package com.fahadali.lumora.player

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Transparent full-screen layer under the player controls that turns touches into
 * player gestures:
 *  - single tap: toggle controls
 *  - double tap: left third = rewind, right third = forward, middle = play/pause
 *  - vertical drag: left half = brightness, right half = volume
 *  - horizontal drag: seek (VOD) or channel switch (live) — the activity decides
 *  - pinch out / in: fill the screen (crop) / fit the whole picture
 *  - two-finger tap: play / pause
 *  - two-finger swipe left / right: slower / faster (VOD) or previous / next picture shape (live)
 *  - two-finger swipe up / down: subtitles on / off
 *
 * Touches starting in the top/bottom system-gesture strips are ignored so pulling
 * down the notification shade or swiping home doesn't change volume.
 */
class GestureLayer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        fun onSingleTap()
        fun onDoubleTap(zone: Zone)
        /** Where the last tap landed (for tap-anchored feedback). */
        fun onTapAt(x: Float, y: Float) {}
        /** [delta] is a fraction of the view height; positive = up. */
        fun onBrightnessDrag(delta: Float)
        fun onVolumeDrag(delta: Float)
        /** [total] is the drag distance as a fraction of the view width; positive = right. */
        fun onHorizontalDrag(total: Float)
        fun onHorizontalEnd(total: Float)
        fun onGestureEnd()
        /** Pinch finished: [zoomIn] = fingers spread apart. */
        fun onPinch(zoomIn: Boolean) {}
        fun onTwoFingerTap() {}
        /** Two-finger swipe; [dx] / [dy] are -1, 0 or 1. */
        fun onTwoFingerSwipe(dx: Int, dy: Int) {}
        /** A tap while [locked]: only to bring up the unlock button. */
        fun onLockedTap() {}
    }

    enum class Zone { LEFT, CENTER, RIGHT }

    private enum class Mode { NONE, BRIGHTNESS, VOLUME, HORIZONTAL, IGNORED }

    var listener: Listener? = null
    var gesturesEnabled = true

    /**
     * The player's screen lock: no gesture of any kind (one finger, two fingers, taps) does
     * anything; a tap only asks for the unlock button ([Listener.onLockedTap]).
     */
    var locked = false

    private var mode = Mode.NONE
    private var streakZone: Zone? = null
    private var streakUntil = 0L
    private var swallowConfirm = false

    private fun zoneOf(e: MotionEvent) = when {
        e.x < width / 3f -> Zone.LEFT
        e.x > width * 2f / 3f -> Zone.RIGHT
        else -> Zone.CENTER
    }

    private fun fireSeek(zone: Zone, e: MotionEvent) {
        listener?.onTapAt(e.x, e.y)
        listener?.onDoubleTap(zone)
        streakZone = zone
        streakUntil = android.os.SystemClock.uptimeMillis() + STREAK_MS
    }
    private var horizontalTotal = 0f
    private val edgeGuardPx = 48 * resources.displayMetrics.density
    private val sideGuardPx = (24 * resources.displayMetrics.density).toInt()
    private val slopPx = 16 * resources.displayMetrics.density

    private val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            // Top / bottom bars, and the system back-gesture strips on the sides: a back swipe must
            // never also seek or zap.
            val side = androidx.core.view.ViewCompat.getRootWindowInsets(this@GestureLayer)
                ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemGestures())
            val left = maxOf(side?.left ?: 0, sideGuardPx)
            val right = maxOf(side?.right ?: 0, sideGuardPx)
            mode = if (e.y < edgeGuardPx || e.y > height - edgeGuardPx || e.x < left || e.x > width - right) Mode.IGNORED else Mode.NONE
            horizontalTotal = 0f
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            // Seek streak: after a double-tap on a side, each further tap there seeks again
            // straight away (YouTube), instead of waiting to be confirmed as a single tap.
            val zone = zoneOf(e)
            if (gesturesEnabled && zone != Zone.CENTER && zone == streakZone && android.os.SystemClock.uptimeMillis() < streakUntil) {
                swallowConfirm = true
                fireSeek(zone, e)
                return true
            }
            swallowConfirm = false
            return false
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (swallowConfirm) { swallowConfirm = false; return true }
            listener?.onSingleTap()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (!gesturesEnabled) return false
            fireSeek(zoneOf(e), e)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (!gesturesEnabled || e1 == null || mode == Mode.IGNORED) return false
            val totalX = e2.x - e1.x
            val totalY = e2.y - e1.y
            if (mode == Mode.NONE) {
                if (abs(totalX) < slopPx && abs(totalY) < slopPx) return false
                mode = when {
                    abs(totalY) > abs(totalX) && e1.x < width / 2f -> Mode.BRIGHTNESS
                    abs(totalY) > abs(totalX) -> Mode.VOLUME
                    else -> Mode.HORIZONTAL
                }
            }
            val l = listener ?: return true
            when (mode) {
                // dy is "previous - current", so positive dy means the finger moved up.
                Mode.BRIGHTNESS -> l.onBrightnessDrag(dy / height * SENSITIVITY)
                Mode.VOLUME -> l.onVolumeDrag(dy / height * SENSITIVITY)
                Mode.HORIZONTAL -> {
                    horizontalTotal = totalX / width
                    l.onHorizontalDrag(horizontalTotal)
                }
                else -> Unit
            }
            return true
        }
    })

    // ── Multi-finger ──
    private var multi = false
    private var pinchScale = 1f
    private var twoStartX = 0f
    private var twoStartY = 0f
    private var twoStartTime = 0L
    private var twoMoved = false

    private val scaleDetector = android.view.ScaleGestureDetector(context, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: android.view.ScaleGestureDetector): Boolean { pinchScale = 1f; return gesturesEnabled }
        override fun onScale(d: android.view.ScaleGestureDetector): Boolean { pinchScale *= d.scaleFactor; return true }
    })

    private fun midX(e: MotionEvent) = (e.getX(0) + e.getX(1)) / 2f
    private fun midY(e: MotionEvent) = (e.getY(0) + e.getY(1)) / 2f

    /** True while a two-finger gesture owns the touch (one-finger gestures are cancelled). */
    private fun multiTouch(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> if (event.pointerCount == 2) {
                multi = true
                mode = Mode.IGNORED
                twoStartX = midX(event); twoStartY = midY(event)
                twoStartTime = event.eventTime
                twoMoved = false
                pinchScale = 1f
            }
            MotionEvent.ACTION_MOVE -> if (multi && event.pointerCount >= 2) {
                if (abs(midX(event) - twoStartX) > slopPx || abs(midY(event) - twoStartY) > slopPx || abs(pinchScale - 1f) > 0.08f) twoMoved = true
            }
            MotionEvent.ACTION_POINTER_UP -> if (multi && event.pointerCount == 2) {
                val l = listener
                val dx = midX(event) - twoStartX
                val dy = midY(event) - twoStartY
                // A swipe moves the point between the fingers; a pinch changes their distance. Two
                // fingers swiping together always drift a little, so a clear swipe wins over a pinch
                // (pinch-first turned "two fingers down = subtitles off" into a zoom change).
                val swipeH = abs(dx) > width * 0.15f && abs(dx) > abs(dy)
                val swipeV = abs(dy) > height * 0.15f && abs(dy) >= abs(dx)
                when {
                    swipeH -> l?.onTwoFingerSwipe(if (dx > 0) 1 else -1, 0)
                    swipeV -> l?.onTwoFingerSwipe(0, if (dy > 0) 1 else -1)
                    pinchScale > 1.15f -> l?.onPinch(zoomIn = true)
                    pinchScale < 0.87f -> l?.onPinch(zoomIn = false)
                    !twoMoved && event.eventTime - twoStartTime < 300 -> l?.onTwoFingerTap()
                }
                twoMoved = true // the remaining finger doesn't start anything
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (multi) {
                multi = false
                mode = Mode.NONE
                return true
            }
        }
        return multi
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (locked) {
            if (event.actionMasked == MotionEvent.ACTION_UP) listener?.onLockedTap()
            return true
        }
        if (multiTouch(event)) return true
        val handled = detector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (mode == Mode.HORIZONTAL) listener?.onHorizontalEnd(horizontalTotal)
            if (mode != Mode.NONE && mode != Mode.IGNORED) listener?.onGestureEnd()
            mode = Mode.NONE
        }
        return handled || true
    }

    private companion object {
        /** A full-height drag changes the value by 1.2x its range. */
        const val SENSITIVITY = 1.2f
        /** How long after a seek another tap on the same side keeps seeking. */
        const val STREAK_MS = 700L
    }
}
