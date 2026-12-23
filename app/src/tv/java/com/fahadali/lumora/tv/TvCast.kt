package com.fahadali.lumora.tv

import android.content.Context
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.details.PersonRole
import com.fahadali.lumora.ui.details.PersonRows
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Someone in a title: who they play in it ([character]), or what they did ([role]). */
data class TvPerson(val name: String, val role: PersonRole, val character: String?, val photo: String?)

/**
 * The people of a title, as the phone's page has them (2026-12-23, the owner: "the movie page doesnt show actors"): round
 * photos, or initials where no addon has one, with who they play under the name; the director comes last. OK on one shows
 * what else they are in ([TvPersonPanel]). A row like the page's others: it lines up at the content's left edge.
 */
class TvCastRow(context: Context, contentStart: Int, private val onPerson: (TvPerson) -> Unit) : LinearLayout(context) {
    private val people = People()
    val list: RecyclerView = TvHaloList(context).apply {
        // It moves only when it has to, with the next one always in view: a short cast stays where it is.
        layoutManager = object : LinearLayoutManager(context, RecyclerView.HORIZONTAL, false) {
            override fun requestChildRectangleOnScreen(parent: RecyclerView, child: View, rect: Rect, immediate: Boolean, focusedChildVisible: Boolean): Boolean {
                val room = dp(COLUMN_DP + 8)
                return super.requestChildRectangleOnScreen(parent, child, Rect(rect.left - room, rect.top, rect.right + room, rect.bottom), immediate, focusedChildVisible)
            }
        }
        adapter = people
        itemAnimator = null
        overScrollMode = View.OVER_SCROLL_NEVER
        clipChildren = false
        clipToPadding = false
        // The photo is narrower than its column: the first one still starts under the header.
        val start = contentStart - dp((COLUMN_DP - PHOTO_DP) / 2)
        setPadding(start, dp(14), start, dp(10))
        isFocusable = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    /** Where focus comes back into the row from above or below. */
    val anchor = TvRowAnchor(list)

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        isVisible = false
        addView(context.tvText(20f, TvColors.TEXT, bold = true).apply { typeface = TV_TITLE; setText(R.string.cast_title) }, LayoutParams(-2, -2).apply { marginStart = contentStart })
        addView(list, LayoutParams(-1, -2).apply { topMargin = dp(2) })
    }

    /** Nobody known: the section is gone. */
    fun show(all: List<TvPerson>) {
        isVisible = all.isNotEmpty()
        people.submit(all)
    }

    private inner class People : RecyclerView.Adapter<Holder>() {
        private var all: List<TvPerson> = emptyList()

        fun submit(list: List<TvPerson>) {
            if (list == all) return
            all = list
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

        override fun getItemCount() = all.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val ctx = parent.context
            val face = TvFace(ctx, PHOTO_DP)
            val name = ctx.tvText(13.5f, TvColors.TEXT, bold = true, lines = 2).apply { gravity = Gravity.CENTER_HORIZONTAL }
            val line = ctx.tvText(12f, TvColors.TEXT2).apply { gravity = Gravity.CENTER_HORIZONTAL }
            val column = TvHaloRow(ctx).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(face, LayoutParams(dp(PHOTO_DP), dp(PHOTO_DP)))
                addView(name, LayoutParams(-1, -2).apply { topMargin = dp(12) })
                addView(line, LayoutParams(-1, -2).apply { topMargin = dp(2) })
                layoutParams = RecyclerView.LayoutParams(dp(COLUMN_DP), -2).apply { marginEnd = dp(8) }
            }
            val h = Holder(column, face, name, line)
            TvFocus.card(face, radiusDp = PHOTO_DP / 2f, scale = 1.08f)
            face.setOnClickListener { h.person?.let(onPerson) }
            return h
        }

        override fun onBindViewHolder(h: Holder, position: Int) {
            val p = all[position]
            h.person = p
            h.name.text = p.name
            h.line.text = when (p.role) {
                PersonRole.CAST -> p.character.orEmpty()
                PersonRole.DIRECTOR -> context.getString(R.string.r2t_person_director)
                PersonRole.WRITER -> context.getString(R.string.r2t_person_writer)
            }
            h.line.isVisible = h.line.text.isNotEmpty()
            h.face.contentDescription = if (h.line.isVisible) context.getString(R.string.r2d_cast_member, p.name, h.line.text) else p.name
            h.face.show(p)
        }
    }

    class Holder(root: View, val face: TvFace, val name: TextView, val line: TextView) : RecyclerView.ViewHolder(root) {
        var person: TvPerson? = null
    }

    private companion object {
        const val PHOTO_DP = 88
        const val COLUMN_DP = 112
    }
}

