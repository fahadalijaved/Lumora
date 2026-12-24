@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import android.os.Bundle
import android.text.format.DateFormat
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Surface
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimeInputColors
import androidx.compose.material3.TimeInputDefaults
import androidx.compose.material3.TimePicker
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TimePickerColors
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentManager
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.LumoraLightTheme
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment

/**
 * The kit's time picker (W2-SHELL, docs/M3E_MIGRATION.md "Shared kit"): an M3 time picker dialog
 * with the clock dial ([TimePicker]) and the typed [TimeInput], switched by M3's own display-mode
 * toggle (the mode is kept across a recreate). The [state] follows the phone's 12 / 24-hour setting
 * when made with [rememberLumoraTimePickerState]. Save answers [onConfirm] with the hour (0..23) and
 * minute; Cancel / outside / Back [onDismiss]; an optional third button ([neutralLabel], at the
 * start: "Turn off", "End of episode") answers [onNeutral].
 *
 * In-page for Compose screens ("open" in rememberSaveable state); View callers and anything that
 * must survive a fold use [TimePickerDialogFragment].
 */
@Composable
fun LumoraTimePickerDialog(
    state: TimePickerState,
    title: String,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit,
    neutralLabel: String? = null,
    onNeutral: (() -> Unit)? = null,
) {
    var mode by rememberSaveable(stateSaver = ModeSaver) { mutableStateOf(TimePickerDisplayMode.Picker) }
    // Our own M3 dialog frame instead of M3's TimePickerDialog (round 2 critics): its layout keeps
    // a fixed 24dp under the actions row, and with the buttons' 48dp touch targets that left a
    // ~28dp empty band under Cancel / Save. Here the actions sit on the frame's 8dp bottom padding,
    // like M3's own DatePickerDialog, and the frame wraps its content in every layout (the dial
    // under the time on the cover screen, beside it on the unfolded one), scrolling when the
    // window is shorter than the picker. The colours come from the LumoraTheme around it: inside
    // the player that is the title's scheme (M3eDialogFragment's theme follows the activity's
    // LumenHost), LumoraTheme's hue-free graphite only when the title has no art (never the
    // neutral scheme's sand, round 1 critics).
    BasicAlertDialog(
        onDismissRequest = onDismiss,
        // The kit's dialog width (FormDialog's rule): 24dp of the screen showing on each side,
        // never edge to edge on the cover screen; kept clear of the system bars.
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = if (isShort()) 8.dp else 24.dp)
            .widthIn(max = 560.dp),
    ) {
        // The kit's dim, as under every FormDialog (round 3 critics: on the theme's ~60% dim the
        // "Settings" header and "Me" stayed readable behind Bedtime, against 80% behind the choice
        // and confirm dialogs). One write per composition, nothing per frame.
        LumoraDialogScrim()
        // ONE accent system (round 3 critics): without a title colour the scheme around us is the
        // hue-free graphite, so the dial, the hour box and AM / PM came out stock grey beside the
        // amber Save (LumoraDialogMainAction takes Lumora light by itself). The whole dialog takes
        // Lumora light; with a title colour this is a no-op and the title's scheme stays.
        LumoraLightTheme { PickerFrame(state, title, mode, { mode = it }, onConfirm, onDismiss, neutralLabel, onNeutral) }
    }
}

/** A phone held sideways: M3's dial, a title over it and the buttons under it don't fit one above another. */
@Composable
private fun isShort(): Boolean = LocalConfiguration.current.screenHeightDp < SHORT_DP

private const val SHORT_DP = 480

