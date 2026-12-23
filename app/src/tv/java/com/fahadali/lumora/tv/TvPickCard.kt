package com.fahadali.lumora.tv

import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import coil3.load
import coil3.request.crossfade
import coil3.request.placeholder
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.lumen.PaletteStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pick for me: one title on a card of its own, in its own picture and light, and why it is this one. Play, something else, its
 * page, or never again. "Something else" turns the card over to the next one without leaving. (It was a side panel of words:
 * "Pick for me doesnt show the show/movies pic", the owner on his TV, 2026-12-23.)
 */
internal class TvPickCard(private val act: TvMainActivity, picks: List<Pick>, private val onClosed: () -> Unit) {
    class Pick(val ch: ChannelEntity, val why: String)

    private val left = picks.toMutableList()
    private var at = 0
    private var job: Job? = null
    private var shownArt: String? = null

    private val art = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val why = act.tvText(15f, TvColors.ACCENT, lines = 2).apply { typeface = TV_TITLE }
    private val logo = TvLogoView(act)
    private val title = act.tvText(34f, lines = 2).apply { typeface = TV_TITLE }
    private val meta = act.tvText(16f, TvColors.TEXT)
    private val about = act.tvWords(15f, TvColors.TEXT2, 4).apply { setLineSpacing(0f, 1.16f) }
    private val play = act.tvPill(act.getString(R.string.play), R.drawable.tv_ic_play)
    private val another = act.tvPill(act.getString(R.string.pick_another), R.drawable.tv_ic_dice)
    private val details = act.tvIconButton(R.drawable.tv_ic_info, act.getString(R.string.action_details))
    private val never = act.tvIconButton(R.drawable.tv_ic_not_for_me, act.getString(R.string.not_for_me))