/** A round photo of someone, or their initials on the page's own colour. */
class TvFace(context: Context, private val sizeDp: Int) : FrameLayout(context) {
    private val initials = context.tvText(sizeDp / 3.4f, TvColors.TEXT, bold = true).apply { typeface = TV_TITLE; gravity = Gravity.CENTER }
    private val photo = ImageView(context)

    init {
        val bg = GradientDrawable().apply { cornerRadius = dp(sizeDp).toFloat() / 2f }
        background = bg
        clipToOutline = true
        TvLight.follow(this) { bg.setColor(TvLight.card) }
        addView(initials, LayoutParams(-1, -1))
        addView(photo, LayoutParams(-1, -1))
    }

    fun show(p: TvPerson) {
        initials.text = PersonRows.initials(p.name)
        photo.dispose()
        photo.setImageDrawable(null)
        if (p.photo.isNullOrBlank()) return
        val px = dp(sizeDp)
        photo.load(p.photo) {
            size(px * 2)
            crossfade(true)
            listener(onSuccess = { _, _ -> photo.post { frame(px) } }, onError = { _, _ -> photo.setImageDrawable(null) })
        }
    }

    /** A portrait is framed on the face, in its upper part, not on the collar in its middle. */
    private fun frame(px: Int) {
        val d = photo.drawable ?: return
        val w = d.intrinsicWidth
        val h = d.intrinsicHeight
        if (w <= 0 || h <= 0) return
        val k = maxOf(px / w.toFloat(), px / h.toFloat())
        photo.scaleType = ImageView.ScaleType.MATRIX
        photo.imageMatrix = Matrix().apply {
            setScale(k, k)
            postTranslate((px - w * k) / 2f, (px - h * k) * 0.22f)
        }
    }
}

/**
 * What else someone is in, from this profile's own addons (the phone's person sheet as a panel): their photo and name, then
 * their titles, the part they were picked for first. OK opens a title over it, and Back comes back here.
 */
object TvPersonPanel {
    private const val PANEL_DP = 560
    private const val ACROSS = 4
    private const val CARD_W_DP = 114
    private const val CARD_H_DP = 171
    private const val GAP_DP = 16

