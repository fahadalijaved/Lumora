package com.fahadali.lumora.ui.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView

/**
 * Every tap that did something on this page is felt (the owner, 2026-12-25: "We have none"), with the bottom bar's own click,
 * and heard with Soft sounds on.
 */
@Composable
internal fun Modifier.tapFelt(): Modifier {
    val view = LocalView.current
    return onTapUsed(view) {
        BarHaptics.over(view)
        SoftSounds.tap(view.context)
    }
}

/** With Soft sounds on, a tap that did something on this page has our tick (in place of Android's click: LumoraTheme). */
@Composable
internal fun Modifier.tapHeard(): Modifier {
    val view = LocalView.current
    return onTapUsed(view) { SoftSounds.tap(view.context) }
}

/**
 * Listens after everybody else and takes nothing: a lift that a control used is a tap; a scroll, a disabled row or a plain
 * line isn't. A long press has its own.
 */
private fun Modifier.onTapUsed(key: Any, tapped: () -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
        while (true) {
            val c = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
            if (!c.pressed) {
                if (c.isConsumed && c.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) tapped()
                return@awaitEachGesture
            }
        }
    }
}
