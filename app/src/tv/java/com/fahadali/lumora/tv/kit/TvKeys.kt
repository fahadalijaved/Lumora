package com.fahadali.lumora.tv.kit

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.toOffset
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.WeakHashMap

/*
 * The remote's keys for the TV kit (TV wave 1, W1-FOCUS): what counts as OK, an arrow or a page key,
 * the held D-pad's pace ([TvKeyPace], [tvPaced]), OK / hold OK on a Compose tile ([tvClickable]) and
 * the page-key eater of the browse pages ([tvEatPageKeys]).
 *
 * Remote behaviour kept exactly (the TV brief): a held arrow steps every 85 ms (the title page 95),
 * whatever layers ask; OK opens on release; hold OK is the menu, once; PageUp / PageDown never
 * scroll a browse page. The player's video keys (scrub, zap, FF / RW) are never paced here: they
 * keep their repeatCount acceleration (TvPlayerRules.scrubStep) and the player has no global pacer.
 */

/** The remote's key classes, shared by the kit and the activities. */
object TvKeys {
    /** OK: D-pad centre, Enter, numpad Enter, a game pad's A. */
    fun isOk(keyCode: Int): Boolean = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER ||
        keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A

    /** One of the four D-pad arrows. */
    fun isArrow(keyCode: Int): Boolean = keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
        keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT

    /**
     * A key that scrolls a page without moving focus: PageUp / PageDown (what CH+ / CH- send on many
     * remotes; foundation's scrollable pages a list on them), MoveHome / MoveEnd, and an arrow with
     * Ctrl held. [ctrl]: Ctrl is down (KeyEvent.isCtrlPressed).
     */
    fun isPageKey(keyCode: Int, ctrl: Boolean): Boolean = keyCode == KeyEvent.KEYCODE_PAGE_UP ||
        keyCode == KeyEvent.KEYCODE_PAGE_DOWN || keyCode == KeyEvent.KEYCODE_MOVE_HOME ||
        keyCode == KeyEvent.KEYCODE_MOVE_END || (ctrl && isArrow(keyCode))

    /** [isPageKey] of a real event. */
    fun isPageKey(event: KeyEvent): Boolean = isPageKey(event.keyCode, event.isCtrlPressed)

    /** The focus direction an arrow moves in (null: not an arrow). */
    fun direction(keyCode: Int): FocusDirection? = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
        KeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
        KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
        KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
        else -> null
    }
}

// ── The held D-pad's pace ──

/**
 * The held D-pad's pace: one step per [stepMs] while an arrow is held (remotes repeat every ~50 ms,
 * faster than a list can animate). The first press always passes; only the repeats (repeatCount >= 1)
 * of the four arrows are paced; every other key and the [exempt] arrows pass with their repeatCount
 * as it is. The gap is measured on the uptime clock at dispatch (as the activities always did), so a
 * stall that queued repeats never lets a burst of them through.
 *
 * ONE per activity ([of]): TvMainActivity and TvGridActivity ask it in dispatchKeyEvent (keys reach
 * the activity before any ComposeView), TvDetailsActivity with [DETAILS_STEP_MS], and a Compose sheet
 * or panel inside asks it again through [tvPaced]. The verdict is IDEMPOTENT per KeyEvent (keyed by
 * its key code, down time, event time and repeatCount, process-wide): a second layer asking about
 * the same event gets the first answer, so an activity pacer plus a Compose pacer step at 85 ms,
 * never ~170. The player has no activity pacer (its scrub keys need every repeat); its panels use
 * [tvPaced].
 *
 * Main thread only (key dispatch). [clock]: the uptime clock (tests pass their own).
 */
