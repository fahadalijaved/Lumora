package com.fahadali.lumora.tv

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.MessageQueue
import android.os.Parcelable
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.LifecycleOwner
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.common.followWatchedTicks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Vertical list of horizontal rows, Google TV / NuvioTV style: the focused row slides up to the top
 * of the list area and the focused card stays at a fixed spot on the left while the row moves
 * under it. Rows load lazily; horizontal positions survive recycling.
 *
 * Built to stay smooth on a TV's weak CPU and GPU (T1): one slim card view per title (art and name;
 * the progress bar and the tick are drawn by the card itself, the caption and the wide picture are
 * only made for the cards that need them), a pool shared by every row with cards made ahead while
 * the TV is idle, a row's cards swapped in one go when its view is reused for another row, and
 * every picture request cancelled when its card is rebound or recycled (another title's poster
 * never shows for a moment).
 */
class TvRowsView(
    context: Context,
    private val scope: CoroutineScope,
    private val listener: Listener,
) : RecyclerView(context) {

    interface Listener {
        fun onCardFocused(card: TvCard)
        fun onCardClicked(card: TvCard, view: View)
        fun onCardLongClicked(card: TvCard, view: View) = Unit
        /** The cards around the focused one (to prepare their header and artwork ahead). */
        fun onNeighbours(cards: List<TvCard>) = Unit
        /** Artwork for a title's wide card (shown when focus rests on its poster). */
        fun wideArt(card: TvCard): String? = null
        /** OK on a tile ("See all", "Categories"): opens its screen. */
        fun onTileClicked(tile: TvTile, view: View) {
            view.context.startActivity(tile.open(view.context))
        }
    }

    /** Left edge of the content (posters line up with the hero text). */
    var contentStart = context.dp(56)

    private val rows = RowsAdapter()
    /** Shared by every row: a card leaving one row is reused by the next. */
    private val pool = RecycledViewPool().apply {
        setMaxRecycledViews(TYPE_CARD, 64)
        setMaxRecycledViews(TYPE_RESUME, 12)
        setMaxRecycledViews(TYPE_TILE, 8)
        setMaxRecycledViews(TYPE_RANKED, 14)
        setMaxRecycledViews(TYPE_PILL, 14)
    }
    private val lazyCache = ConcurrentHashMap<String, List<TvCard>>()
    private val loading = Collections.synchronizedSet(HashSet<String>())
    /** Lazy rows whose last load failed, by load key: hidden, asked again later (never kept). */
    private val failures = HashMap<String, Failure>()
    private val scrollStates = HashMap<String, Parcelable?>()
    /**
     * A lazy row's last load, by owner and row key: shown while a refresh's new load comes in (not
     * grey). A quiet row about another title now ("Because you watched ...") keeps its old name and
     * cards until the new ones are in, then swaps in place (no row vanishing and coming back).
     */
    private val lastLoaded = ConcurrentHashMap<String, Loaded>()
    private val skeletons = List(8) { TvCard.Skeleton(it) }
    /** Every row view made (weakly): a tick change reaches the rows waiting in the pool too. */
    private val rowHolders: MutableSet<RowsAdapter.Holder> = Collections.newSetFromMap(WeakHashMap())
    private var tickArt: Bitmap? = null
    private val perf = RowPerf(this)
    private var prewarmStarted = false

    /** The card that last had focus (to come back to from the rail). */
    var lastFocused: View? = null
        private set

    init {
        layoutManager = TvAlignedLayoutManager(context, VERTICAL)
        adapter = rows
        itemAnimator = null
        // Rows scrolled up out of the list must not draw over the hero text.
        clipChildren = true
        clipToPadding = true
        // ...nor peek in at its top edge: the row above ends right where the focused one starts,
        // and its cards' last pixels (progress tracks) showed as dashes under the hero text.
        addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            v.clipBounds = Rect(0, context.dp(ROWS_CLIP_TOP_DP), r - l, b - t)
        }
        setItemViewCacheSize(4)
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        // Never focused itself: with no card yet, focus parked on the bare list and stayed there.
        isFocusable = false
        // A tick changed (Mark watched on a title's page, then Back): the ticks redraw in place. A
        // full rebind would collapse a widened card and reload every poster.
        (context as? LifecycleOwner)?.followWatchedTicks(context.app.watchedStores) { post { refreshTicks() } }
        // The hero's facts (TvMeta.quick / warm) come from the app's store.
        TvMeta.attach(context)
    }

    /** Focus moved: a lazy row that kept its cards while it had focus takes its new ones now. */
    private val focusWatch = android.view.ViewTreeObserver.OnGlobalFocusChangeListener { _, _ -> post { applyDeferred() } }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalFocusChangeListener(focusWatch)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalFocusChangeListener(focusWatch)
        super.onDetachedFromWindow()
    }

    private fun applyDeferred() {
        if (isComputingLayout) {
            post { applyDeferred() }
            return
        }
        for (h in rowHolders.toList()) {
            if (!h.deferred || h.list.hasFocus()) continue
            val i = h.bindingAdapterPosition
            if (i != NO_POSITION) rows.notifyItemChanged(i) else h.deferred = false
        }
    }

    fun submit(list: List<TvRow>, then: (() -> Unit)? = null) {
        // At its top and not being walked through: a row that comes in above the first one (new episodes) is the first one
        // now. The list would keep the old one in place, and Down from the hero passed the new one by.
        val top = !hasFocus() && !canScrollVertically(-1)
        rows.submitList(list) {
            if (top && !hasFocus()) scrollToPosition(0)
            if (list.isNotEmpty()) prewarmSoon()
            then?.invoke()
        }
    }

    val currentRows: List<TvRow> get() = rows.currentList

    /** A lazily loaded row filled in (the page may be waiting to put focus on it). */
    var onContentChanged: (() -> Unit)? = null

    /** [focusFirst] doesn't pass by a first row that stands there while its cards aren't in yet: false then, ask again. */
    var firstRowOnly = false

    /**
     * Puts focus where it was, else on the first row's first card, or the first genre.
     */
    fun focusFirst(): Boolean {
        lastFocused?.takeIf { it.isAttachedToWindow && it.isShown && it.isFocusable }?.let { if (it.requestFocus()) return true }
        val lm = layoutManager as LinearLayoutManager
        val first = lm.findFirstVisibleItemPosition()
        if (first < 0) return false
        for (pos in first..lm.findLastVisibleItemPosition()) {
            if (focusAt(pos)) return true
            if (firstRowOnly && lm.findViewByPosition(pos)?.let { it.isShown && it.height > 0 } == true) return false
        }
        return false
    }

    private fun focusAt(pos: Int): Boolean {
        val row = layoutManager?.findViewByPosition(pos) as? ViewGroup ?: return false
        if (!row.isShown) return false
        val inner = row.getChildAt(1) as? RecyclerView ?: return false
        for (j in 0 until inner.childCount) {
            val c = inner.getChildAt(j)
            // A Top 10 slot isn't focusable itself: its poster is.
            val focusable = c.isFocusable || (c is ViewGroup && c.hasFocusable())
            if (focusable && c.requestFocus()) return true
        }
        return false
    }

    /** The row [key] takes the focus; false while its cards aren't in, or it isn't there. */
    fun focusRow(key: String): Boolean {
        val pos = rows.currentList.indexOfFirst { it.key == key }
        if (pos < 0) return false
        if (focusAt(pos)) return true
        if (layoutManager?.findViewByPosition(pos) == null) scrollToPosition(pos)
        return false
    }

    /**
     * The Top 10 place of [card] (1-based) and its row's label ("in Movies"), when it sits in a
     * [TvStyle.TOP10] row on this page; else null. The hero's callout line says it ("#3 in Movies",
     * TvCallouts). A title in two rows (My List and the Top 10) has its place either way.
     */
    fun rankOf(card: TvCard): Pair<Int, CharSequence>? {
        if (card !is TvCard.Title) return null
        val key = card.key
        for (row in rows.currentList) {
            if (row.style != TvStyle.TOP10) continue
            val cards = row.cards.ifEmpty {
                lazyCache[row.loadKey ?: row.key] ?: lastLoaded[lastKey(row)]?.cards.orEmpty()
            }
            val i = cards.indexOfFirst { it.key == key }
            if (i >= 0) return (i + 1) to (row.rankLabel ?: "")
        }
        return null
    }

    fun scrollToTop() {
        scrollToPosition(0)
        // Another profile's rows: nothing of the old ones' places (focus and the hero went back to
        // the old profile's card).
        lastFocused = null
        scrollStates.clear()
    }

    // ── Rows ──

    private inner class RowsAdapter : ListAdapter<TvRow, RowsAdapter.Holder>(RowDiff) {
        inner class Holder(val root: LinearLayout, val title: TextView, val list: RowList) : ViewHolder(root) {
            var key: String? = null
            val cards = CardAdapter()
            /** Its new cards wait for focus to leave the row ([applyDeferred]). */
            var deferred = false
            /** Whether it is dressed as a row of pills now ([chrome]); null: not yet dressed. */
            var pills: Boolean? = null
            /** The streaming service whose mark stands before the title. */
            var mark: String? = null
        }

        /**
         * A row of pills has no title and a short, fixed height; every other row its title and the
         * room for a focused card. Set on every bind: a row view is reused for rows of any style.
         */
        private fun chrome(h: Holder, style: TvStyle) {
            val pills = style == TvStyle.PILL
            if (h.pills == pills) return
            h.pills = pills
            val ctx = h.root.context
            h.title.isVisible = !pills
            if (pills) {
                h.list.setPadding(contentStart, ctx.dp(PILL_ROW_TOP_DP), ctx.dp(480), ctx.dp(PILL_ROW_BOTTOM_DP))
            } else {
                h.list.setPadding(contentStart, ctx.dp(ROW_TOP_DP), ctx.dp(480), ctx.dp(ROW_BOTTOM_DP))
            }
            val lp = h.list.layoutParams
            lp.height = if (pills) ctx.dp(PILL_H_DP + PILL_ROW_TOP_DP + PILL_ROW_BOTTOM_DP) else ViewGroup.LayoutParams.WRAP_CONTENT
            h.list.layoutParams = lp
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val t = perf.start()
            val ctx = parent.context
            val title = ctx.tvText(21f, TvColors.TEXT, bold = true).apply {
                typeface = TV_TITLE
                setPadding(contentStart, 0, ctx.dp(48), 0)
            }
            // Cards that scrolled off to the left vanish just before the anchor, never peeking out
            // under the rail.
            val list = RowList(ctx, (contentStart - ctx.dp(CLIP_START_DP)).coerceAtLeast(0)).apply {
                layoutManager = TvAlignedLayoutManager(ctx, HORIZONTAL).apply { initialPrefetchItemCount = 8 }
                setRecycledViewPool(pool)
                setHasFixedSize(true)
                itemAnimator = null
                clipChildren = false
                clipToPadding = false
                // Room for the focused card to grow and lift without being cut.
                setPadding(contentStart, ctx.dp(ROW_TOP_DP), ctx.dp(480), ctx.dp(ROW_BOTTOM_DP))
                isFocusable = false
                descendantFocusability = FOCUS_AFTER_DESCENDANTS
            }
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                setPadding(0, ctx.dp(6), 0, ctx.dp(8))
                addView(title, LinearLayout.LayoutParams(-1, -2))
                addView(list, LinearLayout.LayoutParams(-1, -2))
                layoutParams = RecyclerView.LayoutParams(-1, -2)
            }
            return Holder(root, title, list).also {
                it.list.adapter = it.cards
                rowHolders += it
                perf.rowMade(t)
            }
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val t = perf.start()
            val row = getItem(position)
            // The same row again (new content): it keeps its place, it doesn't jump back to card 0.
            val sameRow = holder.key == row.key
            holder.key = row.key
            var title = row.title
            // Another row in this view: emptied at once, so the new cards go in synchronously (no
            // diff against the old row's cards, no frame with the old row's pictures under the new
            // title).
            if (!sameRow) holder.cards.submitList(null)
            chrome(holder, row.style)
            holder.cards.setStyle(row.style)
            val lazy = row.loader
            var cards = row.cards
            var real = true
            var shown = true
            val isLazy = lazy != null && row.cards.isEmpty()
            if (lazy != null && row.cards.isEmpty()) {
                val key = row.loadKey ?: row.key
                val cached = lazyCache[key]
                val last = if (cached == null) lastLoaded[lastKey(row)]?.takeIf { it.title == row.title || row.quiet } else null
                val previous = cached ?: last?.cards
                if (last != null && last.cards.isNotEmpty()) title = last.title
                val failed = failures[key]
                cards = previous ?: skeletons
                real = previous != null
                // A failed load with nothing to show: hidden (no grey cards forever), asked again.
                shown = previous?.isNotEmpty() ?: (failed == null && !row.quiet)
                val due = failed == null || SystemClock.uptimeMillis() - failed.at >= RETRY_AFTER_MS
                if (cached == null && due) load(row, key, lazy)
            }
            // Focus is in this lazy row: its cards stay as they are until focus leaves it. A quiet row
            // about another title now ("Because you watched", "More in") swapped the focused card away
            // under the user (back from that title's page), and focus fell out of the row.
            if (isLazy && sameRow && holder.list.hasFocus() && holder.cards.itemCount > 0) {
                holder.deferred = true
                perf.rowBound(t)
                return
            }
            holder.deferred = false
            if (!TextUtils.equals(holder.title.text, title)) holder.title.text = title
            if (holder.mark != row.service) {
                holder.mark = row.service
                val d = row.service?.let { TvServiceMark.of(holder.root.context, it, 24) }
                holder.title.setCompoundDrawablesRelative(d, null, null, null)
                holder.title.compoundDrawablePadding = holder.root.context.dp(10)
            }
            holder.root.isVisible = shown
            holder.root.layoutParams.height = if (shown) ViewGroup.LayoutParams.WRAP_CONTENT else 0
            // A hidden row builds no cards.
            // Standing at its start and not in use, the row stays at its start: what is newer goes in front of the first card,
            // and the list, holding on to that card, kept it out of sight.
            val atStart = sameRow && !holder.list.hasFocus() && (holder.list.layoutManager as? LinearLayoutManager)?.findFirstCompletelyVisibleItemPosition() == 0
            holder.cards.submitList(if (shown) slots(row, cards, real) else emptyList()) {
                if (atStart && holder.key == row.key && !holder.list.hasFocus()) holder.list.scrollToPosition(0)
            }
            if (!sameRow) {
                val lm = holder.list.layoutManager as LinearLayoutManager
                val state = scrollStates[row.key]
                if (state != null) lm.onRestoreInstanceState(state) else lm.scrollToPosition(0)
            }
            perf.rowBound(t)
        }

        override fun onViewRecycled(holder: Holder) {
            holder.key?.let { scrollStates[it] = holder.list.layoutManager?.onSaveInstanceState() }
        }

        private fun load(row: TvRow, key: String, lazy: suspend () -> List<TvCard>?) {
            if (!loading.add(key)) return
            val last = lastKey(row)
            val rowKey = row.key
            val rowTitle = row.title
            scope.launch {
                val cards = try {
                    lazy()
                } catch (e: CancellationException) {
                    loading.remove(key)
                    throw e
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "row $rowKey: couldn't load", e)
                    null
                }
                // Posted: lifecycleScope runs on Main.immediate, so this can come back while the row
                // is still being bound, and notifying from inside a layout throws (CLAUDE.md).
                post {
                    loading.remove(key)
                    if (cards != null) {
                        lazyCache[key] = cards
                        lastLoaded[last] = Loaded(rowTitle, cards)
                        failures.remove(key)
                    } else {
                        // Not kept: the row hides for now and is asked again when it is next bound;
                        // a couple of times on its own too (the network may be back by then).
                        val tries = (failures[key]?.count ?: 0) + 1
                        failures[key] = Failure(SystemClock.uptimeMillis(), tries)
                        if (tries <= AUTO_RETRIES) postDelayed({ rebind(key) }, RETRY_AFTER_MS)
                    }
                    rebind(key)
                    if (!cards.isNullOrEmpty()) postDelayed({ onContentChanged?.invoke() }, 60)
                }
            }
        }

        fun rebind(loadKey: String) {
            val i = currentList.indexOfFirst { (it.loadKey ?: it.key) == loadKey }
            if (i >= 0) notifyItemChanged(i)
        }
    }

    private fun lastKey(row: TvRow) = "${row.owner}\u0000${row.key}"

    private fun slots(row: TvRow, cards: List<TvCard>, real: Boolean): List<Slot> {
        val out = ArrayList<Slot>(row.before.size + cards.size + row.after.size)
        row.before.mapTo(out) { Slot.Tile(it) }
        val ranked = row.style == TvStyle.TOP10
        cards.mapIndexedTo(out) { i, c -> Slot.Card(c, rank = if (ranked) i + 1 else 0) }
        if (real && cards.isNotEmpty()) row.after.mapTo(out) { Slot.Tile(it) }
        return out
    }

    /** Card sizes (dp) per style (a Top 10 card: its poster; the slot is [RANK_SLOT_W] posters wide). */
    private fun size(style: TvStyle): Pair<Int, Int> = when (style) {
        TvStyle.POSTER, TvStyle.TOP10 -> POSTER_W_DP to POSTER_H_DP
        TvStyle.WIDE -> 256 to 144
        TvStyle.LOGO -> 176 to 99
        // Pills size themselves ([bindPill]); a stray card in a pill row is a poster.
        TvStyle.PILL -> POSTER_W_DP to POSTER_H_DP
    }

    private fun sizeTo(v: View, style: TvStyle) {
        val (w, h) = size(style)
        val lp = v.layoutParams as ViewGroup.MarginLayoutParams
        val pw = v.context.dp(w)
        val ph = v.context.dp(h)
        if (lp.width != pw || lp.height != ph) {
            lp.width = pw
            lp.height = ph
            v.layoutParams = lp
        }
    }

    // ── Cards ──

    private inner class CardAdapter : ListAdapter<Slot, ViewHolder>(SlotDiff) {
        var style = TvStyle.POSTER
            private set

        fun setStyle(value: TvStyle) {
            if (style == value) return
            style = value
            // Only the size changes: rebound in place (a full reset dropped focus to card 0).
            if (itemCount > 0) notifyItemRangeChanged(0, itemCount)
        }

        fun cardAt(i: Int): TvCard? = (currentList.getOrNull(i) as? Slot.Card)?.card

        override fun getItemViewType(position: Int): Int = when (val s = getItem(position)) {
            is Slot.Tile -> if (style == TvStyle.PILL) TYPE_PILL else TYPE_TILE
            is Slot.Card -> when {
                s.card is TvCard.Resume -> TYPE_RESUME
                style == TvStyle.TOP10 -> TYPE_RANKED
                else -> TYPE_CARD
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val t = perf.start()
            val h = when (viewType) {
                TYPE_TILE -> makeTile(parent.context)
                TYPE_PILL -> makePill(parent.context)
                TYPE_RANKED -> makeRanked(parent.context)
                else -> makeCard(parent.context, viewType)
            }
            perf.cardMade(t)
            return h
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val t = perf.start()
            when (holder) {
                is TileHolder -> (getItem(position) as? Slot.Tile)?.let { bindTile(holder, it.tile, style) }
                is PillHolder -> (getItem(position) as? Slot.Tile)?.let { bindPill(holder, it.tile) }
                is CardHolder -> (getItem(position) as? Slot.Card)?.let { s ->
                    bindCard(holder, s.card, style)
                    holder.slot?.let { bindRank(holder, it, s.rank) }
                }
            }
            perf.cardBound(t)
        }

        /** A tick changed: only the tick redraws (no poster reload, a widened card stays wide). */
        override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
            if (payloads.isNotEmpty() && payloads.all { it == PAYLOAD_TICK }) {
                (holder as? CardHolder)?.let { bindTick(it) }
                return
            }
            onBindViewHolder(holder, position)
        }

        override fun onViewRecycled(holder: ViewHolder) {
            when (holder) {
                is CardHolder -> release(holder)
                is TileHolder -> holder.tile = null
                is PillHolder -> holder.tile = null
            }
        }

        // A card still finishing its focus animation: reused anyway (bind resets what it shows).
        override fun onFailedToRecycleView(holder: ViewHolder): Boolean {
            holder.itemView.animate().cancel()
            (holder as? CardHolder)?.let {
                // A Top 10 card animates its poster, not its slot.
                it.root.animate().cancel()
                release(it)
            }
            return true
        }
    }

    /** A title / channel / stand-in card: the frame, its art and its name. Nothing else until needed. */
    private fun makeCard(ctx: Context, type: Int): CardHolder {
        val root = CardFrame(ctx) { tick() }.apply {
            background = TvLit(TvLight::card).apply { cornerRadius = ctx.dp(CARD_RADIUS_DP).toFloat() }
            clipToOutline = true
            layoutParams = RecyclerView.LayoutParams(ctx.dp(118), ctx.dp(177)).apply { marginEnd = ctx.dp(CARD_GAP_DP) }
        }
        TvLight.follow(root) { root.invalidate() }
        val placeholder = ctx.tvText(14f, TvColors.TEXT2, bold = true, lines = 3).apply {
            gravity = Gravity.CENTER
            setPadding(ctx.dp(10), 0, ctx.dp(10), 0)
        }
        val art = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(placeholder, FrameLayout.LayoutParams(-1, -1))
        root.addView(art, FrameLayout.LayoutParams(-1, -1))
        val h = CardHolder(root, root, art, placeholder)
        h.expand = Runnable { expand(h) }
        h.trailer = Runnable { trailer(h) }
        // A logo that takes a while (slow network): the name meanwhile.
        h.showName = Runnable {
            h.caption?.let { c ->
                if (c.logo.drawable == null) {
                    c.logo.isVisible = false
                    c.title.isVisible = true
                }
            }
        }
        // Continue watching always has its caption.
        if (type == TYPE_RESUME) caption(h)
        TvFocus.card(root, radiusDp = CARD_RADIUS_DP.toFloat(), scale = CARD_FOCUS_SCALE) { has -> cardFocus(h, has) }
        root.setOnClickListener { v -> h.card?.takeIf { it !is TvCard.Skeleton }?.let { listener.onCardClicked(it, v) } }
        root.setOnLongClickListener { v ->
            h.card?.takeIf { it !is TvCard.Skeleton }?.let { listener.onCardLongClicked(it, v) }
            true
        }
        return h
    }

    /** "See all" / "Categories": a quiet tile with an icon, a name and a count. */
    private fun makeTile(ctx: Context): TileHolder {
        val root = FrameLayout(ctx).apply {
            background = TvLit(TvLight::card).apply {
                cornerRadius = ctx.dp(CARD_RADIUS_DP).toFloat()
                setStroke(ctx.dp(1), TILE_EDGE)
            }
            clipToOutline = true
            layoutParams = RecyclerView.LayoutParams(ctx.dp(118), ctx.dp(177)).apply { marginEnd = ctx.dp(CARD_GAP_DP) }
        }
        TvLight.follow(root) { root.invalidate() }
        val disc = FrameLayout(ctx).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(TvColors.CHIP) }
        }
        val icon = ImageView(ctx).apply { imageTintList = ColorStateList.valueOf(TvColors.TEXT) }
        disc.addView(icon, FrameLayout.LayoutParams(ctx.dp(22), ctx.dp(22), Gravity.CENTER))
        val title = ctx.tvText(15f, TvColors.TEXT, bold = true, lines = 2).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val sub = ctx.tvText(13f, TvColors.TEXT3, lines = 2).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ctx.dp(10), 0, ctx.dp(10), 0)
            addView(disc, LinearLayout.LayoutParams(ctx.dp(TILE_DISC_DP), ctx.dp(TILE_DISC_DP)))
            addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(12) })
            addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(4) })
        }
        root.addView(column, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        val h = TileHolder(root, disc, title, icon, sub)
        TvFocus.card(root, radiusDp = CARD_RADIUS_DP.toFloat(), scale = 1f) { has -> if (has) lastFocused = root }
        root.setOnClickListener { v ->
            val tile = h.tile ?: return@setOnClickListener
            val action = tile.action
            if (action != null) action(v) else listener.onTileClicked(tile, v)
        }
        return h
    }

    /**
     * A Top 10 card (T17): a slot [RANK_SLOT_W] posters wide that draws the rank numeral, and the
     * poster at its end, over the numeral's far half. Only the poster takes focus (the outline is
     * the poster's, never the slot's); it never widens into its backdrop (the numeral's place).
     */
    private fun makeRanked(ctx: Context): CardHolder {
        val slot = RankSlot(ctx).apply {
            layoutParams = RecyclerView.LayoutParams(ctx.dp(RANK_SLOT_W_DP), ctx.dp(POSTER_H_DP)).apply { marginEnd = ctx.dp(CARD_GAP_DP) }
        }
        val poster = CardFrame(ctx) { tick() }.apply {
            background = GradientDrawable().apply { cornerRadius = ctx.dp(CARD_RADIUS_DP).toFloat(); setColor(TvColors.SURFACE) }
            clipToOutline = true
        }
        val placeholder = ctx.tvText(14f, TvColors.TEXT2, bold = true, lines = 3).apply {
            gravity = Gravity.CENTER
            setPadding(ctx.dp(10), 0, ctx.dp(10), 0)
        }
        val art = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        poster.addView(placeholder, FrameLayout.LayoutParams(-1, -1))
        poster.addView(art, FrameLayout.LayoutParams(-1, -1))
        // At the slot's end (the start in a right-to-left language: the slot mirrors).
        slot.addView(poster, FrameLayout.LayoutParams(ctx.dp(POSTER_W_DP), ctx.dp(POSTER_H_DP), Gravity.END or Gravity.TOP))
        val h = CardHolder(slot, poster, art, placeholder, slot)
        h.expand = Runnable { }
        h.trailer = Runnable { }
        h.showName = Runnable { }
        TvFocus.card(poster, radiusDp = CARD_RADIUS_DP.toFloat(), scale = CARD_FOCUS_SCALE) { has -> cardFocus(h, has) }
        poster.setOnClickListener { v -> h.card?.takeIf { it !is TvCard.Skeleton }?.let { listener.onCardClicked(it, v) } }
        poster.setOnLongClickListener { v ->
            h.card?.takeIf { it !is TvCard.Skeleton }?.let { listener.onCardLongClicked(it, v) }
            true
        }
        return h
    }

    /** The numeral behind a Top 10 poster, and the poster read out with its place ("Number 3, Dune"). */
    private fun bindRank(h: CardHolder, slot: RankSlot, rank: Int) {
        slot.rank = rank
        val name = (h.card as? TvCard.Title)?.ch?.name?.let { Titles.clean(it) }
        h.root.contentDescription = if (rank > 0 && name != null) context.getString(R.string.r2h_rank_card, rank, name) else name
    }

    /** A genre pill (T8): 44dp, the TV pill's focus (white, a little larger), no subtitle, no icon. */
    private fun makePill(ctx: Context): PillHolder {
        val v = TextView(ctx).apply {
            textSize = PILL_TEXT_SP
            typeface = TV_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            minWidth = ctx.dp(PILL_H_DP)
            setPadding(ctx.dp(20), 0, ctx.dp(20), 0)
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.dp(PILL_H_DP)).apply {
                marginEnd = ctx.dp(PILL_GAP_DP)
            }
        }
        v.typeface = TV_TITLE
        TvFocus.pill(v)
        val h = PillHolder(v)
        // The pill's own look on focus, and the row remembers it (back from the rail, from a grid).
        val look = v.onFocusChangeListener
        v.setOnFocusChangeListener { view, has ->
            look?.onFocusChange(view, has)
            if (has) lastFocused = v
        }
        v.setOnClickListener { view ->
            val tile = h.tile ?: return@setOnClickListener
            val action = tile.action
            if (action != null) action(view) else listener.onTileClicked(tile, view)
        }
        return h
    }

    private fun bindPill(h: PillHolder, tile: TvTile) {
        h.tile = tile
        if (!TextUtils.equals(h.view.text, tile.title)) h.view.text = tile.title
        h.view.contentDescription = tile.title
    }

    private fun bindTile(h: TileHolder, tile: TvTile, style: TvStyle) {
        h.tile = tile
        sizeTo(h.root, style)
        // Channel rows' tiles are short: a smaller disc, one line under the name.
        val compact = style == TvStyle.LOGO
        if (h.compact != compact) {
            h.compact = compact
            val ctx = h.root.context
            val d = ctx.dp(if (compact) TILE_DISC_COMPACT_DP else TILE_DISC_DP)
            h.disc.layoutParams = h.disc.layoutParams.apply { width = d; height = d }
            h.title.layoutParams = (h.title.layoutParams as ViewGroup.MarginLayoutParams).apply { topMargin = ctx.dp(if (compact) 6 else 12) }
            h.title.maxLines = if (compact) 1 else 2
            h.sub.maxLines = if (compact) 1 else 2
        }
        h.icon.setImageResource(tile.icon)
        h.title.text = tile.title
        h.sub.text = tile.subtitle
        h.sub.isVisible = !tile.subtitle.isNullOrBlank()
    }

    private fun bindCard(h: CardHolder, card: TvCard, style: TvStyle) {
        h.card = card
        h.style = style
        resetWide(h)
        h.root.removeCallbacks(h.showName)
        // Loading stand-ins can't take focus (it would be thrown off when the real cards arrive).
        h.root.isFocusable = card !is TvCard.Skeleton
        sizeTo(h.root, style)
        h.root.progress = -1
        h.root.ticked = false
        h.art.setPadding(0, 0, 0, 0)
        h.art.scaleType = ImageView.ScaleType.CENTER_CROP
        h.placeholder.text = ""
        h.caption?.let { c ->
            c.box.animate().cancel()
            c.box.isVisible = false
            c.box.alpha = 1f
            c.logo.dispose()
        }
        h.wash?.let { w ->
            w.dispose()
            w.setImageDrawable(null)
            w.isVisible = false
        }
        if (card !is TvCard.Live && h.placeholder.gravity != Gravity.CENTER) {
            // It was a channel's: its name stood under the logo.
            h.placeholder.gravity = Gravity.CENTER
            h.placeholder.maxLines = 3
            h.root.context.dp(10).let { h.placeholder.setPadding(it, 0, it, 0) }
        }
        when (card) {
            is TvCard.Skeleton -> clearArt(h)
            is TvCard.Title -> {
                if (style == TvStyle.WIDE) bindWideTitle(h, card.ch) else art(h, card.ch.logo, Titles.clean(card.ch.name))
                h.root.ticked = watched(card.ch)
            }
            is TvCard.Live -> {
                h.art.scaleType = ImageView.ScaleType.FIT_CENTER
                val ctx = h.root.context
                val logo = !card.ch.logo.isNullOrBlank()
                h.art.setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(34))
                art(h, card.ch.logo, card.ch.name)
                // Its name stays, under the logo: a logo alone (missing, wrong, unknown) says little.
                h.placeholder.gravity = Gravity.CENTER_HORIZONTAL or if (logo) Gravity.BOTTOM else Gravity.CENTER_VERTICAL
                h.placeholder.maxLines = if (logo) 1 else 3
                h.placeholder.setPadding(ctx.dp(10), 0, ctx.dp(10), if (logo) ctx.dp(11) else 0)
            }
            is TvCard.Resume -> bindResume(h, card.p)
        }
    }

    /**
     * A title on a wide row (Tonight's film pick): its 16:9 backdrop with its name under it, as a
     * Continue-watching card reads, never its poster cropped to 16:9 (the poster when there is none).
     */
    private fun bindWideTitle(h: CardHolder, ch: com.fahadali.lumora.data.db.ChannelEntity) {
        val name = Titles.clean(ch.name)
        val c = caption(h)
        c.box.isVisible = true
        c.title.text = name
        c.title.isVisible = true
        c.logo.isVisible = false
        // "3 new episodes", "S2 E4 · Fri 2 Jan", what fits tonight.
        val said = ch.groupTitle.takeIf { it.firstOrNull() == TvRowsSource.SAID }?.drop(1) ?: h.card?.key?.let(TvTonight::callout)?.text
        c.sub.text = said
        c.sub.isVisible = !said.isNullOrBlank()
        val wide = TitleArt.backdrop(ch.url)
        if (wide == null) h.art.scaleType = ImageView.ScaleType.CENTER_CROP
        art(h, wide ?: ch.logo, name)
    }

    /** A title's or channel's own picture over its name. The same picture again: kept, no reload. */
    private fun art(h: CardHolder, url: String?, name: String) {
        h.placeholder.text = name
        val u = url?.takeIf { it.isNotBlank() }
        if (u != null && u == h.artUrl && h.art.drawable != null) return
        clearArt(h)
        if (u == null) return
        h.artUrl = u
        val card = h.card
        h.art.load(u) {
            crossfade(true)
            listener(
                // (A channel keeps its name: it stands under the logo.)
                onSuccess = { _, _ -> if (h.card === card && card !is TvCard.Live) h.placeholder.visibility = View.INVISIBLE },
                onError = { _, _ -> if (h.card === card) h.art.setImageDrawable(null) },
            )
        }
    }

    /** Nothing in flight, nothing shown: a reused card never paints its last title's picture. */
    private fun clearArt(h: CardHolder) {
        h.art.dispose()
        h.art.setImageDrawable(null)
        h.placeholder.visibility = View.VISIBLE
        h.artUrl = null
    }

    /**
     * Continue watching (T6), read the way Home's cards read: the show's name, "S1 · E3 · 23 min
     * left", the progress bar. A 16:9 picture, never a cropped poster: an episode's still, a Stremio
     * film's small backdrop with its logo instead of the name, an IPTV film's backdrop when the hero
     * found one, else its poster fitted whole over a wash of its own colours.
     */
    private fun bindResume(h: CardHolder, p: WatchProgressEntity) {
        val look = ResumeLabels.of(h.root.context, p)
        val name = Titles.clean(look.title)
        h.root.progress = look.progress ?: -1
        val c = caption(h)
        c.box.isVisible = true
        c.title.text = name
        c.title.isVisible = true
        c.logo.isVisible = false
        c.sub.text = look.line.orEmpty()
        c.sub.isVisible = !look.line.isNullOrBlank()
        clearArt(h)
        val card = h.card
        val stremio = Stremio.parseKey(p.url) != null
        val poster = p.poster?.takeIf { it.isNotBlank() }
        when {
            ResumeLabels.episode(p) != null -> {
                val backdrop = if (stremio) TvArt.backdropSmall(p.url) else null
                resumeArt(h, card, poster ?: backdrop, next = backdrop?.takeIf { poster != null && it != poster }, poster = null)
            }
            stremio -> {
                val backdrop = TvArt.backdropSmall(p.url)
                resumeArt(h, card, backdrop, next = null, poster = poster)
                // The logo goes over a backdrop only (over a poster the name reads better).
                if (backdrop != null) showLogo(h, card, TvArt.logo(p.url))
            }
            else -> {
                val backdrop = look.art?.takeIf { !look.artIsPoster && it.isNotBlank() } ?: iptvBackdrop(p)
                if (backdrop != null) resumeArt(h, card, backdrop, next = null, poster = poster) else posterWash(h, poster)
            }
        }
    }

    /**
     * An IPTV film's real backdrop, if the hero already read the film's info this session (TvMeta
     * keeps it by playlist and stream url, and a film's resume key is its stream url). No network.
     */
    private fun iptvBackdrop(p: WatchProgressEntity): String? {
        if (p.playlistId <= 0) return null
        val film = ChannelEntity(playlistId = p.playlistId, position = 0, name = "", groupTitle = "", url = p.url, kind = Kind.MOVIE)
        return TvMeta.cached(film)?.wide?.takeIf { it.isNotBlank() }
    }

    /** A wide picture cropped to the card; on a 404 / error [next], then [poster] on its wash. */
    private fun resumeArt(h: CardHolder, card: TvCard?, url: String?, next: String?, poster: String?) {
        if (url == null) {
            posterWash(h, poster)
            return
        }
        h.art.scaleType = ImageView.ScaleType.CENTER_CROP
        h.art.load(url) {
            crossfade(true)
            listener(
                onSuccess = { _, result ->
                    // Portrait after all (an episode saved with its show's poster, having no still of
                    // its own): the same picture fitted whole on its wash, never cropped to a strip.
                    // Same frame as the picture arrives, so the cropped one never shows.
                    // One from another device (the account keeps the show's poster): its wide picture first, or the
                    // poster's own printed title stood under the name (The Mandalorian on the TCL, 2026-12-25).
                    if (h.card === card && result.image.height > result.image.width && next != null) {
                        h.art.setImageDrawable(null)
                        resumeArt(h, card, next, null, poster ?: url)
                    } else if (h.card === card && result.image.height > result.image.width) {
                        h.art.scaleType = ImageView.ScaleType.FIT_CENTER
                        val wash = wash(h)
                        wash.isVisible = true
                        TvArt.loadWash(wash, url)
                        captionName(h)
                    }
                },
                onError = { _, _ ->
                    if (h.card !== card) return@listener
                    if (next != null) {
                        resumeArt(h, card, next, null, poster)
                    } else {
                        posterWash(h, poster)
                        captionName(h)
                    }
                },
            )
        }
    }

    /** The poster fitted whole, over a soft wash of its own colours (never a blank tile). */
    private fun posterWash(h: CardHolder, poster: String?) {
        if (poster == null) {
            clearArt(h)
            return
        }
        val wash = wash(h)
        wash.isVisible = true
        h.art.scaleType = ImageView.ScaleType.FIT_CENTER
        val card = h.card
        h.art.load(poster) {
            crossfade(true)
            listener(
                // After the poster: its file is in the disk cache then (no second download).
                onSuccess = { _, _ -> if (h.card === card) TvArt.loadWash(wash, poster) },
                onError = { _, _ ->
                    if (h.card !== card) return@listener
                    h.art.setImageDrawable(null)
                    wash.isVisible = false
                },
            )
        }
    }

    /** The caption's logo for [url] (text fallback: none, a 404, or slower than [NAME_AFTER_MS]). */
    private fun showLogo(h: CardHolder, card: TvCard?, url: String?) {
        val c = caption(h)
        h.root.removeCallbacks(h.showName)
        if (url == null) {
            captionName(h)
            return
        }
        c.logo.isVisible = true
        c.title.isVisible = false
        TvArt.loadLogo(c.logo, url) { ok ->
            if (h.card !== card) return@loadLogo
            h.root.removeCallbacks(h.showName)
            c.logo.isVisible = ok
            c.title.isVisible = !ok
        }
        if (c.logo.isVisible && c.logo.drawable == null) h.root.postDelayed(h.showName, NAME_AFTER_MS)
    }

    /** The name instead of a logo (the picture behind fell back to the poster, or there is none). */
    private fun captionName(h: CardHolder) {
        val c = h.caption ?: return
        h.root.removeCallbacks(h.showName)
        c.logo.dispose()
        c.logo.isVisible = false
        c.title.isVisible = true
    }

    private fun watched(ch: ChannelEntity): Boolean =
        ch.kind != Kind.LIVE && context.app.watchedFor(ch.playlistId).isWatched(ch.url)

    private fun bindTick(h: CardHolder) {
        val c = h.card as? TvCard.Title
        h.root.ticked = c != null && !h.expanded && watched(c.ch)
    }

    /** Every row's cards, the visible ones and those waiting in the pool: their ticks only. */
    private fun refreshTicks() {
        rowHolders.forEach { r ->
            val n = r.cards.itemCount
            if (n > 0) r.cards.notifyItemRangeChanged(0, n, PAYLOAD_TICK)
        }
    }

    private fun release(h: CardHolder) {
        resetWide(h)
        h.root.removeCallbacks(h.showName)
        clearArt(h)
        h.wash?.let { it.dispose(); it.setImageDrawable(null) }
        h.caption?.logo?.let { it.dispose(); it.setImageDrawable(null) }
        h.card = null
    }

    private fun cardFocus(h: CardHolder, has: Boolean) {
        h.root.removeCallbacks(h.expand)
        if (!has) {
            h.metaJob?.cancel()
            if (h.expanded) collapse(h)
            return
        }
        lastFocused = h.root
        h.metaTried = false
        val card = h.card ?: return
        listener.onCardFocused(card)
        // This card's row as it is now (pooled cards move between rows).
        val a = h.bindingAdapter as? CardAdapter
        val i = h.bindingAdapterPosition
        if (a != null && i >= 0) listener.onNeighbours(((i + 1)..(i + 4)).mapNotNull { a.cardAt(it) } + listOfNotNull(a.cardAt(i - 1)))
        if (h.style == TvStyle.POSTER && card is TvCard.Title) h.root.postDelayed(h.expand, EXPAND_AFTER_MS)
    }

    // ── A poster widening into its backdrop (T7) ──

    /**
     * Focus rested on a poster: it opens into a wide card with the title's backdrop and logo
     * (NuvioTV). Only this card's picture loads, only now. The page's answer first (the picture its
     * hero shows); else a Stremio title's small MetaHub backdrop (Search has no hero to ask); an
     * IPTV title only with a real backdrop, so it may need its info first. Never the poster.
     */
    private fun expand(h: CardHolder) {
        val card = h.card as? TvCard.Title ?: return
        if (!h.root.isFocused || h.expanded) return
        val url = listener.wideArt(card) ?: fallbackWide(card.ch)
        if (url != null) loadWide(h, card, url) else wideFromMeta(h, card, failed = null)
    }

    private fun fallbackWide(ch: ChannelEntity): String? =
        if (Stremio.parseKey(ch.url) != null) TvArt.backdropSmall(ch.url) else null

    private fun loadWide(h: CardHolder, card: TvCard.Title, url: String) {
        wide(h).load(url) {
            crossfade(false)
            size(WIDE_W_PX, WIDE_H_PX)
            listener(
                onSuccess = { _, _ -> if (h.root.isFocused && h.card === card && !h.expanded) open(h, card) },
                onError = { _, _ -> if (h.root.isFocused && h.card === card) wideFromMeta(h, card, failed = url) },
            )
        }
    }

    /** Once per rest: the title's info (its real backdrop), then try again if focus is still here. */
    private fun wideFromMeta(h: CardHolder, card: TvCard.Title, failed: String?) {
        if (h.metaTried) return
        h.metaTried = true
        h.metaJob?.cancel()
        h.metaJob = scope.launch {
            val info = TvMeta.of(context, card.ch)
            if (h.card !== card || !h.root.isFocused || h.expanded) return@launch
            val url = listener.wideArt(card)?.takeIf { it != failed } ?: info?.wide?.takeIf { it != failed } ?: return@launch
            loadWide(h, card, url)
        }
    }

    private fun open(h: CardHolder, card: TvCard.Title) {
        val wide = h.wide ?: return
        h.expanded = true
        h.baseWidth = h.root.layoutParams.width
        h.root.ticked = false
        // First: from here on the row lays itself out, so the views shown below don't re-lay out the page.
        animateWidth(h, h.baseWidth, h.root.context.dp(WIDE_DP))
        wide.animate().cancel()
        wide.isVisible = true
        wide.alpha = 0f
        wide.animate().alpha(1f).setStartDelay(0).setDuration(260).start()
        val c = caption(h)
        c.title.text = Titles.clean(card.ch.name)
        c.sub.isVisible = false
        showLogo(h, card, TvArt.logo(card.ch.url))
        c.box.animate().cancel()
        c.box.isVisible = true
        c.box.alpha = 0f
        c.box.animate().alpha(1f).setStartDelay(120).setDuration(220).start()
        h.root.postDelayed(h.trailer, TRAILER_AFTER_MS)
    }

    /**
     * Still resting on the opened card: its trailer plays in it, muted, from the start (2026-12-23, the owner: "if we stay there
     * again for a few seconds it can start the trailer"). None, or one YouTube won't play in an app: the card stays as it is.
     * Settings, Look: "Trailers play by themselves".
     */
    private fun trailer(h: CardHolder) {
        val card = h.card as? TvCard.Title ?: return
        val here = { h.root.isFocused && h.expanded && h.card === card }
        // Something open over the page, or a TV with hardly any memory: no web player on top of that.
        if (!here() || !h.root.hasWindowFocus() || context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true) return
        val film = h.film ?: FrameLayout(h.root.context).also { h.film = it; h.root.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        film.bringToFront()
        film.post { if (here()) com.fahadali.lumora.ui.common.TileMoments.onLongPress(h.root, card.ch.playlistId, card.ch.url, artBox = film, whole = true, still = here) }
    }

    private fun endTrailer(h: CardHolder) {
        h.root.removeCallbacks(h.trailer)
        if ((h.film?.childCount ?: 0) > 0) com.fahadali.lumora.ui.lumen.moments.Moments.stopAll()
    }

    private fun collapse(h: CardHolder) {
        endTrailer(h)
        h.expanded = false
        h.metaJob?.cancel()
        h.root.removeCallbacks(h.showName)
        animateWidth(h, h.root.layoutParams.width, h.baseWidth)
        h.wide?.let { w ->
            w.animate().cancel()
            w.animate().alpha(0f).setStartDelay(0).setDuration(140).withEndAction { if (!h.expanded) w.isVisible = false }.start()
        }
        if (h.style == TvStyle.POSTER) h.caption?.let { c ->
            c.box.animate().cancel()
            c.box.isVisible = false
            c.box.alpha = 1f
            c.logo.dispose()
        }
        bindTick(h)
    }

    /**
     * The card's width, animated. Its row lays itself out meanwhile ([RowList]), so the width change
     * doesn't re-lay out the whole page every frame.
     */
    private fun animateWidth(h: CardHolder, from: Int, to: Int) {
        h.widthAnim?.cancel()
        h.widthAnim = null
        if (from == to) return
        val list = h.root.parent as? RowList
        list?.let { it.widthAnims++ }
        h.widthAnim = ValueAnimator.ofInt(from, to).apply {
            duration = if (to > from) 300 else 200
            interpolator = Motion.DECELERATE
            addUpdateListener { a ->
                val lp = h.root.layoutParams
                lp.width = a.animatedValue as Int
                // Grown by its light too, a wide card reached further over its gap than a poster: the gap grows with it.
                val wide = ((lp.width - h.baseWidth) / (h.root.context.dp(WIDE_DP) - h.baseWidth).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                (lp as? ViewGroup.MarginLayoutParams)?.marginEnd = h.root.context.dp(CARD_GAP_DP + WIDE_GAP_MORE_DP * wide)
                h.root.layoutParams = lp
                // Keep the card's left edge on the anchor while it widens / narrows (the row
                // re-laid out around it and drifted ~12dp left, cutting the outline).
                val rv = h.root.parent as? RecyclerView
                if (rv != null && h.root.isFocused) rv.post {
                    val dx = h.root.left - rv.paddingLeft
                    if (dx != 0 && h.root.isFocused) rv.scrollBy(dx, 0)
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    list?.let { it.widthAnims-- }
                }
            })
            start()
        }
    }

    private fun resetWide(h: CardHolder) {
        endTrailer(h)
        h.root.removeCallbacks(h.expand)
        h.metaJob?.cancel()
        h.metaJob = null
        h.metaTried = false
        h.widthAnim?.cancel()
        h.widthAnim = null
        h.expanded = false
        h.wide?.let { w ->
            w.animate().cancel()
            w.isVisible = false
            w.alpha = 1f
            w.dispose()
            w.setImageDrawable(null)
        }
    }

    // ── Views made when first needed ──

    /** Title, episode line and logo over a soft shade at the bottom (Resume cards, widened posters). */
    private fun caption(h: CardHolder): Caption {
        h.caption?.let { return it }
        val ctx = h.root.context
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(ctx.dp(14), ctx.dp(24), ctx.dp(14), ctx.dp(14))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xE6000000.toInt(), 0x00000000))
            isVisible = false
        }
        val logo = LogoImageView(ctx).apply { isVisible = false }
        val title = ctx.tvText(15f, TvColors.TEXT, bold = true)
        val sub = ctx.tvText(13f, TvColors.TEXT2)
        box.addView(logo, LinearLayout.LayoutParams(-1, ctx.dp(LOGO_BOX_DP)).apply { bottomMargin = ctx.dp(4) })
        box.addView(title, LinearLayout.LayoutParams(-1, -2))
        box.addView(sub, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(3) })
        // Last: over the art and the wide picture.
        h.root.addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        return Caption(box, logo, title, sub).also { h.caption = it }
    }

    /** The 16:9 picture a poster opens into (over the poster, under the caption). */
    private fun wide(h: CardHolder): ImageView {
        h.wide?.let { return it }
        val v = ImageView(h.root.context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            isVisible = false
        }
        h.root.addView(v, h.root.indexOfChild(h.art) + 1, FrameLayout.LayoutParams(-1, -1))
        return v.also { h.wide = it }
    }

    /** The poster's wash (under the poster). */
    private fun wash(h: CardHolder): ImageView {
        h.wash?.let { return it }
        val v = ImageView(h.root.context).apply {
            TvArt.washView(this)
            isVisible = false
        }
        h.root.addView(v, h.root.indexOfChild(h.art), FrameLayout.LayoutParams(-1, -1))
        return v.also { h.wash = it }
    }

    /** The watched tick, drawn once and shared by every card. */
    private fun tick(): Bitmap? {
        tickArt?.let { return it }
        val d = ContextCompat.getDrawable(context, R.drawable.ic_watched_tick) ?: return null
        val s = context.dp(TICK_DP)
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, s, s)
        d.draw(Canvas(b))
        tickArt = b
        return b
    }

    // ── Made ahead ──

    /**
     * Once the first rows are up: cards (and a couple of rows) made a few at a time while the TV is
     * idle, so the next rows come in without creating views in the middle of a D-pad move.
     */
    private fun prewarmSoon() {
        if (prewarmStarted) return
        prewarmStarted = true
        val factory = CardAdapter()
        var cardsMade = 0
        var rowsMade = 0
        var spentNs = 0L
        Looper.myQueue().addIdleHandler(object : MessageQueue.IdleHandler {
            override fun queueIdle(): Boolean {
                if (!isAttachedToWindow) return false
                // Not in the middle of a move: the next idle moment.
                if (scrollState != SCROLL_STATE_IDLE) return true
                val t = System.nanoTime()
                if (rowsMade < PREWARM_ROWS) {
                    recycledViewPool.putRecycledView(rows.createViewHolder(this@TvRowsView, 0))
                    rowsMade++
                }
                repeat(PREWARM_STEP) {
                    if (cardsMade < PREWARM_CARDS) {
                        pool.putRecycledView(factory.createViewHolder(this@TvRowsView, TYPE_CARD))
                        cardsMade++
                    }
                }
                spentNs += System.nanoTime() - t
                val more = cardsMade < PREWARM_CARDS
                if (!more) PerfLog.log("tv rows: $cardsMade cards and $rowsMade rows made ahead while idle, ${spentNs / 1_000_000} ms in all")
                return more
            }
        })
    }

    // ── Types ──

    private sealed interface Slot {
        val key: String
        /** [rank]: its Top 10 place (1-based), 0 outside a Top 10 row. */
        data class Card(val card: TvCard, val rank: Int = 0) : Slot { override val key get() = card.key }
        data class Tile(val tile: TvTile) : Slot { override val key get() = "tile:" + tile.key }
    }

    private object RowDiff : DiffUtil.ItemCallback<TvRow>() {
        override fun areItemsTheSame(a: TvRow, b: TvRow) = a.key == b.key
        override fun areContentsTheSame(a: TvRow, b: TvRow) = a == b
    }

    private object SlotDiff : DiffUtil.ItemCallback<Slot>() {
        override fun areItemsTheSame(a: Slot, b: Slot) = a.key == b.key
        override fun areContentsTheSame(a: Slot, b: Slot) = a == b
    }

    private class Failure(val at: Long, val count: Int)

    private class Loaded(val title: String, val cards: List<TvCard>)

    /**
     * A card. [root] is the card itself (what takes focus and draws the art); [item] what its row
     * lays out: the card, or a Top 10 card's [slot] around it.
     */
    private class CardHolder(
        item: View,
        val root: CardFrame,
        val art: ImageView,
        val placeholder: TextView,
        val slot: RankSlot? = null,
    ) : RecyclerView.ViewHolder(item) {
        var card: TvCard? = null
        var style = TvStyle.POSTER
        /** What [art] shows or is loading (a rebind with the same picture keeps it). */
        var artUrl: String? = null
        var caption: Caption? = null
        var wide: ImageView? = null
        var wash: ImageView? = null
        var baseWidth = 0
        var expanded = false
        var metaTried = false
        var widthAnim: ValueAnimator? = null
        var metaJob: Job? = null
        lateinit var expand: Runnable
        lateinit var trailer: Runnable
        /** Over everything in the opened card: the trailer's place (YouTube: nothing of ours over the video). */
        var film: FrameLayout? = null
        lateinit var showName: Runnable
    }

    private class TileHolder(
        val root: FrameLayout,
        val disc: View,
        val title: TextView,
        val icon: ImageView,
        val sub: TextView,
    ) : RecyclerView.ViewHolder(root) {
        var tile: TvTile? = null
        var compact: Boolean? = null
    }

    private class PillHolder(val view: TextView) : RecyclerView.ViewHolder(view) {
        var tile: TvTile? = null
    }

    private class Caption(val box: LinearLayout, val logo: LogoImageView, val title: TextView, val sub: TextView)

    /**
     * A Top 10 card's slot: the rank numeral (Netflix's Top 10 idea, drawn, never an image) at its
     * start, the poster at its end covering the numeral's far part. The numeral is a heavy sans
     * (weight 900), about [RANK_GLYPH] of the poster's height, its foot on the poster's foot, in
     * white fading from 85% at its top to 20% at its foot; no outline, no shadow. As wide as the
     * open part plus the poster's near half at most: wider ("10") it is condensed first, then made
     * smaller. Mirrored right-to-left. The paint is reset on every draw (CLAUDE.md "Custom
     * drawables"); the gradient is made only when the size or the rank changes, never per frame.
     */
    private class RankSlot(context: Context) : FrameLayout(context) {
        /** The poster's glow (it sits in this slot, not in the row). */
        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            TvHalo.draw(canvas, child)
            return super.drawChild(canvas, child, drawingTime)
        }

        var rank = 0
            set(value) {
                if (field == value) return
                field = value
                text = if (value > 0) value.toString() else ""
                shader = null
                invalidate()
            }
        private var text = ""
        private val paint = Paint()
        /** Made for [madeFor] (null: to be made again, the rank changed). */
        private var shader: LinearGradient? = null
        /** The slot's width, height, poster width and direction [shader] and the sizes below were made for. */
        private val madeFor = IntArray(4)
        // Not "scaleX" / "textSize": a View's own properties by those names (CLAUDE.md).
        private var glyphSize = 0f
        private var condense = 1f
        private var glyphW = 0f
        private val pad = context.dp(2).toFloat()
        private val foot = context.dp(1).toFloat()

        init {
            // Draws itself (the numeral) under its child (the poster).
            setWillNotDraw(false)
            clipChildren = false
            clipToPadding = false
            isFocusable = false
            descendantFocusability = FOCUS_AFTER_DESCENDANTS
        }

        override fun onDraw(canvas: Canvas) {
            if (text.isEmpty() || width == 0 || height == 0) return
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val posterW = getChildAt(0)?.width?.takeIf { it > 0 } ?: (height / 1.5f).toInt()
            measureGlyph(posterW, rtl)
            // A clean paint every draw: a reused one keeps whatever the last draw left on it.
            paint.reset()
            paint.isAntiAlias = true
            paint.typeface = RANK_FACE
            paint.textSize = glyphSize
            paint.textScaleX = condense
            paint.shader = shader
            val x = if (rtl) width - pad - glyphW else pad
            canvas.drawText(text, x, height - foot, paint)
        }

        /** The numeral's size, condensing and gradient for this slot, made once per change. */
        private fun measureGlyph(posterW: Int, rtl: Boolean) {
            val dir = if (rtl) 1 else 0
            if (shader != null && madeFor[0] == width && madeFor[1] == height && madeFor[2] == posterW && madeFor[3] == dir) return
            madeFor[0] = width
            madeFor[1] = height
            madeFor[2] = posterW
            madeFor[3] = dir
            paint.reset()
            paint.typeface = RANK_FACE
            val glyphH = height * RANK_GLYPH
            // A digit's height is about 0.73 of the text size (Roboto Black): [digitHeight].
            var size = glyphH / digitHeight(paint)
            paint.textSize = size
            var w = paint.measureText(text)
            // The open part and the poster's near half, at most.
            val room = (width - posterW) + posterW * RANK_UNDER - pad
            var squeeze = 1f
            if (w > room) {
                squeeze = maxOf(RANK_MIN_CONDENSE, room / w)
                w *= squeeze
                if (w > room) {
                    size *= room / w
                    w = room
                }
            }
            glyphSize = size
            condense = squeeze
            glyphW = w
            // The gradient spans the glyph as drawn (smaller when "10" had to shrink).
            val top = height - foot - size * digitHeight(paint)
            shader = LinearGradient(0f, top, 0f, height - foot, RANK_TOP, RANK_FOOT, Shader.TileMode.CLAMP)
        }

        private companion object {
            /** The numeral's height, of the poster's. */
            const val RANK_GLYPH = 0.72f
            /** How far under the poster the numeral may reach: its near half. */
            const val RANK_UNDER = 0.5f
            /** Condensed no further than this before it is made smaller. */
            const val RANK_MIN_CONDENSE = 0.72f
            /** TEXT at 85% at the numeral's top, 20% at its foot. */
            const val RANK_TOP = 0xD9FFFFFF.toInt()
            const val RANK_FOOT = 0x33FFFFFF

            /** Weight 900 where the TV can say so (API 28+), else Roboto Black by name. */
            val RANK_FACE: Typeface =
                if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.SANS_SERIF, 900, false)
                else Typeface.create("sans-serif-black", Typeface.NORMAL)

            private var digitShare = 0f

            /** A digit's height as a share of the text size, measured once ("0" at 100px). */
            fun digitHeight(p: Paint): Float {
                if (digitShare > 0f) return digitShare
                val size = p.textSize
                p.textSize = 100f
                val r = Rect()
                p.getTextBounds("0", 0, 1, r)
                p.textSize = size
                digitShare = (r.height() / 100f).takeIf { it > 0.3f } ?: 0.72f
                return digitShare
            }
        }
    }

    /**
     * A card. Its art and name are child views; its progress bar and watched tick are drawn here
     * (no ProgressBar, LayerDrawable or tick view per card).
     */
    private class CardFrame(context: Context, private val tickArt: () -> Bitmap?) : FrameLayout(context) {
        /** Out of 1000; -1: no bar. */
        var progress = -1
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }
        var ticked = false
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }
        private val paint = Paint()
        private val barHeight = context.dp(4).toFloat()
        private val tickMargin = context.dp(8).toFloat()

        init {
            TvLight.follow(this) { if (progress >= 0) invalidate() }
        }

        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            if (progress >= 0) {
                // Reset on every draw: a paint left in another state by one draw spoils the next.
                paint.reset()
                paint.style = Paint.Style.FILL
                paint.color = TRACK
                canvas.drawRect(0f, h - barHeight, w, h, paint)
                val fill = w * progress.coerceIn(0, 1000) / 1000f
                // The page's light, as everything else that is lit (it stayed amber on a blue page).
                paint.color = TvLight.accent
                if (rtl) canvas.drawRect(w - fill, h - barHeight, w, h, paint) else canvas.drawRect(0f, h - barHeight, fill, h, paint)
            }
            if (ticked) {
                val b = tickArt() ?: return
                paint.reset()
                paint.isFilterBitmap = true
                val left = if (rtl) tickMargin else w - tickMargin - b.width
                canvas.drawBitmap(b, left, tickMargin, paint)
            }
        }
    }

    /**
     * A row's cards. While a card widens or narrows ([widthAnims] > 0) it is a layout boundary: the
     * width change re-lays out this row alone, at the same height (TvHeroInfo's trick), instead of
     * climbing up to the window on every frame. Otherwise it asks its parents as usual.
     */
    private class RowList(context: Context, private val clipStart: Int) : RecyclerView(context) {
        var widthAnims = 0
            set(value) {
                field = value.coerceAtLeast(0)
            }
        private var selfLayoutPending = false
        private var selfLayout: Runnable? = null

        init {
            // The focused card last: its glow lies over its neighbours.
            setChildDrawingOrderCallback { count, i -> focusedLast(count, i, focusedChild) }
        }

        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            // Past the anchor it is gone: the glow's room at the row's start never shows a sliver of the card before.
            if (child.right <= paddingLeft && layoutDirection != LAYOUT_DIRECTION_RTL) return false
            TvHalo.draw(canvas, child)
            return super.drawChild(canvas, child, drawingTime)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            // Room for the glow above and below its card (it ended in a straight line).
            val room = context.dp(16)
            clipBounds = Rect(clipStart, -room, w, h + room)
        }

        /**
         * A Top 10 poster sits inside its slot, a little in from the row's start: from the first one,
         * the focus finder would take a card of the row below (to its left) instead of leaving the
         * row. Toward the row's start from its first card there is nothing (the page opens the rail,
         * CLAUDE.md "TV rail"); everything else as usual.
         */
        override fun focusSearch(focused: View?, direction: Int): View? {
            if (focused != null && focused.parent !== this) {
                val start = if (layoutDirection == LAYOUT_DIRECTION_RTL) View.FOCUS_RIGHT else View.FOCUS_LEFT
                if (direction == start) {
                    val item = findContainingItemView(focused)
                    if (item != null && getChildAdapterPosition(item) == 0) return null
                }
            }
            return super.focusSearch(focused, direction)
        }

        override fun requestLayout() {
            if (widthAnims <= 0 || !isLaidOut || width == 0 || height == 0 || isInLayout) {
                super.requestLayout()
                return
            }
            forceLayout()
            if (selfLayoutPending) return
            selfLayoutPending = true
            post(selfLayout ?: Runnable { layoutSelf() }.also { selfLayout = it })
        }

        private fun layoutSelf() {
            selfLayoutPending = false
            if (width == 0 || height == 0) return
            measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            layout(left, top, right, bottom)
        }
    }

    /** A clear logo at the bottom start of its box, as large as fits in [LOGO_MAX_W] of its width. */
    private class LogoImageView(context: Context) : ImageView(context) {
        private var fit: Matrix? = null

        init {
            scaleType = ScaleType.MATRIX
        }

        override fun setImageDrawable(drawable: Drawable?) {
            super.setImageDrawable(drawable)
            place()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            place()
        }

        private fun place() {
            val d = drawable ?: return
            val dw = d.intrinsicWidth
            val dh = d.intrinsicHeight
            val vw = width - paddingLeft - paddingRight
            val vh = height - paddingTop - paddingBottom
            if (dw <= 0 || dh <= 0 || vw <= 0 || vh <= 0) return
            val s = minOf(vw * LOGO_MAX_W / dw, vh.toFloat() / dh)
            val m = fit ?: Matrix().also { fit = it }
            m.setScale(s, s)
            val x = if (layoutDirection == LAYOUT_DIRECTION_RTL) vw - dw * s else 0f
            m.postTranslate(x, vh - dh * s)
            imageMatrix = m
        }
    }

    /**
     * Debug builds: what building rows and cards costs in one go (`adb logcat -s Lumora-Perf`), so a
     * hitch on Down can be read off the TV instead of guessed at. Only slow goes are logged.
     */
    private class RowPerf(private val view: View) {
        private var cardsMade = 0
        private var madeNs = 0L
        private var cardsBound = 0
        private var boundNs = 0L
        private var rowsMade = 0
        private var rowsBound = 0
        private var rowNs = 0L
        private var posted = false
        private val flush = Runnable { report() }

        fun start(): Long = if (BuildConfig.DEBUG) System.nanoTime() else 0L

        fun cardMade(t0: Long) {
            if (t0 == 0L) return
            cardsMade++
            madeNs += System.nanoTime() - t0
            later()
        }

        fun cardBound(t0: Long) {
            if (t0 == 0L) return
            cardsBound++
            boundNs += System.nanoTime() - t0
            later()
        }

        fun rowMade(t0: Long) {
            if (t0 == 0L) return
            rowsMade++
            rowNs += System.nanoTime() - t0
            later()
        }

        fun rowBound(t0: Long) {
            if (t0 == 0L) return
            rowsBound++
            rowNs += System.nanoTime() - t0
            later()
        }

        private fun later() {
            if (posted) return
            posted = true
            view.post(flush)
        }

        private fun report() {
            posted = false
            val ms = (madeNs + boundNs + rowNs) / 1e6
            if (ms >= SLOW_GO_MS) {
                PerfLog.log(
                    String.format(
                        Locale.ROOT, "tv rows: %.1f ms in one go: %d cards made %.1f ms, %d bound %.1f ms, rows %d made / %d bound %.1f ms",
                        ms, cardsMade, madeNs / 1e6, cardsBound, boundNs / 1e6, rowsMade, rowsBound, rowNs / 1e6,
                    ),
                )
            }
            cardsMade = 0
            madeNs = 0
            cardsBound = 0
            boundNs = 0
            rowsMade = 0
            rowsBound = 0
            rowNs = 0
        }
    }
}

