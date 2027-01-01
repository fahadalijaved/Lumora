package com.fahadali.lumora.ui.library

import com.fahadali.lumora.data.ListState
import com.fahadali.lumora.data.HistoryEntry
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.stremio.FeedEpisode
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.common.ResumeLabels
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.lumen.PaletteStore

/**
 * The Library hub's rules that need no Android (R2-10; Lumora Cinematic D-06): which sections, in
 * what order, what goes in them, how big a tile is (on the kit's CineSizes), and what the Continue
 * card says. Pure, so the unit tests can hold them to it.
 */
internal object LibraryRules {

    /** From this width up the page is a centred column (DownloadsActivity's approach)... */
    const val WIDE_FROM_DP = 600
    /** ...at most this wide. Tile sizes come from the column, never from the screen alone. */
    const val COLUMN_MAX_DP = 840
    /** item_library_tile's marginEnd: the kit's sibling gap (CineSizes.GAP_DP). */
    const val GAP_DP = 8
    /** No tile narrower than this, whatever the screen says (split screen). */
    const val MIN_TILE_DP = 72f
    const val NEW_MAX = 20
    const val COMING_UP_MAX = 8
    const val WATCHED_MAX = 20
    const val RECENT_MAX = 24
    /** Continue-watching cards that warm the player's logo and backdrop; the rest the logo only. */
    const val WARM_CARDS = 12
    const val DAY_MS = 86_400_000L
    const val WEEK_DAYS = 7

    enum class Shape { WIDE, POSTER, LOGO }

    /**
     * The page's sections. CARD is the Continue card (the most recent Continue-watching entry);
     * CONTINUE is the rest of Continue watching ("More to continue"). DOWNLOADS (W6-DLVISIBLE) is
     * always there for the profile: its downloads live, or one compact "nothing yet" line.
     */
    enum class Section { CARD, NEW, CONTINUE, MY_LIST, COMING_UP, WATCHED, FAV_CHANNELS, RECENT, DOWNLOADS, TOOLS }

    /** Library's Downloads section shows at most this many downloads (See all: the rest). */
    const val DOWNLOAD_ROWS = 4

    /** The kit's tile for a Library shape. */
    fun tile(shape: Shape): CineSizes.Tile = when (shape) {
        Shape.WIDE -> CineSizes.Tile.WIDE
        Shape.POSTER -> CineSizes.Tile.POSTER
        Shape.LOGO -> CineSizes.Tile.LOGO
    }

    /**
     * The page's column, in dp: the whole width on the phone, capped at [COLUMN_MAX_DP] from
     * [WIDE_FROM_DP]. [widthDp] is the page's own width (Lumora F.2, DeskMetrics.widthDp): the desk's
     * 384dp left pane gives exactly the cover screen's column.
     */
    fun columnDp(widthDp: Int): Int =
        if (widthDp >= WIDE_FROM_DP) minOf(widthDp, COLUMN_MAX_DP) else widthDp.coerceAtLeast(0)

    /** The space on each side of the column, in dp (0 below [COLUMN_MAX_DP]). */
    fun sideDp(widthDp: Int): Int = ((widthDp - columnDp(widthDp)) / 2).coerceAtLeast(0)

    /**
     * Tiles in view per row on the cover screen ([wide] false) or unfolded ([wide] true), so the row
     * always shows part of the next one (CineSizes): POSTER 3.3 / 5.4, WIDE 1.45 / 2.6, LOGO 2.6 / 4.4.
     */
    fun visibleTiles(shape: Shape, wide: Boolean): Float =
        CineSizes.visible(tile(shape), if (wide) WIDE_FROM_DP else 0)

    /**
     * Tiles in view per row in a [columnDp] column, with the large tier too (CineSizes): POSTER
     * 3.3 / 5.4 / 7.2, WIDE 1.45 / 2.6 / 3.4, LOGO 2.6 / 4.4 / 5.8.
     */
    fun visibleTiles(shape: Shape, columnDp: Int): Float = CineSizes.visible(tile(shape), columnDp)

