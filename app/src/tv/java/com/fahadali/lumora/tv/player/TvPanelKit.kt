package com.fahadali.lumora.tv.player

import com.fahadali.lumora.tv.TvColors
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fahadali.lumora.data.Lang
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.ui.common.Motion
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sign

/**
 * The panels' rules, kept free of views so they are unit-tested (TvPanelRulesTest): the live
 * Sources list's order, the addon subtitles' language groups, the sync steps, and a channel's
 * now / next from its guide.
 */
object TvPanelRules {

    // ── Sources in the player (T48) ──

    /**
     * The order of a list that fills in while the user is on it: rows already shown ABOVE the
     * focused one keep their order (those still there), the focused one follows them, everything
     * else comes after in [incoming]'s order. A better source arriving never moves the rows under
     * the remote. Nothing focused (or the focused row gone): [incoming] as it is. Keys are unique
     * (the first of a repeated key wins).
     */
    fun liveOrder(shown: List<String>, focused: String?, incoming: List<String>): List<String> {
        val wanted = LinkedHashSet(incoming)
        val at = if (focused == null || focused !in wanted) -1 else shown.indexOf(focused)
        if (at < 0) return wanted.toList()
        val out = LinkedHashSet<String>()
        for (i in 0 until at) shown[i].takeIf { it in wanted }?.let(out::add)
        out += focused!!
        out += wanted
        return out.toList()
    }

    // ── Addon subtitles (T45) ──

    /** One language's files; [language] is "" for files without one (they come last). */
    data class LangGroup<T>(val language: String, val items: List<T>)

    /**
     * [items] grouped by language (any code style: "en", "eng" and "en-US" are one group, the first
     * code seen names it), [want]'s group first, then by [name]; the files without a language
     * last. Each group keeps its files in the order given.
     */
    fun <T> byLanguage(items: List<T>, want: String?, language: (T) -> String?, name: (String) -> String): List<LangGroup<T>> {
        val groups = ArrayList<Pair<String, MutableList<T>>>()
        val unknown = ArrayList<T>()
        for (item in items) {
            val code = language(item)?.trim().orEmpty()
            if (code.isEmpty() || code.equals("und", ignoreCase = true)) {
                unknown += item
                continue
            }
            val g = groups.firstOrNull { (c, _) -> c.equals(code, ignoreCase = true) || Lang.same(c, code) }
            if (g != null) g.second += item else groups += code to mutableListOf(item)
        }
        val (mine, rest) = groups.partition { Lang.same(it.first, want) }
        val ordered = mine + rest.sortedBy { name(it.first).lowercase(Locale.ROOT) }
        return ordered.map { LangGroup(it.first, it.second.toList()) } +
            (if (unknown.isEmpty()) emptyList() else listOf(LangGroup("", unknown.toList())))
    }

    // ── Subtitle sync (T47) ──

    const val SYNC_STEP_MS = 250L
    const val SYNC_FAST_STEP_MS = 1_000L
    /** Held this long, a press moves whole seconds. */
    const val SYNC_FAST_AFTER_MS = 1_000L
    /** Held: one step per this long (the remote repeats every ~50 ms). */
    const val SYNC_REPEAT_MS = 200L
    const val SYNC_MAX_MS = 60_000L
    /** A new offset is applied this long after the last change (each one reloads the stream). */
    const val SYNC_SETTLE_MS = 400L

    /**
     * [delayMs] moved one step in [direction] (its sign): 0.25 s, or once the key has been held
     * [SYNC_FAST_AFTER_MS], to the next whole second that way (+0.25 s -> +1 s -> +2 s). Kept
     * within ±[SYNC_MAX_MS].
     */
    fun nudge(delayMs: Long, direction: Int, heldMs: Long): Long {
        val dir = direction.sign
        val next = when {
            dir == 0 -> delayMs
            heldMs < SYNC_FAST_AFTER_MS -> delayMs + dir * SYNC_STEP_MS
            else -> {
                val r = delayMs.mod(SYNC_FAST_STEP_MS)
                when {
                    r == 0L -> delayMs + dir * SYNC_FAST_STEP_MS
                    dir > 0 -> delayMs - r + SYNC_FAST_STEP_MS
                    else -> delayMs - r
                }
            }
        }
        return next.coerceIn(-SYNC_MAX_MS, SYNC_MAX_MS)
    }

