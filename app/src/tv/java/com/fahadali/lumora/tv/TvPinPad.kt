package com.fahadali.lumora.tv

import android.animation.ObjectAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.ui.common.Motion
import java.lang.ref.WeakReference

/**
 * R3-16 (T18): a profile's PIN on the TV, Netflix Profile Lock style. An opaque card in the middle
 * of the screen: whose profile (avatar and name), what to do, the dots, and a 3 x 4 pad of number
 * keys moved over with the remote (the remote's own number keys type straight in, and Delete
 * deletes). A wrong PIN shakes the dots and clears them; five wrong ones in a row (on any pad: Back
 * and try again doesn't start over) mean 30 seconds of "Try again in 30 s". Focus stays inside;
 * Back cancels and focus goes back to what opened it ([TvOverlay]).
 *
 * PINs are the phone's: 4 to 8 digits ([com.fahadali.lumora.data.ProfileLock] keeps only a salted
 * hash, so the length isn't known). The right PIN opens as soon as it is typed; a wrong one counts
 * when OK is pressed, or when all 8 digits are in.
 */
object TvPinPad {
    const val MIN = 4
    const val MAX = 8

    /** Wrong PINs and the wait, for every pad of the process (a lock for little hands, not a vault). */
    private val lockout = TvPinLockout()

    private var current: WeakReference<View>? = null

    /** A pad is on screen (a second one is not opened over it). */
    val isOpen: Boolean get() = current?.get()?.isAttachedToWindow == true

    /**
     * Who the pad is for: [title] (the profile's name), [subtitle] (what to do; each mode has its
     * own when null) and [avatar], which binds the profile's picture into the pad's round view.
     * [phone]: this profile may also be opened by a paired phone while the pad is up.
     */
    class Face(val title: CharSequence, val subtitle: CharSequence? = null, val phone: Long? = null, val avatar: ((ImageView) -> Unit)? = null)

    /** Asks for a PIN: [onOk] once [check] says yes, [onCancel] on Back. */
    fun ask(activity: ComponentActivity, title: CharSequence, check: (String) -> Boolean, onOk: () -> Unit, onCancel: () -> Unit = {}) =
        ask(activity, Face(title), check, onOk, onCancel)

    fun ask(activity: ComponentActivity, face: Face, check: (String) -> Boolean, onOk: () -> Unit, onCancel: () -> Unit = {}) =
        open(activity, face, TvPinRules(TvPinRules.Mode.ASK, lockout, check), { onOk() }, onCancel)

    /** A new PIN, typed twice (they must match); [onSet] gets it. */
    fun set(activity: ComponentActivity, title: CharSequence, onSet: (String) -> Unit) = set(activity, Face(title), onSet)

    fun set(activity: ComponentActivity, face: Face, onSet: (String) -> Unit, onCancel: () -> Unit = {}) =
        open(activity, face, TvPinRules(TvPinRules.Mode.SET, lockout), onSet, onCancel)

    private const val CLICK_GUARD_MS = 350L
    private const val KEY_DEL = -1
    private const val KEY_OK = -2
    private const val ERROR = 0xFFFF8A80.toInt()

