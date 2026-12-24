@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.details

import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.m3e.components.LumoraSnackbarHost
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.PersonTitles
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.common.ItemActions
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.posterGridColumns
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenu
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenuItem
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.rememberArt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.min

enum class PersonRole { CAST, DIRECTOR, WRITER }

/**
 * A person's titles in this profile's addons (P18; docs 5.7), in a Material 3 bottom sheet over the
 * page (the title page's cast, crew and writers; Search's people):
 *
 *  - From the first frame: a 96dp round portrait when the page had a photo, else the initials on a
 *    tonal circle; the name; "Director" / "Actor" / "Writer", then "Director · 9 titles".
 *  - While the addons are asked: the loading indicator. Then one section per role ("Directed",
 *    "Written", "Starring"; only those with titles, the tapped role first; a title in one section
 *    only) as poster grids in the kit's columns, and the footnote "From your addons" (never
 *    "Filmography": the addons' search lists only the top-billed cast).
 *  - Nothing found: one quiet line. No answer at all: "Couldn't search your addons" and Try again.
 *
 * The data is StremioRepository.titlesWith (kept in memory: the title page's More from row and
 * this sheet share one search, and the sheet opens complete). A poster opens its page and closes
 * the sheet; a long-press is the poster's menu. One sheet at a time.
 */
object PersonSheet {

    private var showing = false

    /**
     * [playlistId]: the Stremio profile whose addons are asked; [name]: as the page shows it
     * (entities are decoded here); [photo]: the photo the page had for them, if any;
     * [excludeKey]: the title the person was tapped on ("stremio:movie:tt…"), left out.
     */
    fun show(activity: AppCompatActivity, playlistId: Long, name: String, role: PersonRole, photo: String?, excludeKey: String?) {
        val clean = PersonRows.clean(name)
        if (clean.isEmpty() || showing || activity.isFinishing || activity.isDestroyed) return
        showing = true
        ComposeSheet.show(activity, onClosed = { showing = false }) { close ->
            PersonContent(activity, playlistId, clean, role, photo?.trim()?.takeIf { it.isNotEmpty() }, excludeKey, close)
        }
    }
}

private sealed interface PersonState {
    data object Loading : PersonState
    data class Shown(val rows: List<PersonRows.Row>) : PersonState
    data object Empty : PersonState
    data object Failed : PersonState
}

