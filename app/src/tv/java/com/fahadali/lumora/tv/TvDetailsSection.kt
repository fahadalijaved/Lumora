package com.fahadali.lumora.tv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.ui.common.Motion

/**
 * An optional section of the TV title page ("More like this", "More in <category>"): a header and
 * one row of posters, anchored like Home's rows (the focused card stays at the content's left edge,
 * [TvAlignedLayoutManager]). While its titles load it shows grey stand-ins at the row's final
 * height; with fewer than [MIN_ITEMS] titles, or none at all, the whole section is gone (never a
 * header over nothing).
 *
 * Focusing a card changes nothing else on the page (the header and backdrop stay the title's).
 * Cards: poster over its title (the title shows when there is no poster), scale + white outline,
 * no shadows (TV GPUs).
 */
class TvDetailsSection(
    context: Context,
    /** Left edge of the page's content: the header and the anchored card line up with the hero. */
    private val contentStart: Int,
    private val listener: Listener,
) : LinearLayout(context) {

    interface Listener {
        fun onCardClicked(item: Item, view: View)
        fun onCardLongClicked(item: Item, view: View) = Unit
    }

    /** One title. [key] is its url: row ids aren't stable (a refresh re-inserts rows with new ids). */
    data class Item(
        val key: String,
        val title: String,
        val poster: String?,
        val ch: ChannelEntity,
        val watched: Boolean = false,
        /** A word on the card's foot ("2 · This film"); null: none. */
        val note: String? = null,
    )

    val header: TextView = context.tvText(20f, TvColors.TEXT, bold = true).apply { typeface = TV_TITLE }
    private val cards = CardAdapter()
    val list: RecyclerView = TvHaloList(context).apply {
        layoutManager = TvAlignedLayoutManager(context, RecyclerView.HORIZONTAL)
        adapter = cards
        itemAnimator = null
        overScrollMode = View.OVER_SCROLL_NEVER
        clipChildren = false
        clipToPadding = false
        // Room for the focused card to grow without being cut, and to scroll the last ones left.
        setPadding(contentStart, dp(14), dp(480), dp(18))
        // Cards that scrolled off to the left vanish at the anchor (like Home's rows).
        anchored = true
        addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            v.clipBounds = Rect(contentStart - dp(30), -dp(12), r - l, b - t + dp(12))
        }
        // A list never takes focus itself (focus parked on a bare list and stayed there).
        isFocusable = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    /** Where focus comes back into the row from above or below. */
    val anchor = TvRowAnchor(list)

    /** True once real titles are on the row (not the loading stand-ins). */
    val hasItems: Boolean get() = cards.real

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        isVisible = false
        addView(header, LayoutParams(-2, -2).apply { marginStart = contentStart })
        addView(list, LayoutParams(-1, -2).apply { topMargin = dp(2) })
    }

    /** The header and grey stand-ins at the row's final height while the titles come. */
    fun loading(title: CharSequence) {
        header.text = title
        cards.submit(List(SKELETONS) { null })
        isVisible = true
    }

    private var shown: List<Item> = emptyList()

    /** Takes the titles [keys] out (another row has them), unless the remote is among them now. */
    fun without(keys: Set<String>) {
        if (!hasItems || list.hasFocus() || shown.none { it.key in keys }) return
        show(header.text, shown.filterNot { it.key in keys })
    }

    /**
     * The row's titles; fewer than [least] and the section goes. [at]: the card the remote comes to first. Such a row stands
     * still while all of it fits (its first cards stood half cut at the left edge); a longer one can bring any card to the edge.
     */
    fun show(title: CharSequence, items: List<Item>, least: Int = MIN_ITEMS, at: Int? = null) {
        shown = items
        if (items.size < least) {
            hide()
            return
        }
        header.text = title
        cards.submit(items)
        if (at != null) {
            anchor.position = at
            val room = resources.displayMetrics.widthPixels - contentStart
            val fits = items.size * dp(CARD_W_DP + 14) <= room
            list.setPadding(contentStart, list.paddingTop, if (fits) 0 else room - dp(CARD_W_DP), list.paddingBottom)
            if (!fits) (list.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(at, 0)
        }
        isVisible = true
    }

    fun hide() {
        isVisible = false
        cards.submit(emptyList())
    }

    private inner class CardAdapter : RecyclerView.Adapter<CardAdapter.Holder>() {
        /** Null: a loading stand-in. */
        private var items: List<Item?> = emptyList()
        private val ids = HashMap<String, Long>()
        var real = false
            private set

        init {
            setHasStableIds(true)
        }

        inner class Holder(
            val root: FrameLayout,
            val art: ImageView,
            val placeholder: TextView,
            val tick: ImageView,
            val note: TextView,
        ) : RecyclerView.ViewHolder(root) {
            var item: Item? = null
        }

        fun submit(list: List<Item?>) {
            val before = items
            items = list
            real = list.any { it != null }
            // The same titles in the same places: rebound in place (a focused card keeps focus).
            if (before.size == list.size && before.indices.all { before[it]?.key == list[it]?.key }) {
                notifyItemRangeChanged(0, list.size)
            } else {
                // Stand-ins to titles (they can't hold focus) or the section going: stable ids
                // keep whatever stays where it was.
                @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
            }
        }

        override fun getItemCount() = items.size

        override fun getItemId(position: Int): Long {
            val key = items[position]?.key ?: "skeleton:$position"
            return ids.getOrPut(key) { ids.size.toLong() }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val ctx = parent.context
            val root = FrameLayout(ctx).apply {
                background = GradientDrawable().apply { cornerRadius = ctx.dp(12).toFloat(); setColor(TvColors.SURFACE) }
                clipToOutline = true
                layoutParams = RecyclerView.LayoutParams(ctx.dp(CARD_W_DP), ctx.dp(CARD_H_DP)).apply { marginEnd = ctx.dp(14) }
            }
            val placeholder = ctx.tvText(14f, TvColors.TEXT2, bold = true, lines = 4).apply {
                gravity = Gravity.CENTER
                setPadding(ctx.dp(10), 0, ctx.dp(10), 0)
            }
            val art = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            val tick = ImageView(ctx).apply { setImageResource(R.drawable.ic_watched_tick); isVisible = false }
            root.addView(placeholder, FrameLayout.LayoutParams(-1, -1))
            root.addView(art, FrameLayout.LayoutParams(-1, -1))
            root.addView(tick, FrameLayout.LayoutParams(ctx.dp(26), ctx.dp(26), Gravity.TOP or Gravity.END).apply {
                topMargin = ctx.dp(8); marginEnd = ctx.dp(8)
            })
            val note = ctx.tvText(13f, TvColors.TEXT, bold = true).apply {
                background = GradientDrawable().apply { cornerRadius = ctx.dp(10).toFloat(); setColor(0xD9101014.toInt()) }
                setPadding(ctx.dp(8), ctx.dp(3), ctx.dp(8), ctx.dp(3))
            }
            root.addView(note, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { bottomMargin = ctx.dp(8); marginStart = ctx.dp(8); marginEnd = ctx.dp(8) })
            val h = Holder(root, art, placeholder, tick, note)
            TvFocus.card(root, radiusDp = 12f, scale = 1.06f)
            root.setOnClickListener { v -> h.item?.let { listener.onCardClicked(it, v) } }
            root.setOnLongClickListener { v -> h.item?.let { listener.onCardLongClicked(it, v) }; true }
            return h
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            holder.item = item
            // Stand-ins can't take focus (it would be thrown off when the titles arrive).
            holder.root.isFocusable = item != null
            // A poster still on its way for this holder's last title must not land on this one.
            holder.art.dispose()
            holder.art.setImageDrawable(null)
            holder.placeholder.text = item?.title.orEmpty()
            holder.tick.isVisible = item?.watched == true
            holder.note.text = item?.note
            holder.note.isVisible = item?.note != null
            val url = item?.poster
            if (!url.isNullOrBlank()) holder.art.load(url) {
                crossfade(true)
                listener(onError = { _, _ -> holder.art.setImageDrawable(null) })
            }
        }
    }

    companion object {
        const val MIN_ITEMS = 3
        private const val SKELETONS = 6
        private const val CARD_W_DP = 118
        private const val CARD_H_DP = 177
    }
}

