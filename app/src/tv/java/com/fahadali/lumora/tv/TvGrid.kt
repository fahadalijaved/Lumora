package com.fahadali.lumora.tv

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.CombinedLoadStates
import androidx.paging.LoadState
import androidx.paging.LoadStateAdapter
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingDataAdapter
import androidx.paging.map
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.Facts
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.SORT_AZ
import com.fahadali.lumora.data.SORT_DEFAULT
import com.fahadali.lumora.data.SORT_NEWEST
import com.fahadali.lumora.data.SORT_TOP
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ChannelRow
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.CatalogPage
import com.fahadali.lumora.data.stremio.CatalogPagingSource
import com.fahadali.lumora.data.stremio.DiscoverSource
import com.fahadali.lumora.data.stremio.ExtraDef
import com.fahadali.lumora.data.stremio.GenreCatalogs
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleBackdrops
import com.fahadali.lumora.data.stremio.TitleLogos
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.FocusRing
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.common.accentColor
import com.fahadali.lumora.ui.common.followWatchedTicks
import com.fahadali.lumora.ui.common.ratingLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Every title of one group on TV ("See all" at the end of a row), NuvioTV / Google TV style: the
 * focused title's artwork fills the screen behind, a compact hero (logo or name, meta, two lines of
 * synopsis) follows focus, sort pills sit on the header, and the poster grid's focused row slides up
 * to a fixed spot while its columns stay put.
 *
 * Categories mode ([categoriesIntent], IPTV Movies / Series): the Live page's two panes, the
 * categories (pinned first, hidden ones left out) on the left and the chosen one's posters on the
 * right. Moving across the categories previews them; Left from the grid's first column goes back.
 *
 * Genre mode ([genreIntent], Stremio Movies / Series, T8): one genre's titles (or all of a type's)
 * from the addons, endless, in three orders on the header's pills: Popular, Top rated and New, each
 * the first catalog of that kind that can be asked for the genre ([TvGenreGrid]; an order no
 * catalog has is left out). Paged by `skip` (CatalogPagingSource, with its genre re-check).
 *
 * Local paging (`pageChannels`), keyed by url: a refresh re-inserts every row with a new id, and a
 * list keyed by id dropped focus to the first card. Recreated (a TV may drop the activity behind
 * the player), the grid comes back to the card that was first on screen and the one focus was on
 * (R1-06), once the page that holds them is in.
 */
class TvGridActivity : AppCompatActivity(), FocusRing.Exempt {

    private val repo by lazy { app.repository }
    private val playlistId by lazy { intent.getLongExtra(EXTRA_PLAYLIST_ID, -1L) }
    private val kind by lazy { intent.getStringExtra(EXTRA_KIND) ?: Kind.MOVIE }
    /** Categories mode: the groups column on the left, the chosen group's grid on the right. */
    private val browse by lazy { intent.getBooleanExtra(EXTRA_CATEGORIES, false) }
    private val live get() = kind == Kind.LIVE

    /** Genre mode ([genreIntent]): a Stremio genre's titles (null genre: all of [stremioType]'s). */
    private val genreMode by lazy { intent.getBooleanExtra(EXTRA_GENRE_MODE, false) }
    private val stremioType by lazy { if (intent.getStringExtra(EXTRA_TYPE) == Stremio.TYPE_SERIES) Stremio.TYPE_SERIES else Stremio.TYPE_MOVIE }
    /** The genre as it was asked for (any addon's spelling: "Science Fiction" finds "Sci-Fi"). */
    private val genreAsked by lazy { intent.getStringExtra(EXTRA_GENRE_NAME)?.trim()?.takeIf { it.isNotEmpty() } }
    /** What each order's pill asks (genre mode), by sort id ([G_POPULAR], [G_TOP], [G_NEW]). */
    private var genrePicks: Map<Int, TvGenreGrid.Pick> = emptyMap()
    private var genreSources: List<DiscoverSource> = emptyList()
    /** Each title's index for the life of the page: the rows' ids stay put across re-maps. */
    private val genreIndexes = ConcurrentHashMap<String, Int>()
    private val nextGenreIndex = AtomicInteger()

    /** Recreated: the card first on screen, and the one focus was on (R1-06). */
    private var restoreFirst: String? = null
    private var restoreFocus: String? = null
    /** The item count when more was last asked for while restoring (nothing came: give up). */
    private var restoreAskedAt = -1
    /** A new order was picked (genre mode): the card focus was on, if the new order has it. */
    private var keepKey: String? = null

    /** What the grid shows: one group (null = all of this kind) or the favourites, in one order. */
    private data class Query(val group: String?, val favorites: Boolean, val sort: Int)

    /** A category in the left column (categories mode). */
    private data class Group(val name: String?, val label: String, val count: Int, val favorites: Boolean = false) {
        /** The same category, whatever its count (a refresh changes counts, not the choice). */
        fun sameAs(o: Group?) = o != null && o.name == name && o.favorites == favorites
        val id: Long get() = (if (favorites) "\u0000fav" else name ?: "\u0000all").hashCode().toLong()
    }

    private val query = MutableStateFlow<Query?>(null)
    private var sorts: List<Int> = listOf(SORT_DEFAULT)
    private var sort = SORT_DEFAULT

    // Geometry (px), fixed for the screen.
    private var columns = 6
    private var paneStart = 0
    private var paneW = 0
    private var gapPx = 0

    private lateinit var root: FrameLayout
    private lateinit var backdrop: TvBackdrop
    /** Group mode's compact hero. */
    private var hero: TvHeroInfo? = null
    /** Categories mode's one-line "name · year · rating · genres" (no room for a hero there). */
    private var infoLine: TextView? = null
    private lateinit var heading: TextView
    private lateinit var countText: TextView
    private lateinit var pillBar: LinearLayout
    private val pills = ArrayList<Pair<Int, TextView>>()
    private lateinit var grid: RecyclerView
    private lateinit var skeleton: SkeletonGrid
    private lateinit var stateBox: LinearLayout
    private lateinit var stateTitle: TextView
    private lateinit var stateHint: TextView
    private lateinit var retry: TextView
    /** Genre mode's empty list: "Try Top rated" (another order that may have some). */
    private lateinit var tryOther: TextView
    private var trySort: Int? = null
    private var groupList: RecyclerView? = null

    private val cards = Cards()
    private val footer = Footer()

    private var states: CombinedLoadStates? = null
    /** A new list was asked for (group, sort, retry) and its first page isn't shown yet. */
    private var pending = true
    private var sawLoading = false
    /** The grid should take focus once its cards are there (start, OK on a category, Retry). */
    private var wantGridFocus = false
    private var shownPanel = -1
    /** The card that last had focus (position + key: a recycled view may show another title now). */
    private var lastPos = RecyclerView.NO_POSITION
    private var lastKey: String? = null
    private var heroJob: Job? = null
    private var warmJob: Job? = null
    private val warmGate = Semaphore(2)
    private var nextBackdrop: String? = null
    /** The page wears the colour of the title in focus, once focus rests on it. */
    private val light = TvPageLight(this)
    private var lightFor: ChannelEntity? = null
    private val applyBackdrop = Runnable {
        backdrop.show(nextBackdrop)
        lightFor?.let { light.of(it.url, nextBackdrop, it.logo) }
    }
    private var lastRepeat = 0L