@Composable
private fun PersonContent(
    activity: AppCompatActivity,
    playlistId: Long,
    name: String,
    role: PersonRole,
    photo: String?,
    excludeKey: String?,
    close: ((() -> Unit)?) -> Unit,
) {
    val app = activity.app
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var state by remember { mutableStateOf<PersonState>(PersonState.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    /** The list is Wikidata's, not the addons'. */
    var wiki by remember { mutableStateOf(false) }
    var myList by remember { mutableStateOf<Set<String>>(emptySet()) }
    val ticks by app.watchedStores.version.collectAsState()
    var menuFor by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(attempt) {
        state = PersonState.Loading
        val found: PersonTitles? = try {
            app.stremioFor(playlistId).titlesWith(name, excludeKey, look = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "titles with $name failed", e)
            null
        }
        val next = found?.let { PersonRows.rows(it, role) }.orEmpty()
        wiki = found?.wiki == true
        state = when {
            next.isNotEmpty() -> PersonState.Shown(next)
            // Nothing, and not every catalog answered: that is no answer, so Try again.
            found == null || found.failed > 0 -> PersonState.Failed
            else -> PersonState.Empty
        }
    }
    LaunchedEffect(Unit) {
        PersonRows.myListUrls(app.repository, playlistId)
            .catch { e -> Log.w(TAG, "My List follow failed", e) }
            .collect { myList = it }
    }

    val roleLabel = stringResource(
        when (role) {
            PersonRole.DIRECTOR -> R.string.r2t_person_director
            PersonRole.WRITER -> R.string.r2t_person_writer
            PersonRole.CAST -> R.string.cine_grids_actor
        },
    )
    val shown = state as? PersonState.Shown
    val count = shown?.let { PersonRows.count(it.rows) } ?: 0
    val roleLine = if (count > 0) stringResource(R.string.r2t_person_role_count, roleLabel, pluralStringResource(R.plurals.r2t_person_titles, count, count)) else roleLabel
    val screenDp = LocalConfiguration.current.screenWidthDp
    val inset = CineSizes.insetDp(screenDp).dp
    val columns = posterGridColumns(PersonRows.sheetWidthDp(screenDp) - 2 * inset.value, screenDp)

    Box(Modifier.fillMaxWidth()) {
        LazyColumn(
            Modifier.fillMaxWidth().navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            item("head") {
                Row(Modifier.padding(horizontal = inset).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val bounce = remember { Animatable(1f) }
                    Box(
                        Modifier
                            .size(PHOTO_DP.dp)
                            .graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }
                            .clip(CircleShape)
                            .background(cs.secondaryContainer)
                            .combinedClickableCompat(onClick = {
                                scope.launch {
                                    bounce.snapTo(0.88f)
                                    bounce.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f))
                                }
                            }, onLongClick = null),
                        contentAlignment = Alignment.Center,
                    ) {
                        val px = with(LocalDensity.current) { PHOTO_DP.dp.roundToPx() }
                        val art = rememberArt(photo, px, px)
                        if (art != null) Image(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Text(PersonRows.initials(name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = cs.onSecondaryContainer)
                    }
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = cs.onSurface, modifier = Modifier.semantics { heading() })
                        Text(roleLine, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    }
                }
            }
            when (val s = state) {
                PersonState.Loading -> item("loading") {
                    Box(Modifier.fillMaxWidth().heightIn(min = 220.dp), contentAlignment = Alignment.Center) { LumoraLoading() }
                }
                PersonState.Empty, PersonState.Failed -> item("note") {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 180.dp).padding(horizontal = inset),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            if (s == PersonState.Empty) stringResource(R.string.r2t_person_empty, name) else stringResource(R.string.r2t_person_failed),
                            style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                        )
                        if (s == PersonState.Failed) {
                            FilledTonalButton(onClick = { attempt++ }, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(top = 12.dp)) {
                                Text(stringResource(R.string.r2t_try_again))
                            }
                        }
                    }
                }
                is PersonState.Shown -> {
                    s.rows.forEach { r ->
                        item("t:${r.role}") {
                            Text(
                                stringResource(
                                    when (r.role) {
                                        PersonRole.DIRECTOR -> R.string.r2t_person_directed
                                        PersonRole.WRITER -> R.string.r2t_person_written
                                        PersonRole.CAST -> R.string.r2t_person_starring
                                    },
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = inset, end = inset, top = 16.dp, bottom = 10.dp).semantics { heading() },
                            )
                        }
                        val tiles = r.items.mapIndexed { i, m ->
                            val row = m.toTransientRow(playlistId, i)
                            PosterTile(row, RelatedSection.line(m), m, row.url in myList)
                        }
                        items(tiles.chunked(columns), key = { "${r.role}:${it.first().row.url}" }) { chunk ->
                            Row(Modifier.padding(start = inset, end = inset, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                chunk.forEach { t ->
                                    Box(Modifier.weight(1f)) {
                                        @Suppress("UNUSED_VARIABLE") val v = ticks
                                        TitlePoster(
                                            t, app.watchedFor(t.row.playlistId).isWatched(t.row.url),
                                            onClick = { Navigator.open(activity, t.row); close(null) },
                                            onLongClick = { menuFor = t.row.url },
                                        ) {
                                            PosterMenu(activity, t, menuFor == t.row.url, { menuFor = null }) { text, undo ->
                                                scope.launch {
                                                    snackbar.currentSnackbarData?.dismiss()
                                                    val r2 = snackbar.showSnackbar(text, if (undo != null) activity.getString(R.string.undo) else null)
                                                    if (r2 == SnackbarResult.ActionPerformed) undo?.invoke()
                                                }
                                            }
                                        }
                                    }
                                }
                                repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    item("foot") {
                        Text(
                            stringResource(if (wiki) R.string.person_from_wikidata else R.string.r2t_person_from_addons),
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = inset, vertical = 8.dp),
                        )
                    }
                }
            }
        }
        LumoraSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp))
    }
}

