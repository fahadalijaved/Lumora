@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.fahadali.lumora.ui.m3e.settings

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.ui.m3e.LumoraLightTheme
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.LumoraTitleTheme
import com.fahadali.lumora.ui.m3e.components.LumoraDialogScrim
import com.fahadali.lumora.ui.m3e.isNight

/** An activity that is a picture first (the player): its dialogs stay dark in light mode, as its own controls do. */
interface OverVideo

/**
 * A Material 3 Expressive dialog that survives a fold, for screens that are still Views as much as
 * for Compose pages (the shared forms: Xtream login, M3U link, Install addon, Stremio sign-in).
 *
 * The fragment is headless: its view is an empty ComposeView added to the activity's content, and
 * [Content] draws the kit's [FormDialog] (a window of its own). A fold recreates the activity; the
 * FragmentManager makes the fragment again from its arguments and the ComposeView restores every
 * `rememberSaveable` (what was typed, an error under a field). So, like the old SESL dialog
 * fragments, nothing may depend on a callback from the screen that opened it: the work runs on the
 * app's scope where it must outlive the screen, and the page behind hears back through a fragment
 * result ([result]).
 */
abstract class M3eDialogFragment : Fragment() {

    protected val app: LumoraApp get() = requireContext().applicationContext as LumoraApp

    /** The dialog itself (the kit's [FormDialog], a window of its own); call [dismiss] to close it. */
    @Composable
    protected abstract fun Content()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            // Nothing of its own on screen (the dialog is its own window): 0 x 0, never in the way of
            // the page's touches or focus.
            layoutParams = ViewGroup.LayoutParams(0, 0)
            isFocusable = false
            isFocusableInTouchMode = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            // The page's scheme, not stock grey: the list pages that open these dialogs (Playlists,
            // Addons, Settings) wear Lumora light (LumoraLightTheme), and a bare LumoraTheme on an
            // activity with no title palette fell back to the hue-free graphite, so the Edit
            // playlist dialog sat grey on the warm page (round 3 critics). LumoraLightTheme keeps a
            // title's scheme where the activity has one (a title page) and is Lumora's warm light
            // otherwise, the same rule as the pages, so a dialog always matches what is behind it.
            // (Qualified: inside apply, a bare Content() is the ComposeView's own and recurses.)
            // Over a video it is dark whatever the app's theme ([OverVideo]).
            setContent {
                LumoraTheme(dark = isNight() || requireActivity() is OverVideo) {
                    LumoraLightTheme {
                        val light = pageLight
                        if (light == null) this@M3eDialogFragment.Content() else LumoraTitleTheme(light()) { this@M3eDialogFragment.Content() }
                    }
                }
            }
        }

    /** Closes the dialog (also after the state was saved: the dialog is simply not made again). */
    fun dismiss() {
        if (!isAdded) return
        parentFragmentManager.beginTransaction().remove(this).commitAllowingStateLoss()
    }

    /** Same as [dismiss] (the SESL dialogs' name, kept for callers that close a dialog by tag). */
    fun dismissAllowingStateLoss() = dismiss()

    /** Tells the page behind: a fragment result on the FragmentManager this dialog was shown on. */
    protected fun result(key: String, data: Bundle = Bundle()) = parentFragmentManager.setFragmentResult(key, data)

    companion object {
        /** The TV: the colour its page has now (it isn't on the activity's Lumen host, so a dialog stayed amber). Null: the phone. */
        var pageLight: (() -> ArtPalette?)? = null

        /**
         * Where a dialog for [context] goes: its activity's FragmentManager, or null when there is
         * none to use (not a FragmentActivity, or its state is already saved).
         */
        fun managerOf(context: Context): FragmentManager? =
            (context as? FragmentActivity)?.supportFragmentManager?.takeIf { !it.isStateSaved && !it.isDestroyed }

        /** Shows [dialog] on [fm] unless one with the same [tag] is already up (a double tap). */
        fun show(fm: FragmentManager, dialog: M3eDialogFragment, tag: String) {
            if (fm.findFragmentByTag(tag) != null) return
            fm.beginTransaction().add(android.R.id.content, dialog, tag).commit()
        }
    }
}

