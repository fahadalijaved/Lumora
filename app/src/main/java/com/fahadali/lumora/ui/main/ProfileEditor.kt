@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Movie
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.StremioProfiles
import com.fahadali.lumora.ui.m3e.settings.SettingsSwitch

/**
 * The profile editor of "Who's watching?" (Add profile / Edit profile): the avatar as it will
 * look, "Use a photo", the name, a character, a colour (or any colour), Lock with PIN and Delete
 * for a profile of its own. Its state is the picker's ([EditorState]), so a fold brings it back
 * with what was typed, the look chosen and a photo being picked.
 */
@Composable
internal fun ProfileEditorDialog(picker: ProfilePicker, state: PickerState, e: EditorState) {
    val cs = MaterialTheme.colorScheme
    // The letter follows the name as it is typed.
    val look = e.look.copy(initial = ProfileSigns.initial(e.name))
    // Moves when a lock is set or taken off: the switch reads it again.
    val lockVersion = state.lockVersion
    val locked = remember(lockVersion, e.target) { e.target != ProfilePicker.NEW && picker.isLocked(e.target) }
    AlertDialog(
        onDismissRequest = picker::onEditorCancel,
        confirmButton = { TextButton(onClick = picker::onEditorDone, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.done)) } },
        dismissButton = { TextButton(onClick = picker::onEditorCancel, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
        title = { Text(stringResource(if (e.target == ProfilePicker.NEW) R.string.profile_add else R.string.profile_edit)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.padding(top = 12.dp).size(104.dp), contentAlignment = Alignment.Center) {
                    val light = remember(look, e.photoStamp) { Color(ProfileLight.halo(look)) }
                    Box(Modifier.size(84.dp).lumoraGlow(CircleShape, color = light, rest = 1f, halo = 22.dp, rim = false))
                    ProfileAvatar(look, e.photoStamp.toLong(), Modifier.size(104.dp))
                }
                FilledTonalButton(
                    onClick = picker::onPickPhoto,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.padding(top = 12.dp),
                ) {
                    Icon(Icons.Rounded.AddAPhoto, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.profile_photo))
                }
                FilledTonalButton(
                    onClick = { e.filmPicker = true },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Icon(Icons.Rounded.Movie, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.avatar_film))
                }
                OutlinedTextField(
                    value = e.name,
                    onValueChange = { e.name = it },
                    label = { Text(stringResource(R.string.profile_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
                SectionLabel(stringResource(R.string.avatar_shape))
                LazyRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                ) {
                    items(ProfileShapes.COUNT) { i ->
                        LookChoice(look.copy(shape = i), e.photoStamp.toLong(), selected = look.shape == i, stringResource(R.string.avatar_shape) + " " + (i + 1)) {
                            e.look = look.copy(shape = i)
                        }
                    }
                }
                SectionLabel(stringResource(R.string.avatar_symbol))
                LazyRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                ) {
                    items(listOf(ProfileSigns.INITIAL) + (0 until AvatarDrawable.COUNT)) { i ->
                        val label = if (i == ProfileSigns.INITIAL) look.initial.orEmpty() else stringResource(R.string.avatar_symbol) + " " + (i + 1)
                        LookChoice(look.copy(avatar = i, photo = null), 0L, selected = look.photo == null && look.avatar == i, label) {
                            e.look = look.copy(avatar = i, photo = null)
                        }
                    }
                }
                SectionLabel(stringResource(R.string.m3p_editor_colour))
                LazyRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(StremioProfiles.PALETTE) { col ->
                        ColourChoice(col, selected = look.color == col) { e.look = look.copy(color = col) }
                    }
                    item {
                        // Any colour: hue, saturation and brightness.
                        val label = stringResource(R.string.color_custom)
                        Box(
                            Modifier
                                .size(width = 56.dp, height = 40.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Brush.horizontalGradient(RAINBOW))
                                .clickable(role = Role.Button, onClickLabel = label) { e.colorPicker = look.color }
                                .semantics { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Palette, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                }
                // A profile of its own (not one being made): lock it with a PIN, or delete it.
                if (e.target != ProfilePicker.NEW) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp)
                            .clip(MaterialTheme.shapes.large)
                            .clickable(role = Role.Switch) { picker.onLock(!locked) }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = cs.onSurfaceVariant)
                        Text(
                            stringResource(R.string.profile_lock),
                            style = MaterialTheme.typography.bodyLarge,
                            color = cs.onSurface,
                            modifier = Modifier.weight(1f).padding(start = 12.dp),
                        )
                        SettingsSwitch(locked)
                    }
                    if (e.count > 1) {
                        TextButton(
                            onClick = picker::onDelete,
                            colors = ButtonDefaults.textButtonColors(contentColor = cs.error),
                            modifier = Modifier.padding(top = 8.dp).align(Alignment.Start),
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            Text(stringResource(R.string.profile_delete))
                        }
                    }
                }
            }
        },
    )
    if (e.filmPicker) FilmPictureSheet(look.shape, picker::filmFaces, onPick = { e.filmPicker = false; picker.onFilmFace(it) }, onDismiss = { e.filmPicker = false })
    e.placing?.let { PlacePictureDialog(look, it, onDone = picker::onPlaced, onDismiss = { e.placing = null }) }
    e.colorPicker?.let { start ->
        HsvColorDialog(
            start = start,
            onDismiss = { e.colorPicker = null },
            onPick = { c ->
                e.colorPicker = null
                e.look = e.look.copy(color = c)
            },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp),
    )
}

/** One way the picture could be: the chosen one lit, the others a little back. */
@Composable
private fun LookChoice(look: StremioProfiles.Look, stamp: Long, selected: Boolean, label: String, onClick: () -> Unit) {
    val light = remember(look.color, look.photo, stamp) { Color(ProfileLight.halo(look)) }
    Box(
        Modifier
            .size(64.dp)
            .clickable(interactionSource = null, indication = null, role = Role.RadioButton, onClickLabel = label, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.size(42.dp).lumoraGlow(CircleShape, color = light, rest = 1f, halo = 12.dp, rim = false))
        ProfileAvatar(look, stamp, Modifier.size(if (selected) 54.dp else 48.dp).graphicsLayer { alpha = if (selected) 1f else 0.62f })
    }
}

/** One of the ready-made colours; the chosen one carries a tick. */
@Composable
private fun ColourChoice(col: Int, selected: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.m3p_editor_colour_hex, String.format("#%06X", 0xFFFFFF and col))
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(remember(col) { AvatarDrawable.tones(col).let { Brush.verticalGradient(listOf(Color(it.rim), Color(it.top))) } })
            .clickable(role = Role.RadioButton, onClickLabel = label, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

private val RAINBOW = listOf(Color(0xFFFF3B30), Color(0xFFFFCC00), Color(0xFF34C759), Color(0xFF007AFF), Color(0xFFAF52DE))
