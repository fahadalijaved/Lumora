@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.links

import android.content.ClipboardManager
import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.TextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.LinkParser
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.m3e.LumoraLightTheme
import com.fahadali.lumora.ui.m3e.components.HaloTarget
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.components.LumoraListDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraSegmentedItem
import com.fahadali.lumora.ui.m3e.components.LumoraSubheader
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import com.fahadali.lumora.ui.m3e.settings.LumoraFieldDefaults
import com.fahadali.lumora.ui.m3e.settings.IconStyle
import com.fahadali.lumora.ui.m3e.settings.RowIcon
import com.fahadali.lumora.ui.m3e.settings.Tone
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * "Play a link" (W2-D, M3E): an M3E dialog that survives a fold. The links field (several lines,
 * names on the line above each optional) keeps what was typed across a fold (rememberSaveable); the
 * first time it opens it is filled from the clipboard when that holds a link. Under it, the Recent
 * links: a tap plays the whole list from that one (zappable, as before), Clear forgets them. Play
 * reads the field itself, remembers the links on the app's scope and opens the player; a field with
 * no link in it says so under the field and stays open. Nothing comes from or goes back to the page
 * that opened it.
 */
class PlayLinksDialog : M3eDialogFragment() {

    /** Types into the field as a person would (the screen tests: Robolectric has no keyboard). */
    @VisibleForTesting
    internal var type: ((String) -> Unit)? = null
        private set

    /** What the field holds now (the screen tests). */
    @VisibleForTesting
    internal var typed: String = ""
        private set

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        // The first time only: a link on the clipboard. After a fold: what was in the field.
        var text by rememberSaveable { mutableStateOf(clipboardLink(ctx)) }
        var error by rememberSaveable { mutableStateOf<String?>(null) }
        var recent by remember { mutableStateOf(PlayLinks.load(ctx)) }
        type = {
            text = it
            error = null
        }
        typed = text
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val none = stringResource(R.string.play_link_none)
        val submit: () -> Unit = { if (!play(text)) error = none }
        // ONE scheme for the whole dialog: Lumora light (a title's scheme where the activity shows
        // one, else Lumora's warm amber), as Settings' dialogs and the main action wear. The graphite
        // surface, field, Cancel / Clear and play circles had the amber Play pill pasted on them
        // (round 3 critics). A no-op where the host already wears it (M3eDialogFragment).
        LumoraLightTheme { Body(ctx, text, { text = it }, error, { error = it }, recent, { recent = it }, focus, submit) }
        LaunchedEffect(Unit) {
            // Empty: ready to paste or type. Filled from the clipboard: Play is one tap away.
            if (text.isEmpty()) {
                runCatching { focus.requestFocus() }
                keyboard?.show()
            }
        }
    }

    @Composable
    private fun Body(
        ctx: Context,
        text: String,
        setText: (String) -> Unit,
        error: String?,
        setError: (String?) -> Unit,
        recent: List<PlayLinks.Saved>,
        setRecent: (List<PlayLinks.Saved>) -> Unit,
        focus: FocusRequester,
        submit: () -> Unit,
    ) {
        val cs = MaterialTheme.colorScheme
        // The kit's dialog window: inset like every kit dialog (AlertDialog went edge to edge).
        FormDialog(
            onDismissRequest = { dismiss() },
            // Play is the main action: a filled M3E button with Lumora's halo (lit at rest while it
            // can play, brighter pressed; none while disabled), Cancel a text button beside it.
            confirmButton = {
                // The kit's main action (LumoraDialogMainAction: a filled M3E pill in a HaloTarget,
                // its halo lit at rest while it can play, none while disabled): the same look as
                // Bedtime's / the sleep timer's Save and every confirm dialog.
                LumoraDialogMainAction(stringResource(R.string.play), submit, enabled = text.isNotBlank())
            },
            dismissButton = { TextButton(onClick = { dismiss() }, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
            title = { Text(stringResource(R.string.play_link)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    // The kit's field, as every form dialog's (FormField, the PIN, Add addon): a pill
                    // on surfaceContainerHighest with no underline (LumoraFieldDefaults). It starts
                    // one line tall (a full pill; a pasted link left two empty lines under it) and
                    // grows to 6, keeping the same round corners.
                    TextField(
                        value = text,
                        onValueChange = {
                            setText(it)
                            setError(null)
                        },
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        label = { Text(stringResource(R.string.actions_links_label)) },
                        placeholder = { Text(stringResource(R.string.play_link_hint)) },
                        minLines = 1,
                        maxLines = 6,
                        shape = LumoraFieldDefaults.shape,
                        colors = LumoraFieldDefaults.colors(cs),
                        isError = error != null,
                        supportingText = error?.let { { Text(it) } },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.None,
                        ),
                    )
                    if (recent.isNotEmpty()) {
                        LumoraSubheader(
                            stringResource(R.string.play_link_recent),
                            top = 12.dp,
                            trailing = {
                                TextButton(onClick = {
                                    PlayLinks.clear(ctx)
                                    setRecent(emptyList())
                                }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.play_link_clear)) }
                            },
                        )
                        val list = recent
                        list.forEachIndexed { i, s ->
                            LumoraSegmentedItem(
                                index = i,
                                count = list.size,
                                headline = s.name,
                                supporting = hostOf(s.url),
                                onClick = { playRecent(list, i) },
                                // The same 40dp tonal circle as Settings' rows.
                                leading = { RowIcon(LumoraIcons.play, IconStyle.TONAL, Tone.SECONDARY) },
                                colors = LumoraListDefaults.colors(cs.surfaceContainerHighest),
                            )
                        }
                    }
                }
            },
        )
    }

    /** Plays what was typed. False: no playable link in it (the dialog stays, saying so). */
    @VisibleForTesting
    internal fun play(text: String): Boolean {
        val entries = LinkParser.parse(text)
        if (entries.isEmpty()) return false
        val app = app
        app.appScope.launch(Dispatchers.IO) { PlayLinks.remember(app, entries) }
        startActivity(PlayerActivity.linksIntent(requireContext(), entries))
        dismiss()
        return true
    }

    /** The Recent links as one zappable list, from row [index]. */
    private fun playRecent(list: List<PlayLinks.Saved>, index: Int) {
        startActivity(PlayerActivity.linksIntent(requireContext(), list.map { it.toEntry() }, index))
        dismiss()
    }

    companion object {
        const val TAG = "play_links"

        /** The clipboard's text when it holds a playable link, else "". */
        private fun clipboardLink(context: Context): String = runCatching {
            val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
            val text = clip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            if (LinkParser.parse(text).isNotEmpty()) text else ""
        }.getOrDefault("")

        /** A Recent link's second line: its server. */
        private fun hostOf(url: String): String? = runCatching { java.net.URI(url.substringBefore('|').trim()).host }.getOrNull()
    }
}