private const val LOG_TAG = "TvRows"

/** Focus rests on a poster this long before it widens (NuvioTV; 1.1 s felt slow). */
private const val EXPAND_AFTER_MS = 700L
/** Rested on the opened card this long: its trailer. */
private const val TRAILER_AFTER_MS = 2_500L
private const val WIDE_DP = 314
/** The wide picture's decode size (px): the widened card is 314 x 177 dp. */
private const val WIDE_W_PX = 640
private const val WIDE_H_PX = 360

private const val TYPE_CARD = 0
private const val TYPE_RESUME = 1
private const val TYPE_TILE = 2
private const val TYPE_RANKED = 3
private const val TYPE_PILL = 4
private const val PAYLOAD_TICK = "tick"

private const val CARD_GAP_DP = 14
private const val WIDE_GAP_MORE_DP = 7
private const val CARD_RADIUS_DP = 16

/** The room around a row's cards for the focused one to grow and glow in. */
private const val ROW_TOP_DP = 18
private const val ROW_BOTTOM_DP = 20
private const val CLIP_START_DP = 24

/** The rows list's top few dp are never drawn (a scrolled-up row's tail; the focused row starts lower). */
private const val ROWS_CLIP_TOP_DP = 8

/** A focused row card grows this much, inside its title's light. */
private const val CARD_FOCUS_SCALE = 1.06f
private const val POSTER_W_DP = 118
private const val POSTER_H_DP = 177
/** A Top 10 card's slot: one and a half posters (the numeral in the open half). */
private const val RANK_SLOT_W_DP = 177
/** The genre pills: their height, the gap between them, the row's room above and below. */
private const val PILL_H_DP = 38
private const val PILL_GAP_DP = 10
private const val PILL_TEXT_SP = 15f
private const val PILL_ROW_TOP_DP = 18
private const val PILL_ROW_BOTTOM_DP = 16
private const val TICK_DP = 26
private const val TRACK = 0x55FFFFFF
private const val TILE_EDGE = 0x1FFFFFFF
private const val TILE_DISC_DP = 44
private const val TILE_DISC_COMPACT_DP = 32
private const val LOGO_BOX_DP = 34
/** A caption logo is at most this share of the card's width. */
private const val LOGO_MAX_W = 0.62f
private const val NAME_AFTER_MS = 350L

/** A failed lazy row is asked again after this long (on its next bind, or by itself a few times). */
private const val RETRY_AFTER_MS = 30_000L
private const val AUTO_RETRIES = 2

private const val PREWARM_CARDS = 28
private const val PREWARM_ROWS = 2
private const val PREWARM_STEP = 4
/** A go of row / card building worth logging (debug builds). */
private const val SLOW_GO_MS = 8.0

/** Positions the focused child at the start of the scroll area instead of "just visible". */
class TvAlignedLayoutManager(context: Context, orientation: Int) : LinearLayoutManager(context, orientation, false) {
    init {
        // A couple of extra rows / cards ready off screen, so D-pad moves never wait on binding.
        isItemPrefetchEnabled = true
    }

    override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
        if (orientation == HORIZONTAL) {
            // A row is filled past the screen's edge both ways.
            val extra = width / 2
            extraLayoutSpace[0] = extra
            extraLayoutSpace[1] = extra
            return
        }
        // Rows: the one above the focused row stays laid out (it sits scrolled out of sight, and Up
        // needs it). Nothing extra below: the next row is already in view, prefetch brings the one
        // after, and building half a screen of rows ahead was most of a page's first-frame work.
        var tallest = 0
        for (i in 0 until childCount) tallest = maxOf(tallest, getChildAt(i)?.height ?: 0)
        extraLayoutSpace[0] = if (tallest > 0) tallest else height / 2
        extraLayoutSpace[1] = 0
    }

    override fun requestChildRectangleOnScreen(parent: RecyclerView, child: View, rect: Rect, immediate: Boolean, focusedChildVisible: Boolean): Boolean {
        val delta = if (orientation == HORIZONTAL) getDecoratedLeft(child) - paddingLeft else getDecoratedTop(child) - paddingTop
        if (delta == 0) return false
        val dx = if (orientation == HORIZONTAL) delta else 0
        val dy = if (orientation == VERTICAL) delta else 0
        // Short and decisive: a remote press should land almost at once (long tails felt sluggish).
        if (immediate) parent.scrollBy(dx, dy) else parent.smoothScrollBy(dx, dy, Motion.DECELERATE, if (orientation == VERTICAL) 260 else 200)
        return true
    }
}
