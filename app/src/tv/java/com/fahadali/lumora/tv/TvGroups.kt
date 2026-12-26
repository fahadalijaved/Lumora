package com.fahadali.lumora.tv

import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.CategoryPrefs
import com.fahadali.lumora.data.db.GroupCount
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The groups of a playlist, from the sofa (the owner, 2026-12-26: as TiviMate does): OK shows or hides one, hold OK pins it to
 * the top or moves it. A hidden one is gone from every list, from search and from zapping. Providers have hundreds of them, so
 * "Only the pinned ones" does the rest in one press.
 */
internal object TvGroups {
    fun open(act: ComponentActivity, p: PlaylistEntity, kind: String = Kind.LIVE) = Page(act, p, kind).open()

    /** What hold OK on a group offers, here and in Live TV. [all]: the way to the whole page. */
    fun menu(act: ComponentActivity, p: PlaylistEntity, kind: String, name: String, all: (() -> Unit)? = null) {
        val prefs = act.app.categoryPrefs
        val pinned = prefs.pinned(p.id, kind)
        val at = pinned.indexOf(name)
        val hidden = name in prefs.hidden(p.id, kind)
        TvMenu.show(act, name, null, buildList {
            add(TvMenu.Item(act.getString(if (at >= 0) R.string.tv_iptv_unpin else R.string.tv_iptv_pin), R.drawable.tv_ic_favourite) { prefs.setPinned(p.id, kind, name, at < 0) })
            if (at > 0) add(TvMenu.Item(act.getString(R.string.r2hp_move_up), R.drawable.tv_ic_swap) { prefs.setPinnedOrder(p.id, kind, TvGroupRules.moved(pinned, at, -1)) })
            if (at in 0 until pinned.lastIndex) add(TvMenu.Item(act.getString(R.string.r2hp_move_down), R.drawable.tv_ic_swap) { prefs.setPinnedOrder(p.id, kind, TvGroupRules.moved(pinned, at, 1)) })
            add(TvMenu.Item(act.getString(if (hidden) R.string.tv_iptv_show_group else R.string.tv_iptv_hide_group), R.drawable.tv_ic_close) { prefs.setHidden(p.id, kind, name, !hidden) })
            if (all != null) add(TvMenu.Item(act.getString(R.string.tv_iptv_groups), R.drawable.tv_ic_list, all))
        })
    }

    private class Page(private val act: ComponentActivity, private val p: PlaylistEntity, private val kind: String) {
        private val prefs = act.app.categoryPrefs
        private var groups: List<GroupCount> = emptyList()
        private var job: Job? = null
        private val list = RecyclerView(act).apply {
            layoutManager = LinearLayoutManager(act)
            itemAnimator = null
            clipToPadding = false
            clipChildren = false
            setPadding(act.dp(48), act.dp(12), act.dp(48), act.dp(60))
        }
        private val adapter = Rows()
        private val root = FrameLayout(act).apply { setBackgroundColor(TvLight.deep); alpha = 0f; isClickable = true }
        private val overlay = TvOverlay(act, root)