/**
 * Where focus comes back into a horizontal row from above or below: the card it left (the row is
 * anchored, so that card still sits at the left edge), else the first card fully in view.
 * Geometric focus took the card under the one you came from (a different episode every time).
 */
class TvRowAnchor(private val list: RecyclerView) {
    /** Adapter position of the card to come back to. */
    var position = 0

    fun remember(focused: View) {
        val item = list.findContainingItemView(focused) ?: return
        val p = list.getChildAdapterPosition(item)
        if (p != RecyclerView.NO_POSITION) position = p
    }

    /** The card to focus, or null when the row has none laid out (still loading, or empty). */
    fun card(): View? {
        val lm = list.layoutManager as? LinearLayoutManager ?: return null
        lm.findViewByPosition(position)?.takeIf { it.right > 0 && it.left < list.width }?.let(::focusableIn)?.let { return it }
        val first = lm.findFirstCompletelyVisibleItemPosition().takeIf { it != RecyclerView.NO_POSITION }
            ?: lm.findFirstVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION) return null
        return lm.findViewByPosition(first)?.let(::focusableIn)
    }

    private fun focusableIn(item: View): View? = when {
        !item.isShown -> null
        item.isFocusable -> item
        item is ViewGroup -> item.getFocusables(View.FOCUS_DOWN).firstOrNull { it.isFocusable && it.isShown }
        else -> null
    }
}