    /**
     * A tile's (width, height) in dp, from the [columnDp] less the row's start inset ([insetDp]):
     * `w = (column - inset) / visible - 8` (CineSizes), never under [MIN_TILE_DP]; 2:3 posters,
     * 16:9 cards, logo plates w x 0.625. Cover (384, inset 16): posters 104 x 155, wide cards
     * 246 x 138, logo plates 134 x 83.
     */
    fun tileSizeDp(shape: Shape, columnDp: Int, insetDp: Int): Pair<Float, Float> {
        val w = CineSizes.tile(tile(shape), columnDp, insetDp).w.coerceAtLeast(MIN_TILE_DP)
        val h = when (shape) {
            Shape.POSTER -> w * 1.5f
            Shape.WIDE -> w * 9f / 16f
            Shape.LOGO -> w * 0.625f
        }
        return w to h
    }

    /**
     * The Continue card's (width, height) in dp: the column less both insets, at most 560dp, 16:9
     * (CineSizes.Tile.CONTINUE). Cover 352 x 198; unfolded 560 x 315, start-aligned.
     */
    fun cardSizeDp(columnDp: Int, insetDp: Int): Pair<Float, Float> =
        CineSizes.tile(CineSizes.Tile.CONTINUE, columnDp, insetDp).let { it.w to it.h }

    /**
     * The sections in page order: the Continue card FIRST (2026-12-22, the owner's call: Library is
     * opened to carry on watching far more often than to manage files; Downloads led before,
     * W6-DLVISIBLE), then Downloads right under it, still on the first screen, and the rest of
     * Continue watching. Then Stremio's New episodes, My List, Coming up, Watched and channels;
     * IPTV's channels, My List, recent channels, Watched and the TV tools.
     */
    fun order(stremio: Boolean): List<Section> = if (stremio) {
        listOf(
            Section.CARD, Section.DOWNLOADS, Section.CONTINUE, Section.NEW, Section.MY_LIST, Section.COMING_UP,
            Section.WATCHED, Section.FAV_CHANNELS,
        )
    } else {
        listOf(
            Section.CARD, Section.DOWNLOADS, Section.CONTINUE, Section.FAV_CHANNELS, Section.MY_LIST, Section.RECENT,
            Section.WATCHED, Section.TOOLS,
        )
    }

    /**
     * The TV tools and the Downloads section are always there (IPTV's tools; every profile's
     * downloads, or its "nothing yet" line): they alone don't make a library that has something in
     * it. Downloads does when the profile HAS a download ([hasDownloads]): a library of three
     * downloaded films is not "empty" (the old Downloads card counted, and only came with downloads).
     */
    fun hasContent(present: Collection<Section>, hasDownloads: Boolean = false): Boolean =
        present.any { it != Section.TOOLS && it != Section.DOWNLOADS } || (hasDownloads && Section.DOWNLOADS in present)

    /**
     * What stays with the empty state of a library with nothing in it (R2-10's follow-up): the
     * Guide / Multi-view card, which an empty IPTV library used to hide behind its message, and
     * Downloads (W6-DLVISIBLE: always the first section, above the message).
     */
    fun keptWhenEmpty(section: Section): Boolean = section == Section.TOOLS || section == Section.DOWNLOADS

    /**
     * Library's Downloads rows (W6-DLVISIBLE), in the order of the section's line
     * ([downloadsParts]): what needs the user first (failed, then paused), then what moves
     * (running, then queued), oldest first in each (the queue's order), then finished ones newest
     * first; at most [max]. The section says how many more Downloads holds.
     */
    fun downloadRows(items: List<DownloadItem>, max: Int = DOWNLOAD_ROWS): List<DownloadItem> {
        val rank = listOf(DownloadItem.State.FAILED, DownloadItem.State.PAUSED, DownloadItem.State.RUNNING, DownloadItem.State.QUEUED)
        val (done, moving) = items.partition { it.state == DownloadItem.State.DONE }
        return (moving.sortedWith(compareBy({ rank.indexOf(it.state) }, { it.createdAt })) + done.sortedByDescending { it.createdAt }).take(max)
    }