/**
 * A poster's long-press in a sheet: play (a film), watched, its page, My List (with Undo). The kit's
 * menu ([LumoraDropMenu] + [LumoraDropMenuItem], with the symbols every long-press menu of the app
 * has: [ItemActions.iconLookup]), so a poster held here reads as the same poster held on Home,
 * Library or Discover (round 2 critics). A pick during the menu's fade-out runs nothing.
 */
@Composable
internal fun PosterMenu(
    activity: AppCompatActivity,
    t: PosterTile,
    expanded: Boolean,
    onDismiss: () -> Unit,
    notice: (String, (() -> Unit)?) -> Unit,
) {
    val app = activity.app
    val ch = t.row
    LumoraDropMenu(expanded = expanded, onDismiss = onDismiss) {
        val ticks = app.watchedFor(ch.playlistId)
        val seen = ticks.isWatched(ch.url)
        val rows = buildList<Pair<String, () -> Unit>> {
            if (ch.kind == Kind.MOVIE) {
                add(stringResource(R.string.play) to { Navigator.playTitle(activity, ch) })
                add(
                    stringResource(if (seen) R.string.mark_unwatched else R.string.mark_watched) to {
                        ticks.set(ch.url, !seen)
                        notice(activity.getString(if (seen) R.string.mark_unwatched_done else R.string.mark_watched_done), null)
                    },
                )
            }
            add(stringResource(R.string.action_details) to { Navigator.open(activity, ch) })
            add(
                stringResource(if (t.favorite) R.string.r1_lib_remove_my_list else R.string.r1_lib_add_my_list) to {
                    val was = t.favorite
                    val change = app.appScope.launch { runCatching { app.repository.setFavorite(ch.playlistId, ch.url, !was, ch) } }
                    notice(activity.getString(if (was) R.string.r1_lib_removed_my_list else R.string.r1_lib_added_my_list)) {
                        app.appScope.launch {
                            change.join()
                            runCatching { app.repository.setFavorite(ch.playlistId, ch.url, was, ch) }
                        }
                    }
                },
            )
        }
        val iconOf = remember(activity) { ItemActions.iconLookup(activity) }
        val icons = rows.map { iconOf(it.first) }
        val column = icons.any { it != null }
        rows.forEachIndexed { i, (label, run) ->
            LumoraDropMenuItem(
                label = label,
                onClick = {
                    if (expanded) {
                        onDismiss()
                        run()
                    }
                },
                index = i,
                count = rows.size,
                icon = icons[i],
                iconColumn = column,
            )
        }
    }
}

private const val TAG = "Lumora-PersonSheet"
private const val PHOTO_DP = 96

/**
 * The person sheet's rows and More from's list, without Android (unit-tested): which titles go in
 * which row, how many there are, a person's initials, and how wide a poster is.
 */
internal object PersonRows {

    data class Row(val role: PersonRole, val items: List<MetaPreview>)

    /** Posters in one row at most (Cinemeta gives about 20 per type). */
    const val MAX_PER_ROW = 30
    const val MORE_FROM_MAX = 20

    /** About 3.3 posters across: the fourth shows a third of itself, so the row reads as one that scrolls. */
    const val ACROSS = 3.3f
    const val MIN_TILE_DP = 96f
    const val MAX_TILE_DP = 136f

    /** PageSheet's width rule: the whole screen when folded; 92% of it, 640dp at most, from 600dp up. */
    private const val SHEET_WIDE_DP = 600
    private const val SHEET_SHARE = 0.92f
    private const val SHEET_MAX_DP = 640f

    /**
     * How wide a PageSheet is on a screen [screenWidthDp] wide (its own rule: the whole screen when
     * folded; 92% of it, 640dp at most, from 600dp up): the person sheet's grid and the quick look's
     * picture are sized from it before their first layout. Cover 384dp: 384; unfolded 802dp: 640.
     */
    fun sheetWidthDp(screenWidthDp: Int): Float =
        if (screenWidthDp >= SHEET_WIDE_DP) min(screenWidthDp * SHEET_SHARE, SHEET_MAX_DP) else screenWidthDp.toFloat()

    private val SPACES = Regex("\\s+")

