package com.fahadali.lumora.tv.player

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.media3.common.text.Cue
import androidx.media3.ui.SubtitleView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.fahadali.lumora.player.SoundDelay
import com.fahadali.lumora.R
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.stremio.SubtitleItem
import com.fahadali.lumora.tv.RemoteFocus
import com.fahadali.lumora.tv.TV_BOLD
import com.fahadali.lumora.tv.TV_TITLE
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.TvFocus
import com.fahadali.lumora.tv.TvHaloList
import com.fahadali.lumora.tv.TvLight
import com.fahadali.lumora.tv.TvLit
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.Motion
import java.util.Locale

/**
 * The TV player's "Audio & subtitles" (2026-12-23, the owner: "our in player dialogs need a lot of love"): a dock along the
 * bottom, so the film stays in view, with four columns side by side:
 *
 *   Audio | Subtitles (one row per language) | that language's versions | Look (size, colour ... and timing)
 *
 * Left / Right go between the columns, Up / Down within one; nothing leaves the dock ([RemoteFocus.trap]). It opens on the
 * subtitles that are on. OK on a language turns it on with its best version (the film's own before a file from an addon),
 * so the versions are only for who wants another; the versions shown follow the language in focus. In Look, OK goes to the
 * next value, and a sample line over the film wears it; the real subtitles rise above the dock meanwhile ([onLift]).
 * Timing is offered for a file of ours only (the film's own tracks can't move): held OK repeats, faster after a second.
 *
 * Safe in any order: set* before or after [open], [open] while open (rows replaced in place, focus kept), [close] twice.
 * What is a language, what its versions are and which one OK takes: [TvDockRules], tested.
 */
class TvTracksPanel(private val activity: ComponentActivity, private val host: FrameLayout) {

    /** One choice. [key] must be unique within its list (a track id, a file's url). */
    data class Item(
        val key: String, val label: CharSequence, val detail: CharSequence? = null, val selected: Boolean = false,
        /** A track that is a file added to the film: the file's address. */
        val file: String? = null,
        /** Its lines are pictures (a Blu-ray's own): nothing about their look can be changed. */
        val picture: Boolean = false,
    )

    /** One language of addon subtitles. [addonGroups] builds these from the addons' answer. */
    data class Group(val key: String, val label: CharSequence, val items: List<Item>)

    /** One thing about how subtitles look: its [value] now, and [next] for OK. */
    class LookRow(val id: String, val title: String, val value: String?, val swatch: Int? = null, val next: () -> Unit)

    /** The look's rows as they are now, and a line drawn in it. */
    interface Look {
        fun rows(): List<LookRow>
        /** The user's look is on: a sample line shows it (not while the film's own is). */
        val mine: Boolean get() = true
        fun applyTo(view: SubtitleView)
    }

    private val ctx = host.context
    private var opened = false
    val isOpen: Boolean get() = opened

    /** The subtitles have to clear this much at the bottom (px; 0: the dock is gone). */
    var onLift: ((Int) -> Unit)? = null

    /** A sample line is up: the real ones step aside. */
    var onSample: ((Boolean) -> Unit)? = null

    private var audioItems: List<Item> = emptyList()
    private var filmSubs: List<Item> = emptyList()
    private var addonOffered = false
    private var addons: List<Group>? = null
    private var want: String? = null
    private var languages: List<TvDockRules.Language> = emptyList()
    /** The language whose versions are shown (its key). */
    private var shown: String? = null
    private var audioChoice: String? = null
    /** What is on: [TvDockRules.OFF], or a version's id. */
    private var choice = TvDockRules.OFF
    private var onAudio: ((Item) -> Unit)? = null
    private var onSubtitle: ((Item?) -> Unit)? = null
    private var onAddon: ((Item) -> Unit)? = null
    private var onClose: (() -> Unit)? = null
    private var isSecond: (Item) -> Boolean = { false }
    private var onSecond: ((Item?) -> Unit)? = null
    private var look: Look? = null
    private var syncMs: Long? = null
    private var onDelay: ((Long) -> Unit)? = null
    private var onReset: (() -> Unit)? = null
    private var opener: View? = null
    private var releaseTrap: (() -> Unit)? = null
    private val pace = TvPanelKit.Pace()
    private val press = TvPanelRules.SyncPress()
    private val back = TvPanelKit.BackKey(activity) { close() }
    private var at = SUBS

