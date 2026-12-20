package com.fahadali.lumora.screens

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * A remote for the TV renders ([TvScreens]): real KeyEvents (a D-pad's source, real down times and
 * repeat counts) into an activity or the topmost window, and focus read back through Compose
 * semantics (ViewRootForTest.semanticsOwner) and the View tree.
 *
 * Keys go through Activity.dispatchKeyEvent, so the activities' own key handling runs first (the
 * held D-pad pacing, the rail routing). An arrow nobody consumed then does what ViewRootImpl does on
 * the TV (focusSearch, requestFocus, dispatchUnhandledMove): View lists move focus as on the device.
 * Compose moves its own focus inside dispatchKeyEvent.
 *
 * Time: the main looper's clock (SystemClock) moves only when the remote or Screens.settle moves it,
 * so a [hold] is exactly as fast as asked, and the 85 ms pacing (Details 95) and TvPlayerRules'
 * scrub acceleration see real gaps between repeats.
 */
object TvRemote {
    /** A TV remote's D-pad: a keyboard-class device with a D-pad. */
    const val SOURCE = InputDevice.SOURCE_DPAD or InputDevice.SOURCE_KEYBOARD

    /** Frames let run after a key (Compose's focus move, a bring-into-view, a glow). */
    const val SETTLE_MS = 250L

    /** A remote's first repeat comes after the key-repeat timeout (ViewConfiguration: 400 ms)... */
    const val FIRST_REPEAT_MS = 400L

    /** ...then one every key-repeat delay (50 ms). */
    const val REPEAT_EVERY_MS = 50L

    // ── Keys into an activity ──

    /** One press of [keyCode] (DOWN, a frame, UP) into [a]; true if the DOWN was handled. */
    fun press(a: Activity, keyCode: Int, settleMs: Long = SETTLE_MS): Boolean =
        pressInto({ e -> sendTo(a, e) }, keyCode, settleMs)

    /** OK (D-pad centre): open / play. */
    fun ok(a: Activity, settleMs: Long = SETTLE_MS) = press(a, KeyEvent.KEYCODE_DPAD_CENTER, settleMs)

    /**
     * Back, as an API 30 / 31 TV delivers it: the key through the activity (its views and Compose
     * see it), then, if nothing took it, the activity's onBackPressedDispatcher (where API 36 sends a
     * Back that Activity.onKeyUp no longer turns into onBackPressed).
     */
    fun back(a: Activity, settleMs: Long = SETTLE_MS) {
        backInto(a, { e -> sendTo(a, e) }, a)
        Screens.settleCompose(settleMs)
    }

    /** What one [hold] did: each event sent and whether it was consumed. */
    data class Hold(val keyCode: Int, val times: List<Long>, val repeats: List<Int>, val handled: List<Boolean>)

    /**
     * [keyCode] held: a DOWN, [repeats] repeated DOWNs (repeatCount 1, 2, ...; the first carries
     * FLAG_LONG_PRESS as the system sets it) the first after [firstMs] and then every [everyMs] of the
     * main looper's clock (frames run in between, as on the TV), then the UP.
     */
    fun hold(
        a: Activity,
        keyCode: Int,
        repeats: Int,
        everyMs: Long = REPEAT_EVERY_MS,
        firstMs: Long = FIRST_REPEAT_MS,
        settleMs: Long = SETTLE_MS,
    ): Hold = holdInto({ e -> sendTo(a, e) }, keyCode, repeats, everyMs, firstMs, settleMs)

    /** OK held for about [ms] (repeats every 50 ms after the first 400): the hold-OK menus. */
    fun holdOk(a: Activity, ms: Long = 800, settleMs: Long = SETTLE_MS): Hold {
        val repeats = 1 + ((ms - FIRST_REPEAT_MS).coerceAtLeast(0) / REPEAT_EVERY_MS).toInt()
        return hold(a, KeyEvent.KEYCODE_DPAD_CENTER, repeats, REPEAT_EVERY_MS, FIRST_REPEAT_MS, settleMs)
    }

