@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.common

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.LumoraTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Search's field (docs/M3E_MIGRATION.md 5): a Material 3 Expressive search bar that grows out of
 * the top strip just under the status bar ( search or ← | query | × or mic ), and shrinks
 * back into it when closed. MainActivity owns it (it lives on the activity's content, over the
 * page); the Search page lays itself out under it.
 *
 *  - The bar: SearchBarDefaults.InputField on the M3 search bar's container (surfaceContainerHigh,
 *    the full-round input shape, 56dp), in [LumoraTheme] (the title's colour). No frost, no outline.
 *  - The start icon is ← only when there is something to undo (a query, a picked mood: [canUndo]);
 *    else the magnifier, which focuses the field. ← asks the page first ([onBack]: Search clears a
 *    mood with it), else the field closes.
 *  - Voice search where the phone has a recogniser: the mic sits where × does while empty.
 *  - Search's idle page lowers it under its "Find something." title ([setLift]: a translation, never
 *    a relayout) and it rises to its usual place on the first character. It opens and closes with
 *    that: grown out of the chip it also lowers to the lifted spot, and it rises while it shrinks.
 *    Every move is the expressive spatial spring (the page under it moves on the same one).
 */
class SearchPill(
    private val activity: Activity,
    private val onQuery: (String) -> Unit,
    private val onClose: () -> Unit,
) {
    private val d = activity.resources.displayMetrics.density
    private val content = activity.findViewById<FrameLayout>(android.R.id.content)

    /**
     * The page inset the field keeps at both sides (CineSizes: 16dp on the cover screen, where the
     * top strip it grows out of sits too; 24dp unfolded), so it lines up with the page under it.
     * The window's width: the desk is gone (W2-SHELL).
     */
    private val sidePx: Int get() = (CineSizes.insetDp(activity.resources.configuration.screenWidthDp) * d).toInt()

    /** The field's end margin: the same inset. */
    private val endPx: Int get() = sidePx

    /**
     * The navigation rail's room at the window's start edge, px (0: no rail, the bottom bar's
     * layouts). The field floats on the activity's content, outside the shell that gives the page
     * and the top strip their rail room, so it keeps clear of the rail itself: it starts after it,
     * at the page's inset (round 2 critics: unfolded at 840dp+ it covered the rail's Live TV tab).
     * LumoraNavigationBar.syncRail sets it whenever the rail's room changes.
     */
    var startRoom: Int = 0
        set(value) {
            val v = value.coerceAtLeast(0)
            if (v == field) return
            field = v
            fitPane()
        }

    /**
     * Lumora: asked first when the field's back arrow is tapped; true when the page took it (Search
     * clears a mood with it), so the field stays open. Null or false: the field closes, as before.
     */
    var onBack: (() -> Boolean)? = null

    /** The page has something Back would undo (Search: a picked mood): the start icon is ←. */
    var canUndo: Boolean
        get() = undo
        set(value) {
            undo = value
        }

    // ── What the composition reads ──

    private val text = TextFieldState()
    private var hint by mutableStateOf(activity.getString(R.string.search_hint_short))
    private var undo by mutableStateOf(false)
    private val micAvailable = voiceAvailable()

    private enum class State { OPENING, OPEN, CLOSING, CLOSED }

    /** Where the field is in its life (the rules read this at once; the composition follows [phase]). */
    private var state = State.CLOSED
    private var phase by mutableStateOf(State.CLOSED)
    private var phaseVersion by mutableIntStateOf(0)
    /** The open grows from a closed field (its width and lift start from the chip). */
    private var fromClosed = true
    /** The chip's width (px) the field grows out of, and shrinks back toward. */
    private var chipWidth by mutableIntStateOf(0)
    private var liftTarget by mutableIntStateOf(0)
    private var liftVersion by mutableIntStateOf(0)
    private var liftAnimate = true
    private var focusTick by mutableIntStateOf(0)
    private var blurTick by mutableIntStateOf(0)
    /** The text last passed on to [onQuery] (the field's own typing is passed on once). */
    private var lastText = ""
    private var voice: androidx.activity.result.ActivityResultLauncher<android.content.Intent>? = null

    /**
     * The field's host: a plain frame around its ComposeView, and where the status-bar listener
     * lives (init). Compose 1.13 sets its own window-insets listener on a ComposeView once it is
     * attached (its InsetsListener, on the AndroidComposeView's parent), which silently replaced
     * ours: the field never heard the status bar's height, so it sat under the clock and Search's
     * "Find something." (laid out from [topEdge]) was drawn behind the status bar (2026-10-29).
     */
    val view: View = FrameLayout(activity).apply {
        isVisible = false
        isClickable = true
        addView(
            ComposeView(activity).apply { setContent { Bar() } },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    /**
     * Open or opening. A field shrinking away is not: Back during that closing used to close it a
     * second time (and was swallowed), and a tap on search was ignored until it had finished.
     */
    val isOpen get() = state == State.OPENING || state == State.OPEN

    /**
     * On screen with its page but not open: the page is seen beside another one (Glide: [peek]), or is
     * sliding away with the field on it ([leave]). [gone] ends it.
     */
    private var riding = false

    /** Height of the field + its gap below the status bar, for pages laid out underneath it. */
    val bottomEdge get() = topMargin + (HEIGHT_DP * d).toInt()

    /** Where the field's top is in its usual place (the status bar plus a small gap), px. */
    val topEdge get() = topMargin

    /**
     * How far the field sits below its usual place, px (0: none). Search's idle page lowers it
     * under its title; it is what the field is or will be at once open (a closed field keeps it for
     * the next open, which grows and lowers together).
     */
    var lift = 0
        private set

    /** [bottomEdge] with the [lift]: where a page laid out under the lowered field starts. */
    val liftedBottomEdge get() = bottomEdge + lift

    private var topMargin = 0

    init {
        content.addView(
            view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (HEIGHT_DP * d).toInt(), Gravity.TOP or Gravity.END)
                .apply {
                    val side = (CineSizes.insetDp(activity.resources.configuration.screenWidthDp) * d).toInt()
                    marginStart = side
                    marginEnd = side
                },
        )
        // The page under the field finds it here (SearchFragment lifts it); MainActivity owns it.
        content.setTag(R.id.cine_search_pill, this)
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            topMargin = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top + (6 * d).toInt()
            v.updateLayoutParams<FrameLayout.LayoutParams> { this.topMargin = this@SearchPill.topMargin }
            fitPane()
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }

    /** The field's side margins for the window it serves now (after the rail, when there is one). */
    private fun fitPane() {
        val start = startRoom + sidePx
        val end = endPx
        val lp = view.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.marginStart == start && lp.marginEnd == end) return
        view.updateLayoutParams<FrameLayout.LayoutParams> {
            marginStart = start
            marginEnd = end
        }
    }

    /**
     * Lowers the field [px] below its usual place (0: back up), by a translation (no relayout): the
     * spatial spring when [animate], at once otherwise (a fold, a restore). A closed or closing field
     * only keeps it: its next open grows out of the chip and lowers together.
     */
    fun setLift(px: Int, animate: Boolean) {
        lift = px.coerceAtLeast(0)
        if (!isOpen && !riding) return
        // Beside another page it stands where its page has it: nothing to lower.
        liftAnimate = animate && !riding
        liftTarget = lift
        liftVersion++
    }

    /** Put [text] in the field (e.g. a recent search) and search it. */
    fun setQuery(text: String) {
        this.text.setTextAndPlaceCursorAtEnd(text)
        pass(text)
    }

    /** What is typed (kept across a fold, see MainActivity). */
    val query: String get() = text.text.toString()

    /** What the empty field says (Stremio searches titles, IPTV also channels). */
    fun setHint(text: CharSequence) {
        hint = text.toString()
    }

    /**
     * The field has the cursor (and so the keyboard). The Search TAB opens the page without it: the
     * page has its own things to tap (moods, recent searches), and a keyboard thrown over half of
     * them on every visit read as a glitch (the owner, 2026-12-21).
     */
    var isTyping = false
        private set

    /** Clears the field's focus at once (kept from the composition: an effect waits for a frame). */
    private var focusOwner: FocusManager? = null

    /**
     * Grow out of a chip [startWidth] px wide (anchored at the end) into the full-width field.
     * [typing]: with the cursor in it and the keyboard up (the user asked to type), else only shown.
     * [instant]: full width at once (its page brings it in: a tab's slide, a glide).
     */
    fun open(startWidth: Int, typing: Boolean, instant: Boolean = false) {
        if (isOpen) {
            if (typing) focus()
            return
        }
        fitPane()
        riding = false
        if (instant) {
            state = State.OPEN
            stand()
            if (typing) focus()
            return
        }
        fromClosed = state == State.CLOSED
        // Still shrinking away: it grows back from where it is (it ignored the tap before).
        if (fromClosed) chipWidth = startWidth.coerceAtLeast((MIN_DP * d).toInt())
        state = State.OPENING
        view.animate().cancel()
        view.isVisible = true
        view.alpha = 1f
        liftTarget = lift
        phase = State.OPENING
        phaseVersion++
        if (typing) focus()
    }

    /** The field in its place on the page, whole, with nothing left to animate. */
    private fun stand() {
        view.animate().cancel()
        view.isVisible = true
        view.alpha = 1f
        liftTarget = lift
        view.translationY = lift.toFloat()
        phase = State.OPEN
        phaseVersion++
    }

    /** Its page is about to be seen beside another one: the field stands on it, without being open. */
    fun peek() {
        if (isOpen || riding) return
        fitPane()
        state = State.CLOSED
        riding = true
        stand()
    }

    /** Its page is sliding away with the field on it: closed for everyone who asks, drawn until [gone]. */
    fun leave() {
        if (!isOpen) return
        hideKeyboard()
        focusOwner?.clearFocus(force = true)
        state = State.CLOSED
        riding = true
    }

    /** The page the field rode on ([peek], [leave]) is out of sight: the field with it. */
    fun gone() {
        if (!riding) return
        riding = false
        // A tap on it while it slid away.
        rest()
        phase = State.CLOSED
        phaseVersion++
        view.isVisible = false
        view.translationX = 0f
        if (text.text.isNotEmpty()) {
            text.clearText()
            pass("")
        }
    }

    /** The field, focused, with the keyboard (search tapped again while it's open). */
    fun focus() {
        focusTick++
    }

    /** Done typing, the field stays (a finger on the results, a title opened over the page). */
    fun rest() {
        if (!isTyping) return
        hideKeyboard()
        focusOwner?.clearFocus(force = true)
    }

    /** [instant]: gone at once (its page has already slid out from under it). */
    fun close(notify: Boolean = true, instant: Boolean = false) {
        if (!isOpen) return
        if (instant) {
            leave()
            gone()
            if (notify) onClose()
            return
        }
        state = State.CLOSING
        hideKeyboard()
        blurTick++
        // Back up into the chip's place while it shrinks (the lift itself is kept for next time).
        chipWidth = (CLOSED_DP * d).toInt()
        phase = State.CLOSING
        phaseVersion++
        if (text.text.isNotEmpty()) {
            text.clearText()
            pass("")
        }
        if (notify) onClose()
    }

    /** The field's text, passed on once (typing, a pick, a clear). */
    private fun pass(t: String) {
        lastText = t
        onQuery(t.trim())
    }

    /** The start icon: ← (undo what the page has, else close), or the magnifier (focus). */
    private fun lead() {
        if (!(undo || text.text.isNotEmpty())) {
            focus()
            return
        }
        if (onBack?.invoke() != true) close()
    }

    @Composable
    private fun Bar() {
        LumoraTheme {
            val cs = MaterialTheme.colorScheme
            val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
            val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            val focus = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            val focusManager = LocalFocusManager.current
            DisposableEffect(focusManager) {
                focusOwner = focusManager
                onDispose { if (focusOwner === focusManager) focusOwner = null }
            }
            /** 0: the chip's width; 1: the whole width. */
            val grow = remember { Animatable(0f) }
            /** The field's contents (in once it has grown). */
            val inner = remember { Animatable(0f) }
            /** The whole bar (out at the end of a close). */
            val whole = remember { Animatable(1f) }
            /** The lift (px), as the view's translation. */
            val y = remember { Animatable(0f) }

            LaunchedEffect(phaseVersion) {
                when (phase) {
                    State.OPENING -> {
                        whole.snapTo(1f)
                        if (fromClosed) {
                            grow.snapTo(0f)
                            y.snapTo(0f)
                            inner.snapTo(0f)
                        }
                        // Out of the chip, at its height; it lowers to the lifted spot while it grows.
                        launch { y.animateTo(liftTarget.toFloat(), spatial) }
                        grow.animateTo(1f, spatial)
                        if (state == State.OPENING) state = State.OPEN
                        inner.animateTo(1f, effects)
                    }
                    State.CLOSING -> {
                        launch { inner.animateTo(0f, effects) }
                        launch { y.animateTo(0f, spatial) }
                        grow.animateTo(0f, spatial)
                        whole.animateTo(0f, effects)
                        if (state == State.CLOSING) {
                            state = State.CLOSED
                            view.isVisible = false
                            y.snapTo(0f)
                            whole.snapTo(1f)
                        }
                    }
                    State.OPEN -> {
                        whole.snapTo(1f)
                        grow.snapTo(1f)
                        inner.snapTo(1f)
                        y.snapTo(liftTarget.toFloat())
                    }
                    State.CLOSED -> Unit
                }
            }
            LaunchedEffect(liftVersion) {
                if (liftVersion == 0) return@LaunchedEffect
                val to = liftTarget.toFloat()
                // A correction while it opens joins the move instead of jumping.
                if (liftAnimate || state == State.OPENING) y.animateTo(to, spatial) else y.snapTo(to)
            }
            LaunchedEffect(Unit) { snapshotFlow { y.value }.collect { view.translationY = it } }
            LaunchedEffect(Unit) {
                snapshotFlow { text.text.toString() }.collect { t -> if (t != lastText) pass(t) }
            }
            LaunchedEffect(focusTick) {
                if (focusTick == 0) return@LaunchedEffect
                // The first time it opens it has no size yet in this frame (it was GONE), and Android
                // gives no focus to a view without one: the cursor waits for its first layout.
                var waited = 0
                while (view.width == 0 && waited++ < FOCUS_WAIT_FRAMES) withFrameNanos { }
                runCatching { focus.requestFocus() }
                keyboard?.show()
            }
            LaunchedEffect(blurTick) {
                if (blurTick == 0) return@LaunchedEffect
                focusManager.clearFocus(force = true)
            }

            val back = undo || text.text.isNotEmpty()
            Surface(
                shape = SearchBarDefaults.inputFieldShape,
                color = cs.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = whole.value }
                    // Grown from the chip at the end: its width follows the spring (layout only).
                    .layout { measurable, c ->
                        val full = c.maxWidth
                        val from = chipWidth.coerceIn(0, full)
                        val w = (from + (full - from) * grow.value.coerceIn(0f, 1f)).roundToInt().coerceIn(0, full)
                        val p = measurable.measure(Constraints.fixed(w, c.maxHeight))
                        layout(full, c.maxHeight) { p.placeRelative(full - w, 0) }
                    },
            ) {
                SearchBarDefaults.InputField(
                    state = text,
                    onSearch = { hideKeyboard() },
                    expanded = false,
                    onExpandedChange = {},
                    modifier = Modifier
                        .fillMaxSize()
                        .onFocusChanged { isTyping = it.hasFocus }
                        .focusRequester(focus)
                        .graphicsLayer { alpha = inner.value },
                    placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = {
                        IconButton(onClick = ::lead, shapes = IconButtonDefaults.shapes()) {
                            Icon(
                                if (back) LumoraIcons.back else LumoraIcons.search,
                                contentDescription = activity.getString(if (back) R.string.back else R.string.search),
                            )
                        }
                    },
                    trailingIcon = when {
                        text.text.isNotEmpty() -> {
                            {
                                IconButton(onClick = {
                                    text.clearText()
                                    pass("")
                                    focus()
                                }, shapes = IconButtonDefaults.shapes()) { Icon(LumoraIcons.close, contentDescription = activity.getString(R.string.clear)) }
                            }
                        }
                        micAvailable -> {
                            { IconButton(onClick = ::listen, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Mic, contentDescription = activity.getString(R.string.voice_search)) } }
                        }
                        else -> null
                    },
                )
            }
        }
    }

    private fun voiceAvailable(): Boolean =
        android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .resolveActivity(activity.packageManager) != null

    /** Listens at once, where the phone can (else: to typing). */
    fun speak() {
        if (voiceAvailable()) listen() else focus()
    }

    /** The phone's own speech recogniser; what it heard goes in the field and is searched. */
    private fun listen() {
        val host = activity as? androidx.activity.ComponentActivity ?: return
        // Registered when first needed (this field is built after the screen started), so by key.
        val launcher = voice ?: host.activityResultRegistry.register(
            "searchpill_voice", androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            val heard = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!heard.isNullOrBlank() && isOpen) setQuery(heard)
        }.also { voice = it }
        hideKeyboard()
        runCatching {
            launcher.launch(
                android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, hint),
            )
        }
    }

    private fun hideKeyboard() {
        activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    companion object {
        /** How many frames the cursor waits for the field's first layout, at most. */
        private const val FOCUS_WAIT_FRAMES = 30

        /** The M3 search bar's input height (SearchBarDefaults.InputFieldHeight). */
        private const val HEIGHT_DP = 56
        /** The narrowest the field grows out of, and what it shrinks back toward. */
        private const val MIN_DP = 56
        private const val CLOSED_DP = 156

        /** The field [activity] put on its content view (MainActivity's), or null before it has one. */
        fun of(activity: Activity): SearchPill? =
            activity.findViewById<View>(android.R.id.content)?.getTag(R.id.cine_search_pill) as? SearchPill
    }
}
