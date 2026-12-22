package com.fahadali.lumora.ui.lumen

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.fahadali.lumora.ui.common.Motion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.WeakHashMap

/**
 * An activity's current palette (docs/DESIGN_IDENTITY.md "As built" B.8): one per activity.
 *
 * - [palette] is never null; it starts as [ArtPalette.system].
 * - Owners [show] a palette and [clear] it (a hidden page clears its owner). The highest priority
 *   wins, and among equals the last owner that showed. The desk's stage shows at priority 10, so the
 *   left pane's pages can't take the bar from it. A null palette means the system one.
 * - Every change cross-fades over [FADE_MS] on Motion.STANDARD, interpolated in OKLab; listeners
 *   get a [Frame] on each animation frame (repaint from it, no relayout). A show mid-fade starts
 *   from the colours on screen now ([frame]). The shell chrome's LumoraTheme follows the same fade
 *   ([frame]'s t, read on Compose's frames), so its M3 colours move with the View side's.
 * - For its first 300 ms (a fold, a restore) it snaps: a fold mid-animation lands on the end state.
 * - Living art off (LumoraPrefs.livingArt): always the system palette.
 * - [save] / [restore] keep the shown palette's key across a recreate (read back with
 *   PaletteStore.cached).
 *
 * Main thread only.
 */
class LumenHost private constructor(private val activity: FragmentActivity) {

    companion object {
        const val FADE_MS = 600L

        /** After creation, changes snap for this long (fold, restore). */
        const val SNAP_MS = 300L

        /** The stage's priority on a desk. */
        const val PRIORITY_STAGE = 10

        private const val STATE_KEY = "lumora_lumen_key"

        private val hosts = WeakHashMap<Activity, LumenHost>()

        /**
         * [activity]'s host, made on the first ask; dropped when the activity is destroyed. An
         * activity going away (its ON_DESTROY already ran: API 29+ sends it before onDestroy, so
         * before its fragments' onDestroyView) gets a detached host that is never kept: the map's
         * value holds its key, so a host stored then would hold the dead activity for good.
         */
        fun of(activity: FragmentActivity): LumenHost {
            hosts[activity]?.let { return it }
            val h = LumenHost(activity)
            if (activity.lifecycle.currentState == Lifecycle.State.DESTROYED) {
                h.destroyed = true
                return h
            }
            hosts[activity] = h
            return h
        }
    }

    /** The roles on screen: art, both pages, and the cross-fade's progress [t] (1 at rest). */
    data class Frame(val art: Roles, val pageDark: Roles, val pageLight: Roles, val t: Float)

    private class Entry(val owner: Any, val palette: ArtPalette?, val priority: Int, val seq: Long)

    /** The owner a [restore] shows under; replaced by the first real show. */
    private object Restored

    private var system: ArtPalette = ArtPalette.system(activity)
    private val state = MutableStateFlow(system)

    /** The palette the screen is showing (or fading to). */
    val palette: StateFlow<ArtPalette> = state.asStateFlow()

    private val entries = ArrayList<Entry>()
    private var seq = 0L
    private val listeners = ArrayList<(Frame) -> Unit>()
    private var current = Frame(system.art, system.page(true), system.pageLight, 1f)
    private var animator: ValueAnimator? = null
    private val createdAt = SystemClock.uptimeMillis()
    private var livingArt = LumoraPrefs.livingArt(activity)
    private val pureBlack = com.fahadali.lumora.data.ThemePrefs.pureBlack
    private val appColour = AppColour.choice
    private var destroyed = false

    /** Until this uptime, changes snap (no animation). */
    val snapUntil: Long = createdAt + SNAP_MS

