package com.fahadali.lumora.tv

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.content.edit
import androidx.preference.PreferenceManager

/**
 * The remote's sounds, the same everywhere (the owner, 2026-12-24: "bottom rows have sound when swiping and top hero
 * doesnt. It should be universal and option in settings to disable it too"). Android plays one only when ANDROID moves the
 * focus: the hero, the bar and every list we steer ourselves were silent. So the views are quiet (the theme's
 * soundEffectsEnabled), every activity's keys come through [key], and the sound is made here: once a press, when the focus
 * moved or something said it did ([moved]). The TV's own switch for system sounds still counts (AudioManager asks it).
 */
object TvSound {
    const val KEY = "tv_sounds"

    fun on(context: Context) = PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY, true)

    fun set(context: Context, on: Boolean) = PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY, on) }

    private var moves = 0

    /** Something moved for this press without the focus changing its view: the hero's cards, the sources' addon. */
    fun moved() {
        moves++
    }

    fun key(act: Activity, event: KeyEvent, handle: () -> Boolean): Boolean {
        // Android clicks by itself when a view is pressed. The theme's switch for it is only read by views made from a
        // layout, not by those made in code (all our cards), so whatever is about to be pressed is told here: with the
        // sounds off OK still clicked, and with them on it clicked twice (the owner's TV, 2026-12-24).
        quiet(act.currentFocus)
        if (event.action != KeyEvent.ACTION_DOWN) return handle()
        val arrow = effectOf(event.keyCode)
        val before = act.currentFocus
        val count = moves
        var used = handle()
        // Android's own move, made here: it can't be told to be quiet.
        if (arrow != null && !used && !act.isFinishing) used = move(act, event.keyCode)
        val sound = when {
            arrow != null -> arrow.takeIf { sounds(before, act.currentFocus, moves != count) }
            event.repeatCount == 0 && isOk(event.keyCode) && before?.isClickable == true -> AudioManager.FX_KEY_CLICK
            else -> null
        }
        if (sound != null && on(act)) act.getSystemService(AudioManager::class.java)?.playSoundEffect(sound)
        return used
    }

    /** [v] is about to be pressed for an arrow (a panel's chips): it moved something, and Android keeps quiet. */
    fun press(v: View) {
        quiet(v)
        moved()
    }

    /** [v] and what it is in: a card may pass the press on to its row. */
    internal fun quiet(v: View?) {
        var at = v
        while (at != null) {
            if (at.isSoundEffectsEnabled) at.isSoundEffectsEnabled = false
            at = at.parent as? View
        }
    }

    /** An arrow sounds when it did something: at an edge it is silent. */
    internal fun sounds(before: Any?, after: Any?, said: Boolean) = said || (after != null && after !== before)

    internal fun effectOf(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> AudioManager.FX_FOCUS_NAVIGATION_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> AudioManager.FX_FOCUS_NAVIGATION_DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> AudioManager.FX_FOCUS_NAVIGATION_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> AudioManager.FX_FOCUS_NAVIGATION_RIGHT
        else -> null
    }

    private fun isOk(code: Int) = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER

    /** What ViewRootImpl does with an arrow nobody took. False: there is nothing that way (or no focus: Android finds one). */
    private fun move(act: Activity, code: Int): Boolean {
        val from = act.currentFocus ?: return false
        val dir = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            else -> View.FOCUS_RIGHT
        }
        val to = from.focusSearch(dir)?.takeIf { it !== from } ?: return false
        val rect = android.graphics.Rect()
        from.getFocusedRect(rect)
        (act.window.decorView as? ViewGroup)?.let {
            it.offsetDescendantRectToMyCoords(from, rect)
            it.offsetRectIntoDescendantCoords(to, rect)
        }
        return to.requestFocus(dir, rect)
    }
}
