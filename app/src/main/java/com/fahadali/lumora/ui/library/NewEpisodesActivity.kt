package com.fahadali.lumora.ui.library

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fahadali.lumora.app
import com.fahadali.lumora.data.stremio.EpisodeFeed
import com.fahadali.lumora.data.stremio.EpisodeFeeds
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.settings.M3eNoticeHost

/**
 * "New episodes" (R2-04, P3): the episodes of followed shows that are out and not watched yet, a
 * card group per show. The page is Compose ([NewEpisodesScreen], Material 3 Expressive). Nuvio's and
 * Netflix's "New episode" badges are the reference (behaviour only).
 */
class NewEpisodesActivity : AppCompatActivity(), M3eNoticeHost {

    private val playlistId by lazy { intent.getLongExtra(EXTRA_PLAYLIST_ID, -1) }
    private val feed: EpisodeFeed by lazy { EpisodeFeeds.of(app, playlistId) }
    private val load by lazy { FeedLoad(this, feed) { it.newByShow.isNotEmpty() } }
    /** Settings › Playback › Hide spoilers, read again when the page comes back. */
    private var hideSpoilers by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        hideSpoilers = app.settings.hideSpoilers
        setContent {
            LumoraTheme { NewEpisodesScreen(this, playlistId, feed, load, hideSpoilers) { finish() } }
        }
        load.load(force = false)
    }

    override fun onResume() {
        super.onResume()
        hideSpoilers = app.settings.hideSpoilers
    }

    companion object {
        private const val EXTRA_PLAYLIST_ID = "playlist_id"

        fun intent(context: Context, playlistId: Long): Intent =
            Intent(context, NewEpisodesActivity::class.java).putExtra(EXTRA_PLAYLIST_ID, playlistId)
    }
}
