package com.fahadali.lumora.tv

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.main.ProfileLight
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.launch

/**
 * Who's watching: the full-screen profile picker over [TvMainActivity] (Stremio profiles, then
 * IPTV playlists, then Add). It reaches the rail and the page host only through the activity's two
 * hooks, [TvMainActivity.setShellBlocked] and [TvMainActivity.setShellBehindDrawn].
 */
internal class TvProfiles(private val act: TvMainActivity) {
    val view = FrameLayout(act).apply {
        clipChildren = false
        isClickable = true
        isVisible = false
    }
    /** The page behind, in the light of the profile the remote is on. */
    private val page = TvGlowPage(act)
    private var worn: PlaylistEntity? = null

    /** The page, and what lights up on it, in [p]'s light; [tile]: where it stands. */
    private fun wear(p: PlaylistEntity, tile: View?) {
        worn = p
        val look = act.app.stremioProfiles.look(p.id, p.name)
        val palette = ProfileLight.palette(look)
        val r = android.graphics.Rect(0, 0, tile?.width ?: 0, tile?.height ?: 0)
        if (tile == null || r.isEmpty) r.right = act.resources.displayMetrics.widthPixels else view.offsetDescendantRectToMyCoords(tile, r)
        page.wear(palette, r.exactCenterX())
        TvLight.set(palette)
        TvFocus.relight()
    }

