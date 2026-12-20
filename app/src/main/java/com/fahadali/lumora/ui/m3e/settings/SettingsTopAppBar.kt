@file:OptIn(ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.m3e.settings

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import com.fahadali.lumora.ui.m3e.components.LumoraTopAppBar

/**
 * The top app bar of a settings page (and Downloads): the kit's [LumoraTopAppBar], M3E large flexible
 * (medium flexible with [large] false) in the kit's default colours (clear over the page at rest,
 * the page light's top colour once collapsed: the same header as Settings and Playlists), collapsing
 * with exitUntilCollapsed. Kept for its callers; new pages call LumoraTopAppBar directly.
 */
@Composable
internal fun SettingsTopAppBar(
    title: String,
    subtitle: String?,
    large: Boolean,
    scrollBehavior: TopAppBarScrollBehavior,
    topInset: () -> Int,
    navigationIcon: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit
) = LumoraTopAppBar(
    title = title,
    scrollBehavior = scrollBehavior,
    subtitle = subtitle,
    large = large,
    navigationIcon = navigationIcon,
    actions = actions,
    topInset = topInset,
)
