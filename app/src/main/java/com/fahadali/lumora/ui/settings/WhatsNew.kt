@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import android.app.Activity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.data.update.Changes
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.m3e.settings.settingsRowColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

internal fun titleOf(kind: Changes.Kind): Int = when (kind) {
    Changes.Kind.NEW -> R.string.changes_new
    Changes.Kind.BETTER -> R.string.changes_better
    Changes.Kind.FIXED -> R.string.changes_fixed
}

/** "27 December 2026", as this language writes it. */
internal fun dayOf(date: String?, locale: Locale): String? = date?.let { d ->
    runCatching { LocalDate.parse(d).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)) }.getOrDefault(d)
}

/** The groups of one version: what is new, better and fixed, each line with its first words set apart. */
@Composable
internal fun ChangesText(parts: List<Changes.Part>, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        for (part in parts) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(titleOf(part.kind)), Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleSmall, color = cs.primary,
            )
            for (line in part.lines) Text(
                buildAnnotatedString {
                    if (line.lead.isNotEmpty()) withStyle(SpanStyle(color = cs.onSurface, fontWeight = FontWeight.SemiBold)) { append(line.lead) }
                    if (line.lead.isNotEmpty() && line.text.isNotEmpty()) append(' ')
                    append(line.text)
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
        }
    }
}

/** Long text in a dialog, fading out where it goes on below. */
internal fun Modifier.dialogScroll(state: ScrollState, ground: Color): Modifier = this
    .drawWithContent {
        drawContent()
        if (state.canScrollForward) {
            val h = FADE_DP.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground), size.height - h, size.height), Offset(0f, size.height - h), Size(size.width, h))
        }
    }
    .verticalScroll(state)

/** A remote's Up and Down move the text of a dialog; its buttons stand side by side and don't need them. */
internal fun Modifier.remoteScroll(state: ScrollState, scope: CoroutineScope): Modifier = onPreviewKeyEvent { e ->
    val down = when (e.key) {
        Key.DirectionDown -> true
        Key.DirectionUp -> false
        else -> return@onPreviewKeyEvent false
    }
    if (if (down) !state.canScrollForward else !state.canScrollBackward) return@onPreviewKeyEvent false
    if (e.type == KeyEventType.KeyDown) scope.launch { state.animateScrollTo(state.value + (if (down) 1 else -1) * state.viewportSize * 2 / 3) }
    true
}

private const val FADE_DP = 28

/** A version's notes in a window of their own (an earlier one, from the What's new page). */
@Composable
internal fun ChangesPrompt(title: String, versions: List<Changes.Version>, onDismiss: () -> Unit, onAll: (() -> Unit)? = null) {
    val scroll = rememberScrollState()
    FormDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.remoteScroll(scroll, rememberCoroutineScope()),
        title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 540.dp).dialogScroll(scroll, MaterialTheme.colorScheme.surfaceContainerHigh), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                versions.forEachIndexed { i, v ->
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Several at once (an update that skipped some): each under its number.
                        if (versions.size > 1 && (i > 0 || v.name != null)) Text(
                            stringResource(R.string.update_dialog_title, v.name ?: BuildConfig.VERSION_NAME.substringBefore('-')),
                            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
                        )
                        ChangesText(v.parts)
                    }
                }
            }
        },
        dismissButton = onAll?.let { all ->
            { TextButton(onClick = all, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.changes_all)) } }
        },
        confirmButton = { LumoraDialogMainAction(label = stringResource(R.string.close), onClick = onDismiss) },
    )
}

/** Once after an update, on Home ([UpdateOffer.follow]): what this version brought. */
internal class WhatsNewDialog : M3eDialogFragment() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val versions = remember { Changes.sinceLastTime(context) }
        fun over() {
            Changes.markSeen(context)
            dismiss()
        }
        // Read already (a page made again after it was closed): nothing to show.
        if (versions.isEmpty()) {
            LaunchedEffect(Unit) { dismiss() }
            return
        }
        ChangesPrompt(
            title = stringResource(R.string.changes_updated, BuildConfig.VERSION_NAME.substringBefore('-')), versions = versions,
            onDismiss = ::over,
            onAll = openAll?.let { open -> { over(); open(requireActivity()) } },
        )
    }

    companion object {
        /** Opens all the notes there are: a page on the phone, a reader on the TV. */
        var openAll: ((Activity) -> Unit)? = null
    }
}

/** Settings › About › What's new: this version's notes, then every earlier version's. Phone. */
@Composable
internal fun WhatsNewPage() {
    val host = LocalSettingsHost.current
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val all by produceState<List<Changes.Version>?>(null) { value = withContext(Dispatchers.IO) { Changes.all(context) } }
    val words = LocalResources.current
    val mine = stringResource(R.string.changes_this)
    val earlier = stringResource(R.string.changes_earlier)
    SettingsPage(title = stringResource(R.string.changes)) {
        val list = all
        if (list == null) {
            loading()
            return@SettingsPage
        }
        val now = Changes.installed(list)
        if (now != null) {
            header(mine + " · " + BuildConfig.VERSION_NAME.substringBefore('-') + (dayOf(now.date, locale)?.let { " · $it" } ?: ""), "now")
            group("now") {
                for (part in now.parts) custom("now_" + part.kind.name) { shapes ->
                    SegmentedListItem(shapes = shapes, colors = settingsRowColors(), content = { ChangesText(listOf(part), Modifier.padding(vertical = 6.dp)) })
                }
            }
        }
        val rest = list.filter { it !== now && it.name != null }
        if (rest.isNotEmpty()) {
            header(earlier, "earlier")
            group("earlier") {
                for (v in rest) {
                    val said = v.parts.flatMap { it.lines }.filter { it.lead.isNotEmpty() }.take(3).joinToString(", ") { it.lead.trimEnd('.', ',', ':') }
                    link("v_" + v.name, words.getString(R.string.update_dialog_title, v.name), listOfNotNull(dayOf(v.date, locale), said.ifEmpty { null }).joinToString("\n")) { host.open(KEY + v.name) }
                }
            }
        }
        host.dialog?.takeIf { it.startsWith(KEY) }?.let { key ->
            val v = rest.firstOrNull { KEY + it.name == key } ?: return@let
            dialog(key) { ChangesPrompt(stringResource(R.string.update_dialog_title, v.name.orEmpty()), listOf(v), onDismiss = { host.dismiss() }) }
        }
    }
}

private const val KEY = "changes|"
