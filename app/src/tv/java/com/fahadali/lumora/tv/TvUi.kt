package com.fahadali.lumora.tv

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.fahadali.lumora.ui.cine.LumoraFonts
import com.fahadali.lumora.ui.common.Motion

/**
 * The TV app's palette: always dark, artwork-first. What has focus wears the title's own light ([TvLight]: its accent,
 * dark words on it, and a glow), as on the phone (2026-12-22; it was white from 2026-11-07).
 */
object TvColors {
    /** The page without a title's colour; true black with Pure black on (an OLED leaves it unlit). */
    val BG: Int get() = if (com.fahadali.lumora.data.ThemePrefs.pureBlack) 0xFF000000.toInt() else 0xFF0E0E0F.toInt()
    const val SURFACE = 0xFF1C1C1E.toInt()
    const val SURFACE_HI = 0xFF2A2A2D.toInt()
    const val TEXT = 0xFFFFFFFF.toInt()
    const val TEXT2 = 0xC8FFFFFF.toInt()
    const val TEXT3 = 0x8CFFFFFF.toInt()
    const val CHIP = 0x2EFFFFFF
    const val GOLD = 0xFFF5C518.toInt()

    /** A focused button / row / pill: the light's accent, its text and icons in [ON_FOCUS]. */
    val FOCUS_FILL: Int get() = TvLight.accent
    val ON_FOCUS: Int get() = TvLight.onAccent

    /** The one accent (progress, ticks, the chosen item, news). */
    val ACCENT: Int get() = TvLight.accent

    /** A focused card's border and a focused field's rim. */
    val FOCUS_RIM: Int get() = TvLight.accent
}

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).toInt()
fun View.dp(v: Number): Int = context.dp(v)

/** [v] dp towards where lines end: to the right, and to the left in Arabic and Urdu (a panel slides in from its own side). */
fun Context.toEnd(v: Number): Float = dp(v).toFloat() * if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1

/**
 * The TV's faces: [bold] / [heavy] in Roboto Flex for small and dense text, [title] in Lumora's rounded header face (the
 * phone's) for headings, tabs and buttons, which are big enough here to stay crisp. The system sans until [init] has
 * read them. Every TV activity calls [init] before it builds its views.
 */
object TvFonts {
    @Volatile var bold: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        private set
    @Volatile var heavy: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
        private set

    @Volatile var title: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
        private set

    fun init(context: Context) {
        LumoraFonts.init(context)
        LumoraFonts.headerTypeface(context, com.fahadali.lumora.ui.cine.HeaderFace.GOOGLE_SANS_ROUNDED, 700)?.let { title = it }
        // One face for whatever is bold, heading, button or name (a screen with two read as two apps).
        bold = title
        heavy = title
    }
}

val TV_BOLD: Typeface get() = TvFonts.bold
val TV_HEAVY: Typeface get() = TvFonts.heavy
val TV_TITLE: Typeface get() = TvFonts.title

fun Context.tvText(size: Float, color: Int = TvColors.TEXT, bold: Boolean = false, lines: Int = 1) = TextView(this).apply {
    textSize = size
    setTextColor(color)
    if (bold) typeface = TV_BOLD
    maxLines = lines
    ellipsize = android.text.TextUtils.TruncateAt.END
    includeFontPadding = false
}

/**
 * Focus, Lumora's way: a card grows a little inside its title's light (a thin rim and the glow); a button or a row fills
 * with the light. Every change animates on the RenderThread (scale), as one small drawable, or as the baked glow its
 * parent draws ([TvHalo]): no shadows, no layers (TV GPU rules).
 */
object TvFocus {

    /** The focused view's colours again: the light changed while it had focus. */
    private var relight: Pair<java.lang.ref.WeakReference<View>, () -> Unit>? = null

    /** Called by the light's owner after [TvLight.set]. */
    fun relight() {
        val (ref, paint) = relight ?: return
        if (ref.get()?.isFocused == true) paint()
    }