    fun show(act: ComponentActivity, playlistId: Long, p: TvPerson, exclude: String?) {
        val root = FrameLayout(act).apply { setBackgroundColor(0x99000000.toInt()); alpha = 0f; isClickable = true }
        val column = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(act.dp(28), act.dp(28), act.dp(28), act.dp(28))
        }
        val scroll = object : ScrollView(act) {
            // Room around the poster in focus, so the next row always peeks.
            override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int {
                val room = act.dp(64)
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
        root.addView(scroll, FrameLayout.LayoutParams(act.dp(PANEL_DP), -1, Gravity.END).apply { setMargins(0, act.dp(16), 0, act.dp(16)); marginEnd = act.dp(16) })
        val role = act.getString(
            when (p.role) {
                PersonRole.DIRECTOR -> R.string.r2t_person_director
                PersonRole.WRITER -> R.string.r2t_person_writer
                PersonRole.CAST -> R.string.cine_grids_actor
            },
        )
        val line = act.tvText(15f, TvColors.TEXT2).apply { text = role }
        column.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TvFace(act, 84).apply { show(p) }, LinearLayout.LayoutParams(act.dp(84), act.dp(84)))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(act.tvText(26f, lines = 2).apply { typeface = TV_TITLE; text = p.name })
                addView(line, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(4) })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = act.dp(20) })
        })
        val body = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        column.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(22) })

        fun heading(text: Int) = act.tvText(17f, TvColors.TEXT).apply { typeface = TV_TITLE; setText(text) }
        fun row(cards: List<View>, top: Int) = TvHaloRow(act).also { r ->
            cards.forEachIndexed { i, v -> r.addView(v, LinearLayout.LayoutParams(act.dp(CARD_W_DP), act.dp(CARD_H_DP)).apply { if (i > 0) marginStart = act.dp(GAP_DP) }) }
            body.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(top) })
        }

        fun load(): Unit = run {
            body.removeAllViews()
            // Where the posters will be, while the addons are asked.
            row(List(ACROSS) { View(act).apply { background = GradientDrawable().apply { cornerRadius = act.dp(14).toFloat(); setColor(TvLight.card) } } }, 12)
            act.lifecycleScope.launch {
                val found = try {
                    act.app.stremioFor(playlistId).titlesWith(p.name, exclude, look = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("TvCast", "titles with ${p.name} failed", e)
                    null
                }
                if (!root.isAttachedToWindow) return@launch
                val rows = found?.let { PersonRows.rows(it, p.role) }.orEmpty()
                body.removeAllViews()
                if (rows.isEmpty()) {
                    val failed = found == null || found.failed > 0
                    body.addView(act.tvText(16f, TvColors.TEXT2, lines = 3).apply {
                        text = if (failed) act.getString(R.string.r2t_person_failed) else act.getString(R.string.r2t_person_empty, p.name)
                    })
                    if (failed) act.tvPill(act.getString(R.string.retry), null).let { again ->
                        again.setOnClickListener { load() }
                        body.addView(act.tvButtonRow(again), LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(18) })
                        again.requestFocus()
                    }
                    return@launch
                }
                val n = PersonRows.count(rows)
                line.text = act.getString(R.string.r2t_person_role_count, role, act.resources.getQuantityString(R.plurals.r2t_person_titles, n, n))
                var first: View? = null
                rows.forEachIndexed { i, r ->
                    body.addView(heading(when (r.role) {
                        PersonRole.DIRECTOR -> R.string.r2t_person_directed
                        PersonRole.WRITER -> R.string.r2t_person_written
                        PersonRole.CAST -> R.string.r2t_person_starring
                    }), LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(if (i == 0) 0 else 26) })
                    r.items.chunked(ACROSS).forEachIndexed { k, four ->
                        row(four.map { m -> poster(act, playlistId, m).also { if (first == null) first = it } }, if (k == 0) 12 else GAP_DP)
                    }
                }
                body.addView(act.tvText(13f, TvColors.TEXT3).apply { setText(if (found?.wiki == true) R.string.person_from_wikidata else R.string.r2t_person_from_addons) }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(20) })
                first?.requestFocus()
            }
        }

        val overlay = TvOverlay(act, root)
        overlay.onBack = {
            overlay.close { done ->
                scroll.animate().translationX(act.toEnd(PANEL_DP)).setDuration(200).setInterpolator(Motion.ACCELERATE).start()
                root.animate().alpha(0f).setDuration(220).withEndAction { done() }.start()
            }
        }
        overlay.open()
        scroll.translationX = act.toEnd(PANEL_DP)
        root.animate().alpha(1f).setDuration(180).start()
        scroll.animate().translationX(0f).setDuration(340).setInterpolator(Motion.EMPHASIZED).start()
        load()
    }

    private fun poster(act: ComponentActivity, playlistId: Long, m: MetaPreview): View {
        val ch = m.toTransientRow(playlistId, 0)
        return FrameLayout(act).apply {
            background = GradientDrawable().apply { cornerRadius = act.dp(14).toFloat(); setColor(TvLight.card) }
            clipToOutline = true
            contentDescription = m.name
            addView(act.tvText(13f, TvColors.TEXT2, bold = true, lines = 4).apply { gravity = Gravity.CENTER; setPadding(act.dp(8), 0, act.dp(8), 0); text = m.name }, FrameLayout.LayoutParams(-1, -1))
            val art = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            addView(art, FrameLayout.LayoutParams(-1, -1))
            m.poster?.takeIf { it.isNotBlank() }?.let { url -> art.load(url) { crossfade(true); listener(onError = { _, _ -> art.setImageDrawable(null) }) } }
            TvFocus.card(this, radiusDp = 14f, scale = 1.06f)
            setOnClickListener { TvNav.open(act, ch) }
            setOnLongClickListener { TvNav.menu(act, TvCard.Title(ch)); true }
        }
    }
}