    /** "+1.25 s", "+1.5 s", "−0.5 s", "+3.0 s", "0.0 s" (a real minus sign; Western digits). */
    fun delayLabel(ms: Long): String {
        if (ms == 0L) return "0.0 s"
        val a = abs(ms)
        val milli = a % 1000
        val frac = when {
            milli == 0L -> "0"
            milli % 100 == 0L -> (milli / 100).toString()
            milli % 10 == 0L -> (milli / 10).toString().padStart(2, '0')
            else -> milli.toString().padStart(3, '0')
        }
        return (if (ms > 0) "+" else "−") + (a / 1000) + "." + frac + " s"
    }

    /**
     * Held OK on a sync pill: which key events move the delay. The press itself always does
     * (held 0 ms); a repeat does once [SYNC_REPEAT_MS] has passed since the last move, with how long
     * the key has been held (for [nudge]'s whole seconds); a repeat too soon is skipped (null).
     */
    class SyncPress {
        private var last = Long.MIN_VALUE

        fun accept(downTime: Long, eventTime: Long, repeatCount: Int): Long? {
            if (repeatCount == 0) {
                last = eventTime
                return 0L
            }
            if (last != Long.MIN_VALUE && eventTime - last < SYNC_REPEAT_MS) return null
            last = eventTime
            return (eventTime - downTime).coerceAtLeast(0L)
        }
    }

    // ── A channel's guide (T49) ──

    /**
     * What is on at [nowMs] and what comes next, from a channel's programmes in any order: "now"
     * is the latest-starting one running at [nowMs] (guides overlap by a minute at times); "next"
     * the first to start after it, or, in a gap with nothing on, the first still to start. Ended and
     * empty (end <= start) programmes are ignored.
     */
    fun nowNext(programmes: List<ProgrammeEntity>, nowMs: Long): Pair<ProgrammeEntity?, ProgrammeEntity?> {
        val ahead = programmes.filter { it.endMs > it.startMs && it.endMs > nowMs }.sortedBy { it.startMs }
        val now = ahead.lastOrNull { it.startMs <= nowMs }
        val next = if (now != null) ahead.firstOrNull { it !== now && it.startMs > now.startMs }
        else ahead.firstOrNull { it.startMs > nowMs }
        return now to next
    }

    /** How far through [p] [nowMs] is (0..1). */
    fun progress(p: ProgrammeEntity, nowMs: Long): Float =
        if (p.endMs <= p.startMs) 0f else ((nowMs - p.startMs).toFloat() / (p.endMs - p.startMs)).coerceIn(0f, 1f)
}

/**
 * Plumbing shared by R3-10's panels (TvTracksPanel, TvPlayerSheet's live list, TvChannelDrawer's
 * two panes): keys, Back, the slides, lists that keep a row of context around focus.
 */
internal object TvPanelKit {
    /** Translation-only slides (CLAUDE.md polish bar: 200-250 ms, decelerating in). */
    const val SLIDE_IN_MS = 220L
    const val SLIDE_OUT_MS = 180L
    /** Held D-pad in a list: one move per this long (TvMainActivity's pace). */
    const val REPEAT_MS = 85L
    /** Text on a focused (white) row. */
    val DARK: Int get() = TvColors.ON_FOCUS
    const val DARK_2 = 0xB3111114.toInt()

    /**
     * Sets [v]'s background to [d] and keeps its padding: a drawable with insets (the lit row) would
     * replace the padding with its own, and the row's text jumped to the highlight's edge.
     */
    fun setBackgroundKeepPadding(v: android.view.View, d: android.graphics.drawable.Drawable?) {
        if (v.background === d) return
        val l = v.paddingLeft; val t = v.paddingTop; val r = v.paddingRight; val b = v.paddingBottom
        v.background = d
        v.setPadding(l, t, r, b)
    }

