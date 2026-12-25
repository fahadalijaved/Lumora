@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.components.LumoraFilterChip

/** One line of the dock's lists; [onPick] null: it only says something. */
class DockRow(
    val id: String, val label: String, val detail: String? = null, val checked: Boolean = false, val steps: DockSteps? = null,
    /** How many lines its words may take (a file's name: one). */
    val lines: Int = 1,
    /** Last, for a trailing lambda. */
    val onPick: (() -> Unit)? = null,
)

/** A row that is moved, not picked, by a − and a +. */
class DockSteps(val less: () -> Unit, val more: () -> Unit)

/** A dock that is only lists side by side (the sound, the picture): each its name and its rows, replaced in place. */
@Stable
class DockLists {
    var lists by mutableStateOf<List<Pair<String, List<DockRow>>>>(emptyList())
}

@Composable
internal fun ListsDock(d: DockLists) = DockColumns(d.lists.map { it.first }, d.lists.map { (_, rows) ->
    val column: @Composable (Modifier) -> Unit = { DockList(rows, it) }
    column
}, last = 1f)

/**
 * Everything about subtitles in one place that stays open (2026-12-24, the owner: "too many extra steps. Nothing like tv ... I change
 * one setting and it goes back ... no live preview"): a dock along the foot of the film with three columns, the subtitles, the
 * second language, and timing and look. Nothing in it closes it, and the film's own subtitles stand right above it, so each
 * change is seen on them at once. Narrower than [WIDE] the columns take turns behind chips.
 */
@Stable
class SubtitleDockState(
    val onStyle: (SubtitleStyle) -> Unit,
    val onNudge: (Long) -> Unit,
    val onResetSync: () -> Unit,
    val onOwnLook: (Boolean) -> Unit,
) {
    var subtitles by mutableStateOf<List<DockRow>>(emptyList())
    /** Empty: nothing to offer here (an IPTV title), and no column. */
    var second by mutableStateOf<List<DockRow>>(emptyList())
    var style by mutableStateOf(SubtitleStyle())
    /** The subtitles have a look of their own, and it is on or off; null: they have none. */
    var ownLook by mutableStateOf<Boolean?>(null)
    /** How far the subtitles showing are moved; null: they can't be. */
    var sync by mutableStateOf<String?>(null)
}

private val WIDE = 600.dp

@Composable
internal fun SubtitleDock(s: SubtitleDockState) = DockColumns(
    listOfNotNull(
        stringResource(R.string.subtitles),
        stringResource(R.string.subs_second).takeIf { s.second.isNotEmpty() },
        stringResource(R.string.subs_style),
    ),
    listOfNotNull<@Composable (Modifier) -> Unit>(
        { DockList(s.subtitles, it) },
        if (s.second.isEmpty()) null else ({ DockList(s.second, it) }),
        { DockLook(s, it) },
    ),
    last = 1.35f,
)

/** The dock's columns side by side, the last one [last] times as wide; one at a time behind chips where that is too narrow. */
@Composable
private fun DockColumns(names: List<String>, columns: List<@Composable (Modifier) -> Unit>, last: Float) = BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight()) {
    if (columns.isEmpty()) return@BoxWithConstraints
    if (maxWidth >= WIDE) {
        Row(Modifier.fillMaxHeight().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            columns.forEachIndexed { i, column ->
                Column(Modifier.weight(if (i == columns.lastIndex) last else 1f).fillMaxHeight()) {
                    Text(names[i], style = MaterialTheme.typography.titleSmall, maxLines = 1, modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp))
                    column(Modifier.weight(1f))
                }
            }
        }
    } else {
        var at by rememberSaveable { mutableIntStateOf(0) }
        Column(Modifier.fillMaxHeight().padding(horizontal = 12.dp)) {
            Row(Modifier.padding(top = 10.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                names.forEachIndexed { i, n -> LumoraFilterChip(selected = i == at, onClick = { at = i }, label = n) }
            }
            columns[at.coerceIn(columns.indices)](Modifier.weight(1f))
        }
    }
}

@Composable
private fun DockList(rows: List<DockRow>, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val (fill, ink) = panelSelected()
    // It opens on what is on; near the top anyway, at the top: the row before it stood cut in half.
    val state = rememberLazyListState(rows.indexOfFirst { it.checked }.let { if (it <= 2) 0 else it - 1 })
    LazyColumn(modifier.fillMaxWidth(), state) {
        itemsIndexed(rows, key = { _, r -> r.id }) { _, r ->
            val on = if (r.checked) ink else cs.onSurface
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(if (r.checked) fill else Color.Transparent)
                    .then(if (r.onPick == null) Modifier else Modifier.selectable(r.checked, role = Role.RadioButton, onClick = r.onPick))
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(r.label, style = MaterialTheme.typography.bodyLarge, color = if (r.onPick == null && r.steps == null) cs.onSurfaceVariant else on, maxLines = r.lines, overflow = TextOverflow.Ellipsis)
                    r.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (r.checked) ink else cs.onSurfaceVariant, maxLines = r.lines, overflow = TextOverflow.Ellipsis) }
                }
                r.steps?.let {
                    Step(false, null) { it.less() }
                    Spacer(Modifier.width(8.dp))
                    Step(true, null) { it.more() }
                }
                if (r.checked) Icon(Icons.Rounded.Check, contentDescription = null, tint = ink, modifier = Modifier.padding(start = 8.dp).size(20.dp))
            }
        }
    }
}

