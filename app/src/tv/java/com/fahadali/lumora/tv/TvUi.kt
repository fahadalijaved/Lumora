package com.fahadali.lumora.tv

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.fahadali.lumora.ui.cine.LumoraFonts
import com.fahadali.lumora.ui.common.Motion

/**
 * The TV app's palette: always dark, artwork-first, a neutral near-black page (Nuvio-like). Focus is
 * Nuvio-style (2026-11-07, the owner: the glow "just looks bad on tv"): the focused thing turns
 * white with dark text; cards grow a little with a thin white border.
 */
object TvColors {
    const val BG = 0xFF0E0E0F.toInt()
    const val SURFACE = 0xFF1C1C1E.toInt()
    const val SURFACE_HI = 0xFF2A2A2D.toInt()
    const val TEXT = 0xFFFFFFFF.toInt()
    const val TEXT2 = 0xC8FFFFFF.toInt()
    const val TEXT3 = 0x8CFFFFFF.toInt()
    const val CHIP = 0x2EFFFFFF
    const val GOLD = 0xFFF5C518.toInt()

    /** A focused button / row / pill: white, its text and icons in [ON_FOCUS]. */
    const val FOCUS_FILL = 0xFFFFFFFF.toInt()
    const val ON_FOCUS = 0xFF111114.toInt()

    /** The one accent (progress, ticks, the chosen item, news): white, the artwork is the colour. */
    const val ACCENT = 0xFFFFFFFF.toInt()

    /** A focused card's border and a focused field's rim. */
    const val FOCUS_RIM = 0xFFFFFFFF.toInt()
}

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).toInt()
fun View.dp(v: Number): Int = context.dp(v)

/**
 * The TV's faces: bold text in Roboto Flex (a clean neutral sans, Nuvio-like; the rounded header face
 * read soft at 10 feet), the system sans until [init] has read it. Every TV activity calls [init]
 * before it builds its views.
 */
object TvFonts {
    @Volatile var bold: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        private set
    @Volatile var heavy: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
        private set

    fun init(context: Context) {
        LumoraFonts.init(context)
        if (LumoraFonts.baseOrNull() == null) return
        bold = LumoraFonts.typeface(600)
        heavy = LumoraFonts.typeface(700)
    }
}

val TV_BOLD: Typeface get() = TvFonts.bold
val TV_HEAVY: Typeface get() = TvFonts.heavy

fun Context.tvText(size: Float, color: Int = TvColors.TEXT, bold: Boolean = false, lines: Int = 1) = TextView(this).apply {
    textSize = size
    setTextColor(color)
    if (bold) typeface = TV_BOLD
    maxLines = lines
    ellipsize = android.text.TextUtils.TruncateAt.END
    includeFontPadding = false
}

/**
 * Focus, Nuvio-style: cards grow a little and get a thin white border; buttons and rows turn white
 * with dark text. Every change animates on the RenderThread (scale) or as one small drawable (no
 * shadows, no layers: TV GPU rules).
 */
object TvFocus {

    /** A tag's chip on a focused (white) row: soft dark, so the chip stays visible. */
    private const val TAG_ON_WHITE = 0x1F000000

    /** A focused card's border (thin and crisp). */
    private const val BORDER_DP = 2f

    /** The veil over a card at rest (Ambient's spotlight): black at about a quarter. */
    private const val SPOT_VEIL = 0x47000000

