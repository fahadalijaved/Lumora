package com.fahadali.lumora.tv

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.AirDates
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.stremio.Addon
import com.fahadali.lumora.data.stremio.SourcePrefs
import com.fahadali.lumora.data.stremio.SourceQuery
import com.fahadali.lumora.data.stremio.StreamInfo
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.StremioRepository
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Motion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

private sealed class Item {
    abstract val key: String

    data class Source(val s: StreamItem, val info: StreamInfo, val best: Boolean = false, val last: Boolean = false) : Item() {
        override val key get() = "${s.addonName}|${s.url ?: (s.infoHash + ":" + s.fileIdx)}|${s.title}|${s.name}"
    }

    /**
     * A line in the list (what's wrong, a way to ask again). [id] keeps its row while its words
     * change ("didn't answer" -> "asking again"): it rebinds in place and keeps the focus.
     */
    class Note(val text: String, val id: String, val action: (() -> Unit)?) : Item() {
        override val key get() = "note|$id"
        override fun equals(other: Any?) = other is Note && other.id == id && other.text == text
        override fun hashCode() = id.hashCode() * 31 + text.hashCode()
    }

    /** A grey row holding a source's place until the first answers come in (never focused). */
    data class Skeleton(val n: Int) : Item() {
        override val key get() = "skeleton|$n"
    }
}

/** Where one addon's answer stands on the Sources page. */
private enum class Phase { PENDING, OK, FAILED, RETRYING }

/** One stream addon of the title and what it said ([Phase]). */
private class Slot(val addon: Addon) {
    var phase = Phase.PENDING
    var items: List<StreamItem> = emptyList()
    /** When it first answered: its tab keeps that place, also after being asked again. */
    var order = Int.MAX_VALUE
    val name: String get() = addon.manifest.name
}

/** What an addon tab is: one with sources, one still searching, one that didn't answer. */
private enum class TabKind { NORMAL, PENDING, FAILED, RETRYING }

/**
 * Keeps the focused row at a fixed height in the list (a third of the way down) while the list moves
 * under it: no rows half-hidden at the edges, no jumps.
 */
private class KeylineLayoutManager(context: android.content.Context, private val keyline: Float) : LinearLayoutManager(context) {
    override fun requestChildRectangleOnScreen(parent: RecyclerView, child: View, rect: android.graphics.Rect, immediate: Boolean, focusedChildVisible: Boolean): Boolean {
        val dy = getDecoratedTop(child) - (paddingTop + ((parent.height - paddingTop - paddingBottom) * keyline).toInt())
        if (dy == 0) return false
        if (immediate) parent.scrollBy(0, dy) else parent.smoothScrollBy(0, dy, Motion.DECELERATE, 200)
        return true
    }
}

/**
 * Stremio sources on TV (2026-12-23, as the phone's sheet reads): the title's picture with its logo and details at the
 * foot on the left; on the right a panel in the page's own colour with the addons as chips and one calm line per source:
 * its quality and size first, what it is made of, and the file's name small under that ([TvSourceLines]).
 *
 * Built for the remote:
 *  - Left / Right anywhere in the list switches addon tab (no trip up to a filter bar);
 *  - Up from the first source goes to the tabs; the tabs pick as you move across them;
 *  - addons still searching show as dimmed tabs, and pop in as they answer; one that didn't
 *    answer keeps a tab saying so, and OK on it (or on its row) asks it again (R3-15, T31);
 *  - grey rows hold the list's place until the first answers come in;
 *  - focus starts on All and waits for you: once you've pressed a key, answers coming in never
 *    move it (R3-15, T35);
 *  - an episode that hasn't aired says when it does, and asks no addon (OK asks anyway);
 *  - the top source is marked Best, the one you used last time Last used;
 *  - pinned addons (hold OK on a tab) stay first, search narrows the list ("2160 bluray"),
 *    torrent-only sources stay one click away, and Refresh asks every addon again.
 */
object TvSources {

    private const val KEY_AUTOPLAY = "tv_autoplay_best"

    /** Grey rows until the first answer, and their height (about a source row's). */
    private const val SKELETONS = 5
    private const val ROW_DP = 72

    /** The picture's part of the page, and the panel's margin to the screen's edges. */
    private const val PANEL_START_DP = 372
    private const val PANEL_GAP_DP = 16
    private const val PANEL_PAD_DP = 16

    /** How far round the card's edge the light is when a source is found (the player's cover goes on from there). */
    private const val SEARCH_SHARE = 0.3f

    /** How long the Sources page stays behind the starting player before it is removed. */
    private const val HAND_OFF_MS = 900L

    private const val TYPE_ROW = 0
    private const val TYPE_SKELETON = 1

    fun autoplayEnabled(context: android.content.Context) = context.app.settings.prefs.getBoolean(KEY_AUTOPLAY, false)
    fun setAutoplay(context: android.content.Context, on: Boolean) = context.app.settings.prefs.edit().putBoolean(KEY_AUTOPLAY, on).apply()

    /** The page's look: artwork, logo / name and the lines under it. */
    class Look(
        val title: String,
        val subtitle: String?,
        val backdrop: String? = null,
        val logo: String? = null,
        val poster: String? = null,
    )

    /**
     * Play: straight into the best source when the user turned that on (a short "finding" screen
     * with a way out to the list), else the list.
     */
    fun play(activity: Activity, look: Look, type: String, id: String, playlistId: Long, rememberKey: String? = null, onPick: (StreamItem) -> Unit) {
        if (autoplayEnabled(activity)) autoPlay(activity, look, type, id, playlistId, rememberKey, onPick)
        else show(activity, look, type, id, playlistId, rememberKey, onPick)
    }

