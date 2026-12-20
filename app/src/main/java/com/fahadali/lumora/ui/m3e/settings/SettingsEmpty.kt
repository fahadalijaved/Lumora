package com.fahadali.lumora.ui.m3e.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.fahadali.lumora.ui.m3e.components.LumoraEmptyState

/**
 * A page with nothing to list (no playlists yet, no match for a search). Kept for the pages that
 * already call it; it is the kit's [LumoraEmptyState] (new pages call that directly).
 */
@Composable
fun EmptyState(icon: ImageVector, title: String, hint: String? = null, action: Pair<String, () -> Unit>? = null) =
    LumoraEmptyState(icon = icon, title = title, body = hint, action = action)
