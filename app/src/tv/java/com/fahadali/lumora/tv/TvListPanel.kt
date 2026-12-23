package com.fahadali.lumora.tv

import android.content.res.ColorStateList
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.Motion

/**
 * A panel from the right with rows that are on or off, or do something: plugins, addons to add, the rows of Home, the voice's
 * languages. [fill] writes it; again whenever something changed ([refresh]): the row in focus keeps it, by its key.
 */
internal class TvListPanel(private val act: ComponentActivity, private val title: String, private val fill: TvListPanel.() -> Unit) {
    private val root = FrameLayout(act).apply { setBackgroundColor(0x99000000.toInt()); alpha = 0f; isClickable = true }
    private val column = TvHaloRow(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(act.dp(28), act.dp(28), act.dp(28), act.dp(28))
    }
    private val scroll = object : ScrollView(act) {
        // Room around the focused row, so the next one always peeks; the first one brings the title along.
        override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int {
            val first = (0 until column.childCount).map { column.getChildAt(it) }.firstOrNull { it.isFocusable }
            // Not laid out yet: everything is at 0, and the list would jump to its top.
            if (first == null || first.height == 0) return 0
            if (rect.top in first.top..first.bottom) return -scrollY
            val room = act.dp(72)
            return super.computeScrollDeltaToGetChildRectOnScreen(Rect(rect.left, rect.top - room, rect.right, rect.bottom + room))
        }
    }.apply {
        isVerticalScrollBarEnabled = false
        isFocusable = false
        clipToPadding = false
        background = TvLit(TvLight::sheet).apply { cornerRadius = act.dp(28).toFloat() }
        clipToOutline = true
        addView(column)
    }
    private val overlay = TvOverlay(act, root)
    private var onClosed: () -> Unit = {}
    val isOpen: Boolean get() = overlay.isOpen

    init {
        root.addView(scroll, FrameLayout.LayoutParams(act.dp(PANEL_DP), -1, Gravity.END).apply { setMargins(0, act.dp(16), 0, act.dp(16)); marginEnd = act.dp(16) })
    }

    fun open(onClosed: () -> Unit = {}): TvListPanel {
        this.onClosed = onClosed
        write()
        overlay.onBack = { close() }
        overlay.open()
        scroll.translationX = act.toEnd(PANEL_DP)
        root.animate().alpha(1f).setDuration(180).start()
        scroll.animate().translationX(0f).setDuration(340).setInterpolator(Motion.EMPHASIZED).start()
        land(null)
        return this
    }

    fun close(then: () -> Unit = {}) = overlay.close { done ->
        scroll.animate().translationX(act.toEnd(PANEL_DP)).setDuration(200).setInterpolator(Motion.ACCELERATE).start()
        root.animate().alpha(0f).setDuration(220).withEndAction { done(); onClosed(); then() }.start()
    }

    /** Written again as things are now. */
    fun refresh() {
        if (!overlay.isOpen) return
        val key = column.findFocus()?.tag
        val at = (0 until column.childCount).firstOrNull { column.getChildAt(it).isFocused }
        val y = scroll.scrollY
        write()
        scroll.scrollTo(0, y)
        // The panel itself has it: it opened before its rows were here.
        if (key != null || root.isFocused || !root.hasFocus()) land(key, at)
        column.findFocus()?.let { v ->
            v.doOnLayout { it.post { if (it.isFocused) { scroll.scrollTo(0, y); it.requestRectangleOnScreen(Rect(0, 0, it.width, it.height), true) } } }
        }
    }

    private fun write() {
        column.removeAllViews()
        column.addView(act.tvText(26f, lines = 2).apply { typeface = TV_TITLE; text = title })
        fill()
    }

    private fun land(key: Any?, at: Int? = null) {
        val rows = (0 until column.childCount).map { column.getChildAt(it) }
        val v = rows.firstOrNull { it.isFocusable && key != null && it.tag == key } ?: at?.let { i -> rows.drop(i).firstOrNull { it.isFocusable } } ?: rows.firstOrNull { it.isFocusable }
        // Nothing to stand on yet: the panel itself has it, so Back works and nothing behind is lit.
        root.isFocusable = v == null
        root.defaultFocusHighlightEnabled = false
        if (v == null) root.requestFocus() else v.requestFocus()
    }

    fun note(text: String, top: Int = 10, dim: Boolean = false) {
        column.addView(act.tvText(14f, if (dim) TvColors.TEXT3 else TvColors.TEXT2, lines = 10).apply { this.text = text; setLineSpacing(act.dp(3).toFloat(), 1f) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(top) })
    }

    fun head(text: String) {
        column.addView(act.tvText(15f, TvColors.TEXT3, bold = true, lines = 2).apply { this.text = text }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(26); bottomMargin = act.dp(2); marginStart = act.dp(6) })
    }

    /** [on]: ticked or not; null: a row that does something. */
    fun row(key: String, title: String, line: String? = null, icon: Int? = null, on: Boolean? = null, able: Boolean = true, onOk: () -> Unit) {
        val name: TextView = act.tvText(17f, TvColors.TEXT, bold = true).apply { text = title; textAlignment = View.TEXT_ALIGNMENT_VIEW_START }
        val under = act.tvText(13f, TvColors.TEXT2, lines = 2).apply { text = line.orEmpty(); isVisible = !line.isNullOrBlank(); textAlignment = View.TEXT_ALIGNMENT_VIEW_START }
        val row = LinearLayout(act).apply {
            tag = key
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = act.dp(58)
            setPadding(act.dp(18), act.dp(10), act.dp(18), act.dp(10))
            alpha = if (able) 1f else 0.5f
            if (icon != null) addView(ImageView(act).apply { setImageResource(icon); imageTintList = ColorStateList.valueOf(TvColors.TEXT) }, LinearLayout.LayoutParams(act.dp(24), act.dp(24)).apply { marginEnd = act.dp(16) })
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(name, LinearLayout.LayoutParams(-1, -2))
                addView(under, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(4) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (on == true) addView(ImageView(act).apply { setImageResource(R.drawable.tv_ic_check); imageTintList = ColorStateList.valueOf(TvColors.TEXT) }, LinearLayout.LayoutParams(act.dp(24), act.dp(24)).apply { marginStart = act.dp(12) })
        }
        TvFocus.row(row, 22f, { if (on == true) ColorUtils.blendARGB(TvLight.sheet, TvLight.accent, 0.30f) else TvLight.card })
        if (on != null) androidx.core.view.ViewCompat.setStateDescription(row, act.getString(if (on) R.string.tv_on else R.string.tv_off))
        row.setOnClickListener { if (able) onOk() }
        column.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(8) })
    }

    private companion object {
        const val PANEL_DP = 540
    }
}