    /** The page's picture, and the logo / name and lines at its foot. */
    private fun header(ctx: Activity, look: Look, root: FrameLayout): Pair<LinearLayout, TextView> {
        val host = FrameLayout(ctx)
        root.addView(host, FrameLayout.LayoutParams(-1, -1))
        showArt(host, TvBackdrop(host, beside = true), look)
        // Never clips: a focused pill grows a little past its own bounds (the "Choose source" pill's
        // left edge was cut off).
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM; clipChildren = false; clipToPadding = false }
        val name = ctx.tvText(28f, bold = true, lines = 3).apply { text = look.title; typeface = TV_TITLE }
        val logo = ImageView(ctx).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_START
            maxWidth = ctx.dp(280)
            maxHeight = ctx.dp(110)
            isVisible = false
        }
        col.addView(logo, LinearLayout.LayoutParams(-2, -2))
        col.addView(name, LinearLayout.LayoutParams(-1, -2))
        showLogo(ctx, logo, name, look.logo)
        col.addView(ctx.tvText(16f, TvColors.TEXT2, lines = 2).apply { text = look.subtitle.orEmpty(); isVisible = !look.subtitle.isNullOrBlank() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(12) })
        // Read from the sofa: 15sp at 78% (it was 14sp at 55%, T36).
        val status = ctx.tvText(15f, TvColors.TEXT2, lines = 2)
        col.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(10) })
        return col to status
    }

    /**
     * The page's picture: the title's backdrop. Its poster only stands in when there is no backdrop
     * or it can't be had (a 404, offline), never as a first choice: a poster is portrait and has the
     * title in it, so TvBackdrop washes it into soft colours instead of stretching it (T35).
     */
    private fun showArt(host: View, backdrop: TvBackdrop, look: Look) {
        val wide = look.backdrop?.takeIf { it.isNotBlank() }
        val poster = look.poster?.takeIf { it.isNotBlank() && it != wide }
        if (wide == null) {
            backdrop.show(poster)
            return
        }
        backdrop.show(wide) { ok -> if (!ok && poster != null && host.isAttachedToWindow) backdrop.show(poster) }
    }

    /**
     * The title's logo over its name: at once when the hero already decoded it, else loaded bounded
     * like every logo (a TMDB "original" decodes to ~19 MB); the name stays until it is up.
     */
    private fun showLogo(ctx: Activity, logo: ImageView, name: TextView, url: String?) {
        if (url.isNullOrBlank()) return
        ArtPrefetch.memoryBitmap(ctx, url)?.let { bmp ->
            logo.setImageBitmap(bmp)
            logo.isVisible = true
            name.isVisible = false
            trim(ctx, logo)
            return
        }
        logo.load(url) {
            crossfade(false)
            size(1280, 480)
            scale(Scale.FIT)
            precision(Precision.INEXACT)
            listener(onSuccess = { _, _ ->
                logo.isVisible = true
                logo.alpha = 0f
                logo.animate().alpha(1f).setDuration(240).start()
                name.isVisible = false
                trim(ctx, logo)
            })
        }
    }

    /** The logo without the empty room its file has around it (the lines under it stood far off). */
    private fun trim(ctx: Activity, logo: ImageView) {
        val b = (logo.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return
        (ctx as ComponentActivity).lifecycleScope.launch {
            val cut = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { TvArt.ink(b) } ?: return@launch
            if (logo.isAttachedToWindow) logo.setImageBitmap(cut)
        }
    }

    /**
     * When the episode [id] airs, from its show's meta already here (memory or disk, never the
     * network: nothing waits on an addon for it). Null for a film, or when no copy is kept.
     */
    private suspend fun airDate(repo: StremioRepository, type: String, id: String): Long? {
        val show = TvSourcesRules.episodeShowId(type, id) ?: return null
        val meta = try {
            repo.savedMeta(type, show)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        return AirDates.parse(meta.videos.firstOrNull { it.id == id }?.released)
    }

    /** "Fri, 14 Nov" (as the title page writes air days). */
    private fun dayText(ctx: Activity, t: Long): String = android.text.format.DateUtils.formatDateTime(
        ctx, t,
        android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_WEEKDAY or
            android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_MONTH,
    )

    /** The status line's words for [st] ("12 sources · 1 addon didn't answer"). */
    private fun statusText(ctx: Activity, st: TvSourcesRules.Status, airsAt: Long?): String {
        val res = ctx.resources
        fun withTail(head: String): String {
            val tail = when {
                st.retrying > 0 -> res.getQuantityString(R.plurals.tv_r3src_status_retrying, st.retrying, st.retrying)
                st.failed > 0 -> res.getQuantityString(R.plurals.tv_r3src_status_failed, st.failed, st.failed)
                else -> return head
            }
            return ctx.getString(R.string.tv_r3src_status_join, head, tail)
        }
        return when (st.line) {
            TvSourcesRules.Line.CHECKING -> ""
            TvSourcesRules.Line.AIRS -> airsAt?.let { ctx.getString(R.string.tv_r3src_airs, dayText(ctx, it)) } ?: ctx.getString(R.string.not_out_yet)
            TvSourcesRules.Line.NO_ADDONS -> ctx.getString(R.string.tv_r3src_no_addons)
            TvSourcesRules.Line.SEARCHING -> ctx.getString(R.string.stremio_searching_n, st.answered, st.total)
            TvSourcesRules.Line.ALL_FAILED -> ctx.getString(R.string.tv_r3src_all_failed)
            TvSourcesRules.Line.ASKING_AGAIN -> ctx.getString(R.string.tv_r3src_asking_again)
            TvSourcesRules.Line.NONE_FOUND -> withTail(ctx.getString(R.string.tv_r3src_none_found))
            TvSourcesRules.Line.SOURCES -> withTail(res.getQuantityString(R.plurals.stremio_sources, st.sources, st.sources))
        }
    }

    /** A grey row holding a source's place until the first answers: opaque, a fixed height, never focused. */
    private fun skeletonRow(ctx: Activity): View {
        fun bone(w: Int, h: Int, radius: Int) = View(ctx).apply {
            background = GradientDrawable().apply { cornerRadius = ctx.dp(radius).toFloat(); setColor(TvLight.bone) }
            layoutParams = LinearLayout.LayoutParams(ctx.dp(w), ctx.dp(h))
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setPadding(ctx.dp(14), 0, ctx.dp(18), 0)
            background = GradientDrawable().apply { cornerRadius = ctx.dp(ROW_RADIUS_DP).toFloat(); setColor(TvLight.card) }
            addView(bone(TILE_W_DP, TILE_H_DP, 12))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(bone(180, 14, 7))
                addView(bone(290, 11, 6).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = ctx.dp(10) })
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(16) })
            layoutParams = RecyclerView.LayoutParams(-1, ctx.dp(ROW_DP)).apply { bottomMargin = ctx.dp(8) }
        }
    }

    private const val ROW_RADIUS_DP = 20f
    private const val TILE_W_DP = 68
    private const val TILE_H_DP = 42

    /** A camera copy's tile: Material's dark error container and its ink. */
    private const val CAM_FILL = 0xFF8C1D18.toInt()
    private const val CAM_INK = 0xFFF9DEDC.toInt()

    // ── Instant play ──

    private fun autoPlay(activity: Activity, look: Look, type: String, id: String, playlistId: Long, rememberKey: String?, onPick: (StreamItem) -> Unit) {
        val act = activity as ComponentActivity
        val ctx = activity
        val repo = ctx.app.stremioFor(playlistId)
        val root = FrameLayout(ctx).apply { alpha = 0f; isClickable = true; clipChildren = false }
        // The player's loading cover is this same card in the same place: from here to the film nothing jumps.
        val film = TvFilmCard(ctx).apply {
            words(look.title, look.subtitle)
            picture(look.backdrop, look.poster)
            logo(look.logo)
            waiting(true)
        }
        root.addView(film, FrameLayout.LayoutParams(-1, -1))
        // What it is doing ("Asking addons… 2 of 5"): one line, there from the start.
        val status = ctx.tvText(16f, TvColors.TEXT2).apply { setText(R.string.tv_finding_best) }
        val choose = ctx.tvPill(ctx.getString(R.string.tv_choose_source))
        val cancel = ctx.tvPill(ctx.getString(android.R.string.cancel))
        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            addView(status, LinearLayout.LayoutParams(-2, -2))
            addView(ctx.tvButtonRow(choose, cancel), LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(16) })
        }, FrameLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(TvFilmCard.FOOT_DP) })

        val overlay = TvOverlay(act, root)
        var job: Job? = null
        fun close(then: () -> Unit = {}) {
            job?.cancel()
            overlay.close { done -> root.animate().alpha(0f).setDuration(180).withEndAction { done(); then() }.start() }
        }
        /** The player starts at once; this page is removed behind it, unseen (no fade, no gap). */
        fun handOff(start: () -> Unit) {
            job?.cancel()
            start()
            root.postDelayed({ if (overlay.isOpen) overlay.close { done -> done() } }, HAND_OFF_MS)
        }
        choose.setOnClickListener { close { show(activity, look, type, id, playlistId, rememberKey, onPick) } }
        cancel.setOnClickListener { close() }
        overlay.onBack = { close() }
        overlay.open()
        root.animate().alpha(1f).setDuration(220).withEndAction { if (overlay.isOpen) overlay.hideBehind() }.start()
        choose.requestFocus()
        job = act.lifecycleScope.launch {
            // Not out yet: nothing to look for (the list says when it airs, and asks no addon).
            val airs = airDate(repo, type, id)
            if (AirDates.upcoming(airs)) {
                close { open(activity, look, type, id, playlistId, rememberKey, onPick, airs) }
                return@launch
            }
            val hint = rememberKey?.let { repo.recall(it) }
            val best = kotlinx.coroutines.withTimeoutOrNull(30_000) {
                repo.autoPick(type, id, hint) { answered, total ->
                    // Posted, as the player does it: the views are only touched on the main thread,
                    // after the pick's own step.
                    status.post {
                        if (overlay.isOpen && total > 0) {
                            status.text = ctx.getString(R.string.stremio_searching_n, answered, total)
                            film.progress(SEARCH_SHARE * answered / total)
                        }
                    }
                }
            }
            if (best != null) {
                status.text = StreamInfo.of(best).let { i -> (listOfNotNull(i.quality) + i.tags.take(2) + best.addonName).joinToString("  ·  ") }
                film.progress(SEARCH_SHARE)
                kotlinx.coroutines.delay(350)
                handOff { onPick(best) }
            } else {
                // Nothing playable picked itself: show everything that was found.
                close { show(activity, look, type, id, playlistId, rememberKey, onPick) }
            }
        }
    }

    // ── The list ──

    fun show(
        activity: Activity,
        look: Look,
        type: String,
        id: String,
        playlistId: Long,
        rememberKey: String? = null,
        onPick: (StreamItem) -> Unit,
    ) {
        open(activity, look, type, id, playlistId, rememberKey, onPick, knownAirs = null)
    }

    /** [show], and [knownAirs]: when the episode airs, when the caller already looked it up. */
    private fun open(
        activity: Activity,
        look: Look,
        type: String,
        id: String,
        playlistId: Long,
        rememberKey: String?,
        onPick: (StreamItem) -> Unit,
        knownAirs: Long?,
    ) {
        val act = activity as ComponentActivity
        val ctx = activity
        val repo = ctx.app.stremioFor(playlistId)
        val prefs = ctx.app.settings.prefs
        // This profile's pinned addons (the same set every automatic pick ranks by).
        val favorites = SourcePrefs.pins(prefs, repo.profileId).toMutableSet()
        /** The profile's main addon: its tab comes first and the page opens on it once it answers. */
        var main: String? = SourcePrefs.mainAddon(prefs, repo.profileId)
        /** The page has opened on the main addon's tab (once: after that, the user's moves rule). */
        var openedOnMain = false
        val metered = ctx.app.isMetered()
        val lastUsed = rememberKey?.let { repo.recall(it) }
        /** Every stream addon of the title and what it said, in the profile's order. */
        val slots = ArrayList<Slot>()
        var answerSeq = 0
        /** What the addons that answered sent, by name (two set-ups of one addon: both lists). Built by collate(). */
        val results = LinkedHashMap<String, List<StreamItem>>()
        /** Names with an addon that didn't answer (or is being asked again). */
        val failing = LinkedHashMap<String, Phase>()
        /** Of those, the ones with nothing to show: they get a tab of their own. */
        val troubled = LinkedHashMap<String, Phase>()
        /** Names asked again in this search that answered: their tab stays, even with nothing in it. */
        val retried = HashSet<String>()
        val retryJobs = ArrayList<Job>()
        /** Which search this is (Refresh starts a new one; a retry of the old one is ignored). */
        var generation = 0
        var airsAt = knownAirs
        /** Ask the addons even for an episode that hasn't aired (the user said so). */
        var askAnyway = false
        /** The episode's air date is being looked up (a moment, from disk): grey rows, no tabs yet. */
        var checking = false
        var startedAt = 0L
        var filter: String? = null
        var query = ""
        var showTorrents = false
        /**
         * A D-pad key or OK pressed since the page opened. From then on, answers coming in never
         * move the focus (the first answer pulled it back to the first row even after the user had
         * gone to the search field or a tab). Replaces the old `userMoved`, which was written on
         * every focus change, the page's own included, and read nowhere.
         */
        var keyPressed = false
        /** The user is moving through the list: late answers go below what's there (see render). */
        var navigated = false
        var frozen: Map<String, Int>? = null
        var frozenFilter: String? = null
        var frozenQuery = ""
        /** The tabs you can land on, in order (All first): Left / Right in the list walks them. */
        var landing: List<String?> = listOf(null)

        val root = object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                // Fresh presses only: the repeats of a hold that opened the page aren't the user
                // moving around in it.
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && TvSourcesRules.isMoveKey(event.keyCode)) keyPressed = true
                return super.dispatchKeyEvent(event)
            }
        }.apply { alpha = 0f; isClickable = true }
        val (left, status) = header(ctx, look, root)
        root.clipChildren = false
        root.addView(left, FrameLayout.LayoutParams(ctx.dp(PANEL_START_DP - 48 - 28), -1, Gravity.START).apply {
            marginStart = ctx.dp(48)
            topMargin = ctx.dp(40)
            bottomMargin = ctx.dp(36)
        })

        // ── Left: what this is, search, how to drive it ──
        val search = EditText(ctx).apply {
            hint = ctx.getString(R.string.tv_sources_search_hint)
            textSize = 16f
            setTextColor(TvColors.TEXT)
            setHintTextColor(TvColors.TEXT3)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.tv_ic_search, 0, 0, 0)
            compoundDrawablePadding = ctx.dp(10)
            compoundDrawableTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT2)
            setPadding(ctx.dp(16), 0, ctx.dp(16), 0)
            val bg = GradientDrawable().apply { cornerRadius = ctx.dp(24).toFloat(); setColor(0x33FFFFFF) }
            background = bg
            TvHalo.attach(this, ctx.dp(24).toFloat(), ctx.dp(16).toFloat())
            setOnFocusChangeListener { v, has ->
                TvHalo.light(v, if (has) 1f else 0f)
                bg.setColor(if (has) TvColors.FOCUS_FILL else 0x33FFFFFF)
                setTextColor(if (has) TvColors.ON_FOCUS else TvColors.TEXT)
                compoundDrawableTintList = android.content.res.ColorStateList.valueOf(if (has) TvColors.ON_FOCUS else TvColors.TEXT2)
            }
        }
        // Ask every addon again (an episode not out yet too: the user asked).
        val again = ctx.tvIconButton(R.drawable.tv_ic_refresh, ctx.getString(R.string.refresh))
        left.addView(TvHaloRow(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(search, LinearLayout.LayoutParams(0, ctx.dp(48), 1f))
            addView(again, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)).apply { marginStart = ctx.dp(10) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(22) })
        // A hint: 13sp, and TEXT3 is right for it (T36).
        left.addView(ctx.tvText(13f, TvColors.TEXT3, lines = 2).apply { setText(R.string.tv_sources_keys) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(14) })

        // ── Right: a panel, the addons as chips over the sources ──
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            val r = ctx.dp(28).toFloat()
            // Down to the screen's foot, where the list runs off: no corner to clip rows to.
            background = GradientDrawable().apply { cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f); setColor(TvLight.sheet) }
        }
        root.addView(panel, FrameLayout.LayoutParams(-1, -1).apply {
            marginStart = ctx.dp(PANEL_START_DP)
            topMargin = ctx.dp(PANEL_GAP_DP)
            marginEnd = ctx.dp(PANEL_GAP_DP)
        })
        val tabRow = TvHaloRow(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(PANEL_PAD_DP), ctx.dp(16), ctx.dp(PANEL_PAD_DP), ctx.dp(10))
        }
        val tabs = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            isFocusable = false
            isSmoothScrollingEnabled = true
            addView(tabRow)
            // Never over the picture beside the panel; a chip's glow keeps its room above and below.
            addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ -> v.clipBounds = android.graphics.Rect(0, -ctx.dp(16), r - l, b - t + ctx.dp(16)) }
        }
        panel.addView(tabs, LinearLayout.LayoutParams(-1, -2))
        val list = TvHaloList(ctx).apply {
            layoutManager = KeylineLayoutManager(ctx, 0.28f)
            itemAnimator = null
            clipChildren = true
            clipToPadding = false
            setPadding(ctx.dp(PANEL_PAD_DP), ctx.dp(8), ctx.dp(PANEL_PAD_DP), ctx.dp(60))
            isFocusable = false
            setItemViewCacheSize(8)
            // Drawing outside the list (for the focused row's highlight) let rows scrolled up show on
            // top of the addon tabs (seen on the Mi TV): clipped to the panel.
            addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
                v.clipBounds = android.graphics.Rect(0, -ctx.dp(8), r - l, b - t)
            }
        }
        panel.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))

        lateinit var render: () -> Unit
        lateinit var cycle: (Int) -> Boolean
        lateinit var focusTab: () -> Unit
        var toSearch: () -> Boolean = { false }
        /** The row last in focus (Right from the search field goes back to it). */
        var lastRow: View? = null
        lateinit var load: () -> Unit
        lateinit var retry: (List<Slot>) -> Unit
        val batch = Runnable { render() }

        val overlay = TvOverlay(act, root)
        var job: Job? = null
        fun close(then: () -> Unit = {}) {
            job?.cancel()
            retryJobs.forEach { it.cancel() }
            retryJobs.clear()
            list.removeCallbacks(batch)
            overlay.close { done -> root.animate().alpha(0f).setDuration(180).withEndAction { done(); then() }.start() }
        }

        /** The player starts at once; this page is removed behind it, unseen (no fade, no gap). */
        fun handOff(start: () -> Unit) {
            job?.cancel()
            retryJobs.forEach { it.cancel() }
            retryJobs.clear()
            list.removeCallbacks(batch)
            start()
            root.postDelayed({ if (overlay.isOpen) overlay.close { done -> done() } }, HAND_OFF_MS)
        }

        /** The first row that can take the focus (grey rows can't); false: none yet. */
        fun focusList(): Boolean {
            for (i in 0 until list.childCount) {
                val c = list.getChildAt(i)
                if (c.isFocusable && c.isShown) return c.requestFocus()
            }
            return false
        }

        class Holder(
            row: LinearLayout,
            /** The quality ("4K"), or a play glyph when the source doesn't say. */
            val tile: TextView, val glyph: ImageView, val tileBox: View,
            val head: LinearLayout, val size: TextView, val facts: TextView, val release: TextView,
            val side: LinearLayout, val addon: TextView, val quiet: TextView,
        ) : RecyclerView.ViewHolder(row) {
            var item: Item? = null
        }
        class Bone(v: View) : RecyclerView.ViewHolder(v)

        val adapter = object : androidx.recyclerview.widget.ListAdapter<Item, RecyclerView.ViewHolder>(object : androidx.recyclerview.widget.DiffUtil.ItemCallback<Item>() {
            override fun areItemsTheSame(a: Item, b: Item) = a.key == b.key
            override fun areContentsTheSame(a: Item, b: Item) = a == b
        }) {
            override fun getItemViewType(position: Int) = if (getItem(position) is Item.Skeleton) TYPE_SKELETON else TYPE_ROW

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                if (viewType == TYPE_SKELETON) return Bone(skeletonRow(ctx))
                val tile = ctx.tvTag("").apply { textSize = 16f; typeface = TV_TITLE; gravity = Gravity.CENTER; setPadding(0, 0, 0, 0) }
                val glyph = ImageView(ctx).apply {
                    setImageResource(R.drawable.tv_ic_play)
                    imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT)
                }
                val tileBox = FrameLayout(ctx).apply {
                    addView(tile, FrameLayout.LayoutParams(-1, -1))
                    addView(glyph, FrameLayout.LayoutParams(ctx.dp(22), ctx.dp(22), Gravity.CENTER))
                }
                val size = ctx.tvText(17f, TvColors.TEXT, bold = true)
                val facts = ctx.tvText(15f, TvColors.TEXT2)
                val head = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(size, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(12) })
                    addView(facts, LinearLayout.LayoutParams(0, -2, 1f))
                }
                // The head says what it is, the tail who made it: the middle is what goes.
                val release = ctx.tvText(13f, TvColors.TEXT3).apply { ellipsize = TextUtils.TruncateAt.MIDDLE }
                val words = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(head, LinearLayout.LayoutParams(-1, -2))
                    addView(release, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(6) })
                }
                val addon = ctx.tvText(14f, TvColors.TEXT2).apply { maxWidth = ctx.dp(130) }
                val quiet = ctx.tvText(13f, TvColors.TEXT3)
                val side = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.END
                    addView(addon, LinearLayout.LayoutParams(-2, -2))
                    addView(quiet, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(6) })
                }
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = ctx.dp(ROW_DP)
                    setPadding(ctx.dp(14), ctx.dp(8), ctx.dp(18), ctx.dp(8))
                    addView(tileBox, LinearLayout.LayoutParams(ctx.dp(TILE_W_DP), ctx.dp(TILE_H_DP)).apply { marginEnd = ctx.dp(16) })
                    addView(words, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(side, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(14) })
                    layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(8) }
                }
                val h = Holder(row, tile, glyph, tileBox, head, size, facts, release, side, addon, quiet)
                // Opaque (it was 80% over the backdrop: every row blended, ~30 ms frames on the Mi TV).
                TvFocus.row(row, ROW_RADIUS_DP) { has -> if (has) lastRow = row }
                row.setOnKeyListener { _, code, e ->
                    if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                    if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) navigated = true
                    when (code) {
                        // Left / Right: previous / next addon tab, right from the list.
                        KeyEvent.KEYCODE_DPAD_LEFT -> cycle(-1)
                        KeyEvent.KEYCODE_DPAD_RIGHT -> cycle(1)
                        // Up from the first source: the tabs.
                        KeyEvent.KEYCODE_DPAD_UP -> if (h.bindingAdapterPosition == 0) { focusTab(); true } else false
                        else -> false
                    }
                }
                row.setOnClickListener {
                    when (val it = h.item) {
                        is Item.Note -> it.action?.invoke()
                        is Item.Source -> {
                            val st = it.s
                            when {
                                st.playable -> handOff { onPick(st) }
                                !st.externalUrl.isNullOrBlank() -> runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(st.externalUrl))) }
                                else -> android.widget.Toast.makeText(ctx, R.string.stremio_torrent_only, android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                        is Item.Skeleton, null -> Unit
                    }
                }
                return h
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val h = holder as? Holder ?: return
                val item = getItem(position)
                h.item = item
                val row = h.itemView
                // Its marks from the last time: everything after the size but the facts.
                while (h.head.childCount > 2) h.head.removeViewAt(1)
                fun words(v: TextView, text: String?, color: Int) {
                    v.text = text.orEmpty()
                    v.isVisible = !text.isNullOrBlank()
                    v.setTextColor(color)
                    // The colour just set is its resting one now: the focus tint saved the one the row had when it was
                    // first focused (a note's TEXT2 came back on a source).
                    v.setTag(R.id.tv_saved_color, null)
                }
                when (item) {
                    is Item.Note -> {
                        h.tileBox.isVisible = false
                        h.side.isVisible = false
                        words(h.size, null, TvColors.TEXT)
                        h.facts.maxLines = 4
                        words(h.facts, item.text, TvColors.TEXT2)
                        words(h.release, null, TvColors.TEXT3)
                        row.alpha = 1f
                    }
                    is Item.Source -> {
                        val st = item.s
                        val info = item.info
                        val torrentOnly = !st.playable && st.externalUrl.isNullOrBlank()
                        val lines = TvSourceLines.of(st, info)
                        h.tileBox.isVisible = true
                        h.glyph.isVisible = lines.badge == null
                        val (fill, ink) = when {
                            lines.cam -> CAM_FILL to CAM_INK
                            info.resolution >= 4 -> androidx.core.graphics.ColorUtils.blendARGB(TvLight.card, TvLight.accent, 0.30f) to TvColors.TEXT
                            else -> TvLight.bone to TvColors.TEXT
                        }
                        (h.tile.background as GradientDrawable).apply { cornerRadius = ctx.dp(12).toFloat(); setColor(fill) }
                        h.tile.setTag(R.id.tv_tag_rest, fill)
                        words(h.tile, lines.badge, ink)
                        h.tile.isVisible = true
                        fun mark(text: String, fill: Int, ink: Int = TvColors.TEXT) =
                            h.head.addView(ctx.tvTag(text, fill, ink), h.head.childCount - 1, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(10) })
                        if (item.best) mark(ctx.getString(R.string.tv_best), TvLight.accent, TvLight.onAccent)
                        if (item.last) mark(ctx.getString(R.string.tv_last_used), TvLight.bone)
                        if (info.dvUnsupported) mark(ctx.getString(R.string.dv_unsupported), CAM_FILL, CAM_INK)
                        words(h.size, lines.size, TvColors.TEXT)
                        h.facts.maxLines = 1
                        words(h.facts, lines.facts, TvColors.TEXT2)
                        // It keeps its room: it is what pushes the marks to the start.
                        h.facts.isVisible = true
                        words(h.release, lines.release, TvColors.TEXT3)
                        words(h.addon, if (filter == null) (if (st.addonName in favorites) "★ ${st.addonName}" else st.addonName) else null, TvColors.TEXT2)
                        // In the debrid cache: seeders say nothing about it any more.
                        words(h.quiet, if (info.cached == true) ctx.getString(R.string.sources_instant)
                            else if (info.cached == false) ctx.getString(R.string.tv_source_slow)
                            else info.seeds?.let { ctx.resources.getQuantityString(R.plurals.tv_seeds, it, it) }, TvColors.TEXT3)
                        h.side.isVisible = h.addon.isVisible || h.quiet.isVisible
                        row.alpha = if (torrentOnly) 0.55f else 1f
                    }
                    is Item.Skeleton -> Unit
                }
                // Rebound while focused: keep its dark-on-white look for the new text.
                if (row.isFocused) row.onFocusChangeListener?.onFocusChange(row, true)
            }
        }
        list.adapter = adapter

        // A raw torrent only when torrents are on (Settings): it streams through the on-device engine,
        // which writes the whole file to the TV (it ran out of storage mid-film). Off: hidden behind
        // the "show them anyway" note like any other source Lumora can't play directly.
        val torrentsOk = !SourcePrefs.torrentsBlocked(prefs, metered)
        fun usable(s: StreamItem) = s.direct || !s.externalUrl.isNullOrBlank() || (s.torrent && torrentsOk)
        fun matches(s: StreamItem, i: StreamInfo) = SourceQuery.matches(query, i.title, s.name, s.title, s.filename, s.addonName, i.quality)

        /** results / failing / troubled from the slots, in the order the addons first answered. */
        fun collate() {
            results.clear()
            failing.clear()
            troubled.clear()
            val answered = slots.filter { it.phase != Phase.PENDING }.sortedBy { it.order }
            answered.filter { it.phase == Phase.OK }.forEach { s -> results[s.name] = results[s.name].orEmpty() + s.items }
            answered.filter { it.phase == Phase.FAILED || it.phase == Phase.RETRYING }.forEach { s ->
                failing[s.name] = if (failing[s.name] == Phase.RETRYING || s.phase == Phase.RETRYING) Phase.RETRYING else Phase.FAILED
            }
            failing.forEach { (name, phase) ->
                val something = results[name].orEmpty().any { showTorrents || usable(it) }
                if (!something) troubled[name] = phase
            }
        }

        /** The addons with a tab of sources: something to show, or asked again and answered. */
        fun visibleAddons(): List<String> {
            val v = results.filter { (k, l) -> (if (showTorrents) l else l.filter(::usable)).isNotEmpty() || (k in retried && k !in troubled) }.keys
            return v.sortedWith(compareByDescending<String> { it == main }.thenByDescending { it in favorites })
        }

        var tabsKey = ""
        fun tabView(label: String, key: String?, count: Int?, kind: TabKind): TextView = TextView(ctx).apply {
            val star = when {
                key != null && key == main -> "◆  "
                key != null && key in favorites -> "★  "
                else -> ""
            }
            text = when (kind) {
                TabKind.PENDING -> "$label  …"
                // The ways to ask again are said by its row; the chip shows the arrow.
                TabKind.FAILED -> star + label
                TabKind.RETRYING -> star + ctx.getString(R.string.tv_r3src_tab_retrying, label)
                else -> if (count != null) "$star$label  $count" else label
            }
            textSize = 15f
            typeface = TV_BOLD
            gravity = Gravity.CENTER
            setPadding(ctx.dp(18), 0, ctx.dp(18), 0)
            tag = key ?: ""
            if (kind == TabKind.PENDING) {
                // Still searching: dimmed (TEXT3 is for pending things) and passed over by the focus.
                setTextColor(TvColors.TEXT3)
                background = GradientDrawable().apply { cornerRadius = ctx.dp(20).toFloat(); setColor(TvLight.card) }
                isFocusable = false
                return@apply
            }
            if (kind == TabKind.FAILED) {
                contentDescription = ctx.getString(R.string.tv_r3src_tab_failed, label)
                val icon = androidx.core.content.ContextCompat.getDrawable(ctx, R.drawable.tv_ic_refresh)?.mutate()?.apply { setBounds(0, 0, ctx.dp(18), ctx.dp(18)) }
                setCompoundDrawablesRelative(null, null, icon, null)
                compoundDrawablePadding = ctx.dp(8)
                compoundDrawableTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT2)
            }
            fun rest() = if (filter == key) androidx.core.graphics.ColorUtils.blendARGB(TvLight.sheet, TvLight.accent, 0.34f) else TvLight.card
            val bg = GradientDrawable().apply { cornerRadius = ctx.dp(20).toFloat(); setColor(rest()) }
            background = bg
            TvHalo.attach(this, ctx.dp(20).toFloat(), ctx.dp(14).toFloat())
            setTextColor(if (filter == key) TvColors.TEXT else TvColors.TEXT2)
            isFocusable = true
            setOnFocusChangeListener { v, has ->
                val sel = filter == key
                TvHalo.light(v, if (has) 1f else 0f)
                bg.setColor(if (has) TvColors.FOCUS_FILL else rest())
                setTextColor(if (has) TvColors.ON_FOCUS else if (sel) TvColors.TEXT else TvColors.TEXT2)
                compoundDrawableTintList = android.content.res.ColorStateList.valueOf(if (has) TvColors.ON_FOCUS else TvColors.TEXT2)
                // The tabs pick as you move across them (posted: never rebuilt from inside a focus change).
                if (has && filter != key) { filter = key; list.post { render() } }
            }
            setOnClickListener {
                when (kind) {
                    // Didn't answer: ask that addon again; the focus stays on its tab.
                    TabKind.FAILED -> retry(slots.filter { it.name == key && it.phase == Phase.FAILED })
                    else -> list.post { focusList() }
                }
            }
            setOnKeyListener { v, code, e ->
                if (e.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_LEFT && tabRow.indexOfChild(v) == 0) return@setOnKeyListener toSearch()
                if (code != KeyEvent.KEYCODE_DPAD_DOWN || e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                // Nothing to go down to yet (grey rows): the focus waits on the tab.
                focusList()
                true
            }
            // Hold OK on an addon's tab: make it the main addon (first tab, the page opens on it, picks
            // rank it first) or pin / unpin it.
            if (key != null) setOnLongClickListener {
                val isMain = key == main
                val pinned = key in favorites
                TvMenu.show(ctx, key, null, listOf(
                    TvMenu.Item(ctx.getString(if (isMain) R.string.tv_main_addon_clear else R.string.tv_main_addon_make), R.drawable.tv_ic_check) {
                        main = if (isMain) null else key
                        SourcePrefs.setMainAddon(prefs, repo.profileId, main)
                        if (main != null) favorites.add(key)
                        SourcePrefs.setPins(prefs, repo.profileId, favorites.toSet())
                        tabsKey = ""
                        render()
                    },
                    TvMenu.Item(ctx.getString(if (pinned) R.string.tv_unpin_addon else R.string.tv_pin_addon), R.drawable.tv_ic_add) {
                        if (pinned) favorites.remove(key) else favorites.add(key)
                        if (pinned && key == main) { main = null; SourcePrefs.setMainAddon(prefs, repo.profileId, null) }
                        SourcePrefs.setPins(prefs, repo.profileId, favorites.toSet())
                        tabsKey = ""
                        render()
                    },
                ))
                true
            }
        }

        focusTab = {
            val i = (0 until tabRow.childCount).firstOrNull { tabRow.getChildAt(it).tag == (filter ?: "") && tabRow.getChildAt(it).isFocusable } ?: 0
            tabRow.getChildAt(i)?.requestFocus()
        }

        cycle = { step ->
            val keys = landing
            val i = keys.indexOf(filter).coerceAtLeast(0) + step
            if (i in keys.indices) {
                filter = keys[i]
                render()
                list.scrollToPosition(0)
                // A tab with nothing to land on yet (grey rows): its tab takes the focus.
                list.post { if (!focusList()) focusTab() }
                // Keep the chosen tab in view.
                (0 until tabRow.childCount).map { tabRow.getChildAt(it) }.firstOrNull { it.tag == (filter ?: "") }?.let { tabs.smoothScrollTo(maxOf(0, it.left - ctx.dp(40)), 0) }
            }
            true
        }

        retry = { which ->
            val ask = which.filter { it.phase == Phase.FAILED }
            if (ask.isNotEmpty()) {
                val gen = generation
                ask.forEach { it.phase = Phase.RETRYING }
                render()
                ask.forEach { s ->
                    val t = PerfLog.now()
                    retryJobs += act.lifecycleScope.launch {
                        // The addon as the profile has it now (streamResultFrom matches it by identity).
                        val addon = repo.addons.value.firstOrNull { it == s.addon } ?: s.addon
                        val r = try {
                            repo.streamResultFrom(addon, type, id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            StremioRepository.AddonResult.Failed(addon)
                        }
                        // Refresh started a new search meanwhile: this answer belongs to the old one.
                        if (gen != generation) return@launch
                        when (r) {
                            is StremioRepository.AddonResult.Ok -> {
                                s.phase = Phase.OK
                                s.items = r.items
                                retried += s.name
                            }
                            is StremioRepository.AddonResult.Failed -> s.phase = Phase.FAILED
                        }
                        PerfLog.log("tv sources $type:$id: asked ${s.name} again: ${if (s.phase == Phase.OK) "${s.items.size} sources" else "no answer"} +${PerfLog.now() - t}ms")
                        render()
                    }
                }
            }
        }

        render = {
            collate()
            val notOut = !askAnyway && AirDates.upcoming(airsAt)
            val pendingN = if (notOut) 0 else slots.count { it.phase == Phase.PENDING }
            val playable = results.values.sumOf { l -> l.count(::usable) }
            val torrents = results.values.sumOf { l -> l.count { !usable(it) } }
            val st = TvSourcesRules.status(
                total = slots.size,
                pending = pendingN,
                failed = slots.count { it.phase == Phase.FAILED },
                retrying = slots.count { it.phase == Phase.RETRYING },
                sources = playable,
                anyItems = results.values.any { it.isNotEmpty() },
                notOutYet = notOut,
                checking = checking,
            )
            status.text = statusText(ctx, st, airsAt)
            val searching = st.line == TvSourcesRules.Line.SEARCHING || st.line == TvSourcesRules.Line.CHECKING
            val visible = results.mapValues { (_, l) -> if (showTorrents) l else l.filter(::usable) }.filterValues { it.isNotEmpty() }
            // A tab that went: back to All. One that didn't answer (or was asked again) keeps its list.
            val was = filter
            if (was != null && was !in visible && was !in troubled && was !in retried) filter = null
            var openingOnMain = false
            main?.let { m ->
                if (!openedOnMain && !keyPressed && filter == null && !visible[m].isNullOrEmpty()) {
                    openedOnMain = true
                    openingOnMain = true
                    filter = m
                }
            }

            // Tabs: rebuilt only when they change (focus stays where it is).
            val shownNames = visibleAddons()
            val counts = shownNames.map { k -> k to visible[k].orEmpty().count { matches(it, StreamInfo.of(it)) } }
            val trouble: List<Pair<String, Phase>> = if (notOut) emptyList() else troubled.entries.map { it.key to it.value }.sortedByDescending { it.first in favorites }
            val pending: List<String> = if (notOut || checking) emptyList()
            else slots.filter { it.phase == Phase.PENDING }.map { it.name }.distinct().filter { it !in results && it !in failing }
            landing = listOf<String?>(null) + shownNames + trouble.map { it.first }
            val tKey = counts.joinToString("|") { "${it.first}:${it.second}:${it.first in favorites}" } + "|" +
                trouble.joinToString("|") { "${it.first}:${it.second}:${it.first in favorites}" } + "|" + filter + "|" + pending
            if (tKey != tabsKey) {
                tabsKey = tKey
                // Opening on the main addon: a focused tab moves to its tab (focusing "All" again would
                // pick All, as tabs pick when focused).
                val focusedTag = tabRow.findFocus()?.tag?.let { if (openingOnMain) filter ?: "" else it }
                tabRow.removeAllViews()
                fun add(v: View) = tabRow.addView(v, LinearLayout.LayoutParams(-2, ctx.dp(40)).apply { marginEnd = ctx.dp(8) })
                add(tabView(ctx.getString(R.string.all_sources), null, counts.sumOf { it.second }.takeIf { it > 0 }, TabKind.NORMAL))
                counts.forEach { (name, n) -> add(tabView(name, name, n, TabKind.NORMAL)) }
                trouble.forEach { (name, phase) -> add(tabView(name, name, null, if (phase == Phase.RETRYING) TabKind.RETRYING else TabKind.FAILED)) }
                pending.forEach { add(tabView(it, it, null, TabKind.PENDING)) }
                if (focusedTag != null) {
                    val kept = (0 until tabRow.childCount).map { tabRow.getChildAt(it) }.firstOrNull { it.tag == focusedTag && it.isFocusable }
                    // Its tab went: All keeps the focus (it never falls out of the page).
                    (kept ?: tabRow.getChildAt(0))?.requestFocus()
                }
            }

            val out = ArrayList<Item>()
            var leftOut = 0
            when {
                // Not out yet: when it airs, and a way to ask anyway. No addon was asked.
                notOut -> out += Item.Note(ctx.getString(R.string.tv_r3src_note_airs), "airs") { askAnyway = true; load() }
                checking -> repeat(SKELETONS) { out += Item.Skeleton(it) }
                else -> {
                    val all = visible.filterKeys { filter == null || it == filter }.values.flatten().map { it to StreamInfo.of(it) }
                    // The rules every automatic pick uses (camera copies and the user's filters out unless
                    // nothing else is left; within the quality cap, pins, the chosen order), so "Best" here
                    // is what Instant play would choose.
                    val (pool, hidden) = SourcePrefs.visible(prefs, all, metered)
                    leftOut = hidden
                    val shown = pool.filter { (s, i) -> matches(s, i) }
                        .sortedWith(SourcePrefs.comparator(prefs, SourcePrefs.pinned(prefs, repo.profileId), metered))
                    fun same(a: StreamItem, b: StreamItem?) = b != null && a.addonName == b.addonName &&
                        ((a.url != null && a.url == b.url) || (a.infoHash != null && a.infoHash == b.infoHash && a.fileIdx == b.fileIdx))
                    // The source used last time leads (marked), then the rest best first.
                    val lastIndex = shown.indexOfFirst { same(it.first, lastUsed) }
                    var ordered = if (lastIndex > 0) listOf(shown[lastIndex]) + shown.filterIndexed { i, _ -> i != lastIndex } else shown
                    fun keyOf(x: StreamItem) = "${x.addonName}|${x.url ?: (x.infoHash + ":" + x.fileIdx)}|${x.title}|${x.name}"
                    // "Best" is the top of the real order, wherever it sits.
                    val bestKey = shown.firstOrNull()?.first?.let(::keyOf)?.takeIf { filter == null && query.isBlank() }
                    // Moving through the list (or in it after a key press, e.g. OK on "ask it again"):
                    // what's there keeps its place and late answers come in below. Re-sorted every
                    // 300 ms, rows jumped in above the focused one and the list moved under the user
                    // (seen on the Mi TV). A new tab or search sorts afresh.
                    val sameView = filter == frozenFilter && query == frozenQuery
                    if (TvSourcesRules.keepPlaces(sameView, navigated, keyPressed, list.hasFocus())) {
                        ordered = TvSourcesRules.inPlaces(ordered, frozen) { keyOf(it.first) }
                    }
                    frozen = ordered.mapIndexed { i, p -> keyOf(p.first) to i }.toMap()
                    frozenFilter = filter
                    frozenQuery = query
                    ordered.forEach { (s, info) -> out += Item.Source(s, info, best = keyOf(s) == bestKey, last = same(s, lastUsed)) }
                    // Nothing to show yet and still asking: grey rows hold the list's place.
                    if (ordered.isEmpty() && searching && filter == null && query.isBlank()) repeat(SKELETONS) { out += Item.Skeleton(it) }
                    if (shown.isEmpty() && pool.isNotEmpty() && query.isNotBlank()) out += Item.Note(ctx.getString(R.string.sources_no_match, query.trim()), "nomatch", null)
                    when (st.line) {
                        TvSourcesRules.Line.NO_ADDONS -> out += Item.Note(ctx.getString(R.string.stremio_no_stream_addons), "noaddons", null)
                        TvSourcesRules.Line.ALL_FAILED ->
                            out += Item.Note(ctx.getString(R.string.tv_r3src_note_all_failed), "allfailed") { retry(slots.filter { it.phase == Phase.FAILED }) }
                        TvSourcesRules.Line.ASKING_AGAIN -> out += Item.Note(ctx.getString(R.string.tv_r3src_asking_again), "allfailed", null)
                        else -> {
                            // An addon that didn't answer: a row saying so in its own tab, and on All once
                            // the search is over. OK on it asks that addon again.
                            failing.filter { (name, _) -> if (filter == null) !searching else name == filter }.forEach { (name, phase) ->
                                out += if (phase == Phase.RETRYING) Item.Note(ctx.getString(R.string.tv_r3src_note_retrying, name), "failed|$name", null)
                                else Item.Note(ctx.getString(R.string.tv_r3src_note_failed, name), "failed|$name") {
                                    retry(slots.filter { it.name == name && it.phase == Phase.FAILED })
                                }
                            }
                            val f = filter
                            if (f != null && f in retried && f !in failing && visible[f].isNullOrEmpty()) {
                                out += Item.Note(ctx.getString(R.string.tv_r3src_note_nothing, f), "nothing|$f", null)
                            }
                            if (st.line == TvSourcesRules.Line.NONE_FOUND && st.failed == 0 && st.retrying == 0) {
                                out += Item.Note(ctx.getString(R.string.tv_sources_none), "none") { load() }
                            }
                        }
                    }
                }
            }
            if (leftOut > 0) out += Item.Note(ctx.resources.getQuantityString(R.plurals.sources_filtered_hidden, leftOut, leftOut), "filtered", null)
            if (torrents > 0 && !showTorrents && !notOut) {
                out += Item.Note(
                    ctx.resources.getQuantityString(R.plurals.stremio_torrents_hidden, torrents, torrents) + "\n" + ctx.getString(R.string.stremio_show_torrents),
                    "torrents",
                ) { showTorrents = true; render() }
            }
            adapter.submitList(out) {
                // The answers arrive while the user is still looking: until they press a key, the best
                // source keeps the focus. After that, answers never move it; only focus that was lost
                // (its row went) gets a home again.
                list.post {
                    if (!overlay.isOpen) return@post
                    val lost = !root.hasFocus()
                    if (TvSourcesRules.autoFocusFirst(keyPressed, out.firstOrNull() is Item.Source, lost)) {
                        list.scrollToPosition(0)
                        list.getChildAt(0)?.requestFocus()
                    } else if (lost) focusTab()
                }
            }
        }

        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(e: android.text.Editable?) { query = e?.toString().orEmpty(); render() }
        })
        search.setOnEditorActionListener { v, _, _ ->
            ctx.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
            list.post { focusList() }
            true
        }

        load = {
            job?.cancel()
            retryJobs.forEach { it.cancel() }
            retryJobs.clear()
            list.removeCallbacks(batch)
            generation++
            slots.clear()
            answerSeq = 0
            retried.clear()
            // Every stream addon for the type answers once (an addon that can't take this id answers
            // empty at once): the same list StremioRepository.streamResults asks.
            repo.streamSources(type).forEach { slots += Slot(it) }
            tabsKey = ""
            val notOut = !askAnyway && AirDates.upcoming(airsAt)
            checking = !notOut && !askAnyway && airsAt == null && TvSourcesRules.episodeShowId(type, id) != null
            startedAt = PerfLog.now()
            render()
            if (!notOut) job = act.lifecycleScope.launch {
                if (checking) {
                    // An episode: is it out? From the show's meta already here (a moment; usually in memory).
                    val at = airDate(repo, type, id)
                    checking = false
                    if (AirDates.upcoming(at)) {
                        airsAt = at
                        PerfLog.log("tv sources $type:$id: not out yet, no addon asked")
                        render()
                        return@launch
                    }
                    render()
                }
                var first = true
                repo.streamResults(type, id).collect { r ->
                    val s = slots.firstOrNull { it.addon == r.addon } ?: Slot(r.addon).also { slots += it }
                    if (s.order == Int.MAX_VALUE) s.order = answerSeq++
                    when (r) {
                        is StremioRepository.AddonResult.Ok -> {
                            s.phase = Phase.OK
                            s.items = r.items
                        }
                        is StremioRepository.AddonResult.Failed -> {
                            s.phase = Phase.FAILED
                            s.items = emptyList()
                        }
                    }
                    if (first) {
                        first = false
                        PerfLog.log("tv sources $type:$id: first answer +${PerfLog.now() - startedAt}ms (${s.name})")
                    }
                    // The first answer at once; later ones coalesce into one calm update.
                    list.removeCallbacks(batch)
                    val answered = slots.count { it.phase != Phase.PENDING }
                    if (answered == 1 || slots.none { it.phase == Phase.PENDING }) render() else list.postDelayed(batch, 300)
                }
                // Gone from the profile meanwhile: not waited for. Anyone else who never answered didn't.
                val now = repo.addons.value
                slots.removeAll { it.phase == Phase.PENDING && now.none { a -> a == it.addon } }
                slots.filter { it.phase == Phase.PENDING }.forEach { it.phase = Phase.FAILED; it.order = answerSeq++ }
                list.removeCallbacks(batch)
                PerfLog.log("tv sources $type:$id: all answered +${PerfLog.now() - startedAt}ms, ${slots.count { it.phase == Phase.FAILED }} of ${slots.size} didn't")
                // Nothing at all: perhaps it simply isn't out yet (its meta came in meanwhile).
                if (!askAnyway && slots.isNotEmpty() && slots.all { it.items.isEmpty() }) {
                    airDate(repo, type, id)?.takeIf { AirDates.upcoming(it) }?.let { airsAt = it }
                }
                render()
            }
        }

        overlay.onBack = { close() }
        overlay.open()
        root.animate().alpha(1f).setDuration(200).withEndAction { if (overlay.isOpen) overlay.hideBehind() }.start()
        again.setOnClickListener { askAnyway = true; load() }
        // Left of the addons is the search field, and Right of either is the source you were on: the nearest thing by
        // place was the refresh button, and a row in the middle of the list.
        fun back(): Boolean {
            val row = lastRow?.takeIf { it.isAttachedToWindow && it.isShown }
            return row?.requestFocus() == true || focusList() || run { focusTab(); true }
        }
        // Up of them: the addons. Down: nothing is there.
        fun leave(code: Int): Boolean = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> { focusTab(); true }
            KeyEvent.KEYCODE_DPAD_DOWN -> true
            else -> false
        }
        again.setOnKeyListener { _, code, e -> e.action == KeyEvent.ACTION_DOWN && (leave(code) || code == KeyEvent.KEYCODE_DPAD_RIGHT && back()) }
        search.setOnKeyListener { _, code, e -> e.action == KeyEvent.ACTION_DOWN && leave(code) }
        toSearch = { search.requestFocus() }
        panel.translationX = ctx.dp(48).toFloat()
        panel.animate().translationX(0f).setDuration(300).setInterpolator(Motion.DECELERATE).start()
        // The tabs first (load builds them), then the focus on All: it used to start in the search
        // field, before the tabs even existed (T35).
        load()
        tabRow.getChildAt(0)?.requestFocus()
    }
}

