package com.fahadali.lumora.ui.m3e

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.isActive

/*
 * Performance locals for every Compose page (W5, docs/M3E_MIGRATION.md "Performance (W5)").
 *
 * The rule they serve: nothing works per frame unless something on screen moves. Animation and
 * scroll values are read in layout / draw lambdas (graphicsLayer { }, drawBehind { }, offset { }),
 * never in composition, so a frame redraws instead of recomposing.
 */

/**
 * Whether the page this composition belongs to is on show.
 *
 * - true / false: the page says so itself (Home provides its `ui.shown`). Explicit wins. Provide
 *   it AROUND the page's LumoraTheme: the theme reads it where it is called.
 * - null (the default): decide from the host View (`LocalView.current.isShown`), checked when the
 *   palette changes and again whenever the window lays out (a ViewTreeObserver global-layout
 *   listener, removed with the composition). Hidden sections (fragments hidden by the shell stay
 *   RESUMED) are GONE Views, so Browse / Library / Search / the guide freeze without fragment edits.
 *
 * A palette-following [LumoraTheme] keeps its last scheme and glow while its page is not shown and
 * catches up once (a snap) when it is shown again. Fixed-seed themes keep following their seed, but
 * a hidden page never cross-fades: a theme's fade (LumoraTheme's chrome and fixed-seed fades) only
 * starts on a page on show, so nothing recomposes frame by frame behind the shown section.
 */
val LocalPageShown: ProvidableCompositionLocal<Boolean?> = compositionLocalOf { null }

/**
 * Whether the page's main list is being scrolled (a finger or a fling), as a State so it is read
 * where it is used, in DRAW, never in composition: `Modifier.lumoraGlow` (W5-TILES) holds resting
 * glows (Play's halo, a selected card's rim) while it is true, so a scroll redraws nothing extra.
 *
 * Pages provide it from their list: `LocalListScrolling provides rememberListScrolling(list)`
 * (Home: W5-HOME; the list pages may: W5-LISTS). Default: a constant false.
 */
val LocalListScrolling: ProvidableCompositionLocal<State<Boolean>> = compositionLocalOf { NotScrolling }

/** [LocalListScrolling]'s default: never scrolling. */
private object NotScrolling : State<Boolean> {
    override val value: Boolean get() = false
}

/**
 * [state]'s isScrollInProgress as one remembered State (a LazyListState, LazyGridState or
 * ScrollState), for [LocalListScrolling]. Reading `.value` in draw redraws only on a change.
 */
@Composable
fun rememberListScrolling(state: ScrollableState): State<Boolean> =
    remember(state) { derivedStateOf { state.isScrollInProgress } }

/**
 * The page's ONE placeholder pulse ([rememberPagePulse]), or null: a placeholder then keeps its own
 * pulse (LumoraPlaceholder's infinite transition). With it, every loading block of a page breathes
 * from one clock instead of one animation per block. Read `.value` in DRAW (graphicsLayer { alpha }).
 */
val LocalPlaceholderPulse: ProvidableCompositionLocal<State<Float>?> = compositionLocalOf { null }

/**
 * One placeholder pulse for a page, for [LocalPlaceholderPulse]: a value from 0 to 1 and back
 * ([PAGE_PULSE_MS] each way, FastOutSlowIn, LumoraPlaceholder's own breath), so a block maps it to
 * its alpha as `lerp(0.55f, 1f, pulse)`.
 *
 * One loop per page: an Animatable driven from a LaunchedEffect keyed on [running]. While [running]
 * is false (nothing loading, the page hidden) or with animations off it is stopped and at rest
 * ([PAGE_PULSE_REST]): no frame is asked for.
 */
@Composable
fun rememberPagePulse(running: Boolean): State<Float> {
    val pulse = remember { Animatable(PAGE_PULSE_REST) }
    LaunchedEffect(running) {
        if (!running || !ValueAnimator.areAnimatorsEnabled()) {
            pulse.snapTo(PAGE_PULSE_REST)
            return@LaunchedEffect
        }
        val spec = tween<Float>(PAGE_PULSE_MS, easing = FastOutSlowInEasing)
        pulse.snapTo(0f)
        while (isActive) {
            pulse.animateTo(1f, spec)
            pulse.animateTo(0f, spec)
        }
    }
    return pulse.asState()
}

/** A page pulse's half period: LumoraPlaceholder's own breath. */
const val PAGE_PULSE_MS = 900

/** A stopped page pulse: fully lit (a still block reads as the content's place, not as a dimmed one). */
const val PAGE_PULSE_REST = 1f
