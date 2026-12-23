package com.fahadali.lumora.tv

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.search.RecentSearches
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Search: a field at the top (the TV keyboard, or the mic), results as rows; the artwork follows
 * focus. Before anything is typed: recent searches as pills and a Popular row or two from what the
 * profile already has (no network). While typing: the titles already imported answer at once, then
 * the addons' results are added to the same rows (same title once). The rows on screen stay until
 * the new ones land; "Searching…" is a small line under the field.
 */
class TvSearchPage(private val act: TvMainActivity) : TvPage, TvRowsView.Listener {
    private val root = FrameLayout(act)
    override val view: View get() = root
    private val start = act.dp(TvMainActivity.CONTENT_START)
    private val rows = TvRowsView(act, act.lifecycleScope, this)
    // One line: its height never changes, so the rows under it never move when it does.
    private val note = act.tvText(17f, TvColors.TEXT2, lines = 1)
    private val recents = RecentSearches(act.app.settings.prefs)

    /** A speech recogniser answers here (the TV's own, usually Google's). */
    private val canListen = voiceIntent().resolveActivity(act.packageManager) != null
    private var voice: ActivityResultLauncher<Intent>? = null

    private var job: Job? = null
    /** What the rows are for (or being searched). */
    private var lastQuery = ""
    /** [job] is still in its typing pause. */
    private var waiting = false
    /** Results for [lastQuery] are up (or known to be none). */
    private var landed = false
    /** The keyboard's Search, a voice result or a recent pill: focus the first row once results land. */
    private var focusResults = false
    /** Each query's rows get their own keys, so a new query's rows start at their first card. */
    private var generation = 0
    /** The note shows the start hint (it turns into the pills' hint while they have focus). */
    private var hinting = true
    /** The empty page's rows, per profile and import. */
    private var popular: Pair<String, List<TvRow>>? = null
    private var seenProfile: Long? = null
    private var backdropJob: Job? = null
    private var focusedKey: String? = null
    /** What the pills were built from (Stremio or IPTV recents, and the searches). */
    private var pillsFor: Pair<Boolean?, List<String>>? = null