/**
 * The Sources page's rules, apart from its views so the JVM tests can hold them (R3-15): the status
 * line, when answers may move the focus, and when the rows keep their places.
 */
internal object TvSourcesRules {

    /** What the status line under the title says (the words: TvSources.statusText). */
    enum class Line {
        /** An episode's air date is being looked up: nothing said yet. */
        CHECKING,
        /** Not out yet: "Airs Fri, 14 Nov" (no addon asked). */
        AIRS,
        /** The profile has no addon that serves streams for this kind of title. */
        NO_ADDONS,
        /** "Asking addons… 3 of 5". */
        SEARCHING,
        /** Not one addon answered: "Couldn't reach your addons" (with Try again). */
        ALL_FAILED,
        /** They all failed and are being asked again. */
        ASKING_AGAIN,
        /** They answered, with nothing ("No sources found", "· 1 addon didn't answer"). */
        NONE_FOUND,
        /** "12 sources", "12 sources · 1 addon didn't answer". */
        SOURCES,
    }

    data class Status(
        val line: Line,
        val answered: Int = 0,
        val total: Int = 0,
        val sources: Int = 0,
        val failed: Int = 0,
        val retrying: Int = 0,
    )

    /**
     * The status for a search: [total] stream addons for the title, [pending] of them not answered
     * yet, [failed] that didn't answer (timed out, unreachable), [retrying] being asked again,
     * [sources] usable sources found, [anyItems] anything found at all (torrents too). [notOutYet]:
     * an episode that hasn't aired (nothing asked); [checking]: its air date is being looked up.
     * "Add a stream addon" only when there really is none ([total] 0), never because they failed.
     */
    fun status(
        total: Int,
        pending: Int,
        failed: Int,
        retrying: Int,
        sources: Int,
        anyItems: Boolean,
        notOutYet: Boolean = false,
        checking: Boolean = false,
    ): Status = when {
        notOutYet -> Status(Line.AIRS)
        checking -> Status(Line.CHECKING)
        total <= 0 -> Status(Line.NO_ADDONS)
        pending > 0 -> Status(Line.SEARCHING, answered = total - pending, total = total)
        failed + retrying >= total ->
            if (retrying > 0) Status(Line.ASKING_AGAIN, total = total, retrying = retrying)
            else Status(Line.ALL_FAILED, total = total, failed = failed)
        !anyItems -> Status(Line.NONE_FOUND, total = total, failed = failed, retrying = retrying)
        else -> Status(Line.SOURCES, total = total, sources = sources, failed = failed, retrying = retrying)
    }

