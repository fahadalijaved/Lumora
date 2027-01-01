@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
    ExperimentalFoundationApi::class,
)

package com.fahadali.lumora.ui.stremio

import com.fahadali.lumora.ui.m3e.components.LumoraDropMenuItem
import com.fahadali.lumora.ui.m3e.components.LumoraDropMenu
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.fillMaxSize
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.download.EnqueueResult
import com.fahadali.lumora.data.stremio.Addon
import com.fahadali.lumora.data.stremio.SourcePrefs
import com.fahadali.lumora.data.stremio.SourceQuery
import com.fahadali.lumora.data.stremio.StreamInfo
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.StremioRepository
import com.fahadali.lumora.data.stremio.sameAs
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.details.DownloadFaceRules
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.settings.SettingsActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The source picker (M3E round 3): every stream addon is asked at once, results fill in as they
 * arrive, and each addon's chip says where it is (asking, failed: tap to ask again). Each source is
 * a row of one rounded M3E group with its badges (4K / HDR / DV, size, Instant...), the release name
 * and seeders / origin / addon, in THE best order (SourcePrefs.comparator, the same as every
 * automatic pick); what Lumora can't open folds into one line.
 *
 * A Material 3 modal bottom sheet in its own window: a small ComposeView sits in the activity's
 * content while it's up (the way [com.fahadali.lumora.ui.details.ComposeSheet] does it), so every
 * caller (a View page or a Compose one) just calls [show]. It opens half way and goes to full height
 * on a drag, or as soon as the search field is tapped.
 */
object SourcesSheet {

    /**
     * The sheet that is up, or still OPENING (the "no addons" one waits for its copy offer first).
     * A double tap used to open two sheets on top of each other.
     */
    private var current: java.lang.ref.WeakReference<Any>? = null

    /** Pinned addons (their sources come first); shared with the Addons page. */
    const val KEY_FAV_ADDONS = "fav_source_addons"
    internal const val KEY_FAV_HINT_SEEN = "fav_source_hint_seen"
    /** How many sheets showed the pin tip: after [FAV_HINT_TIMES] it has been read, pinned or not. */
    internal const val KEY_FAV_HINT_TIMES = "fav_source_hint_times"
    internal const val FAV_HINT_TIMES = 3
    /** Typing pauses this long before the list is filtered again. */
    internal const val SEARCH_DEBOUNCE_MS = 150L
    /** A pick that opens nothing over the page: the sheet closes after this anyway. */
    internal const val PICK_FALLBACK_MS = 1_500L
    /** No stream addons: how long the sheet waits to know if another profile's could be copied (R2-12). */
    private const val COPY_OFFER_WAIT_MS = 300L
    /** Answers between the first and the last are gathered this long (one calm update, not a jump each). */
    internal const val BATCH_MS = 220L

    private val LEADING_SYMBOL = Regex("^([^\\p{L}\\p{N}\\s]{1,4})\\s+")
    private val NAME_BREAK = Regex("[._](?=\\S)")

    /**
     * A source's title as its row shows it. Addons put a symbol before the file name ("📄
     * RJ.Decker.S01E01.1080p.WEB.x264.BG") and a file name has no spaces, so the only place the
     * line could wrap was after the symbol: it sat alone on the first line. The symbol stays on
     * the first word, and long dotted names may wrap after a dot or underscore.
     */
    internal fun rowTitle(title: String): String =
        LEADING_SYMBOL.replace(title, "$1 ").split(' ').joinToString(" ") { word ->
            if (word.length > 20) word.replace(NAME_BREAK, "$0​") else word
        }