class TvKeyPace(
    stepMs: Long = STEP_MS,
    private val clock: () -> Long = { SystemClock.uptimeMillis() },
) {
    /** The step (ms) between two moves of a held arrow. */
    var stepMs: Long = stepMs

    /** Arrows this pacer lets through unpaced (a player that gives the arrows to the video). */
    var exempt: (keyCode: Int) -> Boolean = { false }

    /** Uptime of the last repeat let through. */
    private var last = NEVER

    /** True: deliver [event]; false: eat it (a repeat that comes too soon). */
    fun allow(event: KeyEvent): Boolean =
        allow(event.keyCode, event.action, event.repeatCount, event.downTime, event.eventTime)

    /** [allow] for an event's parts (what the tests drive). */
    fun allow(keyCode: Int, action: Int, repeatCount: Int, downTime: Long, eventTime: Long): Boolean {
        if (action != KeyEvent.ACTION_DOWN || repeatCount <= 0 || !TvKeys.isArrow(keyCode) || exempt(keyCode)) return true
        Verdicts.find(keyCode, repeatCount, downTime, eventTime)?.let { v ->
            // A second layer asking: the same answer, and this pacer moves on with it.
            if (v.pass && v.at > last) last = v.at
            return v.pass
        }
        val now = clock()
        val pass = last == NEVER || now - last >= stepMs
        if (pass) last = now
        Verdicts.put(keyCode, repeatCount, downTime, eventTime, pass, now)
        return pass
    }

    /** The opposite of [allow], as the old View pacers read (TvPanelKit.Pace.tooSoon). */
    fun tooSoon(event: KeyEvent): Boolean = !allow(event)

    /** Forget the last step (a new list took over). */
    fun reset() {
        last = NEVER
    }

    companion object {
        /** The browse pages' pace (TvMainActivity, TvGridActivity, the panels). */
        const val STEP_MS = 85L

        /** The title page's pace (TvDetailsActivity). */
        const val DETAILS_STEP_MS = 95L

        private const val NEVER = Long.MIN_VALUE

        private val byActivity = WeakHashMap<Activity, TvKeyPace>()

        /** [activity]'s one pacer (made at the first ask, at [STEP_MS]). */
        fun of(activity: Activity): TvKeyPace = synchronized(byActivity) { byActivity.getOrPut(activity) { TvKeyPace() } }

        /** [activity]'s one pacer, at [stepMs] (TvDetailsActivity: [DETAILS_STEP_MS]). */
        fun of(activity: Activity, stepMs: Long): TvKeyPace = of(activity).also { it.stepMs = stepMs }

        /** Forget every verdict (tests). */
        internal fun forgetVerdicts() = Verdicts.clear()
    }

    /** The last few verdicts, process-wide: what makes [allow] idempotent per event across layers. */
    private object Verdicts {
        private const val SIZE = 8
        private val code = IntArray(SIZE)
        private val repeat = IntArray(SIZE)
        private val down = LongArray(SIZE)
        private val time = LongArray(SIZE)
        private val passed = BooleanArray(SIZE)
        private val at = LongArray(SIZE)
        private val used = BooleanArray(SIZE)
        private var next = 0

        class Verdict(val pass: Boolean, val at: Long)

        @Synchronized
        fun find(keyCode: Int, repeatCount: Int, downTime: Long, eventTime: Long): Verdict? {
            for (i in 0 until SIZE) {
                if (used[i] && code[i] == keyCode && repeat[i] == repeatCount && down[i] == downTime && time[i] == eventTime) {
                    return Verdict(passed[i], at[i])
                }
            }
            return null
        }

        @Synchronized
        fun put(keyCode: Int, repeatCount: Int, downTime: Long, eventTime: Long, pass: Boolean, now: Long) {
            val i = next
            next = (next + 1) % SIZE
            code[i] = keyCode
            repeat[i] = repeatCount
            down[i] = downTime
            time[i] = eventTime
            passed[i] = pass
            at[i] = now
            used[i] = true
        }

        @Synchronized
        fun clear() {
            used.fill(false)
            next = 0
        }
    }
}

