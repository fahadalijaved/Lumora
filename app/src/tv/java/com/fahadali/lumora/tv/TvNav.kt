package com.fahadali.lumora.tv

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.tv.player.TvPlayerActivity
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A TV menu: a panel of big rows on the right (long-press actions, choices). */
object TvMenu {
    data class Item(val label: String, val icon: Int? = null, val action: () -> Unit)

    /** [focus]: the row it opens on (a list of choices: the one chosen now). */
    fun show(activity: Activity, title: String, subtitle: String? = null, items: List<Item>, focus: Int = 0) =
        open(activity, title, subtitle, items, focus)

    /**
     * The same panel with a peek under the title (Instant peek): [build] fills the box and returns
     * the job that keeps it up to date; it is cancelled when the panel closes.
     */
    fun peek(activity: Activity, title: String, subtitle: String?, items: List<Item>, build: (LinearLayout, () -> Boolean) -> kotlinx.coroutines.Job?) =
        open(activity, title, subtitle, items, focus = 0, peek = build)

    /**
     * A question with one way forward (Delete) and Cancel under it. Focus starts on Cancel: OK
     * pressed twice in a hurry (the second press lands on this panel) can't delete anything.
     */
    fun confirm(activity: Activity, title: String, subtitle: String?, confirm: String, icon: Int?, onConfirm: () -> Unit) =
        open(
            activity, title, subtitle,
            listOf(Item(confirm, icon, onConfirm), Item(activity.getString(R.string.cancel), R.drawable.tv_ic_close) {}),
            focus = 1,
        )

    private fun open(
        activity: Activity,
        title: String,
        subtitle: String?,
        items: List<Item>,
        focus: Int,
        peek: ((LinearLayout, () -> Boolean) -> kotlinx.coroutines.Job?)? = null,
    ) {
        val ctx = activity
        val root = FrameLayout(ctx).apply { setBackgroundColor(0x99000000.toInt()); alpha = 0f; isClickable = true }
        val panel = TvHaloRow(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(32), ctx.dp(32), ctx.dp(32), ctx.dp(32))
        }
        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            clipChildren = false
            clipToPadding = false
            // A panel of the page's own colour, standing off the screen's edges.
            background = GradientDrawable().apply { cornerRadius = ctx.dp(28).toFloat(); setColor(TvLight.sheet) }
            clipToOutline = true
            addView(panel)
        }
        root.addView(scroll, FrameLayout.LayoutParams(ctx.dp(PANEL_DP), -1, Gravity.END).apply { setMargins(0, ctx.dp(16), 0, ctx.dp(16)); marginEnd = ctx.dp(16) })
        panel.addView(ctx.tvText(26f, bold = true, lines = 2).apply { text = title; typeface = TV_TITLE })
        if (!subtitle.isNullOrBlank()) panel.addView(ctx.tvText(15f, TvColors.TEXT2, lines = 2).apply { text = subtitle },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(8) })
        val overlay = TvOverlay(activity as ComponentActivity, root)
        val peekJob = peek?.let { build ->
            val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            panel.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(16) })
            build(box) { overlay.isOpen }
        }
        fun close(then: () -> Unit = {}) = overlay.close { done ->
            peekJob?.cancel()
            scroll.animate().translationX(ctx.toEnd(PANEL_DP)).setDuration(200).setInterpolator(Motion.ACCELERATE).start()
            root.animate().alpha(0f).setDuration(220).withEndAction { done(); then() }.start()
        }
        val firstItem = panel.childCount
        // The panel opens on a HELD OK (hold OK on a card or a tab): the rest of that press (its
        // repeats and its release) must not choose the first row. A row reacts only to an OK press
        // that started in the panel.
        var armed = false
        items.forEachIndexed { i, item ->
            val row = menuRow(ctx, item.label, item.icon)
            row.setOnKeyListener { _, code, e ->
                val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
                if (!ok) return@setOnKeyListener false
                if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) armed = true
                !armed
            }
            row.setOnClickListener { close { item.action() } }
            panel.addView(row, LinearLayout.LayoutParams(-1, ctx.dp(60)).apply { topMargin = ctx.dp(if (i == 0) 28 else 12) })
        }
        overlay.onBack = { close() }
        overlay.open()
        scroll.translationX = ctx.toEnd(PANEL_DP)
        root.animate().alpha(1f).setDuration(180).start()
        scroll.animate().translationX(0f).setDuration(340).setInterpolator(Motion.EMPHASIZED).start()
        panel.getChildAt(firstItem + focus.coerceIn(0, (items.size - 1).coerceAtLeast(0)))?.requestFocus()
    }

    /** One of the panel's big rows (also the rename panel's Save / Cancel). */
    internal fun menuRow(ctx: Activity, label: String, icon: Int?): TextView {
        val row = ctx.tvText(17f, bold = true).apply {
            text = label
            gravity = Gravity.CENTER_VERTICAL
            // A language in its own letters (اردو) stands where the others do.
            textDirection = android.view.View.TEXT_DIRECTION_LOCALE
            setPadding(ctx.dp(22), 0, ctx.dp(22), 0)
            if (icon != null) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
                compoundDrawablePadding = ctx.dp(16)
                compoundDrawableTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT)
            }
        }
        TvFocus.row(row, 30f) { has ->
            row.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(if (has) TvColors.ON_FOCUS else TvColors.TEXT)
        }
        return row
    }

    internal const val PANEL_DP = 440
}

