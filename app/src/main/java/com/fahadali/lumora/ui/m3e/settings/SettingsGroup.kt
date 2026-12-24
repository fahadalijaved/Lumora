@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.m3e.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import kotlin.math.roundToInt

/** One row of a card group. [type] is its kind (PageBlock.TYPE_*), the row's content type in the page's list. */
class GroupRow internal constructor(
    val key: String,
    val type: Int,
    val content: @Composable (ListItemShapes) -> Unit,
)

/**
 * The rows of one segmented group (Android 16 Settings). Every row is a SegmentedListItem in a card
 * lighter than the page. Rows that change a setting call [SettingsHost.changed] after their
 * callback, so the page reads every value again. [key] is the row's preference key (or any name
 * unique on the page).
 */
class GroupScope internal constructor(private val page: PageScope) {
    internal val rows = ArrayList<GroupRow>()
    private val keys = HashSet<String>()

    /** A dialog or sheet a row of this group opens (see [PageScope.dialog]). */
    fun dialog(key: String, content: @Composable () -> Unit) = page.dialog(key, content)

    private fun add(key: String, type: Int, content: @Composable (ListItemShapes) -> Unit) {
        var rowKey = key
        var n = 1
        while (!keys.add(rowKey)) rowKey = "$key#${n++}"
        rows.add(GroupRow(rowKey, type, content))
    }

    /** A switch: the whole row toggles it. */
    fun switch(
        key: String,
        title: String,
        subtitle: String? = null,
        icon: ImageVector? = null,
        checked: Boolean,
        enabled: Boolean = true,
        /** A mark of its own in the icon's place. */
        leading: (@Composable () -> Unit)? = null,
        onChange: (Boolean) -> Unit,
    ) = add(key, PageBlock.TYPE_SWITCH) { shapes ->
        SwitchRow(title, subtitle, icon, checked, enabled, shapes, onChange, leading)
    }

    /** The prominent "Use ..." card of Android 16: primaryContainer when on (Liquid glass's main switch). */
    fun mainSwitch(
        key: String,
        title: String,
        subtitle: String? = null,
        checked: Boolean,
        enabled: Boolean = true,
        onChange: (Boolean) -> Unit,
    ) = add(key, PageBlock.TYPE_MAIN_SWITCH) { shapes ->
        MainSwitchRow(title, subtitle, checked, enabled, shapes, onChange)
    }

    /**
     * A row that opens its own page and has a switch of its own (Liquid glass): the text opens,
     * the switch (after a divider) flips it in place.
     */
    fun splitSwitch(
        key: String,
        title: String,
        subtitle: String? = null,
        checked: Boolean,
        enabled: Boolean = true,
        onClick: () -> Unit,
        onChange: (Boolean) -> Unit,
    ) = add(key, PageBlock.TYPE_SPLIT) { shapes ->
        SplitSwitchRow(title, subtitle, checked, enabled, shapes, onClick, onChange)
    }

    /**
     * A row whose second line is its current value; opens a choice (a sheet or a dialog). It ends in
     * the drop-down mark every choice row has (Settings' `choice` rows too): navigates = a chevron,
     * opens a choice = this mark, flips = a switch, only says something = nothing.
     */
    fun value(
        key: String,
        title: String,
        value: String?,
        icon: ImageVector? = null,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ) = add(key, PageBlock.TYPE_VALUE) { shapes ->
        ClickRow(title, value?.let(::AnnotatedString), icon, IconStyle.PLAIN, Tone.PRIMARY, enabled, false, { ChoiceMark() }, shapes, onClick)
    }

    /**
     * A row that does something, with a line under its title and nothing at the end. A row that
     * opens a page takes the chevron (Settings' `pageLink`), a choice [value], an on / off state [switch].
     */
    fun link(
        key: String,
        title: String,
        subtitle: String? = null,
        icon: ImageVector? = null,
        iconStyle: IconStyle = IconStyle.PLAIN,
        tone: Tone = Tone.PRIMARY,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ) = add(key, PageBlock.TYPE_LINK) { shapes ->
        ClickRow(title, subtitle?.let(::AnnotatedString), icon, iconStyle, tone, enabled, false, null, shapes, onClick)
    }

