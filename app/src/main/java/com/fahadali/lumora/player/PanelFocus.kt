package com.fahadali.lumora.player

import android.view.View
import android.view.ViewGroup

/**
 * Remote and keyboard focus around the phone player's own panels (UX Round 3, R3-06): a keyboard on
 * the phone, a Bluetooth remote, DeX. The TV app has its own (tv/RemoteFocus); this is the phone's,
 * and main never imports that one.
 *
 * The panels are Compose (PlayerSheet, ChannelDrawer, through [PanelHost]): their rows are Compose
 * clickables, which take focus only with keys (never in touch mode), and their focus group keeps
 * arrows inside them ([panelFocusTrap]). What this adds on the View side: while a panel is open the
 * rest of the player takes no focus ([trap]), and when it closes focus goes back to what opened it
 * ([focus]).
 */
object PanelFocus {

    /**
     * Keeps focus inside [keep] (an open panel over the player): every other child of [host] stops
     * taking focus (its descendants blocked, itself not focusable) until the returned function runs.
     * Running it twice does nothing the second time.
     */
    fun trap(host: ViewGroup, vararg keep: View): () -> Unit {
        val groups = ArrayList<Pair<ViewGroup, Int>>()
        val views = ArrayList<Pair<View, Int>>()
        for (i in 0 until host.childCount) {
            val c = host.getChildAt(i)
            if (keep.any { it === c }) continue
            if (c is ViewGroup) {
                groups += c to c.descendantFocusability
                c.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            if (c.isFocusable) {
                views += c to c.focusable
                c.focusable = View.NOT_FOCUSABLE
            }
        }
        var released = false
        return {
            if (!released) {
                released = true
                groups.forEach { (g, f) -> g.descendantFocusability = f }
                views.forEach { (v, f) -> v.focusable = f }
            }
        }
    }

    /**
     * Focus to [target] once it is laid out, when the panel was used with keys. In touch mode
     * nothing: a focus there shows nothing, and on a field it would bring the keyboard up.
     */
    fun focus(target: View?) {
        val v = target ?: return
        if (v.isInTouchMode) return
        v.post { if (v.isShown && !v.isInTouchMode) v.requestFocus() }
    }
}