/**
 * A one-field TV panel (renaming a profile), the same right-hand panel as [TvMenu]: the field
 * (OK opens the TV keyboard; it opens by itself too), then Save and Cancel. The keyboard's Done
 * saves as well. Back closes it, and focus goes back to what opened it ([TvOverlay]).
 */
object TvPrompt {
    /** [link]: an address is typed, not a name. */
    fun show(activity: Activity, title: String, value: String, hint: String? = null, link: Boolean = false, onDone: (String) -> Unit) {
        val ctx = activity
        val root = FrameLayout(ctx).apply { setBackgroundColor(0x99000000.toInt()); alpha = 0f; isClickable = true }
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            // In the top half: the TV keyboard covers the bottom of the screen.
            gravity = Gravity.TOP
            setPadding(ctx.dp(40), ctx.dp(72), ctx.dp(40), ctx.dp(40))
            setBackgroundColor(0xF2161618.toInt())
            clipChildren = false
            clipToPadding = false
        }
        root.addView(panel, FrameLayout.LayoutParams(ctx.dp(TvMenu.PANEL_DP), -1, Gravity.END))
        panel.addView(ctx.tvText(26f, bold = true, lines = 2).apply { text = title; typeface = TV_HEAVY })
        if (!hint.isNullOrBlank()) panel.addView(ctx.tvText(15f, TvColors.TEXT2, lines = 2).apply { text = hint },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(8) })

        val field = EditText(ctx).apply {
            setText(value)
            setSelection(text.length)
            isSingleLine = true
            textSize = 19f
            setTextColor(TvColors.TEXT)
            setHintTextColor(TvColors.TEXT3)
            this.hint = if (link) "https://" else ctx.getString(R.string.tv_profile_name)
            inputType = InputType.TYPE_CLASS_TEXT or if (link) InputType.TYPE_TEXT_VARIATION_URI else InputType.TYPE_TEXT_FLAG_CAP_WORDS
            // No full-screen typing box: the panel stays in view above the keyboard.
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            if (!link) filters = arrayOf(InputFilter.LengthFilter(MAX_NAME))
            setPadding(ctx.dp(24), 0, ctx.dp(24), 0)
            val bg = GradientDrawable().apply { cornerRadius = ctx.dp(30).toFloat(); setColor(TvColors.SURFACE_HI) }
            background = bg
            setOnFocusChangeListener { _, has ->
                bg.setStroke(if (has) ctx.dp(3) else 0, TvColors.FOCUS_RIM)
                animate().scaleX(if (has) 1.02f else 1f).scaleY(if (has) 1.02f else 1f).setDuration(160).setInterpolator(Motion.EMPHASIZED).start()
            }
        }
        panel.addView(field, LinearLayout.LayoutParams(-1, ctx.dp(60)).apply { topMargin = ctx.dp(28) })
        val save = TvMenu.menuRow(ctx, ctx.getString(R.string.save), R.drawable.tv_ic_check)
        val cancel = TvMenu.menuRow(ctx, ctx.getString(R.string.cancel), R.drawable.tv_ic_close)
        panel.addView(save, LinearLayout.LayoutParams(-1, ctx.dp(60)).apply { topMargin = ctx.dp(28) })
        panel.addView(cancel, LinearLayout.LayoutParams(-1, ctx.dp(60)).apply { topMargin = ctx.dp(12) })

        val imm = ctx.getSystemService(InputMethodManager::class.java)
        val overlay = TvOverlay(activity as ComponentActivity, root)
        fun close(then: () -> Unit = {}) = overlay.close { done ->
            imm?.hideSoftInputFromWindow(field.windowToken, 0)
            panel.animate().translationX(ctx.toEnd(TvMenu.PANEL_DP)).setDuration(200).setInterpolator(Motion.ACCELERATE).start()
            root.animate().alpha(0f).setDuration(220).withEndAction { done(); then() }.start()
        }
        fun submit() {
            val name = field.text.toString().trim()
            if (name.isEmpty()) {
                // Nothing to save: back to the field (posted: this can run from the keyboard's key).
                field.post { field.requestFocus() }
                return
            }
            close { if (name != value.trim()) onDone(name) }
        }
        field.setOnEditorActionListener { _, id, event ->
            if (id == EditorInfo.IME_ACTION_DONE || (id == EditorInfo.IME_NULL && event?.action == KeyEvent.ACTION_DOWN)) submit()
            true
        }
        save.setOnClickListener { submit() }
        cancel.setOnClickListener { close() }
        overlay.onBack = { close() }
        overlay.open()
        panel.translationX = ctx.toEnd(TvMenu.PANEL_DP)
        root.animate().alpha(1f).setDuration(180).start()
        panel.animate().translationX(0f).setDuration(340).setInterpolator(Motion.EMPHASIZED).start()
        field.requestFocus()
        // The keyboard comes up with the panel: renaming is the only thing to do here.
        field.postDelayed({ if (overlay.isOpen && field.isFocused) imm?.showSoftInput(field, 0) }, 360)
    }

    private const val MAX_NAME = 40
}