    /** [link] with a styled second line (a red "Expired"). */
    fun link(
        key: String,
        title: String,
        subtitle: AnnotatedString?,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ) = add(key, PageBlock.TYPE_LINK) { shapes ->
        ClickRow(title, subtitle, null, IconStyle.PLAIN, Tone.PRIMARY, enabled, false, null, shapes, onClick)
    }

    /** An action (Reset, Reload now). [destructive] colours it as an error; [trailing] goes at the end. */
    fun action(
        key: String,
        title: String,
        subtitle: String? = null,
        icon: ImageVector? = null,
        destructive: Boolean = false,
        enabled: Boolean = true,
        trailing: (@Composable () -> Unit)? = null,
        onClick: () -> Unit,
    ) = add(key, PageBlock.TYPE_ACTION) { shapes ->
        ClickRow(title, subtitle?.let(::AnnotatedString), icon, IconStyle.PLAIN, Tone.PRIMARY, enabled, destructive, trailing, shapes, onClick)
    }

    /** A row that only says something (About's version, Privacy): not clickable, no ripple. */
    fun info(key: String, title: String?, subtitle: String? = null) = add(key, PageBlock.TYPE_INFO) { shapes ->
        InfoRow(title, subtitle, shapes)
    }

    /** 2 to 4 short options as a connected button group under the title. Longer lists: [value] and a choice sheet. */
    fun <T> buttons(
        key: String,
        title: String?,
        options: List<Pair<String, T>>,
        selected: T?,
        icons: List<ImageVector>? = null,
        enabled: Boolean = true,
        subtitle: String? = null,
        onSelect: (T) -> Unit,
    ) = add(key, PageBlock.TYPE_BUTTONS) { shapes ->
        ButtonsRow(title, subtitle, options, icons, selected, enabled, shapes, onSelect)
    }

    /**
     * A stepped slider; the value line shows labels[index]. [live]: every step is applied while the
     * finger moves (a preview follows it), else the new index is applied when the drag ends.
     */
    fun slider(
        key: String,
        title: String,
        labels: List<String>,
        index: Int,
        enabled: Boolean = true,
        live: Boolean = false,
        onChange: (Int) -> Unit,
    ) = add(key, PageBlock.TYPE_SLIDER) { shapes ->
        SliderRow(title, labels, index, enabled, live, shapes, onChange)
    }

    /** Anything else in the group's shape (use the given shapes for the corners). */
    fun custom(key: String, type: Int = PageBlock.TYPE_CUSTOM, content: @Composable (ListItemShapes) -> Unit) =
        add(key, type, content)
}