    /**
     * New episodes: one card per show, its first new episode (the one to watch next) and how many
     * there are; the feed's order (the show with the newest one first).
     */
    fun newEpisodeCards(newByShow: Map<String, List<FeedEpisode>>, max: Int = NEW_MAX): List<Pair<FeedEpisode, Int>> =
        newByShow.values.mapNotNull { eps -> eps.firstOrNull()?.let { it to eps.size } }.take(max)

    /** How many new episodes there are ([total]) and how many of them came out from [thisWeek]'s start. */
    data class NewCount(val total: Int, val thisWeek: Int) {
        /** "3 new this week" (every one is from the last 7 days), else "5 new episodes". */
        val allThisWeek: Boolean get() = total > 0 && thisWeek == total
    }

    /** The New episodes row's count, every show's new episodes; [weekStartMs]: the start of the last 7 days. */
    fun newCount(newByShow: Map<String, List<FeedEpisode>>, weekStartMs: Long): NewCount {
        val all = newByShow.values.flatten()
        return NewCount(all.size, all.count { it.releasedMs >= weekStartMs })
    }

    /**
     * Coming up: one card per show (its next date), soonest first, at most [max]. Nothing from
     * before [notBeforeMs] (the start of today: the feed keeps a day back for the calendar), and no
     * episode already on a New episodes card ([exclude], episode keys).
     */
    fun comingUp(
        upcoming: List<FeedEpisode>,
        notBeforeMs: Long,
        exclude: Set<String> = emptySet(),
        max: Int = COMING_UP_MAX,
    ): List<FeedEpisode> {
        val shows = HashSet<String>()
        return upcoming
            .filter { it.releasedMs >= notBeforeMs && it.episodeKey !in exclude }
            .sortedWith(compareBy<FeedEpisode>({ it.releasedMs }, { it.season }, { it.episode }))
            .filter { shows.add(it.showKey) }
            .take(max)
    }

    /** Coming up's subtitle: "Next 7 days" when every card is out within a week of [startOfTodayMs]. */
    fun comingUpWithinWeek(eps: List<FeedEpisode>, startOfTodayMs: Long): Boolean =
        eps.all { it.releasedMs < startOfTodayMs + WEEK_DAYS * DAY_MS }

    /** My List's chip: the one asked for while it has titles, else the kind that has (films first). */
    fun myListKind(asked: String?, hasMovies: Boolean, hasSeries: Boolean): String? = when {
        asked == Kind.SERIES && hasSeries -> Kind.SERIES
        asked == Kind.MOVIE && hasMovies -> Kind.MOVIE
        hasMovies -> Kind.MOVIE
        hasSeries -> Kind.SERIES
        else -> null
    }

    /** Watched: newest finish first (an Undo puts an entry back at the file's front), at most [max]. */
    fun watched(entries: List<HistoryEntry>, max: Int = WATCHED_MAX): List<HistoryEntry> =
        entries.sortedByDescending { it.finishedAt }.take(max)

    // ── The Continue card ──

    /** What the Continue card's chip leads with. */
    enum class CardLead { CONTINUE, UP_NEXT, NEW_EPISODE }

    /**
     * The card's lead: anything being watched (it has a duration) is CONTINUE, with the time left; an
     * episode nothing of which was played yet (Up next) is NEW_EPISODE when it is one of its show's
     * new episodes in the feed ([newEpisodes], the show's), else UP_NEXT. A show that has new
     * episodes but whose Up next is an older one stays UP_NEXT: the chip names the episode it plays.
     */
    fun cardLead(p: WatchProgressEntity, newEpisodes: Collection<FeedEpisode>?): CardLead {
        if (p.durationMs > 0L) return CardLead.CONTINUE
        val ep = ResumeLabels.episode(p) ?: return CardLead.CONTINUE
        val isNew = newEpisodes?.any { it.episodeKey == p.url || (it.season == ep.first && it.episode == ep.second) } == true
        return if (isNew) CardLead.NEW_EPISODE else CardLead.UP_NEXT
    }

