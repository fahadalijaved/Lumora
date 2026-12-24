@file:OptIn(ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.main

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.StremioProfiles
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.rememberArt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
                    // The part it would be: where the face is.
                    val part by produceState<FaceCrop.Square?>(null, art) { value = art?.let { a -> withContext(Dispatchers.Default) { FaceCrop.find(a.asAndroidBitmap()) } } }
                    val sq = part
                    if (art != null && sq != null) Canvas(Modifier.fillMaxSize()) {
                        drawImage(
                            art,
                            srcOffset = IntOffset(sq.left.toInt(), sq.top.toInt()), srcSize = IntSize(sq.side.toInt(), sq.side.toInt()),
                            dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium,
                        )
                    }
                }
            }
        }
    }
}

/** A picture on its way to being a profile's: all of it, and the part of it that was found to be the right one. */
internal class Placing(val from: Bitmap, val start: FaceCrop.Square)

/** "Move and zoom": the picture in the profile's own shape, under the fingers (2026-12-23, the owner, of a hero without his head). */
@Composable
internal fun PlacePictureDialog(look: StremioProfiles.Look, p: Placing, onDone: (FaceCrop.Square) -> Unit, onDismiss: () -> Unit) {
    var part by remember(p) { mutableStateOf(p.start) }
    val worn = remember(look) { ProfileLight.worn(look) }
    val picture = remember(worn, p) { AvatarDrawable.of(worn, photo = p.from) }
    val light = remember(look) { Color(ProfileLight.halo(look)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onDone(part) }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.done)) } },
        title = { Text(stringResource(R.string.avatar_place)) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.avatar_place_hint), modifier = Modifier.fillMaxWidth())
                Box(
                    Modifier
                        .padding(top = 28.dp, bottom = 20.dp)
                        .size(220.dp)
                        .pointerInput(p) {
                            detectTransformGestures { _, pan, zoom, _ -> part = part.moved(-pan.x / size.width, -pan.y / size.height, zoom, p.from.width, p.from.height) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(180.dp).lumoraGlow(CircleShape, color = light, rest = 1f, halo = 26.dp, rim = false))
                    Canvas(Modifier.fillMaxSize()) {
                        picture.part = part
                        picture.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                        drawIntoCanvas { picture.draw(it.nativeCanvas) }
                    }
                }
            }
        },
    )
}