/** What OK and long-press do on TV cards. */
object TvNav {

    fun open(activity: Activity, ch: ChannelEntity, group: String? = null, favoritesOnly: Boolean = false) {
        val intent = when {
            ch.kind == Kind.LIVE -> TvPlayerActivity.intent(activity, ch.playlistId, ch.id, ch.kind, group, favoritesOnly)
            ch.streamId != null || ch.url.startsWith("stremio:") -> {
                // A head start on the title's meta at the tap, as the phone does (R3-15, T33): the
                // page joins this fetch instead of making a second round trip. Stremio keys only
                // (Navigator.warm does nothing for an IPTV row).
                Navigator.warm(activity, ch.playlistId, ch.url)
                TvDetailsActivity.intent(activity, ch)
            }
            else -> TvPlayerActivity.queueIntent(
                activity, ch.playlistId, listOf(TvPlayerActivity.QueueItem(ch.name, ch.groupTitle, ch.url, ch.logo, null)), 0,
            )
        }
        activity.startActivity(intent)
    }

    /** Continue watching: straight back in; Stremio asks whether to reuse last time's source. */
    fun resume(activity: Activity, p: WatchProgressEntity) {
        val item = TvPlayerActivity.QueueItem(p.title.orEmpty(), p.subtitle.orEmpty(), p.url, p.poster, p.detailsChannelId)
        val pid = p.playlistId.takeIf { it > 0 } ?: -1
        val key = Stremio.parseKey(p.url)
        if (key == null) {
            activity.startActivity(TvPlayerActivity.queueIntent(activity, pid, listOf(item), 0))
            return
        }
        val useLast = { activity.startActivity(TvPlayerActivity.queueIntent(activity, pid, listOf(item), 0)) }
        val pick = {
            TvSources.show(activity, sourcesLook(activity, p), key.first, key.second, pid, p.url) { s ->
                activity.startActivity(TvPlayerActivity.queueIntent(activity, pid, listOf(item), 0, mapOf(p.url to s)))
            }
        }
        resumeChoice(activity, activity.app.stremioFor(pid).recall(p.url) != null, useLast, pick)
    }