    private val words = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.BOTTOM
        clipChildren = false
        clipToPadding = false
        fadesWhole()
        addView(why, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(12) })
        addView(logo, LinearLayout.LayoutParams(act.dp(300), act.dp(LOGO_H_DP)))
        addView(title, LinearLayout.LayoutParams(-1, -2))
        addView(meta, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(14) })
        addView(about, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(8) })
    }

    /** The picture and the dark it ends in, cut to the card; the words and the buttons' glow aren't. */
    private val picture = FrameLayout(act).apply {
        background = TvLit(TvLight::card).apply { cornerRadius = act.dp(RADIUS_DP).toFloat() }
        clipToOutline = true
        addView(art, FrameLayout.LayoutParams(-1, -1))
        addView(View(act).apply {
            background = GradientDrawable(
                if (act.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) GradientDrawable.Orientation.RIGHT_LEFT else GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xF2000000.toInt(), 0xB8000000.toInt(), 0x14000000),
            )
        }, FrameLayout.LayoutParams(-1, -1))
        addView(View(act).apply { background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xD9000000.toInt(), 0)) },
            FrameLayout.LayoutParams(-1, act.dp(170), Gravity.BOTTOM))
    }
    private val edge = GradientDrawable().apply { cornerRadius = act.dp(RADIUS_DP).toFloat() }

    private val card = FrameLayout(act).apply {
        clipChildren = false
        clipToPadding = false
        addView(picture, FrameLayout.LayoutParams(-1, -1))
        addView(View(act).apply { background = edge }, FrameLayout.LayoutParams(-1, -1))
        addView(words, FrameLayout.LayoutParams(act.dp(WORDS_W_DP), -1).apply { marginStart = act.dp(PAD_DP); topMargin = act.dp(PAD_DP); bottomMargin = act.dp(PAD_DP + 52 + 20) })
        addView(act.tvButtonRow(play, another, details, never), FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { marginStart = act.dp(PAD_DP); bottomMargin = act.dp(PAD_DP) })
    }
    private val root = object : FrameLayout(act) {
        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            TvHalo.draw(canvas, child)
            return super.drawChild(canvas, child, drawingTime)
        }
    }.apply {
        setBackgroundColor(0xCC000000.toInt())
        isClickable = true
        clipChildren = false
        alpha = 0f
        addView(card, FrameLayout.LayoutParams(act.dp(CARD_W_DP), act.dp(CARD_H_DP), Gravity.CENTER))
    }
    private val overlay = TvOverlay(act, root)

    fun open() {
        TvHalo.attach(card, act.dp(RADIUS_DP).toFloat(), act.dp(44).toFloat())
        TvHalo.light(card, 1f)
        play.setOnClickListener {
            val ch = left[at].ch
            close { if (ch.kind == Kind.SERIES) TvNav.open(act, ch) else TvPeek.play(act, ch, resume = false) }
        }
        another.setOnClickListener { turn() }
        details.setOnClickListener { val ch = left[at].ch; close { TvNav.open(act, ch) } }
        never.setOnClickListener {
            val ch = left[at].ch
            TvRowsSource.turnDown(act, ch)
            TvNotice.show(act, act.getString(R.string.not_for_me_done, Titles.clean(ch.name)))
            left.removeAt(at)
            if (left.isEmpty()) close() else { at--; turn() }
        }
        overlay.onBack = { close() }
        overlay.open()
        show()
        play.requestFocus()
        card.scaleX = 0.94f
        card.scaleY = 0.94f
        card.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(Motion.EMPHASIZED).start()
        root.animate().alpha(1f).setDuration(200).start()
    }

    private fun close(then: () -> Unit = {}) = overlay.close { done ->
        job?.cancel()
        root.animate().alpha(0f).setDuration(180).withEndAction { done(); onClosed(); then() }.start()
    }

    /** On to the next one: the words go and come back, the picture fades over. */
    private fun turn() {
        at = (at + 1).mod(left.size)
        words.animate().cancel()
        words.animate().alpha(0f).setDuration(130).withEndAction { show(); words.animate().alpha(1f).setDuration(240).start() }.start()
    }

    private fun show() {
        val pick = left[at]
        val ch = pick.ch
        another.isVisible = left.size > 1
        why.text = pick.why
        title.text = Titles.clean(ch.name)
        title.isVisible = true
        logo.isVisible = false
        val series = ch.kind == Kind.SERIES
        play.setText(if (series) R.string.cine_grids_quick_episodes else R.string.play)
        // The list's own mark where OK opens the episodes, as on Home's big card.
        play.compoundDrawablesRelative[0]?.let { was ->
            androidx.core.content.ContextCompat.getDrawable(act, if (series) R.drawable.tv_ic_list else R.drawable.tv_ic_play)?.mutate()?.let { d ->
                d.bounds = was.bounds
                play.setCompoundDrawablesRelative(d, null, null, null)
            }
        }
        tell(TvMeta.cached(ch))
        job?.cancel()
        job = act.lifecycleScope.launch {
            launch { light(ch) }
            val quick = if (Stremio.parseKey(ch.url) != null) TitleArt.backdrop(ch.url) else null
            if (quick != null) paint(quick)
            launch { logoOf(ch, TvMeta.cached(ch)?.logo) }
            val info = try { TvMeta.of(act, ch) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            tell(info)
            if (quick == null) paint(info?.wide ?: info?.backdrop ?: ch.logo)
            if (!logo.isVisible) logoOf(ch, info?.logo)
        }
    }

    private fun tell(info: TvMeta.Info?) {
        val line = listOfNotNull(info?.year, info?.runtime, info?.rating?.takeIf { it.isNotBlank() }?.let { "★ " + it.removePrefix("★ ") }, info?.genres?.take(2)?.joinToString(", ")?.ifBlank { null })
        meta.text = line.joinToString("  ·  ")
        meta.isVisible = line.isNotEmpty()
        about.text = info?.description.orEmpty()
        about.isVisible = !info?.description.isNullOrBlank()
    }

    private fun paint(url: String?) {
        if (url == null || url == shownArt) return
        shownArt = url
        val before = art.drawable
        art.load(url) {
            crossfade(320)
            // The one before stays under it: no flash of the bare card in between.
            placeholder(before)
        }
    }

    private suspend fun logoOf(ch: ChannelEntity, own: String?) {
        for (url in listOfNotNull(TitleArt.logo(ch.url), own).filter { it.isNotBlank() }.distinct()) {
            val b = ArtPrefetch.awaitLogo(act, url) ?: continue
            logo.setImageBitmap(withContext(Dispatchers.Default) { TvArt.ink(b) } ?: b)
            logo.isVisible = true
            title.isVisible = false
            return
        }
    }

    /** The whole screen wears its colours while it is offered. */
    private suspend fun light(ch: ChannelEntity) {
        val key = PaletteStore.keyFor(ch.url)
        val p = PaletteStore.cached(key) ?: PaletteStore.of(act, key, TitleArt.backdrop(ch.url), ch.logo)
        if (p != null && overlay.isOpen) act.light(p, TitleArt.backdrop(ch.url), ch.logo)
        why.setTextColor(TvLight.accent)
        edge.setStroke(act.dp(1.5f), ColorUtils.setAlphaComponent(TvLight.accent, 0x99))
        TvHalo.light(card, 1f)
        root.invalidate()
    }

    private companion object {
        const val CARD_W_DP = 780
        const val CARD_H_DP = 420
        const val RADIUS_DP = 32
        const val PAD_DP = 36
        const val WORDS_W_DP = 430
        const val LOGO_H_DP = 84
    }
}
