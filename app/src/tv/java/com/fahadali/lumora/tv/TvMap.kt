package com.fahadali.lumora.tv

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.tv.TvMapRules.Deeper
import com.fahadali.lumora.tv.TvMapRules.Place
import com.fahadali.lumora.tv.TvMapRules.Press
import com.fahadali.lumora.tv.TvMapRules.Spot
import com.fahadali.lumora.ui.common.Motion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The map (2026-12-23, the owner: "every other app just annoys me with switching stuff ... make the switching easier and
 * in less steps"). Hold Back on any page: it shrinks to the middle, and the rest of Lumora lies around it the way the
 * arrows of the remote do. An arrow is a place: one press and its card grows into the page. The same arrow again goes
 * deeper (genres, channel groups, the microphone). Back: exactly where you were, nothing moved.
 *
 * What goes where, and what a press does: [TvMapRules]. The page itself is only scaled (never drawn again or captured);
 * the cards lie on a [TvOverlay], which keeps the page's focus for the way back.
 */
class TvMap private constructor(private val act: ComponentActivity) {
    private val content = act.findViewById<ViewGroup>(android.R.id.content)
    private val page: View = content.getChildAt(0)
    private val places = TvMapRules.places(kinds.first, kinds.second, kinds.third)
    private val cards = HashMap<Spot, Card>()
    private var lit: Spot? = null
    private var leaving = false
    private var sheet: Sheet? = null
    private var artJob: Job? = null
    private var glowAnim: ValueAnimator? = null

    private class Card(val spot: Spot, val view: FrameLayout, val art: ImageView, val shade: View, val words: View, val rim: GradientDrawable)

    private val root = object : FrameLayout(act) {
        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            TvHalo.draw(canvas, child)
            return super.drawChild(canvas, child, drawingTime)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
            sheet?.let { s -> return s.key(event) || super.dispatchKeyEvent(event) }
            val spot = TvMapRules.spot(event.keyCode) ?: return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !leaving) press(spot)
            return true
        }
    }.apply {
        // Places stay with their arrows, whatever way the language reads.
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        clipChildren = false
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        isClickable = true
        contentDescription = act.getString(R.string.tv_map_said)
    }
    private val overlay = TvOverlay(act, root)

    private val w = act.resources.displayMetrics.widthPixels
    private val h = act.resources.displayMetrics.heightPixels
    private val before = content.background
    private val leave = Runnable { lit?.let(::go) }

    private fun show() {
        overlay.onBack = { if (sheet != null) closeSheet() else back() }
        overlay.open()
        content.background = TvLit(TvLight::deep)
        val r = act.dp(28) / SCALE
        page.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, r)
        }
        page.clipToOutline = true
        page.animate().cancel()
        page.animate().scaleX(SCALE).scaleY(SCALE).setDuration(OPEN_MS).setInterpolator(Motion.EMPHASIZED).start()
        root.addView(middle(), FrameLayout.LayoutParams((w * SCALE).toInt(), (h * SCALE).toInt(), Gravity.CENTER))
        places.forEach { (spot, place) -> if (spot != Spot.MIDDLE) card(spot, place) }
        root.addView(foot, FrameLayout.LayoutParams(-2, act.dp(28), Gravity.BOTTOM or Gravity.LEFT).apply { leftMargin = act.dp(EDGE_DP + 8); bottomMargin = act.dp(EDGE_DP + 4) })
        foot.alpha = 0f
        foot.animate().alpha(1f).setStartDelay(160).setDuration(200).start()
        root.requestFocus()
        dress()
    }

    /** How to leave it. */
    private val foot = act.tvText(14f, TvColors.TEXT2).apply {
        setText(R.string.tv_map_close)
        gravity = Gravity.CENTER_VERTICAL
    }

    // ── What is on it ──

    /** Over the page in the middle: a little darker, and what OK does. */
    private fun middle(): View = FrameLayout(act).apply {
        val place = places.getValue(Spot.MIDDLE)
        background = GradientDrawable().apply { cornerRadius = act.dp(28).toFloat(); setColor(0x8C000000.toInt()) }
        val pill = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(12), 0, act.dp(22), 0)
            background = TvLit(TvLight::sheet).apply { cornerRadius = act.dp(26).toFloat() }
            addView(keycap("OK"), LinearLayout.LayoutParams(act.dp(40), act.dp(28)))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(act.tvText(17f).apply { typeface = TV_TITLE; setText(R.string.nav_home) })
                deeperLine(place.deeper)?.let { addView(it) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(12) })
        }
        addView(pill, FrameLayout.LayoutParams(-2, act.dp(52), Gravity.CENTER))
        alpha = 0f
        animate().alpha(1f).setStartDelay(90).setDuration(200).start()
        TvHalo.attach(this, act.dp(28).toFloat(), act.dp(22).toFloat())
        cards[Spot.MIDDLE] = Card(Spot.MIDDLE, this, ImageView(act), View(act), pill, GradientDrawable().apply { cornerRadius = act.dp(28).toFloat() }.also { foreground = it })
    }

    /** The key of the remote that goes there, as a key. */
    private fun keycap(sign: String) = act.tvText(if (sign == "OK") 14f else 17f).apply {
        text = sign
        typeface = TV_TITLE
        gravity = Gravity.CENTER
        setTextColor(TvLight.onAccent)
        background = TvLit(TvLight::accent).apply { cornerRadius = act.dp(14).toFloat() }
        TvLight.follow(this) { setTextColor(TvLight.onAccent) }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun icon(res: Int) = ImageView(act).apply {
        setImageResource(res)
        imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT)
    }

    private fun deeperLine(d: Deeper?): TextView? {
        val what = when (d ?: return null) {
            Deeper.VOICE -> R.string.tv_map_again_voice
            Deeper.GENRES -> if (kinds.third) R.string.tv_map_again_categories else R.string.tv_map_again_genres
            Deeper.GROUPS -> R.string.tv_map_again_groups
            Deeper.LIBRARY -> R.string.tv_map_again_library
        }
        return act.tvText(13f, TvColors.TEXT2).apply { setText(what) }
    }

    private fun card(spot: Spot, place: Place) {
        val (name, glyph) = when (place.nav) {
            TvMainActivity.NAV_SEARCH -> R.string.search to R.drawable.ic_lumora_tab_search_filled
            TvMainActivity.NAV_MOVIES -> R.string.tv_movies to R.drawable.ic_lumora_tab_movie_filled
            TvMainActivity.NAV_SERIES -> R.string.tv_series to R.drawable.ic_lumora_tab_series_filled
            TvMainActivity.NAV_LIVE -> R.string.tv_live_title to R.drawable.ic_lumora_tab_live_filled
            else -> R.string.library to R.drawable.ic_lumora_tab_library_filled
        }
        val radius = act.dp(28).toFloat()
        val art = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val shade = View(act).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xE6000000.toInt(), 0x59000000))
            isVisible = false
        }
        val words = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val sign = when (spot) { Spot.UP -> "▲"; Spot.DOWN -> "▼"; Spot.LEFT -> "◀"; else -> "▶" } + "\uFE0E"
            addView(keycap(sign), LinearLayout.LayoutParams(act.dp(28), act.dp(28)).apply { marginEnd = act.dp(12) })
            addView(icon(glyph), LinearLayout.LayoutParams(act.dp(28), act.dp(28)))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(act.tvText(20f).apply { typeface = TV_TITLE; setText(name) })
                deeperLine(place.deeper)?.let { addView(it, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(3) }) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(12) })
        }
        val rim = GradientDrawable().apply { cornerRadius = radius }
        val v = FrameLayout(act).apply {
            background = TvLit(TvLight::card).apply { cornerRadius = radius }
            clipToOutline = true
            foreground = rim
            contentDescription = act.getString(name)
            addView(art, FrameLayout.LayoutParams(-1, -1))
            addView(shade, FrameLayout.LayoutParams(-1, -1))
            addView(words, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        TvHalo.attach(v, radius, act.dp(22).toFloat())
        val side = spot == Spot.LEFT || spot == Spot.RIGHT
        val lp = if (side) FrameLayout.LayoutParams(act.dp(SIDE_W_DP), act.dp(SIDE_H_DP), Gravity.CENTER_VERTICAL or if (spot == Spot.LEFT) Gravity.LEFT else Gravity.RIGHT)
        else FrameLayout.LayoutParams(act.dp(END_W_DP), act.dp(END_H_DP), Gravity.CENTER_HORIZONTAL or if (spot == Spot.UP) Gravity.TOP else Gravity.BOTTOM)
        lp.setMargins(act.dp(EDGE_DP), act.dp(EDGE_DP), act.dp(EDGE_DP), act.dp(EDGE_DP))
        root.addView(v, lp)
        // From where it lies: off the screen that way.
        val (dx, dy) = away(spot)
        v.fadesWhole()
        v.alpha = 0f
        v.translationX = dx * act.dp(90)
        v.translationY = dy * act.dp(90)
        v.animate().alpha(1f).translationX(0f).translationY(0f).setStartDelay(40).setDuration(OPEN_MS).setInterpolator(Motion.EMPHASIZED).start()
        cards[spot] = Card(spot, v, art, shade, words, rim)
    }

    private fun away(spot: Spot): Pair<Float, Float> = when (spot) {
        Spot.UP -> 0f to -1f
        Spot.DOWN -> 0f to 1f
        Spot.LEFT -> -1f to 0f
        Spot.RIGHT -> 1f to 0f
        Spot.MIDDLE -> 0f to 0f
    }

    /** The cards' pictures: what each page opens on. They come when they come; nothing waits. */
    private fun dress() {
        artJob = act.lifecycleScope.launch {
            try {
                val p = profile() ?: return@launch
                val repo = act.app.repository
                if (places[Spot.LEFT]?.nav == TvMainActivity.NAV_MOVIES) cards[Spot.LEFT]?.let { picture(it, TvArt.backdropSmall(repo.heroPicks(p.id, Kind.MOVIE).first().firstOrNull()?.url)) }
                if (places[Spot.RIGHT]?.nav == TvMainActivity.NAV_SERIES) cards[Spot.RIGHT]?.let { picture(it, TvArt.backdropSmall(repo.heroPicks(p.id, Kind.SERIES).first().firstOrNull()?.url)) }
                if (places[Spot.DOWN]?.nav == TvMainActivity.NAV_LIBRARY) cards[Spot.DOWN]?.let { picture(it, TvArt.backdropSmall(repo.observeContinueWatching(p.id).first().firstOrNull()?.url)) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Plain cards, then.
            }
        }
    }

    private fun picture(card: Card, url: String?) {
        if (url.isNullOrBlank()) return
        card.art.load(url) {
            crossfade(true)
            listener(onSuccess = { _, _ -> card.shade.isVisible = true })
        }
    }

    private suspend fun profile(): PlaylistEntity? = act.app.repository.getPlaylist(act.app.settings.activePlaylistId)

    // ── A press ──

    private fun press(key: Spot) {
        when (val p = TvMapRules.press(places, lit, key)) {
            Press.Nothing -> Unit
            is Press.Head -> {
                light(p.to)
                root.removeCallbacks(leave)
                root.postDelayed(leave, TvMapRules.DWELL_MS)
            }
            is Press.Go -> go(p.to)
            is Press.Deep -> {
                root.removeCallbacks(leave)
                deeper(p.into)
            }
        }
    }

    /** [spot] glows and leans in; the one before goes back. */
    private fun light(spot: Spot?) {
        val was = lit
        lit = spot
        glowAnim?.cancel()
        cards.values.forEach { c ->
            val on = c.spot == spot
            c.rim.setStroke(act.dp(2.5f), if (on) TvLight.accent else 0)
            if (!on) TvHalo.light(c.view, 0f)
            if (c.spot == Spot.MIDDLE) return@forEach
            val k = if (on) LEAN else 1f
            if (on || c.spot == was) c.view.animate().scaleX(k).scaleY(k).setStartDelay(0).setDuration(if (on) TvMapRules.DWELL_MS else 160).setInterpolator(Motion.DECELERATE).start()
        }
        val c = cards[spot] ?: return
        glowAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 140
            addUpdateListener { TvHalo.light(c.view, it.animatedValue as Float) }
            start()
        }
        root.announceForAccessibility(c.view.contentDescription)
    }

    // ── Leaving ──

    /** Back: the page grows to where it was, the cards leave the way they came. */
    private fun back() {
        if (leaving) return
        leaving = true
        root.removeCallbacks(leave)
        artJob?.cancel()
        overlay.close { done ->
            cards.values.forEach { c ->
                val (dx, dy) = away(c.spot)
                foot.animate().alpha(0f).setStartDelay(0).setDuration(120).start()
                c.view.animate().alpha(0f).translationX(dx * act.dp(90)).translationY(dy * act.dp(90)).setStartDelay(0).setDuration(200).start()
            }
            page.animate().scaleX(1f).scaleY(1f).setDuration(CLOSE_MS).setInterpolator(Motion.EMPHASIZED).withEndAction {
                restore()
                done()
            }.start()
        }
        current = null
    }

    /** The page as it was before the map. */
    private fun restore() {
        page.animate().cancel()
        page.scaleX = 1f
        page.scaleY = 1f
        page.alpha = 1f
        page.translationX = 0f
        page.translationY = 0f
        page.clipToOutline = false
        page.outlineProvider = ViewOutlineProvider.BACKGROUND
        content.background = before
    }

    /** To [spot]: its card grows into the screen while the map slides the other way, then its page is there. */
    private fun go(spot: Spot) {
        val nav = places[spot]?.nav ?: return
        leaving = true
        root.removeCallbacks(leave)
        light(spot)
        if (spot == Spot.MIDDLE) return arrive { it.go(nav) }
        grow(spot) { arrive { it.go(nav) } }
    }

    private fun grow(spot: Spot, then: () -> Unit) {
        val card = cards[spot] ?: return then()
        glowAnim?.cancel()
        TvHalo.light(card.view, 0f)
        card.rim.setStroke(0, 0)
        val (dx, dy) = away(spot)
        val k = maxOf(w / card.view.width.toFloat(), h / card.view.height.toFloat()) * 1.04f
        card.view.bringToFront()
        card.words.animate().alpha(0f).setDuration(120).start()
        card.view.animate().scaleX(k).scaleY(k)
            .translationX(w / 2f - (card.view.left + card.view.width / 2f)).translationY(h / 2f - (card.view.top + card.view.height / 2f))
            .setStartDelay(0).setDuration(GROW_MS).setInterpolator(Motion.EMPHASIZED).withEndAction(then).start()
        cards.values.forEach { if (it !== card) it.view.animate().alpha(0f).translationX(-dx * w / 3f).translationY(-dy * h / 3f).setStartDelay(0).setDuration(GROW_MS).start() }
        page.animate().alpha(0f).translationX(-dx * w / 3f).translationY(-dy * h / 3f).setDuration(GROW_MS).setInterpolator(Motion.EMPHASIZED).start()
    }

    /**
     * There: the new page under the grown card, which then fades. From another screen (a title, a grid) the main one is
     * asked, and the screens above it go. [grid]: a genre's own screen on top, so Back from it is its tab.
     */
    private fun arrive(grid: Intent? = null, step: (To) -> Unit) {
        artJob?.cancel()
        current = null
        val main = act as? TvMainActivity
        if (main == null) {
            val to = To(null)
            step(to)
            act.startActivity(mainIntent(act, to.nav, to.group, to.voice, grid))
            @Suppress("DEPRECATION") act.overridePendingTransition(0, 0)
            // Under the new screen, unseen.
            root.postDelayed({ if (overlay.isOpen) overlay.close { done -> restore(); done() } }, UNSEEN_MS)
            return
        }
        val to = To(main)
        restore()
        // The page is changed under the card; its focus once the map is gone (it is blocked until then).
        step(to)
        // Already on it: to its top. Else where it was left.
        val top = main.tab == to.nav
        main.show(to.nav)
        overlay.close { done ->
            root.animate().alpha(0f).setDuration(FADE_MS).withEndAction {
                done()
                main.go(to.nav, to.group, to.voice, top)
                grid?.let(main::startActivity)
            }.start()
        }
    }

    /** Where to, said once for both ways of getting there. */
    private class To(val main: TvMainActivity?) {
        var nav = TvMainActivity.NAV_HOME
        var group: String? = null
        var voice = false

        fun go(nav: Int, group: String? = null, voice: Boolean = false) {
            this.nav = nav
            this.group = group
            this.voice = voice
        }
    }

    // ── Deeper ──

    private fun deeper(spot: Spot) {
        val place = places[spot] ?: return
        light(spot)
        when (place.deeper) {
            Deeper.VOICE -> { leaving = true; grow(spot) { arrive { it.go(TvMainActivity.NAV_SEARCH, voice = true) } } }
            Deeper.LIBRARY -> { leaving = true; arrive { it.go(TvMainActivity.NAV_LIBRARY) } }
            Deeper.GENRES, Deeper.GROUPS -> openSheet(spot, place)
            null -> go(spot)
        }
    }

    private class Entry(val name: String, val count: Int, val pick: () -> Unit)

    private fun openSheet(spot: Spot, place: Place) {
        val s = Sheet(spot)
        sheet = s
        act.lifecycleScope.launch {
            val list = try {
                profile()?.let { entries(it, place) }.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (sheet !== s) return@launch
            // Nothing deeper after all: there, then.
            if (list.size < 2) {
                sheet = null
                s.gone()
                go(spot)
            } else s.fill(list)
        }
    }

    private suspend fun entries(p: PlaylistEntity, place: Place): List<Entry> {
        fun open(nav: Int, intent: Intent) {
            leaving = true
            arrive(intent) { it.go(nav) }
        }
        if (place.nav == TvMainActivity.NAV_LIVE) {
            val groups = act.app.repository.observeGroups(p.id, Kind.LIVE, act.app.settings.hideAdult).first()
            fun to(group: String?) {
                leaving = true
                arrive { it.go(TvMainActivity.NAV_LIVE, group ?: TvLivePage.ALL) }
            }
            return listOf(Entry(act.getString(R.string.tv_all_channels), groups.sumOf { it.count }) { to(null) }) +
                groups.map { g -> Entry(g.name, g.count) { to(g.name) } }
        }
        val series = place.nav == TvMainActivity.NAV_SERIES
        val kind = if (series) Kind.SERIES else Kind.MOVIE
        val all = act.getString(if (series) R.string.tv_r1_grid_all_series else R.string.tv_r1_grid_all_movies)
        if (p.isStremio) {
            val label = act.getString(if (series) R.string.tv_series else R.string.tv_movies)
            return listOf(Entry(all, 0) { open(place.nav, TvGridActivity.genreIntent(act, p.id, kind, null, all)) }) +
                TvRowsSource(act).genres(p, kind).map { g ->
                    Entry(g, 0) { open(place.nav, TvGridActivity.genreIntent(act, p.id, kind, g, act.getString(R.string.tv_r3_rows_genre_title, g, label))) }
                }
        }
        val groups = act.app.repository.observeGroups(p.id, kind, act.app.settings.hideAdult).first()
        return listOf(Entry(all, groups.sumOf { it.count }) { open(place.nav, TvGridActivity.intent(act, p.id, kind, null, all)) }) +
            groups.map { g -> Entry(g.name, g.count) { open(place.nav, TvGridActivity.intent(act, p.id, kind, g.name, g.name)) } }
    }

    private fun closeSheet() {
        val s = sheet ?: return
        sheet = null
        s.gone()
        root.requestFocus()
        light(null)
    }

    /** The genres (or groups) of a side, over its card. The arrow back towards the middle closes it, as Back does. */
    private inner class Sheet(private val spot: Spot) {
        private val atRight = spot == Spot.RIGHT
        private val list = TvHaloList(act).apply {
            layoutManager = LinearLayoutManager(act)
            itemAnimator = null
            isFocusable = false
            clipToPadding = false
            setPadding(act.dp(16), act.dp(8), act.dp(16), act.dp(24))
            addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ -> v.clipBounds = android.graphics.Rect(0, -act.dp(8), r - l, b - t) }
        }
        val view = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            val r = act.dp(28).toFloat()
            background = TvLit(TvLight::sheet).apply { cornerRadius = r }
            val title = when (spot) { Spot.LEFT -> R.string.tv_movies; Spot.RIGHT -> R.string.tv_series; else -> R.string.tv_live_title }
            addView(act.tvText(24f).apply { typeface = TV_TITLE; setText(title); setPadding(act.dp(32), act.dp(24), act.dp(24), act.dp(10)) })
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        }

        init {
            root.addView(view, FrameLayout.LayoutParams(act.dp(SHEET_W_DP), -1, if (atRight) Gravity.RIGHT else Gravity.LEFT).apply {
                setMargins(act.dp(EDGE_DP), act.dp(16), act.dp(EDGE_DP), act.dp(16))
            })
            val off = act.dp(SHEET_W_DP + EDGE_DP).toFloat() * if (atRight) 1 else -1
            view.translationX = off
            view.animate().translationX(0f).setDuration(260).setInterpolator(Motion.EMPHASIZED).start()
            aside(true)
        }

        /** The map makes room. */
        private fun aside(on: Boolean) {
            val by = if (on) act.dp(120).toFloat() * if (atRight) -1 else 1 else 0f
            page.animate().translationX(by).setDuration(260).setInterpolator(Motion.EMPHASIZED).start()
            if (on) light(null)
            foot.animate().alpha(if (on) 0f else 1f).setStartDelay(0).setDuration(160).start()
            cards.values.forEach { c ->
                val under = c.spot == (if (atRight) Spot.RIGHT else Spot.LEFT)
                // The list has the keys now: what the others say isn't true meanwhile.
                c.words.animate().alpha(if (on) 0f else 1f).setDuration(160).start()
                c.view.animate().translationX(by).alpha(if (!on) 1f else if (under) 0f else if (c.spot == Spot.MIDDLE) 1f else 0.4f).setStartDelay(0).setDuration(260).setInterpolator(Motion.EMPHASIZED).start()
            }
        }

        fun fill(entries: List<Entry>) {
            list.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = entries.size

                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val row = LinearLayout(act).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(act.dp(20), 0, act.dp(18), 0)
                        layoutParams = RecyclerView.LayoutParams(-1, act.dp(48)).apply { bottomMargin = act.dp(6) }
                        addView(act.tvText(17f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                        addView(act.tvText(13f, TvColors.TEXT3))
                    }
                    TvFocus.row(row, 24f)
                    val h = object : RecyclerView.ViewHolder(row) {}
                    row.setOnClickListener { if (!leaving) entries.getOrNull(h.bindingAdapterPosition)?.pick?.invoke() }
                    return h
                }

                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    val row = holder.itemView as LinearLayout
                    (row.getChildAt(0) as TextView).text = entries[position].name
                    (row.getChildAt(1) as TextView).text = entries[position].count.takeIf { it > 0 }?.toString().orEmpty()
                }
            }
            list.post { list.post { (list.layoutManager?.findViewByPosition(0) ?: list.getChildAt(0))?.requestFocus() } }
        }

        fun key(e: KeyEvent): Boolean {
            if (e.action != KeyEvent.ACTION_DOWN) return false
            val towards = if (atRight) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            return when (e.keyCode) {
                towards -> { if (e.repeatCount == 0) closeSheet(); true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                // The list's ends stay put.
                KeyEvent.KEYCODE_DPAD_UP -> !list.hasFocus() || list.focusedChild?.let { list.getChildAdapterPosition(it) == 0 } == true
                KeyEvent.KEYCODE_DPAD_DOWN -> !list.hasFocus() || list.focusedChild?.let { list.getChildAdapterPosition(it) == (list.adapter?.itemCount ?: 0) - 1 } == true
                else -> false
            }
        }

        fun gone() {
            aside(false)
            val off = act.dp(SHEET_W_DP + EDGE_DP).toFloat() * if (atRight) 1 else -1
            view.animate().translationX(off).setDuration(200).setInterpolator(Motion.ACCELERATE).withEndAction { root.removeView(view) }.start()
        }
    }

    companion object {
        private const val SCALE = 0.42f
        private const val LEAN = 1.06f
        private const val EDGE_DP = 24
        private const val SIDE_W_DP = 226
        private const val SIDE_H_DP = 158
        private const val END_W_DP = 330
        private const val END_H_DP = 108
        private const val SHEET_W_DP = 340
        private const val OPEN_MS = 300L
        private const val CLOSE_MS = 260L
        private const val GROW_MS = 280L
        private const val FADE_MS = 180L
        private const val UNSEEN_MS = 600L

        const val EXTRA_GO = "go_nav"
        const val EXTRA_GO_GROUP = "go_group"
        const val EXTRA_GO_VOICE = "go_voice"
        const val EXTRA_GO_GRID = "go_grid"
        private const val KEY_KNOWN = "tv_map_known"

        /** What the profile in use has: films, series, channels (the main screen says). */
        var kinds: Triple<Boolean, Boolean, Boolean> = Triple(true, true, false)

        private var current: TvMap? = null

        /** Up on [act] now. */
        fun isOpen(act: Activity): Boolean = current?.let { it.act === act } == true

        /** Over [act]. False: not now (a panel is up). */
        fun open(act: ComponentActivity): Boolean {
            if (isOpen(act) || act.isFinishing) return false
            val content = act.findViewById<ViewGroup>(android.R.id.content)
            if (content.childCount != 1) return false
            act.app.settings.prefs.edit().putBoolean(KEY_KNOWN, true).apply()
            current = TvMap(act).also { it.show() }
            return true
        }

        /** [grid]: the genre's own screen, which the main one opens over [nav]. */
        fun mainIntent(act: Activity, nav: Int, group: String?, voice: Boolean, grid: Intent?): Intent = Intent(act, TvMainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(EXTRA_GO, nav).putExtra(EXTRA_GO_GROUP, group).putExtra(EXTRA_GO_VOICE, voice).putExtra(EXTRA_GO_GRID, grid)

        // ── The hint ──

        private var downs = 0
        private var hinted = 0

        /**
         * Says once in a while that the map is there, to someone who needs it and hasn't used it: after [HINT_AFTER]
         * presses down in a row, at most [HINTS] times a run. [down]: this press was Down.
         */
        fun hint(act: Activity, down: Boolean) {
            if (!down) { downs = 0; return }
            if ((act as? TvMainActivity)?.overlayOpen == true || act.findViewById<ViewGroup>(android.R.id.content).childCount > 1) { downs = 0; return }
            if (++downs != HINT_AFTER || hinted >= HINTS || act.app.settings.prefs.getBoolean(KEY_KNOWN, false)) return
            hinted++
            val host = act.window.decorView as? ViewGroup ?: return
            val pill = act.tvText(16f).apply {
                typeface = TV_TITLE
                setText(R.string.tv_map_hint)
                gravity = Gravity.CENTER
                setPadding(act.dp(24), 0, act.dp(24), 0)
                background = TvLit(TvLight::sheet).apply { cornerRadius = act.dp(26).toFloat(); setStroke(act.dp(1), ColorUtils.setAlphaComponent(TvLight.accent, 0x66)) }
                alpha = 0f
                translationY = act.dp(20).toFloat()
            }
            host.addView(pill, FrameLayout.LayoutParams(-2, act.dp(52), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = act.dp(30) })
            pill.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(Motion.EMPHASIZED).withEndAction {
                pill.animate().alpha(0f).setStartDelay(HINT_MS).setDuration(300).withEndAction { host.removeView(pill) }.start()
            }.start()
        }

        private const val HINT_AFTER = 5
        private const val HINTS = 2
        private const val HINT_MS = 4_500L
    }
}