    /**
     * The Sources page's look for a Continue watching card, the same as from the title page (R3-15,
     * T35): the title's backdrop (the hero's, when it already had the meta; else MetaHub's or the
     * catalog's), never its portrait poster stretched (that only stands in when the backdrop can't
     * be had); its logo (MetaHub for IMDb ids, else the one its catalog gave, loaded bounded); the
     * show's name; and "Resume 34:12  ·  S1 · E3  ·  23 min left" (not "3. Pilot" / "Show · Season 1").
     */
    private fun sourcesLook(activity: Activity, p: WatchProgressEntity): TvSources.Look {
        val labels = ResumeLabels.of(activity, p)
        val name = Titles.clean(labels.title)
        val known = titleRow(p, name)?.let { TvMeta.cached(it) }
        val backdrop = known?.wide ?: TitleArt.backdrop(p.url)
        val logo = TitleArt.logo(p.url) ?: known?.logo
        val resume = if (p.durationMs > 0 && p.positionMs > 0) activity.getString(R.string.resume_from, TvSourcesRules.clock(p.positionMs)) else null
        val line = listOfNotNull(resume, labels.line).joinToString("  ·  ").ifEmpty { null }
        // The stand-in picture: the card's own. An Up next episode's still would give it away when
        // spoilers are hidden: none then (the page colour).
        val upNextEpisode = p.durationMs <= 0L && ResumeLabels.episode(p) != null
        val poster = p.poster?.takeUnless { upNextEpisode && activity.app.settings.hideSpoilers }
        return TvSources.Look(name, line, backdrop = backdrop, logo = logo, poster = poster)
    }

    /**
     * The catalogue row a Stremio resume point belongs to, as the hero keys its meta (the episode's
     * show for an episode), to find what the hero already fetched. Null for IPTV or no profile.
     */
    private fun titleRow(p: WatchProgressEntity, name: String): ChannelEntity? {
        val (type, id) = Stremio.parseKey(p.url) ?: return null
        val series = type == Stremio.TYPE_SERIES
        return ChannelEntity(
            id = -1, playlistId = p.playlistId.takeIf { it > 0 } ?: return null, position = 0, name = name, groupTitle = "",
            logo = p.poster, url = Stremio.key(type, if (series) Stremio.showIdOf(id) else id),
            kind = if (series) Kind.SERIES else Kind.MOVIE,
        )
    }

    /** Continuing a Stremio title: last time's source or a fresh pick (the phone's ResumeChoice, TV style). */
    fun resumeChoice(activity: Activity, hasRemembered: Boolean, useLast: () -> Unit, pickAgain: () -> Unit) {
        if (!hasRemembered) return pickAgain()
        when (activity.app.settings.prefs.getString(com.fahadali.lumora.ui.stremio.ResumeChoice.KEY, com.fahadali.lumora.ui.stremio.ResumeChoice.ASK)) {
            com.fahadali.lumora.ui.stremio.ResumeChoice.LAST -> return useLast()
            com.fahadali.lumora.ui.stremio.ResumeChoice.PICK -> return pickAgain()
        }
        TvMenu.show(
            activity, activity.getString(R.string.resume_choice_title), activity.getString(R.string.resume_choice_msg),
            listOf(
                TvMenu.Item(activity.getString(R.string.resume_choice_last), R.drawable.tv_ic_play, useLast),
                TvMenu.Item(activity.getString(R.string.resume_choice_pick), R.drawable.tv_ic_list, pickAgain),
            ),
        )
    }