    private fun open(activity: ComponentActivity, face: Face, rules: TvPinRules, onDone: (String) -> Unit, onCancel: () -> Unit) {
        if (isOpen) return
        val ctx = activity
        // OK pressed twice on a profile: the second press lands here and mustn't type a 1.
        val openedAt = SystemClock.uptimeMillis()
        // [busy]: keys do nothing any more (on the way out); [closed]: close() has run.
        var busy = false
        var closed = false
        var press: (Int) -> Unit = {}

        // Number keys from the remote, wherever the focus is on the pad.
        val root = object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                val digit = digitOf(event.keyCode)
                val del = event.keyCode == KeyEvent.KEYCODE_DEL || event.keyCode == KeyEvent.KEYCODE_FORWARD_DEL
                if (digit != null || del) {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) press(if (del) KEY_DEL else digit!!)
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        // Opaque, the picker's own colours: what's behind isn't drawn at all (hideBehind below).
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF1A1A1C.toInt(), TvColors.BG, TvColors.BG))
        root.isClickable = true

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(44), ctx.dp(40), ctx.dp(44), ctx.dp(40))
            background = GradientDrawable().apply { cornerRadius = ctx.dp(28).toFloat(); setColor(TvColors.SURFACE) }
            clipChildren = false
            clipToPadding = false
        }
        root.addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        // Left: whose profile, what to do, the dots, what happened.
        val left = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        card.addView(left, LinearLayout.LayoutParams(ctx.dp(300), -2))
        val avatar = ImageView(ctx).apply {
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setOval(0, 0, v.width, v.height)
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        left.addView(avatar, LinearLayout.LayoutParams(ctx.dp(96), ctx.dp(96)))
        val bind = face.avatar
        if (bind != null) {
            bind(avatar)
        } else {
            // No picture: a lock on the card's colour.
            avatar.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(TvColors.SURFACE_HI) }
            avatar.setImageResource(R.drawable.tv_ic_locked)
            avatar.imageTintList = ColorStateList.valueOf(TvColors.TEXT)
            avatar.scaleType = ImageView.ScaleType.CENTER
        }
        left.addView(ctx.tvText(26f, bold = true).apply { text = face.title; typeface = TV_HEAVY; gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(18) })
        val step = ctx.tvText(17f, TvColors.TEXT2, lines = 2).apply { gravity = Gravity.CENTER }
        left.addView(step, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(8) })
        val dots = Dots(ctx)
        left.addView(dots, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(28) })
        val message = ctx.tvText(16f, TvColors.TEXT2, lines = 4).apply { gravity = Gravity.CENTER }
        left.addView(message, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(22) })

        // Right: the keys. 1 2 3 / 4 5 6 / 7 8 9 / delete 0 OK.
        val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        card.addView(grid, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(48) })
        val keys = HashMap<Int, Key>()
        val order = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, KEY_DEL, 0, KEY_OK)
        for (r in 0 until 4) {
            val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
            for (c in 0 until 3) {
                val k = order[r * 3 + c]
                val key = Key(ctx, k) { if (SystemClock.uptimeMillis() - openedAt >= CLICK_GUARD_MS) press(k) }
                keys[k] = key
                line.addView(key.view, LinearLayout.LayoutParams(ctx.dp(88), ctx.dp(60)).apply { if (c > 0) marginStart = ctx.dp(12) })
            }
            grid.addView(line, LinearLayout.LayoutParams(-2, -2).apply { if (r > 0) topMargin = ctx.dp(12) })
        }

        fun stepText(): CharSequence = when (rules.step) {
            TvPinRules.Step.ENTER -> face.subtitle ?: ctx.getString(R.string.tv_r3_shell_pin_enter)
            TvPinRules.Step.CHOOSE -> face.subtitle ?: ctx.getString(R.string.tv_r3_shell_pin_choose)
            TvPinRules.Step.CONFIRM -> ctx.getString(R.string.tv_r3_shell_pin_again)
        }

        fun say(text: CharSequence, error: Boolean) {
            message.text = text
            message.setTextColor(if (error) ERROR else TvColors.TEXT2)
        }

        val phone = face.phone?.takeIf { rules.mode == TvPinRules.Mode.ASK && ctx.app.sync.peers.all().any { p -> !p.tv } }

        fun hint() = say(
            listOfNotNull(ctx.getString(R.string.tv_r3_shell_pin_keys_hint), phone?.let { ctx.getString(R.string.tv_sync_unlock) }).joinToString("\n"),
            error = false,
        )

        fun redraw() {
            dots.set(rules.dots, rules.typed.length)
            keys[KEY_OK]?.setReady(rules.ready)
        }

        // "Try again in 30 s", counting down; the pad takes nothing meanwhile.
        val tick = object : Runnable {
            override fun run() {
                val left = lockout.remaining(SystemClock.elapsedRealtime())
                if (left <= 0L) {
                    hint()
                    return
                }
                say(ctx.getString(R.string.tv_r3_shell_pin_wait, ((left + 999) / 1000).toInt()), error = true)
                // Again when the shown second changes.
                root.postDelayed(this, (left % 1000L).let { if (it == 0L) 1000L else it })
            }
        }

        fun shake(then: () -> Unit) {
            val d = ctx.dp(14).toFloat()
            ObjectAnimator.ofFloat(dots, View.TRANSLATION_X, 0f, d, -d, d * 0.7f, -d * 0.7f, d * 0.35f, 0f).apply {
                duration = 380
                doOnEnd(then)
                start()
            }
        }

        val overlay = TvOverlay(activity, root)
        var endAsk: () -> Unit = {}
        fun close(then: () -> Unit) {
            if (closed) return
            closed = true
            busy = true
            endAsk()
            root.removeCallbacks(tick)
            overlay.close { done ->
                card.animate().translationY(ctx.dp(16).toFloat()).scaleX(0.98f).scaleY(0.98f).setDuration(140)
                    .setInterpolator(Motion.ACCELERATE).withEndAction {
                        done()
                        current = null
                        then()
                    }.start()
            }
        }

        // The dots that were typed (with the digit just pressed), filled for the shake before they empty.
        fun showTyped(before: Int, k: Int) {
            val n = before + if (k >= 0) 1 else 0
            val count = maxOf(dots.count, n)
            dots.set(count, minOf(count, n))
        }

        press = press@{ k ->
            if (busy) return@press
            val now = SystemClock.elapsedRealtime()
            val before = rules.typed.length
            val wasWaiting = lockout.remaining(now) > 0L
            val result = when (k) {
                KEY_DEL -> rules.delete()
                KEY_OK -> rules.ok(now)
                else -> rules.digit('0' + k, now)
            }
            keys[k]?.pulse()
            when (result) {
                TvPinRules.Result.Typed -> {
                    redraw()
                    if (message.currentTextColor == ERROR && lockout.remaining(now) <= 0L) hint()
                }
                TvPinRules.Result.Ignored -> Unit
                is TvPinRules.Result.Ok -> {
                    // A beat with every dot filled, then in. Nothing more is taken meanwhile, Back included.
                    busy = true
                    overlay.onBack = {}
                    dots.set(rules.dots, rules.dots)
                    root.postDelayed({ close { onDone(result.pin) } }, 120)
                }
                is TvPinRules.Result.Wrong -> {
                    showTyped(before, k)
                    say(ctx.resources.getQuantityString(R.plurals.tv_r3_shell_pin_wrong, result.left, result.left), error = true)
                    shake { if (!closed) redraw() }
                }
                is TvPinRules.Result.Waiting -> {
                    // The fifth wrong one shakes its dots; a key pressed while waiting just shakes.
                    if (!wasWaiting) showTyped(before, k)
                    shake { if (!closed) redraw() }
                    root.removeCallbacks(tick)
                    tick.run()
                }
                TvPinRules.Result.TooShort -> {
                    say(ctx.getString(R.string.pin_too_short), error = true)
                    shake {}
                }
                TvPinRules.Result.Confirm -> {
                    step.text = stepText()
                    hint()
                    redraw()
                }
                TvPinRules.Result.Mismatch -> {
                    dots.set(dots.count, dots.count)
                    step.text = stepText()
                    say(ctx.getString(R.string.tv_r3_shell_pin_mismatch), error = true)
                    shake { redraw() }
                }
            }
        }

        step.text = stepText()
        hint()
        redraw()
        if (phone != null) {
            endAsk = ctx.app.sync.askPhones(phone) {
                // As the right PIN does; one just typed wins.
                if (!busy && root.isAttachedToWindow) {
                    busy = true
                    overlay.onBack = {}
                    root.removeCallbacks(tick)
                    dots.set(MIN, MIN)
                    root.postDelayed({ close { onDone("") } }, 120)
                }
            }
            // The screen itself went (a recreation asks again).
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) = endAsk()
            })
        }
        overlay.onBack = { close(onCancel) }
        overlay.open()
        // The pad covers everything: the screen behind isn't drawn (a full-screen layer less for a TV GPU).
        overlay.hideBehind()
        current = WeakReference(root)
        if (rules.mode == TvPinRules.Mode.ASK && lockout.remaining(SystemClock.elapsedRealtime()) > 0L) tick.run()
        // In by movement only (no fade of a big layer).
        card.translationY = ctx.dp(28).toFloat()
        card.scaleX = 0.96f
        card.scaleY = 0.96f
        card.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(Motion.DECELERATE).start()
        keys[1]?.view?.requestFocus()
    }

    private fun digitOf(code: Int): Int? = when (code) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
        else -> null
    }

    private fun ObjectAnimator.doOnEnd(then: () -> Unit) = addListener(object : android.animation.AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: android.animation.Animator) = then()
    })

    /** One key: the pill look (SURFACE_HI at rest, white with dark ink when focused, a little larger). */
    private class Key(ctx: Context, k: Int, onClick: () -> Unit) {
        private val bg = GradientDrawable().apply { cornerRadius = ctx.dp(28).toFloat(); setColor(TvColors.SURFACE_HI) }
        private var rest = TvColors.SURFACE_HI
        val view: View = when (k) {
            KEY_DEL -> ImageView(ctx).apply {
                setImageResource(R.drawable.tv_ic_backspace)
                scaleType = ImageView.ScaleType.CENTER
                imageTintList = ColorStateList.valueOf(TvColors.TEXT)
                contentDescription = ctx.getString(R.string.delete)
            }
            KEY_OK -> ctx.tvText(20f, bold = true).apply { setText(android.R.string.ok); gravity = Gravity.CENTER }
            else -> ctx.tvText(26f, bold = true).apply { text = k.toString(); gravity = Gravity.CENTER; typeface = TV_HEAVY }
        }

        init {
            view.isFocusable = true
            view.background = bg
            view.setOnClickListener { onClick() }
            view.setOnFocusChangeListener { _, has -> style(has) }
        }

        private fun style(focused: Boolean) {
            bg.setColor(if (focused) TvColors.FOCUS_FILL else rest)
            val ink = if (focused) TvColors.ON_FOCUS else TvColors.TEXT
            when (val v = view) {
                is ImageView -> v.imageTintList = ColorStateList.valueOf(ink)
                is TextView -> v.setTextColor(ink)
            }
            val s = if (focused) 1.08f else 1f
            view.animate().scaleX(s).scaleY(s).setDuration(160).setInterpolator(Motion.DECELERATE).start()
        }

        /** OK stands out once enough digits are in. */
        fun setReady(ready: Boolean) {
            val next = if (ready) 0xFF4A4A4E.toInt() else TvColors.SURFACE_HI
            if (next == rest) return
            rest = next
            if (!view.isFocused) bg.setColor(rest)
        }

        /** A press shows on the key, also when it came from the remote's own number key. */
        fun pulse() {
            val base = if (view.isFocused) 1.08f else 1f
            view.animate().scaleX(base + 0.1f).scaleY(base + 0.1f).setDuration(70).setInterpolator(Motion.DECELERATE).withEndAction {
                val s = if (view.isFocused) 1.08f else 1f
                view.animate().scaleX(s).scaleY(s).setDuration(140).setInterpolator(Motion.DECELERATE).start()
            }.start()
        }
    }

    /** The PIN's dots: [count] rings, the first [filled] solid. The paint is set afresh for every dot. */
    private class Dots(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val size = ctx.dp(16)
        private val gap = ctx.dp(18)
        private val stroke = ctx.dp(2)
        var count = MIN
            private set
        private var filled = 0

        fun set(count: Int, filled: Int) {
            val relayout = count != this.count
            if (!relayout && filled == this.filled) return
            this.count = count
            this.filled = filled
            if (relayout) requestLayout()
            invalidate()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
            setMeasuredDimension(count * size + (count - 1) * gap + stroke * 2, size + stroke * 2)

        override fun onDraw(canvas: Canvas) {
            val r = size / 2f
            for (i in 0 until count) {
                paint.reset()
                paint.isAntiAlias = true
                val cx = stroke + r + i * (size + gap)
                val cy = stroke + r
                if (i < filled) {
                    paint.style = Paint.Style.FILL
                    paint.color = TvColors.TEXT
                    canvas.drawCircle(cx, cy, r, paint)
                } else {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = stroke.toFloat()
                    paint.color = TvColors.TEXT2
                    canvas.drawCircle(cx, cy, r - stroke / 2f, paint)
                }
            }
        }
    }
}