    /**
     * What is left of [p] in ms, for the phone's one copy (CineCopy.timeLeft: "23m left", "1h 51m
     * left", rounded up, never "0m"); null when nothing was played yet (no duration).
     */
    fun leftMs(p: WatchProgressEntity): Long? {
        if (p.durationMs <= 0L) return null
        return (p.durationMs - p.positionMs.coerceAtLeast(0L)).coerceAtLeast(0L)
    }

    /**
     * An episode's own title from its resume point ("8. The Winter Line" saved by the player:
     * "The Winter Line"); null for a film, for labels with no title ("S1 · E3", "8. E8", "Episode 8")
     * and for a title that is only the show's name again.
     */
    fun episodeTitle(p: WatchProgressEntity): String? {
        if (ResumeLabels.episode(p) == null) return null
        val raw = p.title?.trim().orEmpty()
        val title = NUMBERED.replaceFirst(raw, "").trim()
        if (title.isEmpty() || SHORT.matches(title) || NUMBER_ONLY.matches(title)) return null
        val show = p.subtitle?.substringBefore(" · ")?.trim()
        if (show != null && title.equals(show, ignoreCase = true)) return null
        return title
    }

    private val NUMBERED = Regex("""^\d+\.\s+""")
    private val SHORT = Regex("""S\d+ · E\d+""")
    private val NUMBER_ONLY = Regex("""(?i)(e|ep|episode)\s*\.?\s*\d+""")

    /**
     * A finished show's last episode as the watch history labels it ("S2 · E8", the shared form the
     * TV shows too: WatchHistory.episodeLabel) in the phone's one copy: [code] is CineCopy.episode
     * ("S2 E8"), R3-03. "E8" (no season) and anything else stay as they are. Pure.
     */
    fun episodeLabel(label: String, code: (season: Int, episode: Int) -> String): String {
        val m = SEASON_EPISODE.matchEntire(label.trim()) ?: return label
        val season = m.groupValues[1].toIntOrNull() ?: return label
        val episode = m.groupValues[2].toIntOrNull() ?: return label
        return code(season, episode)
    }

    private val SEASON_EPISODE = Regex("""S(\d+) · E(\d+)""")

    /**
     * What the Downloads card says: [active] running or queued to run (with their [percent]
     * together), [done], all of them ([total]), up to three posters, newest first, and how many
     * [waiting] wait for Wi-Fi (queued, but held: Wi-Fi only on mobile data; they are not active and
     * not in the percent). Null: nothing here.
     */
    data class DownloadsSummary(
        val active: Int,
        val percent: Int,
        val done: Int,
        val total: Int,
        val posters: List<String>,
        val waiting: Int = 0,
        /** W6-DLVISIBLE: failed and paused ones (the line says them first). */
        val failed: Int = 0,
        val paused: Int = 0,
    )

    /**
     * The Downloads card's summary of [items]. [waitsForWifi]: `app.downloads.waitsForWifi` (R2-06);
     * those wait instead of counting as running, so a phone on mobile data no longer says
     * "Downloading 2 · 0%" for as long as it stays off Wi-Fi.
     */
    fun downloads(items: List<DownloadItem>, waitsForWifi: (DownloadItem) -> Boolean = { false }): DownloadsSummary? {
        if (items.isEmpty()) return null
        val queued = items.filter { it.state == DownloadItem.State.RUNNING || it.state == DownloadItem.State.QUEUED }
        val (waiting, active) = queued.partition { it.state == DownloadItem.State.QUEUED && waitsForWifi(it) }
        // Of the ones whose size is known (W6-DLVISIBLE: the bytes of one with no total yet made the
        // percent run ahead of the shell's pill: 56% beside its 41%).
        val known = active.filter { it.total > 0 }
        val bytes = known.sumOf { it.total }
        val percent = if (bytes > 0) (known.sumOf { it.done.coerceIn(0, it.total) } * 100 / bytes).toInt().coerceIn(0, 100) else 0
        val posters = items.sortedByDescending { it.createdAt }
            .mapNotNull { it.poster?.takeIf { p -> p.isNotBlank() } }
            .distinct()
            .take(3)
        return DownloadsSummary(
            active.size, percent, items.count { it.state == DownloadItem.State.DONE }, items.size, posters, waiting.size,
            failed = items.count { it.state == DownloadItem.State.FAILED },
            paused = items.count { it.state == DownloadItem.State.PAUSED },
        )
    }