    // ── Keys into the topmost window (a dialog, a popup, M3eDialogFragment's window) ──

    /** [press] into the topmost window (its decor: the dialog's own key handling first). */
    fun pressTop(keyCode: Int, settleMs: Long = SETTLE_MS): Boolean {
        val root = topRoot() ?: error("no window")
        return if (keyCode == KeyEvent.KEYCODE_BACK) {
            backInto(root.context, { e -> sendToRoot(root, e) }, callbackOf(root))
            Screens.settleCompose(settleMs)
            true
        } else {
            pressInto({ e -> sendToRoot(root, e) }, keyCode, settleMs)
        }
    }

    /** [hold] into the topmost window. */
    fun holdTop(keyCode: Int, repeats: Int, everyMs: Long = REPEAT_EVERY_MS, firstMs: Long = FIRST_REPEAT_MS, settleMs: Long = SETTLE_MS): Hold {
        val root = topRoot() ?: error("no window")
        return holdInto({ e -> sendToRoot(root, e) }, keyCode, repeats, everyMs, firstMs, settleMs)
    }

    // ── Focus ──

    /**
     * What has focus in [a]'s windows, the topmost window first:
     * - a Compose node (SemanticsProperties.Focused): its testTag; untagged, "compose:<its text or
     *   content description>"; failing that "in:<the nearest ancestor's testTag>", else "compose:#<id>";
     * - a View: "view:<id name>" or "view:<class>" (a ComposeView with no focused node inside reads
     *   "view:AndroidComposeView").
     * Null when nothing has focus.
     */
    fun focusedTag(a: Activity): String? = windowsOf(a).asReversed().firstNotNullOfOrNull(::focusedIn)

    /** [focusedTag] of the topmost window only (a dialog over the page). */
    fun focusedTagTop(): String? = topRoot()?.let(::focusedIn)

    /** [focusedTag] of one window ([root]: an activity's decorView, a root from [windowRoots]). */
    fun focusedTagIn(root: View): String? = focusedIn(root)

    /** The focused thing's bounds in its window (px), or null. */
    fun focusedBounds(a: Activity): Rect? {
        for (root in windowsOf(a).asReversed()) {
            focusedNode(root)?.let { (_, node) -> return node.boundsInWindow.toRect() }
            root.findFocus()?.let { v ->
                val at = IntArray(2).also { v.getLocationInWindow(it) }
                return Rect(at[0], at[1], at[0] + v.width, at[1] + v.height)
            }
        }
        return null
    }

    fun assertFocused(a: Activity, tag: String) = assertEquals("focus", tag, focusedTag(a))

