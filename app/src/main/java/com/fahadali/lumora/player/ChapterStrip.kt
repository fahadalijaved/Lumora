package com.fahadali.lumora.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import kotlinx.coroutines.delay

/** The film's chapters as [ChapterStrip] shows them: names, times, and which one plays. */
@Stable
class ChapterStripState(val at: () -> Int, val onPick: (Int) -> Unit) {
    class Card(val name: String, val time: String)

    var cards by mutableStateOf<List<Card>>(emptyList())
    var playing by mutableIntStateOf(-1)
}

/** How tall the strip's dock is: low, so the film stays in view (a list of rows took half of it for three chapters). */
internal const val CHAPTER_STRIP_DP = 144f

/** The chapters side by side along the film's foot; the one playing is lit, and the strip follows it. */
@Composable
internal fun ChapterStrip(s: ChapterStripState) {
    val cs = MaterialTheme.colorScheme
    val (fill, ink) = panelSelected()
    val list = rememberLazyListState((s.playing - 1).coerceAtLeast(0))
    // The controls and their tick are away while the strip is up: it looks for itself.
    LaunchedEffect(s) {
        while (true) {
            s.playing = s.at()
            delay(500)
        }
    }
    LaunchedEffect(s.playing) { if (s.playing >= 0) list.animateScrollToItem((s.playing - 1).coerceAtLeast(0)) }
    Column {
        Text(stringResource(R.string.chapters), style = MaterialTheme.typography.titleSmall, maxLines = 1, modifier = Modifier.padding(start = 24.dp, top = 14.dp))
        LazyRow(
            Modifier.fillMaxWidth(),
            list,
            // Room for the lit card's glow, above and below.
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(s.cards) { i, c ->
                val on = i == s.playing
                val shape = MaterialTheme.shapes.large
                Column(
                    Modifier
                        .width(176.dp)
                        .height(80.dp)
                        .lumoraGlow(shape, selected = on)
                        .clip(shape)
                        .background(if (on) fill else cs.surfaceContainerHighest)
                        .selectable(on, role = Role.RadioButton) { s.onPick(i) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(c.name, style = MaterialTheme.typography.titleSmall, color = if (on) ink else cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.weight(1f))
                    Text(c.time, style = MaterialTheme.typography.labelMedium, color = if (on) ink else cs.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}
