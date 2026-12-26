package com.fahadali.lumora.ui.common

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.RequiresApi

/**
 * The navigation bar under a finger (2026-12-22, the owner: "no haptic feedback when swiping in the
 * bottom bar or clicking a tab"): it did ask for a tick, the clock's, which Samsung plays so faintly
 * that at a low touch setting it can't be felt. XGram's way (XgramHaptics): a crisp click on the touch
 * vibrator itself on Android 13 and newer. As a TOUCH vibration, so the phone's own touch feedback
 * switch and strength still decide.
 */
internal object BarHaptics {

    /** The finger came over another tab, or the lit tab was tapped again. */
    fun over(view: View) = click(view, OVER)

    /** A tab was opened. */
    fun opened(view: View) {
        click(view, FULL)
        SoftSounds.tap(view.context)
    }

    private fun click(view: View, strength: Float) {
        val now = SystemClock.uptimeMillis()
        // A fast slide is separate clicks, never one long buzz.
        if (now - last < APART_MS) return
        last = now
        clicks++
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && touch(view.context, strength)) return
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun touch(context: Context, strength: Float): Boolean {
        val motor = context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() } ?: return false
        val effect = when {
            clicks(motor) -> VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, strength).compose()
            motor.hasAmplitudeControl() -> VibrationEffect.createOneShot(BUZZ_MS, (255 * strength).toInt().coerceIn(1, 255))
            else -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        }
        return try {
            motor.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            true
        } catch (_: RuntimeException) {
            false
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun clicks(motor: Vibrator): Boolean =
        hasClick ?: motor.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK).also { hasClick = it }

    private var hasClick: Boolean? = null
    private var last = 0L

    /** How many were asked for (tests: a test phone has no motor to listen to). */
    internal var clicks = 0
        private set

    private const val OVER = 0.7f
    private const val FULL = 1f
    private const val APART_MS = 40L
    private const val BUZZ_MS = 14L
}