/**
 * The held D-pad's pace for a Compose sheet or panel: a repeat that comes too soon is eaten before
 * anything inside sees it (onPreviewKeyEvent, from the root down). [pace]: null asks the activity's
 * own ([TvKeyPace.of]), so inside a paced activity the verdict is the one the activity already gave
 * (idempotent per event: still 85 ms, never 170). Put it on the sheet's root.
 */
fun Modifier.tvPaced(pace: TvKeyPace? = null): Modifier = this then TvPacedElement(pace)

private data class TvPacedElement(val pace: TvKeyPace?) : ModifierNodeElement<TvPacedNode>() {
    override fun create() = TvPacedNode(pace)

    override fun update(node: TvPacedNode) {
        node.pace = pace
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "tvPaced"
    }
}

private class TvPacedNode(var pace: TvKeyPace?) : Modifier.Node(), KeyInputModifierNode, CompositionLocalConsumerModifierNode {
    private var own: TvKeyPace? = null

    override fun onPreKeyEvent(event: ComposeKeyEvent): Boolean = !resolve().allow(event.nativeKeyEvent)

    override fun onKeyEvent(event: ComposeKeyEvent): Boolean = false

    private fun resolve(): TvKeyPace = pace ?: own ?: run {
        val a = currentValueOf(LocalContext).findActivity()
        (if (a != null) TvKeyPace.of(a) else TvKeyPace()).also { own = it }
    }
}

/** The activity [this] context belongs to, or null. */
internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c != null) {
        if (c is Activity) return c
        c = (c as? ContextWrapper)?.baseContext
    }
    return null
}

// ── OK / hold OK ──

/**
 * OK and hold OK on one tile, as a state machine with no Android in it (TvClickableTest drives it).
 * Down (repeatCount 0) starts a press; a repeat or the long-press timeout fires the long click ONCE
 * (when the tile has one) and the release then does nothing; a release before that is the click.
 * Repeats and a release the tile never saw the press of (focus arrived while OK was held: the menu
 * a hold opened) do nothing.
 */
internal class TvOkGesture {
    enum class Down {
        /** A new press: show it, start the long-press timer. Consumed. */
        PRESS,

        /** Fire the long click now (the first repeat came before the timer). Consumed. */
        LONG,

        /** Nothing to do. Consumed (an OK aimed at this tile). */
        NOTHING,
    }

    enum class Up {
        /** Release the press and click. Consumed. */
        CLICK,

        /** Release the press only (the long click fired). Consumed. */
        RELEASE,

        /** Not this tile's press: not consumed. */
        NONE,
    }

    /** The OK key held (its key code), or 0. */
    var pressedKey = 0
        private set

    val pressed: Boolean get() = pressedKey != 0

    /** The long click has fired for the press held now. */
    var longFired = false
        private set

    fun down(keyCode: Int, repeatCount: Int, hasLongClick: Boolean): Down {
        if (repeatCount == 0) {
            if (pressed) return Down.NOTHING
            pressedKey = keyCode
            longFired = false
            return Down.PRESS
        }
        if (pressedKey != keyCode) return Down.NOTHING
        return if (hasLongClick && !longFired) {
            longFired = true
            Down.LONG
        } else {
            Down.NOTHING
        }
    }

    /** The long-press timeout ran out: true = fire the long click now (once). */
    fun timeout(hasLongClick: Boolean): Boolean {
        if (!pressed || !hasLongClick || longFired) return false
        longFired = true
        return true
    }

    fun up(keyCode: Int): Up {
        if (pressedKey != keyCode) return Up.NONE
        pressedKey = 0
        return if (longFired) Up.RELEASE else Up.CLICK
    }

    /** Focus left / the tile went away: true = a press was showing (cancel it). */
    fun cancel(): Boolean {
        if (!pressed) return false
        pressedKey = 0
        longFired = false
        return true
    }
}

