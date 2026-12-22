package com.fahadali.lumora.ui.m3e.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/**
 * A film runs left to right in every language: the timeline, its times and the back / forward buttons keep
 * their places in Arabic and Urdu, as in every player people know (Material's rule for media controls too).
 * Mirrored, "forward 10" sat on the left with its arrow pointing right, against the double tap on the right.
 */
@Composable
fun FilmDirection(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
