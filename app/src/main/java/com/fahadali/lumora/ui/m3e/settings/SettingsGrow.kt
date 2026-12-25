@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.settings

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The two scopes a tile and its page share while one becomes the other; null: nothing grows here (side by side, a page on its own). */
internal class Grow(val shared: SharedTransitionScope, val visibility: AnimatedVisibilityScope)

internal val LocalGrow = compositionLocalOf<Grow?> { null }

/**
 * A list of tiles whose pages grow out of them (a container transform; asked for by the owner, 2026-12-25): [open] null is
 * the [list], else that section's [page] over the whole screen. Back takes the page back into its tile, with the finger as
 * far as it goes. Each keeps its own saved state; a page left is forgotten, so it opens at its top the next time.
 */
@Composable
internal fun SettingsGrow(
    open: SettingsSection?,
    onClose: () -> Unit,
    list: @Composable () -> Unit,
    page: @Composable (SettingsSection) -> Unit,
) {
    val seek = remember { SeekableTransitionState(open) }
    val transition = rememberTransition(seek, label = "settingsGrow")
    val kept = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    LaunchedEffect(open) {
        val left = seek.currentState
        seek.animateTo(open)
        if (open == null && left != null) kept.removeState(left.name)
    }
    PredictiveBackHandler(enabled = open != null) { events ->
        try {
            events.collect { seek.seekTo(it.progress * FOLLOW, targetState = null) }
            onClose()
        } catch (e: CancellationException) {
            // Let go before it counted: the page fills the screen again.
            scope.launch { seek.animateTo(open) }
            throw e
        }
    }
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    SharedTransitionLayout(Modifier.fillMaxSize()) {
        transition.AnimatedContent(transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) }) { at ->
            CompositionLocalProvider(LocalGrow provides Grow(this@SharedTransitionLayout, this)) {
                kept.SaveableStateProvider(at?.name ?: "list") {
                    if (at == null) list()
                    else Box(Modifier.fillMaxSize().growsWith(at)) { page(at) }
                }
            }
        }
    }
}

/**
 * [section]'s tile or its page: one surface to the eye. It is scaled, never laid out again on the way (a page's rows would
 * wrap anew every frame); what leaves is gone quickly, so the two texts are not read through each other.
 */
@Composable
internal fun Modifier.growsWith(section: SettingsSection): Modifier {
    val grow = LocalGrow.current ?: return this
    val motion = MaterialTheme.motionScheme
    val bounds = motion.defaultSpatialSpec<Rect>()
    val card = MaterialTheme.shapes.extraLarge
    return with(grow.shared) {
        this@growsWith.sharedBounds(
            sharedContentState = rememberSharedContentState(section),
            animatedVisibilityScope = grow.visibility,
            enter = fadeIn(motion.defaultEffectsSpec()),
            exit = fadeOut(motion.fastEffectsSpec()),
            boundsTransform = BoundsTransform { _, _ -> bounds },
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.FillWidth, Alignment.TopCenter),
            clipInOverlayDuringTransition = OverlayClip(card),
        )
    }
}

/** How much of the way back the finger itself carries the page; letting go does the rest. */
private const val FOLLOW = 0.7f
