@file:OptIn(ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.Image
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.rememberArt

/** A film's or a series' poster to take a profile's picture out of. */
internal class FilmFace(val title: String, val poster: String)

/** "From a film or series" (the owner, 2026-12-23): what is being watched and kept first, then what everybody watches, each in the profile's shape. */
@Composable
internal fun FilmPictureSheet(shape: Int, load: suspend () -> List<FilmFace>, onPick: (FilmFace) -> Unit, onDismiss: () -> Unit) {
    var faces by remember { mutableStateOf<List<FilmFace>?>(null) }
    LaunchedEffect(Unit) { faces = load() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(
            stringResource(R.string.avatar_film),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
        )
        val all = faces
        if (all == null) Box(Modifier.fillMaxWidth().heightIn(min = 240.dp), contentAlignment = Alignment.Center) { LumoraLoading() }
        else LazyVerticalGrid(
            GridCells.Adaptive(84.dp),
            Modifier.fillMaxWidth().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(all, key = { it.poster }) { f ->
                val art = rememberArt(f.poster, 342, 513)
                Box(
                    Modifier
                        .aspectRatio(1f)
                        .clip(ProfileShapes.shape(shape))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable(role = Role.Button) { onPick(f) }
                        .semantics { contentDescription = f.title },
                ) {
                    // Where people are on a poster: from a little under its top.
                    if (art != null) Image(art, contentDescription = null, contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.6f), modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}
