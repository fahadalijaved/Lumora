package com.fahadali.lumora.ui.browse

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.settings.M3eNoticeHost

/**
 * Edit categories (Live TV / Movies / Series › Edit categories, Edit rows › Order and pin
 * categories), for lines with hundreds of them, in Material 3 Expressive ([EditCategoriesScreen],
 * the Edit rows look): a row's switch (or a tap on it) shows or hides a category, the pin puts it in
 * the Pinned group at the top, and the pinned ones are put in order by their handle. Search narrows
 * the list. Everything is kept per playlist (CategoryPrefs, the same saved format) and every
 * category list follows at once. A fold recreates the page from its extras; the search and the
 * scroll are saved state.
 */
class EditCategoriesActivity : AppCompatActivity(), M3eNoticeHost {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val playlistId = intent.getLongExtra(EXTRA_PLAYLIST_ID, -1)
        val kind = intent.getStringExtra(EXTRA_KIND) ?: Kind.LIVE
        setContent { LumoraTheme { EditCategoriesScreen(playlistId, kind) { finish() } } }
    }

    companion object {
        private const val EXTRA_PLAYLIST_ID = "playlist_id"
        private const val EXTRA_KIND = "kind"

        fun intent(context: Context, playlistId: Long, kind: String): Intent =
            Intent(context, EditCategoriesActivity::class.java).putExtra(EXTRA_PLAYLIST_ID, playlistId).putExtra(EXTRA_KIND, kind)
    }
}