    /** A name as shown: entities decoded, spaces collapsed. */
    fun clean(name: String): String = Stremio.decodeEntities(name).replace(SPACES, " ").trim()

    /** The rows' order: the tapped role first, then directed, written, starring. */
    fun order(tapped: PersonRole): List<PersonRole> = when (tapped) {
        PersonRole.DIRECTOR -> listOf(PersonRole.DIRECTOR, PersonRole.WRITER, PersonRole.CAST)
        PersonRole.WRITER -> listOf(PersonRole.WRITER, PersonRole.DIRECTOR, PersonRole.CAST)
        PersonRole.CAST -> listOf(PersonRole.CAST, PersonRole.DIRECTOR, PersonRole.WRITER)
    }

    /**
     * The non-empty rows, the tapped role first. A title shows once, in the first row that has it
     * (a writer-director's films aren't listed twice); placeholders never; [MAX_PER_ROW] a row.
     */
    fun rows(t: PersonTitles, tapped: PersonRole): List<Row> {
        val seen = HashSet<String>()
        val out = ArrayList<Row>(3)
        for (r in order(tapped)) {
            val source = when (r) {
                PersonRole.DIRECTOR -> t.directed
                PersonRole.WRITER -> t.written
                PersonRole.CAST -> t.starring
            }
            val items = ArrayList<MetaPreview>()
            for (m in source) {
                if (items.size >= MAX_PER_ROW) break
                if (Stremio.isPlaceholder(m)) continue
                if (seen.add(keyOf(m))) items += m
            }
            if (items.isNotEmpty()) out += Row(r, items)
        }
        return out
    }

    /** How many titles the rows hold (each once). */
    fun count(rows: List<Row>): Int = rows.sumOf { it.items.size }

    /** More from <director>: the films they directed, each once, newest first. */
    fun moreFrom(t: PersonTitles): List<MetaPreview> {
        val seen = HashSet<String>()
        return t.directed.asSequence()
            .filterNot(Stremio::isPlaceholder)
            .filter { seen.add(keyOf(it)) }
            .take(MORE_FROM_MAX)
            .toList()
    }

    /** One title from two addons is one: its IMDb id (given, or its own id), else its own id. */
    fun keyOf(m: MetaPreview): String = m.imdbId ?: m.id.takeIf { it.startsWith("tt") } ?: (m.type + ":" + m.id)

    /** "Denis Villeneuve" -> "DV", "Zendaya" -> "Z", "Bong Joon-ho" -> "BJ", "J.J. Abrams" -> "JA"; nothing: "?". */
    fun initials(name: String): String {
        val words = clean(name).split(' ').filter { w -> w.any(Char::isLetter) }
        val first = words.firstOrNull()?.firstOrNull(Char::isLetter) ?: return "?"
        val last = if (words.size > 1) words.last().firstOrNull(Char::isLetter) else null
        return (first.toString() + (last?.toString() ?: "")).uppercase(Locale.ROOT)
    }

    /**
     * A poster's width in a row: (the room - the page's 2 x 24dp) / 3.3, between 96 and 136dp
     * (about 102dp on the 384dp cover screen). [inSheet]: the room is the sheet's, which is narrower
     * than the screen once unfolded.
     */
    fun tileWidthDp(screenWidthDp: Int, inSheet: Boolean): Float {
        val room = if (inSheet) sheetWidthDp(screenWidthDp) else screenWidthDp.toFloat()
        return ((room - 2 * RowEdges.PAGE_SIDE_DP) / ACROSS).coerceIn(MIN_TILE_DP, MAX_TILE_DP)
    }

    /** My List rows looked at for the badges (a list longer than this is very rare). */
    private const val MY_LIST_SCAN = 5000
    private val KINDS = listOf(Kind.MOVIE, Kind.SERIES)

    /** The keys in this profile's My List, again on every change. */
    fun myListUrls(repo: com.fahadali.lumora.data.PlaylistRepository, playlistId: Long): Flow<Set<String>> =
        repo.observeFavoriteTitles(playlistId, KINDS, MY_LIST_SCAN)
            .map { r -> r.mapTo(HashSet<String>()) { it.url } }
            .distinctUntilChanged()
}