@Composable
private fun DockLook(s: SubtitleDockState, modifier: Modifier) {
    val res = LocalContext.current.resources
    val style = s.style
    val sizes = SubtitleStyle.SIZES
    val places = SubtitleStyle.POSITIONS
    val size = nearest(sizes, style.size)
    val place = nearest(places, style.bottom)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        // Always here, greyed while there is nothing to move: a row that came with the subtitles pushed the others under the finger.
        Line(stringResource(R.string.subs_sync)) {
            Step(false, "−0.1", s.sync != null) { s.onNudge(-100) }
            Value(s.sync ?: "–")
            Step(true, "+0.1", s.sync != null) { s.onNudge(100) }
        }
        s.ownLook?.let { on -> Line(stringResource(R.string.subs_own_look)) { Switch(checked = on, onCheckedChange = s.onOwnLook) } }
        // Theirs: nothing below would change anything.
        if (s.ownLook == true) return@Column
        Line(stringResource(R.string.subs_size)) {
            Step(false, null, size > 0) { s.onStyle(style.copy(size = sizes[size - 1])) }
            Value(res.getStringArray(R.array.subs_sizes)[size])
            Step(true, null, size < sizes.lastIndex) { s.onStyle(style.copy(size = sizes[size + 1])) }
        }
        Line(stringResource(R.string.subs_color)) {
            val names = res.getStringArray(R.array.subs_colors)
            SubtitleStyle.COLORS.forEachIndexed { i, c ->
                val on = c == style.textColor
                Box(
                    Modifier.size(40.dp).clip(CircleShape).selectable(on, role = Role.RadioButton) { s.onStyle(style.copy(textColor = c)) }
                        .semantics { contentDescription = names[i] },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(28.dp).border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                            .padding(if (on) 5.dp else 1.dp).clip(CircleShape).background(Color(c)),
                    )
                }
            }
        }
        Line(stringResource(R.string.subs_position)) {
            Step(false, null, place > 0) { s.onStyle(style.copy(bottom = places[place - 1])) }
            Value(res.getStringArray(R.array.subs_positions)[place])
            Step(true, null, place < places.lastIndex) { s.onStyle(style.copy(bottom = places[place + 1])) }
        }
        val backs = res.getStringArray(R.array.subs_backgrounds)
        Line(stringResource(R.string.subs_background)) { Turn(backs.getOrElse(style.background) { backs[0] }) { s.onStyle(style.copy(background = (style.background + 1) % backs.size)) } }
        val edges = res.getStringArray(R.array.subs_edges)
        Line(stringResource(R.string.subs_edge)) { Turn(edges.getOrElse(style.edge) { edges[0] }) { s.onStyle(style.copy(edge = (style.edge + 1) % edges.size)) } }
        Line(stringResource(R.string.subs_bold)) { Switch(checked = style.bold, onCheckedChange = { s.onStyle(style.copy(bold = it)) }) }
        TextButton(
            onClick = {
                s.onStyle(SubtitleStyle())
                if (s.sync != null) s.onResetSync()
            },
            shapes = ButtonDefaults.shapes(),
        ) { Text(stringResource(R.string.subs_reset)) }
    }
}

/** A setting: its name, and what changes it at the end. */
@Composable
private fun Line(name: String, controls: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        controls()
    }
}

@Composable
private fun Value(text: String) = Text(
    text, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), maxLines = 1, overflow = TextOverflow.Ellipsis,
    textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(76.dp),
)

@Composable
private fun Step(more: Boolean, says: String?, enabled: Boolean = true, onClick: () -> Unit) = FilledTonalIconButton(
    onClick = onClick, enabled = enabled, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(40.dp),
) { Icon(if (more) Icons.Rounded.Add else Icons.Rounded.Remove, contentDescription = says ?: if (more) "+" else "−", modifier = Modifier.size(20.dp)) }

/** What it is now; a tap is the next one. */
@Composable
private fun Turn(value: String, onClick: () -> Unit) = Box(
    Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).clickable(role = Role.Button, onClick = onClick).height(36.dp).padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center,
) { Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1) }

private fun nearest(values: FloatArray, v: Float) = values.indices.minByOrNull { kotlin.math.abs(values[it] - v) } ?: 0