    private fun lit(v: View, has: Boolean, paint: () -> Unit) {
        if (has) relight = java.lang.ref.WeakReference(v) to paint
        else if (relight?.first?.get() === v) relight = null
    }

    /** The glow of a card, a button and a row. */
    private const val CARD_REACH_DP = 20f
    private const val PILL_REACH_DP = 16f
    private const val ROW_REACH_DP = 14f

    /** A tag's chip on a focused (white) row: soft dark, so the chip stays visible. */
    private const val TAG_ON_WHITE = 0x1F000000

    /** A focused card's border (thin and crisp). */
    private const val BORDER_DP = 2f

    /** Posters, episode and channel cards. [onFocus] runs on every change (hero updates). */
    fun card(v: View, radiusDp: Float = 12f, scale: Float = 1.08f, reachDp: Float = CARD_REACH_DP, onFocus: ((Boolean) -> Unit)? = null) {
        v.isFocusable = true
        val stroke = v.dp(BORDER_DP).coerceAtLeast(2)
        val ring = GradientDrawable().apply {
            cornerRadius = v.dp(radiusDp).toFloat() - stroke / 2f
            setStroke(stroke, TvColors.FOCUS_RIM)
        }
        // It draws its stroke inside its own bounds already: on the picture's edge, no sliver of it outside.
        val fg = ring.apply { alpha = 0 }
        v.foreground = fg
        TvHalo.attach(v, v.dp(radiusDp).toFloat(), v.dp(reachDp).toFloat())
        var anim: ValueAnimator? = null
        val colour = {
            ring.setStroke(stroke, TvColors.FOCUS_RIM)
            v.invalidate()
            (v.parent as? View)?.invalidate()
            Unit
        }
        v.setOnFocusChangeListener { _, has ->
            lit(v, has, colour)
            if (has) ring.setStroke(stroke, TvColors.FOCUS_RIM)
            // Never an elevation shadow: slow to render on TV GPUs.
            v.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f)
                .setDuration(if (has) 180 else 150).setInterpolator(Motion.DECELERATE).start()
            anim?.cancel()
            anim = ValueAnimator.ofInt(fg.alpha, if (has) 255 else 0).apply {
                duration = if (has) 160 else 120
                addUpdateListener {
                    val a = it.animatedValue as Int
                    fg.alpha = a
                    TvHalo.light(v, a / 255f)
                }
                start()
            }
            onFocus?.invoke(has)
        }
    }

    /** [v]'s glow, coming and going with its focus (its parent draws it: [TvHalo]). */
    /** The glow alone, for a row that paints itself (TvHalo.attach first). */
    fun glow(v: View, has: Boolean) {
        val from = TvHalo.level(v)
        val to = if (has) 1f else 0f
        if (from == to) return
        ValueAnimator.ofFloat(from, to).apply {
            duration = if (has) 180 else 120
            addUpdateListener {
                // Gone again meanwhile: the newer way wins.
                if (v.isFocused == has) TvHalo.light(v, it.animatedValue as Float)
            }
            start()
        }
    }

    /**
     * A pill button: translucent at rest, filled with the light and glowing when focused.
     * [primary] buttons rest in the accent colour (Play).
     */
    fun pill(v: TextView, primary: Boolean = false, accent: Int = 0) {
        v.isFocusable = true
        val restBg = if (primary) accent else TvColors.CHIP
        val bg = GradientDrawable().apply { cornerRadius = v.dp(28).toFloat(); setColor(restBg) }
        v.background = bg
        v.setTextColor(TvColors.TEXT)
        v.compoundDrawableTintList = ColorStateList.valueOf(TvColors.TEXT)
        TvHalo.attach(v, v.dp(28).toFloat(), v.dp(PILL_REACH_DP).toFloat())
        val colour = {
            val has = v.isFocused
            bg.setColor(if (has) TvColors.FOCUS_FILL else restBg)
            val fgc = if (has) TvColors.ON_FOCUS else TvColors.TEXT
            v.setTextColor(fgc)
            v.compoundDrawableTintList = ColorStateList.valueOf(fgc)
            (v.parent as? View)?.invalidate()
            Unit
        }
        v.setOnFocusChangeListener { _, has ->
            lit(v, has, colour)
            colour()
            glow(v, has)
            v.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f)
                .setDuration(180).setInterpolator(Motion.EMPHASIZED).start()
        }
    }

    /** A round icon button's focus ([tvIconButton]). */
    fun disc(v: android.widget.ImageView, bg: GradientDrawable, rest: ColorStateList?) {
        TvHalo.attach(v, v.dp(28).toFloat(), v.dp(PILL_REACH_DP).toFloat())
        val colour = {
            val has = v.isFocused
            bg.setColor(if (has) TvColors.FOCUS_FILL else TvColors.CHIP)
            v.imageTintList = if (has) ColorStateList.valueOf(TvColors.ON_FOCUS) else rest
            (v.parent as? View)?.invalidate()
            Unit
        }
        v.setOnFocusChangeListener { _, has ->
            lit(v, has, colour)
            colour()
            glow(v, has)
            v.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f)
                .setDuration(160).setInterpolator(Motion.EMPHASIZED).start()
        }
    }

    /**
     * A list row (settings, sources, groups): the page's own colour a step up at rest ([rest]: another), filled with the
     * light when focused, glowing where its list draws it ([TvHaloList]).
     */
    fun row(v: View, radiusDp: Float = 16f, rest: (() -> Int)? = null, onFocus: ((Boolean) -> Unit)? = null) {
        v.isFocusable = true
        fun atRest() = rest?.invoke() ?: TvLight.card
        val bg = GradientDrawable().apply { cornerRadius = v.dp(radiusDp).toFloat(); setColor(atRest()) }
        v.background = bg
        TvHalo.attach(v, v.dp(radiusDp).toFloat(), v.dp(ROW_REACH_DP).toFloat())
        TvLight.follow(v) {
            val has = v.isFocused
            bg.setColor(if (has) TvColors.FOCUS_FILL else atRest())
            // Only then: at rest its words may have been bound since.
            if (has) tint(v, TvColors.ON_FOCUS)
        }
        v.setOnFocusChangeListener { _, has ->
            bg.setColor(if (has) TvColors.FOCUS_FILL else atRest())
            tint(v, if (has) TvColors.ON_FOCUS else null)
            // The fill and the glow say it; growing too moved a wide row's words sideways on every press.
            glow(v, has)
            onFocus?.invoke(has)
        }
    }

    /** Text and icons inside a focused, lit row go dark (each keeps its own colour otherwise). */
    private fun tint(v: View, color: Int?) {
        when (v) {
            is TextView -> {
                (v.getTag(com.fahadali.lumora.R.id.tv_tag_rest) as? Int)?.let { rest ->
                    (v.background as? GradientDrawable)?.setColor(if (color != null) TAG_ON_WHITE else rest)
                }
                if (v.getTag(com.fahadali.lumora.R.id.tv_no_tint) != null) return
                val saved = v.getTag(com.fahadali.lumora.R.id.tv_saved_color) as? Int ?: v.currentTextColor.also {
                    v.setTag(com.fahadali.lumora.R.id.tv_saved_color, it)
                }
                v.setTextColor(color ?: saved)
            }
            is android.widget.ImageView -> {
                val saved = v.getTag(com.fahadali.lumora.R.id.tv_saved_color) as? ColorStateList
                    ?: (v.imageTintList ?: ColorStateList.valueOf(TvColors.TEXT)).also { v.setTag(com.fahadali.lumora.R.id.tv_saved_color, it) }
                if (v.getTag(com.fahadali.lumora.R.id.tv_no_tint) == null) v.imageTintList = color?.let(ColorStateList::valueOf) ?: saved
            }
            is android.view.ViewGroup -> for (i in 0 until v.childCount) tint(v.getChildAt(i), color)
        }
    }
}