/**
 * Wrong PINs in a row and the wait after [maxWrong] of them. Times are elapsedRealtime (passed in,
 * so the tests own the clock).
 */
internal class TvPinLockout(private val maxWrong: Int = 5, private val waitMs: Long = 30_000L) {
    var wrong = 0
        private set
    private var until = 0L

    /** Tries left before the wait. */
    val left: Int get() = maxWrong - wrong

    fun remaining(now: Long): Long = (until - now).coerceAtLeast(0L)

    /** A wrong PIN: the wait it starts (0: not yet). */
    fun failed(now: Long): Long {
        wrong++
        if (wrong < maxWrong) return 0L
        wrong = 0
        until = now + waitMs
        return waitMs
    }

    fun passed() {
        wrong = 0
    }
}

/**
 * What the pad does with each key (no Android here: TvPhoneFormTest holds it). ASK checks the PIN
 * as it is typed (4 to 8 digits; the right one opens at once, a wrong one counts on OK or at 8
 * digits); SET takes a new one (OK after 4 or more, or at 8), then the same again: a match is the
 * PIN, a mismatch starts over.
 */
internal class TvPinRules(val mode: Mode, private val lockout: TvPinLockout, private val check: (String) -> Boolean = { false }) {
    enum class Mode { ASK, SET }
    enum class Step { ENTER, CHOOSE, CONFIRM }