    /**
     * Nothing under [root] can take focus: no focusable Compose node (one with a Focused state) and
     * no shown, focusable View outside Compose (subtrees that block their descendants are skipped).
     */
    fun assertNoFocusable(root: View) {
        val found = ArrayList<String>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
                    .filter { it.config.getOrNull(SemanticsProperties.Focused) != null }
                    .forEach { found += labelOf(it) }
                return
            }
            if (v !is AbstractComposeView && v.isFocusable) found += viewTag(v)
            if (v is ViewGroup && v.descendantFocusability != ViewGroup.FOCUS_BLOCK_DESCENDANTS) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(root)
        assertTrue("focusable under ${viewTag(root)}: $found", found.isEmpty())
    }

    /**
     * The scroll position of the node tagged [tag] (its Horizontal / VerticalScrollAxisRange value:
     * px for a scroll modifier, an estimate for a lazy list), or null without one.
     */
    fun scrollOffset(a: Activity, tag: String): Float? {
        val node = nodes(a).firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag } ?: return null
        node.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)?.let { return it.value() }
        node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { return it.value() }
        return null
    }

    /** The bounds (px, in its window) of the node tagged [tag], or null. */
    fun boundsOf(a: Activity, tag: String): Rect? =
        nodes(a).firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }?.boundsInWindow?.toRect()

    /** Every Compose semantics node (unmerged) in [a]'s windows. */
    fun nodes(a: Activity): List<SemanticsNode> = windowsOf(a).flatMap { root ->
        composeRoots(root).flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }
    }

    // ── Inside ──

    private fun pressInto(send: (KeyEvent) -> Boolean, keyCode: Int, settleMs: Long): Boolean {
        val down = SystemClock.uptimeMillis()
        val handled = send(key(KeyEvent.ACTION_DOWN, keyCode, down, down))
        // A real press lasts a frame or more.
        advance(16)
        send(key(KeyEvent.ACTION_UP, keyCode, down, SystemClock.uptimeMillis()))
        Screens.settleCompose(settleMs)
        return handled
    }

    private fun holdInto(send: (KeyEvent) -> Boolean, keyCode: Int, repeats: Int, everyMs: Long, firstMs: Long, settleMs: Long): Hold {
        val times = ArrayList<Long>()
        val counts = ArrayList<Int>()
        val handled = ArrayList<Boolean>()
        val down = SystemClock.uptimeMillis()
        fun fire(e: KeyEvent) {
            times += e.eventTime
            counts += e.repeatCount
            handled += send(e)
        }
        fire(key(KeyEvent.ACTION_DOWN, keyCode, down, down))
        for (i in 1..repeats) {
            advance(if (i == 1) firstMs else everyMs)
            val flags = if (i == 1) KeyEvent.FLAG_LONG_PRESS else 0
            fire(key(KeyEvent.ACTION_DOWN, keyCode, down, SystemClock.uptimeMillis(), repeat = i, flags = flags))
        }
        advance(everyMs.coerceAtMost(50))
        send(key(KeyEvent.ACTION_UP, keyCode, down, SystemClock.uptimeMillis()))
        Screens.settleCompose(settleMs)
        return Hold(keyCode, times, counts, handled)
    }

    /** Back: the key, then the window's back dispatcher if nothing consumed it (see [back]). */
    private fun backInto(context: Context, send: (KeyEvent) -> Boolean, owner: Any?) {
        val down = SystemClock.uptimeMillis()
        send(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, down, down))
        advance(16)
        val up = key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, down, SystemClock.uptimeMillis())
        // Taken on the way up (a popup, a view, Activity.onKeyUp where it still calls onBackPressed).
        if (send(up)) return
        // The UP is tracking only when the window's own onKeyDown started tracking the DOWN: a view
        // or a composable that consumed the DOWN keeps the Back for itself, as on the TV.
        if (!up.isTracking) return
        when (owner) {
            is OnBackPressedDispatcherOwner -> owner.onBackPressedDispatcher.onBackPressed()
            is Dialog -> @Suppress("DEPRECATION") owner.onBackPressed()
            is Activity -> @Suppress("DEPRECATION") owner.onBackPressed()
            else -> (context.activity() as? OnBackPressedDispatcherOwner)?.onBackPressedDispatcher?.onBackPressed()
        }
    }

    private fun key(action: Int, code: Int, down: Long, at: Long, repeat: Int = 0, flags: Int = 0) =
        KeyEvent(down, at, action, code, repeat, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags or KeyEvent.FLAG_FROM_SYSTEM, SOURCE)

    /** Moves the main looper's clock (SystemClock) by [ms], running what falls due (frames too). */
    private fun advance(ms: Long) {
        if (ms > 0) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    }

    private fun sendTo(a: Activity, e: KeyEvent): Boolean {
        if (a.dispatchKeyEvent(e)) return true
        return e.action == KeyEvent.ACTION_DOWN && focusNavigation(a.window.decorView, e)
    }

    private fun sendToRoot(root: View, e: KeyEvent): Boolean {
        if (root.dispatchKeyEvent(e)) return true
        return e.action == KeyEvent.ACTION_DOWN && focusNavigation(root, e)
    }

    /** ViewRootImpl's performFocusNavigation, for an arrow (or Tab) nobody consumed. */
    private fun focusNavigation(root: View, e: KeyEvent): Boolean {
        val dir = when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            KeyEvent.KEYCODE_TAB -> if (e.isShiftPressed) View.FOCUS_BACKWARD else View.FOCUS_FORWARD
            else -> return false
        }
        val focused = root.findFocus() ?: return root.restoreDefaultFocus()
        val next = focused.focusSearch(dir)
        if (next != null && next !== focused) {
            val rect = Rect()
            focused.getFocusedRect(rect)
            if (root is ViewGroup) {
                root.offsetDescendantRectToMyCoords(focused, rect)
                root.offsetRectIntoDescendantCoords(next, rect)
            }
            if (next.requestFocus(dir, rect)) return true
        }
        return root.dispatchUnhandledMove(focused, dir)
    }

    /** Every window root of the process, bottom to top (WindowManagerGlobal's order). */
    fun windowRoots(): List<View> {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
        return names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? View }
            .filter { it.isAttachedToWindow && it.width > 0 && it.height > 0 }
    }

    private fun topRoot(): View? = windowRoots().lastOrNull()

    /** [a]'s windows (its own and the dialogs / popups made from it), bottom to top. */
    private fun windowsOf(a: Activity): List<View> {
        val all = windowRoots()
        // An activity's decor has a DecorContext (the app's): it is matched by identity; a dialog's
        // decor and a popup's root carry the activity's context (or their first child does).
        val mine = all.filter { root ->
            root === a.window.decorView || root.context.activity() === a ||
                ((root as? ViewGroup)?.getChildAt(0)?.context?.activity() === a)
        }
        return mine.ifEmpty { listOf(a.window.decorView) }
    }

    /** The Window.Callback of a decor root (a Dialog, an Activity), or null (a popup). */
    private fun callbackOf(root: View): Any? = runCatching {
        var c: Class<*>? = root.javaClass
        while (c != null) {
            val f = runCatching { c.getDeclaredField("mWindow") }.getOrNull()
            if (f != null) {
                f.isAccessible = true
                return@runCatching (f.get(root) as? Window)?.callback
            }
            c = c.superclass
        }
        null
    }.getOrNull()

    private fun composeRoots(root: View): List<ViewRootForTest> {
        val out = ArrayList<ViewRootForTest>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) out += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    /** The focused Compose node under [root] (preferring a Compose view that holds View focus). */
    private fun focusedNode(root: View): Pair<ViewRootForTest, SemanticsNode>? {
        val hits = composeRoots(root).mapNotNull { r ->
            r.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
                .firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }
                ?.let { r to it }
        }
        return hits.firstOrNull { it.first.view.hasFocus() } ?: hits.firstOrNull()
    }

    private fun focusedIn(root: View): String? {
        focusedNode(root)?.let { (_, node) -> return labelOf(node) }
        return root.findFocus()?.let(::viewTag)
    }

    private fun labelOf(node: SemanticsNode): String {
        node.config.getOrNull(SemanticsProperties.TestTag)?.let { return it }
        textUnder(node)?.let { return "compose:$it" }
        var p = node.parent
        while (p != null) {
            p.config.getOrNull(SemanticsProperties.TestTag)?.let { return "in:$it" }
            p = p.parent
        }
        return "compose:#${node.id}"
    }

    private fun textUnder(node: SemanticsNode): String? {
        node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }?.takeIf { it.isNotBlank() }?.let { return it }
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")?.takeIf { it.isNotBlank() }?.let { return it }
        for (child in node.children) textUnder(child)?.let { return it }
        return null
    }

    private fun viewTag(v: View): String {
        val id = if (v.id != View.NO_ID) runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull() else null
        return "view:" + (id ?: v.javaClass.simpleName)
    }

    private fun Context.activity(): Activity? {
        var c: Context? = this
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }

    private fun androidx.compose.ui.geometry.Rect.toRect() = Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())
}