/** "▶  Play" style pill with an icon. */
fun Context.tvPill(label: CharSequence, icon: Int? = null, primary: Boolean = false, accent: Int = 0): TextView =
    TextView(this).apply {
        text = label
        textSize = 16f
        typeface = TV_TITLE
        gravity = Gravity.CENTER
        includeFontPadding = false
        maxLines = 1
        setPadding(dp(26), 0, dp(28), 0)
        minHeight = dp(52)
        minWidth = dp(52)
        if (icon != null) {
            val d = ContextCompat.getDrawable(this@tvPill, icon)?.mutate()
            d?.setBounds(0, 0, dp(22), dp(22))
            setCompoundDrawablesRelative(d, null, null, null)
            compoundDrawablePadding = dp(10)
        }
        TvFocus.pill(this, primary, accent)
    }

/**
 * A round icon button (Nuvio's title-page actions: My List, Watched, Trailer): a translucent disc
 * at rest, lit with a dark icon when focused, a little bigger. [label] is read out (no text shown).
 * [keepIconColour]: a coloured icon (the watched tick) keeps its own colours at rest.
 */
fun Context.tvIconButton(icon: Int, label: CharSequence, keepIconColour: Boolean = false): android.widget.ImageView =
    android.widget.ImageView(this).apply {
        setImageResource(icon)
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(14), dp(14), dp(14), dp(14))
        contentDescription = label
        isFocusable = true
        val bg = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(TvColors.CHIP) }
        background = bg
        val rest = if (keepIconColour) null else ColorStateList.valueOf(TvColors.TEXT)
        imageTintList = rest
        TvFocus.disc(this, bg, rest)
    }