    sealed interface Result {
        data object Typed : Result
        data object Ignored : Result
        data class Ok(val pin: String) : Result
        /** [left] more wrong ones before the wait. */
        data class Wrong(val left: Int) : Result
        /** Waiting [ms] (it just started, or it is still on). */
        data class Waiting(val ms: Long) : Result
        data object TooShort : Result
        /** SET: now the same again. */
        data object Confirm : Result
        /** SET: the second didn't match the first: choose again. */
        data object Mismatch : Result
    }

    var step = if (mode == Mode.ASK) Step.ENTER else Step.CHOOSE
        private set
    var typed = ""
        private set
    private var first: String? = null

    /** Dots to draw: as many as the PIN being confirmed, else at least 4 (more as they're typed). */
    val dots: Int get() = first?.takeIf { step == Step.CONFIRM }?.length ?: maxOf(TvPinPad.MIN, typed.length)

    /** Enough digits for OK. */
    val ready: Boolean get() = typed.length >= (first?.takeIf { step == Step.CONFIRM }?.length ?: TvPinPad.MIN)

    fun digit(d: Char, now: Long): Result {
        waiting(now)?.let { return it }
        val max = first?.takeIf { step == Step.CONFIRM }?.length ?: TvPinPad.MAX
        if (typed.length >= max) return Result.Ignored
        typed += d
        return when (step) {
            Step.ENTER -> when {
                typed.length >= TvPinPad.MIN && check(typed) -> pass()
                typed.length == TvPinPad.MAX -> wrong(now)
                else -> Result.Typed
            }
            Step.CHOOSE -> if (typed.length == TvPinPad.MAX) toConfirm() else Result.Typed
            Step.CONFIRM -> if (typed.length == max) compare() else Result.Typed
        }
    }

