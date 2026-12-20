package com.fahadali.lumora.ui.m3e.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.requireView
import androidx.compose.ui.platform.InspectorInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/**
 * Card → title page (W4-MOTION): the tile a finger just pressed, so the page it opens can grow out
 * of it. [Modifier.tileLaunch] on a tile's picture writes its bounds (in the host View's window) and
 * its host View the moment a press lands; [Navigator.open][com.fahadali.lumora.ui.common.Navigator]
 * takes it ([take]) when it is fresher than [FRESH_MS] and from the same activity, and scales the
 * title page up from those bounds. Anything else (an old press, another activity, a host gone from
 * the window) is no launch: the caller's own path stays (the tapped View's, or the page's default).
 *
 * One record app-wide, main thread only, kept by weak reference (never holds an activity). Taken once.
 */
object TileLaunch {
    /** A press older than this (ms) is not the tap that opens the page. */
    const val FRESH_MS = 600L

    /** A pressed tile: its bounds in its host's window (px), its host, and when (uptime ms). */
    class Launch(val bounds: Rect, host: View, val at: Long) {
        private val ref = WeakReference(host)
        val host: View? get() = ref.get()
    }

    private var last: Launch? = null

    /** A press on a tile [host] shows at [left], [top], [right], [bottom] (window px). */
    fun record(host: View, left: Int, top: Int, right: Int, bottom: Int, at: Long = SystemClock.uptimeMillis()) {
        if (right <= left || bottom <= top) return
        last = Launch(Rect(left, top, right, bottom), host, at)
    }

    /**
     * The fresh press from [context]'s activity, or null; taken either way (used once). A launch
     * whose host left the window is none.
     */
    fun take(context: Context, now: Long = SystemClock.uptimeMillis()): Launch? {
        val l = last ?: return null
        last = null
        val host = l.host ?: return null
        if (!host.isAttachedToWindow) return null
        return l.takeIf { usable(it.at, activityOf(host.context), activityOf(context), now) }
    }

    /** The press at [at] opens a page from [from] in [into] at [now]: fresh, and the same activity. */
    @VisibleForTesting
    fun usable(at: Long, from: Any?, into: Any?, now: Long): Boolean =
        from != null && from === into && now >= at && now - at <= FRESH_MS

    /** Forget the last press (a test, or a page that consumed the tap itself). */
    fun clear() {
        last = null
    }

    /** The press waiting to be taken (tests). */
    @VisibleForTesting
    fun peekForTest(): Launch? = last

    /** The activity under [c] (a ContextThemeWrapper, a Hilt-style wrapper...), or null. */
    fun activityOf(c: Context?): Activity? {
        var x = c
        while (x != null) {
            if (x is Activity) return x
            x = (x as? ContextWrapper)?.baseContext
        }
        return null
    }
}

/**
 * Records this element's window bounds in [TileLaunch] when [interaction] presses. Watches the
 * interactions only (no layout callback per frame, nothing at rest); the bounds are read once, at
 * the press.
 */
fun Modifier.tileLaunch(interaction: InteractionSource): Modifier = this then TileLaunchElement(interaction)

private data class TileLaunchElement(val interaction: InteractionSource) : ModifierNodeElement<TileLaunchNode>() {
    override fun create() = TileLaunchNode(interaction)

    override fun update(node: TileLaunchNode) = node.update(interaction)

    override fun InspectorInfo.inspectableProperties() {
        name = "tileLaunch"
    }
}

private class TileLaunchNode(private var interaction: InteractionSource) : Modifier.Node() {
    private var job: Job? = null

    override fun onAttach() = watch()

    override fun onDetach() {
        job = null
    }

    fun update(i: InteractionSource) {
        if (i == interaction) return
        interaction = i
        job?.cancel()
        if (isAttached) watch()
    }

    private fun watch() {
        val src = interaction
        job = coroutineScope.launch {
            src.interactions.collect { i ->
                if (i is PressInteraction.Press && isAttached) note()
            }
        }
    }

    private fun note() {
        val c = try {
            requireLayoutCoordinates()
        } catch (_: IllegalStateException) {
            return
        }
        if (!c.isAttached) return
        val b = c.boundsInWindow()
        TileLaunch.record(requireView(), b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt())
    }
}