/**
 * The title page's vertical scroll. It never scrolls by itself: D-pad keys go to FocusFinder (the
 * ScrollView's own arrowScroll scrolled half a page without moving focus when the next focusable
 * was far), focus changes don't nudge it, and the page snaps each section into place ([snapTo]).
 */
class TvSnapScrollView(context: Context) : ScrollView(context) {
    private var anim: ValueAnimator? = null

    /** A snap is under way (layout changes wait for it). */
    val isSnapping: Boolean get() = anim?.isRunning == true

    init {
        isVerticalScrollBarEnabled = false
        // No fading edges and no glow: each is an extra layer a TV GPU pays for every frame.
        isVerticalFadingEdgeEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        isFocusable = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    // Up / Down / Space / Page keys: never scroll without moving focus (ViewRootImpl then asks the
    // views' focusSearch, which the page routes).
    override fun executeKeyEvent(event: KeyEvent): Boolean = false

    // Focus moving into a view doesn't scroll the page: the section snap does.
    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect?): Int = 0

    /** Scrolls to [y] (clamped), in [SNAP_MS] decelerating, or at once when [animate] is false. */
    fun snapTo(y: Int, animate: Boolean) {
        val to = y.coerceIn(0, maxScroll())
        anim?.cancel()
        anim = null
        if (!animate || !isLaidOut) {
            if (scrollY != to) scrollTo(0, to)
            return
        }
        if (scrollY == to) return
        anim = ValueAnimator.ofInt(scrollY, to).apply {
            duration = SNAP_MS
            interpolator = Motion.DECELERATE
            addUpdateListener { scrollTo(0, it.animatedValue as Int) }
            start()
        }
    }

    private fun maxScroll(): Int {
        val child = getChildAt(0) ?: return 0
        return maxOf(0, child.height - (height - paddingTop - paddingBottom))
    }

    private companion object {
        const val SNAP_MS = 260L
    }
}
