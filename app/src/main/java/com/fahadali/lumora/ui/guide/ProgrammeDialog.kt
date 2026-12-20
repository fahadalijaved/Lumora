@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.guide

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationAdd
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import com.fahadali.lumora.ui.m3e.components.LumoraLogoPlate
import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.common.ensureNotificationPermission
import com.fahadali.lumora.ui.m3e.components.LocalLumoraFieldTints
import com.fahadali.lumora.ui.m3e.components.LumoraFieldTints
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraSheetBottom
import com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraOverlay
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.work.Reminders
import kotlinx.coroutines.launch

/**
 * One programme, from the guide grid, a channel's own guide and Search: what it is, and what can be
 * done with it now (watch it live, catch it up, or be reminded before it starts). The channel's
 * guide used to answer an upcoming show with only "Not aired yet".
 *
 * Material 3 Expressive (W1-GUIDE): [ProgrammeSheet], a modal bottom sheet. The Compose guide pages
 * (GuideScreen, ChannelGuideScreen) show it in-page, with the open programme in their saved state, so
 * it comes back after a fold. [show] is for callers that only have lambdas (Search): it opens the same
 * sheet through LumoraOverlay, which is never restored after a recreate, so it simply closes on a
 * fold, as the old alert dialog did (it holds no typed input).
 */
object ProgrammeDialog {

    /** The overlay's tag: one programme sheet at a time. */
    private const val TAG = "programme"

    fun show(
        activity: FragmentActivity,
        ch: ChannelEntity,
        p: ProgrammeEntity,
        canCatchUp: Boolean,
        onWatchLive: () -> Unit,
        onCatchUp: () -> Unit,
    ) {
        LumoraOverlay.show(activity, TAG) { close ->
            ProgrammeSheet(
                channel = ch.name,
                logo = ch.logo,
                p = p,
                canCatchUp = canCatchUp,
                reminderSet = remember { Reminders.isSet(activity, ch, p) },
                onWatchLive = onWatchLive,
                onCatchUp = onCatchUp,
                onReminder = { wasSet -> toggleReminder(activity, ch, p, wasSet) },
                onDismiss = close,
            )
        }
    }

    /**
     * Sets / cancels the reminder for [p], with Undo (the notice, never a Toast). Setting one asks for
     * the notification permission first. [onChanged] hears every change (the set, and an Undo), for
     * a page that shows the reminder's state.
     */
    internal fun toggleReminder(
        activity: FragmentActivity,
        ch: ChannelEntity,
        p: ProgrammeEntity,
        wasSet: Boolean,
        onChanged: () -> Unit = {},
    ) {
        val app = activity.applicationContext
        if (wasSet) Reminders.cancel(app, ch, p)
        else {
            activity.ensureNotificationPermission()
            Reminders.set(app, ch, p)
        }
        onChanged()
        Hud.show(activity, activity.getString(if (wasSet) R.string.reminder_cancelled else R.string.reminder_set), activity.getString(R.string.undo)) {
            if (wasSet) Reminders.set(app, ch, p) else Reminders.cancel(app, ch, p)
            onChanged()
        }
    }

    fun timeRange(activity: android.content.Context, p: ProgrammeEntity): String {
        // Short, so it stays on one line on the 384dp cover screen: "Sat 31 Oct, 12:30–13:00"
        // (12- or 24-hour as the phone says).
        val day = DateUtils.formatDateTime(
            activity, p.startMs,
            DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or
                DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR,
        ).replace(",", "")
        val tf = DateFormat.getTimeFormat(activity)
        return "$day, ${tf.format(p.startMs)}\u2013${tf.format(p.endMs)}"
    }
}

/** The reminder glyphs (Material Symbols, Rounded), until the kit's LumoraIcons has a reminder. */
internal object GuideIcons {
    /** Remind me (none set yet). */
    val remind: ImageVector get() = Icons.Rounded.NotificationAdd

    /** A reminder is set (tap: cancel it). */
    val reminderSet: ImageVector get() = Icons.Rounded.NotificationsActive
}

