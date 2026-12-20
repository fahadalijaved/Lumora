package com.fahadali.lumora.ui.channels

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.browse.CategoryPagesTheme
import com.fahadali.lumora.ui.m3e.LumoraTheme

/**
 * Every list of channels or titles that isn't a tab of its own: Home's See all and My List, the
 * Library's favourites, Browse's categories and Live, Search's group chips, History's "All movies",
 * the empty My List's way to something to add, and the multi-view picker ([pickIntent]).
 *
 * Material 3 Expressive in Compose (W1-CHANNELS, [ChannelsScreen]): the kit's collapsing bar with
 * its search, a sort menu, the Genre / Decade / Unwatched filter row, poster grids of the kit's
 * tiles for films and series, segmented rows for live channels, the kit's empty states and the
 * still long-press menu. A plain page (no breathing field, DESIGN_IDENTITY O.5), always dark; lists
 * of the IPTV categories take the categories pages' palette (CategoryPagesTheme).
 *
 * The choices (category, sort, filters, the search and what is typed) and the pages live in
 * [ChannelsViewModel]'s saved state: a fold or a trip out comes back to the same page. Which menu
 * or sheet is open is the page's own saved state.
 */
class ChannelsActivity : AppCompatActivity() {

    private val vm: ChannelsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Opened with the search (the multi-view picker): open at once. After a fold the saved
        // state already says whether it is open, and what was typed.
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_START_SEARCH, false)) vm.setSearching(true)
        val setup = ChannelsSetup(
            title = intent.getStringExtra(EXTRA_TITLE),
            pickMode = intent.getBooleanExtra(EXTRA_PICK, false),
            // Long live lists opened on "all" (and the picker) can switch category.
            canPickGroup = vm.kind == Kind.LIVE && intent.getStringExtra(EXTRA_GROUP) == null && !vm.favoritesOnly,
        )
        // Lumora light: a list opened from Live TV / the IPTV categories (a live list, a category)
        // keeps the palette those pages show (CategoryPagesTheme: this page's own when one is on
        // show, else the one they showed last; after a restart the saved one or the playlist's last
        // channel's, as the Live tab), so "See all" never drops to the neutral graphite; none known
        // at all: Lumora's warm colour (ChannelsRoute), as My List and Edit categories.
        // Other lists (My List, See all of a Stremio row, History) wear the last title colour shown.
        val categoryPage = vm.kind == Kind.LIVE || intent.getStringExtra(EXTRA_GROUP) != null
        setContent {
            LumoraTheme {
                if (categoryPage) {
                    CategoryPagesTheme(record = false, playlistId = vm.playlistId) { ChannelsRoute(this, vm, setup) }
                } else {
                    // My List and the other title pages: the last title colour the app showed
                    // (ChannelsRoute's titleColours), never the neutral graphite (round 2 critics).
                    ChannelsRoute(this, vm, setup, titleColours = true)
                }
            }
        }
    }

    /** The multi-view picker's answer: [ch]'s id, and back. */
    internal fun pick(ch: ChannelEntity) {
        setResult(RESULT_OK, Intent().putExtra(RESULT_CHANNEL_ID, ch.id))
        finish()
    }

    companion object {
        private const val EXTRA_PLAYLIST_ID = "playlist_id"
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_KINDS = ChannelsViewModel.EXTRA_KINDS
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_GROUP = "group"
        private const val EXTRA_FAVORITES = "favorites"
        private const val EXTRA_SORT = "sort"
        private const val EXTRA_START_SEARCH = "start_search"
        private const val EXTRA_PICK = "pick"
        const val RESULT_CHANNEL_ID = "channel_id"

        /** Live-channel picker: all channels with search open; returns [RESULT_CHANNEL_ID]. */
        fun pickIntent(context: Context, playlistId: Long) =
            intent(context, playlistId, Kind.LIVE, context.getString(R.string.choose_channel), startSearch = true)
                .putExtra(EXTRA_PICK, true)

        fun intent(
            context: Context,
            playlistId: Long,
            kind: String,
            title: String,
            group: String? = null,
            favoritesOnly: Boolean = false,
            startSearch: Boolean = false,
            sort: Int = 0,
            /**
             * Several kinds in one grid: My List's films and series together ([favoritesOnly],
             * [kind] then one of them, e.g. Kind.MOVIE). Null: [kind] alone. Never with Kind.LIVE.
             */
            kinds: List<String>? = null,
        ) = Intent(context, ChannelsActivity::class.java)
            .putExtra(EXTRA_SORT, sort)
            .putExtra(EXTRA_PLAYLIST_ID, playlistId)
            .putExtra(EXTRA_KIND, kind)
            .putExtra(EXTRA_TITLE, title)
            .putExtra(EXTRA_GROUP, group)
            .putExtra(EXTRA_FAVORITES, favoritesOnly)
            .putExtra(EXTRA_START_SEARCH, startSearch)
            .apply { if (!kinds.isNullOrEmpty()) putStringArrayListExtra(EXTRA_KINDS, ArrayList(kinds)) }
    }
}
