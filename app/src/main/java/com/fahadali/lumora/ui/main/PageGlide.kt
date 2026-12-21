package com.fahadali.lumora.ui.main

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import androidx.core.view.OneShotPreDrawListener
import com.fahadali.lumora.ui.common.GlideRules
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The shell's pages side by side (Glide, XGram's, 2026-12-21): under a finger on the bottom bar
 * ([begin], [moveTo], [rest]), and for a tap on a tab, whose page slides in as the old one slides out
 * ([slide]).
 *
 * Only Views move, by their translation (a RenderNode property: nothing is laid out or drawn again
 * per frame). While a finger glides no fragment is shown or hidden: the pages beside the one on
 * screen are the hidden sections' own views, made visible as they were left, and the switch itself
 * happens once, when the glide has settled (MainActivity.select). So a glide over four tabs is one
 * switch, not four, and a page passed over never starts working.
 *
 * Every way out puts the pages at rest: a hidden page never keeps a translationX (CLAUDE.md
 * "Fragments").
 */
internal class PageGlide(private val host: Host) {
    interface Host {
        /** The section [id]'s view, made if it has none yet; null when it can't be now. */
        fun pageOf(id: Int): View?

        /** Something of [id]'s page that floats over it in another window layer (Search's field). */
        fun riderOf(id: Int): View?

        /** [id]'s page is about to be seen beside the one on screen. */
        fun onPeek(id: Int)

        /** Nothing moves any more: only the page on screen is left to see. */
        fun onRest()
    }

    /** A page and what floats over it ([Host.riderOf]): they move as one. */
    class Page(val view: View, val rider: View?) {
        fun moveTo(x: Float) {
            view.translationX = x
            rider?.translationX = x
        }
    }

    // ── Under a finger ──

    private var ids: List<Int> = emptyList()
    private var pages: Array<View?> = emptyArray()
    private var width = 0
    private var rtl = false

    /** The pages follow a finger now. */
    val isActive: Boolean get() = ids.isNotEmpty()

    /** The pages of [ids] (the bar's tabs, in order) from [at], the one on screen. False: it can't move. */
    fun begin(ids: List<Int>, at: Int): Boolean {
        rest()
        val page = ids.getOrNull(at)?.let(host::pageOf) ?: return false
        val w = (page.parent as? View)?.width ?: 0
        if (w <= 0) return false
        width = w
        rtl = page.layoutDirection == View.LAYOUT_DIRECTION_RTL
        this.ids = ids
        pages = arrayOfNulls(ids.size)
        pages[at] = page
        return true
    }

    /** The selection is at [place] (in tabs, from the first): the pages around it stand there. */
    fun moveTo(place: Float) {
        if (!isActive) return
        val lo = floor(place).toInt()
        val hi = ceil(place).toInt()
        for (i in ids.indices) {
            if (i == lo || i == hi) {
                val v = pages[i] ?: host.pageOf(ids[i])?.also {
                    pages[i] = it
                    host.onPeek(ids[i])
                } ?: continue
                if (v.visibility != View.VISIBLE) v.visibility = View.VISIBLE
                val x = GlideRules.pageOffset(place, i, width, rtl)
                v.translationX = x
                host.riderOf(ids[i])?.translationX = x
            } else {
                val v = pages[i] ?: continue
                if (v.visibility == View.VISIBLE) v.visibility = View.INVISIBLE
                // Passed over: the rider with it.
                host.riderOf(ids[i])?.translationX = GlideRules.pageOffset(place, i, width, rtl)
            }
        }
    }

    /**
     * The glide is over on the tab at [on]: its page in place, every other one out of sight. Kept
     * INVISIBLE, not GONE: laid out, so the next glide shows them without a layout.
     */
    fun rest(on: Int = -1) {
        if (!isActive) return
        rested(on)
    }

    /** [rest] on the page [id] itself: the glide is dropped, and the page on screen stays on screen. */
    fun restOn(id: Int) {
        if (isActive) rested(ids.indexOf(id))
    }

    private fun rested(on: Int) {
        for (i in ids.indices) {
            host.riderOf(ids[i])?.translationX = 0f
            val v = pages[i] ?: continue
            v.translationX = 0f
            v.visibility = if (i == on) View.VISIBLE else View.INVISIBLE
        }
        ids = emptyList()
        pages = emptyArray()
        host.onRest()
    }

    // ── A tap ──

    private var slide: ValueAnimator? = null
    private var waiting: OneShotPreDrawListener? = null
    private var leaving: Page? = null
    private var coming: Page? = null

    /**
     * The page left stays on screen until it has slid out. The switch hid it with a 0 ms animator
     * (page_none), and the fragment library makes a hidden page GONE when that animator ENDS: a frame
     * after [slide] had shown it, so it slid out blank.
     */
    private val keepSeen = ViewTreeObserver.OnPreDrawListener {
        leaving?.view?.let { if (it.visibility != View.VISIBLE) it.visibility = View.VISIBLE }
        true
    }

    /** A tap's slide is under way, or waiting for its page's first frame. */
    val isSliding: Boolean get() = leaving != null

    /**
     * [to] slides in from its side ([forward]: from the end) as [from], the page left, slides out:
     * side by side, one page's width. [from] was hidden by the switch a moment ago; it is only seen
     * out ([startX]: where it stood, if it was itself still sliding in). It starts on [to]'s first
     * drawn frame ([SectionMotion.whenDrawn]), if [still] holds then. With no motion ([isSliding] stays false) the pages are simply where they are.
     */
    fun slide(from: Page, to: Page, startX: Float, forward: Boolean, still: () -> Boolean) {
        stop()
        val w = (to.view.parent as? View)?.width ?: 0
        if (w <= 0 || from.view === to.view || !SectionMotion.animates(to.view)) return
        val side = (if (forward) 1f else -1f) * (if (to.view.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f) * w
        leaving = from
        coming = to
        from.view.visibility = View.VISIBLE
        from.view.viewTreeObserver.addOnPreDrawListener(keepSeen)
        place(from, to, startX, side)
        waiting = SectionMotion.whenDrawn(to.view, still = { leaving === from && still() }) {
            waiting = null
            val a = ValueAnimator.ofFloat(0f, 1f)
            a.duration = SLIDE_MS
            a.interpolator = LinearInterpolator()
            a.addUpdateListener { va ->
                val t = SLIDE.getInterpolation(va.animatedFraction)
                place(from, to, startX + (-side - startX) * t, side)
            }
            a.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (slide === animation) stop()
                }
            })
            slide = a
            a.start()
        }
    }

    private fun place(from: Page, to: Page, x: Float, side: Float) {
        from.moveTo(x)
        to.moveTo(x + side)
    }

    /** Ends a tap's slide at once: the new page in place, the old one out of sight. */
    fun stop() {
        waiting?.removeListener()
        waiting = null
        val a = slide
        slide = null
        a?.cancel()
        val left = leaving ?: return
        left.view.viewTreeObserver.removeOnPreDrawListener(keepSeen)
        left.moveTo(0f)
        left.view.visibility = View.GONE
        coming?.moveTo(0f)
        leaving = null
        coming = null
        host.onRest()
    }

    private companion object {
        /** A page's whole width, with no overshoot (it would show the window behind the page). */
        const val SLIDE_MS = 420L
        val SLIDE = SpringInterpolator(damping = 1f, stiffness = 420f, durationMs = SLIDE_MS)
    }
}