/**
 * THE OK / hold-OK rule for every Compose tile on the TV: focusable (its FocusInteraction on
 * [interaction], so the lift and the glow follow it), OK emits a PressInteraction on key DOWN (the
 * squish / glow follow it), a release before the long-press timeout (ViewConfiguration, 400 ms on
 * the TVs) is [onClick]; OK held past it, or its first repeat (repeatCount >= 1) whichever comes
 * first, is [onLongClick] ONCE and the release then does nothing (TV cards' hold OK opens the menu).
 * Without [onLongClick] a long hold still clicks on release. Losing focus while pressed (the menu took
 * it) cancels the press, so a tile never stays "pressed". A pointer (a mouse on the emulator): tap =
 * click, long press = long click. Semantics: [role], click and long-click actions.
 *
 * Put the tile's focus look after it in the chain (`.tvClickable(src, ...).tvCardFocus(shape, src)`):
 * the focus target then sits outside the lift's layer, so the rect a list brings into view is the
 * card's layout box and AnchorSpec holds it exactly ([AnchorSpec]).
 */
fun Modifier.tvClickable(
    interaction: MutableInteractionSource,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
): Modifier = this
    .then(TvClickableElement(interaction, onClick, onLongClick, enabled, role, onClickLabel, onLongClickLabel))
    .focusable(enabled, interaction)

private data class TvClickableElement(
    val interaction: MutableInteractionSource,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)?,
    val enabled: Boolean,
    val role: Role?,
    val onClickLabel: String?,
    val onLongClickLabel: String?,
) : ModifierNodeElement<TvClickableNode>() {
    override fun create() = TvClickableNode(this)

    override fun update(node: TvClickableNode) = node.update(this)

    override fun InspectorInfo.inspectableProperties() {
        name = "tvClickable"
        properties["enabled"] = enabled
    }
}