    /** Something over it had a light of its own: this page's again. */
    fun wearAgain() {
        val p = worn ?: return
        wear(act.playlistsFlow.value.firstOrNull { it.id == p.id } ?: p, tileOf(p.id))
    }
    private val row = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        clipChildren = false
        clipToPadding = false
        setPadding(dp(60), 0, dp(60), 0)
    }
    private val question = act.tvText(40f, bold = true).apply { setText(R.string.tv_whos_watching); typeface = TV_TITLE }
    private val manage = act.tvPill(act.getString(R.string.tv_profiles_edit), R.drawable.tv_ic_edit)

    /** OK on a tile changes it instead of opening it. */
    private var managing = false

    private fun setManaging(on: Boolean) {
        managing = on
        question.setText(if (on) R.string.tv_profiles_editing else R.string.tv_whos_watching)
        manage.setText(if (on) R.string.done else R.string.tv_profiles_edit)
        manage.setCompoundDrawablesRelative(androidx.core.content.ContextCompat.getDrawable(act, if (on) R.drawable.tv_ic_check else R.drawable.tv_ic_edit)?.mutate()?.apply { setBounds(0, 0, act.dp(22), act.dp(22)) }, null, null, null)
        pencils.forEach { it.isVisible = on }
        if (on) (row.getChildAt(0) as? LinearLayout)?.getChildAt(0)?.requestFocus()
    }

    private val pencils = ArrayList<View>()

    var isShowing = false
        private set
    private var job: kotlinx.coroutines.Job? = null

    init {
        view.addView(page, FrameLayout.LayoutParams(-1, -1))
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        // The question and the people, nothing over them (the app's icon sat on top of the pictures).
        col.addView(question, LinearLayout.LayoutParams(-2, -2))
        val scroller = HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            isFillViewport = true
            addView(row, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        col.addView(scroller, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(14) })
        // In sight, not behind a held button: OK on it, then on whoever is to be changed.
        manage.setOnClickListener { setManaging(!managing) }
        col.addView(act.tvButtonRow(manage), LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(10) })
        view.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
    }

    fun show(first: Boolean) {
        isShowing = true
        setManaging(false)
        act.playlistsFlow.value.let { l -> l.firstOrNull { it.id == act.settings.activePlaylistId } ?: l.firstOrNull() }?.let { wear(it, null) }
        // A hide still running would finish by hiding the picker again.
        view.animate().cancel()
        view.scaleX = 1f; view.scaleY = 1f
        view.isVisible = true
        // Once it covers everything, what's behind isn't drawn (one full-screen layer, not three).
        if (first) {
            // At once: a fade from nothing showed the rail over a black screen for a frame.
            view.alpha = 1f
            act.setShellBehindDrawn(false)
        } else {
            view.alpha = 0f
            view.animate().alpha(1f).setDuration(260).withEndAction { if (isShowing) act.setShellBehindDrawn(false) }.start()
        }
        act.setShellBlocked(true)
        job?.cancel()
        job = act.lifecycleScope.launch {
            kotlinx.coroutines.flow.combine(act.playlistsFlow, act.loaded) { list, ok -> list to ok }.collect { (list, ok) ->
                if (ok) build(list)
            }
        }
    }

    fun hide() {
        if (!isShowing) return
        isShowing = false
        job?.cancel()
        act.wearLight()
        act.setShellBehindDrawn(true)
        act.setShellBlocked(false)
        view.animate().cancel()
        view.animate().alpha(0f).scaleX(1.04f).scaleY(1.04f).setDuration(260).setInterpolator(Motion.ACCELERATE)
            .withEndAction { view.isVisible = false; view.scaleX = 1f; view.scaleY = 1f }.start()
    }

    private fun build(list: List<PlaylistEntity>) {
        val focusedIndex = (0 until row.childCount).firstOrNull { row.getChildAt(it).findFocus() != null }
        val firstBuild = row.childCount == 0
        row.removeAllViews()
        pencils.clear()
        // Stremio profiles first (Netflix-style people), then IPTV playlists.
        val ordered = list.filter { it.isStremio } + list.filterNot { it.isStremio }
        ordered.forEach { p -> row.addView(tile(p.name, act.getString(if (p.isStremio) R.string.tv_stremio else R.string.tv_iptv), p, { if (managing) edit(p) else act.choose(p) }, { edit(p) })) }
        row.addView(tile(act.getString(R.string.tv_add), null, null, { add() }, null))
        if (firstBuild) {
            for (i in 0 until row.childCount) row.getChildAt(i).apply {
                fadesWhole(); alpha = 0f; translationY = dp(30).toFloat()
                animate().alpha(1f).translationY(0f).setStartDelay(60L + i * 60L).setDuration(420).setInterpolator(Motion.DECELERATE).start()
            }
            row.doOnPreDraw { TvMainActivity.mark("picker first frame") }
        }
        val target = focusedIndex
            ?: ordered.indexOfFirst { it.id == act.settings.activePlaylistId }.takeIf { it >= 0 }
            ?: 0
        row.post { (row.getChildAt(target.coerceAtMost(row.childCount - 1)) as? LinearLayout)?.getChildAt(0)?.requestFocus() }
    }

    /** The tiles again (a profile was locked or unlocked: the lock badge follows). */
    fun refresh() {
        if (isShowing) build(act.playlistsFlow.value)
    }

    /** Focus on [id]'s tile (back from a pad or a panel opened from it). */
    fun focusTile(id: Long) {
        tileOf(id)?.requestFocus()
    }

    private fun tileOf(id: Long): View? = (0 until row.childCount).firstNotNullOfOrNull { i -> (row.getChildAt(i) as? LinearLayout)?.getChildAt(0)?.takeIf { it.tag == id } }

    private fun tile(name: String, kind: String?, p: PlaylistEntity?, onClick: () -> Unit, onLong: (() -> Unit)?): View {
        val size = act.dp(TILE_DP)
        val pic = ImageView(act).apply {
        }
        // The picture and, on a PIN-locked profile, a lock in its corner: they grow together on focus.
        val frame = FrameLayout(act).apply {
            clipChildren = false
            clipToPadding = false
            isFocusable = true
            tag = p?.id
            addView(pic, FrameLayout.LayoutParams(size, size))
        }
        if (p != null && act.app.profileLock.isLocked(p.id)) {
            frame.addView(lockBadge(), FrameLayout.LayoutParams(act.dp(40), act.dp(40), Gravity.BOTTOM or Gravity.END))
        }
        if (p != null) frame.addView(ImageView(act).apply {
            setImageResource(R.drawable.tv_ic_edit)
            imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xE60E0E0F.toInt()) }
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isVisible = managing
            pencils += this
        }, FrameLayout.LayoutParams(act.dp(40), act.dp(40), Gravity.TOP or Gravity.END))
        if (p == null) {
            pic.background = android.graphics.drawable.ShapeDrawable(android.graphics.drawable.shapes.PathShape(com.fahadali.lumora.ui.main.ProfileShapes.path(0), 100f, 100f)).apply { paint.color = 0x1FFFFFFF }
            pic.setImageDrawable(act.insetIcon(R.drawable.tv_ic_add, size / 3))
            pic.scaleType = ImageView.ScaleType.FIT_XY
        } else {
            act.avatarFor(p, pic)
        }
        val label = act.tvText(19f, TvColors.TEXT2, bold = true).apply { text = name; typeface = TV_TITLE; gravity = Gravity.CENTER; maxWidth = size + dp(30) }
        val sub = act.tvText(13f, TvColors.TEXT3).apply { text = kind.orEmpty(); gravity = Gravity.CENTER; visibility = if (kind != null) View.VISIBLE else View.INVISIBLE }
        // Each in the light it chose.
        val own = p?.let { ProfileLight.halo(act.app.stremioProfiles.look(it.id, it.name)) }
        val inset = size * 0.1f
        TvHalo.attach(frame, size / 2f - inset, act.dp(38).toFloat(), inset)
        if (p != null) TvHalo.light(frame, 0.35f, own)
        frame.setOnFocusChangeListener { _, has ->
            frame.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f).setDuration(180).setInterpolator(Motion.EMPHASIZED).start()
            TvHalo.light(frame, if (has) 1f else if (p != null) 0.35f else 0f, own)
            if (has && p != null) wear(p, frame)
            // Not see-through while it is lit: the light under it showed in it, with a hole.
            if (p == null) (pic.background as android.graphics.drawable.ShapeDrawable).let {
                it.paint.color = if (has) androidx.core.graphics.ColorUtils.compositeColors(0x33FFFFFF, TvLight.deep or 0xFF000000.toInt()) else 0x1FFFFFFF
                it.invalidateSelf()
            }
            label.setTextColor(if (has) TvColors.TEXT else TvColors.TEXT2)
        }
        frame.setOnClickListener {
            if (managing) return@setOnClickListener onClick()
            frame.animate().scaleX(1.18f).scaleY(1.18f).setDuration(200).setInterpolator(Motion.DECELERATE).start()
            frame.postDelayed({ onClick() }, 160)
        }
        if (onLong != null) frame.setOnLongClickListener { onLong(); true }
        return TvHaloRow(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(22), dp(34), dp(22), dp(10))
            addView(frame, LinearLayout.LayoutParams(size, size))
            addView(label, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(24) })
            addView(sub, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(4) })
        }
    }

    private fun add() {
        TvMenu.show(act, act.getString(R.string.tv_add_what), null, listOf(
            TvMenu.Item(act.getString(R.string.tv_add_stremio), R.drawable.ic_source_stremio) {
                // No typing: the profile is made at once and goes straight to the QR sign-in;
                // it takes the account's name once approved (rename any time with a long press).
                act.lifecycleScope.launch {
                    val n = act.playlistsFlow.value.count { it.isStremio } + 1
                    act.enter(act.repo.createStremioProfile(act.getString(R.string.tv_default_profile, n)), forceSignIn = true)
                }
            },
            TvMenu.Item(act.getString(R.string.tv_add_iptv), R.drawable.ic_source_iptv) { act.dialogs.showAddChooser() },
            // A new TV: everything the phone has, without typing any of it.
            TvMenu.Item(act.getString(R.string.tv_sync_all), R.drawable.tv_ic_swap) { TvPhones.pair(act) },
        ))
    }

    /**
     * Hold OK on a profile, or Settings › Profile. A locked one asks its PIN before anything that opens or changes it
     * (Open, Rename, Delete; Change / Remove PIN ask for the current one). IPTV playlists:
     * [TvPlaylistPanels.showActions], with the same PIN rows.
     */
    fun edit(p: PlaylistEntity) {
        if (!p.isStremio) {
            act.dialogs.showActions(p) { act.enter(p) }
            return
        }
        val locked = act.app.profileLock.isLocked(p.id)
        val kind = act.getString(R.string.tv_stremio)
        TvMenu.show(act, p.name, if (locked) act.getString(R.string.tv_r3_shell_locked_line, kind) else kind, buildList {
            add(TvMenu.Item(act.getString(R.string.tv_open), R.drawable.tv_ic_play) { act.choose(p) })
            add(TvMenu.Item(act.getString(R.string.tv_avatar), R.drawable.tv_ic_palette) { picture(p) })
            add(TvMenu.Item(act.getString(R.string.tv_rename), R.drawable.tv_ic_edit) {
                act.unlockThen(p) {
                    TvPrompt.show(act, act.getString(R.string.tv_r1_shell_rename_title), p.name, act.getString(R.string.tv_r1_shell_rename_hint)) { name ->
                        act.lifecycleScope.launch { act.repo.renamePlaylist(p.id, name) }
                    }
                }
            })
            addAll(act.pinItems(p))
            add(TvMenu.Item(act.getString(R.string.tv_delete_profile), R.drawable.tv_ic_delete) { act.unlockThen(p) { confirmDelete(p) } })
        })
    }

    /** [p]'s picture: its light, sign or photo. */
    fun picture(p: PlaylistEntity) = TvLookEditor(act, p) {
        refresh()
        act.lookChanged(p)
    }.open()

    /** The lock on a locked profile's tile: a dark round badge, readable on any avatar. */
    private fun lockBadge(): View = ImageView(act).apply {
        setImageResource(R.drawable.tv_ic_locked)
        imageTintList = android.content.res.ColorStateList.valueOf(TvColors.TEXT)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xE60E0E0F.toInt()) }
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(10), dp(10), dp(10), dp(10))
        contentDescription = act.getString(R.string.tv_r3_shell_locked)
    }

    /** Deleting a Stremio profile, asked in a TV panel (Cancel has focus). */
    private fun confirmDelete(p: PlaylistEntity) {
        TvMenu.confirm(
            act, act.getString(R.string.tv_r1_shell_delete_title, p.name),
            act.getString(R.string.tv_r1_shell_delete_profile_hint), act.getString(R.string.delete), R.drawable.tv_ic_delete,
        ) {
            act.lifecycleScope.launch {
                // A refresh still queued would import into a profile that is no longer there.
                RefreshScheduler.cancelFor(act, p.id)
                act.repo.deletePlaylist(p.id)
                act.app.stremioProfiles.forget(p.id)
                // Its PIN goes with it (kept in the settings, not with the profile's own prefs).
                act.app.profileLock.clear(p.id)
                // It was the one in use: the next one takes over (ticks and resume points went
                // to the deleted id).
                if (act.settings.activePlaylistId == p.id) act.repo.getPlaylists().firstOrNull()?.let { next -> act.useProfile(next) }
            }
        }
    }

    private companion object {
        const val TILE_DP = 148
    }
}