    // Categories mode.
    private var groups: List<Group> = emptyList()
    private var selected: Group? = null
    private var restoreGroup: Group? = null
    private var restingGroup: Group? = null
    private val selectRested = Runnable { restingGroup?.let(::select) }
    private val groupAdapter = GroupAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Always dark, like the rest of the TV app (and the shared dialogs it may open).
        delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES
        super.onCreate(savedInstanceState)
        pageColour()
        TvFonts.init(this)
        // No window / root backgrounds: the backdrop paints the whole screen (one layer, not three).
        window.setBackgroundDrawable(null)
        sort = savedInstanceState?.takeIf { it.containsKey(STATE_SORT) }?.getInt(STATE_SORT)
            ?: intent.getIntExtra(EXTRA_SORT, SORT_DEFAULT)
        if (savedInstanceState?.getBoolean(STATE_HAS_GROUP) == true) {
            restoreGroup = Group(savedInstanceState.getString(STATE_GROUP), "", 0, savedInstanceState.getBoolean(STATE_GROUP_FAV))
        }
        restoreFirst = savedInstanceState?.getString(STATE_FIRST_KEY)
        restoreFocus = savedInstanceState?.getString(STATE_FOCUS_KEY)
        // The hero's facts (TvMeta.quick) come from the app's store.
        TvMeta.attach(this)
        buildViews()
        wantGridFocus = !browse
        updateState()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Categories: back to the categories first (like Live TV), then out.
                if (browse && !inGroups(currentFocus) && focusGroups()) return
                finish()
            }
        })

        cards.addLoadStateListener(::onLoadStates)
        // The new list is on screen (also when it came back empty: its first load still counts).
        cards.addOnPagesUpdatedListener { if (pending) reveal() else updateState() }
        // A tick changed here (hold OK) or on a title's page before Back: only the ticks redraw.
        followWatchedTicks(app.watchedStores) {
            grid.post { cards.notifyItemRangeChanged(0, cards.itemCount, PAYLOAD_TICK) }
        }
        // Collected for the whole activity, not per start: a new Pager on every return from a
        // title page loaded only the first pages again and focus fell back to the top.
        lifecycleScope.launch {
            query.filterNotNull().collectLatest { q ->
                if (genreMode && genrePicks[q.sort] == null) {
                    // No catalog lists this genre in any order: nothing to page, the empty state says so.
                    cards.submitData(lifecycle, PagingData.empty())
                    grid.postDelayed({ if (pending) reveal() }, EMPTY_REVEAL_MS)
                    return@collectLatest
                }
                val pages = if (genreMode) genrePages(q.sort) else repo.pageChannels(playlistId, kind, q.group, q.favorites, "", q.sort)
                pages.collectLatest { cards.submitData(it) }
            }
        }
        // A title's facts read in or learned (TvMeta.quick): the hero shows them for the card on show.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.facts.changes.collect { urls -> onFactsArrived(urls) }
            }
        }
        lifecycleScope.launch {
            val p = repo.getPlaylist(playlistId)
            if (p == null) {
                finish()
                return@launch
            }
            sorts = when {
                genreMode -> genreSorts(p.isStremio)
                live -> listOf(SORT_DEFAULT, SORT_AZ)
                // Stremio rows have no "added" date: Newest would just be the default order.
                p.isStremio -> listOf(SORT_DEFAULT, SORT_TOP, SORT_AZ)
                else -> listOf(SORT_DEFAULT, SORT_NEWEST, SORT_TOP, SORT_AZ)
            }
            if (sort !in sorts) sort = sorts.firstOrNull() ?: SORT_DEFAULT
            buildPills()
            if (browse) {
                followGroups()
            } else if (genreMode) {
                setQuery(Query(null, false, sort))
            } else {
                val group = intent.getStringExtra(EXTRA_GROUP)
                val favorites = intent.getBooleanExtra(EXTRA_FAVORITES, false)
                setQuery(Query(group, favorites, sort))
                followCount(group, favorites)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_SORT, sort)
        selected?.let {
            outState.putBoolean(STATE_HAS_GROUP, true)
            outState.putString(STATE_GROUP, it.name)
            outState.putBoolean(STATE_GROUP_FAV, it.favorites)
        }
        // Where the grid was (R1-06): the first card on screen and the one focus was on. A grid
        // still coming back passes on what it was asked to come back to.
        if (pending) {
            restoreFirst?.let { outState.putString(STATE_FIRST_KEY, it) }
            restoreFocus?.let { outState.putString(STATE_FOCUS_KEY, it) }
        } else if (::grid.isInitialized && cards.itemCount > 0) {
            val lm = grid.layoutManager as GridLayoutManager
            val first = lm.findFirstCompletelyVisibleItemPosition().takeIf { it != RecyclerView.NO_POSITION }
                ?: lm.findFirstVisibleItemPosition()
            if (first in 0 until cards.itemCount) cards.peek(first)?.channel?.let { outState.putString(STATE_FIRST_KEY, keyOf(it)) }
            lastKey?.let { outState.putString(STATE_FOCUS_KEY, it) }
        }
    }

    // ── Views ──

    private fun buildViews() {
        val screenW = resources.displayMetrics.widthPixels
        val side = dp(SIDE)
        gapPx = dp(GAP)
        paneStart = if (browse) dp(BROWSE_SIDE + GROUPS_W + PANE_GAP) else side
        paneW = screenW - paneStart - side
        // Columns from the width: six 118dp posters fit the usual 960dp TV screen.
        val cardW = dp(if (live) LOGO_DP else POSTER_DP)
        columns = ((paneW + gapPx) / (cardW + gapPx)).coerceAtLeast(2)
        val ratio = if (live) LOGO_RATIO else POSTER_RATIO
        val gridTop = dp(if (browse) BROWSE_GRID_TOP else GRID_TOP)

        root = FrameLayout(this).apply {
            // A focused pill or button grows a little past its row: never cut it.
            clipChildren = false
            clipToPadding = false
        }
        val art = FrameLayout(this)
        root.addView(art, FrameLayout.LayoutParams(-1, -1))
        // Categories: the posters fill most of the screen, so the picture behind stays quieter.
        backdrop = TvBackdrop(art, if (browse) BROWSE_DIM else 0f)

        if (browse) buildGroups()

        // Header: where you are and how many, the order on the right.
        heading = tvText(24f, bold = true).apply {
            typeface = TV_TITLE
            setShadowLayer(dp(10).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
            text = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        }
        countText = tvText(15f, TvColors.TEXT3, bold = true).apply { isVisible = false }
        pillBar = TvHaloRow(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            TvLight.follow(this) { stylePills() }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(heading, LinearLayout.LayoutParams(-2, -2))
            addView(countText, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(14) })
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(pillBar, LinearLayout.LayoutParams(-2, dp(PILL_H)))
        }
        root.addView(header, FrameLayout.LayoutParams(paneW, dp(HEADER_H)).apply {
            marginStart = paneStart
            topMargin = dp(HEADER_TOP)
        })

        if (browse) {
            val line = tvText(15f, TvColors.TEXT2, bold = true).apply {
                setShadowLayer(dp(8).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
            }
            root.addView(line, FrameLayout.LayoutParams(paneW, -2).apply {
                marginStart = paneStart
                topMargin = dp(HEADER_TOP + HEADER_H + 8)
            })
            infoLine = line
        } else {
            val h = TvHeroInfo(this)
            // Fixed size: its text changes re-lay out only itself, never the grid.
            h.isLayoutBoundary = true
            // Compact: two lines of synopsis, the grid starts right under it (no callout line: no room).
            h.description.maxLines = 2
            h.showsCallouts = false
            root.addView(h, FrameLayout.LayoutParams(paneW, dp(HERO_H)).apply {
                marginStart = paneStart
                topMargin = dp(HERO_TOP)
            })
            hero = h
        }

        val lm = AnchoredGrid(this, columns)
        lm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            // The "Couldn't load more" footer spans the whole row.
            override fun getSpanSize(position: Int) = if (position >= cards.itemCount) columns else 1
        }
        val rowGap = dp(ROW_GAP)
        grid = TvHaloList(this).apply {
            layoutManager = lm
            adapter = ConcatAdapter(ConcatAdapter.Config.Builder().setIsolateViewTypes(false).build(), cards, footer)
            itemAnimator = null
            setHasFixedSize(true)
            setItemViewCacheSize(columns * 2)
            recycledViewPool.setMaxRecycledViews(TYPE_CARD, columns * 6)
            // Never focused itself: with no card yet, focus parked on the bare list and stayed there.
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            // Rows scrolled up out of the grid must not draw over the hero: a sliver of room only, for the glow.
            clipToPadding = false
            setPadding(0, dp(GLOW_ROOM), 0, 0)
            addItemDecoration(object : RecyclerView.ItemDecoration() {
                override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
                    // Room around every card for the focus scale and outline.
                    outRect.set(gapPx / 2, rowGap, gapPx / 2, rowGap)
                }
            })
        }
        // The grid reaches half a gap past the content edges, so the cards line up with the text.
        root.addView(grid, FrameLayout.LayoutParams(paneW + gapPx, -1).apply {
            marginStart = paneStart - gapPx / 2
            topMargin = gridTop - dp(GLOW_ROOM)
        })
        skeleton = SkeletonGrid(this, columns, ratio, gapPx, rowGap)
        root.addView(skeleton, FrameLayout.LayoutParams(paneW + gapPx, -1).apply {
            marginStart = paneStart - gapPx / 2
            topMargin = gridTop
        })

        stateTitle = tvText(22f, bold = true).apply { typeface = TV_TITLE }
        stateHint = tvText(15f, TvColors.TEXT2, lines = 3)
        retry = tvPill(getString(R.string.retry), R.drawable.tv_ic_refresh).apply {
            setOnClickListener { retryLoad() }
        }
        tryOther = tvPill("").apply {
            isVisible = false
            setOnClickListener {
                val s = trySort ?: return@setOnClickListener
                // Into its posters once they're there.
                wantGridFocus = true
                chooseSort(s)
            }
        }
        stateBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            isVisible = false
            addView(stateTitle)
            addView(stateHint, LinearLayout.LayoutParams(dp(520).coerceAtMost(paneW), -2).apply { topMargin = dp(10) })
            addView(retry, LinearLayout.LayoutParams(-2, dp(52)).apply { topMargin = dp(24) })
            addView(tryOther, LinearLayout.LayoutParams(-2, dp(52)).apply { topMargin = dp(24) })
        }
        root.addView(stateBox, FrameLayout.LayoutParams(-2, -2).apply {
            marginStart = paneStart
            topMargin = gridTop + dp(24)
        })

        setContentView(root)
    }

    /** Categories mode: the kind's name and its categories, the Live page's left column. */
    private fun buildGroups() {
        val list = TvHaloList(this).apply {
            layoutManager = LinearLayoutManager(this@TvGridActivity)
            adapter = groupAdapter
            itemAnimator = null
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            // Room for a focused row to grow into the padding...
            clipChildren = false
            clipToPadding = false
            setPaddingRelative(dp(4), dp(8), dp(12), dp(40))
        }
        val pane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // ...but rows scrolled off the top end at the list's edge, never over the title.
            clipChildren = true
            addView(tvText(28f, bold = true).apply {
                typeface = TV_TITLE
                text = getString(kindTitle())
                setPaddingRelative(dp(14), 0, 0, 0)
            })
            addView(tvText(14f, TvColors.TEXT3, bold = true).apply {
                text = getString(R.string.tv_r1_grid_categories)
                setPaddingRelative(dp(14), 0, 0, 0)
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(18) })
        }
        root.addView(pane, FrameLayout.LayoutParams(dp(GROUPS_W), -1).apply {
            marginStart = dp(BROWSE_SIDE)
            topMargin = dp(HEADER_TOP)
        })
        groupList = list
    }

    private fun buildPills() {
        pillBar.removeAllViews()
        pills.clear()
        sorts.forEachIndexed { i, s ->
            val v = TextView(this).apply {
                text = getString(sortLabel(s))
                textSize = 14f
                typeface = TV_BOLD
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 1
                minWidth = dp(64)
                setPadding(dp(18), 0, dp(18), 0)
                setOnClickListener { chooseSort(s) }
            }
            pillBar.addView(v, LinearLayout.LayoutParams(-2, dp(PILL_H)).apply { if (i > 0) marginStart = dp(10) })
            pills += s to v
        }
        stylePills()
        fitHeading()
    }

    /** The chosen order rests in a tint of the light; focus fills with it, like every TV pill. */
    private fun stylePills() {
        pills.forEach { (s, v) ->
            // Nearly opaque at rest: the pills sit over the bright part of the artwork.
            TvFocus.pill(v, primary = true, accent = if (s == sort) androidx.core.graphics.ColorUtils.blendARGB(TvLight.sheet, TvLight.accent, 0.42f) else TvLight.card)
            if (v.isFocused) v.onFocusChangeListener?.onFocusChange(v, true)
        }
    }

    /** A long category name gives way (ellipsis) before the count or the pills do. */
    private fun fitHeading() {
        val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        pillBar.measure(free, free)
        val countW = if (countText.isVisible) {
            countText.measure(free, free)
            countText.measuredWidth + dp(14)
        } else 0
        heading.maxWidth = (paneW - pillBar.measuredWidth - countW - dp(28)).coerceAtLeast(dp(120))
    }

    private fun sortLabel(s: Int) = when (s) {
        SORT_NEWEST -> R.string.tv_r1_grid_sort_newest
        SORT_TOP -> R.string.tv_r1_grid_sort_top
        SORT_AZ -> R.string.tv_r1_grid_sort_az
        G_POPULAR -> R.string.tv_r3_rows_sort_popular
        G_TOP -> R.string.tv_r3_rows_sort_top
        G_NEW -> R.string.tv_r3_rows_sort_new
        else -> R.string.tv_r1_grid_sort_default
    }

    private fun kindTitle() = when (kind) {
        Kind.SERIES -> R.string.tv_series
        Kind.LIVE -> R.string.tv_channels
        else -> R.string.tv_movies
    }

    private fun allLabel() = getString(
        when (kind) {
            Kind.SERIES -> R.string.tv_r1_grid_all_series
            Kind.LIVE -> R.string.tv_all_channels
            else -> R.string.tv_r1_grid_all_movies
        },
    )

    private fun favoritesLabel() = getString(if (live) R.string.tv_favourite_channels else R.string.my_list)

    // ── Genre mode ──

    /**
     * The orders this genre can be had in (genre mode): Popular, Top rated, New, each the first
     * catalog of that kind that can be asked for it (TvGenreGrid). None: an empty list (the empty
     * state says no addon lists it).
     */
    private fun genreSorts(stremio: Boolean): List<Int> {
        if (!stremio) return emptyList()
        genreSources = app.stremioFor(playlistId).discoverSources(stremioType)
        val catalogs = genreSources.map { TvGenreGrid.Catalog(it.catalog.id, it.catalog.name, it.extraDefs, it.defaults) }
        genrePicks = TvGenreGrid.picks(catalogs, genreAsked).mapKeys { (order, _) -> sortOf(order) }
        return genrePicks.keys.toList()
    }

    private fun sortOf(order: TvGenreGrid.Order): Int = when (order) {
        TvGenreGrid.Order.POPULAR -> G_POPULAR
        TvGenreGrid.Order.TOP_RATED -> G_TOP
        TvGenreGrid.Order.NEW -> G_NEW
    }

    private fun orderOf(sort: Int): TvGenreGrid.Order? = when (sort) {
        G_POPULAR -> TvGenreGrid.Order.POPULAR
        G_TOP -> TvGenreGrid.Order.TOP_RATED
        G_NEW -> TvGenreGrid.Order.NEW
        else -> null
    }

    /**
     * One order's titles, endless: its catalog page by page (`skip`; a catalog without it is one
     * page), each title re-checked against the genre, as rows that aren't in the database (negative
     * ids, keyed by their Stremio key), so the cards, menus and title pages open them as they open
     * everything else.
     */
    private fun genrePages(sort: Int): kotlinx.coroutines.flow.Flow<PagingData<ChannelRow>> {
        val pick = genrePicks[sort] ?: return flowOf(PagingData.empty())
        val src = genreSources.getOrNull(pick.index) ?: return flowOf(PagingData.empty())
        val client = app.stremioFor(playlistId).client
        val started = PerfLog.now()
        val config = PagingConfig(
            pageSize = GENRE_PAGE, prefetchDistance = columns * GENRE_PREFETCH_ROWS,
            initialLoadSize = GENRE_PAGE, enablePlaceholders = false,
        )
        return Pager(config) {
            CatalogPagingSource(genre = pick.recheck, pageable = SKIP in src.catalog.extras) { skip ->
                // Off the main thread: the page, and what it tells about its titles.
                withContext(Dispatchers.IO) {
                    val extras = if (skip > 0) pick.extras + (SKIP to skip.toString()) else pick.extras
                    val page = client.catalogPage(src.addon, src.catalog, extras)
                    remember(page)
                    if (skip == 0) {
                        PerfLog.log("tv genre grid $stremioType ${genreAsked ?: "all"} ${src.catalog.id}: ${page.items.size} titles, +${PerfLog.now() - started}ms")
                    }
                    page
                }
            }
        }.flow.map { data -> data.map { m -> ChannelRow(genreRow(m), false) } }
    }

    private fun genreRow(m: MetaPreview): ChannelEntity {
        val key = Stremio.key(m.type, m.id)
        val index = genreIndexes.getOrPut(key) { nextGenreIndex.getAndIncrement() }
        return m.toTransientRow(playlistId, index)
    }

    /**
     * What a page tells about its titles: logo and backdrop ADDRESSES only (the art is fetched when
     * it's wanted, never in bulk), and their facts (the hero's synopsis at once, TvMeta.quick).
     */
    private fun remember(page: CatalogPage) {
        val items = page.items
        if (items.isEmpty()) return
        TitleLogos.putAll(items.mapNotNull { m -> m.logo?.takeIf { it.isNotBlank() }?.let { Stremio.key(m.type, m.id) to it } }.toMap())
        TitleBackdrops.putAll(items.mapNotNull { m -> m.background?.takeIf { it.isNotBlank() }?.let { Stremio.key(m.type, m.id) to it } }.toMap())
        val now = System.currentTimeMillis()
        app.facts.putLater(items.map { Facts.fromPreview(it, now) })
    }

    /** The genre as the empty / error lines name it: the catalog's spelling when it has one. */
    private fun genreLabel(): String? = genrePicks[sort]?.recheck ?: genreAsked

    // ── Data ──

    private fun setQuery(q: Query) {
        if (q == query.value) return
        pending = true
        sawLoading = false
        lastPos = RecyclerView.NO_POSITION
        lastKey = null
        query.value = q
        updateState()
    }

    private fun currentQuery(): Query? =
        if (browse) selected?.let { Query(it.name, it.favorites, sort) }
        else query.value?.copy(sort = sort)

    private fun chooseSort(s: Int) {
        if (s == sort) return
        sort = s
        stylePills()
        // Genre mode: the card focus was on stays the one to come back to, when the new order has
        // it (its row goes to the top; Down from the pills lands on it).
        if (genreMode) keepKey = lastKey
        currentQuery()?.let(::setQuery)
    }

    private fun followCount(group: String?, favorites: Boolean) {
        val hide = app.settings.hideAdult
        // Every category counts here, hidden ones too: the grid shows them (it's what was asked for).
        val counts: Flow<Int> = when {
            favorites -> repo.observeFavoriteCount(playlistId, kind)
            group != null -> repo.observeAllGroups(playlistId, kind, hide).map { gs -> gs.firstOrNull { it.name == group }?.count ?: 0 }
            else -> repo.observeAllGroups(playlistId, kind, hide).map { gs -> gs.sumOf { it.count } }
        }
        lifecycleScope.launch { counts.collect { showCount(it) } }
    }

    private fun showCount(n: Int) {
        countText.text = if (n > 0) {
            resources.getQuantityString(if (live) R.plurals.tv_r1_grid_channels else R.plurals.tv_r1_grid_titles, n, n)
        } else ""
        countText.isVisible = n > 0
        fitHeading()
    }

    /** Categories mode: favourites (if any), all of this kind, then the categories as the user set them. */
    private fun followGroups() {
        val hide = app.settings.hideAdult
        val all = allLabel()
        val fav = favoritesLabel()
        lifecycleScope.launch {
            combine(
                // Pinned first, hidden ones out (CategoryPrefs), like every other category list.
                repo.observeGroups(playlistId, kind, hide),
                repo.observeAllGroups(playlistId, kind, hide),
                repo.observeFavoriteCount(playlistId, kind),
            ) { shown, every, favCount ->
                buildList {
                    if (favCount > 0) add(Group(null, fav, favCount, favorites = true))
                    add(Group(null, all, every.sumOf { it.count }))
                    // The rows behind Stremio favourites aren't a category anyone picked.
                    shown.filter { it.name != PlaylistRepository.STREMIO_LIBRARY_GROUP }.forEach { add(Group(it.name, it.name, it.count)) }
                }
            }.collect { onGroups(it) }
        }
    }

    private fun onGroups(list: List<Group>) {
        val first = groups.isEmpty()
        groups = list
        // Stable ids: a new list keeps focus on the same category.
        @Suppress("NotifyDataSetChanged") groupAdapter.notifyDataSetChanged()
        val keep = list.firstOrNull { it.sameAs(selected) } ?: restoreGroup?.let { r -> list.firstOrNull { it.sameAs(r) } }
        restoreGroup = null
        if (keep == null) {
            // The chosen one is gone (a refresh): the first real list, and focus on it, not
            // wherever focus fell when the grid emptied.
            list.firstOrNull { !it.favorites }?.let(::select)
            if (!first) groupList?.post { if (!isInside(currentFocus, grid)) focusGroups() }
        } else if (selected == null) {
            select(keep)
        } else {
            selected = keep
            showCount(keep.count)
        }
        if (first && list.isNotEmpty()) groupList?.post { if (!isInside(currentFocus, grid)) focusGroups() }
    }

    private fun select(g: Group) {
        if (g.sameAs(selected)) return
        selected = g
        // In place: a full reset lost the focused row (focus went to the first category).
        groupAdapter.notifyItemRangeChanged(0, groupAdapter.itemCount)
        heading.text = g.label
        showCount(g.count)
        setQuery(Query(g.name, g.favorites, sort))
    }

    private fun retryLoad() {
        pending = true
        sawLoading = false
        wantGridFocus = true
        updateState()
        // A new source, not a retry of the failed one: it may have been invalidated meanwhile.
        cards.refresh()
    }

    // ── States ──

    private fun onLoadStates(s: CombinedLoadStates) {
        states = s
        footer.loadState = s.append
        if (s.refresh is LoadState.Loading) sawLoading = true
        // Safety net for a new list that came back empty: its finished load reveals it too.
        if (pending && sawLoading && s.refresh is LoadState.NotLoading) {
            grid.post { if (pending && states?.refresh is LoadState.NotLoading) reveal() }
        }
        updateState()
    }

    /**
     * Skeleton tiles (at the cards' final size) until a new list is on screen, then the grid; an
     * empty list says so, a failed one offers Retry. Driven by the pages presented, not only the
     * load states (CLAUDE.md: an unchanged NotLoading is never sent again).
     */
    private fun updateState() {
        val n = cards.itemCount
        val failed = states?.refresh is LoadState.Error
        val panel = when {
            failed && (pending || n == 0) -> PANEL_ERROR
            pending -> PANEL_SKELETON
            n == 0 -> PANEL_EMPTY
            else -> PANEL_GRID
        }
        if (panel == PANEL_SKELETON) skeleton.start() else skeleton.stop()
        if (panel != PANEL_GRID) {
            // Hidden: settle any half-done reveal, so the next one starts clean.
            grid.animate().cancel()
            grid.alpha = 1f
            grid.translationY = 0f
        }
        grid.visibility = if (panel == PANEL_GRID) View.VISIBLE else View.INVISIBLE
        stateBox.isVisible = panel == PANEL_ERROR || panel == PANEL_EMPTY
        retry.isVisible = panel == PANEL_ERROR
        trySort = if (genreMode && panel == PANEL_EMPTY) {
            orderOf(sort)?.let { now -> TvGenreGrid.tryInstead(now, genrePicks.keys.mapNotNull(::orderOf).toSet()) }?.let(::sortOf)
        } else null
        tryOther.isVisible = trySort != null
        trySort?.let { tryOther.text = getString(R.string.tv_r3_rows_try, getString(sortLabel(it))) }
        when (panel) {
            PANEL_ERROR -> if (genreMode) {
                val g = genreLabel()
                stateTitle.text = if (g != null) getString(R.string.tv_r3_rows_genre_error, g) else getString(R.string.tv_r3_rows_genre_error_all)
                stateHint.setText(R.string.tv_r3_rows_genre_error_hint)
            } else {
                stateTitle.setText(R.string.tv_r1_grid_error)
                stateHint.setText(R.string.tv_r1_grid_error_hint)
            }
            PANEL_EMPTY -> if (genreMode) {
                val g = genreLabel()
                if (genrePicks.isEmpty()) {
                    stateTitle.text = if (g != null) getString(R.string.tv_r3_rows_genre_none, g) else getString(R.string.tv_r3_rows_genre_none_all)
                    stateHint.setText(R.string.tv_r3_rows_genre_none_hint)
                } else {
                    stateTitle.text = if (g != null) getString(R.string.tv_r3_rows_genre_empty, g) else getString(R.string.tv_r3_rows_genre_empty_all)
                    stateHint.setText(R.string.tv_r3_rows_genre_empty_hint)
                }
            } else {
                stateTitle.setText(R.string.tv_r1_grid_empty)
                stateHint.setText(if (query.value?.favorites == true) R.string.tv_r1_grid_empty_favorites else R.string.tv_r1_grid_empty_hint)
            }
        }
        if (panel == shownPanel) return
        shownPanel = panel
        if (panel == PANEL_ERROR || panel == PANEL_EMPTY) {
            heroJob?.cancel()
            warmJob?.cancel()
            hero?.clear()
            infoLine?.text = ""
            setBackdrop(null)
            if (!inGroups(currentFocus)) root.post { standOnState(panel) }
        }
    }

    /**
     * Something to stand on when there's no grid: Retry, else "Try Top rated" (genre mode), else the
     * sort pills. The categories keep their focus.
     */
    private fun standOnState(panel: Int) {
        if (inGroups(currentFocus) || panel != shownPanel) return
        if (panel == PANEL_ERROR) {
            focusRetry()
        } else if (currentFocus == null || isInside(currentFocus, grid) || !currentFocus!!.isShown) {
            focusTry() || focusPill()
        }
    }

    /**
     * The asked-for list is on screen: from the top, with a short rise, the first title in the
     * hero. Recreated (R1-06): from the card that was first on screen, focus on the one it was on;
     * while the page that holds it isn't in yet, the stand-ins stay and the next page is asked
     * for. A new order in genre mode: from the card focus was on, if the new order has it.
     */
    private fun reveal() {
        if (!pending) return
        val restoring = restoreFirst != null
        val wanted = restoreFirst ?: keepKey
        val at = wanted?.let(::indexOfKey) ?: -1
        if (restoring && at < 0 && askMoreForRestore()) return
        pending = false
        val focusKey = restoreFocus?.takeIf { restoring } ?: wanted
        restoreFirst = null
        restoreFocus = null
        restoreAskedAt = -1
        keepKey = null
        lastPos = RecyclerView.NO_POSITION
        lastKey = null
        val lm = grid.layoutManager as GridLayoutManager
        if (at >= 0) {
            // Its row at the top (the grid's anchor), focus to come on the card it was on.
            lm.scrollToPositionWithOffset(at - at % columns, 0)
            val f = focusKey?.let(::indexOfKey)?.takeIf { it >= 0 } ?: at
            cards.peek(f)?.channel?.let {
                lastPos = f
                lastKey = keyOf(it)
            }
        } else {
            lm.scrollToPositionWithOffset(0, 0)
        }
        updateState()
        if (cards.itemCount == 0) {
            wantGridFocus = false
            return
        }
        grid.alpha = 0f
        grid.translationY = dp(REVEAL_RISE).toFloat()
        grid.animate().alpha(1f).translationY(0f).setDuration(REVEAL_MS).setInterpolator(Motion.DECELERATE).start()
        val first = cards.peek(if (lastPos >= 0) lastPos else 0)?.channel
        if (first != null && !isInside(currentFocus, grid)) {
            if (browse) preview(first) else showFocused(first)
        }
        if (wantGridFocus) grid.post { takeGridFocus() }
    }

    /** The adapter position of the card keyed [key] among the pages in; -1: not in (yet). */
    private fun indexOfKey(key: String): Int =
        cards.snapshot().indexOfFirst { it != null && keyOf(it.channel) == key }

    /**
     * Restoring, and the card isn't in the pages so far: asks for the next page (true: wait for
     * it). False: give up and show the top (the end, a failed page, [RESTORE_SCAN] titles looked
     * through, or a page asked for that never came).
     */
    private fun askMoreForRestore(): Boolean {
        val n = cards.itemCount
        val append = states?.append
        if (n == 0 || n >= RESTORE_SCAN || append?.endOfPaginationReached == true || append is LoadState.Error) return false
        // Asked already at this count: still waiting (the timeout below gives up if nothing comes).
        if (append is LoadState.Loading || n == restoreAskedAt) return true
        restoreAskedAt = n
        // Touching the last card is what asks Paging for the next page.
        grid.post { if (cards.itemCount > 0) cards.touch(cards.itemCount - 1) }
        // A page that never comes (nothing more to load after all): the top, not stand-ins forever.
        grid.postDelayed({
            if (pending && restoreFirst != null && cards.itemCount == n && states?.append !is LoadState.Loading) {
                restoreFirst = null
                reveal()
            }
        }, RESTORE_WAIT_MS)
        return true
    }

    // ── Focus ──

    /** Hold Back: the map, from here too. */
    private val backHold = TvBackHold { TvMap.open(this) }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = com.fahadali.lumora.tv.TvSound.key(this, event) { keys(event) }

    private fun keys(event: KeyEvent): Boolean {
        if (backHold.key(event)) return true
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (code == KeyEvent.KEYCODE_MENU && event.repeatCount == 0 && TvMap.open(this)) return true
            if (TvMap.isOpen(this)) return super.dispatchKeyEvent(event)
            TvMap.hint(this, code == KeyEvent.KEYCODE_DPAD_DOWN)
        }
        val dpad = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN ||
            code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
        if (dpad && event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount > 0) {
                // Held D-pad: a steady pace the scrolling can keep up with (remotes repeat very fast).
                val now = SystemClock.uptimeMillis()
                if (now - lastRepeat < REPEAT_MS) return true
                lastRepeat = now
            }
            // The user is steering: nothing takes focus away from them now.
            wantGridFocus = false
            if (!overlayOpen() && steer(code)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** A panel (the hold-OK menu) is open on top. */
    private fun overlayOpen() = findViewById<ViewGroup>(android.R.id.content).childCount > 1

    /** The moves the focus finder gets wrong here. True = handled. */
    private fun steer(code: Int): Boolean {
        val f = currentFocus ?: return false
        val pos = if (f.parent === grid && grid.getChildViewHolder(f) is CardHolder) grid.getChildAdapterPosition(f) else RecyclerView.NO_POSITION
        val onCard = pos != RecyclerView.NO_POSITION
        val onPill = f.parent === pillBar
        val onRetry = f === retry || f === tryOther
        return when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> when {
                // Up from the top row: the chosen order (the pills are at the far right of the header).
                (onCard && pos < columns) || onRetry -> focusPill()
                // The ends of the categories stay put (the focus finder jumped to the pills).
                inGroups(f) -> atGroupEnd(f, top = true)
                else -> false
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> when {
                // Down from the pills: back to where you were in the grid; nothing there yet = stay.
                onPill -> focusGrid() || focusRetry() || focusTry() || true
                inGroups(f) -> atGroupEnd(f, top = false)
                else -> false
            }
            // Categories: Left from the first column (or the first pill) goes to the categories.
            KeyEvent.KEYCODE_DPAD_LEFT -> browse &&
                ((onCard && pos % columns == 0) || (onPill && f === pillBar.getChildAt(0)) || onRetry) &&
                focusGroups()
            // Right from the categories: the grid, where you were (never a random card on the right).
            KeyEvent.KEYCODE_DPAD_RIGHT -> inGroups(f) && (enterFocusedGroup(f) || focusGrid() || focusRetry() || focusPill() || true)
            else -> false
        }
    }

    /**
     * Right on a category whose preview hasn't come up yet: that one now, and into its posters once
     * they're there. Into the old category's posters, the late preview hid the grid under the
     * focus and it fell back to the first category. False: the focused one is already chosen.
     */
    private fun enterFocusedGroup(f: View): Boolean {
        val list = groupList ?: return false
        list.removeCallbacks(selectRested)
        val item = list.findContainingItemView(f) ?: return false
        val g = groups.getOrNull(list.getChildAdapterPosition(item)) ?: return false
        if (g.sameAs(selected)) return false
        select(g)
        wantGridFocus = true
        if (!pending) grid.post { takeGridFocus() }
        return true
    }

    /** [f] is the first (or last) category: true = stay there. */
    private fun atGroupEnd(f: View, top: Boolean): Boolean {
        val list = groupList ?: return false
        val item = list.findContainingItemView(f) ?: return false
        val i = list.getChildAdapterPosition(item)
        return if (top) i == 0 else i == groups.size - 1
    }

    private fun focusPill(): Boolean = pills.firstOrNull { it.first == sort }?.second?.requestFocus() == true

    private fun focusRetry(): Boolean = retry.isShown && retry.requestFocus()

    private fun focusTry(): Boolean = tryOther.isShown && tryOther.requestFocus()

    /** Focus back on the last card (if it's still that title), else the top row's first card. */
    private fun focusGrid(): Boolean {
        if (grid.visibility != View.VISIBLE || cards.itemCount == 0) return false
        val lm = grid.layoutManager as GridLayoutManager
        if (lastPos in 0 until cards.itemCount && cards.peek(lastPos)?.channel?.let { keyOf(it) } == lastKey) {
            lm.findViewByPosition(lastPos)?.let { if (it.isFocusable && it.requestFocus()) return true }
        }
        val top = lm.findFirstCompletelyVisibleItemPosition().takeIf { it != RecyclerView.NO_POSITION }
            ?: lm.findFirstVisibleItemPosition()
        if (top == RecyclerView.NO_POSITION) return false
        val start = top - top % columns
        for (i in start until minOf(start + columns * 2, cards.itemCount)) {
            val v = lm.findViewByPosition(i) ?: continue
            if (v.isFocusable && v.requestFocus()) return true
        }
        return false
    }

    /** Posted after the list is shown: its cards may need a layout pass before they can take focus. */
    private fun takeGridFocus(retries: Int = 20) {
        if (!wantGridFocus) return
        if (focusGrid()) {
            wantGridFocus = false
            return
        }
        if (retries > 0) grid.postDelayed({ takeGridFocus(retries - 1) }, 60) else wantGridFocus = false
    }

    /** Focus on the chosen category (scrolled to if needed). */
    private fun focusGroups(): Boolean {
        val list = groupList ?: return false
        if (groups.isEmpty()) return false
        // A category passed on the way (focus falling through the column) must not get chosen.
        list.removeCallbacks(selectRested)
        val i = groups.indexOfFirst { it.sameAs(selected) }.coerceAtLeast(0)
        list.findViewHolderForAdapterPosition(i)?.itemView?.let { if (it.requestFocus()) return true }
        list.scrollToPosition(i)
        list.post { list.findViewHolderForAdapterPosition(i)?.itemView?.requestFocus() }
        return true
    }

    private fun inGroups(v: View?): Boolean = groupList?.let { isInside(v, it) } == true

    private fun isInside(v: View?, parent: View): Boolean {
        var p: View? = v
        while (p != null) {
            if (p === parent) return true
            p = p.parent as? View
        }
        return false
    }

    // ── Hero ──

    private fun onCardFocused(h: CardHolder) {
        val ch = h.channel() ?: return
        lastPos = h.bindingAdapterPosition
        lastKey = keyOf(ch)
        showFocused(ch)
        warmAround(lastPos)
        warmFacts(lastPos)
    }

    /**
     * The facts of the cards around [pos] (the row above, this one and the two below) into memory,
     * off the main thread (TvMeta.warm): the hero has the synopsis the moment focus lands there.
     */
    private fun warmFacts(pos: Int) {
        if (live || pos < 0) return
        val n = cards.itemCount
        val from = (pos - pos % columns - columns).coerceAtLeast(0)
        val to = (pos - pos % columns + columns * 3).coerceAtMost(n)
        if (from >= to) return
        TvMeta.warm((from until to).mapNotNull { cards.peek(it)?.channel })
    }

    /** Facts arrived (TvMeta.warm read them, or a page wrote them): the hero's card, if it is one of them. */
    private fun onFactsArrived(urls: Set<String>) {
        val key = lastKey ?: return
        val ch = lastPos.takeIf { it in 0 until cards.itemCount }?.let { cards.peek(it)?.channel } ?: return
        if (keyOf(ch) != key || ch.kind == Kind.LIVE || ch.url !in urls || TvMeta.cached(ch) != null) return
        hero?.bind(key, Titles.clean(ch.name), null, TvMeta.quick(ch), ch.rating)
        infoLine?.text = describe(ch, TvMeta.quick(ch))
    }

    /** The hero (or the categories' info line) and the backdrop follow focus; info is fetched on rest. */
    private fun showFocused(ch: ChannelEntity) {
        heroJob?.cancel()
        val key = keyOf(ch)
        if (ch.kind == Kind.LIVE) {
            hero?.bind(key, ch.name, ch.groupTitle.takeIf { it.isNotBlank() }, null)
            infoLine?.text = describe(ch, null)
            return
        }
        val name = Titles.clean(ch.name)
        val cached = TvMeta.cached(ch)
        // What the facts already say (synopsis, years, genres: T3) at once; the meta on rest.
        val now = cached ?: TvMeta.quick(ch)
        hero?.bind(key, name, null, now, ch.rating)
        infoLine?.text = describe(ch, now)
        if (cached != null) {
            setBackdrop(cached.backdrop ?: ch.logo, ch)
            return
        }
        // These words over another title's picture: only for a moment. If this one's is slow, the page's own colour meanwhile.
        root.removeCallbacks(dropOld)
        root.postDelayed(dropOld, OLD_PICTURE_MS)
        // Only once focus rests on a poster (not for every poster flown past).
        heroJob = lifecycleScope.launch {
            delay(META_REST_MS)
            val meta = TvMeta.of(this@TvGridActivity, ch)
            if (meta != null) {
                hero?.bind(key, name, null, meta, ch.rating)
                infoLine?.text = describe(ch, meta)
            }
            // No info: the poster's colours as a soft wash (TvBackdrop), not the last title's picture.
            setBackdrop(meta?.backdrop ?: ch.logo, ch)
        }
    }

    /** Categories mode, focus still on the categories: the new list's first picture behind, no text. */
    private fun preview(ch: ChannelEntity) {
        heroJob?.cancel()
        infoLine?.text = ""
        if (ch.kind == Kind.LIVE) return
        TvMeta.cached(ch)?.let {
            setBackdrop(it.backdrop ?: ch.logo, ch)
            return
        }
        heroJob = lifecycleScope.launch {
            delay(META_REST_MS)
            setBackdrop(TvMeta.of(this@TvGridActivity, ch)?.backdrop ?: ch.logo, ch)
        }
    }

    /** "Name   ·   2021   ·   IMDb 7.4   ·   Drama, Crime", the name brighter and a little larger. */
    private fun describe(ch: ChannelEntity, meta: TvMeta.Info?): CharSequence {
        val isLive = ch.kind == Kind.LIVE
        val name = if (isLive) ch.name else Titles.clean(ch.name)
        val rest = if (isLive) {
            listOfNotNull(ch.groupTitle.takeIf { it.isNotBlank() })
        } else {
            listOfNotNull(
                meta?.year ?: Titles.year(ch.name),
                ratingLabel(meta?.rating ?: ch.rating)?.let { "IMDb " + it.removePrefix("★ ") },
                meta?.genres?.take(2)?.takeIf { it.isNotEmpty() }?.joinToString(", "),
            )
        }
        val out = SpannableStringBuilder(name)
        if (name.isNotEmpty()) {
            out.setSpan(ForegroundColorSpan(TvColors.TEXT), 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            out.setSpan(RelativeSizeSpan(1.15f), 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        rest.forEach { out.append("   ·   ").append(it) }
        return out
    }

    /** The artwork changes only once focus rests (a crossfade per poster passed is heavy on TV GPUs). */
    private val dropOld = Runnable { backdrop.show(null) }

    private fun setBackdrop(url: String?, of: ChannelEntity? = null) {
        root.removeCallbacks(dropOld)
        nextBackdrop = url
        lightFor = of
        root.removeCallbacks(applyBackdrop)
        root.postDelayed(applyBackdrop, BACKDROP_REST_MS)
    }

    /**
     * The info (and logo) of the titles next to the focused one, so the hero changes the moment
     * focus lands. Only after a short rest, two at a time, and dropped when focus moves on: a held
     * D-pad flies past dozens of titles. Never their backdrops (CLAUDE.md: no bulk backdrop warm-up).
     */
    private fun warmAround(pos: Int) {
        warmJob?.cancel()
        if (live || pos < 0) return
        val n = cards.itemCount
        val next = listOf(pos + 1, pos + 2, pos - 1, pos + columns)
            .filter { it in 0 until n }
            .mapNotNull { cards.peek(it)?.channel }
            .filter { TvMeta.cached(it) == null }
        if (next.isEmpty()) return
        warmJob = lifecycleScope.launch {
            delay(WARM_AFTER_MS)
            next.forEach { ch ->
                launch {
                    val info = warmGate.withPermit { TvMeta.of(this@TvGridActivity, ch) }
                    ArtPrefetch.logo(this@TvGridActivity, info?.logo)
                }
            }
        }
    }

    // ── Cards ──

    private fun openTitle(ch: ChannelEntity) {
        val q = query.value
        // Channels zap within what's shown here.
        TvNav.open(this, ch, group = q?.group, favoritesOnly = q?.favorites == true)
    }

    private fun showMenu(ch: ChannelEntity) = TvNav.menu(this, if (ch.kind == Kind.LIVE) TvCard.Live(ch) else TvCard.Title(ch))

    private fun newCard(): CardHolder {
        val card = AspectFrame(this, if (live) LOGO_RATIO else POSTER_RATIO).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(TvColors.SURFACE)
            }
            clipToOutline = true
            layoutParams = RecyclerView.LayoutParams(-1, -2)
        }
        // The name, until (or unless) the artwork covers it.
        val label = tvText(14f, TvColors.TEXT2, bold = true, lines = 3).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(10), 0)
        }
        val art = ImageView(this).apply {
            scaleType = if (live) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
            if (live) dp(16).let { setPadding(it, it, it, it) }
        }
        val tick = ImageView(this).apply {
            setImageResource(R.drawable.ic_watched_tick)
            isVisible = false
        }
        card.addView(label, FrameLayout.LayoutParams(-1, -1))
        card.addView(art, FrameLayout.LayoutParams(-1, -1))
        card.addView(tick, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(8)
            marginEnd = dp(8)
        })
        val h = CardHolder(card, art, label, tick)
        // Scale + white outline, no shadow (slow on TV GPUs).
        // The glow keeps to the room around a card: the grid ends right above its first row.
        TvFocus.card(card, 16f, FOCUS_SCALE, reachDp = 14f) { has -> if (has) onCardFocused(h) }
        // The row as it is now (a refresh gives it a new id), not the one first bound.
        card.setOnClickListener { h.channel()?.let(::openTitle) }
        card.setOnLongClickListener {
            h.channel()?.let(::showMenu)
            true
        }
        return h
    }

    private inner class CardHolder(
        val card: FrameLayout,
        val art: ImageView,
        val label: TextView,
        val tick: ImageView,
    ) : RecyclerView.ViewHolder(card) {
        var artUrl: String? = null

        fun channel(): ChannelEntity? {
            val p = bindingAdapterPosition
            return if (p in 0 until cards.itemCount) cards.peek(p)?.channel else null
        }

        fun bind(ch: ChannelEntity?) {
            val name = ch?.let { if (it.kind == Kind.LIVE) it.name else Titles.clean(it.name) }.orEmpty()
            label.text = name
            card.contentDescription = name
            bindTick(ch)
            val url = ch?.logo?.takeIf { it.isNotBlank() }
            // The same picture again (a rebind after a refresh): keep it, no reload, no flash.
            if (url != null && url == artUrl && art.drawable != null) return
            artUrl = url
            art.dispose()
            art.setImageDrawable(null)
            label.isVisible = true
            if (url == null) return
            art.load(url) {
                crossfade(true)
                listener(
                    onSuccess = { _, _ ->
                        // A logo doesn't cover its tile: the name behind it would show through.
                        if (live && artUrl == url) { label.isVisible = false }
                    },
                    onError = { _, _ -> if (artUrl == url) { art.setImageDrawable(null) } },
                )
            }
        }

        fun bindTick(ch: ChannelEntity?) {
            tick.isVisible = ch != null && ch.kind != Kind.LIVE && app.watchedFor(ch.playlistId).isWatched(ch.url)
        }
    }

    private inner class Cards : PagingDataAdapter<ChannelRow, CardHolder>(BY_URL) {
        override fun getItemViewType(position: Int) = TYPE_CARD

        /** Reads [position] as a bind would: near the end, that asks Paging for the next page. */
        fun touch(position: Int) {
            if (position in 0 until itemCount) getItem(position)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardHolder = newCard()

        override fun onBindViewHolder(holder: CardHolder, position: Int) = holder.bind(getItem(position)?.channel)

        /** A tick changed: only the ticks are redrawn (no poster reload). */
        override fun onBindViewHolder(holder: CardHolder, position: Int, payloads: MutableList<Any>) {
            if (payloads.isNotEmpty() && payloads.all { it == PAYLOAD_TICK }) holder.bindTick(peek(position)?.channel)
            else super.onBindViewHolder(holder, position, payloads)
        }
    }

    /** "Couldn't load more · Retry" at the end of the grid when a later page failed. */
    private inner class Footer : LoadStateAdapter<RecyclerView.ViewHolder>() {
        // Only failures: a local page arrives in a blink, a "loading" row would just flicker.
        override fun displayLoadStateAsItem(loadState: LoadState) = loadState is LoadState.Error

        override fun getStateViewType(loadState: LoadState) = TYPE_FOOTER

        override fun onCreateViewHolder(parent: ViewGroup, loadState: LoadState): RecyclerView.ViewHolder {
            val ctx = this@TvGridActivity
            val note = ctx.tvText(15f, TvColors.TEXT2, bold = true).apply { text = ctx.getString(R.string.tv_r1_grid_more_error) }
            val again = ctx.tvPill(ctx.getString(R.string.retry), R.drawable.tv_ic_refresh).apply {
                setOnClickListener { cards.retry() }
            }
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                clipToPadding = false
                setPadding(ctx.dp(4), ctx.dp(8), 0, ctx.dp(48))
                addView(note)
                addView(again, LinearLayout.LayoutParams(-2, ctx.dp(52)).apply { marginStart = ctx.dp(20) })
                layoutParams = RecyclerView.LayoutParams(-1, -2)
            }
            return object : RecyclerView.ViewHolder(row) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, loadState: LoadState) = Unit
    }

    /** Categories mode's left column: a mark on the chosen one, the count on the right. */
    private inner class GroupAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        init {
            setHasStableIds(true)
        }

        override fun getItemId(position: Int) = groups[position].id
        override fun getItemCount() = groups.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val ctx = this@TvGridActivity
            val mark = View(ctx).apply {
                background = GradientDrawable().apply {
                    cornerRadius = ctx.dp(2).toFloat()
                    setColor(ctx.accent())
                }
            }
            val label = ctx.tvText(16f, TvColors.TEXT2, bold = true)
            val count = ctx.tvText(13f, TvColors.TEXT3)
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(10), 0, ctx.dp(18), 0)
                layoutParams = RecyclerView.LayoutParams(-1, ctx.dp(50)).apply { bottomMargin = ctx.dp(6) }
                addView(mark, LinearLayout.LayoutParams(ctx.dp(4), ctx.dp(20)).apply { marginEnd = ctx.dp(10) })
                addView(label, LinearLayout.LayoutParams(0, -2, 1f))
                addView(count, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(10) })
            }
            val h = object : RecyclerView.ViewHolder(row) {}
            TvFocus.row(row, 25f, { 0 }) { has ->
                // A category passed on the way (Down then Up again, or focus leaving the column)
                // must not get chosen once the focus is somewhere else: B was chosen with focus on A.
                groupList?.removeCallbacks(selectRested)
                if (has) {
                    // Moving across categories previews them once focus rests (like Live TV).
                    val g = groups.getOrNull(h.bindingAdapterPosition)
                    if (g != null && !g.sameAs(selected)) {
                        restingGroup = g
                        groupList?.postDelayed(selectRested, GROUP_REST_MS)
                    }
                }
            }
            row.setOnClickListener {
                val g = groups.getOrNull(h.bindingAdapterPosition) ?: return@setOnClickListener
                groupList?.removeCallbacks(selectRested)
                select(g)
                // OK: into its posters (once they're there).
                wantGridFocus = true
                if (!pending) grid.post { takeGridFocus() }
            }
            return h
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val g = groups[position]
            val row = holder.itemView as LinearLayout
            val on = g.sameAs(selected)
            row.getChildAt(0).visibility = if (on) View.VISIBLE else View.INVISIBLE
            val label = row.getChildAt(1) as TextView
            label.text = g.label
            // Rebound while focused: it keeps its focused look (the colours come back on blur).
            val color = if (on) TvColors.TEXT else TvColors.TEXT2
            label.setTag(R.id.tv_saved_color, color)
            if (!row.isFocused) label.setTextColor(color)
            (row.getChildAt(2) as TextView).apply {
                text = if (g.count > 0) g.count.toString() else ""
                setTag(R.id.tv_saved_color, TvColors.TEXT3)
                if (!row.isFocused) setTextColor(TvColors.TEXT3)
            }
        }
    }

    /**
     * The focused row goes to the top of the grid and stays there while the rows move under it
     * (TvAlignedLayoutManager's fixed anchor, for a grid); a move along the row doesn't scroll.
     */
    private class AnchoredGrid(context: Context, spans: Int) : GridLayoutManager(context, spans) {
        init {
            isItemPrefetchEnabled = true
        }

        override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
            // A row ready off screen each way, so D-pad moves never wait on binding.
            extraLayoutSpace[0] = height / 2
            extraLayoutSpace[1] = height / 2
        }

        override fun requestChildRectangleOnScreen(
            parent: RecyclerView,
            child: View,
            rect: Rect,
            immediate: Boolean,
            focusedChildVisible: Boolean,
        ): Boolean {
            val dy = getDecoratedTop(child) - paddingTop
            if (dy == 0) return false
            // Short and decisive: a remote press should land almost at once.
            if (immediate) parent.scrollBy(0, dy) else parent.smoothScrollBy(0, dy, Motion.DECELERATE, SCROLL_MS)
            return true
        }
    }

    /** A card frame with a fixed shape: its height follows the column width. */
    private class AspectFrame(context: Context, private val ratio: Float) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((w * ratio).toInt(), MeasureSpec.EXACTLY),
            )
        }
    }

    /**
     * Grey stand-ins drawn exactly where the grid's cards go (same columns, gaps and shape), so
     * nothing moves when the posters come. One view with a slow pulse, no layer per tile.
     */
    private class SkeletonGrid(
        context: Context,
        private val cols: Int,
        private val ratio: Float,
        private val gap: Int,
        private val rowGap: Int,
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()
        private val radius = context.dp(12).toFloat()
        private var pulse: ObjectAnimator? = null

        init {
            visibility = GONE
        }

        // The pulse is plain alpha on the drawing, no off-screen layer.
        override fun hasOverlappingRendering() = false

        fun start() {
            visibility = VISIBLE
            if (pulse != null) return
            alpha = 1f
            pulse = ObjectAnimator.ofFloat(this, View.ALPHA, 1f, 0.45f).apply {
                duration = 900
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }

        fun stop() {
            pulse?.cancel()
            pulse = null
            visibility = GONE
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            pulse?.cancel()
            pulse = null
        }

        override fun onDraw(canvas: Canvas) {
            // Reset every draw: a reused paint keeps whatever the last draw left on it.
            paint.reset()
            paint.isAntiAlias = true
            paint.style = Paint.Style.FILL
            paint.color = TvColors.SURFACE
            val cell = width / cols.toFloat()
            val cardW = cell - gap
            if (cardW <= 0f) return
            val cardH = cardW * ratio
            var rowY = rowGap.toFloat()
            while (rowY < height) {
                for (c in 0 until cols) {
                    val left = c * cell + gap / 2f
                    box.set(left, rowY, left + cardW, rowY + cardH)
                    canvas.drawRoundRect(box, radius, radius, paint)
                }
                rowY += cardH + rowGap * 2
            }
        }
    }

    companion object {
        private const val EXTRA_PLAYLIST_ID = "playlist_id"
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_GROUP = "group"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_FAVORITES = "favorites"
        private const val EXTRA_SORT = "sort"
        private const val EXTRA_CATEGORIES = "categories"
        private const val EXTRA_GENRE_MODE = "genre_mode"
        private const val EXTRA_TYPE = "type"
        private const val EXTRA_GENRE_NAME = "genre_name"
        private const val STATE_FIRST_KEY = "first_key"
        private const val STATE_FOCUS_KEY = "focus_key"
        private const val STATE_SORT = "sort"
        private const val STATE_HAS_GROUP = "has_group"
        private const val STATE_GROUP = "group"
        private const val STATE_GROUP_FAV = "group_fav"

        // Layout (dp). Without a rail the content starts at the TV's safe margin.
        private const val SIDE = 48
        private const val BROWSE_SIDE = 48
        private const val GROUPS_W = 248
        private const val PANE_GAP = 24
        private const val GAP = 24
        private const val ROW_GAP = 12
        private const val GLOW_ROOM = 8
        private const val POSTER_DP = 118
        private const val LOGO_DP = 176
        private const val POSTER_RATIO = 1.5f
        private const val LOGO_RATIO = 99f / 176f
        private const val HEADER_TOP = 30
        private const val HEADER_H = 44
        private const val PILL_H = 40
        private const val HERO_TOP = 86
        private const val HERO_H = 170
        private const val GRID_TOP = 262
        private const val BROWSE_GRID_TOP = 108
        private const val REVEAL_RISE = 16
        private const val BROWSE_DIM = 0.35f
        private const val FOCUS_SCALE = 1.06f
        /** The chosen sort at rest: a light chip (focus is white). */

        // Timing.
        private const val SCROLL_MS = 260
        private const val REVEAL_MS = 240L
        private const val REPEAT_MS = 85L
        private const val GROUP_REST_MS = 260L
        private const val META_REST_MS = 120L
        private const val BACKDROP_REST_MS = 120L
        /** Another title's picture stays behind these words no longer than this. */
        private const val OLD_PICTURE_MS = 900L
        private const val WARM_AFTER_MS = 220L

        private const val TYPE_CARD = 0
        private const val TYPE_FOOTER = 1
        private const val PAYLOAD_TICK = "tick"

        // Genre mode's orders (kept apart from the local sorts: the saved sort says which it was).
        private const val G_POPULAR = 100
        private const val G_TOP = 101
        private const val G_NEW = 102
        /** Cinemeta answers 50 a page; a few rows ahead of the focus are asked for in time. */
        private const val GENRE_PAGE = 50
        private const val GENRE_PREFETCH_ROWS = 4
        private const val SKIP = "skip"
        private const val EMPTY_REVEAL_MS = 60L

        /** Restoring: at most this many titles are looked through for the card that was on screen. */
        private const val RESTORE_SCAN = 600
        private const val RESTORE_WAIT_MS = 2_500L

        private const val PANEL_SKELETON = 0
        private const val PANEL_GRID = 1
        private const val PANEL_EMPTY = 2
        private const val PANEL_ERROR = 3

        /** A title's identity across refreshes (they re-insert every row with a new id). */
        private fun keyOf(ch: ChannelEntity) = ch.url.ifEmpty { "#${ch.id}" }

        private val BY_URL = object : DiffUtil.ItemCallback<ChannelRow>() {
            override fun areItemsTheSame(a: ChannelRow, b: ChannelRow) = keyOf(a.channel) == keyOf(b.channel)
            override fun areContentsTheSame(a: ChannelRow, b: ChannelRow) = a == b
        }

        /**
         * One group's titles ([group] null = all of [kind]), or the favourites, in [sort] order
         * (SORT_DEFAULT / SORT_NEWEST / SORT_TOP / SORT_AZ; Newest falls back to Default for Stremio).
         * [title] heads the page.
         */
        fun intent(
            context: Context,
            playlistId: Long,
            kind: String,
            group: String?,
            title: String,
            favoritesOnly: Boolean = false,
            sort: Int = 0,
        ): Intent = Intent(context, TvGridActivity::class.java)
            .putExtra(EXTRA_PLAYLIST_ID, playlistId)
            .putExtra(EXTRA_KIND, kind)
            .putExtra(EXTRA_GROUP, group)
            .putExtra(EXTRA_TITLE, title)
            .putExtra(EXTRA_FAVORITES, favoritesOnly)
            .putExtra(EXTRA_SORT, sort)

        /** The category browser for [kind]: categories on the left, the chosen one's grid on the right. */
        fun categoriesIntent(context: Context, playlistId: Long, kind: String): Intent =
            Intent(context, TvGridActivity::class.java)
                .putExtra(EXTRA_PLAYLIST_ID, playlistId)
                .putExtra(EXTRA_KIND, kind)
                .putExtra(EXTRA_CATEGORIES, true)

        /**
         * A Stremio genre's grid (T8): [genre]'s titles of [type] ("movie" / "series") from the
         * profile's addons, in Popular / Top rated / New. [genre] in any addon's spelling ("Science
         * Fiction" finds Cinemeta's "Sci-Fi"); null: every title of [type]. [title] heads the page.
         */
        fun genreIntent(context: Context, playlistId: Long, type: String, genre: String?, title: String): Intent {
            val series = type == Stremio.TYPE_SERIES || type == Kind.SERIES
            return Intent(context, TvGridActivity::class.java)
                .putExtra(EXTRA_PLAYLIST_ID, playlistId)
                .putExtra(EXTRA_KIND, if (series) Kind.SERIES else Kind.MOVIE)
                .putExtra(EXTRA_GENRE_MODE, true)
                .putExtra(EXTRA_TYPE, if (series) Stremio.TYPE_SERIES else Stremio.TYPE_MOVIE)
                .putExtra(EXTRA_GENRE_NAME, genre)
                .putExtra(EXTRA_TITLE, title)
        }
    }
}