    fun show(
        activity: AppCompatActivity,
        title: String,
        type: String,
        id: String,
        /** Queue [StreamItem] for download: what the store did with it (the row's notice says so, W6-POLISH). */
        onDownload: ((StreamItem) -> EnqueueResult)? = null,
        /** The title's own profile (default: the one in use). */
        repo: StremioRepository? = null,
        /** Picking a source downloads it ([onPick] is the download): one download button per row. */
        downloadMode: Boolean = false,
        onPick: (StreamItem) -> Unit,
    ) {
        if (current?.get() != null) return
        if (activity.isFinishing || activity.isDestroyed) return
        val repo = repo ?: activity.app.stremio
        val token = Any()
        current = java.lang.ref.WeakReference(token)
        val streamAddons = repo.streamSources(type)
        if (streamAddons.isEmpty()) {
            // Nothing can answer: a short sheet that says so, with the way out (add a stream addon).
            // Whether to offer the copy is known before the sheet comes up (it never grows under
            // the finger); a slow answer only leaves the button out.
            val asking = activity.lifecycleScope.launch {
                val offer = withTimeoutOrNull(COPY_OFFER_WAIT_MS) {
                    try {
                        com.fahadali.lumora.ui.main.ProfileSetupDialog.copyOffer(activity.app, repo.profileId, type)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
                host(activity, token, onGone = {}) { close, _, _ ->
                    NoAddonsContent(
                        title = title,
                        onAdd = { close { AddonsFragment.promptInstall(activity, activity.lifecycleScope, null) } },
                        onCopy = offer?.let { o -> { close { com.fahadali.lumora.ui.main.ProfileSetupDialog.showCopy(activity, o) } } },
                    )
                }
            }
            // The page went away before the sheet came up: free the slot (it would block every sheet after).
            asking.invokeOnCompletion { cause -> if (cause != null && current?.get() === token) current = null }
            return
        }
        val session = SourcesSession(activity, repo, type, id, streamAddons, onDownload, downloadMode, onPick)
        session.ask()
        host(activity, token, onGone = { session.end() }) { close, state, now ->
            session.dismiss = { animate -> if (animate) close(null) else now() }
            SourcesContent(session, title, state)
        }
    }

    /**
     * The sheet's window: a ComposeView in the activity's content for as long as it's up. [content]
     * gets `close(after)` (the sheet slides away, then [after] runs while the page is still
     * started), the sheet's state and `now()` (gone at once: the page is covered already).
     * [onGone] runs once however it ends (closed, the page destroyed under it, never shown).
     */
    private fun host(
        activity: AppCompatActivity,
        token: Any,
        onGone: () -> Unit,
        content: @Composable (close: (after: (() -> Unit)?) -> Unit, state: SheetState, now: () -> Unit) -> Unit,
    ) {
        // The page may have gone while the sheet got ready (the copy offer): no window to show in.
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val alive = !activity.isDestroyed && !activity.isFinishing &&
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        if (!alive || root == null) {
            onGone()
            if (current?.get() === token) current = null
            return
        }
        val view = ComposeView(activity)
        var ended = false
        fun end() {
            if (ended) return
            ended = true
            onGone()
            if (current?.get() === token) current = null
        }
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        view.setContent {
            LumoraTheme {
                // Gone with the page (destroyed under it) as much as closed.
                DisposableEffect(Unit) { onDispose { end() } }
                val state = rememberModalBottomSheetState(skipPartiallyExpanded = false)
                val scope = rememberCoroutineScope()
                var open by remember { mutableStateOf(true) }
                var after by remember { mutableStateOf<(() -> Unit)?>(null) }
                val close: ((() -> Unit)?) -> Unit = { a ->
                    if (open) {
                        after = a
                        scope.launch { state.hide() }.invokeOnCompletion { open = false }
                    }
                }
                val now: () -> Unit = {
                    // The page is covered (the player came up): no slide to watch, gone at once.
                    if (view.parent != null) root.removeView(view)
                }
                if (open) {
                    val conf = LocalConfiguration.current
                    // Unfolded: nearly the whole width; folded: all of it.
                    val maxWidth = if (conf.screenWidthDp >= 600) (conf.screenWidthDp * 0.92f).dp else conf.screenWidthDp.dp
                    ModalBottomSheet(
                        onDismissRequest = { open = false },
                        sheetState = state,
                        sheetMaxWidth = maxWidth,
                        // The title's light, as the title page's other sheets (it was the one grey slab left, 2026-12-24).
                        containerColor = com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults.titleColor(),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        dragHandle = { BottomSheetDefaults.DragHandle() },
                    ) { content(close, state, now) }
                } else {
                    LaunchedEffect(Unit) {
                        root.post { if (view.parent != null) root.removeView(view) }
                        end()
                        val run = after
                        after = null
                        if (run != null && !activity.isFinishing && !activity.isDestroyed &&
                            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                        ) run()
                    }
                }
            }
        }
        root.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}

// ── What the sheet shows ──

/** One row of the list. [key] is who it is across updates (LazyColumn keys, the entrance). */
private sealed interface SRow {
    val key: String

    /** A plain subheader ("Above your quality setting"). */
    data class Label(val text: String) : SRow {
        override val key get() = "label:$text"
    }

    /** A source; [index] / [count]: its place in its run of sources (the group's rounded ends). */
    data class Source(
        override val key: String,
        val s: StreamItem,
        val info: StreamInfo,
        val index: Int,
        val count: Int,
        val lastPlayed: Boolean,
        /** Its addon on the details line (not while an addon chip narrows the list), and starred. */
        val addon: String?,
    ) : SRow

    /** Says how it went, with at most one thing to do about it. */
    data class Note(override val key: String, val text: String, val action: String?, val onTap: (() -> Unit)?) : SRow

    /** The shape of a source while no addon has answered yet. */
    data class Placeholder(override val key: String, val index: Int, val count: Int) : SRow
}

private sealed interface SChip {
    val key: String

    /** A quality (outlined: it narrows by quality, the filled ones by addon). */
    data class Quality(val res: Int, val label: String, val on: Boolean) : SChip {
        override val key get() = "q:$res"
    }

    /** "All sources" ([name] null) or an addon with its count; long-press pins it. */
    data class AddonFilter(val name: String?, val label: String, val count: Int?, val on: Boolean, val pinned: Boolean) : SChip {
        override val key get() = "a:${name.orEmpty()}"
    }

    /** An addon still asking (a loading indicator) or that failed (tap: ask it again). */
    data class State(val name: String, val failed: Boolean) : SChip {
        override val key get() = "s:$name"
    }
}

private data class SUi(
    val status: String = "",
    val chips: List<SChip> = emptyList(),
    val chipsShown: Boolean = false,
    val hint: Boolean = false,
    val rows: List<SRow> = emptyList(),
)

/**
 * One open sheet's search: what every addon answered, the filters, and the rows they make. Plain
 * state here (render() is the old one, step for step); the composables only draw [ui].
 */
private class SourcesSession(
    val activity: AppCompatActivity,
    val repo: StremioRepository,
    val type: String,
    val id: String,
    val streamAddons: List<Addon>,
    val onDownload: ((StreamItem) -> EnqueueResult)?,
    val downloadMode: Boolean,
    val onPick: (StreamItem) -> Unit,
) {
    var ui by mutableStateOf(SUi())
        private set

    /** Closes the sheet: animated (a download), or at once (the page is covered). Set by the host. */
    var dismiss: (animate: Boolean) -> Unit = {}

    private val handler = Handler(Looper.getMainLooper())
    /** addon name -> streams, in addon order. By display name (two addons can share one). */
    private val results = LinkedHashMap<String, List<StreamItem>>()
    private val addonNames = streamAddons.map { it.manifest.name }.distinct()
    private val asking = HashMap<String, Int>()
    private val failedAddons = LinkedHashMap<String, MutableList<Addon>>()
    /** Last time's pick for this title: listed first and marked. */
    private var lastPlayed = repo.recall(Stremio.key(type, id))
    var filter: String? = null
        private set
    private var showUnopenable = false
    /** Quality chip (StreamInfo.resolution) and camera copies (Settings › Playback › Sources). */
    private var quality: Int? = null
    private var showCam = false
    /** Search inside the list ("bluray 2160"): every word must match the release name / title. */
    var query = ""
        private set
    val prefs: SharedPreferences = activity.app.settings.prefs
    /** The pin tip was read: something was pinned once, or it has stood on enough sheets. */
    private val hintRead = prefs.getBoolean(SourcesSheet.KEY_FAV_HINT_SEEN, false) ||
        prefs.getInt(SourcesSheet.KEY_FAV_HINT_TIMES, 0) >= SourcesSheet.FAV_HINT_TIMES
    /** This profile's pins (each profile has its own): their links always come first. */
    val favorites = SourcePrefs.pins(prefs, repo.profileId).toMutableSet()
    /** Mobile data now: the torrent rules and "smaller files first" follow it. */
    private val metered = activity.app.isMetered()
    private var answered = 0
    private val total = streamAddons.size
    /** Each stream's parsed info, worked out once (render runs on every answer and keystroke). */
    private val infos = HashMap<StreamItem, StreamInfo>()
    /** The chip row has been shown (it then stays: it disappearing when the last addon answered moved the list). */
    private var chipsUp = false
    /** The first rows have risen in: rows composed later just appear. */
    var entranceDone = false
    /** The user has touched the list: rows keep their order while slower addons answer. */
    var heldByUser = false
    /** The order on screen, so a held list can keep it. */
    private val order = LinkedHashSet<StreamItem>()
    private val jobs = ArrayList<Job>()
    private val batch = Runnable { render() }
    private var pickWatch: DefaultLifecycleObserver? = null
    private val pickGone = Runnable { dismiss(false) }
    private var ended = false

    /** Filters changed in Settings while the sheet stays open under it: the list follows. */
    private val prefsWatch = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && (key.startsWith("source_") || key.startsWith("torrents_"))) render()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefsWatch)
    }