    private val field = EditText(act).apply {
        hint = act.getString(R.string.tv_search_hint)
        textSize = 20f
        setTextColor(TvColors.TEXT)
        setHintTextColor(TvColors.TEXT3)
        isSingleLine = true
        // No full-screen typing box: the results below update while the keyboard is up.
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.tv_ic_search, 0, 0, 0)
        compoundDrawablePadding = act.dp(16)
        compoundDrawableTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT2)
        setPadding(act.dp(26), 0, act.dp(26), 0)
        val bg = GradientDrawable().apply { cornerRadius = act.dp(30).toFloat(); setColor(TvColors.SURFACE_HI) }
        background = bg
        setOnFocusChangeListener { _, has ->
            bg.setStroke(if (has) act.dp(3) else 0, TvColors.FOCUS_RIM)
            animate().scaleX(if (has) 1.02f else 1f).scaleY(if (has) 1.02f else 1f).setDuration(160).start()
        }
    }

    /** Voice search, right of the field; only where a recogniser answers. */
    private val mic: TextView? = if (!canListen) null else act.tvPill("", R.drawable.tv_ic_voice).apply {
        contentDescription = act.getString(R.string.voice_search)
        // The icon alone, centred in a round button.
        compoundDrawablePadding = 0
        minWidth = 0
        minimumWidth = 0
        setPadding((act.dp(MIC_DP) - act.dp(22)) / 2, 0, 0, 0)
        setOnClickListener { startVoice() }
    }

    private val pills = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        // Room for a focused pill to grow inside the scroller (which clips what scrolled away).
        setPadding(act.dp(8), act.dp(8), act.dp(56), act.dp(8))
    }
    private val pillsScroll = HorizontalScrollView(act).apply {
        isHorizontalScrollBarEnabled = false
        // Never focused itself (only its pills are).
        isFocusable = false
        clipToPadding = false
        isVisible = false
        addView(pills, FrameLayout.LayoutParams(-2, -2))
    }

    init {
        val column = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, act.dp(48), 0, 0)
        }
        val fieldRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(field, LinearLayout.LayoutParams(act.dp(640), act.dp(60)))
            mic?.let { addView(it, LinearLayout.LayoutParams(act.dp(MIC_DP), act.dp(MIC_DP)).apply { marginStart = act.dp(16) }) }
        }
        column.addView(fieldRow, LinearLayout.LayoutParams(-2, -2).apply { marginStart = start })
        column.addView(note, LinearLayout.LayoutParams(act.dp(640), -2).apply { marginStart = start + act.dp(8); topMargin = act.dp(14) })
        column.addView(pillsScroll, LinearLayout.LayoutParams(-1, -2).apply { marginStart = start - act.dp(8); topMargin = act.dp(8) })
        rows.contentStart = start
        column.addView(rows, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = act.dp(4) })
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        status(startHint(), hint = true)

        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(e: android.text.Editable?) = search(e?.toString().orEmpty(), TYPING_PAUSE_MS)
        })
        field.setOnEditorActionListener { _, _, _ ->
            hideKeyboard()
            val q = field.text.toString().trim()
            if (q.length >= MIN_QUERY) {
                remember(q)
                runNow(q)
            }
            true
        }
        // The pills say how to remove one while they have focus (only the text changes here).
        root.viewTreeObserver.addOnGlobalFocusChangeListener { _, now ->
            if (!hinting) return@addOnGlobalFocusChangeListener
            val onPills = now != null && inside(now, pills)
            note.text = if (onPills) act.getString(R.string.tv_r1_pages_recent_hint) else startHint()
        }

        act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.STARTED) {
                act.active.filterNotNull().collect { p -> profileSeen(p) }
            }
        }
    }

    override fun focusDefault(): Boolean = field.requestFocus()

    /** Back from the results (or the pills, the mic) goes to the field first. */
    fun backToField(): Boolean {
        if (field.isFocused) return false
        return field.requestFocus()
    }

    override fun onBack(): Boolean = backToField()

    override fun onShown() {
        act.backdrop.show(null)
        // Recents and Popular as they are now (a search recorded, a refresh done).
        if (lastQuery.length < MIN_QUERY) showStart()
    }

    /**
     * Voice search: the TV's recogniser; what it hears goes in the field and is searched at once.
     * False (and the field takes focus) where there is no recogniser.
     */
    fun startVoice(): Boolean {
        if (!canListen) {
            field.requestFocus()
            return false
        }
        // Registered when first needed, by key: the page is built after the screen started.
        val launcher = voice ?: act.activityResultRegistry.register(VOICE_KEY, ActivityResultContracts.StartActivityForResult()) { r ->
            heard(r.resultCode, r.data)
        }.also { voice = it }
        hideKeyboard()
        return try {
            launcher.launch(voiceIntent().putExtra(RecognizerIntent.EXTRA_PROMPT, act.getString(R.string.tv_search_hint)))
            true
        } catch (e: android.content.ActivityNotFoundException) {
            field.requestFocus()
            false
        }
    }

    private fun voiceIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)

    private fun heard(code: Int, data: Intent?) {
        val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            ?.takeIf { code == Activity.RESULT_OK && it.isNotEmpty() }
        if (text == null) {
            status(act.getString(R.string.tv_r1_pages_voice_missed))
            (mic ?: field).let { v -> v.post { v.requestFocus() } }
            return
        }
        field.setText(text)
        field.setSelection(field.text.length)
        remember(text)
        runNow(text)
    }

    private fun startHint(): String =
        act.getString(if (canListen) R.string.tv_r1_pages_search_start_voice else R.string.tv_r1_pages_search_start)

    /** The small line under the field (null: nothing to say; its place is kept). */
    private fun status(text: String?, hint: Boolean = false) {
        hinting = hint
        note.text = text.orEmpty()
        note.visibility = if (text.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE
    }

    private fun hideKeyboard() {
        act.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
    }

    private fun remember(q: String) {
        act.active.value?.let { recents.add(it.isStremio, q) }
    }

    /** Search [q] now and take focus to its first row when it lands. */
    private fun runNow(q: String) {
        focusResults = true
        search(q, 0)
    }

    private fun search(raw: String, wait: Long) {
        val q = raw.trim()
        if (q == lastQuery) {
            // Never the same query twice. Search on the keyboard during the typing pause runs it now;
            // once it has landed, it only takes focus to the results.
            if (wait == 0L && waiting) {
                job?.cancel()
                launchSearch(q, 0)
            } else if (wait == 0L && landed) focusResultsNow()
            return
        }
        lastQuery = q
        job?.cancel()
        waiting = false
        landed = false
        if (q.length < MIN_QUERY) {
            focusResults = false
            showStart()
            return
        }
        launchSearch(q, wait)
    }

    private fun focusResultsNow() {
        if (!focusResults) return
        focusResults = false
        if (rows.currentRows.isNotEmpty()) rows.post { rows.focusFirst() }
    }

    private fun launchSearch(q: String, wait: Long) {
        val gen = ++generation
        waiting = wait > 0
        job = act.lifecycleScope.launch {
            if (wait > 0) delay(wait)
            waiting = false
            val p = act.active.value ?: return@launch
            status(act.getString(R.string.tv_searching))
            // The pills give the rows their place (unless the remote is on one: it moves with the results).
            if (!pillsScroll.hasFocus()) pillsScroll.isVisible = false
            val local = localRows(p, q, gen)
            if (local.isNotEmpty()) show(local, fresh = true)
            var shown = local
            val stremio = act.app.stremioFor(p.id)
            if (p.isStremio && stremio.canSearch()) {
                try {
                    // Each addon's answer as it comes (in addon order): waiting for all of them, one
                    // that hung kept every result back for ~20 s.
                    stremio.searchProgress(q).collect { outcome ->
                        val merged = merge(local, outcome.items, p, gen)
                        if (merged != shown) {
                            show(merged, fresh = shown.isEmpty())
                            shown = merged
                        }
                    }
                } catch (e: CancellationException) {
                    // A newer search (or an empty field) took over: not "No results for …".
                    throw e
                } catch (e: Exception) {
                    // What came in before stays.
                }
            }
            if (shown.isEmpty()) {
                rows.submit(emptyList())
                pillsScroll.isVisible = false
                landed = true
                focusResults = false
                status(act.getString(R.string.tv_no_results, q))
            } else status(null)
        }
    }

    private fun show(list: List<TvRow>, fresh: Boolean) {
        // A new query starts at its first card (not where the last one's focus was).
        if (fresh) rows.scrollToTop()
        rows.submit(list) {
            landed = true
            val move = focusResults || pillsScroll.hasFocus()
            focusResults = false
            if (move) {
                rows.post {
                    rows.focusFirst()
                    pillsScroll.isVisible = false
                }
            } else {
                pillsScroll.isVisible = false
            }
        }
    }

    /** The titles and channels already imported for the profile (Stremio catalogs too): instant. */
    private suspend fun localRows(p: PlaylistEntity, q: String, gen: Int): List<TvRow> {
        val repo = act.app.repository
        // One card per title (the same film in two catalogues is two rows); Xtream series rows have
        // no url of their own.
        fun same(ch: ChannelEntity): String = ch.url.ifEmpty { "#${ch.id}" }
        val movies = repo.searchTitles(p.id, Kind.MOVIE, q).distinctBy(::same)
        val series = repo.searchTitles(p.id, Kind.SERIES, q).distinctBy(::same)
        val live = repo.searchTitles(p.id, Kind.LIVE, q).distinctBy(::same)
        return resultRows(gen, movies.map { TvCard.Title(it) }, series.map { TvCard.Title(it) }, live.map { TvCard.Live(it) })
    }

    /** [local] with the addons' results added to the same rows, each title once. */
    private fun merge(local: List<TvRow>, found: List<MetaPreview>, p: PlaylistEntity, gen: Int): List<TvRow> {
        val seen = HashSet<String>()
        local.forEach { row -> row.cards.forEach { c -> (c as? TvCard.Title)?.ch?.url?.takeIf { it.isNotEmpty() }?.let(seen::add) } }
        fun localOf(kind: String) = local.firstOrNull { it.key == rowKey(gen, kind) }?.cards.orEmpty()
        fun addon(kind: String, type: String): List<TvCard> = found.filter { it.type == type }.mapIndexedNotNull { i, m ->
            val url = Stremio.key(m.type, m.id)
            if (!seen.add(url)) return@mapIndexedNotNull null
            TvCard.Title(ChannelEntity(
                id = -(i + 1L) - (if (kind == Kind.SERIES) 10_000 else 0), playlistId = p.id, position = i, name = m.name,
                groupTitle = "", logo = m.poster, url = url, kind = kind, rating = m.imdbRating,
            ))
        }
        return resultRows(
            gen,
            localOf(Kind.MOVIE) + addon(Kind.MOVIE, Stremio.TYPE_MOVIE),
            localOf(Kind.SERIES) + addon(Kind.SERIES, Stremio.TYPE_SERIES),
            localOf(Kind.LIVE),
        )
    }

    private fun rowKey(gen: Int, kind: String) = "s$gen:$kind"

    private fun resultRows(gen: Int, movies: List<TvCard>, series: List<TvCard>, live: List<TvCard>): List<TvRow> = buildList {
        if (movies.isNotEmpty()) add(TvRow(rowKey(gen, Kind.MOVIE), act.getString(R.string.tv_movies), TvStyle.POSTER, movies))
        if (series.isNotEmpty()) add(TvRow(rowKey(gen, Kind.SERIES), act.getString(R.string.tv_series), TvStyle.POSTER, series))
        if (live.isNotEmpty()) add(TvRow(rowKey(gen, Kind.LIVE), act.getString(R.string.tv_channels), TvStyle.LOGO, live))
    }

    // ── Before typing ──

    /** Another profile: its own recents and Popular titles (not the last profile's results). */
    private fun profileSeen(p: PlaylistEntity) {
        val before = seenProfile
        seenProfile = p.id
        if (before != null && before != p.id && field.text.isNotEmpty()) {
            field.setText("")
            return
        }
        if (lastQuery.length < MIN_QUERY) showStart()
    }

    private fun showStart() {
        job?.cancel()
        waiting = false
        renderPills()
        status(when {
            lastQuery.isNotBlank() && lastQuery.length < MIN_QUERY -> act.getString(R.string.search_too_short)
            pills.hasFocus() -> act.getString(R.string.tv_r1_pages_recent_hint)
            else -> startHint()
        }, hint = true)
        val p = act.active.value ?: return
        val k = "${p.id}:${p.updatedAt}"
        val ready = popular?.takeIf { it.first == k }?.second
        if (rows.findFocus() == null) rows.scrollToTop()
        if (ready != null) {
            rows.submit(ready)
            return
        }
        job = act.lifecycleScope.launch {
            val list = try {
                popularRows(p)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (list != null) popular = k to list
            if (lastQuery.length < MIN_QUERY) rows.submit(list.orEmpty())
        }
    }

    /**
     * One or two rows to browse before typing, from the database only: Stremio, the first imported
     * catalog of each kind (the order Home uses); IPTV, top rated (else newest) films and series.
     */
    private suspend fun popularRows(p: PlaylistEntity): List<TvRow> {
        val repo = act.app.repository
        val hide = act.app.settings.hideAdult
        val out = ArrayList<TvRow>()
        if (p.isStremio) {
            listOf(Kind.MOVIE to R.string.tv_movies, Kind.SERIES to R.string.tv_series).forEach { (kind, label) ->
                val group = repo.observeGroups(p.id, kind, hide).first()
                    .firstOrNull { it.name != PlaylistRepository.STREMIO_LIBRARY_GROUP } ?: return@forEach
                val cards = repo.groupPreview(p.id, kind, group.name).distinctBy { it.url }.map { TvCard.Title(it) }
                if (cards.isNotEmpty()) out += TvRow("pop:$kind", TvRowTitles(act).catalog(group.name, kind == Kind.SERIES), TvStyle.POSTER, cards)
            }
        } else {
            listOf(
                Triple(Kind.MOVIE, R.string.home_top_movies, R.string.home_new_movies),
                Triple(Kind.SERIES, R.string.home_top_series, R.string.home_new_series),
            ).forEach { (kind, top, fresh) ->
                val best = repo.observeTopRated(p.id, kind, hide).first()
                val list = best.ifEmpty { repo.observeRecentlyAdded(p.id, kind, hide).first() }
                if (list.isNotEmpty()) out += TvRow("pop:$kind", act.getString(if (best.isNotEmpty()) top else fresh), TvStyle.POSTER, list.map { TvCard.Title(it) })
            }
        }
        return out
    }

    /** Recent searches as pills: OK searches one again, hold OK removes it, Clear removes them all. */
    private fun renderPills() {
        val p = act.active.value
        val list = p?.let { recents.list(it.isStremio) }.orEmpty()
        val wanted = p?.isStremio to list
        // The same pills: left as they are (a rebuild under a focused pill threw focus to the field).
        if (wanted == pillsFor && pills.childCount > 0) {
            pillsScroll.isVisible = lastQuery.length < MIN_QUERY
            return
        }
        pillsFor = wanted
        pills.removeAllViews()
        if (p == null || list.isEmpty()) {
            pillsScroll.isVisible = false
            return
        }
        pills.addView(act.tvText(13f, TvColors.TEXT3, bold = true).apply { text = act.getString(R.string.recent_searches).uppercase() },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(4); marginEnd = act.dp(18) })
        list.forEach { q ->
            val pill = act.tvPill(q, R.drawable.tv_ic_history)
            pill.setOnClickListener { pick(q) }
            pill.setOnLongClickListener {
                forget(p.isStremio, q)
                true
            }
            pills.addView(pill, LinearLayout.LayoutParams(-2, act.dp(52)).apply { marginEnd = act.dp(12) })
        }
        val clear = act.tvPill(act.getString(R.string.clear), R.drawable.tv_ic_close)
        clear.setOnClickListener {
            recents.clear(p.isStremio)
            renderPills()
            field.post { field.requestFocus() }
        }
        pills.addView(clear, LinearLayout.LayoutParams(-2, act.dp(52)))
        pillsScroll.isVisible = lastQuery.length < MIN_QUERY
    }

    private fun pick(q: String) {
        field.setText(q)
        field.setSelection(field.text.length)
        remember(q)
        runNow(q)
    }

    private fun forget(stremio: Boolean, q: String) {
        val at = (0 until pills.childCount).firstOrNull { pills.getChildAt(it).isFocused } ?: 1
        recents.remove(stremio, q)
        renderPills()
        // The pill that took its place (posted: not from inside the key handling's focus change).
        pills.post {
            val next = (at downTo 1).asSequence().mapNotNull { pills.getChildAt(it) }.firstOrNull { it.isFocusable && it.isShown }
            if (next?.requestFocus() != true) field.requestFocus()
        }
    }

    private fun inside(v: View, parent: View): Boolean {
        var p: View? = v
        while (p != null) {
            if (p === parent) return true
            p = p.parent as? View
        }
        return false
    }

    // ── Rows ──

    override fun onCardFocused(card: TvCard) {
        // One at a time: moving A → B → C showed whichever answered last.
        backdropJob?.cancel()
        focusedKey = card.key
        val ch = (card as? TvCard.Title)?.ch ?: return
        val key = card.key
        backdropJob = act.lifecycleScope.launch {
            // On rest only (an IPTV title's info is a call to the provider).
            delay(BACKDROP_AFTER_MS)
            if (!stillOn(key)) return@launch
            val instant = TitleArt.backdrop(ch.url)
            if (instant == null) {
                infoBackdrop(ch, key, null)
                return@launch
            }
            act.backdrop.show(instant) { ok -> if (!ok && stillOn(key)) infoBackdrop(ch, key, instant) }
        }
    }

    /** The title's own backdrop from its info (MetaHub had none, or an IPTV title). */
    private fun infoBackdrop(ch: ChannelEntity, key: String, tried: String?) {
        backdropJob?.cancel()
        backdropJob = act.lifecycleScope.launch {
            val url = TvMeta.of(act, ch)?.backdrop?.takeIf { it != tried } ?: return@launch
            // Still on Search with this result focused (it painted a backdrop behind Settings / Live).
            if (stillOn(key)) act.backdrop.show(url)
        }
    }

    private fun stillOn(key: String) = act.currentPage === this && focusedKey == key && rows.findFocus() != null

    override fun onCardClicked(card: TvCard, view: View) {
        // Opening a result is a search worth remembering.
        if (lastQuery.length >= MIN_QUERY) remember(lastQuery)
        act.openCard(card)
    }

    override fun onCardLongClicked(card: TvCard, view: View) = TvNav.menu(act, card)

    override fun onNeighbours(cards: List<TvCard>) {
        cards.forEach { c -> (c as? TvCard.Title)?.let { ArtPrefetch.logo(act, TitleArt.logo(it.ch.url)) } }
    }

    private companion object {
        const val MIN_QUERY = 2
        const val TYPING_PAUSE_MS = 300L
        const val BACKDROP_AFTER_MS = 320L
        const val MIC_DP = 60
        const val VOICE_KEY = "tv_search_voice"
    }
}