/**
 * A programme as an M3 modal bottom sheet: a status line (on now and how long is left; aired, and
 * whether it can be caught up; coming up), the title, the channel, the day and time, the description,
 * then today's actions:
 *
 * - on now: Watch live ([onWatchLive]);
 * - aired, with the provider's archive: Catch up ([onCatchUp]);
 * - aired, without: nothing to do (the sheet only tells);
 * - coming up: Remind me / Cancel reminder first ([onReminder] with whether one was set: the
 *   caller sets or cancels it, with Undo), then Watch live ([onWatchLive]: the channel now).
 *
 * The channel is its logo tile (LumoraLogoPlate, lit at rest with Lumora's glow) beside its name and
 * the time; the show on now has its progress as an M3E wavy indicator (still: no frame while it sits).
 * The main action carries the Lumora halo. Every action slides the sheet away, then calls
 * [onDismiss] and the action. What it offers is decided when it opens ([reminderSet] too).
 */
@Composable
internal fun ProgrammeSheet(
    channel: String,
    p: ProgrammeEntity,
    logo: String? = null,
    canCatchUp: Boolean,
    reminderSet: Boolean,
    onWatchLive: () -> Unit,
    onCatchUp: () -> Unit,
    onReminder: (wasSet: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // When it opened: what it offers doesn't change under the finger.
    val now = remember(p.startMs, p.endMs) { System.currentTimeMillis() }
    val onNow = now in p.startMs until p.endMs
    val aired = p.endMs <= now
    val after: (() -> Unit) -> Unit = { run ->
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            onDismiss()
            run()
        }
    }
    val status = when {
        onNow -> {
            val left = ((p.endMs - now + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
            pluralStringResource(R.plurals.m3e_guide_on_now_left, left, left)
        }
        aired && canCatchUp -> stringResource(R.string.m3e_guide_catch_up_ready)
        aired -> stringResource(R.string.m3e_guide_aired)
        reminderSet -> stringResource(R.string.m3e_guide_reminder_on)
        else -> stringResource(R.string.m3e_guide_coming_up)
    }
    // The kit's sheet (LumoraSheetDefaults): its raised container (on the guide's page, the field's
    // own tone: LocalLumoraFieldTints), its scrim (the page dimmed 50-80%, not M3's light 32%) and,
    // under the last line, LumoraSheetBottom's floor, so the main action never sits on the gesture
    // handle (round 3 critics: Watch live ended ~20dp from the edge on a bare ModalBottomSheet).
    val tints = LocalLumoraFieldTints.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LumoraSheetDefaults.containerColor(),
        contentColor = cs.onSurface,
        scrimColor = LumoraSheetDefaults.scrimColor(),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp)) {
            Text(
                status,
                style = MaterialTheme.typography.labelLarge,
                color = if (onNow) cs.primary else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                p.title,
                style = MaterialTheme.typography.headlineSmall,
                color = cs.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LumoraLogoPlate(
                    url = logo,
                    name = channel,
                    size = DpSize(LOGO_SIZE, LOGO_SIZE),
                    // A logo is never lit at rest (round 5: glow is state only).
                    glow = false,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(channel, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        remember(p.startMs, p.endMs) { ProgrammeDialog.timeRange(context, p) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onNow) {
                val done = ((now - p.startMs).toFloat() / (p.endMs - p.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
                Spacer(Modifier.height(16.dp))
                LinearWavyProgressIndicator(
                    progress = { done },
                    modifier = Modifier.fillMaxWidth(),
                    color = cs.primary,
                    // On the field-tinted sheet its rows' tone (the scheme's highest container is grey-brown).
                    trackColor = tints?.raised ?: cs.surfaceContainerHighest,
                    // ONE live-progress look (round 5): flat, 4dp, round, the primary on the highest
                    // container, no gap and no stop dot: the same as the channel list, the guide's
                    // cells and the player's drawer. Still: nothing drawn per frame.
                    amplitude = { 0f },
                    gapSize = 0.dp,
                    stopSize = 0.dp,
                    waveSpeed = 0.dp,
                )
            }
            val description = p.description?.takeIf { it.isNotBlank() }
            if (description != null) {
                Spacer(Modifier.height(16.dp))
                Text(
                    description,
                    style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.heightIn(max = DESCRIPTION_MAX).verticalScroll(rememberScrollState()),
                )
            }
            when {
                onNow -> Actions { m -> MainAction(stringResource(R.string.watch_live), LumoraIcons.live, m) { after(onWatchLive) } }
                aired && canCatchUp -> Actions { m -> MainAction(stringResource(R.string.catch_up), LumoraIcons.catchUp, m) { after(onCatchUp) } }
                aired -> Unit
                // Coming up: the reminder is what this sheet is for, so it leads (filled, with the
                // halo); the channel now is the quieter tonal choice ("Watch live": it tunes in to
                // what is on now, not this programme). A reminder already set: Cancel reminder
                // leads, tonal (no halo on a cancel).
                else -> Actions { m ->
                    val reminderLabel = stringResource(if (reminderSet) R.string.cancel_reminder else R.string.remind_me)
                    val reminderIcon = if (reminderSet) GuideIcons.reminderSet else GuideIcons.remind
                    if (reminderSet) {
                        TonalAction(reminderLabel, reminderIcon, m, tints) { after { onReminder(true) } }
                    } else {
                        MainAction(reminderLabel, reminderIcon, m) { after { onReminder(false) } }
                    }
                    TonalAction(stringResource(R.string.watch_live), LumoraIcons.live, m, tints) { after(onWatchLive) }
                }
            }
            LumoraSheetBottom()
        }
    }
}

/**
 * A secondary action of the sheet: a filled tonal M3E button at the main action's size, no halo. On
 * the title's light ([tints]) the field's tonal action with the page's ink (the guide's category
 * button), never the scheme's brown secondaryContainer.
 */
@Composable
private fun TonalAction(label: String, icon: ImageVector, modifier: Modifier, tints: LumoraFieldTints?, onClick: () -> Unit) {
    val h = ButtonDefaults.MediumContainerHeight
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        colors = if (tints != null) {
            ButtonDefaults.filledTonalButtonColors(containerColor = tints.action, contentColor = MaterialTheme.colorScheme.onSurface)
        } else {
            ButtonDefaults.filledTonalButtonColors()
        },
        contentPadding = ButtonDefaults.contentPaddingFor(h, hasStartIcon = true),
        modifier = modifier.height(h),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(h)))
        Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(h)))
        Text(label, style = ButtonDefaults.textStyleFor(h), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The sheet's actions, 24dp under the text: side by side when there is room for two labels
 * ("Watch" and "Cancel reminder" at the medium button size), else one under the other.
 */
@Composable
private fun Actions(content: @Composable (Modifier) -> Unit) {
    Spacer(Modifier.height(24.dp))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= SIDE_BY_SIDE) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { content(Modifier.weight(1f)) }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { content(Modifier.fillMaxWidth()) }
        }
    }
}

/** The sheet's main action: a filled M3E button with Lumora's halo (lit at rest, brighter pressed). */
@Composable
private fun MainAction(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val h = ButtonDefaults.MediumContainerHeight
    val shapes = ButtonDefaults.shapes()
    val press = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        shapes = shapes,
        interactionSource = press,
        contentPadding = ButtonDefaults.contentPaddingFor(h, hasStartIcon = true),
        modifier = modifier
            .height(h)
            .lumoraGlow(shapes.shape, press, rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(h)))
        Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(h)))
        Text(label, style = ButtonDefaults.textStyleFor(h), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Two actions sit side by side from this width (the sheet's content, inside its padding). */
private val SIDE_BY_SIDE = 400.dp

/** A long description scrolls inside the sheet past this height. */
private val DESCRIPTION_MAX = 240.dp

/** The channel's logo tile beside its name. */
private val LOGO_SIZE = 56.dp