    private fun info(s: StreamItem) = infos.getOrPut(s) { StreamInfo.of(s) }
    private fun usable(s: StreamItem) = s.playable || !s.externalUrl.isNullOrBlank()
    private fun matches(s: StreamItem, info: StreamInfo): Boolean =
        SourceQuery.matches(query, info.title, s.name, s.title, s.filename, s.addonName, info.quality)

    /** Ask every addon (again: "Try again"). */
    fun ask() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        handler.removeCallbacks(batch)
        results.clear()
        failedAddons.clear()
        asking.clear()
        streamAddons.forEach { asking[it.manifest.name] = (asking[it.manifest.name] ?: 0) + 1 }
        answered = 0
        heldByUser = false
        order.clear()
        entranceDone = false
        render()
        jobs += activity.lifecycleScope.launch {
            // Says which addons FAILED (streams() reports a failure as "nothing").
            repo.streamResults(type, id).collect { onAnswer(it) }
        }
    }

    /** One addon asked again (its chip). */
    fun retry(name: String) {
        failedAddons.remove(name)?.let { again ->
            answered -= again.size
            asking[name] = (asking[name] ?: 0) + again.size
            render()
            again.forEach { a -> jobs += activity.lifecycleScope.launch { onAnswer(repo.streamResultFrom(a, type, id)) } }
        }
    }

    private fun onAnswer(r: StremioRepository.AddonResult) {
        if (ended) return
        val name = r.addon.manifest.name
        answered++
        asking[name] = ((asking[name] ?: 1) - 1).coerceAtLeast(0)
        when (r) {
            // Two addons can share a display name (Torrentio configured twice): the second one
            // used to REPLACE the first one's sources. Each addon answers exactly once, so
            // merging can't double anything up.
            is StremioRepository.AddonResult.Ok -> results[name] = results[name].orEmpty() + r.items
            is StremioRepository.AddonResult.Failed -> failedAddons.getOrPut(name) { ArrayList() } += r.addon
        }
        // First answer at once; later ones coalesce (one calm update instead of a jump per addon).
        handler.removeCallbacks(batch)
        if (answered == 1 || answered >= total) render() else handler.postDelayed(batch, SourcesSheet.BATCH_MS)
    }

    /** Counts the times the list was put in a new order on purpose: each one is read from its top. */
    var anew by mutableIntStateOf(0)
        private set
    var pinsMoved by mutableIntStateOf(0)
        private set

    /**
     * A new list, ranked from scratch and shown from its top. By their keys the rows on screen stayed on screen, wherever the
     * new order had put them: a pinned addon's links went to the top and the reader to the bottom.
     */
    private fun anew() {
        heldByUser = false
        anew++
    }

    fun filterBy(key: String?) {
        filter = key
        anew()
        render()
    }

    fun toggleQuality(res: Int) {
        quality = if (quality == res) null else res
        anew()
        render()
    }

    /** A new search is a new list: ranked from scratch. */
    fun search(q: String) {
        query = q
        anew()
        render()
    }

    /** A new order (sort, filters): from the top, ranked afresh. */
    fun resort() {
        anew()
        render()
    }

    /** Pins / unpins [name] (long-press on its chip); true: pinned now. */
    fun togglePin(name: String): Boolean {
        val pinned = if (name in favorites) { favorites.remove(name); false } else { favorites.add(name); true }
        SourcePrefs.setPins(prefs, repo.profileId, favorites)
        prefs.edit().putBoolean(SourcesSheet.KEY_FAV_HINT_SEEN, true).apply()
        anew()
        pinsMoved++
        render()
        return pinned
    }

    fun render() {
        if (ended) return
        val lastPlayed = lastPlayed
        val playable = results.values.flatten().filter(::usable).map { it to info(it) }
        val unopenable = results.values.sumOf { l -> l.count { !usable(it) } }
        // Every addon failed (as opposed to: they answered, with nothing).
        val allFailed = answered >= total && total > 0 && failedAddons.values.sumOf { it.size } >= total
        val status = when {
            answered < total -> activity.getString(R.string.stremio_searching_n, answered, total)
            allFailed -> activity.getString(R.string.sources_unreachable)
            playable.isEmpty() -> activity.getString(R.string.sources_none_found)
            // What the list can show (camera copies stay out of the count while hidden).
            else -> (SourcePrefs.visible(prefs, playable, metered, reveal = showCam).first.size)
                .let { n -> activity.resources.getQuantityString(R.plurals.stremio_sources, n, n) }
        }
        // One chip per addon that has something to show.
        val visible = results.mapValues { (_, l) -> if (showUnopenable) l else l.filter(::usable) }.filterValues { it.isNotEmpty() }
        if (filter != null && filter !in visible) filter = null
        // The qualities of what the addon chip shows: a quality chip never leads to an empty list.
        val qualities = visible.filterKeys { filter == null || it == filter }.values.flatten()
            .map { info(it).resolution }.filter { it > 0 }.distinct().sortedDescending()
        if (quality != null && quality !in qualities) quality = null
        // Addons still asking, or failed with nothing to show: a chip each, so the list says who.
        val waiting = addonNames.filter { it !in visible && (asking[it] ?: 0) > 0 }
        val failing = addonNames.filter { it !in visible && (asking[it] ?: 0) == 0 && it in failedAddons }
        val addonChips = visible.size > 1 || (total > 1 && (waiting.isNotEmpty() || failing.isNotEmpty())) || (chipsUp && visible.isNotEmpty())
        val wantChips = addonChips || qualities.size > 1 || chipsUp
        if (wantChips) chipsUp = true
        val chips = ArrayList<SChip>()
        if (qualities.size > 1) qualities.forEach { r ->
            chips += SChip.Quality(r, when (r) { 4 -> "4K"; 3 -> "1080p"; 2 -> "720p"; else -> "SD" }, quality == r)
        }
        if (addonChips) {
            if (visible.size > 1) chips += SChip.AddonFilter(null, activity.getString(R.string.all_sources), null, filter == null, false)
            // Starred addons first; while searching, each chip counts its matches.
            visible.entries.sortedByDescending { it.key in favorites }.forEach { (name, l) ->
                val n = if (query.isBlank()) l.size else l.count { matches(it, info(it)) }
                chips += SChip.AddonFilter(name, name, n, filter == name, name in favorites)
            }
        }
        if (total > 1) {
            waiting.forEach { chips += SChip.State(it, failed = false) }
            failing.forEach { chips += SChip.State(it, failed = true) }
        }
        val hint = visible.size > 1 && favorites.isEmpty() && !hintRead

        // One list, best first across every addon (the addon is named on each row); a chip narrows it.
        val everything = visible.filterKeys { filter == null || it == filter }.values.flatten()
            .map { it to info(it) }
            .filter { quality == null || it.second.resolution == quality }
        // Camera copies left out until explicitly revealed; THE best order, with the pinned
        // addons first only when that switch is on (the list always did it, the picks didn't).
        val (pool, cams) = SourcePrefs.visible(prefs, everything, metered, reveal = showCam)
        val wrong = if (showCam) 0 else everything.count { it.first.wrong }
        // Torrents left out by the torrent rules (off, or Wi-Fi only on mobile data): said below.
        val blockedTorrents = SourcePrefs.torrentsLeftOut(prefs, everything, metered)
        val pins = if (prefs.getBoolean(SourcePrefs.KEY_PREFER_PINNED, true)) favorites.toSet() else emptySet()
        val ranked = pool.filter { (s, i) -> matches(s, i) }.sortedWith(SourcePrefs.comparator(prefs, pins, metered))
            .toMutableList().apply {
                // Last time's pick first ("Pick again" showed it nowhere in particular).
                val at = if (lastPlayed == null) -1 else indexOfFirst { it.first.sameAs(lastPlayed) }
                if (at > 0) add(0, removeAt(at))
            }
        // Slower addons answer while the user is already reading or scrolling the list, and each
        // answer used to re-sort everything: the row under their finger jumped away. Once they
        // have touched it, what is shown keeps its place and new answers go after it. A new
        // search, chip or quality filter is a new list, ranked from scratch.
        val shown = if (!heldByUser) ranked else {
            val byKey = ranked.associateBy { it.first }
            val kept = order.mapNotNull { byKey[it] }
            kept + ranked.filter { it.first !in order }
        }
        order.clear()
        shown.forEach { order += it.first }

        val rows = ArrayList<SRow>()
        // Over the quality cap (Settings › Playback): below a plain subheader, after the rest.
        val cap = SourcePrefs.maxResolution(prefs)
        var capped = false
        val runs = ArrayList<MutableList<Pair<StreamItem, StreamInfo>>>().apply { add(ArrayList()) }
        shown.forEach { p ->
            val last = lastPlayed != null && p.first.sameAs(lastPlayed)
            if (cap < 4 && !capped && !SourcePrefs.withinCap(p.second, cap) && !last) {
                capped = true
                runs.add(ArrayList())
            }
            runs.last() += p
        }
        val seenKeys = HashMap<String, Int>()
        runs.forEachIndexed { r, run ->
            if (r > 0 && run.isNotEmpty()) rows += SRow.Label(activity.getString(R.string.sources_above_cap))
            run.forEachIndexed { i, (s, info) ->
                val base = keyOf(s)
                val n = seenKeys.merge(base, 1, Int::plus) ?: 1
                rows += SRow.Source(
                    key = if (n > 1) "$base#$n" else base,
                    s = s, info = info, index = i, count = run.size,
                    lastPlayed = lastPlayed != null && s.sameAs(lastPlayed),
                    addon = s.addonName.takeIf { filter == null }?.let { if (it in favorites) "★ $it" else it },
                )
            }
        }
        // Nobody has answered with anything yet: the shape of what's coming, not an empty sheet.
        if (shown.isEmpty() && answered < total && query.isBlank()) repeat(3) { rows += SRow.Placeholder("placeholder:$it", it, 3) }
        if (shown.isEmpty() && pool.isNotEmpty() && query.isNotBlank()) {
            rows += SRow.Note("note:no_match", activity.getString(R.string.sources_no_match, query.trim()), null, null)
        }
        // The search is over with nothing to play: say which way, and ask again from here.
        if (answered >= total && playable.isEmpty() && unopenable == 0) {
            rows += SRow.Note(
                "note:end",
                activity.getString(if (allFailed) R.string.sources_unreachable else R.string.sources_none_found),
                activity.getString(R.string.sources_try_again),
            ) { ask() }
        }
        if (cams > 0) {
            // Camera copies and the user's filters (Source filters): shown again on a tap.
            rows += SRow.Note(
                "note:cams",
                if (pool.isEmpty() && answered >= total && wrong == 0) activity.getString(R.string.only_camera_recordings)
                else listOfNotNull(
                    (cams - wrong).takeIf { it > 0 }?.let { activity.resources.getQuantityString(R.plurals.sources_filtered_hidden, it, it) },
                    // Marked by the user: said apart, they are no camera copies.
                    wrong.takeIf { it > 0 }?.let { activity.getString(R.string.cine_player_label_state, activity.getString(R.string.wrong_video), "$it") },
                ).joinToString("\n"),
                activity.getString(R.string.stremio_show_torrents),
            ) { showCam = true; render() }
        }
        if (blockedTorrents > 0) {
            rows += SRow.Note(
                "note:torrents",
                activity.resources.getQuantityString(
                    if (metered && prefs.getBoolean(SourcePrefs.KEY_TORRENTS, SourcePrefs.TORRENTS_DEFAULT)) R.plurals.sources_torrents_wifi_only else R.plurals.sources_torrents_off,
                    blockedTorrents, blockedTorrents,
                ),
                activity.getString(R.string.settings),
            ) { SettingsActivity.open(activity, SettingsActivity.Page.PLAYBACK) }
        }
        if (unopenable > 0 && !showUnopenable) {
            rows += SRow.Note(
                "note:unopenable",
                activity.resources.getQuantityString(R.plurals.sources_unopenable, unopenable, unopenable),
                activity.getString(R.string.stremio_show_torrents),
            ) { showUnopenable = true; render() }
        }
        ui = SUi(status, chips, wantChips, hint, rows)
    }

    /** Who a source is across answers (two addons can send the same link: told apart by #n). */
    private fun keyOf(s: StreamItem): String =
        "s:${s.addonName}|${s.url ?: (s.infoHash + ":" + s.fileIdx)}|${s.externalUrl.orEmpty()}|${s.name.orEmpty()}|${s.title.orEmpty()}"

    private var hintCounted = false

    fun hintShown() {
        if (hintCounted) return
        hintCounted = true
        prefs.edit().putInt(SourcesSheet.KEY_FAV_HINT_TIMES, prefs.getInt(SourcesSheet.KEY_FAV_HINT_TIMES, 0) + 1).apply()
    }

    /** A row tapped: play it, open it outside (a web link), or say it can't be opened here. */
    /** "Wrong video" on a row held, or taken back. */
    fun setWrong(s: StreamItem, wrong: Boolean) {
        repo.setWrong(Stremio.key(type, id), s, wrong)
        val ids = com.fahadali.lumora.data.stremio.WrongVideos.ids(s)
        results.entries.forEach { e ->
            e.setValue(e.value.map { if (com.fahadali.lumora.data.stremio.WrongVideos.ids(it).any(ids::contains)) it.copy(wrong = wrong) else it })
        }
        lastPlayed = repo.recall(Stremio.key(type, id))
        render()
    }

    fun tap(s: StreamItem, view: View) {
        when {
            s.playable -> pick(s)
            !s.externalUrl.isNullOrBlank() -> runCatching {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.externalUrl)))
            }
            else -> Hud.show(view, R.string.sources_cant_open)
        }
    }

    /**
     * A source picked. A download (or anything that opens nothing on top): closed at once.
     * Playing: the player starts first and the sheet goes when the page is covered, so the page
     * doesn't flash between the sheet sliding away and the player arriving.
     */
    private fun pick(s: StreamItem) {
        onPick(s)
        if (downloadMode) {
            dismiss(true)
            return
        }
        if (pickWatch != null) return
        val watch = object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                activity.lifecycle.removeObserver(this)
                pickWatch = null
                handler.removeCallbacks(pickGone)
                pickGone.run()
            }
        }
        pickWatch = watch
        activity.lifecycle.addObserver(watch)
        // Nothing covered the page after all: close anyway.
        handler.postDelayed(pickGone, SourcesSheet.PICK_FALLBACK_MS)
    }

    /** The sheet is gone: stop asking, stop listening. */
    fun end() {
        if (ended) return
        ended = true
        jobs.forEach { it.cancel() }
        jobs.clear()
        handler.removeCallbacks(batch)
        handler.removeCallbacks(pickGone)
        pickWatch?.let { activity.lifecycle.removeObserver(it) }
        pickWatch = null
        prefs.unregisterOnSharedPreferenceChangeListener(prefsWatch)
    }
}