    /** The parts of the Downloads section's line, in order (each a few words: "2 downloading (45%)"). */
    enum class DownloadsPart { FAILED, PAUSED, ACTIVE, WAITING, DONE, SAVED }

    /** The line says at most this many parts: one line on the cover screen (384dp), never cut. */
    const val DOWNLOADS_LINE_PARTS = 3

    /**
     * What the Downloads section's line says (W6-DLVISIBLE: what needs the user FIRST, the failed
     * ones, then the paused ones: "1 failed · 1 paused · 2 downloading (45%)"), then the running
     * ones, then those waiting for Wi-Fi ("1 waiting for Wi-Fi"); with none running, what is
     * downloaded and what waits ("3 downloaded · 1 waiting for Wi-Fi"); with nothing else, how many
     * there are ("2 downloads"). At most [DOWNLOADS_LINE_PARTS], the first ones (the rows below
     * follow the same order, and each says its own state).
     */
    fun downloadsParts(s: DownloadsSummary): List<DownloadsPart> {
        val first = listOfNotNull(DownloadsPart.FAILED.takeIf { s.failed > 0 }, DownloadsPart.PAUSED.takeIf { s.paused > 0 })
        val rest = when {
            s.active > 0 -> listOfNotNull(DownloadsPart.ACTIVE, DownloadsPart.WAITING.takeIf { s.waiting > 0 })
            s.waiting > 0 -> listOfNotNull(DownloadsPart.DONE.takeIf { s.done > 0 }, DownloadsPart.WAITING)
            s.done > 0 -> listOf(DownloadsPart.DONE)
            first.isNotEmpty() -> emptyList()
            else -> listOf(DownloadsPart.SAVED)
        }
        return (first + rest).take(DOWNLOADS_LINE_PARTS)
    }
}

/** One picture in a Library row. [key] is by url (a refresh gives rows new ids). */
internal sealed interface LibraryTile {
    val key: String
    val shape: LibraryRules.Shape

    /** Continue watching ([look] from ResumeLabels; [index] its place, for the warm-ups). */
    data class Resume(val p: WatchProgressEntity, val index: Int, val look: ResumeLabels.Look, val newEpisode: Boolean) : LibraryTile {
        override val key get() = "cw:" + p.url
        override val shape get() = LibraryRules.Shape.WIDE
    }

    /**
     * A New episodes or Coming up card: [art] the wide pictures to try in order (the still, the
     * show's backdrop), [poster] the show's, [line] under the card, [pill] top-start ([accent]: the
     * status colour, else the quiet dark pill), [reminder] the bell, [out] already out.
     */
    data class Episode(
        val ep: FeedEpisode,
        val upcoming: Boolean,
        val count: Int,
        val art: List<String>,
        val poster: String?,
        val logo: String?,
        val line: String,
        val pill: String,
        val accent: Boolean,
        val reminder: Boolean,
        val out: Boolean,
        val description: String,
    ) : LibraryTile {
        override val key get() = (if (upcoming) "up:" else "new:") + (if (upcoming) ep.videoId else ep.showKey)
        override val shape get() = LibraryRules.Shape.WIDE
    }

    /** A My List poster ([newEpisode]: a followed show with a new episode). */
    data class Poster(val ch: ChannelEntity, val newEpisode: Boolean) : LibraryTile {
        override val key get() = "p:" + ch.url
        override val shape get() = LibraryRules.Shape.POSTER
    }

    /** A title the profile finished ([HistoryEntry.lastEpisode] under a show). */
    data class Watched(val e: HistoryEntry) : LibraryTile {
        override val key get() = "w:" + e.key
        override val shape get() = LibraryRules.Shape.POSTER
    }

