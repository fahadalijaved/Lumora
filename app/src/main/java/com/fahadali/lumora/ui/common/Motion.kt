package com.fahadali.lumora.ui.common

import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator

/**
 * One motion language for the whole app (iOS-like: quick to start, long soft settle).
 * Every animation uses these curves and durations so screens feel like one product.
 */
object Motion {
    /** Things arriving / moving into place: fast start, long gentle settle. */
    val EMPHASIZED = PathInterpolator(0.2f, 0f, 0f, 1f)
    /** Things settling from an offset (rows rising, pages zooming out). */
    val DECELERATE = PathInterpolator(0.22f, 0.25f, 0f, 1f)
    /** Things leaving. */
    val ACCELERATE = PathInterpolator(0.4f, 0f, 1f, 1f)
    /** Moves between two on-screen places. */
    val STANDARD = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    /** A small, friendly overshoot (pops, landings). */
    fun spring(tension: Float = 1.6f) = OvershootInterpolator(tension)

    const val QUICK = 180L
    const val MEDIUM = 320L
    const val SLOW = 480L

    /** A content fade in or out (Lumora Cinematic, docs 6): 200ms, DECELERATE in / ACCELERATE out. */
    const val FADE = 200L

    /** The delay between rows or sections rising in one after another: 40ms (at most 6 of them). */
    const val STAGGER = 40L

    /**
     * Puts [v] back in place at once: its running animation cancelled, alpha 1, no translation,
     * scale 1. The settle step after an entrance (a list update can cancel the entrance halfway,
     * CLAUDE.md "Animations"), and before showing a view again without animation after a fade.
     */
    fun settle(v: View) {
        v.animate().cancel()
        v.alpha = 1f
        v.translationX = 0f
        v.translationY = 0f
        v.scaleX = 1f
        v.scaleY = 1f
    }

    /** Fade + rise into place. */
    fun riseIn(v: View, delay: Long = 0, distanceDp: Float = 24f) {
        v.animate().cancel()
        v.alpha = 0f
        v.translationY = distanceDp * v.resources.displayMetrics.density
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(MEDIUM + 60).setInterpolator(DECELERATE).start()
    }

    /** Light tick for selections (tabs, chips, picks); stronger for long presses. */
    fun tick(v: View) = v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    fun confirm(v: View) = v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    fun longPress(v: View) = v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
}

/**
 * Notification permission, asked only when something actually needs it (a download, a reminder),
 * not on first launch.
 */
fun android.app.Activity.ensureNotificationPermission() {
    if (android.os.Build.VERSION.SDK_INT < 33) return
    if (androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
        == android.content.pm.PackageManager.PERMISSION_GRANTED
    ) return
    androidx.core.app.ActivityCompat.requestPermissions(this, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 42)
}
