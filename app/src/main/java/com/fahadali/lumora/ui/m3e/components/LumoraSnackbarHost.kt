@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.common.Hud

/**
 * The host of a page's own notices, in the look of the app's ([Hud.Look]), never M3's stock near-white slab: a round tonal bar
 * in the page's light, its one action a lit button (the owner's sketch, 2026-12-24).
 */
@Composable
fun LumoraSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) = SnackbarHost(state, modifier) { data ->
    val cs = MaterialTheme.colorScheme
    val action = data.visuals.actionLabel
    Snackbar(
        modifier = Modifier.padding(12.dp).widthIn(max = 560.dp).lumoraGlow(Hud.Look.Shape, rest = LumoraGlowDefaults.ACTION_REST),
        shape = Hud.Look.Shape,
        containerColor = cs.secondaryContainer,
        contentColor = cs.onSecondaryContainer,
        action = if (action == null) null else {
            {
                Button(onClick = { data.performAction() }, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(end = 4.dp)) {
                    Text(action, maxLines = 1)
                }
            }
        },
    ) {
        Text(data.visuals.message, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}
