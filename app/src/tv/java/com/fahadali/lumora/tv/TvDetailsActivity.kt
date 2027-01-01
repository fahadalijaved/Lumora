package com.fahadali.lumora.tv

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.dispose
import coil3.load
import coil3.request.crossfade
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.AirDates
import com.fahadali.lumora.data.EpisodeOrder
import com.fahadali.lumora.data.SeriesTarget
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Meta
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Related
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.data.xtream.Episode
import com.fahadali.lumora.data.xtream.SeriesInfo
import com.fahadali.lumora.data.xtream.XtreamClient
import com.fahadali.lumora.tv.player.TvPlayerActivity
import com.fahadali.lumora.ui.common.FocusRing
import com.fahadali.lumora.ui.details.PersonRole
import com.fahadali.lumora.ui.details.PersonRows
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * A movie or series on TV: the artwork fills the screen, and the page is a column of sections that
 * snap into place as focus moves (Netflix / NuvioTV style):
 *  - the hero: title block, credits, Play / Resume and quick actions as pills;
 *  - for a series, Episodes: season pills and a row of episode stills, opened on the season and
 *    episode the show is at ([SeriesTarget]);
 *  - More like this (Stremio, from the user's own addons: [Related]) or More in <category> (IPTV).
 * Same data as the phone's details page (Stremio addon meta, or the Xtream provider).
 *
 * Focus between rows goes through [route]: into the season bar on the selected season, into a row
 * on its anchored card, Left / Right never leaving a row. Back from below the buttons returns to
 * Play first.
 */
class TvDetailsActivity : AppCompatActivity(), FocusRing.Exempt {

    private val repo by lazy { app.repository }
    private val watched by lazy { app.watched }

    private lateinit var backdrop: TvBackdrop
    private val light = TvPageLight(this)
    private lateinit var info: TvHeroInfo
    private lateinit var scroll: TvSnapScrollView
    private lateinit var col: LinearLayout
    private lateinit var hero: LinearLayout
    private lateinit var credits: TextView
    private lateinit var status: TextView
    private lateinit var buttons: LinearLayout
    private lateinit var episodesSection: LinearLayout
    private lateinit var seasonsBar: LinearLayout
    private lateinit var seasonsScroll: HorizontalScrollView
    private lateinit var episodesTitle: TextView
    private lateinit var episodes: RecyclerView
    private lateinit var episodeInfo: TextView
    private lateinit var cast: TvCastRow
    private lateinit var more: TvDetailsSection
    /** The films of this film's series, in order. */
    private lateinit var filmRow: TvDetailsSection
    private lateinit var railAnchor: TvRowAnchor

    private lateinit var channel: ChannelEntity
    private var client: XtreamClient? = null
    private var stremio: Pair<String, String>? = null
    private var stremioMeta: Meta? = null
    private var stremioVideoIds: Map<Long, String> = emptyMap()
    private var series: SeriesInfo? = null
    private var seasonNumbers: List<Int> = emptyList()
    /** The show's rated episodes (empty: too few are). */
    private var ratings: List<com.fahadali.lumora.ui.details.RatedEpisode> = emptyList()
    private var ratingsImdb: String? = null
    private var selectedSeason = 0
    private var progress: Map<String, WatchProgressEntity> = emptyMap()
    private var favorite = false
    private var trailer: String? = null
    private var metaInfo: TvMeta.Info? = null
    private val episodeAdapter = EpisodeAdapter()

    /** A fresh open goes to the show's target season and episode once (a restored page keeps its own). */
    private var anchorOnLoad = true
    /** The section focus is in, which the page is snapped to. */
    private var snapped: View? = null
    /** What had focus before the current focus (a season pill previews only when coming from a pill). */
    private var focusBefore: View? = null
    /** The pill focus last left on the buttons row (Up from below comes back to it). */
    private var lastButton = 0
    /** The player was started from this page; set until the page comes back ([onRestart]). */
    private var launchedPlayer = false
    /** Back from the player: the rail may follow the episode reached until this runs out. */
    private var returnAnchor: ReturnAnchor? = null
    private var moreStarted = false

    /** Back from the season bar, the rail or a section: up to Play first (then Back leaves). */
    private val backToTop = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            val first = buttons.getChildAt(0)
            if (first != null && first.isShown && first.requestFocus()) return
            isEnabled = false
            onBackPressedDispatcher.onBackPressed()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES
        super.onCreate(savedInstanceState)
        pageColour()
        TvFonts.init(this)
        window.setBackgroundDrawable(null)
        // Before any TvOverlay (menus, sources) adds its own: callbacks added later win, so an open
        // panel still closes first.
        onBackPressedDispatcher.addCallback(this, backToTop)
        buildViews()
        selectedSeason = savedInstanceState?.getInt(STATE_SEASON) ?: 0
        anchorOnLoad = savedInstanceState?.containsKey(STATE_SEASON) != true

        lifecycleScope.launch {
            val pid = intent.getLongExtra(EXTRA_PLAYLIST_ID, -1).takeIf { it >= 0 }
            val url = intent.getStringExtra(EXTRA_URL)
            val ch = repo.findChannel(intent.getLongExtra(EXTRA_CHANNEL_ID, -1), pid, url, intent.getStringExtra(EXTRA_SERIES_NAME))
                // An episode's key (a Continue-watching link): its show's own row, when there is one.
                ?: titleKeyOf(url)?.takeIf { it != url }?.let { key -> pid?.let { repo.channelByUrl(it, key) } }
                ?: transientStremio()
            val playlist = ch?.let { repo.getPlaylist(it.playlistId) }
            val c = playlist?.let { repo.xtreamClient(it) }
            stremio = ch?.url?.let { Stremio.parseKey(it) }
            if (ch == null || (stremio == null && (c == null || ch.streamId == null))) {
                TvNotice.show(this@TvDetailsActivity, R.string.details_unavailable, long = true)
                finish()
                return@launch
            }
            channel = ch
            client = c
            // What we know at once (from the row), then the full info.
            metaInfo = TvMeta.cached(ch)
            info.bind(ch.url, Titles.clean(ch.name), null, metaInfo, ch.rating)
            backdrop.show(metaInfo?.backdrop ?: ch.logo)
            light.of(ch.url, metaInfo?.backdrop, ch.logo)
            favorite = repo.isFavorite(ch.playlistId, ch.url)
            load()
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    watched.keys.collect {
                        episodeAdapter.notifyItemRangeChanged(0, episodeAdapter.itemCount)
                        updateSeasonTicks()
                        showButtons()
                    }
                }
                repo.observeProgressChanges().collect { refreshProgress() }
            }
        }
    }

    override fun onRestart() {
        super.onRestart()
        if (launchedPlayer) {
            launchedPlayer = false
            returnAnchor = ReturnAnchor(SystemClock.uptimeMillis() + RETURN_ANCHOR_MS)
        }
    }

    private fun buildViews() {
        val root = Root()
        val art = FrameLayout(this)
        root.addView(art, FrameLayout.LayoutParams(-1, -1))
        backdrop = TvBackdrop(art)
        val start = dp(CONTENT_START_DP)

        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            // Room under the last section to snap it to the top like the others (the page never
            // scrolls on its own, so the empty part is never shown on its own).
            setPadding(0, 0, 0, resources.displayMetrics.heightPixels)
        }
        scroll = TvSnapScrollView(this).apply {
            clipChildren = false
            addView(col, FrameLayout.LayoutParams(-1, -2))
            // The page's top strip stays empty while it scrolls: a section scrolled up left a line
            // cut in half at the screen's edge. (Clip bounds stay put as the page scrolls.)
            addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
                v.clipBounds = android.graphics.Rect(-v.width, dp(TOP_CLIP_DP), (r - l) * 2, b - t)
            }
        }
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        // ── The hero: title block, credits, buttons, status ──
        hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(start, dp(64), dp(48), 0)
        }
        col.addView(hero, LinearLayout.LayoutParams(-1, -2))
        // Three lines, so the first section's header peeks under the buttons.
        info = TvHeroInfo(this).apply {
            description.maxLines = 3
            keepsCalloutRoom = false
        }
        hero.addView(info, LinearLayout.LayoutParams(dp(640), -2))
        credits = tvText(13f, TvColors.TEXT3, lines = 2)
        hero.addView(credits, LinearLayout.LayoutParams(dp(560), -2).apply { topMargin = dp(12) })
        buttons = tvButtonRow().apply { isVisible = false }
        hero.addView(buttons, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(28) })
        status = tvText(15f, TvColors.TEXT2, lines = 3).apply { text = getString(R.string.loading) }
        hero.addView(status, LinearLayout.LayoutParams(dp(560), -2).apply { topMargin = dp(24) })

        // ── Episodes: title, season bar, rail, the focused episode's info ──
        episodesSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            isVisible = false
            // Parked on for a moment while the rail is rebuilt under focus (anchorTo); no highlight.
            defaultFocusHighlightEnabled = false
        }
        col.addView(episodesSection, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(SECTION_GAP_DP) })
        episodesTitle = tvText(20f, bold = true).apply { setText(R.string.episodes); typeface = TV_TITLE }
        episodesSection.addView(episodesTitle, LinearLayout.LayoutParams(-2, -2).apply { marginStart = start })
        seasonsBar = TvHaloRow(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(start, dp(10), dp(64), dp(10))
        }
        seasonsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isHorizontalFadingEdgeEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = false
            clipToPadding = false
            isVisible = false
            // Only its pills take focus (a focused bar swallowed Left / Right).
            isFocusable = false
            addView(seasonsBar)
        }
        episodesSection.addView(seasonsScroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        episodes = TvHaloList(this).apply {
            layoutManager = TvAlignedLayoutManager(this@TvDetailsActivity, RecyclerView.HORIZONTAL)
            adapter = episodeAdapter
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = false
            clipToPadding = false
            setPadding(start, dp(14), dp(480), dp(14))
            // Stills that scrolled off to the left vanish at the anchor (like Home's rows).
            anchored = true
            addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
                v.clipBounds = Rect(start - dp(30), -dp(12), r - l, b - t + dp(12))
            }
            // TV lists never take focus themselves (focus parked on the bare list and stayed).
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        episodesSection.addView(episodes, LinearLayout.LayoutParams(-1, -2))
        railAnchor = TvRowAnchor(episodes)
        episodeInfo = tvText(14f, TvColors.TEXT2, lines = 3).apply {
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        episodesSection.addView(episodeInfo, LinearLayout.LayoutParams(dp(720), -2).apply { topMargin = dp(6); marginStart = start })

        // ── The cast ──
        cast = TvCastRow(this, start) { p -> TvPersonPanel.show(this, channel.playlistId, p, stremioMeta?.preview?.let { Stremio.key(it.type, it.id) }) }
        col.addView(cast, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(SECTION_GAP_DP) })

        // ── The series in order ──
        filmRow = TvDetailsSection(this, start, object : TvDetailsSection.Listener {
            // This very film is among them: its page is this one.
            override fun onCardClicked(item: TvDetailsSection.Item, view: View) { if (item.key != channel.url) TvNav.open(this@TvDetailsActivity, item.ch) }
            override fun onCardLongClicked(item: TvDetailsSection.Item, view: View) = TvNav.menu(this@TvDetailsActivity, TvCard.Title(item.ch))
        })
        col.addView(filmRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(SECTION_GAP_DP) })

        // ── More like this / More in <category> ──
        more = TvDetailsSection(this, start, object : TvDetailsSection.Listener {
            // A new title page on top; Back comes back to this card.
            override fun onCardClicked(item: TvDetailsSection.Item, view: View) = TvNav.open(this@TvDetailsActivity, item.ch)
            override fun onCardLongClicked(item: TvDetailsSection.Item, view: View) = TvNav.menu(this@TvDetailsActivity, TvCard.Title(item.ch))
        })
        col.addView(more, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(SECTION_GAP_DP) })
        setContentView(root)

        // Each section snaps into place when focus comes into it (its top ~40dp from the screen's,
        // the hero back to the top), and the artwork dims behind everything below the hero.
        root.viewTreeObserver.addOnGlobalFocusChangeListener { old, now ->
            focusBefore = old
            now ?: return@addOnGlobalFocusChangeListener
            if (!isInside(now, col)) return@addOnGlobalFocusChangeListener
            if (now.parent === buttons) lastButton = buttons.indexOfChild(now)
            if (isInside(now, episodes)) railAnchor.remember(now)
            if (isInside(now, more.list)) more.anchor.remember(now)
            if (isInside(now, filmRow.list)) filmRow.anchor.remember(now)
            if (isInside(now, cast.list)) cast.anchor.remember(now)
            val section = sectionOf(now) ?: return@addOnGlobalFocusChangeListener
            backToTop.isEnabled = section !== hero
            if (section !== snapped) {
                snapped = section
                backdrop.setDim(if (section === hero) 0f else DIM_BELOW_HERO)
                scroll.post { snap(animate = true) }
            }
        }
        // A section above the one in view changed height (the status line went, credits came):
        // the one in view stays where it was put.
        col.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (snapped != null && snapped !== hero && !scroll.isSnapping) scroll.post { if (!scroll.isSnapping) snap(animate = false) }
        }

        // Opening motion: the title block rises in.
        col.fadesWhole()
        col.alpha = 0f
        col.translationY = dp(30).toFloat()
        col.animate().alpha(1f).translationY(0f).setStartDelay(80).setDuration(520).setInterpolator(Motion.DECELERATE).start()
    }

    // ── Sections and focus ──

    /** The page's root: every focus move that leaves a row goes through [route]. */
    private inner class Root : FrameLayout(this@TvDetailsActivity) {
        override fun focusSearch(focused: View?, direction: Int): View? =
            route(focused, direction, super.focusSearch(focused, direction))
    }

    /**
     * Where a D-pad move goes, given what FocusFinder [found]:
     *  - Left / Right never leave their row (past the last episode it jumped down into More like
     *    this, past the last season onto an episode);
     *  - into the season bar from above or below: the SELECTED season, so arriving never switches
     *    (geometric focus took the pill over the anchored card, and it switched after 220 ms);
     *  - Down from any season: the episode at the rail's anchor;
     *  - into a row from above or below: its anchored card; into the buttons: the one last used.
     */
    private fun route(focused: View?, direction: Int, found: View?): View? {
        focused ?: return found
        val from = stripOf(focused)
        val to = found?.let(::stripOf)
        if (direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT) {
            return if (from != null && to !== from) null else found
        }
        if (direction != View.FOCUS_UP && direction != View.FOCUS_DOWN) return found
        if (direction == View.FOCUS_DOWN && from === seasonsBar) return railAnchor.card() ?: found
        if (to == null || to === from) return found
        return when (to) {
            seasonsBar -> seasonsBar.getChildAt(selectedSeason)?.takeIf { it.isShown && it.isFocusable } ?: found
            buttons -> buttons.getChildAt(lastButton)?.takeIf { it.isShown && it.isFocusable } ?: found
            episodes -> railAnchor.card() ?: found
            more.list -> more.anchor.card() ?: found
            filmRow.list -> filmRow.anchor.card() ?: found
            cast.list -> cast.anchor.card() ?: found
            else -> found
        }
    }

    /** The row [v] is in: the buttons, the season bar, the rail or the More row (null: none). */
    private fun stripOf(v: View): View? {
        var p: View? = v
        while (p != null && p !== col) {
            if (p === buttons || p === seasonsBar || p === episodes || p === cast.list || p === filmRow.list || p === more.list) return p
            p = p.parent as? View
        }
        return null
    }

    private fun sectionOf(v: View): View? = when {
        isInside(v, hero) -> hero
        isInside(v, episodesSection) -> episodesSection
        isInside(v, cast) -> cast
        isInside(v, filmRow) -> filmRow
        isInside(v, more) -> more
        else -> null
    }

    private fun snap(animate: Boolean) {
        val section = snapped ?: return
        scroll.snapTo(snapTarget(section), animate)
    }

    /** The hero at the very top; any other section with its top [SECTION_TOP_DP] under the screen's. */
    private fun snapTarget(section: View): Int {
        if (section === hero || !section.isShown) return 0
        // In view already with the page at its top: it stays there (moving left half a screen of nothing under a short cast).
        if (section === cast && section.bottom + dp(12) <= scroll.height) return 0
        var y = section.top - dp(SECTION_TOP_DP)
        // A section taller than the screen: what has focus stays in view.
        val f = currentFocus
        if (f != null && f !== section && isInside(f, section)) {
            val r = Rect()
            f.getDrawingRect(r)
            col.offsetDescendantRectToMyCoords(f, r)
            val over = r.bottom + dp(24) - (y + scroll.height)
            if (over > 0) y += over
        }
        return y
    }

    private fun isInside(v: View, group: View): Boolean {
        var p: View? = v
        while (p != null) {
            if (p === group) return true
            p = p.parent as? View
        }
        return false
    }

    private fun transientStremio(): ChannelEntity? {
        // An episode's key (a Continue-watching link) opens its show: the episode's own meta is
        // "Cannot GET" on most addons.
        val url = titleKeyOf(intent.getStringExtra(EXTRA_URL)?.takeIf { it.startsWith("stremio:") }) ?: return null
        val (type, _) = Stremio.parseKey(url) ?: return null
        return ChannelEntity(
            id = -1, playlistId = intent.getLongExtra(EXTRA_PLAYLIST_ID, -1), position = 0,
            name = intent.getStringExtra(EXTRA_NAME).orEmpty(), groupTitle = "",
            logo = intent.getStringExtra(EXTRA_POSTER), url = url,
            kind = if (type == Stremio.TYPE_SERIES) Kind.SERIES else Kind.MOVIE,
        )
    }

    /** The details didn't come: the page says so and offers to ask again (and asks once more by itself). */
    private var loadFailed = false
    private var askedAgain = false

    private suspend fun load() {
        loadFailed = false
        status.isVisible = true
        status.setText(R.string.loading)
        try {
            val ok = when {
                stremio != null -> loadStremio()
                channel.kind == Kind.SERIES -> loadSeries()
                else -> loadMovie()
            }
            // A loader that said why (no details, no episodes) keeps its message up.
            if (ok) status.isVisible = false
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            loadFailed = true
            status.text = getString(R.string.details_loading_failed, e.message ?: e.javaClass.simpleName)
        }
        // The buttons once the resume points are read: "Play S1 E1" flashed before "Continue S3 E5".
        refreshProgress()
        // Opens where the show is at: its season selected and its episode at the rail's anchor.
        // Once, on a fresh open, and only after the progress is read; then the pills are the user's.
        if (anchorOnLoad) {
            anchorOnLoad = false
            seriesTarget()?.let { (ep, _) -> anchorTo(ep, focusCard = false, animate = false) }
        }
        if (currentFocus == null || currentFocus === scroll) buttons.getChildAt(0)?.requestFocus()
        if (loadFailed) {
            if (!askedAgain) lifecycleScope.launch {
                askedAgain = true
                kotlinx.coroutines.delay(ASK_AGAIN_MS)
                if (loadFailed) load()
            }
            return
        }
        // Below the fold, after the page itself: never on its first frame.
        lifecycleScope.launch { loadMore() }
        lifecycleScope.launch { loadFilmRow() }
    }

    private fun showInfo(meta: TvMeta.Info?, director: String?, cast: String?) {
        metaInfo = meta
        info.bind(channel.url, Titles.clean(channel.name), null, meta, channel.rating)
        backdrop.show(meta?.backdrop ?: channel.logo)
        light.of(channel.url, meta?.backdrop, channel.logo)
        credits.text = listOfNotNull(
            director?.takeIf { it.isNotBlank() }?.let { "${getString(R.string.director_label)}: $it" },
            cast?.takeIf { it.isNotBlank() }?.let { "${getString(R.string.cast_label)}: $it" },
        ).joinToString("\n")
        credits.isVisible = credits.text.isNotEmpty()
    }

    /** False when it put up a message instead (the page keeps it). */
    private suspend fun loadStremio(): Boolean {
        val (type, id) = stremio!!
        // Not the saved copy: the episode queue is built from this, and an older copy doesn't have
        // last night's episode.
        val meta = app.stremioFor(channel.playlistId).meta(type, id)
        if (meta == null) {
            // No addon answered: a slow or lost connection, never "no longer in your playlist".
            loadFailed = true
            status.setText(R.string.details_provider_silent)
            return false
        }
        stremioMeta = meta
        trailer = meta.trailer
        val m = meta.preview
        // The people have a row of their own here (an IPTV title, whose panel only sends names, keeps its line of credits).
        val people = meta.castMembers.filter { it.name.isNotBlank() }.take(CAST_MAX).map { TvPerson(PersonRows.clean(it.name), PersonRole.CAST, it.character, it.photo) }
            .ifEmpty { meta.cast.map(PersonRows::clean).filter { it.isNotEmpty() }.distinct().take(CAST_NAMES_MAX).map { TvPerson(it, PersonRole.CAST, null, null) } }
        cast.show(people + meta.director.map(PersonRows::clean).filter { it.isNotEmpty() }.distinct().map { TvPerson(it, PersonRole.DIRECTOR, null, null) })
        showInfo(TvMeta.of(this, channel) ?: metaInfo, null, null)
        if (channel.kind != Kind.SERIES) return true
        if (meta.videos.isEmpty()) {
            status.setText(R.string.no_episodes)
            return false
        }
        val ids = HashMap<Long, String>()
        val bySeason = meta.videos.sortedWith(compareBy({ it.season == 0 }, { it.season }, { it.episode }))
            .mapIndexed { i, v ->
                ids[i.toLong()] = v.id
                Episode(
                    id = i.toLong(), season = v.season, number = v.episode,
                    title = v.title.ifBlank { getString(R.string.episode_number, v.episode) },
                    containerExt = "", image = v.thumbnail, plot = v.overview, durationSecs = null,
                    airDate = AirDates.parse(v.released),
                )
            }.groupBy { it.season }
        stremioVideoIds = ids
        ratings = com.fahadali.lumora.ui.details.EpisodeRatings.of(meta.videos)
        ratingsImdb = (meta.imdbId ?: m.id).takeIf { it.startsWith("tt") }
        series = SeriesInfo(
            name = m.name, poster = m.poster, backdrop = m.background, plot = m.description,
            cast = null, director = null, genre = null, releaseDate = m.releaseInfo, rating = m.imdbRating,
            episodes = bySeason,
        )
        setupSeasons(bySeason.keys.toList())
        return true
    }

    private suspend fun loadMovie(): Boolean {
        val v = client!!.vodInfo(channel.streamId!!)
        showInfo(TvMeta.of(this, channel) ?: metaInfo, v.director, v.cast)
        return true
    }

    private suspend fun loadSeries(): Boolean {
        val s = client!!.seriesInfo(channel.streamId!!)
        series = s
        showInfo(TvMeta.of(this, channel) ?: metaInfo, s.director, s.cast)
        if (s.episodes.isEmpty()) {
            status.setText(R.string.no_episodes)
            return false
        }
        setupSeasons(s.episodes.keys.toList())
        return true
    }

    // ── More like this ──

    /**
     * The section at the bottom, once per page and after the meta is in. Stremio: titles related to
     * this one from the user's own addons (the day-old copy first when there is one, which spares a
     * series' ~600 KB catalog pages); IPTV: the other titles of its category. Gone under three.
     */
    private suspend fun loadMore() {
        if (moreStarted || !::channel.isInitialized) return
        moreStarted = true
        val ch = channel
        if (stremio != null) {
            val meta = stremioMeta ?: return
            val title = getString(R.string.tv_r1_details_more_like_this)
            more.loading(title)
            val found = try {
                val engine = Related.engine(app, ch.playlistId)
                val exclude = Related.defaultExclude(app, ch.playlistId)
                val saved = withContext(Dispatchers.IO) { engine.cached(Stremio.key(meta.preview.type, meta.preview.id)) }
                    ?.filterNot { excluded(it, exclude) }
                if (saved != null && saved.size >= TvDetailsSection.MIN_ITEMS) saved
                else engine.forTitle(meta, exclude, RELATED_LIMIT, app.isMetered())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("TvDetails", "no related titles for ${ch.url}", e)
                null
            }
            if (found == null) more.hide()
            else more.show(title, found.mapIndexed { i, p ->
                val row = p.toTransientRow(ch.playlistId, i)
                TvDetailsSection.Item(row.url, p.name, p.poster, row)
            }.filterNot { it.key in filmKeys })
            return
        }
        val group = ch.groupTitle.takeIf { it.isNotBlank() } ?: return
        val rows = try {
            repo.groupPreview(ch.playlistId, ch.kind, group)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val others = rows.filter { it.url != ch.url && it.id != ch.id }.distinctBy { it.url }
        more.show(getString(R.string.tv_r1_details_more_in, group), others.map {
            TvDetailsSection.Item(it.url, Titles.clean(it.name), it.logo, it, watched.isWatched(it.url))
        })
    }

    private var filmRowStarted = false
    /** The films in that row: More like this leaves them out. */
    private var filmKeys: Set<String> = emptySet()

    /** The films of this film's series, first to last, once per page and after what is asked of the addons. */
    private suspend fun loadFilmRow() {
        if (filmRowStarted || !::channel.isInitialized || stremio == null || channel.kind != Kind.MOVIE) return
        val meta = stremioMeta ?: return
        val imdb = (meta.preview.imdbId ?: meta.preview.id).takeIf { it.startsWith("tt") } ?: return
        filmRowStarted = true
        kotlinx.coroutines.delay(300)
        val films = app.filmSeries.of(imdb, online = true)
        val here = films.indexOfFirst { it.id == imdb }
        val cards = films.mapIndexed { i, p ->
            val row = p.toTransientRow(channel.playlistId, i)
            TvDetailsSection.Item(row.url, p.name, p.poster, row, watched.isWatched(row.url), "${i + 1} · " + if (i == here) getString(R.string.series_this_film) else p.releaseInfo.orEmpty())
        }
        filmRow.show(getString(R.string.series_in_order), cards, least = 2, at = here.coerceAtLeast(0))
        if (cards.size >= 2) {
            filmKeys = cards.map { it.key }.toSet()
            more.without(filmKeys)
        }
    }

    /** Watched or in Continue watching since the saved row was made ([Related.defaultExclude] keys). */
    private fun excluded(p: MetaPreview, exclude: Set<String>): Boolean =
        Stremio.key(p.type, p.id) in exclude || p.imdbId?.let { Stremio.key(p.type, it) in exclude } == true

    // ── Seasons and episodes ──

    private fun setupSeasons(numbers: List<Int>) {
        seasonNumbers = numbers
        selectedSeason = selectedSeason.coerceIn(0, numbers.lastIndex)
        episodesSection.isVisible = true
        seasonsScroll.isVisible = numbers.size > 1
        seasonsBar.removeAllViews()
        numbers.forEachIndexed { i, n ->
            val pill = TextView(this).apply {
                text = seasonLabel(n)
                textSize = 15f
                typeface = TV_BOLD
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(dp(22), 0, dp(22), 0)
                isFocusable = true
            }
            val bg = GradientDrawable().apply { cornerRadius = dp(22).toFloat() }
            pill.background = bg
            TvHalo.attach(pill, dp(22).toFloat(), dp(14).toFloat())
            fun style(focused: Boolean) {
                val sel = i == selectedSeason
                bg.setColor(when {
                    focused -> TvColors.FOCUS_FILL
                    sel -> androidx.core.graphics.ColorUtils.setAlphaComponent(TvLight.accent, 0x5C)
                    else -> 0x1FFFFFFF
                })
                pill.setTextColor(when { focused -> TvColors.ON_FOCUS; sel -> TvColors.TEXT; else -> TvColors.TEXT2 })
                TvHalo.light(pill, if (focused) 1f else 0f)
            }
            style(false)
            pill.tag = ::style
            TvLight.follow(pill) { style(pill.isFocused) }
            pill.setOnFocusChangeListener { _, has ->
                style(has)
                pill.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f).setDuration(160).start()
                // Moving across the seasons shows each one's episodes (like tabs on Google TV), but
                // only Left / Right along the bar: arriving from the buttons or the rail lands on
                // the selected season ([route]) and anything else (a panel closing) is not a choice.
                if (has && selectedSeason != i && focusBefore?.parent === seasonsBar) {
                    pill.removeCallbacks(seasonSwitch)
                    pendingSeason = i
                    pill.postDelayed(seasonSwitch, 220)
                } else if (!has && pendingSeason == i) {
                    // Only passed through (or handed focus for a moment while the buttons were
                    // rebuilt): not a choice. It flipped the row back to Season 1 under "My list".
                    pill.removeCallbacks(seasonSwitch)
                    pendingSeason = -1
                }
            }
            pill.setOnClickListener {
                selectSeason(i)
                episodes.post { railAnchor.card()?.requestFocus() }
            }
            seasonsBar.addView(pill, LinearLayout.LayoutParams(-2, dp(44)).apply { marginEnd = dp(8) })
        }
        if (ratings.isNotEmpty() || ratingsImdb != null) seasonsBar.addView(ratingsPill(), LinearLayout.LayoutParams(-2, dp(44)).apply { marginEnd = dp(8) })
        updateSeasonTicks()
        showSeason()
        revealPill(selectedSeason)
    }

    /** After the seasons: every episode's rating at a glance; a pick goes to its episode. */
    private fun ratingsPill() = TextView(this).apply {
        text = getString(R.string.episode_ratings_chip)
        textSize = 15f
        typeface = TV_BOLD
        gravity = Gravity.CENTER
        includeFontPadding = false
        setPadding(dp(18), 0, dp(22), 0)
        compoundDrawablePadding = dp(8)
        isFocusable = true
        val bg = GradientDrawable().apply { cornerRadius = dp(22).toFloat() }
        background = bg
        val icon = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.tv_ic_grid)?.mutate()?.apply { setBounds(0, 0, dp(18), dp(18)) }
        setCompoundDrawablesRelative(icon, null, null, null)
        TvHalo.attach(this, dp(22).toFloat(), dp(14).toFloat())
        fun style(focused: Boolean) {
            bg.setColor(if (focused) TvColors.FOCUS_FILL else 0x1FFFFFFF)
            val ink = if (focused) TvColors.ON_FOCUS else TvColors.TEXT2
            setTextColor(ink)
            icon?.setTint(ink)
            TvHalo.light(this, if (focused) 1f else 0f)
        }
        style(false)
        setOnFocusChangeListener { v, has ->
            style(has)
            v.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f).setDuration(160).start()
        }
        setOnClickListener {
            com.fahadali.lumora.ui.details.EpisodeRatings.show(this@TvDetailsActivity, ratings, ratingsImdb, androidx.compose.ui.graphics.Color(TvLight.accent)) { e ->
                series?.episodes?.get(e.season)?.firstOrNull { it.number == e.number }?.let { anchorTo(it, focusCard = true) }
            }
        }
    }

    private var pendingSeason = -1
    private val seasonSwitch = Runnable { if (pendingSeason >= 0) selectSeason(pendingSeason) }

    private fun selectSeason(i: Int, animate: Boolean = true) {
        if (i == selectedSeason) return
        selectedSeason = i
        for (k in 0 until seasonsBar.childCount) {
            val v = seasonsBar.getChildAt(k)
            @Suppress("UNCHECKED_CAST")
            (v.tag as? (Boolean) -> Unit)?.invoke(v.isFocused)
        }
        showSeason()
        if (!animate) return
        // The row slides in fresh for the new season.
        episodes.alpha = 0f
        episodes.translationX = toEnd(40)
        episodes.animate().alpha(1f).translationX(0f).setDuration(320).setInterpolator(Motion.DECELERATE).start()
    }

    /** The selected season's pill in view along the bar (Season 7 of 10 was off its right end). */
    private fun revealPill(i: Int) {
        seasonsScroll.post {
            val pill = seasonsBar.getChildAt(i) ?: return@post
            val left = seasonsScroll.scrollX
            if (pill.left < left + dp(CONTENT_START_DP) || pill.right > left + seasonsScroll.width - dp(48)) {
                seasonsScroll.smoothScrollTo(maxOf(0, pill.left - dp(CONTENT_START_DP)), 0)
            }
        }
    }

    private fun seasonLabel(n: Int) = if (n == 0) getString(R.string.specials) else getString(R.string.season_n, n)

    private fun updateSeasonTicks() {
        val s = series ?: return
        val done = watched.keys.value
        seasonNumbers.forEachIndexed { i, n ->
            val eps = s.episodes[n].orEmpty()
            val all = eps.isNotEmpty() && eps.all { episodeUrl(it) in done }
            (seasonsBar.getChildAt(i) as? TextView)?.text = if (all) "${seasonLabel(n)}  ✓" else seasonLabel(n)
        }
    }

    private fun currentEpisodes(): List<Episode> = seasonNumbers.getOrNull(selectedSeason)?.let { series?.episodes?.get(it) }.orEmpty()

    private fun showSeason() {
        val eps = currentEpisodes()
        episodeAdapter.items = eps
        // A new season's list (focus is on a pill, or parked by anchorTo): not a focused rebind.
        @Suppress("NotifyDataSetChanged") episodeAdapter.notifyDataSetChanged()
        episodes.scrollToPosition(0)
        railAnchor.position = 0
        eps.firstOrNull()?.let(::describeEpisode)
    }

    /**
     * Puts the rail on [ep]: its season selected, its card at the anchor (where Down from the
     * seasons lands) and described under the rail. [focusCard]: focus was in the rail and goes onto
     * that card; meanwhile it is parked on the section, so a rebuilt rail never drops it onto Play
     * (the page scrolled up and back down).
     */
    private fun anchorTo(ep: Episode, focusCard: Boolean, animate: Boolean = true) {
        val s = seasonNumbers.indexOf(ep.season).takeIf { it >= 0 } ?: return
        if (focusCard) {
            episodesSection.isFocusable = true
            episodesSection.requestFocus()
        }
        if (s != selectedSeason) selectSeason(s, animate)
        val at = currentEpisodes().indexOf(ep)
        if (at >= 0) {
            (episodes.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at, 0)
            railAnchor.position = at
            describeEpisode(ep)
        }
        revealPill(s)
        if (!focusCard) return
        // After the rail's next layout (a post waits behind it).
        episodes.post {
            if (episodesSection.isFocused) {
                val card = railAnchor.card()
                if (card == null || !card.requestFocus()) buttons.getChildAt(0)?.requestFocus()
            }
            episodesSection.isFocusable = false
        }
    }

    /** The show's one button: Continue, Play the next one, or Watch again ([SeriesTarget]). */
    private fun seriesTarget(): Pair<Episode, SeriesTarget.Kind>? {
        val s = series ?: return null
        return SeriesTarget.pick(
            s.episodes.values.flatten(),
            season = { it.season },
            number = { it.number },
            aired = { !AirDates.upcoming(it.airDate) },
            watched = { watched.isWatched(episodeUrl(it)) },
            progress = { ep -> progress[episodeUrl(ep)]?.let { it.updatedAt to it.durationMs } },
        )
    }

    private fun describeEpisode(ep: Episode) {
        val url = episodeUrl(ep)
        val p = progress[url]?.takeIf { !watched.isWatched(url) }
        val upcoming = AirDates.upcoming(ep.airDate)
        val text = SpannableStringBuilder(getString(R.string.episode_short, ep.season, ep.number) + "  ·  " + ep.title)
        fun part(s: CharSequence) {
            text.append(INFO_SEPARATOR).append(s)
        }
        ep.airDate?.let { t ->
            if (upcoming) {
                // "Upcoming · Fri 14 Nov", in the accent like the phone's.
                val from = text.length + INFO_SEPARATOR.length
                part(getString(R.string.upcoming_on, dayText(t)))
                text.setSpan(ForegroundColorSpan(accent()), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else part(dateText(t))
        }
        ep.durationSecs?.takeIf { it > 0 }?.let { part("${it / 60} min") }
        p?.takeIf { it.durationMs > 0 }?.let { part(getString(R.string.minutes_left, ((it.durationMs - it.positionMs) / 60_000).toInt())) }
        // An Up-next row: nothing played yet (it said nothing, or "0 min left" on the phone).
        if (p != null && p.durationMs <= 0L && !upcoming) part(getString(R.string.up_next))
        ep.plot?.takeIf { it.isNotBlank() }?.let { text.append('\n').append(it) }
        episodeInfo.text = text
    }

    /** "Fri 14 Nov" (the user's locale decides the order). */
    private fun dayText(t: Long): String = android.text.format.DateUtils.formatDateTime(
        this, t,
        android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_WEEKDAY or
            android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_MONTH,
    )

    private fun dateText(t: Long): String = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(t))

    private fun episodeUrl(ep: Episode): String =
        if (stremio != null) Stremio.key(Stremio.TYPE_SERIES, stremioVideoIds[ep.id].orEmpty())
        else client!!.episodeUrl(ep.id, ep.containerExt)

    // ── Buttons ──

    private var movieProgress: WatchProgressEntity? = null

    private fun showButtons() {
        if (!::channel.isInitialized) return
        val focusedIndex = (0 until buttons.childCount).firstOrNull { buttons.getChildAt(it).isFocused }
        // The row holds focus while its buttons are replaced: a removed focused button sent it to
        // the first focusable on the page (a season pill), which then acted on it.
        if (focusedIndex != null) {
            buttons.isFocusable = true
            buttons.requestFocus()
        }
        buttons.removeAllViews()
        fun add(v: View) = buttons.addView(v, LinearLayout.LayoutParams(if (v is ImageView) dp(52) else -2, dp(52)).apply { if (buttons.childCount > 0) marginStart = dp(12) })
        if (loadFailed) add(tvPill(getString(R.string.retry), R.drawable.tv_ic_refresh).apply { setOnClickListener { lifecycleScope.launch { load() } } })
        if (channel.kind == Kind.SERIES) {
            seriesTarget()?.let { (ep, kind) ->
                val label = when (kind) {
                    SeriesTarget.Kind.CONTINUE -> getString(R.string.continue_episode, ep.season, ep.number)
                    SeriesTarget.Kind.PLAY -> getString(R.string.play_episode, ep.season, ep.number)
                    SeriesTarget.Kind.WATCH_AGAIN -> getString(R.string.watch_again)
                }
                add(tvPill(label, R.drawable.tv_ic_play, primary = true, accent = PLAY_REST).apply {
                    setOnClickListener {
                        // The rail goes to it too: Down after playing lands on it.
                        anchorTo(ep, focusCard = false)
                        playEpisode(ep)
                    }
                })
            }
        } else {
            val p = movieProgress
            add(tvPill(if (p != null) getString(R.string.resume_from, formatTime(p.positionMs)) else getString(R.string.play),
                R.drawable.tv_ic_play, primary = true, accent = PLAY_REST).apply { setOnClickListener { playMovie() } })
            if (p != null) add(tvIconButton(R.drawable.tv_ic_refresh, getString(R.string.start_over)).apply {
                setOnClickListener { lifecycleScope.launch { repo.saveProgress(channel.playlistId, channel.url, 0, 0); movieProgress = null; playMovie() } }
            })
        }
        add(tvIconButton(if (favorite) R.drawable.tv_ic_in_my_list else R.drawable.tv_ic_my_list, getString(if (favorite) R.string.in_my_list else R.string.my_list)).apply {
            setOnClickListener {
                favorite = !favorite
                lifecycleScope.launch { repo.setFavorite(channel.playlistId, channel.url, favorite, channel) }
                showButtons()
            }
        })
        if (channel.kind == Kind.MOVIE) {
            val on = watched.isWatched(channel.url)
            add(tvIconButton(if (on) R.drawable.ic_watched_tick else R.drawable.tv_ic_check, getString(if (on) R.string.watched else R.string.mark_watched), keepIconColour = on).apply {
                setOnClickListener { watched.set(channel.url, !on) }
            })
        }
        if (channel.kind == Kind.SERIES && anyOf().isNotEmpty()) add(tvIconButton(R.drawable.tv_ic_dice, getString(R.string.any_episode)).apply { setOnClickListener { playAny() } })
        trailer?.let { id ->
            add(tvIconButton(R.drawable.tv_ic_video, getString(R.string.trailer)).apply {
                setOnClickListener {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=$id"))) }
                }
            })
        }
        // Everything a held OK offers on a card is in sight here: a TV's viewer isn't told to hold buttons.
        if (stremio != null) {
            if (watchedSome()) add(tvIconButton(R.drawable.tv_ic_close, getString(R.string.action_remove_continue)).apply { setOnClickListener { leaveContinue() } })
            if (watchedSome()) add(tvIconButton(R.drawable.tv_ic_drop, getString(R.string.hub_drop)).apply { setOnClickListener { leaveContinue(drop = true) } })
            add(tvIconButton(R.drawable.tv_ic_not_for_me, getString(R.string.not_for_me)).apply {
                setOnClickListener {
                    TvRowsSource.turnDown(this@TvDetailsActivity, channel)
                    com.fahadali.lumora.ui.common.Hud.show(this@TvDetailsActivity, getString(R.string.not_for_me_done, Titles.clean(channel.name)))
                }
            })
        }
        if (!buttons.isVisible) {
            buttons.isVisible = true
            for (i in 0 until buttons.childCount) Motion.riseIn(buttons.getChildAt(i), delay = 40L + i * 50L, distanceDp = 14f)
        }
        focusedIndex?.let { i -> buttons.getChildAt(i.coerceAtMost(buttons.childCount - 1))?.requestFocus() }
        buttons.isFocusable = false
    }

    /** It is in Continue watching: the film begun, or an episode of the show. */
    private fun watchedSome(): Boolean = movieProgress != null || progress.values.any { it.positionMs > 0 }

    private fun leaveContinue(drop: Boolean = false) {
        val p = movieProgress ?: progress.values.maxByOrNull { it.updatedAt } ?: return
        lifecycleScope.launch {
            try {
                val name = Titles.clean(channel.name)
                withContext(kotlinx.coroutines.NonCancellable) { if (drop) repo.drop(p, name) else repo.dismissContinueWatching(p) }
                com.fahadali.lumora.ui.common.Hud.show(this@TvDetailsActivity, if (drop) getString(R.string.hub_drop_done, name) else getString(R.string.removed_continue))
                refreshProgress()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                com.fahadali.lumora.ui.common.Hud.show(this@TvDetailsActivity, R.string.tv_r3src_remove_failed)
            }
        }
    }

    private suspend fun refreshProgress() {
        if (!::channel.isInitialized) return
        if (channel.kind == Kind.MOVIE) {
            movieProgress = repo.progressFor(channel.playlistId, channel.url)?.takeIf { it.positionMs > 0 }
        } else if (series != null) {
            progress = repo.progressFor(channel.playlistId, series!!.episodes.values.flatten().map { episodeUrl(it) })
            episodeAdapter.notifyItemRangeChanged(0, episodeAdapter.itemCount)
        }
        showButtons()
        followReturn()
    }

    /**
     * Back from the player: the rail follows the episode reached (autoplay may have gone on a few,
     * into the next season). Focus moves onto it only when it was in the rail; on the buttons it
     * stays put and only the rail moves under it. Once per return: the progress flow fires on
     * every save, and the first key press (or [RETURN_ANCHOR_MS]) ends it. A later save in that
     * window that changes the target (the player's last save landing after the page came back)
     * moves it once more.
     */
    private fun followReturn() {
        val r = returnAnchor ?: return
        if (SystemClock.uptimeMillis() > r.until) {
            returnAnchor = null
            return
        }
        val target = seriesTarget()?.first ?: return
        if (target == r.anchored) return
        r.anchored = target
        anchorTo(target, focusCard = currentFocus?.let { isInside(it, episodes) } == true)
    }

    private class ReturnAnchor(val until: Long) {
        var anchored: Episode? = null
    }

    // ── Playing ──

    /** Every way into the player goes through here: the page then follows the episode reached. */
    private fun launchPlayer(intent: Intent) {
        launchedPlayer = true
        startActivity(intent)
    }

    private fun sourceLabel(s: com.fahadali.lumora.data.stremio.StreamItem): String {
        val i = com.fahadali.lumora.data.stremio.StreamInfo.of(s)
        return (listOfNotNull(i.quality) + i.tags.take(2) + s.addonName).joinToString(" · ")
    }

    private fun playMovie() {
        val st = stremio
        val item = TvPlayerActivity.QueueItem(channel.name, if (st != null) metaLine() else channel.groupTitle, channel.url, channel.logo, channel.id)
        if (st == null) {
            launchPlayer(TvPlayerActivity.queueIntent(this, channel.playlistId, listOf(item), 0))
            return
        }
        val name = Titles.clean(channel.name)
        val look = TvSources.Look(name, metaLine(), metaInfo?.backdrop, metaInfo?.logo, channel.logo)
        val go: (com.fahadali.lumora.data.stremio.StreamItem) -> Unit = { s ->
            launchPlayer(TvPlayerActivity.queueIntent(this, channel.playlistId, listOf(item.copy(subtitle = sourceLabel(s))), 0, mapOf(item.url to s)))
        }
        val pick = { TvSources.show(this, look, st.first, st.second, channel.playlistId, item.url, go) }
        lifecycleScope.launch {
            if (repo.progressFor(channel.playlistId, item.url) == null) TvSources.play(this@TvDetailsActivity, look, st.first, st.second, channel.playlistId, item.url, go)
            else TvNav.resumeChoice(this@TvDetailsActivity, app.stremioFor(channel.playlistId).recall(item.url) != null,
                useLast = { launchPlayer(TvPlayerActivity.queueIntent(this@TvDetailsActivity, channel.playlistId, listOf(item), 0)) },
                pickAgain = pick)
        }
    }

    private fun metaLine(): String = listOfNotNull(metaInfo?.year, metaInfo?.runtime, metaInfo?.genres?.firstOrNull()).joinToString(" · ")

    /**
     * The whole show in watching order (specials only when that's where you are, [EpisodeOrder.whole]),
     * so autoplay carries on past a season finale; never what hasn't aired. At most [QUEUE_MAX]
     * around [ep]: queueIntent sends ~300 B an episode and a Binder transaction stops at 1 MB (a
     * 1000-episode anime would not start).
     */
    private fun showQueue(ep: Episode): List<Episode> {
        val all = series?.episodes
        val order = all?.let { s -> EpisodeOrder.whole(s, ep.season) { it.number } }?.takeIf { ep in it }
            ?: all?.get(ep.season) ?: currentEpisodes()
        val aired = EpisodeOrder.aired(order, ep) { it.airDate }
        if (aired.size <= QUEUE_MAX) return aired
        val at = aired.indexOf(ep).coerceAtLeast(0)
        val from = (at - QUEUE_BEHIND).coerceIn(0, aired.size - QUEUE_MAX)
        return aired.subList(from, from + QUEUE_MAX)
    }

    private fun playEpisode(ep: Episode) {
        // Not out yet: nothing to find sources for.
        if (AirDates.upcoming(ep.airDate)) {
            TvNotice.show(this, R.string.not_out_yet)
            return
        }
        playFrom(showQueue(ep), ep, shuffled = false)
    }

    /** One of its episodes by chance, and by chance again after it. */
    private fun playAny() {
        val eps = anyOf()
        playFrom(eps, eps.firstOrNull() ?: return, shuffled = true)
    }

    private fun anyOf(): List<Episode> = EpisodeOrder.any(series?.episodes?.values?.flatten().orEmpty(), { it.season }, { it.airDate })

    private fun playFrom(eps: List<Episode>, ep: Episode, shuffled: Boolean) {
        val queue = eps.map {
            TvPlayerActivity.QueueItem(
                title = getString(R.string.episode_n_title, it.number, it.title),
                // Each item names its own season (the queue crosses seasons now).
                subtitle = "${channel.name} · ${getString(R.string.season_n, it.season)}",
                url = episodeUrl(it),
                poster = it.image ?: channel.logo,
                detailsChannelId = channel.id,
            )
        }
        val at = eps.indexOf(ep).coerceAtLeast(0)
        if (stremio == null) {
            launchPlayer(TvPlayerActivity.queueIntent(this, channel.playlistId, queue, at, shuffled = shuffled))
            return
        }
        val look = TvSources.Look(
            Titles.clean(channel.name), getString(R.string.episode_short, ep.season, ep.number) + "  ·  " + ep.title,
            metaInfo?.backdrop, metaInfo?.logo, channel.logo,
        )
        val go: (com.fahadali.lumora.data.stremio.StreamItem) -> Unit = { s ->
            launchPlayer(TvPlayerActivity.queueIntent(this, channel.playlistId, queue, at, mapOf(queue[at].url to s), shuffled))
        }
        val epId = stremioVideoIds[ep.id].orEmpty()
        val pick = { TvSources.show(this, look, Stremio.TYPE_SERIES, epId, channel.playlistId, queue[at].url, go) }
        if (shuffled || progress[queue[at].url] == null) TvSources.play(this, look, Stremio.TYPE_SERIES, epId, channel.playlistId, queue[at].url, go)
        else TvNav.resumeChoice(this, app.stremioFor(channel.playlistId).recall(queue[at].url) != null,
            useLast = { launchPlayer(TvPlayerActivity.queueIntent(this, channel.playlistId, queue, at)) },
            pickAgain = pick)
    }

    private fun episodeMenu(ep: Episode) {
        val url = episodeUrl(ep)
        val on = watched.isWatched(url)
        val upcoming = AirDates.upcoming(ep.airDate)
        val items = buildList {
            if (!upcoming) add(TvMenu.Item(getString(R.string.play), R.drawable.tv_ic_play) { playEpisode(ep) })
            add(TvMenu.Item(getString(if (on) R.string.mark_unwatched else R.string.mark_watched), R.drawable.tv_ic_check) { watched.set(url, !on) })
            if (!on) add(TvMenu.Item(getString(R.string.mark_watched_up_to), R.drawable.tv_ic_check) {
                watched.setAll(currentEpisodes().takeWhile { it.id != ep.id }.map { episodeUrl(it) } + url, true)
            })
        }
        TvMenu.show(this, getString(R.string.episode_short, ep.season, ep.number), ep.title, items)
    }

    private var lastRepeat = 0L

    /** Held D-pad: a steady pace the lists can keep up with (remotes repeat very fast). */
    /** Hold Back: the map, from here too. */
    private val backHold = TvBackHold { TvMap.open(this) }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = com.fahadali.lumora.tv.TvSound.key(this, event) { keys(event) }

    private fun keys(event: KeyEvent): Boolean {
        if (backHold.key(event)) return true
        val c = event.keyCode
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (c == KeyEvent.KEYCODE_MENU && event.repeatCount == 0 && TvMap.open(this)) return true
            if (TvMap.isOpen(this)) return super.dispatchKeyEvent(event)
            TvMap.hint(this, c == KeyEvent.KEYCODE_DPAD_DOWN)
        }
        // The user steers now: the rail no longer follows the episode the player reached.
        if (event.action == KeyEvent.ACTION_DOWN) returnAnchor = null
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0 &&
            (c == KeyEvent.KEYCODE_DPAD_UP || c == KeyEvent.KEYCODE_DPAD_DOWN ||
                c == KeyEvent.KEYCODE_DPAD_LEFT || c == KeyEvent.KEYCODE_DPAD_RIGHT)
        ) {
            val now = SystemClock.uptimeMillis()
            if (now - lastRepeat < 95) return true
            lastRepeat = now
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_SEASON, selectedSeason)
    }

    /** Episode stills: 16:9 with progress and a watched tick; title and number below. */
    private inner class EpisodeAdapter : RecyclerView.Adapter<EpisodeAdapter.Holder>() {
        var items: List<Episode> = emptyList()

        inner class Holder(val root: LinearLayout, val frame: FrameLayout, val still: ImageView, val number: TextView,
                           val title: TextView, val progressBar: ProgressBar, val tick: ImageView, val date: TextView) : RecyclerView.ViewHolder(root) {
            var ep: Episode? = null
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val ctx = parent.context
            val frame = FrameLayout(ctx).apply {
                background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(TvColors.SURFACE) }
                clipToOutline = true
            }
            val number = tvText(22f, TvColors.TEXT3, bold = true).apply { gravity = Gravity.CENTER }
            val still = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            val bar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                progressDrawable = android.graphics.drawable.LayerDrawable(arrayOf(
                    GradientDrawable().apply { setColor(0x55FFFFFF) },
                    android.graphics.drawable.ClipDrawable(GradientDrawable().apply { setColor(accent()) }, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL),
                )).apply { setId(0, android.R.id.background); setId(1, android.R.id.progress) }
            }
            val tick = ImageView(ctx).apply { setImageResource(R.drawable.ic_watched_tick) }
            // Not out yet: its air date on the dimmed still.
            val date = tvTag("", 0xE60E0E0F.toInt(), TvColors.TEXT).apply { isVisible = false }
            frame.addView(number, FrameLayout.LayoutParams(-1, -1))
            frame.addView(still, FrameLayout.LayoutParams(-1, -1))
            frame.addView(bar, FrameLayout.LayoutParams(-1, dp(4), Gravity.BOTTOM))
            frame.addView(tick, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP or Gravity.END).apply { topMargin = dp(8); marginEnd = dp(8) })
            frame.addView(date, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { marginStart = dp(10); bottomMargin = dp(10) })
            val title = tvText(14f, TvColors.TEXT2, bold = true)
            // Its glow is drawn by what holds it.
            val root = TvHaloRow(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(frame, LinearLayout.LayoutParams(dp(272), dp(153)))
                addView(title, LinearLayout.LayoutParams(dp(272), -2).apply { topMargin = dp(12) })
                layoutParams = RecyclerView.LayoutParams(dp(272), -2).apply { marginEnd = dp(20) }
            }
            val h = Holder(root, frame, still, number, title, bar, tick, date)
            // The card (the still) is what focuses; the root forwards to it.
            TvFocus.card(frame, 16f, 1.06f) { has ->
                title.setTextColor(if (has) TvColors.TEXT else TvColors.TEXT2)
                if (has) h.ep?.let(::describeEpisode)
            }
            // playEpisode says "Not out yet" for an episode still to air.
            frame.setOnClickListener { h.ep?.let(::playEpisode) }
            frame.setOnLongClickListener { h.ep?.let(::episodeMenu); true }
            return h
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val ep = items[position]
            holder.ep = ep
            val url = episodeUrl(ep)
            holder.number.text = getString(R.string.episode_number, ep.number)
            holder.title.text = getString(R.string.episode_n_title, ep.number, ep.title)
            // A still still on its way for this holder's last episode must not land on this one.
            holder.still.dispose()
            holder.still.setImageDrawable(null)
            if (!ep.image.isNullOrBlank()) holder.still.load(ep.image) { crossfade(true) }
            val upcoming = AirDates.upcoming(ep.airDate)
            val done = watched.isWatched(url)
            val p = progress[url]?.takeIf { !done && it.durationMs > 0 }
            holder.tick.isVisible = done
            holder.still.alpha = when {
                upcoming -> 0.5f
                done -> 0.55f
                else -> 1f
            }
            val day = ep.airDate?.takeIf { upcoming }?.let(::dayText)
            holder.date.isVisible = day != null
            if (day != null) holder.date.text = day
            holder.progressBar.isVisible = p != null
            if (p != null) holder.progressBar.progress = (p.positionMs * 1000 / p.durationMs).toInt()
        }
    }

    companion object {
        /** The title page's empty top strip while it scrolls (dp). */
        private const val ASK_AGAIN_MS = 1_500L
        private const val TOP_CLIP_DP = 28
        /** Play at rest: a quiet translucent pill, white when focused (Nuvio), not a coloured slab. */
        private const val PLAY_REST = 0x40FFFFFF
        private const val STATE_SEASON = "season"
        private const val EXTRA_CHANNEL_ID = "channel_id"
        private const val EXTRA_PLAYLIST_ID = "playlist_id"
        private const val EXTRA_URL = "fallback_url"
        private const val EXTRA_SERIES_NAME = "fallback_series"
        private const val EXTRA_NAME = "fallback_name"
        private const val EXTRA_POSTER = "fallback_poster"

        /** Left edge of the page's content (hero text, headers, the rows' anchored cards). */
        private const val CONTENT_START_DP = 48
        private const val CAST_MAX = 24
        private const val CAST_NAMES_MAX = 12
        private const val SECTION_GAP_DP = 36
        /** A section in focus sits this far under the top of the screen. */
        private const val SECTION_TOP_DP = 40
        /** The artwork behind the sections under the hero (TvBackdrop.setDim). */
        private const val DIM_BELOW_HERO = 0.35f
        /** How long after coming back from the player the rail may still follow the episode reached. */
        private const val RETURN_ANCHOR_MS = 4_000L
        private const val QUEUE_MAX = 300
        /** Of [QUEUE_MAX], how many come before the chosen episode (Previous still works). */
        private const val QUEUE_BEHIND = 50
        private const val RELATED_LIMIT = 20
        private const val INFO_SEPARATOR = "   ·   "

        fun intent(context: Context, ch: ChannelEntity): Intent =
            Intent(context, TvDetailsActivity::class.java)
                .putExtra(EXTRA_CHANNEL_ID, ch.id)
                .putExtra(EXTRA_PLAYLIST_ID, ch.playlistId)
                .putExtra(EXTRA_URL, ch.url)
                .putExtra(EXTRA_NAME, ch.name)
                .putExtra(EXTRA_POSTER, ch.logo)

        /**
         * From a Continue-watching entry. An episode opens its show: the show's name (the subtitle
         * before " · ") and no poster (an episode's poster is its still, not the show's).
         */
        fun intent(context: Context, p: WatchProgressEntity): Intent {
            val key = Stremio.parseKey(p.url)
            val episode = if (key != null) key.first == Stremio.TYPE_SERIES else p.url.contains("/series/", ignoreCase = true)
            val show = p.subtitle?.substringBefore(" · ")?.trim()?.takeIf { it.isNotEmpty() }
            return Intent(context, TvDetailsActivity::class.java)
                .putExtra(EXTRA_CHANNEL_ID, p.detailsChannelId ?: -1)
                .putExtra(EXTRA_PLAYLIST_ID, p.playlistId.takeIf { it > 0 } ?: -1)
                .putExtra(EXTRA_URL, p.url)
                .putExtra(EXTRA_SERIES_NAME, if (episode) show else null)
                .putExtra(EXTRA_NAME, if (episode) show ?: p.title else p.title)
                .apply { if (!episode) putExtra(EXTRA_POSTER, p.poster) }
        }

        /**
         * A Stremio episode key cut to its show's: "stremio:series:tt1:2:3" -> "stremio:series:tt1",
         * "stremio:series:tmdb:1399:1:2" -> "stremio:series:tmdb:1399". Anything else as it is.
         */
        private fun titleKeyOf(url: String?): String? {
            url ?: return null
            val (type, id) = Stremio.parseKey(url) ?: return url
            if (type != Stremio.TYPE_SERIES) return url
            val show = if (id.startsWith("tt")) id.substringBefore(':') else Stremio.splitForImdb(id)?.first ?: id
            return Stremio.key(type, show)
        }

        private fun formatTime(ms: Long): String {
            val s = ms / 1000
            return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
            else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
        }
    }
}
