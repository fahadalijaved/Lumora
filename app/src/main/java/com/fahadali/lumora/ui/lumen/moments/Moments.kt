package com.fahadali.lumora.ui.lumen.moments

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil3.dispose
import coil3.load
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.PageInset
import com.fahadali.lumora.ui.common.Trailers
import com.fahadali.lumora.ui.lumen.DeskMetrics
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import java.lang.ref.WeakReference
import java.util.EnumSet
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Trailer moments, one at a time, app-wide (docs/DESIGN_IDENTITY.md "As built" F.4, G.6).
 *
 * - [playInCard]: a WIDE card's art box plays 6 s of its trailer, muted, from 30% in, then the
 *   clip fades out (300 ms) and the art, untouched under it, is back.
 * - [playWindow]: a poster tile opens a 16:9 moment window that grows out of the card (220 ms
 *   EMPHASIZED), plays muted for as long as its menu is open and goes back into the card (180 ms
 *   ACCELERATE). A tap on it keeps it ([keepAt]): it grows to the middle of the page and plays from
 *   the start with sound until a tap outside, Back or its end (2026-12-23, the owner: "as soon as you
 *   try to interact with it it just goes away"). A trailer YouTube won't play here shows its still,
 *   and the tap opens YouTube.
 *
 * The desk's stage trailer went with the desk (W2-SWEEP). The window's rim is a plain stroke in
 * the title's glow ([LumoraGlowDefaults] widths and fallback colour); its title comes from
 * `paletteKey`, else the card's [PALETTE_KEY_TAG] ([tagPaletteKey]), else none (white 70%).
 * There is no GlowEdge to read it from any more (the View poster grids are gone): every caller
 * either passes `paletteKey = PaletteStore.keyFor(url)` or tags the card / ghost it hands over.
 *
 * Everything answers false when [MomentPolicy] blocks (mobile data, power saver, animations off,
 * the setting at "Never", a trailer that failed): the caller then just does its normal thing (the
 * long-press menu, the still art), with no message.
 *
 * One WebView per activity ([TrailerClip]), created lazily on the first allowed call (a user
 * action), or by [warm] once a page has been idle 3 s: never during a first frame or a loading
 * curtain, never in the player. It is moved between hosts and destroyed on the activity's
 * ON_DESTROY. The clip is at least 200 x 200 px, nothing of ours is drawn over the video, and it is
 * revealed only after PLAYING (TrailerClip). All calls are on the main thread.
 *
 * A moment stops when the page scrolls (its card moves), on a touch outside the window, on
 * onPause, on a fold (the activity goes), when another moment starts, and on [stopMoment] (call it
 * when a menu item is tapped). Debug builds log `moment <ytId> card|window <state> +<ms>` to
 * Lumora-Perf.
 */
object Moments {

    /** Moments play from this far into the trailer ... */
    const val FROM_FRACTION = 0.30f

    /** ... for this long (s). */
    const val MOMENT_S = 6

    /** A card moment fades out over this. */
    const val CARD_FADE_MS = 300L

    /** The window grows out of the card over this (EMPHASIZED) ... */
    const val WINDOW_IN_MS = 220L

    /** ... and goes back into it over this (ACCELERATE). */
    const val WINDOW_OUT_MS = 180L

    /** The window: 16:9, at most this wide (dp), 12dp corners, 8dp from the card. */
    const val WINDOW_MAX_DP = 320
    const val WINDOW_RADIUS_DP = 12f
    const val WINDOW_GAP_DP = 8
    /** Below this much room above the card (dp), the window opens under it. */
    const val WINDOW_ABOVE_MIN_DP = 200

    /** [warm] waits this long after it is called (the page has been idle) ... */
    const val WARM_IDLE_MS = 3_000L

    /**
     * The view tag (a String, PaletteStore.keyFor) a card, or a view up to 3 levels inside it,
     * carries for its moment's colour when the caller passes no `paletteKey`.
     */
    val PALETTE_KEY_TAG: Int = R.id.lumora_moment_palette_key

    private const val TAG = "Moments"

    /** A kept trailer: at most this wide (dp), over the page dimmed by this much. */
    private const val KEPT_MAX_DP = 720
    private const val KEPT_DIM = 0xB3000000.toInt()
    private const val KEPT_GROW_MS = 320L

    /** How deep in a card its palette key tag is looked for. */
    private const val KEY_SEARCH_DEPTH = 3

    /** A card that moved this far (dp) means the page scrolled. */
    private const val SCROLL_SLOP_DP = 8

    /** The rim's least width (px), as the tiles' glow. */
    private const val RIM_MIN_PX = 2f

    private enum class Kind(val label: String) { CARD("card"), WINDOW("window") }

    private val main = Handler(Looper.getMainLooper())
    private val queue = MomentQueue()

    /** The one clip per activity. Entries leave on the activity's ON_DESTROY. */
    private val clips = HashMap<ComponentActivity, TrailerClip>()
    private val observed = HashMap<ComponentActivity, LifecycleEventObserver>()
    private val warming = HashSet<ComponentActivity>()

    private var current: Run? = null
        set(v) {
            field = v
            showing = v != null
        }

    /**
     * A trailer is up (Compose state). The big card holds its turn while it is: turning by itself, it
     * closed the trailer of a poster further down ("only sometimes", 2026-12-23).
     */
    var showing by androidx.compose.runtime.mutableStateOf(false)
        private set

    // ---------------------------------------------------------------- the API

    /** Tags [card] with its title's [key] (PaletteStore.keyFor; null clears it) for its moments. */
    fun tagPaletteKey(card: View, key: String?) {
        card.setTag(PALETTE_KEY_TAG, key)
    }

    /**
     * A moment in a WIDE card ([card]; its art box [artBox], which the clip fills, above the art:
     * a FrameLayout or ConstraintLayout, where children overlap; a LinearLayout is refused).
     * False when the policy blocks it, the art box is under 200 x 200 px or the page isn't resumed.
     * True, with nothing restarted, when this card's moment is already playing. [paletteKey] is
     * accepted for symmetry with [playWindow] (the card's own art stays its colour).
     */
    @Suppress("UNUSED_PARAMETER")
    fun playInCard(card: View, artBox: ViewGroup, ytId: String, paletteKey: String? = paletteKeyOf(card), whole: Boolean = false): Boolean {
        val activity = activityOf(card) ?: return false
        val id = ytId.trim()
        if (playingOn(card, id)) return true
        if (!canStart(activity, id, "card")) return false
        if (!artBox.isAttachedToWindow || !card.isAttachedToWindow) return false
        if (artBox is LinearLayout) {
            if (BuildConfig.DEBUG) Log.e(TAG, "moment card refused: the art box is a LinearLayout (the clip would sit under the art)")
            return false
        }
        if (TrailerClip.tooSmall(artBox.width, artBox.height) || artBox.width == 0 || artBox.height == 0) {
            small("card", artBox.width, artBox.height)
            return false
        }
        val clip = clipFor(activity) ?: return false
        val r = begin(Kind.CARD, id, activity, clip, card)
        r.host = artBox
        r.whole = whole
        attach(clip, artBox)
        watch(r, card, artBox)
        startClip(r)
        return true
    }

    /**
     * A moment window for a poster tile ([card]): 16:9, min(page width - 32, 320)dp wide, centred
     * on the card and kept inside the page's insets, above the card (below it when there are less
     * than 200dp above). [paletteKey]: the title whose deep colour fills the window and whose glow
     * is its rim (default: the card's [PALETTE_KEY_TAG]). False when the policy blocks it or the
     * page isn't resumed.
     */
    fun playWindow(card: View, ytId: String, paletteKey: String? = paletteKeyOf(card)): Boolean {
        val activity = activityOf(card) ?: return false
        val id = ytId.trim()
        if (playingOn(card, id)) return true
        // One that failed here before: its still, and a tap opens YouTube. Saying nothing read as "only sometimes".
        val broken = MomentPolicy.check(activity, id) == MomentPolicy.Block.FAILED
        if (!broken && !canStart(activity, id, "window")) return false
        if (broken && (activity is PlayerActivity || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))) return false
        if (!card.isAttachedToWindow || card.width == 0 || card.height == 0) return false
        val content = activity.findViewById<FrameLayout>(android.R.id.content) ?: return false
        val geo = windowGeometry(activity, content, card) ?: return false
        if (TrailerClip.tooSmall(geo.w, geo.h)) {
            small("window", geo.w, geo.h)
            return false
        }
        val clip = clipFor(activity) ?: return false
        val r = begin(Kind.WINDOW, id, activity, clip, card)
        buildWindow(r, content, geo, paletteKey)
        watch(r, card, null)
        if (broken) still(r) else startClip(r)
        return true
    }

    /** Ends the card or window moment (a menu item was tapped): it settles back. */
    fun stopMoment() {
        current?.let { close(it, "stopped") }
    }

    /**
     * The menu over a trailer window takes every touch on the screen (its popup is a window of its own),
     * so it asks here first: a finger at [rawX], [rawY] (screen px) on the trailer keeps it. True: it was
     * on it, and the menu may go.
     */
    fun keepAt(rawX: Float, rawY: Float): Boolean {
        val r = current?.takeIf { it.kind == Kind.WINDOW && !it.closing && !it.finished } ?: return false
        val f = r.frame?.takeIf { it.isAttachedToWindow } ?: return false
        val at = IntArray(2).also { f.getLocationOnScreen(it) }
        if (rawX < at[0] || rawY < at[1] || rawX > at[0] + f.width || rawY > at[1] + f.height) return false
        keep(r)
        return true
    }

    private fun keep(r: Run) {
        if (r.still) {
            Trailers.open(r.activity, r.ytId)
            close(r, "youtube")
            return
        }
        if (r.kept) return
        val f = r.frame ?: return
        val g = r.geo ?: return
        val content = r.content ?: return
        r.kept = true
        log(r.ytId, r.kind.label, "kept", elapsed(r.startedAt))
        // Its menu goes now, and the still copy of the card with it: that must not end it any more.
        clearWatches(r)
        r.catcher?.apply {
            alpha = 0f
            setBackgroundColor(KEPT_DIM)
            animate().alpha(1f).setDuration(WINDOW_IN_MS).start()
            // The page under it is dimmed: a tap there only closes the trailer.
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) close(r, "outside")
                true
            }
        }
        r.back = object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = close(r, "back")
        }.also { r.activity.onBackPressedDispatcher.addCallback(it) }
        val d = r.activity.resources.displayMetrics.density
        val w = min(min(content.width - (32 * d).roundToInt(), (KEPT_MAX_DP * d).roundToInt()), ((content.height * 0.8f) * 16f / 9f).roundToInt())
        val h = (w * 9f / 16f).roundToInt()
        val x = (content.width - w) / 2
        val y = (content.height - h) / 2
        r.geo = Geometry(x, y, w, h, g.cardX, g.cardY, g.cardW, g.cardH)
        f.animate().cancel()
        f.layoutParams = absolute(w, h, x, y)
        f.pivotX = 0f
        f.pivotY = 0f
        f.alpha = 1f
        f.scaleX = g.w.toFloat() / w
        f.scaleY = g.h.toFloat() / h
        f.translationX = (g.x - x).toFloat()
        f.translationY = (g.y - y).toFloat()
        f.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f)
            .setDuration(KEPT_GROW_MS).setInterpolator(Motion.EMPHASIZED).start()
        if (r.playing) aloud(r)
    }

    /** From its start, with sound (a kept one; one still loading: when it plays). */
    private fun aloud(r: Run) {
        if (r.loud) return
        r.loud = true
        r.clip.seekTo(0L)
        r.clip.setMuted(false)
    }

    /** YouTube won't play it here: its still stays with a play mark, and a tap opens YouTube. */
    private fun still(r: Run) {
        val f = r.frame ?: return
        r.still = true
        r.clip.onState = null
        r.clip.stop()
        (r.clip.parent as? ViewGroup)?.removeView(r.clip)
        val d = r.activity.resources.displayMetrics.density
        // On the picture, never on the player: that one is gone.
        f.addView(
            ImageView(r.activity).apply {
                setImageResource(R.drawable.lumora_trailer_play)
                contentDescription = r.activity.getString(R.string.trailer)
            },
            FrameLayout.LayoutParams((56 * d).roundToInt(), (56 * d).roundToInt(), Gravity.CENTER),
        )
        f.setOnClickListener { keep(r) }
    }

    /** Stops the moment at once (no settle animation). */
    fun stopAll() {
        current?.let { finish(it, animateWindow = false) }
        queue.stopAll()
    }

    /**
     * Creates [activity]'s WebView ahead of the first moment, 3 s after this call and on an idle
     * main thread, when the policy allows. Call it once a page has settled (never from its first
     * frame). Does nothing in the player or when the clip exists.
     */
    fun warm(activity: FragmentActivity) {
        if (activity is PlayerActivity || clips.containsKey(activity) || activity in warming) return
        if (activity.lifecycle.currentState == Lifecycle.State.DESTROYED) return
        if (MomentPolicy.checkDevice(activity) != null) return
        observe(activity)
        warming += activity
        val ref = WeakReference<ComponentActivity>(activity)
        main.postDelayed({
            val a = ref.get() ?: return@postDelayed
            if (!warming.remove(a)) return@postDelayed
            // Under the start question / "Who's watching?" the page isn't seen: the WebView (the
            // process's first, ~150-400 ms on main) waits until it is, and tries again then.
            if ((a as? PageCoverHost)?.pageCovered == true) {
                (a as? FragmentActivity)?.let { warm(it) }
                return@postDelayed
            }
            Looper.myQueue().addIdleHandler {
                if (a.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !clips.containsKey(a) &&
                    MomentPolicy.checkDevice(a) == null
                ) {
                    val t = SystemClock.elapsedRealtime()
                    if (clipFor(a) != null) PerfLog.log("moment warm webview +${SystemClock.elapsedRealtime() - t}ms")
                }
                false
            }
        }, WARM_IDLE_MS)
    }

    /** [card]'s palette key: its [PALETTE_KEY_TAG], or the first one up to 3 levels inside it. */
    fun paletteKeyOf(card: View): String? = findKey(card, 0)

    private fun findKey(v: View, depth: Int): String? {
        (v.getTag(PALETTE_KEY_TAG) as? String)?.let { return it }
        if (v !is ViewGroup || depth >= KEY_SEARCH_DEPTH) return null
        for (i in 0 until v.childCount) findKey(v.getChildAt(i), depth + 1)?.let { return it }
        return null
    }

    // ---------------------------------------------------------------- moments

    /** One card or window moment. */
    private class Run(
        val token: Int,
        val kind: Kind,
        val ytId: String,
        val activity: ComponentActivity,
        val clip: TrailerClip,
        card: View,
        val startedAt: Long,
    ) {
        val card = WeakReference(card)
        var host: ViewGroup? = null
        var content: FrameLayout? = null
        var frame: FrameLayout? = null
        var ghost: View? = null
        var catcher: View? = null
        var thumb: ImageView? = null
        var geo: Geometry? = null
        val cardAt = IntArray(2)
        var scrollWatch: ViewTreeObserver.OnScrollChangedListener? = null
        var scrollTree: ViewTreeObserver? = null
        var attachWatch: View.OnAttachStateChangeListener? = null
        var attachView: View? = null
        var endTimer: Runnable? = null
        var back: androidx.activity.OnBackPressedCallback? = null
        /** Tapped: big, with sound, until it is closed. */
        var kept = false
        /** A card that plays all of its trailer, from the start. */
        var whole = false
        var loud = false
        /** YouTube wouldn't play it here: only its still. */
        var still = false
        var playing = false
        var closing = false
        var finished = false
    }

    /** Whether [card]'s moment of [id] is playing now (a second long-press doesn't restart it). */
    private fun playingOn(card: View, id: String): Boolean {
        val r = current ?: return false
        return !r.closing && !r.finished && r.ytId == id && r.card.get() === card
    }

    private fun canStart(activity: ComponentActivity, id: String, where: String): Boolean {
        if (activity is PlayerActivity) return false
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return false
        MomentPolicy.check(activity, id)?.let {
            log(id, where, "blocked $it", 0)
            return false
        }
        return true
    }

    /** The queue's say (the old moment goes), then the new run. */
    private fun begin(kind: Kind, id: String, activity: ComponentActivity, clip: TrailerClip, card: View): Run {
        val (m, fx) = queue.startMoment(id, now(), 0L)
        val r = Run(m.token, kind, id, activity, clip, card, SystemClock.elapsedRealtime())
        apply(fx)
        current = r
        return r
    }

    private fun startClip(r: Run) {
        r.clip.onState = { s -> onMomentState(r, s) }
        log(r.ytId, r.kind.label, "start", 0)
        // A window plays on while its menu is open; a card's art comes back after its 6 s.
        // [Run.whole] (the TV's opened card): all of it, from its start.
        r.clip.play(r.ytId, startS = null, endS = null, fromFraction = if (r.whole) null else FROM_FRACTION, muted = true, lengthS = if (r.kind == Kind.CARD && !r.whole) MOMENT_S else null)
    }

    private fun onMomentState(r: Run, s: TrailerClip.State) {
        if (current !== r || r.finished) return
        log(r.ytId, r.kind.label, s.name.lowercase(), elapsed(r.startedAt))
        when (s) {
            TrailerClip.State.PLAYING -> if (!r.playing) {
                r.playing = true
                if (r.kept) aloud(r)
                if (r.kind == Kind.WINDOW || r.whole) return
                // YouTube reports ENDED at the 6 s mark; this is the safety net (the reveal takes 800 ms of it).
                val t = Runnable { if (current === r) close(r, "time") }
                r.endTimer = t
                main.postDelayed(t, MOMENT_S * 1000L + TrailerClip.REVEAL_DELAY_MS)
            }
            TrailerClip.State.FAILED -> if (r.kind == Kind.WINDOW) still(r) else close(r, "failed")
            TrailerClip.State.ENDED -> close(r, "ended")
            else -> Unit
        }
    }

    /** The natural end: the clip fades out of the card, or the window goes back into it. */
    private fun close(r: Run, why: String) {
        if (r.closing || r.finished) return
        r.closing = true
        log(r.ytId, r.kind.label, "close $why", elapsed(r.startedAt))
        clearWatches(r)
        r.back?.remove()
        if (r.kept) r.catcher?.animate()?.alpha(0f)?.setDuration(WINDOW_OUT_MS)?.start()
        when (r.kind) {
            Kind.CARD -> {
                val clip = r.clip
                if (clip.parent === r.host && clip.isAttachedToWindow) {
                    clip.animate().cancel()
                    clip.animate().alpha(0f).setDuration(CARD_FADE_MS).setInterpolator(Motion.ACCELERATE)
                        .withEndAction { end(r) }.start()
                } else end(r)
            }
            Kind.WINDOW -> {
                val f = r.frame
                val g = r.geo
                if (f != null && g != null && f.isAttachedToWindow) backIntoCard(f, g) { end(r) } else end(r)
            }
        }
    }

    private fun end(r: Run) {
        removeWindow(r)
        finish(r, animateWindow = false)
    }

    /**
     * Ends [r] now: the clip leaves its host (stopped), the watches go, and the queue hears it
     * (nothing when a newer moment already replaced it). [animateWindow]: the window (without the
     * clip) still goes back into the card (a moment replaced by a new one).
     */
    private fun finish(r: Run, animateWindow: Boolean) {
        if (r.finished) return
        r.finished = true
        clearWatches(r)
        val clip = r.clip
        val p = clip.parent
        if (p != null && (p === r.host || p === r.frame)) {
            clip.animate().cancel()
            clip.alpha = 1f
            clip.onState = null
            clip.stop()
            (clip.parent as? ViewGroup)?.removeView(clip)
        }
        if (r.kind == Kind.WINDOW && !r.closing) {
            val f = r.frame
            val g = r.geo
            if (animateWindow && f != null && g != null && f.isAttachedToWindow) {
                r.closing = true
                backIntoCard(f, g) { removeWindow(r) }
            } else {
                removeWindow(r)
            }
        }
        if (current === r) current = null
        apply(queue.endMoment(r.token, now()))
    }

    // ---------------------------------------------------------------- the window

    /** The window's place in the content frame (px), and the card's (the ghost's). */
    private class Geometry(val x: Int, val y: Int, val w: Int, val h: Int, val cardX: Int, val cardY: Int, val cardW: Int, val cardH: Int)

    private fun windowGeometry(activity: ComponentActivity, content: FrameLayout, card: View): Geometry? {
        if (!content.isLaidOut || content.width == 0) return null
        val d = activity.resources.displayMetrics.density
        val c = IntArray(2).also { content.getLocationInWindow(it) }
        val k = IntArray(2).also { locate(card, it) }
        val cardX = k[0] - c[0]
        val cardY = k[1] - c[1]
        val pageDp = DeskMetrics.widthDp(activity)
        val wDp = min(pageDp - 32, WINDOW_MAX_DP)
        if (wDp <= 0) return null
        val w = (wDp * d).roundToInt()
        val h = (w * 9f / 16f).roundToInt()

        // The page's band: the whole width (the page is the window's width since the desk went).
        val inset = PageInset.px(activity)
        val minX = inset
        val maxX = max(minX, content.width - inset - w)
        val x = (cardX + card.width / 2 - w / 2).coerceIn(minX, maxX)

        val insets = ViewCompat.getRootWindowInsets(content)
            ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val topInset = insets?.top ?: 0
        val bottomInset = insets?.bottom ?: 0
        val gap = (WINDOW_GAP_DP * d).roundToInt()
        val above = (cardY - topInset) / d >= WINDOW_ABOVE_MIN_DP
        val wantY = if (above) cardY - gap - h else cardY + card.height + gap
        val minY = topInset + gap
        val maxY = max(minY, content.height - bottomInset - gap - h)
        val y = wantY.coerceIn(minY, maxY)
        return Geometry(x, y, w, h, cardX, cardY, card.width, card.height)
    }

    @SuppressLint("ClickableViewAccessibility") // the catcher only watches; it never takes a touch
    private fun buildWindow(r: Run, content: FrameLayout, g: Geometry, paletteKey: String?) {
        val ctx = r.activity
        val d = ctx.resources.displayMetrics.density
        r.content = content
        r.geo = g

        // Touches outside the window close it; the touch itself goes on to the page (never consumed).
        val catcher = View(ctx).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isFocusable = false
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) current?.takeIf { it === r }?.let { close(it, "outside") }
                false
            }
        }
        content.addView(catcher, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        r.catcher = catcher

        // A still stand-in at the card's spot (CLAUDE.md: never anchor to a view that can move).
        val ghost = View(ctx).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isFocusable = false
        }
        content.addView(ghost, absolute(g.cardW, g.cardH, g.cardX, g.cardY))
        r.ghost = ghost

        val radius = WINDOW_RADIUS_DP * d
        val palette = if (paletteKey != null && LumoraPrefs.livingArt(ctx)) PaletteStore.cached(paletteKey) else null
        val frame = FrameLayout(ctx).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    if (view.width > 0 && view.height > 0) outline.setRoundRect(0, 0, view.width, view.height, radius)
                }
            }
            clipToOutline = true
            // Art surfaces stay dark: the title's deep, else the art placeholder.
            setBackgroundColor(palette?.art?.deep ?: WINDOW_FILL)
            // The selected rim (1.5dp) in the title's glow, else white 70%. Under the clip's frame
            // edge only: a stroke inside the outline, never drawn over the picture's middle.
            foreground = rim(palette?.art?.glow ?: LumoraGlowDefaults.UNKNOWN_DARK, radius, d)
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        // Under the video, never over it: YouTube's own still while the trailer loads.
        val thumb = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            load(Trailers.thumb(r.ytId))
        }
        frame.addView(thumb, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        r.thumb = thumb
        content.addView(frame, absolute(g.w, g.h, g.x, g.y))
        r.frame = frame
        attach(r.clip, frame)

        // Grows out of the card's bounds.
        frame.pivotX = 0f
        frame.pivotY = 0f
        frame.scaleX = g.cardW.toFloat() / g.w
        frame.scaleY = g.cardH.toFloat() / g.h
        frame.translationX = (g.cardX - g.x).toFloat()
        frame.translationY = (g.cardY - g.y).toFloat()
        frame.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f)
            .setDuration(WINDOW_IN_MS).setInterpolator(Motion.EMPHASIZED).start()
    }

    /** The window's rim: a [LumoraGlowDefaults.WIDE_DP] stroke (at least 2px) in [color], with the window's corners. */
    private fun rim(color: Int, radius: Float, density: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(0)
        setStroke(max(LumoraGlowDefaults.WIDE_DP * density, RIM_MIN_PX).roundToInt(), color)
    }

    /** The window goes back into the card's (the ghost's) bounds over 180 ms ACCELERATE, then [then]. */
    private fun backIntoCard(f: FrameLayout, g: Geometry, then: () -> Unit) {
        f.isEnabled = false
        f.animate().cancel()
        f.animate()
            .scaleX(g.cardW.toFloat() / g.w).scaleY(g.cardH.toFloat() / g.h)
            .translationX((g.cardX - g.x).toFloat()).translationY((g.cardY - g.y).toFloat())
            .alpha(0f)
            .setDuration(WINDOW_OUT_MS).setInterpolator(Motion.ACCELERATE)
            .withEndAction { then() }
            .start()
    }

    private fun removeWindow(r: Run) {
        r.back?.remove()
        r.back = null
        val content = r.content ?: return
        r.thumb?.dispose()
        r.thumb = null
        r.frame?.let {
            it.animate().cancel()
            if (r.clip.parent === it) {
                r.clip.onState = null
                r.clip.stop()
                it.removeView(r.clip)
            }
            content.removeView(it)
        }
        r.ghost?.let { content.removeView(it) }
        r.catcher?.let { content.removeView(it) }
        r.frame = null
        r.ghost = null
        r.catcher = null
        r.content = null
    }

    private fun absolute(w: Int, h: Int, x: Int, y: Int) = FrameLayout.LayoutParams(w, h).apply {
        // Absolute LEFT: a START gravity would ignore leftMargin in RTL.
        gravity = Gravity.TOP or Gravity.LEFT
        leftMargin = x
        topMargin = y
    }

    // ---------------------------------------------------------------- watches

    /** The moment closes when its card moves (the page or row scrolled) or leaves the window. */
    private fun watch(r: Run, card: View, artBox: View?) {
        locate(card, r.cardAt)
        val slop = SCROLL_SLOP_DP * card.resources.displayMetrics.density
        val tmp = IntArray(2)
        val listener = ViewTreeObserver.OnScrollChangedListener {
            val c = r.card.get()
            if (c == null || !c.isAttachedToWindow) {
                close(r, "detached")
                return@OnScrollChangedListener
            }
            locate(c, tmp)
            if (abs(tmp[0] - r.cardAt[0]) > slop || abs(tmp[1] - r.cardAt[1]) > slop) close(r, "scroll")
        }
        val tree = card.viewTreeObserver
        tree.addOnScrollChangedListener(listener)
        r.scrollWatch = listener
        r.scrollTree = tree
        // A recycled card takes its art box (and the clip in it) out of the window: end at once.
        val attachTo = artBox ?: card
        val a = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                if (!r.finished) {
                    log(r.ytId, r.kind.label, "close detached", elapsed(r.startedAt))
                    end(r)
                }
            }
        }
        attachTo.addOnAttachStateChangeListener(a)
        r.attachWatch = a
        r.attachView = attachTo
    }

    /**
     * [v]'s top-left in the window without its own transform: a card's press scale (it springs
     * back when the finger lifts) must not read as the page scrolling.
     */
    private fun locate(v: View, out: IntArray) {
        val parent = v.parent as? View
        if (parent == null) {
            v.getLocationInWindow(out)
            return
        }
        parent.getLocationInWindow(out)
        out[0] += v.left - parent.scrollX
        out[1] += v.top - parent.scrollY
    }

    private fun clearWatches(r: Run) {
        r.endTimer?.let { main.removeCallbacks(it) }
        r.endTimer = null
        r.scrollWatch?.let { l ->
            val t = r.scrollTree
            if (t != null && t.isAlive) t.removeOnScrollChangedListener(l)
            else r.card.get()?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnScrollChangedListener(l)
        }
        r.scrollWatch = null
        r.scrollTree = null
        r.attachWatch?.let { r.attachView?.removeOnAttachStateChangeListener(it) }
        r.attachWatch = null
        r.attachView = null
    }

    // ---------------------------------------------------------------- the queue's effects

    private fun apply(fx: List<MomentQueue.Effect>) {
        for (e in fx) {
            // Only moments now (the stage went with the desk): the stage effects never come.
            if (e is MomentQueue.Effect.StopMoment) current?.takeIf { it.token == e.token }?.let { finish(it, animateWindow = true) }
        }
    }

    // ---------------------------------------------------------------- clips and activities

    /** [activity]'s one clip, created now if it has none (null: WebView isn't available). */
    private fun clipFor(activity: ComponentActivity): TrailerClip? {
        clips[activity]?.let { return it }
        if (activity is PlayerActivity) return null
        if (activity.lifecycle.currentState == Lifecycle.State.DESTROYED) return null
        val t = SystemClock.elapsedRealtime()
        val clip = try {
            TrailerClip(activity)
        } catch (e: Exception) {
            // No WebView (being updated, disabled): moments simply don't happen.
            if (BuildConfig.DEBUG) Log.w(TAG, "No WebView for moments", e)
            return null
        }
        clips[activity] = clip
        observe(activity)
        PerfLog.log("moment webview created +${SystemClock.elapsedRealtime() - t}ms")
        return clip
    }

    private fun observe(activity: ComponentActivity) {
        if (observed.containsKey(activity)) return
        val o = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> onPaused(activity)
                Lifecycle.Event.ON_DESTROY -> onDestroyed(activity)
                else -> Unit
            }
        }
        observed[activity] = o
        activity.lifecycle.addObserver(o)
    }

    private fun onPaused(activity: ComponentActivity) {
        current?.takeIf { it.activity === activity }?.let { r ->
            log(r.ytId, r.kind.label, "close pause", elapsed(r.startedAt))
            end(r)
        }
    }

    private fun onDestroyed(activity: ComponentActivity) {
        current?.takeIf { it.activity === activity }?.let { finish(it, animateWindow = false) }
        warming.remove(activity)
        observed.remove(activity)?.let { activity.lifecycle.removeObserver(it) }
        clips.remove(activity)?.destroy()
    }

    /** Puts [clip] in [host], filling it, on top of what is there (the art stays under it). */
    private fun attach(clip: TrailerClip, host: ViewGroup) {
        clip.animate().cancel()
        clip.alpha = 1f
        if (clip.parent === host) {
            if (host.indexOfChild(clip) != host.childCount - 1) clip.bringToFront()
            return
        }
        (clip.parent as? ViewGroup)?.removeView(clip)
        host.addView(clip, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun activityOf(v: View): ComponentActivity? {
        var c: Context? = v.context
        while (c is ContextWrapper) {
            if (c is ComponentActivity) return c
            c = c.baseContext
        }
        return null
    }

    private fun small(where: String, w: Int, h: Int) {
        if (BuildConfig.DEBUG) Log.e(TAG, "moment $where refused: ${w}x$h px is under YouTube's ${TrailerClip.MIN_PX}px minimum")
    }

    private fun now(): Long = SystemClock.elapsedRealtime()

    private fun elapsed(since: Long): Long = SystemClock.elapsedRealtime() - since

    private fun log(id: String, where: String, state: String, ms: Long) {
        PerfLog.log("moment $id $where $state +${ms}ms")
    }

    /** The window's fill before the trailer's still arrives (art surfaces are dark). */
    private const val WINDOW_FILL = 0xFF141416.toInt()
}

/**
 * Who plays now (docs/DESIGN_IDENTITY.md "As built" G.6): pure, so the rules are tested.
 *
 * - One moment (a card or a window) at a time: a new one replaces the old ([startMoment] answers
 *   StopMoment for it).
 * - A moment preempts the stage: the stage pauses and resumes when the moment ends.
 * - The stage plays only while nothing holds it: a moment ([Hold.MOMENT]), its page
 *   ([Hold.CALLER]: scrolled away, a sheet, the player), the activity ([Hold.LIFECYCLE]: paused) or
 *   its host leaving the window ([Hold.DETACHED]) or the policy blocking it while it runs
 *   ([Hold.POLICY]: mobile data, power saver).
 * - When the last hold goes, it resumes at its position if it was held for at most 30 s, else
 *   from the start ([resumeFrom]).
 * - [stopAll] stops everything.
 */
internal class MomentQueue(private val resumeWindowMs: Long = RESUME_WINDOW_MS) {

    enum class Hold { MOMENT, CALLER, LIFECYCLE, DETACHED, POLICY }

    data class Moment(val token: Int, val ytId: String)

    sealed interface Effect {
        data class StopMoment(val token: Int) : Effect
        data class PauseStage(val ytId: String) : Effect
        /** Play the stage's trailer from [fromMs] (0: from the start). */
        data class ResumeStage(val ytId: String, val fromMs: Long) : Effect
        data class StopStage(val ytId: String) : Effect
    }

    private class Stage(val ytId: String) {
        val holds: EnumSet<Hold> = EnumSet.noneOf(Hold::class.java)
        var positionMs = 0L
        var heldAt = 0L
    }

    private var stage: Stage? = null
    private var nextToken = 1

    /** The moment playing now. */
    var moment: Moment? = null
        private set

    /** The stage's trailer (null: none). */
    val stageId: String? get() = stage?.ytId

    /** Whether the stage's trailer plays now (it exists and nothing holds it). */
    val stagePlaying: Boolean get() = stage?.holds?.isEmpty() == true

    /** What holds the stage now (empty: it plays, or there is none). */
    fun stageHolds(): Set<Hold> = stage?.holds?.toSet().orEmpty()

    /** A new moment for [ytId] at [now]; [stagePositionMs]: where the stage is, if this pauses it. */
    fun startMoment(ytId: String, now: Long, stagePositionMs: Long): Pair<Moment, List<Effect>> {
        val fx = ArrayList<Effect>()
        moment?.let { fx += Effect.StopMoment(it.token) }
        val m = Moment(nextToken++, ytId)
        moment = m
        fx += hold(Hold.MOMENT, true, stagePositionMs, now)
        return m to fx
    }

    /** The moment [token] ended (its 6 s, a scroll, a tap...): the stage may resume. An old token does nothing. */
    fun endMoment(token: Int, now: Long): List<Effect> {
        if (moment?.token != token) return emptyList()
        moment = null
        return hold(Hold.MOMENT, false, 0L, now)
    }

    /** The stage's trailer [ytId] from [fromMs]; a moment playing now makes it wait. Replaces an older stage. */
    fun startStage(ytId: String, fromMs: Long, now: Long): List<Effect> {
        val fx = ArrayList<Effect>()
        stage?.let { fx += Effect.StopStage(it.ytId) }
        val s = Stage(ytId)
        s.positionMs = fromMs
        s.heldAt = now
        if (moment != null) s.holds += Hold.MOMENT
        stage = s
        if (s.holds.isEmpty()) fx += Effect.ResumeStage(ytId, fromMs)
        return fx
    }

    /**
     * [reason] holds the stage ([on]) or lets it go. The first hold pauses it at [positionMs];
     * the last one going resumes it ([resumeFrom]).
     */
    fun hold(reason: Hold, on: Boolean, positionMs: Long, now: Long): List<Effect> {
        val s = stage ?: return emptyList()
        val wasPlaying = s.holds.isEmpty()
        if (on) s.holds += reason else s.holds -= reason
        val playing = s.holds.isEmpty()
        return when {
            wasPlaying && !playing -> {
                s.positionMs = positionMs.coerceAtLeast(0L)
                s.heldAt = now
                listOf(Effect.PauseStage(s.ytId))
            }
            !wasPlaying && playing -> listOf(Effect.ResumeStage(s.ytId, resumeFrom(s.heldAt, s.positionMs, now, resumeWindowMs)))
            else -> emptyList()
        }
    }

    /** The stage's trailer played to its end or failed: it is done. */
    fun stageEnded() {
        stage = null
    }

    /** Forgets the stage's trailer. */
    fun stopStage(): List<Effect> {
        val s = stage ?: return emptyList()
        stage = null
        return listOf(Effect.StopStage(s.ytId))
    }

    /** Stops the moment and the stage. */
    fun stopAll(): List<Effect> {
        val fx = ArrayList<Effect>()
        moment?.let { fx += Effect.StopMoment(it.token) }
        moment = null
        stage?.let { fx += Effect.StopStage(it.ytId) }
        stage = null
        return fx
    }

    companion object {
        /** A stage held for at most this long resumes where it was. */
        const val RESUME_WINDOW_MS = 30_000L

        /** Where a stage held since [heldAt] at [positionMs] resumes at [now]: there within [windowMs], else 0. */
        fun resumeFrom(heldAt: Long, positionMs: Long, now: Long, windowMs: Long = RESUME_WINDOW_MS): Long =
            if (now - heldAt in 0..windowMs) positionMs else 0L
    }
}
