package com.fahadali.lumora.ui.common

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.os.bundleOf
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import com.fahadali.lumora.ui.m3e.settings.LumoraFieldDefaults
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import kotlinx.coroutines.launch

/** A channel's own name, over the provider's ([com.fahadali.lumora.data.ChannelNames]). Emptied: the provider's again. Survives a fold. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class ChannelNameDialog : M3eDialogFragment() {
    @Composable
    override fun Content() {
        val args = requireArguments()
        var name by rememberSaveable(stateSaver = TextFieldValue.Saver) {
            val given = args.getString(ARG_NAME).orEmpty()
            mutableStateOf(TextFieldValue(given, TextRange(given.length)))
        }
        val save = {
            val app = app
            val id = args.getLong(ARG_CHANNEL)
            val now = name.text
            dismiss()
            app.appScope.launch { app.repository.getChannel(id)?.let { app.repository.renameChannel(it, now) } }
            Unit
        }
        // The cursor stands after the name, and the keyboard is up: there is nothing else to do here.
        val field = remember { FocusRequester() }
        FormDialog(
            onDismissRequest = { dismiss() },
            confirmButton = { LumoraDialogMainAction(label = stringResource(R.string.save), onClick = save) },
            dismissButton = { TextButton(onClick = { dismiss() }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.channel_rename)) },
            text = {
                val keyboard = LocalSoftwareKeyboardController.current
                // In here: the box stands in the dialog's own window, which is there only now.
                LaunchedEffect(Unit) {
                    runCatching { field.requestFocus() }
                    keyboard?.show()
                }
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(field),
                    label = { Text(stringResource(R.string.playlist_name)) },
                    supportingText = { Text(stringResource(R.string.channel_rename_hint)) },
                    singleLine = true,
                    shape = LumoraFieldDefaults.shape,
                    colors = LumoraFieldDefaults.colors(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
            },
        )
    }

    companion object {
        private const val TAG = "channel_name"
        private const val ARG_CHANNEL = "channel"
        private const val ARG_NAME = "name"

        fun show(context: Context, ch: ChannelEntity) {
            val fm = managerOf(context) ?: return
            show(fm, ChannelNameDialog().apply { arguments = bundleOf(ARG_CHANNEL to ch.id, ARG_NAME to ch.name) }, TAG)
        }
    }
}
