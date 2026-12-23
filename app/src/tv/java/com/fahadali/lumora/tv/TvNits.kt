package com.fahadali.lumora.tv

import android.app.Activity
import android.app.Application
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Debug builds only: says in the log what an eye would catch (2026-12-23, the owner: "a lot of that kinda stuff i have noticed"). After each
 * move of the focus: is what is lit cut by something around it, or by the edge of the screen; is a word cut, or off the middle of its
 * pill. `adb logcat -s Lumora-Nit`, or `apksim log`. Each finding once.
 */
internal object TvNits : Application.ActivityLifecycleCallbacks {
    private const val TAG = "Lumora-Nit"
    private const val SETTLE_MS = 450L
    private val said = HashSet<String>()
    private var on = false

    fun watch(app: Application) {
        if (on) return
        on = true
        app.registerActivityLifecycleCallbacks(this)
    }

    /** [a]'s window, from now on. */
    fun look(a: Activity) {
        val root = a.window.decorView as ViewGroup
        root.viewTreeObserver.addOnGlobalFocusChangeListener { _, now ->
            root.postDelayed({
                if (now != null && now.isFocused && now.isShown) lit(a, root, now)
                words(a, root)
            }, SETTLE_MS)
        }
    }

    private fun lit(a: Activity, root: ViewGroup, v: View) {
        val reach = if (TvHalo.level(v) > 0.5f) TvHalo.reach(v) * 0.85f else 0f
        val w = v.width * v.scaleX
        val h = v.height * v.scaleY
        // In the parent's pixels.
        val box = RectF(v.left + v.translationX + (v.width - w) / 2f - reach, v.top + v.translationY + (v.height - h) / 2f - reach, 0f, 0f)
        box.right = box.left + w + 2 * reach
        box.bottom = box.top + h + 2 * reach
        var child: View = v
        var p = v.parent as? ViewGroup
        while (p != null) {
            if (p.clipToPadding && p.paddingLeft + p.paddingTop + p.paddingRight + p.paddingBottom > 0)
                cut(a, v, p, "padding", box, Rect(p.scrollX + p.paddingLeft, p.scrollY + p.paddingTop, p.scrollX + p.width - p.paddingRight, p.scrollY + p.height - p.paddingBottom))
            if (child !== v && p.clipChildren) cut(a, v, child, "bounds", RectF(box), Rect(child.left, child.top, child.right, child.bottom))
            if (p === root) break
            if (p.clipToOutline) cut(a, v, p, "outline", box, Rect(p.scrollX, p.scrollY, p.scrollX + p.width, p.scrollY + p.height))
            box.offset(p.left + p.translationX - p.scrollX, p.top + p.translationY - p.scrollY)
            child = p
            p = p.parent as? ViewGroup
        }
        cut(a, v, root, "screen", box, Rect(0, 0, root.width, root.height))
    }

    private fun cut(a: Activity, v: View, by: View, how: String, box: RectF, room: Rect) {
        val slack = v.dp(3)
        val sides = listOf("left" to room.left - box.left, "top" to room.top - box.top, "right" to box.right - room.right, "bottom" to box.bottom - room.bottom).filter { it.second > slack }
        if (sides.isEmpty()) return
        say(a, "cut|${name(v)}|${sides.map { it.first }}|${name(by)}", "CUT ${sides.joinToString { "${it.first} ${it.second.toInt()}px" }}: ${name(v)} by the $how of ${name(by)}")
    }

    private fun words(a: Activity, v: View) {
        if (!v.isShown) return
        if (v is TextView && v.text.isNotEmpty() && v.width > 0) v.layout?.let { l ->
            val room = v.height - v.totalPaddingTop - v.totalPaddingBottom
            if (v !is android.widget.EditText && l.height - room > v.dp(2)) say(a, "short|${name(v)}", "WORDS CUT ${l.height - room}px: ${name(v)}")
            if (v.background != null && l.lineCount == 1 && v.gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.CENTER_VERTICAL) {
                val caps = Rect().also { v.paint.getTextBounds("H", 0, 1, it) }
                val off = v.totalPaddingTop + l.getLineBaseline(0) + caps.exactCenterY() - v.height / 2f
                if (kotlin.math.abs(off) > v.dp(1.6f)) say(a, "off|${v.textSize}|${v.height}", "OFF THE MIDDLE by ${"%.1f".format(off)}px of ${v.height}: ${name(v)}")
            }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) words(a, v.getChildAt(i))
    }

    private fun name(v: View): String {
        val id = runCatching { if (v.id > 0) "#" + v.resources.getResourceEntryName(v.id) else "" }.getOrDefault("")
        val text = (v as? TextView)?.text?.take(28) ?: v.contentDescription?.take(28) ?: ""
        return v.javaClass.simpleName.ifEmpty { v.javaClass.name.substringAfterLast('.') } + id + (if (text.isNotEmpty()) "\"$text\"" else "")
    }

    private fun say(a: Activity, key: String, line: String) {
        if (said.add(key)) Log.w(TAG, "${a.javaClass.simpleName}: $line")
    }

    override fun onActivityCreated(a: Activity, b: Bundle?) = look(a)
    override fun onActivityStarted(a: Activity) = Unit
    override fun onActivityResumed(a: Activity) = Unit
    override fun onActivityPaused(a: Activity) = Unit
    override fun onActivityStopped(a: Activity) = Unit
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
    override fun onActivityDestroyed(a: Activity) = Unit
}