/** The quiet drop-down mark at the end of a row that opens a choice: not a button. */
@Composable
private fun ChoiceMark() {
    // A rounded expand mark at 24dp, the weight of the chevrons on rows that open a page (not the
    // old Spinner's small filled triangle).
    Icon(LumoraIcons.choice, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * The quiet chevron at the end of a row that goes somewhere (a page, a sign-in flow): the same mark
 * as Settings' `pageLink`, for pages built on the kit outside Settings (Addons). Not a button.
 */
@Composable
fun NavigateMark() {
    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * The quiet "more" mark at the end of a row whose tap opens its menu (an installed addon, the
 * signed-in account): says the row has actions. Not a button: the row is the target.
 */
@Composable
fun MenuMark() {
    Icon(LumoraIcons.more, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun rowLeading(icon: ImageVector?, style: IconStyle, tone: Tone, tint: Color = Color.Unspecified): (@Composable () -> Unit)? =
    icon?.let { { RowIcon(it, style, tone, tint) } }

@Composable
private fun SwitchRow(
    title: String, subtitle: String?, icon: ImageVector?, checked: Boolean, enabled: Boolean,
    shapes: ListItemShapes, onChange: (Boolean) -> Unit, leading: (@Composable () -> Unit)? = null,
) {
    val host = LocalSettingsHost.current
    SegmentedListItem(
        onClick = {
            onChange(!checked)
            host.changed()
        },
        shapes = shapes,
        modifier = Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
        enabled = enabled,
        leadingContent = leading ?: rowLeading(icon, IconStyle.PLAIN, Tone.PRIMARY),
        trailingContent = { SettingsSwitch(checked, enabled) },
        supportingContent = subtitle?.let { { Text(it) } },
        colors = settingsRowColors(),
        content = { Text(title) },
    )
}

@Composable
private fun MainSwitchRow(
    title: String, subtitle: String?, checked: Boolean, enabled: Boolean, shapes: ListItemShapes, onChange: (Boolean) -> Unit,
) {
    val host = LocalSettingsHost.current
    val cs = MaterialTheme.colorScheme
    val target = if (checked) cs.primaryContainer else cs.surfaceContainerHighest
    val container by animateColorAsState(target, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "mainSwitch")
    val onColor = if (checked) cs.onPrimaryContainer else cs.onSurface
    SegmentedListItem(
        onClick = {
            onChange(!checked)
            host.changed()
        },
        shapes = shapes,
        modifier = Modifier.heightIn(min = 72.dp).semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
        enabled = enabled,
        trailingContent = { SettingsSwitch(checked, enabled, under = target) },
        supportingContent = subtitle?.let { { Text(it) } },
        colors = ListItemDefaults.segmentedColors(
            containerColor = container,
            contentColor = onColor,
            leadingContentColor = onColor,
            supportingContentColor = onColor,
            disabledContainerColor = container,
        ),
        content = { Text(title, style = MaterialTheme.typography.titleLarge) },
    )
}

@Composable
private fun SplitSwitchRow(
    title: String, subtitle: String?, checked: Boolean, enabled: Boolean, shapes: ListItemShapes,
    onClick: () -> Unit, onChange: (Boolean) -> Unit,
) {
    val host = LocalSettingsHost.current
    SegmentedListItem(
        onClick = {
            onClick()
            host.changed()
        },
        shapes = shapes,
        enabled = enabled,
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VerticalDivider(Modifier.height(32.dp).padding(end = 16.dp))
                SettingsSwitch(checked, enabled) {
                    onChange(it)
                    host.changed()
                }
            }
        },
        supportingContent = subtitle?.let { { Text(it) } },
        colors = settingsRowColors(),
        content = { Text(title) },
    )
}

@Composable
private fun ClickRow(
    title: String, subtitle: AnnotatedString?, icon: ImageVector?, iconStyle: IconStyle, tone: Tone, enabled: Boolean,
    destructive: Boolean, trailing: (@Composable () -> Unit)?, shapes: ListItemShapes, onClick: () -> Unit,
) {
    val host = LocalSettingsHost.current
    val cs = MaterialTheme.colorScheme
    SegmentedListItem(
        onClick = {
            onClick()
            host.changed()
        },
        shapes = shapes,
        enabled = enabled,
        leadingContent = rowLeading(icon, iconStyle, tone, if (destructive) cs.error else Color.Unspecified),
        trailingContent = trailing,
        supportingContent = subtitle?.let { { Text(it) } },
        colors = settingsRowColors(),
        content = { if (destructive) Text(title, color = cs.error) else Text(title) },
    )
}

@Composable
private fun InfoRow(title: String?, subtitle: String?, shapes: ListItemShapes) {
    SegmentedListItem(
        shapes = shapes,
        supportingContent = if (title != null) subtitle?.let { { Text(it) } } else null,
        colors = settingsRowColors(),
        content = {
            when {
                title != null -> Text(title)
                // A note only (Liquid glass's): the body line in the row's place.
                subtitle != null -> Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

@Composable
private fun <T> ButtonsRow(
    title: String?, subtitle: String?, options: List<Pair<String, T>>, icons: List<ImageVector>?, selected: T?, enabled: Boolean,
    shapes: ListItemShapes, onSelect: (T) -> Unit,
) {
    val host = LocalSettingsHost.current
    val buttons = @Composable {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = if (title != null) 8.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            val last = options.size - 1
            options.forEachIndexed { index, option ->
                val isSelected = option.second == selected
                ToggleButton(
                    checked = isSelected,
                    onCheckedChange = {
                        if (!isSelected) {
                            onSelect(option.second)
                            host.changed()
                        }
                    },
                    modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                    enabled = enabled,
                    shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        last -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                ) {
                    icons?.getOrNull(index)?.let {
                        Icon(it, contentDescription = null, modifier = Modifier.padding(end = ButtonDefaults.IconSpacing))
                    }
                    Text(option.first, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    SegmentedListItem(
        shapes = shapes,
        enabled = enabled,
        supportingContent = if (title != null) {
            {
                Column {
                    if (subtitle != null) Text(subtitle)
                    buttons()
                }
            }
        } else null,
        colors = settingsRowColors(),
        content = { if (title != null) Text(title) else buttons() },
    )
}

@Composable
private fun SliderRow(
    title: String, labels: List<String>, index: Int, enabled: Boolean, live: Boolean, shapes: ListItemShapes, onChange: (Int) -> Unit,
) {
    val host = LocalSettingsHost.current
    val last = (labels.size - 1).coerceAtLeast(1)
    var position by remember { mutableFloatStateOf(index.toFloat()) }
    var applied by remember { androidx.compose.runtime.mutableIntStateOf(index) }
    var dragging by remember { androidx.compose.runtime.mutableStateOf(false) }
    // A new saved value (a reset, a live step) moves the thumb, but never under the finger.
    androidx.compose.runtime.LaunchedEffect(index) {
        applied = index
        if (!dragging) position = index.toFloat()
    }
    val shown = position.roundToInt().coerceIn(0, labels.size - 1)
    SegmentedListItem(
        shapes = shapes,
        enabled = enabled,
        supportingContent = {
            Column {
                labels.getOrElse(shown) { "" }.takeIf { it.isNotBlank() }?.let { Text(it) }
                Slider(
                    value = position,
                    onValueChange = {
                        dragging = true
                        position = it
                        val step = it.roundToInt().coerceIn(0, labels.size - 1)
                        if (live && step != applied) {
                            applied = step
                            onChange(step)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().semantics { labels.getOrElse(shown) { "" }.takeIf { it.isNotBlank() }?.let { stateDescription = it } },
                    enabled = enabled,
                    valueRange = 0f..last.toFloat(),
                    steps = (labels.size - 2).coerceAtLeast(0),
                    onValueChangeFinished = {
                        dragging = false
                        val newIndex = position.roundToInt().coerceIn(0, labels.size - 1)
                        position = newIndex.toFloat()
                        if (newIndex != applied) {
                            applied = newIndex
                            onChange(newIndex)
                        }
                        host.changed()
                    },
                )
            }
        },
        colors = settingsRowColors(),
        content = { Text(title) },
    )
}

/** A radio row (the choice sheet's options). */
@Composable
fun SettingsRadioRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    shapes: ListItemShapes,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        selected = selected,
        onClick = onClick,
        shapes = shapes,
        modifier = Modifier.semantics { role = Role.RadioButton },
        enabled = enabled,
        leadingContent = { RadioButton(selected = selected, onClick = null, enabled = enabled) },
        supportingContent = subtitle?.let { { Text(it) } },
        colors = settingsRowColors(),
        content = { Text(title) },
    )
}

/** A checkbox row: the row is the toggle target, so the checkbox itself takes no clicks. */
@Composable
fun SettingsCheckboxRow(
    title: String,
    checked: Boolean,
    shapes: ListItemShapes,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = Modifier.semantics {
            role = Role.Checkbox
            toggleableState = ToggleableState(checked)
        },
        enabled = enabled,
        leadingContent = { Checkbox(checked = checked, onCheckedChange = null, enabled = enabled) },
        colors = settingsRowColors(),
        content = { Text(title) },
    )
}
