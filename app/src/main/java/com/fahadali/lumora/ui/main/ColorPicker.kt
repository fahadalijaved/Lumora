@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.components.LumoraDialogScrim
import com.fahadali.lumora.ui.m3e.settings.FormDialog

/**
 * "Any colour" for a profile (Material 3 Expressive): hue, saturation and brightness sliders,
 * each over its own colour strip, with the avatar's gradient and its hex as they change. [onPick]
 * gets the colour on Done. In the kit's dialog window (FormDialog), like every other kit dialog.
 */
@Composable
internal fun HsvColorDialog(start: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val initial = remember(start) { FloatArray(3).also { android.graphics.Color.colorToHSV(start, it) } }
    var hue by rememberSaveable(start) { mutableStateOf(initial[0]) }
    var sat by rememberSaveable(start) { mutableStateOf(initial[1]) }
    var value by rememberSaveable(start) { mutableStateOf(initial[2]) }
    val color = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
    val pure = android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f))
    // The kit's dialog window (FormDialog: the width, inset, surface and title face of every kit
    // dialog), Done as the kit's main action pill, the kit's scrim. A stock AlertDialog here was a
    // second dialog look beside the profile editor's kit dialogs.
    FormDialog(
        onDismissRequest = onDismiss,
        confirmButton = { LumoraDialogMainAction(stringResource(R.string.done), onClick = { onPick(color) }) },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
        title = {
            LumoraDialogScrim()
            Text(stringResource(R.string.color_custom))
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Brush.linearGradient(listOf(Color(color), Color(AvatarDrawable.shade(color))))),
                )
                Text(
                    String.format("#%06X", 0xFFFFFF and color),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                Channel(stringResource(R.string.color_hue), hue, 0f..360f, HUES, color) { hue = it }
                Channel(stringResource(R.string.color_saturation), sat, 0f..1f, listOf(Color.Gray, Color(pure)), color) { sat = it }
                Channel(stringResource(R.string.color_brightness), value, 0f..1f, listOf(Color.Black, Color.White), color) { value = it }
            }
        },
    )
}

/** One slider: its name, its colour strip, and the slider itself (the thumb in the colour chosen). */
@Composable
private fun Channel(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    strip: List<Color>,
    current: Int,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.Start) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(
            Modifier
                .padding(top = 6.dp)
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(strip)),
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Color(current), activeTrackColor = Color(current)),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private val HUES = List(7) { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }
