package com.fahadali.lumora.ui.m3e.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.ViewTimeline
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.HeartBroken
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RemoveDone
import androidx.compose.material.icons.outlined.Reorder
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Lumora's icons: ONE meaning, ONE Material Symbol (Rounded, material-icons-extended), so every
 * page draws "My List", "Guide" or "Cast" with the same glyph. Pages take them from here, never
 * Icons.* of their own for these meanings, and never One UI's icon drawables.
 *
 * Mirrored meanings (back, sort, volume) are the AutoMirrored glyphs: they flip in right-to-left.
 */
object LumoraIcons {
    // Playback
    val play: ImageVector get() = Icons.Rounded.PlayArrow
    val pause: ImageVector get() = Icons.Rounded.Pause

    /** Back by the seek step. No number in the glyph: the step is a setting (5, 10, 15 or 30 s). */
    val skipBack: ImageVector get() = Icons.Rounded.FastRewind

    /** Forward by the seek step (see [skipBack]). */
    val skipForward: ImageVector get() = Icons.Rounded.FastForward
    val previous: ImageVector get() = Icons.Rounded.SkipPrevious
    val next: ImageVector get() = Icons.Rounded.SkipNext
    val subtitles: ImageVector get() = Icons.Rounded.Subtitles
    val audio: ImageVector get() = Icons.Rounded.Audiotrack
    val aspect: ImageVector get() = Icons.Rounded.AspectRatio
    val speed: ImageVector get() = Icons.Rounded.Speed

    /** The sleep timer / Bedtime. */
    val sleep: ImageVector get() = Icons.Rounded.Bedtime
    val volume: ImageVector get() = Icons.AutoMirrored.Rounded.VolumeUp
    val mute: ImageVector get() = Icons.AutoMirrored.Rounded.VolumeOff

    /** Google Cast (Chromecast / Google TV). Never Smart View's glyph. */
    val cast: ImageVector get() = Icons.Rounded.Cast

    // Titles and lists
    val info: ImageVector get() = Icons.Rounded.Info

    /**
     * Add to My List (Stremio titles): THE My List pair is the bookmark, everywhere (round 1
     * critics: the title page and Quick look drew + / tick while the menus, the badges and Live
     * TV drew the bookmark). The title page's My List action and Quick look's toggle wear
     * [myList] / [inMyList]; the long-press menus the same glyphs in their line weight
     * ([Menu.myList] / [Menu.inMyList]). Never + (that is [add]) or a tick (that is [check]: a
     * picked choice) for My List.
     */
    val myList: ImageVector get() = Icons.Rounded.BookmarkAdd

    /** In My List (the badge on a poster, the on state of a My List toggle): the filled bookmark. */
    val inMyList: ImageVector get() = Icons.Rounded.Bookmark

    /** A favourite channel (IPTV), not yet. */
    val favourite: ImageVector get() = Icons.Rounded.FavoriteBorder

    /** A favourite channel (IPTV). */
    val favouriteFilled: ImageVector get() = Icons.Rounded.Favorite
    val download: ImageVector get() = Icons.Rounded.Download
    /** The videos on the phone itself. */
    val onThisPhone: ImageVector get() = Icons.Rounded.VideoLibrary
    val movie: ImageVector get() = Icons.Rounded.Movie
    val series: ImageVector get() = Icons.Rounded.Tv

    /** Live TV. */
    val live: ImageVector get() = Icons.Rounded.LiveTv

    /**
     * The TV guide (EPG). The outlined timeline: the Rounded one is a solid block that sat heavy
     * among the menus' line glyphs (swap, check, info). The player's action row, all Rounded, has
     * its own (`PlayerIcons.guide`).
     */
    val guide: ImageVector get() = Icons.Outlined.ViewTimeline

    /**
     * Multi-view (several channels at once). The outlined grid, as the top bar's: the Rounded one is
     * four solid blocks that sat heavy next to [guide]'s line glyph in Library's Tools card.
     */
    val multiView: ImageVector get() = Icons.Outlined.GridView

    /** Catch-up (the provider's archive of past programmes). */
    val catchUp: ImageVector get() = Icons.Rounded.History
    val calendar: ImageVector get() = Icons.Rounded.CalendarMonth

    // Page actions
    val search: ImageVector get() = Icons.Rounded.Search
    val sort: ImageVector get() = Icons.AutoMirrored.Rounded.Sort
    val filter: ImageVector get() = Icons.Rounded.FilterList
    val add: ImageVector get() = Icons.Rounded.Add
    val close: ImageVector get() = Icons.Rounded.Close
    val back: ImageVector get() = Icons.AutoMirrored.Rounded.ArrowBack

    /** The overflow menu (vertical dots). */
    val more: ImageVector get() = Icons.Rounded.MoreVert
    val refresh: ImageVector get() = Icons.Rounded.Refresh
    val check: ImageVector get() = Icons.Rounded.Check

    /** Set something up (an addon's Configure). The line glyph: the filled gear sat heavy beside add / check. */
    val configure: ImageVector get() = Icons.Rounded.Tune

    /** Back to the top of a long list (the small FAB). */
    val toTop: ImageVector get() = Icons.Rounded.ArrowUpward

    /** A chip or field that opens a menu. */
    val dropDown: ImageVector get() = Icons.Rounded.ArrowDropDown

    /** The end of a list row that opens a choice (Settings' choice rows, Subtitle style): one mark everywhere. */
    val choice: ImageVector get() = Icons.Rounded.ExpandMore
    val lock: ImageVector get() = Icons.Rounded.Lock
    val unlock: ImageVector get() = Icons.Rounded.LockOpen

    /** "Change the order" (Edit rows, Edit categories). */
    val reorder: ImageVector get() = Icons.Rounded.Reorder

    /** The handle a row is dragged by. */
    val dragHandle: ImageVector get() = Icons.Rounded.DragHandle
    val pin: ImageVector get() = Icons.Rounded.PushPin

    // States
    val error: ImageVector get() = Icons.Rounded.ErrorOutline
    val offline: ImageVector get() = Icons.Rounded.CloudOff

    /** Nothing here (an empty list). */
    val empty: ImageVector get() = Icons.Rounded.Inbox

    // Playlist kinds (the playlist sheet, the Playlists page): never a person's account glyph.

    /** An M3U file on the device: a playlist. */
    val playlist: ImageVector get() = Icons.AutoMirrored.Rounded.PlaylistPlay

    /** A playlist read from a link (an M3U url). */
    val link: ImageVector get() = Icons.Rounded.Link

    /**
     * The shell's top bar (W3-POLISH-A): ONE line style for every button, the outlined Material
     * Symbols (the filled Rounded gear sat heavy beside the line glyphs: download, swap, list).
     */
    object Toolbar {
        val settings: ImageVector get() = Icons.Outlined.Settings
        val downloads: ImageVector get() = Icons.Outlined.Download
        val switchSource: ImageVector get() = Icons.Outlined.SwapHoriz
        val editRows: ImageVector get() = Icons.Outlined.EditNote
        val categories: ImageVector get() = Icons.AutoMirrored.Outlined.List
        val guide: ImageVector get() = LumoraIcons.guide
        val multiView: ImageVector get() = LumoraIcons.multiView
        val link: ImageVector get() = Icons.Outlined.Link
        val add: ImageVector get() = Icons.Outlined.Add
        val search: ImageVector get() = Icons.Outlined.Search
    }

    /**
     * Long-press menus (ItemActions, StillMenu, LumoraOverlay.menuAt): ONE line style, the outlined
     * Material Symbols at 24dp, so no filled play sits next to an outlined eye (W3-POLISH-A). The
     * meanings are LumoraIcons' own; only the weight differs.
     */
    object Menu {
        val play: ImageVector get() = Icons.Outlined.PlayArrow
        val guide: ImageVector get() = Icons.Outlined.ViewTimeline
        val check: ImageVector get() = Icons.Outlined.Check
        val unwatched: ImageVector get() = Icons.Outlined.RemoveDone
        val startOver: ImageVector get() = Icons.Outlined.Replay
        val info: ImageVector get() = Icons.Outlined.Info
        /** "Add to My List": [LumoraIcons.myList]'s bookmark in the menus' line weight. */
        val myList: ImageVector get() = Icons.Outlined.BookmarkAdd

        /** "Remove from My List": the same bookmark, struck out (the menu row is the removal). */
        val inMyList: ImageVector get() = Icons.Outlined.BookmarkRemove
        val favourite: ImageVector get() = Icons.Outlined.FavoriteBorder
        val unfavourite: ImageVector get() = Icons.Outlined.HeartBroken
        val download: ImageVector get() = Icons.Outlined.Download
        val remove: ImageVector get() = Icons.Outlined.Close
        val pin: ImageVector get() = Icons.Outlined.PushPin
        val reorder: ImageVector get() = Icons.Outlined.Reorder
        val backup: ImageVector get() = Icons.Outlined.SwapHoriz
        val rename: ImageVector get() = Icons.Outlined.Edit
        val hide: ImageVector get() = Icons.Outlined.VisibilityOff
        val show: ImageVector get() = Icons.Outlined.Visibility
        val feeds: ImageVector get() = Icons.Outlined.GridView
        val remind: ImageVector get() = Icons.Outlined.NotificationsActive
        val remindOff: ImageVector get() = Icons.Outlined.NotificationsOff
        val catchUp: ImageVector get() = Icons.Outlined.History
        val live: ImageVector get() = Icons.Outlined.LiveTv
    }
}
