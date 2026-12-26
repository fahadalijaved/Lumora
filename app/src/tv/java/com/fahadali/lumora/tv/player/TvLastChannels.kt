package com.fahadali.lumora.tv.player

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import coil3.load
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.tv.TV_TITLE
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.TvFocus
import com.fahadali.lumora.tv.TvLight
import com.fahadali.lumora.tv.TvOverlay
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.NowPlaying
import androidx.lifecycle.lifecycleScope

/**
 * OK on a live channel (the owner, 2026-12-26: as TiviMate does): the channels watched last, under what plays now. OK again is
 * the one before this. Down: the controls. It goes by itself when nobody touches it.
 */
internal class TvLastChannels(
    private val act: ComponentActivity,
    private val playlistId: Long,
    playing: ChannelEntity,
    number: Int?,
    now: ProgrammeEntity?,
    private val last: List<ChannelEntity>,
    private val pick: (ChannelEntity) -> Unit,
    private val more: () -> Unit,
    private val closed: () -> Unit,
) {
    private val lines = HashMap<String, android.widget.TextView>()
    private val onNow: NowPlaying = NowPlaying(act.lifecycleScope, act.app.epg, { playlistId }) { say() }
    private val away = Runnable { close() }

    private val root = object : FrameLayout(act) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            removeCallbacks(away)
            postDelayed(away, STAYS_MS)
            if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                close(more)
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }.apply {
        alpha = 0f
        isClickable = true
        clipChildren = false
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0, 0, ColorUtils.setAlphaComponent(TvLight.deep, 0xCC), ColorUtils.setAlphaComponent(TvLight.deep, 0xF2)),
        )
    }
    private val overlay = TvOverlay(act, root)

    init {
        val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        column.addView(act.tvText(26f).apply { typeface = TV_TITLE; text = listOfNotNull(number?.toString(), playing.name).joinToString("  ") }, inset())
        column.addView(act.tvText(15f, TvColors.TEXT2).apply {
            val f = android.text.format.DateFormat.getTimeFormat(act)
            text = now?.let { "${it.title}  ·  ${f.format(java.util.Date(it.startMs))} – ${f.format(java.util.Date(it.endMs))}" }.orEmpty()
            isVisible = text.isNotEmpty()
        }, inset().apply { topMargin = act.dp(4) })
        column.addView(act.tvText(14f, TvColors.TEXT3, bold = true).apply { setText(R.string.tv_iptv_last_channels) }, inset().apply { topMargin = act.dp(18) })
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(act.dp(48), act.dp(12), act.dp(48), act.dp(28)) }
        last.forEach { row.addView(card(it), LinearLayout.LayoutParams(act.dp(CARD_W_DP), act.dp(CARD_H_DP)).apply { marginEnd = act.dp(12) }) }
        column.addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            clipChildren = false
            clipToPadding = false
            addView(row)
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(column, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        say()
        overlay.onBack = { close() }
        overlay.open()
        root.animate().alpha(1f).setDuration(160).start()
        row.getChildAt(0)?.requestFocus()
        root.postDelayed(away, STAYS_MS)
    }

    private fun inset() = LinearLayout.LayoutParams(-1, -2).apply { marginStart = act.dp(48); marginEnd = act.dp(48) }

    private fun card(ch: ChannelEntity): View = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(act.dp(14), act.dp(10), act.dp(14), act.dp(10))
        addView(LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            if (!ch.logo.isNullOrBlank()) addView(ImageView(act).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                // No picture behind the address: no gap in its place.
                load(ch.logo) { listener(onError = { _, _ -> isVisible = false }) }
            }, LinearLayout.LayoutParams(act.dp(46), act.dp(30)).apply { marginEnd = act.dp(10) })
            addView(act.tvText(15f, bold = true).apply { text = ch.name }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2))
        addView(act.tvText(13f, TvColors.TEXT2).also { lines[ch.url] = it }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(8) })
        TvFocus.row(this, 18f)
        setOnClickListener { close { pick(ch) } }
    }

    private fun say() {
        last.forEach { ch -> lines[ch.url]?.text = onNow.get(ch.tvgId)?.title ?: ch.groupTitle }
    }

    fun close(then: () -> Unit = {}) {
        if (!overlay.isOpen) return
        root.removeCallbacks(away)
        overlay.close { done ->
            root.animate().alpha(0f).setDuration(120).withEndAction {
                done()
                closed()
                then()
            }.start()
        }
    }

    companion object {
        const val MOST = 10
        private const val CARD_W_DP = 206
        private const val CARD_H_DP = 84
        private const val STAYS_MS = 8_000L
    }
}
