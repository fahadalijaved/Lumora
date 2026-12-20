package com.fahadali.lumora.ui.home

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.settings.M3eNoticeHost

/**
 * Edit rows (P11): a hero page's rows (Home, Movies, Series), opened from the page's Edit rows
 * chip. Material 3 Expressive in Compose ([EditRowsScreen], docs/M3E_MIGRATION.md): a large
 * collapsing bar with Search and Reset, a "Rows" card whose rows are switched on / off and dragged
 * into a new order, one card per block (Categories, TV channels) with its rows and "Order and pin
 * categories".
 *
 * Everything is saved at once (a fold keeps what was set; the extras rebuild the list). The rows
 * are a snapshot of what the page held when it was opened: a refresh meanwhile shows next time.
 * Saving keeps the names that aren't listed now ([HomeRowPrefs.mergeOrder]): an empty Continue
 * watching keeps its place.
 */
class EditRowsActivity : AppCompatActivity(), M3eNoticeHost {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val playlistId = intent.getLongExtra(EXTRA_PLAYLIST_ID, -1)
        // Opened without a profile / playlist: nothing to arrange (and nothing to save it under).
        if (playlistId < 0) {
            finish()
            return
        }
        val page = intent.getStringExtra(EXTRA_PAGE) ?: PAGE_HOME
        val sources = EditRowsModel.readSources(
            intent.getStringArrayListExtra(EXTRA_KEYS).orEmpty(),
            intent.getStringArrayListExtra(EXTRA_TITLES).orEmpty(),
            intent.getStringArrayListExtra(EXTRA_BLOCKS).orEmpty(),
        )
        setContent { LumoraTheme { EditRowsScreen(playlistId, page, sources) { finish() } } }
    }

    companion object {
        private const val EXTRA_PLAYLIST_ID = "playlist_id"
        private const val EXTRA_PAGE = "page"
        private const val EXTRA_KEYS = "keys"
        private const val EXTRA_TITLES = "titles"
        private const val EXTRA_BLOCKS = "blocks"
        internal const val PAGE_HOME = "home"

        /**
         * The editor for [page] (the string the page keeps its hidden rows under: "home", "movie",
         * "series") of [playlistId]. [keys]: every row the page can show now, hidden ones included,
         * in the page's own order (already arranged works too); [titles]: what each is called;
         * [blocks]: each key's block token ([HomeRowPrefs.BLOCK_CATEGORIES], [HomeRowPrefs.BLOCK_LIVE]), "" for
         * a row of its own. The three lists go together, index by index.
         */
        fun intent(context: Context, playlistId: Long, page: String, keys: List<String>, titles: List<String>, blocks: List<String>): Intent =
            Intent(context, EditRowsActivity::class.java)
                .putExtra(EXTRA_PLAYLIST_ID, playlistId)
                .putExtra(EXTRA_PAGE, page)
                .putStringArrayListExtra(EXTRA_KEYS, ArrayList(keys))
                .putStringArrayListExtra(EXTRA_TITLES, ArrayList(titles))
                .putStringArrayListExtra(EXTRA_BLOCKS, ArrayList(blocks))
    }
}
