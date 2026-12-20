package com.fahadali.lumora.ui.common

import android.app.Activity
import android.os.Build

/**
 * Ask for the display's fastest mode at the current resolution (120 Hz on the Galaxy Fold,
 * both screens). Without this some panels idle the app at 60 Hz between touches, which makes
 * flings and the hero carousel look less fluid than the system UI.
 */
fun Activity.requestMaxRefreshRate() {
    @Suppress("DEPRECATION")
    // A context with no display (the server-side screen renders) throws here: nothing to ask for.
    val display = try {
        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay)
    } catch (_: UnsupportedOperationException) {
        null
    } ?: return
    val current = display.mode
    val best = display.supportedModes
        .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
        .maxByOrNull { it.refreshRate } ?: return
    // Android 15+ adaptive refresh (the Fold's "ARR" panel) drops View-based apps to 60 Hz
    // while scrolling unless they opt out; Compose apps vote high automatically. Opt out so
    // flings, the hero and the frosted glass all run at the panel's full 120 Hz.
    if (Build.VERSION.SDK_INT >= 35) window.setFrameRatePowerSavingsBalanced(false)
    val attrs = window.attributes
    attrs.preferredRefreshRate = best.refreshRate
    if (attrs.preferredDisplayModeId == best.modeId && attrs.preferredRefreshRate == best.refreshRate) return
    attrs.preferredDisplayModeId = best.modeId
    window.attributes = attrs
}