    /** A key that moves around the page or picks something (D-pad, OK): the user is driving now. */
    fun isMoveKey(code: Int): Boolean = when (code) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> true
        else -> false
    }

    /**
     * Whether a list update may put the focus on its first row: only onto a source, and only while
     * the user hasn't pressed a key since the page opened ([keyPressed]). Focus that was lost (its
     * row went, [focusLost]) always gets a home.
     */
    fun autoFocusFirst(keyPressed: Boolean, firstIsSource: Boolean, focusLost: Boolean): Boolean =
        firstIsSource && (!keyPressed || focusLost)

    /**
     * Whether the rows keep their places when the list is rebuilt (late answers, an addon asked
     * again: what's new comes in below): the same tab and search ([sameView]), and the user moving
     * through the list ([navigated]) or in it after pressing a key ([keyPressed] and [focusInList],
     * e.g. OK on "ask it again"). Before any key press the best source stays on top with the focus.
     */
    fun keepPlaces(sameView: Boolean, navigated: Boolean, keyPressed: Boolean, focusInList: Boolean): Boolean =
        sameView && (navigated || (keyPressed && focusInList))

    /** [fresh] in the places [places] remembers; rows it doesn't know go after, in their own order. */
    fun <T> inPlaces(fresh: List<T>, places: Map<String, Int>?, key: (T) -> String): List<T> =
        if (places == null) fresh else fresh.sortedBy { places[key(it)] ?: Int.MAX_VALUE }

    /** Where a resume point is: "34:12", "1:02:05". */
    fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }

    /** The show of an episode id ("tt0944947:1:3" -> "tt0944947"); null for a film or a whole show. */
    fun episodeShowId(type: String, id: String): String? {
        if (type != Stremio.TYPE_SERIES) return null
        return Stremio.showIdOf(id).takeIf { it != id }
    }
}

