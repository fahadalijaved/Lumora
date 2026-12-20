package com.fahadali.lumora.tv.player

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.fahadali.lumora.ui.common.Motion

/**
 * What the TV player's parts (R3-09: [TvScrubber], [TvNextCard], [TvSkipPill], ...) may ask the
 * player about the playing item. TvPlayerActivity implements it (R3-11); every value is read on the
 * main thread, when it is needed (nothing is cached by the parts).
 */
interface TvPlaybackProbe {
    /** Where the playing item is (ms). */
    val positionMs: Long
    /** Its length (ms); -1 when unknown (live, or not loaded yet). */
    val durationMs: Long
    /** How far it is buffered (ms). */
    val bufferedMs: Long
    val isPlaying: Boolean
    val isLive: Boolean
    /** The playing item's url (a Stremio key for Stremio titles); null when nothing is loaded. */
    val currentUrl: String?
    /** A panel, the drawer, a sheet, the loading cover or the error card is up. */
    val overlayOpen: Boolean
}

/**
 * The parts' shared plumbing: keys, Back, the slides. Internal to the player parts; the look rules
 * live in each part's KDoc.
 */
internal object TvParts {
    /** Slides in / out (CLAUDE.md polish bar: translation only, 200-250 ms, decelerating in). */
    const val SLIDE_IN_MS = 220L
    const val SLIDE_OUT_MS = 180L
    /** Held D-pad in a list: one move per this long (TvMainActivity's pace). */
    const val REPEAT_MS = 85L

    fun isOk(code: Int) = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
        code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A

    fun isBack(code: Int) = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE ||
        code == KeyEvent.KEYCODE_BUTTON_B

    private fun direction(code: Int): Int = when (code) {
        KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
        KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
        else -> 0
    }

    /** [v] is [panel] or inside it. */
    fun inside(v: View?, panel: View): Boolean {
        var p: Any? = v
        while (p is View) {
            if (p === panel) return true
            p = p.parent
        }
        return false
    }

    /**
     * An arrow from [v] that would leave [panel] (or find nothing) is eaten: focus stays in the panel,
     * and the key never reaches the player behind it (a Left there used to seek the film). True: eaten.
     */
    fun edge(v: View, code: Int, e: KeyEvent, panel: View): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN) return false
        val dir = direction(code)
        if (dir == 0) return false
        val next = v.focusSearch(dir)
        return next == null || !inside(next, panel)
    }

    /** Held D-pad: true when this repeat comes too soon after the last move (eat it). */
    class Pace {
        private var last = 0L
        fun tooSoon(e: KeyEvent): Boolean {
            if (e.action != KeyEvent.ACTION_DOWN) return false
            val now = SystemClock.uptimeMillis()
            if (e.repeatCount > 0 && now - last < REPEAT_MS) return true
            last = now
            return false
        }
    }

    /**
     * Back for an open part: re-added on every [arm] so the part opened last is the first asked
     * (OnBackPressedDispatcher asks the newest callback first), off again on [disarm].
     */
    class BackKey(private val activity: ComponentActivity, onBack: () -> Unit) {
        private val callback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = onBack()
        }

        fun arm() {
            callback.remove()
            callback.isEnabled = true
            activity.onBackPressedDispatcher.addCallback(activity, callback)
        }

        fun disarm() {
            callback.isEnabled = false
            callback.remove()
        }
    }

    /**
     * Runs [onStop] / [onStart] / [onDestroy] with the screen [context] belongs to (the player), so
     * a part's timer never fires behind a stopped player (CLAUDE.md: nothing that fires in the
     * background may start playback) or after it is gone. No lifecycle found: nothing is watched.
     */
    fun watchLifecycle(context: android.content.Context, onStop: () -> Unit = {}, onStart: () -> Unit = {}, onDestroy: () -> Unit = {}) {
        var c: android.content.Context? = context
        while (c != null && c !is androidx.lifecycle.LifecycleOwner) c = (c as? android.content.ContextWrapper)?.baseContext
        val owner = c as? androidx.lifecycle.LifecycleOwner ?: return
        owner.lifecycle.addObserver(androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> onStop()
                androidx.lifecycle.Lifecycle.Event.ON_START -> onStart()
                androidx.lifecycle.Lifecycle.Event.ON_DESTROY -> onDestroy()
                else -> Unit
            }
        })
    }

    /**
     * [v] slides in from beyond the screen's end edge by translation only. Before its first layout
     * its width is guessed from [fallbackWidth] (so it never flashes in place for a frame).
     */
    fun slideIn(v: View, fallbackWidth: Int) {
        v.animate().cancel()
        val wasShown = v.visibility == View.VISIBLE
        v.visibility = View.VISIBLE
        v.alpha = 1f
        val margin = (v.layoutParams as? ViewGroup.MarginLayoutParams)?.marginEnd ?: 0
        if (!wasShown) v.translationX = ((v.width.takeIf { it > 0 } ?: fallbackWidth) + margin).toFloat()
        v.animate().translationX(0f).setDuration(SLIDE_IN_MS).setInterpolator(Motion.DECELERATE).start()
    }

    /**
     * Moves [v] up or down to [toY] (the controls came up or went) on its own animator, so the
     * slides' animate() never cancels it half way. Returns the animator to keep for the next call.
     */
    fun lift(v: View, running: android.animation.ValueAnimator?, toY: Float): android.animation.ValueAnimator? {
        running?.cancel()
        if (v.translationY == toY) return null
        if (v.visibility != View.VISIBLE) {
            v.translationY = toY
            return null
        }
        return android.animation.ValueAnimator.ofFloat(v.translationY, toY).apply {
            duration = SLIDE_IN_MS
            interpolator = Motion.DECELERATE
            addUpdateListener { v.translationY = it.animatedValue as Float }
            start()
        }
    }

    /** [v] slides out past the end edge, then [gone] (when [stillWanted] says it wasn't shown again meanwhile). */
    fun slideOut(v: View, stillWanted: () -> Boolean, gone: () -> Unit = {}) {
        if (v.visibility != View.VISIBLE) {
            gone()
            return
        }
        v.animate().cancel()
        val margin = (v.layoutParams as? ViewGroup.MarginLayoutParams)?.marginEnd ?: 0
        val to = ((v.width.takeIf { it > 0 } ?: 0) + margin).toFloat()
        v.animate().translationX(to).setDuration(SLIDE_OUT_MS).setInterpolator(Motion.ACCELERATE)
            .withEndAction {
                if (stillWanted()) return@withEndAction
                v.visibility = View.GONE
                v.translationX = 0f
                gone()
            }.start()
    }
}