    /**
     * A live channel: its logo on a plate. [favorite]: a tile of the favourites row (the player
     * then zaps through the favourites only).
     */
    data class Channel(val ch: ChannelEntity, val favorite: Boolean = false) : LibraryTile {
        override val key get() = "ch:" + ch.url
        override val shape get() = LibraryRules.Shape.LOGO
    }

    /**
     * A loading tile in the shape of what will come; [subtitle]: the row's tiles have a second line
     * under the name (Watched's "S2 E8"), kept so nothing moves when they arrive.
     */
    data class Placeholder(val i: Int, override val shape: LibraryRules.Shape, val subtitle: Boolean = false) : LibraryTile {
        override val key get() = "ph:$shape:$i"
    }
}

/**
 * The Continue card (docs 5.5): [tile], the most recent Continue-watching entry, as one wide card.
 * Its words are the fragment's: [chip] top-start ([accent]: the New episode chip), [name] (where the
 * [logo] can't be), the [line] under it (null: none), and the [description] read out.
 */
internal data class LibraryCard(
    val tile: LibraryTile.Resume,
    val name: String,
    val logo: String?,
    val chip: String,
    val accent: Boolean,
    val line: String?,
    val description: String,
)

/** What a state is called. */
internal val ListState.label: Int get() = when (this) {
    ListState.WATCHING -> com.fahadali.lumora.R.string.hub_watching
    ListState.PLAN -> com.fahadali.lumora.R.string.list_state_plan
    ListState.HOLD -> com.fahadali.lumora.R.string.list_state_hold
    ListState.DONE -> com.fahadali.lumora.R.string.list_state_done
    ListState.DROPPED -> com.fahadali.lumora.R.string.hub_dropped
}

/** How My List's grid is ordered (Library's sort menu; kept per profile). */
internal enum class MyListSort { RECENT, TITLE, RATING;

    /** [titles] in this order (RECENT: as the table gives them, newest first). Pure. */
    fun order(titles: List<ChannelEntity>): List<ChannelEntity> = when (this) {
        RECENT -> titles
        TITLE -> titles.sortedBy { Titles.clean(it.name).lowercase() }
        RATING -> titles.sortedByDescending { it.rating?.replace(',', '.')?.toFloatOrNull() ?: -1f }
    }

    companion object {
        fun of(name: String?): MyListSort = entries.firstOrNull { it.name == name } ?: RECENT
    }
}

/** A Library section; [key] is the section's own (sections update in place, never rebuilt). */
internal sealed interface LibrarySection {
    val key: String

    /** A row of tiles under a header ([seeAll]: the header opens the whole list). */
    data class Row(
        override val key: String,
        val title: String,
        val tiles: List<LibraryTile>,
        val seeAll: Boolean,
        val skeleton: Boolean = false,
        /** The line under the title ("3 new this week"); null: the title alone. */
        val subtitle: String? = null,
    ) : LibrarySection

    /**
     * My List (docs 5.5, M3E): a poster grid of the [kind] shown ([both]: Movies | Series as a
     * connected button group), [sort] its order, [total] how many titles of the kind there are
     * ([tiles] is what the grid shows; See all opens them all).
     */
    data class MyList(
        val title: String,
        val subtitle: String?,
        val kind: String,
        val both: Boolean,
        val sort: MyListSort,
        val tiles: List<LibraryTile>,
        val total: Int,
        val skeleton: Boolean = false,
        /** The states its titles are in, when there is more than one; the one shown (null: all). */
        val states: List<ListState> = emptyList(),
        val state: ListState? = null,
    ) : LibrarySection {
        override val key get() = KEY_MY_LIST
    }

    /** The Continue card first on the page; [card] null: its loading shape (the skeleton's). */
    data class ContinueCard(val card: LibraryCard?) : LibrarySection {
        override val key get() = KEY_CARD
    }

