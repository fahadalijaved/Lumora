package com.fahadali.lumora.ui.m3e.settings

import android.animation.ValueAnimator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import kotlinx.coroutines.delay

/** How far the large faded shapes have turned (degrees), read while drawing: all of a page's together. */
internal val LocalSlowTurn = staticCompositionLocalOf<() -> Float> { { 0f } }

/**
 * One turn a minute, in steps of a thirtieth of a second (no 120 Hz clock for something this slow), only while the page is in
 * front. Still with Automatic motion or the phone's animations off.
 */
@Composable
internal fun rememberSlowTurn(): () -> Float {
    val turn = remember { mutableFloatStateOf(0f) }
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (LumoraPrefs.breathing(context) && ValueAnimator.areAnimatorsEnabled()) {
                delay(STEP_MS)
                turn.floatValue = (turn.floatValue + STEP_MS * 360f / TURN_MS) % 360f
            }
        }
    }
    return remember(turn) { { turn.floatValue } }
}

private const val STEP_MS = 33L
private const val TURN_MS = 60_000f