/**
 * The genre grid's orders (T8), pure (TvGenreGridTest): which of the profile's catalogs gives
 * Popular, Top rated and New for one genre. A catalog's order comes from its id and name (Cinemeta:
 * `top` "Popular", `imdbRating` "Featured" (by rating), `year` "New"; other addons by the words
 * in theirs); the first of each order that can be asked for the genre is it. "Can be asked": its
 * genre extra lists the genre in some spelling ([GenreCatalogs.match]; a catalog that doesn't would
 * answer its plain list), it isn't a list of years, and anything else it requires has a default.
 * With no genre (all titles), any catalog of the order will do, asked with its defaults (Cinemeta's
 * New: this year's).
 */
internal object TvGenreGrid {
    enum class Order { POPULAR, TOP_RATED, NEW }

    /** A catalog as the grid sees it ([extras]: each extra with its options; [defaults]: what browsing it needs). */
    data class Catalog(val id: String, val name: String, val extras: List<ExtraDef>, val defaults: Map<String, String> = emptyMap())

    /** One order's catalog ([index] into the list given), what to ask it with, and the genre to re-check (catalog's spelling). */
    data class Pick(val index: Int, val extras: Map<String, String>, val recheck: String?)

    private const val GENRE = "genre"
    private val YEAR = Regex("""^\d{4}$""")
    private val NEW_WORD = Regex("""(^|[^a-z])(new|newest|latest|recent|recently)([^a-z]|$)""")