private class TvClickableNode(e: TvClickableElement) :
    DelegatingNode(), KeyInputModifierNode, FocusEventModifierNode, SemanticsModifierNode,
    LayoutAwareModifierNode, PointerInputModifierNode, CompositionLocalConsumerModifierNode {

    private var interaction = e.interaction
    private var onClick = e.onClick
    private var onLongClick = e.onLongClick
    private var enabled = e.enabled
    private var role = e.role
    private var onClickLabel = e.onClickLabel
    private var onLongClickLabel = e.onLongClickLabel

    private val gesture = TvOkGesture()
    private var keyPress: PressInteraction.Press? = null
    private var timer: Job? = null
    private var size = IntSize.Zero

    private val pointer = delegate(
        SuspendingPointerInputModifierNode {
            detectTapGestures(
                onPress = { at ->
                    if (!enabled) return@detectTapGestures
                    val p = PressInteraction.Press(at)
                    interaction.tryEmit(p)
                    interaction.tryEmit(if (tryAwaitRelease()) PressInteraction.Release(p) else PressInteraction.Cancel(p))
                },
                onLongPress = { if (enabled) onLongClick?.invoke() },
                onTap = { if (enabled) onClick() },
            )
        },
    )

    fun update(e: TvClickableElement) {
        val longChanged = (e.onLongClick == null) != (onLongClick == null)
        if (e.interaction != interaction) {
            cancelPress()
            interaction = e.interaction
        }
        onClick = e.onClick
        onLongClick = e.onLongClick
        if (!e.enabled && enabled) cancelPress()
        enabled = e.enabled
        role = e.role
        onClickLabel = e.onClickLabel
        onLongClickLabel = e.onLongClickLabel
        if (longChanged) pointer.resetPointerInputHandler()
        invalidateSemantics()
    }

    override fun onKeyEvent(event: ComposeKeyEvent): Boolean {
        val e = event.nativeKeyEvent
        if (!enabled || !TvKeys.isOk(e.keyCode)) return false
        return when (e.action) {
            KeyEvent.ACTION_DOWN -> {
                when (gesture.down(e.keyCode, e.repeatCount, onLongClick != null)) {
                    TvOkGesture.Down.PRESS -> {
                        val p = PressInteraction.Press(size.center.toOffset())
                        keyPress = p
                        interaction.tryEmit(p)
                        startTimer()
                    }
                    TvOkGesture.Down.LONG -> {
                        timer?.cancel()
                        onLongClick?.invoke()
                    }
                    TvOkGesture.Down.NOTHING -> Unit
                }
                true
            }
            KeyEvent.ACTION_UP -> when (gesture.up(e.keyCode)) {
                TvOkGesture.Up.CLICK -> {
                    release()
                    onClick()
                    true
                }
                TvOkGesture.Up.RELEASE -> {
                    release()
                    true
                }
                TvOkGesture.Up.NONE -> false
            }
            else -> false
        }
    }

    override fun onPreKeyEvent(event: ComposeKeyEvent): Boolean = false

    private fun startTimer() {
        timer?.cancel()
        if (onLongClick == null || !isAttached) return
        val wait = currentValueOf(LocalViewConfiguration).longPressTimeoutMillis
        timer = coroutineScope.launch {
            delay(wait)
            if (gesture.timeout(onLongClick != null)) onLongClick?.invoke()
        }
    }

    private fun release() {
        timer?.cancel()
        timer = null
        keyPress?.let { interaction.tryEmit(PressInteraction.Release(it)) }
        keyPress = null
    }

    private fun cancelPress() {
        timer?.cancel()
        timer = null
        if (gesture.cancel()) keyPress?.let { interaction.tryEmit(PressInteraction.Cancel(it)) }
        keyPress = null
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (!focusState.isFocused) cancelPress()
    }

    override fun onDetach() {
        cancelPress()
    }

    override fun onReset() {
        cancelPress()
    }

    override fun onRemeasured(size: IntSize) {
        this.size = size
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) =
        pointer.onPointerEvent(pointerEvent, pass, bounds)

    override fun onCancelPointerInput() = pointer.onCancelPointerInput()

    override val shouldMergeDescendantSemantics: Boolean get() = true

    override fun SemanticsPropertyReceiver.applySemantics() {
        role?.let { this.role = it }
        onClick(label = onClickLabel) {
            if (enabled) onClick()
            enabled
        }
        onLongClick?.let { long ->
            onLongClick(label = onLongClickLabel) {
                if (enabled) long()
                enabled
            }
        }
        if (!enabled) disabled()
    }
}

// ── Page keys ──

/**
 * Eats PageUp / PageDown / MoveHome / MoveEnd and Ctrl + arrow ([TvKeys.isPageKey]) at a browse
 * page's root, before anything inside sees them (onPreviewKeyEvent, root first). Foundation's
 * scrollable pages a lazy list on PageUp / PageDown WITHOUT moving focus (the focused card scrolls
 * away, the anchor breaks), and CH+ / CH- remotes send exactly these keys. A page that wants them
 * handles them in its own onPreviewKeyEvent OUTSIDE this modifier (earlier in the chain).
 * A text field inside loses Home / End too (the TV keyboard types through the IME, not keys).
 */
fun Modifier.tvEatPageKeys(enabled: Boolean = true): Modifier = this then TvEatPageKeysElement(enabled)

private data class TvEatPageKeysElement(val enabled: Boolean) : ModifierNodeElement<TvEatPageKeysNode>() {
    override fun create() = TvEatPageKeysNode(enabled)

    override fun update(node: TvEatPageKeysNode) {
        node.enabled = enabled
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "tvEatPageKeys"
    }
}

private class TvEatPageKeysNode(var enabled: Boolean) : Modifier.Node(), KeyInputModifierNode {
    override fun onPreKeyEvent(event: ComposeKeyEvent): Boolean = enabled && TvKeys.isPageKey(event.nativeKeyEvent)

    override fun onKeyEvent(event: ComposeKeyEvent): Boolean = false
}
