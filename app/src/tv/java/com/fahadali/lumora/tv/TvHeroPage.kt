package com.fahadali.lumora.tv

import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * Hero + rows (Home, Movies, Series, Library): the focused title's artwork fills the screen behind,
 * its logo / name, meta and synopsis sit top-left, rows below.
 *
 * The hero follows focus at once from what the card already knows (name, rating, year, and for
 * Stremio titles the logo and backdrop at MetaHub's fixed addresses); the title's meta is read only
 * once focus rests on it, from the copy kept on disk when there is one. A title's first logo and
 * backdrop that actually show stay for it (CLAUDE.md "first good artwork wins"); a later url for
 * the same title is only tried when the earlier one fails. The neighbours warm their logos only.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TvHeroPage(
    private val act: TvMainActivity,
    private val rowsFor: (PlaylistEntity) -> Flow<List<TvRow>>,
    private val showHero: Boolean = true,
    /** The Library page: its empty state says how to fill it. */
    private val library: Boolean = false,
) : TvPage, TvRowsView.Listener {

    private val root = FrameLayout(act)
    override val view: View get() = root
    private val hero = TvHeroInfo(act)
    private val rows = TvRowsView(act, act.lifecycleScope, this)
    private val empty = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        isVisible = false
    }
    private val emptyTitle = act.tvText(26f, bold = true).apply { gravity = Gravity.CENTER }
    private val emptyHint = act.tvText(16f, TvColors.TEXT2, lines = 3).apply { gravity = Gravity.CENTER }
    private var heroJob: Job? = null
    private var hasRows = false

    /** The card the hero is showing: a late answer for another card is dropped. */
    private var heroKey: String? = null

    /** Continue-watching episodes' own synopses, by resume url (absent: not looked up yet). */
    private val overviews = HashMap<String, String?>()

    // The backdrop, per card. [artShown] sticks once a picture is actually up; [artQueue] holds the
    // candidates still to try in order (MetaHub's first, then the meta's own, the poster last).
    private class Art(val url: String, val wide: Boolean)
    private var artKey: String? = null
    private var artShown: Art? = null
    private val artQueue = ArrayList<Art>()
    private val artFailed = HashSet<String>()
    private var artTrying: String? = null

    init {
        val start = act.dp(TvMainActivity.CONTENT_START)
        val heroTop = act.dp(48)
        val rowsTop = if (showHero) (act.resources.displayMetrics.heightPixels * 0.49f).toInt() else act.dp(24)
        if (showHero) {
            root.addTopLeft(hero, act.dp(640), rowsTop - heroTop - act.dp(8), start, heroTop)
            hero.isLayoutBoundary = true
            // Two lines: with a clear logo on top, a third ran under the first row's title.
            hero.description.maxLines = 2
        }
        rows.contentStart = start
        rows.onContentChanged = { takeFocusIfWanted() }
        root.addView(rows, FrameLayout.LayoutParams(-1, -1).apply { topMargin = rowsTop })
        empty.addView(emptyTitle)
        empty.addView(emptyHint, LinearLayout.LayoutParams(act.dp(560), -2).apply { topMargin = act.dp(12) })
        root.addView(empty, FrameLayout.LayoutParams(-1, -1))

        act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.STARTED) {
                act.active.filterNotNull().flatMapLatest { p ->
                    combine(rowsFor(p), act.refreshing) { list, busy -> Triple(p, list, p.id in busy) }
                }.collect { (p, list, busy) ->
                    hasRows = list.isNotEmpty()
                    rows.submit(list) {
                        takeFocusIfWanted()
                        if (list.isNotEmpty()) firstRowsUp()
                    }
                    empty.isVisible = list.isEmpty()
                    emptyTitle.text = when {
                        busy -> act.getString(R.string.tv_setting_up, p.name)
                        library -> act.getString(R.string.tv_r1_pages_library_empty)
                        else -> act.getString(R.string.tv_nothing_here)
                    }
                    emptyHint.text = act.getString(when {
                        busy -> R.string.tv_setting_up_hint
                        library -> R.string.tv_r1_pages_library_empty_hint
                        else -> R.string.tv_nothing_here_hint
                    })
                    if (list.isEmpty()) {
                        heroJob?.cancel()
                        heroKey = null
                        hero.clear()
                        resetArt(null)
                        if (act.currentPage === this@TvHeroPage) act.backdrop.show(null)
                    } else if (showHero && rows.lastFocused == null) firstCard(list)?.let(::onCardFocused)
                }
            }
        }
    }

    /** Hands focus to the rows once they have a real card, if the page is waiting for it. */
    private fun takeFocusIfWanted() {
        if (act.currentPage !== this || act.overlayOpen) return
        val waiting = act.wantsPageFocus || (!act.railHasFocus() && rows.findFocus() == null)
        if (waiting) rows.post { if (focusDefault()) act.wantsPageFocus = false }
    }

    private fun firstCard(list: List<TvRow>): TvCard? = list.firstOrNull { it.cards.isNotEmpty() }?.cards?.firstOrNull()

    override fun focusDefault(): Boolean = rows.focusFirst()

    override fun onShown() {
        val shown = artShown
        // Whatever was being tried belonged to the screen as it was (another page took over since).
        artTrying = null
        when {
            shown != null -> act.backdrop.show(shown.url)
            artQueue.isNotEmpty() -> tryArt()
            else -> act.backdrop.show(null)
        }
    }

    fun scrollToTop() = rows.scrollToTop()

    /** Back from deep in the rows: to the top row first (Netflix); from the top row, the rail. */
    override fun onBack(): Boolean {
        val f = rows.findFocus() ?: return false
        val pos = rows.findContainingViewHolder(f)?.bindingAdapterPosition ?: return false
        if (pos <= 0 || !rowsAbove(pos)) return false
        rows.scrollToTop()
        // After the jump has been laid out (posted: never from inside a focus callback).
        rows.post { if (!rows.focusFirst()) act.wantsPageFocus = true }
        return true
    }

    /** OK on the page's own rail item: back to the top row's first card. */
    override fun onReselect(): Boolean {
        if (!hasRows) return false
        rows.scrollToTop()
        rows.post {
            val list = firstRowList()
            if (list == null) {
                rows.focusFirst()
                return@post
            }
            list.scrollToPosition(0)
            list.post {
                val first = list.layoutManager?.findViewByPosition(0)?.takeIf { it.isFocusable && it.isShown }
                if (first?.requestFocus() != true) rows.focusFirst()
            }
        }
        return true
    }

    /** A row above [pos] that can be seen: off screen (scrolled past) or shown with a height. */
    private fun rowsAbove(pos: Int): Boolean {
        val lm = rows.layoutManager as? LinearLayoutManager ?: return true
        return (0 until pos).any { i ->
            val v = lm.findViewByPosition(i)
            v == null || (v.isShown && v.height > 0)
        }
    }

    /** The cards list of the first row that shows (rows that loaded empty have no height). */
    private fun firstRowList(): RecyclerView? {
        val lm = rows.layoutManager as? LinearLayoutManager ?: return null
        val first = lm.findFirstVisibleItemPosition().takeIf { it >= 0 } ?: return null
        for (pos in first..lm.findLastVisibleItemPosition()) {
            val row = lm.findViewByPosition(pos) ?: continue
            if (!row.isShown || row.height == 0) continue
            innerList(row)?.let { return it }
        }
        return null
    }

    private fun innerList(v: View): RecyclerView? {
        if (v is RecyclerView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) innerList(v.getChildAt(i))?.let { return it }
        return null
    }

    override fun onCardFocused(card: TvCard) {
        heroJob?.cancel()
        when (card) {
            is TvCard.Title -> focusTitle(card)
            is TvCard.Live -> {
                heroKey = card.key
                hero.bind(card.key, card.ch.name, card.ch.groupTitle.takeIf { it.isNotBlank() }, null)
            }
            is TvCard.Resume -> focusResume(card)
            // Loading stand-ins, and tiles that aren't a title (a See all end tile).
            else -> Unit
        }
        // Tonight's cards say what fits before bed and when it ends (after the bind: same key).
        TvTonight.callout(card.key)?.let(hero::setCallout)
    }

    private fun focusTitle(card: TvCard.Title) {
        val ch = card.ch
        val key = card.key
        heroKey = key
        val name = Titles.clean(ch.name)
        val quick = TvMeta.quick(ch)
        val cached = TvMeta.cached(ch)
        // The fixed-address logo first whenever there is one, so a title shows the same logo every
        // time (the meta's own is the fallback, for a MetaHub 404).
        hero.bind(key, name, null, (cached ?: quick).withLogo(quick.logo), ch.rating)
        hero.offerLogo(key, cached?.logo)
        resetArt(key)
        offerArt(key, listOfNotNull(quick.wide?.let { Art(it, wide = true) }))
        if (cached != null) {
            offerArt(key, artOf(cached))
            return
        }
        // The meta only once focus rests here (not for every poster flown past).
        heroJob = act.lifecycleScope.launch {
            delay(META_AFTER_MS)
            val info = TvMeta.of(act, ch)
            if (heroKey != key) return@launch
            if (info == null) {
                // No meta: the poster, washed into a backdrop (never the last title's picture).
                offerArt(key, listOfNotNull(ch.logo?.takeIf { it.isNotBlank() }?.let { Art(it, wide = false) }))
                return@launch
            }
            hero.bind(key, name, null, info.withLogo(quick.logo), ch.rating)
            hero.offerLogo(key, info.logo)
            offerArt(key, artOf(info))
        }
    }

    /**
     * Continue watching: the show's name, "S1 · E3 · 23 min left" (ResumeLabels, as on the cards),
     * a progress bar, and for an episode its own synopsis.
     */
    private fun focusResume(card: TvCard.Resume) {
        val p = card.p
        val key = card.key
        heroKey = key
        val look = ResumeLabels.of(act, p)
        val name = Titles.clean(look.title)
        val episode = ResumeLabels.episode(p) != null
        val logo = TitleArt.logo(p.url)
        val stremioTitle = resumeTitle(p, name)
        val cached = stremioTitle?.let { TvMeta.cached(it) }
        val overviewKnown = !episode || overviews.containsKey(p.url)
        val now = cached?.let { resumeInfo(it, overviews[p.url], episode, describe = overviewKnown) }
        hero.bind(key, name, look.line, (now ?: blankInfo()).withLogo(logo), null, look.progress)
        hero.offerLogo(key, cached?.logo)
        resetArt(key)
        offerArt(key, listOfNotNull(TitleArt.backdrop(p.url)?.let { Art(it, wide = true) }))
        if (cached != null) offerArt(key, artOf(cached))
        if (cached != null && overviewKnown) return
        heroJob = act.lifecycleScope.launch {
            delay(META_AFTER_MS)
            val ch = p.detailsChannelId?.let { act.app.repository.getChannel(it) } ?: stremioTitle
            val info = ch?.let { TvMeta.of(act, it) }
            if (heroKey != key) return@launch
            if (ch == null || info == null) {
                offerArt(key, listOfNotNull(p.poster?.takeIf { it.isNotBlank() }?.let { Art(it, wide = false) }))
                return@launch
            }
            val overview = if (episode) episodeOverview(p, ch) else null
            if (heroKey != key) return@launch
            hero.bind(key, name, look.line, resumeInfo(info, overview, episode, describe = true).withLogo(logo), null, look.progress)
            hero.offerLogo(key, info.logo)
            offerArt(key, artOf(info))
        }
    }

    /**
     * The hero's info for a resume card: the episode's own synopsis ([overview]; else the show's),
     * and a short meta line (the "S1 · E3 · 23 min left" goes after it). [describe] false: the
     * synopsis isn't known yet (left empty rather than swapping from the show's to the episode's).
     */
    private fun resumeInfo(info: TvMeta.Info, overview: String?, episode: Boolean, describe: Boolean) = info.copy(
        description = if (!describe) null else if (episode) overview ?: info.description else info.description,
        runtime = null, seasons = null, genres = info.genres.take(1),
    )

    private fun blankInfo() = TvMeta.Info(
        backdrop = null, logo = null, description = null, year = null, rating = null,
        genres = emptyList(), runtime = null, seasons = null,
    )

    private fun TvMeta.Info.withLogo(first: String?): TvMeta.Info = if (first.isNullOrBlank()) this else copy(logo = first)

    /**
     * An episode's own synopsis: Stremio from the show's meta (the copy kept, the one the hero just
     * read), Xtream from the series info the hero just fetched. Remembered only when the source
     * answered (a failed look-up is asked again next time).
     */
    private suspend fun episodeOverview(p: WatchProgressEntity, show: ChannelEntity): String? {
        val key = Stremio.parseKey(p.url)
        if (key == null) {
            val plot = TvMeta.episodePlot(show, p.url)
            if (plot != null) overviews[p.url] = plot
            return plot
        }
        val (type, videoId) = key
        if (type != Stremio.TYPE_SERIES) return null
        val (_, seriesId) = Stremio.parseKey(show.url) ?: return null
        val meta = try {
            act.app.stremioFor(show.playlistId).meta(Stremio.TYPE_SERIES, seriesId, saved = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return null
        val overview = meta.videos.firstOrNull { it.id == videoId }?.overview?.takeIf { it.isNotBlank() }
        overviews[p.url] = overview
        return overview
    }

    /** A Stremio resume point without a catalogue row: its movie, or the series of an episode. */
    private fun resumeTitle(p: WatchProgressEntity, name: String): ChannelEntity? {
        val (type, id) = Stremio.parseKey(p.url) ?: return null
        val series = type == Stremio.TYPE_SERIES
        // The title part of an episode id: "tt0944947:1:3" -> "tt0944947", "tmdb:1399:1:2" ->
        // "tmdb:1399" (cutting at the first ':' left "tmdb", and its meta was "Cannot GET").
        val base = if (series) Stremio.splitForImdb(id)?.first ?: id.substringBefore(':') else id
        return ChannelEntity(
            id = -1, playlistId = p.playlistId.takeIf { it > 0 } ?: return null, position = 0, name = name, groupTitle = "",
            logo = p.poster, url = Stremio.key(type, base), kind = if (series) Kind.SERIES else Kind.MOVIE,
        )
    }

    // ── Backdrop: on rest, first good picture wins ──

    private fun artOf(info: TvMeta.Info): List<Art> = listOfNotNull(
        info.wide?.let { Art(it, wide = true) },
        info.backdrop?.takeIf { it != info.wide }?.let { Art(it, wide = false) },
    )

    /** A new card (or none): its own pictures from now on. The same card keeps what it has. */
    private fun resetArt(key: String?) {
        if (key != null && key == artKey) return
        artKey = key
        artShown = null
        artQueue.clear()
        artFailed.clear()
        artTrying = null
        root.removeCallbacks(applyArt)
    }

    private fun offerArt(key: String, art: List<Art>) {
        if (key != artKey || artShown != null) return
        var added = false
        art.forEach { a ->
            if (a.url.isNotBlank() && a.url !in artFailed && artQueue.none { it.url == a.url }) {
                artQueue += a
                added = true
            }
        }
        if (!added) return
        // The artwork changes only once focus rests on a title: flying across a row used to
        // crossfade the whole screen for every poster passed (heavy on TV GPUs).
        root.removeCallbacks(applyArt)
        root.postDelayed(applyArt, ART_AFTER_MS)
    }

    private val applyArt = Runnable { tryArt() }

    private fun tryArt() {
        if (act.currentPage !== this) return
        val key = artKey ?: return
        if (artShown != null) return
        val next = artQueue.firstOrNull() ?: return
        if (artTrying == next.url) return
        artTrying = next.url
        act.backdrop.show(next.url) { ok ->
            if (artKey != key || artTrying != next.url) return@show
            artTrying = null
            if (ok) {
                artShown = next
                artQueue.clear()
                heroArtShown()
            } else {
                // A 404 (no MetaHub backdrop for this title): the next candidate.
                artFailed += next.url
                artQueue.remove(next)
                tryArt()
            }
        }
    }

    override fun onCardClicked(card: TvCard, view: View) = act.openCard(card)
    override fun onCardLongClicked(card: TvCard, view: View) = TvNav.menu(act, card)

    /**
     * The cards around the focused one: their LOGOS only, bounded and decoded ahead (so the hero has
     * the logo with the text). No metas (a talk show's is megabytes), no backdrops (CLAUDE.md), and
     * no IPTV calls: an IPTV title's info is fetched once focus rests on it.
     */
    override fun onNeighbours(cards: List<TvCard>) {
        cards.forEach { c ->
            val url = when (c) {
                is TvCard.Title -> c.ch.url
                is TvCard.Resume -> c.p.url
                else -> null
            } ?: return@forEach
            ArtPrefetch.logo(act, TitleArt.logo(url))
        }
    }

    /**
     * What a poster widens into: the backdrop its hero is showing (the same picture), else its real
     * backdrop: the info's, else MetaHub's for a Stremio title. An IPTV title without one: null.
     * Never the poster.
     */
    override fun wideArt(card: TvCard): String? {
        val ch = (card as? TvCard.Title)?.ch ?: return null
        artShown?.takeIf { artKey == card.key && it.wide }?.let { return it.url }
        val failed = if (artKey == card.key) artFailed else emptySet()
        TvMeta.cached(ch)?.wide?.takeIf { it !in failed }?.let { return it }
        if (Stremio.parseKey(ch.url) == null) return null
        return TitleArt.backdrop(ch.url)?.takeIf { it !in failed }
    }

    // ── Start-up marks (debug builds: adb logcat -s Lumora-Perf) ──

    private fun firstRowsUp() {
        if (rowsMarked) return
        rowsMarked = true
        PerfLog.log("tv start: first rows submitted +${sinceStart()}ms")
        watchFirstPoster()
    }

    /** Logs the first frame that draws a picture in the rows (debug builds only). */
    private fun watchFirstPoster() {
        if (!com.fahadali.lumora.BuildConfig.DEBUG || posterMarked) return
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!posterMarked && rows.isShown && drawsPicture(rows)) {
                    posterMarked = true
                    PerfLog.log("tv start: first poster drawn +${sinceStart()}ms")
                }
                if (posterMarked) rows.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                return true
            }
        }
        rows.viewTreeObserver.addOnPreDrawListener(listener)
    }

    private fun drawsPicture(v: View): Boolean {
        if (v.visibility != View.VISIBLE) return false
        if (v is ImageView) {
            val d = v.drawable ?: return false
            return d !is android.graphics.drawable.VectorDrawable && d !is android.graphics.drawable.ColorDrawable && d.intrinsicWidth > 0
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) if (drawsPicture(v.getChildAt(i))) return true
        return false
    }

    private fun heroArtShown() {
        if (artMarked) return
        artMarked = true
        PerfLog.log("tv start: hero backdrop shown +${sinceStart()}ms")
        // Start-up is done when the first hero picture is up (Android vitals / am start -W).
        try {
            act.reportFullyDrawn()
        } catch (_: Exception) {
        }
    }

    private companion object {
        /** Focus rests this long before the meta is read. */
        const val META_AFTER_MS = 150L
        /** ...and this long before the backdrop changes. */
        const val ART_AFTER_MS = 120L

        // Once per process: the first start is the one that is measured.
        var rowsMarked = false
        var posterMarked = false
        var artMarked = false

        /** Since the process started (Process.getStartUptimeMillis is "zero"). */
        fun sinceStart(): Long = SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()
    }
}