/** A wait inside a dialog: the M3E loading indicator beside a status line ("Checking…"). */
@Composable
fun DialogBusyRow(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        LoadingIndicator(Modifier.size(32.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The fields of a form dialog, 12dp apart. */
@Composable
fun DialogFields(content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}

/**
 * THE kit dialog window (Xtream / M3U login, Install addon, Stremio sign-in, every Settings dialog,
 * the licence notices): an M3 basic dialog that is always 280-560dp wide with 24dp of the screen
 * showing on each side, centred, whatever the activity's dialog theme says (the platform default
 * width laid it edge to edge on the cover screen). Title, a body that scrolls when the keyboard (or
 * a long licence text) leaves too little room, then the actions on the right, 16dp from the bottom.
 * Same slots as M3's AlertDialog, so callers swap it in as is. The page behind is dimmed by the kit's
 * scrim ([LumoraDialogScrim]: the same dim under every kit dialog, so one never stands out as stock).
 *
 * Every kit dialog uses it (ChoiceDialog, ConfirmDialog, the chip editor, Play a link, Settings'
 * prompts), so they all share one width, inset and dim. [neutralButton] sits at the START of the
 * action row, apart from Cancel / confirm (a Reset must never read as a confirm). The actions wrap
 * onto a second line, end-aligned, when they don't fit side by side (three labels on the 384dp
 * cover screen), as M3's AlertDialog does. [bodyGap]: room between the body and the actions (a list
 * whose rows carry their own padding needs less). The main action is the kit's
 * [com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction]; the others are TextButtons.
 */
@Composable
fun FormDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    neutralButton: (@Composable () -> Unit)? = null,
    bodyGap: Dp = 20.dp,
    /** On the window itself (a remote's keys, before its buttons get them). */
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    // Down from a field is the main action (Cancel was nearer, and first).
    val main = remember { FocusRequester() }
    val actions = Modifier.focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Down) main.requestFocus() } }.focusGroup()
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // The kit's dim (one write per composition, nothing per frame).
        LumoraDialogScrim()
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp), contentAlignment = Alignment.Center) {
            Surface(
                modifier = modifier.widthIn(min = 280.dp, max = 560.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = cs.surfaceContainerHigh,
                contentColor = cs.onSurfaceVariant,
            ) {
                Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp)) {
                    if (title != null) {
                        ProvideTextStyle(MaterialTheme.typography.headlineSmall.copy(color = cs.onSurface)) { title() }
                        Spacer(Modifier.size(16.dp))
                    }
                    if (text != null) {
                        Box(Modifier.weight(1f, fill = false)) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() }
                        }
                        Spacer(Modifier.size(bodyGap))
                    }
                    if (neutralButton != null) {
                        FlowRow(
                            actions.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            KeyRing(neutralButton)
                            // Takes what is left of the first line: the neutral at the start, the rest at the end.
                            Spacer(Modifier.weight(1f))
                            dismissButton?.let { KeyRing(it) }
                            KeyRing(confirmButton, Modifier.focusRequester(main))
                        }
                    } else {
                        FlowRow(
                            actions.align(Alignment.End),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            dismissButton?.let { KeyRing(it) }
                            KeyRing(confirmButton, Modifier.focusRequester(main))
                        }
                    }
                }
            }
        }
    }
}

/**
 * A ring around a dialog's button while a remote or a keyboard is on it (a finger never focuses one). The main action
 * glows at rest, so without this the focused Cancel beside it looked like the one that wasn't chosen.
 */
@Composable
private fun KeyRing(button: @Composable () -> Unit, modifier: Modifier = Modifier) {
    var on by remember { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurface
    Box(
        modifier.onFocusChanged { on = it.hasFocus }.drawWithContent {
            drawContent()
            if (!on) return@drawWithContent
            // Around the pill you see (40dp), not the 48dp it can be touched in.
            val out = 3.dp.toPx()
            val h = minOf(size.height, 40.dp.toPx()) + 2 * out
            drawRoundRect(
                ink,
                topLeft = Offset(-out, (size.height - h) / 2f),
                size = Size(size.width + 2 * out, h),
                cornerRadius = CornerRadius(h / 2f),
                style = Stroke(2.5.dp.toPx()),
            )
        },
    ) { button() }
}

