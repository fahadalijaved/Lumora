package com.fahadali.lumora.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraSegmentedItem

/** The paired TVs at the profile: which there are, and whether each is there and what it plays. Nothing without one. */
@Composable
internal fun PairedTvs(app: LumoraApp, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val moved by app.sync.version.collectAsStateWithLifecycle()
    val tvs = remember(moved) { app.sync.peers.all().filter { it.tv } }
    if (tvs.isEmpty()) return
    // By id: what it plays, "" nothing, null not there. Missing: not asked yet.
    val playing = remember { mutableStateMapOf<String, String?>() }
    LaunchedEffect(tvs.map { it.id }) { for (tv in tvs) playing[tv.id] = app.sync.playing(tv.id) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        tvs.forEachIndexed { i, tv ->
            LumoraSegmentedItem(
                index = i, count = tvs.size, selected = false, gap = false, onClick = onOpen,
                leading = { Icon(LumoraIcons.cast, contentDescription = null) },
                supporting = when {
                    tv.id !in playing -> stringResource(R.string.devices_looking)
                    playing[tv.id] == null -> stringResource(R.string.devices_away)
                    playing[tv.id].isNullOrEmpty() -> stringResource(R.string.devices_there)
                    else -> playing[tv.id]
                },
            ) { Text(tv.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}