// ── The sheet ──

@Composable
private fun SourcesContent(session: SourcesSession, title: String, state: SheetState) {
    val ui = session.ui
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    // A finger on the list (a scroll, or about to tap a row): from now on rows keep their places
    // while slower addons are still answering (see render).
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { if (it) session.heldByUser = true }
    }
    LaunchedEffect(session.anew) { if (session.anew > 0) list.requestScrollToItem(0) }
    // The first time there are real rows: those on screen rise in, the rest won't.
    val hasSources = ui.rows.any { it is SRow.Source }
    LaunchedEffect(hasSources) {
        if (hasSources && !session.entranceDone) {
            withFrameNanos { }
            session.entranceDone = true
        }
    }
    Column(Modifier.fillMaxWidth().fillMaxHeight()) {
        SourcesHeader(session, title, ui.status, onFocus = { scope.launch { state.expand() } })
        AnimatedVisibility(
            ui.chipsShown,
            enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = shrinkVertically() + fadeOut(),
        ) {
            ChipRow(session, ui.chips)
        }
        LaunchedEffect(ui.hint) { if (ui.hint) session.hintShown() }
        AnimatedVisibility(ui.hint) {
            Text(
                stringResource(R.string.sources_fav_hint),
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
        }
        // Rows slide under the header: a hairline says so (they were cut mid-letter by nothing).
        val under by remember { derivedStateOf { list.canScrollBackward } }
        HorizontalDivider(color = if (under) cs.outlineVariant else Color.Transparent)
        LazyColumn(
            state = list,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        session.heldByUser = true
                    }
                },
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 28.dp),
        ) {
            itemsIndexed(ui.rows, key = { _, r -> r.key }, contentType = { _, r -> r::class }) { i, row ->
                val rise = Modifier.riseIn(row.key, i, session)
                when (row) {
                    is SRow.Label -> Text(
                        row.text,
                        modifier = rise.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = cs.primary,
                    )
                    is SRow.Source -> SourceRow(session, row, rise)
                    is SRow.Note -> NoteRow(row, rise)
                    is SRow.Placeholder -> PlaceholderRow(row, rise)
                }
            }
        }
    }
}