@Composable
private fun PickerFrame(
    state: TimePickerState,
    title: String,
    mode: TimePickerDisplayMode,
    onMode: (TimePickerDisplayMode) -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit,
    neutralLabel: String?,
    onNeutral: (() -> Unit)?,
) {
    // Short: the title moves down beside the buttons, and those never scroll away (held sideways,
    // Save sat under the dialog's edge and a time couldn't be set at all, 2026-12-22).
    val short = isShort()
    run {
        // The kit's dialog surface and shape (FormDialog's: surfaceContainerHigh, extraLarge), so
        // the picker reads as the same kit as Backup feed, Play a link or a PIN dialog (round 3
        // critics: it sat one tone lower, on surfaceContainer).
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(top = if (short) 12.dp else 24.dp, bottom = if (short) 8.dp else 16.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                // The caller's title says what the time is for ("I go to bed at", "Pick a time"), in
                // the kit's dialog / sheet title style (sheetTitle: headlineSmall on the header face,
                // onSurface, a heading) with FormDialog's 16dp under it, never M3's small grey label.
                if (!short) LumoraSheetTitle(title, Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp))
                Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                    if (mode == TimePickerDisplayMode.Picker) TimePicker(state = state, colors = lumoraTimePickerColors())
                    else TimeInput(state = state, colors = lumoraTimeInputColors())
                }
                }
                // Toggle at the start (its glyph on the title's 24dp line), the buttons' text ending
                // on the same 24dp line at the end.
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 20.dp, top = if (short) 0.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // M3's own toggle draws the old filled Material keyboard / clock glyphs: the
                    // same switch with Lumora's rounded Material Symbols (round 1 critics).
                    val typing = mode == TimePickerDisplayMode.Input
                    IconButton(onClick = { onMode(if (typing) TimePickerDisplayMode.Picker else TimePickerDisplayMode.Input) }, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            if (typing) Icons.Rounded.Schedule else Icons.Rounded.Keyboard,
                            contentDescription = stringResource(if (typing) R.string.time_picker_to_dial else R.string.time_picker_to_input),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (short) {
                        Text(
                            title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() },
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (neutralLabel != null && onNeutral != null) {
                        TextButton(onClick = onNeutral, shapes = ButtonDefaults.shapes()) { Text(neutralLabel) }
                    }
                    TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) }
                    // Save is the main action: the kit's filled pill with the action halo (in a
                    // HaloTarget, so the halo fits the pill); Cancel and the neutral one stay text buttons.
                    LumoraDialogMainAction(stringResource(R.string.time_picker_save), { onConfirm(state.hour, state.minute) })
                }
            }
        }
    }
}

/**
 * The picker's colours, every one mapped from [LumoraTheme]'s scheme. Round 1 critics: the stock
 * mapping left the unselected AM / PM segment a solid black blob; then (shell round 1) the
 * unselected half on the dialog's own colour left "AM" floating as bare text, and the selected hour
 * box (primaryContainer, dark text) clashed with the dial's lighter primary selector.
 *
 * Now ONE accent: the dial's selector is primary, and every selected box / segment is that same
 * primary laid over the field ([selectedTint]) with primary digits, so the selected hour reads in
 * the same light tone as the minute box's digits instead of heavy dark text on a second amber. The
 * hour / minute boxes, the dial and BOTH period segments sit on surfaceContainerHighest, and the
 * period group keeps its outline, so AM / PM reads as one two-segment control.
 */
@Composable
private fun lumoraTimePickerColors(): TimePickerColors {
    val cs = MaterialTheme.colorScheme
    val selected = selectedTint()
    return TimePickerDefaults.colors(
        clockDialColor = cs.surfaceContainerHighest,
        selectorColor = cs.primary,
        containerColor = cs.surfaceContainerHigh,
        periodSelectorBorderColor = cs.outline,
        clockDialSelectedContentColor = cs.onPrimary,
        clockDialContentColor = cs.onSurface,
        periodSelectorSelectedContainerColor = selected,
        periodSelectorContainerColor = cs.surfaceContainerHighest,
        periodSelectorSelectedContentColor = cs.primary,
        periodSelectorContentColor = cs.onSurfaceVariant,
        timeSelectorSelectedContainerColor = selected,
        timeSelectorContainerColor = cs.surfaceContainerHighest,
        timeSelectorSelectedContentColor = cs.primary,
        timeSelectorContentColor = cs.onSurface,
    )
}

/** The typed input's colours: the same mapping as [lumoraTimePickerColors] (one accent, an outlined period pair; its typed fields keep M3 text-field colours). */
@Composable
private fun lumoraTimeInputColors(): TimeInputColors {
    val cs = MaterialTheme.colorScheme
    val selected = selectedTint()
    return TimeInputDefaults.colors(
        containerColor = cs.surfaceContainerHigh,
        periodSelectorBorderColor = cs.outline,
        periodSelectorSelectedContainerColor = selected,
        periodSelectorContainerColor = cs.surfaceContainerHighest,
        periodSelectorSelectedContentColor = cs.primary,
        periodSelectorContentColor = cs.onSurfaceVariant,
    )
}

/**
 * A selected box / segment: the dial's primary at 24% over surfaceContainerHighest (opaque), so it
 * is the same hue as the selector with light primary text on it (always dark: primary is the light
 * tone, so it reads on this dark tint).
 */