    /** Posters, episode and channel cards. [onFocus] runs on every change (hero updates). */
    fun card(v: View, radiusDp: Float = 12f, scale: Float = 1.08f, onFocus: ((Boolean) -> Unit)? = null) {
        v.isFocusable = true
        val stroke = v.dp(BORDER_DP).coerceAtLeast(2)
        val ring = GradientDrawable().apply {
            cornerRadius = v.dp(radiusDp).toFloat() - stroke / 2f
            setStroke(stroke, TvColors.FOCUS_RIM)
        }
        val fg = InsetDrawable(ring, stroke / 2).apply { alpha = 0 }
        // Spotlight (Ambient): every card at rest sits under a light veil, the focused one in full
        // light. One rounded rect drawn over the card (no alpha on the view: that would be a layer).
        val veil = GradientDrawable().apply { cornerRadius = v.dp(radiusDp).toFloat(); setColor(SPOT_VEIL) }
        v.foreground = android.graphics.drawable.LayerDrawable(arrayOf(veil, fg))
        var anim: ValueAnimator? = null
        v.setOnFocusChangeListener { _, has ->
            // Scale + border only: elevation shadows are slow to render on TV GPUs.
            v.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f)
                .setDuration(if (has) 180 else 150).setInterpolator(Motion.DECELERATE).start()
            anim?.cancel()
            anim = ValueAnimator.ofInt(fg.alpha, if (has) 255 else 0).apply {
                duration = if (has) 160 else 120
                addUpdateListener {
                    val lit = it.animatedValue as Int
                    fg.alpha = lit
                    veil.alpha = 255 - lit
                }
                start()
            }
            onFocus?.invoke(has)
        }
    }

    /**
     * A pill button: translucent at rest, solid white with dark text when focused.
     * [primary] buttons rest in the accent colour (Play).
     */
    fun pill(v: TextView, primary: Boolean = false, accent: Int = 0) {
        v.isFocusable = true
        val restBg = if (primary) accent else TvColors.CHIP
        val bg = GradientDrawable().apply { cornerRadius = v.dp(28).toFloat(); setColor(restBg) }
        v.background = bg
        v.setTextColor(TvColors.TEXT)
        v.compoundDrawableTintList = ColorStateList.valueOf(TvColors.TEXT)
        v.setOnFocusChangeListener { _, has ->
            bg.setColor(if (has) TvColors.FOCUS_FILL else restBg)
            val fgc = if (has) TvColors.ON_FOCUS else TvColors.TEXT
            v.setTextColor(fgc)
            v.compoundDrawableTintList = ColorStateList.valueOf(fgc)
            v.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f)
                .setDuration(180).setInterpolator(Motion.EMPHASIZED).start()
        }
    }

    /** A list row (settings, sources, groups): surface at rest, white with dark text when focused. */
    fun row(v: View, radiusDp: Float = 16f, rest: Int = TvColors.SURFACE, onFocus: ((Boolean) -> Unit)? = null) {
        v.isFocusable = true
        val bg = GradientDrawable().apply { cornerRadius = v.dp(radiusDp).toFloat(); setColor(rest) }
        v.background = bg
        v.setOnFocusChangeListener { _, has ->
            bg.setColor(if (has) TvColors.FOCUS_FILL else rest)
            tint(v, if (has) TvColors.ON_FOCUS else null)
            v.animate().scaleX(if (has) 1.02f else 1f).scaleY(if (has) 1.02f else 1f)
                .setDuration(160).setInterpolator(Motion.EMPHASIZED).start()
            onFocus?.invoke(has)
        }
    }

    /** Text and icons inside a focused white row go dark (each keeps its own colour otherwise). */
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
        typeface = TV_BOLD
        gravity = Gravity.CENTER
        includeFontPadding = false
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
 * at rest, white with a dark icon when focused, a little bigger. [label] is read out (no text shown).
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
        setOnFocusChangeListener { _, has ->
            bg.setColor(if (has) TvColors.FOCUS_FILL else TvColors.CHIP)
            imageTintList = if (has) ColorStateList.valueOf(TvColors.ON_FOCUS) else rest
            animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f)
                .setDuration(160).setInterpolator(Motion.EMPHASIZED).start()
        }
    }

/** A horizontal bar of pills with even gaps. */
fun Context.tvButtonRow(vararg buttons: View): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    clipChildren = false
    clipToPadding = false
    buttons.forEachIndexed { i, b ->
        addView(b, LinearLayout.LayoutParams(-2, dp(52)).apply { if (i > 0) marginStart = dp(14) })
    }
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