/**
 * One line: the title over how the search is going, then search, sort and filters as buttons. The
 * search field takes the title's place while it is open (tapped, or holding a query). It used to
 * stand under the title all the time, with "Filters (0)" beside it: with the chips the header took
 * over a third of the cover screen, for a field almost nobody types in (2026-12-21).
 */
@Composable
private fun SourcesHeader(session: SourcesSession, title: String, status: String, onFocus: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var searching by remember { mutableStateOf(session.query.isNotEmpty()) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(searching, Modifier.weight(1f), label = "sourcesHeader") { open ->
            if (open) {
                SourcesSearchField(session, Modifier.fillMaxWidth(), onFocus, onClose = { searching = false })
            } else {
                Column(Modifier.padding(start = 8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(status, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (!searching) {
            IconButton(onClick = { searching = true }, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.sources_search))
            }
        }
        SortButton(session)
        FilterButton(session)
    }
}

/**
 * The first screenful rises in once (staggered), on the expressive spatial spring; a row composed
 * after that (scrolled to, a later answer) just appears.
 */
@Composable
private fun Modifier.riseIn(key: String, index: Int, session: SourcesSession): Modifier {
    val start = remember(key) { !session.entranceDone }
    val p = remember(key) { Animatable(if (start) 0f else 1f) }
    if (start) {
        val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        LaunchedEffect(key) {
            delay(minOf(index, 8) * RISE_STAGGER_MS)
            p.animateTo(1f, spec)
        }
    }
    val dy = with(LocalDensity.current) { 28.dp.toPx() }
    return this.graphicsLayer {
        alpha = p.value.coerceIn(0f, 1f)
        translationY = (1f - p.value) * dy
    }
}

private const val RISE_STAGGER_MS = 35L

@Composable
private fun SourcesSearchField(session: SourcesSession, modifier: Modifier, onFocus: () -> Unit, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var text by remember { mutableStateOf(session.query) }
    val field = remember { FocusRequester() }
    // Opened by its button: ready to type.
    LaunchedEffect(Unit) { if (text.isEmpty()) field.requestFocus() }
    // A short pause before re-filtering: typing "2160" used to rebuild the list four times.
    LaunchedEffect(text) {
        if (text == session.query) return@LaunchedEffect
        delay(SourcesSheet.SEARCH_DEBOUNCE_MS)
        session.search(text)
    }
    BasicTextField(
        value = text,
        onValueChange = {
            text = it
            // A new search is a new list: rank it from scratch.
            session.heldByUser = false
        },
        modifier = modifier
            .heightIn(min = 48.dp)
            .focusRequester(field)
            .onFocusChanged { if (it.isFocused) onFocus() },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
        cursorBrush = SolidColor(cs.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            keyboard?.hide()
            focus.clearFocus()
        }),
        decorationBox = { inner ->
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults.titleChipColor())
                    .heightIn(min = 48.dp)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
                Box(Modifier.weight(1f).padding(start = 10.dp, end = 4.dp), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(
                            stringResource(R.string.sources_search_hint),
                            style = MaterialTheme.typography.bodyLarge,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
                // Clears and gives the title its place back.
                IconButton(
                    onClick = {
                        text = ""
                        session.heldByUser = false
                        session.search("")
                        keyboard?.hide()
                        focus.clearFocus()
                        onClose()
                    },
                    modifier = Modifier.size(40.dp),
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.clear_source_search), tint = cs.onSurfaceVariant)
                }
            }
        },
    )
}

