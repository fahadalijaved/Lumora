package com.fahadali.lumora.tv.player

import android.graphics.Canvas
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.fahadali.lumora.data.stremio.AgeRating
import com.fahadali.lumora.tv.TV_TITLE
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.TvHalo
import com.fahadali.lumora.tv.TvLight
import com.fahadali.lumora.tv.TvLit
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.fadesWhole
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.Motion

/**
 * Who the film is for, at the top right as it begins, in its own light, for a few seconds (2026-12-23, asked for by the owner): the age,
 * the board's own mark, and what kind of film it is. It never takes a key and never comes back in the same film.
 */
internal class TvAgeCard(private val host: FrameLayout) {
    private var view: View? = null

    fun show(rating: AgeRating.Rating, kinds: List<String>) {
        hide()
        val ctx = host.context
        val age = ctx.tvText(21f).apply {
            text = if (rating.age == 0) rating.mark else "${rating.age}+"
            typeface = TV_TITLE
            gravity = Gravity.CENTER
            setTextColor(TvLight.onAccent)
            minWidth = ctx.dp(58)
            setPadding(ctx.dp(12), 0, ctx.dp(12), 0)
            background = TvLit(TvLight::accent).apply { cornerRadius = ctx.dp(20).toFloat() }
        }
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(10), ctx.dp(10), ctx.dp(24), ctx.dp(10))
            background = TvLit(TvLight::sheet).apply { cornerRadius = ctx.dp(30).toFloat(); setStroke(ctx.dp(1), androidx.core.graphics.ColorUtils.setAlphaComponent(TvLight.accent, 0x80)) }
            addView(age, LinearLayout.LayoutParams(-2, ctx.dp(40)))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(ctx.tvText(16f, TvColors.TEXT).apply { typeface = TV_TITLE; text = rating.mark })
                if (kinds.isNotEmpty()) addView(ctx.tvText(13.5f, TvColors.TEXT2).apply { text = kinds.take(3).joinToString(" · ") }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(2) })
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(14) })
        }
        val box = object : FrameLayout(ctx) {
            override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
                TvHalo.draw(canvas, child)
                return super.drawChild(canvas, child, drawingTime)
            }
        }.apply {
            clipChildren = false
            clipToPadding = false
            fadesWhole()
            isFocusable = false
            contentDescription = "${age.text}, ${rating.mark}"
            addView(card, FrameLayout.LayoutParams(-2, -2))
            alpha = 0f
            translationX = ctx.dp(40).toFloat()
        }
        TvHalo.attach(card, ctx.dp(30).toFloat(), ctx.dp(26).toFloat())
        TvHalo.light(card, 1f)
        host.clipChildren = false
        host.addView(box, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.RIGHT).apply { topMargin = ctx.dp(44); rightMargin = ctx.dp(48) })
        view = box
        box.animate().alpha(1f).translationX(0f).setDuration(420).setInterpolator(Motion.EMPHASIZED).withEndAction {
            box.animate().alpha(0f).setStartDelay(STAYS_MS).setDuration(500).withEndAction { if (view === box) hide() }.start()
        }.start()
    }

    fun hide() {
        view?.let { it.animate().cancel(); host.removeView(it) }
        view = null
    }

    private companion object {
        const val STAYS_MS = 6_500L
    }
}