    /** A panel row's focused background: white, rounded, inset [insetV] top and bottom. */
    fun litRow(ctx: android.content.Context, radiusDp: Int, insetV: Int): android.graphics.drawable.InsetDrawable =
        android.graphics.drawable.InsetDrawable(android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = ctx.dp(radiusDp).toFloat()
            setColor(TvColors.FOCUS_FILL)
        }, 0, insetV, 0, insetV)

    fun isOk(code: Int) = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
        code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A

    fun isArrow(code: Int) = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN ||
        code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT

    /** [v] is [parent] or inside it. */
    fun inside(v: View?, parent: View): Boolean {
        var p: Any? = v
        while (p is View) {
            if (p === parent) return true
            p = p.parent
        }
        return false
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
     * Back for an open panel: re-added on every [arm], so the panel opened last is asked first
     * (OnBackPressedDispatcher asks the newest callback first, before the player's own).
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

    private fun outside(v: View, fromStart: Boolean, fallbackWidth: Int): Float {
        val lp = v.layoutParams as? ViewGroup.MarginLayoutParams
        val margin = if (fromStart) lp?.marginStart ?: 0 else lp?.marginEnd ?: 0
        val w = (v.width.takeIf { it > 0 } ?: fallbackWidth) + margin
        val rtl = v.layoutDirection == View.LAYOUT_DIRECTION_RTL
        return if (fromStart != rtl) -w.toFloat() else w.toFloat()
    }

    /** [v] slides in from beyond its side of the screen ([fromStart]: the left) by translation only. */
    fun slideIn(v: View, fromStart: Boolean, fallbackWidth: Int) {
        v.animate().cancel()
        val wasShown = v.visibility == View.VISIBLE
        v.visibility = View.VISIBLE
        v.alpha = 1f
        if (!wasShown) v.translationX = outside(v, fromStart, fallbackWidth)
        v.animate().translationX(0f).setDuration(SLIDE_IN_MS).setInterpolator(Motion.DECELERATE).start()
    }

    /** [v] slides out past its side, then GONE (unless [stillWanted] says it was opened again meanwhile). */
    fun slideOut(v: View, toStart: Boolean, stillWanted: () -> Boolean, gone: () -> Unit = {}) {
        if (v.visibility != View.VISIBLE) {
            gone()
            return
        }
        v.animate().cancel()
        v.animate().translationX(outside(v, toStart, 0)).setDuration(SLIDE_OUT_MS).setInterpolator(Motion.ACCELERATE)
            .withEndAction {
                if (stillWanted()) return@withEndAction
                v.visibility = View.GONE
                v.translationX = 0f
                gone()
            }.start()
    }

    /**
     * Focus onto [rv]'s row [pos]: at once when it is laid out, else after scrolling it in (a few
     * frames at most: a panel that has just become visible lays out on the next frame).
     */
    fun focusAt(rv: RecyclerView, pos: Int, tries: Int = 6) {
        if (pos < 0 || pos >= (rv.adapter?.itemCount ?: 0)) return
        val vh = rv.findViewHolderForAdapterPosition(pos)
        if (vh != null && vh.itemView.isAttachedToWindow && vh.itemView.requestFocus()) return
        if (tries <= 0) return
        if (vh == null) rv.scrollToPosition(pos)
        rv.post { focusAt(rv, pos, tries - 1) }
    }

    /** A panel's list: never focusable itself, no animations, no fading edges, a row of context around focus. */
    fun list(ctx: Context, adapter: RecyclerView.Adapter<*>): RecyclerView = RecyclerView(ctx).apply {
        layoutManager = ContextRows(ctx)
        this.adapter = adapter
        itemAnimator = null
        isFocusable = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalFadingEdgeEnabled = false
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        setPadding(0, ctx.dp(4), 0, ctx.dp(12))
    }

    /** [text] without its colour spans (a focused white row: grey or white spans would vanish). */
    fun withoutColours(text: CharSequence): CharSequence {
        if (text !is android.text.Spanned) return text
        val spans = text.getSpans(0, text.length, ForegroundColorSpan::class.java)
        if (spans.isEmpty()) return text
        return SpannableString(text).apply { spans.forEach { removeSpan(it) } }
    }

    /** "21:30" / "9:30 PM", as the TV is set. */
    fun clock(ctx: Context, ms: Long): String = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(ms))

    /**
     * A vertical list that keeps one row of context above and below the focused one (the next
     * row is always in view and laid out, so a D-pad move never waits on a jump), scrolling short
     * and decisive.
     */
    class ContextRows(ctx: Context) : LinearLayoutManager(ctx) {
        override fun requestChildRectangleOnScreen(parent: RecyclerView, child: View, rect: Rect, immediate: Boolean, focusedChildVisible: Boolean): Boolean {
            val top = getDecoratedTop(child)
            val bottom = getDecoratedBottom(child)
            val row = bottom - top
            val minTop = paddingTop + row
            val maxBottom = height - paddingBottom - row
            if (maxBottom - minTop < row) return super.requestChildRectangleOnScreen(parent, child, rect, immediate, focusedChildVisible)
            val dy = when {
                top < minTop -> top - minTop
                bottom > maxBottom -> bottom - maxBottom
                else -> 0
            }
            if (dy == 0) return false
            if (immediate) parent.scrollBy(0, dy) else parent.smoothScrollBy(0, dy, Motion.DECELERATE, 200)
            return true
        }
    }
}
