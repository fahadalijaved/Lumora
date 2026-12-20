@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.text.Cue
import androidx.media3.ui.SubtitleView
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.player.SubtitleStyle
import com.fahadali.lumora.ui.m3e.settings.ChoiceSheet
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.m3e.settings.settingsRowColors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Settings › Subtitles and audio › Subtitle style: a preview showing the subtitle at the size it
 * really has on the phone, then Text (size, colour, bold) and Background and position. The same
 * saved look the player uses ([SubtitleStyle], the app's default preferences); changes save at once.
 */
@Composable
fun SubtitleStylePage() {
    val host = LocalSettingsHost.current
    val context = LocalContext.current
    val prefs = context.app.settings.prefs
    host.version
    val style = SubtitleStyle.load(prefs)
    fun change(s: SubtitleStyle) {
        s.save(prefs)
        host.changed()
    }
    val sizeLabels = SubtitleStyle.SIZES.map { "${(it / SubtitleStyle().size * 100).roundToInt()}%" }
    val backgrounds = context.resources.getStringArray(R.array.subs_backgrounds).toList()
    val edges = context.resources.getStringArray(R.array.subs_edges).toList()
    SettingsPage(title = stringResource(R.string.subs_style)) {
        item("preview") { SubtitlePreview(style) }
        header(context.getString(R.string.subs_cat_text), "text")
        group("text") {
            slider("size", context.getString(R.string.subs_size), sizeLabels, nearest(SubtitleStyle.SIZES, style.size), live = true) {
                change(SubtitleStyle.load(prefs).copy(size = SubtitleStyle.SIZES[it]))
            }
            custom("color") { shapes ->
                SegmentedListItem(
                    shapes = shapes,
                    supportingContent = { ColourDots(style.textColor) { c -> change(SubtitleStyle.load(prefs).copy(textColor = c)) } },
                    colors = settingsRowColors(),
                    content = { Text(stringResource(R.string.subs_color)) },
                )
            }
            switch("bold", context.getString(R.string.subs_bold), checked = style.bold) {
                change(SubtitleStyle.load(prefs).copy(bold = it))
            }
        }
        header(context.getString(R.string.subs_cat_box), "box")
        group("box") {
            value("background", context.getString(R.string.subs_background), backgrounds.getOrNull(style.background)) { host.open("subs_bg") }
            value("edge", context.getString(R.string.subs_edge), edges.getOrNull(style.edge)) { host.open("subs_edge") }
            slider(
                "position", context.getString(R.string.subs_position), SubtitleStyle.POSITIONS.map { "" },
                nearest(SubtitleStyle.POSITIONS, style.bottom), live = true,
            ) { change(SubtitleStyle.load(prefs).copy(bottom = SubtitleStyle.POSITIONS[it])) }
        }
        dialog("subs_bg") {
            ChoiceSheet(context.getString(R.string.subs_background), backgrounds, style.background) {
                change(SubtitleStyle.load(prefs).copy(background = it))
            }
        }
        dialog("subs_edge") {
            ChoiceSheet(context.getString(R.string.subs_edge), edges, style.edge) {
                change(SubtitleStyle.load(prefs).copy(edge = it))
            }
        }
        group("more") {
            action("reset", context.getString(R.string.subs_reset), context.getString(R.string.subs_style_note)) {
                change(SubtitleStyle())
            }
        }
    }
}

private fun nearest(values: FloatArray, v: Float) = values.indices.minByOrNull { abs(values[it] - v) } ?: 0

/**
 * The sample frame, its subtitle drawn at the real on-screen size (a landscape video's height).
 * The frame is a dark "still" in the page's own colour (the title's palette, or graphite): the
 * primary container fading into near-black at the bottom, where subtitles sit, like a film frame,
 * never a stock wallpaper gradient. The subtitle keeps 24dp from the sides and 16dp from the bottom.
 */
@Composable
private fun SubtitlePreview(style: SubtitleStyle) {
    val line = stringResource(R.string.subs_preview_line)
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 16.dp)
            .height(PREVIEW_DP.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(cs.primaryContainer, cs.surfaceContainerHighest, STILL_DEEP)))
            .background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to STILL_DEEP.copy(alpha = 0.85f))),
    ) {
        AndroidView(
            factory = { SubtitleView(it).apply { setCues(listOf(Cue.Builder().setText(line).build())) } },
            modifier = Modifier.fillMaxSize().padding(start = INSET_DP.dp, end = INSET_DP.dp, top = INSET_BOTTOM_DP.dp, bottom = INSET_BOTTOM_DP.dp),
            update = { v ->
                style.applyTo(v)
                // The player sizes text against the video's height: on a phone in landscape that's
                // the screen's short side. Scaled to this frame, the preview shows the real size.
                val m = v.resources.displayMetrics
                val shortSide = minOf(m.widthPixels, m.heightPixels).toFloat()
                v.setFractionalTextSize(style.size * shortSide / ((PREVIEW_DP - 2 * INSET_BOTTOM_DP) * m.density))
            },
        )
    }
}

/** The bottom of the preview still (a film frame's shadow, not a scheme colour). */
private val STILL_DEEP = Color(0xFF07070A)
private const val INSET_DP = 24
private const val INSET_BOTTOM_DP = 16

private const val PREVIEW_DP = 200

/** "Text colour" as its circles; the chosen one is full size with a ring in the page's primary colour. */
@Composable
private fun ColourDots(selected: Int, onPick: (Int) -> Unit) {
    val names = LocalContext.current.resources.getStringArray(R.array.subs_colors)
    val cs = MaterialTheme.colorScheme
    Row(Modifier.padding(top = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        SubtitleStyle.COLORS.forEachIndexed { i, c ->
            val on = c == selected
            val scale by animateFloatAsState(if (on) 1f else 0.84f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "dot")
            val ring by animateDpAsState(if (on) 3.dp else 1.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "ring")
            Box(
                Modifier
                    .size(40.dp)
                    .scale(scale)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(ring, if (on) cs.primary else cs.outlineVariant, CircleShape)
                    .semantics {
                        role = Role.RadioButton
                        this.selected = on
                        names.getOrNull(i)?.let { contentDescription = it }
                    }
                    .clickable { onPick(c) },
            )
        }
    }
}
