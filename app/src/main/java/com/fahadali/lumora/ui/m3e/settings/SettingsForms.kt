@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.settings

import android.app.Activity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.fahadali.lumora.R

/**
 * THE kit's text field look, one for every field the app takes typing in (the form dialogs'
 * [FormField], the PIN, Play a link's links, Add addon, Settings' prompts), matching the kit's
 * search pill (LumoraTopAppBarSearch): an M3 filled field on surfaceContainerHighest with [shape]
 * (28dp corners: a one-line field is a full pill, a field that grows to several lines keeps the
 * same round corners) and NO indicator line. Round 1 critics found three looks in one flow: a stock
 * filled field with square bottom corners and an underline (Play a link, the forms, the PIN), the
 * pill (Add addon) and an outlined box (Settings' prompt, a bug per DESIGN_ONE_SYSTEM).
 *
 * Focused: the label and caret in the page's primary. Wrong: the label, the note under the field
 * and the trailing icon in the error colour, and the pill itself takes a faint error tint (there is
 * no underline to turn red, and a ring on the field would also wrap the note under it).
 */
object LumoraFieldDefaults {
    /** 28dp corners: a full pill at one line (56dp), the same round corners when it grows. */
    val shape = RoundedCornerShape(28.dp)

    /** The field's colours from [cs] (the page's scheme: a title's, or Lumora light's). */
    @Composable
    fun colors(cs: ColorScheme = MaterialTheme.colorScheme): TextFieldColors = TextFieldDefaults.colors(
        focusedContainerColor = cs.surfaceContainerHighest,
        unfocusedContainerColor = cs.surfaceContainerHighest,
        disabledContainerColor = cs.surfaceContainerHighest.copy(alpha = 0.6f),
        errorContainerColor = lerp(cs.surfaceContainerHighest, cs.error, ERROR_TINT),
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
        errorIndicatorColor = Color.Transparent,
        cursorColor = cs.primary,
        focusedLabelColor = cs.primary,
        unfocusedLabelColor = cs.onSurfaceVariant,
        focusedPlaceholderColor = cs.onSurfaceVariant,
        unfocusedPlaceholderColor = cs.onSurfaceVariant,
    )

    /** How much of the error colour a wrong field's pill takes. */
    private const val ERROR_TINT = 0.14f
}

/**
 * One field of a form dialog in the kit's field look ([LumoraFieldDefaults]: a pill on
 * surfaceContainerHighest, no underline), its label floating above the text once typed in, the
 * error (or a hint, or "Optional" for an [optional] field) under it. Every field of a form looks the
 * same: the label names the field, "Optional" never goes in the label. The keyboard's action moves
 * on to the next field ([ImeAction.Next]) or runs [onDone] on the last one. [password]: hidden,
 * with a show / hide eye (and the password keyboard, whatever [keyboardType] says).
 */
@Composable
fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    hint: String? = null,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    last: Boolean = false,
    password: Boolean = false,
    optional: Boolean = false,
    onDone: () -> Unit = {},
) {
    var shown by rememberSaveable { mutableStateOf(false) }
    val note = error ?: hint ?: if (optional) stringResource(R.string.m3e_field_optional) else null
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        isError = error != null,
        supportingText = note?.let { { Text(it) } },
        shape = LumoraFieldDefaults.shape,
        colors = LumoraFieldDefaults.colors(),
        visualTransformation = if (password && !shown) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (password) {
            {
                IconButton(onClick = { shown = !shown }, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = stringResource(if (shown) R.string.m3e_hide_password else R.string.m3e_show_password),
                    )
                }
            }
        } else null,
        keyboardOptions = KeyboardOptions(
            capitalization = capitalization,
            autoCorrectEnabled = false,
            keyboardType = if (password) KeyboardType.Password else keyboardType,
            imeAction = if (last) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = if (last) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
    )
}

/**
 * Screens whose notices are the page's own M3 snackbar ([SettingsNotices]): a Compose settings page
 * or Edit rows. Anywhere else a notice is the View screens' own ([com.fahadali.lumora.ui.common.Hud]).
 */
interface M3eNoticeHost

/** A short notice on [activity]: its page's snackbar when it is a Compose page, else the View notice. */
fun notice(activity: Activity?, text: String, long: Boolean = false) {
    when (activity) {
        null -> Unit
        is M3eNoticeHost -> SettingsNotices.post(text)
        else -> com.fahadali.lumora.ui.common.Hud.show(activity, text, long = long)
    }
}