    /** Which order a catalog gives, from its id and name; null: none of the three ("Trending", "Anime"). */
    fun orderOf(id: String, name: String): Order? {
        val i = id.lowercase(Locale.ROOT)
        val n = name.lowercase(Locale.ROOT)
        return when {
            "rating" in i || "top_rated" in i || "toprated" in i ||
                "top rated" in n || "best rated" in n || "highest rated" in n -> Order.TOP_RATED
            i == "top" || i.endsWith(".top") || "popular" in i || "popular" in n -> Order.POPULAR
            i == "year" || NEW_WORD.containsMatchIn(i) || NEW_WORD.containsMatchIn(n) -> Order.NEW
            else -> null
        }
    }

    /** Each order's first catalog that can be asked for [genre] (null: all titles), in [Order]'s order. */
    fun picks(catalogs: List<Catalog>, genre: String?): Map<Order, Pick> {
        val found = HashMap<Order, Pick>()
        catalogs.forEachIndexed { i, c ->
            val order = orderOf(c.id, c.name) ?: return@forEachIndexed
            if (order in found) return@forEachIndexed
            pick(i, c, genre)?.let { found[order] = it }
        }
        val out = LinkedHashMap<Order, Pick>()
        for (o in Order.values()) found[o]?.let { out[o] = it }
        return out
    }

    private fun pick(index: Int, c: Catalog, genre: String?): Pick? {
        if (genre == null) return Pick(index, c.defaults, null)
        val def = c.extras.firstOrNull { it.name == GENRE } ?: return null
        if (def.options.isEmpty() || def.options.all { YEAR.matches(it.trim()) }) return null
        // Anything else it must be asked with needs a default.
        if (c.extras.any { it.required && it.name != GENRE && it.name !in c.defaults }) return null
        val match = GenreCatalogs.match(genre, def.options) ?: return null
        return Pick(index, c.defaults + (GENRE to match), recheck = match)
    }

    /** An empty list's way out: Top rated, else Popular, else New; never [current]; null: none other. */
    fun tryInstead(current: Order, available: Set<Order>): Order? =
        listOf(Order.TOP_RATED, Order.POPULAR, Order.NEW).firstOrNull { it != current && it in available }
}
