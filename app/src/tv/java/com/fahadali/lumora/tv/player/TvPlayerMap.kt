package com.fahadali.lumora.tv.player

import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import com.fahadali.lumora.R
import com.fahadali.lumora.tv.TV_TITLE
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.TvHalo
import com.fahadali.lumora.tv.TvLight
import com.fahadali.lumora.tv.TvLit
import com.fahadali.lumora.tv.TvMapRules
import com.fahadali.lumora.tv.TvMapRules.Spot
import com.fahadali.lumora.tv.TvOverlay
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.Motion

/**
 * The map, over a film (2026-12-23, the owner: "I love the hold back ... implement more ideas like this"): hold Back while it plays, and
 * what is wanted most lies around it the way the arrows do: one press, from anywhere in the film, with the controls down. The film
 * plays on underneath; Back or OK leaves it as it was.
 */
internal class TvPlayerMap(private val act: ComponentActivity, private val places: Map<Spot, Place>) {
    class Place(val icon: Int, val label: String, val go: () -> Unit)

    private var leaving = false
    private val cards = HashMap<Spot, View>()

    private val root = object : FrameLayout(act) {
        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            TvHalo.draw(canvas, child)
            return super.drawChild(canvas, child, drawingTime)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
            val spot = TvMapRules.spot(event.keyCode) ?: return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !leaving) press(spot)
            return true
        }
    }.apply {
        // Places stay with their arrows, whatever way the language reads.
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        clipChildren = false
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        isClickable = true
        alpha = 0f
        background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = act.resources.displayMetrics.widthPixels * 0.62f
            colors = intArrayOf(0x66000000, 0xD9000000.toInt())
        }
        contentDescription = places.entries.joinToString(". ") { it.value.label }
    }
    private val overlay = TvOverlay(act, root)

    fun open() {
        places.forEach { (spot, place) ->
            val card = card(spot, place)
            cards[spot] = card
            val from = act.dp(36).toFloat()
            card.translationX = when (spot) { Spot.LEFT -> -from; Spot.RIGHT -> from; else -> 0f }
            card.translationY = when (spot) { Spot.UP -> -from; Spot.DOWN -> from; else -> 0f }
            card.animate().translationX(0f).translationY(0f).setDuration(320).setInterpolator(Motion.EMPHASIZED).start()
        }
        overlay.onBack = { close {} }
        overlay.open()
        root.requestFocus()
        root.animate().alpha(1f).setDuration(160).start()
    }

    private fun press(spot: Spot) {
        val place = places[spot] ?: return
        leaving = true
        cards[spot]?.let { c ->
            TvHalo.light(c, 1f)
            (c.background as? TvLit)?.setStroke(act.dp(2), TvLight.accent)
            c.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).setInterpolator(Motion.EMPHASIZED).start()
        }
        root.postDelayed({ close(place.go) }, 130)
    }

    private fun close(then: () -> Unit) {
        leaving = true
        overlay.close { done -> root.animate().alpha(0f).setDuration(150).withEndAction { done(); then() }.start() }
    }

    private fun card(spot: Spot, place: Place): View {
        val sign = when (spot) { Spot.UP -> "▲"; Spot.DOWN -> "▼"; Spot.LEFT -> "◀"; Spot.RIGHT -> "▶"; Spot.MIDDLE -> "OK" } + if (spot == Spot.MIDDLE) "" else "︎"
        val key = act.tvText(if (spot == Spot.MIDDLE) 14f else 17f).apply {
            text = sign
            typeface = TV_TITLE
            gravity = Gravity.CENTER
            setTextColor(TvLight.onAccent)
            background = TvLit(TvLight::accent).apply { cornerRadius = act.dp(14).toFloat() }
        }
        val v = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(16), 0, act.dp(26), 0)
            background = TvLit(TvLight::sheet).apply { cornerRadius = act.dp(CARD_H_DP) / 2f; setStroke(act.dp(1), 0x24FFFFFF) }
            addView(key, LinearLayout.LayoutParams(act.dp(42), act.dp(30)))
            addView(ImageView(act).apply { setImageResource(place.icon); imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT) },
                LinearLayout.LayoutParams(act.dp(26), act.dp(26)).apply { marginStart = act.dp(16) })
            addView(act.tvText(19f).apply { typeface = TV_TITLE; text = place.label; maxWidth = act.dp(230) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(12) })
        }
        TvHalo.attach(v, act.dp(CARD_H_DP) / 2f, act.dp(26).toFloat())
        root.addView(v, FrameLayout.LayoutParams(-2, act.dp(CARD_H_DP), when (spot) {
            Spot.UP -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
            Spot.DOWN -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            Spot.LEFT -> Gravity.LEFT or Gravity.CENTER_VERTICAL
            Spot.RIGHT -> Gravity.RIGHT or Gravity.CENTER_VERTICAL
            Spot.MIDDLE -> Gravity.CENTER
        }).apply { val e = act.dp(EDGE_DP); setMargins(e, e, e, e) })
        return v
    }

    private companion object {
        const val CARD_H_DP = 66
        const val EDGE_DP = 48
    }
}