@Composable
private fun FilterButton(session: SourcesSession) {
    var count by remember(session) { mutableStateOf(SourcePrefs.activeFilterCount(session.prefs)) }
    DisposableEffect(session) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key?.startsWith("source_") == true && key != SourcePrefs.KEY_SORT) {
                count = SourcePrefs.activeFilterCount(prefs)
                session.resort()
            }
        }
        session.prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { session.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val label = stringResource(R.string.source_filter_count, count)
    IconButton(onClick = { SettingsActivity.open(session.activity, SettingsActivity.Page.SOURCE_FILTERS) }, shapes = IconButtonDefaults.shapes()) {
        // How many are on, only when some are: "Filters (0)" was a sentence about nothing.
        BadgedBox(badge = {
            if (count > 0) Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Text(count.toString()) }
        }) {
            Icon(Icons.Rounded.Tune, contentDescription = label)
        }
    }
}

/** Sort order is kept for next time. */
@Composable
private fun SortButton(session: SourcesSession) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, shapes = IconButtonDefaults.shapes()) {
            Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = stringResource(R.string.sources_sort))
        }
        LumoraDropMenu(expanded = open, onDismiss = { open = false }) {
            val now = SourcePrefs.sortBy(session.prefs)
            listOf(
                SourcePrefs.SORT_BEST to R.string.sources_sort_best,
                SourcePrefs.SORT_SIZE to R.string.sources_sort_size,
                SourcePrefs.SORT_SEEDERS to R.string.sources_sort_seeders,
            ).forEachIndexed { i, (key, label) ->
                LumoraDropMenuItem(
                    label = stringResource(label),
                    onClick = {
                        open = false
                        session.prefs.edit().putString(SourcePrefs.KEY_SORT, key).apply()
                        // A new order: from the top, ranked afresh.
                        session.resort()
                    },
                    index = i, count = 3,
                    checked = key == now,
                )
            }
        }
    }
}

/** Quality chips (outlined), then All and each addon (filled), then addons asking / failed. */
@Composable
private fun ChipRow(session: SourcesSession, chips: List<SChip>) {
    val view = LocalView.current
    val activity = session.activity
    val along = rememberScrollState()
    // The pinned one's chip has moved to the front: so does the row.
    LaunchedEffect(session.pinsMoved) { if (session.pinsMoved > 0) along.animateScrollTo(0) }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(along)
            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        chips.forEach { c ->
            when (c) {
                is SChip.Quality -> FilterChip(
                    selected = c.on,
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        session.toggleQuality(c.res)
                    },
                    label = { Text(c.label) },
                    leadingIcon = if (c.on) {
                        { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                    } else null,
                )
                is SChip.AddonFilter -> AddonChip(
                    label = c.label,
                    count = c.count,
                    selected = c.on,
                    pinned = c.pinned,
                    onClick = { session.filterBy(c.name) },
                    onLongClick = c.name?.let { name ->
                        {
                            val pinned = session.togglePin(name)
                            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                            Hud.show(view, activity.getString(if (pinned) R.string.sources_fav_on else R.string.sources_fav_off, name))
                        }
                    },
                )
                is SChip.State -> StateChip(c.name, c.failed) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    session.retry(c.name)
                }
            }
        }
    }
}