    private val columns: List<Column> = listOf(
        Column(R.string.tv_r3pnl_audio, R.drawable.tv_ic_volume),
        Column(R.string.tv_r3pnl_subtitles, R.drawable.tv_ic_subtitles),
        Column(R.string.tv_dock_versions, R.drawable.tv_ic_list),
        Column(R.string.tv_dock_look, R.drawable.tv_ic_text),
    )

    private val dock: LinearLayout = object : LinearLayout(ctx) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = handleKey(event) || super.dispatchKeyEvent(event)
    }.apply {
        orientation = LinearLayout.HORIZONTAL
        background = TvLit(TvLight::sheet).apply { cornerRadius = ctx.dp(32).toFloat() }
        // Swallows touches (they would reach the video), never a focus stop of its own.
        isClickable = true
        isFocusable = false
        visibility = View.GONE
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        clipChildren = false
        // The lists run off its foot: its round corners are theirs too.
        clipToOutline = true
        setPadding(ctx.dp(14), ctx.dp(18), ctx.dp(14), 0)
        columns.forEachIndexed { i, c -> addView(c.view, LinearLayout.LayoutParams(0, -1, WEIGHTS[i])) }
    }

    /** A line in the look being changed, as high over the dock as it will be over the film's foot. */
    private val sample = SubtitleView(ctx).apply {
        isVisible = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    init {
        host.addView(sample, FrameLayout.LayoutParams(-1, -1))
        host.addView(dock, FrameLayout.LayoutParams(-1, ctx.dp(DOCK_H_DP), Gravity.BOTTOM).apply { setMargins(ctx.dp(EDGE_DP), 0, ctx.dp(EDGE_DP), ctx.dp(EDGE_DP)) })
    }

    // ── From the player ──

    /** Up with the film's own tracks ([want]: the user's subtitle language, listed first). Again while open: replaced in place. */
    fun open(audio: List<Item>, subtitles: List<Item>, want: String?, onAudio: (Item) -> Unit, onSubtitle: (Item?) -> Unit, onClose: () -> Unit) {
        val t = PerfLog.now()
        this.want = want
        this.onAudio = onAudio
        this.onSubtitle = onSubtitle
        this.onClose = onClose
        audioItems = audio.distinctBy { it.key }
        filmSubs = subtitles.distinctBy { it.key }
        audioChoice = audioItems.firstOrNull { it.selected }?.key
        val track = filmSubs.firstOrNull { it.selected }?.let(TvDockRules::idOf)
        // A file just picked from the addons stays ticked while it is being attached.
        choice = track ?: choice.takeIf { opened && it.startsWith(TvDockRules.FILE) } ?: TvDockRules.OFF
        lay()
        if (opened) return
        opened = true
        opener = host.findFocus()?.takeIf { !TvPanelKit.inside(it, dock) }
        releaseTrap?.invoke()
        releaseTrap = RemoteFocus.trap(host, dock)
        back.arm()
        dock.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        dock.animate().cancel()
        dock.isVisible = true
        dock.translationY = ctx.dp(DOCK_H_DP + EDGE_DP).toFloat()
        dock.animate().translationY(0f).setDuration(280).setInterpolator(Motion.EMPHASIZED).start()
        onLift?.invoke(ctx.dp(DOCK_H_DP + EDGE_DP))
        columns.forEach { it.last = null }
        shown = (languages.firstOrNull { l -> l.versions.any { it.id == choice } } ?: languages.firstOrNull())?.key
        lay()
        enter(SUBS)
        PerfLog.log("tv tracks dock: ${audioItems.size} audio, ${filmSubs.size} subtitles, +${PerfLog.now() - t}ms")
    }

    /** The addons' subtitles: null while they are being asked, empty for none. OK on a file calls [onPick]. */
    fun setAddonSubtitles(groups: List<Group>?, onPick: (Item) -> Unit) {
        addonOffered = true
        addons = groups?.filter { it.items.isNotEmpty() }?.distinctBy { it.key }
        onAddon = onPick
        if (choice == TvDockRules.OFF && filmSubs.none { it.selected }) {
            addons?.firstNotNullOfOrNull { g -> g.items.firstOrNull { it.selected } }?.let { choice = TvDockRules.FILE + it.key }
        }
        lay()
    }

    /** Timing for the subtitles showing: [delayMs] null when they can't move. */
    fun setSync(delayMs: Long?, onDelay: (Long) -> Unit, onReset: () -> Unit) {
        // Timing came or went at the column's top: that is where it starts now.
        if ((delayMs == null) != (syncMs == null) && at != LOOK) columns[LOOK].last = null
        syncMs = delayMs
        this.onDelay = onDelay
        this.onReset = onReset
        lay()
    }

    /** The sound against the picture ([SoundDelay]), under the tracks: [ms] now. */
    fun setSoundDelay(ms: Long, onDelay: (Long) -> Unit) {
        soundMs = ms
        onSoundDelay = onDelay
        lay()
    }

    private var soundMs: Long? = null
    private var onSoundDelay: ((Long) -> Unit)? = null

    private fun nudgeSound(direction: Int) {
        val now = soundMs ?: return
        val next = SoundDelay.next(now, direction)
        if (next == now) return
        soundMs = next
        lay()
        onSoundDelay?.invoke(next)
    }

    /** A language's file can be shown over the subtitles that are on: [isIt] says whether it is, [onPick] switches it (null: off). */
    fun setSecond(isIt: (Item) -> Boolean, onPick: (Item?) -> Unit) {
        isSecond = isIt
        onSecond = onPick
        lay()
    }

    fun setLook(look: Look) {
        this.look = look
        lay()
    }

    fun close() {
        if (!opened) return
        opened = false
        back.disarm()
        releaseTrap?.invoke()
        releaseTrap = null
        showSample(false)
        onLift?.invoke(0)
        val o = opener
        opener = null
        val had = dock.findFocus() != null
        dock.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        // Focus goes home before the dock slides away (a focused view that hides drops focus anywhere).
        if (had && !(o != null && o.isShown && o.requestFocus())) dock.findFocus()?.clearFocus()
        dock.animate().cancel()
        dock.animate().translationY(ctx.dp(DOCK_H_DP + EDGE_DP).toFloat()).setDuration(200).setInterpolator(Motion.ACCELERATE)
            .withEndAction { if (!opened) dock.isVisible = false }.start()
        addonOffered = false
        addons = null
        look = null
        syncMs = null
        val done = onClose
        onClose = null
        onAudio = null
        onSubtitle = null
        onAddon = null
        onSecond = null
        onDelay = null
        onReset = null
        done?.invoke()
    }

    // ── What the columns say ──

    private fun lay() {
        languages = TvDockRules.languages(filmSubs, addons, want, ctx.getString(R.string.tv_dock_in_film))
        columns[AUDIO].submit(
            if (audioItems.isEmpty()) listOf(Row("n:audio", ctx.getString(R.string.tv_r3pnl_no_audio)))
            else audioItems.map { a -> Row(a.key, a.label.toString(), a.detail?.toString(), ticked = a.key == audioChoice) { pickAudio(a) } } +
                soundMs?.let { ms ->
                    listOf(
                        Row(SOUND_LATER, ctx.getString(R.string.tv_sound_later), value = SoundDelay.label(ms)) { },
                        Row(SOUND_EARLIER, ctx.getString(R.string.tv_sound_earlier)) { },
                    )
                }.orEmpty(),
        )
        columns[SUBS].submit(buildList {
            add(Row(TvDockRules.OFF, ctx.getString(R.string.off), ticked = choice == TvDockRules.OFF) { pick(null) })
            languages.forEach { l ->
                val on = l.versions.any { it.id == choice }
                add(Row(l.key, l.name, value = l.versions.size.takeIf { it > 1 }?.toString(), ticked = on) { if (!on) pick(TvDockRules.best(l, ctx.getString(R.string.tv_r3pl_forced))) })
            }
            if (addonOffered && addons == null) add(Row("n:asking", ctx.getString(R.string.tv_r3pnl_searching_addons)))
            else if (addonOffered && addons.isNullOrEmpty() && filmSubs.isEmpty()) add(Row("n:none", ctx.getString(R.string.tv_r3pnl_none_from_addons)))
        })
        layVersions()
        layLook()
    }

    private fun layVersions() {
        val l: TvDockRules.Language? = languages.firstOrNull { it.key == shown }
        columns[VERSIONS].title(l?.name)
        // Nothing to list for "Off": what the place is for, in it.
        if (l == null && languages.isNotEmpty()) columns[VERSIONS].submit(listOf(Row("n:versions", ctx.getString(R.string.tv_dock_pick_language))))
        else columns[VERSIONS].submit(buildList {
            // Over the one that is on: only a file from the addons can be read next to the film. First: a language can have thirty versions.
            val file = l?.versions?.firstOrNull { it.file && it.item.key.startsWith("http") }?.item
            if (file != null && onSecond != null) {
                val on = isSecond(file)
                add(Row(SECOND, ctx.getString(R.string.subs_second), ticked = on) {
                    onSecond?.invoke(if (on) null else file)
                    lay()
                })
            }
            l?.versions.orEmpty().forEach { v -> add(Row(v.id, v.label, v.detail, ticked = v.id == choice) { if (v.id != choice) pick(v) }) }
        })
    }

    /** The subtitles showing now have a look of their own, or no longer: its row comes or goes in place. */
    fun lookChanged() {
        if (isOpen) layLook()
    }

    private fun layLook() {
        columns[LOOK].title(ctx.getString(if (syncMs == null) R.string.tv_dock_look else R.string.tv_dock_timing_look))
        layLookRows()
    }

    private fun layLookRows(): Unit = columns[LOOK].submit(buildList {
        syncMs?.let { ms ->
            add(Row(LATER, ctx.getString(R.string.tv_dock_later), value = TvPanelRules.delayLabel(ms)) { })
            add(Row(EARLIER, ctx.getString(R.string.tv_dock_earlier)) { })
            if (ms != 0L) add(Row(RESET, ctx.getString(R.string.subs_sync_reset)) {
                syncMs = 0L
                enter(LOOK, LATER)
                layLook()
                onReset?.invoke()
            })
        }
        look?.rows().orEmpty().forEach { r ->
            add(Row(LOOKS + r.id, r.title, value = r.value, swatch = r.swatch) {
                r.next()
                // The film's own look came or went: the sample is for the user's.
                showSample(true)
                look?.applyTo(sample)
                layLook()
            })
        }
    })

    private fun pickAudio(a: Item) {
        if (a.key == audioChoice) return
        audioChoice = a.key
        lay()
        onAudio?.invoke(a)
    }

    /** [v] on (null: off). */
    private fun pick(v: TvDockRules.Version?) {
        choice = v?.id ?: TvDockRules.OFF
        lay()
        when {
            v == null -> onSubtitle?.invoke(null)
            // Added before: its track is there already.
            v.file -> filmSubs.firstOrNull { it.file == v.id.removePrefix(TvDockRules.FILE) }?.let { onSubtitle?.invoke(it) } ?: onAddon?.invoke(v.item)
            else -> onSubtitle?.invoke(v.item)
        }
    }

    // ── Keys ──

    private fun handleKey(e: KeyEvent): Boolean {
        if (!opened) return false
        val code = e.keyCode
        val id = columns[at].focusedId()
        // Earlier / later: OK nudges, held OK repeats (whole seconds after a second).
        if (TvPanelKit.isOk(code) && (id == LATER || id == EARLIER)) {
            if (e.action == KeyEvent.ACTION_DOWN) press.accept(e.downTime, e.eventTime, e.repeatCount)?.let { held -> nudge(if (id == LATER) 1 else -1, held) }
            return true
        }
        if (TvPanelKit.isOk(code) && (id == SOUND_LATER || id == SOUND_EARLIER)) {
            if (e.action == KeyEvent.ACTION_DOWN) press.accept(e.downTime, e.eventTime, e.repeatCount)?.let { nudgeSound(if (id == SOUND_LATER) 1 else -1) }
            return true
        }
        if (!TvPanelKit.isArrow(code)) return false
        if (e.action != KeyEvent.ACTION_DOWN || pace.tooSoon(e)) return true
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> columns[at].move(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> columns[at].move(1)
            else -> {
                if (at == SUBS) {
                    dock.removeCallbacks(follow)
                    follow.run()
                }
                val rtl = dock.layoutDirection == View.LAYOUT_DIRECTION_RTL
                val step = if ((code == KeyEvent.KEYCODE_DPAD_RIGHT) != rtl) 1 else -1
                // A column with nothing in it (Off has no versions) is stepped over.
                generateSequence(at + step) { it + step }.takeWhile { it in columns.indices }.firstOrNull { columns[it].any() }?.let { enter(it, if (it == VERSIONS) versionToEnter() else null) }
            }
        }
        return true
    }

    private fun nudge(direction: Int, heldMs: Long) {
        val v = syncMs ?: return
        val next = TvPanelRules.nudge(v, direction, heldMs)
        if (next == v) return
        syncMs = next
        layLook()
        onDelay?.invoke(next)
    }

    /** Into a column: [id], where you were in it, what is ticked, or its first row. */
    private fun enter(column: Int, id: String? = null) {
        at = column
        columns[column].enter(id)
        if (column != LOOK) showSample(false)
    }

    /** Among a language's versions: the one that is on, where you were, or the first of them. "Second language" stands over them, an Up away. */
    private fun versionToEnter(): String? {
        val l = languages.firstOrNull { it.key == shown } ?: return null
        val ids = l.versions.map { it.id }
        return choice.takeIf { it in ids } ?: columns[VERSIONS].last?.takeIf { it in ids } ?: ids.firstOrNull()
    }

    private fun showSample(wanted: Boolean) {
        val on = wanted && look?.mine != false
        if (sample.isVisible == on) return
        sample.isVisible = on
        onSample?.invoke(on)
        if (!on) return
        look?.applyTo(sample)
        sample.translationY = -ctx.dp(DOCK_H_DP + EDGE_DP).toFloat()
        val pictures = languages.flatMap { it.versions }.firstOrNull { it.id == choice }?.item?.picture == true
        sample.setCues(listOf(Cue.Builder().setText(ctx.getString(if (pictures) R.string.tv_dock_sample_picture else R.string.tv_dock_sample)).build()))
    }

    /** A language in focus: its versions beside it, once the focus rests. */
    private val follow = Runnable {
        val id = columns[SUBS].focusedId() ?: return@Runnable
        val now = id.takeIf { it != TvDockRules.OFF }
        if (now == shown) return@Runnable
        shown = now
        columns[VERSIONS].last = null
        // Another language's: put in at once (from empty), so Right right after it lands among the new ones.
        columns[VERSIONS].submit(null)
        layVersions()
    }

    // ── A column ──

    private data class Row(
        val id: String, val label: String, val detail: String? = null, val value: String? = null,
        val swatch: Int? = null, val ticked: Boolean = false, val onOk: (() -> Unit)? = null,
    ) {
        fun same(o: Row) = label == o.label && detail == o.detail && value == o.value && swatch == o.swatch && ticked == o.ticked && (onOk == null) == (o.onOk == null)
    }

    private inner class Column(titleRes: Int, icon: Int) {
        /** The row the focus was last on here. */
        var last: String? = null
        private val head = ctx.tvText(17f).apply { typeface = TV_TITLE; setText(titleRes) }
        private val adapter: Rows = Rows()
        private val list: TvHaloList = TvHaloList(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            this.adapter = this@Column.adapter
            itemAnimator = null
            isFocusable = false
            clipToPadding = false
            setPadding(ctx.dp(10), ctx.dp(6), ctx.dp(10), ctx.dp(18))
            addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ -> v.clipBounds = android.graphics.Rect(-ctx.dp(8), -ctx.dp(10), r - l + ctx.dp(8), b - t) }
        }
        private val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(20), 0, ctx.dp(10), ctx.dp(8))
            addView(ImageView(ctx).apply { setImageResource(icon); imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT2) }, LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20)))
            addView(head, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ctx.dp(10) })
        }
        val view: View = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(bar)
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        }

        fun title(text: String?) {
            head.text = text.orEmpty()
            bar.alpha = if (text == null) 0f else 1f
        }

        fun submit(rows: List<Row>?) = adapter.submitList(rows) {
            // Rows that came in above pushed the column down a little: with the focus elsewhere it shows what is on, or its top.
            if (!list.hasFocus()) (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(rows.orEmpty().indexOfFirst { it.ticked }.let { if (it < 4) 0 else it - 1 }, 0)
        }

        fun any(): Boolean = adapter.currentList.any { it.onOk != null }
        fun focusedId(): String? = list.focusedChild?.let { list.getChildAdapterPosition(it) }?.takeIf { it >= 0 }?.let { adapter.currentList.getOrNull(it)?.id }

        fun enter(id: String?) {
            val rows = adapter.currentList
            val pos = sequenceOf(id, last).filterNotNull().map { want -> rows.indexOfFirst { it.id == want && it.onOk != null } }.firstOrNull { it >= 0 }
                ?: rows.indexOfFirst { it.ticked && it.onOk != null }.takeIf { it >= 0 } ?: rows.indexOfFirst { it.onOk != null }
            // The list may be on its way in still (the first open): asked again until the row is there.
            if (pos >= 0) TvPanelKit.focusAt(list, pos) else list.post { if (opened && list.findFocus() == null && any()) enter(id) }
        }

        fun move(step: Int) {
            val rows = adapter.currentList
            val from = list.focusedChild?.let { list.getChildAdapterPosition(it) } ?: return enter(null)
            generateSequence(from + step) { it + step }.takeWhile { it in rows.indices }.firstOrNull { rows[it].onOk != null }?.let { TvPanelKit.focusAt(list, it) }
        }

        private inner class Rows : ListAdapter<Row, Holder>(object : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(a: Row, b: Row) = a.id == b.id
            override fun areContentsTheSame(a: Row, b: Row) = a.same(b)
            // Rebound in place: the row in focus keeps it.
            override fun getChangePayload(a: Row, b: Row): Any = Unit
        }) {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
                val swatch = View(ctx).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL } }
                val label = ctx.tvText(16f, TvColors.TEXT)
                val detail = ctx.tvText(12.5f, TvColors.TEXT2)
                val value = ctx.tvText(14f, TvColors.TEXT2)
                val tick = ImageView(ctx).apply { setImageResource(R.drawable.tv_ic_check); imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT) }
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ctx.dp(14), 0, ctx.dp(12), 0)
                    addView(swatch, LinearLayout.LayoutParams(ctx.dp(18), ctx.dp(18)).apply { marginEnd = ctx.dp(10) })
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(label)
                        addView(detail, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(2) })
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(value, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(8) })
                    addView(tick, LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20)).apply { marginStart = ctx.dp(8) })
                    layoutParams = RecyclerView.LayoutParams(-1, ctx.dp(48)).apply { bottomMargin = ctx.dp(4) }
                }
                val h = Holder(row, swatch, label, detail, value, tick)
                TvFocus.row(row, 18f, { restOf(h.row) }) { has ->
                    if (!has) return@row
                    last = h.row?.id
                    // The sample is for the look; timing is set by the film's own lines.
                    if (this@Column === columns[LOOK]) showSample(h.row?.id?.startsWith(LOOKS) == true)
                    if (this@Column === columns[SUBS]) {
                        dock.removeCallbacks(follow)
                        dock.postDelayed(follow, FOLLOW_MS)
                    }
                }
                // The row as it is now, not as it was when it was last drawn.
                row.setOnClickListener { this@Column.adapter.currentList.getOrNull(h.bindingAdapterPosition)?.onOk?.invoke() }
                return h
            }

            override fun onBindViewHolder(h: Holder, position: Int) {
                val r = getItem(position)
                h.row = r
                val note = r.onOk == null
                val v = h.itemView
                v.isFocusable = !note
                v.isClickable = !note
                fun words(t: android.widget.TextView, text: String?, ink: Int) {
                    t.text = text.orEmpty()
                    t.isVisible = !text.isNullOrBlank()
                    t.setTextColor(ink)
                    t.setTag(R.id.tv_saved_color, null)
                }
                words(h.label, r.label, if (note) TvColors.TEXT3 else TvColors.TEXT)
                h.label.typeface = if (r.ticked) TV_BOLD else android.graphics.Typeface.DEFAULT
                h.label.maxLines = if (note) 2 else 1
                words(h.detail, r.detail, TvColors.TEXT2)
                words(h.value, r.value, TvColors.TEXT2)
                h.tick.isVisible = r.ticked
                h.swatch.isVisible = r.swatch != null
                r.swatch?.let { c -> (h.swatch.background as GradientDrawable).setColor(c) }
                androidx.core.view.ViewCompat.setStateDescription(v, if (r.ticked) ctx.getString(R.string.tv_on) else null)
                if (v.isFocused) v.onFocusChangeListener?.onFocusChange(v, true)
                else (v.background as? GradientDrawable)?.setColor(restOf(r))
            }
        }

        private fun restOf(r: Row?): Int = if (r?.ticked == true) ColorUtils.blendARGB(TvLight.sheet, TvLight.accent, 0.26f) else 0
    }

    private class Holder(root: View, val swatch: View, val label: android.widget.TextView, val detail: android.widget.TextView, val value: android.widget.TextView, val tick: View) : RecyclerView.ViewHolder(root) {
        var row: Row? = null
    }

    companion object {
        private const val AUDIO = 0
        private const val SUBS = 1
        private const val VERSIONS = 2
        private const val LOOK = 3
        private val WEIGHTS = floatArrayOf(1.06f, 0.92f, 1.1f, 0.95f)
        private const val DOCK_H_DP = 318
        private const val EDGE_DP = 16
        private const val FOLLOW_MS = 120L
        private const val LATER = "s:later"
        private const val SOUND_LATER = "a:later"
        private const val SOUND_EARLIER = "a:earlier"
        private const val SECOND = "second"
        private const val EARLIER = "s:earlier"
        private const val RESET = "s:reset"
        private const val LOOKS = "l:"

        /**
         * The addons' subtitles as [setAddonSubtitles] takes them: one group per language, [want]
         * (the user's subtitle language) first, then by name ([TvPanelRules.byLanguage]); a file
         * per item, keyed by its url, "English 2" when a language has several, its addon in the
         * detail line. Duplicate urls are dropped.
         */
        fun addonGroups(context: Context, subs: List<SubtitleItem>, want: String?, detail: (SubtitleItem) -> String? = { it.source }): List<Group> =
            TvPanelRules.byLanguage(subs.distinctBy { it.url }, want, { it.lang }, { languageName(it) }).map { g ->
                val name = if (g.language.isEmpty()) context.getString(R.string.tv_r3pnl_other_language) else languageName(g.language)
                Group(
                    key = g.language.ifEmpty { "und" },
                    label = name,
                    items = g.items.mapIndexed { i, s ->
                        Item(
                            key = s.url,
                            label = if (g.items.size > 1) context.getString(R.string.tv_r3pnl_numbered, name, i + 1) else name,
                            detail = detail(s),
                        )
                    },
                )
            }

        /** "English", "Portuguese (Brazil)" (OpenSubtitles says "pob"), else the code in capitals. */
        fun languageName(code: String): String {
            val tag = when (code.lowercase(Locale.ROOT)) {
                "pob", "pb", "pt-br" -> "pt-BR"
                else -> code
            }
            return runCatching { Locale.forLanguageTag(tag).displayName }.getOrNull()
                ?.takeIf { it.isNotBlank() && !it.equals(tag, ignoreCase = true) }
                ?: code.uppercase(Locale.ROOT)
        }
    }
}
