package com.fahadali.lumora.tv

import android.content.Context
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.home.RowTitles

/** A catalog row named as the phone names it ("Popular series", "Netflix movies"), never "Popular · Series". */
internal class TvRowTitles(private val context: Context) {
    private fun s(id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun low(kind: String) = RowTitles.midLine(kind, context.resources.configuration.locales[0])

    private val words by lazy {
        RowTitles.Words(
            kinds = listOf(s(R.string.tab_movies), s(R.string.tab_series), s(R.string.tab_live)),
            liveTv = s(R.string.tab_live),
            continueWatching = "", because = "", top10 = "", newThisWeek = "", newRecently = "",
            titles = { "$it" },
            becauseYouWatched = { s(R.string.r1_home_because, it) },
            pair = { a, b -> "$a · $b" },
            editorial = { which, kind -> editorial(which, kind) },
            service = { name, kind -> kind?.let { s(R.string.row_service_kind, name, low(it)) } ?: name },
        )
    }

    private fun editorial(which: RowTitles.Editorial, kind: String?): String {
        val lower = kind?.let(::low)
        return when (which) {
            RowTitles.Editorial.POPULAR -> lower?.let { s(R.string.row_popular_kind, it) } ?: s(R.string.row_popular)
            RowTitles.Editorial.TOP_RATED -> lower?.let { s(R.string.row_top_rated_kind, it) } ?: s(R.string.home_top_rated)
            RowTitles.Editorial.TRENDING -> lower?.let { s(R.string.row_trending_kind, it) } ?: s(R.string.row_trending)
            RowTitles.Editorial.NEW -> lower?.let { s(R.string.row_new_kind, it) } ?: s(R.string.row_new)
            RowTitles.Editorial.WORLD -> kind?.let { s(R.string.row_world_kind, it) } ?: s(R.string.row_world)
            RowTitles.Editorial.ON_TV_TODAY -> s(R.string.row_on_tv_today)
        }
    }

    /** [name] as the addon spells its catalog; [series] null on a page of one kind. */
    fun catalog(name: String, series: Boolean?): String {
        val kind = series?.let { s(if (it) R.string.tab_series else R.string.tab_movies) }
        val h = RowTitles.editorial(RowTitles.catalog(if (kind == null) name else name + RowTitles.KIND_SEPARATOR + kind, words), words)
        // A catalog of its own name says its kind too: two rows called "Oscars" are told apart.
        val plain = h.title.equals(RowTitles.catalog(name, words).title, ignoreCase = true)
        return if (plain && kind != null) "${h.title} · $kind" else h.title
    }
}