/** An addon chip: filled tonal (the quality ones are outlined), a star when pinned, its count. */
@Composable
private fun AddonChip(
    label: String,
    count: Int?,
    selected: Boolean,
    pinned: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (selected) cs.secondaryContainer else com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults.titleChipColor(),
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "chip",
    )
    val fg = if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant
    Row(
        Modifier
            .heightIn(min = 32.dp)
            .clip(MaterialTheme.shapes.small)
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, role = Role.Button)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when {
            pinned -> Icon(Icons.Rounded.Star, contentDescription = null, tint = if (selected) fg else cs.primary, modifier = Modifier.size(18.dp))
            selected -> Icon(Icons.Rounded.Check, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
        if (count != null) Text(count.toString(), style = MaterialTheme.typography.labelLarge, color = fg.copy(alpha = 0.7f))
    }
}

/** An addon still asking (the M3E loading indicator, not tappable) or that failed (tap: ask it again). */
@Composable
private fun StateChip(name: String, failed: Boolean, onRetry: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val description = if (failed) stringResource(R.string.sources_retry_addon, name) else stringResource(R.string.r2p_sources_asking_addon, name)
    Row(
        Modifier
            .heightIn(min = 32.dp)
            .clip(MaterialTheme.shapes.small)
            .background(com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults.titleChipColor())
            .then(if (failed) Modifier.combinedClickable(onClick = onRetry, role = Role.Button) else Modifier)
            .semantics { contentDescription = description }
            .padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(name, style = MaterialTheme.typography.labelLarge, color = if (failed) cs.onSurface else cs.onSurfaceVariant, maxLines = 1)
        if (failed) Icon(Icons.Rounded.Refresh, contentDescription = null, tint = cs.onSurface, modifier = Modifier.size(18.dp))
        else LoadingIndicator(Modifier.size(22.dp))
    }
}

/**
 * One source, in the order it is chosen by: how good and how big (with what sets it apart: plays at
 * once, played last, can't be shown here), the release, then what it is made of and who has it.
 * Every fact used to be a chip of the same weight, three lines of them on the cover screen.
 */
@Composable
private fun SourceRow(session: SourcesSession, row: SRow.Source, modifier: Modifier) {
    val view = LocalView.current
    val activity = session.activity
    val cs = MaterialTheme.colorScheme
    val s = row.s
    val info = row.info
    val torrent = !s.playable && s.externalUrl.isNullOrBlank()
    val onDownload = session.onDownload
    var menu by remember { mutableStateOf(false) }
    SegmentedListItem(
        onClick = { session.tap(s, view) },
        onLongClick = { menu = true },
        shapes = ListItemDefaults.segmentedShapes(index = row.index, count = row.count),
        modifier = modifier
            .padding(top = if (row.index > 0) ListItemDefaults.SegmentedGap else 0.dp)
            .alpha(if (torrent) 0.55f else 1f),
        colors = ListItemDefaults.segmentedColors(containerColor = com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults.titleRowColor()),
        verticalAlignment = Alignment.CenterVertically,
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Download: tonal. Play: filled. Far enough apart that they are never mistaken (or mis-tapped).
                if (onDownload != null && s.playable && !session.downloadMode) {
                    FilledTonalIconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                            // Honest words (W6-POLISH): added, downloading again, already downloading / downloaded.
                            val n = DownloadFaceRules.notice(onDownload(s))
                            if (!n.view) Hud.show(view, n.text)
                            else Hud.show(view, activity.getString(n.text), long = true, action = activity.getString(R.string.view)) {
                                activity.startActivity(com.fahadali.lumora.ui.downloads.DownloadsActivity.intent(activity))
                            }
                        },
                        modifier = Modifier.size(40.dp),
                        shapes = IconButtonDefaults.shapes(),
                    ) { Icon(Icons.Rounded.Download, contentDescription = stringResource(R.string.download)) }
                    Spacer(Modifier.width(12.dp))
                }
                if (torrent) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Info, contentDescription = null, tint = cs.onSurfaceVariant)
                    }
                } else {
                    FilledIconButton(onClick = { session.tap(s, view) }, modifier = Modifier.size(40.dp), shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            if (session.downloadMode) Icons.Rounded.Download else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(if (session.downloadMode) R.string.download else R.string.play),
                        )
                    }
                }
            }
        },
    ) {
        LumoraDropMenu(expanded = menu, onDismiss = { menu = false }) {
            LumoraDropMenuItem(
                label = stringResource(if (s.wrong) R.string.wrong_video_undo else R.string.wrong_video),
                onClick = { menu = false; session.setWrong(s, !s.wrong) },
                index = 0, count = 1,
            )
        }
        Column {
            SourceBadges(info, torrent, row.lastPlayed, s.wrong)
            Text(
                SourcesSheet.rowTitle(info.title),
                modifier = Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurface,
                // The head says what it is, the tail who released it: the middle is what goes.
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            val facts = sourceFacts(s, info)
            if (facts.isNotEmpty()) {
                Text(
                    facts,
                    modifier = Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Seeders and origin with Material Symbols glyphs (a person, a gear) in the line's own
            // onSurfaceVariant ink, never emoji (the person drew as a blue one).
            val seeds = info.seeds
            val origin = info.origin
            val addon = row.addon
            if (seeds != null || origin != null || !addon.isNullOrBlank()) {
                val seedsWord = stringResource(R.string.lumora_player_seeds)
                val originWord = stringResource(R.string.lumora_player_origin)
                val meta = buildAnnotatedString {
                    var first = true
                    fun gap() {
                        if (!first) append("    ")
                        first = false
                    }
                    if (seeds != null) {
                        gap()
                        appendInlineContent(META_SEEDS, seedsWord)
                        append('\u2009')
                        append(seeds.toString())
                    }
                    if (origin != null) {
                        gap()
                        appendInlineContent(META_ORIGIN, originWord)
                        append('\u2009')
                        append(origin.toString())
                    }
                    if (!addon.isNullOrBlank()) {
                        gap()
                        append(addon)
                    }
                }
                Text(
                    meta,
                    modifier = Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    inlineContent = MetaGlyphs,
                )
            }
        }
    }
}

private const val META_SEEDS = "seeds"
private const val META_ORIGIN = "origin"

/** The stats line's glyphs: Material Symbols in the line's onSurfaceVariant. */
private val MetaGlyphs: Map<String, InlineTextContent> = mapOf(
    META_SEEDS to InlineTextContent(Placeholder(1.2.em, 1.2.em, PlaceholderVerticalAlign.TextCenter)) {
        Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxSize())
    },
    META_ORIGIN to InlineTextContent(Placeholder(1.2.em, 1.2.em, PlaceholderVerticalAlign.TextCenter)) {
        Icon(Icons.Rounded.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxSize())
    },
)

/** What kind of badge: its container and ink. */
private enum class Mark { STRONG, QUALITY, LAST, INSTANT, WARN }

@Composable
private fun SourceBadges(info: StreamInfo, torrent: Boolean, lastPlayed: Boolean, wrong: Boolean) {
    val cs = MaterialTheme.colorScheme
    val quality = info.quality ?: if (torrent) stringResource(R.string.sources_badge_torrent) else null
    val marks = buildList {
        if (wrong) add(stringResource(R.string.wrong_video) to Mark.WARN)
        if (lastPlayed) add(stringResource(R.string.sources_last_played) to Mark.LAST)
        // Already in the debrid cache: plays at once.
        if (info.cached == true) add(stringResource(R.string.sources_instant) to Mark.INSTANT)
        if ("DV" in info.tags && info.dvUnsupported) add(stringResource(R.string.dv_unsupported) to Mark.WARN)
    }
    if (quality == null && info.size == null && marks.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        quality?.let { SourceBadge(it, if (info.resolution >= 4) Mark.STRONG else Mark.QUALITY) }
        info.size?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = cs.onSurface, maxLines = 1) }
        marks.forEach { (text, kind) -> SourceBadge(text, kind) }
    }
}

