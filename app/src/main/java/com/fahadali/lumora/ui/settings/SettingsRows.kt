package com.fahadali.lumora.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import com.fahadali.lumora.R
import com.fahadali.lumora.data.AppLanguage
import com.fahadali.lumora.ui.lumen.AppColour
import com.fahadali.lumora.ui.m3e.settings.ChoiceSheet
import com.fahadali.lumora.ui.m3e.components.ChoiceItem
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.settings.GroupScope
import com.fahadali.lumora.ui.m3e.settings.IconStyle
import com.fahadali.lumora.ui.m3e.settings.MultiChoiceDialog
import com.fahadali.lumora.ui.m3e.settings.PromptDialog
import com.fahadali.lumora.ui.m3e.settings.RowIcon
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.Tone
import com.fahadali.lumora.ui.m3e.settings.entry

// Rows bound to a saved value (SettingsKeys): what androidx.preference's Switch / List /
// MultiSelectList / EditText preferences did, on the M3E kit.
//
// Every row says what a tap does at its end, the same on every page (and in the Add playlist
// sheet): a chevron opens a page ([pageLink]), an expand mark opens a choice ([choice]), a
// pencil opens a field to type in ([textPref]), a switch flips. Rows that only do something
// (Refresh now) or open a notice have nothing at the end.

