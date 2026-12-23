package com.fahadali.lumora.tv

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible

/**
 * A full-height layer over the current screen (sources, menus): the page behind dims, focus stays
 * inside, Back closes it.
 */
class TvOverlay(private val activity: ComponentActivity, val root: FrameLayout) {
    private val content = activity.findViewById<ViewGroup>(android.R.id.content)
    private val blocked = ArrayList<ViewGroup>()
    private var onClose: (() -> Unit)? = null
    /** What Back does (default: close at once). */
    var onBack: (() -> Unit)? = null
    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() { onBack?.invoke() ?: close() }
    }
    var isOpen = false
        private set

    private val hidden = ArrayList<View>()
    /** What had focus when it opened: it gets it back on close (nothing had focus after). */
    private var opener: View? = null

    fun open(onClosed: () -> Unit = {}) {
        onClose = onClosed
        opener = activity.currentFocus
        for (i in 0 until content.childCount) {
            val v = content.getChildAt(i) as? ViewGroup ?: continue
            blocked += v
            Blocks.add(v)
        }
        content.addView(root, FrameLayout.LayoutParams(-1, -1))
        activity.onBackPressedDispatcher.addCallback(activity, back)
        isOpen = true
    }

    /**
     * The layer is opaque and fully shown: stop drawing the screen underneath (on a TV GPU every
     * full-screen layer costs ~10 ms a frame, and the list scrolls over it).
     */
    fun hideBehind() {
        for (i in 0 until content.childCount) {
            val v = content.getChildAt(i)
            if (v === root || !v.isVisible) continue
            v.visibility = View.INVISIBLE
            hidden += v
        }
    }

    fun close(animate: (then: () -> Unit) -> Unit = { it() }) {
        if (!isOpen) return
        isOpen = false
        back.remove()
        hidden.forEach { it.visibility = View.VISIBLE }
        hidden.clear()
        animate {
            blocked.forEach(Blocks::remove)
            blocked.clear()
            // Back where it was (the episode, the card) before the layer (and its focus) goes.
            // Nothing to go back to (it opened over a page still loading, or from the profile picker): the page
            // says where it starts, or the window would take the first thing it finds (Home began on a row).
            val back = opener?.takeIf { it.isAttachedToWindow && it.isShown }?.requestFocus() == true
            (activity as? TvMainActivity)?.let { if (!back || it.wantsPageFocus) it.focusPage() }
            opener = null
            content.removeView(root)
            onClose?.invoke()
        }
    }
}

/**
 * Who keeps the focus out of a view, counted: a layer that opens while another one is still closing (a title played from the
 * voice screen) found the page blocked, took that for how it had been, and left it so for good.
 */
private object Blocks {
    private class Block(val before: Int, var layers: Int)

    private val all = java.util.WeakHashMap<ViewGroup, Block>()

    fun add(v: ViewGroup) {
        all.getOrPut(v) { Block(v.descendantFocusability, 0) }.layers++
        v.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    fun remove(v: ViewGroup) {
        val b = all[v] ?: return
        if (--b.layers > 0) return
        all.remove(v)
        v.descendantFocusability = b.before
    }
}
