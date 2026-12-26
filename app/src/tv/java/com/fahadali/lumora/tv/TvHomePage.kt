package com.fahadali.lumora.tv

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.moods.Mood
import com.fahadali.lumora.data.moods.MoodEngine
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.data.taste.ForYouEngine
import com.fahadali.lumora.data.taste.PlaylistForYou
import com.fahadali.lumora.data.taste.Reason
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.home.RowTitles
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.PaletteStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

/**
 * The TV's Home, Movies, Series and Library (2026-12-22, the owner: "similar to our phone app in UI and features"): the
 * hero cards, the chips (Pick for me and the moods), and the rows, over the page's light.
 *
 * Going down into the rows slides the hero away, and the rows have the screen; coming up brings it back. The whole page is
 * moved (translation only, nothing is laid out again). The light is the title's in focus: the hero's, or the card's once
 * focus rests on it. Library has no hero and no chips.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TvHomePage(
    private val act: TvMainActivity,
    private val source: TvRowsSource,
    /** Movies' or Series' kind; null: Home. */
    private val kind: String?,
    private val library: Boolean = false,
) : TvPage, TvRowsView.Listener {

    private val root = FrameLayout(act).apply { clipChildren = false }
    override val view: View get() = root

    /** Everything that slides: the hero, the chips and the rows under them. */
    private val stage = FrameLayout(act).apply { clipChildren = false }
    private val rows = TvRowsView(act, act.lifecycleScope, this)
    private val hero = TvHeroCards(act, object : TvHeroCards.Listener {
        override fun onHeroLight(palette: ArtPalette?, backdrop: String?, poster: String?) = act.light(palette, backdrop, poster)
        override fun heroMayTurn() = act.currentPage === this@TvHomePage && !act.overlayOpen && !rows.hasFocus()
    })
    internal val titles: List<TvHeroCards.Item> get() = hero.titles
    private val chips = TvHaloRow(act)
    private val chipsScroll = object : HorizontalScrollView(act) {
        /** A chip the remote goes to stands in from the edges, with room for its light (the padding isn't counted by itself). */
        override fun computeScrollDeltaToGetChildRectOnScreen(rect: android.graphics.Rect): Int {
            val room = act.dp(TvHeroCards.PAGE_DP)
            return super.computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect(rect.left - room, rect.top, rect.right + room, rect.bottom))
        }
    }.apply {
        fadesWhole()
        isHorizontalScrollBarEnabled = false
        clipChildren = false
        clipToPadding = false
        isFocusable = false
        setPadding(act.dp(TvHeroCards.PAGE_DP), act.dp(5), act.dp(TvHeroCards.PAGE_DP), act.dp(5))
        addView(chips, ViewGroup.LayoutParams(-2, -2))
    }
    private val empty = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        isVisible = false
    }
    private val emptyTitle = act.tvText(28f).apply { typeface = TV_TITLE; gravity = Gravity.CENTER }
    private val emptyHint = act.tvText(17f, TvColors.TEXT2, lines = 3).apply { gravity = Gravity.CENTER }
    /** How far the first import is, once that is known. */
    private val emptyBar = com.fahadali.lumora.tv.player.TvProgressLine(act).apply { isVisible = false }
    private var importing: com.fahadali.lumora.data.ImportProgress.Step? = null
    private var settingUp = false

    private val hasHero get() = !library && !hero.isEmpty

    /** Whose hero titles are in ([PlaylistEntity.id]), also when there are none: until then focus waits, never on a row. */
    private var heroFor = 0L
    private var hasRows = false
    private var down = false
    private var lightJob: Job? = null
    private var pickJob: Job? = null
    private val mood = MutableStateFlow<Mood?>(null)
    private var profile: PlaylistEntity? = null

    init {
        root.addView(stage, FrameLayout.LayoutParams(-1, -1))
        val top = act.dp(TvTopBar.HEIGHT_DP)
        rows.contentStart = act.dp(TvHeroCards.PAGE_DP)
        rows.onContentChanged = { takeFocusIfWanted() }
        val h = act.resources.displayMetrics.heightPixels
        // As tall as the screen under the bar, wherever it starts: slid up, it fills it.
        stage.addView(rows, FrameLayout.LayoutParams(-1, h - top).apply { topMargin = top })
        if (!library) {
            stage.addView(hero, FrameLayout.LayoutParams(-1, act.dp(TvHeroCards.HEIGHT_DP)).apply { topMargin = top })
            stage.addView(chipsScroll, FrameLayout.LayoutParams(-1, act.dp(CHIPS_H_DP)).apply { topMargin = top + act.dp(TvHeroCards.HEIGHT_DP) })
        }
        empty.addView(emptyTitle)
        empty.addView(emptyHint, LinearLayout.LayoutParams(act.dp(560), -2).apply { topMargin = act.dp(12) })
        empty.addView(emptyBar, LinearLayout.LayoutParams(act.dp(420), act.dp(6)).apply { topMargin = act.dp(22) })
        root.addView(empty, FrameLayout.LayoutParams(-1, -1))

        root.viewTreeObserver.addOnGlobalFocusChangeListener(ViewTreeObserver.OnGlobalFocusChangeListener { old, new ->
            // Into the hero or out of it, also to the bar: its glow comes and goes.
            if ((old != null && isIn(old, hero)) || (new != null && isIn(new, hero))) hero.invalidate()
            if (new != null && act.currentPage === this) follow(new)
        })

        act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.STARTED) {
                act.active.filterNotNull().distinctUntilChanged { a, b -> a.id == b.id && a.updatedAt == b.updatedAt && a.lastError == b.lastError }.flatMapLatest { p ->
                    combine(rowsOf(p), act.refreshing) { list, busy -> Triple(p, list, p.id in busy) }
                        // Another profile: the last one's titles go at once. They stood there until the new rows were in, which a
                        // long playlist's take seconds for, so Stremio went on showing IPTV (the owner, 2026-12-26).
                        .onStart { if (profile != null && profile?.id != p.id) leave(p) }
                }.collect { (p, list, busy) -> show(p, list, busy) }
            }
        }
        act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.STARTED) {
                act.active.filterNotNull().map { it.id }.distinctUntilChanged().flatMapLatest { com.fahadali.lumora.data.ImportProgress.of(it) }
                    .collect { step -> importing = step; sayImport() }
            }
        }
        if (!library && kind == null) act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.STARTED) {
                TvUpdates.checkDaily(act)
                TvUpdates.state(act).map { s -> if (TvUpdates.waiting(s)) com.fahadali.lumora.ui.settings.updateVersion(s) else null }.distinctUntilChanged().collect { v ->
                    if (v == newer) return@collect
                    newer = v
                    // Never under the finger: with the focus among them they are dressed again the next time.
                    if (!chips.hasFocus()) profile?.let(::dressChips)
                }
            }
        }
        if (!library) act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.STARTED) {
                act.active.filterNotNull().distinctUntilChanged { a, b -> a.id == b.id && a.updatedAt == b.updatedAt && a.lastError == b.lastError }.flatMapLatest { p ->
                    (if (com.fahadali.lumora.data.ImportProgress.comingIn(p)) flowOf(emptyList<TvHeroCards.Item>()) else heroOf(p)).map { p.id to it }.onStart { if (heroFor != 0L && heroFor != p.id) { hero.submit(emptyList()); place(animate = false) } }
                }.collect { (id, items) ->
                    val first = heroFor != id
                    hero.submit(items)
                    heroFor = id
                    place(animate = false)
                    if (first) takeFocusIfWanted()
                }
            }
        }
    }

    private fun rowsOf(p: PlaylistEntity): Flow<List<TvRow>> {
        if (com.fahadali.lumora.data.ImportProgress.comingIn(p)) return flowOf(emptyList())
        val own = if (library) source.library(p) else source.page(p, kind)
        if (library || !p.isStremio) return own
        return combine(own, mood) { list, m -> if (m == null) list else listOf(moodRow(p, m)) + list }
    }

    /** What is being watched first, then the phone's own hero picks for this page. */
    private fun heroOf(p: PlaylistEntity): Flow<List<TvHeroCards.Item>> =
        combine(act.repo.observeContinueWatching(p.id), act.repo.heroPicks(p.id, kind)) { watching, picks ->
            val now = watching.firstOrNull { w -> kind == null || (kind == Kind.SERIES) == ResumeLabels.isSeries(w) }?.let(::resumeItem)
            val rest = picks.filter { it.url.isNotBlank() && it.url != now?.ch?.url }
                .map { TvHeroCards.Item("t:${it.url}", Titles.clean(it.name), it) }
            (listOfNotNull(now) + rest).take(HERO_MAX)
        }.distinctUntilChanged { a, b -> a.map { it.key to it.resume } == b.map { it.key to it.resume } }

    /** A resume point as a hero title: its film, or the show of its episode. */
    private fun resumeItem(p: WatchProgressEntity): TvHeroCards.Item? {
        val name = Titles.clean(ResumeLabels.of(act, p).title)
        val (type, id) = Stremio.parseKey(p.url) ?: return null
        val series = type == Stremio.TYPE_SERIES
        val ch = ChannelEntity(
            id = -1, playlistId = p.playlistId.takeIf { it > 0 } ?: return null, position = 0, name = name, groupTitle = "",
            logo = p.poster, url = Stremio.key(type, if (series) Stremio.showIdOf(id) else id), kind = if (series) Kind.SERIES else Kind.MOVIE,
        )
        return TvHeroCards.Item("r:${ch.url}", name, ch, p)
    }

    /** On the way to [p]: nothing of the profile before it is left on the page. */
    private fun leave(p: PlaylistEntity) {
        show(p, emptyList(), busy = false)
        emptyTitle.text = p.name
        emptyHint.setText(R.string.loading)
    }

    private fun show(p: PlaylistEntity, list: List<TvRow>, busy: Boolean) {
        if (profile?.id != p.id) {
            mood.value = null
            hero.toFirst()
            dressChips(p)
        }
        profile = p
        hasRows = list.isNotEmpty()
        rows.submit(list) { takeFocusIfWanted() }
        empty.isVisible = list.isEmpty()
        chipsScroll.isVisible = hasChips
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
        settingUp = busy && list.isEmpty()
        sayImport()
        if (list.isEmpty() && act.currentPage === this) act.light(null, null, null)
        place(animate = false)
    }

    /** What the import is doing, in the hint's place, and the bar under it. */
    private fun sayImport() {
        val step = importing.takeIf { settingUp }
        if (step != null) emptyHint.text = com.fahadali.lumora.data.ImportProgress.line(act, step)
        val far = step?.fraction
        emptyBar.isVisible = far != null
        if (far != null) {
            emptyBar.fillColor = TvLight.accent
            emptyBar.fraction = far
        }
    }

    // ── The hero and the rows share the screen ──

    /** Pick for me and the moods: only where there are films or series to pick from (not for a playlist of channels). */
    private val hasChips: Boolean get() = !library && hasRows && (hasHero || profile?.isStremio == true)

    /** How far the rows start below the bar with the hero up (px). */
    private fun heroRoom(): Int = when {
        library -> 0
        hasHero -> act.dp(TvHeroCards.HEIGHT_DP + CHIPS_H_DP)
        hasChips -> act.dp(CHIPS_H_DP)
        else -> 0
    }

    private fun follow(focused: View) {
        val inRows = isIn(focused, rows)
        if (!inRows && !isIn(focused, root)) return
        if (inRows != down) {
            down = inRows
            place(animate = true)
            if (down) hero.rest() else lightJob?.cancel()
        }
        if (!inRows && isIn(focused, stage)) hero.shine()
        hero.invalidate()
    }

    private fun place(animate: Boolean) {
        val room = heroRoom()
        rows.translationY = room.toFloat()
        hero.isVisible = hasHero
        // With the big card in already, what the page says stands under it, not across it.
        val under = if (hasHero) (hero.layoutParams as FrameLayout.LayoutParams).topMargin + act.dp(TvHeroCards.HEIGHT_DP) else 0
        if (empty.paddingTop != under) empty.setPadding(0, under, 0, 0)
        chipsScroll.isVisible = hasChips
        chipsScroll.translationY = if (hasHero) 0f else -act.dp(TvHeroCards.HEIGHT_DP).toFloat()
        val to = if (down) -room.toFloat() else 0f
        stage.animate().cancel()
        // What is slid away under the bar isn't drawn over it.
        val away = if (down) 0f else 1f
        if (!animate) {
            stage.translationY = to
            hero.alpha = away
            chipsScroll.alpha = away
            return
        }
        stage.animate().translationY(to).setDuration(SLIDE_MS).setInterpolator(Motion.EMPHASIZED).start()
        hero.animate().alpha(away).setDuration(if (down) 140 else SLIDE_MS).start()
        chipsScroll.animate().alpha(away).setDuration(if (down) 140 else SLIDE_MS).start()
    }

    private fun isIn(v: View, parent: View): Boolean {
        var p: View? = v
        while (p != null) {
            if (p === parent) return true
            p = p.parent as? View
        }
        return false
    }

    // ── Focus ──

    /** Since when the first row's cards have been waited for; 0: not waiting. */
    private var firstRowAsked = 0L

    /** Content came. On a slow TV it may not be laid out yet when this asks: again, a few times ([tries]), until it lands. */
    private fun takeFocusIfWanted(tries: Int = FOCUS_TRIES) {
        if (act.currentPage !== this || act.overlayOpen) return
        val waiting = act.wantsPageFocus || (!act.railHasFocus() && root.findFocus() == null)
        if (!waiting) firstRowAsked = 0L
        if (waiting) root.post {
            if (act.currentPage !== this) return@post
            // A row stands a moment before its cards do: on a slow TV the page opened on its second row. A row whose
            // cards take longer than this (they come from the network) is passed by, as before.
            val now = android.os.SystemClock.uptimeMillis()
            if (firstRowAsked == 0L) firstRowAsked = now
            rows.firstRowOnly = act.wantsPageFocus && tries > 0 && now - firstRowAsked < FIRST_ROW_MS
            val landed = focusDefault()
            rows.firstRowOnly = false
            if (landed) {
                firstRowAsked = 0L
                act.wantsPageFocus = false
            }
            else if (tries > 0 && act.wantsPageFocus) root.postDelayed({ takeFocusIfWanted(tries - 1) }, FOCUS_AGAIN_MS)
        }
    }

    override fun focusDefault(): Boolean = when {
        down -> rows.focusFirst()
        hasHero && hero.focusPlay() -> true
        !library && heroFor != act.active.value?.id -> false
        else -> hasRows && rows.focusFirst()
    }

    override fun onArrow(arrow: TvShellKeys.Arrow): Boolean {
        val f = root.findFocus() ?: return false
        return when {
            isIn(f, hero) -> {
                if (!hero.arrow(arrow)) when (arrow) {
                    TvShellKeys.Arrow.UP -> act.openRail()
                    TvShellKeys.Arrow.DOWN -> if (!focusChips()) rows.focusFirst()
                    else -> Unit
                }
                true
            }
            isIn(f, chipsScroll) -> {
                val i = chips.indexOfChild(f)
                val step = if (chips.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
                when (arrow) {
                    TvShellKeys.Arrow.UP -> if (!(hasHero && hero.focusPlay())) act.openRail()
                    TvShellKeys.Arrow.DOWN -> rows.focusFirst()
                    TvShellKeys.Arrow.LEFT -> chips.getChildAt(i - step)?.requestFocus()
                    TvShellKeys.Arrow.RIGHT -> chips.getChildAt(i + step)?.requestFocus()
                }
                true
            }
            arrow == TvShellKeys.Arrow.UP && !library && onTopRow(f) -> focusChips() || (hasHero && hero.focusPlay())
            else -> false
        }
    }

    private fun focusChips(): Boolean = chipsScroll.isVisible && chips.childCount > 0 && chips.getChildAt(0).requestFocus()

    /** Focus is on the first row that shows (the ones that loaded empty have no height). */
    private fun onTopRow(f: View): Boolean {
        val pos = rows.findContainingViewHolder(f)?.bindingAdapterPosition ?: return false
        return pos <= 0 || !rowsAbove(pos)
    }

    private fun rowsAbove(pos: Int): Boolean {
        val lm = rows.layoutManager as? LinearLayoutManager ?: return true
        return (0 until pos).any { i ->
            val v = lm.findViewByPosition(i)
            v == null || (v.isShown && v.height > 0)
        }
    }

    override fun onShown() {
        if (down) rows.lastFocused?.let { lightJob?.cancel() } else hero.shine()
        if (library) {
            act.light(null, null, null)
            if (!hasRows) act.backdrop.show(null)
        }
    }

    override fun onHidden() = hero.rest()

    /** Another profile: from the top. */
    fun scrollToTop() {
        rows.scrollToTop()
        hero.toFirst()
        if (down) {
            down = false
            place(animate = false)
        }
    }

    /** Back from the rows: up to the hero; from the hero, the bar. */
    override fun onBack(): Boolean {
        val f = rows.findFocus() ?: return false
        // Nothing above it to go to: the bar (on a playlist's Home, Back did nothing here).
        if ((library || !hasHero) && onTopRow(f)) return false
        toTop()
        return true
    }

    /** OK on the page's own tab: back to its top. */
    override fun onReselect(): Boolean {
        if (!hasRows) return false
        toTop()
        return true
    }

    private fun toTop() {
        rows.scrollToTop()
        // After the jump has been laid out (posted: never from inside a focus callback).
        rows.post { if (!(hasHero && hero.focusPlay()) && !rows.focusFirst()) act.wantsPageFocus = true }
    }

    // ── The rows ──

    override fun onCardFocused(card: TvCard) {
        lightJob?.cancel()
        val (url, poster) = when (card) {
            is TvCard.Title -> card.ch.url to card.ch.logo
            is TvCard.Resume -> card.p.url to card.p.poster
            // A channel has no colour of its own: Lumora's.
            is TvCard.Live -> return act.light(null, null, null)
            else -> return
        }
        lightJob = act.lifecycleScope.launch {
            // Only once focus rests: flying along a row doesn't repaint the page for every poster passed.
            delay(LIGHT_AFTER_MS)
            if (!LumoraPrefs.livingArt(act)) return@launch
            val key = PaletteStore.keyFor(url)
            val p = PaletteStore.cached(key) ?: PaletteStore.of(act, key, TitleArt.backdrop(url), poster)
            if (p != null && act.currentPage === this@TvHomePage && rows.hasFocus()) act.light(p, TitleArt.backdrop(url), poster)
        }
    }

    override fun onCardClicked(card: TvCard, view: View) = act.openCard(card)
    override fun onCardLongClicked(card: TvCard, view: View) = TvNav.menu(act, card)

    /** The cards around the focused one: their LOGOS only, bounded and decoded ahead. */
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

    /** What a poster widens into: its real backdrop, never the poster. */
    override fun wideArt(card: TvCard): String? {
        val ch = (card as? TvCard.Title)?.ch ?: return null
        TvMeta.cached(ch)?.wide?.let { return it }
        return if (Stremio.parseKey(ch.url) == null) null else TitleArt.backdrop(ch.url)
    }

    // ── Pick for me and the moods ──

    /** The chip that opens the streaming services. */
    private var servicesChip: View? = null

    /** A newer version that is out (Home only). */
    private var newer: String? = null

    private fun dressChips(p: PlaylistEntity) {
        chips.removeAllViews()
        // A newer Lumora comes first, until it is in.
        newer?.let { v -> chip(act.getString(R.string.tv_update_chip, v), R.drawable.tv_ic_refresh, null) { TvUpdates.open(act) } }
        chip(act.getString(R.string.pick_for_me), R.drawable.tv_ic_dice, null) { pickForMe(p) }
        // These rows exist (nobody found them in the phone's Settings either): gone once one service is on.
        val some = TvServices.any(act, p.id)
        fun services(label: String, icon: Int) {
            servicesChip = chip(label, icon, null) {
                TvServices.show(act, p.id) {
                    dressChips(p)
                    // Its own chip again, wherever it stands now.
                    servicesChip?.requestFocus() ?: focusChips()
                }
            }
        }
        servicesChip = null
        if (p.isStremio && !some) services(act.getString(R.string.tv_services_chip), R.drawable.tv_ic_add)
        // A playlist has no catalogs to pick a mood from.
        if (p.isStremio) Mood.entries.forEach { m ->
            chip(act.getString(m.label), m.glyph, m) { v ->
                val on = mood.value != m
                mood.value = if (on) m else null
                markChips()
                if (on) {
                    rows.scrollToTop()
                    v.postDelayed({ toMood(v) }, MOOD_DOWN_MS)
                }
            }
        }
        // Some are on: how many, and the way to the others, at the end. ("+ Streaming services" read as if none was.)
        if (p.isStremio && some) services(act.getString(R.string.tv_r3pp_dot_join, act.getString(R.string.services), TvServices.count(act, p.id).toString()), R.drawable.tv_ic_check)
        markChips()
    }

    /** Down to the mood's own row once its titles are in, if the focus is still on its chip. */
    private fun toMood(chip: View, tries: Int = MOOD_TRIES) {
        if (!chip.isFocused || rows.focusRow("mood") || tries == 0) return
        chip.postDelayed({ toMood(chip, tries - 1) }, MOOD_AGAIN_MS)
    }

    private fun chip(label: String, icon: Int, mood: Mood?, click: (View) -> Unit): View {
        val v = TextView(act).apply {
            text = label
            textSize = 15f
            typeface = TV_TITLE
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(act.dp(16), 0, act.dp(18), 0)
            val d = ContextCompat.getDrawable(act, icon)?.mutate()
            d?.setBounds(0, 0, act.dp(20), act.dp(20))
            setCompoundDrawablesRelative(d, null, null, null)
            compoundDrawablePadding = act.dp(8)
            tag = mood
        }
        TvFocus.pill(v)
        // At rest a mood's glyph has its own colour, as on the phone.
        val lit = v.onFocusChangeListener
        v.setOnFocusChangeListener { view, has ->
            lit?.onFocusChange(view, has)
            if (!has) rest(v)
            if (has) {
                val s = chipsScroll
                val edge = act.dp(TvHeroCards.PAGE_DP)
                if (v.right > s.scrollX + s.width - edge * 2) s.smoothScrollTo(v.right - s.width + edge * 2, 0)
                else if (v.left < s.scrollX) s.smoothScrollTo(v.left, 0)
            }
        }
        v.setOnClickListener(click)
        chips.addView(v, LinearLayout.LayoutParams(-2, act.dp(38)).apply { marginEnd = act.dp(10) })
        rest(v)
        return v
    }

    private fun rest(v: TextView) {
        if (v.isFocused) return
        val m = v.tag as? Mood ?: return
        v.compoundDrawableTintList = ColorStateList.valueOf(m.palette().page(true).accent)
    }

    /** The mood picked shows it: its own colour in its pill. */
    private fun markChips() {
        for (i in 0 until chips.childCount) {
            val v = chips.getChildAt(i)
            v.isSelected = v.tag != null && v.tag == mood.value
            v.foreground = if (!v.isSelected) null else android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = act.dp(19).toFloat()
                setStroke(act.dp(2), (v.tag as Mood).palette().page(true).accent)
            }
        }
    }

    private fun moodRow(p: PlaylistEntity, m: Mood) = TvRow(
        key = "mood", title = act.getString(R.string.lumora_mood_row_picks, act.getString(m.label)), style = TvStyle.POSTER, cards = emptyList(),
        loader = {
            val r = MoodEngine(act.app, p.id).titles(m, null, act.app.isMetered(), emptyList())
            if (r.failed) null else source.cards(p.id, r.items)
        },
        loadKey = "${p.id}:${p.updatedAt}:mood:${m.key}", owner = p.id,
    )

    /** Pick for me, asked for in words. */
    fun surprise(): Boolean {
        pickForMe(profile ?: return false)
        return true
    }

    private fun pickForMe(p: PlaylistEntity) {
        if (pickJob?.isActive == true) return
        pickJob = act.lifecycleScope.launch {
            val picks = try {
                if (p.isStremio) {
                    val found = ForYouEngine(act.app, p.id).picks(act.app.isMetered()).picks
                    val cards = source.cards(p.id, found.map { it.preview }).filterIsInstance<TvCard.Title>()
                    cards.zip(found) { c, f -> TvPickCard.Pick(c.ch, why(f.reason)) }
                } else PlaylistForYou.picks(act.app, p.id).map { TvPickCard.Pick(it, act.getString(R.string.pick_why_popular)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "pick for me", e)
                emptyList()
            }
            if (picks.isEmpty()) {
                // Too little watched to know: something from the top of the page.
                val any = hero.titles().shuffled().ifEmpty { return@launch }
                offer(any.map { TvPickCard.Pick(it, act.getString(R.string.pick_why_popular)) })
            } else offer(picks.shuffled())
        }
    }

    private fun offer(picks: List<TvPickCard.Pick>) = TvPickCard(act, picks) { if (!down) hero.shine() }.open()

    private fun why(r: Reason?): String = when (r) {
        is Reason.Seed -> act.getString(R.string.r1_home_because, r.name)
        is Reason.Person -> act.getString(R.string.pick_why_person, r.name)
        is Reason.Genre -> act.getString(R.string.pick_why_genre, RowTitles.midLine(r.genre, act.resources.configuration.locales[0]))
        null -> act.getString(R.string.pick_why_popular)
    }

    private companion object {
        const val CHIPS_H_DP = 48
        const val HERO_MAX = 9
        const val SLIDE_MS = 360L
        const val FOCUS_TRIES = 10
        const val FOCUS_AGAIN_MS = 150L
        const val FIRST_ROW_MS = 1_500L
        const val LIGHT_AFTER_MS = 240L
        const val MOOD_DOWN_MS = 60L
        const val MOOD_AGAIN_MS = 200L
        const val MOOD_TRIES = 30
    }
}