    /** My List's states to put [ch] into, opened on the one it is in. */
    private suspend fun pickListState(act: ComponentActivity, ch: com.fahadali.lumora.data.db.ChannelEntity) {
        val app = act.app
        val now = app.repository.observeListStates(ch.playlistId).first()[ch.url]
        val states = com.fahadali.lumora.data.ListState.entries
        TvMenu.show(act, Titles.clean(ch.name), null, states.map { state ->
            val name = act.getString(listStateName(state))
            TvMenu.Item(name, if (state == now) R.drawable.tv_ic_check else null) {
                if (state != now) act.lifecycleScope.launch {
                    app.repository.setListState(ch, state)
                    TvNotice.show(act, act.getString(R.string.list_state_moved, name))
                }
            }
        }, focus = states.indexOf(now).coerceAtLeast(0))
    }

    fun menu(activity: Activity, card: TvCard) {
        val act = activity as ComponentActivity
        val repo = activity.app.repository
        when (card) {
            is TvCard.Title, is TvCard.Live -> {
                val ch = (card as? TvCard.Title)?.ch ?: (card as TvCard.Live).ch
                act.lifecycleScope.launch {
                    val fav = repo.isFavorite(ch.playlistId, ch.url)
                    // The title's own profile's ticks (a search result knows its profile too).
                    val watched = ch.playlistId.takeIf { it > 0 }?.let { activity.app.watchedFor(it) } ?: activity.app.watched
                    val live = ch.kind == Kind.LIVE
                    val film = !live && ch.kind == Kind.MOVIE && Stremio.parseKey(ch.url)?.first == Stremio.TYPE_MOVIE
                    val started = film && repo.progressFor(ch.playlistId, ch.url)?.let { it.positionMs > 0 } == true
                    val items = buildList {
                        if (film) add(TvMenu.Item(activity.getString(if (started) R.string.tv_peek_resume else R.string.play), R.drawable.tv_ic_play) { TvPeek.play(act, ch, started) })
                        add(TvMenu.Item(activity.getString(if (live) R.string.action_watch else R.string.action_details), if (film) R.drawable.tv_ic_list else R.drawable.tv_ic_play) { open(activity, ch) })
                        if (!live && ch.playlistId > 0 && repo.dropped(ch.playlistId).loaded().any { it.key == ch.url }) {
                            add(TvMenu.Item(activity.getString(R.string.hub_take_up), R.drawable.tv_ic_refresh) {
                                repo.takeUp(ch.playlistId, ch.url)
                                TvNotice.show(activity, activity.getString(R.string.hub_taken_up, Titles.clean(ch.name)))
                            })
                        }
                        // Films and series are "My List" (as the rows and Library call it); live channels keep Favourites.
                        val label = when {
                            live -> if (fav) R.string.remove_favorite else R.string.add_favorite
                            else -> if (fav) R.string.tv_r1_shell_remove_my_list else R.string.tv_r1_shell_add_my_list
                        }
                        val icon = when {
                            live -> if (fav) R.drawable.tv_ic_favourite else R.drawable.tv_ic_favourite_off
                            else -> if (fav) R.drawable.tv_ic_in_my_list else R.drawable.tv_ic_my_list
                        }
                        add(TvMenu.Item(activity.getString(label), icon) {
                            act.lifecycleScope.launch { repo.setFavorite(ch.playlistId, ch.url, !fav, ch) }
                            val done = when {
                                live -> if (fav) R.string.removed_favorite else R.string.added_favorite
                                else -> if (fav) R.string.tv_r1_shell_removed_my_list else R.string.tv_r1_shell_added_my_list
                            }
                            TvNotice.show(activity, done)
                        })
                        if (!live && fav) add(TvMenu.Item(activity.getString(R.string.list_state_move), R.drawable.tv_ic_list) { act.lifecycleScope.launch { pickListState(act, ch) } })
                        if (live) addAll(TvProgramme.own(act, ch))
                        if (ch.kind == Kind.MOVIE) {
                            val on = watched.isWatched(ch.url)
                            add(TvMenu.Item(activity.getString(if (on) R.string.mark_unwatched else R.string.mark_watched), R.drawable.tv_ic_check) { watched.set(ch.url, !on) })
                        }
                        // The taste remembers: For you and Pick for me leave it out from now on.
                        if (!live && ch.playlistId > 0) add(TvMenu.Item(activity.getString(R.string.not_for_me), R.drawable.tv_ic_close) {
                            TvRowsSource.turnDown(activity, ch)
                            TvNotice.show(activity, activity.getString(R.string.not_for_me_done, Titles.clean(ch.name)))
                        })
                    }
                    if (live) TvMenu.show(activity, ch.name, ch.groupTitle.takeIf { it.isNotBlank() }, items)
                    else TvMenu.peek(activity, Titles.clean(ch.name), null, items) { box, isOpen -> TvPeek.fill(act, ch, box, isOpen) }
                }
            }
            is TvCard.Resume -> {
                val p = card.p
                val look = ResumeLabels.of(activity, p)
                val row = titleRow(p, look.title)
                act.lifecycleScope.launch {
                    val fav = row != null && repo.isFavorite(row.playlistId, row.url)
                    val items = buildList {
                        add(TvMenu.Item(activity.getString(R.string.action_resume), R.drawable.tv_ic_play) { resume(activity, p) })
                        add(TvMenu.Item(activity.getString(R.string.start_over), R.drawable.tv_ic_refresh) {
                            act.lifecycleScope.launch { repo.saveProgress(p.playlistId, p.url, 0, 0); resume(activity, p.copy(positionMs = 0)) }
                        })
                        // Every Stremio title has a page (an episode opens its show's); an IPTV one only
                        // when the card knows its catalogue row.
                        if (Stremio.parseKey(p.url) != null || p.detailsChannelId != null) {
                            add(TvMenu.Item(activity.getString(R.string.action_details), R.drawable.tv_ic_info) {
                                // The same head start as open(): the title's meta (an episode's show's).
                                row?.let { Navigator.warm(activity, it.playlistId, it.url) }
                                activity.startActivity(TvDetailsActivity.intent(activity, p))
                            })
                        }
                        if (row != null) add(TvMenu.Item(activity.getString(if (fav) R.string.tv_r1_shell_remove_my_list else R.string.tv_r1_shell_add_my_list), if (fav) R.drawable.tv_ic_in_my_list else R.drawable.tv_ic_my_list) {
                            act.lifecycleScope.launch { repo.setFavorite(row.playlistId, row.url, !fav, row) }
                            TvNotice.show(activity, if (fav) R.string.tv_r1_shell_removed_my_list else R.string.tv_r1_shell_added_my_list)
                        })
                        // Not to be finished: out of the row, into Library's Dropped, and never suggested again.
                        add(TvMenu.Item(activity.getString(R.string.hub_drop), R.drawable.tv_ic_drop) {
                            act.lifecycleScope.launch {
                                val name = Titles.clean(look.title)
                                try {
                                    withContext(NonCancellable) { repo.drop(p, name) }
                                    TvNotice.show(activity, activity.getString(R.string.hub_drop_done, name))
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    android.util.Log.w("Lumora", "drop failed", e)
                                    Hud.show(activity, R.string.tv_r3src_remove_failed)
                                }
                            }
                        })
                        add(TvMenu.Item(activity.getString(R.string.action_remove_continue), R.drawable.tv_ic_close) {
                            // A removal that sticks (B12): every resume point of the show in this profile
                            // goes (clearing only this episode's let an older one take its place), the
                            // title is remembered as removed so the Library pull doesn't bring it back, and
                            // the account rewinds it too (Stremio's own removal, synced to your other
                            // devices). The rows rebind from the progress flow. No Undo: a notice can't be
                            // reached with a remote.
                            act.lifecycleScope.launch {
                                try {
                                    // Finished even if the page goes meanwhile: half a removal would come back.
                                    withContext(NonCancellable) { repo.dismissContinueWatching(p) }
                                    Hud.show(activity, R.string.removed_continue)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    android.util.Log.w("Lumora", "remove from Continue watching failed", e)
                                    Hud.show(activity, R.string.tv_r3src_remove_failed)
                                }
                            }
                        })
                    }
                    TvMenu.show(activity, Titles.clean(look.title), look.line, items)
                }
            }
            // Loading stand-ins, and tiles that aren't a title (a row's end tile).
            else -> Unit
        }
    }
}