/** The trailing mark of a row (a chevron, an expand mark, a pencil): quiet, not a button. */
@Composable
internal fun RowAffordance(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A row that opens its own page: [link]'s look with the chevron the Add playlist sheet has. */
fun GroupScope.pageLink(
    key: String,
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconStyle: IconStyle = IconStyle.PLAIN,
    tone: Tone = Tone.PRIMARY,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: () -> Unit,
) = entry(
    key = key,
    title = title,
    selected = selected,
    subtitle = subtitle?.let(::AnnotatedString),
    leading = icon?.let { { RowIcon(it, iconStyle, tone) } },
    trailing = { RowAffordance(Icons.AutoMirrored.Rounded.KeyboardArrowRight) },
    enabled = enabled,
    maxLines = 3,
    onClick = onClick,
)

/** A row whose second line is its current value and whose tap opens a choice (a sheet or a dialog). */
fun GroupScope.choice(
    key: String,
    title: String,
    value: String?,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = action(key, title, value, enabled = enabled, trailing = { RowAffordance(LumoraIcons.choice) }, onClick = onClick)

/** A switch bound to [pref]; [onChange] replaces the plain save (a PIN-guarded switch). */
fun GroupScope.switchPref(
    env: SettingsEnv,
    pref: SettingsKeys.Bool,
    title: Int,
    summary: Int = 0,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit = { pref.set(env.prefs, it) },
) = switch(
    key = pref.key,
    title = env.s(title),
    subtitle = summary.takeIf { it != 0 }?.let { env.s(it) },
    checked = pref.get(env.prefs),
    enabled = enabled,
    onChange = onChange,
)

/**
 * A list bound to [pref]: the row shows the chosen entry ([summary] overrides it), a tap opens a
 * choice sheet. [choose] replaces the plain save (a PIN-guarded list, a value kept elsewhere).
 */
fun GroupScope.listPref(
    env: SettingsEnv,
    host: SettingsHost,
    pref: SettingsKeys.Str,
    title: Int,
    enabled: Boolean = true,
    current: String? = pref.get(env.prefs),
    summary: String? = null,
    choose: (String) -> Unit = { pref.set(env.prefs, it) },
) {
    val entries = env.array(pref.entries)
    val values = env.array(pref.values)
    val at = values.indexOf(current)
    val dialogKey = "list:${pref.key}"
    choice(pref.key, env.s(title), summary ?: entries.getOrNull(at) ?: env.s(R.string.settings_not_set), enabled = enabled) {
        host.open(dialogKey)
    }
    dialog(dialogKey) {
        ChoiceSheet(env.s(title), entries, at) { choose(values[it]) }
    }
}

/** App language ([AppLanguage]): the phone's, or one Lumora speaks, each by its own name. Android keeps the choice. */
fun GroupScope.languagePref(env: SettingsEnv, host: SettingsHost) {
    val picked = AppLanguage.current()
    val dialogKey = "list:app_language"
    choice("app_language", env.s(R.string.app_language), picked?.name ?: env.s(R.string.app_language_phone)) { host.open(dialogKey) }
    dialog(dialogKey) {
        val items = remember {
            listOf(ChoiceItem(env.s(R.string.app_language_phone))) +
                AppLanguage.ALL.map { l -> ChoiceItem(l.name, AppLanguage.translated(l).takeIf { !it.equals(l.name, ignoreCase = true) }) }
        }
        val at = AppLanguage.ALL.indexOf(picked) + 1
        // The kit's own sheet: a language has a second line, its name in the app's language.
        com.fahadali.lumora.ui.m3e.components.ChoiceSheet(
            title = env.s(R.string.app_language),
            items = items,
            checked = at,
            info = env.s(R.string.app_language_info),
            onPick = { if (it != at) AppLanguage.set(AppLanguage.ALL.getOrNull(it - 1)) },
            onDismiss = { host.dismiss() },
        )
    }
}

/**
 * App colour ([AppColour]): the titles' own, or one that stays. With Living art off the first choice is what the app wears
 * then, the neutral. The themes are built once per screen: this one is made again now, the others when they come back.
 */
fun GroupScope.colourPref(env: SettingsEnv, host: SettingsHost) {
    val now = AppColour.of(SettingsKeys.APP_COLOUR.get(env.prefs))
    val living = SettingsKeys.LIVING_ART.get(env.prefs)
    fun name(c: AppColour.Choice) = env.s(if (c == AppColour.Choice.WATCHING && !living) R.string.app_colour_neutral else c.label)
    val dialogKey = "list:${AppColour.KEY}"
    choice(AppColour.KEY, env.s(R.string.app_colour), name(now)) { host.open(dialogKey) }
    dialog(dialogKey) {
        val all = AppColour.Choice.entries
        com.fahadali.lumora.ui.m3e.components.ChoiceSheet(
            title = env.s(R.string.app_colour),
            items = remember(living) {
                all.map { c ->
                    if (c == AppColour.Choice.WATCHING) ChoiceItem(name(c), icon = if (living) Icons.Rounded.AutoAwesome else Icons.Rounded.Contrast)
                    else ChoiceItem(name(c), colour = Color(c.seed))
                }
            },
            checked = all.indexOf(now),
            onPick = { i ->
                if (all[i] != now) {
                    AppColour.set(env.activity, all[i])
                    env.activity.recreate()
                }
            },
            onDismiss = { host.dismiss() },
        )
    }
}

/** A list of (value, name) made in code (the language lists), saved under [pref]. */
fun GroupScope.codeListPref(
    env: SettingsEnv,
    host: SettingsHost,
    pref: SettingsKeys.Str,
    title: Int,
    choices: List<Pair<String, String>>,
) {
    val current = pref.get(env.prefs)
    val at = choices.indexOfFirst { it.first == current }
    val dialogKey = "list:${pref.key}"
    choice(pref.key, env.s(title), choices.getOrNull(at)?.second ?: choices.first().second) { host.open(dialogKey) }
    dialog(dialogKey) {
        ChoiceSheet(env.s(title), choices.map { it.second }, at) { pref.set(env.prefs, choices[it].first) }
    }
}

/** A multi-select bound to [pref] (a fixed line under its title, as before). */
fun GroupScope.multiPref(env: SettingsEnv, host: SettingsHost, pref: SettingsKeys.StrSet, title: Int, summary: Int) {
    val entries = env.array(pref.entries)
    val values = env.array(pref.values)
    val dialogKey = "multi:${pref.key}"
    choice(pref.key, env.s(title), env.s(summary)) { host.open(dialogKey) }
    dialog(dialogKey) {
        val on = pref.get(env.prefs)
        MultiChoiceDialog(env.s(title), entries, values.indices.filter { values[it] in on }.toSet()) { picked ->
            pref.set(env.prefs, picked.map { values[it] }.toSet())
        }
    }
}

/**
 * A line of text bound to [pref]. [summary] 0: the text itself is the line ("Not set" when empty),
 * as the old simple summary did; else that fixed line.
 */
fun GroupScope.textPref(
    env: SettingsEnv,
    host: SettingsHost,
    pref: SettingsKeys.Str,
    title: Int,
    summary: Int = 0,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val text = pref.get(env.prefs)
    val dialogKey = "text:${pref.key}"
    val line = if (summary != 0) env.s(summary) else text?.takeIf { it.isNotEmpty() } ?: env.s(R.string.settings_not_set)
    action(pref.key, env.s(title), line, trailing = { RowAffordance(Icons.Rounded.Edit) }) { host.open(dialogKey) }
    dialog(dialogKey) {
        PromptDialog(env.s(title), pref.get(env.prefs).orEmpty(), keyboardType = keyboardType) { pref.set(env.prefs, it) }
    }
}