    /**
     * Downloads (W6-DLVISIBLE): always the page's first section. A marker: its rows move with the
     * downloads ([LibraryUi.downloads], sampled, only while the tab is shown), never by rebuilding
     * the page.
     */
    data object Downloads : LibrarySection {
        override val key get() = KEY_DOWNLOADS
    }

    data class Tools(val title: String) : LibrarySection {
        override val key get() = KEY_TOOLS
    }

    /**
     * A library with nothing in it that still has something under its message (an IPTV
     * playlist's Guide / Multi-view card): the empty state as the list's first section.
     */
    data class Empty(val title: String, val hint: String, val action: String?) : LibrarySection {
        override val key get() = KEY_EMPTY
    }

    companion object {
        const val KEY_CARD = "cw_card"
        const val KEY_NEW = "new"
        const val KEY_CONTINUE = "cw"
        const val KEY_MY_LIST = "mylist"
        const val KEY_COMING_UP = "upcoming"
        const val KEY_WATCHED = "watched"
        const val KEY_FAV_CHANNELS = "fav_live"
        const val KEY_RECENT = "recent"
        const val KEY_DOWNLOADS = "downloads"
        const val KEY_TOOLS = "tools"
        const val KEY_EMPTY = "empty"
    }
}

/** Which pictures a Library card shows (no views: the Compose cards load them). */
internal object LibraryArt {
    /**
     * A Continue-watching entry's pictures, Home's order (P70): its wide art (a film's backdrop, an
     * episode's still; under Hide spoilers an Up next's show backdrop, ResumeLabels), for an episode
     * its show's backdrop, then the portrait poster whole. An episode saved with its show's poster
     * (no still of its own) is a poster, never a strip of it.
     */
    fun resumePictures(tile: LibraryTile.Resume): Pair<List<String>, String?> {
        val look = tile.look
        val p = tile.p
        val episode = ResumeLabels.episode(p) != null
        val art = look.art?.takeIf { it.isNotBlank() }
        val portrait = art != null && (look.artIsPoster || (episode && ResumeLabels.METAHUB_POSTER in art))
        val wide = listOfNotNull(
            art?.takeIf { !portrait },
            if (episode) TitleArt.backdrop(p.url) else null,
        ).filter { it.isNotBlank() }.distinct()
        val poster = (look.fallbackPoster ?: art?.takeIf { portrait })?.takeIf { it.isNotBlank() }
        return wide to poster
    }

    /** [tile]'s palette key (an episode shares its show's): the desk stage marks the one it shows. */
    fun paletteKey(tile: LibraryTile): String? = when (tile) {
        is LibraryTile.Placeholder -> null
        is LibraryTile.Resume -> PaletteStore.keyFor(tile.p.url)
        is LibraryTile.Episode -> PaletteStore.keyFor(tile.ep.showKey)
        is LibraryTile.Poster -> PaletteStore.keyFor(tile.ch.url)
        is LibraryTile.Watched -> PaletteStore.keyFor(tile.e.key)
        is LibraryTile.Channel -> tile.ch.url
    }
}

/**
 * One of Library's Downloads rows (W6-DLVISIBLE), in words and state: [title] / [line] ("41% ·
 * 3.2 MB/s", the waiting reason, the short failure reason, "1.4 GB"), its picture ([art]: the
 * poster, an episode's still when it has no poster: [wide]), [progress] (null: no total known),
 * [moving] (running), [waiting] (for Wi-Fi: its button is Download now), [chooseSource] (a failed
 * one fixed by another source, else Retry).
 */
@androidx.compose.runtime.Immutable
internal data class LibraryDownloadRow(
    val id: String,
    val title: String,
    val line: String,
    val art: String?,
    val wide: Boolean,
    val glowKey: String?,
    val poster: String?,
    val state: DownloadItem.State,
    val progress: Float?,
    val moving: Boolean,
    val waiting: Boolean,
    val chooseSource: Boolean,
    val description: String,
)

/** Library's Downloads section now: [count] downloads of this profile, the [summary] line, the first rows. */
@androidx.compose.runtime.Immutable
internal data class LibraryDownloads(val count: Int, val summary: String?, val rows: List<LibraryDownloadRow>)