    fun delete(): Result {
        if (typed.isEmpty()) return Result.Ignored
        typed = typed.dropLast(1)
        return Result.Typed
    }

    fun ok(now: Long): Result {
        waiting(now)?.let { return it }
        return when (step) {
            Step.ENTER -> when {
                typed.length < TvPinPad.MIN -> Result.TooShort
                check(typed) -> pass()
                else -> wrong(now)
            }
            Step.CHOOSE -> if (typed.length < TvPinPad.MIN) Result.TooShort else toConfirm()
            // Not all of it yet: the dots say how many are missing.
            Step.CONFIRM -> if (!ready) Result.Ignored else compare()
        }
    }

    private fun waiting(now: Long): Result? {
        if (mode != Mode.ASK) return null
        val ms = lockout.remaining(now)
        return if (ms > 0L) Result.Waiting(ms) else null
    }

    private fun pass(): Result {
        lockout.passed()
        return Result.Ok(typed)
    }

    private fun wrong(now: Long): Result {
        typed = ""
        val wait = lockout.failed(now)
        return if (wait > 0L) Result.Waiting(wait) else Result.Wrong(lockout.left)
    }

    private fun toConfirm(): Result {
        first = typed
        typed = ""
        step = Step.CONFIRM
        return Result.Confirm
    }

    private fun compare(): Result {
        val pin = typed
        if (pin == first) return Result.Ok(pin)
        typed = ""
        first = null
        step = Step.CHOOSE
        return Result.Mismatch
    }
}