@Composable
private fun selectedTint(): Color {
    val cs = MaterialTheme.colorScheme
    return cs.primary.copy(alpha = 0.24f).compositeOver(cs.surfaceContainerHighest)
}

/** A picker state at [hour]:[minute] (saved across a recreate) that follows the phone's 12 / 24-hour setting. */
@Composable
fun rememberLumoraTimePickerState(hour: Int, minute: Int): TimePickerState {
    val context = LocalContext.current
    return rememberTimePickerState(
        initialHour = hour.coerceIn(0, 23),
        initialMinute = minute.coerceIn(0, 59),
        is24Hour = DateFormat.is24HourFormat(context),
    )
}

private val ModeSaver = Saver<TimePickerDisplayMode, Int>(
    save = { if (it == TimePickerDisplayMode.Input) 1 else 0 },
    restore = { if (it == 1) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker },
)

/**
 * [LumoraTimePickerDialog] as a fold-safe dialog (the kit's fold rule): built only from its
 * arguments, it answers on its request key with a fragment result carrying [KEY_HOUR], [KEY_MINUTE],
 * [KEY_ACTION] ([ACTION_SAVE] / [ACTION_NEUTRAL]) and the caller's payload, echoed. Cancel sends
 * nothing. The time being picked survives a recreate (the picker's state is rememberSaveable).
 * Users: Bedtime (W2-HOME / W2-POLISH), the player's sleep timer (W2-PLAYER-OVERLAYS).
 */
class TimePickerDialogFragment : M3eDialogFragment() {

    @Composable
    override fun Content() {
        val args = requireArguments()
        val state = rememberLumoraTimePickerState(args.getInt(ARG_HOUR), args.getInt(ARG_MINUTE))
        val neutralRes = args.getInt(ARG_NEUTRAL, 0)
        LumoraTimePickerDialog(
            state = state,
            title = stringResource(args.getInt(ARG_TITLE, R.string.time_picker_title)),
            onConfirm = { h, m -> answer(ACTION_SAVE, h, m) },
            onDismiss = { dismiss() },
            neutralLabel = if (neutralRes != 0) stringResource(neutralRes) else null,
            onNeutral = if (neutralRes != 0) ({ answer(ACTION_NEUTRAL, state.hour, state.minute) }) else null,
        )
    }

    /** Answers on the request key (the payload echoed), then closes. */
    fun answer(action: String, hour: Int, minute: Int) {
        val args = arguments ?: return
        val out = Bundle()
        args.getBundle(ARG_PAYLOAD)?.let(out::putAll)
        out.putInt(KEY_HOUR, hour)
        out.putInt(KEY_MINUTE, minute)
        out.putString(KEY_ACTION, action)
        result(args.getString(ARG_REQUEST).orEmpty(), out)
        dismiss()
    }

    companion object {
        const val TAG = "lumora_time_picker"

        /** In the answer: the hour (0..23), the minute, and which button. */
        const val KEY_HOUR = "hour"
        const val KEY_MINUTE = "minute"
        const val KEY_ACTION = "action"
        const val ACTION_SAVE = "save"
        const val ACTION_NEUTRAL = "neutral"

        private const val ARG_REQUEST = "request"
        private const val ARG_HOUR = "hour"
        private const val ARG_MINUTE = "minute"
        private const val ARG_TITLE = "title"
        private const val ARG_NEUTRAL = "neutral"
        private const val ARG_PAYLOAD = "payload"

        /**
         * [requestKey]: where the answer goes; [titleRes]: what the time is for; [neutralLabelRes]:
         * an optional third button (0: none); [payload]: echoed in the answer.
         */
        fun newInstance(
            requestKey: String,
            hour: Int,
            minute: Int,
            titleRes: Int = R.string.time_picker_title,
            neutralLabelRes: Int = 0,
            payload: Bundle? = null,
        ) = TimePickerDialogFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_REQUEST, requestKey)
                putInt(ARG_HOUR, hour)
                putInt(ARG_MINUTE, minute)
                putInt(ARG_TITLE, titleRes)
                putInt(ARG_NEUTRAL, neutralLabelRes)
                payload?.let { putBundle(ARG_PAYLOAD, it) }
            }
        }

        /** Shows it on [fm] (once per [tag]). */
        fun show(fm: FragmentManager, dialog: TimePickerDialogFragment, tag: String = TAG) = M3eDialogFragment.show(fm, dialog, tag)
    }
}
