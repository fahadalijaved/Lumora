package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.stremio.StreamingServices
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.m3e.components.ServiceMarks
import com.fahadali.lumora.ui.settings.ServicesSaver
import com.fahadali.lumora.ui.stremio.AddonsFragment
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** A streaming service's mark, the phone's (our letters on a tile of its colour, never a logo), for a View. */
class TvServiceMark private constructor(private val mark: ServiceMarks.Mark, private val sizePx: Int) : Drawable() {
    private val tile = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mark.tile.toArgb() }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = mark.ink.toArgb()
        typeface = TV_HEAVY
        textAlign = Paint.Align.CENTER
        textSize = sizePx * if (mark.letters.length > 1) 0.46f else 0.6f
    }
    private val box = RectF()

    override fun draw(canvas: Canvas) {
        box.set(bounds)
        canvas.drawRoundRect(box, box.width() * 0.28f, box.width() * 0.28f, tile)
        canvas.drawText(mark.letters, box.centerX(), box.centerY() - (ink.ascent() + ink.descent()) / 2f, ink)
    }

    override fun getIntrinsicWidth() = sizePx
    override fun getIntrinsicHeight() = sizePx
    override fun setAlpha(alpha: Int) = Unit
    // Its colours are the service's: a tint (a lit row's) leaves it alone.
    override fun setColorFilter(filter: ColorFilter?) = Unit
    override fun setTintList(tint: android.content.res.ColorStateList?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** [code]'s mark at [dp], its bounds set; null: a service without one. */
        fun of(context: Context, code: String, dp: Int): Drawable? {
            val px = context.dp(dp)
            return ServiceMarks.ALL[code]?.let { TvServiceMark(it, px) }?.apply { setBounds(0, 0, px, px) }
        }
    }
}

/**
 * Streaming services on the TV: the phone's page as a panel. OK switches one on or off; the switches save themselves a
 * moment after the last one ([ServicesSaver]) and Home then has a row for each. Whose server the lists come from is said
 * before the first switch, and nothing is asked of it until one is on.
 */
object TvServices {
    private const val PANEL_DP = 470

    /** Some service is on for this profile. */
    fun any(context: Context, profileId: Long): Boolean = StreamingServices.picked(context.app.stremioFor(profileId).addons.value).isNotEmpty()

    fun count(context: Context, profileId: Long): Int = StreamingServices.picked(context.app.stremioFor(profileId).addons.value).size

    /** "Netflix, Prime Video", or what the page is for. */
    fun summary(context: Context, profileId: Long): String {
        val on = StreamingServices.picked(context.app.stremioFor(profileId).addons.value)
        return StreamingServices.ALL.filter { it.code in on }.joinToString(", ") { it.name }.ifEmpty { context.getString(R.string.services_summary) }
    }

    fun show(act: ComponentActivity, profileId: Long, onClosed: () -> Unit = {}) {
        val app = act.app
        val root = FrameLayout(act).apply { setBackgroundColor(0x99000000.toInt()); alpha = 0f; isClickable = true }
        val column = TvHaloRow(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(28), act.dp(28), act.dp(28), act.dp(28))
        }
        val scroll = object : ScrollView(act) {
            // Room around the focused row, so the next one always peeks.
            override fun computeScrollDeltaToGetChildRectOnScreen(rect: android.graphics.Rect): Int {
                val room = act.dp(72)
                return super.computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect(rect.left, rect.top - room, rect.right, rect.bottom + room))
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            background = TvLit(TvLight::sheet).apply { cornerRadius = act.dp(28).toFloat() }
            clipToOutline = true
            addView(column)
        }
        root.addView(scroll, FrameLayout.LayoutParams(act.dp(PANEL_DP), -1, Gravity.END).apply { setMargins(0, act.dp(16), 0, act.dp(16)); marginEnd = act.dp(16) })
        column.addView(act.tvText(26f, lines = 2).apply { typeface = TV_TITLE; setText(R.string.services) })
        fun note(text: Int, top: Int, ink: Int) = column.addView(act.tvText(14f, ink, lines = 8).apply { setText(text); setLineSpacing(act.dp(3).toFloat(), 1f) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(top) })
        note(R.string.services_intro, 10, TvColors.TEXT2)

        val switches = StreamingServices.ALL.map { s ->
            val name = act.tvText(18f, bold = true).apply { text = s.name }
            val tick = ImageView(act).apply { setImageResource(R.drawable.tv_ic_check); imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT) }
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(act.dp(16), 0, act.dp(20), 0)
                addView(ImageView(act).apply { setImageDrawable(TvServiceMark.of(act, s.code, 32)); setTag(R.id.tv_no_tint, true) }, LinearLayout.LayoutParams(act.dp(32), act.dp(32)))
                addView(name, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = act.dp(16) })
                addView(tick, LinearLayout.LayoutParams(act.dp(26), act.dp(26)))
            }
            Switch(s.code, row, tick)
        }
        var on = emptySet<String>()
        switches.forEachIndexed { i, sw ->
            TvFocus.row(sw.row, 28f, { if (sw.code in on) androidx.core.graphics.ColorUtils.blendARGB(TvLight.sheet, TvLight.accent, 0.30f) else TvLight.card })
            sw.row.setOnClickListener {
                // A parental PIN is asked where addons are installed; this only says so.
                if (!AddonsFragment.pinRefuses(act)) ServicesSaver.set(app, profileId, if (sw.code in on) on - sw.code else on + sw.code)
            }
            column.addView(sw.row, LinearLayout.LayoutParams(-1, act.dp(58)).apply { topMargin = act.dp(if (i == 0) 18 else 8) })
        }
        note(R.string.services_about, 20, TvColors.TEXT3)

        val overlay = TvOverlay(act, root)
        val job = act.lifecycleScope.launch {
            combine(app.stremioFor(profileId).addons, ServicesSaver.waiting) { addons, waiting -> waiting[profileId] ?: StreamingServices.picked(addons) }.collect { now ->
                on = now
                switches.forEach { it.show(it.code in now) }
            }
        }
        overlay.onBack = {
            job.cancel()
            overlay.close { done ->
                scroll.animate().translationX(act.toEnd(PANEL_DP)).setDuration(200).setInterpolator(Motion.ACCELERATE).start()
                root.animate().alpha(0f).setDuration(220).withEndAction { done(); onClosed() }.start()
            }
        }
        overlay.open()
        scroll.translationX = act.toEnd(PANEL_DP)
        root.animate().alpha(1f).setDuration(180).start()
        scroll.animate().translationX(0f).setDuration(340).setInterpolator(Motion.EMPHASIZED).start()
        switches.first().row.requestFocus()
    }

    private class Switch(val code: String, val row: LinearLayout, val tick: View) {
        fun show(on: Boolean) {
            tick.isVisible = on
            if (!row.isFocused) (row.background as? GradientDrawable)?.setColor(
                if (on) androidx.core.graphics.ColorUtils.blendARGB(TvLight.sheet, TvLight.accent, 0.30f) else TvLight.card,
            )
            row.contentDescription = (row.getChildAt(1) as TextView).text
            androidx.core.view.ViewCompat.setStateDescription(row, row.context.getString(if (on) R.string.tv_on else R.string.tv_off))
        }
    }
}