        fun open() {
            adapter.setHasStableIds(true)
            list.adapter = adapter
            val onlyPinned = act.tvPill(act.getString(R.string.tv_iptv_only_pinned))
            val everything = act.tvPill(act.getString(R.string.tv_iptv_show_all))
            onlyPinned.setOnClickListener {
                val pinned = prefs.pinned(p.id, kind).toSet()
                if (pinned.isEmpty()) TvNotice.show(act, R.string.tv_iptv_pin_first)
                else prefs.showOnly(p.id, kind, groups.map { it.name }, pinned)
            }
            everything.setOnClickListener { prefs.showOnly(p.id, kind, groups.map { it.name }, null) }
            val back = act.tvPill(act.getString(R.string.tv_iptv_channels_back))
            back.isVisible = kind == Kind.LIVE && prefs.hidden(p.id, CategoryPrefs.ONE).isNotEmpty()
            back.setOnClickListener {
                prefs.showOnly(p.id, CategoryPrefs.ONE, emptyList(), null)
                everything.requestFocus()
                back.isVisible = false
            }
            root.addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                addView(act.tvText(30f).apply { typeface = TV_TITLE; setText(R.string.tv_iptv_groups) }, inset())
                addView(act.tvText(15f, TvColors.TEXT2, lines = 2).apply { setText(R.string.tv_iptv_groups_about) }, inset().apply { topMargin = act.dp(6) })
                addView(act.tvButtonRow(onlyPinned, everything, back), LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(48); topMargin = act.dp(16) })
                addView(list, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = act.dp(8) })
            }, FrameLayout.LayoutParams(-1, -1).apply { topMargin = act.dp(34) })
            fun close() = overlay.close { done -> job?.cancel(); root.animate().alpha(0f).setDuration(140).withEndAction { done() }.start() }
            overlay.onBack = { close() }
            overlay.open()
            root.animate().alpha(1f).setDuration(180).withEndAction { if (overlay.isOpen) overlay.hideBehind() }.start()
            job = act.lifecycleScope.launch {
                combine(act.app.repository.observeAllGroups(p.id, kind, act.app.settings.hideAdult), prefs.version) { all, _ -> TvGroupRules.order(all, prefs.pinned(p.id, kind)) }
                    .collect { now ->
                        val first = groups.isEmpty()
                        groups = now
                        // Stable ids: what has the focus keeps it, wherever it goes.
                        @Suppress("NotifyDataSetChanged") adapter.notifyDataSetChanged()
                        if (first) list.post { list.layoutManager?.findViewByPosition(0)?.requestFocus() }
                    }
            }
        }

        private fun inset() = LinearLayout.LayoutParams(-1, -2).apply { marginStart = act.dp(48); marginEnd = act.dp(48) }

        private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = groups.size
            override fun getItemId(position: Int) = groups[position].name.hashCode().toLong()

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val row = LinearLayout(act).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(act.dp(22), 0, act.dp(18), 0)
                    layoutParams = RecyclerView.LayoutParams(act.dp(640), act.dp(56)).apply { bottomMargin = act.dp(8) }
                    addView(act.tvText(17f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(act.tvText(14f, TvColors.TEXT2), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = act.dp(18) })
                    addView(act.tvText(14f, TvColors.TEXT2).apply { setText(R.string.tv_iptv_pinned) }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = act.dp(18) })
                    addView(FrameLayout(act), LinearLayout.LayoutParams(-2, -2))
                }
                val h = object : RecyclerView.ViewHolder(row) {}
                TvFocus.row(row, 20f) { has -> ((row.getChildAt(3) as FrameLayout).getChildAt(0) as? TvSwitchMark)?.lit = has }
                fun name() = groups.getOrNull(h.bindingAdapterPosition)?.name
                row.setOnClickListener { name()?.let { prefs.setHidden(p.id, kind, it, it !in prefs.hidden(p.id, kind)) } }
                row.setOnLongClickListener { name()?.let { menu(act, p, kind, it) }; true }
                // The remote's own menu key: as OK held.
                row.setOnKeyListener { v, code, e -> code == android.view.KeyEvent.KEYCODE_MENU && e.action == android.view.KeyEvent.ACTION_DOWN && e.repeatCount == 0 && v.performLongClick() }
                return h
            }

            override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
                val g = groups[position]
                val row = h.itemView as LinearLayout
                val shown = g.name !in prefs.hidden(p.id, kind)
                (row.getChildAt(0) as TextView).text = g.name
                (row.getChildAt(1) as TextView).text = g.count.toString()
                row.getChildAt(2).isVisible = g.name in prefs.pinned(p.id, kind)
                for (i in 0..1) row.getChildAt(i).alpha = if (shown) 1f else 0.5f
                (row.getChildAt(3) as FrameLayout).apply {
                    removeAllViews()
                    addView(TvSwitchMark(act, shown).also { it.lit = row.isFocused })
                }
                androidx.core.view.ViewCompat.setStateDescription(row, act.getString(if (shown) R.string.tv_on else R.string.tv_off))
            }
        }
    }
}

/** The page's order, free of views (TvGroupRulesTest). */
internal object TvGroupRules {
    /** The pinned ones in their order, then the provider's; hidden ones stay where they are, or they couldn't be found again. */
    fun order(all: List<GroupCount>, pinned: List<String>): List<GroupCount> {
        val by = all.associateBy { it.name }
        return pinned.mapNotNull { by[it] } + all.filter { it.name !in pinned }
    }

    fun moved(list: List<String>, at: Int, by: Int): List<String> {
        val to = at + by
        if (at !in list.indices || to !in list.indices) return list
        return list.toMutableList().apply { add(to, removeAt(at)) }
    }
}