/** "HEVC · DD 5.1 · HDR10 · BluRay · DE HI": what it is made of, in one quiet line. */
@Composable
private fun sourceFacts(s: StreamItem, info: StreamInfo): String {
    // Audio a TV can play: safe to cast to Chromecast / Google TV.
    val audioSafe = remember(s) { com.fahadali.lumora.player.cast.Casting.audioSafe(listOfNotNull(s.name, s.title, s.filename).joinToString(" ")) }
    val castable = stringResource(R.string.sources_fact_castable)
    val tooBig = stringResource(R.string.sources_too_big)
    return remember(s, info, audioSafe, castable, tooBig) {
        buildList {
            if (!com.fahadali.lumora.data.stremio.SourcePrefs.fits(s, info)) add(tooBig)
            addAll(info.tags.filterNot { it == "DV" && info.dvUnsupported })
            info.codec?.let(::add)
            listOfNotNull(info.audio, info.channels).joinToString(" ").ifEmpty { null }?.let(::add)
            info.languages.take(4).takeIf { it.isNotEmpty() }?.let { l -> add(l.joinToString(" ") { it.uppercase() }) }
            if (s.torrent) add("P2P")
            if (audioSafe) add(castable)
        }.joinToString(" · ")
    }
}

@Composable
private fun SourceBadge(text: String, kind: Mark) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (kind) {
        Mark.STRONG -> cs.primary to cs.onPrimary
        Mark.QUALITY -> cs.inverseSurface to cs.inverseOnSurface
        // One of the title's own tones: the tertiary was a purple of no film's.
        Mark.LAST -> cs.secondaryContainer to cs.onSecondaryContainer
        Mark.INSTANT -> cs.primaryContainer to cs.onPrimaryContainer
        Mark.WARN -> cs.errorContainer to cs.onErrorContainer
    }
    Surface(shape = RoundedCornerShape(6.dp), color = bg, contentColor = fg) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** How it went, quietly, with its action in the accent (the whole card takes the tap). */
@Composable
private fun NoteRow(row: SRow.Note, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val tap = row.onTap
    val content: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(row.text, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            if (row.action != null) {
                Text(
                    row.action,
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.primary,
                )
            }
        }
    }
    val m = modifier.padding(top = 12.dp).fillMaxWidth()
    if (tap != null) {
        Surface(onClick = tap, modifier = m, shape = MaterialTheme.shapes.large, color = com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults.titleRowColor()) { content() }
    } else {
        Surface(modifier = m, shape = MaterialTheme.shapes.large, color = com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults.titleRowColor()) { content() }
    }
}

/** A source row's shape while nothing has answered: the badges, the name, the details. */
@Composable
private fun PlaceholderRow(row: SRow.Placeholder, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val pulse = rememberInfiniteTransition(label = "placeholder")
    val a by pulse.animateFloat(
        initialValue = 0.5f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "placeholderAlpha",
    )
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = row.index, count = row.count),
        modifier = modifier.padding(top = if (row.index > 0) ListItemDefaults.SegmentedGap else 0.dp),
        colors = ListItemDefaults.segmentedColors(containerColor = com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults.titleRowColor()),
    ) {
        Column(Modifier.fillMaxWidth().graphicsLayer { alpha = a }) {
            for ((share, h) in listOf(0.38f to 14, 0.78f to 12, 0.52f to 10)) {
                Box(
                    Modifier
                        .padding(top = if (h == 14) 0.dp else 9.dp)
                        .fillMaxWidth(share)
                        .height(h.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(com.fahadali.lumora.ui.m3e.components.LumoraSheetDefaults.titleChipColor()),
                )
            }
        }
    }
}

/** No stream addon can answer: say so, with the way out (add one, or copy another profile's). */
@Composable
private fun NoAddonsContent(title: String, onAdd: () -> Unit, onCopy: (() -> Unit)?) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 28.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            stringResource(R.string.stremio_no_stream_addons),
            modifier = Modifier.padding(top = 2.dp, bottom = 16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
        )
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shapes = ButtonDefaults.shapes()) {
            Text(stringResource(R.string.addon_add))
        }
        // R2-12 (P42): another profile has stream addons: copy them over (the same choice as a new
        // profile's setup). Shown only when it can work: see ProfileSetupDialog.copyOffer.
        if (onCopy != null) {
            FilledTonalButton(onClick = onCopy, modifier = Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 52.dp), shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.r2pf_copy_from_profile))
            }
        }
    }
}