    init {
        activity.lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    // Pure black changes every theme's surfaces, which are built once per screen:
                    // a screen made before the switch moved is made again. A new App colour too.
                    if (pureBlack != com.fahadali.lumora.data.ThemePrefs.pureBlack || appColour != AppColour.choice) {
                        activity.recreate()
                        return@LifecycleEventObserver
                    }
                    // Settings may have turned Living art (or the wallpaper accent) over meanwhile.
                    val now = LumoraPrefs.livingArt(activity)
                    val sys = ArtPalette.system(activity)
                    if (now != livingArt || sys !== system) {
                        livingArt = now
                        system = sys
                        resolve(animate = false)
                    }
                }
                Lifecycle.Event.ON_DESTROY -> {
                    destroyed = true
                    animator?.cancel()
                    animator = null
                    listeners.clear()
                    entries.clear()
                    hosts.remove(activity)
                }
                else -> Unit
            }
        })
    }

    /**
     * [owner] shows [p] (null: the system palette) at [priority]. Replaces what [owner] showed
     * before. [animate] false: the change snaps.
     */
    fun show(p: ArtPalette?, owner: Any, animate: Boolean = true, priority: Int = 0) {
        if (destroyed) return
        entries.removeAll { it.owner === owner || (owner !== Restored && it.owner === Restored) }
        entries += Entry(owner, p, priority, ++seq)
        resolve(animate)
    }

    /** [owner] no longer shows anything; the next owner in line (or the system palette) takes over. */
    fun clear(owner: Any) {
        if (destroyed) return
        if (entries.removeAll { it.owner === owner }) resolve(animate = true)
    }

    fun addListener(l: (Frame) -> Unit) {
        if (!listeners.contains(l)) listeners += l
    }

    fun removeListener(l: (Frame) -> Unit) {
        listeners.remove(l)
    }

    /** The colours on screen now (mid-fade: the blend). */
    fun frame(): Frame = current

    /** Keeps the shown palette's key (call from onSaveInstanceState). */
    fun save(out: Bundle) {
        val p = state.value
        if (p.source != ArtPalette.Source.SYSTEM) out.putString(STATE_KEY, p.key)
    }

    /** Shows the saved palette again at once when PaletteStore still knows it (call from onCreate). */
    fun restore(saved: Bundle?) {
        val key = saved?.getString(STATE_KEY) ?: return
        val p = PaletteStore.cached(key) ?: return
        if (entries.isNotEmpty()) return
        show(p, Restored, animate = false, priority = -1)
    }

    private fun winner(): Entry? {
        var best: Entry? = null
        for (e in entries) {
            val b = best
            if (b == null || e.priority > b.priority || (e.priority == b.priority && e.seq > b.seq)) best = e
        }
        return best
    }

    private fun resolve(animate: Boolean) {
        val target = if (!livingArt) system else AppColour.palette ?: winner()?.palette ?: system
        if (target === state.value && animator == null && current.t >= 1f) return
        val same = target === state.value
        state.value = target
        if (same && animator?.isRunning == true) return
        val snap = !animate || SystemClock.uptimeMillis() < snapUntil || !ValueAnimator.areAnimatorsEnabled() ||
            (current.art == target.art && current.pageDark == target.page(true) && current.pageLight == target.pageLight)
        animator?.cancel()
        animator = null
        if (snap) {
            current = Frame(target.art, target.page(true), target.pageLight, 1f)
            dispatch()
            return
        }
        val fromArt = RolesLab(current.art)
        val fromDark = RolesLab(current.pageDark)
        val fromLight = RolesLab(current.pageLight)
        val toArt = RolesLab(target.art)
        val toDark = RolesLab(target.page(true))
        val toLight = RolesLab(target.pageLight)
        val a = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FADE_MS
            interpolator = Motion.STANDARD
        }
        a.addUpdateListener { va ->
            val t = va.animatedValue as Float
            current = if (t >= 1f) Frame(target.art, target.page(true), target.pageLight, 1f)
            else Frame(fromArt.mix(toArt, t), fromDark.mix(toDark, t), fromLight.mix(toLight, t), t)
            dispatch()
        }
        a.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (animator === animation) animator = null
                if (!cancelled && current.t < 1f) {
                    current = Frame(target.art, target.page(true), target.pageLight, 1f)
                    dispatch()
                }
            }
        })
        animator = a
        a.start()
    }

    private fun dispatch() {
        if (listeners.isEmpty()) return
        val f = current
        for (l in listeners.toTypedArray()) l(f)
    }

    /** A set of roles in OKLab, for per-frame mixing without converting the ends again. */
    private class RolesLab(r: Roles) {
        private val labs = arrayOf(r.deep, r.mid, r.glow, r.ink, r.accent).map { Oklch.toLab(it) }

        /** White or near-black (B.4): switched half way, never blended, so a grey label never shows. */
        private val onAccent = r.onAccent

        fun mix(to: RolesLab, t: Float): Roles {
            fun m(i: Int): Int {
                val a = labs[i]
                val b = to.labs[i]
                return Oklch.labToArgb(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t)
            }
            return Roles(m(0), m(1), m(2), m(3), m(4), if (t < 0.5f) onAccent else to.onAccent)
        }
    }
}