/** A horizontal bar of pills with even gaps. */
fun Context.tvButtonRow(vararg buttons: View): LinearLayout = TvHaloRow(this).apply {
    says = true
    orientation = LinearLayout.HORIZONTAL
    // A gap between those in sight: a margin of their own left one before the first when those before it were hidden.
    // (A row filled by its page has the page's own gaps.)
    if (buttons.isNotEmpty()) showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    dividerDrawable = GradientDrawable().apply { setSize(dp(14), 1); setColor(0) }
    buttons.forEach { b -> addView(b, LinearLayout.LayoutParams(-2, dp(52))) }
}

/** A small rounded tag ("4K", "HDR", "IMDb 7.8"). */
fun Context.tvTag(text: String, bg: Int = TvColors.CHIP, fg: Int = TvColors.TEXT): TextView = TextView(this).apply {
    this.text = text
    textSize = 12f
    typeface = TV_BOLD
    setTextColor(fg)
    includeFontPadding = false
    setPadding(dp(9), dp(5), dp(9), dp(5))
    background = GradientDrawable().apply { cornerRadius = dp(7).toFloat(); setColor(bg) }
    setTag(com.fahadali.lumora.R.id.tv_tag_rest, bg)
}

/**
 * [text] without emoji / pictographs (addons put 📄, 💾, 👤 in release names): they read as clip
 * art on a TV. Letters, digits and punctuation stay.
 */
fun tvPlainText(text: String): String {
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        val pictograph = cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF ||
            cp == 0xFE0F || cp == 0x200D || (cp in 0x2190..0x21FF && Character.getType(cp) == Character.OTHER_SYMBOL.toInt())
        if (!pictograph) out.appendCodePoint(cp)
        i += Character.charCount(cp)
    }
    return out.toString().replace(Regex(" {2,}"), " ").trim()
}

/** An avatar without a picture (an IPTV profile): a neutral disc, never One UI's blue-purple. */
internal const val AVATAR_TOP = 0xFF4A4A50.toInt()
internal const val AVATAR_BOTTOM = 0xFF2A2A2E.toInt()