/**
 * What one source's row says, apart from its views: the quality in the tile, the size, what it is made of in one line
 * (the picture's format, where it is from, sound, codec, languages: what matters most from the couch first, the end is
 * what goes when there is no room), and the file's own name.
 */
internal object TvSourceLines {
    class Lines(val badge: String?, val cam: Boolean, val size: String?, val facts: String?, val release: String?)

    private const val DOT = " · "

    fun of(s: StreamItem, info: StreamInfo): Lines {
        val cam = info.release == 0
        val facts = buildList {
            addAll(info.tags.filterNot { it == "CAM" || (it == "DV" && info.dvUnsupported) })
            // Atmos is in the tags: "TrueHD 7.1" beside it, never twice.
            listOfNotNull(info.audio, info.channels).joinToString(" ").ifEmpty { null }?.let(::add)
            info.codec?.let(::add)
            info.languages.take(4).takeIf { it.isNotEmpty() }?.let { l -> add(l.joinToString(" ") { it.uppercase(Locale.ROOT) }) }
            if (s.torrent) add("P2P")
        }.distinct().joinToString(DOT).ifEmpty { null }
        val name = tvPlainText(info.title).ifBlank { null }
        // Nothing known but its name: that is the line.
        return if (facts == null && info.size == null) Lines(if (cam) "CAM" else info.quality, cam, null, name, null)
        else Lines(if (cam) "CAM" else info.quality, cam, info.size, facts, name)
    }
}
