package com.fahadali.lumora.tv

import android.content.Context
import android.content.Intent
import android.view.View
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.ui.common.accentColor

/** One thing on a TV row. */
sealed interface TvCard {
    val key: String

    /** A movie or series (poster). Keyed by url: a refresh re-inserts every row with a new id. */
    data class Title(val ch: ChannelEntity) : TvCard {
        // Xtream series rows have no url of their own: their series id keeps them apart.
        override val key get() = "t:${ch.playlistId}:${ch.url.ifEmpty { "#${ch.streamId ?: ch.id}" }}"
    }
    /** A live channel (logo tile). */
    data class Live(val ch: ChannelEntity) : TvCard { override val key get() = "l:${ch.playlistId}:${ch.url}" }
    /** Continue watching (wide still with progress). */
    data class Resume(val p: WatchProgressEntity) : TvCard { override val key get() = "r:${p.url}" }
    /** Grey stand-in while a row loads, so it has its final height at once. */
    data class Skeleton(val i: Int) : TvCard { override val key get() = "s:$i" }
}

/**
 * How a row draws its cards. [TOP10]: posters with their rank numeral drawn behind (T17, one row
 * per page); [PILL]: a short row of pill tiles and no title (the genre pills, T8).
 */
enum class TvStyle { POSTER, WIDE, LOGO, TOP10, PILL }

/**
 * A tile on a row that isn't a title: "See all" after a row's last card (the row shows fewer titles
 * than it has), "Categories" before the first card of IPTV Movies / Series. OK opens [open]'s screen.
 *
 * Not a [TvCard]: the pages, the long-press menu and the shell switch over the cards exhaustively,
 * and a tile is none of their business. [TvRowsView] handles it; the hero stays on the last title.
 */
class TvTile(
    val key: String,
    val title: String,
    val subtitle: String?,
    val icon: Int,
    val open: (Context) -> Intent,
    /**
     * What OK does instead of opening [open]'s screen (the "All genres" pill opens a panel of every
     * genre). Null: [open], through the page's [TvRowsView.Listener.onTileClicked].
     */
    val action: ((View) -> Unit)? = null,
) {
    override fun equals(other: Any?) =
        other is TvTile && other.key == key && other.title == title && other.subtitle == subtitle && other.icon == icon
    override fun hashCode() = key.hashCode()
}

data class TvRow(
    val key: String,
    val title: String,
    val style: TvStyle,
    val cards: List<TvCard>,
    /**
     * Rows that fetch their cards when they first come on screen. An empty answer hides the row (it
     * has nothing); null or a throw hides it for now, isn't kept, and is asked again later.
     */
    val loader: (suspend () -> List<TvCard>?)? = null,
    val loadKey: String? = null,
    /** Tiles before the first card (IPTV Movies / Series: Categories). */
    val before: List<TvTile> = emptyList(),
    /** Tiles after the last card ("See all"), shown once the row's own cards are in. */
    val after: List<TvTile> = emptyList(),
    /**
     * A lazy row that may well come back empty ("Because you watched"): no grey stand-ins while it
     * loads, it just appears once it has cards (stand-ins that then vanish made the page jump).
     */
    val quiet: Boolean = false,
    /**
     * Whose row this is (the playlist / profile id). What a lazy row showed last is shown again
     * while it reloads only under the same owner: never another profile's cards or titles.
     */
    val owner: Long = 0,
    /**
     * A [TvStyle.TOP10] row's place label ("in Movies"): the hero's callout says "#3 in Movies"
     * ([TvRowsView.rankOf]).
     */
    val rankLabel: CharSequence? = null,
    /** A streaming service's row: its code (StreamingServices), for the mark before the title. */
    val service: String? = null,
) {
    override fun equals(other: Any?) = other is TvRow && other.key == key && other.title == title &&
        other.cards == cards && other.loadKey == loadKey && other.before == before && other.after == after &&
        other.quiet == quiet && other.owner == owner && other.style == style &&
        other.rankLabel?.toString() == rankLabel?.toString()
    override fun hashCode() = key.hashCode()
}

/**
 * The TV's one accent (2026-11-07, monochrome chrome: the artwork is the only colour, Nuvio-calm):
 * white for progress, ticks, the chosen item and news callouts. Never a fill under white text.
 */
@Suppress("UnusedReceiverParameter")
fun Context.accent(): Int = TvColors.ACCENT

/** Short label for a title's kind. */
fun Context.kindLabel(kind: String) = getString(if (kind == Kind.SERIES) R.string.kind_series else R.string.kind_movie)
